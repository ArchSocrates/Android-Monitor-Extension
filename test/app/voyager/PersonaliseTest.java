package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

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
import java.time.ZoneId;

/** Home as a personal assistant: your look, your name, today's plan and to-dos, and favourites. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PersonaliseTest {
    private ActivityController<HomeActivity> controller;

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
        Theme.reset(RuntimeEnvironment.getApplication());
    }

    private HomeActivity start() {
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        idle(2000);
        return controller.get();
    }

    private static void idle(long ms) {
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms));
    }

    static View find(View v, String words) {
        if (v.isShown() && v instanceof TextView && ((TextView) v).getText().toString().contains(words)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = find(g.getChildAt(i), words);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static void seed(Context c) throws Exception {
        new File(c.getFilesDir(), "calendar.json").delete();
        new File(c.getFilesDir(), "notes.json").delete();
        CalendarStore cal = CalendarStore.open(c);
        cal.events.clear();
        ZoneId z = ZoneId.systemDefault();
        CalendarStore.Event e = new CalendarStore.Event();
        e.title = "Dentist";
        e.place = "High Street";
        e.start = LocalDate.now().atTime(23, 0).atZone(z).toInstant().toEpochMilli();
        e.end = e.start + 30 * 60_000L;
        e.calendar = cal.calendars.get(0).id;
        cal.put(e);
        cal.save();
        NotesStore notes = NotesStore.open(c);
        NotesStore.Note shop = notes.create(true);
        shop.title = "Shopping";
        shop.pinned = true;
        shop.items.add(new NotesStore.Item("Olive oil", false));
        shop.items.add(new NotesStore.Item("Bread", true));
        notes.save();
        File doc = new File(c.getFilesDir(), "Budget 2027.pdf");
        try (FileOutputStream out = new FileOutputStream(doc)) {
            out.write("%PDF-1.4".getBytes());
        }
        FilesActivity.setStarred(c, doc, true);
        Recents.add(c, Recents.PDF, "Lease agreement 2026", android.net.Uri.parse("content://test/2"));
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void homeGreetsPlansAndTicksOff() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        seed(c);
        Theme.name = "Sam";
        Theme.save(c);
        HomeActivity a = start();
        View decor = a.getWindow().getDecorView();
        assertNotNull("greets by name", find(decor, ", Sam"));
        assertNotNull("today's event", find(decor, "Dentist"));
        assertNotNull("summary", find(decor, "1 event today"));
        assertNotNull("a favourite", find(decor, "Budget 2027.pdf"));
        View item = find(decor, "Olive oil");
        assertNotNull("pinned checklist item to do", item);
        HomeLayoutTest.shot(a, "home-today");
        // Ticked off from Home: saved in Notes, and gone from Today.
        ((View) item.getParent()).performClick();
        idle(1000);
        NotesStore.Note n = NotesStore.open(c).shown("", false).get(0);
        assertTrue("ticked in the note", n.items.get(0).done);
        assertTrue("gone from Today", find(a.getWindow().getDecorView(), "Olive oil") == null);
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void yourLookFollowsEverywhere() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        seed(c);
        HomeActivity a = start();
        a.openPersonalise();
        idle(800);
        assertNotNull(find(a.getWindow().getDecorView(), "Accent colour"));
        HomeLayoutTest.shot(a, "personalise");
        Theme.accent = Theme.ACCENTS[4];
        Theme.planet = Theme.NEPTUNE;
        Theme.cards = Theme.CARDS_ACCENT;
        Theme.save(c);
        a.restyle();
        a.onBackPressed();
        idle(1500);
        assertEquals(Theme.ACCENTS[4], Ui.OCHRE);
        HomeLayoutTest.shot(a, "home-neptune-sky");
        // Another screen picks it up when it starts.
        controller.pause().stop().destroy();
        Theme.accent = 0;
        Ui.OCHRE = 0;
        ActivityController<NotesActivity> notes = Robolectric.buildActivity(NotesActivity.class).setup();
        assertEquals("saved and read again", Theme.ACCENTS[4], Ui.OCHRE);
        notes.pause().stop().destroy();
        controller = null;
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void eachPlanetDraws() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        seed(c);
        Theme.planet = Theme.SATURN;
        Theme.accent = Theme.ACCENTS[7];
        Theme.cards = Theme.CARDS_GLASS;
        Theme.name = "Sam";
        Theme.save(c);
        HomeActivity a = start();
        HomeLayoutTest.shot(a, "pad8-saturn-glass");
        for (int p = 0; p < Theme.PLANETS.length; p++) {
            Theme.planet = p;
            Theme.save(c);
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888);
            Ui.Backdrop d = new Ui.Backdrop();
            d.setBounds(0, 0, 300, 200);
            d.draw(new android.graphics.Canvas(b));
            assertTrue(Theme.PLANETS[p] + " draws something", b.getPixel(150, 100) != 0);
        }
    }
}
