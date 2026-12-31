package app.voyager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The shared look of every screen: blurred backdrop, mirrored top bar, the five-button row,
 * notices and the glass settings sheet. Screens add their own views between the backdrop
 * and finishLayout(), which puts notices and the sheet on top.
 */
public abstract class GlassActivity extends Activity {
    protected final Handler handler = new Handler(Looper.getMainLooper());
    protected final ExecutorService worker = Executors.newSingleThreadExecutor();
    protected FrameLayout root;
    protected TextView title;
    protected TextView subtitle;
    protected boolean controlsShown = true;
    protected final ArrayList<Page> pages = new ArrayList<>();

    private final ImageView[] frames = new ImageView[2];
    private int frameIndex;
    private FrameLayout noticeCard;
    private TextView notice;
    private FrameLayout sheetLayer;
    private FrameLayout sheet;
    private View scrim;
    private View[] fading = new View[0];
    private float[] slides = new float[0];

    protected static final class Page {
        final String title;
        final Consumer<LinearLayout> build;
        Page(String title, Consumer<LinearLayout> build) {
            this.title = title;
            this.build = build;
        }
    }

    private final Runnable hideNotice = () -> noticeCard.animate().alpha(0).translationY(Ui.dp(12))
            .setDuration(260).setInterpolator(Ui.EASE).start();
    private final Runnable autoHide = () -> {
        if (pages.isEmpty() && canAutoHide()) setControls(false);
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.init(this);
        Ui.onBack(this, this::onBack);
        preferFastestRefresh();
        root = new FrameLayout(this);
        root.setBackground(new Ui.Backdrop());
        FrameLayout backdrop = new FrameLayout(this);
        for (int i = 0; i < 2; i++) {
            frames[i] = new ImageView(this);
            frames[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
            frames[i].setAlpha(0f);
            backdrop.addView(frames[i], match());
        }
        if (Build.VERSION.SDK_INT >= 31) {
            backdrop.setRenderEffect(RenderEffect.createBlurEffect(Ui.dp(36), Ui.dp(36), Shader.TileMode.CLAMP));
        }
        root.addView(backdrop, match());
        View dim = new View(this);
        dim.setBackgroundColor(0x80000000);
        root.addView(dim, match());
        setContentView(root);
    }

    /** Adds the notice and settings layers above everything the screen added. */
    protected void finishLayout() {
        noticeCard = new FrameLayout(this);
        noticeCard.setBackground(new Ui.Glass(-1, Ui.DARK_GLASS));
        noticeCard.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), Ui.dp(12));
        notice = text(14, Ui.WHITE, false);
        notice.setSingleLine(false);
        noticeCard.addView(notice);
        noticeCard.setAlpha(0f);
        FrameLayout.LayoutParams p = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = Ui.dp(120);
        p.leftMargin = p.rightMargin = Ui.dp(48);
        root.addView(noticeCard, p);

        sheetLayer = new FrameLayout(this);
        scrim = new View(this);
        scrim.setBackgroundColor(0x73000000);
        scrim.setOnClickListener(v -> closeSheet());
        sheetLayer.addView(scrim, match());
        sheet = new FrameLayout(this);
        sheet.setBackground(new Ui.Glass(Ui.dp(28), Ui.DARK_GLASS));
        sheet.setClickable(true);
        int width = Math.min(Ui.dp(560), getResources().getDisplayMetrics().widthPixels - Ui.dp(48));
        FrameLayout.LayoutParams s = at(width, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        s.bottomMargin = Ui.dp(24);
        sheetLayer.addView(sheet, s);
        sheetLayer.setVisibility(View.GONE);
        root.addView(sheetLayer, match());
    }

    // ---------------------------------------------------------------- building blocks

    protected static FrameLayout.LayoutParams match() { return new FrameLayout.LayoutParams(-1, -1); }

    protected static FrameLayout.LayoutParams at(int w, int h, int gravity) {
        return new FrameLayout.LayoutParams(w, h, gravity);
    }

    protected GlyphIcon circle(int type, float iconScale, Runnable action) {
        GlyphIcon b = new GlyphIcon(this, type, true, iconScale);
        Ui.pressable(b, 0.88f, action);
        return b;
    }

