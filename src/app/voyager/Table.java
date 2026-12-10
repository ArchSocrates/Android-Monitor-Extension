package app.voyager;

import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.function.Consumer;

/**
 * A table's contents and formatting, as Word keeps them: a grid of cells with formatted text,
 * column widths (shares of the table's width), merged areas, each cell's shading, borders, text
 * position (nine places), text direction and wrapping, formulas, row heights, header rows, the
 * table's width, alignment, cell margins and style options.
 *
 * Never changed once made: every edit returns a changed copy, so undo can keep the old one.
 */
final class Table {
    /** Where text sits in a cell: row of the position grid (top, middle, bottom) times 3 plus column (left, centre, right). */
    static final int TOP_LEFT = 0, MIDDLE_CENTER = 4, BOTTOM_RIGHT = 8;
    /** Cell sides, as stored in edges[r][c]. */
    static final int TOP = 0, RIGHT = 1, BOTTOM = 2, LEFT = 3;
    /** Text direction in a cell. */
    static final int HORIZONTAL = 0, DOWN = 1, UP = 2;
    /** Row height rules, as Word's Table Properties: automatic, at least, exactly. */
    static final int AUTO = 0, AT_LEAST = 1, EXACTLY = 2;
    /** AutoFit: fixed column widths, fit to the contents, or fit to the window (page width). */
    static final int FIXED = 0, CONTENTS = 1, WINDOW = 2;
    static final int DEFAULT_BORDER = 0xFF1F1F1F;
    /** A border is its weight in eighths of a point (top byte) and its colour (low three bytes); 0 is none. */
    static int edge(int eighths, int color) { return eighths <= 0 ? 0 : (Math.min(255, eighths) << 24) | (color & 0xFFFFFF); }
    static int weight(int edge) { return edge >>> 24; }
    static int color(int edge) { return 0xFF000000 | (edge & 0xFFFFFF); }
    static final int PLAIN_EDGE = edge(6, DEFAULT_BORDER);

    CharSequence[][] text;
    float[] cols;
    int[][] fill, align, dir;
    int[][][] edges;
    boolean[][] nowrap;
    /** A formula (such as "=SUM(ABOVE)") and its number format, or null; the cell's text is its result. */
    String[][] formula, format;
    /** Each row's height in points and its rule (AUTO ignores the height). */
    float[] rowPt;
    int[] rowRule;
    /** Merged areas: first row, first column, last row, last column. */
    ArrayList<int[]> merges;
    /** The main border colour, as the style or border colour menu last set it. */
    int border = DEFAULT_BORDER;
    /** How many rows at the top are header rows (bold, and repeated on each page). */
    int headerRows;
    /** Same as headerRows > 0. */
    boolean header;
    /** Table width as a share of the writing width (percent), its alignment (0 left, 1 centre, 2 right) and AutoFit. */
    int widthPct = 100, tableAlign, autofit = FIXED;
    /** Cell margins in points: left and right, top and bottom. */
    float padH = 5, padV = 5;
    /** The table style (index into STYLES) and Word's Table Style Options. */
    int style;
    boolean totalRow, firstColumn, lastColumn, bandedRows = true, bandedColumns;

    Table(String[][] text, float[] cols) {
        this((CharSequence[][]) text, cols);
    }

    Table(CharSequence[][] cells, float[] cols) {
        int n = cells.length, w = n == 0 ? 0 : cells[0].length;
        text = new CharSequence[n][];
        for (int i = 0; i < n; i++) text[i] = Arrays.copyOf(cells[i], cells[i].length, CharSequence[].class);
        this.cols = cols.clone();
        fill = new int[n][w];
        align = new int[n][w];
        dir = new int[n][w];
        nowrap = new boolean[n][w];
        formula = new String[n][w];
        format = new String[n][w];
        edges = new int[n][w][4];
        for (int[][] row : edges) for (int[] e : row) Arrays.fill(e, PLAIN_EDGE);
        rowPt = new float[n];
        rowRule = new int[n];
        merges = new ArrayList<>();
    }

    /** For the old form: cells, widths, shading, positions, merges, border colour and a header row. */
    Table(CharSequence[][] cells, float[] cols, int[][] fill, int[][] align, ArrayList<int[]> merges, int border, boolean header) {
        this(cells, cols);
        for (int r = 0; r < fill.length; r++) {
            this.fill[r] = fill[r].clone();
            this.align[r] = align[r].clone();
        }
        for (int[] m : merges) this.merges.add(m.clone());
        this.border = border;
        for (int[][] row : edges) for (int[] e : row) Arrays.fill(e, edge(6, border));
        setHeaderRows(header ? 1 : 0);
    }

    private Table() { }

    /** A deep copy, to change and return. */
    Table copy() {
        Table t = new Table();
        t.text = deep(text);
        t.cols = cols.clone();
        t.fill = deep(fill);
        t.align = deep(align);
        t.dir = deep(dir);
        t.nowrap = deep(nowrap);
        t.formula = deep(formula);
        t.format = deep(format);
        t.edges = deep(edges);
        t.rowPt = rowPt.clone();
        t.rowRule = rowRule.clone();
        t.merges = new ArrayList<>();
        for (int[] m : merges) t.merges.add(m.clone());
        t.border = border;
        t.headerRows = headerRows;
        t.header = header;
        t.widthPct = widthPct;
        t.tableAlign = tableAlign;
        t.autofit = autofit;
        t.padH = padH;
        t.padV = padV;
        t.style = style;
        t.totalRow = totalRow;
        t.firstColumn = firstColumn;
        t.lastColumn = lastColumn;
        t.bandedRows = bandedRows;
        t.bandedColumns = bandedColumns;
        return t;
    }

