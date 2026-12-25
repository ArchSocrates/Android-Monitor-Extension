package app.voyager;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;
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

/** Plays a video in a window on the monitor (an overlay by default), so it survives leaving the app. */
public class PlayerService extends Service {
    static final String TOGGLE = "app.voyager.TOGGLE";
    static final String STOP = "app.voyager.STOP";
    private static final int TYPE_APPLICATION_OVERLAY = 2038;

    /** Diagnostic switches. Each changes one thing; all off is the v1.6 behaviour. */
    static final String[] TESTS = {"Decoder: software only", "Frame rate hint to Android",
            "Audio: stereo downmix"};
    static final String[] TEST_KEYS = {"software", "rateHint", "stereo"};

    /** The running service, or null. Only touched on the main thread. */
    static PlayerService running;
    /** Extra on the start intent: true plays on the monitor, false on this device's own screen. */
    static final String ON_MONITOR = "onMonitor";

    /**
     * The player screen's own video area, while that screen is showing: the picture goes there
     * when the video plays on this device. Set and cleared by PlayerActivity on the main thread.
     */
    static FrameLayout localFrame;
    static SurfaceView localVideo, localSubtitles;

    /** True while the video plays on the monitor; false while it plays on this device. */
    boolean onMonitor = true;
    /** True while this service has its own window on the monitor. */
    private boolean ownWindow;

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
    /** Lets keyboard media keys and headphone buttons control playback from any app. */
    private MediaSession session;
    private Media media;
    private int resumeAt = -1;

    // Measurements shown under Stats.
    private String windowNote = "";
    private String optionNote = "";
    private String hintNote = "off";
    private int layoutCallbacks, aspectSets, voutEvents;
    private int lastDisplayed = -1, lastLost, lastDecoded;
    private long lastSample;
    /** For the stats: when playback was asked to start, how long until the picture, how long the last seek call took. */
    private long playRequested, firstPictureMs = -1, lastSeekMs = -1;
    private String rates = "measuring...";
    private String statsText = "";
    private final Runnable sampler = new Runnable() {
        public void run() {
            sample();
            main.postDelayed(this, 1000);
        }
    };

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
        if (!ready) return "Loading...";
        readVideoSize();
        if (!onMonitor) {
            return videoWidth > 0 ? videoWidth + " \u00D7 " + videoHeight + "  \u00B7  On this device" : "On this device";
        }
        Display d = display();
        if (d == null) return "Loading...";
        Display.Mode m = d.getMode();
        String size = videoWidth > 0 ? videoWidth + " \u00D7 " + videoHeight : "Video size unknown";
        return size + "  \u00B7  Monitor " + m.getPhysicalWidth() + " \u00D7 " + m.getPhysicalHeight()
                + "  \u00B7  " + Math.round(m.getRefreshRate()) + " Hz";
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

    /**
     * Jumps to a time. The jump goes to the nearest keyframe rather than the exact frame: an exact
     * seek in a 4K film has to decode forward from an earlier keyframe first, which the TV shows
     * as a long pause (and a cast screen adds its own delay on top).
     */
    void seekTo(int position) {
        if (!ready) return;
        long started = android.os.SystemClock.elapsedRealtime();
        player.setTime(Math.max(0, Math.min(position, duration())), true);
        lastSeekMs = android.os.SystemClock.elapsedRealtime() - started;
    }

    // ---- sound against picture

    static final int MAX_AUDIO_DELAY_MS = 5000;

    /** How far the sound is moved later (plus) or earlier (minus), in milliseconds; kept between videos. */
    int audioDelayMs() { return getSharedPreferences("video", MODE_PRIVATE).getInt("audioDelay", 0); }

    /**
     * Moves the sound against the picture. A TV on a cast link often plays the sound a little
     * before or after what it shows; this lines them up again.
     */
    void setAudioDelayMs(int ms) {
        ms = Math.max(-MAX_AUDIO_DELAY_MS, Math.min(MAX_AUDIO_DELAY_MS, ms));
        getSharedPreferences("video", MODE_PRIVATE).edit().putInt("audioDelay", ms).apply();
        applyAudioDelay();
    }

