package test.display;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** A Google Docs-style editor: type on the tablet, read it large on the monitor. */
public class WriteActivity extends GlassActivity {
    private static final int OPEN = 1, SAVE_DOCX = 2, SAVE_MD = 3;
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final float[] MONITOR_SIZES = {22, 26, 32};
    private static final int[] SIZES = {8, 9, 10, 11, 12, 14, 18, 24, 30, 36, 48, 60, 72};
    private static final int[] COLOURS = {0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF00ACC1, 0xFF1E88E5, 0xFF8E24AA, 0xFFD81B60, 0xFF9E9E9E};
    private static final String[] COLOUR_NAMES = {"Red", "Orange", "Yellow", "Green", "Teal", "Blue", "Purple", "Pink", "Grey"};
    private static final int[] MARKERS = {0xFFFFF176, 0xFFA5D6A7, 0xFF90CAF9, 0xFFF48FB1, 0xFFFFCC80, 0xFFCE93D8};
    private static final String[] MARKER_NAMES = {"Yellow", "Green", "Blue", "Pink", "Orange", "Purple"};

    private EditText editor;
    private FrameLayout page;
    private TextView docTitle;
    private TextView status;
    private SharedPreferences prefs;
    private boolean applying;
    private int insertAt = -1;
    private String inserted = "";

    // Toolbar pieces whose look follows the cursor.
    private DotText styleLabel;
    private DotText sizeLabel;
    private GlyphIcon bold, italic, underline, strike, colour, alignLeft, alignCenter, alignRight, bullets, checks, numbers;
    private View markerBar;

    private Uri file;
    private String fileName = "Untitled document";
    private boolean ownFile;
    private boolean dirty;
    private boolean wantMonitor = true;
    private String saveState = "";

    private MirrorText mirror;
    private ScrollView mirrorScroll;
    private float mirrorScale = 1;

    private final ArrayList<SpannableStringBuilder> history = new ArrayList<>();
    private final ArrayList<Integer> historyCaret = new ArrayList<>();
    private int historyAt = -1;
    private String lastSignature = "";

    private final Runnable mirrorNow = this::updateMirror;
    private final Runnable snapshotNow = this::snapshot;
    private final Runnable toolbarNow = this::refreshToolbar;
    private final Runnable autosaveNow = this::autosave;

    /** The monitor's copy of the text, with the selection and a red caret where the tablet's cursor is. */
    static final class MirrorText extends TextView {
        int caret = -1;
        int selectionStart = -1;
        private final Paint caretPaint = new Paint();
        private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path selection = new android.graphics.Path();

        MirrorText(Context c) {
            super(c);
            caretPaint.setColor(Ui.RED);
            selectionPaint.setColor(0x553D7BFF);
        }

        @Override
        protected void onDraw(Canvas c) {
            Layout l = getLayout();
            if (l != null && selectionStart >= 0 && selectionStart != caret && caret >= 0) {
                int a = Math.min(selectionStart, caret), b = Math.min(Math.max(selectionStart, caret), length());
                selection.reset();
                l.getSelectionPath(a, b, selection);
                c.save();
                c.translate(getTotalPaddingLeft(), getTotalPaddingTop());
                c.drawPath(selection, selectionPaint);
                c.restore();
            }
            super.onDraw(c);
            if (l == null || caret < 0 || caret > length()) return;
            int line = l.getLineForOffset(caret);
            float x = l.getPrimaryHorizontal(caret) + getTotalPaddingLeft();
            float top = l.getLineTop(line) + getTotalPaddingTop(), bottom = l.getLineBottom(line) + getTotalPaddingTop();
            c.drawRect(x - 1.5f, top + 4, x + 1.5f, bottom - 4, caretPaint);
        }
    }

    // The editor as shown on the monitor; null when not showing.
    private TextView monTitle, monStatus;
    private DotText monStyle, monSize;
    private GlyphIcon[] monTools;
    private GlyphIcon monColour;
    private View monMarker;
    private LinearLayout monOutline;
    private View monPointer;
    private View monitorRoot;
    // While the editor is on the monitor, the tablet page becomes a touchpad.
    private boolean remote;
    private FrameLayout touchpad;
    private boolean manualScroll;
    private int dragAnchor = -1;
    private float lastScrollY;
    private final Runnable outlineNow = this::updateOutline;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("write", MODE_PRIVATE);
        int screenW = getResources().getDisplayMetrics().widthPixels;

        buildHeader();
        buildToolbar();
        buildRail();

