package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * The video player without a monitor: it offers to play on this device and asks for no overlay
 * permission. (VLC itself cannot run in these tests, so playback is not tried here.)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PlayerTest {
    private static boolean hasText(View v, String s) {
        if (v instanceof TextView && String.valueOf(((TextView) v).getText()).contains(s)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (hasText(g.getChildAt(i), s)) return true;
        }
        return false;
    }

    @Test
    public void playsWithoutAMonitor() throws Exception {
        RuntimeEnvironment.setQualifiers("w400dp-h860dp-xhdpi");
        ActivityController<PlayerActivity> c = Robolectric.buildActivity(PlayerActivity.class).setup();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        PlayerActivity a = c.get();
        assertNull("no monitor in the test", PlayerService.monitor(a));
        View root = a.getWindow().getDecorView();
        assertTrue(hasText(root, "Open a video to play it here"));
        // The video area is lent to the player while the screen shows.
        assertTrue(PlayerService.localFrame != null);
        CalendarTest.shot(a, "player-empty");
        c.pause().stop();
        assertNull("given back when the screen goes", PlayerService.localFrame);
        c.destroy();
        assertEquals(null, PlayerService.running);
    }
}
