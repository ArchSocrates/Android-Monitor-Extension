package test.display;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

public class MonitorActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView t = new TextView(this);
        t.setText("Our own screen on display " + getWindowManager().getDefaultDisplay().getDisplayId()
                + "\nPress Back to close.");
        t.setTextSize(30);
        t.setTextColor(Color.WHITE);
        t.setBackgroundColor(Color.rgb(20, 60, 130));
        t.setGravity(Gravity.CENTER);
        setContentView(t);
    }
}
