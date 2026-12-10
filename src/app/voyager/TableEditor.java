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
 * cells to select them, drag the line between two columns to resize them. It lies over the
 * table it edits, in the view that holds the pages.
 */
final class TableEditor extends FrameLayout {
    interface Host {
        /** Puts a changed table in place of the old one, as one change that can be undone. */
        void apply(RichText.TableSpan old, RichText.TableSpan next);
        /** The selection or the table changed, so the table toolbar can update. */
        void tableChanged();
        /** The table is gone (deleted, or undone away). */
        void tableLost();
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
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint(), knob = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        cell.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int n) { }
            public void onTextChanged(CharSequence s, int a, int b, int n) { }
            public void afterTextChanged(Editable e) {
                if (!loading) commitCell();
            }
        });
        addView(cell, new LayoutParams(1, 1));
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
        cell.setTypeface(t.header && row == 0 ? Typeface.create(face, Typeface.BOLD) : face);
        loading = true;
        cell.setText(t.rich(row, col));
        loading = false;
        int a = t.align[row][col];
        int h = a % 3 == 1 ? Gravity.CENTER_HORIZONTAL : a % 3 == 2 ? Gravity.RIGHT : Gravity.LEFT;
        int v = a / 3 == 1 ? Gravity.CENTER_VERTICAL : a / 3 == 2 ? Gravity.BOTTOM : Gravity.TOP;
        cell.setGravity(h | v);
        int pad = span.pad();
        cell.setPadding(pad, pad, pad, pad);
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
        int x = o[0] + Math.round(l.getPrimaryHorizontal(a));
        int y = o[1] + l.getLineBaseline(line) - total;
        LayoutParams lp = (LayoutParams) getLayoutParams();
        if (lp != null && (lp.leftMargin != x || lp.topMargin != y || lp.width != span.width || lp.height != drawn)) {
            lp.leftMargin = x;
            lp.topMargin = y;
            lp.width = span.width;
            lp.height = drawn;
            setLayoutParams(lp);
        }
        Rect box = span.cellBox(p, row, col);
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

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        Paint p = editor.getPaint();
        Rect a = span.cellBox(p, sel[0], sel[1]), b = span.cellBox(p, sel[2], sel[3]);
        Rect box = new Rect(Math.min(a.left, b.left), Math.min(a.top, b.top), Math.max(a.right, b.right), Math.max(a.bottom, b.bottom));
        if (cell.getVisibility() != VISIBLE) c.drawRect(box, shade);
        float h = Ui.dp(1);
        c.drawRect(box.left + h, box.top + h, box.right - h, box.bottom - h, mark);
        // Round handles on the lines between columns: drag one to resize.
        for (int i = 1; i < span.columns(); i++) {
            float x = resizing == i ? guide : span.colX(i);
            c.drawCircle(x, -Ui.dp(9), Ui.dp(5), knob);
            if (resizing == i) c.drawRect(x - h, 0, x + h, getHeight(), knob);
        }
    }

    // ---------------------------------------------------------------- touch

    private int resizing = -1, startR, startC;
    private float guide, downX, downY;
    private boolean dragged;

    /** The line between columns under x, if any (1 .. columns - 1). */
    private int borderAt(float x, float y) {
        int slop = Ui.dp(12);
        for (int i = 1; i < span.columns(); i++) if (Math.abs(x - span.colX(i)) < slop) return i;
        return -1;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        // The lines between columns can be dragged even over the cell being typed in.
        return ev.getActionMasked() == MotionEvent.ACTION_DOWN && borderAt(ev.getX(), ev.getY()) > 0;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        Paint p = editor.getPaint();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                downX = ev.getX();
                downY = ev.getY();
                dragged = false;
                resizing = borderAt(downX, downY);
                guide = downX;
                int[] at = span.cellAt(p, downX, downY);
                if (at == null) at = new int[] {0, 0};
                startR = at[0];
                startC = at[1];
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (Math.hypot(ev.getX() - downX, ev.getY() - downY) > Ui.dp(8)) dragged = true;
                if (resizing > 0) {
                    guide = limit(resizing, ev.getX());
                    invalidate();
                } else if (dragged) {
                    int[] at = span.cellAt(p, Math.max(0, Math.min(getWidth() - 1, ev.getX())), Math.max(0, Math.min(getHeight() - 1, ev.getY())));
                    if (at != null) selectRange(startR, startC, at[0], at[1]);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (resizing > 0) {
                    int i = resizing;
                    resizing = -1;
                    if (dragged) resize(i, limit(i, ev.getX()));
                    else invalidate();
                } else if (!dragged) {
                    select(startR, startC);
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                resizing = -1;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    /** Keeps both columns beside a dragged line at least 5% of the table wide. */
    private float limit(int i, float x) {
        float least = span.width * 0.05f;
        return Math.max(span.colX(i - 1) + least, Math.min(span.colX(i + 1) - least, x));
    }

    private void resize(int i, float x) {
        float[] widths = span.cols.clone();
        float at = x / span.width, left = 0;
        for (int k = 0; k < i - 1; k++) left += widths[k];
        float pair = widths[i - 1] + widths[i];
        widths[i - 1] = at - left;
        widths[i] = pair - widths[i - 1];
        RichText.TableSpan now = span, next = now.with(now.table.withColumns(widths));
        span = next;
        host.apply(now, next);
        place();
        host.tableChanged();
    }
}
