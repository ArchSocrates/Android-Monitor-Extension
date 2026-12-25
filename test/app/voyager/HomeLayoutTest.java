package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.view.Display;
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
import org.robolectric.shadows.ShadowDisplayManager;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/**
 * Lays out the home screen at phone and tablet sizes. Checks that every tile fits on the screen
 * and that the monitor banner shows only while a monitor is connected. Saves a picture of each
 * size to build/screenshots/ to look at.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeLayoutTest {
    private ActivityController<HomeActivity> controller;
    static final java.util.List<String> TOOL_NAMES = java.util.Arrays.asList(
            "Files", "Photos", "Edit photo", "PDF", "PDF tools", "Make PDF", "Write", "Videos", "Calendar", "Notes", "Draw", "Craft");

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    private HomeActivity start() {
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        // Lets the cards' entrance animation finish.
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        return controller.get();
    }

    private static void addRecents() {
        android.content.Context c = RuntimeEnvironment.getApplication();
        Recents.add(c, Recents.WRITE, "Cover letter for the bakery job.docx", Uri.parse("content://test/1"));
        Recents.add(c, Recents.PDF, "Lease agreement 2026", Uri.parse("content://test/2"));
        ArrayList<Uri> photos = new ArrayList<>();
        photos.add(Uri.parse("content://test/3"));
        photos.add(Uri.parse("content://test/4"));
        Recents.add(c, Recents.PHOTOS, "2 photos", photos);
        Recents.add(c, Recents.VIDEOS, "Holiday (2025)", Uri.parse("content://test/5"));
    }

    /** Adds an external display that apps may present on, like a monitor over USB-C. */
    private static void connectMonitor() {
        // Type 2 is Display.TYPE_EXTERNAL (hidden in the SDK), what a USB-C or HDMI monitor reports.
        int id = ShadowDisplayManager.addDisplay("w1920dp-h1080dp-mdpi", 2);
        DisplayManager dm = RuntimeEnvironment.getApplication().getSystemService(DisplayManager.class);
        shadowOf(dm.getDisplay(id)).setFlags(Display.FLAG_PRESENTATION);
        shadowOf(dm.getDisplay(id)).setName("HP P224");
    }

    private static View find(View v, Class<?> type, ArrayList<View> out) {
        if (type.isInstance(v)) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) find(g.getChildAt(i), type, out);
        }
        return v;
    }

    /**
     * Home shows the four pinned tools; All tools shows every tool. In both, every tile lies fully
     * inside the screen's width and no two tiles overlap.
     */
    private static void assertTilesFit(HomeActivity a) throws Exception {
        assertEquals(4, countTiles(a));
        a.openAllTools();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        assertEquals("every tool has a tile", TOOL_NAMES.size(), countTiles(a));
        a.onBackPressed();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertTrue("Back closes All tools", !a.allToolsOpen());
    }

    private static int countTiles(HomeActivity a) {
        View decor = a.getWindow().getDecorView();
        int width = decor.getWidth();
        ArrayList<View> views = new ArrayList<>();
        find(decor, View.class, views);
        java.util.List<String> tools = TOOL_NAMES;
        ArrayList<Rect> tiles = new ArrayList<>();
        for (View tile : views) {
            if (tile.getContentDescription() == null || !tools.contains(tile.getContentDescription().toString()) || !tile.isShown()) continue;
            int[] at = new int[2];
            tile.getLocationOnScreen(at);
            Rect r = new Rect(at[0], at[1], at[0] + tile.getWidth(), at[1] + tile.getHeight());
            assertTrue("tile off screen: " + r + " in width " + width, r.left >= 0 && r.right <= width);
            for (Rect other : tiles) assertTrue("tiles overlap: " + r + " " + other, !Rect.intersects(r, other));
            tiles.add(r);
        }
        return tiles.size();
    }

    /** Saves the screen as shown, and the whole scrolling page (content below the fold too). */
    private static void screenshot(HomeActivity a, String name) throws Exception {
        View decor = a.getWindow().getDecorView();
        Bitmap screen = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(screen));
        save(screen, name);
        ArrayList<View> scrolls = new ArrayList<>();
        find(decor, android.widget.ScrollView.class, scrolls);
        View column = ((ViewGroup) scrolls.get(0)).getChildAt(0);
        if (column.getHeight() > decor.getHeight()) {
            Bitmap page = Bitmap.createBitmap(column.getWidth(), column.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(page);
            c.drawColor(0xFF0C0C0F);
            column.draw(c);
            save(page, name + "-full");
        }
    }

    /** Saves any screen as shown, into build/screenshots. */
    static void shot(android.app.Activity a, String name) throws Exception {
        // Lets the screen lay out what just changed and its animations finish.
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1500));
        View decor = a.getWindow().getDecorView();
        Bitmap screen = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(screen));
        save(screen, name);
    }

    private static void save(Bitmap b, String name) throws Exception {
        File dir = new File("build/screenshots");
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static boolean bannerShown(HomeActivity a) {
        ArrayList<View> texts = new ArrayList<>();
        find(a.getWindow().getDecorView(), android.widget.TextView.class, texts);
        for (View t : texts) {
            if ("Send to monitor".contentEquals(((android.widget.TextView) t).getText())) {
                View v = t;
                while (v.getParent() instanceof View) {
                    if (v.getVisibility() != View.VISIBLE) return false;
                    v = (View) v.getParent();
                }
                return true;
            }
        }
        return false;
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-port-xxhdpi")
    public void phone360Portrait() throws Exception {
        addRecents();
        HomeActivity a = start();
        assertTrue("no banner without a monitor", !bannerShown(a));
        screenshot(a, "phone-360x800");
        assertTilesFit(a);
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-port-xhdpi")
    public void smallPhonePortrait() throws Exception {
        HomeActivity a = start();
        screenshot(a, "phone-320x640-empty");
        assertTilesFit(a);
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void phone412PortraitWithMonitor() throws Exception {
        addRecents();
        connectMonitor();
        HomeActivity a = start();
        assertTrue("banner with a monitor", bannerShown(a));
        screenshot(a, "phone-412x915-monitor");
        assertTilesFit(a);
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xxhdpi")
    public void phoneLandscape() throws Exception {
        addRecents();
        HomeActivity a = start();
        screenshot(a, "phone-800x360-landscape");
        assertTilesFit(a);
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    public void tabletLandscapeWithMonitor() throws Exception {
        addRecents();
        connectMonitor();
        HomeActivity a = start();
        assertTrue("banner with a monitor", bannerShown(a));
        screenshot(a, "tablet-1280x800-monitor");
        assertTilesFit(a);
    }

    @Test
    @Config(qualifiers = "w1504dp-h1000dp-land-xhdpi")
    public void xiaomiPad8LandscapeUsesTheWholeScreen() throws Exception {
        addRecents();
        HomeActivity a = start();
        screenshot(a, "pad8-landscape");
        assertTilesFit(a);
        // Something reaches near each side of the screen: the layout is not one narrow column.
        int width = a.getResources().getDisplayMetrics().widthPixels;
        int[] reach = {width, 0};
        visit(a.getWindow().getDecorView(), v -> {
            if (!(v instanceof TextView) || v.getVisibility() != View.VISIBLE || v.getWidth() == 0) return;
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            reach[0] = Math.min(reach[0], at[0]);
            reach[1] = Math.max(reach[1], at[0] + v.getWidth());
        });
        assertTrue("left edge used: " + reach[0], reach[0] < width * 0.06);
        assertTrue("right edge used: " + reach[1], reach[1] > width * 0.94);
        assertTrue("quick actions in view", textShown(a, "New document"));
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    public void tabletPortrait() throws Exception {
        addRecents();
        HomeActivity a = start();
        screenshot(a, "tablet-800x1280");
        assertTilesFit(a);
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void bannerFollowsTheMonitor() throws Exception {
        HomeActivity a = start();
        assertTrue(!bannerShown(a));
        connectMonitor();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        assertTrue("banner appears when the monitor is plugged in", bannerShown(a));
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void plusOpensQuickActions() throws Exception {
        addRecents();
        HomeActivity a = start();
        a.openQuick();
        shot(a, "home-quick-actions");
        android.view.ViewGroup menu = a.quickMenu();
        assertTrue("the + menu is open", menu != null);
        java.util.List<String> want = java.util.Arrays.asList("New document", "New note", "New event",
                "New drawing", "Photos to PDF", "Open a file");
        assertEquals(want.size(), menu.getChildCount());
        int width = a.getWindow().getDecorView().getWidth();
        for (int i = 0; i < menu.getChildCount(); i++) {
            View pill = menu.getChildAt(i);
            assertEquals(want.get(i), pill.getContentDescription().toString());
            int[] at = new int[2];
            pill.getLocationOnScreen(at);
            assertTrue("pill on screen", at[0] >= 0 && at[0] + pill.getWidth() <= width && at[1] >= 0);
            assertEquals("pill settled", 1f, pill.getAlpha(), 0.01f);
        }
        a.onBackPressed();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertTrue("Back closes it", a.quickMenu() == null);
        assertTrue("Back doesn't leave Home", !a.isFinishing());
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    public void dotsOpenTheMenu() throws Exception {
        addRecents();
        HomeActivity a = start();
        a.openDropdown();
        shot(a, "home-menu");
        ArrayList<View> found = new ArrayList<>();
        find(a.getWindow().getDecorView(), View.class, found);
        boolean diagnostics = false;
        for (View v : found) diagnostics |= "Diagnostics".contentEquals(String.valueOf(v.getContentDescription()));
        assertTrue("Diagnostics is in the menu", diagnostics);
    }

    /** Cast to TV opens Android's own cast picker, and needs no network permission. */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    public void castToTvOpensTheSystemPicker() throws Exception {
        HomeActivity a = start();
        // A device with a cast screen: something answers the intent.
        android.content.pm.ResolveInfo info = new android.content.pm.ResolveInfo();
        info.activityInfo = new android.content.pm.ActivityInfo();
        info.activityInfo.packageName = "com.android.settings";
        info.activityInfo.name = "CastSettings";
        shadowOf(a.getPackageManager()).addResolveInfoForIntent(new android.content.Intent(android.provider.Settings.ACTION_CAST_SETTINGS), info);
        a.openDropdown();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        ArrayList<View> found = new ArrayList<>();
        find(a.getWindow().getDecorView(), View.class, found);
        View cast = null;
        for (View v : found) if ("Cast to TV".contentEquals(String.valueOf(v.getContentDescription())) && v.isShown()) cast = v;
        assertTrue("Cast to TV is in the menu", cast != null);
        tap(cast);
        android.content.Intent next = shadowOf(a).getNextStartedActivity();
        assertTrue("the cast picker opens, got " + next, next != null && android.provider.Settings.ACTION_CAST_SETTINGS.equals(next.getAction()));
        // Voyager sends nothing itself: still no internet permission.
        String[] asked = a.getPackageManager().getPackageInfo(a.getPackageName(), android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions;
        for (String p : asked == null ? new String[0] : asked) assertTrue(p, !p.equals("android.permission.INTERNET"));
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    public void pinsChooseWhatHomeShows() throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences("home", 0).edit().clear().commit();
        HomeActivity a = start();
        assertEquals(java.util.Arrays.asList("Files", "Write", "Calendar", "Notes"), a.pinnedNames());
        a.pinForTest("Draw");
        assertEquals(java.util.Arrays.asList("Draw", "Files", "Write", "Calendar"), a.pinnedNames());
        a.pinForTest("Write");
        assertEquals(java.util.Arrays.asList("Draw", "Files", "Calendar"), a.pinnedNames());
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        assertEquals(3, countTiles(a));
        a.openAllTools();
        shot(a, "home-all-tools");
    }

    static void tap(View v) {
        long t = android.os.SystemClock.uptimeMillis();
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 5, 5, 0));
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 5, 5, 0));
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
    }

    private static void visit(View v, java.util.function.Consumer<View> f) {
        f.accept(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) visit(g.getChildAt(i), f);
        }
    }

    private static boolean textShown(android.app.Activity a, String words) {
        boolean[] found = {false};
        visit(a.getWindow().getDecorView(), v -> {
            if (v instanceof TextView && v.isShown() && words.contentEquals(((TextView) v).getText())) found[0] = true;
        });
        return found[0];
    }
}
