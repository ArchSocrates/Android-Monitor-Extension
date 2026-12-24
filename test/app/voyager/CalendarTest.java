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
        weekly.reminders[0] = 30;
        s.put(weekly);
        CalendarStore.Event monthly = event(s, "Rent", LocalDateTime.of(2026, 1, 31, 9, 0), 0);
        monthly.repeat = CalendarStore.MONTHLY;
        monthly.monthly = CalendarStore.LAST_DAY;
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
        // On the last day of the month: February's is the 28th.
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
        e.reminders[0] = 60;
        e.reminders[1] = 1440;
        e.interval = 2;
        e.skipped.add(s.at(LocalDateTime.of(2028, 12, 24, 20, 30)));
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
        assertEquals(60, back.reminders[0]);
        assertEquals(1440, back.reminders[1]);
        assertEquals(2, back.interval);
        assertEquals(1, back.skipped.size());
        assertEquals("Personal", other.calendar(back.calendar).name);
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
        assertEquals(10, st.reminders[0]);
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
            e.calendar = s.calendars.get(i % 3).id;
            if (i == 3) {
                e.repeat = CalendarStore.WEEKLY;
                e.weekdays = 0x1F;
            }
            s.put(e);
        }
        CalendarStore.Event clash = event(s, "Call with the bank", monday.atTime(10, 30), 45);
        clash.calendar = s.calendars.get(1).id;
        s.put(clash);
        CalendarStore.Event task = event(s, "Pay the bills", monday.plusDays(1).atTime(12, 0), 0);
        task.task = true;
        task.done.add(task.start);
        s.put(task);
        CalendarStore.Event birthday = new CalendarStore.Event();
        birthday.title = "Nikos's birthday";
        birthday.allDay = true;
        birthday.repeat = CalendarStore.YEARLY;
        birthday.start = s.startOfDay(monday.plusDays(2));
        birthday.end = s.startOfDay(monday.plusDays(3));
        birthday.calendar = s.calendars.get(3).id;
        s.put(birthday);
        CalendarStore.Event trip = new CalendarStore.Event();
        trip.title = "Trip to Crete";
        trip.allDay = true;
        trip.start = s.startOfDay(monday.plusDays(4));
        trip.end = s.startOfDay(monday.plusDays(10));
        trip.calendar = s.calendars.get(2).id;
        s.put(trip);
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
        assertEquals(9, a.store().events.size());
        String[] names = {"daily", "weekly", "monthly", "month-and-day", "yearly", "list"};
        for (int v = 0; v < CalendarActivity.VIEWS.length; v++) {
            final int view = v;
            a.runOnUiThread(() -> a.chooseView(view));
            idle();
            assertEquals(v, a.view());
            shot(a, "calendar-" + names[v]);
        }
        a.runOnUiThread(() -> a.setQuery("lunch"));
        idle();
        shot(a, "calendar-search");
        a.runOnUiThread(() -> a.setQuery(""));
        // Hiding a calendar hides its events.
        CalendarStore.Cal work = a.store().calendars.get(1);
        work.visible = false;
        LocalDate today = LocalDate.now();
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
        int shown = a.store().between(a.store().startOfDay(monday), a.store().startOfDay(monday.plusDays(7))).size();
        work.visible = true;
        int all = a.store().between(a.store().startOfDay(monday), a.store().startOfDay(monday.plusDays(7))).size();
        assertTrue(shown < all);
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
        a.draft().reminders[0] = 15;
        a.draft().reminders[1] = 60;
        a.saveDraft(0);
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

    @Test
    public void fossifyStyleRepeats() throws Exception {
        CalendarStore s = new CalendarStore(null, ZONE);
        // Every two weeks on Monday and Thursday, six times.
        CalendarStore.Event a = event(s, "Class", LocalDateTime.of(2026, 3, 2, 18, 0), 60);
        a.repeat = CalendarStore.WEEKLY;
        a.interval = 2;
        a.weekdays = CalendarStore.bit(java.time.DayOfWeek.MONDAY) | CalendarStore.bit(java.time.DayOfWeek.THURSDAY);
        a.count = 6;
        s.put(a);
        List<CalendarStore.Occurrence> l = s.between(s.startOfDay(LocalDate.of(2026, 1, 1)), s.startOfDay(LocalDate.of(2027, 1, 1)));
        assertEquals(6, l.size());
        int[] days = {2, 5, 16, 19, 30};
        for (int i = 0; i < 5; i++) assertEquals(days[i], s.dateOf(l.get(i).start).getDayOfMonth());
        assertEquals(LocalDate.of(2026, 4, 2), s.dateOf(l.get(5).start));

        // The fourth Tuesday of each month, until the end of June.
        CalendarStore t = new CalendarStore(null, ZONE);
        CalendarStore.Event b = event(t, "Board", LocalDateTime.of(2026, 1, 27, 10, 0), 60);
        b.repeat = CalendarStore.MONTHLY;
        b.monthly = CalendarStore.NTH_WEEKDAY;
        b.until = t.startOfDay(LocalDate.of(2026, 7, 1)) - 1;
        t.put(b);
        l = t.between(t.startOfDay(LocalDate.of(2026, 1, 1)), t.startOfDay(LocalDate.of(2027, 1, 1)));
        assertEquals(6, l.size());
        for (CalendarStore.Occurrence o : l) {
            LocalDate d = t.dateOf(o.start);
            assertEquals(java.time.DayOfWeek.TUESDAY, d.getDayOfWeek());
            assertEquals(4, CalendarStore.nth(d));
        }
        assertEquals("Monthly, on the fourth Tuesday, until 30 Jun 2026", CalendarStore.ruleText(b, LocalDate.of(2026, 1, 27)));

        // The last Friday; the same day skips months without it.
        CalendarStore u = new CalendarStore(null, ZONE);
        CalendarStore.Event c = event(u, "Drinks", LocalDateTime.of(2026, 1, 30, 19, 0), 60);
        c.repeat = CalendarStore.MONTHLY;
        c.monthly = CalendarStore.LAST_WEEKDAY;
        u.put(c);
        CalendarStore.Event d = event(u, "On the 31st", LocalDateTime.of(2026, 1, 31, 8, 0), 30);
        d.repeat = CalendarStore.MONTHLY;
        u.put(d);
        assertEquals(1, u.on(LocalDate.of(2026, 2, 27)).size());
        assertEquals(1, u.on(LocalDate.of(2026, 5, 29)).size());
        assertEquals(0, u.on(LocalDate.of(2026, 2, 28)).size());
        assertEquals(1, u.on(LocalDate.of(2026, 3, 31)).size());
        assertEquals(0, u.on(LocalDate.of(2026, 4, 30)).size());

        // Changing or deleting one of a series.
        long third = l.get(2).start;
        assertEquals(2, t.indexOf(b, third));
        t.skip(b, third);
        assertEquals(5, t.between(t.startOfDay(LocalDate.of(2026, 1, 1)), t.startOfDay(LocalDate.of(2027, 1, 1))).size());
        CalendarStore.Event rest = t.from(b, l.get(4).start);
        assertTrue(t.endBefore(b, l.get(4).start));
        rest.title = "Board, new room";
        t.put(rest);
        l = t.between(t.startOfDay(LocalDate.of(2026, 1, 1)), t.startOfDay(LocalDate.of(2027, 1, 1)));
        assertEquals(5, l.size());
        assertEquals("Board, new room", l.get(4).event.title);
        assertEquals("Board", l.get(2).event.title);

        // Rules go out and come back in .ics files.
        CalendarStore back = new CalendarStore(null, ZONE);
        String ics = s.toIcs() + t.toIcs() + u.toIcs();
        assertTrue(ics.contains("BYDAY=MO,TH"));
        assertTrue(ics.contains("BYDAY=4TU"));
        assertTrue(ics.contains("BYDAY=-1FR"));
        assertTrue(ics.contains("COUNT=6"));
        assertTrue(ics.contains("EXDATE"));
        back.importIcs(ics);
        assertEquals(5, back.events.size());
        for (CalendarStore.Event e : back.events) {
            CalendarStore from = e.title.equals("Class") ? s : e.title.startsWith("Board") ? t : u;
            CalendarStore.Event o = null;
            for (CalendarStore.Event x : from.events) if (x.title.equals(e.title)) o = x;
            assertEquals(e.title, o.repeat, e.repeat);
            assertEquals(e.title, o.interval, e.interval);
            assertEquals(e.title, o.weekdays, e.weekdays);
            assertEquals(e.title, o.monthly, e.monthly);
            assertEquals(e.title, o.count, e.count);
            assertEquals(e.title, o.skipped, e.skipped);
            assertEquals(e.title, o.until == 0, e.until == 0);
        }
    }

    @Test
    public void tasksCalendarsAndOldFiles() throws Exception {
        File f = File.createTempFile("cal", ".json");
        // A file from version 3.0.
        String old = "{\"events\":[{\"id\":4,\"title\":\"Rent\",\"place\":\"\",\"notes\":\"\",\"start\":"
                + LocalDateTime.of(2026, 1, 31, 9, 0).atZone(ZONE).toInstant().toEpochMilli()
                + ",\"end\":0,\"allDay\":false,\"color\":-2054313,\"repeat\":3,\"remind\":30}]}";
        java.nio.file.Files.write(f.toPath(), old.getBytes("UTF-8"));
        CalendarStore s = new CalendarStore(f, ZONE);
        assertEquals(1, s.events.size());
        CalendarStore.Event rent = s.events.get(0);
        assertEquals(30, rent.reminders[0]);
        assertEquals("v3.0 colours stay", -2054313, rent.color);
        assertEquals(-2054313, s.colorOf(rent));
        assertEquals(5, s.calendars.size());
        assertEquals(1, s.on(LocalDate.of(2026, 2, 28)).size());

        // A task each Monday, ticked off once.
        CalendarStore.Event task = event(s, "Bins out", LocalDateTime.of(2026, 3, 2, 20, 0), 0);
        task.task = true;
        task.repeat = CalendarStore.WEEKLY;
        task.reminders[0] = 0;
        task.calendar = s.calendars.get(2).id;
        s.put(task);
        task.done.add(s.at(LocalDateTime.of(2026, 3, 9, 20, 0)));
        assertTrue(s.on(LocalDate.of(2026, 3, 9)).get(0).done());
        assertTrue(!s.on(LocalDate.of(2026, 3, 16)).get(0).done());
        // No reminder for a task already done.
        assertEquals(0, s.reminders(s.at(LocalDateTime.of(2026, 3, 9, 19, 0)), s.at(LocalDateTime.of(2026, 3, 9, 21, 0))).size());
        assertEquals(1, s.reminders(s.at(LocalDateTime.of(2026, 3, 16, 19, 0)), s.at(LocalDateTime.of(2026, 3, 16, 21, 0))).size());
        // Hidden calendars hide their events but still remind.
        s.calendars.get(2).visible = false;
        assertEquals(0, s.on(LocalDate.of(2026, 3, 16)).size());
        assertEquals(1, s.reminders(s.at(LocalDateTime.of(2026, 3, 16, 19, 0)), s.at(LocalDateTime.of(2026, 3, 16, 21, 0))).size());
        CalendarStore.Cal club = s.addCalendar("Club", CalendarStore.COLORS[7]);
        task.calendar = club.id;
        task.color = 0;
        assertEquals(CalendarStore.COLORS[7], s.colorOf(task));
        s.save();
        CalendarStore again = new CalendarStore(f, ZONE);
        assertEquals(6, again.calendars.size());
        assertTrue(!again.calendars.get(2).visible);
        CalendarStore.Event t2 = again.find(task.id);
        assertTrue(t2.task);
        assertEquals(1, t2.done.size());
        assertEquals("Club", again.calendar(t2.calendar).name);
        again.removeCalendar(again.calendar(club.id));
        assertEquals(again.calendars.get(0).id, again.find(task.id).calendar);
        f.delete();
    }

    @Test
    public void editingOneOfARepeatingEvent() throws Exception {
        CalendarActivity a = start();
        CalendarStore s = a.store();
        LocalDate today = LocalDate.now();
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
        // The stand-up repeats each weekday from Thursday.
        CalendarStore.Occurrence next = null;
        for (CalendarStore.Occurrence o : s.on(monday.plusDays(7))) if (o.event.title.equals("Team stand-up")) next = o;
        assertNotNull(next);
        long id = next.event.id;
        final CalendarStore.Occurrence open = next;
        a.runOnUiThread(() -> a.openOccurrence(open));
        idle();
        a.draft().title = "Stand-up, short";
        a.saveDraft(0);
        idle();
        int orig = 0, changed = 0;
        for (CalendarStore.Occurrence o : s.between(s.startOfDay(monday), s.startOfDay(monday.plusDays(14)))) {
            if (o.event.title.equals("Team stand-up")) orig++;
            if (o.event.title.equals("Stand-up, short")) changed++;
        }
        assertEquals(1, changed);
        assertEquals(6, orig);
        // Delete this and later ones.
        CalendarStore.Occurrence later = null;
        for (CalendarStore.Occurrence o : s.on(monday.plusDays(9))) if (o.event.id == id) later = o;
        final CalendarStore.Occurrence del = later;
        a.runOnUiThread(() -> a.openOccurrence(del));
        idle();
        a.deleteDraft(1);
        idle();
        orig = 0;
        for (CalendarStore.Occurrence o : s.between(s.startOfDay(monday), s.startOfDay(monday.plusDays(60)))) if (o.event.id == id) orig++;
        assertEquals(3, orig);
        shot(a, "calendar-after-edits");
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
