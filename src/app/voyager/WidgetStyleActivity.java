package app.voyager;

import android.app.Activity;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Choose how one widget looks, and see it as you go: colour, how see-through it is, a texture,
 * effects, the text colour and stickers that you drag, pinch and turn on the widget itself.
 * Opens when a widget is added or set up again, and from Personalise.
 */
public class WidgetStyleActivity extends GlassActivity {
    static final int PICK_STICKER = 1, PICK_PHOTO = 2;

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private Widgets.Provider provider;
    private String kind = "Widget";
    private WidgetStyle style;
    private WidgetStyle original;
    private int wDp = 300, hDp = 240;

    private FrameLayout preview;
    private AppWidgetHostView host;
    private Stage stage;
    private LinearLayout controls;
    private final Runnable pushToHome = this::pushToHome;

    /** The name each widget has in the launcher's list. */
    static String nameOf(Class<?> k) {
        if (k == AgendaWidget.class) return "Agenda";
        if (k == MonthWidget.class) return "Month";
        if (k == NotesWidget.class) return "Notes";
        if (k == FilesWidget.class) return "Files";
        return "Widget";
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        widgetId = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        // The widget is kept whatever happens here: the look can be changed later too.
        setResult(Activity.RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        AppWidgetProviderInfo info = widgetId == AppWidgetManager.INVALID_APPWIDGET_ID ? null : m.getAppWidgetInfo(widgetId);
        if (info != null) {
            try {
                Class<?> k = Class.forName(info.provider.getClassName());
                if (Widgets.Provider.class.isAssignableFrom(k)) {
                    provider = (Widgets.Provider) k.getDeclaredConstructor().newInstance();
                    kind = nameOf(k);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                Ui.warn("Widget kind unknown", e);
            }
            Bundle o = m.getAppWidgetOptions(widgetId);
            if (o != null) {
                int w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0), h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
                if (w > 0) wDp = w;
                if (h > 0) hDp = h;
            }
            if (o == null || o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) <= 0) {
                float d = getResources().getDisplayMetrics().density;
                wDp = Math.max(Math.round(info.minWidth / d), 280);
                hDp = Math.max(Math.round(info.minHeight / d), 220);
            }
        }
        if (provider == null && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            // Some home screens answer late: find the widget among Voyager's own.
            for (Class<? extends Widgets.Provider> k : Widgets.ALL) {
                int[] ids = m.getAppWidgetIds(new ComponentName(this, k));
                if (ids != null) for (int id : ids) if (id == widgetId) {
                    try {
                        provider = k.getDeclaredConstructor().newInstance();
                        kind = nameOf(k);
                    } catch (ReflectiveOperationException e) {
                        Ui.warn("Widget kind unknown", e);
                    }
                }
            }
        }
        if (provider == null) {
            android.widget.Toast.makeText(this, "That widget is no longer on the home screen.", android.widget.Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        style = WidgetStyle.load(this, widgetId);
        original = style.copy();

        topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), circle(GlyphIcon.CHECK, 0.5f, this::finish), null);
        title.setText(kind + " widget");
        subtitle.setText("Its look: changes show on your home screen");

        int width = getResources().getDisplayMetrics().widthPixels, height = getResources().getDisplayMetrics().heightPixels;
        boolean wide = width > height && width >= Ui.dp(700);
        int pad = Ui.dp(Ui.compact(this) ? 16 : 32);

        preview = new FrameLayout(this);
        preview.setClipChildren(false);
        host = new AppWidgetHostView(this);
        stage = new Stage(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(0, Ui.dp(4), 0, Ui.dp(48));
        scroll.addView(controls, new ScrollView.LayoutParams(-1, -2));

        int top = Ui.dp(96);
        if (wide) {
            int half = (width - 3 * pad) / 2;
            FrameLayout.LayoutParams pp = at(half, height - top - pad, Gravity.START | Gravity.TOP);
            pp.leftMargin = pad;
            pp.topMargin = top;
            root.addView(preview, pp);
            FrameLayout.LayoutParams sp = at(Math.min(half, Ui.dp(620)), -1, Gravity.END | Gravity.TOP);
            sp.rightMargin = pad;
            sp.topMargin = top;
            root.addView(scroll, sp);
        } else {
            int ph = Math.round(height * 0.36f);
            FrameLayout.LayoutParams pp = at(-1, ph, Gravity.TOP);
            pp.topMargin = top;
            pp.leftMargin = pp.rightMargin = pad;
            root.addView(preview, pp);
            FrameLayout.LayoutParams sp = at(Math.min(width - 2 * pad, Ui.dp(620)), -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            sp.topMargin = top + ph + Ui.dp(12);
            root.addView(scroll, sp);
        }
        preview.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) v.post(this::placeWidget);
        });
        buildControls();
        finishLayout();
        render();
    }

    // ---------------------------------------------------------------- the preview

    /** The widget at its size on the home screen, shrunk if it must be to fit. */
    private void placeWidget() {
        float d = getResources().getDisplayMetrics().density;
        int w = Math.round(wDp * d), h = Math.round(hDp * d);
        int roomW = preview.getWidth(), roomH = preview.getHeight();
        if (roomW <= 0 || roomH <= 0) return;
        // On a big screen it is shown larger, so stickers are easier to place.
        float s = Math.min(Ui.compact(this) ? 1f : 1.6f, Math.min(roomW * 0.92f / w, roomH * 0.92f / h));
        if (host.getParent() == null) {
            preview.addView(host, at(w, h, Gravity.CENTER));
            preview.addView(stage, at(w, h, Gravity.CENTER));
        } else {
            host.setLayoutParams(at(w, h, Gravity.CENTER));
            stage.setLayoutParams(at(w, h, Gravity.CENTER));
        }
        for (View v : new View[] {host, stage}) {
            v.setScaleX(s);
            v.setScaleY(s);
        }
    }

    /** Draws the widget with the look so far. Stickers are drawn by the stage, where they can be moved. */
    private void render() {
        WidgetStyle shown = style.copy();
        shown.stickers.clear();
        Widgets.preview = shown;
        Widgets.previewId = widgetId;
        try {
            RemoteViews v = provider.build(this, AppWidgetManager.getInstance(this), widgetId);
            host.removeAllViews();
            View drawn = v.apply(this, host);
            host.addView(drawn, new FrameLayout.LayoutParams(-1, -1));
        } catch (RuntimeException e) {
            Ui.warn("Widget preview failed", e);
        } finally {
            Widgets.preview = null;
        }
        stage.invalidate();
        if (preview.getWidth() > 0 && host.getParent() == null) placeWidget();
    }

    /** Something changed: keep it, redraw here, and soon on the home screen. */
    void changed() {
        style.save(this, widgetId);
        render();
        handler.removeCallbacks(pushToHome);
        handler.postDelayed(pushToHome, 400);
    }

    private void pushToHome() {
        provider.onUpdate(this, AppWidgetManager.getInstance(this), new int[] {widgetId});
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (style != null) {
            handler.removeCallbacks(pushToHome);
            pushToHome();
        }
    }

    // ---------------------------------------------------------------- the choices

    private void buildControls() {
        controls.removeAllViews();

        heading("Colour");
        HorizontalScrollView cs = new HorizontalScrollView(this);
        cs.setHorizontalScrollBarEnabled(false);
        LinearLayout colours = new LinearLayout(this);
        colours.setGravity(Gravity.CENTER_VERTICAL);
        for (int c : WidgetStyle.COLORS) {
            View sw = swatch(c, c == style.color && style.texture != WidgetStyle.PHOTO);
            sw.setContentDescription(String.format("Colour #%06X", c & 0xFFFFFF));
            Ui.pressable(sw, 0.9f, () -> {
                style.color = c;
                if (style.texture == WidgetStyle.PHOTO) style.texture = WidgetStyle.SMOOTH;
                changed();
                buildControls();
            });
            colours.addView(sw, swatchParams());
        }
        TextView more = chip("Any colour…", false);
        Ui.pressable(more, 0.94f, () -> openSheet(colourPage("Widget colour", style.color, c -> style.color = c)));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
        mp.leftMargin = Ui.dp(6);
        colours.addView(more, mp);
        cs.addView(colours);
        controls.addView(cs, new LinearLayout.LayoutParams(-1, Ui.dp(60)));

        heading("See-through");
        LinearLayout seeRow = new LinearLayout(this);
        seeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView clear = text(13, 0x99FFF1E0, false);
        clear.setText("Clear");
        seeRow.addView(clear);
        LineSeekBar see = new LineSeekBar(this);
        see.setFraction(style.opacity / 100f);
        see.setContentDescription("How solid the widget is");
        see.setListener(new LineSeekBar.Listener() {
            public void onScrub(float f) {
                style.opacity = Math.round(f * 100);
                render();
            }
            public void onSeek(float f) {
                style.opacity = Math.round(f * 100);
                changed();
            }
        });
        LinearLayout.LayoutParams sbp = new LinearLayout.LayoutParams(0, Ui.dp(48), 1);
        sbp.leftMargin = sbp.rightMargin = Ui.dp(12);
        seeRow.addView(see, sbp);
        TextView solid = text(13, 0x99FFF1E0, false);
        solid.setText("Solid");
        seeRow.addView(solid);
        controls.addView(seeRow, new LinearLayout.LayoutParams(-1, -2));

        heading("Texture");
        HorizontalScrollView ts = new HorizontalScrollView(this);
        ts.setHorizontalScrollBarEnabled(false);
        LinearLayout textures = new LinearLayout(this);
        for (int i = 0; i < WidgetStyle.TEXTURES.length; i++) {
            final int t = i;
            textures.addView(textureTile(t), new LinearLayout.LayoutParams(Ui.dp(84), -2));
        }
        ts.addView(textures);
        controls.addView(ts, new LinearLayout.LayoutParams(-1, -2));

        heading("Effects");
        controls.addView(wrap(effectChips()), new LinearLayout.LayoutParams(-1, -2));

        heading("Text");
        List<View> inks = new ArrayList<>();
        for (int i = 0; i < WidgetStyle.INKS.length; i++) {
            final int k = i;
            TextView c = chip(WidgetStyle.INKS[i], style.ink == i);
            Ui.pressable(c, 0.94f, () -> {
                style.ink = k;
                changed();
                buildControls();
            });
            inks.add(c);
        }
        TextView accent = chip(style.accent == 0 ? "Accent: Voyager's" : "Accent: your own", style.accent != 0);
        Ui.pressable(accent, 0.94f, () -> openSheet(colourPage("Accent on this widget", style.accent != 0 ? style.accent : Theme.accent,
                c -> style.accent = c)));
        inks.add(accent);
        controls.addView(wrap(inks), new LinearLayout.LayoutParams(-1, -2));

        heading("Stickers");
        List<View> st = new ArrayList<>();
        TextView add = chip("＋ Add a sticker", true);
        Ui.pressable(add, 0.94f, this::pickSticker);
        st.add(add);
        if (stage.selected >= 0) {
            TextView remove = chip("Remove this one", false);
            Ui.pressable(remove, 0.94f, stage::removeSelected);
            st.add(remove);
            TextView front = chip("Bring to front", false);
            Ui.pressable(front, 0.94f, stage::toFront);
            st.add(front);
        }
        if (!style.stickers.isEmpty()) {
            TextView all = chip("Remove all", false);
            Ui.pressable(all, 0.94f, () -> {
                style.stickers.clear();
                stage.selected = -1;
                changed();
                buildControls();
            });
            st.add(all);
        }
        controls.addView(wrap(st), new LinearLayout.LayoutParams(-1, -2));
        TextView hint = text(13, 0x80FFF1E0, false);
        hint.setSingleLine(false);
        hint.setGravity(Gravity.START);
        hint.setText(style.stickers.isEmpty() ? "Put stickers on the widget, then drag, pinch and turn them right on it."
                : "Drag a sticker to move it. Pinch, or drag its round handle, to resize and turn it.");
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = Ui.dp(6);
        hp.leftMargin = Ui.dp(4);
        controls.addView(hint, hp);

        heading("More");
        List<View> more2 = new ArrayList<>();
        TextView everywhere = chip("Use this look on all widgets", false);
        Ui.pressable(everywhere, 0.94f, this::useEverywhere);
        more2.add(everywhere);
        TextView undoAll = chip("Undo my changes", false);
        Ui.pressable(undoAll, 0.94f, () -> {
            style = original.copy();
            stage.selected = -1;
            changed();
            buildControls();
        });
        more2.add(undoAll);
        TextView reset = chip("Back to the original look", false);
        Ui.pressable(reset, 0.94f, () -> {
            style = new WidgetStyle();
            stage.selected = -1;
            changed();
            buildControls();
        });
        more2.add(reset);
        controls.addView(wrap(more2), new LinearLayout.LayoutParams(-1, -2));
    }

    private void heading(String s) {
        TextView h = text(13, Ui.OCHRE, true);
        h.setGravity(Gravity.START);
        h.setText(s.toUpperCase(java.util.Locale.getDefault()));
        h.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(controls.getChildCount() == 0 ? 4 : 20);
        p.bottomMargin = Ui.dp(6);
        p.leftMargin = Ui.dp(4);
        controls.addView(h, p);
    }

    private TextView chip(String s, boolean on) {
        TextView t = text(14, on ? 0xFF22170F : Ui.WHITE, on);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        t.setBackground(new Ui.Glass(-1, on ? Ui.OCHRE : Ui.GLASS));
        t.setSelected(on);
        return t;
    }

    /** Chips that flow onto as many lines as they need. */
    private View wrap(List<View> chips) {
        FlowRow row = new FlowRow(this, Ui.dp(8));
        for (View v : chips) row.addView(v);
        return row;
    }

    private List<View> effectChips() {
        List<View> out = new ArrayList<>();
        for (int i = 0; i < WidgetStyle.EFFECTS.length; i++) {
            final int bit = 1 << i;
            TextView c = chip(WidgetStyle.EFFECTS[i], (style.effects & bit) != 0);
            Ui.pressable(c, 0.94f, () -> {
                style.turn(bit, (style.effects & bit) == 0);
                changed();
                buildControls();
            });
            out.add(c);
        }
        return out;
    }

    private View textureTile(int t) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView pic = new ImageView(this);
        WidgetStyle look = style.copy();
        look.stickers.clear();
        look.texture = t;
        look.opacity = Math.max(look.opacity, 80);
        int s = Ui.dp(64);
        if (t == WidgetStyle.PHOTO && look.photo == null) {
            GlyphIcon g = new GlyphIcon(this, GlyphIcon.PHOTO, false, 0.5f);
            g.setBackground(new Ui.Glass(Ui.dp(16), Ui.GLASS));
            tile.addView(g, new LinearLayout.LayoutParams(s, s));
        } else {
            pic.setImageBitmap(look.background(this, s, s, Ui.dp(16)));
            tile.addView(pic, new LinearLayout.LayoutParams(s, s));
        }
        boolean on = style.texture == t;
        if (on) {
            android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
            ring.setCornerRadius(Ui.dp(18));
            ring.setStroke(Ui.dp(3), Ui.OCHRE);
            tile.getChildAt(0).setForeground(ring);
        }
        TextView name = text(12, on ? Ui.OCHRE : 0xB3FFF1E0, on);
        name.setText(WidgetStyle.TEXTURES[t]);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
        np.topMargin = Ui.dp(4);
        tile.addView(name, np);
        tile.setContentDescription(WidgetStyle.TEXTURES[t] + (on ? ", chosen" : ""));
        Ui.pressable(tile, 0.94f, () -> {
            if (t == WidgetStyle.PHOTO) {
                pickPhoto();
                return;
            }
            style.texture = t;
            changed();
            buildControls();
        });
        return tile;
    }

    private View swatch(int color, boolean on) {
        View v = new View(this);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        d.setStroke(on ? Ui.dp(3) : Ui.dp(1), on ? Ui.OCHRE : 0x40FFFFFF);
        v.setBackground(d);
        return v;
    }

    private LinearLayout.LayoutParams swatchParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42));
        p.rightMargin = Ui.dp(10);
        return p;
    }

    private Page colourPage(String name, int start, java.util.function.IntConsumer set) {
        return new Page(name, list -> {
            ColorPicker picker = new ColorPicker(this, start, false);
            picker.setListener(c -> {
                set.accept(c);
                if (style.texture == WidgetStyle.PHOTO && name.startsWith("Widget")) style.texture = WidgetStyle.SMOOTH;
                handler.removeCallbacks(changedSoon);
                handler.postDelayed(changedSoon, 120);
            });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.leftMargin = pp.rightMargin = Ui.dp(20);
            pp.topMargin = Ui.dp(8);
            pp.bottomMargin = Ui.dp(12);
            list.addView(picker, pp);
            if (name.startsWith("Accent")) action(list, "Use Voyager's accent", () -> {
                style.accent = 0;
                changed();
                buildControls();
                closeSheet();
            });
        });
    }

    private final Runnable changedSoon = () -> {
        changed();
        buildControls();
    };

    private void useEverywhere() {
        AppWidgetManager m = AppWidgetManager.getInstance(this);
        int n = 0;
        for (Class<? extends Widgets.Provider> k : Widgets.ALL) {
            int[] ids = m.getAppWidgetIds(new ComponentName(this, k));
            if (ids == null) continue;
            for (int id : ids) {
                if (id == widgetId) continue;
                WidgetStyle copy = style.copy();
                if (copy.photo != null) {
                    // Each widget keeps its own copy of the photo, so removing one leaves the rest.
                    File to = new File(WidgetStyle.photoDir(this), "widget-" + id + ".jpg");
                    try {
                        java.nio.file.Files.copy(new File(copy.photo).toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        copy.photo = to.getPath();
                    } catch (java.io.IOException | RuntimeException e) {
                        copy.photo = null;
                        copy.texture = WidgetStyle.SMOOTH;
                    }
                }
                copy.save(this, id);
                n++;
            }
        }
        Widgets.refreshAll(this);
        show(n == 0 ? "This is your only Voyager widget for now." : n == 1 ? "One more widget has this look now." : n + " more widgets have this look now.");
    }

    // ---------------------------------------------------------------- stickers and photos

    private void pickSticker() {
        startActivityForResult(new Intent(this, StickerPickerActivity.class), PICK_STICKER);
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, PICK_PHOTO);
        } catch (android.content.ActivityNotFoundException e) {
            show("No app here can pick a photo.");
        }
    }

    /** Puts a sticker in the middle of the widget, selected, ready to be moved. */
    void addSticker(String id) {
        float spread = (style.stickers.size() % 5) * 0.06f;
        style.stickers.add(new WidgetStyle.Placed(id, 0.72f - spread, 0.30f + spread, 0.36f, -8 + style.stickers.size() * 9 % 24));
        stage.selected = style.stickers.size() - 1;
        changed();
        buildControls();
    }

    /** Uses a photo as the widget's background, kept small. */
    void setPhoto(Bitmap pic) {
        File to = new File(WidgetStyle.photoDir(this), "widget-" + widgetId + ".jpg");
        try (FileOutputStream out = new FileOutputStream(to)) {
            pic.compress(Bitmap.CompressFormat.JPEG, 88, out);
        } catch (java.io.IOException e) {
            show("The photo could not be kept.");
            return;
        }
        style.photo = to.getPath();
        style.texture = WidgetStyle.PHOTO;
        if (style.opacity < 60) style.opacity = 100;
        changed();
        buildControls();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_STICKER) {
            String id = data.getStringExtra(StickerPickerActivity.RESULT);
            if (id != null) addSticker(id);
        } else if (request == PICK_PHOTO && data.getData() != null) {
            Uri u = data.getData();
            try {
                Bitmap pic = Images.decode(this, u, 1000);
                if (pic != null) setPhoto(pic);
            } catch (java.io.IOException | RuntimeException e) {
                show("That photo could not be opened.");
            }
        }
    }

    // ---------------------------------------------------------------- for the tests

    WidgetStyle styleForTest() { return style; }

    View previewForTest() { return host; }

    int selectedForTest() { return stage.selected; }

    Stage stageForTest() { return stage; }

    // ---------------------------------------------------------------- the stage

    /**
     * Stickers over the preview, moved the way design apps move things: drag one to move it,
     * pinch to resize and turn, or drag the round handle at its corner. It snaps to the middle.
     */
    final class Stage extends View {
        int selected = -1;
        private final Paint pic = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float handleR = Ui.dp(13);
        private boolean guideX, guideY;
        // The gesture.
        private int mode;      // 0 none, 1 move, 2 handle, 3 pinch
        private float lastX, lastY, startSpan, startAngle, startSize, startTurn, grabDX, grabDY;
        private boolean moved;

        Stage(Context c) {
            super(c);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(Ui.dp(1.5f));
            frame.setColor(0xFFFFFFFF);
            frame.setPathEffect(new DashPathEffect(new float[] {Ui.dp(5), Ui.dp(4)}, 0));
            handle.setColor(0xFFFFFFFF);
            guide.setColor(0xCCE3A857);
            guide.setStrokeWidth(Ui.dp(1));
            setContentDescription("Stickers on the widget");
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            style.drawStickers(getContext(), c, w, h);
            if (guideX) c.drawLine(w / 2f, 0, w / 2f, h, guide);
            if (guideY) c.drawLine(0, h / 2f, w, h / 2f, guide);
            if (selected < 0 || selected >= style.stickers.size()) return;
            WidgetStyle.Placed p = style.stickers.get(selected);
            RectF b = WidgetStyle.bounds(getContext(), p, w, h);
            b.inset(-Ui.dp(4), -Ui.dp(4));
            c.save();
            c.rotate(p.angle, p.x * w, p.y * h);
            c.drawRect(b, frame);
            handle.setColor(0x66000000);
            c.drawCircle(b.right, b.bottom, handleR + Ui.dp(1.5f), handle);
            handle.setColor(0xFFFFFFFF);
            c.drawCircle(b.right, b.bottom, handleR, handle);
            handle.setColor(Ui.OCHRE);
            c.drawCircle(b.right, b.bottom, handleR * 0.42f, handle);
            c.restore();
        }

        /** Where the handle of the chosen sticker is, on screen. */
        float[] handleAt() {
            WidgetStyle.Placed p = style.stickers.get(selected);
            RectF b = WidgetStyle.bounds(getContext(), p, getWidth(), getHeight());
            b.inset(-Ui.dp(4), -Ui.dp(4));
            float[] pt = {b.right, b.bottom};
            Matrix m = new Matrix();
            m.setRotate(p.angle, p.x * getWidth(), p.y * getHeight());
            m.mapPoints(pt);
            return pt;
        }

        /** The top sticker under a point, or -1. */
        int hit(float x, float y) {
            for (int i = style.stickers.size() - 1; i >= 0; i--) {
                WidgetStyle.Placed p = style.stickers.get(i);
                float[] pt = {x, y};
                Matrix m = new Matrix();
                m.setRotate(-p.angle, p.x * getWidth(), p.y * getHeight());
                m.mapPoints(pt);
                RectF b = WidgetStyle.bounds(getContext(), p, getWidth(), getHeight());
                b.inset(-Ui.dp(6), -Ui.dp(6));
                if (b.contains(pt[0], pt[1])) return i;
            }
            return -1;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int w = getWidth(), h = getHeight();
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    moved = false;
                    mode = 0;
                    if (selected >= 0 && selected < style.stickers.size()) {
                        float[] hp = handleAt();
                        if (Math.hypot(x - hp[0], y - hp[1]) < handleR * 1.9f) {
                            WidgetStyle.Placed p = style.stickers.get(selected);
                            mode = 2;
                            startSpan = (float) Math.hypot(x - p.x * w, y - p.y * h);
                            startAngle = (float) Math.toDegrees(Math.atan2(y - p.y * h, x - p.x * w));
                            startSize = p.size;
                            startTurn = p.angle;
                            getParent().requestDisallowInterceptTouchEvent(true);
                            return true;
                        }
                    }
                    int i = hit(x, y);
                    int before = selected;
                    selected = i;
                    if (i >= 0) {
                        WidgetStyle.Placed p = style.stickers.get(i);
                        mode = 1;
                        grabDX = p.x * w - x;
                        grabDY = p.y * h - y;
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (before != selected) buildControls();
                    invalidate();
                    lastX = x;
                    lastY = y;
                    return i >= 0;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    if (selected < 0 || e.getPointerCount() < 2) return true;
                    WidgetStyle.Placed p = style.stickers.get(selected);
                    mode = 3;
                    startSpan = span(e);
                    startAngle = angle(e);
                    startSize = p.size;
                    startTurn = p.angle;
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (selected < 0 || selected >= style.stickers.size()) return false;
                    WidgetStyle.Placed p = style.stickers.get(selected);
                    if (mode == 1) {
                        if (Math.hypot(x - lastX, y - lastY) > Ui.dp(2)) moved = true;
                        float nx = (x + grabDX) / w, ny = (y + grabDY) / h;
                        float snap = Ui.dp(8);
                        guideX = Math.abs(nx * w - w / 2f) < snap;
                        guideY = Math.abs(ny * h - h / 2f) < snap;
                        p.x = guideX ? 0.5f : clamp(nx, -0.1f, 1.1f);
                        p.y = guideY ? 0.5f : clamp(ny, -0.1f, 1.1f);
                    } else if (mode == 2) {
                        moved = true;
                        float d = (float) Math.hypot(x - p.x * w, y - p.y * h);
                        float a = (float) Math.toDegrees(Math.atan2(y - p.y * h, x - p.x * w));
                        p.size = clamp(startSize * d / Math.max(1, startSpan), 0.08f, 1.6f);
                        p.angle = snapAngle(startTurn + a - startAngle);
                    } else if (mode == 3 && e.getPointerCount() >= 2) {
                        moved = true;
                        p.size = clamp(startSize * span(e) / Math.max(1, startSpan), 0.08f, 1.6f);
                        p.angle = snapAngle(startTurn + angle(e) - startAngle);
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    guideX = guideY = false;
                    if (moved) changed();
                    mode = 0;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private float span(MotionEvent e) { return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)); }

        private float angle(MotionEvent e) { return (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))); }

        /** Straight when close to straight. */
        private float snapAngle(float a) {
            float r = ((a % 360) + 360) % 360;
            for (int k = 0; k <= 360; k += 90) if (Math.abs(r - k) < 4) return k % 360;
            return r;
        }

        void removeSelected() {
            if (selected < 0 || selected >= style.stickers.size()) return;
            style.stickers.remove(selected);
            selected = -1;
            changed();
            buildControls();
        }

        void toFront() {
            if (selected < 0 || selected >= style.stickers.size()) return;
            style.stickers.add(style.stickers.remove(selected));
            selected = style.stickers.size() - 1;
            changed();
        }
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    /** Lays its children left to right, starting a new line when one is full. */
    static final class FlowRow extends android.view.ViewGroup {
        private final int gap;

        FlowRow(Context c, int gap) {
            super(c);
            this.gap = gap;
        }

        /** A child's own width or height when its layout gives one, else as much as it needs. */
        private static int spec(int want, int room) {
            if (want > 0) return MeasureSpec.makeMeasureSpec(want, MeasureSpec.EXACTLY);
            if (want == ViewGroup.LayoutParams.MATCH_PARENT && room > 0) return MeasureSpec.makeMeasureSpec(room, MeasureSpec.EXACTLY);
            return room > 0 ? MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST) : MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int full = MeasureSpec.getSize(ws);
            int max = Math.max(0, full - getPaddingLeft() - getPaddingRight());
            int x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                int w = lp == null ? ViewGroup.LayoutParams.WRAP_CONTENT : lp.width, h = lp == null ? ViewGroup.LayoutParams.WRAP_CONTENT : lp.height;
                v.measure(spec(w, max), spec(h, 0));
                if (x > 0 && x + v.getMeasuredWidth() > max) {
                    x = 0;
                    y += line + gap;
                    line = 0;
                }
                x += v.getMeasuredWidth() + gap;
                line = Math.max(line, v.getMeasuredHeight());
            }
            setMeasuredDimension(full, y + line + getPaddingTop() + getPaddingBottom());
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int max = r - l - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, line = 0, px = getPaddingLeft(), py = getPaddingTop();
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (x > 0 && x + v.getMeasuredWidth() > max) {
                    x = 0;
                    y += line + gap;
                    line = 0;
                }
                v.layout(px + x, py + y, px + x + v.getMeasuredWidth(), py + y + v.getMeasuredHeight());
                x += v.getMeasuredWidth() + gap;
                line = Math.max(line, v.getMeasuredHeight());
            }
        }
    }
}
