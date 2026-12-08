package app.voyager;

import android.content.Intent;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Start screen: equal glass tiles, one per tool, in as many columns as fit. */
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
        name.setText("VOYAGER");
        column.addView(name);
        status = text(13, 0x99FFFFFF, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.topMargin = Ui.dp(16);
        column.addView(status, sp);

        // Tiles in as many columns as fit across the screen; a short last row is centred.
        Object[][] tools = {
                {GlyphIcon.PLAY, "VIDEOS", PlayerActivity.class},
                {GlyphIcon.PHOTO, "PHOTOS", PhotoActivity.class},
                {GlyphIcon.DOC, "PDF", PdfActivity.class},
                {GlyphIcon.WRITE, "WRITE", WriteActivity.class},
                {GlyphIcon.ADD, "MAKE PDF", PdfMakerActivity.class}};
        int tile = Ui.dp(176), gap = Ui.dp(24);
        int width = getResources().getDisplayMetrics().widthPixels - 2 * Ui.dp(24);
        int columns = Math.max(1, Math.min(tools.length, (width + gap) / (tile + gap)));
        if (columns < tools.length && columns > 1) {
            // Rows as even as possible: 5 tiles on 4 columns become 3 + 2.
            int rows = (tools.length + columns - 1) / columns;
            columns = (tools.length + rows - 1) / rows;
        }
        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.VERTICAL);
        tiles.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout line = null;
        for (int i = 0; i < tools.length; i++) {
            if (i % columns == 0) {
                line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                if (i > 0) lp.topMargin = gap;
                tiles.addView(line, lp);
            }
            tile(line, (int) tools[i][0], (String) tools[i][1], (Class<?>) tools[i][2], i % columns != 0);
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Ui.dp(56);
        column.addView(tiles, tp);

        TextView tests = text(13, 0x80FFFFFF, false);
        tests.setText("Diagnostics");
        tests.setPadding(Ui.dp(20), Ui.dp(12), Ui.dp(20), Ui.dp(12));
        Ui.pressable(tests, 0.94f, () -> startActivity(new Intent(this, DisplayDiagnosticsActivity.class)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(40);
        column.addView(tests, lp);

        // Scrolls when the screen is too short, like a phone on its side.
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        column.setPadding(0, Ui.dp(40), 0, Ui.dp(40));
        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, match());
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
