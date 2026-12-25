package app.voyager;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Craft: make a design of any size (a poster, a card, an A4 page, a story) or a widget.
 * Opened for widgets only (from Personalise), it is the widget maker: start from a ready-made design or your own, open it to change it, and put it
 * on the home screen. When the home screen adds a "your design" widget, this is where you choose
 * which design it shows.
 */
public class WidgetMakerActivity extends GlassActivity {
    static final int EDIT = 1;
    static final String PINNED = "app.voyager.widgets.PINNED", DESIGN = "design";
    /** Shows only widgets: the widget maker. */
    static final String WIDGETS = "widgets";

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private LinearLayout column;
    private boolean widgetsOnly;
    private boolean sideways;
    private int unit = 2;
    /** The folder being shown; null for every design. */
    String folderShown;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (choosing()) {
            // A new widget is only kept once it has a design; on Android 12 and newer a set-up widget stays anyway.
            boolean has = CustomWidget.designOf(this, widgetId) != null;
            setResult(has ? RESULT_OK : RESULT_CANCELED, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        }
        widgetsOnly = choosing() || getIntent().getBooleanExtra(WIDGETS, false);
        GlyphIcon add = circle(GlyphIcon.ADD, 0.5f, () -> {
            if (widgetsOnly) start(WidgetDesign.template(this, 0));
            else openSheet(createPage());
        });
        add.setContentDescription(widgetsOnly ? "New widget" : "Create a design");
        topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), add, null);
        title.setText(widgetsOnly ? "Craft · widgets" : "Craft");
        subtitle.setText(choosing() ? "Choose a design for this widget" : widgetsOnly ? "Design your own widgets" : "Posters, cards, pages and widgets");

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, 0, 0, Ui.dp(48));
        scroll.addView(column, new ScrollView.LayoutParams(-1, -2));
        int width = getResources().getDisplayMetrics().widthPixels;
        int pad = Ui.dp(Ui.compact(this) ? 16 : 40);
        FrameLayout.LayoutParams sp = at(Math.min(width - 2 * pad, Ui.dp(1200)), -1, Gravity.CENTER_HORIZONTAL);
        sp.topMargin = Ui.dp(100);
        root.addView(scroll, sp);
        finishLayout();
        build();
    }

    boolean choosing() { return widgetId != AppWidgetManager.INVALID_APPWIDGET_ID; }

    private void build() {
        column.removeAllViews();
        if (!widgetsOnly) {
            heading("Create a design");
            HorizontalScrollView cs = new HorizontalScrollView(this);
            cs.setHorizontalScrollBarEnabled(false);
            LinearLayout sizes = new LinearLayout(this);
            View custom = sizeCard("Custom size", "Any width and height", 1f);
            Ui.pressable(custom, 0.95f, () -> openSheet(createPage()));
            sizes.addView(custom);
            int[] popular = {1, 0, 5, 6, 7, 8};
            for (int k : popular) {
                float[] px = WidgetDesign.PAPER_PX[k];
                View card = sizeCard(WidgetDesign.PAPERS[k], dims(k), px[1] / px[0]);
                Ui.pressable(card, 0.95f, () -> create(k));
                sizes.addView(card);
            }
            cs.addView(sizes);
            column.addView(cs, new LinearLayout.LayoutParams(-1, -2));

            heading("Templates");
            HorizontalScrollView tps = new HorizontalScrollView(this);
            tps.setHorizontalScrollBarEnabled(false);
            LinearLayout trow = new LinearLayout(this);
            for (int i = 0; i < WidgetDesign.PAGE_TEMPLATES.length; i++) {
                final int which = i;
                WidgetDesign t = WidgetDesign.pageTemplate(this, i);
                View card = card(t, WidgetDesign.PAGE_TEMPLATES[i], Ui.dp(Ui.compact(this) ? 150 : 190));
                card.setContentDescription("Template: " + WidgetDesign.PAGE_TEMPLATES[i]);
                Ui.pressable(card, 0.95f, () -> start(WidgetDesign.pageTemplate(this, which)));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
                cp.rightMargin = Ui.dp(12);
                trow.addView(card, cp);
            }
            tps.addView(trow);
            column.addView(tps, new LinearLayout.LayoutParams(-1, -2));
        }
        heading(widgetsOnly ? "Start from" : "Widgets");
        HorizontalScrollView ts = new HorizontalScrollView(this);
        ts.setHorizontalScrollBarEnabled(false);
        ts.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < WidgetDesign.TEMPLATES.length; i++) {
            final int which = i;
            WidgetDesign t = WidgetDesign.template(this, i);
            View card = card(t, WidgetDesign.TEMPLATES[i], Ui.dp(Ui.compact(this) ? 150 : 190));
            Ui.pressable(card, 0.95f, () -> start(WidgetDesign.template(this, which)));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
            cp.rightMargin = Ui.dp(12);
            row.addView(card, cp);
        }
        ts.addView(row);
        column.addView(ts, new LinearLayout.LayoutParams(-1, -2));

        List<WidgetDesign> mine = WidgetDesign.all(this);
        if (widgetsOnly) mine.removeIf(d -> !d.widget);
        heading("Your designs");
        List<String> folders = WidgetDesign.folders(this);
        if (folderShown != null && !folders.contains(folderShown)) folderShown = null;
        HorizontalScrollView fs = new HorizontalScrollView(this);
        fs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        folderChip(chips, "All designs", folderShown == null, () -> {
            folderShown = null;
            build();
        });
        for (String f : folders) {
            int count = 0;
            for (WidgetDesign d : mine) if (d.folder.equals(f)) count++;
            folderChip(chips, f + "  " + count, f.equals(folderShown), () -> {
                folderShown = f;
                build();
            }).setContentDescription("Folder " + f);
        }
        folderChip(chips, "＋ New folder", false, () -> openSheet(folderNamePage(null))).setContentDescription("New folder");
        if (folderShown != null) {
            String f = folderShown;
            folderChip(chips, "Rename", false, () -> openSheet(folderNamePage(f)));
            folderChip(chips, "Delete folder", false, () -> {
                WidgetDesign.deleteFolder(this, f);
                folderShown = null;
                build();
                show("Folder deleted. Its designs are kept.");
            });
        }
        fs.addView(chips);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.bottomMargin = Ui.dp(12);
        column.addView(fs, fp);
        if (folderShown != null) {
            String f = folderShown;
            mine.removeIf(d -> !d.folder.equals(f));
        }
        if (mine.isEmpty()) {
            TextView none = text(15, 0x99FFF1E0, false);
            none.setSingleLine(false);
            none.setGravity(Gravity.START);
            none.setText(folderShown != null ? "This folder is empty. Touch and hold a design, then Move to a folder; or make one here and it goes in."
                    : widgetsOnly ? "Nothing yet. Start from one above: add text, clocks, stickers and photos, and move them where you like."
                    : "Nothing yet. Choose a size above, or start a widget from a ready-made one.");
            column.addView(none, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        WidgetStyleActivity.FlowRow grid = new WidgetStyleActivity.FlowRow(this, Ui.dp(14));
        int cardW = Ui.dp(Ui.compact(this) ? 160 : 220);
        for (WidgetDesign d : mine) {
            View card = card(d, d.name, cardW);
            Ui.pressable(card, 0.95f, () -> {
                if (choosing()) choose(d);
                else edit(d);
            });
            card.setOnLongClickListener(x -> {
                openSheet(designPage(d));
                return true;
            });
            grid.addView(card);
        }
        column.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        TextView tip = text(13, 0x80FFF1E0, false);
        tip.setSingleLine(false);
        tip.setGravity(Gravity.START);
        tip.setText(choosing() ? "Touch and hold a design to change it first." : "Touch and hold a design for more: put it on the home screen, copy or delete it.");
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = Ui.dp(14);
        column.addView(tip, tp);
    }

    private TextView folderChip(LinearLayout row, String name, boolean on, Runnable action) {
        TextView t = text(14, on ? 0xFF22170F : Ui.WHITE, on);
        t.setText(name);
        t.setPadding(Ui.dp(16), Ui.dp(9), Ui.dp(16), Ui.dp(9));
        t.setBackground(new Ui.Glass(Ui.dp(20), on ? Ui.OCHRE : Ui.GLASS));
        t.setContentDescription(name);
        Ui.pressable(t, 0.94f, action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin = Ui.dp(8);
        row.addView(t, p);
        return t;
    }

    /** Name a new folder, or a new name for one. */
    Page folderNamePage(String renaming) {
        return new Page(renaming == null ? "New folder" : "Rename folder", list -> {
            android.widget.EditText t = new android.widget.EditText(this);
            t.setText(renaming == null ? "" : renaming);
            t.setHint("Folder name");
            t.setHintTextColor(0x66FFFFFF);
            t.setSingleLine(true);
            t.setTextColor(Ui.WHITE);
            t.setTextSize(18);
            t.setBackground(new Ui.Glass(Ui.dp(16), Ui.GLASS));
            t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
            t.setContentDescription("Folder name");
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.leftMargin = p.rightMargin = Ui.dp(20);
            p.topMargin = p.bottomMargin = Ui.dp(8);
            list.addView(t, p);
            action(list, renaming == null ? "Make folder" : "Rename", () -> {
                String n = t.getText().toString().trim();
                if (renaming == null) {
                    if (!WidgetDesign.addFolder(this, n)) {
                        show(n.isEmpty() ? "Type a name." : "There is a folder of that name.");
                        return;
                    }
                } else {
                    if (n.isEmpty() || (!n.equals(renaming) && WidgetDesign.folders(this).contains(n))) {
                        show(n.isEmpty() ? "Type a name." : "There is a folder of that name.");
                        return;
                    }
                    WidgetDesign.renameFolder(this, renaming, n);
                }
                folderShown = n;
                closeSheet();
                build();
            });
        });
    }

    /** A size to start from: an empty page of its shape. */
    private View sizeCard(String name, String about, float aspect) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Ui.dp(10), Ui.dp(12), Ui.dp(10), Ui.dp(10));
        card.setBackground(new Ui.Glass(Ui.dp(22), Ui.GLASS));
        int box = Ui.dp(Ui.compact(this) ? 84 : 104);
        FrameLayout holder = new FrameLayout(this);
        View page = new View(this);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(0xFFF6F1EA);
        d.setCornerRadius(Ui.dp(3));
        page.setBackground(d);
        int ph = aspect >= 1 ? box : Math.round(box * aspect), pw = aspect >= 1 ? Math.round(box / aspect) : box;
        holder.addView(page, at(pw, ph, Gravity.CENTER));
        if (name.equals("Custom size")) {
            GlyphIcon plus = new GlyphIcon(this, GlyphIcon.ADD, false, 0.5f);
            plus.setColor(0xFF22170F);
            holder.addView(plus, at(Ui.dp(36), Ui.dp(36), Gravity.CENTER));
        }
        card.addView(holder, new LinearLayout.LayoutParams(box, box));
        TextView t = text(14, Ui.WHITE, true);
        t.setText(name);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Ui.dp(8);
        card.addView(t, tp);
        TextView a = text(11, 0x99FFF1E0, false);
        a.setText(about);
        card.addView(a, new LinearLayout.LayoutParams(-2, -2));
        card.setContentDescription(name);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(box + Ui.dp(64), -2);
        p.rightMargin = Ui.dp(12);
        card.setLayoutParams(p);
        return card;
    }

    private static String dims(int paper) {
        float[] px = WidgetDesign.PAPER_PX[paper];
        int u = WidgetDesign.PAPER_UNIT[paper];
        float per = WidgetDesign.PER_PX[u];
        return DesignEditorActivity.fmt(px[0] * per) + " × " + DesignEditorActivity.fmt(px[1] * per) + " " + WidgetDesign.UNITS[u];
    }

    /** A new page design in a popular size, upright or sideways. */
    void create(int paper) {
        float[] px = WidgetDesign.PAPER_PX[paper];
        boolean turn = sideways;
        WidgetDesign d = WidgetDesign.page(turn ? px[1] : px[0], turn ? px[0] : px[1], WidgetDesign.PAPER_UNIT[paper]);
        d.name = WidgetDesign.PAPERS[paper];
        start(d);
    }

    /** Create a design: a size of your own, a popular one, or a widget. */
    Page createPage() {
        return new Page("Create a design", list -> {
            TextView l = label("Custom size", Ui.OCHRE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.leftMargin = Ui.dp(24);
            lp.topMargin = Ui.dp(4);
            list.addView(l, lp);
            LinearLayout row = new LinearLayout(this);
            row.setPadding(Ui.dp(20), Ui.dp(6), Ui.dp(20), Ui.dp(6));
            android.widget.EditText w = number(row, "Width", unit == 0 ? "1080" : unit == 1 ? "8" : unit == 2 ? "210" : "21");
            android.widget.EditText h = number(row, "Height", unit == 0 ? "1350" : unit == 1 ? "10" : unit == 2 ? "297" : "29.7");
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
            row(list, "Unit", WidgetDesign.UNITS[unit], () -> push(new Page("Unit", l2 -> {
                String[] names = {"Pixels (px)", "Inches (in)", "Millimetres (mm)", "Centimetres (cm)"};
                for (int i = 0; i < names.length; i++) {
                    final int u = i;
                    choice(l2, names[i], unit == i, () -> {
                        unit = u;
                        refreshSheet();
                    });
                }
            })));
            action(list, "Create a design of this size", () -> {
                float fw = num(w), fh = num(h);
                if (fw <= 0 || fh <= 0) {
                    show("Type a width and a height.");
                    return;
                }
                float per = WidgetDesign.PER_PX[unit];
                WidgetDesign d = WidgetDesign.page(fw / per, fh / per, unit);
                closeSheet();
                start(d);
            });
            TextView pop = label("Popular sizes", Ui.OCHRE);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.leftMargin = Ui.dp(24);
            pp.topMargin = Ui.dp(16);
            list.addView(pop, pp);
            toggle(list, "Sideways (landscape)", sideways, on -> {
                sideways = on;
                refreshSheet();
            });
            for (int i = 0; i < WidgetDesign.PAPERS.length; i++) {
                final int k = i;
                row(list, WidgetDesign.PAPERS[i], dims(i), () -> {
                    closeSheet();
                    create(k);
                });
            }
            TextView wl = label("Widgets", Ui.OCHRE);
            LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1, -2);
            wp.leftMargin = Ui.dp(24);
            wp.topMargin = Ui.dp(16);
            list.addView(wl, wp);
            for (int i = 0; i < WidgetDesign.SIZES.length; i++) {
                final int k = i;
                row(list, WidgetDesign.SIZES[i] + " widget", "", () -> {
                    WidgetDesign d = WidgetDesign.template(this, 0);
                    d.sizeKind = k;
                    closeSheet();
                    start(d);
                });
            }
        });
    }

    private android.widget.EditText number(LinearLayout row, String name, String value) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView l = text(12, 0x99FFF1E0, false);
        l.setGravity(Gravity.START);
        l.setText(name);
        col.addView(l);
        android.widget.EditText t = new android.widget.EditText(this);
        t.setText(value);
        t.setSelectAllOnFocus(true);
        t.setSingleLine(true);
        t.setTextColor(Ui.WHITE);
        t.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        t.setBackground(new Ui.Glass(Ui.dp(12), Ui.GLASS));
        t.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
        t.setContentDescription(name);
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.leftMargin = p.rightMargin = Ui.dp(4);
        row.addView(col, p);
        return t;
    }

    private static float num(android.widget.EditText t) {
        try {
            return Float.parseFloat(t.getText().toString().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void heading(String s) {
        TextView h = text(13, Ui.OCHRE, true);
        h.setGravity(Gravity.START);
        h.setText(s.toUpperCase(java.util.Locale.getDefault()));
        h.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(column.getChildCount() == 0 ? 8 : 26);
        p.bottomMargin = Ui.dp(10);
        column.addView(h, p);
    }

    /** A design as a card: its picture over a wallpaper-ish glass, and its name. */
    private View card(WidgetDesign d, String name, int w) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
        card.setBackground(new Ui.Glass(Ui.dp(22), Ui.GLASS));
        int inner = w - Ui.dp(20);
        FrameLayout box = new FrameLayout(this);
        ImageView pic = new ImageView(this);
        float aspect = d.aspect();
        int pw = Math.min(inner, Math.round(inner * 0.9f / aspect));
        Bitmap b = d.thumbnail(this, Math.max(1, pw));
        pic.setImageBitmap(b);
        box.addView(pic, at(b.getWidth(), b.getHeight(), Gravity.CENTER));
        card.addView(box, new LinearLayout.LayoutParams(inner, Math.round(inner * 0.9f)));
        TextView t = text(14, Ui.WHITE, false);
        t.setText(name);
        t.setMaxWidth(inner);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Ui.dp(8);
        card.addView(t, tp);
        card.setContentDescription(name);
        card.setLayoutParams(new LinearLayout.LayoutParams(w, -2));
        return card;
    }

    private Page designPage(WidgetDesign d) {
        return new Page(d.name, list -> {
            if (choosing()) action(list, "Use for this widget", () -> choose(d));
            action(list, "Change it", () -> {
                closeSheet();
                edit(d);
            });
            AppWidgetManager m = AppWidgetManager.getInstance(this);
            if (!choosing() && d.widget && m != null && m.isRequestPinAppWidgetSupported()) action(list, "Put it on the home screen", () -> {
                closeSheet();
                pin(d);
            });
            row(list, "Move to a folder", d.folder.isEmpty() ? "None" : d.folder, () -> push(new Page("Move to a folder", l2 -> {
                choice(l2, "No folder", d.folder.isEmpty(), () -> moveTo(d, ""));
                for (String f : WidgetDesign.folders(this)) choice(l2, f, d.folder.equals(f), () -> moveTo(d, f));
            })));
            action(list, "Make a copy", () -> {
                WidgetDesign copy = d.copy();
                copy.id = java.util.UUID.randomUUID().toString();
                copy.name = d.name + " copy";
                copy.save(this);
                closeSheet();
                build();
            });
            danger(list, "Delete", () -> {
                d.delete(this);
                closeSheet();
                build();
                show("Deleted. Widgets that showed it now ask for a design.");
            });
        });
    }

    /** Asks the home screen to add a widget showing this design. */
    void pin(WidgetDesign d) {
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        // A slim design goes in a widget one row high; others in the usual one.
        Class<?> kind = d.sizeKind == 2 ? SlimWidget.class : CustomWidget.class;
        Intent done = new Intent(this, CustomWidget.class).setAction(PINNED).putExtra(DESIGN, d.id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent callback = PendingIntent.getBroadcast(this, d.id.hashCode(), done, flags);
        if (!m.requestPinAppWidget(new ComponentName(this, kind), null, callback)) {
            show("Your home screen did not take it. Add \"Voyager: your design\" from its widget list.");
        }
    }

    void moveTo(WidgetDesign d, String folder) {
        d.folder = folder;
        d.saveQuietly(this);
        closeSheet();
        build();
        show(folder.isEmpty() ? "Out of its folder" : "Moved to " + folder);
    }

    private void start(WidgetDesign d) {
        if (folderShown != null && d.folder.isEmpty()) d.folder = folderShown;
        d.save(this);
        edit(d);
    }

    private void edit(WidgetDesign d) {
        startActivityForResult(new Intent(this, DesignEditorActivity.class).putExtra(DesignEditorActivity.DESIGN, d.id), EDIT);
    }

    void choose(WidgetDesign d) {
        CustomWidget.assign(this, widgetId, d.id);
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        finish();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EDIT) return;
        if (choosing() && result == RESULT_OK && data != null) {
            WidgetDesign d = WidgetDesign.load(this, data.getStringExtra(DesignEditorActivity.DESIGN));
            if (d != null) {
                choose(d);
                return;
            }
        }
        build();
    }
}
