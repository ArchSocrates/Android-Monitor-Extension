package app.voyager;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;

/**
 * Opens a recent file tapped in the Files widget in its own tool, then gets out of the way.
 * (A widget's list can only open one screen; this passes each file on to the right one.)
 */
public class WidgetLaunch extends Activity {
    static final String TOOL = "tool", NAME = "name", URIS = "uris";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ArrayList<String> list = getIntent().getStringArrayListExtra(URIS);
        String tool = getIntent().getStringExtra(TOOL);
        if (list != null && !list.isEmpty() && tool != null) {
            ArrayList<Uri> uris = new ArrayList<>();
            for (String u : list) uris.add(Uri.parse(u));
            Recents.Entry e = new Recents.Entry(tool, getIntent().getStringExtra(NAME), uris, System.currentTimeMillis());
            try {
                startActivity(Recents.intent(this, e));
            } catch (RuntimeException ex) {
                Ui.warn("Recent file could not open", ex);
                startActivity(new android.content.Intent(this, FilesActivity.class));
            }
        } else {
            startActivity(new android.content.Intent(this, FilesActivity.class));
        }
        finish();
    }
}
