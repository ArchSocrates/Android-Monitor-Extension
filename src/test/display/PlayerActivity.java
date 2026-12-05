package test.display;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Tablet-side remote: full-screen preview with controls laid over it. */
public class PlayerActivity extends Activity {
    private static final int PICK_VIDEO = 1;
    private static final int PICK_SUBTITLES = 2;
    private static final int ACCENT = 0xFF4FC3F7;

    private FrameLayout stage;
    private FrameLayout controls;
    private SurfaceView surface;
    private SurfaceHolder holder;
    private TextView message;
    private TextView info;
    private TextView time;
    private TextView toggle;
    private SeekBar bar;
    private MediaPlayer preview;
    private boolean previewReady;
    private boolean previewFailed;
    private Uri previewVideo;
    private Uri currentVideo;
    /** Off by default: it is a second decoder and drifts out of step. */
    private boolean previewWanted;
    private float previewSpeed = 1;
    private long lastSync;
    private boolean dragging;

    private final Handler ticker = new Handler();
    private final Runnable tick = new Runnable() {
        public void run() {
            refresh();
            ticker.postDelayed(this, 400);
        }
    };
    private final Runnable hide = new Runnable() {
        public void run() {
            PlayerService s = PlayerService.running;
            if (s != null && s.isPlaying() && !dragging) controls.setVisibility(View.GONE);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(this);
        stage.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            public void surfaceCreated(SurfaceHolder h) { holder = h; }
            public void surfaceChanged(SurfaceHolder h, int format, int w, int height) { }
            public void surfaceDestroyed(SurfaceHolder h) { holder = null; releasePreview(); }
        });

