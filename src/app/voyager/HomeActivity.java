package app.voyager;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Start screen, kept calm: the name, a search bar for files, four pinned tools, what is next
 * in the calendar, and recent files. Every other tool waits behind All tools; the + button
 * makes something new; the dots open everything else. A banner shows while a monitor is connected.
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

    private static final int PHOTOS = 1, PDFS = 2, DOCUMENTS = 3, VIDEOS = 4, PLANS = 5;
    /** The tools pinned to Home until the person chooses others. */
    static final String DEFAULT_PINS = "Files,Write,Calendar,Notes";
    static final int MAX_PINS = 4;

    // Jupiter's colours: its gold and ochre belts, the red spot, the brown bands, the blue-grey poles.
    private static final Tool[] TOOLS = {
            new Tool(GlyphIcon.FILES, "Files", "Every file on the device", FilesActivity.class, DOCUMENTS, 0xF0A88A4E, 0xF0574522, 0xFFFFEBC4),
            new Tool(GlyphIcon.PHOTO, "Photos", "View and present", PhotoActivity.class, PHOTOS, 0xF0B98A36, 0xF0735218, 0xFFFFE4A6),
            new Tool(GlyphIcon.FILTER, "Edit photo", "Crop, adjust, add text", EditorActivity.class, PHOTOS, 0xF0B5573D, 0xF0662A1C, 0xFFFFCDB8),
            new Tool(GlyphIcon.BRUSH, "Draw", "Brushes and layers", DrawActivity.class, PHOTOS, 0xF0C2654E, 0xF05E2618, 0xFFFFD3C4),
            new Tool(GlyphIcon.DOC, "PDF", "Read and draw on", PdfActivity.class, PDFS, 0xF09A7859, 0xF0573F2C, 0xFFF7E5CF),
            new Tool(GlyphIcon.PAGES, "PDF tools", "Merge, split, compress", PdfToolsActivity.class, PDFS, 0xF07D5237, 0xF03B2416, 0xFFF3CFAA),
            new Tool(GlyphIcon.ADD, "Make PDF", "Pictures into a PDF", PdfMakerActivity.class, PDFS, 0xF0C7772F, 0xF0733712, 0xFFFFE1BC),
            new Tool(GlyphIcon.WRITE, "Write", "Documents, like Word", WriteActivity.class, DOCUMENTS, 0xF04D6573, 0xF024323B, 0xFFD8E8EF),
            new Tool(GlyphIcon.PLAY, "Videos", "Play here or on a monitor", PlayerActivity.class, VIDEOS, 0xF06A3A50, 0xF0331828, 0xFFF2C9DA),
            new Tool(GlyphIcon.CALENDAR, "Calendar", "Events and reminders", CalendarActivity.class, PLANS, 0xF0A8643A, 0xF0502A14, 0xFFFFD9B5),
            new Tool(GlyphIcon.NOTE, "Notes", "Notes and checklists", NotesActivity.class, PLANS, 0xF06B7F4A, 0xF0323D20, 0xFFE4EDC9),
            new Tool(GlyphIcon.SHAPES, "Craft", "Posters, cards and widgets", WidgetMakerActivity.class, PHOTOS, 0xF08A4E7A, 0xF0402038, 0xFFF6D4EA)};

    private static final int OPEN_FILE = 41;

    private SharedPreferences prefs;
    private FrameLayout content;
    private ScrollView scroll;
    private LinearLayout banner, recentList, recentBox;
    private TextView bannerDetail, bannerShowing, recentEmpty, recentClear;
    private GlassSwitch send;
    private DisplayManager.DisplayListener displays;
    private int inner, sidePad, fullW;
    private TextView greetingLine;
    private LinearLayout todayBox, favouritesBox;
    /** A wide screen, such as a tablet in landscape: Home uses two columns across all of it. */
    private boolean wide;
    // The + menu, the dots menu and All tools, drawn over the screen while open.
    private View scrim, plus;
    private LinearLayout quick, dropdown;
    private FrameLayout drawer;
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
        prefs = getSharedPreferences("home", MODE_PRIVATE);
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
        boolean wasOpen = drawer != null;
        build();
        if (wasOpen) openAllTools();
        updateBanner();
        updateRecents();
    }

    private Typeface heading() { return Ui.face(this, "Montserrat-Bold"); }

    private void build() {
        content.removeAllViews();
        quick = dropdown = null;
        drawer = null;
        int width = getResources().getDisplayMetrics().widthPixels;
        boolean phone = Ui.compact(this);
        int pad = Ui.dp(phone ? 20 : 36);
        wide = width >= Ui.dp(900);
        if (wide) {
            // Across the whole screen, in two columns below the search bar.
            pad = Ui.dp(width >= Ui.dp(1300) ? 56 : 40);
            inner = width - 2 * pad;
        } else {
            // One comfortable column, centred.
            inner = Math.min(width - 2 * pad, Ui.dp(760));
            pad = (width - inner) / 2;
        }
        sidePad = pad;
        fullW = inner;

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(pad, Ui.dp(20), pad, Ui.dp(128));

        // The mark and the name on one line, and the menu of everything else.
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.voyager_silhouette);
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mark.setContentDescription("Voyager");
        mark.setScaleX(1.5f);
        mark.setScaleY(1.5f);
        top.addView(mark, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        TextView title = new TextView(this);
        title.setTypeface(heading());
        title.setTextSize(phone ? 28 : 34);
        title.setTextColor(Ui.WHITE);
        title.setText("Voyager");
        title.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin = Ui.dp(12);
        top.addView(title, tp);
        GlyphIcon dots = new GlyphIcon(this, GlyphIcon.DOTS, true, 0.62f);
        dots.setContentDescription("More");
        Ui.pressable(dots, 0.9f, this::toggleDropdown);
        top.addView(dots, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        column.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView today = text(15, 0x99FFF1E0, false);
        today.setGravity(Gravity.START);
        today.setText(Theme.greeting(java.time.LocalTime.now().getHour()) + "  ·  "
                + LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())));
        greetingLine = today;
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-2, -2);
        dp.topMargin = Ui.dp(10);
        column.addView(today, dp);

        // Search your files, as in Drive: opens Files with the search bar ready.
        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(new Ui.Glass(-1, Ui.GLASS));
        searchBar.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        searchBar.addView(new GlyphIcon(this, GlyphIcon.SEARCH, false, 0.5f), new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        TextView hint = text(16, 0x99FFF1E0, false);
        hint.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        hint.setText("Search your files");
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, -2, 1);
        hp.leftMargin = Ui.dp(8);
        searchBar.addView(hint, hp);
        searchBar.setContentDescription("Search your files");
        Ui.pressable(searchBar, 0.97f, () -> startActivity(new Intent(this, FilesActivity.class).putExtra(FilesActivity.SEARCH, "")));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(inner, Ui.dp(52));
        sp.topMargin = Ui.dp(20);
        column.addView(searchBar, sp);

        // On a wide screen the rest goes in two columns: tools on the left, the day on the right.
        LinearLayout outer = column, right = null;
        int gutter = Ui.dp(36), rightW = 0;
        if (wide) {
            LinearLayout row = new LinearLayout(this);
            row.setClipChildren(false);
            int leftW = Math.round((fullW - gutter) * 0.58f);
            rightW = fullW - gutter - leftW;
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setClipChildren(false);
            right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setClipChildren(false);
            row.addView(left, new LinearLayout.LayoutParams(leftW, -2));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(rightW, -2);
            rp.leftMargin = gutter;
            row.addView(right, rp);
            column.addView(row, new LinearLayout.LayoutParams(-1, -2));
            column = left;
            inner = leftW;
        }

        banner = buildBanner();
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(inner, -2);
        bl.topMargin = Ui.dp(18);
        column.addView(banner, bl);

        // Four pinned tools, and the way to all the others.
        column.addView(sectionHead("Your tools", "All tools", this::openAllTools), headParams(26));
        FrameLayout pins = new FrameLayout(this);
        pins.setClipChildren(false);
        int pinH = wide ? Math.min(Ui.dp(200), Math.round((inner - Ui.dp(14) * 3) / 4f * 0.82f)) : Ui.dp(phone ? 118 : 140);
        fillGrid(pins, pinned(), !entered, phone ? 2 : 4, pinH);
        entered = true;
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(inner, -2);
        column.addView(pins, pl);

        if (wide) {
            favouritesBox = new LinearLayout(this);
            favouritesBox.setOrientation(LinearLayout.VERTICAL);
            column.addView(favouritesBox, new LinearLayout.LayoutParams(inner, -2));
            fillFavourites();
            // Quick actions stay in view on a wide screen, as well as under the + button.
            column.addView(sectionHead("Make something", null, null), headParams(30));
            column.addView(quickGrid(inner), new LinearLayout.LayoutParams(inner, -2));
            column = right;
            inner = rightW;
        }

        // Today: what is planned, and what is left to do.
        column.addView(sectionHead("Today", "Open calendar", () -> startActivity(new Intent(this, CalendarActivity.class))), headParams(26));
        todayBox = new LinearLayout(this);
        todayBox.setOrientation(LinearLayout.VERTICAL);
        column.addView(todayBox, new LinearLayout.LayoutParams(inner, -2));
        fillToday();
        if (!wide) {
            favouritesBox = new LinearLayout(this);
            favouritesBox.setOrientation(LinearLayout.VERTICAL);
            column.addView(favouritesBox, new LinearLayout.LayoutParams(inner, -2));
            fillFavourites();
        }

        recentBox = buildRecents();
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(inner, -2);
        rl.topMargin = Ui.dp(26);
        column.addView(recentBox, rl);
        column = outer;
        inner = fullW;

        scroll = new ScrollView(this);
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
    }

    /** A heading inside a box that is redrawn later, when the column width has moved on. */
    private LinearLayout.LayoutParams boxHead() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(26);
        p.bottomMargin = Ui.dp(12);
        return p;
    }

    private LinearLayout.LayoutParams headParams(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(inner, -2);
        p.topMargin = Ui.dp(top);
        p.bottomMargin = Ui.dp(12);
        return p;
    }

    /** A section's name, with a link at its end. */
    private View sectionHead(String name, String link, Runnable action) {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setTypeface(heading());
        t.setTextSize(20);
        t.setTextColor(Ui.WHITE);
        t.setText(name);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (link != null) {
            TextView l = text(14, Ui.OCHRE, false);
            l.setText(link + "  ›");
            l.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(4), Ui.dp(8));
            l.setContentDescription(link);
            Ui.pressable(l, 0.9f, action);
            head.addView(l);
        }
        return head;
    }

    // ---------------------------------------------------------------- pinned tools

    private List<Tool> pinned() {
        ArrayList<Tool> out = new ArrayList<>();
        for (String n : prefs.getString("pins", DEFAULT_PINS).split(",")) {
            for (Tool t : TOOLS) if (t.name.equals(n) && out.size() < MAX_PINS) out.add(t);
        }
        return out;
    }

    private void togglePin(Tool t) {
        List<Tool> list = pinned();
        if (list.contains(t)) {
            list.remove(t);
            show(t.name + " is no longer on Home");
        } else {
            if (list.size() >= MAX_PINS) list.remove(list.size() - 1);
            list.add(0, t);
            show(t.name + " is on Home now");
        }
        StringBuilder b = new StringBuilder();
        for (Tool x : list) b.append(b.length() == 0 ? "" : ",").append(x.name);
        prefs.edit().putString("pins", b.toString()).apply();
        boolean wasOpen = drawer != null;
        build();
        if (wasOpen) openAllTools();
        updateBanner();
        updateRecents();
    }

    // ---------------------------------------------------------------- tool cards

    /** Cards in rows of the given number; a short last row shares its width. */
    private void fillGrid(FrameLayout grid, List<Tool> shown, boolean animate, int columns, int cardH) {
        grid.removeAllViews();
        int n = shown.size();
        int gap = Ui.dp(Ui.compact(this) ? 12 : 18);
        int cardW = (inner - gap * (columns - 1)) / columns;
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
        int[] look = cardColours(t);
        c.setBackground(new Ui.Glass(Ui.dp(30), look[0], look[1]));
        int icon = Math.min(Ui.dp(64), Math.round(height * 0.4f));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(icon, icon, Gravity.TOP | Gravity.END);
        ip.topMargin = ip.rightMargin = Ui.dp(14);
        c.addView(new GlyphIcon(this, t.icon, false, 0.62f), ip);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setTypeface(Ui.face(this, "PlayfairDisplay-Bold"));
        // Smaller on the short pinned cards, so long names clear the icon.
        name.setTextSize(height < Ui.dp(130) ? (Ui.compact(this) ? 23 : 26) : Ui.compact(this) ? 27 : 32);
        name.setTextColor(look[2]);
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
        // Held: pinned to Home, or taken off it.
        c.setOnLongClickListener(v -> {
            togglePin(t);
            return true;
        });
        return c;
    }

    // ---------------------------------------------------------------- All tools

    /** Every tool, as coloured cards over the whole screen. Holding one pins it to Home. */
    void openAllTools() {
        if (drawer != null) return;
        closeMenus();
        drawer = new FrameLayout(this);
        drawer.setBackground(new Ui.Backdrop());
        drawer.setClickable(true);
        boolean phone = Ui.compact(this);
        int pad = sidePad;
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(pad, Ui.dp(20), pad, Ui.dp(40));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        GlyphIcon back = new GlyphIcon(this, GlyphIcon.BACK, true, 0.5f);
        back.setContentDescription("Close all tools");
        Ui.pressable(back, 0.9f, this::closeAllTools);
        head.addView(back, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(52)));
        TextView t = new TextView(this);
        t.setTypeface(heading());
        t.setTextSize(phone ? 26 : 32);
        t.setTextColor(Ui.WHITE);
        t.setText("All tools");
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = Ui.dp(16);
        head.addView(t, tp);
        column.addView(head);
        TextView tip = text(14, 0x99FFF1E0, false);
        tip.setGravity(Gravity.START);
        tip.setSingleLine(false);
        tip.setText("Hold a tool to pin it to Home, or to take it off.");
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1, -2);
        ip.topMargin = Ui.dp(14);
        ip.bottomMargin = Ui.dp(18);
        column.addView(tip, ip);
        FrameLayout grid = new FrameLayout(this);
        grid.setClipChildren(false);
        inner = fullW;
        int columns = Math.max(2, Math.min(6, (inner + Ui.dp(14)) / Ui.dp(200)));
        int cardW = inner / columns;
        fillGrid(grid, java.util.Arrays.asList(TOOLS), true, columns, Math.min(Math.round(cardW * 0.8f), Ui.dp(170)));
        column.addView(grid, new LinearLayout.LayoutParams(inner, -2));
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        s.setClipChildren(false);
        column.setClipChildren(false);
        s.addView(column, new FrameLayout.LayoutParams(-1, -2));
        drawer.addView(s, match());
        content.addView(drawer, match());
        drawer.setAlpha(0);
        drawer.setTranslationY(Ui.dp(40));
        drawer.animate().alpha(1).translationY(0).setDuration(380).setInterpolator(Ui.EASE)
                .withEndAction(() -> { if (scroll != null) scroll.setVisibility(View.INVISIBLE); }).start();
    }

    private void closeAllTools() {
        if (drawer == null) return;
        final View d = drawer;
        drawer = null;
        scroll.setVisibility(View.VISIBLE);
        d.animate().alpha(0).translationY(Ui.dp(40)).setDuration(240).setInterpolator(Ui.EASE)
                .withEndAction(() -> content.removeView(d)).start();
    }

    boolean allToolsOpen() { return drawer != null; }

    // ---------------------------------------------------------------- up next

    /** The next event or task in the coming two weeks, as one card; null when there is none. */
    /** A tool card's top, bottom and name colours, as Personalise asks. */
    private int[] cardColours(Tool t) {
        if (Theme.cards == Theme.CARDS_GLASS) return new int[] {0x38FFE6CC, 0x14FFE6CC, Ui.WHITE};
        if (Theme.cards == Theme.CARDS_ACCENT) {
            int i = java.util.Arrays.asList(TOOLS).indexOf(t);
            // Shades of the accent, a little different from card to card.
            float[] hsv = new float[3];
            android.graphics.Color.colorToHSV(Theme.accent, hsv);
            hsv[0] = (hsv[0] + (i % 4 - 1.5f) * 7 + 360) % 360;
            hsv[1] = Math.min(1, hsv[1] * 0.85f + 0.05f);
            hsv[2] = 0.62f + (i % 3) * 0.05f;
            int top = android.graphics.Color.HSVToColor(hsv);
            hsv[2] *= 0.42f;
            int bottom = android.graphics.Color.HSVToColor(hsv);
            return new int[] {(top & 0x00FFFFFF) | 0xF0000000, (bottom & 0x00FFFFFF) | 0xF0000000, Theme.mix(Theme.accent, 0xFFFFFFFF, 0.75f)};
        }
        return new int[] {t.top, t.bottom, t.ink};
    }

    // ---------------------------------------------------------------- today

    /** What today holds: the next events, open tasks and unticked items of pinned checklists. */
    private void fillToday() {
        if (todayBox == null) return;
        todayBox.removeAllViews();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new Ui.Glass(Ui.dp(24), 0x40FFE6CC, 0x1AFFE6CC));
        card.setPadding(Ui.dp(18), Ui.dp(14), Ui.dp(18), Ui.dp(14));
        todayBox.addView(card, new LinearLayout.LayoutParams(-1, -2));

        long now = System.currentTimeMillis();
        List<CalendarStore.Occurrence> coming = new ArrayList<>(), tasks = new ArrayList<>();
        CalendarStore store = null;
        int todayEvents = 0;
        try {
            store = CalendarStore.open(this);
            long dayEnd = store.startOfDay(LocalDate.now().plusDays(1));
            for (CalendarStore.Occurrence o : store.between(store.startOfDay(LocalDate.now()), now + 7 * DateUtils.DAY_IN_MILLIS)) {
                if (o.event.task) {
                    if (!o.done() && o.start < dayEnd) tasks.add(o);
                    continue;
                }
                if (o.start < dayEnd && o.end > store.startOfDay(LocalDate.now())) todayEvents++;
                if (o.end > now && coming.size() < (wide ? 4 : 3)) coming.add(o);
            }
        } catch (RuntimeException e) {
            Ui.warn("Calendar unreadable for Home", e);
        }
        ArrayList<Object[]> checks = new ArrayList<>();
        NotesStore notes = null;
        try {
            notes = NotesStore.open(this);
            for (NotesStore.Note n : notes.shown("", false)) {
                if (!n.pinned || !n.checklist) continue;
                for (NotesStore.Item it : n.items) if (!it.done && !it.text.trim().isEmpty()) checks.add(new Object[] {n, it});
            }
        } catch (RuntimeException e) {
            Ui.warn("Notes unreadable for Home", e);
        }

        int left = tasks.size() + checks.size();
        TextView summary = text(14, 0xB3FFF1E0, false);
        summary.setGravity(Gravity.START);
        summary.setText(todayEvents == 0 && left == 0 ? "Nothing planned today."
                : plural(todayEvents, "event") + " today  ·  " + plural(left, "thing") + " to do");
        card.addView(summary, new LinearLayout.LayoutParams(-1, -2));

        for (CalendarStore.Occurrence o : coming) card.addView(eventRow(store, o), new LinearLayout.LayoutParams(-1, Ui.dp(54)));
        final CalendarStore cal = store;
        int shown = 0;
        for (CalendarStore.Occurrence o : tasks) {
            if (shown++ >= 4) break;
            String title = o.event.title.isEmpty() ? "Task" : o.event.title;
            card.addView(checkRow(title, "Calendar task", () -> {
                o.event.done.add(o.start);
                cal.put(o.event);
                cal.save();
            }), new LinearLayout.LayoutParams(-1, Ui.dp(48)));
        }
        final NotesStore ns = notes;
        for (Object[] ch : checks) {
            if (shown++ >= 6) break;
            NotesStore.Note n = (NotesStore.Note) ch[0];
            NotesStore.Item it = (NotesStore.Item) ch[1];
            card.addView(checkRow(it.text.trim(), n.title.trim().isEmpty() ? "Checklist" : n.title.trim(), () -> {
                it.done = true;
                n.modified = System.currentTimeMillis();
                ns.save();
            }), new LinearLayout.LayoutParams(-1, Ui.dp(48)));
        }
        if (coming.isEmpty() && left == 0) {
            TextView plan = text(14, Ui.OCHRE, false);
            plan.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            plan.setText("Plan something  ›");
            Ui.pressable(plan, 0.95f, () -> startActivity(new Intent(this, CalendarActivity.class).putExtra(CalendarActivity.NEW_EVENT, true)));
            card.addView(plan, new LinearLayout.LayoutParams(-1, Ui.dp(44)));
        }
    }

    private static String plural(int n, String word) {
        return (n == 0 ? "No" : String.valueOf(n)) + " " + word + (n == 1 ? "" : "s");
    }

    private View eventRow(CalendarStore store, CalendarStore.Occurrence o) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(Ui.dp(3));
        d.setColor(store.colorOf(o.event));
        dot.setBackground(d);
        r.addView(dot, new LinearLayout.LayoutParams(Ui.dp(5), Ui.dp(34)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(15, Ui.WHITE, false);
        name.setGravity(Gravity.START);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setText(o.event.title.isEmpty() ? "(No title)" : o.event.title);
        words.addView(name);
        TextView when = text(12, 0x99FFF1E0, false);
        when.setGravity(Gravity.START);
        when.setSingleLine(true);
        int flags = DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_WEEKDAY | (o.event.allDay ? 0 : DateUtils.FORMAT_SHOW_TIME);
        boolean isToday = store.dateOf(o.start).equals(LocalDate.now());
        String at = o.event.allDay ? (isToday ? "Today, all day" : DateUtils.formatDateTime(this, o.start, flags) + ", all day")
                : isToday ? "Today, " + DateUtils.formatDateTime(this, o.start, DateUtils.FORMAT_SHOW_TIME)
                : DateUtils.formatDateTime(this, o.start, flags);
        when.setText(at + (o.event.place.isEmpty() ? "" : "  ·  " + o.event.place));
        words.addView(when);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
        wp.leftMargin = Ui.dp(12);
        r.addView(words, wp);
        r.setContentDescription(name.getText() + ", " + at);
        long day = o.start;
        Ui.pressable(r, 0.97f, () -> startActivity(new Intent(this, CalendarActivity.class).putExtra(CalendarActivity.DAY, day)));
        return r;
    }

    /** A thing to do, ticked off right here. */
    private View checkRow(String what, String from, Runnable tick) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        View box = new View(this);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setStroke(Ui.dp(2), Ui.OCHRE);
        box.setBackground(d);
        r.addView(box, new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22)));
        TextView t = text(15, Ui.WHITE, false);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText(what);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin = Ui.dp(12);
        r.addView(t, tp);
        TextView f = text(12, 0x80FFF1E0, false);
        f.setSingleLine(true);
        f.setText(from);
        r.addView(f);
        r.setContentDescription("Tick off " + what);
        Ui.pressable(r, 0.97f, () -> {
            d.setColor(Ui.OCHRE);
            t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            tick.run();
            handler.postDelayed(this::fillToday, 450);
        });
        return r;
    }

    // ---------------------------------------------------------------- favourites

    /** Starred files and folders, one tap away. */
    private void fillFavourites() {
        if (favouritesBox == null) return;
        favouritesBox.removeAllViews();
        List<java.io.File> stars = new ArrayList<>();
        for (java.io.File f : FilesActivity.starred(this)) if (f.exists()) stars.add(f);
        favouritesBox.addView(sectionHead("Favourites", stars.isEmpty() ? null : "All", () ->
                startActivity(new Intent(this, FilesActivity.class).putExtra(FilesActivity.PLACE, FilesActivity.STARRED))), boxHead());
        if (stars.isEmpty()) {
            TextView hint = text(14, 0x80FFFFFF, false);
            hint.setGravity(Gravity.START);
            hint.setSingleLine(false);
            hint.setText("Star files and folders in Files to keep them here.");
            favouritesBox.addView(hint, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        android.widget.HorizontalScrollView sv = new android.widget.HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < Math.min(12, stars.size()); i++) {
            java.io.File f = stars.get(i);
            LinearLayout chip = new LinearLayout(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(new Ui.Glass(Ui.dp(18), Ui.GLASS));
            chip.setPadding(Ui.dp(12), 0, Ui.dp(16), 0);
            int icon = f.isDirectory() ? GlyphIcon.FOLDER : iconFor(f.getName());
            GlyphIcon g = new GlyphIcon(this, icon, false, 0.56f);
            g.setColor(Ui.OCHRE);
            chip.addView(g, new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32)));
            TextView t = text(14, Ui.WHITE, false);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            t.setMaxWidth(Ui.dp(200));
            t.setText(f.getName());
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin = Ui.dp(8);
            chip.addView(t, tp);
            chip.setContentDescription(f.getName());
            Ui.pressable(chip, 0.95f, () -> FilesActivity.open(this, f));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, Ui.dp(52));
            if (i > 0) cp.leftMargin = Ui.dp(10);
            row.addView(chip, cp);
        }
        sv.addView(row);
        favouritesBox.addView(sv, new LinearLayout.LayoutParams(-1, -2));
    }

    private static int iconFor(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".pdf")) return GlyphIcon.DOC;
        if (n.endsWith(".docx") || n.endsWith(".txt") || n.endsWith(".md")) return GlyphIcon.WRITE;
        String m = FileShare.mimeOf(name);
        if (m != null && m.startsWith("image/")) return GlyphIcon.PHOTO;
        if (m != null && m.startsWith("video/")) return GlyphIcon.PLAY;
        if (m != null && m.startsWith("audio/")) return GlyphIcon.AUDIO;
        return GlyphIcon.FILES;
    }

    // ---------------------------------------------------------------- personalise

    /** Your accent colour, the planet behind the screens, the cards' colours and your name. */
    void openPersonalise() {
        closeMenus();
        openSheet(personalisePage());
    }

    private Page personalisePage() {
        return new Page("Personalise", list -> {
            row(list, "Accent colour", Theme.ACCENTS[0] == Theme.accent ? "Ochre" : accentName(), () -> push(accentPage()));
            row(list, "Planet", Theme.PLANETS[Theme.planet], () -> push(planetPage()));
            row(list, "Tool cards", Theme.CARDS[Theme.cards], () -> push(cardsPage()));
            row(list, "Your name", Theme.name.trim().isEmpty() ? "Not set" : Theme.name.trim(), () -> push(namePage()));
            int placed = placedWidgets().size();
            row(list, "Widgets", placed == 0 ? "None yet" : placed == 1 ? "1 on your home screen" : placed + " on your home screen",
                    () -> push(widgetsPage()));
            row(list, "Widget maker", "Design your own widget in Craft", () -> startActivity(new Intent(this, WidgetMakerActivity.class).putExtra(WidgetMakerActivity.WIDGETS, true)));
            row(list, "Stickers", "Make your own", () -> startActivity(new Intent(this, StickerPickerActivity.class)));
            action(list, "Back to the original look", () -> {
                Theme.reset(this);
                restyle();
            });
        });
    }

    /** Voyager's widgets on the home screen, each as its kind and id. */
    private java.util.List<int[]> placedWidgets() {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        try {
            android.appwidget.AppWidgetManager m = android.appwidget.AppWidgetManager.getInstance(this);
            for (int k = 0; k < Widgets.ALL.length; k++) {
                int[] ids = m.getAppWidgetIds(new android.content.ComponentName(this, Widgets.ALL[k]));
                if (ids != null) for (int id : ids) out.add(new int[] {k, id});
            }
        } catch (RuntimeException e) {
            Ui.warn("Widgets unavailable", e);
        }
        return out;
    }

    private Page widgetsPage() {
        return new Page("Widgets", list -> {
            java.util.List<int[]> placed = placedWidgets();
            int[] seen = new int[Widgets.ALL.length];
            for (int[] w : placed) {
                Class<?> k = Widgets.ALL[w[0]];
                int n = ++seen[w[0]];
                long same = placed.stream().filter(x -> x[0] == w[0]).count();
                row(list, WidgetStyleActivity.nameOf(k) + (same > 1 ? " " + n : ""), "Change its look", () -> startActivity(
                        new Intent(this, WidgetStyleActivity.class).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, w[1])));
            }
            if (placed.isEmpty()) {
                TextView none = label("Add a widget to your home screen, then give it your own colours, textures and stickers here.", 0x99FFF1E0);
                none.setSingleLine(false);
                LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
                np.leftMargin = np.rightMargin = Ui.dp(20);
                np.topMargin = Ui.dp(8);
                np.bottomMargin = Ui.dp(8);
                list.addView(none, np);
            }
            action(list, "Design your own in Craft", () -> startActivity(new Intent(this, WidgetMakerActivity.class).putExtra(WidgetMakerActivity.WIDGETS, true)));
            android.appwidget.AppWidgetManager m = android.appwidget.AppWidgetManager.getInstance(this);
            if (m != null && m.isRequestPinAppWidgetSupported()) {
                for (Class<?> k : Widgets.ALL) action(list, "Add " + WidgetStyleActivity.nameOf(k) + " to the home screen", () -> {
                    if (!m.requestPinAppWidget(new android.content.ComponentName(this, k), null, null)) show("Your home screen did not take it. Add it from the home screen's widget list.");
                });
            } else {
                TextView how = label("To add one: touch and hold the home screen, choose Widgets, then Voyager.", 0x99FFF1E0);
                how.setSingleLine(false);
                LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
                hp.leftMargin = hp.rightMargin = Ui.dp(20);
                list.addView(how, hp);
            }
        });
    }

    private String accentName() {
        for (int i = 0; i < Theme.ACCENTS.length; i++) if (Theme.ACCENTS[i] == Theme.accent) return Theme.ACCENT_NAMES[i];
        return "Your own";
    }

    private Page accentPage() {
        return new Page("Accent colour", list -> {
            // A grid of swatches, then any colour at all.
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            int per = 6;
            LinearLayout row = null;
            for (int i = 0; i < Theme.ACCENTS.length; i++) {
                if (i % per == 0) {
                    row = new LinearLayout(this);
                    row.setGravity(Gravity.CENTER);
                    grid.addView(row, new LinearLayout.LayoutParams(-1, Ui.dp(60)));
                }
                int color = Theme.ACCENTS[i];
                View sw = swatch(color, color == Theme.accent);
                sw.setContentDescription(Theme.ACCENT_NAMES[i]);
                Ui.pressable(sw, 0.9f, () -> {
                    Theme.accent = color;
                    Theme.save(this);
                    restyle();
                });
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44));
                sp.leftMargin = sp.rightMargin = Ui.dp(7);
                row.addView(sw, sp);
            }
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, -2);
            gp.topMargin = Ui.dp(6);
            list.addView(grid, gp);
            TextView own = label("Or any colour", 0x99FFF1E0);
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-1, -2);
            op.leftMargin = Ui.dp(20);
            op.topMargin = Ui.dp(14);
            list.addView(own, op);
            ColorPicker picker = new ColorPicker(this, Theme.accent, false);
            picker.setListener(c -> {
                Theme.accent = c;
                Theme.save(this);
                handler.removeCallbacks(restyleSoon);
                handler.postDelayed(restyleSoon, 250);
            });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.leftMargin = pp.rightMargin = Ui.dp(20);
            pp.topMargin = Ui.dp(8);
            pp.bottomMargin = Ui.dp(12);
            list.addView(picker, pp);
        });
    }

    private final Runnable restyleSoon = this::restyle;

    private View swatch(int color, boolean on) {
        View v = new View(this);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        if (on) d.setStroke(Ui.dp(3), Ui.WHITE);
        v.setBackground(d);
        return v;
    }

    private Page planetPage() {
        return new Page("Planet", list -> {
            for (int i = 0; i < Theme.PLANETS.length; i++) {
                int p = i;
                choice(list, Theme.PLANETS[i] + "  ·  " + Theme.PLANET_ABOUT[i], Theme.planet == i, () -> {
                    Theme.planet = p;
                    Theme.save(this);
                    restyle();
                });
            }
        });
    }

    private Page cardsPage() {
        return new Page("Tool cards", list -> {
            for (int i = 0; i < Theme.CARDS.length; i++) {
                int k = i;
                choice(list, Theme.CARDS[i], Theme.cards == i, () -> {
                    Theme.cards = k;
                    Theme.save(this);
                    restyle();
                });
            }
        });
    }

    private Page namePage() {
        return new Page("Your name", list -> {
            TextView about = label("Home greets you by it. It stays on this device.", 0x99FFF1E0);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
            ap.leftMargin = ap.rightMargin = Ui.dp(20);
            ap.topMargin = Ui.dp(6);
            list.addView(about, ap);
            android.widget.EditText t = new android.widget.EditText(this);
            t.setText(Theme.name);
            t.setHint("Your name");
            t.setHintTextColor(0x66FFF1E0);
            t.setSingleLine(true);
            t.setTextColor(Ui.WHITE);
            t.setTextSize(16);
            t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
            t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
            np.leftMargin = np.rightMargin = Ui.dp(20);
            np.topMargin = Ui.dp(10);
            list.addView(t, np);
            action(list, "Save", () -> {
                Theme.name = t.getText().toString().trim();
                Theme.save(this);
                android.view.inputmethod.InputMethodManager m =
                        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (m != null) m.hideSoftInputFromWindow(t.getWindowToken(), 0);
                restyle();
                pop();
            });
        });
    }

    /** Redraws Home and its backdrop in the new look, keeping the sheet open. */
    void restyle() {
        root.setBackground(new Ui.Backdrop());
        build();
        updateRecents();
        updateBanner();
        refreshSheet();
        Widgets.refreshAll(this);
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
                {0xFF6B7F4A, GlyphIcon.NOTE, "New note", (Runnable) () ->
                        startActivity(new Intent(this, NotesActivity.class).putExtra(NotesActivity.NEW, true))},
                {0xFFA8643A, GlyphIcon.CALENDAR, "New event", (Runnable) () ->
                        startActivity(new Intent(this, CalendarActivity.class).putExtra(CalendarActivity.NEW_EVENT, true))},
                {0xFFC2654E, GlyphIcon.BRUSH, "New drawing", (Runnable) () -> startActivity(new Intent(this, DrawActivity.class))},
                {0xFFE0913C, GlyphIcon.ADD, "Photos to PDF", (Runnable) () -> startActivity(new Intent(this, PdfMakerActivity.class))},
                {0xFF3F9A88, GlyphIcon.OPEN, "Open a file", (Runnable) this::openFile}};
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

    /** The quick actions as a grid of glass buttons, for wide screens. */
    private View quickGrid(int width) {
        Object[][] list = actions();
        int columns = width >= Ui.dp(640) ? 3 : 2;
        int gap = Ui.dp(12);
        int w = (width - gap * (columns - 1)) / columns;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        for (int i = 0; i < list.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, Ui.dp(60));
                if (i > 0) rp.topMargin = gap;
                box.addView(row, rp);
            }
            Object[] a = list[i];
            LinearLayout b = new LinearLayout(this);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setBackground(new Ui.Glass(Ui.dp(18), Ui.GLASS));
            b.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
            GlyphIcon g = new GlyphIcon(this, (int) a[1], false, 0.56f);
            g.setColor((int) a[0]);
            b.addView(g, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
            TextView t = text(15, Ui.WHITE, false);
            t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            t.setText((String) a[2]);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
            tp.leftMargin = Ui.dp(10);
            b.addView(t, tp);
            b.setContentDescription((String) a[2]);
            Runnable go = (Runnable) a[3];
            Ui.pressable(b, 0.95f, go);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(w, -1);
            if (i % columns > 0) bp.leftMargin = gap;
            row.addView(b, bp);
        }
        return box;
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
        menuRow(GlyphIcon.GRID, "All tools", this::openAllTools);
        menuRow(GlyphIcon.BRUSH, "Personalise", this::openPersonalise);
        menuRow(GlyphIcon.MONITOR, "Cast to TV", this::castToTv);
        menuRow(GlyphIcon.MONITOR, "Diagnostics", () -> startActivity(new Intent(this, DisplayDiagnosticsActivity.class)));
        menuRow(GlyphIcon.CHECK, "About Voyager", () -> show("Voyager " + version() + ". Works offline; nothing leaves your phone. Stickers: Fluent Emoji by Microsoft, MIT licence."));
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
    static Class<?> screenFor(String mime, String name) { return FilesActivity.screenFor(mime, name); }

    @Override
    protected void onBack() {
        if (!pages.isEmpty()) pop();
        else if (quick != null || dropdown != null) closeMenus();
        else if (drawer != null) closeAllTools();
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
        title.setTextSize(20);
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

        recentList = new LinearLayout(this);
        recentList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(6);
        box.addView(recentList, lp);
        return box;
    }

    private void updateRecents() {
        if (recentList == null) return;
        List<Recents.Entry> all = Recents.load(this);
        recentList.removeAllViews();
        recentEmpty.setText("Files you open will appear here.");
        recentEmpty.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
        recentClear.setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
        int rows = wide ? 8 : 5;
        for (int i = 0; i < Math.min(rows, all.size()); i++) recentList.addView(recentRow(all.get(i)), new LinearLayout.LayoutParams(-1, Ui.dp(62)));
        if (all.size() > rows) {
            TextView more = text(14, Ui.OCHRE, false);
            more.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            more.setText("More in Files  ›");
            Ui.pressable(more, 0.95f, () -> startActivity(new Intent(this, FilesActivity.class)));
            recentList.addView(more, new LinearLayout.LayoutParams(-1, Ui.dp(44)));
        }
    }

    private View recentRow(Recents.Entry e) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int icon;
        String kind;
        switch (e.tool) {
            case Recents.PHOTOS: icon = GlyphIcon.PHOTO; kind = "Photos"; break;
            case Recents.WRITE: icon = GlyphIcon.WRITE; kind = "Document"; break;
            case Recents.VIDEOS: icon = GlyphIcon.PLAY; kind = "Video"; break;
            default: icon = GlyphIcon.DOC; kind = "PDF"; break;
        }
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(new Ui.Glass(Ui.dp(12), 0x40FFE6CC, 0x1AFFE6CC));
        badge.addView(new GlyphIcon(this, icon, false, 0.56f), match());
        r.addView(badge, new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(15, Ui.WHITE, false);
        name.setGravity(Gravity.START);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        name.setText(e.name);
        words.addView(name, new LinearLayout.LayoutParams(-1, -2));
        TextView sub = text(12, 0x99FFF1E0, false);
        sub.setGravity(Gravity.START);
        sub.setText(kind + (e.time > 0 ? "  ·  " + Ui.ago(e.time) : ""));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = Ui.dp(2);
        words.addView(sub, sp);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
        wp.leftMargin = Ui.dp(14);
        r.addView(words, wp);
        r.setContentDescription("Open " + e.name + ", " + kind);
        Ui.pressable(r, 0.97f, () -> openRecent(e));
        return r;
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
        fillToday();
        fillFavourites();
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

    List<String> pinnedNames() {
        ArrayList<String> out = new ArrayList<>();
        for (Tool t : pinned()) out.add(t.name);
        return out;
    }

    void pinForTest(String name) {
        for (Tool t : TOOLS) if (t.name.equals(name)) togglePin(t);
    }
}
