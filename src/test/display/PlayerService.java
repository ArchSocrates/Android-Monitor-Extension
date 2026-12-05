package test.display;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.view.Display;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IMedia;
import org.videolan.libvlc.interfaces.IVLCVout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/** Plays a video in an overlay window on the monitor, so it survives leaving the app. */
public class PlayerService extends Service {
    static final String TOGGLE = "test.display.TOGGLE";
    static final String STOP = "test.display.STOP";
    private static final int TYPE_APPLICATION_OVERLAY = 2038;

    /** The running service, or null. Only touched on the main thread. */
    static PlayerService running;

    Uri video;
    boolean ready;
    private LibVLC vlc;
    private MediaPlayer player;
    private ParcelFileDescriptor file;
    private PowerManager.WakeLock wake;
    private boolean ended;
    private WindowManager windows;
    private WindowManager.LayoutParams params;
    private FrameLayout frame;
    private SurfaceView surface;
    private SurfaceView subtitleSurface;
    private DisplayManager displays;
    private DisplayManager.DisplayListener listener;
    private int displayId;
    private final Handler main = new Handler();

    int videoWidth, videoHeight;
    float speed = 1;
    boolean looping;
    static final String[] FITS = {"Fit (whole picture)", "Fill (crop edges)", "Stretch"};
    int screenFit;

    static Display monitor(Context c) {
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display[] list = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        return list.length > 0 ? list[0] : null;
    }

    Display display() { return displays == null ? null : displays.getDisplay(displayId); }

    static String describe(Display.Mode m) {
        return m.getPhysicalWidth() + " x " + m.getPhysicalHeight() + " at " + Math.round(m.getRefreshRate()) + " Hz";
    }

    String info() {
        Display d = display();
        if (!ready || d == null) return "Loading...";
        return "Video " + videoWidth + " x " + videoHeight + "  |  Monitor " + describe(d.getMode());
    }

    boolean isPlaying() { return ready && player.isPlaying(); }
    int position() { return ready ? (int) Math.max(0, player.getTime()) : 0; }
    int duration() { return ready ? (int) Math.max(0, player.getLength()) : 0; }

    void toggle() {
        if (!ready) return;
        if (player.isPlaying()) {
            player.pause();
        } else {
            // A finished video has to be stopped before it can start again.
            if (ended) player.stop();
            ended = false;
            player.play();
        }
    }

    void seekTo(int position) {
        if (ready) player.setTime(Math.max(0, Math.min(position, duration())));
    }

    void setMode(int modeId) {
        if (frame == null) return;
        params.preferredDisplayModeId = modeId;
        windows.updateViewLayout(frame, params);
    }

    void setSpeed(float value) {
        if (!ready) return;
        player.setRate(value);
        speed = value;
    }

    void setLooping(boolean value) { looping = value; }

    void setScreenFit(int value) {
        screenFit = value;
        fit();
    }

    MediaPlayer.TrackDescription[] subtitleTracks() { return ready ? player.getSpuTracks() : null; }
    MediaPlayer.TrackDescription[] audioTracks() { return ready ? player.getAudioTracks() : null; }
    void setSubtitleTrack(int id) { if (ready) player.setSpuTrack(id); }
    void setAudioTrack(int id) { if (ready) player.setAudioTrack(id); }

