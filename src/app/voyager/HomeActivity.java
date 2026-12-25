package app.voyager;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Start screen, built for a phone in portrait first: a clean title, filters, a coloured card
 * for each tool, recent files, and a banner while a monitor is connected. The + button at the
 * bottom opens quick actions; the dots at the top open everything else.
 */
public class HomeActivity extends GlassActivity {
    /** A tool's card: icon, name, one line about it, screen, filter, and its colours (top, bottom, name). */
    private static final class Tool {
        final int icon, kind, top, bottom, ink;
        final String name, about;
        final Class<?> screen;
        Tool(int icon, String name, String about, Class<?> screen, int kind, int top, int bottom, int ink) {
            this.icon = icon;
            this.name = name;
            this.about = about;
            this.screen = screen;
            this.kind = kind;
            this.top = top;
            this.bottom = bottom;
            this.ink = ink;
        }
    }

    private static final int ALL = 0, PHOTOS = 1, PDFS = 2, DOCUMENTS = 3, VIDEOS = 4, PLANS = 5;
    private static final String[] FILTERS = {"All", "Photos", "PDFs", "Documents", "Videos", "Plans"};

    // Jupiter's colours: its gold and ochre belts, the red spot, the brown bands, the blue-grey poles.
    private static final Tool[] TOOLS = {
            new Tool(GlyphIcon.PHOTO, "Photos", "View and present", PhotoActivity.class, PHOTOS, 0xF0B98A36, 0xF0735218, 0xFFFFE4A6),
            new Tool(GlyphIcon.FILTER, "Edit photo", "Crop, adjust, add text", EditorActivity.class, PHOTOS, 0xF0B5573D, 0xF0662A1C, 0xFFFFCDB8),
            new Tool(GlyphIcon.BRUSH, "Draw", "Brushes and layers", DrawActivity.class, PHOTOS, 0xF0C2654E, 0xF05E2618, 0xFFFFD3C4),
            new Tool(GlyphIcon.DOC, "PDF", "Read and draw on", PdfActivity.class, PDFS, 0xF09A7859, 0xF0573F2C, 0xFFF7E5CF),
            new Tool(GlyphIcon.PAGES, "PDF tools", "Merge, split, compress", PdfToolsActivity.class, PDFS, 0xF07D5237, 0xF03B2416, 0xFFF3CFAA),
            new Tool(GlyphIcon.ADD, "Make PDF", "Pictures into a PDF", PdfMakerActivity.class, PDFS, 0xF0C7772F, 0xF0733712, 0xFFFFE1BC),
            new Tool(GlyphIcon.WRITE, "Write", "Documents, like Word", WriteActivity.class, DOCUMENTS, 0xF04D6573, 0xF024323B, 0xFFD8E8EF),
            new Tool(GlyphIcon.PLAY, "Videos", "Play here or on a monitor", PlayerActivity.class, VIDEOS, 0xF06A3A50, 0xF0331828, 0xFFF2C9DA),
            new Tool(GlyphIcon.CALENDAR, "Calendar", "Events and reminders", CalendarActivity.class, PLANS, 0xF0A8643A, 0xF0502A14, 0xFFFFD9B5),
            new Tool(GlyphIcon.NOTE, "Notes", "Notes and checklists", NotesActivity.class, PLANS, 0xF06B7F4A, 0xF0323D20, 0xFFE4EDC9)};

    private static final int OPEN_FILE = 41;

    private FrameLayout content;
    private LinearLayout banner, recentRow, recentBox, chips;
    private FrameLayout grid;
    private TextView bannerDetail, bannerShowing, recentEmpty, recentClear;
    private GlassSwitch send;
    private DisplayManager.DisplayListener displays;
    private int filter = ALL;
    private int inner;
    // The + menu and the dots menu, drawn over the screen while open.
    private View scrim, plus;
    private LinearLayout quick, dropdown;
    private boolean entered;