    /** A deep copy of a nested array of any kind. */
    @SuppressWarnings("unchecked")
    private static <T> T deep(T a) {
        int n = Array.getLength(a);
        Object b = Array.newInstance(a.getClass().getComponentType(), n);
        for (int i = 0; i < n; i++) {
            Object v = Array.get(a, i);
            Array.set(b, i, v != null && v.getClass().isArray() ? deep(v) : v);
        }
        return (T) b;
    }

    /** After an edit: header flag in step, formulas worked out again. */
    Table done() {
        headerRows = Math.max(0, Math.min(headerRows, rows()));
        header = headerRows > 0;
        TableFormula.recalc(this);
        return this;
    }

    int rows() { return text.length; }

    int columns() { return text.length == 0 ? 0 : text[0].length; }

    /** A cell's text without formatting. */
    String at(int r, int c) { return text[r][c] == null ? "" : text[r][c].toString(); }

    /** A cell's text with its formatting (bold, colours, fonts, sizes). */
    CharSequence rich(int r, int c) { return text[r][c] == null ? "" : text[r][c]; }

    /** Every cell's text without formatting. */
    String[][] plain() {
        String[][] out = new String[rows()][columns()];
        for (int r = 0; r < rows(); r++) for (int c = 0; c < columns(); c++) out[r][c] = at(r, c);
        return out;
    }

    /** Whether the style or its options make a cell's text bold: header rows, a total row, first or last column. */
    boolean boldAt(int r, int c) {
        return r < headerRows || totalRow && r == rows() - 1 && rows() > 1
                || firstColumn && c == 0 || lastColumn && c == columns() - 1 && columns() > 1;
    }

    // ---------------------------------------------------------------- merged cells

    /** The area a cell belongs to: itself, or the merged area around it. */
    int[] extent(int r, int c) {
        for (int[] m : merges) if (r >= m[0] && r <= m[2] && c >= m[1] && c <= m[3]) return m.clone();
        return new int[] {r, c, r, c};
    }

    /** Whether a cell is the first (top-left) cell of its area; only those are drawn and saved. */
    boolean anchor(int r, int c) {
        int[] e = extent(r, c);
        return e[0] == r && e[1] == c;
    }

    /** A selection grown until it cuts no merged area in two. */
    int[] whole(int r0, int c0, int r1, int c1) {
        int[] s = {Math.min(r0, r1), Math.min(c0, c1), Math.max(r0, r1), Math.max(c0, c1)};
        boolean grew = true;
        while (grew) {
            grew = false;
            for (int[] m : merges) {
                boolean touches = m[0] <= s[2] && m[2] >= s[0] && m[1] <= s[3] && m[3] >= s[1];
                if (!touches) continue;
                int[] before = s.clone();
                s[0] = Math.min(s[0], m[0]);
                s[1] = Math.min(s[1], m[1]);
                s[2] = Math.max(s[2], m[2]);
                s[3] = Math.max(s[3], m[3]);
                if (!Arrays.equals(before, s)) grew = true;
            }
        }
        return s;
    }

    /** Whether any merged area runs down more than one row inside rows r0 to r1. */
    boolean mergedDown(int r0, int r1) {
        for (int[] m : merges) if (m[0] != m[2] && m[2] >= r0 && m[0] <= r1) return true;
        return false;
    }

    // ---------------------------------------------------------------- simple changes

    Table withText(int r, int c, CharSequence s) {
        Table t = copy();
        t.text[r][c] = RichText.cellText(s);
        // Typing over a formula's result replaces the formula, as in Word.
        if (t.formula[r][c] != null && !t.text[r][c].toString().equals(at(r, c))) t.formula[r][c] = null;
        return t.done();
    }

    Table withColumns(float[] widths) {
        Table t = copy();
        t.cols = widths.clone();
        return t.done();
    }

    Table withHeader(boolean on) { return withHeaderRows(on ? Math.max(1, headerRows) : 0); }

    /** Rows 0 to n - 1 become header rows: bold, and repeated at the top of each page. */
    Table withHeaderRows(int n) {
        Table t = copy();
        t.setHeaderRows(n);
        return t.done();
    }

    private void setHeaderRows(int n) {
        headerRows = Math.max(0, n);
        header = headerRows > 0;
    }

    /** Shades every cell in the area (0 removes the shading). */
    Table withFill(int[] area, int color) {
        Table t = copy();
        for (int r = area[0]; r <= area[2]; r++) for (int c = area[1]; c <= area[3]; c++) t.fill[r][c] = color;
        return t.done();
    }

    /** Puts the text of every cell in the area at one of the nine positions. */
    Table withAlign(int[] area, int position) {
        Table t = copy();
        for (int r = area[0]; r <= area[2]; r++) for (int c = area[1]; c <= area[3]; c++) t.align[r][c] = position;
        return t.done();
    }

    /** Text direction for every cell in the area: horizontal, rotated down (90°) or up (270°). */
    Table withDirection(int[] area, int d) {
        Table t = copy();
        for (int r = area[0]; r <= area[2]; r++) for (int c = area[1]; c <= area[3]; c++) t.dir[r][c] = d;
        return t.done();
    }

    /** Whether text in the area's cells wraps onto more lines. */
    Table withWrap(int[] area, boolean wrap) {
        Table t = copy();
        for (int r = area[0]; r <= area[2]; r++) for (int c = area[1]; c <= area[3]; c++) t.nowrap[r][c] = !wrap;
        return t.done();
    }

