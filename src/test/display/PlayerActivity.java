package test.display;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Tablet-side remote: a muted preview that follows the monitor, plus the controls. */
public class PlayerActivity extends Activity {
    private static final int PICK_VIDEO = 1;
    private FrameLayout stage;
    private SurfaceView surface;
    private SurfaceHolder holder;
    private MediaPlayer preview;
    private boolean previewReady;
    private boolean previewFailed;
    private Uri previewVideo;
    private long lastSync;
    private boolean dragging;
    private SeekBar bar;
    private TextView time;
    private TextView status;
    private Button toggle;
    private final Handler ticker = new Handler();
    private final Runnable tick = new Runnable() {
        public void run() {
            refresh();
            ticker.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(32, 32, 32, 32);

        stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(this);
        stage.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            public void surfaceCreated(SurfaceHolder h) { holder = h; }
            public void surfaceChanged(SurfaceHolder h, int format, int w, int height) { }
            public void surfaceDestroyed(SurfaceHolder h) { holder = null; releasePreview(); }
        });
        surface.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (PlayerService.running != null) PlayerService.running.toggle(); }
        });
        box.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        time = new TextView(this);
        time.setGravity(Gravity.CENTER);
        time.setTextSize(18);
        box.addView(time);

        bar = new SeekBar(this);
        bar.setPadding(48, 24, 48, 24);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int position, boolean fromUser) {
                if (fromUser) time.setText(clock(position) + " / " + clock(s.getMax()));
            }
            public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            public void onStopTrackingTouch(SeekBar s) { dragging = false; jump(s.getProgress()); }
        });
        box.addView(bar);

        LinearLayout row = new LinearLayout(this);
        button(row, "-10 s", new View.OnClickListener() {
            public void onClick(View v) { skip(-10000); }
        });
        toggle = button(row, "Play / pause", new View.OnClickListener() {
            public void onClick(View v) { if (PlayerService.running != null) PlayerService.running.toggle(); }
        });
        button(row, "+10 s", new View.OnClickListener() {
            public void onClick(View v) { skip(10000); }
        });
        button(row, "Open video", new View.OnClickListener() {
            public void onClick(View v) { open(); }
        });
        button(row, "Stop", new View.OnClickListener() {
            public void onClick(View v) {
                releasePreview();
                stopService(new Intent(PlayerActivity.this, PlayerService.class));
            }
        });
        box.addView(row);

        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        box.addView(status);
        setContentView(box);

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 2);
        }
    }

    private Button button(LinearLayout row, String label, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(action);
        row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        return b;
    }

    private void open() {
        if (PlayerService.monitor(this) == null) {
            status.setText("No monitor found. Connect it and tap Mirror.");
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            status.setText("Turn on 'Display over other apps' for Display Test, come back, then tap Open video again.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        startActivityForResult(i, PICK_VIDEO);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK_VIDEO || result != RESULT_OK || data == null) return;
        releasePreview();
        previewFailed = false;
        Intent i = new Intent(this, PlayerService.class);
        i.setData(data.getData());
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startService(i);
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

    private void refresh() {
        PlayerService service = PlayerService.running;
        if (service == null || !service.ready) {
            if (service == null) {
                releasePreview();
                time.setText("0:00 / 0:00");
                bar.setProgress(0);
                toggle.setText("Play");
            }
            return;
        }
        int position = service.position();
        if (!dragging) {
            bar.setMax(service.duration());
            bar.setProgress(position);
            time.setText(clock(position) + " / " + clock(service.duration()));
        }
        toggle.setText(service.isPlaying() ? "Pause" : "Play");
        status.setText(service.info + (previewFailed ? ". Preview unavailable for this video." : ""));

        if (preview != null && !service.video.equals(previewVideo)) releasePreview();
        if (preview == null) {
            if (holder != null && !previewFailed) startPreview(service.video);
            return;
        }
        if (!previewReady) return;
        if (service.isPlaying() && !preview.isPlaying()) preview.start();
        if (!service.isPlaying() && preview.isPlaying()) preview.pause();
        long now = SystemClock.elapsedRealtime();
        if (Math.abs(preview.getCurrentPosition() - position) > 700 && now - lastSync > 2500) {
            PlayerService.seek(preview, position);
            lastSync = now;
        }
    }

    private void startPreview(Uri video) {
        try {
            previewVideo = video;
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
    protected void onResume() {
        super.onResume();
        ticker.post(tick);
    }

    @Override
    protected void onPause() {
        ticker.removeCallbacks(tick);
        releasePreview();
        super.onPause();
    }
}