        message = label("", 18);
        stage.addView(message, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        message.setPadding(32, 200, 32, 0);

        // Catches taps: show or hide controls, double-tap a side to skip.
        View touch = new View(this);
        final GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (controls.getVisibility() == View.VISIBLE) controls.setVisibility(View.GONE); else showControls();
                return true;
            }
            public boolean onDoubleTap(MotionEvent e) {
                boolean left = e.getX() < stage.getWidth() / 2f;
                skip(left ? -10000 : 10000);
                Toast.makeText(PlayerActivity.this, left ? "-10 seconds" : "+10 seconds", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        touch.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) { return gestures.onTouchEvent(e); }
        });
        stage.addView(touch, new FrameLayout.LayoutParams(-1, -1));

        controls = new FrameLayout(this);
        controls.setBackgroundColor(0x66000000);
        stage.addView(controls, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        info = label("", 15);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(32, 0, 0, 0);
        top.addView(info, new LinearLayout.LayoutParams(0, -1, 1));
        control(top, "Open", 18, new Runnable() { public void run() { open(); } });
        control(top, "CC", 18, new Runnable() { public void run() { subtitleMenu(); } });
        control(top, "Settings", 18, new Runnable() { public void run() { settingsMenu(); } });
        control(top, "Stop", 18, new Runnable() { public void run() {
            releasePreview();
            stopService(new Intent(PlayerActivity.this, PlayerService.class));
        } });
        controls.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout middle = new LinearLayout(this);
        control(middle, "« 10", 28, new Runnable() { public void run() { skip(-10000); } });
        toggle = control(middle, "▶", 56, new Runnable() { public void run() {
            if (PlayerService.running != null) PlayerService.running.toggle();
        } });
        control(middle, "10 »", 28, new Runnable() { public void run() { skip(10000); } });
        controls.addView(middle, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(16, 0, 16, 32);
        time = label("0:00 / 0:00", 15);
        time.setPadding(32, 0, 0, 0);
        bottom.addView(time);
        bar = new SeekBar(this);
        bar.setPadding(32, 24, 32, 24);
        bar.getProgressDrawable().setTint(ACCENT);
        bar.getThumb().setTint(ACCENT);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int position, boolean fromUser) {
                if (fromUser) time.setText(clock(position) + " / " + clock(s.getMax()));
            }
            public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            public void onStopTrackingTouch(SeekBar s) { dragging = false; jump(s.getProgress()); showControls(); }
        });
        bottom.addView(bar);
        controls.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        setContentView(stage);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 2);
        }
    }

    private TextView label(String text, int size) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        return t;
    }

    private TextView control(LinearLayout row, String text, int size, final Runnable action) {
        TextView t = label(text, size);
        t.setGravity(Gravity.CENTER);
        t.setPadding(40, 28, 40, 28);
        t.setMinWidth(140);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showControls(); action.run(); }
        });
        row.addView(t);
        return t;
    }

    private void showControls() {
        controls.setVisibility(View.VISIBLE);
        ticker.removeCallbacks(hide);
        ticker.postDelayed(hide, 4000);
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void open() {
        if (PlayerService.monitor(this) == null) {
            toast("No monitor found. Connect it and tap Mirror.");
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Turn on 'Display over other apps', come back, then tap Open again.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        pick("video/*", PICK_VIDEO);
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
            releasePreview();
            Intent i = new Intent(this, PlayerService.class);
            i.setData(data.getData());
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startService(i);
        } else if (request == PICK_SUBTITLES) {
            loadSubtitles(data.getData());
        }
    }

    private void loadSubtitles(Uri file) {
        if (PlayerService.running == null) return;
        try {
            InputStream in = getContentResolver().openInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                    if (out.size() > 5000000) throw new IllegalStateException("File is too large");
                }
            } finally {
                in.close();
            }
            Subtitles parsed = Subtitles.parse(out.toString("UTF-8"));
            if (parsed.size() == 0) {
                toast("No subtitles found. Pick an .srt or .vtt file.");
                return;
            }
            PlayerService.running.subtitles = parsed;
            toast("Subtitles on (shown on the monitor)");
        } catch (Exception e) {
            toast("Could not read subtitles: " + e.getMessage());
        }
    }

    private interface Choice { void chosen(int index); }

    private void menu(String title, String[] items, final Choice choice) {
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) { choice.chosen(which); }
                }).show();
    }

    private PlayerService service() {
        if (PlayerService.running == null || !PlayerService.running.ready) {
            toast("Open a video first");
            return null;
        }
        return PlayerService.running;
    }

    private void subtitleMenu() {
        if (service() == null) return;
        menu("Subtitles", new String[] {"Load subtitle file (.srt, .vtt)", "Off"}, new Choice() {
            public void chosen(int i) {
                if (i == 0) pick("*/*", PICK_SUBTITLES);
                else if (PlayerService.running != null) PlayerService.running.subtitles = null;
            }
        });
    }

    private void settingsMenu() {
        final PlayerService s = service();
        if (s == null) return;
        menu("Settings", new String[] {
                "Monitor resolution and refresh rate",
                "Playback speed: " + s.speed + "x",
                "Subtitle size",
                "Loop: " + (s.looping ? "on" : "off"),
                "Tablet preview: " + (previewOn(s) ? "on" : "off"),
                "Screen fit: " + PlayerService.FITS[s.screenFit]
        }, new Choice() {
            public void chosen(int i) {
                if (i == 0) modeMenu(s);
                else if (i == 1) speedMenu(s);
                else if (i == 2) sizeMenu(s);
                else if (i == 3) s.setLooping(!s.looping);
                else if (i == 5) menu("Screen fit", PlayerService.FITS, new Choice() {
                    public void chosen(int fit) { s.setScreenFit(fit); }
                });
                else {
                    previewWanted = !previewOn(s);
                    previewFailed = false;
                    if (!previewWanted) releasePreview();
                }
            }
        });
    }

    private void modeMenu(final PlayerService s) {
        Display d = s.display();
        if (d == null) return;
        final Display.Mode[] modes = d.getSupportedModes();
        String[] names = new String[modes.length];
        for (int i = 0; i < modes.length; i++) {
            names[i] = PlayerService.describe(modes[i])
                    + (modes[i].getModeId() == d.getMode().getModeId() ? "  (current)" : "");
        }
        menu("Modes your monitor offers", names, new Choice() {
            public void chosen(int i) { s.setMode(modes[i].getModeId()); }
        });
    }

    private void speedMenu(final PlayerService s) {
        final float[] speeds = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        String[] names = new String[speeds.length];
        for (int i = 0; i < speeds.length; i++) names[i] = speeds[i] + "x";
        menu("Playback speed", names, new Choice() {
            public void chosen(int i) { s.setSpeed(speeds[i]); }
        });
    }

    private void sizeMenu(final PlayerService s) {
        final int[] sizes = {4, 5, 7};
        menu("Subtitle size", new String[] {"Small", "Medium", "Large"}, new Choice() {
            public void chosen(int i) { s.setSubtitleSize(sizes[i]); }
        });
    }

    private void skip(int amount) {
        if (PlayerService.running != null) jump(PlayerService.running.position() + amount);
    }

    private void jump(int position) {
        if (PlayerService.running == null) return;
        PlayerService.running.seekTo(position);
        if (previewReady) PlayerService.seek(preview, Math.max(0, position));
        lastSync = SystemClock.elapsedRealtime();
    }

    private static String clock(int ms) {
        int s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    private boolean previewOn(PlayerService s) {
        return previewWanted;
    }

    private void refresh() {
        PlayerService s = PlayerService.running;
        if (s == null || !s.ready) {
            if (s == null) {
                releasePreview();
                currentVideo = null;
                info.setText("");
                message.setText("Tap Open to choose a video");
                time.setText("0:00 / 0:00");
                bar.setProgress(0);
                toggle.setText("▶");
                controls.setVisibility(View.VISIBLE);
            }
            return;
        }
        if (!s.video.equals(currentVideo)) {
            currentVideo = s.video;
            previewFailed = false;
            releasePreview();
            showControls();
        }
        int position = s.position();
        if (!dragging) {
            bar.setMax(s.duration());
            bar.setProgress(position);
            time.setText(clock(position) + " / " + clock(s.duration()));
        }
        toggle.setText(s.isPlaying() ? "❚❚" : "▶");
        info.setText(s.info());

        if (!previewOn(s) || previewFailed) {
            releasePreview();
            message.setText(previewFailed ? "Preview unavailable for this video"
                    : "Playing on the monitor");
            return;
        }
        message.setText("");
        if (preview == null) {
            if (holder != null) startPreview(s.video);
            return;
        }
        if (!previewReady) return;
        if (s.isPlaying() && !preview.isPlaying()) preview.start();
        if (s.isPlaying() && previewSpeed != s.speed) {
            try {
                preview.setPlaybackParams(preview.getPlaybackParams().setSpeed(s.speed));
            } catch (RuntimeException ignored) { }
            previewSpeed = s.speed;
        }
        if (!s.isPlaying() && preview.isPlaying()) preview.pause();
        long now = SystemClock.elapsedRealtime();
        if (Math.abs(preview.getCurrentPosition() - position) > 700 && now - lastSync > 2500) {
            PlayerService.seek(preview, position);
            lastSync = now;
        }
    }

    private void startPreview(Uri video) {
        try {
            surface.setVisibility(View.VISIBLE);
            previewVideo = video;
            previewSpeed = 1;
            preview = new MediaPlayer();
            preview.setDataSource(this, video);
            preview.setDisplay(holder);
            preview.setVolume(0, 0);
            preview.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer mp) {
                    previewReady = true;
                    int w = mp.getVideoWidth();
                    int h = mp.getVideoHeight();
                    if (w > 0 && h > 0) {
                        float scale = Math.min((float) stage.getWidth() / w, (float) stage.getHeight() / h);
                        surface.setLayoutParams(new FrameLayout.LayoutParams(
                                Math.round(w * scale), Math.round(h * scale), Gravity.CENTER));
                    }
                    // Starting and seeking shows a frame even while the monitor is paused.
                    mp.start();
                    if (PlayerService.running != null) PlayerService.seek(mp, PlayerService.running.position());
                }
            });
            preview.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    previewFailed = true;
                    releasePreview();
                    return true;
                }
            });
            preview.prepareAsync();
        } catch (Exception e) {
            previewFailed = true;
            releasePreview();
        }
    }

    private void releasePreview() {
        previewReady = false;
        if (preview != null) { preview.release(); preview = null; }
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ticker.post(tick);
        showControls();
    }

    @Override
    protected void onPause() {
        ticker.removeCallbacks(tick);
        ticker.removeCallbacks(hide);
        releasePreview();
        super.onPause();
    }
}
