package app.voyager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Layout;
import android.text.Spanned;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Edits a table where it sits on the page, like Word: tap a cell and type in it, drag across
 * cells to select them, drag the line between two columns to resize them. Like Google Docs it
 * puts a ruler above the table and one beside it: drag the marks on them to change column
 * widths, the table's width and row heights; tap a part of a ruler to select that column or
 * row, or the corner to select the whole table. It lies over the table it edits, in the view
 * that holds the pages, reaching out by one ruler's width above and to the left.
 */
final class TableEditor extends FrameLayout {
    interface Host {
        /** Puts a changed table in place of the old one, as one change that can be undone. */
        void apply(RichText.TableSpan old, RichText.TableSpan next);
        /** The selection or the table changed, so the table toolbar can update. */
        void tableChanged();
        /** The table is gone (deleted, or undone away). */
        void tableLost();
        /** A cell was held down: show what can be done with it. */
        void cellMenu(int r, int c);
        /** Whether the pencil is on: strokes draw new lines through cells instead of selecting. */
        boolean drawing();
    }

    private final TextView editor;
    private final Host host;
    RichText.TableSpan span;
    private int offset;
    /** The selected cells: first row, first column, last row, last column. */
    private int[] sel = {0, 0, 0, 0};
    private int row, col;
    final EditText cell;
    private boolean loading;
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(), knob = new Paint(Paint.ANTI_ALIAS_FLAG),
            bar = new Paint(Paint.ANTI_ALIAS_FLAG), barSel = new Paint(), tick = new Paint(Paint.ANTI_ALIAS_FLAG),
            pencil = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The rulers' thickness: the table starts this far in from the overlay's top and left. */
    final int ruler = Ui.dp(20);
    private final ViewTreeObserver.OnPreDrawListener follow = () -> {
        place();
        return true;
    };