    /** Height rule and height in points for rows r0 to r1. */
    Table withRowHeight(int r0, int r1, int rule, float pt) {
        Table t = copy();
        for (int r = r0; r <= r1; r++) {
            t.rowRule[r] = rule;
            t.rowPt[r] = Math.max(0, pt);
        }
        return t.done();
    }

    /** Width (percent of the writing width) and alignment of the whole table. */
    Table withLayout(int pct, int alignment) {
        Table t = copy();
        t.widthPct = Math.max(10, Math.min(100, pct));
        t.tableAlign = Math.max(0, Math.min(2, alignment));
        return t.done();
    }

    Table withMargins(float h, float v) {
        Table t = copy();
        t.padH = Math.max(0, Math.min(36, h));
        t.padV = Math.max(0, Math.min(36, v));
        return t.done();
    }

    Table withAutofit(int mode) {
        Table t = copy();
        t.autofit = mode;
        if (mode == WINDOW) t.widthPct = 100;
        return t.done();
    }

    /** A formula in one cell, with a number format such as "0.00" (null for plain). */
    Table withFormula(int r, int c, String f, String numberFormat) {
        Table t = copy();
        t.formula[r][c] = f;
        t.format[r][c] = numberFormat;
        return t.done();
    }

    /** Equal widths for columns c0 to c1, sharing the width they have together. */
    Table distributeColumns(int c0, int c1) {
        if (c1 <= c0) { c0 = 0; c1 = columns() - 1; }
        Table t = copy();
        float sum = 0;
        for (int c = c0; c <= c1; c++) sum += cols[c];
        for (int c = c0; c <= c1; c++) t.cols[c] = sum / (c1 - c0 + 1);
        return t.done();
    }

    /** Equal heights for rows r0 to r1: each at least as tall as the tallest of them is now. */
    Table distributeRows(int r0, int r1, float[] heightsPt) {
        if (r1 <= r0) { r0 = 0; r1 = rows() - 1; }
        float most = 0;
        for (int r = r0; r <= r1; r++) most = Math.max(most, heightsPt[r]);
        return withRowHeight(r0, r1, AT_LEAST, most);
    }

    /** Changes the text of every cell in the area that is shown (merged areas once). */
    Table withCells(int[] area, Consumer<Editable> change) {
        Table t = copy();
        for (int r = area[0]; r <= area[2]; r++) {
            for (int c = area[1]; c <= area[3]; c++) {
                if (!anchor(r, c)) continue;
                SpannableStringBuilder e = new SpannableStringBuilder(rich(r, c));
                change.accept(e);
                t.text[r][c] = RichText.cellText(e);
            }
        }
        return t.done();
    }

    /** The same table for a view drawn at another scale: font sizes in cells follow. */
    Table scaled(float factor) {
        Table t = copy();
        for (int r = 0; r < rows(); r++) {
            for (int c = 0; c < columns(); c++) {
                if (t.text[r][c] instanceof Spanned) t.text[r][c] = RichText.cellText(RichText.scaledCopy((Spanned) t.text[r][c], factor));
            }
        }
        return t;
    }

    // ---------------------------------------------------------------- styles

    /** A colour style, like Word's table styles: border colour, header row and banded rows. */
    static final class Style {
        final String name;
        final int border, head, band;
        Style(String name, int border, int head, int band) {
            this.name = name;
            this.border = border;
            this.head = head;
            this.band = band;
        }
    }

    static final Style[] STYLES = {
            new Style("Plain", 0xFF1F1F1F, 0, 0),
            new Style("Ochre", 0xFFC08A2E, 0xFFF3D39A, 0xFFFBF0DC),
            new Style("Rust", 0xFFB5573D, 0xFFF1C2B2, 0xFFFBEAE4),
            new Style("Slate", 0xFF4D6573, 0xFFC9D8E0, 0xFFEEF3F6),
            new Style("Green", 0xFF4F8A5B, 0xFFCBE3CF, 0xFFEEF6EF),
            new Style("Violet", 0xFF7A5BA8, 0xFFDCCFEE, 0xFFF4EFFA),
            new Style("Grey", 0xFF6B6B6B, 0xFFD9D9D9, 0xFFF2F2F2)};

    /** Applies a style: shading for header rows, a total row and banded rows or columns, and its border colour. */
    Table withStyle(Style s) {
        Table t = copy();
        t.style = Math.max(0, Arrays.asList(STYLES).indexOf(s));
        if (s.head != 0 && t.headerRows == 0) t.setHeaderRows(1);
        t.paint(s);
        t.recolorEdges(s.border);
        return t.done();
    }

    /** Word's Table Style Options: which parts of the table the style picks out. */
    Table withStyleOptions(boolean headerRow, boolean total, boolean bandRows, boolean first, boolean last, boolean bandCols) {
        Table t = copy();
        t.setHeaderRows(headerRow ? Math.max(1, headerRows) : 0);
        t.totalRow = total;
        t.bandedRows = bandRows;
        t.firstColumn = first;
        t.lastColumn = last;
        t.bandedColumns = bandCols;
        t.paint(STYLES[Math.max(0, Math.min(STYLES.length - 1, style))]);
        return t.done();
    }

    private void paint(Style s) {
        int n = rows(), w = columns();
        for (int r = 0; r < n; r++) {
            for (int c = 0; c < w; c++) {
                int body = r - headerRows;
                boolean band = bandedRows && body >= 0 && body % 2 == 1 || bandedColumns && c % 2 == 1;
                int color = band ? s.band : 0;
                if (r < headerRows || totalRow && r == n - 1 && n > 1) color = s.head;
                fill[r][c] = color;
            }
        }
    }

