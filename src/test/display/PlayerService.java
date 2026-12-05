package test.display;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.view.Display;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Plays a video in an overlay window on the monitor, so it survives leaving the app. */
public class PlayerService extends Service {
    static final String TOGGLE = "test.display.TOGGLE";
    static final String STOP = "test.display.STOP";
    private static final int TYPE_APPLICATION_OVERLAY = 2038;

    /** The running service, or null. Only touched on the main thread. */
    static PlayerService running;

    Uri video;
    boolean ready;
    private MediaPlayer player;
    private WindowManager windows;
    private FrameLayout frame;
    private DisplayManager displays;
    private DisplayManager.DisplayListener listener;
    private int displayId;

    int videoWidth, videoHeight;
    float speed = 1;
    boolean looping;
    static final String[] FITS = {"Fit (whole picture)", "Fill (crop edges)", "Stretch"};
    int screenFit;
    Subtitles subtitles;
    int subtitleSize = 5; // text height as a percentage of the monitor height
    private TextView caption;
    private SurfaceView surface;
    private WindowManager.LayoutParams params;
    private final Handler captions = new Handler();
    private final Runnable captionTick = new Runnable() {
        public void run() {
            if (caption != null) {
                String text = ready && subtitles != null ? subtitles.at(player.getCurrentPosition()) : "";
                if (!text.contentEquals(caption.getText())) caption.setText(text);
                caption.setVisibility(text.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
            }
            captions.postDelayed(this, 100);
        }
    };

    Display display() { return displays == null ? null : displays.getDisplay(displayId); }

    static String describe(Display.Mode m) {
        return m.getPhysicalWidth() + " x " + m.getPhysicalHeight() + " at " + Math.round(m.getRefreshRate()) + " Hz";
    }

    String info() {
        Display d = display();
        if (!ready || d == null) return "Loading...";
        return "Video " + videoWidth + " x " + videoHeight + "  |  Monitor " + describe(d.getMode());
    }

    void setMode(int modeId) {
        if (frame == null) return;
        params.preferredDisplayModeId = modeId;
        windows.updateViewLayout(frame, params);
    }

    void setSpeed(float value) {
        if (!ready) return;
        boolean wasPlaying = player.isPlaying();
        try {
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(value));
            speed = value;
            // Changing speed starts a paused player.
            if (!wasPlaying) player.pause();
        } catch (RuntimeException e) {
            Toast.makeText(this, "This speed is not supported for this video", Toast.LENGTH_SHORT).show();
        }
    }

    void setLooping(boolean value) {
        looping = value;
        if (player != null) player.setLooping(value);
    }

    void setScreenFit(int value) {
        screenFit = value;
        fit();
    }

    void setSubtitleSize(int percent) {
        subtitleSize = percent;
        sizeCaption();
    }

