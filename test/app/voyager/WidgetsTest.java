package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAppWidgetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * The four home-screen widgets, added the way a launcher adds them: each draws, shows what is in
 * the calendar, notes and recent files, and follows changes. Pictures go to build/screenshots and
 * become the widget previews.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w800dp-h1280dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WidgetsTest {
    private static void text(View v, StringBuilder out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) out.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            if (g instanceof android.widget.AdapterView) {
                android.widget.Adapter a = ((android.widget.AdapterView<?>) g).getAdapter();
                if (a != null) for (int i = 0; i < a.getCount(); i++) text(a.getView(i, null, g), out);
                return;
            }
            for (int i = 0; i < g.getChildCount(); i++) text(g.getChildAt(i), out);
        }
    }

    /** The widget as the launcher would show it: inside a widget host, where lists fill in. */
    private static View shown(Context c, int id) {
        android.appwidget.AppWidgetHostView host = new android.appwidget.AppWidgetHostView(c);
        View v = Widgets.last.get(id).apply(c, host);
        host.addView(v);
        return v;
    }

    private static String words(View v) {
        StringBuilder b = new StringBuilder();
        text(v, b);
        return b.toString();
    }

    /** Lays the widget out at a size in dp and saves its picture. */
    private static Bitmap draw(View v, int wDp, int hDp, String name) throws Exception {
        float d = RuntimeEnvironment.getApplication().getResources().getDisplayMetrics().density;
        int w = Math.round(wDp * d), h = Math.round(hDp * d);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF3A4A5A);   // a wallpaper behind it
        v.draw(c);
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return b;
    }

    private static void seed(Context c) {
        new File(c.getFilesDir(), "calendar.json").delete();
        new File(c.getFilesDir(), "notes.json").delete();
        CalendarStore cal = CalendarStore.open(c);
        cal.events.clear();
        ZoneId z = ZoneId.systemDefault();
        LocalDate today = LocalDate.now();
        CalendarStore.Event dentist = new CalendarStore.Event();
        dentist.title = "Dentist";
        dentist.place = "High Street";
        dentist.start = today.atTime(23, 0).atZone(z).toInstant().toEpochMilli();
        dentist.end = dentist.start + 30 * 60_000L;
        dentist.calendar = cal.calendars.get(0).id;
        cal.put(dentist);
        CalendarStore.Event trip = new CalendarStore.Event();
        trip.title = "Trip to the coast";
        trip.allDay = true;
        trip.start = today.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli();
        trip.end = today.plusDays(3).atStartOfDay(z).toInstant().toEpochMilli();
        trip.calendar = cal.calendars.get(2).id;
        cal.put(trip);
        cal.save();

        NotesStore notes = NotesStore.open(c);
        NotesStore.Note shop = notes.create(true);
        shop.title = "Shopping";
        shop.items.add(new NotesStore.Item("Bread", true));
        shop.items.add(new NotesStore.Item("Olive oil", false));
        shop.items.add(new NotesStore.Item("Lemons", false));
        shop.pinned = true;
        NotesStore.Note idea = notes.create(false);
        idea.title = "Ideas for the garden";
        idea.body = "Plant lavender by the gate.\nMove the bench into the shade.";
        notes.save();

        Recents.add(c, Recents.PDF, "Lease agreement 2026", Uri.parse("content://test/2"));
        Recents.add(c, Recents.WRITE, "Cover letter.docx", Uri.parse("content://test/1"));
        Recents.add(c, Recents.PHOTOS, "Beach day", Uri.parse("content://test/3"));
    }

    @Test
    public void everyWidgetDrawsAndFollowsChanges() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        Ui.init(c);
        seed(c);
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        ShadowAppWidgetManager sm = shadowOf(m);

        int agenda = sm.createWidget(AgendaWidget.class, R.layout.widget_agenda);
        View a = shown(c, agenda);
        String aw = words(a);
        assertTrue(aw, aw.contains(String.valueOf(LocalDate.now().getDayOfMonth())));
        assertTrue(aw, aw.contains("TODAY") && aw.contains("Dentist") && aw.contains("High Street"));
        assertTrue(aw, aw.contains("TOMORROW") && aw.contains("Trip to the coast") && aw.contains("All day"));
        draw(a, 300, 260, "widget-agenda");

        int month = sm.createWidget(MonthWidget.class, R.layout.widget_month);
        View mo = shown(c, month);
        assertTrue(words(mo).contains(YearMonth.now().format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy"))));
        draw(mo, 300, 300, "widget-month");
        // Next month, by the widget's own button.
        new MonthWidget().onReceive(c, new android.content.Intent(Widgets.NEXT).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, month));
        assertTrue(words(shown(c, month)).contains(YearMonth.now().plusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy"))));

        int notes = sm.createWidget(NotesWidget.class, R.layout.widget_notes);
        View n = shown(c, notes);
        String nw = words(n);
        assertTrue(nw, nw.contains("Shopping") && nw.contains("1 of 3 done") && nw.contains("Olive oil"));
        assertTrue(nw, nw.contains("Ideas for the garden") && nw.contains("lavender"));
        assertTrue("pinned first", nw.indexOf("Shopping") < nw.indexOf("Ideas"));
        draw(n, 250, 260, "widget-notes");

        int files = sm.createWidget(FilesWidget.class, R.layout.widget_files);
        View f = shown(c, files);
        String fw = words(f);
        assertTrue(fw, fw.contains("Search in Files") && fw.contains("Make PDF") && fw.contains("Starred"));
        assertTrue(fw, fw.contains("Beach day") && fw.contains("Cover letter.docx") && fw.contains("Lease agreement 2026"));
        assertTrue("newest first", fw.indexOf("Beach day") < fw.indexOf("Lease"));
        draw(f, 300, 330, "widget-files");

        // A new note shows on the widget as soon as it is saved.
        NotesStore store = NotesStore.open(c);
        NotesStore.Note late = store.create(false);
        late.title = "Call the plumber";
        store.save();
        assertTrue(words(shown(c, notes)).contains("Call the plumber"));
        // And a file opened in Voyager joins the Files widget.
        Recents.add(c, Recents.VIDEOS, "Holiday (2025)", Uri.parse("content://test/5"));
        assertTrue(words(shown(c, files)).contains("Holiday (2025)"));
    }

    @Test
    public void monthPictureMarksToday() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        seed(c);
        CalendarStore store = CalendarStore.open(c);
        Bitmap b = Widgets.monthPicture(c, store, YearMonth.now(), 600, 520, 2f);
        int ochre = 0;
        for (int y = 0; y < b.getHeight(); y += 2) for (int x = 0; x < b.getWidth(); x += 2) if (b.getPixel(x, y) == Widgets.OCHRE) ochre++;
        assertTrue("today's ring is drawn: " + ochre, ochre > 50);
        assertEquals(600, b.getWidth());
    }
}
