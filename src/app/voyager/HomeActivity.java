package app.voyager;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Start screen, built for a phone in portrait first: large tiles for each tool, recent files,
 * and a banner while a monitor is connected. Wider screens get more tiles per row.
 */
public class HomeActivity extends GlassActivity {
    private static final Object[][] TOOLS = {
            {GlyphIcon.PHOTO, "PHOTOS", PhotoActivity.class},
            {GlyphIcon.FILTER, "EDIT PHOTO", EditorActivity.class},
            {GlyphIcon.DOC, "PDF", PdfActivity.class},
            {GlyphIcon.TABLE, "PDF TOOLS", PdfToolsActivity.class},
            {GlyphIcon.ADD, "MAKE PDF", PdfMakerActivity.class},
            {GlyphIcon.WRITE, "WRITE", WriteActivity.class},
            {GlyphIcon.PLAY, "VIDEOS", PlayerActivity.class}};

    private FrameLayout content;
    private LinearLayout banner, recentRow;
    private TextView bannerDetail, bannerShowing, recentEmpty, recentClear;
    private GlassSwitch send;
    private DisplayManager.DisplayListener displays;

    private final Runnable tick = new Runnable() {
        public void run() {
            updateBanner();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF15151A, 0xFF050506, 0xFF1A1416}));
        content = new FrameLayout(this);
        root.addView(content, match());
        build();
        finishLayout();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // Turning the phone changes how many tiles fit in a row.
        Ui.init(this);
        build();
        updateBanner();
        updateRecents();
    }

    private void build() {
        content.removeAllViews();
        int width = getResources().getDisplayMetrics().widthPixels;
        int pad = Ui.dp(Ui.compact(this) ? 20 : 32);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(pad, Ui.dp(40), pad, Ui.dp(32));

        DotText name = new DotText(this, Ui.dp(6), Ui.WHITE, true);
        name.setText("VOYAGER");
        column.addView(name);
        TextView tagline = text(13, 0x99FFFFFF, false);
        tagline.setText("Photos, PDFs and documents. Works offline.");
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.topMargin = Ui.dp(14);
        column.addView(tagline, tl);

        int inner = width - 2 * pad;
        banner = buildBanner();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Math.min(inner, Ui.dp(720)), -2);
        bl.topMargin = Ui.dp(28);
        column.addView(banner, bl);

        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-2, -2);
        gl.topMargin = Ui.dp(28);
        column.addView(buildTiles(inner), gl);

        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(Math.min(inner, Ui.dp(1000)), -2);
        rl.topMargin = Ui.dp(36);
        column.addView(buildRecents(), rl);

        TextView diagnostics = text(13, 0x80FFFFFF, false);
        diagnostics.setText("Diagnostics");
        diagnostics.setPadding(Ui.dp(20), Ui.dp(12), Ui.dp(20), Ui.dp(12));
        Ui.pressable(diagnostics, 0.94f, () -> startActivity(new Intent(this, DisplayDiagnosticsActivity.class)));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.topMargin = Ui.dp(28);
        column.addView(diagnostics, dl);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2));
        content.addView(scroll, match());
    }

    // ---------------------------------------------------------------- tiles

    /**
     * Phone in portrait: two large tiles per row as wide as the screen allows, and a last odd
     * tile across the whole row. Wider screens: square tiles, as many per row as fit, in rows
     * as even as possible.
     */
    private View buildTiles(int inner) {
        int gap = Ui.dp(Ui.compact(this) ? 14 : 24);
        int square = Ui.dp(176);
        int columns = Math.max(1, Math.min(TOOLS.length, (inner + gap) / (square + gap)));
        int tileW, tileH;
        if (columns <= 2) {
            columns = 2;
            tileW = (inner - gap) / 2;
            tileH = Math.min(Math.round(tileW * 0.86f), Ui.dp(200));
        } else {
            if (columns < TOOLS.length) {
                // Rows as even as possible: 5 tiles on 4 columns become 3 + 2.
                int rows = (TOOLS.length + columns - 1) / columns;
                columns = (TOOLS.length + rows - 1) / rows;
            }
            tileW = tileH = square;
        }
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout line = null;
        for (int i = 0; i < TOOLS.length; i++) {
            if (i % columns == 0) {
                line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                if (i > 0) lp.topMargin = gap;
                grid.addView(line, lp);
            }
            boolean lastAlone = columns == 2 && i == TOOLS.length - 1 && i % 2 == 0;
            int w = lastAlone ? 2 * tileW + gap : tileW;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, tileH);
            if (i % columns != 0) p.leftMargin = gap;
            line.addView(tile((int) TOOLS[i][0], (String) TOOLS[i][1], (Class<?>) TOOLS[i][2], tileH), p);
        }
        return grid;
    }

    private View tile(int icon, String label, Class<?> screen, int height) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new Ui.Glass(Ui.dp(32), Ui.GLASS));
        int glyph = Math.min(Ui.dp(72), Math.round(height * 0.42f));
        t.addView(new GlyphIcon(this, icon, false, 0.5f), new LinearLayout.LayoutParams(glyph, glyph));
        DotText d = new DotText(this, Ui.dp(2.6f), Ui.WHITE, false);
        d.setText(label);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-2, -2);
        dp.topMargin = Math.round(height * 0.09f);
        t.addView(d, dp);
        // Read aloud by TalkBack, as the dot-matrix label is drawn, not text.
        t.setContentDescription(toolName(screen));
        Ui.pressable(t, 0.94f, () -> startActivity(new Intent(this, screen)));
        return t;
    }

    // ---------------------------------------------------------------- monitor banner

    private LinearLayout buildBanner() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(new Ui.Glass(Ui.dp(24), Ui.GLASS));
        b.setPadding(Ui.dp(20), Ui.dp(16), Ui.dp(20), Ui.dp(16));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        GlyphIcon icon = new GlyphIcon(this, GlyphIcon.MONITOR, false, 0.6f);
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        DotText title = new DotText(this, Ui.dp(2.2f), Ui.WHITE, false);
        title.setText("MONITOR CONNECTED");
        words.addView(title, new LinearLayout.LayoutParams(-2, -2));
        bannerDetail = text(12, 0x99FFFFFF, false);
        bannerDetail.setGravity(Gravity.START);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-2, -2);
        dp.topMargin = Ui.dp(6);
        words.addView(bannerDetail, dp);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
        wp.leftMargin = Ui.dp(14);
        head.addView(words, wp);
        b.addView(head);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text(15, Ui.WHITE, false);
        label.setGravity(Gravity.START);
        label.setText("Send to monitor");
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        send = new GlassSwitch(this, Ui.sendToMonitor(this));
        row.addView(send);
        Ui.pressable(row, 0.97f, () -> {
            send.toggle();
            Ui.setSendToMonitor(this, send.isOn());
            updateBanner();
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = Ui.dp(14);
        b.addView(row, rp);

        bannerShowing = text(13, 0xCCFFFFFF, false);
        bannerShowing.setGravity(Gravity.START);
        bannerShowing.setSingleLine(false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = Ui.dp(10);
        b.addView(bannerShowing, sp);
        Ui.pressable(bannerShowing, 0.97f, () -> {
            if (StageService.running != null) {
                StageService.stop(this);
                handler.postDelayed(this::updateBanner, 200);
            }
        });
        b.setVisibility(View.GONE);
        return b;
    }

    /** Shows the banner only while a monitor is connected, with what is on it now. */
    private void updateBanner() {
        if (banner == null) return;
        Display d = PlayerService.monitor(this);
        if (d == null) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
        Display.Mode m = d.getMode();
        bannerDetail.setText(d.getName() + "  ·  " + m.getPhysicalWidth() + " × " + m.getPhysicalHeight()
                + "  ·  " + Math.round(m.getRefreshRate()) + " Hz");
        String showing = StageService.running != null ? toolName(StageService.owner)
                : PlayerService.running != null ? "Videos" : null;
        if (showing != null) {
            bannerShowing.setText("Showing " + showing + " on the monitor.  Tap to stop.");
            bannerShowing.setClickable(StageService.running != null);
        } else if (send.isOn()) {
            bannerShowing.setText("Open a tool and it appears on the monitor. The phone keeps the controls.");
            bannerShowing.setClickable(false);
        } else {
            bannerShowing.setText("Tools stay on the phone. Each tool's monitor button still sends it.");
            bannerShowing.setClickable(false);
        }
    }

    private static String toolName(Class<?> screen) {
        if (screen == PhotoActivity.class) return "Photos";
        if (screen == EditorActivity.class) return "Edit photo";
        if (screen == PdfActivity.class) return "PDF";
        if (screen == PdfToolsActivity.class) return "PDF tools";
        if (screen == PdfMakerActivity.class) return "Make PDF";
        if (screen == WriteActivity.class) return "Write";
        if (screen == PlayerActivity.class) return "Videos";
        return "a tool";
    }

    // ---------------------------------------------------------------- recent files

    private View buildRecents() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        DotText title = new DotText(this, Ui.dp(2.2f), 0xB3FFFFFF, false);
        title.setText("RECENT FILES");
        head.addView(title);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        recentClear = text(13, 0x80FFFFFF, false);
        recentClear.setText("Clear");
        recentClear.setPadding(Ui.dp(12), Ui.dp(6), 0, Ui.dp(6));
        Ui.pressable(recentClear, 0.94f, () -> {
            for (Recents.Entry e : Recents.load(this)) Recents.remove(this, e);
            updateRecents();
        });
        head.addView(recentClear);
        box.addView(head);

        recentEmpty = text(13, 0x80FFFFFF, false);
        recentEmpty.setGravity(Gravity.START);
        recentEmpty.setSingleLine(false);
        recentEmpty.setText("Photos, PDFs, documents and videos you open will appear here.");
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.topMargin = Ui.dp(12);
        box.addView(recentEmpty, ep);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        recentRow = new LinearLayout(this);
        scroll.addView(recentRow);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = Ui.dp(12);
        box.addView(scroll, sp);
        return box;
    }

    private void updateRecents() {
        if (recentRow == null) return;
        List<Recents.Entry> list = Recents.load(this);
        recentRow.removeAllViews();
        recentEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        recentClear.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < list.size(); i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(156), -2);
            if (i > 0) p.leftMargin = Ui.dp(12);
            recentRow.addView(recentCard(list.get(i)), p);
        }
    }

    private View recentCard(Recents.Entry e) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new Ui.Glass(Ui.dp(20), Ui.GLASS));
        card.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        int icon;
        String kind;
        switch (e.tool) {
            case Recents.PHOTOS: icon = GlyphIcon.PHOTO; kind = "Photos"; break;
            case Recents.WRITE: icon = GlyphIcon.WRITE; kind = "Write"; break;
            case Recents.VIDEOS: icon = GlyphIcon.PLAY; kind = "Video"; break;
            default: icon = GlyphIcon.DOC; kind = "PDF"; break;
        }
        card.addView(new GlyphIcon(this, icon, false, 0.55f), new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30)));
        TextView name = text(13, Ui.WHITE, false);
        name.setGravity(Gravity.START);
        name.setSingleLine(false);
        // Always two lines tall, so every card is the same height and long names are not cut.
        name.setLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setText(e.name);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.topMargin = Ui.dp(8);
        card.addView(name, np);
        TextView sub = text(11, 0x80FFFFFF, false);
        sub.setGravity(Gravity.START);
        sub.setText(kind);
        card.addView(sub);
        card.setContentDescription("Open " + e.name + ", " + kind);
        Ui.pressable(card, 0.95f, () -> openRecent(e));
        return card;
    }

    /** Opens the entry in its tool, or drops it when the file was moved, deleted or is no longer shared. */
    private void openRecent(Recents.Entry e) {
        worker.execute(() -> {
            boolean ok;
            try (ParcelFileDescriptor f = getContentResolver().openFileDescriptor(e.first(), "r")) {
                ok = f != null;
            } catch (Exception ex) {
                Ui.warn("Recent file unavailable: " + e.first(), ex);
                ok = false;
            }
            final boolean available = ok;
            handler.post(() -> {
                if (!available) {
                    Recents.remove(this, e);
                    updateRecents();
                    show("That file is no longer available, so it was removed from Recent files.");
                    return;
                }
                Recents.add(this, e.tool, e.name, e.uris);
                startActivity(Recents.intent(this, e));
            });
        });
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        if (send != null && send.isOn() != Ui.sendToMonitor(this)) send.toggle();
        updateRecents();
        displays = StageService.watch(this, this::updateBanner);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        StageService.unwatch(this, displays);
        displays = null;
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