    private void applyAudioDelay() {
        if (player != null) player.setAudioDelay(audioDelayMs() * 1000L);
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

    private SharedPreferences prefs() {
        SharedPreferences p = getSharedPreferences("diagnostics", MODE_PRIVATE);
        // v1.14 dropped the presentation window test, which handed the monitor back to
        // mirroring whenever the app came to the front. Clear switches left on from before.
        if (p.getInt("version", 0) < 15) p.edit().clear().putInt("version", 15).apply();
        return p;
    }
    boolean test(int i) { return prefs().getBoolean(TEST_KEYS[i], false); }

    /** Flips one diagnostic switch and restarts playback where it was. */
    void setTest(int i, boolean on) {
        prefs().edit().putBoolean(TEST_KEYS[i], on).apply();
        restart();
    }

    void resetTests() {
        prefs().edit().clear().putInt("version", 15).apply();
        restart();
    }

    private void restart() {
        int at = position();
        try {
            show();
            resumeAt = at;
        } catch (Exception e) {
            fail("Could not restart playback: " + e);
        }
    }

    String stats() { return statsText; }

    private void sample() {
        StringBuilder b = new StringBuilder();
        long now = android.os.SystemClock.elapsedRealtime();
        if (media != null) {
            var s = media.getStats();
            if (s != null) {
                if (lastDisplayed >= 0 && now > lastSample) {
                    float seconds = (now - lastSample) / 1000f;
                    rates = String.format("shown %.1f/s, decoded %.1f/s, dropped %.1f/s",
                            (s.displayedPictures - lastDisplayed) / seconds,
                            (s.decodedVideo - lastDecoded) / seconds,
                            (s.lostPictures - lastLost) / seconds);
                }
                lastDisplayed = s.displayedPictures;
                lastDecoded = s.decodedVideo;
                lastLost = s.lostPictures;
                lastSample = now;
                b.append("Frames: ").append(isPlaying() ? rates : "paused").append('\n');
                b.append("Totals: shown ").append(s.displayedPictures).append(", dropped ").append(s.lostPictures)
                        .append(", audio buffers lost ").append(s.lostAbuffers).append(" of ")
                        .append(s.playedAbuffers + s.lostAbuffers).append('\n');
            }
        }
        float fps = videoFps();
        Display d = display();
        if (d != null) {
            b.append("Monitor: ").append(describe(d.getMode())).append(", video ")
                    .append(fps > 0 ? String.format("%.3f fps", fps) : "fps unknown").append('\n');
            b.append("Monitor modes:");
            for (Display.Mode m : d.getSupportedModes()) {
                b.append(' ').append(m.getPhysicalWidth()).append('x').append(m.getPhysicalHeight())
                        .append('@').append(String.format("%.2f", m.getRefreshRate()));
            }
            b.append('\n');
        }
        b.append("Window: ").append(windowNote).append(' ').append(windowSize()).append(". Decoder setting: ")
                .append(test(0) ? "software only" : "automatic (hardware if possible)").append('\n');
        b.append("Frame rate hint: ").append(hintNote).append(". Audio: ")
                .append(test(2) ? "stereo downmix" : "as file").append(optionNote).append('\n');
        b.append("Start: ").append(firstPictureMs >= 0 ? "picture after " + firstPictureMs + " ms" : "waiting for the picture")
                .append(". Last seek call: ").append(lastSeekMs >= 0 ? lastSeekMs + " ms" : "none")
                .append(". Sound moved: ").append(audioDelayMs() > 0 ? "+" : "").append(audioDelayMs()).append(" ms").append('\n');
        b.append("Layout callbacks ").append(layoutCallbacks).append(", aspect sets ").append(aspectSets)
                .append(", video outputs ").append(voutEvents).append('\n');
        b.append(systemState());
        statsText = b.toString();
        fit();
        applyFrameRateHint(fps);
    }

    private float videoFps() {
        if (!ready) return 0;
        try {
            var t = player.getCurrentVideoTrack();
            if (t != null && t.frameRateDen > 0) return (float) t.frameRateNum / t.frameRateDen;
        } catch (RuntimeException e) {
            Ui.warn("No frame rate from the video track", e);
        }
        return 0;
    }

    /** What VLC's Match Display Frame Rate does: tell Android the video's frame rate. */
    private void applyFrameRateHint(float fps) {
        if (!test(1) || !hintNote.equals("waiting for video") || fps <= 0 || surface == null) return;
        if (Build.VERSION.SDK_INT < 30) { hintNote = "needs Android 11"; return; }
        Surface s = surface.getHolder().getSurface();
        if (s == null || !s.isValid()) return;
        try {
            s.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            hintNote = String.format("sent %.3f", fps);
        } catch (RuntimeException e) {
            hintNote = "failed: " + e.getMessage();
        }
    }

    private String systemState() {
        StringBuilder b = new StringBuilder("App state: ");
        ActivityManager.RunningAppProcessInfo me = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(me);
        b.append(me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ? "foreground"
                : me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
                ? "foreground service" : "background (" + me.importance + ")");
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        b.append(", battery saver ").append(power.isPowerSaveMode() ? "ON" : "off");
        b.append(", battery limits ").append(power.isIgnoringBatteryOptimizations(getPackageName()) ? "none" : "normal");
        if (Build.VERSION.SDK_INT >= 28) {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am.isBackgroundRestricted()) b.append(", BACKGROUND RESTRICTED");
        }
        if (Build.VERSION.SDK_INT >= 29) {
            int heat = power.getCurrentThermalStatus();
            b.append(", heat ").append(heat == 0 ? "normal" : "THROTTLING level " + heat);
        }
        return b.toString();
    }

