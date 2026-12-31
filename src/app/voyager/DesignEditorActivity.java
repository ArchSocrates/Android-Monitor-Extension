package app.voyager;

import android.graphics.PointF;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The design editor, for widgets and for pages of any size. A rail of panels on the side (or
 * along the bottom on a phone) adds things; a bar along the top changes the chosen one. A chosen
 * thing has handles: corners make it bigger or smaller, sides make it wider or taller, the round
 * button under it turns it, and a small bar over it locks, copies or deletes it. Position lines
 * things up and sets exact sizes; Layers shows what is on top. Pages, zoom and full screen are
 * along the bottom. Every change is kept as you go, and Undo goes back.
 */
public class DesignEditorActivity extends GlassActivity {
    static final String DESIGN = "design";
    static final int PICK_STICKER = 1, PICK_PHOTO = 2;
    static final int[] SWATCHES = {0xFFFFFFFF, 0xFFF6ECDF, 0xFF22170F, 0xFF101010, 0xFFE3A857, 0xFFD0603F, 0xFFF4A3B5, 0xFF9BD1E5,
            0xFF6FA0D0, 0xFFB8E0B5, 0xFF3B2A5C, 0xFF1D2A44};
    static final int[] FONT_SIZES = {8, 10, 12, 14, 16, 18, 20, 24, 28, 32, 36, 40, 48, 56, 64, 72, 80, 96, 120, 144};

    WidgetDesign design;
    private String last;
    private final ArrayDeque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    DesignCanvas board;
    private boolean wide;

    private TextView nameChip;
    private GlyphIcon undoBtn, redoBtn;
    private LinearLayout topRow;
    private HorizontalScrollView contextScroll;
    private LinearLayout context;
    private View rail;
    private LinearLayout bottomBar;
    private LineSeekBar zoomBar;
    private TextView zoomLabel, pagesChip;
    private LinearLayout floatBar;
    private GlyphIcon lockBtn;
    private GlyphIcon exitPresent;

    // The side panel: a stack of pages, like the settings sheet, but beside the design.
    private FrameLayout panel;
    private LinearLayout panelBody;
    private TextView panelTitle;
    private GlyphIcon panelBack;
    private final ArrayList<Page> panelPages = new ArrayList<>();

    // The page grid.
    private FrameLayout grid;
    private WidgetStyleActivity.FlowRow gridCards;

    boolean presenting;
    private boolean ratioLocked = true;
    private int layersFilter;
    private int positionTab;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            board.invalidate();
            handler.postDelayed(this, 20_000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        design = WidgetDesign.load(this, getIntent().getStringExtra(DESIGN));
        if (design == null) {
            design = WidgetDesign.template(this, 0);
            design.save(this);
        }
        last = design.toJson();
        setResult(RESULT_OK, new Intent().putExtra(DESIGN, design.id));
        wide = !Ui.compact(this);

        buildTopRow();
        buildContextBar();

        board = new DesignCanvas(this);
        root.addView(board, at(-1, -1, Gravity.TOP | Gravity.START));

        buildRail();
        buildPanel();
        buildBottomBar();
        buildFloatBar();
        buildGrid();

        exitPresent = circle(GlyphIcon.CLEAR, 0.45f, () -> present(false));
        exitPresent.setContentDescription("Leave full screen");
        FrameLayout.LayoutParams ep = at(Ui.dp(52), Ui.dp(52), Gravity.TOP | Gravity.END);
        ep.topMargin = ep.rightMargin = Ui.dp(24);
        root.addView(exitPresent, ep);
        exitPresent.setVisibility(View.GONE);

        finishLayout();
        layoutBoard();
        refreshTools();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
        design.save(this);
    }

    // ---------------------------------------------------------------- the frame of the screen

    private void buildTopRow() {
        topRow = new LinearLayout(this);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        int s = Ui.dp(wide ? 52 : 46);
        GlyphIcon back = circle(GlyphIcon.BACK, 0.5f, this::finish);
        back.setContentDescription("Back");
        topRow.addView(back, new LinearLayout.LayoutParams(s, s));
        nameChip = chip(design.name, false);
        nameChip.setContentDescription("Name: " + design.name);
        nameChip.setMaxWidth(Ui.dp(wide ? 420 : 170));
        Ui.pressable(nameChip, 0.95f, () -> openSheet(namePage()));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
        np.leftMargin = Ui.dp(12);
        topRow.addView(nameChip, np);
        topRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        undoBtn = icon(GlyphIcon.UNDO, "Undo", this::undo);
        redoBtn = icon(GlyphIcon.REDO, "Redo", this::redo);
        topRow.addView(undoBtn, new LinearLayout.LayoutParams(s, s));
        topRow.addView(redoBtn, new LinearLayout.LayoutParams(s, s));
        if (!design.widget) {
            GlyphIcon pages = icon(GlyphIcon.GRID, "All pages", this::showGrid);
            topRow.addView(pages, new LinearLayout.LayoutParams(s, s));
        }
        GlyphIcon share = icon(GlyphIcon.SHARE, "Download or share", () -> openSheet(exportPage()));
        topRow.addView(share, new LinearLayout.LayoutParams(s, s));
        GlyphIcon done = circle(GlyphIcon.CHECK, 0.5f, this::finish);
        done.setContentDescription("Done");
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(s, s);
        dp.leftMargin = Ui.dp(10);
        topRow.addView(done, dp);
        FrameLayout.LayoutParams p = at(-1, s, Gravity.TOP);
        p.topMargin = Ui.dp(wide ? 22 : 14);
        p.leftMargin = p.rightMargin = Ui.dp(wide ? 24 : 10);
        root.addView(topRow, p);
    }