    private final Runnable tick = new Runnable() {
        public void run() {
            updateBanner();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        content = new FrameLayout(this);
        root.addView(content, match());
        build();
        finishLayout();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // Turning the phone changes how many cards fit in a row.
        Ui.init(this);
        build();
        updateBanner();
        updateRecents();
    }

    private Typeface heading() { return Ui.face(this, "Montserrat-Bold"); }

    private void build() {
        content.removeAllViews();
        quick = dropdown = null;
        int width = getResources().getDisplayMetrics().widthPixels;
        boolean phone = Ui.compact(this);
        int pad = Ui.dp(phone ? 20 : 36);
        inner = width - 2 * pad;

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(pad, Ui.dp(20), pad, Ui.dp(128));

        // The mark, and the menu of everything else.
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.voyager_silhouette);
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mark.setContentDescription("Voyager");
        // The drawing keeps the app icon's margins; shown larger here, from its left edge.
        mark.setPivotX(0);
        mark.setScaleX(1.7f);
        mark.setScaleY(1.7f);
        top.addView(mark, new LinearLayout.LayoutParams(Ui.dp(56), Ui.dp(56)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        GlyphIcon dots = new GlyphIcon(this, GlyphIcon.DOTS, true, 0.62f);
        dots.setContentDescription("More");
        Ui.pressable(dots, 0.9f, this::toggleDropdown);
        top.addView(dots, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        column.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(this);
        title.setTypeface(heading());
        title.setTextSize(phone ? 38 : 48);
        title.setTextColor(Ui.WHITE);
        title.setText("Voyager");
        title.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Ui.dp(phone ? 22 : 30);
        column.addView(title, tp);
        TextView tagline = text(15, 0x99FFF1E0, false);
        tagline.setGravity(Gravity.START);
        tagline.setText("Photos, PDFs, documents and plans. Works offline.");
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, -2);
        gp.topMargin = Ui.dp(8);
        column.addView(tagline, gp);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setClipToPadding(false);
        chipScroll.setClipChildren(false);
        chips = new LinearLayout(this);
        chips.setClipChildren(false);
        chips.setPadding(0, Ui.dp(6), Ui.dp(8), Ui.dp(6));
        for (int i = 0; i < FILTERS.length; i++) {
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, Ui.dp(44));
            if (i > 0) cp.leftMargin = Ui.dp(10);
            chips.addView(chip(i), cp);
        }
        chipScroll.addView(chips);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = Ui.dp(20);
        column.addView(chipScroll, sp);

        banner = buildBanner();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Math.min(inner, Ui.dp(720)), -2);
        bl.topMargin = Ui.dp(18);
        column.addView(banner, bl);

        grid = new FrameLayout(this);
        grid.setClipChildren(false);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2);
        gl.topMargin = Ui.dp(18);
        column.addView(grid, gl);
        fillGrid(!entered);
        entered = true;