    void setScreenFit(int value) {
        screenFit = value;
        fit();
    }

    MediaPlayer.TrackDescription[] subtitleTracks() { return ready ? player.getSpuTracks() : null; }
    MediaPlayer.TrackDescription[] audioTracks() { return ready ? player.getAudioTracks() : null; }
    int subtitleTrack() { return ready ? player.getSpuTrack() : -1; }
    int audioTrack() { return ready ? player.getAudioTrack() : -1; }
    int modeId() { Display d = display(); return d == null ? -1 : d.getMode().getModeId(); }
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

    private String lastFit = "";

    /**
     * Tells VLC the full size of the monitor window and lets it place and scale the picture,
     * as the VLC app does. VLC is only told again when something actually changed.
     */
    /** Fills in the video size from the track when VLC has not reported a layout. */
    private void readVideoSize() {
        if (videoWidth > 0 || !ready) return;
        try {
            var t = player.getCurrentVideoTrack();
            if (t != null && t.width > 0 && t.height > 0) {
                videoWidth = t.sarNum > 0 && t.sarDen > 0 ? (int) ((long) t.width * t.sarNum / t.sarDen) : t.width;
                videoHeight = t.height;
            }
        } catch (RuntimeException e) {
            Ui.warn("No size from the video track", e);
        }
    }

    /**
     * Where the picture goes in a frame: Fit shows all of it with bars, Fill covers the frame and
     * crops what overflows, Stretch fills the frame whatever the shape. The surface is sized to
     * this box and VLC draws into all of it, so the box itself keeps the shape right.
     */
    static int[] box(int fw, int fh, int vw, int vh, int fit) {
        if (fit == 2 || vw <= 0 || vh <= 0) return new int[] {fw, fh};
        double s = fit == 1 ? Math.max((double) fw / vw, (double) fh / vh) : Math.min((double) fw / vw, (double) fh / vh);
        return new int[] {Math.max(1, (int) Math.round(vw * s)), Math.max(1, (int) Math.round(vh * s))};
    }