    private void recolorEdges(int color) {
        border = color;
        for (int[][] row : edges) for (int[] e : row) for (int i = 0; i < 4; i++) if (e[i] != 0) e[i] = edge(weight(e[i]), color);
    }

    /** Every border in the table in a new colour. */
    Table withBorder(int color) {
        Table t = copy();
        t.recolorEdges(color);
        return t.done();
    }

    // ---------------------------------------------------------------- borders

    /** Word's Borders menu: which lines of the selected cells to draw (or remove). */
    static final int ALL = 0, OUTSIDE = 1, INSIDE = 2, NONE = 3, TOP_BORDER = 4, BOTTOM_BORDER = 5, LEFT_BORDER = 6,
            RIGHT_BORDER = 7, INSIDE_H = 8, INSIDE_V = 9;

    /** Sets the chosen lines of the area to a border (weight and colour from edge(), 0 removes them). */
    Table withBorders(int[] area, int which, int value) {
        Table t = copy();
        int[] a = whole(area[0], area[1], area[2], area[3]);
        for (int r = a[0]; r <= a[2]; r++) {
            for (int c = a[1]; c <= a[3]; c++) {
                if (!anchor(r, c)) continue;
                int[] e = extent(r, c);
                boolean top = e[0] == a[0], bottom = e[2] == a[2], left = e[1] == a[1], right = e[3] == a[3];
                for (int side = 0; side < 4; side++) {
                    boolean outer = side == TOP ? top : side == BOTTOM ? bottom : side == LEFT ? left : right;
                    boolean horizontal = side == TOP || side == BOTTOM;
                    boolean on;
                    switch (which) {
                        case ALL: on = true; break;
                        case OUTSIDE: on = outer; break;
                        case INSIDE: on = !outer; break;
                        case NONE: on = true; break;
                        case TOP_BORDER: on = side == TOP && top; break;
                        case BOTTOM_BORDER: on = side == BOTTOM && bottom; break;
                        case LEFT_BORDER: on = side == LEFT && left; break;
                        case RIGHT_BORDER: on = side == RIGHT && right; break;
                        case INSIDE_H: on = horizontal && !outer; break;
                        case INSIDE_V: on = !horizontal && !outer; break;
                        default: on = false;
                    }
                    if (on) t.setSide(e, side, which == NONE ? 0 : value);
                }
            }
        }
        return t.done();
    }

    /** One side of an area, and the same line as seen from the cells across it. */
    private void setSide(int[] e, int side, int value) {
        edges[e[0]][e[1]][side] = value;
        if (side == TOP && e[0] > 0) for (int c = e[1]; c <= e[3]; c++) { int[] o = extent(e[0] - 1, c); edges[o[0]][o[1]][BOTTOM] = value; }
        if (side == BOTTOM && e[2] < rows() - 1) for (int c = e[1]; c <= e[3]; c++) { int[] o = extent(e[2] + 1, c); edges[o[0]][o[1]][TOP] = value; }
        if (side == LEFT && e[1] > 0) for (int r = e[0]; r <= e[2]; r++) { int[] o = extent(r, e[1] - 1); edges[o[0]][o[1]][RIGHT] = value; }
        if (side == RIGHT && e[3] < columns() - 1) for (int r = e[0]; r <= e[2]; r++) { int[] o = extent(r, e[3] + 1); edges[o[0]][o[1]][LEFT] = value; }
    }

    // ---------------------------------------------------------------- merge and split

    /** Joins the area into one cell; the texts are kept, one under another. */
    Table merge(int[] area) {
        int[] a = whole(area[0], area[1], area[2], area[3]);
        if (a[0] == a[2] && a[1] == a[3]) return this;
        Table t = copy();
        SpannableStringBuilder joined = new SpannableStringBuilder();
        for (int r = a[0]; r <= a[2]; r++) {
            for (int c = a[1]; c <= a[3]; c++) {
                if (!anchor(r, c)) continue;
                CharSequence s = rich(r, c);
                if (s.length() > 0) {
                    if (joined.length() > 0) joined.append('\n');
                    joined.append(s);
                }
                t.text[r][c] = "";
                t.formula[r][c] = null;
            }
        }
        t.text[a[0]][a[1]] = RichText.cellText(joined);
        // The merged cell keeps the outside lines of the cells it was made from.
        int[] first = edges[a[0]][a[1]];
        int[] last = edges[extent(a[2], a[3])[0]][extent(a[2], a[3])[1]];
        t.edges[a[0]][a[1]] = new int[] {first[TOP], last[RIGHT], last[BOTTOM], first[LEFT]};
        t.merges.removeIf(m -> m[0] >= a[0] && m[2] <= a[2] && m[1] >= a[1] && m[3] <= a[3]);
        t.merges.add(a);
        return t.done();
    }

    /** Splits every merged area that touches the selection back into single cells. */
    Table split(int[] area) {
        Table t = copy();
        boolean changed = false;
        for (int[] old : merges) {
            boolean touches = old[0] <= area[2] && old[2] >= area[0] && old[1] <= area[3] && old[3] >= area[1];
            if (!touches) continue;
            changed = true;
            t.unmerge(old);
        }
        return changed ? t.done() : this;
    }

