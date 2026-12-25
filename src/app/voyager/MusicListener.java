package app.voyager;

import android.content.ComponentName;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets the music part see what any app is playing. Android only shows apps' music sessions to an
 * app you have given notification access; Voyager reads no notifications, it only listens for the
 * music changing, and draws its widgets again when it does.
 */
public class MusicListener extends NotificationListenerService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<MediaController> watched = new ArrayList<>();
    private MediaSessionManager sessions;
    private final Runnable redraw = () -> Widgets.refreshAll(this);

    private final MediaController.Callback changed = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) { soon(); }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) { soon(); }

        @Override
        public void onSessionDestroyed() { soon(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener listChanged = this::watch;

    /** Several changes come together when a song starts: the widgets are drawn once, after them. */
    private void soon() {
        handler.removeCallbacks(redraw);
        handler.postDelayed(redraw, 400);
    }

    private void watch(List<MediaController> now) {
        for (MediaController m : watched) m.unregisterCallback(changed);
        watched.clear();
        if (now != null) for (MediaController m : now) {
            m.registerCallback(changed, handler);
            watched.add(m);
        }
        soon();
    }

    @Override
    public void onListenerConnected() {
        try {
            sessions = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            ComponentName me = new ComponentName(this, MusicListener.class);
            sessions.addOnActiveSessionsChangedListener(listChanged, me, handler);
            watch(sessions.getActiveSessions(me));
        } catch (RuntimeException e) {
            Ui.warn("Music not watched", e);
        }
    }

    @Override
    public void onListenerDisconnected() {
        if (sessions != null) sessions.removeOnActiveSessionsChangedListener(listChanged);
        watch(null);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) { }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) { }
}
