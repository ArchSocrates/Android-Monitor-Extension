package app.voyager;

import android.graphics.PointF;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.Path;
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
import android.text.Spanned;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.view.ScaleGestureDetector;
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
import java.util.Arrays;

/** A Google Docs-style editor: type on the tablet, read it large on the monitor. */
public class WriteActivity extends GlassActivity {
    /** Intent extra: start a new, empty document (asking first if the open one isn't saved). */
    static final String NEW = "new";
    private static final int OPEN = 1, SAVE_DOCX = 2, SAVE_MD = 3, IMAGE = 4, SAVE_PDF = 5;
    /** Paper sizes in twips (1/1440 inch), portrait, with Docs' names. */
    private static final String[] PAPER_NAMES = {"Letter (8.5\" × 11\")", "Legal (8.5\" × 14\")", "Tabloid (11\" × 17\")",
            "Statement (5.5\" × 8.5\")", "Executive (7.25\" × 10.5\")", "A3 (29.7 × 42 cm)", "A4 (21 × 29.7 cm)",
            "A5 (14.8 × 21 cm)", "B5 (17.6 × 25 cm)"};
    private static final int[][] PAPERS = {{12240, 15840}, {12240, 20160}, {15840, 24480}, {7920, 12240}, {10440, 15120},
            {16838, 23811}, {11906, 16838}, {8391, 11906}, {9979, 14175}};
    /** Margins: top, right, bottom, left. */
    private static final String[] MARGIN_NAMES = {"Normal (1\")", "Narrow (0.5\")", "Moderate (1\" × 0.75\")", "Wide (1\" × 2\")"};
    private static final int[][] MARGINS = {{1440, 1440, 1440, 1440}, {720, 720, 720, 720}, {1440, 1080, 1440, 1080}, {1440, 2880, 1440, 2880}};
    private static final float[] ZOOMS = {0, 1f, 1.25f, 1.5f};
    private static final String[] ZOOM_NAMES = {"Fit width", "100%", "125%", "150%"};
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final float[] MONITOR_SIZES = {22, 26, 32};
    private static final int[] SIZES = {8, 9, 10, 11, 12, 14, 18, 24, 30, 36, 48, 60, 72};
    private static final int[] COLOURS = {0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF00ACC1, 0xFF1E88E5, 0xFF8E24AA, 0xFFD81B60, 0xFF9E9E9E};
    private static final String[] COLOUR_NAMES = {"Red", "Orange", "Yellow", "Green", "Teal", "Blue", "Purple", "Pink", "Grey"};
    private static final int[] MARKERS = {0xFFFFF176, 0xFFA5D6A7, 0xFF90CAF9, 0xFFF48FB1, 0xFFFFCC80, 0xFFCE93D8};
    private static final String[] MARKER_NAMES = {"Yellow", "Green", "Blue", "Pink", "Orange", "Purple"};

    private EditText editor;
    private View page;
    private PaperView paper;
    private int pageLeft, pageRight;
    private Fonts fonts;
    /** Width, height, top, right, bottom, left margins in twips. */
    private int[] pageSetup = RichText.LETTER.clone();
    private float pxPerTwip = 1;
    private int pageGap;
    private RichText.PageSpan pageSpan;
    private boolean checkPages;
    private int pageFixes;
    private boolean caretOn = true;
    private final Paint caretPaint = new Paint();
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path selectionPath = new Path();
    private final Runnable blink = new Runnable() {
        public void run() {
            caretOn = !caretOn;
            editor.invalidate();
            handler.postDelayed(this, 530);
        }
    };
    private TextView docTitle;
    private TextView status;
    private SharedPreferences prefs;
    private boolean applying;
    private int insertAt = -1;
    private String inserted = "";

    // Toolbar pieces whose look follows the cursor.
    private LineText styleLabel;
    private LineText sizeLabel;
    private TextView fontLabel;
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
        private final Path selection = new Path();

