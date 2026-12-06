package test.display;

import android.content.Intent;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Start screen: five equal glass tiles, one per tool. */
public class HomeActivity extends GlassActivity {
    private TextView status;
    private final Runnable tick = new Runnable() {
        public void run() {
            Display d = PlayerService.monitor(HomeActivity.this);
            if (d == null) {
                status.setText("No monitor connected. Plug it in and tap Mirror.");
            } else {
                Display.Mode m = d.getMode();
                status.setText(d.getName() + "  ·  " + m.getPhysicalWidth() + " × " + m.getPhysicalHeight()
                        + "  ·  " + Math.round(m.getRefreshRate()) + " Hz");
            }
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        root.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF15151A, 0xFF050506, 0xFF1A1416}));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);

        DotText name = new DotText(this, Ui.dp(6), Ui.WHITE, true);
        name.setText("DISPLAY");
        column.addView(name);
        status = text(13, 0x99FFFFFF, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.topMargin = Ui.dp(16);
        column.addView(status, sp);

        LinearLayout tiles = new LinearLayout(this);
        tiles.setGravity(Gravity.CENTER);
        tile(tiles, GlyphIcon.PLAY, "VIDEOS", PlayerActivity.class, false);
        tile(tiles, GlyphIcon.PHOTO, "PHOTOS", PhotoActivity.class, true);
        tile(tiles, GlyphIcon.DOC, "PDF", PdfActivity.class, true);
        tile(tiles, GlyphIcon.WRITE, "WRITE", WriteActivity.class, true);
        tile(tiles, GlyphIcon.ADD, "MAKE PDF", PdfMakerActivity.class, true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Ui.dp(56);
        column.addView(tiles, tp);

        TextView tests = text(13, 0x80FFFFFF, false);
        tests.setText("Display tests");
        tests.setPadding(Ui.dp(20), Ui.dp(12), Ui.dp(20), Ui.dp(12));
        Ui.pressable(tests, 0.94f, () -> startActivity(new Intent(this, MainActivity.class)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(40);
        column.addView(tests, lp);

        root.addView(column, match());
        finishLayout();
    }

    private void tile(LinearLayout row, int icon, String label, Class<?> screen, boolean gap) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new Ui.Glass(Ui.dp(32), Ui.GLASS));
        t.addView(new GlyphIcon(this, icon, false, 0.5f), new LinearLayout.LayoutParams(Ui.dp(72), Ui.dp(72)));
        DotText d = new DotText(this, Ui.dp(2.6f), Ui.WHITE, false);
        d.setText(label);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-2, -2);
        dp.topMargin = Ui.dp(18);
        t.addView(d, dp);
        Ui.pressable(t, 0.94f, () -> startActivity(new Intent(this, screen)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(176), Ui.dp(176));
        if (gap) p.leftMargin = Ui.dp(24);
        row.addView(t, p);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
