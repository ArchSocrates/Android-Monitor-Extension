package app.voyager;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Display;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.videolan.libvlc.MediaPlayer;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The video player. It plays on this device's own screen, or on a connected monitor with this
 * screen as the remote.
 */
public class PlayerActivity extends Activity {
    private static final int PICK_VIDEO = 1;
    private static final int PICK_SUBTITLES = 2;
    private static final long HIDE_AFTER = 3500;
    private static final long AMBIENT_EVERY = 10000;
    private static final float TIME_CELL = 3f;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;

    private FrameLayout root;
    private FrameLayout backdrop;
    private View dim;
    /** This device's own picture, when the video plays here rather than on a monitor. */
    private FrameLayout videoFrame;
    private SurfaceView videoSurface, subtitleSurface;
    private final ImageView[] frames = new ImageView[2];
    private int frameIndex;
    private FrameLayout top;
    private LinearLayout centerRow;
    private FrameLayout bottomBar;
    private LinearLayout empty;
    private GlyphIcon play;
    private LineText elapsed;
    private LineText remaining;
    private LineSeekBar seek;
    private TextView title;
    private TextView subtitle;
    private FrameLayout statsCard;
    private TextView stats;
    private FrameLayout noticeCard;
    private TextView notice;
    private FrameLayout skipBack;
    private FrameLayout skipForward;
    private FrameLayout sheetLayer;
    private View scrim;
    private FrameLayout sheet;

    private boolean controlsShown = true;
    private boolean scrubbing;
    private boolean lastPlaying;
    private Uri currentVideo;
    private String currentTitle = "";
    private final ArrayList<Page> pages = new ArrayList<>();

    // Only touched on the worker thread.
    private MediaMetadataRetriever retriever;
    private Uri retrieverVideo;