    TableEditor(Context c, TextView editor, RichText.TableSpan span, Host host) {
        super(c);
        this.editor = editor;
        this.span = span;
        this.host = host;
        this.offset = editor.getText() instanceof Spanned ? ((Spanned) editor.getText()).getSpanStart(span) : 0;
        setWillNotDraw(false);
        setClipChildren(false);
        mark.setStyle(Paint.Style.STROKE);
        mark.setStrokeWidth(Ui.dp(2));
        mark.setColor(Ui.OCHRE);
        shade.setColor(0x33E3A857);
        knob.setColor(Ui.OCHRE);
        bar.setColor(0xD9ECE8E0);
        barSel.setColor(0x66E3A857);
        tick.setColor(0xFF8A8577);
        pencil.setStyle(Paint.Style.STROKE);
        pencil.setStrokeWidth(Ui.dp(2));
        pencil.setColor(Ui.OCHRE);
        pencil.setPathEffect(new android.graphics.DashPathEffect(new float[] {Ui.dp(6), Ui.dp(4)}, 0));

        cell = new EditText(c) {
            @Override
            protected void onSelectionChanged(int a, int b) {
                super.onSelectionChanged(a, b);
                // The table toolbar shows the formatting at the cursor.
                if (TableEditor.this.host != null) TableEditor.this.host.tableChanged();
            }
        };
        cell.setIncludeFontPadding(false);
        cell.setLineSpacing(0, 1.15f);
        cell.setTextColor(0xFF1F1F1F);
        cell.setHighlightColor(0x55E3A857);
        cell.setContentDescription("Cell text");
        cell.setOnKeyListener((v, code, e) -> navigate(code, e));
        cell.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            public void onTextChanged(CharSequence s, int a, int b, int n) { }
            public void afterTextChanged(Editable e) {
                if (!loading) commitCell();
            }
        });
        addView(cell, new LayoutParams(1, 1));
    }

    /**
     * Arrow keys and Tab move between cells like Word: an arrow moves on when the cursor is already
     * at that edge of the cell's text; Tab goes to the next cell (Shift+Tab the one before).
     */
    private boolean navigate(int code, android.view.KeyEvent e) {
        if (e.getAction() != android.view.KeyEvent.ACTION_DOWN || e.isCtrlPressed() || e.isAltPressed()) return false;
        int a = cell.getSelectionStart(), b = cell.getSelectionEnd();
        Layout l = cell.getLayout();
        int r = row, c = col, rows = span.rows(), cols = span.columns();
        switch (code) {
            case android.view.KeyEvent.KEYCODE_TAB:
                if (e.isShiftPressed()) {
                    if (c > 0) c--; else if (r > 0) { r--; c = cols - 1; }
                } else if (sel[3] + 1 < cols) {
                    c = sel[3] + 1;
                } else if (r + 1 < rows) {
                    r++;
                    c = 0;
                }
                break;
            case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                if (e.isShiftPressed() || a != 0 || b != 0 || c == 0) return false;
                c--;
                break;
            case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                if (e.isShiftPressed() || a != cell.length() || b != cell.length() || sel[3] + 1 >= cols) return false;
                c = sel[3] + 1;
                break;
            case android.view.KeyEvent.KEYCODE_DPAD_UP:
                if (e.isShiftPressed() || r == 0 || (l != null && l.getLineForOffset(a) > 0)) return false;
                r--;
                break;
            case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                if (e.isShiftPressed() || sel[2] + 1 >= rows || (l != null && l.getLineForOffset(b) < l.getLineCount() - 1)) return false;
                r = sel[2] + 1;
                break;
            default:
                return false;
        }
        if (code == android.view.KeyEvent.KEYCODE_DPAD_LEFT || code == android.view.KeyEvent.KEYCODE_DPAD_UP) {
            // Going back lands on the merged area that holds that cell.
            int[] x = span.table.extent(r, c);
            r = x[0];
            c = x[1];
        }
        boolean forward = code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT || code == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                || (code == android.view.KeyEvent.KEYCODE_TAB && !e.isShiftPressed());
        select(r, c);
        // Moving forward starts at the beginning of the new cell, back at its end (select() puts it at the end).
        if (forward && code != android.view.KeyEvent.KEYCODE_TAB) cell.setSelection(0);
        if (code == android.view.KeyEvent.KEYCODE_TAB) cell.setSelection(0, cell.length());
        return true;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        editor.getViewTreeObserver().addOnPreDrawListener(follow);
    }

    @Override
    protected void onDetachedFromWindow() {
        editor.getViewTreeObserver().removeOnPreDrawListener(follow);
        super.onDetachedFromWindow();
    }

    Table table() { return span.table; }

    /** Whether one cell is being typed in (rather than a block of cells selected). */
    boolean typing() { return cell.getVisibility() == VISIBLE; }

    /** Puts the cell's text and formatting into the table, after typing or a format change. */
    void commitCell() {
        if (!typing()) return;
        RichText.TableSpan now = span, next = now.with(now.table.withText(row, col, cell.getText()));
        if (next.table.key().equals(now.table.key())) return;
        span = next;
        host.apply(now, next);
    }

    int[] selection() { return sel.clone(); }

    /** Whether the selection is exactly one merged area. */
    boolean onMerged() {
        int[] e = span.table.extent(sel[0], sel[1]);
        return (e[0] != e[2] || e[1] != e[3]) && java.util.Arrays.equals(e, sel);
    }

    /** Selects one cell and puts the cursor in it. */
    void select(int r, int c) {
        int[] e = span.table.extent(Math.max(0, Math.min(span.rows() - 1, r)), Math.max(0, Math.min(span.columns() - 1, c)));
        row = e[0];
        col = e[1];
        sel = e;
        loadCell();
        cell.setVisibility(VISIBLE);
        cell.requestFocus();
        cell.setSelection(cell.length());
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(cell, InputMethodManager.SHOW_IMPLICIT);
        place();
        invalidate();
        host.tableChanged();
    }

    /** Selects a block of cells, grown so it doesn't cut a merged area. */
    void selectRange(int r0, int c0, int r1, int c1) {
        int[] s = span.table.whole(r0, c0, r1, c1);
        if (java.util.Arrays.equals(s, sel) && (cell.getVisibility() == VISIBLE) == java.util.Arrays.equals(s, span.table.extent(s[0], s[1]))) return;
        if (java.util.Arrays.equals(s, span.table.extent(s[0], s[1]))) {
            select(s[0], s[1]);
            return;
        }
        sel = s;
        row = s[0];
        col = s[1];
        cell.clearFocus();
        cell.setVisibility(INVISIBLE);
        invalidate();
        host.tableChanged();
    }

    /** Shows a changed table (from the toolbar) and keeps the selection inside it. */
    void show(RichText.TableSpan next, int[] keep) {
        span = next;
        int[] k = keep == null ? sel : keep;
        sel = new int[] {-1, -1, -1, -1};
        int last = next.rows() - 1, right = next.columns() - 1;
        selectRange(Math.min(k[0], last), Math.min(k[1], right), Math.min(k[2], last), Math.min(k[3], right));
    }

    private void loadCell() {
        Table t = span.table;
        Paint p = editor.getPaint();
        cell.setTextSize(TypedValue.COMPLEX_UNIT_PX, p.getTextSize());
        Typeface face = p.getTypeface();
        cell.setTypeface(t.boldAt(row, col) ? Typeface.create(face, Typeface.BOLD) : face);
        loading = true;
        cell.setText(t.rich(row, col));
        loading = false;
        int a = t.align[row][col];
        int h = a % 3 == 1 ? Gravity.CENTER_HORIZONTAL : a % 3 == 2 ? Gravity.RIGHT : Gravity.LEFT;
        int v = a / 3 == 1 ? Gravity.CENTER_VERTICAL : a / 3 == 2 ? Gravity.BOTTOM : Gravity.TOP;
        cell.setGravity(h | v);
        int px = span.padX(), py = span.padY();
        cell.setPadding(px, py, px, py);
        int fill = t.fill[row][col];
        cell.setBackgroundColor(fill == 0 ? 0xFFFFFFFF : fill);
    }

    /** Where the editor's text starts, in this view's parent. */
    private int[] editorOrigin() {
        int x = editor.getTotalPaddingLeft() - editor.getScrollX(), y = editor.getTotalPaddingTop() - editor.getScrollY();
        View v = editor;
        ViewParent target = getParent();
        while (v != null && v != target) {
            x += v.getLeft();
            y += v.getTop();
            ViewParent p = v.getParent();
            if (p == target || !(p instanceof View)) break;
            v = (View) p;
            x -= v.getScrollX();
            y -= v.getScrollY();
        }
        // Margins are measured inside the holder's padding.
        if (target instanceof View) {
            x -= ((View) target).getPaddingLeft();
            y -= ((View) target).getPaddingTop();
        }
        return new int[] {x, y};
    }

    /** Follows the table as the text around it changes. */
    void place() {
        if (!(editor.getText() instanceof Spanned)) return;
        Spanned text = (Spanned) editor.getText();
        int a = text.getSpanStart(span);
        if (a < 0) {
            // Replaced: by undo, or when the page was refitted. Take up the table now at that place.
            RichText.TableSpan[] found = text.getSpans(Math.min(offset, text.length()), Math.min(offset + 1, text.length()), RichText.TableSpan.class);
            if (found.length == 0) {
                host.tableLost();
                return;
            }
            boolean same = found[0].table.key().equals(span.table.key());
            span = found[0];
            a = text.getSpanStart(span);
            if (!same) {
                int[] k = sel;
                post(() -> show(span, k));
            }
        }
        offset = a;
        Layout l = editor.getLayout();
        if (l == null) return;
        int line = l.getLineForOffset(a);
        int[] o = editorOrigin();
        Paint p = editor.getPaint();
        int total = span.height(p), drawn = span.drawnHeight();
        int x = o[0] + Math.round(l.getPrimaryHorizontal(a)) - ruler;
        int y = o[1] + l.getLineBaseline(line) - total - ruler;
        LayoutParams lp = (LayoutParams) getLayoutParams();
        int w = span.width + ruler, h = drawn + ruler;
        if (lp != null && (lp.leftMargin != x || lp.topMargin != y || lp.width != w || lp.height != h)) {
            lp.leftMargin = x;
            lp.topMargin = y;
            lp.width = w;
            lp.height = h;
            setLayoutParams(lp);
        }
        Rect box = span.cellBox(p, row, col);
        box.offset(ruler, ruler);
        LayoutParams cp = (LayoutParams) cell.getLayoutParams();
        if (cp.leftMargin != box.left || cp.topMargin != box.top || cp.width != box.width() || cp.height != box.height()) {
            cp.leftMargin = box.left;
            cp.topMargin = box.top;
            cp.width = box.width();
            cp.height = box.height();
            cell.setLayoutParams(cp);
        }
        invalidate();
    }

    /** The cell under a point in the editor's own coordinates, or null. */
    int[] cellAtEditor(float x, float y) {
        Spanned text = (Spanned) editor.getText();
        Layout l = editor.getLayout();
        int a = text.getSpanStart(span);
        if (l == null || a < 0) return null;
        Paint p = editor.getPaint();
        float left = editor.getTotalPaddingLeft() - editor.getScrollX() + l.getPrimaryHorizontal(a);
        float top = editor.getTotalPaddingTop() - editor.getScrollY() + l.getLineBaseline(l.getLineForOffset(a)) - span.height(p);
        return span.cellAt(p, x - left, y - top);
    }

    // ---------------------------------------------------------------- drawing

    /** The selection's box, in table coordinates. */
    private Rect selectionBox(Paint p) {
        Rect a = span.cellBox(p, sel[0], sel[1]), b = span.cellBox(p, sel[2], sel[3]);
        return new Rect(Math.min(a.left, b.left), Math.min(a.top, b.top), Math.max(a.right, b.right), Math.max(a.bottom, b.bottom));
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        Paint p = editor.getPaint();
        drawRulers(c, p);
        c.save();
        c.translate(ruler, ruler);
        Rect box = selectionBox(p);
        if (cell.getVisibility() != VISIBLE) c.drawRect(box, shade);
        c.restore();
        super.dispatchDraw(c);
        c.save();
        c.translate(ruler, ruler);
        float h = Ui.dp(1);
        c.drawRect(box.left + h, box.top + h, box.right - h, box.bottom - h, mark);
        // A guide across the table while a ruler mark is dragged.
        if (dragging == COLUMN) c.drawRect(guide - h, 0, guide + h, span.drawnHeight(), knob);
        if (dragging == ROW) c.drawRect(span.colX(0), guide - h, span.colX(span.columns()), guide + h, knob);
        if (stroke != null) c.drawLine(stroke[0], stroke[1], stroke[2], stroke[3], pencil);
        c.restore();
    }

    /** The rulers: a bar of columns above the table, a bar of rows beside it, a square in the corner. */
    private void drawRulers(Canvas c, Paint p) {
        int cols = span.columns(), rows = span.rows();
        float left = ruler + span.colX(0), right = ruler + span.colX(cols), r2 = Ui.dp(3);
        float gap = Ui.dp(3), bottom = ruler - gap;
        // Corner: the whole table.
        c.drawRoundRect(left - ruler, 0, left - gap, bottom, r2, r2, wholeSelected() ? barSel : bar);
        // Top bar: the columns.
        c.drawRoundRect(left, 0, right, bottom, r2, r2, bar);
        boolean whole = sel[0] == 0 && sel[2] == rows - 1;
        if (whole && !wholeSelected()) c.drawRect(ruler + span.colX(sel[1]), 0, ruler + span.colX(sel[3] + 1), bottom, barSel);
        for (int i = 1; i <= cols; i++) {
            float x = ruler + (dragging == COLUMN && moving == i ? guide : span.colX(i));
            drawMark(c, x, bottom / 2f, true);
        }
        // Left bar: the rows, following the table onto later pages.
        int drawn = span.drawnHeight();
        c.drawRoundRect(0, ruler, bottom, ruler + drawn, r2, r2, bar);
        boolean across = sel[1] == 0 && sel[3] == cols - 1;
        if (across && !wholeSelected()) {
            Rect a = span.cellBox(p, sel[0], 0), b = span.cellBox(p, sel[2], 0);
            c.drawRect(0, ruler + a.top, bottom, ruler + b.bottom, barSel);
        }
        for (int r = 0; r < rows; r++) {
            float y = ruler + (dragging == ROW && moving == r ? guide : rowBottom(p, r));
            drawMark(c, bottom / 2f, y, false);
        }
    }

    /** A handle on a ruler: an upright one on the top bar, a flat one on the left bar. */
    private void drawMark(Canvas c, float x, float y, boolean upright) {
        float a = Ui.dp(upright ? 2.5f : 6), b = Ui.dp(upright ? 6 : 2.5f), r = Ui.dp(1.5f);
        c.drawRoundRect(x - a, y - b, x + a, y + b, r, r, tick);
    }

    private boolean wholeSelected() {
        return sel[0] == 0 && sel[1] == 0 && sel[2] == span.rows() - 1 && sel[3] == span.columns() - 1 && (span.rows() > 1 || span.columns() > 1);
    }

    /** The bottom of row r, in table coordinates (with any page gap above it). */
    private int rowBottom(Paint p, int r) {
        // The row's own top with its page shift, plus its height.
        return span.rowY(p, r) + Math.round(span.rowHeightsPt(p)[r] * span.pxPerPoint);
    }

    // ---------------------------------------------------------------- touch

    private static final int NONE = 0, COLUMN = 1, ROW = 2, SELECT = 3, PICK_COLUMNS = 4, PICK_ROWS = 5, DRAW = 6;
    private int dragging = NONE, moving = -1, startR, startC, pickFrom;
    private float guide, downX, downY;
    private boolean dragged, held;
    private float[] stroke;
    /** Set by a hold on a cell: dragging now selects cells, and lifting without dragging shows the cell menu. */
    private boolean extending;
    private final Runnable hold = () -> {
        held = true;
        if (dragging == SELECT && !dragged) {
            int[] e = span.table.extent(startR, startC);
            boolean inside = e[0] >= sel[0] && e[2] <= sel[2] && e[1] >= sel[1] && e[3] <= sel[3];
            if (!inside) select(startR, startC);
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            extending = true;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        }
    };

    /** The ruler mark between columns (1 .. columns; columns is the table's right edge) under x, if any. */
    private int columnMarkAt(float x) {
        int slop = Ui.dp(12);
        for (int i = span.columns(); i >= 1; i--) if (Math.abs(x - span.colX(i)) < slop) return i;
        return -1;
    }

    /** The row whose bottom mark is under y, if any. */
    private int rowMarkAt(Paint p, float y) {
        int slop = Ui.dp(10);
        for (int r = span.rows() - 1; r >= 0; r--) if (Math.abs(y - rowBottom(p, r)) < slop) return r;
        return -1;
    }

    /** The line between two columns, inside the table, under x (1 .. columns - 1), if any. */
    private int innerBorderAt(float x) {
        int slop = Ui.dp(12);
        for (int i = 1; i < span.columns(); i++) if (Math.abs(x - span.colX(i)) < slop) return i;
        return -1;
    }

    private int rowAtY(Paint p, float y) {
        for (int r = 0; r < span.rows(); r++) if (y < rowBottom(p, r)) return r;
        return span.rows() - 1;
    }

    private int columnAtX(float x) {
        for (int c = 0; c < span.columns(); c++) if (x < span.colX(c + 1)) return c;
        return span.columns() - 1;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() != MotionEvent.ACTION_DOWN) return false;
        // The pencil, the rulers and the lines between columns work even over the cell being typed in.
        float x = ev.getX() - ruler, y = ev.getY() - ruler;
        return host.drawing() || x < 0 || y < 0 || innerBorderAt(x) > 0;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        Paint p = editor.getPaint();
        float x = ev.getX() - ruler, y = ev.getY() - ruler;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = x;
                downY = y;
                dragged = false;
                held = false;
                extending = false;
                moving = -1;
                if (x < 0 && y < 0) {
                    dragging = NONE; // the corner: chosen on release
                } else if (y < 0) {
                    moving = columnMarkAt(x);
                    dragging = moving > 0 ? COLUMN : PICK_COLUMNS;
                    pickFrom = columnAtX(x);
                } else if (x < 0) {
                    moving = rowMarkAt(p, y);
                    dragging = moving >= 0 ? ROW : PICK_ROWS;
                    pickFrom = rowAtY(p, y);
                } else if (host.drawing()) {
                    dragging = DRAW;
                    stroke = new float[] {x, y, x, y};
                } else {
                    moving = innerBorderAt(x);
                    dragging = moving > 0 ? COLUMN : SELECT;
                    int[] at = span.cellAt(p, x, y);
                    if (at == null) at = new int[] {rowAtY(p, y), columnAtX(x)};
                    startR = at[0];
                    startC = at[1];
                    if (dragging == SELECT) postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout());
                }
                guide = dragging == ROW ? y : x;
                // Dragging a ruler mark, a line or the pencil is for this view; a plain drag on the cells
                // is left for the page to scroll with, until a hold turns it into selecting.
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(dragging != SELECT);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (Math.hypot(x - downX, y - downY) > Ui.dp(8)) {
                    dragged = true;
                    removeCallbacks(hold);
                }
                if (held && !extending) return true;
                if (extending && !dragged) return true;
                switch (dragging) {
                    case COLUMN:
                        guide = limitColumn(moving, x);
                        invalidate();
                        break;
                    case ROW:
                        guide = Math.max(span.rowY(p, moving) + Ui.dp(8), y);
                        invalidate();
                        break;
                    case PICK_COLUMNS:
                        if (dragged) selectRange(0, pickFrom, span.rows() - 1, columnAtX(Math.max(0, x)));
                        break;
                    case PICK_ROWS:
                        if (dragged) selectRange(pickFrom, 0, rowAtY(p, Math.max(0, y)), span.columns() - 1);
                        break;
                    case DRAW:
                        stroke[2] = x;
                        stroke[3] = y;
                        invalidate();
                        break;
                    case SELECT:
                        // Only after a hold: before that a drag scrolls the page.
                        if (dragged && extending) {
                            int[] at = span.cellAt(p, Math.max(span.colX(0), Math.min(span.colX(span.columns()) - 1, x)),
                                    Math.max(0, Math.min(span.drawnHeight() - 1, y)));
                            if (at != null) selectRange(startR, startC, at[0], at[1]);
                        }
                        break;
                    default:
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                removeCallbacks(hold);
                int was = dragging;
                dragging = NONE;
                if (extending) {
                    extending = false;
                    if (!dragged) host.cellMenu(startR, startC);
                    invalidate();
                    return true;
                }
                if (held) {
                    invalidate();
                    return true;
                }
                switch (was) {
                    case COLUMN:
                        if (dragged) resizeColumn(moving, limitColumn(moving, x));
                        else invalidate();
                        break;
                    case ROW:
                        if (dragged) resizeRow(moving, Math.max(span.rowY(p, moving) + Ui.dp(8), y));
                        else invalidate();
                        break;
                    case PICK_COLUMNS:
                        if (!dragged) selectRange(0, pickFrom, span.rows() - 1, pickFrom);
                        break;
                    case PICK_ROWS:
                        if (!dragged) selectRange(pickFrom, 0, pickFrom, span.columns() - 1);
                        break;
                    case DRAW:
                        drawLine(p, stroke);
                        stroke = null;
                        invalidate();
                        break;
                    case SELECT:
                        if (!dragged) select(startR, startC);
                        break;
                    default:
                        if (x < 0 && y < 0) selectRange(0, 0, span.rows() - 1, span.columns() - 1);
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(hold);
                extending = false;
                dragging = NONE;
                stroke = null;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    /** Keeps both columns beside a dragged mark at least 5% of the line wide; the right edge stays on the line. */
    private float limitColumn(int i, float x) {
        float least = span.width * 0.05f;
        if (i >= span.columns()) return Math.max(span.colX(i - 1) + least, Math.min(span.width, x));
        return Math.max(span.colX(i - 1) + least, Math.min(span.colX(i + 1) - least, x));
    }

    /** Moves the line before column i to x; the right edge (i == columns) changes the table's width. */
    private void resizeColumn(int i, float x) {
        Paint p = editor.getPaint();
        Table t = span.table;
        float[] widths = span.drawnColumns(p);
        if (t.autofit == Table.CONTENTS) t = t.withAutofit(Table.FIXED).withLayout(Math.round(100f * span.tableWidth() / span.width), t.tableAlign);
        int n = span.columns();
        float left = span.colX(0), tw = span.tableWidth();
        if (i >= n) {
            // Wider or narrower table: the last column takes up the change.
            float newW = x - left, old = tw;
            float[] px = new float[n];
            for (int k = 0; k < n; k++) px[k] = widths[k] * old;
            px[n - 1] = Math.max(1, px[n - 1] + newW - old);
            for (int k = 0; k < n; k++) widths[k] = px[k] / newW;
            int pct = Math.round(100f * newW / span.width);
            t = t.withAutofit(Table.FIXED).withLayout(pct, pct >= 100 ? 0 : t.tableAlign == 1 ? 1 : t.tableAlign).withColumns(widths);
        } else {
            float at = (x - left) / tw, before = 0;
            for (int k = 0; k < i - 1; k++) before += widths[k];
            float pair = widths[i - 1] + widths[i];
            widths[i - 1] = at - before;
            widths[i] = pair - widths[i - 1];
            t = t.withColumns(widths);
        }
        apply(t);
    }

    /** Makes row r reach down to y: at least that tall, or exactly that tall if it was set exactly. */
    private void resizeRow(int r, float y) {
        Paint p = editor.getPaint();
        float pt = (y - span.rowY(p, r)) / span.pxPerPoint;
        Table t = span.table;
        apply(t.withRowHeight(r, r, t.rowRule[r] == Table.EXACTLY ? Table.EXACTLY : Table.AT_LEAST, Math.round(pt)));
    }

    /**
     * A stroke of the pencil: across a cell draws a line between rows, down a cell draws a line
     * between columns, at the place the stroke passes.
     */
    private void drawLine(Paint p, float[] s) {
        float dx = Math.abs(s[2] - s[0]), dy = Math.abs(s[3] - s[1]);
        if (Math.max(dx, dy) < Ui.dp(16)) return;
        float mx = (s[0] + s[2]) / 2, my = (s[1] + s[3]) / 2;
        int[] at = span.cellAt(p, Math.max(span.colX(0), Math.min(span.colX(span.columns()) - 1, mx)), Math.max(0, Math.min(span.drawnHeight() - 1, my)));
        if (at == null) return;
        Table t = span.table;
        if (dy > dx) {
            // Down: the line between columns goes through x.
            float share = (mx - span.colX(0)) / span.tableWidth();
            if (t.autofit == Table.CONTENTS) {
                t = t.withAutofit(Table.FIXED).withColumns(span.drawnColumns(p));
            }
            apply(t.splitColumnAt(at[0], at[1], share));
        } else {
            // Across: the line under the row the stroke is in (inside a merged cell, between its rows).
            int[] e = t.extent(at[0], at[1]);
            int r = e[2];
            for (int k = e[0]; k < e[2]; k++) if (r == e[2] || Math.abs(my - rowBottom(p, k)) < Math.abs(my - rowBottom(p, r))) r = k;
            apply(t.splitRowAt(r, at[1]));
        }
    }

    private void apply(Table t) {
        RichText.TableSpan now = span, next = now.with(t);
        if (next.table.key().equals(now.table.key())) {
            invalidate();
            return;
        }
        span = next;
        host.apply(now, next);
        place();
        int[] k = sel;
        sel = new int[] {-1, -1, -1, -1};
        int last = next.rows() - 1, right = next.columns() - 1;
        selectRange(Math.min(k[0], last), Math.min(k[1], right), Math.min(k[2], last), Math.min(k[3], right));
    }
}