        MirrorText(Context c) {
            super(c);
            caretPaint.setColor(Ui.RED);
            selectionPaint.setColor(0x553D7BFF);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (selectionStart >= 0 && selectionStart != caret && caret >= 0) {
                PaperView.drawSelection(c, this, selectionStart, caret, selectionPaint, selection);
            }
            super.onDraw(c);
            PaperView.drawCaret(c, this, caret, Math.max(2, getTextSize() * 0.09f), caretPaint);
        }
    }

    // The editor as shown on the monitor; null when not showing.
    private TextView monTitle, monStatus, monFont;
    private PaperView monPaper;
    private LineText monStyle, monSize;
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
        wantMonitor = Ui.sendToMonitor(this);
        fonts = Fonts.get(this);
        RichText.faces = fonts;
        caretPaint.setColor(0xFF1F1F1F);
        selectionPaint.setColor(0x4D3D7BFF);

        buildHeader();
        buildToolbar();
        buildRail();

        // The page: white paper sheets on the canvas, like Docs' print layout.
        editor = new EditText(this) {
            @Override
            protected void onSelectionChanged(int start, int end) {
                super.onSelectionChanged(start, end);
                caretOn = true;
                if (toolbarNow != null) {
                    handler.removeCallbacks(toolbarNow);
                    handler.postDelayed(toolbarNow, 30);
                    handler.removeCallbacks(mirrorNow);
                    handler.postDelayed(mirrorNow, 30);
                    handler.removeCallbacks(blink);
                    handler.postDelayed(blink, 530);
                }
            }

            @Override
            protected void onDraw(Canvas c) {
                PaperView.drawSelection(c, this, getSelectionStart(), getSelectionEnd(), selectionPaint, selectionPath);
                super.onDraw(c);
                if (caretOn && hasFocus() && getSelectionStart() == getSelectionEnd()) {
                    PaperView.drawCaret(c, this, getSelectionEnd(), Math.max(2, Ui.dp(1.5f)), caretPaint);
                }
            }

            @Override
            protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
                super.onFocusChanged(focused, direction, previous);
                handler.removeCallbacks(blink);
                caretOn = true;
                if (focused) handler.postDelayed(blink, 530);
                invalidate();
            }
        };
        editor.setBackground(null);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setHint("Start typing...");
        editor.setTypeface(fonts.variant(0, false, false));
        editor.setTextColor(0xFF1F1F1F);
        editor.setHintTextColor(0x661F1F1F);
        editor.setHighlightColor(0x00000000);
        editor.setIncludeFontPadding(false);
        editor.setLineSpacing(0, 1);
        // Set, not left to defaults, so an exported PDF (DocPdf) breaks lines exactly like this.
        editor.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
        editor.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            // The caret is drawn by onDraw, so it stays off the space between pages.
            GradientDrawable none = new GradientDrawable();
            none.setColor(0x00000000);
            none.setSize(Ui.dp(2), 1);
            editor.setTextCursorDrawable(none);
        }
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        editor.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setSingleLine(false);
        editor.setHorizontallyScrolling(false);
        editor.setVerticalScrollBarEnabled(false);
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
        editor.setOnTouchListener((v, ev) -> editorTouch(ev));
        // Partial re-layouts can leave later lines where an earlier page break put them; redo the pages then.
        editor.getViewTreeObserver().addOnPreDrawListener(this::checkPagination);

        paper = new PaperView(this, editor, Ui.dp(10));
        canvas = new FrameLayout(this);
        canvas.setClipChildren(false);
        canvas.setPadding(0, Ui.dp(14), 0, Ui.dp(240));
        canvas.addView(paper, at(-2, -2, Gravity.CENTER_HORIZONTAL));
        // Sideways too, for when the page is zoomed wider than the screen.
        HorizontalScrollView across = new HorizontalScrollView(this);
        across.setHorizontalScrollBarEnabled(false);
        across.setFillViewport(true);
        across.setOverScrollMode(View.OVER_SCROLL_NEVER);
        across.addView(canvas, new FrameLayout.LayoutParams(-2, -2));
        pageAcross = across;
        ScrollView scroll = new ScrollView(this) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                if (!pinchTouch(ev)) return super.dispatchTouchEvent(ev);
                if (!pinchSent) {
                    // The children are told their touch is over when two fingers start zooming.
                    pinchSent = true;
                    MotionEvent cancel = MotionEvent.obtain(ev);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    pinching = false;
                    pinchSent = false;
                }
                return true;
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(across, new FrameLayout.LayoutParams(-1, -2));
        pageScroll = scroll;
        pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                pinchScale = 1;
                canvas.setPivotX(pageAcross.getScrollX() + d.getFocusX());
                canvas.setPivotY(pageScroll.getScrollY() + d.getFocusY());
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float now = zoomNow();
                pinchScale = Math.max(MIN_ZOOM / now, Math.min(MAX_ZOOM / now, pinchScale * d.getScaleFactor()));
                canvas.setScaleX(pinchScale);
                canvas.setScaleY(pinchScale);
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                float fx = (pageAcross.getScrollX() + d.getFocusX()) / Math.max(1, canvas.getWidth());
                float fy = (pageScroll.getScrollY() + d.getFocusY()) / Math.max(1, canvas.getHeight());
                float scale = pinchScale;
                canvas.setScaleX(1);
                canvas.setScaleY(1);
                if (Math.abs(scale - 1) > 0.02f) zoomTo(zoomNow() * scale, fx, fy, d.getFocusX(), d.getFocusY());
            }
        });
        page = scroll;
        FrameLayout.LayoutParams pp = at(-1, -1, Gravity.TOP);
        pp.topMargin = Ui.dp(176);
        // The left rail needs room beside the page; on a phone the right side only needs a small gap.
        pageLeft = Ui.dp(104);
        pageRight = Ui.compact(this) ? Ui.dp(16) : Ui.dp(104);
        pp.leftMargin = pageLeft;
        pp.rightMargin = pageRight;
        root.addView(scroll, pp);
        // Above the pages, below the sheets.
        buildTablePanel();
        buildTouchpad(pp);

        finishLayout();
        loadDraft();
        // Opened from Recent files on the home screen.
        if (state == null && getIntent().getData() != null) read(getIntent().getData());
        else if (state == null && getIntent().getBooleanExtra(NEW, false)) handler.post(() -> confirmThen(this::newDocument));
    }

    // ---------------------------------------------------------------- pages

    /** Page size in pixels on the tablet: Docs' 100% is 96 pixels per inch. */
    private void setGeometry(int[] setup) {
        pageSetup = setup.clone();
        int avail = getResources().getDisplayMetrics().widthPixels - pageLeft - pageRight - 2 * Ui.dp(10);
        float zoom = zoomSetting();
        // Wider than the screen is fine: the page then scrolls sideways.
        int width = zoom == 0 ? avail : Math.round(setup[0] / 15f * Ui.dp(1) * zoom);
        pageWidthPx = width;
        pxPerTwip = width / (float) setup[0];
        int height = Math.round(setup[1] * pxPerTwip);
        int top = Math.round(setup[2] * pxPerTwip), right = Math.round(setup[3] * pxPerTwip);
        int bottom = Math.round(setup[4] * pxPerTwip), left = Math.round(setup[5] * pxPerTwip);
        pageGap = Ui.dp(14);
        RichText.pxPerPt = pxPerTwip * 20;
        RichText.margin = Math.round(720 * pxPerTwip);
        editor.setTextSize(TypedValue.COMPLEX_UNIT_PX, RichText.BASE_PT * RichText.pxPerPt);
        editor.setPadding(left, top, right, bottom);
        paper.setGeometry(width, height, pageGap);
        pageSpan = new RichText.PageSpan(height + pageGap, height - top - bottom, 0.15f,
                Math.round(3 * RichText.BASE_PT * RichText.pxPerPt));
        pageSpan.tops = offset -> {
            Layout l = editor.getLayout();
            return l == null ? 0 : l.getLineTop(l.getLineForOffset(offset));
        };
    }

    private int pageWidthPx = 1;

    private int contentWidth() { return Math.round((pageSetup[0] - pageSetup[3] - pageSetup[5]) * pxPerTwip); }

    private int contentHeight() { return Math.round((pageSetup[1] - pageSetup[2] - pageSetup[4]) * pxPerTwip); }

    /** Puts the page span on the whole text again, which also lays the text out again from the top. */
    private void installPageSpan() {
        Editable e = editor.getText();
        for (RichText.PageSpan old : e.getSpans(0, e.length(), RichText.PageSpan.class)) e.removeSpan(old);
        if (pageSpan != null) e.setSpan(pageSpan, 0, e.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        checkPages = true;
    }

    /** Replaces the editor's text without it counting as typing. */
    private void setEditorText(CharSequence text, int caret) {
        applying = true;
        try {
            editor.setText(text);
            installPageSpan();
            editor.setSelection(Math.max(0, Math.min(caret, editor.length())));
        } finally {
            applying = false;
        }
    }

    private boolean checkPagination() {
        if (!checkPages || pageSpan == null) return true;
        Layout l = editor.getLayout();
        if (l == null) return true;
        checkPages = false;
        Editable e = editor.getText();
        RichText.PageBreakSpan[] breaks = e.getSpans(0, e.length(), RichText.PageBreakSpan.class);
        int[] at = new int[breaks.length];
        for (int i = 0; i < breaks.length; i++) at[i] = e.getSpanStart(breaks[i]);
        Arrays.sort(at);
        for (int line = 0, n = l.getLineCount(); line < n; line++) {
            int start = l.getLineStart(line), end = l.getLineEnd(line);
            int k = Arrays.binarySearch(at, start);
            if (k < 0) k = -k - 1;
            boolean pageBreak = k < at.length && at[k] < end;
            if (!pageSpan.placed(l, line, pageBreak)) {
                // Lay out again from the top, at most twice per change, in case something disagrees.
                if (pageFixes++ >= 2) return true;
                installPageSpan();
                editor.requestLayout();
                return false;
            }
        }
        return true;
    }

    /** Applies a new page size or margins to the open document, rescaling everything in it. */
    private void changePage(int[] setup) {
        float before = RichText.pxPerPt;
        int caret = selEnd();
        setGeometry(setup);
        float f = RichText.pxPerPt / before;
        SpannableStringBuilder text = RichText.scaledCopy(editor.getText(), f);
        RichText.fitBlocks(text, RichText.pxPerPt, contentWidth(), contentHeight());
        for (int i = 0; i < history.size(); i++) {
            SpannableStringBuilder h = RichText.scaledCopy(history.get(i), f);
            RichText.fitBlocks(h, RichText.pxPerPt, contentWidth(), contentHeight());
            history.set(i, h);
        }
        setEditorText(text, caret);
        changed();
        refreshToolbar();
        if (StageService.showing(WriteActivity.class)) stage();
    }

    private boolean editorTouch(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
        }
        if (ev.getActionMasked() != MotionEvent.ACTION_UP) return false;
        if (tapCheckbox(ev)) return true;
        if (Math.hypot(ev.getX() - downX, ev.getY() - downY) < Ui.dp(10)) {
            Object span = objectAt(ev.getX(), ev.getY());
            if (span instanceof RichText.PictureSpan) handler.post(() -> openSheet(imagePage((RichText.PictureSpan) span)));
            else if (span instanceof RichText.TableSpan) {
                float x = ev.getX(), y = ev.getY();
                handler.post(() -> openTable((RichText.TableSpan) span, x, y));
            } else if (tableEditor != null) handler.post(this::closeTable);
        }
        return false;
    }

    // ---- pinch to zoom

    private static final float MIN_ZOOM = 0.4f, MAX_ZOOM = 3f;
    private ScaleGestureDetector pinch;
    private HorizontalScrollView pageAcross;
    private ScrollView pageScroll;
    private float pinchScale = 1;
    private boolean pinching, pinchSent;

    /** Zoom now, as a multiple of Docs' 100%. */
    private float zoomNow() {
        return pageWidthPx / Math.max(1f, pageSetup[0] / 15f * Ui.dp(1));
    }

    /** Feeds a touch to the pinch detector; true while two fingers are zooming (the page should not see the touch). */
    private boolean pinchTouch(MotionEvent ev) {
        if (pinch == null) return false;
        pinch.onTouchEvent(ev);
        if (pinch.isInProgress()) pinching = true;
        return pinching;
    }

    private float wheelZoom = 1;

    /** The page is laid out again for each zoom, so quick turns of the wheel are added up first. */
    @Override
    protected boolean onWheelZoom(float factor, MotionEvent e) {
        PointF p = inside(pageScroll, e);
        if (p == null) return false;
        if (wheelZoom == 1) handler.postDelayed(() -> {
            float by = wheelZoom;
            wheelZoom = 1;
            zoomTo(zoomNow() * by, (pageAcross.getScrollX() + p.x) / Math.max(1, canvas.getWidth()),
                    (pageScroll.getScrollY() + p.y) / Math.max(1, canvas.getHeight()), p.x, p.y);
        }, 80);
        wheelZoom *= factor;
        return true;
    }

    /** Zooms the page to this multiple of 100%, keeping the point (fx, fy) of the page under the fingers at (px, py). */
    private void zoomTo(float zoom, float fx, float fy, float px, float py) {
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        // Close to the width of the screen means "Fit width".
        float fit = fitWidthPx() / Math.max(1f, pageSetup[0] / 15f * Ui.dp(1));
        prefs.edit().putFloat("zoomf", Math.abs(zoom - fit) < 0.04f ? 0 : Math.round(zoom * 100) / 100f).apply();
        changePage(pageSetup);
        pageScroll.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                pageScroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                pageAcross.scrollTo(Math.round(fx * canvas.getWidth() - px), 0);
                pageScroll.scrollTo(0, Math.round(fy * canvas.getHeight() - py));
            }
        });
    }

    private int fitWidthPx() {
        return getResources().getDisplayMetrics().widthPixels - pageLeft - pageRight - 2 * Ui.dp(10);
    }

    /** The zoom setting: 0 for Fit width, else a multiple of 100%. Older versions saved a choice number. */
    private float zoomSetting() {
        if (prefs.contains("zoomf")) return prefs.getFloat("zoomf", 1);
        return ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, prefs.getInt("zoom", 1)))];
    }

    private String zoomName() {
        float z = zoomSetting();
        for (int i = 0; i < ZOOMS.length; i++) if (ZOOMS[i] == z) return ZOOM_NAMES[i];
        return Math.round(z * 100) + "%";
    }

    private float downX, downY;
    /** The page holder, where the table editor lies over the table it edits. */
    private FrameLayout canvas;

    /** The image or table under a tap, if any. */
    private Object objectAt(float x, float y) {
        Layout l = editor.getLayout();
        if (l == null) return null;
        int line = l.getLineForVertical(Math.round(y - editor.getTotalPaddingTop()));
        float lx = x - editor.getTotalPaddingLeft();
        Editable e = editor.getText();
        int start = l.getLineStart(line), end = l.getLineEnd(line);
        for (Object span : e.getSpans(start, end, android.text.style.ReplacementSpan.class)) {
            if (!(span instanceof RichText.PictureSpan) && !(span instanceof RichText.TableSpan)) continue;
            int a = e.getSpanStart(span);
            if (a < start || a >= end) continue;
            float left = l.getPrimaryHorizontal(a);
            int w = span instanceof RichText.PictureSpan ? ((RichText.PictureSpan) span).width() : ((RichText.TableSpan) span).width;
            if (lx >= left - Ui.dp(8) && lx <= left + w + Ui.dp(8)) return span;
        }
        return null;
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
        // Leave room for the buttons on the right (new, monitor, save, settings).
        docTitle.setMaxWidth(Math.max(Ui.dp(80), Math.min(getResources().getDisplayMetrics().widthPixels / 2,
                getResources().getDisplayMetrics().widthPixels - Ui.dp(28 * 2 + 52 + 20 + 306 + 24))));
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
        LineText saveText = new LineText(this, Ui.dp(3), Ui.WHITE, false);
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

        // Shown first while a table is edited; its tools open at the right.
        editTableGroup = buildEditTableGroup();
        row.addView(editTableGroup);
        LinearLayout undoGroup = new LinearLayout(this);
        undoGroup.setGravity(Gravity.CENTER_VERTICAL);
        undoGroup.addView(tool(new GlyphIcon(this, GlyphIcon.UNDO, false, 0.5f), this::undo), new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        undoGroup.addView(tool(new GlyphIcon(this, GlyphIcon.REDO, false, 0.5f), this::redo), new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        row.addView(undoGroup);

        FrameLayout stylePill = new FrameLayout(this);
        stylePill.setBackground(new Ui.Glass(-1, 0x1AFFFFFF));
        styleLabel = new LineText(this, Ui.dp(2.4f), Ui.WHITE, false);
        stylePill.addView(styleLabel, at(-2, -2, Gravity.CENTER));
        Ui.pressable(stylePill, 0.94f, () -> {
            if (!inTable()) openSheet(stylePage());
        });
        stylePill.setMinimumWidth(Ui.dp(110));
        LinearLayout styleGroup = new LinearLayout(this);
        styleGroup.addView(stylePill, new LinearLayout.LayoutParams(Ui.dp(116), Ui.dp(40)));
        addGroup(row, styleGroup);

        // Font menu: the name is shown in its own font, like Docs.
        FrameLayout fontPill = new FrameLayout(this);
        fontPill.setBackground(new Ui.Glass(-1, 0x1AFFFFFF));
        fontLabel = new TextView(this);
        fontLabel.setTextColor(Ui.WHITE);
        fontLabel.setTextSize(15);
        fontLabel.setSingleLine(true);
        fontLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        fontLabel.setGravity(Gravity.CENTER);
        fontLabel.setPadding(Ui.dp(12), 0, Ui.dp(12), 0);
        fontPill.addView(fontLabel, at(-1, -2, Gravity.CENTER));
        Ui.pressable(fontPill, 0.94f, () -> openSheet(fontPage()));
        LinearLayout fontGroup = new LinearLayout(this);
        fontGroup.addView(fontPill, new LinearLayout.LayoutParams(Ui.dp(156), Ui.dp(40)));
        addGroup(row, fontGroup);

        sizeLabel = new LineText(this, Ui.dp(2.6f), Ui.WHITE, false);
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
        bold.setContentDescription("Bold");
        italic.setContentDescription("Italic");
        underline.setContentDescription("Underline");
        strike.setContentDescription("Strikethrough");
        colour.setContentDescription("Text colour");
        marker.setContentDescription("Highlight");
        group(row, bold, italic, underline, strike, colour, marker);

        alignLeft = tool(new GlyphIcon(this, GlyphIcon.ALIGN_LEFT, false, 0.44f), () -> align(RichText.LEFT));
        alignCenter = tool(new GlyphIcon(this, GlyphIcon.ALIGN_CENTER, false, 0.44f), () -> align(RichText.CENTER));
        alignRight = tool(new GlyphIcon(this, GlyphIcon.ALIGN_RIGHT, false, 0.44f), () -> align(RichText.RIGHT));
        alignLeft.setContentDescription("Align left");
        alignCenter.setContentDescription("Align centre");
        alignRight.setContentDescription("Align right");
        group(row, alignLeft, alignCenter, alignRight);

        bullets = tool(new GlyphIcon(this, GlyphIcon.BULLETS, false, 0.44f), () -> list(RichText.BULLET));
        checks = tool(new GlyphIcon(this, GlyphIcon.CHECKLIST, false, 0.44f), () -> list(RichText.CHECK));
        numbers = tool(new GlyphIcon(this, GlyphIcon.NUMBERS, false, 0.44f), () -> list(RichText.NUMBER));
        group(row, bullets, checks, numbers);

        GlyphIcon outdent = tool(new GlyphIcon(this, GlyphIcon.OUTDENT, false, 0.44f), () -> indent(-1));
        GlyphIcon indentMore = tool(new GlyphIcon(this, GlyphIcon.INDENT, false, 0.44f), () -> indent(1));
        group(row, outdent, indentMore, tool(new GlyphIcon(this, GlyphIcon.CLEAR_FORMAT, false, 0.44f), this::clearFormatting));

        // Insert: image, table, page break; then page setup.
        GlyphIcon image = tool(new GlyphIcon(this, GlyphIcon.PHOTO, false, 0.46f), () -> { closeTable(); pickImage(); });
        GlyphIcon table = tool(new GlyphIcon(this, GlyphIcon.TABLE, false, 0.44f), () -> { closeTable(); openSheet(insertTablePage()); });
        GlyphIcon pageBreak = tool(new GlyphIcon(this, GlyphIcon.PAGE_BREAK, false, 0.46f), () -> { closeTable(); pageBreak(); });
        GlyphIcon setup = tool(new GlyphIcon(this, GlyphIcon.DOC, false, 0.44f), () -> openSheet(pageSetupPage()));
        image.setContentDescription("Insert image");
        table.setContentDescription("Insert table");
        pageBreak.setContentDescription("Page break");
        setup.setContentDescription("Page setup");
        group(row, image, table, pageBreak, setup);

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
        toolbarCapsule = capsule;
        paragraphOnly = new View[] {stylePill, bullets, checks, numbers, outdent, indentMore};
    }

    private View toolbarCapsule;
    /** "Edit table" at the start of the toolbar, shown while a table is being edited, and the tools it opens. */
    private View editTableGroup;
    private TextView editTablePill;
    private FrameLayout tablePanel;
    private LinearLayout tableTools;
    private TableEditor tableEditor;
    /** Toolbar parts that do nothing inside a table: dimmed while one is edited. */
    private View[] paragraphOnly = new View[0];
    /** The pencil of Draw table: strokes in the table draw new lines between cells. */
    private boolean drawing;
    /** Pen for Borders: colour and weight in eighths of a point. */
    private int penColour = Table.DEFAULT_BORDER, penEighths = 6;

    /** The pill that opens the table tools, with the dots that separate it from the undo buttons. */
    private View buildEditTableGroup() {
        LinearLayout g = new LinearLayout(this);
        g.setGravity(Gravity.CENTER_VERTICAL);
        editTablePill = pill("Edit table", () -> showTablePanel(tablePanel.getVisibility() != View.VISIBLE));
        g.addView(editTablePill, new LinearLayout.LayoutParams(-2, Ui.dp(40)));
        g.addView(dots(), new LinearLayout.LayoutParams(Ui.dp(24), -1));
        g.setVisibility(View.GONE);
        return g;
    }

    /**
     * Word's Table Layout and Table Design tabs as a column of tools on the right, so the toolbar
     * at the top stays as it is. "Edit table" on the toolbar shows and hides it.
     */
    private void buildTablePanel() {
        tableTools = new LinearLayout(this);
        tableTools.setOrientation(LinearLayout.VERTICAL);
        tableTools.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(16));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(tableTools, new FrameLayout.LayoutParams(-1, -2));
        tablePanel = new FrameLayout(this);
        // Nearly solid: the panel lies over the white page, where see-through glass would wash out its text.
        tablePanel.setBackground(new Ui.Glass(Ui.dp(24), 0xF2272019));
        tablePanel.addView(scroll, match());
        tablePanel.setVisibility(View.GONE);
        // Swallow touches so they don't reach the page under the panel.
        tablePanel.setClickable(true);
        // On a phone a narrower panel, one tool to a line, so it covers less of the page.
        FrameLayout.LayoutParams p = at(Ui.dp(Ui.compact(this) ? 176 : 236), -1, Gravity.END | Gravity.TOP);
        p.topMargin = Ui.dp(172);
        p.bottomMargin = Ui.dp(20);
        p.rightMargin = Ui.dp(12);
        root.addView(tablePanel, p);
    }

    private void showTablePanel(boolean on) {
        if (tablePanel == null) return;
        if (on == (tablePanel.getVisibility() == View.VISIBLE)) return;
        tablePanel.animate().cancel();
        if (on) {
            fillTablePanel();
            tablePanel.setAlpha(0);
            tablePanel.setTranslationX(Ui.dp(40));
            tablePanel.setVisibility(View.VISIBLE);
            tablePanel.animate().alpha(1).translationX(0).setDuration(240).setInterpolator(Ui.EASE);
        } else {
            tablePanel.animate().alpha(0).translationX(Ui.dp(40)).setDuration(180)
                    .withEndAction(() -> tablePanel.setVisibility(View.GONE));
        }
        setOn(editTablePill, on);
    }

    private void setOn(TextView pill, boolean on) {
        pill.setTextColor(on ? 0xFF1C1512 : Ui.WHITE);
        pill.setBackground(on ? new Ui.Glass(-1, Ui.OCHRE, Ui.TAN) : new Ui.Glass(-1, 0x1AFFFFFF));
    }

    /** A short column of three dots between toolbar groups. */
    private View dots() {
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
        return sep;
    }

    private TextView pill(String name, Runnable action) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextColor(Ui.WHITE);
        t.setTextSize(14);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        t.setBackground(new Ui.Glass(-1, 0x1AFFFFFF));
        Ui.pressable(t, 0.94f, action);
        return t;
    }

    private void pills(LinearLayout row, View... items) {
        LinearLayout g = new LinearLayout(this);
        g.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(40));
            if (i > 0) lp.leftMargin = Ui.dp(6);
            g.addView(items[i], lp);
        }
        addGroup(row, g);
    }

    private void group(LinearLayout row, View... items) {
        LinearLayout g = new LinearLayout(this);
        g.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : items) g.addView(v, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        addGroup(row, g);
    }

    /** Groups are separated by a short column of three dots. */
    private void addGroup(LinearLayout row, View g) {
        if (row.getChildCount() > 0) row.addView(dots(), new LinearLayout.LayoutParams(Ui.dp(24), -1));
        row.addView(g);
    }

    private void buildTouchpad(FrameLayout.LayoutParams where) {
        touchpad = new FrameLayout(this);
        touchpad.setBackground(new Ui.Glass(Ui.dp(18), Ui.GLASS));
        LinearLayout hint = new LinearLayout(this);
        hint.setOrientation(LinearLayout.VERTICAL);
        hint.setGravity(Gravity.CENTER);
        LineText word = new LineText(this, Ui.dp(4), Ui.WHITE, true);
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

    /** Top of the monitor's text inside its scrolling area. */
    private int mirrorTop() { return ((View) monPaper.getParent()).getTop() + monPaper.getTop() + mirror.getTop(); }

    private int mirrorLeft() { return ((View) monPaper.getParent()).getLeft() + monPaper.getLeft() + mirror.getLeft(); }

    private int offsetAt(float x, float y) {
        float fx = Math.max(0, Math.min(1, x / touchpad.getWidth()));
        float fy = Math.max(0, Math.min(1, y / touchpad.getHeight()));
        float tx = fx * mirror.getWidth();
        float ty = mirrorScroll.getScrollY() + fy * mirrorScroll.getHeight() - mirrorTop();
        if (monPointer != null) {
            monPointer.setVisibility(View.VISIBLE);
            monPointer.setX(mirrorScroll.getX() + mirrorLeft() + tx - monPointer.getWidth() / 2f);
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

    private void inline(int kind) {
        if (tableEditor != null) cellInline(kind);
        else edit(() -> RichText.toggle(editor.getText(), selStart(), selEnd(), kind));
    }

    private void setValue(int kind, Integer value) {
        if (tableEditor != null) cellValue(kind, value);
        else edit(() -> RichText.setValue(editor.getText(), selStart(), selEnd(), kind, value));
    }

    /** A character format where the toolbar would apply it: the selection, or the table cells being edited. */
    private Integer currentValue(int kind) {
        if (tableEditor == null) return RichText.valueAt(editor.getText(), selStart(), selEnd(), kind);
        if (tableEditor.typing()) {
            EditText c = tableEditor.cell;
            int a = Math.max(0, Math.min(c.getSelectionStart(), c.getSelectionEnd())), b = Math.max(0, Math.max(c.getSelectionStart(), c.getSelectionEnd()));
            return RichText.valueAt(c.getText(), a, b, kind);
        }
        int[] s = sel();
        CharSequence text = tableEditor.table().rich(s[0], s[1]);
        if (!(text instanceof Spanned) || text.length() == 0) return null;
        return RichText.valueAt((Spanned) text, 0, text.length(), kind);
    }

    /** Bold, italic, underline or strikethrough in the cell being typed in, or across every selected cell. */
    private void cellInline(int kind) {
        if (tableEditor.typing()) {
            EditText c = tableEditor.cell;
            int a = Math.max(0, Math.min(c.getSelectionStart(), c.getSelectionEnd())), b = Math.max(0, Math.max(c.getSelectionStart(), c.getSelectionEnd()));
            RichText.toggle(c.getText(), a, b, kind);
            tableEditor.commitCell();
        } else {
            int[] s = sel();
            Table t = tableEditor.table();
            boolean all = true;
            for (int r = s[0]; r <= s[2]; r++) {
                for (int col = s[1]; col <= s[3]; col++) {
                    if (!t.anchor(r, col)) continue;
                    CharSequence text = t.rich(r, col);
                    for (int i = 0; i < text.length(); i++) {
                        if (text.charAt(i) == '\n') continue;
                        if (!(text instanceof Spanned) || RichText.spanAt((Spanned) text, i, kind) == null) all = false;
                    }
                }
            }
            boolean off = all;
            changeTable(x -> x.withCells(s, e -> RichText.setValue(e, 0, e.length(), kind, off ? null : 1)), null);
        }
        refreshTableBar();
    }

    /** Colour, highlight, size or font in the cell being typed in, or across every selected cell; null clears it. */
    private void cellValue(int kind, Integer value) {
        if (tableEditor.typing()) {
            EditText c = tableEditor.cell;
            int a = Math.max(0, Math.min(c.getSelectionStart(), c.getSelectionEnd())), b = Math.max(0, Math.max(c.getSelectionStart(), c.getSelectionEnd()));
            RichText.setValue(c.getText(), a, b, kind, value);
            tableEditor.commitCell();
        } else {
            int[] s = sel();
            changeTable(x -> x.withCells(s, e -> RichText.setValue(e, 0, e.length(), kind, value)), null);
        }
        refreshTableBar();
    }

    /** Lists, styles and indents are for paragraphs, not cells. */
    private boolean inTable() {
        if (tableEditor == null) return false;
        show("Not available inside a table");
        return true;
    }

    private void list(int kind) {
        if (inTable()) return;
        edit(() -> RichText.toggleList(editor.getText(), selStart(), selEnd(), kind));
    }

    private void style(int style) { edit(() -> RichText.setStyle(editor.getText(), selStart(), selEnd(), style)); }

    private void align(int a) {
        if (tableEditor != null) {
            // In a table the buttons move the text across the cells, keeping it at the same height.
            int h = a == RichText.CENTER ? 1 : a == RichText.RIGHT ? 2 : 0;
            changeTable(t -> {
                Table out = t;
                int[] s = sel();
                for (int r = s[0]; r <= s[2]; r++) {
                    for (int c = s[1]; c <= s[3]; c++) out = out.withAlign(new int[] {r, c, r, c}, t.align[r][c] / 3 * 3 + h);
                }
                return out;
            }, null);
            return;
        }
        edit(() -> RichText.setAlign(editor.getText(), selStart(), selEnd(), a));
    }

    private void indent(int delta) {
        if (inTable()) return;
        edit(() -> RichText.changeIndent(editor.getText(), selStart(), selEnd(), delta));
    }

    private void clearFormatting() {
        if (tableEditor != null) {
            for (int kind = RichText.BOLD; kind <= RichText.LAST; kind++) cellValue(kind, null);
            return;
        }
        edit(() -> RichText.clearFormatting(editor.getText(), selStart(), selEnd()));
    }

    private int currentSize() {
        Integer v = currentValue(RichText.SIZE);
        if (v != null) return v;
        if (tableEditor != null) return RichText.BASE_PT;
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
        if (inserted.indexOf(RichText.OBJ) >= 0 && insertAt >= 0) {
            // Pasted text can carry the stand-in character without its image or table.
            for (int i = Math.min(e.length(), insertAt + inserted.length()) - 1; i >= insertAt; i--) {
                if (e.charAt(i) == RichText.OBJ && e.getSpans(i, i + 1, android.text.style.ReplacementSpan.class).length == 0) e.delete(i, i + 1);
            }
        }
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
        checkPages = true;
        pageFixes = 0;
        String signature = RichText.signature(editor.getText()) + Arrays.toString(pageSetup);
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

    /** For tests. */
    EditText editor() { return editor; }
    int[] pageSetup() { return pageSetup.clone(); }
    ArrayList<String> wordGaps() { return wordGaps; }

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
        if (tableEditor != null) {
            refreshCellToolbar();
            return;
        }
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
        Integer f = RichText.valueAt(e, s, t, RichText.FONT);
        int font = f == null ? 0 : f;
        fontLabel.setText(RichText.FONT_NAMES[font]);
        fontLabel.setTypeface(fonts.variant(font, false, false));
        GlyphIcon[] mine = {bold, italic, underline, strike, alignLeft, alignCenter, alignRight, bullets, checks, numbers};
        for (int i = 0; i < mine.length; i++) setActive(mine[i], active[i]);
        colour.setBarColor(c == null ? Ui.WHITE : c);
        ((GradientDrawable) markerBar.getBackground()).setColor(m == null ? 0x00000000 : m);
        if (monTools != null) {
            monStyle.setText(styleName);
            monSize.setText(size);
            monFont.setText(RichText.FONT_NAMES[font]);
            monFont.setTypeface(fonts.variant(font, false, false));
            for (int i = 0; i < monTools.length; i++) {
                monTools[i].setBackground(active[i] ? new Ui.Glass(Math.max(1, Math.round(monTools[i].getHeight() * 0.28f)), 0x40FFFFFF) : null);
            }
            monColour.setBarColor(c == null ? Ui.WHITE : c);
            ((GradientDrawable) monMarker.getBackground()).setColor(m == null ? 0x00000000 : m);
        }
    }

    /** In a table the toolbar shows the formatting in the cell, and where the text sits in it. */
    private void refreshCellToolbar() {
        int[] sl = tableEditor.selection();
        Table t = tableEditor.table();
        int h = t.align[sl[0]][sl[1]] % 3;
        boolean[] active = {
                currentValue(RichText.BOLD) != null || t.boldAt(sl[0], sl[1]), currentValue(RichText.ITALIC) != null,
                currentValue(RichText.UNDERLINE) != null, currentValue(RichText.STRIKE) != null, h == 0, h == 1, h == 2};
        GlyphIcon[] mine = {bold, italic, underline, strike, alignLeft, alignCenter, alignRight, bullets, checks, numbers};
        for (int i = 0; i < mine.length; i++) setActive(mine[i], i < active.length && active[i]);
        Integer c = currentValue(RichText.COLOR), m = currentValue(RichText.HIGHLIGHT), f = currentValue(RichText.FONT);
        int font = f == null ? 0 : f;
        styleLabel.setText("TABLE");
        sizeLabel.setText(String.valueOf(currentSize()));
        fontLabel.setText(RichText.FONT_NAMES[font]);
        fontLabel.setTypeface(fonts.variant(font, false, false));
        colour.setBarColor(c == null ? Ui.WHITE : c);
        ((GradientDrawable) markerBar.getBackground()).setColor(m == null ? 0x00000000 : m);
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
        setEditorText(new SpannableStringBuilder(history.get(at)), historyCaret.get(at));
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
        int[] size = monitorSize();
        // Page scale on the monitor: from the text size setting, made smaller if the page would not fit.
        float pxPerPt = monitorTextPx() / RichText.BASE_PT;
        float maxWidth = size[0] - 2 * (size[1] / 1080f) * 380;
        pxPerPt = Math.min(pxPerPt, maxWidth / (pageSetup[0] / 20f));
        mirrorScale = pxPerPt / RichText.pxPerPt;
        final float px = RichText.BASE_PT * pxPerPt;
        StageService.show(this, WriteActivity.class, ctx -> {
            buildMonitorEditor(ctx, size, px, false);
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
        f.setBackground(new Ui.Backdrop());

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
        monStyle = new LineText(ctx, 2.4f * u, Ui.WHITE, false);
        monSize = new LineText(ctx, 2.6f * u, Ui.WHITE, false);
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
        FrameLayout fontPill = new FrameLayout(ctx);
        fontPill.setBackground(new Ui.Glass(-1, 0x1AFFFFFF));
        monFont = new TextView(ctx);
        monFont.setTextColor(Ui.WHITE);
        monFont.setTextSize(TypedValue.COMPLEX_UNIT_PX, 17 * u);
        monFont.setSingleLine(true);
        monFont.setGravity(Gravity.CENTER);
        fontPill.addView(monFont, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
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
                {stylePill}, {fontPill}, {sizeBox},
                {monTools[0], monTools[1], monTools[2], monTools[3], monColour, marker},
                {monTools[4], monTools[5], monTools[6]},
                {monTools[7], monTools[8], monTools[9]},
                {new GlyphIcon(ctx, GlyphIcon.OUTDENT, false, 0.44f), new GlyphIcon(ctx, GlyphIcon.INDENT, false, 0.44f),
                        new GlyphIcon(ctx, GlyphIcon.CLEAR_FORMAT, false, 0.44f)}};
        for (int g = 0; g < groups.length; g++) {
            if (g > 0) row.addView(new View(ctx), new LinearLayout.LayoutParams(Math.round(26 * u), 1));
            for (View v : groups[g]) {
                int w = v == stylePill ? Math.round(116 * u) : v == fontPill ? Math.round(156 * u) : v == sizeBox ? Math.round(52 * u) : tool;
                int h = v == stylePill || v == sizeBox || v == fontPill ? Math.round(40 * u) : tool;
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
        monOutline.setElevation(1);

        // The pages: the tablet's paper, scaled for the monitor.
        float scale = px / editor.getTextSize();
        MirrorText text = new MirrorText(ctx);
        text.setTextColor(0xFF1F1F1F);
        text.setTypeface(fonts.variant(0, false, false));
        text.setIncludeFontPadding(false);
        text.setLineSpacing(0, 1);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        text.setPadding(Math.round(editor.getPaddingLeft() * scale), Math.round(editor.getPaddingTop() * scale),
                Math.round(editor.getPaddingRight() * scale), Math.round(editor.getPaddingBottom() * scale));
        int shadow = Math.round(10 * u);
        PaperView sheets = new PaperView(ctx, text, shadow);
        sheets.setGeometry(Math.round(pageSetup[0] * pxPerTwip * scale), Math.round(pageSetup[1] * pxPerTwip * scale),
                Math.round(pageGap * scale));
        FrameLayout canvas = new FrameLayout(ctx);
        canvas.setPadding(0, Math.round(8 * u), 0, Math.round(size[1] * 0.5f));
        canvas.addView(sheets, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(canvas, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(-1, -1);
        pp.topMargin = Math.round(184 * u);
        f.addView(scroll, pp);
        monPointer = new View(ctx);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(Math.round(3 * u), Ui.RED);
        ring.setColor(0x33E5342B);
        monPointer.setBackground(ring);
        monPointer.setVisibility(View.INVISIBLE);
        int dot = Math.round(28 * u);
        f.addView(monPointer, new FrameLayout.LayoutParams(dot, dot));
        monPaper = sheets;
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
        LineText heading = new LineText(ctx, 2.4f * u, 0x99FFFFFF, false);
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
            int y = PaperView.lineTop(l, PaperView.pageSpan(mirror.getText()), line) + mirror.getTotalPaddingTop() + mirrorTop();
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
        monPaper = null;
        setRemote(false);
        show("Stopped showing on the monitor");
    }

    private void toggleKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        editor.requestFocus();
        if (!imm.hideSoftInputFromWindow(editor.getWindowToken(), 0)) imm.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT);
    }

    // ---------------------------------------------------------------- files

    /** @param page page size and margins in twips; the text was read at the current scale */
    private void setDocument(SpannableStringBuilder text, String name, Uri uri, boolean own, int[] page) {
        wordGaps = new ArrayList<>();
        float before = RichText.pxPerPt;
        setGeometry(page);
        SpannableStringBuilder scaled = RichText.scaledCopy(text, RichText.pxPerPt / before);
        RichText.fitBlocks(scaled, RichText.pxPerPt, contentWidth(), contentHeight());
        setEditorText(scaled, scaled.length());
        fileName = name;
        file = uri;
        ownFile = own;
        docTitle.setText(stem(name));
        if (monTitle != null) monTitle.setText(stem(name));
        lastSignature = RichText.signature(editor.getText()) + Arrays.toString(pageSetup);
        dirty = false;
        history.clear();
        historyCaret.clear();
        historyAt = -1;
        snapshot();
        setStatus(own ? "Saved to " + name : "Saved on this tablet");
        updateMirror();
        refreshToolbar();
        if (StageService.showing(WriteActivity.class)) stage();
    }

    private int[] defaultPage() {
        String saved = prefs.getString("defaultPage", null);
        if (saved != null) {
            String[] parts = saved.split(",");
            if (parts.length == 6) {
                int[] p = new int[6];
                for (int i = 0; i < 6; i++) p[i] = Integer.parseInt(parts[i]);
                return p;
            }
        }
        return RichText.LETTER.clone();
    }

    private void newDocument() {
        setDocument(new SpannableStringBuilder(), "Untitled document", null, false, defaultPage());
        saveDraft();
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception e) {
            Ui.warn("No file name for " + u, e);
        }
        // A file link (some file managers send one) carries its name in the path.
        String last = u.getLastPathSegment();
        return last != null && last.contains(".") ? last : "Document";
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

    /** What the open Word file has that Write can't show; empty for other documents. */
    private ArrayList<String> wordGaps = new ArrayList<>();
    /** Set while a PDF is being made, for tests. */
    volatile boolean exporting;

    private void savePdf() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, stem(fileName) + ".pdf");
        startActivityForResult(i, SAVE_PDF);
    }

    /** Writes the pages as they look on screen into a PDF, with real text. */
    void exportPdf(Uri uri) {
        final SpannableStringBuilder copy = new SpannableStringBuilder(editor.getText());
        final int[] page = pageSetup.clone();
        final float scale = RichText.pxPerPt;
        final Typeface face = fonts.variant(0, false, false);
        final String name = displayName(uri);
        final String was = saveState;
        exporting = true;
        setStatus("Making PDF…");
        worker.execute(() -> {
            try {
                DocPdf pdf = new DocPdf(copy, scale, page, face);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    pdf.write(out);
                }
                handler.post(() -> {
                    exporting = false;
                    setStatus(was);
                    Recents.add(this, Recents.PDF, name, uri);
                    openSheet(pdfSaved(uri, name, pdf.pages()));
                });
            } catch (Exception e) {
                Ui.warn("PDF export failed", e);
                handler.post(() -> {
                    exporting = false;
                    setStatus(was);
                    show("Could not make the PDF: " + e.getMessage());
                });
            }
        });
    }

    private Page pdfSaved(Uri uri, String name, int pages) {
        return new Page("SAVED", list -> {
            LinearLayout info = rowShell(list);
            info.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
            info.addView(label(pages == 1 ? "1 page" : pages + " pages", 0x99FFFFFF));
            if (!wordGaps.isEmpty()) note(list, "Not in this PDF, as Write doesn't show them: " + DocPdf.join(wordGaps) + ".");
            action(list, "Open", () -> {
                closeSheet();
                startActivity(new Intent(this, PdfActivity.class).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            });
            action(list, "Share", () -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("application/pdf")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share PDF")));
            action(list, "Done", this::closeSheet);
        });
    }

    /** A few lines of small print in a sheet. */
    private void note(LinearLayout list, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(0x99FFFFFF);
        t.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), Ui.dp(12));
        list.addView(t, new LinearLayout.LayoutParams(-1, -2));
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
        if (request == IMAGE) {
            insertImage(uri);
        } else if (request == OPEN) {
            read(uri);
        } else if (request == SAVE_PDF) {
            exportPdf(uri);
        } else {
            fileName = displayName(uri);
            file = uri;
            ownFile = true;
            docTitle.setText(stem(fileName));
            write(uri, request == SAVE_DOCX, true);
            Recents.add(this, Recents.WRITE, fileName, uri);
        }
    }

    private void read(Uri uri) {
        String name = displayName(uri);
        String lower = name.toLowerCase();
        boolean docx = lower.endsWith(".docx");
        worker.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                SpannableStringBuilder text;
                int[] page = defaultPage();
                ArrayList<String> gaps = new ArrayList<>();
                if (docx) {
                    java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                    byte[] chunk = new byte[16384];
                    for (int n; (n = in.read(chunk)) > 0; ) buffer.write(chunk, 0, n);
                    byte[] bytes = buffer.toByteArray();
                    text = RichText.fromDocx(new java.io.ByteArrayInputStream(bytes), page);
                    gaps = DocPdf.wordGaps(bytes);
                } else {
                    java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                    byte[] chunk = new byte[16384];
                    for (int n; (n = in.read(chunk)) > 0; ) buffer.write(chunk, 0, n);
                    String body = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                    boolean markdown = lower.endsWith(".md") || lower.endsWith(".markdown");
                    text = markdown ? RichText.fromMarkdown(body, true)
                            : RichText.fromMarkdown(body.replace("\\", "\\\\").replace("*", "\\*").replace("_", "\\_").replace("~", "\\~"), false);
                }
                final ArrayList<String> missing = gaps;
                handler.post(() -> {
                    setDocument(text, name, uri, false, page);
                    wordGaps = missing;
                    saveDraft();
                    Recents.add(this, Recents.WRITE, name, uri);
                    show(missing.isEmpty() ? "Opened a copy; your file stays as it is. Save makes a new file."
                            : "Opened a copy. Write doesn't show this file's " + DocPdf.join(missing) + ".");
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not open this file: " + e.getMessage()));
            }
        });
    }

    private void write(Uri uri, boolean docx, boolean tell) {
        final SpannableStringBuilder copy = new SpannableStringBuilder(editor.getText());
        final String name = fileName;
        final int[] page = pageSetup.clone();
        worker.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (docx) RichText.toDocx(copy, out, page);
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
        final int[] page = pageSetup.clone();
        prefs.edit().putString("name", fileName).putString("uri", file == null ? null : file.toString())
                .putBoolean("own", ownFile).apply();
        worker.execute(() -> {
            File target = new File(getFilesDir(), "draft.docx"), temp = new File(getFilesDir(), "draft.tmp");
            try (OutputStream out = new FileOutputStream(temp)) {
                RichText.toDocx(copy, out, page);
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
        int[] page = defaultPage();
        // Reading uses the scale of the page it will be shown on.
        setGeometry(page);
        File docx = new File(getFilesDir(), "draft.docx"), md = new File(getFilesDir(), "draft.md");
        try {
            if (docx.exists()) {
                try (InputStream in = new FileInputStream(docx)) { text = RichText.fromDocx(in, page); }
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
        } catch (Exception | OutOfMemoryError e) {
            // Keep the unreadable draft aside so autosave cannot overwrite it with an empty page.
            Ui.warn("Could not restore the draft", e);
            File broken = docx.exists() ? docx : md;
            File kept = new File(getFilesDir(), "unreadable-" + System.currentTimeMillis() + "-" + broken.getName());
            boolean moved = broken.renameTo(kept);
            text = new SpannableStringBuilder();
            handler.post(() -> show(moved ? "Could not restore your last draft. A copy was kept in app storage."
                                           : "Could not restore your last draft."));
        }
        String uri = prefs.getString("uri", null);
        String name = prefs.getString("name", "Untitled document");
        if (name.equals("Untitled")) name = "Untitled document";
        setDocument(text, name, uri == null ? null : Uri.parse(uri), prefs.getBoolean("own", false), page);
    }

    // ---------------------------------------------------------------- sheets

    private Page savePage() {
        return new Page("SAVE AS", list -> {
            action(list, "PDF (.pdf)", () -> {
                closeSheet();
                savePdf();
            });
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
            Integer now = currentValue(highlight ? RichText.HIGHLIGHT : RichText.COLOR);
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

    // ---------------------------------------------------------------- fonts, page setup, insert

    private Page fontPage() {
        return new Page("FONT", list -> {
            Integer f = currentValue(RichText.FONT);
            int now = f == null ? 0 : f;
            for (int i = 0; i < RichText.FONT_NAMES.length; i++) {
                final int font = i;
                LinearLayout r = rowShell(list);
                TextView t = label(RichText.FONT_NAMES[i], Ui.WHITE);
                t.setTypeface(fonts.variant(i, false, false));
                t.setTextSize(18);
                r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                GlyphIcon check = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.6f);
                check.setColor(Ui.RED);
                check.setVisibility(now == i ? View.VISIBLE : View.INVISIBLE);
                r.addView(check, new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
                Ui.pressable(r, 0.97f, () -> {
                    setValue(RichText.FONT, font == 0 ? null : font);
                    closeSheet();
                });
            }
        });
    }

    private static int paperIndex(int[] setup) {
        int w = Math.min(setup[0], setup[1]), h = Math.max(setup[0], setup[1]);
        for (int i = 0; i < PAPERS.length; i++) {
            if (Math.abs(PAPERS[i][0] - w) <= 30 && Math.abs(PAPERS[i][1] - h) <= 30) return i;
        }
        return -1;
    }

    private static String paperName(int[] setup) {
        int i = paperIndex(setup);
        String name = i < 0 ? String.format(java.util.Locale.ROOT, "%.2f\" × %.2f\"", setup[0] / 1440f, setup[1] / 1440f)
                : PAPER_NAMES[i].substring(0, PAPER_NAMES[i].indexOf(' '));
        return name + (setup[0] > setup[1] ? ", landscape" : "");
    }

    private int marginIndex() {
        boolean landscape = pageSetup[0] > pageSetup[1];
        for (int i = 0; i < MARGINS.length; i++) {
            int[] m = MARGINS[i];
            // Wide and moderate margins are on the long sides' neighbours, so they turn with the page.
            int[] want = landscape ? new int[] {m[1], m[0], m[3], m[2]} : m;
            if (want[0] == pageSetup[2] && want[1] == pageSetup[3] && want[2] == pageSetup[4] && want[3] == pageSetup[5]) return i;
        }
        return -1;
    }

    private Page pageSetupPage() {
        return new Page("PAGE SETUP", list -> {
            boolean landscape = pageSetup[0] > pageSetup[1];
            row(list, "Paper size", paperName(pageSetup).replace(", landscape", ""), () -> push(new Page("PAPER SIZE", l -> {
                int now = paperIndex(pageSetup);
                for (int i = 0; i < PAPERS.length; i++) {
                    final int[] size = PAPERS[i];
                    choice(l, PAPER_NAMES[i], now == i, () -> {
                        int[] next = pageSetup.clone();
                        next[0] = landscape ? size[1] : size[0];
                        next[1] = landscape ? size[0] : size[1];
                        changePage(next);
                    });
                }
            })));
            row(list, "Orientation", landscape ? "Landscape" : "Portrait", () -> push(new Page("ORIENTATION", l -> {
                for (int o = 0; o < 2; o++) {
                    final boolean wide = o == 1;
                    choice(l, wide ? "Landscape" : "Portrait", wide == landscape, () -> {
                        if (wide == landscape) return;
                        // Turning the page turns its margins with it.
                        changePage(new int[] {pageSetup[1], pageSetup[0], pageSetup[5], pageSetup[2], pageSetup[3], pageSetup[4]});
                    });
                }
            })));
            int m = marginIndex();
            row(list, "Margins", m < 0 ? "Custom" : MARGIN_NAMES[m].substring(0, MARGIN_NAMES[m].indexOf(' ')), () -> push(new Page("MARGINS", l -> {
                for (int i = 0; i < MARGINS.length; i++) {
                    final int[] mm = MARGINS[i];
                    choice(l, MARGIN_NAMES[i], marginIndex() == i, () -> {
                        boolean turn = pageSetup[0] > pageSetup[1];
                        int[] next = pageSetup.clone();
                        int[] sides = turn ? new int[] {mm[1], mm[0], mm[3], mm[2]} : mm;
                        System.arraycopy(sides, 0, next, 2, 4);
                        changePage(next);
                    });
                }
            })));
            row(list, "Zoom", zoomName(), () -> push(new Page("ZOOM", l -> {
                for (int i = 0; i < ZOOMS.length; i++) {
                    final int z = i;
                    choice(l, ZOOM_NAMES[i], zoomSetting() == ZOOMS[i], () -> {
                        prefs.edit().putFloat("zoomf", ZOOMS[z]).apply();
                        changePage(pageSetup);
                    });
                }
            })));
            action(list, "Use for new documents", () -> {
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < 6; i++) b.append(i > 0 ? "," : "").append(pageSetup[i]);
                prefs.edit().putString("defaultPage", b.toString()).apply();
                show("New documents will use " + paperName(pageSetup));
                closeSheet();
            });
        });
    }

    private void pageBreak() {
        edit(() -> editor.setSelection(RichText.insertBlock(editor.getText(), selEnd(), new RichText.PageBreakSpan())));
    }

    private void pickImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, IMAGE);
    }

    /** Decodes the picked image (turned upright, at most 2000 pixels across) and puts it at the caret. */
    private void insertImage(Uri uri) {
        final int at = selEnd();
        worker.execute(() -> {
            try {
                Bitmap b = Images.decode(this, uri, 2000);
                if (b == null) throw new java.io.IOException("not an image");
                boolean png = b.hasAlpha();
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, bytes);
                RichText.Picture picture = new RichText.Picture(bytes.toByteArray(), png ? "png" : "jpeg", b);
                // Docs inserts at 96 pixels per inch, no wider than the page.
                float w = b.getWidth() * 0.75f, h = b.getHeight() * 0.75f;
                handler.post(() -> edit(() -> {
                    Editable e = editor.getText();
                    int caret = RichText.insertBlock(e, Math.min(at, e.length()), new RichText.PictureSpan(picture, w, h, RichText.pxPerPt));
                    RichText.fitBlocks(e, RichText.pxPerPt, contentWidth(), contentHeight());
                    editor.setSelection(caret);
                }));
            } catch (Exception | OutOfMemoryError e) {
                handler.post(() -> show("Could not add this image: " + e.getMessage()));
            }
        });
    }



    private Page imagePage(RichText.PictureSpan picked) {
        final RichText.PictureSpan[] span = {picked};
        return new Page("IMAGE", list -> {
            String[] sizes = {"Small", "Medium", "Large", "Full width"};
            float[] fractions = {0.25f, 0.5f, 0.75f, 1f};
            for (int i = 0; i < sizes.length; i++) {
                final float f = fractions[i];
                action(list, sizes[i], () -> {
                    RichText.PictureSpan p = span[0];
                    float w = contentWidth() * f / RichText.pxPerPt;
                    RichText.PictureSpan next = new RichText.PictureSpan(p.picture, w, p.heightPt * w / p.widthPt, RichText.pxPerPt);
                    edit(() -> {
                        RichText.replace(editor.getText(), p, next);
                        RichText.fitBlocks(editor.getText(), RichText.pxPerPt, contentWidth(), contentHeight());
                    });
                    closeSheet();
                });
            }
            int ps = RichText.paragraph(editor.getText(), Math.max(0, editor.getText().getSpanStart(span[0])))[0];
            int now = RichText.alignAt(editor.getText(), ps);
            String[] aligns = {"Left", "Centre", "Right"};
            row(list, "Position", aligns[now], () -> push(new Page("POSITION", l -> {
                for (int a = 0; a < 3; a++) {
                    final int align = a;
                    choice(l, aligns[a], now == a, () -> edit(() -> RichText.setAlign(editor.getText(), ps, align)));
                }
            })));
            danger(list, "Delete image", () -> {
                deleteObject(span[0]);
                closeSheet();
            });
        });
    }

    /** Removes an image or table with its line. */
    private void deleteObject(Object span) {
        Editable e = editor.getText();
        int a = e.getSpanStart(span);
        if (a < 0) return;
        int b = a + 1 < e.length() && e.charAt(a + 1) == '\n' ? a + 2 : a + 1;
        edit(() -> {
            e.delete(a, b);
            RichText.normalize(e);
            editor.setSelection(Math.min(a, e.length()));
        });
    }

    /** Puts an empty table at the cursor and starts editing its first cell. */
    void insertTable(int rows, int cols) { insertTable(rows, cols, Table.FIXED); }

    void insertTable(int rows, int cols, int autofit) {
        String[][] cells = new String[rows][cols];
        for (String[] r : cells) Arrays.fill(r, "");
        Table table = new Table(cells, RichText.equalColumns(cols));
        if (autofit != Table.FIXED) table = table.withAutofit(autofit);
        RichText.TableSpan t = new RichText.TableSpan(table, contentWidth(), RichText.pxPerPt);
        edit(() -> editor.setSelection(RichText.insertBlock(editor.getText(), selEnd(), t)));
        handler.post(() -> openTable(t, -1, -1));
    }

    /** Docs' grid: drag across to choose the number of rows and columns. */
    private Page insertTablePage() {
        return new Page("INSERT TABLE", list -> {
            TextView size = label("1 × 1", Ui.WHITE);
            size.setGravity(Gravity.CENTER);
            size.setTextSize(18);
            list.addView(size, new LinearLayout.LayoutParams(-1, Ui.dp(40)));
            final int max = 8;
            final int[] pick = {1, 1};
            View grid = new View(this) {
                final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG), off = new Paint(Paint.ANTI_ALIAS_FLAG);
                {
                    on.setColor(Ui.RED);
                    off.setColor(0x40FFFFFF);
                }
                @Override
                protected void onDraw(Canvas c) {
                    float cell = getWidth() / (float) max;
                    for (int r = 0; r < max; r++) {
                        for (int col = 0; col < max; col++) {
                            boolean in = r < pick[0] && col < pick[1];
                            c.drawRoundRect(col * cell + cell * 0.12f, r * cell + cell * 0.12f, (col + 1) * cell - cell * 0.12f,
                                    (r + 1) * cell - cell * 0.12f, cell * 0.18f, cell * 0.18f, in ? on : off);
                        }
                    }
                }
            };
            grid.setOnTouchListener((v, e) -> {
                float cell = v.getWidth() / (float) max;
                pick[1] = Math.max(1, Math.min(max, (int) (e.getX() / cell) + 1));
                pick[0] = Math.max(1, Math.min(max, (int) (e.getY() / cell) + 1));
                size.setText(pick[0] + " × " + pick[1]);
                v.invalidate();
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    closeSheet();
                    insertTable(pick[0], pick[1]);
                }
                return true;
            });
            int side = Ui.dp(320);
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(side, side);
            gp.gravity = Gravity.CENTER_HORIZONTAL;
            gp.topMargin = Ui.dp(8);
            gp.bottomMargin = Ui.dp(8);
            list.addView(grid, gp);
            row(list, "Insert table…", "Exact size", () -> push(exactTablePage()));
            action(list, "Draw table", () -> {
                closeSheet();
                insertTable(1, 1);
                drawing = true;
                handler.post(() -> {
                    showTablePanel(true);
                    show("Draw across or down the table to divide it into cells");
                });
            });
            if (selStart() != selEnd()) row(list, "Convert text to table", "", () -> push(new Page("SEPARATE TEXT AT", l -> {
                String[] names = {"Tabs", "Commas", "Semicolons", "Paragraphs (one column)"};
                String[] marks = {"\t", ",", ";", "\n"};
                for (int i = 0; i < names.length; i++) {
                    final String mark = marks[i];
                    action(l, names[i], () -> {
                        closeSheet();
                        convertToTable(mark);
                    });
                }
            })));
        });
    }

    /** Word's Insert Table dialog: exact numbers of rows and columns, and how the widths are set. */
    private Page exactTablePage() {
        int[] cols = {3}, rows = {3}, fit = {Table.FIXED};
        return new Page("INSERT TABLE", list -> {
            stepper(list, "Columns", cols, 1, 20, 1, String::valueOf, null);
            stepper(list, "Rows", rows, 1, 100, 1, String::valueOf, null);
            String[] names = {"Fixed column width", "AutoFit to contents", "AutoFit to window"};
            for (int i = 0; i < 3; i++) {
                final int k = i;
                choice2(list, names[i], fit[0] == k, () -> fit[0] = k);
            }
            action(list, "Insert", () -> {
                closeSheet();
                insertTable(rows[0], cols[0], fit[0]);
            });
        });
    }

    // ---------------------------------------------------------------- tables

    private final TableEditor.Host tableHost = new TableEditor.Host() {
        @Override
        public void apply(RichText.TableSpan old, RichText.TableSpan next) {
            edit(() -> RichText.replace(editor.getText(), old, next));
        }
        @Override
        public void tableChanged() { refreshTableBar(); }
        @Override
        public void tableLost() { handler.post(WriteActivity.this::closeTable); }
        @Override
        public void cellMenu(int r, int c) { openSheet(cellMenuPage()); }
        @Override
        public boolean drawing() { return drawing; }
    };

    /** For tests. */
    TableEditor tableEditor() { return tableEditor; }
    /** For tests. */
    View tablePanel() { return tablePanel; }

    /** Edits a table on the page; x and y (in the editor) pick the cell, or -1 for the first one. */
    void openTable(RichText.TableSpan span, float x, float y) {
        if (tableEditor != null && tableEditor.span != span) closeTable();
        if (tableEditor == null) {
            tableEditor = new TableEditor(this, editor, span, tableHost);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(span.width, 1);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            canvas.addView(tableEditor, lp);
            tableEditor.place();
            editTableGroup.setVisibility(View.VISIBLE);
            // The toolbar scrolls sideways: bring "Edit table" into view.
            if (editTableGroup.getParent() != null && editTableGroup.getParent().getParent() instanceof HorizontalScrollView) {
                ((HorizontalScrollView) editTableGroup.getParent().getParent()).smoothScrollTo(0, 0);
            }
            setOn(editTablePill, false);
            for (View v : paragraphOnly) v.setAlpha(0.35f);
        }
        int[] at = x < 0 ? null : tableEditor.cellAtEditor(x, y);
        tableEditor.select(at == null ? 0 : at[0], at == null ? 0 : at[1]);
    }

    void closeTable() {
        if (tableEditor == null) return;
        TableEditor t = tableEditor;
        tableEditor = null;
        drawing = false;
        Editable text = editor.getText();
        int a = text.getSpanStart(t.span);
        canvas.removeView(t);
        showTablePanel(false);
        editTableGroup.setVisibility(View.GONE);
        for (View v : paragraphOnly) v.setAlpha(1f);
        editor.requestFocus();
        if (a >= 0) editor.setSelection(Math.min(text.length(), a + 1 < text.length() && text.charAt(a + 1) == '\n' ? a + 2 : a + 1));
        refreshToolbar();
    }

    // The table tools: built once, their states follow the selection.
    private TextView mergeTool, drawTool, wrapTool, repeatTool;
    private AlignButton[] alignTools;

    private void fillTablePanel() {
        if (tableTools.getChildCount() > 0) {
            refreshTablePanel();
            return;
        }
        LinearLayout l = tableTools;
        TextView done = tableTool("Done", this::closeTable);
        done.setTextColor(0xFF1C1512);
        done.setBackground(new Ui.Glass(-1, Ui.OCHRE, Ui.TAN));
        toolRow(l, done, tableTool("Hide", () -> showTablePanel(false)));

        toolSection(l, "SELECT");
        toolRow(l, tableTool("Cell", () -> tableEditor.select(sel()[0], sel()[1])),
                tableTool("Row", () -> tableEditor.selectRange(sel()[0], 0, sel()[2], tableEditor.table().columns() - 1)));
        toolRow(l, tableTool("Column", () -> tableEditor.selectRange(0, sel()[1], tableEditor.table().rows() - 1, sel()[3])),
                tableTool("Table", () -> tableEditor.selectRange(0, 0, tableEditor.table().rows() - 1, tableEditor.table().columns() - 1)));

        toolSection(l, "INSERT");
        toolRow(l, tableTool("Row above", this::rowAbove), tableTool("Row below", this::rowBelow));
        toolRow(l, tableTool("Column left", this::columnLeft), tableTool("Column right", this::columnRight));

        toolSection(l, "DELETE");
        toolRow(l, tableTool("Cells…", () -> openSheet(deleteCellsPage())), tableTool("Rows", () -> deleteLines(true)));
        toolRow(l, tableTool("Columns", () -> deleteLines(false)), tableTool("Table", this::deleteTable));

        toolSection(l, "MERGE");
        mergeTool = tableTool("Merge cells", this::mergeOrSplit);
        toolRow(l, mergeTool, tableTool("Split cells…", () -> openSheet(splitCellsPage())));
        drawTool = tableTool("Draw lines", () -> {
            drawing = !drawing;
            if (drawing) show("Draw across or down a cell to divide it");
            refreshTablePanel();
        });
        toolRow(l, drawTool);

        toolSection(l, "CELL SIZE");
        toolRow(l, tableTool("Even rows", this::distributeRows), tableTool("Even columns", this::distributeColumns));
        toolRow(l, tableTool("AutoFit…", () -> openSheet(autofitPage())));

        toolSection(l, "ALIGNMENT");
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        alignTools = new AlignButton[9];
        for (int v = 0; v < 3; v++) {
            LinearLayout line = new LinearLayout(this);
            for (int h = 0; h < 3; h++) {
                final int position = v * 3 + h;
                AlignButton b = new AlignButton(this, position, false);
                b.setContentDescription(POSITIONS[position]);
                Ui.pressable(b, 0.9f, () -> changeTable(t -> t.withAlign(sel(), position), null));
                alignTools[position] = b;
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, Ui.dp(44), 1);
                bp.setMargins(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
                line.addView(b, bp);
            }
            grid.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        l.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        wrapTool = tableTool("Wrap text", () -> {
            int[] s = sel();
            boolean wrapping = !tableEditor.table().nowrap[s[0]][s[1]];
            changeTable(t -> t.withWrap(s, !wrapping), null);
        });
        toolRow(l, tableTool("Direction…", () -> openSheet(directionPage())), wrapTool);
        toolRow(l, tableTool("Cell margins…", () -> openSheet(marginsPage())));

        toolSection(l, "DESIGN");
        toolRow(l, tableTool("Styles…", () -> openSheet(tableStylePage())), tableTool("Options…", () -> openSheet(styleOptionsPage())));
        toolRow(l, tableTool("Shading…", () -> openSheet(cellColourPage())), tableTool("Borders…", () -> openSheet(bordersPage())));

        toolSection(l, "DATA");
        toolRow(l, tableTool("Sort…", () -> openSheet(sortPage())), tableTool("Formula…", () -> openSheet(formulaPage())));
        repeatTool = tableTool("Repeat header rows", () -> {
            int[] s = sel();
            changeTable(t -> t.withHeaderRows(t.headerRows > 0 ? 0 : s[0] == 0 ? s[2] + 1 : 1), null);
        });
        toolRow(l, repeatTool);
        toolRow(l, tableTool("Convert to text…", () -> openSheet(convertToTextPage())));

        toolSection(l, "TABLE");
        toolRow(l, tableTool("Properties…", () -> openSheet(propertiesPage())));
        toolRow(l, tableTool("Save as PDF", this::savePdf));
        refreshTablePanel();
    }

    private TextView tableTool(String name, Runnable action) {
        TextView t = pill(name, () -> {
            if (tableEditor != null) action.run();
        });
        t.setTextSize(13);
        t.setPadding(Ui.dp(8), 0, Ui.dp(8), 0);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    private void toolRow(LinearLayout list, View... items) {
        if (items.length > 1 && Ui.compact(this)) {
            for (View v : items) toolRow(list, v);
            return;
        }
        LinearLayout r = new LinearLayout(this);
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(40), 1);
            if (i > 0) lp.leftMargin = Ui.dp(6);
            r.addView(items[i], lp);
        }
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = Ui.dp(6);
        list.addView(r, rp);
    }

    private void toolSection(LinearLayout list, String name) {
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(11);
        t.setLetterSpacing(0.12f);
        t.setTextColor(0x99FFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(14);
        lp.leftMargin = Ui.dp(4);
        list.addView(t, lp);
    }

    private void refreshTablePanel() {
        if (tableEditor == null || mergeTool == null) return;
        int[] s = tableEditor.selection();
        Table t = tableEditor.table();
        boolean merged = tableEditor.onMerged(), single = s[0] == s[2] && s[1] == s[3];
        mergeTool.setText(merged ? "Unmerge" : "Merge cells");
        mergeTool.setAlpha(single && !merged ? 0.45f : 1f);
        setOn(drawTool, drawing);
        setOn(wrapTool, !t.nowrap[s[0]][s[1]]);
        setOn(repeatTool, t.headerRows > 0);
        for (int i = 0; i < alignTools.length; i++) alignTools[i].setOn(t.align[s[0]][s[1]] == i);
    }

    private void refreshTableBar() {
        if (tableEditor == null) return;
        refreshToolbar();
        if (tablePanel != null && tablePanel.getVisibility() == View.VISIBLE) refreshTablePanel();
    }

    private int[] sel() { return tableEditor == null ? new int[4] : tableEditor.selection(); }

    /** Changes the table being edited as one step that can be undone, then selects `keep` (or the same cells). */
    private void changeTable(java.util.function.UnaryOperator<Table> change, java.util.function.UnaryOperator<int[]> keep) {
        if (tableEditor == null) return;
        tableEditor.commitCell();
        RichText.TableSpan now = tableEditor.span;
        int[] s = tableEditor.selection();
        Table t = change.apply(now.table);
        if (t == null || t == now.table) return;
        RichText.TableSpan next = now.with(t);
        tableHost.apply(now, next);
        tableEditor.show(next, keep == null ? s : keep.apply(s));
    }

    private void rowAbove() { changeTable(t -> t.insertRow(sel()[0]), s -> new int[] {s[0], s[1], s[0], s[1]}); }
    private void rowBelow() { changeTable(t -> t.insertRow(sel()[2] + 1), s -> new int[] {s[2] + 1, s[1], s[2] + 1, s[1]}); }
    private void columnLeft() { changeTable(t -> t.insertColumn(sel()[1]), s -> new int[] {s[0], s[1], s[0], s[1]}); }
    private void columnRight() { changeTable(t -> t.insertColumn(sel()[3] + 1), s -> new int[] {s[0], s[3] + 1, s[0], s[3] + 1}); }

    private void deleteTable() {
        if (tableEditor == null) return;
        RichText.TableSpan t = tableEditor.span;
        closeTable();
        deleteObject(t);
    }

    private void deleteLines(boolean rows) {
        if (tableEditor == null) return;
        int[] s = sel();
        Table t = tableEditor.table();
        Table next = rows ? t.deleteRows(s[0], s[2]) : t.deleteColumns(s[1], s[3]);
        if (next == null) {
            // Every row (or column) was selected: that removes the table.
            deleteTable();
            return;
        }
        int r = rows ? Math.min(s[0], next.rows() - 1) : s[0], c = rows ? s[1] : Math.min(s[1], next.columns() - 1);
        changeTable(x -> next, x -> new int[] {r, c, r, c});
    }

    private void mergeOrSplit() {
        if (tableEditor == null) return;
        int[] s = sel();
        if (tableEditor.onMerged()) changeTable(t -> t.split(s), x -> new int[] {s[0], s[1], s[0], s[1]});
        else if (s[0] != s[2] || s[1] != s[3]) changeTable(t -> t.merge(s), null);
        else show("Drag across cells to choose the ones to merge");
    }

    private void distributeRows() {
        int[] s = sel();
        float[] heights = tableEditor.span.rowHeightsPt(editor.getPaint());
        changeTable(t -> t.distributeRows(s[0], s[2], heights), null);
    }

    private void distributeColumns() {
        int[] s = sel();
        changeTable(t -> fixedWidths(t).distributeColumns(s[1], s[3]), null);
    }

    /** The table with the column widths it is drawn with, as fixed widths (for changes made to AutoFit tables). */
    private Table fixedWidths(Table t) {
        if (t.autofit != Table.CONTENTS) return t;
        RichText.TableSpan span = tableEditor.span;
        int pct = Math.round(100f * span.tableWidth() / span.width);
        return t.withAutofit(Table.FIXED).withLayout(pct, t.tableAlign).withColumns(span.drawnColumns(editor.getPaint()));
    }

    // ---------------------------------------------------------------- table sheets

    /** A number with − and + buttons; `shown` turns the value into its label. */
    private void stepper(LinearLayout list, String name, int[] value, int min, int max, int step,
            java.util.function.IntFunction<String> shown, java.util.function.IntConsumer changed) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = label(shown.apply(value[0]), Ui.WHITE);
        v.setGravity(Gravity.CENTER);
        Runnable[] step2 = new Runnable[2];
        for (int i = 0; i < 2; i++) {
            final int d = i == 0 ? -step : step;
            step2[i] = () -> {
                int next = Math.max(min, Math.min(max, value[0] + d));
                if (next == value[0]) return;
                value[0] = next;
                v.setText(shown.apply(next));
                if (changed != null) changed.accept(next);
            };
        }
        r.addView(tool(GlyphIcon.label(this, "-", GlyphIcon.DECO_NONE), step2[0]), new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(44)));
        r.addView(v, new LinearLayout.LayoutParams(Ui.dp(84), -2));
        r.addView(tool(GlyphIcon.label(this, "+", GlyphIcon.DECO_NONE), step2[1]), new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(44)));
    }

    private static String inches(int hundredths) { return String.format(java.util.Locale.US, "%.2f\"", hundredths / 100f); }

    /** Long press on a cell: Word's right-click menu for tables. */
    private Page cellMenuPage() {
        return new Page("CELL", list -> {
            if (tableEditor == null) return;
            action(list, "Insert row above", () -> { closeSheet(); rowAbove(); });
            action(list, "Insert row below", () -> { closeSheet(); rowBelow(); });
            action(list, "Insert column left", () -> { closeSheet(); columnLeft(); });
            action(list, "Insert column right", () -> { closeSheet(); columnRight(); });
            row(list, "Delete cells", "", () -> push(deleteCellsPage()));
            action(list, "Delete row", () -> { closeSheet(); deleteLines(true); });
            action(list, "Delete column", () -> { closeSheet(); deleteLines(false); });
            if (tableEditor.onMerged()) action(list, "Unmerge cells", () -> { closeSheet(); mergeOrSplit(); });
            else if (!java.util.Arrays.equals(sel(), new int[] {sel()[0], sel()[1], sel()[0], sel()[1]})) {
                action(list, "Merge cells", () -> { closeSheet(); mergeOrSplit(); });
            }
            row(list, "Split cells", "", () -> push(splitCellsPage()));
            row(list, "Borders", "", () -> push(bordersPage()));
            row(list, "Table properties", "", () -> push(propertiesPage()));
            action(list, "Edit table tools", () -> { closeSheet(); showTablePanel(true); });
        });
    }

    private Page deleteCellsPage() {
        return new Page("DELETE CELLS", list -> {
            action(list, "Shift cells left", () -> { closeSheet(); changeTable(t -> t.deleteCells(sel(), true), null); });
            action(list, "Shift cells up", () -> { closeSheet(); changeTable(t -> t.deleteCells(sel(), false), null); });
            action(list, "Delete entire row", () -> { closeSheet(); deleteLines(true); });
            action(list, "Delete entire column", () -> { closeSheet(); deleteLines(false); });
        });
    }

    /** Word's Split Cells: the selected cell (or the cells, merged first) becomes columns × rows cells. */
    private Page splitCellsPage() {
        int[] cols = {2}, rows = {1};
        return new Page("SPLIT CELLS", list -> {
            stepper(list, "Columns", cols, 1, 20, 1, String::valueOf, null);
            stepper(list, "Rows", rows, 1, 40, 1, String::valueOf, null);
            action(list, "Split", () -> {
                closeSheet();
                int[] s = sel();
                changeTable(t -> {
                    Table m = s[0] != s[2] || s[1] != s[3] ? t.merge(s) : t;
                    return m.splitCell(s[0], s[1], cols[0], rows[0]);
                }, x -> new int[] {s[0], s[1], s[0], s[1]});
            });
        });
    }

    private Page autofitPage() {
        return new Page("AUTOFIT", list -> {
            int now = tableEditor == null ? 0 : tableEditor.table().autofit;
            choice(list, "AutoFit contents", now == Table.CONTENTS, () -> changeTable(t -> t.withAutofit(Table.CONTENTS), null));
            choice(list, "AutoFit window", now == Table.WINDOW, () -> changeTable(t -> t.withAutofit(Table.WINDOW), null));
            choice(list, "Fixed column width", now == Table.FIXED, () -> changeTable(this::fixedWidths, null));
        });
    }

    private Page directionPage() {
        return new Page("TEXT DIRECTION", list -> {
            int[] s = sel();
            int now = tableEditor == null ? 0 : tableEditor.table().dir[s[0]][s[1]];
            String[] names = {"Horizontal", "Turned down (top to bottom)", "Turned up (bottom to top)"};
            for (int d = 0; d < 3; d++) {
                final int dir = d;
                choice(list, names[d], now == d, () -> changeTable(t -> t.withDirection(sel(), dir), null));
            }
        });
    }

    private Page marginsPage() {
        return new Page("CELL MARGINS", list -> {
            if (tableEditor == null) return;
            Table t = tableEditor.table();
            int[] h = {Math.round(t.padH)}, v = {Math.round(t.padV)};
            stepper(list, "Left and right", h, 0, 36, 1, x -> x + " pt", x -> changeTable(tt -> tt.withMargins(x, tt.padV), null));
            stepper(list, "Top and bottom", v, 0, 36, 1, x -> x + " pt", x -> changeTable(tt -> tt.withMargins(tt.padH, x), null));
        });
    }

    private Page styleOptionsPage() {
        return new Page("STYLE OPTIONS", list -> {
            if (tableEditor == null) return;
            Table t = tableEditor.table();
            boolean[] o = {t.headerRows > 0, t.totalRow, t.bandedRows, t.firstColumn, t.lastColumn, t.bandedColumns};
            String[] names = {"Header row", "Total row", "Banded rows", "First column", "Last column", "Banded columns"};
            for (int i = 0; i < names.length; i++) {
                final int k = i;
                toggle(list, names[i], o[i], on -> {
                    o[k] = on;
                    changeTable(x -> x.withStyleOptions(o[0], o[1], o[2], o[3], o[4], o[5]), null);
                });
            }
        });
    }

    static final int[] PEN_EIGHTHS = {2, 4, 6, 8, 12, 18, 24};
    static final String[] PEN_NAMES = {"¼ pt", "½ pt", "¾ pt", "1 pt", "1½ pt", "2¼ pt", "3 pt"};
    static final String[] BORDER_CHOICES = {"All borders", "Outside borders", "Inside borders", "No border", "Top border",
            "Bottom border", "Left border", "Right border", "Inside horizontal", "Inside vertical"};

    /** Word's Borders menu, with the pen's colour and weight. */
    private Page bordersPage() {
        return new Page("BORDERS", list -> {
            int c = Arrays.asList(Arrays.stream(BORDER_COLOURS).boxed().toArray(Integer[]::new)).indexOf(penColour);
            int w = Arrays.stream(PEN_EIGHTHS).boxed().collect(java.util.stream.Collectors.toList()).indexOf(penEighths);
            row(list, "Pen colour", c >= 0 ? BORDER_NAMES[c] : "Custom", () -> push(new Page("PEN COLOUR", l -> {
                for (int i = 0; i < BORDER_COLOURS.length; i++) {
                    final int colour = BORDER_COLOURS[i];
                    choice(l, BORDER_NAMES[i], penColour == colour, () -> penColour = colour);
                }
            })));
            row(list, "Pen weight", w >= 0 ? PEN_NAMES[w] : penEighths / 8f + " pt", () -> push(new Page("PEN WEIGHT", l -> {
                for (int i = 0; i < PEN_EIGHTHS.length; i++) {
                    final int e = PEN_EIGHTHS[i];
                    choice(l, PEN_NAMES[i], penEighths == e, () -> penEighths = e);
                }
            })));
            for (int i = 0; i < BORDER_CHOICES.length; i++) {
                final int which = i;
                action(list, BORDER_CHOICES[i], () -> {
                    closeSheet();
                    changeTable(t -> t.withBorders(sel(), which, Table.edge(penEighths, penColour)), null);
                });
            }
        });
    }

    private int sortColumn = -1;
    private boolean sortAscending = true, sortHeader = true;

    /** Word's Sort: one column, A to Z or Z to A, with or without a header row. */
    private Page sortPage() {
        return new Page("SORT", list -> {
            if (tableEditor == null) return;
            Table t = tableEditor.table();
            if (sortColumn < 0 || sortColumn >= t.columns()) sortColumn = sel()[1];
            row(list, "Sort by", columnName(t, sortColumn), () -> push(new Page("SORT BY", l -> {
                for (int c = 0; c < t.columns(); c++) {
                    final int col = c;
                    choice(l, columnName(t, c), sortColumn == c, () -> sortColumn = col);
                }
            })));
            choice2(list, "A to Z (smallest first)", sortAscending, () -> sortAscending = true);
            choice2(list, "Z to A (largest first)", !sortAscending, () -> sortAscending = false);
            toggle(list, "My table has a header row", sortHeader, on -> sortHeader = on);
            action(list, "Sort", () -> {
                closeSheet();
                Table sorted = tableEditor == null ? null : tableEditor.table().sort(sortColumn, sortAscending, sortHeader);
                if (sorted == null) show("Rows with cells merged down can't be sorted");
                else changeTable(x -> sorted, null);
            });
        });
    }

    /** A choice that stays on its page. */
    private void choice2(LinearLayout list, String name, boolean selected, Runnable action) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, selected ? Ui.WHITE : 0xCCFFFFFF), new LinearLayout.LayoutParams(0, -2, 1));
        GlyphIcon check = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.6f);
        check.setColor(Ui.RED);
        check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        r.addView(check, new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        Ui.pressable(r, 0.97f, () -> {
            action.run();
            refreshSheet();
        });
    }

    private static String columnName(Table t, int c) {
        String head = t.rows() > 0 ? t.at(0, c).trim() : "";
        String letter = TableFormula.name(0, c).replaceAll("[0-9]", "");
        return head.isEmpty() ? "Column " + letter : "Column " + letter + " · " + (head.length() > 18 ? head.substring(0, 18) + "…" : head);
    }

    private String formulaDraft, formulaFormat;

    /** Word's Formula: =SUM(ABOVE), cell names like A1 and ranges like A1:B3, with a number format. */
    private Page formulaPage() {
        int[] s = sel();
        Table now = tableEditor.table();
        formulaDraft = now.formula[s[0]][s[1]] != null ? now.formula[s[0]][s[1]] : TableFormula.suggest(now, s[0], s[1]);
        formulaFormat = now.format[s[0]][s[1]] == null ? "" : now.format[s[0]][s[1]];
        return new Page("FORMULA", list -> {
            LinearLayout r = rowShell(list);
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setText(formulaDraft);
            input.setTextColor(Ui.WHITE);
            input.setBackground(null);
            input.setContentDescription("Formula text");
            input.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
                public void onTextChanged(CharSequence a, int b, int c, int d) { }
                public void afterTextChanged(Editable e) { formulaDraft = e.toString(); }
            });
            r.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
            row(list, "Number format", formulaFormat.isEmpty() ? "General" : formulaFormat, () -> push(new Page("NUMBER FORMAT", l -> {
                for (String f : TableFormula.FORMATS) choice(l, f.isEmpty() ? "General" : f, f.equals(formulaFormat), () -> formulaFormat = f);
            })));
            row(list, "Paste function", "", () -> push(new Page("PASTE FUNCTION", l -> {
                for (String f : new String[] {"SUM", "AVERAGE", "COUNT", "MAX", "MIN", "PRODUCT", "ABS", "INT", "ROUND", "MOD", "SIGN"}) {
                    choice(l, f + "()", false, () -> formulaDraft = (formulaDraft == null || formulaDraft.isEmpty() ? "=" : formulaDraft) + f + "()");
                }
            })));
            TextView hint = label("Cells are named A1, B1 … (column letter, row number). ABOVE, BELOW, LEFT and RIGHT take the cells beside it.", 0x99FFFFFF);
            hint.setSingleLine(false);
            hint.setTextSize(13);
            hint.setPadding(Ui.dp(24), Ui.dp(8), Ui.dp(24), Ui.dp(8));
            list.addView(hint);
            action(list, "Insert formula", () -> {
                String f = formulaDraft == null ? "" : formulaDraft.trim();
                closeSheet();
                if (f.isEmpty()) return;
                if (!f.startsWith("=")) f = "=" + f;
                final String formula = f, format = formulaFormat.isEmpty() ? null : formulaFormat;
                changeTable(t -> t.withFormula(s[0], s[1], formula, format), null);
            });
        });
    }

    /** Word's Convert Table to Text: the cells become paragraphs, or lines with cells split by a mark. */
    private Page convertToTextPage() {
        return new Page("CONVERT TO TEXT", list -> {
            String[] names = {"Paragraph marks", "Tabs", "Commas", "Semicolons"};
            String[] marks = {"\n", "\t", ", ", "; "};
            for (int i = 0; i < names.length; i++) {
                final String mark = marks[i];
                action(list, names[i], () -> {
                    closeSheet();
                    convertToText(mark);
                });
            }
        });
    }

    private void convertToText(String mark) {
        if (tableEditor == null) return;
        RichText.TableSpan span = tableEditor.span;
        Table t = span.table;
        SpannableStringBuilder out = new SpannableStringBuilder();
        for (int r = 0; r < t.rows(); r++) {
            boolean first = true;
            for (int c = 0; c < t.columns(); c++) {
                if (!t.anchor(r, c)) continue;
                if (!first) out.append(mark);
                out.append(t.rich(r, c));
                first = false;
            }
            if (r < t.rows() - 1) out.append('\n');
        }
        closeTable();
        Editable e = editor.getText();
        int a = e.getSpanStart(span);
        if (a < 0) return;
        edit(() -> {
            e.removeSpan(span);
            e.replace(a, a + 1, out);
            RichText.normalize(e);
            editor.setSelection(Math.min(e.length(), a + out.length()));
        });
    }

    /** Word's Convert Text to Table: each selected line is a row, split into cells at a mark. */
    private void convertToTable(String mark) {
        Editable e = editor.getText();
        int a = RichText.paragraph(e, selStart())[0], b = RichText.paragraph(e, Math.max(selStart(), selEnd() - 1))[1];
        if (b > e.length()) b = e.length();
        CharSequence chosen = e.subSequence(a, b);
        String plain = chosen.toString();
        if (plain.indexOf('￼') >= 0) {
            show("Images and tables can't go into a table");
            return;
        }
        ArrayList<CharSequence[]> rows = new ArrayList<>();
        int cols = 1, start = 0;
        while (start <= plain.length()) {
            int end = plain.indexOf('\n', start);
            if (end < 0) end = plain.length();
            ArrayList<CharSequence> cells = new ArrayList<>();
            if (mark.equals("\n")) {
                cells.add(chosen.subSequence(start, end));
            } else {
                int p = start;
                while (true) {
                    int q = plain.indexOf(mark, p);
                    if (q < 0 || q >= end) {
                        cells.add(chosen.subSequence(p, end));
                        break;
                    }
                    cells.add(chosen.subSequence(p, q));
                    p = q + mark.length();
                }
            }
            for (int i = 0; i < cells.size(); i++) cells.set(i, trimmed(cells.get(i)));
            rows.add(cells.toArray(new CharSequence[0]));
            cols = Math.max(cols, cells.size());
            if (end >= plain.length()) break;
            start = end + 1;
        }
        CharSequence[][] grid = new CharSequence[rows.size()][cols];
        for (int r = 0; r < grid.length; r++) {
            for (int c = 0; c < cols; c++) grid[r][c] = c < rows.get(r).length ? rows.get(r)[c] : "";
        }
        RichText.TableSpan t = new RichText.TableSpan(new Table(grid, RichText.equalColumns(cols)), contentWidth(), RichText.pxPerPt);
        final int from = a, to = b;
        edit(() -> {
            e.delete(from, to);
            editor.setSelection(RichText.insertBlock(e, from, t));
        });
        handler.post(() -> openTable(t, -1, -1));
    }

    private static CharSequence trimmed(CharSequence s) {
        int a = 0, b = s.length();
        while (a < b && s.charAt(a) == ' ') a++;
        while (b > a && s.charAt(b - 1) == ' ') b--;
        return s.subSequence(a, b);
    }

    /** Word's Table Properties: Table, Row, Column and Cell. */
    private Page propertiesPage() {
        return new Page("TABLE PROPERTIES", list -> {
            if (tableEditor == null) return;
            Table t = tableEditor.table();
            int[] s = sel();
            toolSectionSheet(list, "TABLE");
            int[] pct = {t.widthPct};
            stepper(list, "Width", pct, 10, 100, 5, x -> x + " %", x -> changeTable(tt -> tt.withAutofit(Table.FIXED).withLayout(x, tt.tableAlign), null));
            String[] aligns = {"Left", "Centre", "Right"};
            row(list, "Alignment", aligns[t.tableAlign], () -> push(new Page("TABLE ALIGNMENT", l -> {
                for (int i = 0; i < 3; i++) {
                    final int k = i;
                    choice(l, aligns[i], tableEditor != null && tableEditor.table().tableAlign == k,
                            () -> changeTable(tt -> tt.withLayout(tt.widthPct, k), null));
                }
            })));

            toolSectionSheet(list, s[0] == s[2] ? "ROW " + (s[0] + 1) : "ROWS " + (s[0] + 1) + " TO " + (s[2] + 1));
            String[] rules = {"Automatic", "At least", "Exactly"};
            row(list, "Height", rules[t.rowRule[s[0]]] + (t.rowRule[s[0]] == Table.AUTO ? "" : " " + Math.round(t.rowPt[s[0]]) + " pt"),
                    () -> push(rowHeightPage()));
            toggle(list, "Repeat as header row at the top of each page", t.headerRows > 0 && s[0] == 0,
                    on -> changeTable(tt -> tt.withHeaderRows(on ? s[2] + 1 : 0), null));

            toolSectionSheet(list, "COLUMN " + TableFormula.name(0, s[1]).replaceAll("[0-9]", ""));
            RichText.TableSpan span = tableEditor.span;
            float pxPerInch = 72 * span.pxPerPoint;
            float[] drawn = span.drawnColumns(editor.getPaint());
            int[] width = {Math.round(drawn[s[1]] * span.tableWidth() / pxPerInch * 100)};
            stepper(list, "Width", width, 20, Math.round(span.width / pxPerInch * 100), 10, WriteActivity::inches,
                    x -> changeTable(tt -> columnWidth(fixedWidths(tt), s[1], x / 100f * pxPerInch), null));

            toolSectionSheet(list, "CELL");
            String[] vertical = {"Top", "Centre", "Bottom"};
            int a = t.align[s[0]][s[1]];
            row(list, "Vertical alignment", vertical[a / 3], () -> push(new Page("VERTICAL ALIGNMENT", l -> {
                for (int i = 0; i < 3; i++) {
                    final int v = i;
                    choice(l, vertical[i], a / 3 == v, () -> changeTable(tt -> {
                        Table out = tt;
                        int[] ss = sel();
                        for (int r = ss[0]; r <= ss[2]; r++) {
                            for (int c = ss[1]; c <= ss[3]; c++) out = out.withAlign(new int[] {r, c, r, c}, v * 3 + tt.align[r][c] % 3);
                        }
                        return out;
                    }, null));
                }
            })));
            toggle(list, "Wrap text", !t.nowrap[s[0]][s[1]], on -> changeTable(tt -> tt.withWrap(sel(), on), null));
            row(list, "Cell margins", Math.round(t.padH) + " / " + Math.round(t.padV) + " pt", () -> push(marginsPage()));
        });
    }

    private void toolSectionSheet(LinearLayout list, String name) {
        TextView t = label(name, 0x99FFFFFF);
        t.setTextSize(12);
        t.setLetterSpacing(0.12f);
        t.setPadding(Ui.dp(24), Ui.dp(16), Ui.dp(24), Ui.dp(4));
        list.addView(t);
    }

    /** Column c made `px` wide; the next column (or the one before the last) gives or takes the difference. */
    private Table columnWidth(Table t, int c, float px) {
        RichText.TableSpan span = tableEditor.span;
        float tw = span.tableWidth();
        float[] w = t.cols.clone();
        int other = c + 1 < w.length ? c + 1 : c - 1;
        if (other < 0) {
            int pct = Math.round(100f * px / span.width);
            return t.withLayout(pct, t.tableAlign);
        }
        float want = px / tw, least = 0.03f;
        float pair = w[c] + w[other];
        want = Math.max(least, Math.min(pair - least, want));
        w[other] = pair - want;
        w[c] = want;
        return t.withColumns(w);
    }

    private Page rowHeightPage() {
        return new Page("ROW HEIGHT", list -> {
            if (tableEditor == null) return;
            int[] s = sel();
            Table t = tableEditor.table();
            float[] drawn = tableEditor.span.rowHeightsPt(editor.getPaint());
            int[] pt = {Math.round(t.rowRule[s[0]] == Table.AUTO ? drawn[s[0]] : t.rowPt[s[0]])};
            String[] rules = {"Automatic", "At least", "Exactly"};
            for (int i = 0; i < 3; i++) {
                final int rule = i;
                choice2(list, rules[i], t.rowRule[s[0]] == i, () -> changeTable(tt -> tt.withRowHeight(s[0], s[2], rule, pt[0]), null));
            }
            stepper(list, "Height", pt, 4, 600, 2, x -> x + " pt", x -> changeTable(tt -> tt.withRowHeight(s[0], s[2],
                    tt.rowRule[s[0]] == Table.AUTO ? Table.AT_LEAST : tt.rowRule[s[0]], x), null));
        });
    }

    static final String[] POSITIONS = {"Top left", "Top centre", "Top right", "Middle left", "Centre", "Middle right",
            "Bottom left", "Bottom centre", "Bottom right"};

    /** A cell drawn with three lines of text at one of the nine positions. */
    static final class AlignButton extends View {
        final int position;
        boolean on;
        final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        AlignButton(Context c, int position, boolean on) {
            super(c);
            this.position = position;
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeWidth(Ui.dp(2.2f));
            this.on = !on;
            setOn(on);
        }
        void setOn(boolean now) {
            if (now == on) return;
            on = now;
            setBackground(on ? new Ui.Glass(Ui.dp(10), Ui.OCHRE, Ui.TAN) : new Ui.Glass(Ui.dp(10), 0x1AFFFFFF));
            ink.setColor(on ? 0xFF1C1512 : Ui.WHITE);
            setSelected(on);
            invalidate();
        }
        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), pad = Math.min(Ui.dp(12), h * 0.22f), gap = Math.min(Ui.dp(6), h * 0.14f);
            float[] lengths = {0.62f, 0.42f, 0.54f};
            float block = gap * 2, top;
            int v = position / 3, hz = position % 3;
            top = v == 0 ? pad : v == 1 ? (h - block) / 2 : h - pad - block;
            float room = w - 2 * pad;
            for (int i = 0; i < 3; i++) {
                float len = room * lengths[i], y = top + i * gap;
                float x0 = hz == 0 ? pad : hz == 1 ? (w - len) / 2 : w - pad - len;
                c.drawLine(x0, y, x0 + len, y, ink);
            }
        }
    }

    /** Light shades, so dark text stays easy to read on them. */
    static final int[] CELL_COLOURS = {0xFFFFF2A8, 0xFFFFD9A8, 0xFFF8B4B4, 0xFFF6C1DA, 0xFFDCCFEE, 0xFFC4DAF5,
            0xFFBFE6E0, 0xFFCBE6C3, 0xFFE0E0E0, 0xFFF3D39A, 0xFFEADBC4, 0xFFFFFFFF};
    static final String[] CELL_COLOUR_NAMES = {"Yellow", "Orange", "Red", "Pink", "Violet", "Blue", "Teal", "Green",
            "Grey", "Ochre", "Tan", "White"};

    private Page cellColourPage() {
        return new Page("SHADING", list -> {
            if (tableEditor == null) return;
            int[] s = sel();
            int now = tableEditor.table().fill[s[0]][s[1]];
            swatch(list, "None", 0, now == 0, () -> changeTable(t -> t.withFill(sel(), 0), null));
            for (int i = 0; i < CELL_COLOURS.length; i++) {
                final int c = CELL_COLOURS[i];
                swatch(list, CELL_COLOUR_NAMES[i], c, now == c, () -> changeTable(t -> t.withFill(sel(), c), null));
            }
        });
    }

    static final int[] BORDER_COLOURS = {0xFF1F1F1F, 0xFFC08A2E, 0xFFB5573D, 0xFF4D6573, 0xFF4F8A5B, 0xFF7A5BA8, 0xFF6B6B6B, 0xFFBDBDBD};
    static final String[] BORDER_NAMES = {"Black", "Ochre", "Rust", "Slate", "Green", "Violet", "Grey", "Light grey"};

    /** Colour styles like Word's table styles: border, shaded header row and banded rows. */
    private Page tableStylePage() {
        return new Page("TABLE STYLES", list -> {
            if (tableEditor == null) return;
            Table now = tableEditor.table();
            for (Table.Style st : Table.STYLES) {
                swatch(list, st.name, st.head == 0 ? st.border : st.head, false, () -> changeTable(t -> t.withStyle(st), null));
            }
            int b = Arrays.asList(Arrays.stream(BORDER_COLOURS).boxed().toArray(Integer[]::new)).indexOf(now.border);
            row(list, "Border colour", b >= 0 ? BORDER_NAMES[b] : "Custom", () -> push(new Page("BORDER COLOUR", l -> {
                for (int i = 0; i < BORDER_COLOURS.length; i++) {
                    final int c = BORDER_COLOURS[i];
                    swatch(l, BORDER_NAMES[i], c, tableEditor != null && tableEditor.table().border == c,
                            () -> changeTable(t -> t.withBorder(c), null));
                }
            })));
            row(list, "Style options", "", () -> push(styleOptionsPage()));
        });
    }

    @Override
    protected void onBack() {
        if (pages.isEmpty() && tableEditor != null) closeTable();
        else super.onBack();
    }

    private Page settings() {
        return new Page("DOCUMENT", list -> {
            action(list, "Save as PDF", () -> {
                closeSheet();
                savePdf();
            });
            row(list, "Save as", "", () -> push(savePage()));
            action(list, "Open", () -> confirmThen(this::openFile));
            action(list, "New document", () -> confirmThen(this::newDocument));
            row(list, "Page setup", paperName(pageSetup), () -> push(pageSetupPage()));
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
        // Keys typed into a table cell or a sheet are not for the page.
        if (getCurrentFocus() instanceof EditText && getCurrentFocus() != editor) return false;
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
                case KeyEvent.KEYCODE_ENTER: action = this::pageBreak; break;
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