    /** Undoes one merged area; each cell takes the area's shading, position and lines. */
    private void unmerge(int[] m) {
        merges.removeIf(x -> Arrays.equals(x, m));
        int[] e = edges[m[0]][m[1]];
        for (int r = m[0]; r <= m[2]; r++) {
            for (int c = m[1]; c <= m[3]; c++) {
                fill[r][c] = fill[m[0]][m[1]];
                align[r][c] = align[m[0]][m[1]];
                dir[r][c] = dir[m[0]][m[1]];
                nowrap[r][c] = nowrap[m[0]][m[1]];
                int inner = e[TOP] != 0 ? e[TOP] : e[LEFT];
                edges[r][c] = new int[] {r == m[0] ? e[TOP] : inner, c == m[3] ? e[RIGHT] : inner, r == m[2] ? e[BOTTOM] : inner, c == m[1] ? e[LEFT] : inner};
            }
        }
    }

    /**
     * Word's Split Cells: the selected cell becomes rows by columns cells of equal size. A merged
     * cell is split along its own lines first; new grid lines are added where needed, and the
     * other cells of the table keep their look by spanning them.
     */
    Table splitCell(int r, int c, int intoCols, int intoRows) {
        int[] e = extent(r, c);
        Table t = this;
        float left = colStart(e[1]), right = colStart(e[3] + 1);
        for (int i = 1; i < intoCols; i++) {
            float x = left + (right - left) * i / intoCols;
            int col = t.columnAt(x);
            t = t.splitColumnAt(e[0], col, x);
        }
        int cl = t.columnAt(left + 0.0001f), cr = t.columnAt(right - 0.0001f);
        if (intoRows > 1) {
            // A cell already several rows tall is first split along its own rows ...
            int have = e[2] - e[0] + 1;
            for (int cc = cl; cc <= cr; cc++) {
                if (!t.anchor(e[0], cc)) continue;
                for (int k = e[0] + 1; k <= e[2]; k++) {
                    int[] area = t.extent(k - 1, cc);
                    if (area[2] >= k) t = t.splitAreaAtRow(area, k);
                }
            }
            // ... then rows are added below it, dividing only its columns.
            for (int k = have; k < intoRows; k++) t = t.splitRowAfter(e[2] + k - have, cl, cr);
        }
        return t.done();
    }

    float colStart(int c) {
        float f = 0;
        for (int i = 0; i < c && i < cols.length; i++) f += cols[i];
        return f;
    }

    /** The grid column at a share x of the table's width. */
    int columnAt(float x) {
        for (int c = 0; c < columns(); c++) if (x < colStart(c + 1) - 0.00001f) return c;
        return columns() - 1;
    }

    /**
     * Draws a line down through the cell at (r, c), at x (a share of the table's width), like
     * Word's Draw Table: the cell becomes two side by side.
     */
    Table splitColumnAt(int r, int c, float x) {
        int[] e = extent(r, c);
        for (int k = e[1] + 1; k <= e[3]; k++) {
            if (Math.abs(colStart(k) - x) < 0.004f) return splitAreaAtColumn(e, k).done();
        }
        int g = columnAt(x);
        float a = colStart(g), b = colStart(g + 1);
        if (x - a < 0.01f || b - x < 0.01f) return this;
        Table t = insertColumnRaw(g + 1);
        t.cols[g] = x - a;
        t.cols[g + 1] = b - x;
        // Cells the new line doesn't cross stay whole by spanning both halves.
        for (int row = 0; row < t.rows(); row++) {
            if (t.covered(row, g + 1)) continue;
            int[] m = t.mergeAt(row, g);
            if (m != null && m[3] == g) m[3] = g + 1;
            else if (m == null) t.merges.add(new int[] {row, g, row, g + 1});
        }
        int[] area = t.extent(e[0], e[1]);
        return t.splitAreaAtColumn(area, g + 1).done();
    }

    /** Draws a line across the cell at (r, c), below row r: the cell becomes two, one above the other. */
    Table splitRowAt(int r, int c) {
        int[] e = extent(r, c);
        if (r < e[2]) return splitAreaAtRow(e, r + 1).done();
        return splitRowAfter(r, e[1], e[3]).done();
    }

    /** Adds a row after row r; only columns c0 to c1 are divided, the rest span both rows. */
    private Table splitRowAfter(int r, int c0, int c1) {
        Table t = insertRowRaw(r + 1);
        for (int c = 0; c < t.columns(); c++) {
            if (t.covered(r + 1, c)) continue;
            int[] m = t.mergeAt(r, c);
            if (m != null && m[2] == r) m[2] = r + 1;
            else if (m == null) t.merges.add(new int[] {r, c, r + 1, c});
        }
        for (int c = c0; c <= c1; c++) {
            int[] area = t.extent(r, c);
            if (area[0] <= r && area[2] >= r + 1 && area[1] >= c0 && area[3] <= c1) t = t.splitAreaAtRow(area, r + 1);
        }
        if (rowRule[r] != AUTO) {
            t.rowPt[r] = rowPt[r] / 2;
            t.rowPt[r + 1] = rowPt[r] / 2;
        }
        return t;
    }

    private Table splitAreaAtColumn(int[] e, int k) {
        Table t = copy();
        t.merges.removeIf(m -> Arrays.equals(m, e));
        int[] a = {e[0], e[1], e[2], k - 1}, b = {e[0], k, e[2], e[3]};
        if (a[0] != a[2] || a[1] != a[3]) t.merges.add(a);
        if (b[0] != b[2] || b[1] != b[3]) t.merges.add(b);
        t.copyLook(e, b[0], b[1]);
        int line = edges[e[0]][e[1]][LEFT] != 0 ? edges[e[0]][e[1]][LEFT] : PLAIN_EDGE;
        t.edges[b[0]][b[1]][LEFT] = line;
        t.edges[b[0]][b[1]][RIGHT] = edges[e[0]][e[1]][RIGHT];
        t.edges[a[0]][a[1]][RIGHT] = line;
        return t;
    }