    /** VLC cannot open a picked file's content address for subtitles, so it gets a copy. */
    void addSubtitles(Uri source) throws Exception {
        if (!ready) return;
        String extension = String.valueOf(source.getLastPathSegment()).toLowerCase().endsWith(".vtt") ? ".vtt" : ".srt";
        File copy = new File(getCacheDir(), "subtitles" + extension);
        InputStream in = getContentResolver().openInputStream(source);
        try {
            OutputStream out = new FileOutputStream(copy);
            try {
                byte[] buffer = new byte[8192];
                long total = 0;
                for (int n; (n = in.read(buffer)) > 0; ) {
                    total += n;
                    if (total > 5000000) throw new IllegalStateException("File is too large");
                    out.write(buffer, 0, n);
                }
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
        if (!player.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(copy), true)) {
            throw new IllegalStateException("Not a subtitle file");
        }
    }

    private void fit() {
        if (frame == null || player == null || videoWidth == 0 || videoHeight == 0 || frame.getWidth() == 0) return;
        float across = (float) frame.getWidth() / videoWidth;
        float down = (float) frame.getHeight() / videoHeight;
        float scale = screenFit == 1 ? Math.max(across, down) : Math.min(across, down);
        int w = screenFit == 2 ? frame.getWidth() : Math.round(videoWidth * scale);
        int h = screenFit == 2 ? frame.getHeight() : Math.round(videoHeight * scale);
        if (surface.getLayoutParams().width != w || surface.getLayoutParams().height != h) {
            surface.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
            subtitleSurface.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        }
        player.getVLCVout().setWindowSize(w, h);
        player.setAspectRatio(w + ":" + h);
        player.setScale(0);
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
        subtitleSurface = new SurfaceView(c);
        subtitleSurface.setZOrderMediaOverlay(true);
        subtitleSurface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
        root.addView(subtitleSurface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        root.addOnLayoutChangeListener(new android.view.View.OnLayoutChangeListener() {
            public void onLayoutChange(android.view.View v, int l, int t, int r, int b,
                    int ol, int ot, int or, int ob) {
                // Posted because the layout pass is still running here.
                main.post(new Runnable() { public void run() { fit(); } });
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

        windows.addView(root, params);
        frame = root;
        startPlayback();

        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        listener = new DisplayManager.DisplayListener() {
            public void onDisplayAdded(int id) { }
            public void onDisplayChanged(int id) { }
            public void onDisplayRemoved(int id) { if (id == displayId) stopSelf(); }
        };
        displays.registerDisplayListener(listener, main);
    }

    private void startPlayback() throws Exception {
        ArrayList<String> options = new ArrayList<String>();
        options.add("--audio-time-stretch");
        vlc = new LibVLC(this, options);
        player = new MediaPlayer(vlc);

        IVLCVout out = player.getVLCVout();
        out.setVideoView(surface);
        out.setSubtitlesView(subtitleSurface);
        out.attachViews(new IVLCVout.OnNewVideoLayoutListener() {
            public void onNewVideoLayout(IVLCVout vout, int width, int height, int visibleWidth,
                    int visibleHeight, int sarNum, int sarDen) {
                if (visibleWidth <= 0 || visibleHeight <= 0) return;
                videoWidth = sarNum > 0 && sarDen > 0
                        ? (int) ((long) visibleWidth * sarNum / sarDen) : visibleWidth;
                videoHeight = visibleHeight;
                main.post(new Runnable() { public void run() { fit(); } });
            }
        });

        player.setEventListener(new MediaPlayer.EventListener() {
            public void onEvent(MediaPlayer.Event event) {
                if (player == null) return;
                switch (event.type) {
                    case MediaPlayer.Event.Playing:
                        ready = true;
                        ended = false;
                        wake.acquire();
                        fit();
                        notifyState();
                        break;
                    case MediaPlayer.Event.Paused:
                        if (wake.isHeld()) wake.release();
                        notifyState();
                        break;
                    case MediaPlayer.Event.EndReached:
                        ended = true;
                        main.post(new Runnable() {
                            public void run() {
                                if (player == null) return;
                                if (looping) {
                                    player.stop();
                                    ended = false;
                                    player.play();
                                } else {
                                    if (wake.isHeld()) wake.release();
                                    notifyState();
                                }
                            }
                        });
                        break;
                    case MediaPlayer.Event.EncounteredError:
                        fail("VLC could not play this video");
                        break;
                    default:
                        break;
                }
            }
        });

        wake = ((PowerManager) getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DisplayTest:video");
        wake.setReferenceCounted(false);
        file = getContentResolver().openFileDescriptor(video, "r");
        Media media = new Media(vlc, file.getFileDescriptor());
        media.setHWDecoderEnabled(true, false);
        player.setMedia(media);
        media.release();
        player.play();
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
        main.removeCallbacksAndMessages(null);
        if (listener != null) { displays.unregisterDisplayListener(listener); listener = null; }
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            old.setEventListener(null);
            old.stop();
            old.getVLCVout().detachViews();
            old.release();
        }
        if (vlc != null) { vlc.release(); vlc = null; }
        if (file != null) {
            try { file.close(); } catch (java.io.IOException ignored) { }
            file = null;
        }
        if (wake != null && wake.isHeld()) wake.release();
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