    private void sizeCaption() {
        if (caption != null && frame != null && frame.getHeight() > 0) {
            caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, frame.getHeight() * subtitleSize / 100f);
        }
    }

    private void fit() {
        if (frame == null || videoWidth == 0 || videoHeight == 0 || frame.getWidth() == 0) return;
        float across = (float) frame.getWidth() / videoWidth;
        float down = (float) frame.getHeight() / videoHeight;
        float scale = screenFit == 1 ? Math.max(across, down) : Math.min(across, down);
        int w = screenFit == 2 ? frame.getWidth() : Math.round(videoWidth * scale);
        int h = screenFit == 2 ? frame.getHeight() : Math.round(videoHeight * scale);
        if (surface.getLayoutParams().width != w || surface.getLayoutParams().height != h) {
            surface.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        }
        sizeCaption();
    }

    static Display monitor(Context c) {
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display[] list = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        return list.length > 0 ? list[0] : null;
    }

    /** Seeks to the exact position where the system supports it. */
    static void seek(MediaPlayer p, int position) {
        try {
            MediaPlayer.class.getMethod("seekTo", long.class, int.class).invoke(p, (long) position, 3);
        } catch (Exception e) {
            p.seekTo(position);
        }
    }

    boolean isPlaying() { return ready && player.isPlaying(); }
    int position() { return ready ? player.getCurrentPosition() : 0; }
    int duration() { return ready ? player.getDuration() : 0; }

    void toggle() {
        if (!ready) return;
        if (player.isPlaying()) player.pause(); else player.start();
        notifyState();
    }

    void seekTo(int position) {
        if (ready) seek(player, Math.max(0, Math.min(position, player.getDuration())));
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? STOP : intent.getAction();
        if (TOGGLE.equals(action)) {
            toggle();
        } else if (STOP.equals(action) || intent.getData() == null) {
            stopSelf();
        } else {
            running = this;
            video = intent.getData();
            subtitles = null;
            speed = 1;
            videoWidth = videoHeight = 0;
            try {
                notifyState();
                show();
            } catch (Exception e) {
                fail("Could not play on the monitor: " + e);
            }
        }
        if (running == null) stopSelf();
        return START_NOT_STICKY;
    }

    private void show() throws Exception {
        release();
        Display d = monitor(this);
        if (d == null) throw new IllegalStateException("No monitor found");
        displayId = d.getDisplayId();

        Context c = createDisplayContext(d);
        if (Build.VERSION.SDK_INT >= 30) {
            c = (Context) Context.class.getMethod("createWindowContext", int.class, Bundle.class)
                    .invoke(c, TYPE_APPLICATION_OVERLAY, null);
        }
        windows = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);

        // Largest mode the monitor offers, preferring the refresh rate nearest 60 Hz.
        Display.Mode best = d.getMode();
        for (Display.Mode m : d.getSupportedModes()) {
            long size = (long) m.getPhysicalWidth() * m.getPhysicalHeight();
            long bestSize = (long) best.getPhysicalWidth() * best.getPhysicalHeight();
            if (size > bestSize || (size == bestSize
                    && Math.abs(m.getRefreshRate() - 60) < Math.abs(best.getRefreshRate() - 60))) {
                best = m;
            }
        }

        final FrameLayout root = new FrameLayout(c);
        root.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(c);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        caption = new TextView(c);
        caption.setTextColor(Color.WHITE);
        caption.setShadowLayer(6, 2, 2, Color.BLACK);
        caption.setBackgroundColor(0x99000000);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(16, 4, 16, 4);
        caption.setVisibility(android.view.View.GONE);
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = 48;
        root.addView(caption, bottom);
        root.addOnLayoutChangeListener(new android.view.View.OnLayoutChangeListener() {
            public void onLayoutChange(android.view.View v, int l, int t, int r, int b,
                    int ol, int ot, int or, int ob) {
                // Posted because the layout pass is still running here.
                captions.post(new Runnable() { public void run() { fit(); } });
            }
        });
        params = new WindowManager.LayoutParams(-1, -1, TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE);
        params.preferredDisplayModeId = best.getModeId();
        // Cover the whole monitor. By default the window is kept clear of system bars,
        // which can push the picture off centre.
        if (Build.VERSION.SDK_INT >= 30) {
            WindowManager.LayoutParams.class.getMethod("setFitInsetsTypes", int.class).invoke(params, 0);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            // 1 = also draw into display cutout areas.
            WindowManager.LayoutParams.class.getField("layoutInDisplayCutoutMode").setInt(params, 1);
        }
        root.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        final MediaPlayer p = new MediaPlayer();
        player = p;
        p.setAudioStreamType(AudioManager.STREAM_MUSIC);
        p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        p.setDataSource(this, video);
        p.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            public void onPrepared(MediaPlayer mp) {
                videoWidth = mp.getVideoWidth();
                videoHeight = mp.getVideoHeight();
                fit();
                ready = true;
                mp.setLooping(looping);
                mp.start();
                notifyState();
            }
        });
        p.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
            public void onVideoSizeChanged(MediaPlayer mp, int w, int h) {
                videoWidth = w;
                videoHeight = h;
                fit();
            }
        });
        p.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            public void onCompletion(MediaPlayer mp) { notifyState(); }
        });
        p.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            public boolean onError(MediaPlayer mp, int what, int extra) {
                fail("Could not play this video (error " + what + ", " + extra + ")");
                return true;
            }
        });
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            private boolean started;
            public void surfaceCreated(SurfaceHolder holder) {
                if (player != p) return;
                p.setDisplay(holder);
                if (!started) { started = true; p.prepareAsync(); }
            }
            public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) { }
            public void surfaceDestroyed(SurfaceHolder holder) {
                if (player == p) p.setDisplay(null);
            }
        });
        windows.addView(root, params);
        frame = root;

        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        listener = new DisplayManager.DisplayListener() {
            public void onDisplayAdded(int id) { }
            public void onDisplayChanged(int id) { }
            public void onDisplayRemoved(int id) { if (id == displayId) stopSelf(); }
        };
        displays.registerDisplayListener(listener, new Handler());
        captions.post(captionTick);
    }

    /** Builds the ongoing notification. Newer classes are looked up by name for the old build SDK. */
    private void notifyState() {
        try {
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                Class<?> channelClass = Class.forName("android.app.NotificationChannel");
                Object channel = channelClass.getConstructor(String.class, CharSequence.class, int.class)
                        .newInstance("player", "Video player", 2);
                Object manager = getSystemService(Context.NOTIFICATION_SERVICE);
                manager.getClass().getMethod("createNotificationChannel", channelClass).invoke(manager, channel);
                b = Notification.Builder.class.getConstructor(Context.class, String.class)
                        .newInstance(this, "player");
            } else {
                b = new Notification.Builder(this);
            }
            b.setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle("Playing on monitor")
                    .setContentText(isPlaying() ? "Playing" : "Paused")
                    .setOngoing(true)
                    .setContentIntent(PendingIntent.getActivity(this, 0,
                            new Intent(this, PlayerActivity.class), PendingIntent.FLAG_IMMUTABLE))
                    .addAction(android.R.drawable.ic_media_pause, "Play / pause", command(TOGGLE, 1))
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", command(STOP, 2));
            startForeground(1, b.build());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private PendingIntent command(String action, int code) {
        return PendingIntent.getService(this, code,
                new Intent(this, PlayerService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
    }

    private void fail(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private void release() {
        ready = false;
        captions.removeCallbacksAndMessages(null);
        caption = null;
        if (listener != null) { displays.unregisterDisplayListener(listener); listener = null; }
        if (player != null) { player.release(); player = null; }
        if (frame != null) {
            try { windows.removeView(frame); } catch (IllegalArgumentException gone) { }
            frame = null;
        }
    }

    @Override
    public void onDestroy() {
        release();
        running = null;
        super.onDestroy();
    }
}
