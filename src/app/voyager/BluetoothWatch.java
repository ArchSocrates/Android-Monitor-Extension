package app.voyager;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Earbuds connected or gone: widgets showing them are drawn again. */
public class BluetoothWatch extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        // The phone says so a moment before the earbuds give their battery.
        Widgets.refreshAll(c);
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final PendingResult pending = goAsync();
        h.postDelayed(() -> {
            Widgets.refreshAll(c);
            if (pending != null) pending.finish();
        }, 4000);
    }
}