        // The page: a column like a Docs page, starting under the toolbar and running to the bottom.
        page = new FrameLayout(this);
        editor = new EditText(this) {
            @Override
            protected void onSelectionChanged(int start, int end) {
                super.onSelectionChanged(start, end);
                if (toolbarNow != null) {
                    handler.removeCallbacks(toolbarNow);
                    handler.postDelayed(toolbarNow, 30);
                    handler.removeCallbacks(mirrorNow);
                    handler.postDelayed(mirrorNow, 30);
                }
            }
        };
        editor.setBackground(null);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setHint("Start typing...");
        editor.setTextSize(17);
        editor.setLineSpacing(0, 1.3f);
        editor.setPadding(Ui.dp(64), Ui.dp(56), Ui.dp(64), Ui.dp(240));
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        editor.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setSingleLine(false);
        editor.setHorizontallyScrolling(false);
        editor.setVerticalScrollBarEnabled(false);
        RichText.margin = Ui.dp(28);
        RichText.pxPerPt = editor.getTextSize() / RichText.BASE_PT;
        editor.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (applying) return;
                insertAt = start;
                inserted = s.subSequence(start, start + count).toString();
            }
            public void afterTextChanged(Editable e) {
                if (applying) return;
                applying = true;
                try {
                    afterEdit(e);
                } finally {
                    applying = false;
                }
                changed();
            }
        });
        editor.setOnTouchListener((v, ev) -> ev.getActionMasked() == MotionEvent.ACTION_UP && tapCheckbox(ev));
        page.addView(editor, match());
        int width = Math.min(Ui.dp(816), screenW - Ui.dp(200));
        FrameLayout.LayoutParams pp = at(width, -1, Gravity.CENTER_HORIZONTAL);
        pp.topMargin = Ui.dp(176);
        root.addView(page, pp);
        applyPageStyle();
        buildTouchpad(pp);

        finishLayout();
        loadDraft();
    }

    // ---------------------------------------------------------------- layout

    private void buildHeader() {
        FrameLayout header = new FrameLayout(this);
        int size = Ui.dp(52);
        LinearLayout left = new LinearLayout(this);
        left.setGravity(Gravity.CENTER_VERTICAL);
        left.addView(circle(GlyphIcon.BACK, 0.5f, this::finish), new LinearLayout.LayoutParams(size, size));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        docTitle = new TextView(this);
        docTitle.setTextSize(22);
        docTitle.setTextColor(Ui.WHITE);
        docTitle.setSingleLine(true);
        docTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        docTitle.setMaxWidth(getResources().getDisplayMetrics().widthPixels / 2);
        status = new TextView(this);
        status.setTextSize(12);
        status.setTextColor(0x99FFFFFF);
        names.addView(docTitle);
        names.addView(status);
        Ui.pressable(names, 0.97f, () -> openSheet(renamePage()));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
        np.leftMargin = Ui.dp(20);
        left.addView(names, np);
        header.addView(left, at(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL));

        LinearLayout right = new LinearLayout(this);
        right.setGravity(Gravity.CENTER_VERTICAL);
        int small = Ui.dp(48);
        right.addView(circle(GlyphIcon.OPEN, 0.42f, () -> confirmThen(this::newDocument)), new LinearLayout.LayoutParams(small, small));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(small, small);
        mp.leftMargin = Ui.dp(14);
        right.addView(circle(GlyphIcon.MONITOR, 0.46f, this::toggleMonitor), mp);
        FrameLayout save = new FrameLayout(this);
        save.setBackground(new Ui.Glass(-1, 0x40FFFFFF));
        DotText saveText = new DotText(this, Ui.dp(3), Ui.WHITE, false);
        saveText.setText("SAVE");
        save.addView(saveText, at(-2, -2, Gravity.CENTER));
        Ui.pressable(save, 0.92f, this::save);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.dp(120), small);
        sp.leftMargin = Ui.dp(14);
        right.addView(save, sp);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(small, small);
        gp.leftMargin = Ui.dp(14);
        right.addView(circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), gp);
        header.addView(right, at(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));

        FrameLayout.LayoutParams p = at(-1, size, Gravity.TOP);
        p.topMargin = Ui.dp(24);
        p.leftMargin = p.rightMargin = Ui.dp(28);
        root.addView(header, p);
    }

    private GlyphIcon tool(GlyphIcon g, Runnable action) {
        Ui.pressable(g, 0.86f, action);
        return g;
    }

    private void buildToolbar() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);

        group(row,
                tool(new GlyphIcon(this, GlyphIcon.UNDO, false, 0.5f), this::undo),
                tool(new GlyphIcon(this, GlyphIcon.REDO, false, 0.5f), this::redo));

        FrameLayout stylePill = new FrameLayout(this);
        stylePill.setBackground(new Ui.Glass(-1, 0x1AFFFFFF));
        styleLabel = new DotText(this, Ui.dp(2.4f), Ui.WHITE, false);
        stylePill.addView(styleLabel, at(-2, -2, Gravity.CENTER));
        Ui.pressable(stylePill, 0.94f, () -> openSheet(stylePage()));
        stylePill.setMinimumWidth(Ui.dp(110));
        LinearLayout styleGroup = new LinearLayout(this);
        styleGroup.addView(stylePill, new LinearLayout.LayoutParams(Ui.dp(116), Ui.dp(40)));
        addGroup(row, styleGroup);

        sizeLabel = new DotText(this, Ui.dp(2.6f), Ui.WHITE, false);
        FrameLayout sizeBox = new FrameLayout(this);
        sizeBox.setBackground(new Ui.Glass(Ui.dp(10), 0x1AFFFFFF));
        sizeBox.addView(sizeLabel, at(-2, -2, Gravity.CENTER));
        Ui.pressable(sizeBox, 0.92f, () -> openSheet(sizePage()));
        LinearLayout sizeGroup = new LinearLayout(this);
        sizeGroup.setGravity(Gravity.CENTER_VERTICAL);
        sizeGroup.addView(tool(GlyphIcon.label(this, "-", GlyphIcon.DECO_NONE), () -> stepSize(-1)), new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(44)));
        sizeGroup.addView(sizeBox, new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(40)));
        sizeGroup.addView(tool(GlyphIcon.label(this, "+", GlyphIcon.DECO_NONE), () -> stepSize(1)), new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(44)));
        addGroup(row, sizeGroup);

        bold = tool(GlyphIcon.label(this, "B", GlyphIcon.DECO_NONE), () -> inline(RichText.BOLD));
        italic = tool(GlyphIcon.label(this, "I", GlyphIcon.DECO_NONE), () -> inline(RichText.ITALIC));
        underline = tool(GlyphIcon.label(this, "U", GlyphIcon.DECO_UNDERLINE), () -> inline(RichText.UNDERLINE));
        strike = tool(GlyphIcon.label(this, "S", GlyphIcon.DECO_STRIKE), () -> inline(RichText.STRIKE));
        colour = tool(GlyphIcon.label(this, "A", GlyphIcon.DECO_BAR), () -> openSheet(colourPage(false)));
        FrameLayout marker = new FrameLayout(this);
        marker.addView(new GlyphIcon(this, GlyphIcon.HIGHLIGHT, false, 0.44f), match());
        markerBar = new View(this);
        GradientDrawable bar = new GradientDrawable();
        bar.setCornerRadius(Ui.dp(2));
        bar.setColor(0x00000000);
        markerBar.setBackground(bar);
        FrameLayout.LayoutParams mb = at(Ui.dp(22), Ui.dp(4), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mb.bottomMargin = Ui.dp(5);
        marker.addView(markerBar, mb);
        Ui.pressable(marker, 0.86f, () -> openSheet(colourPage(true)));
        group(row, bold, italic, underline, strike, colour, marker);

        alignLeft = tool(new GlyphIcon(this, GlyphIcon.ALIGN_LEFT, false, 0.44f), () -> align(RichText.LEFT));
        alignCenter = tool(new GlyphIcon(this, GlyphIcon.ALIGN_CENTER, false, 0.44f), () -> align(RichText.CENTER));
        alignRight = tool(new GlyphIcon(this, GlyphIcon.ALIGN_RIGHT, false, 0.44f), () -> align(RichText.RIGHT));
        group(row, alignLeft, alignCenter, alignRight);

        bullets = tool(new GlyphIcon(this, GlyphIcon.BULLETS, false, 0.44f), () -> list(RichText.BULLET));
        checks = tool(new GlyphIcon(this, GlyphIcon.CHECKLIST, false, 0.44f), () -> list(RichText.CHECK));
        numbers = tool(new GlyphIcon(this, GlyphIcon.NUMBERS, false, 0.44f), () -> list(RichText.NUMBER));
        group(row, bullets, checks, numbers);

        group(row,
                tool(new GlyphIcon(this, GlyphIcon.OUTDENT, false, 0.44f), () -> indent(-1)),
                tool(new GlyphIcon(this, GlyphIcon.INDENT, false, 0.44f), () -> indent(1)),
                tool(new GlyphIcon(this, GlyphIcon.CLEAR_FORMAT, false, 0.44f), this::clearFormatting));

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(row, new FrameLayout.LayoutParams(-2, -1));
        FrameLayout capsule = new FrameLayout(this);
        capsule.setBackground(new Ui.Glass(-1, Ui.GLASS));
        capsule.addView(scroll, at(-2, -1, Gravity.CENTER));
        FrameLayout.LayoutParams p = at(-1, Ui.dp(60), Gravity.TOP);
        p.topMargin = Ui.dp(96);
        p.leftMargin = p.rightMargin = Ui.dp(28);
        root.addView(capsule, p);
    }

    private void group(LinearLayout row, View... items) {
        LinearLayout g = new LinearLayout(this);
        g.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : items) g.addView(v, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        addGroup(row, g);
    }

    /** Groups are separated by a short column of three dots. */
    private void addGroup(LinearLayout row, View g) {
        if (row.getChildCount() > 0) {
            LinearLayout sep = new LinearLayout(this);
            sep.setOrientation(LinearLayout.VERTICAL);
            sep.setGravity(Gravity.CENTER);
            for (int i = 0; i < 3; i++) {
                View dot = new View(this);
                GradientDrawable d = new GradientDrawable();
                d.setShape(GradientDrawable.OVAL);
                d.setColor(0x40FFFFFF);
                dot.setBackground(d);
                LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(Ui.dp(3), Ui.dp(3));
                dp.topMargin = dp.bottomMargin = Ui.dp(2);
                sep.addView(dot, dp);
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(24), -1);
            row.addView(sep, p);
        }
        row.addView(g);
    }

    private void buildTouchpad(FrameLayout.LayoutParams where) {
        touchpad = new FrameLayout(this);
        touchpad.setBackground(new Ui.Glass(Ui.dp(18), Ui.GLASS));
        LinearLayout hint = new LinearLayout(this);
        hint.setOrientation(LinearLayout.VERTICAL);
        hint.setGravity(Gravity.CENTER);
        DotText word = new DotText(this, Ui.dp(4), Ui.WHITE, true);
        word.setText("TOUCHPAD");
        hint.addView(word);
        TextView how = text(14, 0x99FFFFFF, false);
        how.setSingleLine(false);
        how.setText("Type on your keyboard. Tap to place the cursor, drag to select, two fingers to scroll.");
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
        hp.topMargin = Ui.dp(18);
        hint.addView(how, hp);
        touchpad.addView(hint, at(-1, -2, Gravity.CENTER));
        touchpad.setOnTouchListener((v, e) -> padTouch(e));
        touchpad.setVisibility(View.GONE);
        root.addView(touchpad, new FrameLayout.LayoutParams(where));
    }

    /** Switches the tablet between showing the page and being a touchpad for the monitor. */
    private void setRemote(boolean on) {
        remote = on && mirror != null;
        page.animate().alpha(remote ? 0f : 1f).setDuration(260).start();
        if (remote) {
            touchpad.setAlpha(0f);
            touchpad.setVisibility(View.VISIBLE);
            touchpad.animate().alpha(1f).setDuration(260).start();
        } else {
            touchpad.setVisibility(View.GONE);
        }
        // The hidden editor keeps the keyboard focus, so typing still works.
        editor.requestFocus();
    }

    private int offsetAt(float x, float y) {
        float fx = Math.max(0, Math.min(1, x / touchpad.getWidth()));
        float fy = Math.max(0, Math.min(1, y / touchpad.getHeight()));
        float tx = fx * mirror.getWidth();
        float ty = mirrorScroll.getScrollY() + fy * mirrorScroll.getHeight();
        if (monPointer != null) {
            monPointer.setVisibility(View.VISIBLE);
            monPointer.setX(mirrorScroll.getX() + tx - monPointer.getWidth() / 2f);
            monPointer.setY(mirrorScroll.getY() + fy * mirrorScroll.getHeight() - monPointer.getHeight() / 2f);
        }
        return Math.max(0, Math.min(editor.length(), mirror.getOffsetForPosition(tx, ty)));
    }

    private boolean padTouch(MotionEvent e) {
        if (mirror == null) return false;
        if (e.getPointerCount() >= 2) {
            float y = (e.getY(0) + e.getY(1)) / 2;
            if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
                lastScrollY = y;
            } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                manualScroll = true;
                float factor = (float) mirrorScroll.getHeight() / touchpad.getHeight();
                mirrorScroll.scrollBy(0, Math.round((lastScrollY - y) * factor * 1.5f));
                lastScrollY = y;
            }
            dragAnchor = -1;
            return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragAnchor = offsetAt(e.getX(), e.getY());
                manualScroll = true;
                editor.setSelection(dragAnchor);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragAnchor >= 0) editor.setSelection(dragAnchor, offsetAt(e.getX(), e.getY()));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragAnchor = -1;
                if (monPointer != null) monPointer.setVisibility(View.INVISIBLE);
                editor.requestFocus();
                return true;
            default:
                return true;
        }
    }

    private void buildRail() {
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER);
        rail.setBackground(new Ui.Glass(-1, Ui.GLASS));
        rail.setPadding(0, Ui.dp(10), 0, Ui.dp(10));
        int s = Ui.dp(48);
        rail.addView(tool(new GlyphIcon(this, GlyphIcon.KEYBOARD, false, 0.48f), this::toggleKeyboard), new LinearLayout.LayoutParams(s, s));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(s, s);
        second.topMargin = Ui.dp(8);
        rail.addView(tool(new GlyphIcon(this, GlyphIcon.OUTLINE, false, 0.48f), () -> openSheet(outlinePage())), second);
        LinearLayout.LayoutParams third = new LinearLayout.LayoutParams(s, s);
        third.topMargin = Ui.dp(8);
        rail.addView(tool(new GlyphIcon(this, GlyphIcon.DOC, false, 0.46f), () -> {
            if (mirror == null) show("Show the document on the monitor to use the touchpad");
            else setRemote(!remote);
        }), third);
        FrameLayout.LayoutParams p = at(Ui.dp(64), -2, Gravity.START | Gravity.CENTER_VERTICAL);
        p.leftMargin = Ui.dp(28);
        root.addView(rail, p);
    }

    private void applyPageStyle() {
        boolean paper = prefs.getBoolean("paperTablet", false);
        page.setBackground(new Ui.Glass(Ui.dp(18), paper ? 0xFFF7F5EF : 0xF20B0B0D));
        editor.setTextColor(paper ? 0xFF1A1A1A : Ui.WHITE);
        editor.setHintTextColor(paper ? 0x661A1A1A : 0x66FFFFFF);
    }

    // ---------------------------------------------------------------- editing

    // A selection dragged backwards has its start after its end; formatting wants them in order.
    private int selStart() { return Math.max(0, Math.min(editor.getSelectionStart(), editor.getSelectionEnd())); }

    private int selEnd() { return Math.max(0, Math.max(editor.getSelectionStart(), editor.getSelectionEnd())); }

    /** Runs a change to the formatting without it counting as typing. */
    private void edit(Runnable change) {
        applying = true;
        try {
            change.run();
        } finally {
            applying = false;
        }
        changed();
        refreshToolbar();
    }

    private void inline(int kind) { edit(() -> RichText.toggle(editor.getText(), selStart(), selEnd(), kind)); }

    private void setValue(int kind, Integer value) { edit(() -> RichText.setValue(editor.getText(), selStart(), selEnd(), kind, value)); }

    private void list(int kind) { edit(() -> RichText.toggleList(editor.getText(), selStart(), selEnd(), kind)); }

    private void style(int style) { edit(() -> RichText.setStyle(editor.getText(), selStart(), selEnd(), style)); }

    private void align(int a) { edit(() -> RichText.setAlign(editor.getText(), selStart(), selEnd(), a)); }

    private void indent(int delta) { edit(() -> RichText.changeIndent(editor.getText(), selStart(), selEnd(), delta)); }

    private void clearFormatting() { edit(() -> RichText.clearFormatting(editor.getText(), selStart(), selEnd())); }

    private int currentSize() {
        Integer v = RichText.valueAt(editor.getText(), selStart(), selEnd(), RichText.SIZE);
        if (v != null) return v;
        int type = RichText.blockAt(editor.getText(), RichText.paragraph(editor.getText(), selStart())[0]);
        return type >= RichText.TITLE && type <= RichText.H3 ? RichText.STYLE_PT[type] : RichText.BASE_PT;
    }

    private void stepSize(int direction) {
        int now = currentSize(), next = now;
        if (direction > 0) { for (int s : SIZES) if (s > now) { next = s; break; } }
        else { for (int i = SIZES.length - 1; i >= 0; i--) if (SIZES[i] < now) { next = SIZES[i]; break; } }
        setValue(RichText.SIZE, next);
    }

    private void afterEdit(Editable e) {
        boolean enter = "\n".equals(inserted) && insertAt >= 0 && insertAt < e.length();
        if (enter) {
            int[] before = RichText.paragraph(e, insertAt);
            int type = RichText.blockAt(e, before[0]);
            if (before[0] == before[1] && RichText.isList(type)) {
                // Enter on an empty list item: step out one level, or end the list.
                e.delete(insertAt, insertAt + 1);
                RichText.normalize(e);
                int level = RichText.indentAt(e, before[0]);
                if (level > 0) RichText.setIndent(e, before[0], level - 1);
                else RichText.setBlock(e, before[0], RichText.NORMAL, false);
                editor.setSelection(Math.min(before[0], e.length()));
                inserted = "";
                return;
            }
        }
        RichText.normalize(e);
        if (enter) {
            int[] after = RichText.paragraph(e, insertAt + 1);
            int type = RichText.blockAt(e, after[0]);
            if (after[0] == after[1]) {
                // A new line after a heading is normal text; a new checklist item starts unticked.
                if (type >= RichText.TITLE && type <= RichText.H3) RichText.setBlock(e, after[0], RichText.NORMAL, false);
                else if (type == RichText.CHECK && RichText.checkedAt(e, after[0])) RichText.setBlock(e, after[0], RichText.CHECK, false);
            }
        }
        inserted = "";
    }

    /** Tapping a checkbox ticks it instead of moving the cursor. */
    private boolean tapCheckbox(MotionEvent ev) {
        Layout l = editor.getLayout();
        if (l == null) return false;
        int y = (int) ev.getY() - editor.getTotalPaddingTop() + editor.getScrollY();
        int line = l.getLineForVertical(y);
        int start = l.getLineStart(line);
        Editable e = editor.getText();
        int ps = RichText.paragraph(e, start)[0];
        if (ps != start || RichText.blockAt(e, ps) != RichText.CHECK) return false;
        float x = ev.getX() - editor.getTotalPaddingLeft() + editor.getScrollX();
        float boxStart = RichText.indentAt(e, ps) * RichText.margin;
        if (x < boxStart - Ui.dp(8) || x > boxStart + RichText.margin + Ui.dp(4)) return false;
        edit(() -> RichText.toggleChecked(e, ps));
        return true;
    }

    private void changed() {
        manualScroll = false;
        String signature = RichText.signature(editor.getText());
        if (!signature.equals(lastSignature)) {
            lastSignature = signature;
            dirty = true;
            setStatus("Saving...");
            handler.removeCallbacks(autosaveNow);
            handler.postDelayed(autosaveNow, 1200);
        }
        handler.removeCallbacks(mirrorNow);
        handler.postDelayed(mirrorNow, 40);
        handler.removeCallbacks(snapshotNow);
        handler.postDelayed(snapshotNow, 700);
    }

    private int wordCount() {
        String t = editor.getText().toString().trim();
        return t.isEmpty() ? 0 : t.split("\\s+").length;
    }

    private void setStatus(String state) {
        saveState = state;
        int n = wordCount();
        status.setText(state + "  ·  " + n + (n == 1 ? " word" : " words"));
        if (monStatus != null) monStatus.setText(status.getText());
    }

    private void setActive(View v, boolean on) {
        v.setBackground(on ? new Ui.Glass(Ui.dp(12), 0x40FFFFFF) : null);
    }

    /** Makes the toolbars (tablet and monitor) show the formatting where the cursor is, like Docs. */
    private void refreshToolbar() {
        Editable e = editor.getText();
        int s = selStart(), t = selEnd();
        int ps = RichText.paragraph(e, s)[0];
        int type = RichText.blockAt(e, ps);
        String styleName = type == RichText.TITLE ? "TITLE" : type == RichText.H1 ? "HEADING 1"
                : type == RichText.H2 ? "HEADING 2" : type == RichText.H3 ? "HEADING 3" : "NORMAL";
        String size = String.valueOf(currentSize());
        int a = RichText.alignAt(e, ps);
        boolean[] active = {
                RichText.valueAt(e, s, t, RichText.BOLD) != null, RichText.valueAt(e, s, t, RichText.ITALIC) != null,
                RichText.valueAt(e, s, t, RichText.UNDERLINE) != null, RichText.valueAt(e, s, t, RichText.STRIKE) != null,
                a == RichText.LEFT, a == RichText.CENTER, a == RichText.RIGHT,
                type == RichText.BULLET, type == RichText.CHECK, type == RichText.NUMBER};
        Integer c = RichText.valueAt(e, s, t, RichText.COLOR);
        Integer m = RichText.valueAt(e, s, t, RichText.HIGHLIGHT);
        styleLabel.setText(styleName);
        sizeLabel.setText(size);
        GlyphIcon[] mine = {bold, italic, underline, strike, alignLeft, alignCenter, alignRight, bullets, checks, numbers};
        for (int i = 0; i < mine.length; i++) setActive(mine[i], active[i]);
        colour.setBarColor(c == null ? Ui.WHITE : c);
        ((GradientDrawable) markerBar.getBackground()).setColor(m == null ? 0x00000000 : m);
        if (monTools != null) {
            monStyle.setText(styleName);
            monSize.setText(size);
            for (int i = 0; i < monTools.length; i++) {
                monTools[i].setBackground(active[i] ? new Ui.Glass(Math.max(1, Math.round(monTools[i].getHeight() * 0.28f)), 0x40FFFFFF) : null);
            }
            monColour.setBarColor(c == null ? Ui.WHITE : c);
            ((GradientDrawable) monMarker.getBackground()).setColor(m == null ? 0x00000000 : m);
        }
    }

    // ---------------------------------------------------------------- undo

    private void snapshot() {
        handler.removeCallbacks(snapshotNow);
        SpannableStringBuilder copy = new SpannableStringBuilder(editor.getText());
        if (historyAt >= 0 && RichText.signature(history.get(historyAt)).equals(RichText.signature(copy))) return;
        while (history.size() > historyAt + 1) {
            history.remove(history.size() - 1);
            historyCaret.remove(historyCaret.size() - 1);
        }
        history.add(copy);
        historyCaret.add(selEnd());
        if (history.size() > 100) {
            history.remove(0);
            historyCaret.remove(0);
        }
        historyAt = history.size() - 1;
    }

    private void undo() {
        snapshot();
        if (historyAt > 0) restore(--historyAt);
    }

    private void redo() {
        if (historyAt < history.size() - 1) restore(++historyAt);
    }

    private void restore(int at) {
        applying = true;
        try {
            editor.setText(new SpannableStringBuilder(history.get(at)));
            editor.setSelection(Math.min(historyCaret.get(at), editor.length()));
        } finally {
            applying = false;
        }
        changed();
        refreshToolbar();
    }

    // ---------------------------------------------------------------- monitor

    private float monitorTextPx() {
        int[] size = monitorSize();
        return MONITOR_SIZES[prefs.getInt("size", 1)] * Math.min(size[0], size[1]) / 1080f;
    }

    private void toggleMonitor() {
        if (StageService.showing(WriteActivity.class)) stopShowing();
        else stage();
    }

    private void stage() {
        if (!ensureMonitor()) return;
        wantMonitor = true;
        boolean paper = prefs.getBoolean("paper", false);
        int[] size = monitorSize();
        float px = monitorTextPx();
        mirrorScale = px / editor.getTextSize();
        StageService.show(this, WriteActivity.class, ctx -> {
            buildMonitorEditor(ctx, size, px, paper);
            handler.post(() -> {
                updateMirror();
                refreshToolbar();
                updateOutline();
                setStatus(saveState);
                setRemote(true);
            });
            return monitorRoot;
        });
    }

    /** Title bar, toolbar, outline and page, laid out for the monitor and sized from its height. */
    private void buildMonitorEditor(Context ctx, int[] size, float px, boolean paper) {
        float u = size[1] / 1080f;
        FrameLayout f = new FrameLayout(ctx);
        f.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xFF16161B, 0xFF08080A, 0xFF1A1416}));

        LinearLayout names = new LinearLayout(ctx);
        names.setOrientation(LinearLayout.VERTICAL);
        monTitle = new TextView(ctx);
        monTitle.setTextColor(Ui.WHITE);
        monTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30 * u);
        monTitle.setSingleLine(true);
        monTitle.setText(stem(fileName));
        monStatus = new TextView(ctx);
        monStatus.setTextColor(0x99FFFFFF);
        monStatus.setTextSize(TypedValue.COMPLEX_UNIT_PX, 16 * u);
        names.addView(monTitle);
        names.addView(monStatus);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        np.leftMargin = Math.round(48 * u);
        np.topMargin = Math.round(26 * u);
        f.addView(names, np);

        // Toolbar: the same tools as the tablet, showing what is active.
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int tool = Math.round(44 * u);
        monStyle = new DotText(ctx, 2.4f * u, Ui.WHITE, false);
        monSize = new DotText(ctx, 2.6f * u, Ui.WHITE, false);
        monColour = GlyphIcon.label(ctx, "A", GlyphIcon.DECO_BAR);
        monMarker = new View(ctx);
        GradientDrawable bar = new GradientDrawable();
        bar.setCornerRadius(2 * u);
        bar.setColor(0x00000000);
        monMarker.setBackground(bar);
        monTools = new GlyphIcon[] {
                GlyphIcon.label(ctx, "B", GlyphIcon.DECO_NONE), GlyphIcon.label(ctx, "I", GlyphIcon.DECO_NONE),
                GlyphIcon.label(ctx, "U", GlyphIcon.DECO_UNDERLINE), GlyphIcon.label(ctx, "S", GlyphIcon.DECO_STRIKE),
                new GlyphIcon(ctx, GlyphIcon.ALIGN_LEFT, false, 0.44f), new GlyphIcon(ctx, GlyphIcon.ALIGN_CENTER, false, 0.44f),
                new GlyphIcon(ctx, GlyphIcon.ALIGN_RIGHT, false, 0.44f), new GlyphIcon(ctx, GlyphIcon.BULLETS, false, 0.44f),
                new GlyphIcon(ctx, GlyphIcon.CHECKLIST, false, 0.44f), new GlyphIcon(ctx, GlyphIcon.NUMBERS, false, 0.44f)};
        FrameLayout stylePill = new FrameLayout(ctx);
        stylePill.setBackground(new Ui.Glass(-1, 0x1AFFFFFF));
        stylePill.addView(monStyle, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        FrameLayout sizeBox = new FrameLayout(ctx);
        sizeBox.setBackground(new Ui.Glass(10 * u, 0x1AFFFFFF));
        sizeBox.addView(monSize, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        FrameLayout marker = new FrameLayout(ctx);
        marker.addView(new GlyphIcon(ctx, GlyphIcon.HIGHLIGHT, false, 0.44f), new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams mb = new FrameLayout.LayoutParams(Math.round(22 * u), Math.round(4 * u), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mb.bottomMargin = Math.round(5 * u);
        marker.addView(monMarker, mb);
        View[][] groups = {
                {new GlyphIcon(ctx, GlyphIcon.UNDO, false, 0.5f), new GlyphIcon(ctx, GlyphIcon.REDO, false, 0.5f)},
                {stylePill}, {sizeBox},
                {monTools[0], monTools[1], monTools[2], monTools[3], monColour, marker},
                {monTools[4], monTools[5], monTools[6]},
                {monTools[7], monTools[8], monTools[9]},
                {new GlyphIcon(ctx, GlyphIcon.OUTDENT, false, 0.44f), new GlyphIcon(ctx, GlyphIcon.INDENT, false, 0.44f),
                        new GlyphIcon(ctx, GlyphIcon.CLEAR_FORMAT, false, 0.44f)}};
        for (int g = 0; g < groups.length; g++) {
            if (g > 0) row.addView(new View(ctx), new LinearLayout.LayoutParams(Math.round(26 * u), 1));
            for (View v : groups[g]) {
                int w = v == stylePill ? Math.round(116 * u) : v == sizeBox ? Math.round(52 * u) : tool;
                int h = v == stylePill || v == sizeBox ? Math.round(40 * u) : tool;
                row.addView(v, new LinearLayout.LayoutParams(w, h));
            }
        }
        FrameLayout capsule = new FrameLayout(ctx);
        capsule.setBackground(new Ui.Glass(-1, Ui.GLASS));
        capsule.setPadding(Math.round(20 * u), 0, Math.round(20 * u), 0);
        capsule.addView(row, new FrameLayout.LayoutParams(-2, -1, Gravity.CENTER));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, Math.round(60 * u), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cp.topMargin = Math.round(104 * u);
        f.addView(capsule, cp);

        // Outline of headings on the left, like Docs' document outline.
        monOutline = new LinearLayout(ctx);
        monOutline.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(Math.round(300 * u), -2, Gravity.TOP | Gravity.START);
        op.leftMargin = Math.round(48 * u);
        op.topMargin = Math.round(200 * u);
        f.addView(monOutline, op);

        // The page.
        int pageWidth = Math.min(Math.round(size[0] * 0.56f), Math.round(1100 * u));
        FrameLayout pageFrame = new FrameLayout(ctx);
        pageFrame.setBackground(new Ui.Glass(18 * u, paper ? 0xFFF7F5EF : 0xF20B0B0D));
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        MirrorText text = new MirrorText(ctx);
        text.setTextColor(paper ? 0xFF1A1A1A : 0xFFF2F2F2);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        text.setLineSpacing(0, 1.3f);
        int side = Math.round(72 * u);
        text.setPadding(side, Math.round(64 * u), side, Math.round(size[1] * 0.5f));
        scroll.addView(text);
        pageFrame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        monPointer = new View(ctx);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(Math.round(3 * u), Ui.RED);
        ring.setColor(0x33E5342B);
        monPointer.setBackground(ring);
        monPointer.setVisibility(View.INVISIBLE);
        int dot = Math.round(28 * u);
        pageFrame.addView(monPointer, new FrameLayout.LayoutParams(dot, dot));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(pageWidth, -1, Gravity.CENTER_HORIZONTAL);
        pp.topMargin = Math.round(192 * u);
        f.addView(pageFrame, pp);

        mirror = text;
        mirrorScroll = scroll;
        monitorRoot = f;
    }

    /** Lists headings on the monitor and marks the one the cursor is under. */
    private void updateOutline() {
        if (monOutline == null) return;
        Context ctx = monOutline.getContext();
        float u = monitorSize()[1] / 1080f;
        monOutline.removeAllViews();
        DotText heading = new DotText(ctx, 2.4f * u, 0x99FFFFFF, false);
        heading.setText("OUTLINE");
        monOutline.addView(heading);
        Editable e = editor.getText();
        int caret = selStart(), current = -1, ps = 0;
        ArrayList<int[]> found = new ArrayList<>();
        while (true) {
            int pe = RichText.paragraph(e, ps)[1], type = RichText.blockAt(e, ps);
            if (type >= RichText.TITLE && type <= RichText.H3 && pe > ps) {
                found.add(new int[] {ps, pe, type});
                if (ps <= caret) current = found.size() - 1;
            }
            if (pe >= e.length()) break;
            ps = pe + 1;
        }
        for (int i = 0; i < found.size(); i++) {
            int[] h = found.get(i);
            TextView t = new TextView(ctx);
            t.setText(e.subSequence(h[0], h[1]).toString());
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17 * u);
            t.setTextColor(i == current ? Ui.WHITE : 0x88FFFFFF);
            if (i == current) t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(Math.round(18 * u * Math.max(0, h[2] - RichText.H1)), Math.round(10 * u), 0, 0);
            monOutline.addView(t);
        }
    }

    private void updateMirror() {
        if (mirror == null) return;
        mirror.setText(RichText.scaledCopy(editor.getText(), mirrorScale));
        int a = Math.max(0, editor.getSelectionStart()), b = Math.max(0, editor.getSelectionEnd());
        mirror.caret = b;
        mirror.selectionStart = a == b ? -1 : a;
        mirror.invalidate();
        handler.removeCallbacks(outlineNow);
        handler.postDelayed(outlineNow, 300);
        if (manualScroll) return;
        mirror.post(() -> {
            Layout l = mirror == null ? null : mirror.getLayout();
            if (l == null) return;
            int line = l.getLineForOffset(Math.min(mirror.caret, mirror.length()));
            int y = l.getLineTop(line) + mirror.getTotalPaddingTop();
            int target = Math.max(0, y - (int) (mirrorScroll.getHeight() * 0.4f));
            if (Math.abs(target - mirrorScroll.getScrollY()) > l.getLineBottom(line) - l.getLineTop(line)) {
                mirrorScroll.smoothScrollTo(0, target);
            }
        });
    }

    private void stopShowing() {
        StageService.stop(this);
        wantMonitor = false;
        mirror = null;
        monTools = null;
        monTitle = monStatus = null;
        monOutline = null;
        monPointer = null;
        setRemote(false);
        show("Stopped showing on the monitor");
    }

    private void toggleKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        editor.requestFocus();
        if (!imm.hideSoftInputFromWindow(editor.getWindowToken(), 0)) imm.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
    }

    // ---------------------------------------------------------------- files

    private void setDocument(SpannableStringBuilder text, String name, Uri uri, boolean own) {
        applying = true;
        try {
            editor.setText(text);
            editor.setSelection(editor.length());
        } finally {
            applying = false;
        }
        fileName = name;
        file = uri;
        ownFile = own;
        docTitle.setText(stem(name));
        if (monTitle != null) monTitle.setText(stem(name));
        lastSignature = RichText.signature(editor.getText());
        dirty = false;
        history.clear();
        historyCaret.clear();
        historyAt = -1;
        snapshot();
        setStatus(own ? "Saved to " + name : "Saved on this tablet");
        updateMirror();
        refreshToolbar();
    }

    private void newDocument() {
        setDocument(new SpannableStringBuilder(), "Untitled document", null, false);
        saveDraft();
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        return "Document";
    }

    private static String stem(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private void openFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {DOCX, "text/markdown", "text/plain", "text/x-markdown", "application/octet-stream"});
        startActivityForResult(i, OPEN);
    }

    private void saveAs(boolean docx) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(docx ? DOCX : "text/markdown");
        i.putExtra(Intent.EXTRA_TITLE, stem(fileName) + (docx ? ".docx" : ".md"));
        startActivityForResult(i, docx ? SAVE_DOCX : SAVE_MD);
    }

    /** Saves to the file this app created; files opened from elsewhere are never overwritten. */
    private void save() {
        if (file != null && ownFile) {
            write(file, fileName.toLowerCase().endsWith(".docx"), true);
        } else {
            openSheet(savePage());
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == OPEN) {
            read(uri);
        } else {
            fileName = displayName(uri);
            file = uri;
            ownFile = true;
            docTitle.setText(stem(fileName));
            write(uri, request == SAVE_DOCX, true);
        }
    }

    private void read(Uri uri) {
        String name = displayName(uri);
        String lower = name.toLowerCase();
        boolean docx = lower.endsWith(".docx");
        worker.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                SpannableStringBuilder text;
                if (docx) {
                    text = RichText.fromDocx(in);
                } else {
                    java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                    byte[] chunk = new byte[16384];
                    for (int n; (n = in.read(chunk)) > 0; ) buffer.write(chunk, 0, n);
                    String body = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                    boolean markdown = lower.endsWith(".md") || lower.endsWith(".markdown");
                    text = markdown ? RichText.fromMarkdown(body, true)
                            : RichText.fromMarkdown(body.replace("\\", "\\\\").replace("*", "\\*").replace("_", "\\_").replace("~", "\\~"), false);
                }
                handler.post(() -> {
                    setDocument(text, name, uri, false);
                    saveDraft();
                    if (docx) show("Opened a copy. Tables, images and page layout aren't kept; Save makes a new file.");
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not open this file: " + e.getMessage()));
            }
        });
    }

    private void write(Uri uri, boolean docx, boolean tell) {
        final SpannableStringBuilder copy = new SpannableStringBuilder(editor.getText());
        final String name = fileName;
        worker.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (docx) RichText.toDocx(copy, out);
                else out.write(RichText.toMarkdown(copy, true).getBytes(StandardCharsets.UTF_8));
                handler.post(() -> {
                    dirty = false;
                    setStatus("Saved to " + name);
                    if (tell) show("Saved " + name);
                });
            } catch (Exception e) {
                handler.post(() -> {
                    setStatus("Not saved to file");
                    show("Could not save: " + e.getMessage());
                });
            }
        });
    }

    /** Like Docs: every change is kept on the tablet, and in your file if this app created it. */
    private void autosave() {
        saveDraft();
        if (file != null && ownFile) write(file, fileName.toLowerCase().endsWith(".docx"), false);
        else {
            dirty = false;
            setStatus("Saved on this tablet");
        }
    }

    private void saveDraft() {
        final SpannableStringBuilder copy = new SpannableStringBuilder(editor.getText());
        prefs.edit().putString("name", fileName).putString("uri", file == null ? null : file.toString())
                .putBoolean("own", ownFile).apply();
        worker.execute(() -> {
            File target = new File(getFilesDir(), "draft.docx"), temp = new File(getFilesDir(), "draft.tmp");
            try (OutputStream out = new FileOutputStream(temp)) {
                RichText.toDocx(copy, out);
            } catch (Exception e) {
                return;
            }
            // Replace the old draft only once the new one is fully written.
            if (!temp.renameTo(target)) {
                target.delete();
                temp.renameTo(target);
            }
        });
    }

    private void loadDraft() {
        SpannableStringBuilder text = new SpannableStringBuilder();
        File docx = new File(getFilesDir(), "draft.docx"), md = new File(getFilesDir(), "draft.md");
        try {
            if (docx.exists()) {
                try (InputStream in = new FileInputStream(docx)) { text = RichText.fromDocx(in); }
            } else if (md.exists()) {
                byte[] all = new byte[(int) md.length()];
                try (InputStream in = new FileInputStream(md)) {
                    int n = 0;
                    while (n < all.length) {
                        int r = in.read(all, n, all.length - n);
                        if (r < 0) break;
                        n += r;
                    }
                }
                text = RichText.fromMarkdown(new String(all, StandardCharsets.UTF_8), false);
            }
        } catch (Exception ignored) { }
        String uri = prefs.getString("uri", null);
        String name = prefs.getString("name", "Untitled document");
        if (name.equals("Untitled")) name = "Untitled document";
        setDocument(text, name, uri == null ? null : Uri.parse(uri), prefs.getBoolean("own", false));
    }

    // ---------------------------------------------------------------- sheets

    private Page savePage() {
        return new Page("SAVE AS", list -> {
            action(list, "Word document (.docx)", () -> {
                closeSheet();
                saveAs(true);
            });
            action(list, "Markdown (.md)", () -> {
                closeSheet();
                saveAs(false);
            });
        });
    }

    private Page renamePage() {
        return new Page("RENAME", list -> {
            LinearLayout r = rowShell(list);
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setText(stem(fileName));
            input.setTextColor(Ui.WHITE);
            input.setBackground(null);
            input.setSelectAllOnFocus(true);
            r.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
            action(list, "Rename", () -> {
                String name = input.getText().toString().trim();
                if (!name.isEmpty()) rename(name);
                closeSheet();
            });
            input.requestFocus();
        });
    }

    private void rename(String name) {
        String ext = fileName.contains(".") ? fileName.substring(fileName.lastIndexOf('.')) : "";
        if (file != null && ownFile) {
            try {
                Uri renamed = DocumentsContract.renameDocument(getContentResolver(), file, name + ext);
                if (renamed != null) file = renamed;
            } catch (Exception e) {
                show("Renamed here; the file keeps its old name");
            }
        }
        fileName = name + ext;
        docTitle.setText(name);
        if (monTitle != null) monTitle.setText(name);
        saveDraft();
    }

    private Page stylePage() {
        return new Page("STYLE", list -> {
            int now = RichText.blockAt(editor.getText(), RichText.paragraph(editor.getText(), selStart())[0]);
            for (int st = RichText.NORMAL; st <= RichText.H3; st++) {
                final int choice = st;
                LinearLayout r = rowShell(list);
                TextView t = label(RichText.STYLE_NAMES[st], Ui.WHITE);
                t.setTextSize(st == RichText.TITLE ? 24 : st == RichText.H1 ? 21 : st == RichText.H2 ? 18 : 16);
                if (st >= RichText.H1) t.setTypeface(Typeface.DEFAULT_BOLD);
                r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                GlyphIcon check = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.6f);
                check.setColor(Ui.RED);
                check.setVisibility(now == st || (st == RichText.NORMAL && RichText.isList(now)) ? View.VISIBLE : View.INVISIBLE);
                r.addView(check, new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
                Ui.pressable(r, 0.97f, () -> {
                    style(choice);
                    closeSheet();
                });
            }
        });
    }

    private Page sizePage() {
        return new Page("FONT SIZE", list -> {
            int now = currentSize();
            for (int s : SIZES) choice(list, String.valueOf(s), s == now, () -> setValue(RichText.SIZE, s));
        });
    }

    private Page colourPage(boolean highlight) {
        return new Page(highlight ? "HIGHLIGHT" : "TEXT COLOUR", list -> {
            Integer now = RichText.valueAt(editor.getText(), selStart(), selEnd(), highlight ? RichText.HIGHLIGHT : RichText.COLOR);
            int[] colours = highlight ? MARKERS : COLOURS;
            String[] names = highlight ? MARKER_NAMES : COLOUR_NAMES;
            swatch(list, highlight ? "None" : "Default", 0, now == null, () -> setValue(highlight ? RichText.HIGHLIGHT : RichText.COLOR, null));
            for (int i = 0; i < colours.length; i++) {
                final int c = colours[i];
                swatch(list, names[i], c, now != null && now == c, () -> setValue(highlight ? RichText.HIGHLIGHT : RichText.COLOR, c));
            }
        });
    }

    private void swatch(LinearLayout list, String name, int colour, boolean selected, Runnable action) {
        LinearLayout r = rowShell(list);
        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        if (colour == 0) d.setStroke(Ui.dp(2), 0x80FFFFFF); else d.setColor(colour);
        dot.setBackground(d);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22));
        dp.rightMargin = Ui.dp(16);
        r.addView(dot, dp);
        r.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        GlyphIcon check = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.6f);
        check.setColor(Ui.RED);
        check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        r.addView(check, new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        Ui.pressable(r, 0.97f, () -> {
            action.run();
            closeSheet();
        });
    }

    /** Headings in the document; tapping one jumps there. */
    private Page outlinePage() {
        return new Page("OUTLINE", list -> {
            Editable e = editor.getText();
            int ps = 0, found = 0;
            while (true) {
                int pe = RichText.paragraph(e, ps)[1];
                int type = RichText.blockAt(e, ps);
                if (type >= RichText.TITLE && type <= RichText.H3 && pe > ps) {
                    final int at = ps;
                    LinearLayout r = rowShell(list);
                    r.setPadding(Ui.dp(24 + 20 * Math.max(0, type - RichText.H1)), 0, Ui.dp(24), 0);
                    TextView t = label(e.subSequence(ps, pe).toString(), type <= RichText.H1 ? Ui.WHITE : 0xCCFFFFFF);
                    if (type <= RichText.H1) t.setTypeface(Typeface.DEFAULT_BOLD);
                    r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                    Ui.pressable(r, 0.97f, () -> {
                        closeSheet();
                        editor.requestFocus();
                        editor.setSelection(at);
                    });
                    found++;
                }
                if (pe >= e.length()) break;
                ps = pe + 1;
            }
            if (found == 0) {
                LinearLayout r = rowShell(list);
                r.addView(label("Headings you add appear here", 0x99FFFFFF));
            }
        });
    }

    private Page settings() {
        return new Page("DOCUMENT", list -> {
            row(list, "Save as", "", () -> push(savePage()));
            action(list, "Open", () -> confirmThen(this::openFile));
            action(list, "New document", () -> confirmThen(this::newDocument));
            toggle(list, "Paper page on tablet", prefs.getBoolean("paperTablet", false), on -> {
                prefs.edit().putBoolean("paperTablet", on).apply();
                applyPageStyle();
            });
            toggle(list, "Paper page on monitor", prefs.getBoolean("paper", false), on -> {
                prefs.edit().putBoolean("paper", on).apply();
                if (StageService.showing(WriteActivity.class)) stage();
            });
            row(list, "Text size on monitor", new String[] {"Small", "Medium", "Large"}[prefs.getInt("size", 1)],
                    () -> push(new Page("MONITOR TEXT", l -> {
                        String[] names = {"Small", "Medium", "Large"};
                        for (int i = 0; i < names.length; i++) {
                            final int level = i;
                            choice(l, names[i], prefs.getInt("size", 1) == i, () -> {
                                prefs.edit().putInt("size", level).apply();
                                if (StageService.showing(WriteActivity.class)) stage();
                            });
                        }
                    })));
            if (StageService.showing(WriteActivity.class)) {
                danger(list, "Stop showing on monitor", () -> {
                    stopShowing();
                    closeSheet();
                });
            }
        });
    }

    /** Opening or starting a document replaces this one; files this app saved are already up to date. */
    private void confirmThen(Runnable action) {
        boolean safe = editor.length() == 0 || (file != null && ownFile && !dirty);
        if (safe) {
            closeSheet();
            action.run();
            return;
        }
        Page ask = new Page("REPLACE THIS DOCUMENT?", l -> {
            danger(l, "Replace it", () -> {
                closeSheet();
                action.run();
            });
            action(l, "Save it first", () -> {
                closeSheet();
                save();
            });
        });
        if (pages.isEmpty()) openSheet(ask); else push(ask);
    }

    // ---------------------------------------------------------------- keys

    @Override
    protected boolean onKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        Editable text = editor.getText();
        if (!e.isCtrlPressed() && !e.isAltPressed()) {
            int ps = RichText.paragraph(text, selStart())[0];
            boolean listItem = RichText.isList(RichText.blockAt(text, ps));
            if (code == KeyEvent.KEYCODE_TAB) {
                if (down) {
                    if (listItem) indent(e.isShiftPressed() ? -1 : 1);
                    else if (!e.isShiftPressed()) text.replace(selStart(), selEnd(), "\t");
                }
                return true;
            }
            if (code == KeyEvent.KEYCODE_DEL && selStart() == selEnd() && selStart() == ps
                    && (listItem || RichText.indentAt(text, ps) > 0)) {
                // Backspace at the start of a list item removes the bullet, then the indent.
                if (down) {
                    if (listItem) edit(() -> RichText.setBlock(text, ps, RichText.NORMAL, false));
                    else edit(() -> RichText.setIndent(text, ps, RichText.indentAt(text, ps) - 1));
                }
                return true;
            }
            return false;
        }
        boolean ctrl = e.isCtrlPressed(), shift = e.isShiftPressed(), alt = e.isAltPressed();
        Runnable action = null;
        if (ctrl && !alt) {
            switch (code) {
                case KeyEvent.KEYCODE_B: action = () -> inline(RichText.BOLD); break;
                case KeyEvent.KEYCODE_I: action = () -> inline(RichText.ITALIC); break;
                case KeyEvent.KEYCODE_U: action = () -> inline(RichText.UNDERLINE); break;
                case KeyEvent.KEYCODE_Z: action = shift ? this::redo : this::undo; break;
                case KeyEvent.KEYCODE_Y: action = this::redo; break;
                case KeyEvent.KEYCODE_S: action = this::save; break;
                case KeyEvent.KEYCODE_O: action = () -> confirmThen(this::openFile); break;
                case KeyEvent.KEYCODE_N: action = () -> confirmThen(this::newDocument); break;
                case KeyEvent.KEYCODE_7: if (shift) action = () -> list(RichText.NUMBER); break;
                case KeyEvent.KEYCODE_8: if (shift) action = () -> list(RichText.BULLET); break;
                case KeyEvent.KEYCODE_9: if (shift) action = () -> list(RichText.CHECK); break;
                case KeyEvent.KEYCODE_L: if (shift) action = () -> align(RichText.LEFT); break;
                case KeyEvent.KEYCODE_E: if (shift) action = () -> align(RichText.CENTER); break;
                case KeyEvent.KEYCODE_R: if (shift) action = () -> align(RichText.RIGHT); break;
                case KeyEvent.KEYCODE_PERIOD: if (shift) action = () -> stepSize(1); break;
                case KeyEvent.KEYCODE_COMMA: if (shift) action = () -> stepSize(-1); break;
                case KeyEvent.KEYCODE_RIGHT_BRACKET: action = () -> indent(1); break;
                case KeyEvent.KEYCODE_LEFT_BRACKET: action = () -> indent(-1); break;
                case KeyEvent.KEYCODE_BACKSLASH: action = this::clearFormatting; break;
                default: break;
            }
        } else if (ctrl) {
            switch (code) {
                case KeyEvent.KEYCODE_0: action = () -> style(RichText.NORMAL); break;
                case KeyEvent.KEYCODE_1: action = () -> style(RichText.H1); break;
                case KeyEvent.KEYCODE_2: action = () -> style(RichText.H2); break;
                case KeyEvent.KEYCODE_3: action = () -> style(RichText.H3); break;
                default: break;
            }
        } else if (alt && shift && code == KeyEvent.KEYCODE_5) {
            action = () -> inline(RichText.STRIKE);
        }
        if (action == null) return false;
        if (down && e.getRepeatCount() == 0) action.run();
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (wantMonitor && !StageService.showing(WriteActivity.class) && PlayerService.monitor(this) != null
                && android.provider.Settings.canDrawOverlays(this)) {
            mirror = null;
            stage();
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(autosaveNow);
        if (dirty) autosave();
        super.onPause();
    }
}
