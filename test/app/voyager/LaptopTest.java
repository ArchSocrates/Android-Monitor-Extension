package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Environment;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

/** Voyager on a laptop: the mouse wheel, Ctrl and the wheel, and right click. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LaptopTest {
    private static void idle() throws Exception {
        for (int i = 0; i < 8; i++) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
            Thread.sleep(40);
        }
    }

    private static Object get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void set(Object o, String name, Object value) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, value);
    }

    private static MotionEvent mouse(int action, float x, float y, float wheel, int buttons, int meta) {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = x;
        c.y = y;
        c.setAxisValue(MotionEvent.AXIS_VSCROLL, wheel);
        long now = SystemClock.uptimeMillis();
        return MotionEvent.obtain(now, now, action, 1, new MotionEvent.PointerProperties[] {p},
                new MotionEvent.PointerCoords[] {c}, meta, buttons, 1, 1, 0, 0, InputDevice.SOURCE_MOUSE, 0);
    }

    private static void wheel(Activity a, float x, float y, float turn, boolean ctrl) {
        a.dispatchGenericMotionEvent(mouse(MotionEvent.ACTION_SCROLL, x, y, turn, 0, ctrl ? KeyEvent.META_CTRL_ON : 0));
    }

    private static float[] middle(View v) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        return new float[] {at[0] + v.getWidth() / 2f, at[1] + v.getHeight() / 2f};
    }

    private static <T extends Activity> T start(Class<T> c) throws Exception {
        RuntimeEnvironment.setQualifiers("w1280dp-h720dp-land-mdpi");
        T a = Robolectric.buildActivity(c).setup().get();
        idle();
        return a;
    }

    @Test
    public void zoomKeepsThePointUnderThePointer() {
        Zoom z = new Zoom();
        float[] a = new float[3], b = new float[3];
        z.scale = 2;
        z.layout(1000, 600, 2000, 1500, a);
        float u = (430 - a[1]) / a[0], v = (320 - a[2]) / a[0];
        z.zoomAt(1.5f, 430, 320, 1000, 600, 2000, 1500);
        z.layout(1000, 600, 2000, 1500, b);
        assertEquals(3, z.scale, 0.001f);
        assertEquals(430, u * b[0] + b[1], 1);
        assertEquals(320, v * b[0] + b[2], 1);
        z.zoomAt(0.01f, 430, 320, 1000, 600, 2000, 1500);
        assertEquals("all the way out is centred again", 0.5f, z.fx, 0);
    }

    @Test
    public void wheelInPhotosAndPdf() throws Exception {
        PhotoActivity a = start(PhotoActivity.class);
        StageView view = (StageView) get(a, "preview");
        view.setBitmap(Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888));
        float[] m = middle(view);
        Zoom z = (Zoom) get(a, "zoom");
        wheel(a, m[0], m[1], 2, false);
        assertEquals(1.15f * 1.15f, z.scale, 0.01f);
        wheel(a, m[0], m[1], -1, true);
        assertEquals(1.15f, z.scale, 0.01f);

        PdfActivity p = start(PdfActivity.class);
        StageView page = (StageView) get(p, "preview");
        page.setBitmap(Bitmap.createBitmap(800, 1100, Bitmap.Config.ARGB_8888));
        set(p, "pageCount", 5);
        m = middle(page);
        SystemClock.sleep(1000);
        wheel(p, m[0], m[1], -1, false);
        assertEquals("the wheel turns the page", 1, get(p, "index"));
        wheel(p, m[0], m[1], -1, false);
        assertEquals("one swipe turns one page", 1, get(p, "index"));
        SystemClock.sleep(400);
        wheel(p, m[0], m[1], 1, false);
        assertEquals(0, get(p, "index"));
        page.setBitmap(Bitmap.createBitmap(800, 1100, Bitmap.Config.ARGB_8888));
        Zoom pz = (Zoom) get(p, "zoom");
        wheel(p, m[0], m[1], 6, true);
        assertTrue(pz.scale > 2);
        float fy = pz.fy;
        SystemClock.sleep(400);
        wheel(p, m[0], m[1], -1, false);
        assertTrue("a zoomed page moves down", pz.fy > fy);
        assertEquals("and stays the same page", 0, get(p, "index"));
    }

    @Test
    public void wheelInCraftWriteAndCalendar() throws Exception {
        DesignEditorActivity d = start(DesignEditorActivity.class);
        float[] m = middle(d.board);
        d.board.place();
        float px = m[0] + 90, before = (d.board.getWidth() / 2f + 90 - d.board.ox) / d.board.dw;
        wheel(d, px, m[1], 4, true);
        d.board.place();
        assertEquals(Math.pow(1.15, 4), d.board.zoom, 0.01);
        assertEquals("the point under the pointer stays", before, (d.board.getWidth() / 2f + 90 - d.board.ox) / d.board.dw, 0.005f);
        float panY = d.board.panY;
        wheel(d, px, m[1], -1, false);
        assertTrue(d.board.panY < panY);

        WriteActivity w = start(WriteActivity.class);
        View scroll = (View) get(w, "pageScroll");
        View canvas = (View) get(w, "canvas");
        int wide = ((View) get(w, "paper")).getWidth();
        m = middle(scroll);
        wheel(w, m[0], m[1], -1, true);
        wheel(w, m[0], m[1], -1, true);
        idle();
        assertTrue(((View) get(w, "paper")).getWidth() < wide);
        assertTrue(canvas.getWidth() > 0);

        CalendarViews.Timeline t = new CalendarViews.Timeline(w);
        t.layout(0, 0, 900, 500);
        t.scrollToHour(5);
        float at = (float) get(t, "scroll"), hour = (float) get(t, "hourH");
        t.onGenericMotionEvent(mouse(MotionEvent.ACTION_SCROLL, 400, 300, -1, 0, 0));
        assertEquals(at + Ui.dp(64), (float) get(t, "scroll"), 0.5f);
        t.onGenericMotionEvent(mouse(MotionEvent.ACTION_SCROLL, 400, 300, 1, 0, KeyEvent.META_CTRL_ON));
        assertEquals(hour * 1.15f, (float) get(t, "hourH"), 0.1f);
    }

    @Test
    public void rightClickDoesWhatHoldingDoes() throws Exception {
        FilesActivity.picturesInlineForTest = true;
        FilesActivity.accessForTest = true;
        File f = new File(Environment.getExternalStorageDirectory(), "Laptop note.txt");
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) { out.write('a'); }
        FilesActivity a = start(FilesActivity.class);
        View row = held(a.getWindow().getDecorView());
        assertTrue("a file is shown", row != null);
        float[] m = middle(row);
        assertFalse(a.sheetOpen());
        a.dispatchTouchEvent(mouse(MotionEvent.ACTION_DOWN, m[0], m[1], 0, MotionEvent.BUTTON_SECONDARY, 0));
        a.dispatchTouchEvent(mouse(MotionEvent.ACTION_UP, m[0], m[1], 0, 0, 0));
        idle();
        assertTrue("its menu opens, not the file", a.sheetOpen());
        assertEquals(null, shadowOf(a).getNextStartedActivity());
        FilesActivity.accessForTest = null;
    }

    /** Plugging in a keyboard or a mouse must not start a screen over: what was open would be lost. */
    @Test
    public void screensStayWhenAKeyboardIsPluggedIn() throws Exception {
        int want = android.content.pm.ActivityInfo.CONFIG_KEYBOARD | android.content.pm.ActivityInfo.CONFIG_KEYBOARD_HIDDEN
                | android.content.pm.ActivityInfo.CONFIG_NAVIGATION;
        android.content.Context c = RuntimeEnvironment.getApplication();
        for (Class<?> k : new Class<?>[] {DesignEditorActivity.class, WidgetMakerActivity.class, WidgetStyleActivity.class,
                StickerMakerActivity.class, WriteActivity.class, DrawActivity.class, PdfActivity.class, NotesActivity.class}) {
            int has = c.getPackageManager().getActivityInfo(new android.content.ComponentName(c, k), 0).configChanges;
            assertEquals(k.getSimpleName(), want, has & want);
        }
    }

    private static View held(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v.isLongClickable() && !(v instanceof android.widget.EditText) && v.getHeight() > 0) return v;
        if (v instanceof android.view.ViewGroup) {
            for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
                View h = held(((android.view.ViewGroup) v).getChildAt(i));
                if (h != null) return h;
            }
        }
        return null;
    }
}