    private void fit() {
        readVideoSize();
        if (frame == null || player == null || frame.getWidth() == 0) return;
        int fw = frame.getWidth(), fh = frame.getHeight();
        String key = fw + "x" + fh + " " + screenFit + " " + videoWidth + "x" + videoHeight;
        if (key.equals(lastFit)) return;
        lastFit = key;
        aspectSets++;
        int[] b = box(fw, fh, videoWidth, videoHeight, screenFit);
        // VLC keeps the picture's own shape inside the surface; no forced ratio or zoom, which
        // would also change the size it reports back.
        player.setAspectRatio(null);
        player.setScale(0);
        for (SurfaceView v : new SurfaceView[] {surface, subtitleSurface}) {
            if (v == null) continue;
            android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp == null || (lp.width == b[0] && lp.height == b[1])) continue;
            lp.width = b[0];
            lp.height = b[1];
            if (lp instanceof FrameLayout.LayoutParams) ((FrameLayout.LayoutParams) lp).gravity = Gravity.CENTER;
            v.setLayoutParams(lp);
        }
        player.getVLCVout().setWindowSize(b[0], b[1]);
        if (screenFit == 2 && videoWidth > 0 && videoHeight > 0) player.setAspectRatio(b[0] + ":" + b[1]);
    }

    String windowSize() { return frame == null ? "-" : frame.getWidth() + " x " + frame.getHeight(); }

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
            stopService(new Intent(this, StageService.class));
            video = intent.getData();
            onMonitor = intent.getBooleanExtra(ON_MONITOR, monitor(this) != null);
            speed = 1;
            videoWidth = videoHeight = 0;
            lastFit = "";
            try {
                notifyState();
                show();
            } catch (Exception e) {
                fail((onMonitor ? "Could not play on the monitor: " : "Could not play this video: ") + e);
            }
        }
        if (running == null) stopSelf();
        return START_NOT_STICKY;
    }

    private void show() throws Exception {
        release();
        if (!onMonitor) {
            // On this device: the picture goes into the player screen's own video area.
            windowNote = "this device";
            frame = localFrame;
            surface = localVideo;
            subtitleSurface = localSubtitles;
            startPlayback();
            main.post(sampler);
            return;
        }
        Display d = monitor(this);
        if (d == null) throw new IllegalStateException("No monitor found");
        displayId = d.getDisplayId();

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

        addWindow(d, best, TYPE_APPLICATION_OVERLAY);
        windowNote = "overlay";
        startPlayback();

        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        listener = new DisplayManager.DisplayListener() {
            public void onDisplayAdded(int id) { }
            public void onDisplayChanged(int id) { }
            public void onDisplayRemoved(int id) {
                if (id != displayId) return;
                // The monitor went away: carry on on this device if its player screen is open.
                if (localFrame != null) main.post(() -> moveTo(false)); else stopSelf();
            }
        };
        displays.registerDisplayListener(listener, main);
        main.post(sampler);
    }

    private void addWindow(Display d, Display.Mode best, int type) throws Exception {
        Context c = createDisplayContext(d);
        if (Build.VERSION.SDK_INT >= 30) c = c.createWindowContext(type, null);
        windows = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);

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
        params = new WindowManager.LayoutParams(-1, -1, type,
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
        // Kept on the old flags on purpose: this overlay window on the monitor placed the
        // picture wrongly before v1.9, and the new API has not been tried on a monitor.
        root.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        windows.addView(root, params);
        frame = root;
        ownWindow = true;
    }

    private void removeWindow() {
        if (!ownWindow) {
            // The video area on this device belongs to the player screen, which keeps it.
            frame = null;
            return;
        }
        if (frame != null) {
            try { windows.removeView(frame); } catch (RuntimeException gone) { }
            frame = null;
        }
        ownWindow = false;
    }

    private void startPlayback() throws Exception {
        layoutCallbacks = aspectSets = voutEvents = 0;
        lastFit = "";
        lastDisplayed = -1;
        rates = "measuring...";
        optionNote = "";
        hintNote = test(1) ? "waiting for video" : "off";
        ArrayList<String> options = new ArrayList<String>();
        options.add("--audio-time-stretch");
        options.add("--stats");
        if (test(2)) options.add("--stereo-mode=1");
        try {
            vlc = new LibVLC(this, options);
        } catch (RuntimeException e) {
            options.remove("--stereo-mode=1");
            optionNote = " (stereo option not supported by this VLC engine)";
            vlc = new LibVLC(this, options);
        }
        player = new MediaPlayer(vlc);

        if (surface != null) attachViewsTo(surface, subtitleSurface);

        player.setEventListener(new MediaPlayer.EventListener() {
            public void onEvent(MediaPlayer.Event event) {
                if (player == null) return;
                switch (event.type) {
                    case MediaPlayer.Event.Vout:
                        voutEvents++;
                        if (firstPictureMs < 0) firstPictureMs = android.os.SystemClock.elapsedRealtime() - playRequested;
                        break;
                    case MediaPlayer.Event.Playing:
                        ready = true;
                        if (resumeAt > 0) { player.setTime(resumeAt); resumeAt = -1; }
                        ended = false;
                        applyAudioDelay();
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
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Voyager:video");
        wake.setReferenceCounted(false);
        file = getContentResolver().openFileDescriptor(video, "r");
        // Kept until release() so its statistics can be read.
        media = new Media(vlc, file.getFileDescriptor());
        media.setHWDecoderEnabled(!test(0), false);
        player.setMedia(media);
        playRequested = android.os.SystemClock.elapsedRealtime();
        firstPictureMs = -1;
        lastSeekMs = -1;
        player.play();
    }

    private final IVLCVout.OnNewVideoLayoutListener layoutListener = new IVLCVout.OnNewVideoLayoutListener() {
        public void onNewVideoLayout(IVLCVout vout, int width, int height, int visibleWidth,
                int visibleHeight, int sarNum, int sarDen) {
            layoutCallbacks++;
            if (visibleWidth <= 0 || visibleHeight <= 0) return;
            // With Stretch the ratio is forced, and VLC reports that shape, not the video's own.
            if (screenFit == 2 && videoWidth > 0) return;
            videoWidth = sarNum > 0 && sarDen > 0
                    ? (int) ((long) visibleWidth * sarNum / sarDen) : visibleWidth;
            videoHeight = visibleHeight;
            main.post(new Runnable() { public void run() { fit(); } });
        }
    };

    private void attachViewsTo(SurfaceView video, SurfaceView subtitles) {
        IVLCVout out = player.getVLCVout();
        out.setVideoView(video);
        if (subtitles != null) out.setSubtitlesView(subtitles);
        out.attachViews(layoutListener);
    }

    /**
     * The player screen came back to the front: when the video plays on this device, its picture
     * goes into the screen's video area again.
     */
    void attachLocal(FrameLayout f, SurfaceView video, SurfaceView subtitles) {
        if (onMonitor) return;
        frame = f;
        surface = video;
        subtitleSurface = subtitles;
        lastFit = "";
        if (player == null) return;
        if (!player.getVLCVout().areViewsAttached()) {
            attachViewsTo(video, subtitles);
            player.setVideoTrackEnabled(true);
        }
        fit();
    }

    /** The player screen went away: the picture stops; the sound goes on only if asked. */
    void detachLocal() {
        if (onMonitor) return;
        if (player != null && player.getVLCVout().areViewsAttached()) {
            player.setVideoTrackEnabled(false);
            player.getVLCVout().detachViews();
        }
        frame = null;
        surface = null;
        subtitleSurface = null;
    }

    /** Called when the video area changes size, such as when the device turns. */
    void refit() { main.post(this::fit); }

    /** Moves the video between this device and the monitor, carrying on where it was. */
    void moveTo(boolean monitor) {
        if (monitor == onMonitor) return;
        int at = position();
        onMonitor = monitor;
        try {
            show();
            resumeAt = at;
            notifyState();
        } catch (Exception e) {
            fail("Could not move the video: " + e);
        }
    }

    private void startSession() {
        if (session != null) return;
        session = new MediaSession(this, "Voyager");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (ready && !player.isPlaying()) toggle(); }
            @Override public void onPause() { if (ready && player.isPlaying()) toggle(); }
            @Override public void onStop() { stopSelf(); }
            @Override public void onSkipToNext() { seekTo(position() + 10000); }
            @Override public void onSkipToPrevious() { seekTo(position() - 10000); }
            @Override public void onFastForward() { seekTo(position() + 10000); }
            @Override public void onRewind() { seekTo(position() - 10000); }
            @Override public void onSeekTo(long at) { seekTo((int) at); }
        });
        session.setActive(true);
    }

    private void updateSession() {
        if (session == null) return;
        boolean playing = isPlaying();
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_FAST_FORWARD
                        | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position(), playing ? speed : 0)
                .build());
    }

    /** Builds the ongoing notification. Newer classes are looked up by name for the old build SDK. */
    private void notifyState() {
        startSession();
        updateSession();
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
                    .setContentTitle(onMonitor ? "Playing on monitor" : "Voyager video")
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
        if (media != null) { media.release(); media = null; }
        if (vlc != null) { vlc.release(); vlc = null; }
        if (file != null) {
            try { file.close(); } catch (java.io.IOException e) { Ui.warn("Could not close the video", e); }
            file = null;
        }
        if (wake != null && wake.isHeld()) wake.release();
        removeWindow();
    }

    @Override
    public void onDestroy() {
        release();
        if (session != null) { session.release(); session = null; }
        running = null;
        super.onDestroy();
    }
}
