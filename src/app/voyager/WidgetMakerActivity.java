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
 * The widget maker: start from a ready-made design or your own, open it to change it, and put it
 * on the home screen. When the home screen adds a "your design" widget, this is where you choose
 * which design it shows.
 */
public class WidgetMakerActivity extends GlassActivity {
    static final int EDIT = 1;
    static final String PINNED = "app.voyager.widgets.PINNED", DESIGN = "design";

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private LinearLayout column;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (choosing()) {
            // A new widget is only kept once it has a design; on Android 12 and newer a set-up widget stays anyway.
            boolean has = CustomWidget.designOf(this, widgetId) != null;
            setResult(has ? RESULT_OK : RESULT_CANCELED, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        }
        topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), circle(GlyphIcon.ADD, 0.5f, () -> start(WidgetDesign.template(this, 0))), null);
        title.setText("Widget maker");
        subtitle.setText(choosing() ? "Choose a design for this widget" : "Design your own widgets");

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
        heading("Start from");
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
        heading("Your designs");
        if (mine.isEmpty()) {
            TextView none = text(15, 0x99FFF1E0, false);
            none.setSingleLine(false);
            none.setGravity(Gravity.START);
            none.setText("Nothing yet. Start from one above: add text, clocks, stickers and photos, and move them where you like.");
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
            if (!choosing() && m != null && m.isRequestPinAppWidgetSupported()) action(list, "Put it on the home screen", () -> {
                closeSheet();
                pin(d);
            });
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
        Intent done = new Intent(this, CustomWidget.class).setAction(PINNED).putExtra(DESIGN, d.id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent callback = PendingIntent.getBroadcast(this, d.id.hashCode(), done, flags);
        if (!m.requestPinAppWidget(new ComponentName(this, CustomWidget.class), null, callback)) {
            show("Your home screen did not take it. Add \"Voyager: your design\" from its widget list.");
        }
    }

    private void start(WidgetDesign d) {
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