    private Table splitAreaAtRow(int[] e, int k) {
        Table t = copy();
        t.merges.removeIf(m -> Arrays.equals(m, e));
        int[] a = {e[0], e[1], k - 1, e[3]}, b = {k, e[1], e[2], e[3]};
        if (a[0] != a[2] || a[1] != a[3]) t.merges.add(a);
        if (b[0] != b[2] || b[1] != b[3]) t.merges.add(b);
        t.copyLook(e, b[0], b[1]);
        int line = edges[e[0]][e[1]][TOP] != 0 ? edges[e[0]][e[1]][TOP] : PLAIN_EDGE;
        t.edges[b[0]][b[1]][TOP] = line;
        t.edges[b[0]][b[1]][BOTTOM] = edges[e[0]][e[1]][BOTTOM];
        t.edges[a[0]][a[1]][BOTTOM] = line;
        return t;
    }

    private void copyLook(int[] from, int r, int c) {
        text[r][c] = "";
        formula[r][c] = null;
        fill[r][c] = fill[from[0]][from[1]];
        align[r][c] = align[from[0]][from[1]];
        dir[r][c] = dir[from[0]][from[1]];
        nowrap[r][c] = nowrap[from[0]][from[1]];
        edges[r][c] = edges[from[0]][from[1]].clone();
    }

    private boolean covered(int r, int c) { return mergeAt(r, c) != null; }

    private int[] mergeAt(int r, int c) {
        for (int[] m : merges) if (r >= m[0] && r <= m[2] && c >= m[1] && c <= m[3]) return m;
        return null;
    }

    // ---------------------------------------------------------------- rows and columns

    /** A new array with v put in at position at. */
    private static Object put(Object a, int at, Object v) {
        int n = Array.getLength(a);
        Object b = Array.newInstance(a.getClass().getComponentType(), n + 1);
        for (int i = 0, s = 0; i <= n; i++) Array.set(b, i, i == at ? v : Array.get(a, s++));
        return b;
    }

    /** A new array without positions from to to. */
    private static Object cut(Object a, int from, int to) {
        int n = Array.getLength(a), gone = to - from + 1;
        Object b = Array.newInstance(a.getClass().getComponentType(), n - gone);
        for (int i = 0, d = 0; i < n; i++) if (i < from || i > to) Array.set(b, d++, Array.get(a, i));
        return b;
    }

    /** A copy of a row like row `like`, empty of text and formulas. */
    private Table insertRowRaw(int at) {
        int n = rows(), w = columns();
        int like = n == 0 ? -1 : Math.max(0, Math.min(n - 1, at - 1));
        Table t = copy();
        CharSequence[] row = new CharSequence[w];
        Arrays.fill(row, "");
        t.text = (CharSequence[][]) put(t.text, at, row);
        t.fill = (int[][]) put(t.fill, at, like < 0 ? new int[w] : fill[like].clone());
        t.align = (int[][]) put(t.align, at, like < 0 ? new int[w] : align[like].clone());
        t.dir = (int[][]) put(t.dir, at, like < 0 ? new int[w] : dir[like].clone());
        t.nowrap = (boolean[][]) put(t.nowrap, at, like < 0 ? new boolean[w] : nowrap[like].clone());
        t.formula = (String[][]) put(t.formula, at, new String[w]);
        t.format = (String[][]) put(t.format, at, new String[w]);
        int[][] e = new int[w][];
        for (int c = 0; c < w; c++) {
            e[c] = like < 0 ? new int[] {PLAIN_EDGE, PLAIN_EDGE, PLAIN_EDGE, PLAIN_EDGE} : edges[like][c].clone();
            // A row added below a header row is not part of the header's look.
            if (like >= 0 && like < headerRows && at >= headerRows) e[c][TOP] = e[c][BOTTOM] = edges[like][c][BOTTOM];
        }
        t.edges = (int[][][]) put(t.edges, at, e);
        if (like >= 0 && like < headerRows && at >= headerRows && rows() > headerRows) {
            t.fill[at] = fill[Math.min(n - 1, headerRows)].clone();
        }
        t.rowPt = (float[]) put(t.rowPt, at, like < 0 ? 0f : rowPt[like]);
        t.rowRule = (int[]) put(t.rowRule, at, like < 0 ? AUTO : rowRule[like]);
        for (int[] m : t.merges) {
            boolean inside = m[0] < at && m[2] >= at;
            if (m[0] >= at) m[0]++;
            if (m[2] >= at || inside) m[2]++;
        }
        if (at < headerRows) t.headerRows++;
        t.header = t.headerRows > 0;
        return t;
    }

