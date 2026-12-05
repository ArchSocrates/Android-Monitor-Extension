package test.display;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.Display;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.videolan.libvlc.MediaPlayer;

/** Tablet-side remote for the video on the monitor. */
public class PlayerActivity extends Activity {
    private static final int PICK_VIDEO = 1;
    private static final int PICK_SUBTITLES = 2;
    private static final int ACCENT = 0xFF4FC3F7;

    private FrameLayout stage;
    private FrameLayout controls;
    private TextView message;
    private TextView info;
    private TextView stats;
    private TextView time;
    private TextView toggle;
    private SeekBar bar;
    private Uri currentVideo;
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

        stats = label("", 13);
        stats.setTypeface(android.graphics.Typeface.MONOSPACE);
        stats.setBackgroundColor(0xCC000000);
        stats.setPadding(24, 16, 24, 16);
        stats.setVisibility(View.GONE);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        corner.topMargin = 140;
        corner.leftMargin = 24;
        stage.addView(stats, corner);

        controls = new FrameLayout(this);
        controls.setBackgroundColor(0x66000000);
        stage.addView(controls, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        info = label("", 15);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(32, 0, 0, 0);
        top.addView(info, new LinearLayout.LayoutParams(0, -1, 1));
        control(top, "Open", 18, new Runnable() { public void run() { open(); } });
        control(top, "Stats", 18, new Runnable() { public void run() {
            stats.setVisibility(stats.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        } });
        control(top, "CC", 18, new Runnable() { public void run() { subtitleMenu(); } });
        control(top, "Settings", 18, new Runnable() { public void run() { settingsMenu(); } });
        control(top, "Stop", 18, new Runnable() { public void run() {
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
            PlayerService.running.addSubtitles(file);
            toast("Subtitles added");
        } catch (Exception e) {
            toast("Could not load subtitles: " + e.getMessage());
        }
    }

    private void trackMenu(String title, final MediaPlayer.TrackDescription[] tracks, final boolean audio,
            final boolean offerFile) {
        int count = tracks == null ? 0 : tracks.length;
        final String[] names = new String[count + (offerFile ? 1 : 0)];
        for (int i = 0; i < count; i++) names[i] = tracks[i].name;
        if (offerFile) names[count] = "Load subtitle file (.srt, .vtt)";
        if (names.length == 0) { toast("No tracks found"); return; }
        menu(title, names, new Choice() {
            public void chosen(int i) {
                PlayerService s = PlayerService.running;
                if (offerFile && i == names.length - 1) pick("*/*", PICK_SUBTITLES);
                else if (s != null && audio) s.setAudioTrack(tracks[i].id);
                else if (s != null) s.setSubtitleTrack(tracks[i].id);
            }
        });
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
        PlayerService s = service();
        if (s != null) trackMenu("Subtitles", s.subtitleTracks(), false, true);
    }

    private void settingsMenu() {
        final PlayerService s = service();
        if (s == null) return;
        menu("Settings", new String[] {
                "Monitor resolution and refresh rate",
                "Playback speed: " + s.speed + "x",
                "Screen fit: " + PlayerService.FITS[s.screenFit],
                "Audio track",
                "Loop: " + (s.looping ? "on" : "off"),
                "Diagnostics (stutter tests)"
        }, new Choice() {
            public void chosen(int i) {
                if (i == 0) modeMenu(s);
                else if (i == 1) speedMenu(s);
                else if (i == 2) menu("Screen fit", PlayerService.FITS, new Choice() {
                    public void chosen(int fit) { s.setScreenFit(fit); }
                });
                else if (i == 3) trackMenu("Audio track", s.audioTracks(), true, false);
                else if (i == 4) s.setLooping(!s.looping);
                else diagnosticsMenu(s);
            }
        });
    }

    private void diagnosticsMenu(final PlayerService s) {
        final int n = PlayerService.TESTS.length;
        String[] names = new String[n + 1];
        for (int i = 0; i < n; i++) names[i] = (s.test(i) ? "[ON]  " : "[off] ") + PlayerService.TESTS[i];
        names[n] = "Turn all off (v1.6 behaviour)";
        menu("Change one at a time. Playback restarts.", names, new Choice() {
            public void chosen(int i) {
                if (i == n) s.resetTests(); else s.setTest(i, !s.test(i));
                stats.setVisibility(View.VISIBLE);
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

    private void skip(int amount) {
        if (PlayerService.running != null) jump(PlayerService.running.position() + amount);
    }

    private void jump(int position) {
        if (PlayerService.running == null) return;
        PlayerService.running.seekTo(position);
    }

    private static String clock(int ms) {
        int s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    private void refresh() {
        PlayerService s = PlayerService.running;
        if (s == null || !s.ready) {
            if (s == null) {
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
        if (stats.getVisibility() == View.VISIBLE) stats.setText(s.stats());
        message.setText("Playing on the monitor");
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
        super.onPause();
    }
}