        recentBox = buildRecents();
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.topMargin = Ui.dp(32);
        column.addView(recentBox, rl);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        column.setClipChildren(false);
        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2));
        content.addView(scroll, match());

        scrim = new View(this);
        scrim.setBackgroundColor(0xB0080504);
        scrim.setAlpha(0);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeMenus());
        content.addView(scrim, match());

        content.addView(buildDock(), new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        updateChips();
    }

    // ---------------------------------------------------------------- filters

    private View chip(int index) {
        TextView c = new TextView(this);
        c.setText(FILTERS[index]);
        c.setTextSize(15);
        c.setGravity(Gravity.CENTER);
        c.setPadding(Ui.dp(20), 0, Ui.dp(20), 0);
        c.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        Ui.pressable(c, 0.9f, () -> {
            if (filter == index) return;
            filter = index;
            updateChips();
            fillGrid(true);
            updateRecents();
        });
        return c;
    }

    private void updateChips() {
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView c = (TextView) chips.getChildAt(i);
            boolean on = i == filter;
            c.setBackground(on ? new Ui.Glass(-1, 0xFFEBC071, 0xFFD08A45) : new Ui.Glass(-1, Ui.GLASS));
            c.setTextColor(on ? 0xFF2A1A0E : Ui.WHITE);
            c.setSelected(on);
        }
    }

    private static boolean shows(int filter, int kind) { return filter == ALL || filter == kind; }

    private static int kindOf(String tool) {
        switch (tool) {
            case Recents.PHOTOS: return PHOTOS;
            case Recents.WRITE: return DOCUMENTS;
            case Recents.VIDEOS: return VIDEOS;
            default: return PDFS;
        }
    }

    // ---------------------------------------------------------------- tool cards

    /**
     * Phone in portrait: two cards per row, and a last odd card across the whole row. Wider
     * screens: as many cards per row as fit, in rows as even as possible.
     */
    private void fillGrid(boolean animate) {
        grid.removeAllViews();
        ArrayList<Tool> shown = new ArrayList<>();
        for (Tool t : TOOLS) if (shows(filter, t.kind)) shown.add(t);
        int n = shown.size();
        int gap = Ui.dp(Ui.compact(this) ? 14 : 20);
        int least = Ui.dp(210);
        int columns = Math.max(2, Math.min(n, (inner + gap) / (least + gap)));
        if (n > 1 && columns < n) {
            // Rows as even as possible: 7 cards on 4 columns become 4 + 3.
            int rows = (n + columns - 1) / columns;
            columns = Math.max(2, (n + rows - 1) / rows);
        }
        if (n == 1) columns = 2;
        int cardW = (inner - gap * (columns - 1)) / columns;
        int cardH = Math.min(Math.round(cardW * (columns <= 2 ? 0.8f : 0.7f)), Ui.dp(190));
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        LinearLayout line = null;
        for (int i = 0; i < n; i++) {
            if (i % columns == 0) {
                line = new LinearLayout(this);
                line.setClipChildren(false);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) lp.topMargin = gap;
                rows.addView(line, lp);
            }
            // The last row's cards share the whole row, so a card alone spans it.
            int lastRow = (n - 1) / columns * columns, inLast = n - lastRow;
            int w = i >= lastRow && inLast < columns ? (inner - gap * (inLast - 1)) / inLast : cardW;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, cardH);
            if (i % columns != 0) p.leftMargin = gap;
            View card = card(shown.get(i), cardH);
            line.addView(card, p);
            if (animate) enter(card, i);
        }
        grid.addView(rows, new FrameLayout.LayoutParams(-1, -2));
    }

    /** Cards come in one after another, rising and settling like jelly. */
    private static void enter(View v, int order) {
        v.setAlpha(0);
        v.setScaleX(0.92f);
        v.setScaleY(0.92f);
        v.setTranslationY(Ui.dp(18));
        v.animate().alpha(1).scaleX(1).scaleY(1).translationY(0).setStartDelay(40L * order)
                .setDuration(620).setInterpolator(Ui.JELLY).start();
    }

    private View card(Tool t, int height) {
        FrameLayout c = new FrameLayout(this);
        c.setBackground(new Ui.Glass(Ui.dp(30), t.top, t.bottom));
        int icon = Math.min(Ui.dp(64), Math.round(height * 0.4f));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(icon, icon, Gravity.TOP | Gravity.END);
        ip.topMargin = ip.rightMargin = Ui.dp(14);
        c.addView(new GlyphIcon(this, t.icon, false, 0.62f), ip);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setTypeface(Ui.face(this, "PlayfairDisplay-Bold"));
        name.setTextSize(Ui.compact(this) ? 27 : 32);
        name.setTextColor(t.ink);
        name.setIncludeFontPadding(false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setText(t.name);
        words.addView(name);
        TextView about = new TextView(this);
        about.setTextSize(13);
        about.setTextColor(0xB3FFF4E6);
        about.setSingleLine(true);
        about.setEllipsize(TextUtils.TruncateAt.END);
        about.setText(t.about);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
        ap.topMargin = Ui.dp(4);
        words.addView(about, ap);
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START);
        wp.leftMargin = wp.rightMargin = Ui.dp(18);
        wp.bottomMargin = Ui.dp(16);
        c.addView(words, wp);

        // Read aloud by TalkBack.
        c.setContentDescription(t.name);
        Ui.pressable(c, 0.94f, () -> startActivity(new Intent(this, t.screen)));
        return c;
    }

    // ---------------------------------------------------------------- the + button and its menu

    private View buildDock() {
        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setPadding(Ui.dp(7), Ui.dp(7), Ui.dp(7), Ui.dp(7));
        dock.setBackground(new Ui.Glass(-1, 0xCC241914));
        dock.setClipChildren(false);

        FrameLayout add = new FrameLayout(this);
        add.setBackground(new Ui.Glass(-1, 0xFFF6ECDF, 0xFFE9D7BF));
        GlyphIcon cross = new GlyphIcon(this, GlyphIcon.ADD, false, 0.7f);
        cross.setColor(0xFF2A1A0E);
        cross.setAccent(0x00000000);
        add.addView(cross, new FrameLayout.LayoutParams(-1, -1));
        add.setContentDescription("New");
        plus = cross;
        Ui.pressable(add, 0.9f, this::toggleQuick);
        dock.addView(add, new LinearLayout.LayoutParams(Ui.dp(60), Ui.dp(60)));

        GlyphIcon open = new GlyphIcon(this, GlyphIcon.OPEN, true, 0.5f);
        open.setContentDescription("Open a file");
        Ui.pressable(open, 0.9f, this::openFile);
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52));
        op.leftMargin = Ui.dp(8);
        dock.addView(open, op);

        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = Ui.dp(24);
        dock.setLayoutParams(p);
        return dock;
    }

    /** Quick actions: icon colour, icon, words, and what they do. */
    private Object[][] actions() {
        return new Object[][] {
                {0xFF4F86B8, GlyphIcon.WRITE, "New document", (Runnable) () ->
                        startActivity(new Intent(this, WriteActivity.class).putExtra(WriteActivity.NEW, true))},
                {0xFF3F9A88, GlyphIcon.OPEN, "Open a file", (Runnable) this::openFile},
                {0xFFE0913C, GlyphIcon.ADD, "Photos to PDF", (Runnable) () -> startActivity(new Intent(this, PdfMakerActivity.class))},
                {0xFFC9573D, GlyphIcon.PAGES, "Combine PDFs", (Runnable) () -> startActivity(new Intent(this, PdfToolsActivity.class))},
                {0xFFB98A36, GlyphIcon.FILTER, "Edit a photo", (Runnable) () -> startActivity(new Intent(this, EditorActivity.class))},
                {0xFF7A5BA8, GlyphIcon.PHOTO, "Show photos", (Runnable) () -> startActivity(new Intent(this, PhotoActivity.class))},
                {0xFFB04C66, GlyphIcon.PLAY, "Play a video", (Runnable) () -> startActivity(new Intent(this, PlayerActivity.class))}};
    }

    private void toggleQuick() {
        if (quick != null) {
            closeMenus();
            return;
        }
        closeDropdown();
        quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.VERTICAL);
        quick.setGravity(Gravity.CENTER_HORIZONTAL);
        quick.setClipChildren(false);
        Object[][] list = actions();
        for (int i = 0; i < list.length; i++) {
            Object[] a = list[i];
            View pill = actionPill((int) a[0], (int) a[1], (String) a[2], (Runnable) a[3]);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, Ui.dp(58));
            if (i > 0) p.topMargin = Ui.dp(12);
            quick.addView(pill, p);
            // From the + button upwards: the nearest pill first.
            int fromBottom = list.length - 1 - i;
            pill.setAlpha(0);
            pill.setScaleX(0.5f);
            pill.setScaleY(0.5f);
            pill.setTranslationY(Ui.dp(30) + Ui.dp(8) * fromBottom);
            pill.animate().alpha(1).scaleX(1).scaleY(1).translationY(0).setStartDelay(28L * fromBottom)
                    .setDuration(560).setInterpolator(Ui.JELLY).start();
        }
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = Ui.dp(24 + 74 + 16);
        content.addView(quick, content.indexOfChild(scrim) + 1, p);
        showScrim(true);
        plus.animate().rotation(45).setDuration(420).setInterpolator(Ui.JELLY).start();
    }

    private View actionPill(int color, int icon, String words, Runnable action) {
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Ui.dp(7), 0, Ui.dp(24), 0);
        pill.setBackground(new Ui.Glass(-1, 0xE62A1E18));
        FrameLayout dot = new FrameLayout(this);
        dot.setBackground(new Ui.Glass(-1, color, darker(color)));
        GlyphIcon g = new GlyphIcon(this, icon, false, 0.55f);
        g.setColor(0xFFFFFFFF);
        g.setAccent(0xCCFFFFFF);
        dot.addView(g, new FrameLayout.LayoutParams(-1, -1));
        pill.addView(dot, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        TextView t = new TextView(this);
        t.setText(words);
        t.setTextSize(16);
        t.setTextColor(Ui.WHITE);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = Ui.dp(14);
        pill.addView(t, tp);
        pill.setContentDescription(words);
        Ui.pressable(pill, 0.92f, () -> {
            closeMenus();
            action.run();
        });
        return pill;
    }

    private static int darker(int c) {
        return 0xFF000000 | (Math.round(((c >> 16) & 255) * 0.7f) << 16) | (Math.round(((c >> 8) & 255) * 0.7f) << 8)
                | Math.round((c & 255) * 0.7f);
    }

    private void showScrim(boolean on) {
        scrim.animate().cancel();
        if (on) {
            scrim.setVisibility(View.VISIBLE);
            scrim.animate().alpha(1).setStartDelay(0).setDuration(220).setInterpolator(Ui.EASE).withEndAction(null).start();
        } else {
            scrim.animate().alpha(0).setStartDelay(0).setDuration(200).setInterpolator(Ui.EASE)
                    .withEndAction(() -> scrim.setVisibility(View.GONE)).start();
        }
    }

    private void closeMenus() {
        if (quick != null) {
            final LinearLayout q = quick;
            quick = null;
            int n = q.getChildCount();
            for (int i = 0; i < n; i++) {
                View pill = q.getChildAt(i);
                pill.animate().alpha(0).scaleX(0.7f).scaleY(0.7f).translationY(Ui.dp(20)).setStartDelay(15L * i)
                        .setDuration(180).setInterpolator(Ui.EASE).start();
            }
            handler.postDelayed(() -> content.removeView(q), 180 + 15L * n);
            plus.animate().rotation(0).setDuration(420).setInterpolator(Ui.JELLY).start();
        }
        closeDropdown();
        showScrim(false);
    }

    // ---------------------------------------------------------------- the dots menu

    private void toggleDropdown() {
        if (dropdown != null) {
            closeMenus();
            return;
        }
        if (quick != null) closeMenus();
        dropdown = new LinearLayout(this);
        dropdown.setOrientation(LinearLayout.VERTICAL);
        dropdown.setPadding(0, Ui.dp(10), 0, Ui.dp(10));
        dropdown.setBackground(new Ui.Glass(Ui.dp(26), 0xF2302018, 0xF21C120D));
        dropdown.setElevation(Ui.dp(12));
        menuRow(GlyphIcon.MONITOR, "Cast to TV", this::castToTv);
        menuRow(GlyphIcon.MONITOR, "Diagnostics", () -> startActivity(new Intent(this, DisplayDiagnosticsActivity.class)));
        if (!Recents.load(this).isEmpty()) menuRow(GlyphIcon.CLEAR, "Clear recent files", () -> {
            for (Recents.Entry e : Recents.load(this)) Recents.remove(this, e);
            updateRecents();
        });
        menuRow(GlyphIcon.CHECK, "About Voyager", () -> show("Voyager " + version() + ". Works offline; nothing leaves your phone."));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Ui.dp(260), -2, Gravity.TOP | Gravity.END);
        p.topMargin = Ui.dp(20 + 60);
        p.rightMargin = Ui.dp(Ui.compact(this) ? 20 : 36);
        content.addView(dropdown, p);
        dropdown.setPivotX(Ui.dp(250));
        dropdown.setPivotY(0);
        dropdown.setAlpha(0);
        dropdown.setScaleX(0.8f);
        dropdown.setScaleY(0.6f);
        dropdown.animate().alpha(1).scaleX(1).scaleY(1).setDuration(520).setInterpolator(Ui.JELLY).start();
        scrim.setVisibility(View.VISIBLE);
        scrim.setAlpha(0.01f);   // catches the tap outside, without dimming
    }

    private void menuRow(int icon, String words, Runnable action) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(20), 0, Ui.dp(20), 0);
        r.addView(new GlyphIcon(this, icon, false, 0.6f), new LinearLayout.LayoutParams(Ui.dp(26), Ui.dp(26)));
        TextView t = new TextView(this);
        t.setText(words);
        t.setTextSize(16);
        t.setTextColor(Ui.WHITE);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = Ui.dp(16);
        r.addView(t, tp);
        r.setContentDescription(words);
        Ui.pressable(r, 0.97f, () -> {
            closeMenus();
            action.run();
        });
        dropdown.addView(r, new LinearLayout.LayoutParams(-1, Ui.dp(52)));
    }

    private void closeDropdown() {
        if (dropdown == null) return;
        final View d = dropdown;
        dropdown = null;
        d.animate().alpha(0).scaleX(0.9f).scaleY(0.8f).setDuration(160).setInterpolator(Ui.EASE)
                .withEndAction(() -> content.removeView(d)).start();
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- open any file

    private void openFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/pdf", "image/*", "video/*",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/markdown", "text/plain"});
        startActivityForResult(i, OPEN_FILE);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != OPEN_FILE || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        Class<?> screen = screenFor(getContentResolver().getType(uri), uri.toString());
        if (screen == null) {
            show("Voyager opens PDFs, photos, videos, Word, Markdown and text files.");
            return;
        }
        startActivity(new Intent(this, screen).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    /** The tool that opens a file of this type. */
    static Class<?> screenFor(String mime, String name) {
        String m = mime == null ? "" : mime;
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        if (m.equals("application/pdf") || n.endsWith(".pdf")) return PdfActivity.class;
        if (m.startsWith("image/")) return PhotoActivity.class;
        if (m.startsWith("video/")) return PlayerActivity.class;
        if (m.contains("wordprocessingml") || m.startsWith("text/") || n.endsWith(".docx") || n.endsWith(".md")
                || n.endsWith(".txt")) return WriteActivity.class;
        return null;
    }

    @Override
    protected void onBack() {
        if (quick != null || dropdown != null) closeMenus();
        else super.onBack();
    }

    // ---------------------------------------------------------------- monitor banner

    private LinearLayout buildBanner() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(new Ui.Glass(Ui.dp(28), Ui.GLASS));
        b.setPadding(Ui.dp(20), Ui.dp(16), Ui.dp(20), Ui.dp(16));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        GlyphIcon icon = new GlyphIcon(this, GlyphIcon.MONITOR, false, 0.6f);
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setTypeface(heading());
        title.setTextSize(17);
        title.setTextColor(Ui.WHITE);
        title.setText("Monitor connected");
        words.addView(title, new LinearLayout.LayoutParams(-2, -2));
        bannerDetail = text(12, 0x99FFFFFF, false);
        bannerDetail.setGravity(Gravity.START);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-2, -2);
        dp.topMargin = Ui.dp(4);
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

        TextView cast = text(14, Ui.OCHRE, false);
        cast.setGravity(Gravity.START);
        cast.setText("Cast to another TV");
        cast.setContentDescription("Cast to TV");
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, Ui.dp(36));
        cp.topMargin = Ui.dp(6);
        b.addView(cast, cp);
        Ui.pressable(cast, 0.95f, this::castToTv);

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
        for (Tool t : TOOLS) if (t.screen == screen) return t.name;
        return "a tool";
    }

    // ---------------------------------------------------------------- recent files

    private LinearLayout buildRecents() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setTypeface(heading());
        title.setTextSize(22);
        title.setTextColor(Ui.WHITE);
        title.setText("Recent");
        head.addView(title);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        recentClear = text(14, 0x99FFFFFF, false);
        recentClear.setText("Clear");
        recentClear.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(4), Ui.dp(8));
        Ui.pressable(recentClear, 0.9f, () -> {
            for (Recents.Entry e : Recents.load(this)) Recents.remove(this, e);
            updateRecents();
        });
        head.addView(recentClear);
        box.addView(head);

        recentEmpty = text(14, 0x80FFFFFF, false);
        recentEmpty.setGravity(Gravity.START);
        recentEmpty.setSingleLine(false);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.topMargin = Ui.dp(10);
        box.addView(recentEmpty, ep);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        recentRow = new LinearLayout(this);
        recentRow.setClipChildren(false);
        recentRow.setPadding(0, Ui.dp(4), Ui.dp(24), Ui.dp(8));
        scroll.addView(recentRow);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = Ui.dp(12);
        box.addView(scroll, sp);
        return box;
    }

    private void updateRecents() {
        if (recentRow == null) return;
        List<Recents.Entry> all = Recents.load(this);
        ArrayList<Recents.Entry> list = new ArrayList<>();
        for (Recents.Entry e : all) if (shows(filter, kindOf(e.tool))) list.add(e);
        recentRow.removeAllViews();
        recentEmpty.setText(all.isEmpty() ? "Photos, PDFs, documents and videos you open will appear here."
                : "Nothing recent of this kind.");
        recentEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        recentClear.setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < list.size(); i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(220), -2);
            if (i > 0) p.leftMargin = Ui.dp(14);
            recentRow.addView(recentCard(list.get(i)), p);
        }
    }

    private View recentCard(Recents.Entry e) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new Ui.Glass(Ui.dp(26), 0x40FFE6CC, 0x1AFFE6CC));
        card.setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(14));
        int icon;
        String kind;
        switch (e.tool) {
            case Recents.PHOTOS: icon = GlyphIcon.PHOTO; kind = "Photos"; break;
            case Recents.WRITE: icon = GlyphIcon.WRITE; kind = "Document"; break;
            case Recents.VIDEOS: icon = GlyphIcon.PLAY; kind = "Video"; break;
            default: icon = GlyphIcon.DOC; kind = "PDF"; break;
        }
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(new GlyphIcon(this, icon, false, 0.6f), new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        TextView sub = text(13, 0xB3FFF1E0, false);
        sub.setText(kind);
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-2, -2);
        kp.leftMargin = Ui.dp(8);
        head.addView(sub, kp);
        card.addView(head);
        TextView name = new TextView(this);
        name.setTypeface(Ui.face(this, "Montserrat-Bold"));
        name.setTextSize(16);
        name.setTextColor(0xFFF3D9B0);
        // Always two lines tall, so every card is the same height and long names are not cut.
        name.setLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setText(e.name);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.topMargin = Ui.dp(10);
        card.addView(name, np);
        TextView when = text(12, 0x80FFF1E0, false);
        when.setGravity(Gravity.END);
        when.setText(e.time > 0 ? DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(e.time)) : "");
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1, -2);
        wp.topMargin = Ui.dp(8);
        card.addView(when, wp);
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
        closeMenus();
        super.onPause();
    }

    /** For tests: opens the + menu or the dots menu. */
    void openQuick() { if (quick == null) toggleQuick(); }

    void openDropdown() { if (dropdown == null) toggleDropdown(); }

    ViewGroup quickMenu() { return quick; }
}