    private Table insertColumnRaw(int at) {
        int n = rows(), w = columns();
        int like = w == 0 ? -1 : Math.max(0, Math.min(w - 1, at - 1));
        Table t = copy();
        for (int r = 0; r < n; r++) {
            t.text[r] = (CharSequence[]) put(t.text[r], at, "");
            t.fill[r] = (int[]) put(t.fill[r], at, like < 0 ? 0 : fill[r][like]);
            t.align[r] = (int[]) put(t.align[r], at, like < 0 ? 0 : align[r][like]);
            t.dir[r] = (int[]) put(t.dir[r], at, like < 0 ? 0 : dir[r][like]);
            t.nowrap[r] = (boolean[]) put(t.nowrap[r], at, like >= 0 && nowrap[r][like]);
            t.formula[r] = (String[]) put(t.formula[r], at, null);
            t.format[r] = (String[]) put(t.format[r], at, null);
            t.edges[r] = (int[][]) put(t.edges[r], at, like < 0 ? new int[] {PLAIN_EDGE, PLAIN_EDGE, PLAIN_EDGE, PLAIN_EDGE} : edges[r][like].clone());
        }
        t.cols = (float[]) put(t.cols, at, 0f);
        for (int[] m : t.merges) {
            boolean inside = m[1] < at && m[3] >= at;
            if (m[1] >= at) m[1]++;
            if (m[3] >= at || inside) m[3]++;
        }
        return t;
    }

    /** A new empty row before row `at` (rows() adds one at the end); it joins merged areas it falls inside. */
    Table insertRow(int at) {
        return insertRowRaw(at).done();
    }

    /** A new empty column before column `at`; it takes half the width of its neighbour. */
    Table insertColumn(int at) {
        int w = columns();
        int like = Math.max(0, Math.min(w - 1, at == 0 ? 0 : at - 1));
        Table t = insertColumnRaw(at);
        float half = w == 0 ? 1 : cols[like] / 2;
        t.cols[at] = half;
        t.cols[at <= like ? like + 1 : like] = cols[like] - half;
        if (w == 0) t.cols[at] = 1;
        return t.done();
    }

    /** Removes rows r0 to r1. Text in a merged area's first cell moves down to its new first cell. */
    Table deleteRows(int r0, int r1) {
        int n = rows(), gone = r1 - r0 + 1;
        if (gone >= n) return null;
        Table t = copy();
        ArrayList<int[]> m = new ArrayList<>();
        for (int[] old : merges) {
            int top = old[0], bottom = old[2];
            int keepTop = top >= r0 && top <= r1 ? r1 + 1 : top;
            if (keepTop > bottom) continue;
            if (keepTop != top) t.moveCell(top, old[1], keepTop, old[1]);
            int removedInside = Math.max(0, Math.min(bottom, r1) - Math.max(keepTop, r0) + 1);
            int newTop = keepTop > r1 ? keepTop - gone : keepTop;
            int newBottom = newTop + (bottom - keepTop) - removedInside;
            if (newBottom < newTop) continue;
            int[] x = {newTop, old[1], newBottom, old[3]};
            if (x[0] != x[2] || x[1] != x[3]) m.add(x);
        }
        t.text = (CharSequence[][]) cut(t.text, r0, r1);
        t.fill = (int[][]) cut(t.fill, r0, r1);
        t.align = (int[][]) cut(t.align, r0, r1);
        t.dir = (int[][]) cut(t.dir, r0, r1);
        t.nowrap = (boolean[][]) cut(t.nowrap, r0, r1);
        t.formula = (String[][]) cut(t.formula, r0, r1);
        t.format = (String[][]) cut(t.format, r0, r1);
        t.edges = (int[][][]) cut(t.edges, r0, r1);
        t.rowPt = (float[]) cut(t.rowPt, r0, r1);
        t.rowRule = (int[]) cut(t.rowRule, r0, r1);
        t.merges = m;
        int headerGone = Math.max(0, Math.min(r1, headerRows - 1) - r0 + 1);
        t.headerRows = headerRows - headerGone;
        return t.done();
    }

    /** Moves a cell's text and look (used when the first cell of a merged area is removed). */
    private void moveCell(int r, int c, int r2, int c2) {
        text[r2][c2] = text[r][c];
        formula[r2][c2] = formula[r][c];
        format[r2][c2] = format[r][c];
        fill[r2][c2] = fill[r][c];
        align[r2][c2] = align[r][c];
        dir[r2][c2] = dir[r][c];
        nowrap[r2][c2] = nowrap[r][c];
        edges[r2][c2] = edges[r][c].clone();
    }

    /** Removes columns c0 to c1; the others widen to fill the table. */
    Table deleteColumns(int c0, int c1) {
        int n = rows(), w = columns(), gone = c1 - c0 + 1;
        if (gone >= w) return null;
        Table t = copy();
        ArrayList<int[]> m = new ArrayList<>();
        for (int[] old : merges) {
            int left = old[1], right = old[3];
            int keepLeft = left >= c0 && left <= c1 ? c1 + 1 : left;
            if (keepLeft > right) continue;
            if (keepLeft != left) t.moveCell(old[0], left, old[0], keepLeft);
            int removedInside = Math.max(0, Math.min(right, c1) - Math.max(keepLeft, c0) + 1);
            int newLeft = keepLeft > c1 ? keepLeft - gone : keepLeft;
            int newRight = newLeft + (right - keepLeft) - removedInside;
            if (newRight < newLeft) continue;
            int[] x = {old[0], newLeft, old[2], newRight};
            if (x[0] != x[2] || x[1] != x[3]) m.add(x);
        }
        for (int r = 0; r < n; r++) {
            t.text[r] = (CharSequence[]) cut(t.text[r], c0, c1);
            t.fill[r] = (int[]) cut(t.fill[r], c0, c1);
            t.align[r] = (int[]) cut(t.align[r], c0, c1);
            t.dir[r] = (int[]) cut(t.dir[r], c0, c1);
            t.nowrap[r] = (boolean[]) cut(t.nowrap[r], c0, c1);
            t.formula[r] = (String[]) cut(t.formula[r], c0, c1);
            t.format[r] = (String[]) cut(t.format[r], c0, c1);
            t.edges[r] = (int[][]) cut(t.edges[r], c0, c1);
        }
        float kept = 0;
        for (int c = 0; c < w; c++) if (c < c0 || c > c1) kept += cols[c];
        float[] widths = (float[]) cut(cols, c0, c1);
        for (int c = 0; c < widths.length; c++) widths[c] = kept > 0 ? widths[c] / kept : 1f / widths.length;
        t.cols = widths;
        t.merges = m;
        return t.done();
    }