    /** A glass circle with a short label, for toolbar buttons like H1 or B. */
    protected FrameLayout labelCircle(String label, Runnable action) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(new Ui.Glass(-1, Ui.GLASS));
        LineText t = new LineText(this, Ui.dp(2.6f), Ui.WHITE, false);
        t.setText(label);
        f.addView(t, at(-2, -2, Gravity.CENTER));
        Ui.pressable(f, 0.88f, action);
        return f;
    }

    protected TextView text(int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    /** One circle on each side and a title capsule (or the given centre view) between them. */
    protected FrameLayout topBar(View left, View right, View centre) {
        FrameLayout top = new FrameLayout(this);
        int size = Ui.dp(52), edge = Ui.dp(28);
        top.addView(left, at(size, size, Gravity.START | Gravity.CENTER_VERTICAL));
        top.addView(right, at(size, size, Gravity.END | Gravity.CENTER_VERTICAL));
        int sideSpace = size + Ui.dp(16);
        if (centre == null) {
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.VERTICAL);
            pill.setGravity(Gravity.CENTER);
            pill.setBackground(new Ui.Glass(-1, Ui.GLASS));
            pill.setPadding(Ui.dp(28), 0, Ui.dp(28), 0);
            title = text(15, Ui.WHITE, true);
            subtitle = text(11, 0x99FFFFFF, false);
            int room = getResources().getDisplayMetrics().widthPixels - 2 * (edge + sideSpace) - Ui.dp(56);
            title.setMaxWidth(room);
            subtitle.setMaxWidth(room);
            // Wrapped, not stretched: a longer title later widens the capsule.
            pill.addView(title, new LinearLayout.LayoutParams(-2, -2));
            pill.addView(subtitle, new LinearLayout.LayoutParams(-2, -2));
            centre = pill;
            FrameLayout.LayoutParams cp = at(-2, size, Gravity.CENTER);
            cp.leftMargin = cp.rightMargin = sideSpace;
            top.addView(centre, cp);
        } else {
            FrameLayout.LayoutParams cp = at(-2, -2, Gravity.CENTER);
            cp.leftMargin = cp.rightMargin = sideSpace;
            top.addView(centre, cp);
        }
        FrameLayout.LayoutParams p = at(-1, Math.max(size, Ui.dp(52)), Gravity.TOP);
        p.topMargin = Ui.dp(28);
        p.leftMargin = p.rightMargin = edge;
        root.addView(top, p);
        return top;
    }

    /** The five-button row: small outer pair, medium inner pair, large middle, mirrored. */
    protected LinearLayout fiveRow(View outerLeft, View innerLeft, View middle, View innerRight, View outerRight) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        int outer = Ui.dp(52), inner = Ui.dp(68), big = Ui.dp(88), gap = Ui.dp(36), outerGap = Ui.dp(28);
        row.addView(outerLeft, new LinearLayout.LayoutParams(outer, outer));
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(inner, inner);
        a.leftMargin = outerGap;
        row.addView(innerLeft, a);
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(big, big);
        m.leftMargin = m.rightMargin = gap;
        row.addView(middle, m);
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(inner, inner);
        b.rightMargin = outerGap;
        row.addView(innerRight, b);
        row.addView(outerRight, new LinearLayout.LayoutParams(outer, outer));
        return row;
    }

    /** A centred message with a big glass button under it, for empty screens. */
    protected LinearLayout emptyState(String message, int icon, Runnable action) {
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        LineText hello = new LineText(this, Ui.dp(5), Ui.WHITE, true);
        hello.setText(message);
        empty.addView(hello);
        GlyphIcon big = new GlyphIcon(this, icon, true, 0.34f);
        Ui.pressable(big, 0.9f, action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(96), Ui.dp(96));
        p.topMargin = Ui.dp(32);
        empty.addView(big, p);
        root.addView(empty, match());
        return empty;
    }

    // ---------------------------------------------------------------- behaviour

    /** Views that fade out together: top slides up, bottom slides down, others shrink. */
    protected void setFading(View[] views, float[] slide) {
        fading = views;
        slides = slide;
    }

    protected boolean canAutoHide() { return false; }

    protected void setControls(boolean showThem) {
        controlsShown = showThem;
        for (int i = 0; i < fading.length; i++) {
            final View v = fading[i];
            final boolean shrink = slides[i] == 0;
            v.animate().cancel();
            if (showThem) v.setVisibility(View.VISIBLE);
            v.animate().alpha(showThem ? 1 : 0).translationY(showThem ? 0 : slides[i])
                    .scaleX(showThem || !shrink ? 1 : 0.92f).scaleY(showThem || !shrink ? 1 : 0.92f)
                    .setDuration(showThem ? 340 : 260).setInterpolator(Ui.EASE)
                    .withEndAction(() -> { if (!controlsShown) v.setVisibility(View.INVISIBLE); })
                    .start();
        }
        if (showThem) scheduleHide();
    }

    protected void scheduleHide() {
        handler.removeCallbacks(autoHide);
        handler.postDelayed(autoHide, 3500);
    }

    protected void wake() {
        if (!controlsShown) setControls(true); else scheduleHide();
    }

    protected void show(String message) {
        notice.setText(message);
        handler.removeCallbacks(hideNotice);
        noticeCard.setTranslationY(Ui.dp(12));
        noticeCard.animate().alpha(1).translationY(0).setDuration(320).setInterpolator(Ui.EASE).start();
        handler.postDelayed(hideNotice, 2800);
    }

    /** Fades a new picture into the blurred background. */
    protected void setBackdrop(Bitmap b) {
        ImageView next = frames[1 - frameIndex], current = frames[frameIndex];
        next.setImageBitmap(b);
        next.bringToFront();
        next.setAlpha(0f);
        next.animate().alpha(1).setDuration(1200).setInterpolator(Ui.EASE)
                .withEndAction(() -> current.setAlpha(0f)).start();
        frameIndex = 1 - frameIndex;
    }

    protected void clearBackdrop() {
        for (ImageView f : frames) f.animate().alpha(0).setDuration(600).start();
    }

    /**
     * Opens Android's own wireless display picker, where a TV that supports casting (Miracast,
     * Smart View, Cast) can be chosen. Once it connects, it is a monitor like one on a cable, and
     * the tools put their content on it. Nothing is sent by Voyager itself, so it needs no
     * network permission. Returns false if this device has no such screen.
     */
    protected boolean castToTv() {
        String[] actions = {Settings.ACTION_CAST_SETTINGS, "android.settings.WIFI_DISPLAY_SETTINGS"};
        for (String action : actions) {
            try {
                startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (RuntimeException e) {
                // Not on this device: try the next one.
            }
        }
        show("Open Cast, Smart View or Screen mirroring from the quick settings and choose the TV");
        return false;
    }

    /** True when a monitor is connected and the app may draw on it; otherwise explains why not. */
    protected boolean ensureMonitor() {
        if (PlayerService.monitor(this) == null) {
            // Like VLC's cast button: with nothing connected, offer the TVs that can be cast to.
            show("No monitor found. Choose a TV to cast to, or connect a cable.");
            castToTv();
            return false;
        }
        if (!Settings.canDrawOverlays(this)) {
            show("Turn on 'Display over other apps', then try again");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return false;
        }
        return true;
    }

    /**
     * True when a screen should put its content on the monitor without being asked: a monitor is
     * connected, the app may draw on it and Send to monitor is on. Never shows a message, so a
     * phone without a monitor is not interrupted.
     */
    protected boolean autoMonitor() {
        return Ui.sendToMonitor(this) && PlayerService.monitor(this) != null && Settings.canDrawOverlays(this);
    }

    /** Size of the monitor in pixels, or of the tablet if no monitor is connected. */
    protected int[] monitorSize() {
        Display d = PlayerService.monitor(this);
        if (d == null) d = getWindowManager().getDefaultDisplay();
        Display.Mode m = d.getMode();
        return new int[] {m.getPhysicalWidth(), m.getPhysicalHeight()};
    }

    private void preferFastestRefresh() {
        Display d = getWindowManager().getDefaultDisplay();
        Display.Mode current = d.getMode(), best = current;
        for (Display.Mode m : d.getSupportedModes()) {
            if (m.getPhysicalWidth() == current.getPhysicalWidth()
                    && m.getPhysicalHeight() == current.getPhysicalHeight()
                    && m.getRefreshRate() > best.getRefreshRate()) best = m;
        }
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.preferredDisplayModeId = best.getModeId();
        getWindow().setAttributes(p);
    }

    // ---------------------------------------------------------------- settings sheet

    protected void openSheet(Page page) {
        pages.clear();
        pages.add(page);
        handler.removeCallbacks(autoHide);
        render(0);
        sheetLayer.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().alpha(1).setDuration(260).start();
        sheet.setTranslationY(Ui.dp(420));
        sheet.setAlpha(0f);
        sheet.animate().translationY(0).alpha(1).setDuration(460)
                .setInterpolator(new android.view.animation.OvershootInterpolator(0.7f)).start();
    }

    protected void closeSheet() {
        pages.clear();
        scrim.animate().alpha(0).setDuration(220).start();
        sheet.animate().translationY(Ui.dp(320)).alpha(0).setDuration(260).setInterpolator(Ui.EASE)
                .withEndAction(() -> sheetLayer.setVisibility(View.GONE)).start();
        scheduleHide();
    }

    protected void push(Page p) {
        pages.add(p);
        render(1);
    }

    protected void pop() {
        if (pages.size() > 1) {
            pages.remove(pages.size() - 1);
            render(-1);
        } else {
            closeSheet();
        }
    }

    protected void refreshSheet() { render(0); }

    /** Whether a sheet is open (for tests). */
    boolean sheetOpen() { return !pages.isEmpty(); }

    private void render(int direction) {
        if (pages.isEmpty()) return;
        Page page = pages.get(pages.size() - 1);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, Ui.dp(8), 0, Ui.dp(16));
        FrameLayout header = new FrameLayout(this);
        int size = Ui.dp(44);
        GlyphIcon back = new GlyphIcon(this, GlyphIcon.BACK, false, 0.5f);
        Ui.pressable(back, 0.85f, this::pop);
        back.setVisibility(pages.size() > 1 ? View.VISIBLE : View.INVISIBLE);
        FrameLayout.LayoutParams bp = at(size, size, Gravity.START | Gravity.CENTER_VERTICAL);
        bp.leftMargin = Ui.dp(12);
        header.addView(back, bp);
        View twin = new View(this);
        FrameLayout.LayoutParams tp = at(size, size, Gravity.END | Gravity.CENTER_VERTICAL);
        tp.rightMargin = Ui.dp(12);
        header.addView(twin, tp);
        LineText heading = new LineText(this, Ui.dp(3), Ui.WHITE, false);
        heading.setText(page.title);
        header.addView(heading, at(-2, -2, Gravity.CENTER));
        content.addView(header, new LinearLayout.LayoutParams(-1, Ui.dp(60)));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        page.build.accept(list);
        final int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * 0.62f);
        ScrollView scroll = new ScrollView(this) {
            @Override
            protected void onMeasure(int w, int h) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(list);
        content.addView(scroll);
        View old = sheet.getChildCount() > 0 ? sheet.getChildAt(0) : null;
        sheet.addView(content, at(-1, -2, Gravity.BOTTOM));
        if (old != null) {
            if (direction == 0) {
                sheet.removeView(old);
            } else {
                old.animate().alpha(0).translationX(-direction * Ui.dp(32)).setDuration(200)
                        .withEndAction(() -> sheet.removeView(old)).start();
                content.setAlpha(0f);
                content.setTranslationX(direction * Ui.dp(32));
                content.animate().alpha(1).translationX(0).setDuration(320).setInterpolator(Ui.EASE).start();
            }
        }
    }

    private void divider(LinearLayout list) {
        if (list.getChildCount() == 0) return;
        View d = new View(this);
        d.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(0.5f)));
        p.leftMargin = p.rightMargin = Ui.dp(24);
        list.addView(d, p);
    }

    protected LinearLayout rowShell(LinearLayout list) {
        divider(list);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
        list.addView(r, new LinearLayout.LayoutParams(-1, Ui.dp(56)));
        return r;
    }

    protected TextView label(String s, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    protected void row(LinearLayout list, String name, String value, Runnable action) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = label(value, 0x99FFFFFF);
        v.setTextSize(15);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
        vp.leftMargin = Ui.dp(16);
        r.addView(v, vp);
        r.addView(new GlyphIcon(this, GlyphIcon.NEXT, false, 0.55f), new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        Ui.pressable(r, 0.97f, action);
    }

    protected void toggle(LinearLayout list, String name, boolean on, Consumer<Boolean> changed) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        GlassSwitch sw = new GlassSwitch(this, on);
        r.addView(sw);
        Ui.pressable(r, 0.97f, () -> {
            sw.toggle();
            changed.accept(sw.isOn());
        });
    }

    protected void choice(LinearLayout list, String name, boolean selected, Runnable action) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, selected ? Ui.WHITE : 0xCCFFFFFF), new LinearLayout.LayoutParams(0, -2, 1));
        GlyphIcon check = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.6f);
        check.setColor(Ui.RED);
        check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        r.addView(check, new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        Ui.pressable(r, 0.97f, () -> {
            action.run();
            pop();
        });
    }

    protected void action(LinearLayout list, String name, Runnable action) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        Ui.pressable(r, 0.97f, action);
    }

    protected void danger(LinearLayout list, String name, Runnable action) {
        LinearLayout r = rowShell(list);
        r.setGravity(Gravity.CENTER);
        r.addView(label(name, Ui.RED));
        Ui.pressable(r, 0.97f, action);
    }

    // ---------------------------------------------------------------- keys and lifecycle

    // ---------------------------------------------------------------- mouse

    /** A right click that opened something: the rest of that click is not a tap. */
    private boolean rightClick;

    /** With a mouse, a right click does what touching and holding does. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            rightClick = false;
            if (e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE && e.isButtonPressed(MotionEvent.BUTTON_SECONDARY)) {
                View held = heldAt(getWindow().getDecorView(), e.getX(), e.getY());
                rightClick = held != null && held.performLongClick();
            }
        }
        if (!rightClick) return super.dispatchTouchEvent(e);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) rightClick = false;
        return true;
    }

    /** The view at this point that does something when held. Text fields keep Android's own right-click menu. */
    private static View heldAt(View v, float x, float y) {
        View hit = topAt(v, x, y);
        while (hit != null && !hit.isLongClickable()) hit = hit.getParent() instanceof View ? (View) hit.getParent() : null;
        return hit instanceof EditText ? null : hit;
    }

    /** The topmost view here that takes touches. */
    private static View topAt(View v, float x, float y) {
        if (v.getVisibility() != View.VISIBLE || x < 0 || y < 0 || x >= v.getWidth() || y >= v.getHeight()) return null;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View c = g.getChildAt(i);
                float[] p = {x + g.getScrollX() - c.getLeft(), y + g.getScrollY() - c.getTop()};
                Matrix back = new Matrix();
                if (!c.getMatrix().isIdentity() && c.getMatrix().invert(back)) back.mapPoints(p);
                View hit = topAt(c, p[0], p[1]);
                if (hit != null) return hit;
            }
        }
        return v.isClickable() || v.isLongClickable() ? v : null;
    }

    /** Ctrl and the wheel zoom; the wheel alone scrolls lists, and does what the screen says elsewhere. */
    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_SCROLL || !pages.isEmpty()) return super.dispatchGenericMotionEvent(e);
        float turn = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
        boolean ctrl = (e.getMetaState() & KeyEvent.META_CTRL_ON) != 0;
        if (ctrl && turn != 0 && onWheelZoom((float) Math.pow(1.15, turn), e)) return true;
        return super.dispatchGenericMotionEvent(e) || !ctrl && onWheel(turn, e.getAxisValue(MotionEvent.AXIS_HSCROLL), e);
    }

    /** Ctrl and the wheel: zoom by this much around the pointer. True if this screen zooms. */
    protected boolean onWheelZoom(float factor, MotionEvent e) { return false; }

    /** The wheel over something that doesn't scroll by itself: down and right are negative and positive, as Android has them. */
    protected boolean onWheel(float down, float across, MotionEvent e) { return false; }

    /** Where the pointer is inside this view, or null when it is outside. */
    protected static PointF inside(View v, MotionEvent e) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        float x = e.getX() - at[0], y = e.getY() - at[1];
        return x < 0 || y < 0 || x >= v.getWidth() || y >= v.getHeight() ? null : new PointF(x, y);
    }

    /** Screens handle their shortcuts here; return true for keys they use (down and up). */
    protected boolean onKey(KeyEvent e) { return false; }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_ESCAPE && !pages.isEmpty()) {
            if (e.getAction() == KeyEvent.ACTION_UP) pop();
            return true;
        }
        if (pages.isEmpty() && onKey(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    /** Back closes the top sheet first, then leaves the screen. */
    protected void onBack() {
        if (!pages.isEmpty()) pop(); else Ui.leave(this);
    }

    @Override
    @SuppressWarnings("deprecation") // Android 12 and older; newer versions use Ui.onBack.
    public void onBackPressed() { onBack(); }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            Ui.immersive(getWindow());
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        worker.shutdown();
        super.onDestroy();
    }
}
