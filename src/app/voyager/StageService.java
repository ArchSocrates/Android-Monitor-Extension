package app.voyager;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

/**
 * Keeps a window on the monitor for photos, PDFs and writing, so it stays up while the
 * tablet is used for other things. Only one of this and the video player runs at a time.
 */
public class StageService extends Service {
    interface Scene { View create(Context monitor); }

    private static final String STOP = "app.voyager.STAGE_STOP";
    private static final int TYPE_APPLICATION_OVERLAY = 2038;

    static StageService running;
    /** The screen whose content is on the monitor now. */
    static Class<?> owner;
    private static Scene pending;
    private static Class<?> pendingOwner;

    private WindowManager windows;
    private FrameLayout frame;
    private DisplayManager displays;
    private DisplayManager.DisplayListener listener;
    private int displayId;

    static void show(Context c, Class<?> ownerScreen, Scene scene) {
        pending = scene;
        pendingOwner = ownerScreen;
        if (running != null && running.frame != null) running.apply();
        else c.startService(new Intent(c, StageService.class));
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, StageService.class));
    }

    static boolean showing(Class<?> screen) { return running != null && owner == screen; }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        running = this;
        stopService(new Intent(this, PlayerService.class));
        try {
            notifyShowing();
            if (frame == null) addWindow();
            apply();
        } catch (Exception e) {
            Toast.makeText(this, "Could not show on the monitor: " + e, Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void apply() {
        if (pending == null || frame == null) return;
        frame.removeAllViews();
        owner = pendingOwner;
        frame.addView(pending.create(frame.getContext()), new FrameLayout.LayoutParams(-1, -1));
        pending = null;
        notifyShowing();
    }

    private void addWindow() throws Exception {
        Display d = PlayerService.monitor(this);
        if (d == null) throw new IllegalStateException("No monitor found");
        displayId = d.getDisplayId();
        Context c = createDisplayContext(d);
        if (Build.VERSION.SDK_INT >= 30) c = c.createWindowContext(TYPE_APPLICATION_OVERLAY, null);
        windows = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        FrameLayout root = new FrameLayout(c);
        root.setBackgroundColor(Color.BLACK);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(-1, -1, TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE);
        if (Build.VERSION.SDK_INT >= 30) p.setFitInsetsTypes(0);
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = 1;
        windows.addView(root, p);
        frame = root;
        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        listener = watch(this, () -> { if (displays.getDisplay(displayId) == null) stopSelf(); });
    }

    /**
     * Calls onChange on the main thread whenever a screen is connected, disconnected or changed,
     * such as a monitor being plugged in. Stop with unwatch.
     */
    static DisplayManager.DisplayListener watch(Context c, Runnable onChange) {
        DisplayManager.DisplayListener l = new DisplayManager.DisplayListener() {
            public void onDisplayAdded(int id) { onChange.run(); }
            public void onDisplayChanged(int id) { onChange.run(); }
            public void onDisplayRemoved(int id) { onChange.run(); }
        };
        ((DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE))
                .registerDisplayListener(l, new Handler(android.os.Looper.getMainLooper()));
        return l;
    }

    static void unwatch(Context c, DisplayManager.DisplayListener l) {
        if (l != null) ((DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE)).unregisterDisplayListener(l);
    }

    private void notifyShowing() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("stage", "Monitor", NotificationManager.IMPORTANCE_LOW));
        Class<?> screen = owner != null ? owner : (pendingOwner != null ? pendingOwner : HomeActivity.class);
        Notification n = new Notification.Builder(this, "stage")
                .setSmallIcon(android.R.drawable.ic_menu_slideshow)
                .setContentTitle("Showing on monitor")
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 10, new Intent(this, screen), PendingIntent.FLAG_IMMUTABLE))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop",
                        PendingIntent.getService(this, 11, new Intent(this, StageService.class).setAction(STOP),
                                PendingIntent.FLAG_IMMUTABLE))
                .build();
        startForeground(2, n);
    }

    @Override
    public void onDestroy() {
        unwatch(this, listener);
        if (frame != null) {
            try { windows.removeView(frame); } catch (RuntimeException gone) { }
            frame = null;
        }
        running = null;
        owner = null;
        super.onDestroy();
    }
}