    /**
     * Word's Delete Cells, "shift cells left" or "shift cells up": the selected cells' contents
     * go, and the cells after them in the row (or below them in the column) move in, leaving
     * empty cells at the end. Rows or columns with merged cells are left as they are.
     */
    Table deleteCells(int[] area, boolean shiftLeft) {
        Table t = copy();
        if (shiftLeft) {
            int gone = area[3] - area[1] + 1;
            for (int r = area[0]; r <= area[2]; r++) {
                boolean merged = false;
                for (int[] m : merges) if (r >= m[0] && r <= m[2]) merged = true;
                if (merged) continue;
                for (int c = area[1]; c < columns(); c++) {
                    int from = c + gone;
                    if (from < columns()) t.moveCell(r, from, r, c);
                    else { t.text[r][c] = ""; t.formula[r][c] = null; }
                }
            }
        } else {
            int gone = area[2] - area[0] + 1;
            for (int c = area[1]; c <= area[3]; c++) {
                boolean merged = false;
                for (int[] m : merges) if (c >= m[1] && c <= m[3]) merged = true;
                if (merged) continue;
                for (int r = area[0]; r < rows(); r++) {
                    int from = r + gone;
                    if (from < rows()) t.moveCell(from, c, r, c);
                    else { t.text[r][c] = ""; t.formula[r][c] = null; }
                }
            }
        }
        return t.done();
    }

    // ---------------------------------------------------------------- data

    /**
     * Word's Sort: the rows below the header rows in order of one column's text, A to Z or Z to
     * A; numbers sort by value. Returns null when rows have cells merged downwards, which Word
     * can't sort either.
     */
    Table sort(int column, boolean ascending, boolean skipHeader) {
        int first = skipHeader ? Math.max(1, headerRows) : 0, last = rows() - 1 - (totalRow && rows() > 1 ? 1 : 0);
        if (first >= last) return this;
        if (mergedDown(first, last)) return null;
        Integer[] order = new Integer[last - first + 1];
        for (int i = 0; i < order.length; i++) order[i] = first + i;
        Comparator<Integer> by = (a, b) -> {
            Double x = TableFormula.number(at(a, column)), y = TableFormula.number(at(b, column));
            if (x != null && y != null) return Double.compare(x, y);
            if (x != null) return -1;
            if (y != null) return 1;
            return at(a, column).compareToIgnoreCase(at(b, column));
        };
        Arrays.sort(order, ascending ? by : by.reversed());
        Table t = copy();
        for (int i = 0; i < order.length; i++) {
            int from = order[i], to = first + i;
            t.text[to] = text[from].clone();
            t.fill[to] = fill[from].clone();
            t.align[to] = align[from].clone();
            t.dir[to] = dir[from].clone();
            t.nowrap[to] = nowrap[from].clone();
            t.formula[to] = formula[from].clone();
            t.format[to] = format[from].clone();
            t.edges[to] = deep(edges[from]);
            t.rowPt[to] = rowPt[from];
            t.rowRule[to] = rowRule[from];
        }
        // Banding follows the rows' new places, not the rows themselves.
        if (bandedRows || bandedColumns) {
            for (int i = 0; i < order.length; i++) {
                int from = first + i;
                t.fill[from] = fill[from].clone();
            }
        }
        for (int[] m : t.merges) {
            if (m[0] < first || m[0] > last) continue;
            for (int i = 0; i < order.length; i++) {
                if (order[i] == m[0]) {
                    m[0] = m[2] = first + i;
                    break;
                }
            }
        }
        return t.done();
    }

    /** Text, widths and formatting in a short form, to tell whether anything changed. */
    String key() {
        StringBuilder b = new StringBuilder();
        for (CharSequence[] row : text) {
            for (CharSequence cell : row) {
                String sig = cell instanceof Spanned ? RichText.signature((Spanned) cell) : String.valueOf(cell == null ? "" : cell);
                b.append(sig.hashCode()).append(',');
            }
        }
        b.append(':');
        for (float c : cols) b.append(Math.round(c * 1000)).append(',');
        b.append(':').append(Arrays.deepHashCode(fill)).append(':').append(Arrays.deepHashCode(align)).append(':');
        for (int[] m : merges) b.append(Arrays.toString(m));
        b.append(':').append(border).append(':').append(headerRows).append(':').append(Arrays.deepHashCode(edges))
                .append(':').append(Arrays.deepHashCode(dir)).append(':').append(Arrays.deepHashCode(nowrap))
                .append(':').append(Arrays.deepHashCode(formula)).append(':').append(Arrays.deepHashCode(format))
                .append(':').append(Arrays.toString(rowRule)).append(Arrays.toString(rowPt))
                .append(':').append(widthPct).append(tableAlign).append(autofit).append(':').append(padH).append(',').append(padV)
                .append(':').append(totalRow).append(firstColumn).append(lastColumn).append(bandedRows).append(bandedColumns);
        return b.toString();
    }
}
