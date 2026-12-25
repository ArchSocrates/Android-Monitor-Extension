package app.voyager;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Makes a widget the way design apps do: add text, clocks, dates, stickers, photos, shapes and
 * live lines, then drag them, pinch or use the round handle to resize and turn them, and the side
 * handle to make them wider. Things snap to the middle, the edges and each other. Undo and Redo
 * go back and forth; every change is kept as you go.
 */
public class DesignEditorActivity extends GlassActivity {
    static final String DESIGN = "design";
    static final int PICK_STICKER = 1, PICK_PHOTO = 2;
    static final int[] SWATCHES = {0xFFFFFFFF, 0xFFF6ECDF, 0xFF22170F, 0xFF101010, 0xFFE3A857, 0xFFD0603F, 0xFFF4A3B5, 0xFF9BD1E5,
            0xFF6FA0D0, 0xFFB8E0B5, 0xFF3B2A5C, 0xFF1D2A44};

    WidgetDesign design;
    private String last;
    private final ArrayDeque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    DesignCanvas board;
    private LinearLayout tools;
    private TextView undoChip, redoChip, sizeChip;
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

        topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), circle(GlyphIcon.CHECK, 0.5f, this::finish), null);
        title.setText(design.name);
        subtitle.setText("Tap the name to rename it");
        ((View) title.getParent()).setOnClickListener(x -> openSheet(namePage()));

        int width = getResources().getDisplayMetrics().widthPixels;
        int pad = Ui.dp(Ui.compact(this) ? 12 : 32);

        // Undo, redo, the shape of the widget, layers and the background.
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER);
        undoChip = chip("Undo", false);
        Ui.pressable(undoChip, 0.94f, this::undo);
        redoChip = chip("Redo", false);
        Ui.pressable(redoChip, 0.94f, this::redo);
        sizeChip = chip(WidgetDesign.SIZES[design.sizeKind], false);
        Ui.pressable(sizeChip, 0.94f, () -> openSheet(sizePage()));
        TextView layers = chip("Layers", false);
        Ui.pressable(layers, 0.94f, () -> openSheet(layersPage()));
        TextView bg = chip("Background", false);
        Ui.pressable(bg, 0.94f, () -> openSheet(backgroundPage()));
        for (View v : new View[] {undoChip, redoChip, sizeChip, layers, bg}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.leftMargin = p.rightMargin = Ui.dp(4);
            top.addView(v, p);
        }
        HorizontalScrollView topScroll = new HorizontalScrollView(this);
        topScroll.setHorizontalScrollBarEnabled(false);
        topScroll.addView(top);
        FrameLayout.LayoutParams tp = at(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.topMargin = Ui.dp(92);
        tp.leftMargin = tp.rightMargin = pad;
        root.addView(topScroll, tp);

        board = new DesignCanvas(this);
        FrameLayout.LayoutParams bp = at(-1, -1, Gravity.TOP);
        bp.topMargin = Ui.dp(146);
        bp.bottomMargin = Ui.dp(118);
        bp.leftMargin = bp.rightMargin = pad;
        root.addView(board, bp);

        // What can be added, or done to the chosen part.
        HorizontalScrollView bottom = new HorizontalScrollView(this);
        bottom.setHorizontalScrollBarEnabled(false);
        bottom.setClipToPadding(false);
        tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        bottom.addView(tools);
        FrameLayout.LayoutParams bl = at(Math.min(width, Ui.dp(1100)), Ui.dp(84), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = Ui.dp(22);
        root.addView(bottom, bl);
        finishLayout();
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

    // ---------------------------------------------------------------- changes, undo and redo

    /** After each change: kept, and one step for Undo. */
    void commit() {
        String now = design.toJson();
        if (now.equals(last)) return;
        undo.push(last);
        while (undo.size() > 60) undo.removeLast();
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
        design = d;
        last = json;
        board.selected = Math.min(board.selected, design.elements.size() - 1);
        design.save(this);
        title.setText(design.name);
        board.invalidate();
        refreshTools();
    }

    WidgetDesign.Element chosen() {
        int s = board.selected;
        return s >= 0 && s < design.elements.size() ? design.elements.get(s) : null;
    }

    // ---------------------------------------------------------------- the tool rows

    void refreshTools() {
        undoChip.setAlpha(undo.isEmpty() ? 0.4f : 1f);
        redoChip.setAlpha(redo.isEmpty() ? 0.4f : 1f);
        sizeChip.setText(WidgetDesign.SIZES[design.sizeKind]);
        tools.removeAllViews();
        WidgetDesign.Element e = chosen();
        if (e == null) {
            for (int k = 0; k < WidgetDesign.KINDS.length; k++) {
                final int kind = k;
                tool("＋ " + WidgetDesign.KINDS[k], () -> add(kind));
            }
            return;
        }
        tool("✓ Done", () -> select(-1));
        if (e.type == WidgetDesign.TEXT) tool("Edit text", () -> openSheet(textPage(e)));
        if (e.isText()) {
            tool("Font", () -> openSheet(fontPage(e)));
            tool("Align", () -> openSheet(alignPage(e)));
        }
        if (e.type == WidgetDesign.DATE) tool("Format", () -> openSheet(formatPage(e)));
        if (e.type != WidgetDesign.STICKER && e.type != WidgetDesign.PHOTO) tool("Colour", () -> openSheet(colourPage(e)));
        if (e.type == WidgetDesign.SHAPE) tool("Shape", () -> openSheet(shapePage(e)));
        if (e.type == WidgetDesign.PHOTO) {
            tool("Photo", () -> pickPhoto());
            tool(e.shape == 1 ? "Rounded" : "Round", () -> {
                e.shape = e.shape == 1 ? 0 : 1;
                commit();
            });
        }
        if (e.type == WidgetDesign.STICKER) tool("Swap", () -> startActivityForResult(new Intent(this, StickerPickerActivity.class), PICK_STICKER));
        tool("See-through", () -> openSheet(opacityPage(e)));
        if (e.type != WidgetDesign.STICKER) tool(e.shadow ? "Shadow: on" : "Shadow: off", () -> {
            e.shadow = !e.shadow;
            commit();
        });
        tool("Tap: " + WidgetDesign.ACTIONS[e.action], () -> openSheet(tapPage(e)));
        tool("Forward", () -> move(1));
        tool("Backward", () -> move(-1));
        tool("Duplicate", this::duplicate);
        tool("Delete", this::deleteChosen);
    }

    private void tool(String name, Runnable action) {
        TextView t = chip(name, name.startsWith("✓"));
        Ui.pressable(t, 0.94f, action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin = Ui.dp(8);
        tools.addView(t, p);
    }

    private TextView chip(String s, boolean on) {
        TextView t = text(14, on ? 0xFF22170F : Ui.WHITE, on);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(16), Ui.dp(11), Ui.dp(16), Ui.dp(11));
        t.setBackground(new Ui.Glass(-1, on ? Ui.OCHRE : Ui.GLASS));
        return t;
    }

    void select(int i) {
        board.selected = i;
        board.invalidate();
        refreshTools();
    }

    /** A colour that shows on the background. */
    private int ink() {
        return design.style.darkInk() && design.style.opacity > 30 ? 0xFF22170F : 0xFFFFFFFF;
    }

    void add(int kind) {
        if (kind == WidgetDesign.STICKER) {
            startActivityForResult(new Intent(this, StickerPickerActivity.class), PICK_STICKER);
            return;
        }
        WidgetDesign.Element e = new WidgetDesign.Element(kind);
        float spread = (design.elements.size() % 4) * 0.04f;
        e.x = 0.5f + spread;
        e.y = 0.5f + spread;
        e.color = ink();
        switch (kind) {
            case WidgetDesign.TEXT:
                e.text = "Your text";
                e.size = 0.09f;
                e.w = 0.7f;
                break;
            case WidgetDesign.CLOCK:
                e.size = Math.min(0.2f, 0.42f * design.aspect());
                e.w = 0.8f;
                e.font = 1;
                e.action = 1;
                break;
            case WidgetDesign.DATE:
                e.size = 0.06f;
                e.w = 0.8f;
                e.format = 1;
                e.action = 2;
                break;
            case WidgetDesign.PHOTO:
                e.w = 0.5f;
                e.h = Math.min(0.5f, design.aspect() * 0.8f);
                e.action = 8;
                break;
            case WidgetDesign.SHAPE:
                e.w = 0.4f;
                e.h = Math.min(0.25f, design.aspect() * 0.5f);
                e.color = Theme.accent;
                break;
            default:
                e.size = 0.05f;
                e.w = 0.8f;
                e.align = 0;
                if (kind == WidgetDesign.EVENT) e.action = 2;
                if (kind == WidgetDesign.NOTE) e.action = 4;
                break;
        }
        design.elements.add(e);
        board.selected = design.elements.size() - 1;
        commit();
        if (kind == WidgetDesign.PHOTO) pickPhoto();
        else if (kind == WidgetDesign.TEXT) openSheet(textPage(e));
    }

    void addSticker(String id) {
        WidgetDesign.Element e = chosen();
        if (e != null && e.type == WidgetDesign.STICKER) {
            e.ref = id;
        } else {
            e = new WidgetDesign.Element(WidgetDesign.STICKER);
            e.ref = id;
            e.w = Math.min(0.3f, design.aspect() * 0.6f);
            float spread = (design.elements.size() % 4) * 0.05f;
            e.x = 0.62f + spread;
            e.y = 0.42f + spread;
            design.elements.add(e);
            board.selected = design.elements.size() - 1;
        }
        commit();
    }

    private void move(int by) {
        int i = board.selected, j = i + by;
        if (i < 0 || j < 0 || j >= design.elements.size()) return;
        design.elements.add(j, design.elements.remove(i));
        board.selected = j;
        commit();
    }

    private void duplicate() {
        WidgetDesign.Element e = chosen();
        if (e == null) return;
        WidgetDesign.Element c = e.copy();
        c.x = Math.min(1, c.x + 0.05f);
        c.y = Math.min(1, c.y + 0.05f);
        design.elements.add(c);
        board.selected = design.elements.size() - 1;
        commit();
    }

    void deleteChosen() {
        if (chosen() == null) return;
        design.elements.remove(board.selected);
        board.selected = -1;
        commit();
    }

    // ---------------------------------------------------------------- pages

    private Page namePage() {
        return new Page("Name", list -> {
            EditText name = field(list, design.name, false);
            action(list, "Done", () -> {
                String n = name.getText().toString().trim();
                design.name = n.isEmpty() ? "My widget" : n;
                title.setText(design.name);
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

    private Page fontPage(WidgetDesign.Element e) {
        return new Page("Font", list -> {
            for (int i = 0; i < WidgetDesign.FONTS.length; i++) {
                final int f = i;
                choice(list, WidgetDesign.FONTS[i], e.font == i, () -> {
                    e.font = f;
                    commit();
                    refreshSheet();
                });
                View last = list.getChildAt(list.getChildCount() - 1);
                styleChoice(last, Typeface.create(WidgetDesign.FAMILIES[i], Typeface.NORMAL));
            }
        });
    }

    /** Shows a font's name in that font. */
    private static void styleChoice(View row, Typeface face) {
        if (row instanceof TextView) {
            ((TextView) row).setTypeface(face);
        } else if (row instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) row;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (g.getChildAt(i) instanceof TextView) {
                    ((TextView) g.getChildAt(i)).setTypeface(face);
                    return;
                }
            }
        }
    }

    private Page alignPage(WidgetDesign.Element e) {
        return new Page("Align", list -> {
            String[] names = {"Left", "Centre", "Right"};
            for (int i = 0; i < 3; i++) {
                final int a = i;
                choice(list, names[i], e.align == i, () -> {
                    e.align = a;
                    commit();
                    refreshSheet();
                });
            }
        });
    }

    private Page formatPage(WidgetDesign.Element e) {
        return new Page("Date", list -> {
            for (int i = 0; i < WidgetDesign.DATE_FORMATS.length; i++) {
                final int f = i;
                String sample = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern(WidgetDesign.DATE_FORMATS[i]));
                choice(list, sample, e.format == i, () -> {
                    e.format = f;
                    commit();
                    refreshSheet();
                });
            }
        });
    }

    private Page shapePage(WidgetDesign.Element e) {
        return new Page("Shape", list -> {
            for (int i = 0; i < WidgetDesign.SHAPES.length; i++) {
                final int k = i;
                choice(list, WidgetDesign.SHAPES[i], e.shape == i, () -> {
                    e.shape = k;
                    if (k == 3) e.h = 0.012f;
                    else if (e.h < 0.05f) e.h = 0.2f;
                    commit();
                    refreshSheet();
                });
            }
        });
    }

    private Page colourPage(WidgetDesign.Element e) {
        return new Page("Colour", list -> {
            swatches(list, e.color, c -> {
                e.color = c;
                commit();
                refreshSheet();
            });
            ColorPicker picker = new ColorPicker(this, e.color, false);
            picker.setListener(c -> {
                e.color = c;
                board.invalidate();
                handler.removeCallbacks(commitSoon);
                handler.postDelayed(commitSoon, 300);
            });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.leftMargin = pp.rightMargin = Ui.dp(20);
            pp.topMargin = Ui.dp(8);
            pp.bottomMargin = Ui.dp(12);
            list.addView(picker, pp);
        });
    }

    private final Runnable commitSoon = this::commit;

    private void swatches(LinearLayout list, int current, java.util.function.IntConsumer pick) {
        WidgetStyleActivity.FlowRow row = new WidgetStyleActivity.FlowRow(this, Ui.dp(10));
        row.setPadding(Ui.dp(20), Ui.dp(8), Ui.dp(20), Ui.dp(8));
        for (int c : SWATCHES) {
            View sw = new View(this);
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(c);
            boolean on = (c & 0xFFFFFF) == (current & 0xFFFFFF);
            d.setStroke(on ? Ui.dp(3) : Ui.dp(1), on ? Ui.OCHRE : 0x40FFFFFF);
            sw.setBackground(d);
            sw.setContentDescription(String.format("Colour #%06X", c & 0xFFFFFF));
            sw.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
            Ui.pressable(sw, 0.9f, () -> pick.accept(c));
            row.addView(sw);
        }
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private Page opacityPage(WidgetDesign.Element e) {
        return new Page("See-through", list -> {
            LineSeekBar bar = new LineSeekBar(this);
            bar.setFraction(e.opacity / 100f);
            bar.setContentDescription("How solid it is");
            bar.setListener(new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    e.opacity = Math.max(5, Math.round(f * 100));
                    board.invalidate();
                }
                public void onSeek(float f) {
                    e.opacity = Math.max(5, Math.round(f * 100));
                    commit();
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(56));
            p.leftMargin = p.rightMargin = Ui.dp(24);
            list.addView(bar, p);
        });
    }

    private Page tapPage(WidgetDesign.Element e) {
        return new Page("When tapped", list -> {
            for (int i = 0; i < WidgetDesign.ACTIONS.length; i++) {
                final int a = i;
                choice(list, WidgetDesign.ACTIONS[i], e.action == i, () -> {
                    e.action = a;
                    commit();
                    refreshSheet();
                });
            }
        });
    }

    private Page sizePage() {
        return new Page("Widget shape", list -> {
            String[] about = {"2 × 2, or any square", "4 × 2", "4 × 1, a strip", "2 × 4"};
            for (int i = 0; i < WidgetDesign.SIZES.length; i++) {
                final int k = i;
                choice(list, WidgetDesign.SIZES[i] + "  ·  " + about[i], design.sizeKind == i, () -> {
                    design.sizeKind = k;
                    commit();
                    board.requestLayout();
                    refreshSheet();
                });
            }
            action(list, "When tapped elsewhere: " + WidgetDesign.ACTIONS[design.action], () -> push(new Page("Tapped elsewhere", l2 -> {
                for (int i = 0; i < WidgetDesign.ACTIONS.length; i++) {
                    final int a = i;
                    choice(l2, WidgetDesign.ACTIONS[i], design.action == i, () -> {
                        design.action = a;
                        commit();
                        refreshSheet();
                    });
                }
            })));
        });
    }

    private Page layersPage() {
        return new Page("Layers", list -> {
            if (design.elements.isEmpty()) {
                TextView none = label("Nothing here yet.", 0x99FFF1E0);
                list.addView(none);
                return;
            }
            // Top first, as they are stacked.
            for (int i = design.elements.size() - 1; i >= 0; i--) {
                final int idx = i;
                WidgetDesign.Element e = design.elements.get(i);
                String name = WidgetDesign.KINDS[e.type] + (e.type == WidgetDesign.TEXT ? ": " + first(e.text) : "");
                choice(list, name, board.selected == i, () -> {
                    select(idx);
                    closeSheet();
                });
            }
        });
    }

    private static String first(String s) {
        String t = s.trim().split("\n", 2)[0];
        return t.length() > 24 ? t.substring(0, 24) + "…" : t;
    }

    private Page backgroundPage() {
        return new Page("Background", list -> {
            WidgetStyle st = design.style;
            swatches(list, st.color, c -> {
                st.color = c;
                if (st.texture == WidgetStyle.PHOTO) st.texture = WidgetStyle.SMOOTH;
                if (st.opacity < 20) st.opacity = 90;
                commit();
                refreshSheet();
            });
            row(list, "Any colour", "", () -> push(new Page("Background colour", l2 -> {
                ColorPicker picker = new ColorPicker(this, st.color, false);
                picker.setListener(c -> {
                    st.color = c;
                    board.invalidate();
                    handler.removeCallbacks(commitSoon);
                    handler.postDelayed(commitSoon, 300);
                });
                LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
                pp.leftMargin = pp.rightMargin = Ui.dp(20);
                pp.topMargin = Ui.dp(8);
                l2.addView(picker, pp);
            })));
            TextView see = label("See-through", 0x99FFF1E0);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
            sp.leftMargin = Ui.dp(20);
            sp.topMargin = Ui.dp(10);
            list.addView(see, sp);
            LineSeekBar bar = new LineSeekBar(this);
            bar.setFraction(st.opacity / 100f);
            bar.setContentDescription("How solid the background is");
            bar.setListener(new LineSeekBar.Listener() {
                public void onScrub(float f) {
                    st.opacity = Math.round(f * 100);
                    board.invalidate();
                }
                public void onSeek(float f) {
                    st.opacity = Math.round(f * 100);
                    commit();
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(56));
            p.leftMargin = p.rightMargin = Ui.dp(24);
            list.addView(bar, p);
            row(list, "Texture", WidgetStyle.TEXTURES[st.texture], () -> push(new Page("Texture", l2 -> {
                for (int i = 0; i < WidgetStyle.TEXTURES.length; i++) {
                    final int t = i;
                    choice(l2, WidgetStyle.TEXTURES[i], st.texture == i, () -> {
                        if (t == WidgetStyle.PHOTO) {
                            photoForBackground = true;
                            pickPhoto();
                            return;
                        }
                        st.texture = t;
                        commit();
                        refreshSheet();
                    });
                }
            })));
            for (int i = 0; i < WidgetStyle.EFFECTS.length; i++) {
                final int bit = 1 << i;
                toggle(list, WidgetStyle.EFFECTS[i], (st.effects & bit) != 0, on -> {
                    if (on) st.effects |= bit;
                    else st.effects &= ~bit;
                    commit();
                });
            }
        });
    }

    // ---------------------------------------------------------------- stickers and photos

    private boolean photoForBackground;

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
            refreshSheet();
            return;
        }
        WidgetDesign.Element e = chosen();
        if (e == null || e.type != WidgetDesign.PHOTO) {
            e = new WidgetDesign.Element(WidgetDesign.PHOTO);
            e.w = 0.5f;
            e.h = Math.min(0.5f, design.aspect() * 0.8f);
            design.elements.add(e);
            board.selected = design.elements.size() - 1;
        }
        WidgetDesign.forgetPhoto(e.ref);
        e.ref = to.getPath();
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
            return;
        }
        if (request == PICK_STICKER) {
            String id = data.getStringExtra(StickerPickerActivity.RESULT);
            if (id != null) addSticker(id);
        } else if (request == PICK_PHOTO && data.getData() != null) {
            Uri u = data.getData();
            try {
                Bitmap pic = Images.decode(this, u, 1000);
                if (pic != null) usePhoto(pic);
            } catch (java.io.IOException | RuntimeException e) {
                show("That photo could not be opened.");
            }
        }
    }

    // ---------------------------------------------------------------- the board

    /** The design, as large as fits, with everything on it movable. */
    final class DesignCanvas extends View {
        int selected = -1;
        private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG), handle = new Paint(Paint.ANTI_ALIAS_FLAG),
                guide = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float handleR = Ui.dp(13);
        private final List<float[]> guides = new ArrayList<>();
        // Where the design sits on the board.
        float ox, oy, dw, dh;
        // The background, kept while nothing about it changes.
        private Bitmap bg;
        private String bgKey;
        // The gesture: 0 none, 1 move, 2 turn and resize, 3 widen, 4 pinch.
        private int mode;
        private boolean moved;
        private float grabX, grabY, startSpan, startAngle, startW, startSize, startH, startTurn, downX, downY;
        private long lastTap;
        private int lastTapOn = -1;

        DesignCanvas(Context c) {
            super(c);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(Ui.dp(1.5f));
            frame.setColor(0xFFFFFFFF);
            frame.setPathEffect(new DashPathEffect(new float[] {Ui.dp(5), Ui.dp(4)}, 0));
            guide.setColor(0xE6F06292);
            guide.setStrokeWidth(Ui.dp(1));
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Ui.dp(1));
            edge.setColor(0x55FFFFFF);
            edge.setPathEffect(new DashPathEffect(new float[] {Ui.dp(6), Ui.dp(6)}, 0));
            shade.setColor(0x40000000);
            setContentDescription("Your widget. Touch a part to choose it.");
        }

        private void place() {
            float w = getWidth(), h = getHeight();
            float a = design.aspect();
            dw = Math.min(w * 0.94f, h * 0.94f / a);
            dh = dw * a;
            ox = (w - dw) / 2;
            oy = (h - dh) / 2;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (getWidth() <= 0) return;
            place();
            Context ctx = getContext();
            float radius = Math.min(dw, dh) * 0.09f;
            c.drawRoundRect(ox + Ui.dp(2), oy + Ui.dp(6), ox + dw + Ui.dp(2), oy + dh + Ui.dp(6), radius, radius, shade);
            String key = design.style.toJson() + "|" + Math.round(dw) + "x" + Math.round(dh);
            if (bg == null || !key.equals(bgKey)) {
                bg = design.style.background(ctx, Math.max(1, Math.round(dw)), Math.max(1, Math.round(dh)), radius);
                bgKey = key;
            }
            c.drawBitmap(bg, ox, oy, null);
            c.drawRoundRect(ox, oy, ox + dw, oy + dh, radius, radius, edge);
            c.save();
            c.translate(ox, oy);
            for (WidgetDesign.Element e : design.elements) WidgetDesign.drawElement(ctx, c, e, dw, dh);
            for (float[] g : guides) c.drawLine(g[0], g[1], g[2], g[3], guide);
            WidgetDesign.Element e = chosen();
            if (e != null) {
                RectF b = WidgetDesign.box(ctx, e, dw, dh);
                b.inset(-Ui.dp(4), -Ui.dp(4));
                c.save();
                c.rotate(e.ticks() ? 0 : e.angle, b.centerX(), b.centerY());
                c.drawRect(b, frame);
                knob(c, b.right, b.bottom, handleR, true);
                if (widens(e)) knob(c, b.right, b.centerY(), handleR * 0.72f, false);
                c.restore();
            }
            c.restore();
        }

        private void knob(Canvas c, float x, float y, float r, boolean dot) {
            handle.setColor(0x66000000);
            c.drawCircle(x, y, r + Ui.dp(1.5f), handle);
            handle.setColor(0xFFFFFFFF);
            c.drawCircle(x, y, r, handle);
            if (dot) {
                handle.setColor(Ui.OCHRE);
                c.drawCircle(x, y, r * 0.42f, handle);
            }
        }

        private boolean widens(WidgetDesign.Element e) { return e.type != WidgetDesign.STICKER; }

        /** A point on the design, turned into the part's own upright frame. */
        private float[] local(WidgetDesign.Element e, RectF b, float x, float y) {
            float[] pt = {x, y};
            if (!e.ticks() && e.angle != 0) {
                Matrix m = new Matrix();
                m.setRotate(-e.angle, b.centerX(), b.centerY());
                m.mapPoints(pt);
            }
            return pt;
        }

        int hit(float x, float y) {
            for (int i = design.elements.size() - 1; i >= 0; i--) {
                WidgetDesign.Element e = design.elements.get(i);
                RectF b = WidgetDesign.box(getContext(), e, dw, dh);
                float[] pt = local(e, b, x, y);
                b.inset(-Ui.dp(8), -Ui.dp(8));
                if (b.contains(pt[0], pt[1])) return i;
            }
            return -1;
        }

        /** Which handle of the chosen part is under a point: 2 the corner, 3 the side, else 0. */
        int handleAt(float x, float y) {
            WidgetDesign.Element e = chosen();
            if (e == null) return 0;
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            float[] pt = local(e, b, x, y);
            b.inset(-Ui.dp(4), -Ui.dp(4));
            if (Math.hypot(pt[0] - b.right, pt[1] - b.bottom) < handleR * 1.9f) return 2;
            if (widens(e) && Math.hypot(pt[0] - b.right, pt[1] - b.centerY()) < handleR * 1.7f) return 3;
            return 0;
        }

        /** Corner handle, on screen, for the tests. */
        float[] cornerOnScreen() {
            WidgetDesign.Element e = chosen();
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            b.inset(-Ui.dp(4), -Ui.dp(4));
            float[] pt = {b.right, b.bottom};
            if (!e.ticks()) {
                Matrix m = new Matrix();
                m.setRotate(e.angle, b.centerX(), b.centerY());
                m.mapPoints(pt);
            }
            return new float[] {pt[0] + ox, pt[1] + oy};
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            place();
            float x = ev.getX() - ox, y = ev.getY() - oy;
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
                        startW = e.w;
                        startSize = e.size;
                        startH = e.h;
                        startTurn = e.angle;
                        startSpan = (float) Math.hypot(x - e.x * dw, y - e.y * dh);
                        startAngle = (float) Math.toDegrees(Math.atan2(y - e.y * dh, x - e.x * dw));
                        return true;
                    }
                    int i = hit(x, y);
                    if (i != selected) {
                        selected = i;
                        refreshTools();
                    }
                    e = chosen();
                    if (e != null) {
                        mode = 1;
                        grabX = e.x * dw - x;
                        grabY = e.y * dh - y;
                    } else {
                        mode = 0;
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    if (e == null || ev.getPointerCount() < 2) return true;
                    mode = 4;
                    startSpan = span(ev);
                    startAngle = angle(ev);
                    startW = e.w;
                    startSize = e.size;
                    startH = e.h;
                    startTurn = e.angle;
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (e == null || mode == 0) return true;
                    if (Math.hypot(x - downX, y - downY) > Ui.dp(3)) moved = true;
                    guides.clear();
                    if (mode == 1 && moved) {
                        e.x = (x + grabX) / dw;
                        e.y = (y + grabY) / dh;
                        snap(e);
                    } else if (mode == 2) {
                        float d = (float) Math.hypot(x - e.x * dw, y - e.y * dh);
                        float a = (float) Math.toDegrees(Math.atan2(y - e.y * dh, x - e.x * dw));
                        scale(e, d / Math.max(1, startSpan));
                        if (!e.ticks()) e.angle = straighten(startTurn + a - startAngle);
                    } else if (mode == 3) {
                        // Wider or narrower, from the side: the other side stays put.
                        RectF b = WidgetDesign.box(getContext(), e, dw, dh);
                        float[] pt = local(e, b, x, y);
                        float oldW = e.w * dw;
                        float left = b.centerX() - oldW / 2;
                        float nw = Math.min(1.5f * dw, Math.max(Ui.dp(24), pt[0] - left));
                        float shift = (nw - oldW) / 2;
                        double rad = Math.toRadians(e.ticks() ? 0 : e.angle);
                        e.w = nw / dw;
                        e.x = (b.centerX() + shift * (float) Math.cos(rad)) / dw;
                        e.y = (b.centerY() + shift * (float) Math.sin(rad)) / dh;
                    } else if (mode == 4 && ev.getPointerCount() >= 2) {
                        scale(e, span(ev) / Math.max(1, startSpan));
                        if (!e.ticks()) e.angle = straighten(startTurn + angle(ev) - startAngle);
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    guides.clear();
                    if (moved || mode == 2 || mode == 3 || mode == 4) {
                        if (moved || mode != 1) commit();
                    } else if (e != null) {
                        // A second tap on text opens it for writing.
                        long now = android.os.SystemClock.uptimeMillis();
                        if (lastTapOn == selected && now - lastTap < 400 && e.type == WidgetDesign.TEXT) openSheet(textPage(e));
                        lastTap = now;
                        lastTapOn = selected;
                    }
                    mode = 0;
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    guides.clear();
                    if (moved) commit();
                    mode = 0;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private void scale(WidgetDesign.Element e, float by) {
            by = Math.max(0.1f, Math.min(10f, by));
            e.w = clamp(startW * by, 0.04f, 1.6f);
            e.size = clamp(startSize * by, 0.012f, 0.8f);
            e.h = clamp(startH * by, 0.004f, 3f);
        }

        /** Lines things up with the middle, the edges and the other parts, and shows the line. */
        private void snap(WidgetDesign.Element e) {
            float tol = Ui.dp(7);
            RectF b = WidgetDesign.box(getContext(), e, dw, dh);
            float[] xs = {dw / 2, dw * 0.06f + b.width() / 2, dw * 0.94f - b.width() / 2};
            float[] ys = {dh / 2, dh * 0.08f + b.height() / 2, dh * 0.92f - b.height() / 2};
            float cx = e.x * dw, cy = e.y * dh;
            float bestX = Float.NaN, bestY = Float.NaN, guideX = 0, guideY = 0;
            for (int i = 0; i < xs.length; i++) if (Math.abs(cx - xs[i]) < tol) {
                bestX = xs[i];
                guideX = i == 0 ? dw / 2 : i == 1 ? dw * 0.06f : dw * 0.94f;
                break;
            }
            for (int i = 0; i < ys.length; i++) if (Math.abs(cy - ys[i]) < tol) {
                bestY = ys[i];
                guideY = i == 0 ? dh / 2 : i == 1 ? dh * 0.08f : dh * 0.92f;
                break;
            }
            for (WidgetDesign.Element o : design.elements) {
                if (o == e) continue;
                if (Float.isNaN(bestX) && Math.abs(cx - o.x * dw) < tol) {
                    bestX = o.x * dw;
                    guideX = bestX;
                }
                if (Float.isNaN(bestY) && Math.abs(cy - o.y * dh) < tol) {
                    bestY = o.y * dh;
                    guideY = bestY;
                }
            }
            if (!Float.isNaN(bestX)) {
                e.x = bestX / dw;
                guides.add(new float[] {guideX, 0, guideX, dh});
            }
            if (!Float.isNaN(bestY)) {
                e.y = bestY / dh;
                guides.add(new float[] {0, guideY, dw, guideY});
            }
            e.x = clamp(e.x, -0.2f, 1.2f);
            e.y = clamp(e.y, -0.2f, 1.2f);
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
