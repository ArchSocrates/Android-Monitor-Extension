package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * The calendar: repeating events, reminders, .ics files in and out, and the screen in each view.
 * Saves pictures to build/screenshots/ to look at.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CalendarTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Athens");
    private ActivityController<CalendarActivity> controller;

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    private static CalendarStore.Event event(CalendarStore s, String title, LocalDateTime start, int minutes) {
        CalendarStore.Event e = new CalendarStore.Event();
        e.title = title;
        e.start = s.at(start);
        e.end = e.start + minutes * 60_000L;
        return e;
    }

    @Test
    public void repeatsAndSavesAndReminds() throws Exception {
        File f = File.createTempFile("cal", ".json");
        f.delete();
        CalendarStore s = new CalendarStore(f, ZONE);
        CalendarStore.Event weekly = event(s, "Gym", LocalDateTime.of(2026, 1, 5, 18, 0), 90);
        weekly.repeat = CalendarStore.WEEKLY;
        weekly.remind = 30;
        s.put(weekly);
        CalendarStore.Event monthly = event(s, "Rent", LocalDateTime.of(2026, 1, 31, 9, 0), 0);
        monthly.repeat = CalendarStore.MONTHLY;
        s.put(monthly);
        CalendarStore.Event trip = new CalendarStore.Event();
        trip.title = "Trip";
        trip.allDay = true;
        trip.start = s.startOfDay(LocalDate.of(2026, 3, 9));
        trip.end = s.startOfDay(LocalDate.of(2026, 3, 12));
        s.put(trip);
        s.save();

        CalendarStore again = new CalendarStore(f, ZONE);
        assertEquals(3, again.events.size());
        // Mondays in March 2026: 2, 9, 16, 23, 30.
        List<CalendarStore.Occurrence> march = again.between(again.startOfDay(LocalDate.of(2026, 3, 1)), again.startOfDay(LocalDate.of(2026, 4, 1)));
        int gym = 0, rent = 0, tripDays = 0;
        for (CalendarStore.Occurrence o : march) {
            if (o.event.title.equals("Gym")) gym++;
            if (o.event.title.equals("Rent")) {
                rent++;
                // January 31st plus two months: March 31st.
                assertEquals(LocalDate.of(2026, 3, 31), again.dateOf(o.start));
            }
            if (o.event.title.equals("Trip")) tripDays++;
        }
        assertEquals(5, gym);
        assertEquals(1, rent);
        assertEquals(1, tripDays);
        // February has no 31st: the repeat falls on the 28th.
        assertEquals(LocalDate.of(2026, 2, 28), again.dateOf(again.on(LocalDate.of(2026, 2, 28)).get(0).start));
        // The trip shows on each of its three days and not the day it ends at midnight.
        assertEquals(1, again.on(LocalDate.of(2026, 3, 11)).size());
        assertEquals(0, again.on(LocalDate.of(2026, 3, 12)).size());
        // Daylight saving began on 29 March in Athens: the gym is still at 18:00 afterwards.
        CalendarStore.Occurrence april = again.on(LocalDate.of(2026, 4, 6)).get(0);
        assertEquals(18, again.timeOf(april.start).getHour());

        // A reminder 30 minutes before Monday's class.
        long from = again.at(LocalDateTime.of(2026, 3, 16, 17, 0)), to = again.at(LocalDateTime.of(2026, 3, 16, 17, 40));
        List<long[]> due = again.reminders(from, to);
        assertEquals(1, due.size());
        assertEquals(again.at(LocalDateTime.of(2026, 3, 16, 17, 30)), due.get(0)[0]);
        // Far in the future, the jump close to the range still lands on Mondays.
        List<CalendarStore.Occurrence> later = again.on(LocalDate.of(2031, 6, 2));
        assertEquals(1, later.size());
    }

    @Test
    public void icsRoundTrip() throws Exception {
        CalendarStore s = new CalendarStore(null, ZONE);
        CalendarStore.Event e = event(s, "Dinner; with Ana, and \"friends\"", LocalDateTime.of(2026, 12, 24, 20, 30), 150);
        e.place = "Plaka";
        e.notes = "Bring wine\nand a long note that goes on and on so the line has to fold past seventy five bytes ✓ ✓ ✓";
        e.repeat = CalendarStore.YEARLY;
        e.remind = 60;
        s.put(e);
        CalendarStore.Event day = new CalendarStore.Event();
        day.title = "Holiday";
        day.allDay = true;
        day.start = s.startOfDay(LocalDate.of(2026, 12, 25));
        day.end = s.startOfDay(LocalDate.of(2026, 12, 26));
        s.put(day);
        String ics = s.toIcs();
        for (String line : ics.split("\r\n")) assertTrue("folded: " + line, line.getBytes("UTF-8").length <= 75);
        assertTrue(ics.contains("DTSTART;VALUE=DATE:20261225"));
        assertTrue(ics.contains("RRULE:FREQ=YEARLY"));

        CalendarStore other = new CalendarStore(null, ZoneId.of("America/New_York"));
        assertEquals(2, other.importIcs(ics));
        assertEquals("importing again adds nothing", 0, other.importIcs(ics));
        CalendarStore.Event back = null, hol = null;
        for (CalendarStore.Event x : other.events) if (x.allDay) hol = x; else back = x;
        assertNotNull(back);
        assertEquals(e.title, back.title);
        assertEquals(e.notes, back.notes);
        assertEquals("Plaka", back.place);
        assertEquals(e.start, back.start);
        assertEquals(e.end, back.end);
        assertEquals(CalendarStore.YEARLY, back.repeat);
        assertEquals(60, back.remind);
        // A whole day stays the same date wherever it is opened.
        assertEquals(LocalDate.of(2026, 12, 25), other.dateOf(hol.start));
        assertEquals(LocalDate.of(2026, 12, 26), other.dateOf(hol.end));

        // Files from other apps: zones by name, durations, Outlook's folded lines.
        String outside = "BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Stand\n up\nDTSTART;TZID=Europe/London:20260302T090000\n"
                + "DURATION:PT15M\nBEGIN:VALARM\nTRIGGER:-PT10M\nEND:VALARM\nEND:VEVENT\nEND:VCALENDAR\n";
        CalendarStore t = new CalendarStore(null, ZONE);
        assertEquals(1, t.importIcs(outside));
        CalendarStore.Event st = t.events.get(0);
        assertEquals("Standup", st.title);
        assertEquals(11, t.timeOf(st.start).getHour());
        assertEquals(15 * 60_000L, st.length());
        assertEquals(10, st.remind);
    }

    private CalendarActivity start() {
        android.content.Context c = RuntimeEnvironment.getApplication();
        new File(c.getFilesDir(), "calendar.json").delete();
        CalendarStore s = CalendarStore.open(c);
        LocalDate today = LocalDate.now();
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
        String[] names = {"Design review", "Lunch with Maria", "Dentist", "Team stand-up", "Flight to Athens"};
        int[] hours = {10, 13, 16, 9, 7};
        for (int i = 0; i < names.length; i++) {
            CalendarStore.Event e = event(s, names[i], monday.plusDays(i).atTime(hours[i], 0), i == 4 ? 210 : 60);
            e.color = CalendarStore.COLORS[i];
            if (i == 3) e.repeat = CalendarStore.DAILY;
            s.put(e);
        }
        CalendarStore.Event clash = event(s, "Call with the bank", monday.atTime(10, 30), 45);
        clash.color = CalendarStore.COLORS[5];
        s.put(clash);
        CalendarStore.Event birthday = new CalendarStore.Event();
        birthday.title = "Nikos's birthday";
        birthday.allDay = true;
        birthday.repeat = CalendarStore.YEARLY;
        birthday.start = s.startOfDay(monday.plusDays(2));
        birthday.end = s.startOfDay(monday.plusDays(3));
        birthday.color = CalendarStore.COLORS[1];
        s.put(birthday);
        s.save();
        RuntimeEnvironment.setQualifiers("w400dp-h860dp-xhdpi");
        controller = Robolectric.buildActivity(CalendarActivity.class).setup();
        idle();
        return controller.get();
    }

    private static void idle() {
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
    }

    @Test
    public void everyViewDraws() throws Exception {
        CalendarActivity a = start();
        assertEquals(7, a.store().events.size());
        for (int m = 0; m < 4; m++) {
            final int mode = m;
            a.runOnUiThread(() -> {
                try {
                    java.lang.reflect.Method set = CalendarActivity.class.getDeclaredMethod("setMode", int.class);
                    set.setAccessible(true);
                    set.invoke(a, mode);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            idle();
            assertEquals(m, a.mode());
            shot(a, "calendar-" + new String[] {"month", "week", "day", "agenda"}[m]);
        }
    }

    @Test
    public void addingAnEventSavesIt() throws Exception {
        CalendarActivity a = start();
        LocalDateTime at = LocalDate.now().plusDays(1).atTime(15, 0);
        a.openNew(at);
        idle();
        assertTrue(a.sheetOpen());
        shot(a, "calendar-new-event");
        a.draft().title = "Haircut";
        a.draft().remind = 15;
        a.saveDraft();
        idle();
        assertTrue(!a.sheetOpen());
        CalendarStore fresh = CalendarStore.open(RuntimeEnvironment.getApplication());
        boolean found = false;
        for (CalendarStore.Event e : fresh.events) if (e.title.equals("Haircut")) {
            found = true;
            assertEquals(fresh.at(at), e.start);
            assertEquals(fresh.at(at.plusHours(1)), e.end);
        }
        assertTrue("saved to the file", found);
        assertEquals(LocalDate.now().plusDays(1), a.selected());
        // The reminder alarm is set.
        android.app.AlarmManager am = a.getSystemService(android.app.AlarmManager.class);
        assertNotNull(shadowOf(am).peekNextScheduledAlarm());
    }

    static void shot(android.app.Activity a, String name) throws Exception {
        View v = a.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