    private void buildContextBar() {
        contextScroll = new HorizontalScrollView(this);
        contextScroll.setHorizontalScrollBarEnabled(false);
        contextScroll.setClipToPadding(false);
        context = new LinearLayout(this);
        context.setGravity(Gravity.CENTER_VERTICAL);
        context.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
        context.setBackground(new Ui.Glass(-1, Ui.DARK_GLASS));
        contextScroll.addView(context, new FrameLayout.LayoutParams(-2, -1));
        FrameLayout.LayoutParams p = at(-2, Ui.dp(52), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        p.topMargin = Ui.dp(wide ? 86 : 68);
        p.leftMargin = p.rightMargin = Ui.dp(wide ? 24 : 8);
        root.addView(contextScroll, p);
    }

    /** The panels that add things, as a column on a tablet and a row on a phone. */
    private void buildRail() {
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        items.setGravity(Gravity.CENTER);
        items.setPadding(Ui.dp(4), Ui.dp(6), Ui.dp(4), Ui.dp(6));
        railItem(items, GlyphIcon.GRID, "Templates", () -> openPanel(templatesPanel()));
        railItem(items, GlyphIcon.SHAPES, "Elements", () -> openPanel(elementsPanel()));
        railItem(items, GlyphIcon.TEXT, "Text", () -> openPanel(textPanel()));
        railItem(items, GlyphIcon.PHOTO, "Photos", () -> openPanel(photosPanel()));
        railItem(items, GlyphIcon.STAR, "Stickers", () -> startActivityForResult(new Intent(this, StickerPickerActivity.class), PICK_STICKER));
        railItem(items, GlyphIcon.BRUSH, "Tools", () -> openPanel(toolsPanel()));
        railItem(items, GlyphIcon.CLOCK, "Live", () -> openPanel(livePanel()));
        railItem(items, GlyphIcon.FILL, "Background", () -> openPanel(backgroundPanel()));
        railItem(items, GlyphIcon.LAYERS, "Layers", () -> {
            positionTab = 1;
            openPanel(positionPanel());
        });
        if (!design.widget) railItem(items, GlyphIcon.NOTE, "Notes", () -> openPanel(notesPanel()));
        if (wide) {
            ScrollView s = new ScrollView(this);
            s.setVerticalScrollBarEnabled(false);
            s.setBackground(new Ui.Glass(Ui.dp(26), Ui.DARK_GLASS));
            s.addView(items);
            rail = s;
            FrameLayout.LayoutParams p = at(Ui.dp(80), -2, Gravity.TOP | Gravity.START);
            p.topMargin = Ui.dp(150);
            p.leftMargin = Ui.dp(16);
            p.bottomMargin = Ui.dp(24);
            root.addView(rail, p);
        } else {
            HorizontalScrollView s = new HorizontalScrollView(this);
            s.setHorizontalScrollBarEnabled(false);
            s.setBackground(new Ui.Glass(Ui.dp(24), Ui.DARK_GLASS));
            s.addView(items);
            rail = s;
            FrameLayout.LayoutParams p = at(-1, Ui.dp(70), Gravity.BOTTOM);
            p.bottomMargin = Ui.dp(10);
            p.leftMargin = p.rightMargin = Ui.dp(8);
            root.addView(rail, p);
        }
    }

    private void railItem(LinearLayout items, int glyph, String name, Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        View g;
        if (glyph == GlyphIcon.TEXT) {
            TextView t = text(21, Ui.WHITE, false);
            t.setText("T");
            t.setTypeface(Typeface.create("serif", Typeface.NORMAL));
            t.setIncludeFontPadding(false);
            g = t;
        } else {
            g = new GlyphIcon(this, glyph, false, 0.5f);
        }
        item.addView(g, new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30)));
        TextView t = text(11, 0xCCFFFFFF, false);
        t.setText(name);
        item.addView(t, new LinearLayout.LayoutParams(-2, -2));
        item.setContentDescription(name);
        Ui.pressable(item, 0.92f, action);
        LinearLayout.LayoutParams p = wide ? new LinearLayout.LayoutParams(Ui.dp(72), Ui.dp(64)) : new LinearLayout.LayoutParams(Ui.dp(70), -1);
        items.addView(item, p);
    }

    private void buildPanel() {
        panel = new FrameLayout(this);
        panel.setBackground(new Ui.Glass(Ui.dp(24), Ui.DARK_GLASS));
        panel.setClickable(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout head = new FrameLayout(this);
        panelBack = new GlyphIcon(this, GlyphIcon.BACK, false, 0.5f);
        panelBack.setContentDescription("Back");
        Ui.pressable(panelBack, 0.85f, this::popPanel);
        FrameLayout.LayoutParams bp = at(Ui.dp(40), Ui.dp(40), Gravity.START | Gravity.CENTER_VERTICAL);
        bp.leftMargin = Ui.dp(8);
        head.addView(panelBack, bp);
        panelTitle = text(16, Ui.WHITE, true);
        FrameLayout.LayoutParams tp = at(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL);
        tp.leftMargin = Ui.dp(52);
        head.addView(panelTitle, tp);
        GlyphIcon close = new GlyphIcon(this, GlyphIcon.CLEAR, false, 0.42f);
        close.setContentDescription("Close panel");
        Ui.pressable(close, 0.85f, this::closePanel);
        FrameLayout.LayoutParams cp = at(Ui.dp(40), Ui.dp(40), Gravity.END | Gravity.CENTER_VERTICAL);
        cp.rightMargin = Ui.dp(8);
        head.addView(close, cp);
        col.addView(head, new LinearLayout.LayoutParams(-1, Ui.dp(56)));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        panelBody = new LinearLayout(this);
        panelBody.setOrientation(LinearLayout.VERTICAL);
        panelBody.setPadding(0, 0, 0, Ui.dp(16));
        scroll.addView(panelBody);
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        panel.addView(col, match());
        FrameLayout.LayoutParams p;
        if (wide) {
            p = at(Ui.dp(360), -1, Gravity.TOP | Gravity.START);
            p.topMargin = Ui.dp(150);
            p.leftMargin = Ui.dp(104);
            p.bottomMargin = Ui.dp(24);
        } else {
            p = at(-1, Math.round(getResources().getDisplayMetrics().heightPixels * 0.42f), Gravity.BOTTOM);
            p.bottomMargin = Ui.dp(86);
            p.leftMargin = p.rightMargin = Ui.dp(8);
        }
        root.addView(panel, p);
        panel.setVisibility(View.GONE);
    }

    private void buildBottomBar() {
        bottomBar = new LinearLayout(this);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        bottomBar.setPadding(Ui.dp(10), 0, Ui.dp(6), 0);
        bottomBar.setBackground(new Ui.Glass(-1, Ui.DARK_GLASS));
        if (!design.widget) {
            TextView add = chip("＋ Add page", false);
            Ui.pressable(add, 0.94f, () -> addPage(false));
            bottomBar.addView(add, gap(new LinearLayout.LayoutParams(-2, -2)));
        }
        zoomBar = new LineSeekBar(this);
        zoomBar.setContentDescription("Zoom");
        zoomBar.setListener(new LineSeekBar.Listener() {
            public void onScrub(float f) { setZoom(zoomOf(f)); }
            public void onSeek(float f) { setZoom(zoomOf(f)); }
        });
        bottomBar.addView(zoomBar, new LinearLayout.LayoutParams(Ui.dp(wide ? 200 : 120), Ui.dp(40)));
        zoomLabel = text(13, Ui.WHITE, false);
        zoomLabel.setContentDescription("Fit to screen");
        Ui.pressable(zoomLabel, 0.94f, () -> setZoom(1));
        bottomBar.addView(zoomLabel, gap(new LinearLayout.LayoutParams(Ui.dp(52), -2)));
        if (!design.widget) {
            bottomBar.addView(icon(GlyphIcon.PREV_PAGE, "Previous page", () -> goToPage(design.current - 1)), new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
            pagesChip = text(13, Ui.WHITE, false);
            Ui.pressable(pagesChip, 0.94f, this::showGrid);
            bottomBar.addView(pagesChip, gap(new LinearLayout.LayoutParams(-2, -2)));
            bottomBar.addView(icon(GlyphIcon.NEXT_PAGE, "Next page", () -> goToPage(design.current + 1)), new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
        }
        bottomBar.addView(icon(GlyphIcon.FULLSCREEN, "Full screen", () -> present(true)), new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        HorizontalScrollView s = new HorizontalScrollView(this);
        s.setHorizontalScrollBarEnabled(false);
        s.addView(bottomBar, new FrameLayout.LayoutParams(-2, -1));
        FrameLayout.LayoutParams p = at(-2, Ui.dp(50), Gravity.BOTTOM | (wide ? Gravity.END : Gravity.CENTER_HORIZONTAL));
        p.bottomMargin = wide ? Ui.dp(20) : Ui.dp(88);
        p.rightMargin = Ui.dp(wide ? 24 : 8);
        p.leftMargin = Ui.dp(8);
        root.addView(s, p);
        bottomBar.setTag(s);
    }

    private static LinearLayout.LayoutParams gap(LinearLayout.LayoutParams p) {
        p.leftMargin = p.rightMargin = Ui.dp(4);
        return p;
    }

    /** The bar over the chosen thing: lock, copy, delete, and more. */
    private void buildFloatBar() {
        floatBar = new LinearLayout(this);
        floatBar.setGravity(Gravity.CENTER);
        floatBar.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        floatBar.setBackground(new Ui.Glass(-1, 0xF0181210));
        lockBtn = icon(GlyphIcon.UNLOCK, "Lock", this::toggleLock);
        floatBar.addView(lockBtn, new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        floatBar.addView(icon(GlyphIcon.COPY, "Duplicate", this::duplicate), new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        floatBar.addView(icon(GlyphIcon.DELETE, "Delete", this::deleteChosen), new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        floatBar.addView(icon(GlyphIcon.MORE, "More", () -> {
            positionTab = 0;
            openPanel(positionPanel());
        }), new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        root.addView(floatBar, at(Ui.dp(FLOAT_W), Ui.dp(48), Gravity.TOP | Gravity.START));
        floatBar.setVisibility(View.GONE);
    }

    private static final int FLOAT_W = 196;

    private GlyphIcon icon(int glyph, String desc, Runnable action) {
        GlyphIcon g = new GlyphIcon(this, glyph, false, 0.46f);
        g.setContentDescription(desc);
        Ui.pressable(g, 0.86f, action);
        return g;
    }

    /** Where the design goes: beside the rail and any open panel, between the bars. */
    void layoutBoard() {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) board.getLayoutParams();
        if (presenting) {
            p.leftMargin = p.topMargin = p.rightMargin = p.bottomMargin = 0;
        } else if (wide) {
            p.topMargin = Ui.dp(150);
            p.leftMargin = Ui.dp(104) + (panel.getVisibility() == View.VISIBLE ? Ui.dp(372) : 0);
            p.rightMargin = Ui.dp(20);
            p.bottomMargin = Ui.dp(84);
        } else {
            p.topMargin = Ui.dp(126);
            p.leftMargin = p.rightMargin = Ui.dp(6);
            p.bottomMargin = Ui.dp(146);
        }
        board.setLayoutParams(p);
    }

    // ---------------------------------------------------------------- changes, undo and redo

    /** After each change: kept, and one step for Undo. */
    void commit() {
        String now = design.toJson();
        if (now.equals(last)) {
            board.invalidate();
            return;
        }
        undo.push(last);
        while (undo.size() > 80) undo.removeLast();
        redo.clear();
        last = now;
        design.save(this);
        board.invalidate();
        refreshTools();
    }

    void undo() {
        if (undo.isEmpty()) return;
        redo.push(last);
        restore(undo.pop());
    }

    void redo() {
        if (redo.isEmpty()) return;
        undo.push(last);
        restore(redo.pop());
    }

    private void restore(String json) {
        WidgetDesign d = WidgetDesign.fromJson(json);
        if (d == null) return;
        int page = design.current;
        design = d;
        design.showPage(page);
        last = json;
        board.selected = Math.min(board.selected, design.elements.size() - 1);
        design.save(this);
        board.invalidate();
        refreshTools();
        refreshPanel();
    }

    WidgetDesign.Element chosen() {
        int s = board.selected;
        return s >= 0 && s < design.elements.size() ? design.elements.get(s) : null;
    }

    void select(int i) {
        board.selected = i;
        board.invalidate();
        refreshTools();
        refreshPanel();
    }

    // ---------------------------------------------------------------- the bar for the chosen thing

    void refreshTools() {
        undoBtn.setAlpha(undo.isEmpty() ? 0.35f : 1f);
        redoBtn.setAlpha(redo.isEmpty() ? 0.35f : 1f);
        nameChip.setText(design.name);
        nameChip.setContentDescription("Name: " + design.name);
        if (pagesChip != null) pagesChip.setText("Page " + (design.current + 1) + " / " + design.pages.size());
        updateZoomLabel();
        context.removeAllViews();
        WidgetDesign.Element e = chosen();
        if (e == null) {
            tool("Background", () -> openPanel(backgroundPanel()));
            tool(design.widget ? "Shape: " + WidgetDesign.SIZES[design.sizeKind] : "Size: " + design.inUnit(design.pageW) + " × " + design.inUnit(design.pageH),
                    () -> openPanel(sizePanel()));
            if (design.widget) tool("Tap elsewhere: " + WidgetDesign.ACTIONS[design.action], () -> openPanel(tapPanel(null)));
            tool("＋ Text", () -> openPanel(textPanel()));
            tool("＋ Elements", () -> openPanel(elementsPanel()));
            if (!design.widget) tool("Animate", () -> {
                animTab = 0;
                openPanel(animatePanel());
            });
            board.invalidate();
            return;
        }
        if (e.locked) {
            tool("Locked", null);
            tool("Unlock", this::toggleLock);
            tool("Position", () -> {
                positionTab = 0;
                openPanel(positionPanel());
            });
            return;
        }
        if (e.type == WidgetDesign.TEXT || e.type == WidgetDesign.STICKY) tool("Edit", () -> openSheet(textPage(e)));
        if (e.type == WidgetDesign.TABLE) tool("Edit table", () -> openPanel(tablePanel(e)));
        if (e.type == WidgetDesign.CHART) tool("Edit chart", () -> openPanel(chartPanel(e)));
        if (e.live()) tool(liveEditName(e), () -> openPanel(livePartPanel(e)));
        if (Toys.moves(e.type)) tool(e.type == WidgetDesign.SPINNER ? "Spin" : e.type == WidgetDesign.DICE ? "Roll" : "Flip", () -> playHere(e, 0));
        if (e.type == WidgetDesign.DRAWING) {
            inkDot(e);
            tool("Draw more", () -> {
                openPanel(drawPanel(false));
                drawOn = design.elements.indexOf(e);
            });
        } else if (e.type != WidgetDesign.STICKER && e.type != WidgetDesign.PHOTO) colourDot(e);
        if (e.type == WidgetDesign.STICKY) {
            View dot = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(e.stroke);
            d.setStroke(Ui.dp(2), 0x80FFFFFF);
            dot.setBackground(d);
            dot.setContentDescription("Text colour");
            Ui.pressable(dot, 0.9f, () -> openPanel(colourPanel("Text colour", e.stroke, false, c -> e.stroke = c)));
            context.addView(dot, gap(new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32))));
        }
        if (e.boxed()) {
            TextView font = chip(WidgetDesign.FONTS[e.font], false);
            font.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.NORMAL));
            font.setContentDescription("Font");
            Ui.pressable(font, 0.94f, () -> openPanel(fontPanel(e)));
            addTool(font);
            tool("−", () -> nudgeSize(e, -1));
            TextView size = chip(String.valueOf(fontSize(e)), false);
            size.setContentDescription("Font size");
            Ui.pressable(size, 0.94f, () -> openPanel(sizeListPanel(e)));
            addTool(size);
            tool("+", () -> nudgeSize(e, 1));
            if (e.type != WidgetDesign.CHART) {
                int[] aligns = {GlyphIcon.ALIGN_LEFT, GlyphIcon.ALIGN_CENTER, GlyphIcon.ALIGN_RIGHT};
                GlyphIcon al = icon(aligns[e.align], "Align", () -> {
                    e.align = (e.align + 1) % 3;
                    commit();
                });
                context.addView(al, gap(new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40))));
            }
        }
        if (e.isText()) {
            TextView font = chip(WidgetDesign.FONTS[e.font], false);
            font.setTypeface(Typeface.create(WidgetDesign.FAMILIES[e.font], Typeface.NORMAL));
            font.setContentDescription("Font");
            Ui.pressable(font, 0.94f, () -> openPanel(fontPanel(e)));
            addTool(font);
            tool("−", () -> nudgeSize(e, -1));
            TextView size = chip(String.valueOf(fontSize(e)), false);
            size.setContentDescription("Font size");
            Ui.pressable(size, 0.94f, () -> openPanel(sizeListPanel(e)));
            addTool(size);
            tool("+", () -> nudgeSize(e, 1));
            int[] aligns = {GlyphIcon.ALIGN_LEFT, GlyphIcon.ALIGN_CENTER, GlyphIcon.ALIGN_RIGHT};
            GlyphIcon al = icon(aligns[e.align], "Align", () -> {
                e.align = (e.align + 1) % 3;
                commit();
            });
            context.addView(al, gap(new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40))));
            styleChip("B", "Bold", e.bold, () -> e.bold = !e.bold);
            styleChip("I", "Italic", e.italic, () -> e.italic = !e.italic);
            styleChip("U", "Underline", e.underline, () -> e.underline = !e.underline);
            styleChip("S", "Strikethrough", e.strike, () -> e.strike = !e.strike);
            TextView aa = chip("aA", e.textCase != 0);
            aa.setContentDescription("Letter case");
            Ui.pressable(aa, 0.94f, () -> openPanel(casePanel(e)));
            addTool(aa);
            if (e.type == WidgetDesign.TEXT) {
                int[] lists = {GlyphIcon.BULLETS, GlyphIcon.BULLETS, GlyphIcon.NUMBERS};
                GlyphIcon li = icon(lists[e.list], "List: " + WidgetDesign.LISTS[e.list], () -> {
                    e.list = (e.list + 1) % 3;
                    commit();
                });
                li.setAlpha(e.list == 0 ? 0.6f : 1f);
                context.addView(li, gap(new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40))));
            }
            tool("Spacing", () -> openPanel(spacingPanel(e)));
        }
        if (e.type == WidgetDesign.DATE) tool("Format", () -> openPanel(formatPanel(e)));
        if (e.type == WidgetDesign.SHAPE && e.shape == WidgetDesign.LINE) {
            tool("Line style", () -> openPanel(linePanel(e)));
        } else if (e.type == WidgetDesign.SHAPE) {
            borderDot(e);
            tool("Border", () -> openPanel(borderPanel(e)));
            if (WidgetDesign.canRound(e.shape) || WidgetDesign.defaultSides(e.shape) > 0) tool("Corners", () -> openPanel(cornersPanel(e)));
            tool("Shape", () -> openPanel(shapePanel(e)));
        }
        if (e.type == WidgetDesign.PHOTO) {
            tool("Replace", this::pickPhoto);
            tool("Crop", () -> openPanel(cropPanel(e)));
            TextView fr = chip(e.frame != 0 ? "Frame: " + PhotoFrames.FRAMES[e.frame] : "Frame", e.frame != 0);
            fr.setContentDescription("Frame");
            Ui.pressable(fr, 0.94f, () -> openPanel(framePanel(e)));
            addTool(fr);
            if (e.frame == PhotoFrames.NONE) tool("Shape", () -> openPanel(photoShapePanel(e)));
        }
        if (e.type == WidgetDesign.STICKER) tool("Swap", () -> startActivityForResult(new Intent(this, StickerPickerActivity.class), PICK_STICKER));
        tool("See-through", () -> openPanel(opacityPanel(e)));
        TextView fx = chip(e.effect != 0 ? "Effects: " + WidgetDesign.EFFECTS[e.effect] : e.shadow ? "Effects: Shadow" : "Effects", e.effect != 0 || e.shadow);
        fx.setContentDescription("Effects");
        Ui.pressable(fx, 0.94f, () -> openPanel(effectsPanel(e)));
        addTool(fx);
        TextView an = chip(e.anim != 0 ? "Animate: " + WidgetDesign.ANIMS[e.anim] : "Animate", e.anim != 0 || e.loop != 0);
        an.setContentDescription("Animate");
        Ui.pressable(an, 0.94f, () -> {
            animTab = 1;
            openPanel(animatePanel());
        });
        addTool(an);
        if (design.widget) tool("Tap: " + WidgetDesign.ACTIONS[e.action], () -> openPanel(tapPanel(e)));
        tool("Position", () -> {
            positionTab = 0;
            openPanel(positionPanel());
        });
    }

    private void tool(String name, Runnable action) {
        TextView t = chip(name, false);
        if (action != null) Ui.pressable(t, 0.94f, action);
        else t.setAlpha(0.6f);
        addTool(t);
    }

    /** B, I, U or S, drawn the way it works, lit when on. */
    private void styleChip(String letter, String name, boolean on, Runnable flip) {
        TextView t = chip(letter, on);
        t.setContentDescription(name);
        if (letter.equals("B")) t.setTypeface(Typeface.DEFAULT_BOLD);
        if (letter.equals("I")) t.setTypeface(Typeface.create("serif", Typeface.ITALIC));
        if (letter.equals("U")) t.getPaint().setUnderlineText(true);
        if (letter.equals("S")) t.getPaint().setStrikeThruText(true);
        t.setMinWidth(Ui.dp(42));
        Ui.pressable(t, 0.92f, () -> {
            flip.run();
            commit();
        });
        addTool(t);
    }

    /** A ring in the border's colour, beside the fill's dot. */
    private void borderDot(WidgetDesign.Element e) {
        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0x00000000);
        d.setStroke(Ui.dp(5), e.strokeStyle == 0 ? 0x40FFFFFF : e.stroke);
        dot.setBackground(d);
        dot.setContentDescription("Border colour");
        Ui.pressable(dot, 0.9f, () -> openPanel(colourPanel("Border colour", e.stroke, false, c -> {
            e.stroke = c;
            if (e.strokeStyle == 0) e.strokeStyle = 1;
        })));
        context.addView(dot, gap(new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32))));
    }

    private void addTool(View v) {
        context.addView(v, gap(new LinearLayout.LayoutParams(-2, -2)));
    }

    private void colourDot(WidgetDesign.Element e) {
        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(e.color);
        d.setStroke(Ui.dp(2), 0x80FFFFFF);
        dot.setBackground(d);
        boolean none = (e.color >>> 24) == 0;
        if (none) {
            d.setColor(0x00000000);
            d.setStroke(Ui.dp(2), 0x80FFFFFF, Ui.dp(3), Ui.dp(3));
        }
        String what = e.type == WidgetDesign.SHAPE && e.shape != WidgetDesign.LINE ? "Fill colour" : e.type == WidgetDesign.STICKY ? "Note colour"
                : e.boxed() ? "Text colour" : "Colour";
        dot.setContentDescription(what);
        Ui.pressable(dot, 0.9f, () -> openPanel(colourPanel(what,
                e.color, e.type == WidgetDesign.SHAPE && e.shape != WidgetDesign.LINE, c -> e.color = c)));
        context.addView(dot, gap(new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32))));
        if (takesGradient(e)) {
            View g = new View(this);
            int from = gradientOnFill(e) ? e.fill : e.color;
            GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[] {from | 0xFF000000, (e.gradient != 0 ? e.color2 : from) | 0xFF000000});
            gd.setShape(GradientDrawable.OVAL);
            gd.setStroke(Ui.dp(2), e.gradient != 0 ? 0xFFE3A857 : 0x80FFFFFF);
            g.setBackground(gd);
            g.setContentDescription("Gradient");
            Ui.pressable(g, 0.9f, () -> openPanel(gradientPanel(e, gradientOnFill(e))));
            context.addView(g, gap(new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32))));
        }
    }

    /** A drawing's colour: tapping a new one paints every stroke in it. */
    private void inkDot(WidgetDesign.Element e) {
        int now = e.ink.isEmpty() ? 0xFF22170F : e.ink.get(0).color;
        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(now);
        d.setStroke(Ui.dp(2), 0x80FFFFFF);
        dot.setBackground(d);
        dot.setContentDescription("Ink colour");
        Ui.pressable(dot, 0.9f, () -> openPanel(colourPanel("Ink colour", now, false, c -> {
            for (WidgetDesign.Ink k : e.ink) k.color = c;
        })));
        context.addView(dot, gap(new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32))));
    }

    private TextView chip(String s, boolean on) {
        TextView t = text(14, on ? 0xFF22170F : Ui.WHITE, on);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        t.setBackground(new Ui.Glass(-1, on ? Ui.OCHRE : Ui.GLASS));
        return t;
    }

    /** Text size as people know it: design pixels. */
    int fontSize(WidgetDesign.Element e) { return Math.max(1, Math.round(e.size * design.widthPx())); }

    private void setFontSize(WidgetDesign.Element e, int px) {
        e.size = Math.max(1, px) / design.widthPx();
        commit();
    }

    private void nudgeSize(WidgetDesign.Element e, int dir) {
        int now = fontSize(e);
        int step = now < 24 ? 1 : now < 72 ? 2 : 4;
        setFontSize(e, Math.max(1, now + dir * step));
    }

    // ---------------------------------------------------------------- adding things

    /** A colour that shows on the background. */
    private int ink() {
        return design.style.darkInk() && design.style.opacity > 30 ? 0xFF22170F : 0xFFFFFFFF;
    }

    /** Spreads new things a little, so they do not land on each other. */
    private void spread(WidgetDesign.Element e, float x, float y) {
        float s = (design.elements.size() % 4) * 0.04f;
        e.x = x + s;
        e.y = y + s / Math.max(0.5f, design.aspect());
    }

    void add(int kind) {
        if (kind == WidgetDesign.STICKER) {
            startActivityForResult(new Intent(this, StickerPickerActivity.class), PICK_STICKER);
            return;
        }
        WidgetDesign.Element e = new WidgetDesign.Element(kind);
        spread(e, 0.5f, 0.5f);
        e.color = ink();
        switch (kind) {
            case WidgetDesign.TEXT:
                e.text = "Your text";
                e.size = design.widget ? 0.09f : 0.05f;
                e.w = 0.7f;
                break;
            case WidgetDesign.CLOCK:
                e.size = Math.min(0.2f, 0.42f * design.aspect());
                e.w = 0.8f;
                e.font = 1;
                e.action = design.widget ? 1 : 0;
                break;
            case WidgetDesign.DATE:
                e.size = 0.06f;
                e.w = 0.8f;
                e.format = 1;
                e.action = design.widget ? 2 : 0;
                break;
            case WidgetDesign.PHOTO:
                e.w = 0.5f;
                e.h = Math.min(0.5f, design.aspect() * 0.8f);
                e.action = design.widget ? 8 : 0;
                break;
            case WidgetDesign.SHAPE:
                e.w = 0.4f;
                e.h = Math.min(0.25f, design.aspect() * 0.5f);
                e.color = Theme.accent;
                break;
            case WidgetDesign.STICKY:
                e.w = Math.min(0.34f, design.aspect() * 0.34f);
                e.h = e.w;
                e.color = 0xFFFFE58A;
                e.stroke = 0xFF3A2A12;
                e.font = 6;
                e.size = e.w * 0.13f;
                e.text = "Write a note";
                e.angle = -2;
                break;
            case WidgetDesign.TABLE:
                e.text = "Item\tWhen\tWho\n\t\t\n\t\t\n\t\t";
                e.w = 0.7f;
                e.h = Math.min(0.36f, design.aspect() * 0.5f);
                e.size = design.widget ? 0.045f : 0.024f;
                e.bold = true;
                e.fill = Theme.accent;
                e.stroke = (ink() & 0xFFFFFF) | 0x66000000;
                e.strokeW = 0.004f;
                break;
            case WidgetDesign.CHART:
                e.text = "Mon, 3\nTue, 5\nWed, 2\nThu, 6\nFri, 4";
                e.w = 0.6f;
                e.h = Math.min(0.4f, design.aspect() * 0.5f);
                e.size = design.widget ? 0.045f : 0.022f;
                e.fill = Theme.accent;
                break;
            case WidgetDesign.MONTH:
                e.w = Math.min(0.6f, design.aspect() * 0.62f);
                e.h = e.w * 0.92f;
                e.size = e.w * 0.065f;
                e.fill = Theme.accent;
                e.action = design.widget ? 2 : 0;
                break;
            case WidgetDesign.WEEK:
                e.w = 0.86f;
                e.h = Math.min(0.17f, design.aspect() * 0.4f);
                e.size = design.widget ? 0.05f : 0.028f;
                e.fill = Theme.accent;
                e.action = design.widget ? 2 : 0;
                break;
            case WidgetDesign.AGENDA:
                e.w = 0.8f;
                e.h = Math.min(0.4f, design.aspect() * 0.7f);
                e.size = design.widget ? 0.05f : 0.026f;
                e.fill = Theme.accent;
                e.action = design.widget ? 2 : 0;
                break;
            case WidgetDesign.COUNTDOWN:
                e.w = 0.6f;
                e.h = Math.min(0.26f, design.aspect() * 0.5f);
                e.size = design.widget ? 0.07f : 0.04f;
                e.text = "the holiday";
                e.ref = java.time.LocalDate.now().plusDays(30).toString();
                e.fill = Theme.accent;
                break;
            case WidgetDesign.BADGE:
                e.w = Math.min(0.26f, design.aspect() * 0.42f);
                e.h = e.w * 1.08f;
                e.fill = 0xFFD9573B;
                e.stroke = 0xFFFFFBF4;
                e.color = 0xFF22170F;
                e.action = design.widget ? 2 : 0;
                break;
            case WidgetDesign.ANALOG:
                e.w = Math.min(0.42f, design.aspect() * 0.8f);
                e.h = e.w;
                e.fill = (ink() & 0xFFFFFF) == 0xFFFFFF ? 0x33FFFFFF : 0x22000000;
                e.stroke = Theme.accent;
                e.action = design.widget ? 1 : 0;
                break;
            case WidgetDesign.CHECKLIST:
                e.w = 0.7f;
                e.h = Math.min(0.32f, design.aspect() * 0.6f);
                e.size = design.widget ? 0.055f : 0.03f;
                e.text = "[x] Water the plants\n[ ] Call Sam\n[ ] Buy bread";
                e.fill = Theme.accent;
                break;
            case WidgetDesign.STARRED:
                e.w = 0.7f;
                e.h = Math.min(0.3f, design.aspect() * 0.6f);
                e.size = design.widget ? 0.05f : 0.028f;
                e.fill = Theme.accent;
                e.action = design.widget ? 6 : 0;
                break;
            case WidgetDesign.SPINNER:
            case WidgetDesign.DICE:
            case WidgetDesign.COIN: {
                float side = Math.min(kind == WidgetDesign.SPINNER ? 0.5f : 0.34f, design.aspect() * 0.8f);
                e.w = side;
                e.h = side;
                e.fill = kind == WidgetDesign.SPINNER ? Theme.accent : kind == WidgetDesign.DICE ? 0xFFFFFDF8 : 0xFFE3A857;
                e.color = kind == WidgetDesign.SPINNER ? 0xFFD9D4CC : 0xFF2B2118;
                e.stroke = kind == WidgetDesign.SPINNER ? 0xFF2B2118 : 0xFFE8534A;
                e.state = kind == WidgetDesign.DICE ? 6 : 0;
                break;
            }
            case WidgetDesign.BUDS:
                e.w = 0.7f;
                e.h = Math.min(0.24f, design.aspect() * 0.6f);
                e.size = design.widget ? 0.06f : 0.03f;
                e.fill = 0xFF5FB85A;
                e.action = 12;
                askForBluetooth();
                break;
            case WidgetDesign.MUSIC:
                e.w = 0.86f;
                e.h = Math.min(0.3f, design.aspect() * 0.8f);
                e.size = design.widget ? 0.055f : 0.03f;
                e.fill = Theme.accent;
                break;
            case WidgetDesign.COUNTER:
                e.w = 0.7f;
                e.h = Math.min(0.3f, design.aspect() * 0.7f);
                e.size = design.widget ? 0.06f : 0.03f;
                e.fill = Theme.accent;
                e.text = "Glasses of water";
                e.days = 8;
                break;
            case WidgetDesign.BUBBLES:
                e.w = 0.7f;
                e.h = Math.min(0.5f, design.aspect() * 0.8f);
                e.format = 1;
                e.fill = 0xFFBFE3F7;
                break;
            case WidgetDesign.BUTTON:
                e.w = 0.42f;
                e.h = Math.min(0.12f, design.aspect() * 0.3f);
                e.size = design.widget ? 0.06f : 0.03f;
                e.fill = Theme.accent;
                e.action = 5;
                break;
            default:
                e.size = design.widget ? 0.05f : 0.03f;
                e.w = 0.8f;
                e.align = 0;
                if (design.widget && kind == WidgetDesign.EVENT) e.action = 2;
                if (design.widget && kind == WidgetDesign.NOTE) e.action = 4;
                break;
        }
        design.elements.add(e);
        board.selected = design.elements.size() - 1;
        commit();
        if (kind == WidgetDesign.PHOTO) pickPhoto();
        else if (kind == WidgetDesign.TEXT || kind == WidgetDesign.STICKY) openSheet(textPage(e));
        else if (kind == WidgetDesign.TABLE) openPanel(tablePanel(e));
        else if (kind == WidgetDesign.CHART) openPanel(chartPanel(e));
    }

    /** Text in one of three sizes, like a heading, a subheading and body text. */
    void addText(String words, float size, int font) {
        WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.TEXT);
        spread(e, 0.5f, 0.4f);
        e.text = words;
        e.size = size;
        e.font = font;
        e.w = 0.8f;
        e.color = ink();
        design.elements.add(e);
        board.selected = design.elements.size() - 1;
        commit();
    }

    void addShape(int shape) {
        WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.SHAPE);
        spread(e, 0.5f, 0.5f);
        e.shape = shape;
        e.color = Theme.accent;
        e.stroke = ink();
        float side = Math.min(0.32f, design.aspect() * 0.5f);
        boolean wideOne = shape == WidgetDesign.PILL || shape == WidgetDesign.ARROW_RIGHT || shape == WidgetDesign.ARROW_LEFT
                || shape == WidgetDesign.DOUBLE_ARROW || shape == WidgetDesign.SLANTED || shape == WidgetDesign.CHEVRON;
        e.w = shape == WidgetDesign.LINE ? 0.5f : wideOne ? side * 1.6f : side;
        e.h = shape == WidgetDesign.LINE ? 0.008f : shape == WidgetDesign.BUBBLE || shape == WidgetDesign.DOCUMENT ? side * 0.8f
                : shape == WidgetDesign.ARROW_UP || shape == WidgetDesign.ARROW_DOWN ? side * 1.4f : side;
        if (shape == WidgetDesign.ARROW_UP || shape == WidgetDesign.ARROW_DOWN) e.w = side * 0.7f;
        design.elements.add(e);
        board.selected = design.elements.size() - 1;
        commit();
    }

    /** A line: solid, dashed or dotted, with no ends, an arrowhead or two. */
    void addLine(int style, int ends) {
        WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.SHAPE);
        spread(e, 0.5f, 0.5f);
        e.shape = WidgetDesign.LINE;
        e.color = ink();
        e.strokeStyle = style;
        e.ends = ends;
        e.w = 0.5f;
        e.h = 0.008f;
        design.elements.add(e);
        board.selected = design.elements.size() - 1;
        commit();
    }

    void addSticker(String id) {
        WidgetDesign.Element e = chosen();
        if (e != null && e.type == WidgetDesign.STICKER) {
            e.ref = id;
        } else {
            e = new WidgetDesign.Element(WidgetDesign.STICKER);
            e.ref = id;
            e.w = Math.min(0.3f, design.aspect() * 0.6f);
            spread(e, 0.62f, 0.42f);
            design.elements.add(e);
            board.selected = design.elements.size() - 1;
        }
        commit();
    }

    // ---------------------------------------------------------------- arranging

    /** Moves the chosen thing up (towards the front) or down the stack; to the very end with all. */
    void arrange(int by, boolean all) {
        int i = board.selected;
        int n = design.elements.size();
        if (i < 0 || i >= n) return;
        int j = all ? (by > 0 ? n - 1 : 0) : i + by;
        if (j < 0 || j >= n || j == i) return;
        design.elements.add(j, design.elements.remove(i));
        board.selected = j;
        commit();
        refreshPanel();
    }

    private void duplicate() {
        WidgetDesign.Element e = chosen();
        if (e == null) return;
        WidgetDesign.Element c = e.copy();
        c.locked = false;
        c.x = Math.min(1, c.x + 0.04f);
        c.y = Math.min(1, c.y + 0.04f / Math.max(0.5f, design.aspect()));
        design.elements.add(board.selected + 1, c);
        board.selected = board.selected + 1;
        commit();
        refreshPanel();
    }

    void deleteChosen() {
        if (chosen() == null) return;
        design.elements.remove(board.selected);
        board.selected = -1;
        commit();
        refreshPanel();
    }

    void toggleLock() {
        WidgetDesign.Element e = chosen();
        if (e == null) return;
        e.locked = !e.locked;
        commit();
        refreshPanel();
        show(e.locked ? "Locked: it stays where it is." : "Unlocked.");
    }

    /** The chosen thing's bounds as it is turned, in design pixels. */
    RectF turnedBox(WidgetDesign.Element e, float w, float h) {
        RectF b = WidgetDesign.box(this, e, w, h);
        if (!e.ticks() && e.angle != 0) {
            Matrix m = new Matrix();
            m.setRotate(e.angle, b.centerX(), b.centerY());
            m.mapRect(b);
        }
        return b;
    }

    /** Lines the chosen thing up with the page: 0 top, 1 middle, 2 bottom, 3 left, 4 centre, 5 right. */
    void alignToPage(int where) {
        WidgetDesign.Element e = chosen();
        if (e == null || e.locked) return;
        float w = design.widthPx(), h = design.heightPx();
        RectF b = turnedBox(e, w, h);
        float dx = 0, dy = 0;
        switch (where) {
            case 0: dy = -b.top; break;
            case 1: dy = h / 2 - b.centerY(); break;
            case 2: dy = h - b.bottom; break;
            case 3: dx = -b.left; break;
            case 4: dx = w / 2 - b.centerX(); break;
            default: dx = w - b.right; break;
        }
        e.x += dx / w;
        e.y += dy / h;
        commit();
    }

    // ---------------------------------------------------------------- pages

    void addPage(boolean copy) {
        design.addPage(copy);
        board.selected = -1;
        commit();
        refreshGrid();
        show("Page " + (design.current + 1) + " of " + design.pages.size());
    }

    void goToPage(int i) {
        if (i < 0 || i >= design.pages.size() || i == design.current) return;
        design.showPage(i);
        if (presenting) board.startPage();
        board.playStart = -1;
        board.selected = -1;
        board.invalidate();
        refreshTools();
        refreshPanel();
    }

    void deletePage(int i) {
        if (design.pages.size() <= 1) {
            show("A design keeps at least one page.");
            return;
        }
        design.deletePage(i);
        board.selected = -1;
        commit();
        refreshGrid();
    }

    void movePage(int from, int to) {
        if (to < 0 || to >= design.pages.size()) return;
        design.movePage(from, to);
        commit();
        refreshGrid();
    }

    private void buildGrid() {
        grid = new FrameLayout(this);
        grid.setBackgroundColor(0xFF100C0A);
        grid.setClickable(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER);
        TextView add = chip("＋ Add page", false);
        Ui.pressable(add, 0.94f, () -> addPage(false));
        bar.addView(add, gap(new LinearLayout.LayoutParams(-2, -2)));
        TextView dup = chip("Duplicate page", false);
        Ui.pressable(dup, 0.94f, () -> addPage(true));
        bar.addView(dup, gap(new LinearLayout.LayoutParams(-2, -2)));
        TextView del = chip("Delete page", false);
        Ui.pressable(del, 0.94f, () -> deletePage(design.current));
        bar.addView(del, gap(new LinearLayout.LayoutParams(-2, -2)));
        TextView done = chip("Done", true);
        Ui.pressable(done, 0.94f, this::hideGrid);
        bar.addView(done, gap(new LinearLayout.LayoutParams(-2, -2)));
        HorizontalScrollView bs = new HorizontalScrollView(this);
        bs.setHorizontalScrollBarEnabled(false);
        bs.addView(bar);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.gravity = Gravity.CENTER_HORIZONTAL;
        bp.topMargin = Ui.dp(28);
        bp.bottomMargin = Ui.dp(20);
        col.addView(bs, bp);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        gridCards = new WidgetStyleActivity.FlowRow(this, Ui.dp(18));
        gridCards.setPadding(Ui.dp(wide ? 48 : 16), 0, Ui.dp(wide ? 48 : 16), Ui.dp(40));
        scroll.addView(gridCards);
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        grid.addView(col, match());
        root.addView(grid, match());
        grid.setVisibility(View.GONE);
    }

    void showGrid() {
        if (design.widget) return;
        closePanel();
        grid.setVisibility(View.VISIBLE);
        refreshGrid();
    }

    void hideGrid() {
        grid.setVisibility(View.GONE);
        board.invalidate();
        refreshTools();
    }

    boolean gridShown() { return grid.getVisibility() == View.VISIBLE; }

    private void refreshGrid() {
        if (!gridShown()) {
            refreshTools();
            return;
        }
        gridCards.removeAllViews();
        int cardW = Ui.dp(wide ? 240 : 150);
        for (int i = 0; i < design.pages.size(); i++) {
            final int page = i;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            FrameLayout pic = new FrameLayout(this);
            int ph = Math.round(Math.min(cardW * design.aspect(), cardW * 1.5f));
            int pw = Math.round(ph / design.aspect());
            ImageView img = new ImageView(this);
            img.setImageBitmap(design.pageThumbnail(this, i, Math.max(1, pw)));
            pic.addView(img, at(pw, ph, Gravity.CENTER));
            GradientDrawable frame = new GradientDrawable();
            frame.setCornerRadius(Ui.dp(10));
            frame.setStroke(Ui.dp(i == design.current ? 3 : 1), i == design.current ? Theme.accent : 0x40FFFFFF);
            pic.setForeground(frame);
            GlyphIcon more = new GlyphIcon(this, GlyphIcon.MORE, false, 0.42f);
            more.setBackground(new Ui.Glass(-1, 0xE6181210));
            more.setContentDescription("Page " + (i + 1) + " options");
            Ui.pressable(more, 0.9f, () -> openSheet(pageMenu(page)));
            FrameLayout.LayoutParams mp = at(Ui.dp(34), Ui.dp(34), Gravity.TOP | Gravity.END);
            mp.topMargin = mp.rightMargin = Ui.dp(6);
            pic.addView(more, mp);
            card.addView(pic, new LinearLayout.LayoutParams(cardW, Math.round(Math.min(cardW * design.aspect(), cardW * 1.5f))));
            TextView n = text(13, 0xCCFFFFFF, false);
            n.setText(String.valueOf(i + 1));
            n.setGravity(Gravity.START);
            card.addView(n, new LinearLayout.LayoutParams(-1, Ui.dp(26)));
            card.setContentDescription("Page " + (i + 1));
            Ui.pressable(card, 0.96f, () -> {
                goToPage(page);
                hideGrid();
            });
            card.setLayoutParams(new LinearLayout.LayoutParams(cardW, -2));
            gridCards.addView(card);
        }
        FrameLayout plus = new FrameLayout(this);
        plus.setBackground(new Ui.Glass(Ui.dp(12), Ui.GLASS));
        plus.addView(new GlyphIcon(this, GlyphIcon.ADD, false, 0.5f), at(Ui.dp(40), Ui.dp(40), Gravity.CENTER));
        plus.setContentDescription("Add a page at the end");
        Ui.pressable(plus, 0.95f, () -> {
            design.showPage(design.pages.size() - 1);
            addPage(false);
        });
        plus.setLayoutParams(new LinearLayout.LayoutParams(cardW, Math.round(Math.min(cardW * design.aspect(), cardW * 1.5f))));
        gridCards.addView(plus);
        refreshTools();
    }

    private Page pageMenu(int page) {
        return new Page("Page " + (page + 1), list -> {
            action(list, "Duplicate", () -> {
                closeSheet();
                design.showPage(page);
                addPage(true);
            });
            action(list, "Add a blank page after", () -> {
                closeSheet();
                design.showPage(page);
                addPage(false);
            });
            if (page > 0) action(list, "Move earlier", () -> {
                closeSheet();
                movePage(page, page - 1);
            });
            if (page < design.pages.size() - 1) action(list, "Move later", () -> {
                closeSheet();
                movePage(page, page + 1);
            });
            if (design.pages.size() > 1) danger(list, "Delete page", () -> {
                closeSheet();
                deletePage(page);
            });
        });
    }

    // ---------------------------------------------------------------- zoom and full screen

    static float zoomOf(float fraction) { return (float) (0.25 * Math.pow(16, fraction)); }

    static float fractionOf(float zoom) { return (float) (Math.log(zoom / 0.25) / Math.log(16)); }

    void setZoom(float z) {
        board.zoom = Math.max(0.25f, Math.min(4f, z));
        if (board.zoom <= 1.001f) board.panX = board.panY = 0;
        board.invalidate();
        updateZoomLabel();
    }

    private void updateZoomLabel() {
        if (zoomBar == null || board == null) return;
        zoomBar.setFraction(fractionOf(board.zoom));
        board.place();
        float perDp = Ui.dp(100) / 100f;
        int pct = board.dw <= 0 ? 100 : Math.round(board.dw / (design.widthPx() * perDp) * 100);
        zoomLabel.setText(pct + "%");
    }

    /** Full screen: the design alone. Tap the right half for the next page, the left for the one before. */
    void present(boolean on) {
        presenting = on;
        if (on) {
            closePanel();
            board.selected = -1;
        }
        int v = on ? View.GONE : View.VISIBLE;
        topRow.setVisibility(v);
        contextScroll.setVisibility(v);
        rail.setVisibility(v);
        ((View) bottomBar.getTag()).setVisibility(v);
        floatBar.setVisibility(View.GONE);
        exitPresent.setVisibility(on ? View.VISIBLE : View.GONE);
        exitPresent.bringToFront();
        board.zoom = 1;
        board.panX = board.panY = 0;
        board.playStart = -1;
        if (on) board.startPage();
        layoutBoard();
        refreshTools();
    }

    @Override
    protected void onBack() {
        if (presenting) present(false);
        else if (gridShown()) hideGrid();
        else if (!pages.isEmpty()) pop();
        else if (panel.getVisibility() == View.VISIBLE) popPanel();
        else super.onBack();
    }

    @Override
    protected boolean onWheelZoom(float factor, MotionEvent e) {
        PointF p = presenting ? null : inside(board, e);
        if (p == null) return false;
        float before = board.zoom, x = p.x - board.getWidth() / 2f, y = p.y - board.getHeight() / 2f;
        float now = Math.max(0.25f, Math.min(4f, before * factor));
        board.panX = x - (x - board.panX) * now / before;
        board.panY = y - (y - board.panY) * now / before;
        setZoom(now);
        return true;
    }

    /** The wheel moves a zoomed page. */
    @Override
    protected boolean onWheel(float down, float across, MotionEvent e) {
        if (presenting || board.zoom <= 1.001f || inside(board, e) == null) return false;
        board.panX -= across * Ui.dp(64);
        board.panY += down * Ui.dp(64);
        setZoom(board.zoom);
        return true;
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        int k = e.getKeyCode();
        if (presenting) {
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_SPACE || k == KeyEvent.KEYCODE_PAGE_DOWN || k == KeyEvent.KEYCODE_ENTER
                    || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_CENTER) {
                if (down) board.advance();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) board.retreat();
                return true;
            }
            if (k == KeyEvent.KEYCODE_ESCAPE) {
                if (down) present(false);
                return true;
            }
        }
        if (e.isCtrlPressed() && k == KeyEvent.KEYCODE_Z) {
            if (down) {
                if (e.isShiftPressed()) redo();
                else undo();
            }
            return true;
        }
        if (e.isCtrlPressed() && k == KeyEvent.KEYCODE_Y) {
            if (down) redo();
            return true;
        }
        if ((k == KeyEvent.KEYCODE_DEL || k == KeyEvent.KEYCODE_FORWARD_DEL) && chosen() != null && !(getCurrentFocus() instanceof EditText)) {
            if (down && !chosen().locked) deleteChosen();
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- the side panel

    void openPanel(Page p) {
        panelPages.clear();
        panelPages.add(p);
        boolean was = panel.getVisibility() == View.VISIBLE;
        panel.setVisibility(View.VISIBLE);
        panel.bringToFront();
        renderPanel();
        if (!was) {
            panel.setAlpha(0f);
            panel.setTranslationX(wide ? -Ui.dp(24) : 0);
            panel.setTranslationY(wide ? 0 : Ui.dp(40));
            panel.animate().alpha(1).translationX(0).translationY(0).setDuration(260).setInterpolator(Ui.EASE).start();
            layoutBoard();
        }
    }

    void pushPanel(Page p) {
        panelPages.add(p);
        renderPanel();
    }

    void popPanel() {
        if (panelPages.size() > 1) {
            panelPages.remove(panelPages.size() - 1);
            renderPanel();
        } else {
            closePanel();
        }
    }

    void closePanel() {
        if (panel.getVisibility() != View.VISIBLE) return;
        panelPages.clear();
        panel.setVisibility(View.GONE);
        layoutBoard();
    }

    boolean panelOpen() { return panel.getVisibility() == View.VISIBLE; }

    String panelShowing() { return panelPages.isEmpty() ? null : panelPages.get(panelPages.size() - 1).title; }

    void refreshPanel() {
        if (panelOpen() && !panelPages.isEmpty()) renderPanel();
    }

    private void renderPanel() {
        Page p = panelPages.get(panelPages.size() - 1);
        panelTitle.setText(p.title);
        panelBack.setVisibility(panelPages.size() > 1 ? View.VISIBLE : View.GONE);
        ((FrameLayout.LayoutParams) panelTitle.getLayoutParams()).leftMargin = Ui.dp(panelPages.size() > 1 ? 52 : 20);
        panelTitle.requestLayout();
        panelBody.removeAllViews();
        p.build.accept(panelBody);
    }

    private void heading(LinearLayout list, String s) {
        TextView h = text(13, Ui.OCHRE, true);
        h.setGravity(Gravity.START);
        h.setText(s);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = Ui.dp(20);
        p.topMargin = Ui.dp(list.getChildCount() == 0 ? 4 : 18);
        p.bottomMargin = Ui.dp(8);
        list.addView(h, p);
    }

    private void note(LinearLayout list, String s) {
        TextView t = text(13, 0x99FFF1E0, false);
        t.setSingleLine(false);
        t.setGravity(Gravity.START);
        t.setText(s);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = Ui.dp(20);
        p.topMargin = Ui.dp(6);
        list.addView(t, p);
    }

    /** A wide button in a panel. */
    private TextView button(LinearLayout list, String name, Runnable action) {
        TextView t = chip(name, false);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
        t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        Ui.pressable(t, 0.97f, action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = Ui.dp(16);
        p.topMargin = Ui.dp(6);
        list.addView(t, p);
        return t;
    }

    /** Buttons two to a row. A null action shows a button that cannot be used now. */
    private void pairs(LinearLayout list, String[] names, Runnable[] actions) {
        for (int i = 0; i < names.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            for (int k = i; k < Math.min(names.length, i + 2); k++) {
                TextView t = chip(names[k], false);
                t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
                t.setContentDescription(names[k]);
                if (actions[k] != null) Ui.pressable(t, 0.96f, actions[k]);
                else t.setAlpha(0.35f);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(46), 1);
                p.leftMargin = p.rightMargin = Ui.dp(4);
                row.addView(t, p);
            }
            if (names.length - i == 1) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.leftMargin = rp.rightMargin = Ui.dp(12);
            rp.topMargin = Ui.dp(6);
            list.addView(row, rp);
        }
    }

    /** A choice in a panel: picking it keeps the panel open, so the next can be tried. */
    private void pick(LinearLayout list, String name, boolean on, Runnable action) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, on ? Ui.WHITE : 0xCCFFFFFF), new LinearLayout.LayoutParams(0, -2, 1));
        GlyphIcon check = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.6f);
        check.setColor(Ui.RED);
        check.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        r.addView(check, new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        r.setContentDescription(name);
        Ui.pressable(r, 0.97f, () -> {
            action.run();
            refreshPanel();
        });
    }

    /** Two or more tabs across the top of a panel. */
    private void tabs(LinearLayout list, String[] names, int on, java.util.function.IntConsumer chose) {
        LinearLayout row = new LinearLayout(this);
        row.setBackground(new Ui.Glass(-1, Ui.GLASS));
        row.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            TextView t = text(14, i == on ? 0xFF22170F : Ui.WHITE, i == on);
            t.setText(names[i]);
            t.setContentDescription(names[i]);
            if (i == on) t.setBackground(new Ui.Glass(-1, Ui.OCHRE));
            Ui.pressable(t, 0.96f, () -> {
                chose.accept(k);
                refreshPanel();
            });
            row.addView(t, new LinearLayout.LayoutParams(0, Ui.dp(38), 1));
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = Ui.dp(16);
        p.bottomMargin = Ui.dp(6);
        list.addView(row, p);
    }

    private void slider(LinearLayout list, float fraction, String desc, LineSeekBar.Listener l) {
        LineSeekBar bar = new LineSeekBar(this);
        bar.setFraction(fraction);
        bar.setContentDescription(desc);
        bar.setListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(52));
        p.leftMargin = p.rightMargin = Ui.dp(22);
        list.addView(bar, p);
    }

    // ---------------------------------------------------------------- the panels

    private Page elementsPanel() {
        return new Page("Elements", list -> {
            heading(list, "Lines");
            WidgetStyleActivity.FlowRow lines = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
            lines.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
            String[] lineNames = {"Line", "Dashed line", "Dotted line", "Arrow", "Double arrow line"};
            int[][] lineKinds = {{1, 0}, {2, 0}, {3, 0}, {1, 1}, {1, 2}};
            for (int i = 0; i < lineNames.length; i++) {
                final int[] k = lineKinds[i];
                LineTile t = new LineTile(this, k[0], k[1]);
                t.setContentDescription("Add a " + lineNames[i].toLowerCase(Locale.ROOT));
                t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(64)));
                Ui.pressable(t, 0.92f, () -> addLine(k[0], k[1]));
                lines.addView(t);
            }
            list.addView(lines, new LinearLayout.LayoutParams(-1, -2));
            for (int g = 0; g < WidgetDesign.SHAPE_GROUPS.length; g++) {
                heading(list, WidgetDesign.SHAPE_GROUPS[g]);
                WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
                row.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
                for (int k : WidgetDesign.SHAPE_GROUP_ITEMS[g]) {
                    ShapeTile t = new ShapeTile(this, k);
                    t.setContentDescription("Add a " + WidgetDesign.SHAPES[k].toLowerCase(Locale.ROOT));
                    t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(64)));
                    Ui.pressable(t, 0.92f, () -> addShape(k));
                    row.addView(t);
                }
                list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            heading(list, "Photos and stickers");
            button(list, "Photo frame", () -> add(WidgetDesign.PHOTO));
            button(list, "Sticker", () -> add(WidgetDesign.STICKER));
            heading(list, "Live");
            button(list, "Clock, date and more", () -> pushPanel(livePanel()));
            heading(list, "Tables, charts and notes");
            button(list, "Table", () -> add(WidgetDesign.TABLE));
            button(list, "Chart", () -> add(WidgetDesign.CHART));
            button(list, "Sticky note", () -> add(WidgetDesign.STICKY));
        });
    }

    private Page textPanel() {
        return new Page("Text", list -> {
            float k = design.widget ? 1.6f : 1f;
            TextView box = button(list, "Add a text box", () -> add(WidgetDesign.TEXT));
            box.setTextColor(0xFF22170F);
            box.setBackground(new Ui.Glass(Ui.dp(14), Ui.OCHRE));
            heading(list, "Default text styles");
            TextView h = button(list, "Add a heading", () -> addText("Add a heading", 0.075f * k, 2));
            h.setTextSize(24);
            h.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
            TextView sub = button(list, "Add a subheading", () -> addText("Add a subheading", 0.045f * k, 0));
            sub.setTextSize(18);
            sub.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            TextView body = button(list, "Add a little bit of body text", () -> addText("Add a little bit of body text", 0.026f * k, 0));
            body.setTextSize(13);
            heading(list, "Live text");
            button(list, "Greeting", () -> add(WidgetDesign.GREETING));
            button(list, "Today's date", () -> add(WidgetDesign.DATE));
        });
    }

    private Page photosPanel() {
        return new Page("Photos", list -> {
            button(list, "Add a photo from this device", () -> {
                board.selected = -1;
                pickPhoto();
            });
            button(list, "Add an empty photo frame", () -> {
                board.selected = -1;
                WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.PHOTO);
                spread(e, 0.5f, 0.5f);
                e.w = 0.5f;
                e.h = Math.min(0.5f, design.aspect() * 0.8f);
                design.elements.add(e);
                board.selected = design.elements.size() - 1;
                commit();
            });
            List<File> mine = uploads();
            if (!mine.isEmpty()) {
                heading(list, "Your uploads");
                photoGrid(list, mine, f -> {
                    board.selected = -1;
                    try {
                        Bitmap pic = Images.decode(this, Uri.fromFile(f), 1400);
                        if (pic != null) usePhoto(pic);
                    } catch (java.io.IOException | RuntimeException ex) {
                        show("That photo could not be opened.");
                    }
                });
            }
            List<Uri> device = devicePhotos(60);
            heading(list, "On this device");
            if (device.isEmpty()) {
                note(list, "Voyager can show your latest photos here once Files has storage access. Until then, add them one at a time with the button above.");
            } else {
                photoGrid(list, device, u -> {
                    board.selected = -1;
                    try {
                        Bitmap pic = Images.decode(this, u, 1400);
                        if (pic != null) usePhoto(pic);
                    } catch (java.io.IOException | RuntimeException ex) {
                        show("That photo could not be opened.");
                    }
                });
            }
            note(list, "Photos are copied into the design, so it keeps them if the original is moved.");
        });
    }

    /** Every photo already used in a design, the latest first. */
    List<File> uploads() {
        File[] files = WidgetDesign.photoDir(this).listFiles((d, n) -> n.endsWith(".jpg") || n.endsWith(".png"));
        ArrayList<File> out = new ArrayList<>();
        if (files != null) java.util.Collections.addAll(out, files);
        out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        while (out.size() > 60) out.remove(out.size() - 1);
        return out;
    }

    /** The latest photos on the device, if Voyager may read them; none otherwise. */
    List<Uri> devicePhotos(int most) {
        ArrayList<Uri> out = new ArrayList<>();
        Uri base = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        try (android.database.Cursor c = getContentResolver().query(base, new String[] {android.provider.BaseColumns._ID}, null, null,
                android.provider.MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            if (c != null) while (c.moveToNext() && out.size() < most) out.add(android.content.ContentUris.withAppendedId(base, c.getLong(0)));
        } catch (RuntimeException e) {
            // No access: the system picker still works.
        }
        return out;
    }

    /** Square pictures in rows, loaded a little later so the panel opens at once. */
    private <T> void photoGrid(LinearLayout list, List<T> items, java.util.function.Consumer<T> chose) {
        WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(8));
        row.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(16), Ui.dp(4));
        int side = Ui.dp(wide ? 98 : 84);
        for (T item : items) {
            android.widget.ImageView v = new android.widget.ImageView(this);
            v.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            v.setBackground(new Ui.Glass(Ui.dp(10), Ui.GLASS));
            v.setClipToOutline(true);
            v.setContentDescription(item instanceof File ? "Your photo " + ((File) item).getName() : "Photo on this device");
            v.setLayoutParams(new LinearLayout.LayoutParams(side, side));
            Ui.pressable(v, 0.94f, () -> chose.accept(item));
            row.addView(v);
            worker.execute(() -> {
                Bitmap b = null;
                try {
                    Uri u = item instanceof File ? Uri.fromFile((File) item) : (Uri) item;
                    b = Images.decodeToCover(this, u, side, side);
                } catch (java.io.IOException | RuntimeException ignored) {
                    // Left empty.
                }
                Bitmap got = b;
                if (got != null) handler.post(() -> v.setImageBitmap(got));
            });
        }
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---------------------------------------------------------------- tools: draw, notes, tables, charts

    /** The brush: 0 pen, 1 marker, 2 highlighter; or the eraser. Sizes are shares of the design's width. */
    int brush;
    int brushColour = 0xFF22170F;
    float brushSize = 0.008f;
    boolean erasing;
    /** The drawing that strokes go into while the panel is open; -1 for a new one. */
    int drawOn = -1;

    /** Whether touches on the page draw, rather than choose and move. */
    boolean drawing() {
        String t = panelShowing();
        return "Draw".equals(t) || "Signature".equals(t);
    }

    private Page toolsPanel() {
        return new Page("Tools", list -> {
            note(list, "Draw by hand, sign, or add a note, a table or a chart.");
            button(list, "Draw: pen, marker and highlighter", () -> {
                brushColour = ink() == 0xFFFFFFFF && design.style.opacity > 30 ? 0xFFFFFFFF : 0xFF22170F;
                if (erasing) erasing = false;
                pushPanel(drawPanel(false));
                drawOn = -1;
            });
            button(list, "Signature", () -> {
                brush = 0;
                erasing = false;
                brushColour = ink() == 0xFFFFFFFF ? 0xFFFFFFFF : 0xFF1D2A44;
                brushSize = 0.004f;
                pushPanel(drawPanel(true));
                drawOn = -1;
            });
            button(list, "Sticky note", () -> add(WidgetDesign.STICKY));
            button(list, "Table", () -> add(WidgetDesign.TABLE));
            button(list, "Chart", () -> add(WidgetDesign.CHART));
        });
    }

    private Page drawPanel(boolean signature) {
        return new Page(signature ? "Signature" : "Draw", list -> {
            note(list, signature ? "Sign on the page with a finger or a pen. Each signature is one part, to move and resize."
                    : "Draw on the page with a finger or a pen. What you draw now is kept as one drawing; close this panel when you're done.");
            String[] names = {"Pen", "Marker", "Highlighter", "Eraser"};
            Runnable[] picks = new Runnable[4];
            for (int i = 0; i < 4; i++) {
                final int k = i;
                boolean on = k == 3 ? erasing : !erasing && brush == k;
                names[i] = (on ? "✓ " : "") + names[i];
                picks[i] = () -> {
                    if (k == 3) erasing = true;
                    else {
                        erasing = false;
                        if (brush != k) brushSize = k == 2 ? 0.03f : k == 1 ? 0.014f : 0.008f;
                        brush = k;
                    }
                    refreshPanel();
                };
            }
            pairs(list, names, picks);
            heading(list, (erasing ? "Eraser size: " : "Size: ") + Math.max(1, Math.round(brushSize * design.widthPx())) + " px");
            slider(list, (float) Math.sqrt(brushSize / 0.06f), "Brush size", new LineSeekBar.Listener() {
                public void onScrub(float f) { brushSize = Math.max(0.001f, f * f * 0.06f); }
                public void onSeek(float f) {
                    onScrub(f);
                    refreshPanel();
                }
            });
            if (!erasing) {
                heading(list, "Colour");
                int[] cols = new int[SWATCHES.length];
                System.arraycopy(SWATCHES, 0, cols, 0, cols.length);
                swatches(list, cols, brushColour, c -> {
                    brushColour = c;
                    refreshPanel();
                });
                button(list, "Any colour", () -> {
                    ColorPicker picker = new ColorPicker(this, brushColour, false);
                    picker.setListener(c -> brushColour = c);
                    LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
                    pp.leftMargin = pp.rightMargin = Ui.dp(16);
                    list.addView(picker, pp);
                });
            }
            if (signature) {
                heading(list, "Or type it");
                EditText name = new EditText(this);
                name.setHint("Your name");
                name.setHintTextColor(0x66FFFFFF);
                name.setTextColor(Ui.WHITE);
                name.setSingleLine(true);
                name.setTypeface(Typeface.create("cursive", Typeface.NORMAL));
                name.setTextSize(20);
                name.setBackground(new Ui.Glass(Ui.dp(12), Ui.GLASS));
                name.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
                name.setContentDescription("Type your signature");
                LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
                np.leftMargin = np.rightMargin = Ui.dp(16);
                list.addView(name, np);
                button(list, "Add typed signature", () -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) {
                        show("Type your name first.");
                        return;
                    }
                    hideKeyboard(name);
                    addText(n, design.widget ? 0.09f : 0.05f, 6);
                    WidgetDesign.Element e = chosen();
                    e.italic = true;
                    e.color = brushColour;
                    commit();
                    closePanel();
                });
            }
            button(list, "Done", this::closePanel);
        });
    }

    /** A stroke just drawn, in units of the design's width: into the drawing, or a new one. */
    void addStroke(float[] pts) {
        if (pts.length < 2) return;
        float aspect = design.aspect();
        if (erasing) {
            erase(pts);
            return;
        }
        WidgetDesign.Element e = drawOn >= 0 && drawOn < design.elements.size() ? design.elements.get(drawOn) : null;
        List<float[]> strokes = new ArrayList<>();
        List<WidgetDesign.Ink> looks = new ArrayList<>();
        if (e != null && e.type == WidgetDesign.DRAWING && e.angle == 0 && !e.locked) {
            WidgetDesign.inkOut(e, aspect, strokes, looks);
        } else {
            e = new WidgetDesign.Element(WidgetDesign.DRAWING);
            design.elements.add(e);
            drawOn = design.elements.size() - 1;
        }
        WidgetDesign.Ink look = new WidgetDesign.Ink();
        look.color = brushColour;
        look.brush = brush;
        look.width = brushSize;
        strokes.add(pts);
        looks.add(look);
        WidgetDesign.fitInk(e, strokes, looks, aspect);
        board.selected = -1;
        commit();
    }

    /** Takes away whole strokes the eraser touched, in any drawing on the page. */
    void erase(float[] path) {
        float aspect = design.aspect(), r = Math.max(brushSize, 0.012f);
        boolean changed = false;
        for (int i = design.elements.size() - 1; i >= 0; i--) {
            WidgetDesign.Element e = design.elements.get(i);
            if (e.type != WidgetDesign.DRAWING || e.locked || e.hidden || e.angle != 0) continue;
            List<float[]> strokes = new ArrayList<>();
            List<WidgetDesign.Ink> looks = new ArrayList<>();
            WidgetDesign.inkOut(e, aspect, strokes, looks);
            boolean gone = false;
            for (int s = strokes.size() - 1; s >= 0; s--) {
                if (touches(strokes.get(s), path, r + looks.get(s).width / 2)) {
                    strokes.remove(s);
                    looks.remove(s);
                    gone = true;
                }
            }
            if (!gone) continue;
            changed = true;
            if (strokes.isEmpty()) {
                design.elements.remove(i);
                if (drawOn == i) drawOn = -1;
                else if (drawOn > i) drawOn--;
            } else {
                WidgetDesign.fitInk(e, strokes, looks, aspect);
            }
        }
        if (changed) {
            board.selected = -1;
            commit();
        }
    }

    private static boolean touches(float[] a, float[] b, float r) {
        for (int i = 0; i + 1 < a.length; i += 2) {
            for (int k = 0; k + 1 < b.length; k += 2) {
                float dx = a[i] - b[k], dy = a[i + 1] - b[k + 1];
                if (dx * dx + dy * dy <= r * r) return true;
            }
        }
        return false;
    }

    /** Edit a table: its cells, rows and columns, a header row, and its colours. */
    Page tablePanel(WidgetDesign.Element e) {
        return new Page("Table", list -> {
            String[][] cells = WidgetDesign.cells(e.text);
            int rows = cells.length, cols = cells[0].length;
            note(list, rows + " rows, " + cols + " columns. Type in the cells; changes show on the page as you type.");
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            grid.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
            int cw = cols <= 3 ? Ui.dp(100) : Ui.dp(84);
            for (int r = 0; r < rows; r++) {
                LinearLayout line = new LinearLayout(this);
                for (int k = 0; k < cols; k++) {
                    final int rr = r, kk = k;
                    EditText t = new EditText(this);
                    t.setText(cells[r][k]);
                    t.setSingleLine(true);
                    t.setTextSize(13);
                    t.setTextColor(Ui.WHITE);
                    if (r == 0 && e.bold) t.setTypeface(Typeface.DEFAULT_BOLD);
                    t.setBackground(new Ui.Glass(Ui.dp(6), r == 0 && e.bold ? 0x40E3A857 : Ui.GLASS));
                    t.setPadding(Ui.dp(8), Ui.dp(6), Ui.dp(8), Ui.dp(6));
                    t.setContentDescription("Cell " + (r + 1) + ", " + (k + 1));
                    t.addTextChangedListener(new android.text.TextWatcher() {
                        public void beforeTextChanged(CharSequence s2, int a, int b, int c) {}
                        public void onTextChanged(CharSequence s2, int a, int b, int c) {}
                        public void afterTextChanged(android.text.Editable s2) {
                            String[][] now = WidgetDesign.cells(e.text);
                            if (rr < now.length && kk < now[rr].length) {
                                now[rr][kk] = s2.toString();
                                e.text = WidgetDesign.joinCells(now);
                                board.invalidate();
                                handler.removeCallbacks(commitSoon);
                                handler.postDelayed(commitSoon, 500);
                            }
                        }
                    });
                    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cw, -2);
                    cp.rightMargin = Ui.dp(4);
                    cp.bottomMargin = Ui.dp(4);
                    line.addView(t, cp);
                }
                grid.addView(line);
            }
            hs.addView(grid);
            list.addView(hs, new LinearLayout.LayoutParams(-1, -2));
            pairs(list, new String[] {"＋ Row", "＋ Column", "− Row", "− Column"}, new Runnable[] {
                    () -> tableResize(e, 1, 0), () -> tableResize(e, 0, 1), () -> tableResize(e, -1, 0), () -> tableResize(e, 0, -1)});
            pick(list, "Header row", e.bold, () -> {
                e.bold = !e.bold;
                commit();
            });
            button(list, "Header colour", () -> pushPanel(colourPanel("Header colour", e.fill, true, c -> e.fill = c)));
            button(list, "Line colour", () -> pushPanel(colourPanel("Line colour", e.stroke, false, c -> e.stroke = c)));
            heading(list, "Line weight");
            slider(list, (float) Math.sqrt(e.strokeW / 0.03f), "Line weight", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.strokeW = Math.max(0.0005f, f * f * 0.03f);
                    board.invalidate();
                }
                public void onSeek(float f) {
                    onScrub(f);
                    commit();
                }
            });
        });
    }

    /** Adds or takes away a row (at the bottom) or a column (at the right); a table keeps one of each. */
    void tableResize(WidgetDesign.Element e, int addRows, int addCols) {
        String[][] cells = WidgetDesign.cells(e.text);
        int rows = Math.max(1, Math.min(30, cells.length + addRows)), cols = Math.max(1, Math.min(12, cells[0].length + addCols));
        String[][] out = new String[rows][cols];
        for (int r = 0; r < rows; r++) for (int k = 0; k < cols; k++) out[r][k] = r < cells.length && k < cells[r].length ? cells[r][k] : "";
        float rowH = e.h / cells.length;
        e.text = WidgetDesign.joinCells(out);
        if (addRows != 0) e.h = Math.max(0.04f, rowH * rows);
        commit();
        refreshPanel();
    }

    /** Edit a chart: what kind, its numbers, labels, and its main colour. */
    Page chartPanel(WidgetDesign.Element e) {
        return new Page("Chart", list -> {
            String[] names = new String[WidgetDesign.CHARTS.length];
            Runnable[] picks = new Runnable[names.length];
            for (int i = 0; i < names.length; i++) {
                final int k = i;
                names[i] = (e.format == i ? "✓ " : "") + WidgetDesign.CHARTS[i];
                picks[i] = () -> {
                    e.format = k;
                    commit();
                    refreshPanel();
                };
            }
            pairs(list, names, picks);
            heading(list, "Numbers");
            note(list, "One a line: a name, a comma, then the number. Like \"Rent, 650\".");
            EditText t = new EditText(this);
            t.setText(e.text);
            t.setTextColor(Ui.WHITE);
            t.setTextSize(15);
            t.setMinLines(4);
            t.setGravity(Gravity.TOP | Gravity.START);
            t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
            t.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            t.setContentDescription("Chart numbers");
            t.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s2, int a, int b, int c) {}
                public void onTextChanged(CharSequence s2, int a, int b, int c) {}
                public void afterTextChanged(android.text.Editable s2) {
                    e.text = s2.toString();
                    board.invalidate();
                    handler.removeCallbacks(commitSoon);
                    handler.postDelayed(commitSoon, 500);
                }
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
            tp.leftMargin = tp.rightMargin = Ui.dp(16);
            list.addView(t, tp);
            pick(list, "Show names and numbers", e.labels, () -> {
                e.labels = !e.labels;
                commit();
            });
            button(list, e.format == 2 ? "Line colour" : "First colour", () -> pushPanel(colourPanel("Chart colour", e.fill, false, c -> e.fill = c)));
            note(list, "The other bars and slices take colours that go with it.");
        });
    }

    // ---------------------------------------------------------------- effects and animation

    /** The part as it would look with each effect, to choose from. */
    private final class EffectTile extends View {
        private final WidgetDesign.Element e;
        private final int effect;
        private final boolean on;

        EffectTile(Context c, WidgetDesign.Element of, int effect, boolean on) {
            super(c);
            this.e = of.copyForPreview();
            this.effect = effect;
            this.on = on;
            setBackground(new Ui.Glass(Ui.dp(14), on ? 0x66E3A857 : Ui.GLASS));
        }

        @Override
        protected void onDraw(Canvas c) {
            float side = Math.min(getWidth(), getHeight());
            if (side <= 0) return;
            // Fit the part into the tile: work out its box at a known width, then scale.
            float W = 400, H = W * design.aspect();
            WidgetDesign.Element k = e;
            k.effect = effect;
            k.angle = 0;
            k.anim = 0;
            if (effect != origEffect) k.effectColor = WidgetDesign.defaultEffectColour(k, effect);
            RectF b = WidgetDesign.box(getContext(), k, W, H);
            float s = side * 0.6f / Math.max(1, Math.max(b.width(), b.height()));
            float w = W * s;
            k.x = getWidth() / 2f / w;
            k.y = 0.5f;
            int was = c.save();
            if (WidgetDesign.luminance(WidgetDesign.mainColour(k)) > 0.85f) {
                Paint d = new Paint(Paint.ANTI_ALIAS_FLAG);
                d.setColor(0x33000000);
                c.drawRoundRect(0, 0, getWidth(), getHeight(), Ui.dp(14), Ui.dp(14), d);
            }
            WidgetDesign.drawElement(getContext(), c, k, w, getHeight());
            c.restoreToCount(was);
        }

        private int origEffect = -1;
    }

    private Page effectsPanel(WidgetDesign.Element e) {
        return new Page("Effects", list -> {
            WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
            row.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(16), Ui.dp(4));
            for (int i = 0; i < WidgetDesign.EFFECTS.length; i++) {
                final int k = i;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                EffectTile t = new EffectTile(this, e, k, e.effect == k);
                t.origEffect = e.effect;
                cell.addView(t, new LinearLayout.LayoutParams(Ui.dp(92), Ui.dp(92)));
                TextView n = text(12, Ui.WHITE, e.effect == k);
                n.setText(WidgetDesign.EFFECTS[i]);
                cell.addView(n);
                cell.setContentDescription("Effect: " + WidgetDesign.EFFECTS[i]);
                Ui.pressable(cell, 0.94f, () -> {
                    if (e.effect != k) e.effectColor = WidgetDesign.defaultEffectColour(e, k);
                    e.effect = k;
                    if (k != 0) e.shadow = false;
                    commit();
                    refreshPanel();
                });
                row.addView(cell);
            }
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            if (e.effect != 0) {
                heading(list, "Strength");
                slider(list, e.effectSize, "Effect strength", new LineSeekBar.Listener() {
                    public void onScrub(float f) {
                        e.effectSize = f;
                        board.invalidate();
                    }
                    public void onSeek(float f) {
                        onScrub(f);
                        commit();
                    }
                });
                if (e.effect != WidgetDesign.FX_ECHO && e.effect != WidgetDesign.FX_GLITCH) {
                    button(list, "Effect colour", () -> pushPanel(colourPanel("Effect colour", e.effectColor, false, c -> {
                        int a = e.effect == WidgetDesign.FX_DROP || e.effect == WidgetDesign.FX_LIFT ? 0x80 : e.effect == WidgetDesign.FX_GLOW ? 0xB3 : 0xFF;
                        e.effectColor = (c & 0xFFFFFF) | (a << 24);
                    })));
                }
            }
            heading(list, "Simple");
            pick(list, "Soft shadow", e.shadow && e.effect == 0, () -> {
                e.shadow = !e.shadow;
                if (e.shadow) e.effect = 0;
                commit();
                refreshPanel();
            });
            if (design.widget && e.ticks()) note(list, "The home screen draws clocks and dates itself, so effects show here but not on the widget.");
        });
    }

    int animTab;

    Page animatePanelForTest() { return animatePanel(); }

    boolean onKeyForTest(KeyEvent e) { return onKey(e); }

    private Page animatePanel() {
        return new Page("Animate", list -> {
            WidgetDesign.Element e = chosen();
            if (e == null) animTab = 0;
            tabs(list, e == null ? new String[] {"Page"} : new String[] {"Page", "Element"}, animTab, k -> {
                animTab = k;
                refreshPanel();
            });
            TextView play = button(list, "▶  Play", () -> board.play());
            play.setContentDescription("Play");
            play.setTextColor(0xFF22170F);
            play.setBackground(new Ui.Glass(Ui.dp(14), Ui.OCHRE));
            if (animTab == 0) {
                WidgetDesign.Page pg = design.pages.get(design.current);
                heading(list, "How page " + (design.current + 1) + " comes in");
                String[] names = new String[WidgetDesign.TRANSITIONS.length];
                Runnable[] picks = new Runnable[names.length];
                for (int i = 0; i < names.length; i++) {
                    final int k = i;
                    names[i] = (pg.transition == i ? "✓ " : "") + WidgetDesign.TRANSITIONS[i];
                    picks[i] = () -> {
                        pg.transition = k;
                        commit();
                        refreshPanel();
                        board.play();
                    };
                }
                pairs(list, names, picks);
                if (design.pages.size() > 1) button(list, "Use on every page", () -> {
                    for (WidgetDesign.Page other : design.pages) other.transition = pg.transition;
                    commit();
                    show("Every page comes in the same way");
                });
                note(list, "Shows when presenting. Choose a part on the page to give it its own animation.");
            } else {
                heading(list, "Way in");
                String[] names = new String[WidgetDesign.AN_PATH];
                Runnable[] picks = new Runnable[names.length];
                for (int i = 0; i < names.length; i++) {
                    final int k = i;
                    names[i] = (e.anim == i ? "✓ " : "") + WidgetDesign.ANIMS[i];
                    picks[i] = () -> {
                        e.anim = k;
                        commit();
                        refreshPanel();
                        board.play();
                    };
                }
                pairs(list, names, picks);
                heading(list, "Your own path");
                if (board.recordPath) {
                    note(list, "Now drag the part along the path you want. It ends where you let go.");
                    button(list, "Stop", () -> {
                        board.recordPath = false;
                        refreshPanel();
                    });
                } else {
                    button(list, e.motion != null ? "Draw the path again" : "Drag it along a path", () -> {
                        board.recordPath = true;
                        refreshPanel();
                        show("Drag the part along the path you want");
                    });
                    if (e.motion != null) {
                        pick(list, "Follow the path", e.anim == WidgetDesign.AN_PATH, () -> {
                            e.anim = e.anim == WidgetDesign.AN_PATH ? 0 : WidgetDesign.AN_PATH;
                            commit();
                        });
                        button(list, "Remove the path", () -> {
                            e.motion = null;
                            if (e.anim == WidgetDesign.AN_PATH) e.anim = 0;
                            commit();
                            refreshPanel();
                        });
                    }
                }
                heading(list, "Add a loop after it");
                String[] lnames = new String[WidgetDesign.LOOPS.length];
                Runnable[] lpicks = new Runnable[lnames.length];
                for (int i = 0; i < lnames.length; i++) {
                    final int k = i;
                    lnames[i] = (e.loop == i ? "✓ " : "") + WidgetDesign.LOOPS[i];
                    lpicks[i] = () -> {
                        e.loop = k;
                        commit();
                        refreshPanel();
                        board.play();
                    };
                }
                pairs(list, lnames, lpicks);
                pick(list, "Appear on tap", e.onClick, () -> {
                    e.onClick = !e.onClick;
                    commit();
                });
                note(list, "When presenting, a part set to appear on tap waits until you tap or press the right arrow.");
            }
        });
    }

    // ---------------------------------------------------------------- saving and sharing

    Export.Format exportFormat = Export.Format.PNG;
    /** 0 every page, 1 this page. */
    int exportPages;
    float exportScale = 1;
    boolean exportClear;
    private static final int SAVE_FILE = 3, SAVE_FOLDER = 4;

    Page exportPage() {
        return new Page("Download or share", list -> {
            Export.Format[] kinds = {Export.Format.PNG, Export.Format.JPG, Export.Format.PDF, Export.Format.PRINT_PDF};
            row(list, "File type", exportFormat.label, () -> push(new Page("File type", l2 -> {
                for (Export.Format f : kinds) choice(l2, f.label + "  ·  " + (f == Export.Format.PNG ? "Sharpest picture, can be see-through"
                        : f == Export.Format.JPG ? "Picture, small file" : f.note), exportFormat == f, () -> {
                    exportFormat = f;
                    refreshSheet();
                });
            })));
            if (design.pages.size() > 1) row(list, "Pages", exportPages == 0 ? "All " + design.pages.size() + " pages" : "Page " + (design.current + 1),
                    () -> push(new Page("Pages", l2 -> {
                        choice(l2, "All " + design.pages.size() + " pages", exportPages == 0, () -> {
                            exportPages = 0;
                            refreshSheet();
                        });
                        choice(l2, "This page (" + (design.current + 1) + ")", exportPages == 1, () -> {
                            exportPages = 1;
                            refreshSheet();
                        });
                    })));
            if (exportFormat.picture()) {
                int[] px = CraftExport.pixelSize(design, exportScale);
                row(list, "Size", "×" + fmt(exportScale) + "  ·  " + px[0] + " × " + px[1] + " px", () -> push(new Page("Size", l2 -> {
                    float[] scales = {0.5f, 1, 2, 3};
                    for (float sc : scales) {
                        int[] q = CraftExport.pixelSize(design, sc);
                        choice(l2, "×" + fmt(sc) + "  ·  " + q[0] + " × " + q[1] + " px", exportScale == sc, () -> {
                            exportScale = sc;
                            refreshSheet();
                        });
                    }
                })));
            }
            if (exportFormat == Export.Format.PNG) toggle(list, "See-through background", exportClear, on -> exportClear = on);
            action(list, "Download", this::download);
            action(list, "Share", this::shareExport);
            boolean moves = false;
            for (WidgetDesign.Page p : design.pages) {
                if (p.transition != 0) moves = true;
                for (WidgetDesign.Element e : p.elements) moves |= e.anim != 0 || e.loop != 0;
            }
            if (moves) {
                TextView n = label("Files are still pictures: animations play when you present.", 0x99FFFFFF);
                n.setSingleLine(false);
                LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
                np.leftMargin = np.rightMargin = Ui.dp(24);
                list.addView(n, np);
            }
        });
    }

    List<Integer> exportList() {
        ArrayList<Integer> out = new ArrayList<>();
        if (exportPages == 1 || design.pages.size() == 1) out.add(design.current);
        else for (int i = 0; i < design.pages.size(); i++) out.add(i);
        return out;
    }

    private String fileName() {
        String n = design.name.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        return n.isEmpty() ? "Design" : n;
    }

    void download() {
        closeSheet();
        Intent i;
        if (exportFormat.picture() && exportList().size() > 1) {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            startForResult(i, SAVE_FOLDER);
        } else {
            i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(exportFormat.mime)
                    .putExtra(Intent.EXTRA_TITLE, fileName() + (exportFormat == Export.Format.PRINT_PDF ? " (print)" : "") + "." + exportFormat.extension);
            startForResult(i, SAVE_FILE);
        }
    }

    private void startForResult(Intent i, int code) {
        try {
            startActivityForResult(i, code);
        } catch (android.content.ActivityNotFoundException e) {
            show("No app here can save files.");
        }
    }

    /** Writes into Voyager's own folder, then hands the files to the share sheet. */
    void shareExport() {
        closeSheet();
        WidgetDesign snapshot = design.copy();
        snapshot.showPage(design.current);
        Export.Format f = exportFormat;
        List<Integer> pages = exportList();
        float scale = exportScale;
        boolean clear = exportClear;
        show("Getting it ready…");
        worker.execute(() -> {
            ArrayList<Uri> uris = new ArrayList<>();
            String error = null;
            try {
                for (File out : CraftExport.toFolder(this, snapshot, f, pages, scale, clear, new File(getFilesDir(), "exports"), fileName())) uris.add(FileShare.uriFor(out));
            } catch (Exception | OutOfMemoryError x) {
                Ui.warn("Could not export", x);
                error = x.getMessage() == null ? x.getClass().getSimpleName() : x.getMessage();
            }
            String failed = error;
            handler.post(() -> {
                if (failed != null) {
                    show("Could not make the file: " + failed);
                    return;
                }
                lastShared = uris;
                Intent send = uris.size() == 1
                        ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0))
                        : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                send.setType(f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send, "Share"));
                } catch (android.content.ActivityNotFoundException x) {
                    show("No app here can share it.");
                }
            });
        });
    }

    /** What was last handed to the share sheet, for the tests. */
    List<Uri> lastShared;

    void writeTo(Uri out, boolean folder) {
        WidgetDesign snapshot = design.copy();
        snapshot.showPage(design.current);
        Export.Format f = exportFormat;
        List<Integer> pages = exportList();
        float scale = exportScale;
        boolean clear = exportClear;
        show("Saving…");
        worker.execute(() -> {
            String error = null;
            try {
                if (folder) CraftExport.toTree(this, snapshot, f, pages, scale, clear, out, fileName());
                else try (java.io.OutputStream o = getContentResolver().openOutputStream(out, "wt")) {
                    if (o == null) throw new java.io.IOException("could not open the file");
                    CraftExport.write(this, snapshot, f, pages, scale, clear, o);
                }
            } catch (Exception | OutOfMemoryError x) {
                Ui.warn("Could not save " + out, x);
                error = x.getMessage() == null ? x.getClass().getSimpleName() : x.getMessage();
            }
            String failed = error;
            handler.post(() -> {
                if (failed != null) show("Could not save: " + failed);
                else {
                    show(pages.size() > 1 && f.picture() ? "Saved " + pages.size() + " pictures" : "Saved");
                    if (!folder && (f == Export.Format.PDF || f == Export.Format.PRINT_PDF)) Recents.add(this, Recents.PDF, fileName() + ".pdf", out);
                    else if (!folder) Recents.add(this, Recents.PHOTOS, fileName() + "." + f.extension, out);
                }
            });
        });
    }

    // ---------------------------------------------------------------- templates

    private Page templatesPanel() {
        return new Page("Templates", list -> {
            boolean widgets = design.widget;
            note(list, widgets ? "Ready-made widgets. Use one, then change anything on it."
                    : "Ready-made pages. Add one as a new page, or put it on this one; it fits this design's size.");
            String[] names = widgets ? WidgetDesign.TEMPLATES : WidgetDesign.PAGE_TEMPLATES;
            WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
            row.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(16), Ui.dp(4));
            int tile = Ui.dp(wide ? 150 : 132);
            for (int i = widgets ? 1 : 0; i < names.length; i++) {
                final int k = i;
                WidgetDesign t = widgets ? WidgetDesign.template(this, i) : WidgetDesign.pageTemplate(this, i);
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(Gravity.CENTER_HORIZONTAL);
                card.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
                card.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
                android.widget.ImageView pic = new android.widget.ImageView(this);
                int inner = tile - Ui.dp(12);
                float a = t.aspect();
                int pw = a >= 1 ? Math.round(inner / a) : inner;
                pic.setImageBitmap(t.thumbnail(this, Math.max(1, pw)));
                pic.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                card.addView(pic, new LinearLayout.LayoutParams(inner, inner));
                TextView n = text(12, Ui.WHITE, false);
                n.setText(names[i]);
                card.addView(n);
                card.setContentDescription("Template: " + names[i]);
                card.setLayoutParams(new LinearLayout.LayoutParams(tile, -2));
                Ui.pressable(card, 0.95f, () -> pushPanel(templateUse(widgets, k)));
                row.addView(card);
            }
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        });
    }

    private Page templateUse(boolean widgets, int which) {
        String name = (widgets ? WidgetDesign.TEMPLATES : WidgetDesign.PAGE_TEMPLATES)[which];
        return new Page(name, list -> {
            if (!widgets) button(list, "Add as a new page", () -> useTemplate(false, which, true));
            button(list, widgets ? "Use it on this widget" : "Put it on this page", () -> useTemplate(widgets, which, false));
            note(list, widgets ? "What is on the widget now is swapped for the template. Undo brings it back."
                    : "Putting it on this page swaps what is on it. Undo brings it back.");
        });
    }

    /** A template's page: as a new page after this one, or in place of this one's. */
    void useTemplate(boolean widgets, int which, boolean asNew) {
        WidgetDesign t = widgets ? WidgetDesign.template(this, which) : WidgetDesign.pageTemplate(this, which);
        WidgetDesign.Page pg;
        try {
            pg = WidgetDesign.Page.fromJson(t.pages.get(0).toJson());
        } catch (Exception ex) {
            return;
        }
        if (asNew) {
            design.pages.add(design.current + 1, pg);
            design.showPage(design.current + 1);
        } else {
            pg.notes = design.pages.get(design.current).notes;
            design.pages.set(design.current, pg);
            design.showPage(design.current);
        }
        if (widgets) design.sizeKind = t.sizeKind;
        if (design.name.equals("Untitled design") || design.name.equals("My widget")) design.name = t.name;
        board.selected = -1;
        board.bgReset();
        commit();
        closePanel();
        show(asNew ? "Added as page " + (design.current + 1) : "Template in place");
    }

    private Page livePanel() {
        return new Page("Live", list -> {
            note(list, design.widget ? "These keep themselves up to date on the home screen." : "These show what is true when you look at them.");
            heading(list, "Time");
            choose(list, new String[] {"Clock", "Analog clock", "Date", "Greeting"}, -1, i ->
                    add(new int[] {WidgetDesign.CLOCK, WidgetDesign.ANALOG, WidgetDesign.DATE, WidgetDesign.GREETING}[i]));
            heading(list, "Calendar");
            choose(list, new String[] {"Month", "Week", "Agenda", "Next event", "Date badge", "Countdown"}, -1, i ->
                    add(new int[] {WidgetDesign.MONTH, WidgetDesign.WEEK, WidgetDesign.AGENDA, WidgetDesign.EVENT, WidgetDesign.BADGE, WidgetDesign.COUNTDOWN}[i]));
            heading(list, "Lists and buttons");
            choose(list, new String[] {"Checklist", "Latest note", "Starred files", "Quick button"}, -1, i ->
                    add(new int[] {WidgetDesign.CHECKLIST, WidgetDesign.NOTE, WidgetDesign.STARRED, WidgetDesign.BUTTON}[i]));
            heading(list, "From the phone");
            choose(list, new String[] {"Earbuds battery", "Music controls"}, -1, i -> add(i == 0 ? WidgetDesign.BUDS : WidgetDesign.MUSIC));
            heading(list, "To play with");
            choose(list, new String[] {"Fidget spinner", "Dice", "Coin", "Counter", "Bubble wrap"}, -1, i ->
                    add(new int[] {WidgetDesign.SPINNER, WidgetDesign.DICE, WidgetDesign.COIN, WidgetDesign.COUNTER, WidgetDesign.BUBBLES}[i]));
            if (design.widget) note(list, "On the home screen: tap the spinner to spin it, the die to roll, the coin to flip; tap the counter's plus or minus, and pop the bubbles one by one. Checklists tick there too.");
        });
    }

    private static String liveEditName(WidgetDesign.Element e) {
        switch (e.type) {
            case WidgetDesign.CHECKLIST: return "Edit list";
            case WidgetDesign.COUNTDOWN: return "Edit countdown";
            case WidgetDesign.BUTTON: return "Edit button";
            case WidgetDesign.COUNTER: return "Edit counter";
            case WidgetDesign.SPINNER:
            case WidgetDesign.DICE:
            case WidgetDesign.COIN:
            case WidgetDesign.BUBBLES:
            case WidgetDesign.BUDS:
            case WidgetDesign.MUSIC: return "Looks";
            case WidgetDesign.ANALOG: return "Clock face";
            default: return "Settings";
        }
    }

    /** What a live part shows and how: week starts, which days, the date counted to, the items, where a button goes. */
    Page livePartPanel(WidgetDesign.Element e) {
        return new Page(WidgetDesign.KINDS[e.type], list -> {
            switch (e.type) {
                case WidgetDesign.MONTH:
                case WidgetDesign.WEEK: {
                    boolean month = e.type == WidgetDesign.MONTH;
                    if (month) {
                        heading(list, "Which month");
                        choose(list, WidgetDesign.MONTH_SHOWN, e.shift, k -> set(() -> e.shift = k));
                        heading(list, "Title");
                        String[] titles = new String[WidgetDesign.MONTH_TITLES.length];
                        for (int i = 0; i < titles.length; i++) titles[i] = WidgetDesign.monthTitle(java.time.LocalDate.now(), i);
                        choose(list, titles, (e.opts & WidgetDesign.MO_NO_TITLE) != 0 ? -1 : e.title, k -> set(() -> {
                            e.title = k;
                            e.opts &= ~WidgetDesign.MO_NO_TITLE;
                        }));
                    }
                    heading(list, "Week starts on");
                    choose(list, WidgetDesign.WEEK_STARTS, e.format, k -> set(() -> e.format = k));
                    heading(list, "Today looks like");
                    choose(list, WidgetDesign.TODAY_LOOKS, e.look, k -> set(() -> e.look = k));
                    heading(list, "Show");
                    if (month) {
                        flag(list, e, "Month name", WidgetDesign.MO_NO_TITLE, true);
                        flag(list, e, "Days of the week", WidgetDesign.MO_NO_DAYS, true);
                        flag(list, e, "Week numbers", WidgetDesign.MO_WEEK_NUMBERS, false);
                        flag(list, e, "Days from the months either side", WidgetDesign.MO_OTHER_DAYS, false);
                        flag(list, e, "Lines between the days", WidgetDesign.MO_GRID, false);
                        flag(list, e, "Dim the days gone by", WidgetDesign.MO_DIM_PAST, false);
                        flag(list, e, "Weekends in their own colour", WidgetDesign.MO_WEEKENDS, false);
                        flag(list, e, "Dots for days with something on", WidgetDesign.MO_NO_DOTS, true);
                    } else {
                        flag(list, e, "Days of the week", WidgetDesign.WK_NO_DAYS, true);
                        flag(list, e, "Just a letter for each day", WidgetDesign.WK_LETTERS, false);
                        flag(list, e, "Dim the days gone by", WidgetDesign.WK_DIM_PAST, false);
                        flag(list, e, "Weekends in their own colour", WidgetDesign.WK_WEEKENDS, false);
                        flag(list, e, "Dots for days with something on", WidgetDesign.WK_NO_DOTS, true);
                    }
                    if ((e.opts & (month ? WidgetDesign.MO_WEEKENDS : WidgetDesign.WK_WEEKENDS)) != 0) {
                        button(list, "Weekend colour", () -> pushPanel(colourPanel("Weekend colour", e.stroke, false, c -> e.stroke = c)));
                    }
                    note(list, "Dots come from your Calendar.");
                    break;
                }
                case WidgetDesign.AGENDA: {
                    heading(list, "Days ahead");
                    String[] days = new String[WidgetDesign.AGENDA_DAYS.length];
                    int on = -1;
                    for (int i = 0; i < days.length; i++) {
                        int n = WidgetDesign.AGENDA_DAYS[i];
                        days[i] = n == 1 ? "Today only" : n + " days";
                        if (n == WidgetDesign.agendaDays(e)) on = i;
                    }
                    choose(list, days, on, k -> set(() -> {
                        e.days = WidgetDesign.AGENDA_DAYS[k];
                        e.format = 0;
                    }));
                    heading(list, "Show");
                    flag(list, e, "A heading for each day", WidgetDesign.AG_NO_HEADINGS, true);
                    flag(list, e, "Times", WidgetDesign.AG_NO_TIMES, true);
                    flag(list, e, "Calendar colour bars", WidgetDesign.AG_NO_BARS, true);
                    flag(list, e, "Places", WidgetDesign.AG_PLACES, false);
                    flag(list, e, "All-day events", WidgetDesign.AG_NO_ALL_DAY, true);
                    note(list, "From your Calendar. Done tasks are left out.");
                    break;
                }
                case WidgetDesign.COUNTDOWN: {
                    heading(list, "Counting to");
                    java.time.LocalDate to = WidgetDesign.countdownDate(e);
                    TextView date = button(list, to.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.getDefault())), () ->
                            new android.app.DatePickerDialog(this, (dp, y, m, dd) -> {
                                e.ref = java.time.LocalDate.of(y, m + 1, dd).toString();
                                commit();
                                refreshPanel();
                            }, to.getYear(), to.getMonthValue() - 1, to.getDayOfMonth()).show());
                    date.setContentDescription("Countdown date");
                    heading(list, "What for");
                    EditText what = field(list, e.text, "the holiday", "Countdown name");
                    what.addTextChangedListener(after(t -> {
                        e.text = t;
                        handler.removeCallbacks(commitSoon);
                        handler.postDelayed(commitSoon, 500);
                    }));
                    heading(list, "Show");
                    flag(list, e, "Weeks and days", WidgetDesign.CD_WEEKS, false);
                    flag(list, e, "A ring that fills as the day comes", WidgetDesign.CD_RING, false);
                    flag(list, e, "What it is for", WidgetDesign.CD_NO_LABEL, true);
                    String[] w = WidgetDesign.countdownWords(e);
                    note(list, "Shows: " + w[0] + " " + w[1]);
                    break;
                }
                case WidgetDesign.CHECKLIST: {
                    heading(list, "Items, one a line");
                    EditText items = field(list, e.text, "Something to do", "Checklist items");
                    items.setSingleLine(false);
                    items.setMinLines(4);
                    items.addTextChangedListener(after(t -> {
                        e.text = t;
                        handler.removeCallbacks(commitSoon);
                        handler.postDelayed(commitSoon, 500);
                    }));
                    note(list, "Start a line with [x] to tick it off, or tap an item below.");
                    String[] lines = e.text.split("\n");
                    for (int i = 0; i < lines.length; i++) {
                        final int k = i;
                        String raw = lines[i];
                        if (raw.trim().isEmpty()) continue;
                        boolean done = raw.startsWith("[x] ") || raw.startsWith("[X] ");
                        String item = done || raw.startsWith("[ ] ") ? raw.substring(4) : raw;
                        pick(list, item, done, () -> {
                            String[] now = e.text.split("\n");
                            if (k >= now.length) return;
                            String r = now[k];
                            boolean was = r.startsWith("[x] ") || r.startsWith("[X] ");
                            String body = was || r.startsWith("[ ] ") ? r.substring(4) : r;
                            now[k] = (was ? "[ ] " : "[x] ") + body;
                            e.text = String.join("\n", now);
                            commit();
                            refreshPanel();
                        });
                    }
                    break;
                }
                case WidgetDesign.BUTTON: {
                    heading(list, "Words");
                    EditText words = field(list, e.text, WidgetDesign.ACTIONS[Math.max(0, e.action)], "Button words");
                    words.addTextChangedListener(after(t -> {
                        e.text = t;
                        handler.removeCallbacks(commitSoon);
                        handler.postDelayed(commitSoon, 500);
                    }));
                    heading(list, "Looks");
                    choose(list, WidgetDesign.BUTTON_LOOKS, e.format, k -> {
                        e.format = k;
                        commit();
                        refreshPanel();
                    });
                    heading(list, "Opens");
                    String[] where = java.util.Arrays.copyOfRange(WidgetDesign.ACTIONS, 1, WidgetDesign.ACTIONS.length);
                    choose(list, where, e.action - 1, k -> {
                        e.action = k + 1;
                        commit();
                        refreshPanel();
                    });
                    break;
                }
                case WidgetDesign.ANALOG:
                    heading(list, "Faces");
                    faces(list, e, 0, ClockFaces.CAT);
                    heading(list, "Animals");
                    faces(list, e, ClockFaces.CAT, ClockFaces.NAMES.length);
                    note(list, "Picking a face gives it its own colours; change them below or with the colour dot.");
                    button(list, "Centre colour", () -> pushPanel(colourPanel("Centre colour", e.stroke, false, c -> e.stroke = c)));
                    note(list, design.widget ? "On the home screen the widget is drawn again each minute while the screen is on, so the hands move." : "It shows the time when you look.");
                    break;
                case WidgetDesign.BADGE:
                    heading(list, "Looks");
                    choose(list, WidgetDesign.BADGE_LOOKS, e.look, k -> set(() -> e.look = Math.min(2, k)));
                    flag(list, e, "Day of the week", WidgetDesign.BD_NO_WEEKDAY, true);
                    button(list, "Paper colour", () -> pushPanel(colourPanel("Paper colour", e.stroke, false, c -> e.stroke = c)));
                    break;
                case WidgetDesign.STARRED:
                    note(list, "Star a file in Files to add it here; the newest stars come first.");
                    break;
                case WidgetDesign.SPINNER:
                    heading(list, "Shape");
                    choose(list, Toys.SPINNERS, e.format, k -> set(() -> e.format = k));
                    button(list, "Spin it", () -> playHere(e, 0));
                    button(list, "Weights colour", () -> pushPanel(colourPanel("Weights colour", e.color, false, c -> e.color = c)));
                    button(list, "Middle colour", () -> pushPanel(colourPanel("Middle colour", e.stroke, false, c -> e.stroke = c)));
                    break;
                case WidgetDesign.DICE:
                    button(list, "Roll it", () -> playHere(e, 0));
                    button(list, "Spots colour", () -> pushPanel(colourPanel("Spots colour", e.color, false, c -> e.color = c)));
                    button(list, "The one spot's colour", () -> pushPanel(colourPanel("The one spot's colour", e.stroke, false, c -> e.stroke = c)));
                    break;
                case WidgetDesign.COIN:
                    button(list, "Flip it", () -> playHere(e, 0));
                    note(list, e.state == 0 ? "It shows heads (the star)." : "It shows tails (the number).");
                    break;
                case WidgetDesign.COUNTER: {
                    heading(list, "What you count");
                    EditText what = field(list, e.text, "Glasses of water", "What you count");
                    what.addTextChangedListener(after(t -> {
                        e.text = t;
                        handler.removeCallbacks(commitSoon);
                        handler.postDelayed(commitSoon, 500);
                    }));
                    heading(list, "Count: " + e.state + (e.days > 0 ? " of " + e.days : ""));
                    pairs(list, new String[] {"－ One less", "＋ One more"}, new Runnable[] {() -> playHere(e, 0), () -> playHere(e, 1)});
                    button(list, "Back to 0", () -> playHere(e, 2));
                    heading(list, "Goal");
                    String[] goals = {"None", "3", "5", "8", "10", "20", "30"};
                    int[] values = {0, 3, 5, 8, 10, 20, 30};
                    int on = -1;
                    for (int i = 0; i < values.length; i++) if (values[i] == e.days) on = i;
                    choose(list, goals, on, k -> set(() -> e.days = values[k]));
                    note(list, design.widget ? "On the home screen, tap the right side to add one and the left to take one away; the middle starts again." : "");
                    break;
                }
                case WidgetDesign.BUDS:
                    heading(list, "Looks");
                    choose(list, new String[] {"Name and bar", "Battery ring"}, e.format, k -> set(() -> {
                        e.format = k;
                        if (k == 1 && e.h < e.w * 0.9f) e.h = Math.min(e.w, design.aspect() * 0.9f);
                    }));
                    if (!Phone.bluetoothAllowed(this)) button(list, "Let Voyager see your earbuds", this::askForBluetooth);
                    note(list, "Shows headphones and earbuds connected over Bluetooth, with their battery when they give it; not every pair does, and some phones keep it to themselves. Nothing leaves the phone.");
                    break;
                case WidgetDesign.MUSIC:
                    heading(list, "Looks");
                    choose(list, new String[] {"With the cover", "Words and buttons"}, e.format, k -> set(() -> e.format = k));
                    note(list, "Back, play or pause, and on, for whichever music app is playing, and whether music plays now. The song's name and cover are not shown: Android gives those only to apps with notification access, which Play Protect blocks for apps installed outside the Play Store. Tapping the cover opens your music app.");
                    break;
                case WidgetDesign.BUBBLES: {
                    heading(list, "How many");
                    choose(list, Toys.BUBBLE_SIZES, e.format, k -> set(() -> {
                        e.format = k;
                        e.state = 0;
                    }));
                    button(list, "Fresh bubbles", () -> set(() -> e.state = 0));
                    note(list, "Pop every one and the next tap brings them all back.");
                    break;
                }
                default:
                    break;
            }
            if (e.type != WidgetDesign.ANALOG) {
                button(list, e.type == WidgetDesign.BADGE ? "Band colour" : e.type == WidgetDesign.BUTTON ? "Button colour"
                        : e.type == WidgetDesign.SPINNER || e.type == WidgetDesign.DICE || e.type == WidgetDesign.BUBBLES ? "Colour"
                        : e.type == WidgetDesign.COIN ? "Metal colour" : "Highlight colour",
                        () -> pushPanel(colourPanel("Highlight colour", e.fill, true, c -> e.fill = c)));
            } else {
                button(list, "Face colour", () -> pushPanel(colourPanel("Face colour", e.fill, true, c -> e.fill = c)));
            }
        });
    }

    /** Changes something, keeps it for undo, and shows it. */
    private void set(Runnable change) {
        change.run();
        commit();
        refreshPanel();
    }

    /** A tick for one option bit. Shown ticked when the bit is set, or when it is clear for an option that is on unless turned off. */
    private void flag(LinearLayout list, WidgetDesign.Element e, String name, int bit, boolean offBit) {
        boolean on = offBit ? (e.opts & bit) == 0 : (e.opts & bit) != 0;
        pick(list, name, on, () -> {
            e.opts ^= bit;
            commit();
        });
    }

    /** Clock faces from..to as small clocks to pick from. */
    private void faces(LinearLayout list, WidgetDesign.Element e, int from, int to) {
        WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
        row.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(16), Ui.dp(4));
        for (int i = from; i < to; i++) {
            final int k = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            View tile = new View(this) {
                @Override
                protected void onDraw(Canvas c) {
                    WidgetDesign.Element f = new WidgetDesign.Element(WidgetDesign.ANALOG);
                    f.format = k;
                    f.fill = ClockFaces.COLOURS[k][0];
                    f.color = ClockFaces.COLOURS[k][1];
                    f.stroke = ClockFaces.COLOURS[k][2];
                    if (e.format == k) {
                        f.fill = e.fill;
                        f.color = e.color;
                        f.stroke = e.stroke;
                        f.gradient = e.gradient;
                        f.color2 = e.color2;
                        f.gradAngle = e.gradAngle;
                    }
                    float pad = getWidth() * 0.1f;
                    ClockFaces.draw(c, f, new RectF(pad, pad, getWidth() - pad, getHeight() - pad), java.time.LocalTime.of(10, 9));
                }
            };
            tile.setBackground(new Ui.Glass(Ui.dp(14), e.format == k ? 0x66E3A857 : Ui.GLASS));
            cell.addView(tile, new LinearLayout.LayoutParams(Ui.dp(84), Ui.dp(84)));
            TextView n = text(12, Ui.WHITE, e.format == k);
            n.setText(ClockFaces.NAMES[k]);
            cell.addView(n);
            cell.setContentDescription("Face: " + ClockFaces.NAMES[k]);
            Ui.pressable(cell, 0.94f, () -> set(() -> {
                if (e.format != k) {
                    e.fill = ClockFaces.COLOURS[k][0];
                    e.color = ClockFaces.COLOURS[k][1];
                    e.stroke = ClockFaces.COLOURS[k][2];
                    e.gradient = 0;
                }
                e.format = k;
            }));
            row.addView(cell);
        }
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    static final int[][] GRADIENTS = {{0xFFFF7A59, 0xFFFFC94A}, {0xFF2E8BFF, 0xFF6BE3D9}, {0xFFFF6FB5, 0xFF8A5CFF}, {0xFF3DDC97, 0xFFE3F26B},
            {0xFFE3A857, 0xFF8A4E2A}, {0xFF0F2A4A, 0xFF6B4BD8}, {0xFFFFFFFF, 0xFFB8C6D9}, {0xFF1A1A1A, 0xFF5A5A5A}};
    static final String[] GRADIENT_NAMES = {"Sunset", "Ocean", "Candy", "Lime", "Caramel", "Night", "Frost", "Graphite"};

    /** A second colour fading into the first: across at an angle, or out from the middle. */
    private Page gradientPanel(WidgetDesign.Element e, boolean usesFill) {
        return new Page("Gradient", list -> {
            choose(list, new String[] {"None", "Across", "From the middle"}, e.gradient, k -> set(() -> e.gradient = k));
            heading(list, "Ready-made");
            String[] names = new String[GRADIENTS.length];
            Runnable[] picks = new Runnable[GRADIENTS.length];
            for (int i = 0; i < GRADIENTS.length; i++) {
                final int k = i;
                names[i] = GRADIENT_NAMES[i];
                picks[i] = () -> set(() -> {
                    if (usesFill) e.fill = GRADIENTS[k][0];
                    else e.color = GRADIENTS[k][0];
                    e.color2 = GRADIENTS[k][1];
                    if (e.gradient == 0) e.gradient = 1;
                });
            }
            pairs(list, names, picks);
            if (e.gradient != 0) {
                button(list, "Second colour", () -> pushPanel(colourPanel("Second colour", e.color2, false, c -> e.color2 = c)));
                button(list, "Swap the colours", () -> set(() -> {
                    int a = usesFill ? e.fill : e.color;
                    if (usesFill) e.fill = e.color2;
                    else e.color = e.color2;
                    e.color2 = a;
                }));
                if (e.gradient == 1) {
                    heading(list, "Angle: " + Math.round(e.gradAngle) + "°");
                    slider(list, e.gradAngle / 360f, "Gradient angle", new LineSeekBar.Listener() {
                        public void onScrub(float f) {
                            e.gradAngle = Math.round(f * 24) * 15f;
                            board.invalidate();
                        }
                        public void onSeek(float f) {
                            onScrub(f);
                            commit();
                            refreshPanel();
                        }
                    });
                }
            }
        });
    }

    /** Android 12 and newer ask before an app sees Bluetooth devices. */
    void askForBluetooth() {
        if (android.os.Build.VERSION.SDK_INT >= 31 && !Phone.bluetoothAllowed(this)) {
            requestPermissions(new String[] {"android.permission.BLUETOOTH_CONNECT"}, 7);
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        super.onRequestPermissionsResult(request, names, results);
        if (request == 7) {
            WidgetDesign.liveStamp++;
            board.invalidate();
            refreshPanel();
            Widgets.refreshAll(this);
        }
    }

    /** Plays with a toy on the page: it moves for a moment, and what it shows is kept. */
    void playHere(WidgetDesign.Element e, int part) {
        if (!Toys.play(e, part)) return;
        if (Toys.moves(e.type)) e.playedAt = android.os.SystemClock.uptimeMillis();
        commit();
        refreshPanel();
        board.postInvalidateOnAnimation();
    }

    /** Whether a part's colour can fade into a second one, and which colour fades: its main one or its fill. */
    static boolean takesGradient(WidgetDesign.Element e) {
        switch (e.type) {
            case WidgetDesign.SHAPE: return e.shape != WidgetDesign.LINE;
            case WidgetDesign.STICKY:
            case WidgetDesign.ANALOG:
            case WidgetDesign.BUTTON:
            case WidgetDesign.BADGE:
            case WidgetDesign.COUNTDOWN:
            case WidgetDesign.SPINNER:
            case WidgetDesign.DICE:
            case WidgetDesign.COUNTER:
            case WidgetDesign.BUDS:
            case WidgetDesign.MUSIC:
            case WidgetDesign.MONTH:
                return true;
            default:
                return e.isText();
        }
    }

    static boolean gradientOnFill(WidgetDesign.Element e) {
        return e.type == WidgetDesign.ANALOG || e.type == WidgetDesign.BUTTON || (e.type == WidgetDesign.BADGE && e.look != 2)
                || e.type == WidgetDesign.SPINNER || e.type == WidgetDesign.DICE || e.type == WidgetDesign.COUNTER
                || e.type == WidgetDesign.BUDS || e.type == WidgetDesign.MUSIC;
    }

    /** Buttons two to a row, the one that is on ticked; -1 for none on. */
    private void choose(LinearLayout list, String[] names, int on, java.util.function.IntConsumer chose) {
        String[] shown = new String[names.length];
        Runnable[] acts = new Runnable[names.length];
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            shown[i] = (i == on ? "✓ " : "") + names[i];
            acts[i] = () -> chose.accept(k);
        }
        pairs(list, shown, acts);
    }

    private static android.text.TextWatcher after(java.util.function.Consumer<String> then) {
        return new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { then.accept(s.toString()); }
        };
    }

    private EditText field(LinearLayout list, String text, String hint, String description) {
        EditText t = new EditText(this);
        t.setText(text);
        t.setHint(hint);
        t.setTextColor(Ui.WHITE);
        t.setHintTextColor(0x66FFFFFF);
        t.setTextSize(15);
        t.setContentDescription(description);
        t.setBackground(new Ui.Glass(Ui.dp(12), Ui.GLASS));
        t.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.leftMargin = lp.rightMargin = Ui.dp(16);
        lp.topMargin = Ui.dp(6);
        list.addView(t, lp);
        return t;
    }

    private Page notesPanel() {
        return new Page("Notes for page " + (design.current + 1), list -> {
            EditText t = new EditText(this);
            t.setText(design.pages.get(design.current).notes);
            t.setHint("Notes for you, not shown on the page");
            t.setHintTextColor(0x66FFFFFF);
            t.setTextColor(Ui.WHITE);
            t.setTextSize(15);
            t.setMinLines(4);
            t.setGravity(Gravity.TOP | Gravity.START);
            t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
            t.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            final int page = design.current;
            t.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                public void onTextChanged(CharSequence s, int a, int b, int c) {}
                public void afterTextChanged(android.text.Editable s) {
                    if (page < design.pages.size()) design.pages.get(page).notes = s.toString();
                    handler.removeCallbacks(commitSoon);
                    handler.postDelayed(commitSoon, 600);
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.leftMargin = p.rightMargin = Ui.dp(16);
            list.addView(t, p);
        });
    }

    private Page fontPanel(WidgetDesign.Element e) {
        return new Page("Font", list -> {
            for (int i = 0; i < WidgetDesign.FONTS.length; i++) {
                final int f = i;
                pick(list, WidgetDesign.FONTS[i], e.font == i, () -> {
                    e.font = f;
                    commit();
                });
                styleChoice(list.getChildAt(list.getChildCount() - 1), Typeface.create(WidgetDesign.FAMILIES[i], Typeface.NORMAL));
            }
        });
    }

    private Page sizeListPanel(WidgetDesign.Element e) {
        return new Page("Font size", list -> {
            for (int s : FONT_SIZES) pick(list, String.valueOf(s), fontSize(e) == s, () -> setFontSize(e, s));
        });
    }

    /** Shows a font's name in that font. */
    private static void styleChoice(View row, Typeface face) {
        if (row instanceof TextView) {
            ((TextView) row).setTypeface(face);
        } else if (row instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) row;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (g.getChildAt(i) instanceof TextView) {
                    ((TextView) g.getChildAt(i)).setTypeface(face);
                    return;
                }
            }
        }
    }

    private Page formatPanel(WidgetDesign.Element e) {
        return new Page("Date", list -> {
            for (int i = 0; i < WidgetDesign.DATE_FORMATS.length; i++) {
                final int f = i;
                String sample = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern(WidgetDesign.DATE_FORMATS[i]));
                pick(list, sample, e.format == i, () -> {
                    e.format = f;
                    commit();
                });
            }
        });
    }

    private Page shapePanel(WidgetDesign.Element e) {
        return new Page("Shape", list -> {
            note(list, "Swap the shape and keep its colours, border and place.");
            WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
            row.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(16), 0);
            for (int i = 0; i < WidgetDesign.SHAPES.length; i++) {
                if (i == WidgetDesign.LINE) continue;
                final int k = i;
                ShapeTile t = new ShapeTile(this, k);
                t.setContentDescription(WidgetDesign.SHAPES[i]);
                t.setSelected(e.shape == i);
                if (e.shape == i) t.setBackground(new Ui.Glass(Ui.dp(14), 0x66E3A857));
                t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(60), Ui.dp(60)));
                Ui.pressable(t, 0.92f, () -> {
                    e.shape = k;
                    e.sides = 0;
                    if (e.h < 0.03f) e.h = e.w;
                    commit();
                    refreshPanel();
                });
                row.addView(t);
            }
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        });
    }

    /** Named colours, for typing a colour's name instead of its code. */
    static final String[] COLOUR_NAMES = {"white", "black", "grey", "red", "orange", "yellow", "gold", "green", "teal", "blue", "navy",
            "purple", "pink", "brown", "cream", "beige", "sky", "mint", "lavender", "coral"};
    static final int[] COLOUR_VALUES = {0xFFFFFFFF, 0xFF000000, 0xFF8A8A8A, 0xFFE53935, 0xFFF57C00, 0xFFFDD835, 0xFFE3A857, 0xFF43A047,
            0xFF00897B, 0xFF1E88E5, 0xFF1D2A44, 0xFF8E24AA, 0xFFF4A3B5, 0xFF795548, 0xFFF6ECDF, 0xFFE8D9C0, 0xFF9BD1E5, 0xFFB8E0B5,
            0xFFC5B3E6, 0xFFFF7F6B};

    /** A colour from what was typed: #RGB, #RRGGBB, #AARRGGBB, or a name. NaN-like -1 if none. */
    static Integer parseColour(String typed) {
        String t = typed.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty()) return null;
        for (int i = 0; i < COLOUR_NAMES.length; i++) if (COLOUR_NAMES[i].equals(t)) return COLOUR_VALUES[i];
        if (t.startsWith("#")) t = t.substring(1);
        if (!t.matches("[0-9a-f]{3}|[0-9a-f]{6}|[0-9a-f]{8}")) return null;
        if (t.length() == 3) t = "" + t.charAt(0) + t.charAt(0) + t.charAt(1) + t.charAt(1) + t.charAt(2) + t.charAt(2);
        long v = Long.parseLong(t, 16);
        return t.length() == 6 ? (int) (0xFF000000L | v) : (int) v;
    }

    /**
     * The colour panel: type a code or a name, pick from the page with the dropper, take one
     * already used in the design or a default one, or any colour on the wheel. "No colour"
     * leaves a shape's fill empty.
     */
    private Page colourPanel(String title, int current, boolean allowNone, java.util.function.IntConsumer set) {
        return new Page(title, list -> {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            EditText hex = new EditText(this);
            hex.setHint("#RRGGBB or a colour's name");
            hex.setHintTextColor(0x66FFFFFF);
            hex.setText((current >>> 24) == 0 ? "" : String.format("#%06X", current & 0xFFFFFF));
            hex.setSingleLine(true);
            hex.setTextColor(Ui.WHITE);
            hex.setTextSize(15);
            hex.setImeOptions(EditorInfo.IME_ACTION_DONE);
            hex.setBackground(new Ui.Glass(Ui.dp(12), Ui.GLASS));
            hex.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
            hex.setContentDescription("Colour code");
            hex.setOnEditorActionListener((v, id, ev) -> {
                Integer c = parseColour(hex.getText().toString());
                if (c == null) show("Type a code like #E3A857, or a name like teal.");
                else {
                    set.accept(c);
                    commit();
                    hideKeyboard(hex);
                    refreshPanel();
                }
                return true;
            });
            row.addView(hex, new LinearLayout.LayoutParams(0, -2, 1));
            GlyphIcon drop = icon(GlyphIcon.PICKER, "Pick a colour from the page", () -> {
                show("Tap the page to take its colour.");
                board.dropper = c -> {
                    set.accept(c);
                    commit();
                    refreshPanel();
                };
            });
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44));
            dp.leftMargin = Ui.dp(6);
            row.addView(drop, dp);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.leftMargin = rp.rightMargin = Ui.dp(16);
            list.addView(row, rp);
            if (allowNone) {
                TextView none = button(list, (current >>> 24) == 0 ? "✓ No colour" : "No colour", () -> {
                    set.accept(0x00FFFFFF);
                    commit();
                    refreshPanel();
                });
                none.setContentDescription("No colour");
            }
            heading(list, "Colours in this design");
            swatches(list, designColours(), current, c -> {
                set.accept(c);
                commit();
                refreshPanel();
            });
            heading(list, "Default colours");
            swatches(list, SWATCHES, current, c -> {
                set.accept(c);
                commit();
                refreshPanel();
            });
            heading(list, "Any colour");
            ColorPicker picker = new ColorPicker(this, (current >>> 24) == 0 ? 0xFFFFFFFF : current, false);
            picker.setListener(c -> {
                set.accept(c);
                board.invalidate();
                handler.removeCallbacks(commitSoon);
                handler.postDelayed(commitSoon, 300);
            });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.leftMargin = pp.rightMargin = Ui.dp(16);
            pp.bottomMargin = Ui.dp(12);
            list.addView(picker, pp);
        });
    }

    /** Border: none, solid, dashed or dotted; how thick; its colour. */
    private Page borderPanel(WidgetDesign.Element e) {
        return new Page("Border", list -> {
            Runnable[] picks = new Runnable[WidgetDesign.STROKES.length];
            String[] names = new String[picks.length];
            for (int i = 0; i < picks.length; i++) {
                final int k = i;
                names[i] = (e.strokeStyle == i ? "✓ " : "") + WidgetDesign.STROKES[i];
                picks[i] = () -> {
                    e.strokeStyle = k;
                    commit();
                    refreshPanel();
                };
            }
            pairs(list, names, picks);
            heading(list, "Weight: " + Math.round(e.strokeW * design.widthPx()) + " px");
            slider(list, (float) Math.sqrt(e.strokeW / 0.08f), "Border weight", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.strokeW = Math.max(0.0005f, f * f * 0.08f);
                    if (e.strokeStyle == 0) e.strokeStyle = 1;
                    board.invalidate();
                }
                public void onSeek(float f) {
                    onScrub(f);
                    commit();
                    refreshPanel();
                }
            });
            button(list, "Border colour", () -> pushPanel(colourPanel("Border colour", e.stroke, false, c -> {
                e.stroke = c;
                if (e.strokeStyle == 0) e.strokeStyle = 1;
            })));
        });
    }

    /** A line's look: solid, dashed or dotted, its weight, and its ends. */
    private Page linePanel(WidgetDesign.Element e) {
        return new Page("Line style", list -> {
            String[] names = {"Solid", "Dashed", "Dotted"};
            Runnable[] picks = new Runnable[3];
            for (int i = 0; i < 3; i++) {
                final int k = i + 1;
                if ((e.strokeStyle == 0 ? 1 : e.strokeStyle) == k) names[i] = "✓ " + names[i];
                picks[i] = () -> {
                    e.strokeStyle = k;
                    commit();
                    refreshPanel();
                };
            }
            pairs(list, names, picks);
            heading(list, "Weight: " + Math.max(1, Math.round(e.h * design.widthPx())) + " px");
            slider(list, (float) Math.sqrt(e.h / 0.06f), "Line weight", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.h = Math.max(0.001f, f * f * 0.06f);
                    board.invalidate();
                }
                public void onSeek(float f) {
                    onScrub(f);
                    commit();
                    refreshPanel();
                }
            });
            heading(list, "Ends");
            String[] ends = {"Plain", "Arrow", "Arrow at both ends"};
            for (int i = 0; i < 3; i++) {
                final int k = i;
                pick(list, ends[i], e.ends == i, () -> {
                    e.ends = k;
                    commit();
                });
            }
        });
    }

    /** Rounded corners, and how many sides or points. */
    private Page cornersPanel(WidgetDesign.Element e) {
        return new Page("Corners", list -> {
            if (WidgetDesign.canRound(e.shape)) {
                heading(list, "Corner rounding");
                float now = e.shape == WidgetDesign.ROUNDED && e.round == 0 ? 0.44f : e.round;
                slider(list, now, "Corner rounding", new LineSeekBar.Listener() {
                    public void onScrub(float f) {
                        e.round = Math.max(e.shape == WidgetDesign.ROUNDED ? 0.01f : 0, f);
                        board.invalidate();
                    }
                    public void onSeek(float f) {
                        onScrub(f);
                        commit();
                    }
                });
            }
            int base = WidgetDesign.defaultSides(e.shape);
            if (base > 0) {
                boolean points = e.shape == WidgetDesign.STAR || e.shape == WidgetDesign.BURST;
                int n = e.sides > 0 ? e.sides : base;
                int lo = points ? (e.shape == WidgetDesign.BURST ? 4 : 3) : 3, hi = points ? 30 : 12;
                heading(list, (points ? "Points: " : "Sides: ") + n);
                slider(list, (n - lo) / (float) (hi - lo), points ? "Number of points" : "Number of sides", new LineSeekBar.Listener() {
                    public void onScrub(float f) {
                        e.sides = lo + Math.round(f * (hi - lo));
                        board.invalidate();
                    }
                    public void onSeek(float f) {
                        onScrub(f);
                        commit();
                        refreshPanel();
                    }
                });
            }
        });
    }

    private Page casePanel(WidgetDesign.Element e) {
        return new Page("Letter case", list -> {
            for (int i = 0; i < WidgetDesign.CASES.length; i++) {
                final int k = i;
                pick(list, WidgetDesign.CASES[i], e.textCase == i, () -> {
                    e.textCase = k;
                    commit();
                });
            }
        });
    }

    /** Letter spacing and line spacing. */
    private Page spacingPanel(WidgetDesign.Element e) {
        return new Page("Spacing", list -> {
            heading(list, "Letter spacing: " + Math.round(e.letter * 1000));
            slider(list, (e.letter + 0.1f) / 0.6f, "Letter spacing", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.letter = Math.round((f * 0.6f - 0.1f) * 100) / 100f;
                    board.invalidate();
                }
                public void onSeek(float f) {
                    onScrub(f);
                    commit();
                    refreshPanel();
                }
            });
            heading(list, String.format(Locale.getDefault(), "Line spacing: %.1f", e.line));
            slider(list, (e.line - 0.5f) / 2.5f, "Line spacing", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.line = Math.round((0.5f + f * 2.5f) * 10) / 10f;
                    board.invalidate();
                }
                public void onSeek(float f) {
                    onScrub(f);
                    commit();
                    refreshPanel();
                }
            });
            if (e.type == WidgetDesign.TEXT) {
                heading(list, "List");
                for (int i = 0; i < WidgetDesign.LISTS.length; i++) {
                    final int k = i;
                    pick(list, WidgetDesign.LISTS[i], e.list == i, () -> {
                        e.list = k;
                        commit();
                    });
                }
            }
        });
    }

    /** Every colour already used on any page, most used first. */
    int[] designColours() {
        java.util.LinkedHashMap<Integer, Integer> count = new java.util.LinkedHashMap<>();
        for (WidgetDesign.Page p : design.pages) {
            count.merge(p.style.color | 0xFF000000, 1, Integer::sum);
            for (WidgetDesign.Element e : p.elements) {
                if (e.type == WidgetDesign.STICKER || e.type == WidgetDesign.PHOTO) continue;
                count.merge(e.color | 0xFF000000, 1, Integer::sum);
            }
        }
        List<java.util.Map.Entry<Integer, Integer>> all = new ArrayList<>(count.entrySet());
        all.sort((a, b) -> b.getValue() - a.getValue());
        int[] out = new int[Math.min(12, all.size())];
        for (int i = 0; i < out.length; i++) out[i] = all.get(i).getKey();
        return out;
    }

    private final Runnable commitSoon = this::commit;

    private void swatches(LinearLayout list, int[] colours, int current, java.util.function.IntConsumer pick) {
        WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
        row.setPadding(Ui.dp(18), Ui.dp(4), Ui.dp(18), Ui.dp(4));
        for (int c : colours) {
            View sw = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(c);
            boolean on = (c & 0xFFFFFF) == (current & 0xFFFFFF);
            d.setStroke(on ? Ui.dp(3) : Ui.dp(1), on ? Ui.OCHRE : 0x40FFFFFF);
            sw.setBackground(d);
            sw.setContentDescription(String.format("Colour #%06X", c & 0xFFFFFF));
            sw.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(38), Ui.dp(38)));
            Ui.pressable(sw, 0.9f, () -> pick.accept(c));
            row.addView(sw);
        }
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private Page opacityPanel(WidgetDesign.Element e) {
        return new Page("See-through", list -> {
            note(list, "Slide left to see more of what is behind.");
            slider(list, e.opacity / 100f, "How solid it is", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.opacity = Math.max(5, Math.round(f * 100));
                    board.invalidate();
                }
                public void onSeek(float f) {
                    e.opacity = Math.max(5, Math.round(f * 100));
                    commit();
                }
            });
        });
    }

    /** What a tap does: on a part (e), or anywhere else on the widget (null). */
    private Page tapPanel(WidgetDesign.Element e) {
        return new Page(e == null ? "Tapped elsewhere" : "When tapped", list -> {
            for (int i = 0; i < WidgetDesign.ACTIONS.length; i++) {
                final int a = i;
                pick(list, WidgetDesign.ACTIONS[i], (e == null ? design.action : e.action) == i, () -> {
                    if (e == null) design.action = a;
                    else e.action = a;
                    commit();
                });
            }
        });
    }

    private Page sizePanel() {
        if (design.widget) return new Page("Widget shape", list -> {
            String[] about = {"2 × 2, or any square", "4 × 2", "4 × 1, a strip", "2 × 4"};
            for (int i = 0; i < WidgetDesign.SIZES.length; i++) {
                final int k = i;
                pick(list, WidgetDesign.SIZES[i] + "  ·  " + about[i], design.sizeKind == i, () -> {
                    design.sizeKind = k;
                    commit();
                });
            }
        });
        return new Page("Resize", list -> {
            heading(list, "Custom size");
            final float per = WidgetDesign.PER_PX[design.unit];
            LinearLayout row = new LinearLayout(this);
            EditText w = numberField(row, "Width", fmt(design.pageW * per));
            EditText h = numberField(row, "Height", fmt(design.pageH * per));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.leftMargin = rp.rightMargin = Ui.dp(12);
            list.addView(row, rp);
            String[] units = WidgetDesign.UNITS;
            Runnable[] picks = new Runnable[units.length];
            for (int i = 0; i < units.length; i++) {
                final int u = i;
                picks[i] = () -> {
                    design.unit = u;
                    commit();
                    refreshPanel();
                };
            }
            pairs(list, unitNames(), picks);
            button(list, "Resize", () -> {
                float nw = parse(w, -1), nh = parse(h, -1);
                if (nw <= 0 || nh <= 0) {
                    show("Type a width and a height.");
                    return;
                }
                resize(nw / per, nh / per);
            });
            heading(list, "Popular sizes");
            for (int i = 0; i < WidgetDesign.PAPERS.length; i++) {
                final int k = i;
                float[] s = WidgetDesign.PAPER_PX[i];
                int u = WidgetDesign.PAPER_UNIT[i];
                String dims = fmt(s[0] * WidgetDesign.PER_PX[u]) + " × " + fmt(s[1] * WidgetDesign.PER_PX[u]) + " " + WidgetDesign.UNITS[u];
                row(list, WidgetDesign.PAPERS[i], dims, () -> {
                    design.unit = WidgetDesign.PAPER_UNIT[k];
                    resize(s[0], s[1]);
                });
            }
            action(list, "Turn sideways", () -> resize(design.pageH, design.pageW));
        });
    }

    private String[] unitNames() {
        String[] out = new String[WidgetDesign.UNITS.length];
        for (int i = 0; i < out.length; i++) out[i] = (design.unit == i ? "✓ " : "") + WidgetDesign.UNITS[i];
        return out;
    }

    void resize(float w, float h) {
        design.pageW = Math.max(16, Math.min(20000, w));
        design.pageH = Math.max(16, Math.min(20000, h));
        commit();
        refreshPanel();
    }

    static String fmt(float v) {
        if (Math.abs(v - Math.round(v)) < 0.005f) return String.valueOf(Math.round(v));
        return String.format(Locale.US, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static float parse(EditText t, float otherwise) {
        try {
            return Float.parseFloat(t.getText().toString().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /** A number box with its name over it, sharing a row with others. */
    private EditText numberField(LinearLayout row, String name, String value) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView l = text(12, 0x99FFF1E0, false);
        l.setGravity(Gravity.START);
        l.setText(name);
        col.addView(l, new LinearLayout.LayoutParams(-1, -2));
        EditText t = new EditText(this);
        t.setText(value);
        t.setSelectAllOnFocus(true);
        t.setSingleLine(true);
        t.setTextColor(Ui.WHITE);
        t.setTextSize(15);
        t.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        t.setImeOptions(EditorInfo.IME_ACTION_DONE);
        t.setBackground(new Ui.Glass(Ui.dp(12), Ui.GLASS));
        t.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
        t.setContentDescription(name);
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = p.rightMargin = Ui.dp(4);
        row.addView(col, p);
        return t;
    }

    /** Runs when a number box is finished with: Done on the keyboard, or moving on. */
    private void onNumber(EditText t, Consumer<Float> use) {
        t.setOnEditorActionListener((v, id, ev) -> {
            float f = parse(t, Float.NaN);
            if (!Float.isNaN(f)) use.accept(f);
            hideKeyboard(t);
            return true;
        });
        t.setOnFocusChangeListener((v, has) -> {
            if (has) return;
            float f = parse(t, Float.NaN);
            if (!Float.isNaN(f)) use.accept(f);
        });
    }

    /** Position: Arrange (stack order, lining up, exact size and place) and Layers. */
    Page positionPanel() {
        return new Page("Position", list -> {
            tabs(list, new String[] {"Arrange", "Layers"}, positionTab, k -> positionTab = k);
            if (positionTab == 1) {
                layers(list);
                return;
            }
            WidgetDesign.Element e = chosen();
            if (e == null) {
                note(list, "Choose something on the page to arrange it.");
                return;
            }
            int i = board.selected, n = design.elements.size();
            boolean up = i < n - 1 && !e.locked, down = i > 0 && !e.locked;
            pairs(list, new String[] {"Forward", "Backward", "To front", "To back"}, new Runnable[] {
                    up ? () -> arrange(1, false) : null, down ? () -> arrange(-1, false) : null,
                    up ? () -> arrange(1, true) : null, down ? () -> arrange(-1, true) : null});
            heading(list, "Align to page");
            Runnable[] al = new Runnable[6];
            int[] order = {0, 3, 1, 4, 2, 5};
            for (int k = 0; k < 6; k++) {
                final int w = order[k];
                al[k] = e.locked ? null : () -> alignToPage(w);
            }
            pairs(list, new String[] {"Top", "Left", "Middle", "Centre", "Bottom", "Right"}, al);
            heading(list, "Size and place (" + WidgetDesign.UNITS[design.unit] + ")");
            float W = design.widthPx(), H = design.heightPx(), per = WidgetDesign.PER_PX[design.unit];
            RectF b = WidgetDesign.box(this, e, W, H);
            LinearLayout r1 = new LinearLayout(this);
            EditText fw = numberField(r1, "Width", fmt(b.width() * per));
            EditText fh = numberField(r1, "Height", fmt(b.height() * per));
            boolean fixedRatio = e.type == WidgetDesign.STICKER || e.isText();
            TextView lock = chip(fixedRatio || ratioLocked ? "Ratio: kept" : "Ratio: free", fixedRatio || ratioLocked);
            lock.setContentDescription("Keep the ratio");
            if (!fixedRatio) Ui.pressable(lock, 0.95f, () -> {
                ratioLocked = !ratioLocked;
                refreshPanel();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin = lp.rightMargin = Ui.dp(4);
            lp.gravity = Gravity.BOTTOM;
            r1.addView(lock, lp);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.leftMargin = rp.rightMargin = Ui.dp(12);
            list.addView(r1, rp);
            LinearLayout r2 = new LinearLayout(this);
            EditText fx = numberField(r2, "X", fmt(b.left * per));
            EditText fy = numberField(r2, "Y", fmt(b.top * per));
            EditText fr = numberField(r2, "Turn (°)", fmt(e.angle > 180 ? e.angle - 360 : e.angle));
            LinearLayout.LayoutParams rp2 = new LinearLayout.LayoutParams(-1, -2);
            rp2.leftMargin = rp2.rightMargin = Ui.dp(12);
            rp2.topMargin = Ui.dp(8);
            list.addView(r2, rp2);
            boolean free = !e.locked;
            for (EditText t : new EditText[] {fw, fh, fx, fy, fr}) t.setEnabled(free);
            if (e.isText()) fh.setEnabled(false);
            onNumber(fw, v -> setWidth(e, v / per));
            onNumber(fh, v -> setHeight(e, v / per));
            onNumber(fx, v -> setPlace(e, v / per, Float.NaN));
            onNumber(fy, v -> setPlace(e, Float.NaN, v / per));
            onNumber(fr, v -> {
                if (e.ticks()) return;
                e.angle = ((v % 360) + 360) % 360;
                commit();
                refreshPanel();
            });
            if (e.isText()) note(list, "Text is as tall as its lines; change the width or the font size instead.");
        });
    }

    /** Width in design pixels. Text wraps to it; with the ratio kept, the height follows. */
    void setWidth(WidgetDesign.Element e, float px) {
        float W = design.widthPx();
        if (px <= 0) return;
        RectF b = WidgetDesign.box(this, e, W, design.heightPx());
        float k = px / Math.max(1, b.width());
        e.w = px / W;
        if (e.type == WidgetDesign.SHAPE || e.type == WidgetDesign.PHOTO) {
            if (ratioLocked) e.h *= k;
        }
        commit();
        refreshPanel();
    }

    void setHeight(WidgetDesign.Element e, float px) {
        if (px <= 0 || e.isText()) return;
        float W = design.widthPx();
        RectF b = WidgetDesign.box(this, e, W, design.heightPx());
        float k = px / Math.max(1, b.height());
        if (e.type == WidgetDesign.STICKER) e.w *= k;
        else {
            e.h = px / W;
            if (ratioLocked) e.w *= k;
        }
        commit();
        refreshPanel();
    }

    /** The top left corner, before turning, in design pixels; NaN keeps that one. */
    void setPlace(WidgetDesign.Element e, float x, float y) {
        float W = design.widthPx(), H = design.heightPx();
        RectF b = WidgetDesign.box(this, e, W, H);
        if (!Float.isNaN(x)) e.x = (x + b.width() / 2) / W;
        if (!Float.isNaN(y)) e.y = (y + b.height() / 2) / H;
        commit();
        refreshPanel();
    }

    private static String nameOf(WidgetDesign.Element e) {
        switch (e.type) {
            case WidgetDesign.TEXT: return "Text: " + first(e.text);
            case WidgetDesign.STICKY: return "Sticky note: " + first(e.text);
            case WidgetDesign.SHAPE: return WidgetDesign.SHAPES[e.shape];
            default: return WidgetDesign.KINDS[e.type];
        }
    }

    private static String first(String s) {
        String t = s.trim().split("\n", 2)[0];
        return t.length() > 22 ? t.substring(0, 22) + "…" : t;
    }

    /** Overlapping: those whose bounds touch the chosen thing's. */
    private boolean overlaps(WidgetDesign.Element a, WidgetDesign.Element b) {
        float W = design.widthPx(), H = design.heightPx();
        return RectF.intersects(turnedBox(a, W, H), turnedBox(b, W, H));
    }

    /** Layers, the top first: drag the handle to move one up or down; the eye hides it. */
    private void layers(LinearLayout list) {
        tabs(list, new String[] {"All", "Overlapping"}, layersFilter, k -> layersFilter = k);
        WidgetDesign.Element sel = chosen();
        LinearLayout stack = new LinearLayout(this);
        stack.setOrientation(LinearLayout.VERTICAL);
        int shown = 0;
        for (int i = design.elements.size() - 1; i >= 0; i--) {
            WidgetDesign.Element e = design.elements.get(i);
            if (layersFilter == 1 && sel != null && e != sel && !overlaps(e, sel)) continue;
            stack.addView(layerRow(stack, i, e));
            shown++;
        }
        list.addView(stack, new LinearLayout.LayoutParams(-1, -2));
        if (shown == 0) note(list, design.elements.isEmpty() ? "Nothing on this page yet." : "Nothing overlaps it.");
        // The background, always at the bottom.
        LinearLayout bg = new LinearLayout(this);
        bg.setGravity(Gravity.CENTER_VERTICAL);
        bg.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
        bg.setPadding(Ui.dp(40), Ui.dp(6), Ui.dp(10), Ui.dp(6));
        ImageView pic = new ImageView(this);
        int tw = Ui.dp(76), th = Ui.dp(44);
        Bitmap b = design.style.background(this, tw, th, 0);
        pic.setImageBitmap(b);
        bg.addView(pic, new LinearLayout.LayoutParams(tw, th));
        TextView name = text(14, Ui.WHITE, false);
        name.setText("Background");
        name.setGravity(Gravity.START);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = Ui.dp(12);
        bg.addView(name, np);
        bg.setContentDescription("Background layer");
        Ui.pressable(bg, 0.97f, () -> pushPanel(backgroundPanel()));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.leftMargin = bp.rightMargin = Ui.dp(16);
        bp.topMargin = Ui.dp(6);
        list.addView(bg, bp);
    }

    private View layerRow(LinearLayout stack, int index, WidgetDesign.Element e) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        boolean on = index == board.selected;
        r.setBackground(new Ui.Glass(Ui.dp(14), on ? 0x55E3A857 : Ui.GLASS));
        r.setPadding(Ui.dp(4), Ui.dp(6), Ui.dp(4), Ui.dp(6));
        Grip grip = new Grip(this);
        grip.setContentDescription("Drag to move " + nameOf(e));
        r.addView(grip, new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(44)));
        ImageView pic = new ImageView(this);
        pic.setImageBitmap(layerPicture(e, Ui.dp(76), Ui.dp(44)));
        pic.setAlpha(e.hidden ? 0.35f : 1f);
        r.addView(pic, new LinearLayout.LayoutParams(Ui.dp(76), Ui.dp(44)));
        TextView name = text(14, e.hidden ? 0x80FFFFFF : Ui.WHITE, false);
        name.setText(nameOf(e));
        name.setGravity(Gravity.START);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = Ui.dp(10);
        r.addView(name, np);
        if (e.locked) {
            GlyphIcon l = icon(GlyphIcon.LOCK, "Unlock " + nameOf(e), () -> {
                e.locked = false;
                commit();
                refreshPanel();
            });
            r.addView(l, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        }
        GlyphIcon eye = icon(e.hidden ? GlyphIcon.HIDDEN : GlyphIcon.EYE, (e.hidden ? "Show " : "Hide ") + nameOf(e), () -> {
            e.hidden = !e.hidden;
            if (e.hidden && board.selected == index) board.selected = -1;
            commit();
            refreshPanel();
        });
        r.addView(eye, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        GlyphIcon more = icon(GlyphIcon.MORE, "More for " + nameOf(e), () -> {
            select(index);
            pushPanel(layerMenu(index));
        });
        r.addView(more, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        r.setContentDescription(nameOf(e));
        Ui.pressable(r, 0.98f, () -> {
            if (!e.hidden) select(index);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = Ui.dp(16);
        p.topMargin = Ui.dp(6);
        r.setLayoutParams(p);
        grip.setOnTouchListener(new View.OnTouchListener() {
            float startY;
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startY = ev.getRawY();
                        r.getParent().requestDisallowInterceptTouchEvent(true);
                        r.setAlpha(0.8f);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        r.setTranslationY(ev.getRawY() - startY);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        float dy = ev.getRawY() - startY;
                        r.setTranslationY(0);
                        r.setAlpha(1);
                        int rows = Math.round(dy / Math.max(1, r.getHeight() + Ui.dp(6)));
                        moveLayer(index, -rows);
                        return true;
                    }
                    default:
                        return true;
                }
            }
        });
        return r;
    }

    /** Moves a layer by some places in the stack: up is towards the front. */
    void moveLayer(int index, int by) {
        int n = design.elements.size();
        int to = Math.max(0, Math.min(n - 1, index + by));
        if (to == index || index < 0 || index >= n) return;
        WidgetDesign.Element sel = chosen();
        design.elements.add(to, design.elements.remove(index));
        board.selected = sel == null ? -1 : design.elements.indexOf(sel);
        commit();
        refreshPanel();
    }

    private Page layerMenu(int index) {
        return new Page("Layer", list -> {
            if (index >= design.elements.size()) return;
            WidgetDesign.Element e = design.elements.get(index);
            action(list, e.locked ? "Unlock" : "Lock", () -> {
                e.locked = !e.locked;
                commit();
                popPanel();
            });
            action(list, e.hidden ? "Show" : "Hide", () -> {
                e.hidden = !e.hidden;
                if (e.hidden) board.selected = -1;
                commit();
                popPanel();
            });
            action(list, "Duplicate", () -> {
                select(index);
                duplicate();
                popPanel();
            });
            danger(list, "Delete", () -> {
                select(index);
                deleteChosen();
                popPanel();
            });
        });
    }

    /** One thing alone, fitted into a small picture. */
    private Bitmap layerPicture(WidgetDesign.Element e, int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        float W = 400, H = 400 * design.aspect();
        RectF b = turnedBox(e, W, H);
        float k = Math.min((w - 6) / Math.max(1, b.width()), (h - 6) / Math.max(1, b.height()));
        c.translate(w / 2f, h / 2f);
        c.scale(k, k);
        c.translate(-b.centerX(), -b.centerY());
        WidgetDesign.Element shown = e.copy();
        shown.hidden = false;
        shown.opacity = Math.max(40, shown.opacity);
        WidgetDesign.drawElement(this, c, shown, W, H);
        return out;
    }

    private Page backgroundPanel() {
        return new Page("Background", list -> {
            WidgetStyle st = design.style;
            heading(list, "Colour");
            swatches(list, SWATCHES, st.color, c -> {
                st.color = c;
                if (st.texture == WidgetStyle.PHOTO) st.texture = WidgetStyle.SMOOTH;
                if (st.opacity < 20) st.opacity = 90;
                commit();
                refreshPanel();
            });
            ColorPicker picker = new ColorPicker(this, st.color, false);
            picker.setListener(c -> {
                st.color = c;
                board.invalidate();
                handler.removeCallbacks(commitSoon);
                handler.postDelayed(commitSoon, 300);
            });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.leftMargin = pp.rightMargin = Ui.dp(16);
            pp.topMargin = Ui.dp(8);
            list.addView(picker, pp);
            heading(list, "See-through");
            slider(list, st.opacity / 100f, "How solid the background is", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    st.opacity = Math.round(f * 100);
                    board.invalidate();
                }
                public void onSeek(float f) {
                    st.opacity = Math.round(f * 100);
                    commit();
                }
            });
            heading(list, "Texture");
            for (int i = 0; i < WidgetStyle.TEXTURES.length; i++) {
                final int t = i;
                pick(list, WidgetStyle.TEXTURES[i], st.texture == i, () -> {
                    if (t == WidgetStyle.PHOTO) {
                        photoForBackground = true;
                        pickPhoto();
                        return;
                    }
                    st.texture = t;
                    commit();
                });
            }
            heading(list, "Effects");
            for (int i = 0; i < WidgetStyle.EFFECTS.length; i++) {
                final int bit = 1 << i;
                toggle(list, WidgetStyle.EFFECTS[i], (st.effects & bit) != 0, on -> {
                    st.turn(bit, on);
                    commit();
                    if (bit == WidgetStyle.LIQUID) refreshPanel();
                });
            }
            if (!design.widget && design.pages.size() > 1) {
                heading(list, "Pages");
                button(list, "Use this background on every page", () -> {
                    for (WidgetDesign.Page p : design.pages) {
                        WidgetStyle s = WidgetStyle.fromJson(st.toJson());
                        if (s != null) p.style = s;
                    }
                    design.showPage(design.current);
                    commit();
                    show("Every page has this background now.");
                });
            }
        });
    }

    // ---------------------------------------------------------------- sheets for typing

    private Page namePage() {
        return new Page("Name", list -> {
            EditText name = field(list, design.name, false);
            action(list, "Done", () -> {
                String n = name.getText().toString().trim();
                design.name = n.isEmpty() ? (design.widget ? "My widget" : "Untitled design") : n;
                commit();
                hideKeyboard(name);
                closeSheet();
            });
        });
    }

    Page textPage(WidgetDesign.Element e) {
        return new Page("Text", list -> {
            EditText t = field(list, e.text, true);
            action(list, "Done", () -> {
                e.text = t.getText().toString();
                commit();
                hideKeyboard(t);
                closeSheet();
            });
        });
    }

    private EditText field(LinearLayout list, String value, boolean multi) {
        EditText t = new EditText(this);
        t.setText(value);
        t.setSelectAllOnFocus(true);
        t.setTextColor(Ui.WHITE);
        t.setTextSize(18);
        t.setSingleLine(!multi);
        if (multi) t.setMaxLines(5);
        t.setBackground(new Ui.Glass(Ui.dp(16), Ui.GLASS));
        t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = Ui.dp(20);
        p.topMargin = Ui.dp(8);
        p.bottomMargin = Ui.dp(8);
        list.addView(t, p);
        t.requestFocus();
        handler.postDelayed(() -> {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(t, 0);
        }, 200);
        return t;
    }

    private void hideKeyboard(View v) {
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    // ---------------------------------------------------------------- stickers and photos

    private boolean photoForBackground;

    /** The next photo picked goes into the chosen photo's strip or stack, not in place of it. */
    boolean addingPhoto;

    /** Crop: zoom into the photo and drag it inside its frame; or give the frame a shape. */
    Page cropPanel(WidgetDesign.Element e) {
        return new Page("Crop", list -> {
            note(list, "Drag the photo to move it inside its frame. Pinch, or use the slider, to zoom. Drag the frame's handles to change its shape.");
            heading(list, "Zoom: " + Math.round(e.zoom * 100) + "%");
            slider(list, (e.zoom - 1) / 4f, "Crop zoom", new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.zoom = 1 + f * 4;
                    board.invalidate();
                }
                public void onSeek(float f) {
                    onScrub(f);
                    commit();
                    refreshPanel();
                }
            });
            heading(list, "Frame shape");
            String[] names = PhotoFrames.ASPECTS;
            Runnable[] picks = new Runnable[names.length];
            for (int i = 0; i < names.length; i++) {
                final int k = i;
                picks[i] = () -> set(() -> {
                    float ratio = PhotoFrames.ASPECT_RATIOS[k];
                    if (ratio == 0) {
                        Bitmap ph = WidgetDesign.photo(e.ref);
                        ratio = ph == null ? 1 : ph.getHeight() / (float) Math.max(1, ph.getWidth());
                    }
                    float area = e.w * e.h;
                    e.w = Math.min(0.95f, (float) Math.sqrt(area / ratio));
                    e.h = e.w * ratio;
                    if (e.h > design.aspect() * 0.95f) {
                        e.h = design.aspect() * 0.95f;
                        e.w = e.h / ratio;
                    }
                });
            }
            pairs(list, names, picks);
            button(list, "Reset the crop", () -> set(() -> {
                e.zoom = 1;
                e.panX = e.panY = 0;
            }));
            TextView done = button(list, "Done", this::closePanel);
            done.setTextColor(0xFF22170F);
            done.setBackground(new Ui.Glass(Ui.dp(14), Ui.OCHRE));
        });
    }

    /** Frames for a photo, each shown with the photo in it. */
    Page framePanel(WidgetDesign.Element e) {
        return new Page("Frame", list -> {
            WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
            row.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(16), Ui.dp(4));
            for (int i = 0; i < PhotoFrames.FRAMES.length; i++) {
                final int k = i;
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                View tile = new View(this) {
                    @Override
                    protected void onDraw(Canvas c) {
                        WidgetDesign.Element f = e.copyForPreview();
                        f.frame = k;
                        if (k != e.frame && k != 0) {
                            f.fill = PhotoFrames.COLOURS[k][0];
                            f.color = PhotoFrames.COLOURS[k][1];
                        }
                        f.angle = 0;
                        f.effect = 0;
                        float side = getWidth() * 0.78f;
                        float ratio = k == PhotoFrames.STRIP ? 2.6f : k == PhotoFrames.FILM ? 0.5f : k == PhotoFrames.POLAROID ? 1.2f : 1f;
                        float bw = ratio > 1 ? side / ratio : side, bh = bw * ratio;
                        RectF b = new RectF((getWidth() - bw) / 2, (getHeight() - bh) / 2, (getWidth() + bw) / 2, (getHeight() + bh) / 2);
                        PhotoFrames.draw(c, f, b, getWidth() * 2, getWidth() * 0.02f, getWidth() * 0.01f);
                    }
                };
                tile.setBackground(new Ui.Glass(Ui.dp(14), e.frame == k ? 0x66E3A857 : Ui.GLASS));
                cell.addView(tile, new LinearLayout.LayoutParams(Ui.dp(92), Ui.dp(92)));
                TextView n = text(12, Ui.WHITE, e.frame == k);
                n.setText(PhotoFrames.FRAMES[i]);
                cell.addView(n);
                cell.setContentDescription("Frame: " + PhotoFrames.FRAMES[i]);
                Ui.pressable(cell, 0.94f, () -> set(() -> {
                    if (e.frame == k) return;
                    e.frame = k;
                    if (k != 0) {
                        e.fill = PhotoFrames.COLOURS[k][0];
                        e.color = PhotoFrames.COLOURS[k][1];
                        if ((k == PhotoFrames.POLAROID || k == PhotoFrames.STRIP) && e.text.isEmpty()) e.text = "Our day";
                    }
                    // Strips are tall and film is wide: the frame takes that shape.
                    float area = e.w * e.h;
                    float ratio = k == PhotoFrames.STRIP ? 2.8f : k == PhotoFrames.FILM ? 0.42f : k == PhotoFrames.POLAROID ? 1.18f
                            : k == PhotoFrames.CAMERA ? 0.8f : 0;
                    if (ratio > 0) {
                        e.w = Math.min(0.95f, (float) Math.sqrt(area / ratio));
                        e.h = e.w * ratio;
                        if (e.h > design.aspect() * 0.95f) {
                            e.h = design.aspect() * 0.95f;
                            e.w = e.h / ratio;
                        }
                    }
                }));
                row.addView(cell);
            }
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            if (e.frame == PhotoFrames.NONE) return;
            if (e.frame == PhotoFrames.POLAROID || e.frame == PhotoFrames.STRIP) {
                heading(list, "Words under it");
                EditText cap = field(list, e.text, "Our day", "Caption");
                cap.addTextChangedListener(after(t -> {
                    e.text = t;
                    handler.removeCallbacks(commitSoon);
                    handler.postDelayed(commitSoon, 500);
                }));
            }
            button(list, "Frame colour", () -> pushPanel(colourPanel("Frame colour", e.fill, false, c -> e.fill = c)));
            if (PhotoFrames.many(e.frame)) {
                heading(list, "Photos: " + (1 + e.more.size()));
                if (e.more.size() < 3) button(list, "＋ Add another photo", () -> {
                    addingPhoto = true;
                    pickPhoto();
                });
                if (!e.more.isEmpty()) button(list, "Take the last one out", () -> set(() -> e.more.remove(e.more.size() - 1)));
            }
        });
    }

    Page photoShapePanel(WidgetDesign.Element e) {
        return new Page("Photo shape", list -> choose(list, PhotoFrames.MASKS, e.shape, k -> set(() -> e.shape = k)));
    }

    void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, PICK_PHOTO);
        } catch (android.content.ActivityNotFoundException e) {
            show("No app here can pick a photo.");
        }
    }

    /** A chosen photo: on the background, or in the chosen photo frame, or as a new one. */
    void usePhoto(Bitmap pic) {
        File to = new File(WidgetDesign.photoDir(this), UUID.randomUUID() + ".jpg");
        try (FileOutputStream out = new FileOutputStream(to)) {
            pic.compress(Bitmap.CompressFormat.JPEG, 88, out);
        } catch (java.io.IOException e) {
            show("The photo could not be kept.");
            return;
        }
        if (photoForBackground) {
            photoForBackground = false;
            design.style.photo = to.getPath();
            design.style.texture = WidgetStyle.PHOTO;
            if (design.style.opacity < 60) design.style.opacity = 100;
            commit();
            refreshPanel();
            return;
        }
        WidgetDesign.Element e = chosen();
        if (e == null || e.type != WidgetDesign.PHOTO) {
            e = new WidgetDesign.Element(WidgetDesign.PHOTO);
            spread(e, 0.5f, 0.5f);
            e.w = 0.5f;
            e.h = Math.min(0.5f, design.aspect() * 0.8f);
            design.elements.add(e);
            board.selected = design.elements.size() - 1;
        }
        if (addingPhoto && e.type == WidgetDesign.PHOTO) {
            // One more for a strip, a roll of film or a stack.
            addingPhoto = false;
            e.more.add(to.getPath());
            commit();
            refreshPanel();
            return;
        }
        WidgetDesign.forgetPhoto(e.ref);
        e.ref = to.getPath();
        e.zoom = 1;
        e.panX = e.panY = 0;
        if (e.frame != PhotoFrames.NONE) {
            commit();
            return;
        }
        // The frame takes the photo's shape.
        float ratio = pic.getHeight() / (float) Math.max(1, pic.getWidth());
        e.h = Math.min(design.aspect() * 0.9f, e.w * ratio);
        if (e.h < e.w * ratio) e.w = Math.max(0.1f, e.h / ratio);
        commit();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) {
            photoForBackground = false;
            addingPhoto = false;
            return;
        }
        if (request == SAVE_FILE && data.getData() != null) {
            writeTo(data.getData(), false);
            return;
        }
        if (request == SAVE_FOLDER && data.getData() != null) {
            writeTo(data.getData(), true);
            return;
        }
        if (request == PICK_STICKER) {
            String id = data.getStringExtra(StickerPickerActivity.RESULT);
            if (id != null) addSticker(id);
        } else if (request == PICK_PHOTO && data.getData() != null) {
            Uri u = data.getData();
            try {
                Bitmap pic = Images.decode(this, u, 1400);
                if (pic != null) usePhoto(pic);
            } catch (java.io.IOException | RuntimeException e) {
                show("That photo could not be opened.");
            }
        }
    }

    // ---------------------------------------------------------------- small views

    /** A shape to add, drawn in the accent colour. */
    static final class ShapeTile extends View {
        private final int shape;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        ShapeTile(Context c, int shape) {
            super(c);
            this.shape = shape;
            setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), m = Math.min(w, h) * 0.22f;
            RectF b = new RectF(m, m, w - m, h - m);
            if (shape == WidgetDesign.LINE) b.set(m, h / 2 - Ui.dp(2), w - m, h / 2 + Ui.dp(2));
            else if (shape == WidgetDesign.PILL || shape == WidgetDesign.DOUBLE_ARROW || shape == WidgetDesign.SLANTED) b.set(m * 0.6f, h * 0.34f, w - m * 0.6f, h * 0.66f);
            else if (shape == WidgetDesign.ARROW_RIGHT || shape == WidgetDesign.ARROW_LEFT || shape == WidgetDesign.CHEVRON) b.set(m * 0.7f, h * 0.3f, w - m * 0.7f, h * 0.7f);
            else if (shape == WidgetDesign.ARROW_UP || shape == WidgetDesign.ARROW_DOWN) b.set(w * 0.3f, m * 0.7f, w * 0.7f, h - m * 0.7f);
            p.setColor(Theme.accent);
            c.drawPath(WidgetDesign.shapePath(shape, b, w), p);
        }
    }

    /** A line to add: its look and its ends. */
    static final class LineTile extends View {
        private final WidgetDesign.Element e = new WidgetDesign.Element(WidgetDesign.SHAPE);

        LineTile(Context c, int style, int ends) {
            super(c);
            e.shape = WidgetDesign.LINE;
            e.strokeStyle = style;
            e.ends = ends;
            e.color = 0xFFFFFFFF;
            setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), m = w * 0.16f;
            WidgetDesign.drawShape(c, e, new RectF(m, h / 2 - Ui.dp(1.5f), w - m, h / 2 + Ui.dp(1.5f)), w, 0, 0);
        }
    }

    /** Six dots: hold and drag. */
    static final class Grip extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Grip(Context c) {
            super(c);
            p.setColor(0xB3FFFFFF);
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, g = Ui.dp(5), r = Ui.dp(1.8f);
            for (int i = -1; i <= 1; i++) {
                c.drawCircle(cx - g / 2 - r, cy + i * g * 1.3f, r, p);
                c.drawCircle(cx + g / 2 + r, cy + i * g * 1.3f, r, p);
            }
        }
    }

    // ---------------------------------------------------------------- the board

    /**
     * The design on a dark table, as large as fits times the zoom. One finger moves the chosen
     * thing or, when zoomed in, the view; two fingers resize and turn the chosen thing, or zoom
     * the view when nothing is chosen.
     */
    final class DesignCanvas extends View {
        int selected = -1;
        float zoom = 1, panX, panY;
        /** While set, the next touch on the page takes its colour. */
        java.util.function.IntConsumer dropper;
        /** The stroke being drawn, in units of the design's width. */
        List<float[]> live;

        void bgReset() { bgKey = null; }

        // Presenting and playing: when the page started, and when each waiting part was tapped in.
        long pageStart, playStart = -1;
        float[] taps = new float[0];
        /** While set, dragging the chosen part records the path it will follow. */
        boolean recordPath;
        List<float[]> pathRec;

        /** Starts the page again from the top: its way in, then its parts in turn. */
        void startPage() {
            pageStart = android.os.SystemClock.uptimeMillis();
            taps = new float[0];
            invalidate();
        }

        /** Plays the page's animations here in the editor; waiting parts come in a beat apart. */
        void play() {
            playStart = android.os.SystemClock.uptimeMillis();
            invalidate();
        }

        boolean playing() { return playStart >= 0; }

        float[] previewTaps() {
            int n = WidgetDesign.clickCount(design.elements);
            float[] out = new float[n];
            float s = WidgetDesign.settled(design.elements) + 0.6f;
            for (int i = 0; i < n; i++) out[i] = s + i * 0.9f;
            return out;
        }

        float previewEnd() {
            int n = WidgetDesign.clickCount(design.elements);
            float end = WidgetDesign.settled(design.elements) + 0.6f + n * 0.9f + 1.2f;
            for (WidgetDesign.Element e : design.elements) if (e.loop != 0) end = Math.max(end, 4.5f);
            return end;
        }

        /** The next tap when presenting: the next waiting part, or else the next page. */
        void advance() {
            int n = WidgetDesign.clickCount(design.elements);
            if (taps.length < n) {
                float[] more = java.util.Arrays.copyOf(taps, taps.length + 1);
                more[taps.length] = (android.os.SystemClock.uptimeMillis() - pageStart) / 1000f;
                taps = more;
                invalidate();
            } else if (design.current + 1 < design.pages.size()) {
                goToPage(design.current + 1);
            }
        }

        /** Going back shows the page before with everything on it already in. */
        void retreat() {
            if (design.current == 0) return;
            goToPage(design.current - 1);
            taps = new float[WidgetDesign.clickCount(design.elements)];
            pageStart -= 60_000;
            invalidate();
        }

        /** How the page comes in, for the first half second. */
        private void transition(Canvas c, float t) {
            int kind = design.pages.get(design.current).transition;
            if (kind == 0 || t >= 0.5f || (!presenting && playStart < 0)) return;
            float q = Math.max(0, t / 0.5f);
            q = 1 - (1 - q) * (1 - q);
            switch (kind) {
                case 1: c.saveLayerAlpha(ox, oy, ox + dw, oy + dh, Math.round(q * 255)); break;
                case 2: c.translate((1 - q) * dw * 0.6f, 0); c.saveLayerAlpha(ox, oy, ox + dw, oy + dh, Math.round(Math.min(1, q * 1.6f) * 255)); break;
                case 3: c.translate(0, (1 - q) * dh * 0.25f); c.saveLayerAlpha(ox, oy, ox + dw, oy + dh, Math.round(q * 255)); break;
                case 4: c.scale(0.85f + 0.15f * q, 0.85f + 0.15f * q, ox + dw / 2, oy + dh / 2); c.saveLayerAlpha(ox, oy, ox + dw, oy + dh, Math.round(q * 255)); break;
                default: break;
            }
            postInvalidateOnAnimation();
        }
        private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG), knob = new Paint(Paint.ANTI_ALIAS_FLAG),
                guide = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float handleR = Ui.dp(9), rotateGap = Ui.dp(34);
        private final List<float[]> guides = new ArrayList<>();
        // Where the design sits on the board.
        float ox, oy, dw, dh;
        private Bitmap bg;
        private String bgKey;
        // The gesture: 0 none, 1 move, 2 corner, 3 side, 4 pinch the chosen, 5 turn, 6 pan, 7 pinch the view.
        private int mode, which;
        private boolean moved;
        private float grabX, grabY, startSpan, startAngle, startW, startSize, startH, startTurn, downX, downY, startCx, startCy;
        private float startZoom, startPanX, startPanY, startMidX, startMidY;
        private final float[] anchor = new float[2], startCorner = new float[2];
        private long lastTap;
        private int lastTapOn = -1;

        DesignCanvas(Context c) {
            super(c);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(Ui.dp(2));
            guide.setColor(0xE6F06292);
            guide.setStrokeWidth(Ui.dp(1));
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Ui.dp(1));
            edge.setColor(0x55FFFFFF);
            edge.setPathEffect(new DashPathEffect(new float[] {Ui.dp(6), Ui.dp(6)}, 0));
            shade.setColor(0x40000000);
            setContentDescription("Your design. Touch something to choose it.");
        }

        void place() {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float a = design.aspect();
            float fit = Math.min(w * 0.92f, h * 0.92f / a);
            dw = fit * zoom;
            dh = dw * a;
            ox = (w - dw) / 2 + panX;
            oy = (h - dh) / 2 + panY;
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            post(DesignEditorActivity.this::updateZoomLabel);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (getWidth() <= 0) return;
            place();
            if (presenting) c.drawColor(0xFF000000);
            Context ctx = getContext();
            // Clocks and calendars on the page stay right: drawn again at the turn of each minute.
            for (WidgetDesign.Element e : design.elements) if (Toys.playing(e)) {
                postInvalidateOnAnimation();
                break;
            }
            for (WidgetDesign.Element e : design.elements) if (e.live() || e.ticks()) {
                long now = System.currentTimeMillis();
                postInvalidateDelayed(60_000 - now % 60_000 + 50);
                break;
            }
            float radius = design.radius(dw, dh);
            c.drawRoundRect(ox + Ui.dp(2), oy + Ui.dp(6), ox + dw + Ui.dp(2), oy + dh + Ui.dp(6), radius, radius, shade);
            String key = design.style.toJson() + "|" + Math.round(dw) + "x" + Math.round(dh) + "|" + design.widget;
            if (bg == null || !key.equals(bgKey)) {
                bg = design.style.background(ctx, Math.max(1, Math.round(dw)), Math.max(1, Math.round(dh)), radius);
                bgKey = key;
            }
            boolean animating = presenting || playStart >= 0;
            float t = animating ? (android.os.SystemClock.uptimeMillis() - (presenting ? pageStart : playStart)) / 1000f : 0;
            int around = c.save();
            if (animating) transition(c, t);
            c.drawBitmap(bg, ox, oy, null);
            if (design.widget) c.drawRoundRect(ox, oy, ox + dw, oy + dh, radius, radius, edge);
            c.save();
            c.translate(ox, oy);
            c.clipRect(design.widget ? -dw : 0, design.widget ? -dh : 0, design.widget ? dw * 2 : dw, design.widget ? dh * 2 : dh);
            if (animating) {
                float[] at = WidgetDesign.schedule(design.elements, presenting ? taps : previewTaps());
                for (int i = 0; i < design.elements.size(); i++) {
                    WidgetDesign.Element e = design.elements.get(i);
                    if (!e.hidden) WidgetDesign.drawAnimated(ctx, c, e, dw, dh, t, at[i]);
                }
                if (presenting || t < previewEnd()) {
                    if (WidgetDesign.moving(design.elements, at, t) || t < 0.6f) postInvalidateOnAnimation();
                    else if (!presenting) playStart = -1;
                } else {
                    playStart = -1;
                    postInvalidateOnAnimation();
                }
            } else {
                boolean ghost = cropping();
                for (WidgetDesign.Element e : design.elements) {
                    if (e.hidden) continue;
                    if (ghost && e == chosen()) cropGhost(c);
                    WidgetDesign.drawElement(ctx, c, e, dw, dh);
                }
            }
            if (pathRec != null && pathRec.size() > 1) {
                Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
                pp.setStyle(Paint.Style.STROKE);
                pp.setStrokeWidth(Ui.dp(2));
                pp.setColor(Theme.accent);
                pp.setPathEffect(new DashPathEffect(new float[] {Ui.dp(6), Ui.dp(5)}, 0));
                Path path = new Path();
                for (int i = 0; i < pathRec.size(); i++) {
                    float px = pathRec.get(i)[0] * dw, py = pathRec.get(i)[1] * dw;
                    if (i == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                }
                c.drawPath(path, pp);
            }
            c.restore();
            c.restoreToCount(around);
            if (live != null && live.size() > 0) {
                float[] pts = new float[live.size() * 2];
                for (int i = 0; i < live.size(); i++) {
                    pts[i * 2] = live.get(i)[0];
                    pts[i * 2 + 1] = live.get(i)[1];
                }
                WidgetDesign.Ink k = new WidgetDesign.Ink();
                k.brush = brush;
                k.color = erasing ? 0x80FFFFFF : brushColour;
                k.width = erasing ? Math.max(brushSize, 0.012f) * 2 : brushSize;
                c.drawPath(WidgetDesign.inkPath(pts, ox, oy, dw, dw), WidgetDesign.inkPaint(k, dw, erasing ? 60 : 100));
            }
            c.save();
            c.translate(ox, oy);
            for (float[] g : guides) c.drawLine(g[0], g[1], g[2], g[3], guide);
            WidgetDesign.Element e = presenting ? null : chosen();
            if (e != null) {
                RectF b = WidgetDesign.box(ctx, e, dw, dh);
                c.save();
                c.rotate(turn(e), b.centerX(), b.centerY());
                frame.setColor(e.locked ? 0xCCFFFFFF : Theme.accent);
                if (e.locked) frame.setPathEffect(new DashPathEffect(new float[] {Ui.dp(5), Ui.dp(4)}, 0));
                else frame.setPathEffect(null);
                c.drawRect(b, frame);
                if (!e.locked && mode != 1) {
                    for (float[] k : corners(b)) dot(c, k[0], k[1]);
                    for (int s = 0; s < 4; s++) if (side(e, s)) pill(c, b, s);
                    if (!e.ticks()) turnButton(c, b.centerX(), b.bottom + rotateGap);
                }
                c.restore();
            }
            c.restore();
            placeFloatBar(e);
        }

        private float turn(WidgetDesign.Element e) { return e.ticks() ? 0 : e.angle; }

        private float[][] corners(RectF b) {
            return new float[][] {{b.left, b.top}, {b.right, b.top}, {b.right, b.bottom}, {b.left, b.bottom}};
        }

        /** Which sides have a handle: 0 left, 1 top, 2 right, 3 bottom. */
        private boolean side(WidgetDesign.Element e, int s) {
            if (e.type == WidgetDesign.STICKER) return false;
            if (s == 0 || s == 2) return true;
            return (e.type == WidgetDesign.SHAPE && e.shape != 3) || e.type == WidgetDesign.PHOTO || e.type == WidgetDesign.DRAWING || e.boxed();
        }

        private void dot(Canvas c, float x, float y) {
            knob.setColor(0x55000000);
            c.drawCircle(x, y + Ui.dp(1), handleR + Ui.dp(1.5f), knob);
            knob.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, handleR, knob);
        }

        private void pill(Canvas c, RectF b, int s) {
            float l = Ui.dp(20), t = Ui.dp(7);
            float x = s == 0 ? b.left : s == 2 ? b.right : b.centerX();
            float y = s == 1 ? b.top : s == 3 ? b.bottom : b.centerY();
            boolean across = s == 1 || s == 3;
            RectF r = across ? new RectF(x - l / 2, y - t / 2, x + l / 2, y + t / 2) : new RectF(x - t / 2, y - l / 2, x + t / 2, y + l / 2);
            knob.setColor(0x55000000);
            c.drawRoundRect(r.left - Ui.dp(1), r.top, r.right + Ui.dp(1), r.bottom + Ui.dp(2), t, t, knob);
            knob.setColor(0xFFFFFFFF);
            c.drawRoundRect(r, t / 2, t / 2, knob);
        }

        private void turnButton(Canvas c, float x, float y) {
            float r = Ui.dp(15);
            knob.setColor(0x55000000);
            c.drawCircle(x, y + Ui.dp(1), r + Ui.dp(1.5f), knob);
            knob.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, r, knob);
            Paint a = new Paint(Paint.ANTI_ALIAS_FLAG);
            a.setStyle(Paint.Style.STROKE);
            a.setStrokeWidth(Ui.dp(1.8f));
            a.setColor(0xFF22170F);
            float q = r * 0.5f;
            c.drawArc(x - q, y - q, x + q, y + q, -60, 280, false, a);
            Path head = new Path();
            double ang = Math.toRadians(-60);
            float hx = x + (float) Math.cos(ang) * q, hy = y + (float) Math.sin(ang) * q;
            head.moveTo(hx - Ui.dp(4), hy - Ui.dp(1));
            head.lineTo(hx, hy);
            head.lineTo(hx - Ui.dp(1), hy + Ui.dp(4));
            c.drawPath(head, a);
        }

        /** Puts the little bar over the chosen thing, or under it when there is no room above. */
        private void placeFloatBar(WidgetDesign.Element e) {
            if (e == null || mode != 0 || presenting || gridShown()) {
                if (floatBar.getVisibility() != View.GONE) floatBar.setVisibility(View.GONE);
                return;
            }
            RectF b = new RectF(turnedBox(e, dw, dh));
            b.offset(ox + getLeft(), oy + getTop());
            float w = Ui.dp(FLOAT_W), h = Ui.dp(48);
            float x = Math.max(getLeft() + Ui.dp(4), Math.min(getRight() - w - Ui.dp(4), b.centerX() - w / 2));
            float y = b.top - h - Ui.dp(14);
            if (y < getTop() + Ui.dp(4)) y = Math.min(getBottom() - h - Ui.dp(4), b.bottom + rotateGap + Ui.dp(24));
            if (floatBar.getTranslationX() != x) floatBar.setTranslationX(x);
            if (floatBar.getTranslationY() != y) floatBar.setTranslationY(y);
            lockBtn.setContentDescription(e.locked ? "Unlock" : "Lock");
            if (lockBtn.getTag() == null || (boolean) lockBtn.getTag() != e.locked) {
                lockBtn.setTag(e.locked);
                floatBar.removeViewAt(0);
                lockBtn = icon(e.locked ? GlyphIcon.LOCK : GlyphIcon.UNLOCK, e.locked ? "Unlock" : "Lock", DesignEditorActivity.this::toggleLock);
                lockBtn.setTag(e.locked);
                floatBar.addView(lockBtn, 0, new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
            }
            if (floatBar.getVisibility() != View.VISIBLE) {
                floatBar.setVisibility(View.VISIBLE);
                floatBar.bringToFront();
            }
        }

        /** A point on the design, turned into the thing's own upright frame. */
        private float[] local(WidgetDesign.Element e, RectF b, float x, float y) {
            float[] pt = {x, y};
            if (turn(e) != 0) {
                Matrix m = new Matrix();
                m.setRotate(-turn(e), b.centerX(), b.centerY());
                m.mapPoints(pt);
            }
            return pt;
        }

        /** A point in the thing's upright frame, back on the design. */
        private float[] world(WidgetDesign.Element e, RectF b, float x, float y) {
            float[] pt = {x, y};
            if (turn(e) != 0) {
                Matrix m = new Matrix();
                m.setRotate(turn(e), b.centerX(), b.centerY());
                m.mapPoints(pt);
            }
            return pt;
        }

        int hit(float x, float y) {
            for (int i = design.elements.size() - 1; i >= 0; i--) {
                WidgetDesign.Element e = design.elements.get(i);
                if (e.hidden) continue;
                RectF b = WidgetDesign.box(getContext(), e, dw, dh);
                float[] pt = local(e, b, x, y);
                b.inset(-Ui.dp(6), -Ui.dp(6));
                if (b.contains(pt[0], pt[1])) return i;
            }
            return -1;
        }

        /** Which handle of the chosen thing is under a point: 2 corner, 3 side, 5 the turn button; else 0. */
        int handleAt(float x, float y) {
            WidgetDesign.Element e = chosen();
            if (e == null || e.locked) return 0;
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            float[] pt = local(e, b, x, y);
            float reach = Ui.dp(22);
            if (!e.ticks() && Math.hypot(pt[0] - b.centerX(), pt[1] - (b.bottom + rotateGap)) < reach) return 5;
            float[][] cs = corners(b);
            for (int i = 0; i < 4; i++) if (Math.hypot(pt[0] - cs[i][0], pt[1] - cs[i][1]) < reach) {
                which = i;
                return 2;
            }
            float[][] mids = {{b.left, b.centerY()}, {b.centerX(), b.top}, {b.right, b.centerY()}, {b.centerX(), b.bottom}};
            for (int s = 0; s < 4; s++) if (side(e, s) && Math.hypot(pt[0] - mids[s][0], pt[1] - mids[s][1]) < reach) {
                which = s;
                return 3;
            }
            return 0;
        }

        /** The bottom right corner handle, on screen, for the tests. */
        float[] cornerOnScreen() { return handleOnScreen(2); }

        /** A corner handle (0 top left, clockwise), on screen. */
        float[] handleOnScreen(int corner) {
            WidgetDesign.Element e = chosen();
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            float[] k = corners(b)[corner];
            float[] pt = world(e, b, k[0], k[1]);
            return new float[] {pt[0] + ox, pt[1] + oy};
        }

        /** The turn button, on screen. */
        float[] turnOnScreen() {
            WidgetDesign.Element e = chosen();
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            float[] pt = world(e, b, b.centerX(), b.bottom + rotateGap);
            return new float[] {pt[0] + ox, pt[1] + oy};
        }

        /** A side handle (0 left, 1 top, 2 right, 3 bottom), on screen. */
        float[] sideOnScreen(int s) {
            WidgetDesign.Element e = chosen();
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            float[][] mids = {{b.left, b.centerY()}, {b.centerX(), b.top}, {b.right, b.centerY()}, {b.centerX(), b.bottom}};
            float[] pt = world(e, b, mids[s][0], mids[s][1]);
            return new float[] {pt[0] + ox, pt[1] + oy};
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            place();
            float x = ev.getX() - ox, y = ev.getY() - oy;
            if (presenting) {
                if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    if (ev.getX() > getWidth() / 3f) advance();
                    else retreat();
                }
                return true;
            }
            if (drawing() && ev.getPointerCount() == 1) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        getParent().requestDisallowInterceptTouchEvent(true);
                        live = new ArrayList<>();
                        live.add(new float[] {x / dw, y / dw});
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (live == null) break;
                        for (int h = 0; h < ev.getHistorySize(); h++) live.add(new float[] {(ev.getHistoricalX(h) - ox) / dw, (ev.getHistoricalY(h) - oy) / dw});
                        live.add(new float[] {x / dw, y / dw});
                        invalidate();
                        break;
                    case MotionEvent.ACTION_UP:
                        if (live == null) break;
                        float[] pts = new float[live.size() * 2];
                        for (int i = 0; i < live.size(); i++) {
                            pts[i * 2] = live.get(i)[0];
                            pts[i * 2 + 1] = live.get(i)[1];
                        }
                        live = null;
                        addStroke(pts);
                        invalidate();
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        live = null;
                        invalidate();
                        break;
                    default:
                        break;
                }
                return true;
            }
            if (live != null) {
                live = null;
                invalidate();
            }
            if (dropper != null) {
                if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    java.util.function.IntConsumer d = dropper;
                    dropper = null;
                    int c = colourAt(x, y);
                    if (c != 0) d.accept(c | 0xFF000000);
                    else show("That is outside the page.");
                }
                return true;
            }
            if (cropping() && crop(ev, x, y)) return true;
            WidgetDesign.Element e = chosen();
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    moved = false;
                    downX = x;
                    downY = y;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    int h = handleAt(x, y);
                    if (h != 0 && e != null) {
                        mode = h;
                        RectF b = WidgetDesign.box(getContext(), e, dw, dh);
                        startW = e.w;
                        startSize = e.size;
                        startH = e.h;
                        startTurn = e.angle;
                        startCx = b.centerX();
                        startCy = b.centerY();
                        if (h == 2) {
                            float[][] cs = corners(b);
                            float[] o = world(e, b, cs[(which + 2) % 4][0], cs[(which + 2) % 4][1]);
                            float[] s = world(e, b, cs[which][0], cs[which][1]);
                            anchor[0] = o[0];
                            anchor[1] = o[1];
                            startCorner[0] = s[0];
                            startCorner[1] = s[1];
                        } else if (h == 3) {
                            // The opposite side stays where it is.
                            float[][] mids = {{b.left, b.centerY()}, {b.centerX(), b.top}, {b.right, b.centerY()}, {b.centerX(), b.bottom}};
                            float[] o = world(e, b, mids[(which + 2) % 4][0], mids[(which + 2) % 4][1]);
                            anchor[0] = o[0];
                            anchor[1] = o[1];
                        } else if (h == 5) {
                            startAngle = (float) Math.toDegrees(Math.atan2(y - startCy, x - startCx));
                        }
                        invalidate();
                        return true;
                    }
                    int i = hit(x, y);
                    if (i != selected) {
                        selected = i;
                        refreshTools();
                        refreshPanel();
                    }
                    e = chosen();
                    if (e != null && !e.locked) {
                        mode = 1;
                        grabX = e.x * dw - x;
                        grabY = e.y * dh - y;
                        if (recordPath) {
                            pathRec = new ArrayList<>();
                            pathRec.add(new float[] {e.x, e.y * dh / dw});
                        }
                    } else if (e == null && zoom > 1.001f) {
                        mode = 6;
                        startPanX = panX;
                        startPanY = panY;
                    } else {
                        mode = 0;
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    if (ev.getPointerCount() < 2) return true;
                    startSpan = span(ev);
                    startAngle = angle(ev);
                    if (e != null && !e.locked) {
                        mode = 4;
                        startW = e.w;
                        startSize = e.size;
                        startH = e.h;
                        startTurn = e.angle;
                    } else {
                        mode = 7;
                        startZoom = zoom;
                        startPanX = panX;
                        startPanY = panY;
                        startMidX = (ev.getX(0) + ev.getX(1)) / 2;
                        startMidY = (ev.getY(0) + ev.getY(1)) / 2;
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (mode == 0) return true;
                    if (Math.hypot(x - downX, y - downY) > Ui.dp(3)) moved = true;
                    guides.clear();
                    if (mode == 6) {
                        panX = startPanX + (x - downX);
                        panY = startPanY + (y - downY);
                        invalidate();
                        return true;
                    }
                    if (mode == 7 && ev.getPointerCount() >= 2) {
                        zoom = clamp(startZoom * span(ev) / Math.max(1, startSpan), 0.25f, 4f);
                        float mx = (ev.getX(0) + ev.getX(1)) / 2, my = (ev.getY(0) + ev.getY(1)) / 2;
                        panX = startPanX + mx - startMidX;
                        panY = startPanY + my - startMidY;
                        if (zoom <= 1.001f) panX = panY = 0;
                        invalidate();
                        updateZoomLabel();
                        return true;
                    }
                    if (e == null) return true;
                    if (mode == 1 && moved) {
                        e.x = (x + grabX) / dw;
                        e.y = (y + grabY) / dh;
                        if (recordPath) {
                            if (pathRec == null) pathRec = new ArrayList<>();
                            float[] last = pathRec.isEmpty() ? null : pathRec.get(pathRec.size() - 1);
                            float px = e.x, py = e.y * dh / dw;
                            if (last == null || Math.hypot(px - last[0], py - last[1]) > 0.004f) pathRec.add(new float[] {px, py});
                        } else {
                            snap(e);
                        }
                    } else if (mode == 2) {
                        // From the opposite corner, which stays put.
                        float vx = startCorner[0] - anchor[0], vy = startCorner[1] - anchor[1];
                        float s = ((x - anchor[0]) * vx + (y - anchor[1]) * vy) / Math.max(1, vx * vx + vy * vy);
                        s = scale(e, s);
                        e.x = (anchor[0] + (startCx - anchor[0]) * s) / dw;
                        e.y = (anchor[1] + (startCy - anchor[1]) * s) / dh;
                    } else if (mode == 3) {
                        double rad = Math.toRadians(turn(e) + (which == 1 || which == 3 ? 90 : 0));
                        float ux = (float) Math.cos(rad), uy = (float) Math.sin(rad);
                        float sign = which >= 2 ? 1 : -1;
                        float len = Math.max(Ui.dp(12), sign * ((x - anchor[0]) * ux + (y - anchor[1]) * uy));
                        if (which == 0 || which == 2) e.w = Math.min(3f, len / dw);
                        else e.h = Math.min(6f, len / dw);
                        e.x = (anchor[0] + sign * ux * len / 2) / dw;
                        e.y = (anchor[1] + sign * uy * len / 2) / dh;
                    } else if (mode == 5) {
                        float a = (float) Math.toDegrees(Math.atan2(y - startCy, x - startCx));
                        e.angle = straighten(startTurn + a - startAngle);
                    } else if (mode == 4 && ev.getPointerCount() >= 2) {
                        scale(e, span(ev) / Math.max(1, startSpan));
                        if (!e.ticks()) e.angle = straighten(startTurn + angle(ev) - startAngle);
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    guides.clear();
                    int was = mode;
                    mode = 0;
                    if (was == 6 || was == 7) {
                        invalidate();
                        return true;
                    }
                    if (recordPath && was == 1 && e != null && pathRec != null && pathRec.size() >= 2) {
                        float[] m = new float[pathRec.size() * 2];
                        for (int i = 0; i < pathRec.size(); i++) {
                            m[i * 2] = pathRec.get(i)[0];
                            m[i * 2 + 1] = pathRec.get(i)[1];
                        }
                        e.motion = m;
                        e.anim = WidgetDesign.AN_PATH;
                        recordPath = false;
                        pathRec = null;
                        commit();
                        refreshPanel();
                        show("Path kept. Play to see it move.");
                    } else if (moved || was >= 2) {
                        commit();
                    } else if (e != null) {
                        // A second tap on text opens it for writing.
                        long now = android.os.SystemClock.uptimeMillis();
                        if (lastTapOn == selected && now - lastTap < 400 && !e.locked) {
                            if (e.type == WidgetDesign.TEXT || e.type == WidgetDesign.STICKY) openSheet(textPage(e));
                            else if (e.type == WidgetDesign.TABLE) openPanel(tablePanel(e));
                            else if (e.type == WidgetDesign.CHART) openPanel(chartPanel(e));
                            else if (e.live()) openPanel(livePartPanel(e));
                        }
                        lastTap = now;
                        lastTapOn = selected;
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    guides.clear();
                    if (moved && mode >= 1 && mode <= 5) commit();
                    mode = 0;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        /** The colour of the page under a point, as drawn, with nothing chosen. */
        int colourAt(float x, float y) {
            if (x < 0 || y < 0 || x >= dw || y >= dh) return 0;
            int w = Math.max(1, Math.round(dw)), h = Math.max(1, Math.round(dh));
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            design.draw(getContext(), new Canvas(b), dw, dh, true);
            int c = b.getPixel(Math.min(w - 1, (int) x), Math.min(h - 1, (int) y));
            b.recycle();
            return c;
        }

        /** Scales from the start of the gesture; returns the share used, after the limits. */
        private float scale(WidgetDesign.Element e, float by) {
            by = Math.max(0.05f, Math.min(20f, by));
            float lo = Ui.dp(12) / Math.max(1, dw);
            by = Math.max(by, lo / Math.max(0.0001f, startW));
            by = Math.min(by, 3f / Math.max(0.0001f, startW));
            e.w = startW * by;
            e.size = Math.max(0.004f, startSize * by);
            e.h = Math.max(0.002f, startH * by);
            return by;
        }

        /** Lines things up with the page's middle and edges and with the other things, and shows the line. */
        private void snap(WidgetDesign.Element e) {
            float tol = Ui.dp(7);
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            float hw = b.width() / 2, hh = b.height() / 2;
            float cx = e.x * dw, cy = e.y * dh;
            ArrayList<Float> tx = new ArrayList<>(), ty = new ArrayList<>();
            tx.add(dw / 2);
            ty.add(dh / 2);
            tx.add(0f);
            tx.add(dw);
            ty.add(0f);
            ty.add(dh);
            for (WidgetDesign.Element o : design.elements) {
                if (o == e || o.hidden) continue;
                RectF ob = WidgetDesign.box(getContext(), o, dw, dh);
                tx.add(ob.centerX());
                tx.add(ob.left);
                tx.add(ob.right);
                ty.add(ob.centerY());
                ty.add(ob.top);
                ty.add(ob.bottom);
            }
            float[] offX = {0, -hw, hw}, offY = {0, -hh, hh};
            float bestX = Float.NaN, lineX = 0, distX = tol, bestY = Float.NaN, lineY = 0, distY = tol;
            for (int k = 0; k < 3; k++) {
                for (float t : tx) {
                    float d = Math.abs(cx + offX[k] - t);
                    if (d < distX) {
                        distX = d;
                        bestX = t - offX[k];
                        lineX = t;
                    }
                }
                for (float t : ty) {
                    float d = Math.abs(cy + offY[k] - t);
                    if (d < distY) {
                        distY = d;
                        bestY = t - offY[k];
                        lineY = t;
                    }
                }
            }
            if (!Float.isNaN(bestX)) {
                e.x = bestX / dw;
                guides.add(new float[] {lineX, 0, lineX, dh});
            }
            if (!Float.isNaN(bestY)) {
                e.y = bestY / dh;
                guides.add(new float[] {0, lineY, dw, lineY});
            }
            e.x = clamp(e.x, -0.5f, 1.5f);
            e.y = clamp(e.y, -0.5f, 1.5f);
        }

        private float cropX, cropY, cropPanX, cropPanY, cropZoom, cropSpan;
        private boolean cropMoved;

        /** Cropping a photo: true while its Crop panel is open. */
        boolean cropping() {
            WidgetDesign.Element e = chosen();
            return e != null && e.type == WidgetDesign.PHOTO && "Crop".equals(panelShowing());
        }

        /** One finger moves the photo inside its frame, two zoom it. Touches away from the photo do as usual. */
        private boolean crop(MotionEvent ev, float x, float y) {
            WidgetDesign.Element e = chosen();
            RectF box = WidgetDesign.box(getContext(), e, dw, dh);
            RectF win = PhotoFrames.window(e, box);
            Bitmap ph = WidgetDesign.photo(e.ref);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (handleAt(x, y) != 0 || !box.contains(x, y)) return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    cropX = x;
                    cropY = y;
                    cropPanX = e.panX;
                    cropPanY = e.panY;
                    cropZoom = e.zoom;
                    cropSpan = 0;
                    cropMoved = false;
                    mode = 20;
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (mode != 20) return false;
                    cropSpan = span(ev);
                    cropZoom = e.zoom;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (mode != 20) return false;
                    if (ev.getPointerCount() >= 2 && cropSpan > 0) {
                        e.zoom = clamp(cropZoom * span(ev) / cropSpan, 1, 5);
                    } else if (ph != null) {
                        RectF at = PhotoFrames.placed(ph, win, e.zoom, 0, 0);
                        float ox2 = (at.width() - win.width()) / 2, oy2 = (at.height() - win.height()) / 2;
                        if (ox2 > 0.5f) e.panX = clamp(cropPanX - (x - cropX) / ox2, -1, 1);
                        if (oy2 > 0.5f) e.panY = clamp(cropPanY - (y - cropY) / oy2, -1, 1);
                    }
                    cropMoved = true;
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (mode != 20) return false;
                    mode = 0;
                    if (cropMoved) {
                        commit();
                        refreshPanel();
                    }
                    return true;
                default:
                    return mode == 20;
            }
        }

        /** While cropping, the rest of the photo shows faintly outside its frame. */
        private void cropGhost(Canvas c) {
            WidgetDesign.Element e = chosen();
            Bitmap ph = WidgetDesign.photo(e.ref);
            if (ph == null) return;
            RectF box = WidgetDesign.box(getContext(), e, dw, dh);
            RectF win = PhotoFrames.window(e, box);
            RectF at = PhotoFrames.placed(ph, win, e.zoom, e.panX, e.panY);
            c.save();
            c.rotate(e.angle, box.centerX(), box.centerY());
            Paint g = new Paint(Paint.FILTER_BITMAP_FLAG);
            g.setAlpha(90);
            c.drawBitmap(ph, null, at, g);
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Ui.dp(1));
            line.setColor(0xCCFFFFFF);
            line.setPathEffect(new DashPathEffect(new float[] {Ui.dp(5), Ui.dp(4)}, 0));
            c.drawRect(at, line);
            line.setPathEffect(null);
            line.setColor(0x66FFFFFF);
            for (int k = 1; k < 3; k++) {
                c.drawLine(win.left + win.width() * k / 3, win.top, win.left + win.width() * k / 3, win.bottom, line);
                c.drawLine(win.left, win.top + win.height() * k / 3, win.right, win.top + win.height() * k / 3, line);
            }
            c.restore();
        }

        private float span(MotionEvent e) { return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); }

        private float angle(MotionEvent e) { return (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))); }

        private float straighten(float a) {
            float r = ((a % 360) + 360) % 360;
            for (int k = 0; k <= 360; k += 45) if (Math.abs(r - k) < 4) return k % 360;
            return r;
        }
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