    private static final class Page {
        final String title;
        final Consumer<LinearLayout> build;
        Page(String title, Consumer<LinearLayout> build) { this.title = title; this.build = build; }
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            refresh();
            handler.postDelayed(this, 250);
        }
    };
    private final Runnable ambientTick = new Runnable() {
        public void run() {
            updateAmbient();
            handler.postDelayed(this, AMBIENT_EVERY);
        }
    };
    private final Runnable hide = () -> {
        PlayerService s = PlayerService.running;
        if (s != null && s.isPlaying() && !scrubbing && pages.isEmpty()) setControls(false);
    };
    private final Runnable hideNotice = () -> noticeCard.animate().alpha(0).translationY(Ui.dp(12))
            .setDuration(260).setInterpolator(Ui.EASE).start();

    // ---------------------------------------------------------------- layout

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Ui.init(this);
        Ui.onBack(this, this::onBack);
        prefs = getSharedPreferences("ui", MODE_PRIVATE);
        preferFastestRefresh();

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        backdrop = new FrameLayout(this);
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
        dim = new View(this);
        dim.setBackgroundColor(0x80000000);
        root.addView(dim, match());

        videoFrame = new FrameLayout(this);
        videoFrame.setBackgroundColor(Color.BLACK);
        videoSurface = new SurfaceView(this);
        videoFrame.addView(videoSurface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        subtitleSurface = new SurfaceView(this);
        subtitleSurface.setZOrderMediaOverlay(true);
        subtitleSurface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        videoFrame.addView(subtitleSurface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        videoFrame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            PlayerService s = PlayerService.running;
            if (s != null && !s.onMonitor) s.refit();
        });
        videoFrame.setVisibility(View.GONE);
        root.addView(videoFrame, match());

        root.addView(touchLayer(), match());

        empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        LineText hello = new LineText(this, Ui.dp(5), Ui.WHITE, true);
        hello.setText("OPEN A VIDEO");
        empty.addView(hello);
        GlyphIcon bigOpen = new GlyphIcon(this, GlyphIcon.OPEN, true, 0.32f);
        Ui.pressable(bigOpen, 0.9f, this::open);
        LinearLayout.LayoutParams bigParams = new LinearLayout.LayoutParams(Ui.dp(96), Ui.dp(96));
        bigParams.topMargin = Ui.dp(32);
        empty.addView(bigOpen, bigParams);
        root.addView(empty, match());

        buildTop();
        buildCenter();
        buildBottom();
        buildSkipFeedback();
        buildStats();
        buildNotice();
        buildSheetLayer();

        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 2);
        }
        // Opened from Recent files on the home screen.
        if (state == null && getIntent().getData() != null) {
            Uri video = getIntent().getData();
            handler.post(() -> { if (canPlay()) play(video); });
        }
    }

    private static FrameLayout.LayoutParams match() { return new FrameLayout.LayoutParams(-1, -1); }

    private static FrameLayout.LayoutParams at(int w, int h, int gravity) {
        return new FrameLayout.LayoutParams(w, h, gravity);
    }

    /** Lets this screen use the tablet's highest refresh rate, for the animations. */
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

    private GlyphIcon circle(int type, float iconScale, Runnable action) {
        GlyphIcon b = new GlyphIcon(this, type, true, iconScale);
        Ui.pressable(b, 0.88f, action);
        return b;
    }

    /** Two buttons on each side of a centred title: the layout mirrors itself. */
    private void buildTop() {
        top = new FrameLayout(this);
        int size = Ui.dp(52), edge = Ui.dp(28);

        // Back and Captions on the left mirror Stats and Settings on the right.
        int gap = Ui.dp(12);
        LinearLayout left = new LinearLayout(this);
        left.addView(circle(GlyphIcon.BACK, 0.5f, this::finish), new LinearLayout.LayoutParams(size, size));
        LinearLayout.LayoutParams cc = new LinearLayout.LayoutParams(size, size);
        cc.leftMargin = gap;
        left.addView(circle(GlyphIcon.CC, 0.38f, () -> { if (service() != null) openSheet(captionsPage()); }), cc);
        top.addView(left, at(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout right = new LinearLayout(this);
        right.addView(circle(GlyphIcon.STATS, 0.42f, this::toggleStats), new LinearLayout.LayoutParams(size, size));
        LinearLayout.LayoutParams gear = new LinearLayout.LayoutParams(size, size);
        gear.leftMargin = gap;
        right.addView(circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(mainPage())), gear);
        top.addView(right, at(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.VERTICAL);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(new Ui.Glass(-1, Ui.GLASS));
        pill.setPadding(Ui.dp(28), 0, Ui.dp(28), 0);
        title = text(15, Ui.WHITE, true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        subtitle = text(11, 0x99FFFFFF, false);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        pill.addView(title);
        pill.addView(subtitle);
        FrameLayout.LayoutParams pillParams = at(-2, size, Gravity.CENTER);
        int sideSpace = edge + 2 * size + gap + Ui.dp(16);
        pillParams.leftMargin = sideSpace - edge;
        pillParams.rightMargin = sideSpace - edge;
        int textRoom = getResources().getDisplayMetrics().widthPixels - 2 * sideSpace - Ui.dp(56);
        title.setMaxWidth(textRoom);
        subtitle.setMaxWidth(textRoom);
        top.addView(pill, pillParams);

        FrameLayout.LayoutParams p = at(-1, size, Gravity.TOP);
        p.topMargin = Ui.dp(28);
        p.leftMargin = edge;
        p.rightMargin = edge;
        root.addView(top, p);
    }

    private TextView text(int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    /** Stop, back 10, play, forward 10, open: equal gaps, mirror images on each side. */
    private void buildCenter() {
        centerRow = new LinearLayout(this);
        centerRow.setGravity(Gravity.CENTER);
        int outer = Ui.dp(52), small = Ui.dp(68), big = Ui.dp(96), gap = Ui.dp(40), outerGap = Ui.dp(32);
        centerRow.addView(circle(GlyphIcon.STOP, 0.4f, this::stopPlayback), new LinearLayout.LayoutParams(outer, outer));
        LinearLayout.LayoutParams back = new LinearLayout.LayoutParams(small, small);
        back.leftMargin = outerGap;
        centerRow.addView(circle(GlyphIcon.BACK10, 0.36f, () -> skip(-10000)), back);
        play = circle(GlyphIcon.PLAY, 0.3f, () -> { if (PlayerService.running != null) PlayerService.running.toggle(); });
        LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(big, big);
        mid.leftMargin = gap;
        mid.rightMargin = gap;
        centerRow.addView(play, mid);
        LinearLayout.LayoutParams forward = new LinearLayout.LayoutParams(small, small);
        forward.rightMargin = outerGap;
        centerRow.addView(circle(GlyphIcon.FWD10, 0.36f, () -> skip(10000)), forward);
        centerRow.addView(circle(GlyphIcon.OPEN, 0.42f, this::open), new LinearLayout.LayoutParams(outer, outer));
        root.addView(centerRow, at(-2, -2, Gravity.CENTER));
    }

    /** Elapsed and remaining time sit in equal-width boxes on either side of the bar. */
    private void buildBottom() {
        bottomBar = new FrameLayout(this);
        bottomBar.setBackground(new Ui.Glass(-1, Ui.GLASS));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(20), 0, Ui.dp(20), 0);
        float cell = Ui.dp(TIME_CELL);
        int timeWidth = (int) Math.ceil(LineText.widthFor("-0:00:00", cell)) + Ui.dp(8);
        elapsed = new LineText(this, cell, Ui.WHITE, false);
        remaining = new LineText(this, cell, Ui.WHITE, false);
        seek = new LineSeekBar(this);
        seek.setListener(new LineSeekBar.Listener() {
            public void onScrub(float f) {
                scrubbing = true;
                handler.removeCallbacks(hide);
                PlayerService s = PlayerService.running;
                if (s != null && s.ready) elapsed.setText(clock((int) (f * s.duration())));
            }
            public void onSeek(float f) {
                scrubbing = false;
                PlayerService s = PlayerService.running;
                if (s != null && s.ready) s.seekTo((int) (f * s.duration()));
                scheduleHide();
            }
        });
        row.addView(elapsed, new LinearLayout.LayoutParams(timeWidth, -1));
        row.addView(seek, new LinearLayout.LayoutParams(0, -1, 1));
        row.addView(remaining, new LinearLayout.LayoutParams(timeWidth, -1));
        bottomBar.addView(row, match());
        FrameLayout.LayoutParams p = at(-1, Ui.dp(64), Gravity.BOTTOM);
        p.leftMargin = p.rightMargin = p.bottomMargin = Ui.dp(28);
        root.addView(bottomBar, p);
    }

    private FrameLayout capsule(String label, int gravity) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(new Ui.Glass(-1, Ui.GLASS));
        LineText t = new LineText(this, Ui.dp(4), Ui.WHITE, false);
        t.setText(label);
        f.addView(t, at(-2, -2, Gravity.CENTER));
        f.setAlpha(0f);
        FrameLayout.LayoutParams p = at(Ui.dp(120), Ui.dp(64), gravity | Gravity.CENTER_VERTICAL);
        p.leftMargin = p.rightMargin = Ui.dp(120);
        root.addView(f, p);
        return f;
    }

    private void buildSkipFeedback() {
        skipBack = capsule("-10", Gravity.START);
        skipForward = capsule("+10", Gravity.END);
    }

    private void buildStats() {
        statsCard = new FrameLayout(this);
        statsCard.setBackground(new Ui.Glass(Ui.dp(20), Ui.DARK_GLASS));
        statsCard.setPadding(Ui.dp(20), Ui.dp(14), Ui.dp(20), Ui.dp(14));
        stats = new TextView(this);
        stats.setTextColor(Ui.WHITE);
        stats.setTextSize(11);
        stats.setTypeface(Typeface.MONOSPACE);
        stats.setMaxWidth(Ui.dp(820));
        statsCard.addView(stats);
        statsCard.setVisibility(prefs.getBoolean("stats", false) ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams p = at(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        p.topMargin = Ui.dp(100);
        p.leftMargin = p.rightMargin = Ui.dp(28);
        root.addView(statsCard, p);
    }

    private void buildNotice() {
        noticeCard = new FrameLayout(this);
        noticeCard.setBackground(new Ui.Glass(-1, Ui.DARK_GLASS));
        noticeCard.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), Ui.dp(12));
        notice = text(14, Ui.WHITE, false);
        notice.setSingleLine(false);
        noticeCard.addView(notice);
        noticeCard.setAlpha(0f);
        FrameLayout.LayoutParams p = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = Ui.dp(108);
        p.leftMargin = p.rightMargin = Ui.dp(48);
        root.addView(noticeCard, p);
    }

    private void buildSheetLayer() {
        sheetLayer = new FrameLayout(this);
        scrim = new View(this);
        scrim.setBackgroundColor(0x73000000);
        scrim.setOnClickListener(v -> closeSheet());
        sheetLayer.addView(scrim, match());
        sheet = new FrameLayout(this);
        sheet.setBackground(new Ui.Glass(Ui.dp(28), Ui.DARK_GLASS));
        sheet.setClickable(true);
        int width = Math.min(Ui.dp(560), getResources().getDisplayMetrics().widthPixels - Ui.dp(48));
        FrameLayout.LayoutParams p = at(width, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = Ui.dp(24);
        sheetLayer.addView(sheet, p);
        sheetLayer.setVisibility(View.GONE);
        root.addView(sheetLayer, match());
    }

    private View touchLayer() {
        View v = new View(this);
        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (controlsShown) setControls(false); else setControls(true);
                return true;
            }
            public boolean onDoubleTap(MotionEvent e) {
                if (PlayerService.running == null) return false;
                skip(e.getX() < v.getWidth() / 2f ? -10000 : 10000);
                return true;
            }
        });
        v.setOnTouchListener((view, e) -> gestures.onTouchEvent(e));
        return v;
    }

    // ---------------------------------------------------------------- behaviour

    private PlayerService service() {
        PlayerService s = PlayerService.running;
        if (s == null || !s.ready) {
            show("Open a video first");
            return null;
        }
        return s;
    }

    private void show(String message) {
        notice.setText(message);
        handler.removeCallbacks(hideNotice);
        noticeCard.setTranslationY(Ui.dp(12));
        noticeCard.animate().alpha(1).translationY(0).setDuration(320).setInterpolator(Ui.EASE).start();
        handler.postDelayed(hideNotice, 2800);
    }

    private void setControls(boolean showThem) {
        controlsShown = showThem;
        View[] views = {top, centerRow, bottomBar};
        float[] slide = {-Ui.dp(18), 0, Ui.dp(18)};
        for (int i = 0; i < views.length; i++) {
            final View v = views[i];
            v.animate().cancel();
            if (showThem) v.setVisibility(View.VISIBLE);
            v.animate().alpha(showThem ? 1 : 0)
                    .translationY(showThem ? 0 : slide[i])
                    .scaleX(showThem || i != 1 ? 1 : 0.9f).scaleY(showThem || i != 1 ? 1 : 0.9f)
                    .setDuration(showThem ? 340 : 260).setInterpolator(Ui.EASE)
                    .withEndAction(() -> { if (!controlsShown) v.setVisibility(View.INVISIBLE); })
                    .start();
        }
        if (showThem) scheduleHide();
    }

    private void scheduleHide() {
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, HIDE_AFTER);
    }

    private void skip(int amount) {
        PlayerService s = PlayerService.running;
        if (s == null || !s.ready) return;
        s.seekTo(s.position() + amount);
        FrameLayout f = amount < 0 ? skipBack : skipForward;
        f.animate().cancel();
        f.setScaleX(0.8f);
        f.setScaleY(0.8f);
        f.animate().alpha(1).scaleX(1).scaleY(1).setDuration(160).setInterpolator(Ui.EASE)
                .withEndAction(() -> f.animate().alpha(0).setStartDelay(380).setDuration(300).start())
                .start();
    }

    private void stopPlayback() {
        if (PlayerService.running == null) return;
        stopService(new Intent(this, PlayerService.class));
        show("Stopped");
    }

    /** Keyboard shortcuts, YouTube-style. Returns true if the key was used. */
    private boolean onShortcut(int code) {
        PlayerService s = PlayerService.running;
        switch (code) {
            case KeyEvent.KEYCODE_ESCAPE:
                if (pages.isEmpty()) return false;
                pop();
                return true;
            case KeyEvent.KEYCODE_O:
                open();
                return true;
            default:
                break;
        }
        if (s == null || !s.ready) return false;
        switch (code) {
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_K:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
                s.toggle();
                break;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (!s.isPlaying()) s.toggle();
                break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (s.isPlaying()) s.toggle();
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_J:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                skip(-10000);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_L:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                skip(10000);
                break;
            case KeyEvent.KEYCODE_S:
            case KeyEvent.KEYCODE_MEDIA_STOP:
                stopPlayback();
                break;
            case KeyEvent.KEYCODE_C:
                openSheet(captionsPage());
                break;
            default:
                return false;
        }
        if (!controlsShown) setControls(true); else scheduleHide();
        return true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // Handled before any button sees it, so Space never "clicks" a focused control.
        int code = e.getKeyCode();
        boolean arrow = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() > 0 && !arrow) return isShortcut(code);
            if (onShortcut(code)) return true;
        } else if (e.getAction() == KeyEvent.ACTION_UP && isShortcut(code)) {
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private static boolean isShortcut(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_SPACE: case KeyEvent.KEYCODE_K: case KeyEvent.KEYCODE_J: case KeyEvent.KEYCODE_L:
            case KeyEvent.KEYCODE_S: case KeyEvent.KEYCODE_C: case KeyEvent.KEYCODE_O:
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP: case KeyEvent.KEYCODE_MEDIA_REWIND: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_HEADSETHOOK:
                return true;
            default:
                return false;
        }
    }

    private void toggleStats() {
        boolean on = statsCard.getVisibility() != View.VISIBLE;
        prefs.edit().putBoolean("stats", on).apply();
        if (on) {
            statsCard.setAlpha(0);
            statsCard.setVisibility(View.VISIBLE);
            statsCard.animate().alpha(1).setDuration(260).start();
        } else {
            statsCard.animate().alpha(0).setDuration(200)
                    .withEndAction(() -> statsCard.setVisibility(View.GONE)).start();
        }
    }

    private void open() {
        if (canPlay()) pick("video/*", PICK_VIDEO);
    }

    /** True when the next video should play on the monitor: one is connected and it is chosen. */
    private boolean useMonitor() {
        return PlayerService.monitor(this) != null && prefs.getBoolean("videoOnMonitor", true);
    }

    /** Playing here always works; playing on the monitor needs permission to draw there. */
    private boolean canPlay() {
        return !useMonitor() || mayDrawOnMonitor();
    }

    private boolean mayDrawOnMonitor() {
        if (!Settings.canDrawOverlays(this)) {
            show("Turn on 'Display over other apps', then tap Open again");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return false;
        }
        return true;
    }

    private void play(Uri video) {
        Intent i = new Intent(this, PlayerService.class);
        i.setData(video);
        i.putExtra(PlayerService.ON_MONITOR, useMonitor());
        shareVideoArea();
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startService(i);
    }

    private void pick(String type, int request) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        startActivityForResult(i, request);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_VIDEO) {
            Recents.add(this, Recents.VIDEOS, displayName(data.getData()), data.getData());
            play(data.getData());
        } else if (request == PICK_SUBTITLES && PlayerService.running != null) {
            try {
                PlayerService.running.addSubtitles(data.getData());
                show("Subtitles added");
            } catch (Exception e) {
                show("Could not load subtitles: " + e.getMessage());
            }
        }
    }

    private static String clock(int ms) {
        int s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                int dot = n.lastIndexOf('.');
                if (dot > 0) n = n.substring(0, dot);
                n = n.replaceAll("\\[[^\\]]*\\]", " ").replaceAll("[._]+", " ").replaceAll("\\s+", " ").trim();
                // "Name 2025 1080p WEBRip ..." becomes "Name (2025)".
                java.util.regex.Matcher year = java.util.regex.Pattern.compile("^(.+?) \\(?((?:19|20)\\d{2})\\b").matcher(n);
                if (year.find()) n = year.group(1) + " (" + year.group(2) + ")";
                n = n.replaceAll("[\\s-]+$", "");
                return n.isEmpty() ? "Video" : n;
            }
        } catch (Exception e) {
            Ui.warn("No title for the video", e);
        }
        return "Video";
    }

    private void refresh() {
        PlayerService s = PlayerService.running;
        boolean none = s == null;
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        // Only switch between "gone" and "managed by the animations"; never cut a fade short.
        for (View v : new View[] {centerRow, bottomBar}) {
            if (none) v.setVisibility(View.GONE);
            else if (v.getVisibility() == View.GONE) v.setVisibility(controlsShown ? View.VISIBLE : View.INVISIBLE);
        }
        if (none) {
            if (currentVideo != null) {
                currentVideo = null;
                for (ImageView f : frames) f.animate().alpha(0).setDuration(600).start();
            }
            title.setText("Videos");
            subtitle.setText(useMonitor() ? "Open a video to play it on the monitor" : "Open a video to play it here");
            showLocal(false);
            if (!controlsShown) setControls(true);
            if (lastPlaying) { lastPlaying = false; play.animateMorph(0); }
            return;
        }
        showLocal(!s.onMonitor);
        if (!s.ready) return;
        if (!s.video.equals(currentVideo)) {
            currentVideo = s.video;
            currentTitle = displayName(s.video);
            updateAmbient();
            setControls(true);
        }
        title.setText(currentTitle);
        subtitle.setText(s.info());
        int pos = s.position(), dur = s.duration();
        if (!scrubbing) {
            seek.setFraction(dur > 0 ? (float) pos / dur : 0);
            elapsed.setText(clock(pos));
            remaining.setText("-" + clock(dur - pos));
        }
        boolean playing = s.isPlaying();
        // The screen stays on while a video plays on it.
        if (!s.onMonitor && playing) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (playing != lastPlaying) {
            lastPlaying = playing;
            play.animateMorph(playing ? 1 : 0);
            if (playing) scheduleHide(); else if (!controlsShown) setControls(true);
        }
        if (statsCard.getVisibility() == View.VISIBLE) stats.setText(s.stats());
    }

    // ---------------------------------------------------------------- ambient backdrop

    private boolean ambientOn() { return prefs.getBoolean("ambient", true); }

    /** Grabs one still frame near the current position and fades it in behind the glass. */
    private void updateAmbient() {
        PlayerService s = PlayerService.running;
        if (!ambientOn() || s == null || !s.ready) return;
        final Uri video = s.video;
        final long at = s.position() * 1000L;
        worker.execute(() -> {
            try {
                if (!video.equals(retrieverVideo)) {
                    releaseRetriever();
                    retriever = new MediaMetadataRetriever();
                    retriever.setDataSource(this, video);
                    retrieverVideo = video;
                }
                Bitmap b = retriever.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270);
                if (b != null) handler.post(() -> crossfade(b));
            } catch (Exception e) {
                Ui.warn("No backdrop frame", e);
                releaseRetriever();
            }
        });
    }

    private void releaseRetriever() {
        if (retriever != null) {
            try { retriever.release(); } catch (Exception e) { Ui.warn("Could not release the frame reader", e); }
            retriever = null;
            retrieverVideo = null;
        }
    }

    /** Shows this device's own picture, in place of the blurred backdrop, while the video plays here. */
    private void showLocal(boolean on) {
        int v = on ? View.VISIBLE : View.GONE;
        if (videoFrame.getVisibility() == v) return;
        videoFrame.setVisibility(v);
        backdrop.setVisibility(on ? View.GONE : View.VISIBLE);
        dim.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    /** Lends the video area to the player, for a video playing on this device. */
    private void shareVideoArea() {
        PlayerService.localFrame = videoFrame;
        PlayerService.localVideo = videoSurface;
        PlayerService.localSubtitles = subtitleSurface;
    }

    private boolean backgroundSound() { return prefs.getBoolean("backgroundSound", false); }

    /** Moves the playing video to the monitor or back to this device. */
    private void moveVideo(boolean monitor) {
        prefs.edit().putBoolean("videoOnMonitor", monitor).apply();
        PlayerService s = PlayerService.running;
        if (s == null || s.onMonitor == monitor) return;
        if (monitor && (PlayerService.monitor(this) == null || !mayDrawOnMonitor())) return;
        shareVideoArea();
        s.moveTo(monitor);
        show(monitor ? "Playing on the monitor" : "Playing on this device");
    }

    private void crossfade(Bitmap b) {
        if (!ambientOn() || PlayerService.running == null) return;
        ImageView next = frames[1 - frameIndex], current = frames[frameIndex];
        next.setImageBitmap(b);
        next.bringToFront();
        next.setAlpha(0f);
        next.animate().alpha(1).setDuration(1400).setInterpolator(Ui.EASE)
                .withEndAction(() -> current.setAlpha(0f)).start();
        frameIndex = 1 - frameIndex;
    }

    private void setAmbient(boolean on) {
        prefs.edit().putBoolean("ambient", on).apply();
        if (on) {
            updateAmbient();
        } else {
            for (ImageView f : frames) f.animate().alpha(0).setDuration(600).start();
        }
    }

    // ---------------------------------------------------------------- settings sheet

    private void openSheet(Page page) {
        pages.clear();
        pages.add(page);
        handler.removeCallbacks(hide);
        render(0);
        sheetLayer.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().alpha(1).setDuration(260).start();
        sheet.setTranslationY(Ui.dp(420));
        sheet.setAlpha(0f);
        sheet.animate().translationY(0).alpha(1).setDuration(460)
                .setInterpolator(new android.view.animation.OvershootInterpolator(0.7f)).start();
    }

    private void closeSheet() {
        pages.clear();
        scrim.animate().alpha(0).setDuration(220).start();
        sheet.animate().translationY(Ui.dp(320)).alpha(0).setDuration(260).setInterpolator(Ui.EASE)
                .withEndAction(() -> sheetLayer.setVisibility(View.GONE)).start();
        scheduleHide();
    }

    private void push(Page p) {
        pages.add(p);
        render(1);
    }

    private void pop() {
        if (pages.size() > 1) {
            pages.remove(pages.size() - 1);
            render(-1);
        } else {
            closeSheet();
        }
    }

    /** Redraws the current page, sliding it in from the side given by direction. */
    private void render(int direction) {
        if (pages.isEmpty()) return;
        Page page = pages.get(pages.size() - 1);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, Ui.dp(8), 0, Ui.dp(16));

        // Header: back button, title, and an invisible twin of the back button so the title is centred.
        FrameLayout header = new FrameLayout(this);
        int size = Ui.dp(44);
        GlyphIcon back = new GlyphIcon(this, GlyphIcon.BACK, false, 0.5f);
        Ui.pressable(back, 0.85f, this::pop);
        back.setVisibility(pages.size() > 1 ? View.VISIBLE : View.INVISIBLE);
        FrameLayout.LayoutParams backParams = at(size, size, Gravity.START | Gravity.CENTER_VERTICAL);
        backParams.leftMargin = Ui.dp(12);
        header.addView(back, backParams);
        View twin = new View(this);
        FrameLayout.LayoutParams twinParams = at(size, size, Gravity.END | Gravity.CENTER_VERTICAL);
        twinParams.rightMargin = Ui.dp(12);
        header.addView(twin, twinParams);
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

    private void refreshSheet() { render(0); }

    private void divider(LinearLayout list) {
        if (list.getChildCount() == 0) return;
        View d = new View(this);
        d.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(0.5f)));
        p.leftMargin = p.rightMargin = Ui.dp(24);
        list.addView(d, p);
    }

    private LinearLayout rowShell(LinearLayout list) {
        divider(list);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
        list.addView(r, new LinearLayout.LayoutParams(-1, Ui.dp(56)));
        return r;
    }

    private TextView label(String s, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private void row(LinearLayout list, String name, String value, Runnable action) {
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

    private void toggle(LinearLayout list, String name, boolean on, Consumer<Boolean> changed) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        GlassSwitch sw = new GlassSwitch(this, on);
        r.addView(sw);
        Ui.pressable(r, 0.97f, () -> {
            sw.toggle();
            changed.accept(sw.isOn());
        });
    }

    private void choice(LinearLayout list, String name, boolean selected, Runnable action) {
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

    private void action(LinearLayout list, String name, Runnable action) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        Ui.pressable(r, 0.97f, action);
    }

    private void danger(LinearLayout list, String name, Runnable action) {
        LinearLayout r = rowShell(list);
        r.setGravity(Gravity.CENTER);
        r.addView(label(name, Ui.RED));
        Ui.pressable(r, 0.97f, action);
    }

    private static String speed(float v) {
        return (v == (int) v ? String.valueOf((int) v) : String.valueOf(v)) + "x";
    }

    private static String trackName(MediaPlayer.TrackDescription[] tracks, int id) {
        if (tracks != null) for (MediaPlayer.TrackDescription t : tracks) if (t.id == id) return t.name;
        return "Off";
    }

    private Page mainPage() {
        return new Page("SETTINGS", list -> {
            PlayerService s = PlayerService.running;
            boolean ready = s != null && s.ready;
            if (PlayerService.monitor(this) != null) {
                boolean there = ready ? s.onMonitor : useMonitor();
                row(list, "Play on", there ? "Monitor" : "This device", () -> push(playOnPage()));
            }
            if (ready) {
                Display d = s.display();
                if (s.onMonitor) row(list, "Monitor", d == null ? "-" : PlayerService.describe(d.getMode()), () -> push(modesPage()));
                row(list, "Playback speed", speed(s.speed), () -> push(speedPage()));
                row(list, "Captions", trackName(s.subtitleTracks(), s.subtitleTrack()), () -> push(captionsPage()));
                row(list, "Audio track", trackName(s.audioTracks(), s.audioTrack()), () -> push(audioPage()));
                row(list, "Audio delay", delayName(s.audioDelayMs()), () -> push(audioDelayPage()));
                row(list, "Screen fit", PlayerService.FITS[s.screenFit].split(" ")[0], () -> push(fitPage()));
                toggle(list, "Loop video", s.looping, s::setLooping);
            }
            toggle(list, "Keep the sound playing when you leave", backgroundSound(),
                    on -> prefs.edit().putBoolean("backgroundSound", on).apply());
            toggle(list, "Ambient backdrop", ambientOn(), this::setAmbient);
            toggle(list, "Stats", statsCard.getVisibility() == View.VISIBLE, on -> toggleStats());
            if (ready) {
                row(list, "Diagnostics", "", () -> push(diagnosticsPage()));
                danger(list, "Stop playback", () -> {
                    stopPlayback();
                    closeSheet();
                });
            }
        });
    }

    private Page playOnPage() {
        return new Page("PLAY ON", list -> {
            PlayerService s = PlayerService.running;
            boolean there = s != null && s.ready ? s.onMonitor : useMonitor();
            choice(list, "This device", !there, () -> moveVideo(false));
            choice(list, "Monitor", there, () -> moveVideo(true));
        });
    }

    private Page modesPage() {
        return new Page("MONITOR", list -> {
            PlayerService s = PlayerService.running;
            Display d = s == null ? null : s.display();
            if (d == null) return;
            int current = s.modeId();
            for (Display.Mode m : d.getSupportedModes()) {
                choice(list, PlayerService.describe(m), m.getModeId() == current, () -> s.setMode(m.getModeId()));
            }
        });
    }

    private static String delayName(int ms) { return (ms > 0 ? "+" : "") + ms + " ms"; }

    /**
     * Lines the sound up with the picture. On a cast screen the TV often shows the picture a little
     * after the sound: move the sound later (plus) until the voices match the lips.
     */
    private Page audioDelayPage() {
        return new Page("AUDIO DELAY", list -> {
            PlayerService s = PlayerService.running;
            if (s == null) return;
            TextView now = label(delayName(s.audioDelayMs()), Ui.WHITE);
            now.setGravity(Gravity.CENTER);
            now.setTextSize(22);
            list.addView(now, new LinearLayout.LayoutParams(-1, Ui.dp(56)));
            int[] steps = {1000, 500, 100, 50, -50, -100, -500, -1000};
            for (int step : steps) {
                action(list, step > 0 ? "Sound later  +" + step + " ms" : "Sound earlier  \u2212" + -step + " ms", () -> {
                    s.setAudioDelayMs(s.audioDelayMs() + step);
                    refreshSheet();
                });
            }
            action(list, "Back to 0", () -> {
                s.setAudioDelayMs(0);
                refreshSheet();
            });
        });
    }

    private Page speedPage() {
        return new Page("SPEED", list -> {
            PlayerService s = PlayerService.running;
            if (s == null) return;
            for (float v : new float[] {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f}) {
                choice(list, v == 1 ? "Normal" : speed(v), s.speed == v, () -> s.setSpeed(v));
            }
        });
    }

    private Page tracksPage(String heading, boolean audio) {
        return new Page(heading, list -> {
            PlayerService s = PlayerService.running;
            if (s == null) return;
            MediaPlayer.TrackDescription[] tracks = audio ? s.audioTracks() : s.subtitleTracks();
            int current = audio ? s.audioTrack() : s.subtitleTrack();
            if (tracks != null) {
                for (MediaPlayer.TrackDescription t : tracks) {
                    choice(list, t.name, t.id == current, () -> {
                        if (audio) s.setAudioTrack(t.id); else s.setSubtitleTrack(t.id);
                    });
                }
            }
            if (!audio) row(list, "Load subtitle file", ".srt  .vtt", () -> pick("*/*", PICK_SUBTITLES));
        });
    }

    private Page captionsPage() { return tracksPage("CAPTIONS", false); }

    private Page audioPage() { return tracksPage("AUDIO", true); }

    private Page fitPage() {
        return new Page("SCREEN FIT", list -> {
            PlayerService s = PlayerService.running;
            if (s == null) return;
            for (int i = 0; i < PlayerService.FITS.length; i++) {
                final int fit = i;
                choice(list, PlayerService.FITS[i], s.screenFit == i, () -> s.setScreenFit(fit));
            }
        });
    }

    private Page diagnosticsPage() {
        return new Page("DIAGNOSTICS", list -> {
            PlayerService s = PlayerService.running;
            if (s == null) return;
            for (int i = 0; i < PlayerService.TESTS.length; i++) {
                final int test = i;
                toggle(list, PlayerService.TESTS[i], s.test(i), on -> s.setTest(test, on));
            }
            danger(list, "Turn all off", () -> {
                s.resetTests();
                refreshSheet();
            });
        });
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            Ui.immersive(getWindow());
        }
    }

    /** Back closes the top sheet first, then leaves the screen. */
    protected void onBack() {
        if (!pages.isEmpty()) pop(); else Ui.leave(this);
    }

    @Override
    @SuppressWarnings("deprecation") // Android 12 and older; newer versions use Ui.onBack.
    public void onBackPressed() { onBack(); }

    @Override
    protected void onStart() {
        super.onStart();
        shareVideoArea();
        PlayerService s = PlayerService.running;
        if (s != null && !s.onMonitor) s.attachLocal(videoFrame, videoSurface, subtitleSurface);
    }

    @Override
    protected void onStop() {
        PlayerService s = PlayerService.running;
        if (s != null && !s.onMonitor) {
            // Playing here and leaving the screen: pause, unless the sound should go on.
            if (s.isPlaying() && !backgroundSound()) s.toggle();
            s.detachLocal();
        }
        if (PlayerService.localFrame == videoFrame) {
            PlayerService.localFrame = null;
            PlayerService.localVideo = PlayerService.localSubtitles = null;
        }
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
        handler.postDelayed(ambientTick, AMBIENT_EVERY);
        setControls(true);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(ambientTick);
        handler.removeCallbacks(hide);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        worker.execute(this::releaseRetriever);
        worker.shutdown();
        super.onDestroy();
    }
}
