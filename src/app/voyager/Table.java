package app.voyager;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * A table's contents and formatting, as Word keeps them: a grid of cells with text, column
 * widths (shares of the table's width), merged areas, each cell's shading and where its text
 * sits (nine positions, top-left to bottom-right), the border colour, and whether the first
 * row is a bold header row. Never changed in place: every edit returns a new table, so undo
 * can keep the old one.
 */
final class Table {
    /** Where text sits in a cell: row of the position grid (top, middle, bottom) times 3 plus column (left, centre, right). */
    static final int TOP_LEFT = 0, MIDDLE_CENTER = 4, BOTTOM_RIGHT = 8;

    final CharSequence[][] text;
    final float[] cols;
    final int[][] fill, align;
    /** Merged areas: first row, first column, last row, last column. */
    final ArrayList<int[]> merges;
    final int border;
    final boolean header;

    Table(CharSequence[][] text, float[] cols) {
        this(text, cols, new int[text.length][text.length == 0 ? 0 : text[0].length],
                new int[text.length][text.length == 0 ? 0 : text[0].length], new ArrayList<>(), 0xFF1F1F1F, false);
    }

    Table(CharSequence[][] text, float[] cols, int[][] fill, int[][] align, ArrayList<int[]> merges, int border, boolean header) {
        // Always an array that can hold formatted text (a String[][] passed in could not).
        CharSequence[][] t = new CharSequence[text.length][];
        for (int i = 0; i < text.length; i++) t[i] = Arrays.copyOf(text[i], text[i].length, CharSequence[].class);
        this.text = t;
        this.cols = cols;
        this.fill = fill;
        this.align = align;
        this.merges = merges;
        this.border = border;
        this.header = header;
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

    // ---------------------------------------------------------------- copies

    private static CharSequence[][] copy(CharSequence[][] a) {
        CharSequence[][] b = new CharSequence[a.length][];
        for (int i = 0; i < a.length; i++) b[i] = Arrays.copyOf(a[i], a[i].length, CharSequence[].class);
        return b;
    }

    /** Changes the text of every cell in the area that is shown (merged areas once). */
    Table withCells(int[] area, java.util.function.Consumer<android.text.Editable> change) {
        CharSequence[][] t = copy(text);
        for (int r = area[0]; r <= area[2]; r++) {
            for (int c = area[1]; c <= area[3]; c++) {
                if (!anchor(r, c)) continue;
                android.text.SpannableStringBuilder e = new android.text.SpannableStringBuilder(rich(r, c));
                change.accept(e);
                t[r][c] = RichText.cellText(e);
            }
        }
        return new Table(t, cols, fill, align, merges, border, header);
    }

    /** The same table for a view drawn at another scale: font sizes in cells follow. */
    Table scaled(float factor) {
        CharSequence[][] t = copy(text);
        for (int r = 0; r < rows(); r++) {
            for (int c = 0; c < columns(); c++) {
                if (t[r][c] instanceof android.text.Spanned) t[r][c] = RichText.cellText(RichText.scaledCopy((android.text.Spanned) t[r][c], factor));
            }
        }
        return new Table(t, cols, fill, align, merges, border, header);
    }

    private static int[][] copy(int[][] a) {
        int[][] b = new int[a.length][];
        for (int i = 0; i < a.length; i++) b[i] = a[i].clone();
        return b;
    }

    private ArrayList<int[]> copyMerges() {
        ArrayList<int[]> out = new ArrayList<>();
        for (int[] m : merges) out.add(m.clone());
        return out;
    }

    Table withText(int r, int c, CharSequence s) {
        CharSequence[][] t = copy(text);
        t[r][c] = RichText.cellText(s);
        return new Table(t, cols, fill, align, merges, border, header);
    }

    Table withColumns(float[] widths) {
        return new Table(text, widths.clone(), fill, align, merges, border, header);
    }

    Table withHeader(boolean on) {
        return new Table(text, cols, fill, align, merges, border, on);
    }

    /** Shades every cell in the area (0 removes the shading). */
    Table withFill(int[] area, int color) {
        int[][] f = copy(fill);
        for (int r = area[0]; r <= area[2]; r++) for (int c = area[1]; c <= area[3]; c++) f[r][c] = color;
        return new Table(text, cols, f, align, merges, border, header);
    }

    /** Puts the text of every cell in the area at one of the nine positions. */
    Table withAlign(int[] area, int position) {
        int[][] a = copy(align);
        for (int r = area[0]; r <= area[2]; r++) for (int c = area[1]; c <= area[3]; c++) a[r][c] = position;
        return new Table(text, cols, fill, a, merges, border, header);
    }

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

    Table withStyle(Style s) {
        int[][] f = new int[rows()][columns()];
        for (int r = 0; r < rows(); r++) {
            int color = r == 0 ? s.head : r % 2 == 0 ? s.band : 0;
            Arrays.fill(f[r], color);
        }
        return new Table(text, cols, f, align, merges, s.border, s.head != 0 || header);
    }

    Table withBorder(int color) {
        return new Table(text, cols, fill, align, merges, color, header);
    }

    // ---------------------------------------------------------------- merge and split

    /** Joins the area into one cell; the texts are kept, one under another. */
    Table merge(int[] area) {
        int[] a = whole(area[0], area[1], area[2], area[3]);
        if (a[0] == a[2] && a[1] == a[3]) return this;
        CharSequence[][] t = copy(text);
        android.text.SpannableStringBuilder joined = new android.text.SpannableStringBuilder();
        for (int r = a[0]; r <= a[2]; r++) {
            for (int c = a[1]; c <= a[3]; c++) {
                if (!anchor(r, c)) continue;
                CharSequence s = rich(r, c);
                if (s.length() == 0) continue;
                if (joined.length() > 0) joined.append('\n');
                joined.append(s);
                t[r][c] = "";
            }
        }
        t[a[0]][a[1]] = RichText.cellText(joined);
        ArrayList<int[]> m = new ArrayList<>();
        for (int[] old : merges) {
            boolean inside = old[0] >= a[0] && old[2] <= a[2] && old[1] >= a[1] && old[3] <= a[3];
            if (!inside) m.add(old.clone());
        }
        m.add(a);
        return new Table(t, cols, fill, align, m, border, header);
    }

    /** Splits every merged area that touches the selection back into single cells. */
    Table split(int[] area) {
        ArrayList<int[]> m = new ArrayList<>();
        boolean changed = false;
        for (int[] old : merges) {
            boolean touches = old[0] <= area[2] && old[2] >= area[0] && old[1] <= area[3] && old[3] >= area[1];
            if (touches) changed = true;
            else m.add(old.clone());
        }
        if (!changed) return this;
        // The merged area's shading and position carry over to every cell it splits into.
        int[][] f = copy(fill), al = copy(align);
        for (int[] old : merges) {
            boolean touches = old[0] <= area[2] && old[2] >= area[0] && old[1] <= area[3] && old[3] >= area[1];
            if (!touches) continue;
            for (int r = old[0]; r <= old[2]; r++) {
                for (int c = old[1]; c <= old[3]; c++) {
                    f[r][c] = fill[old[0]][old[1]];
                    al[r][c] = align[old[0]][old[1]];
                }
            }
        }
        return new Table(text, cols, f, al, m, border, header);
    }

    // ---------------------------------------------------------------- rows and columns

    /** A new empty row before row `at` (rows() adds one at the end); it joins merged areas it falls inside. */
    Table insertRow(int at) {
        int n = rows(), w = columns();
        CharSequence[][] t = new CharSequence[n + 1][];
        int[][] f = new int[n + 1][], a = new int[n + 1][];
        for (int r = 0, s = 0; r <= n; r++) {
            if (r == at) {
                t[r] = new CharSequence[w];
                Arrays.fill(t[r], "");
                // Shading and position follow the row it was added next to.
                int like = Math.max(0, Math.min(n - 1, at - 1 < 0 ? 0 : at - 1));
                f[r] = n == 0 ? new int[w] : fill[like].clone();
                a[r] = n == 0 ? new int[w] : align[like].clone();
                if (header && at == 0 && n > 0) f[r] = fill[0].clone();
            } else {
                t[r] = text[s].clone();
                f[r] = fill[s].clone();
                a[r] = align[s].clone();
                s++;
            }
        }
        ArrayList<int[]> m = new ArrayList<>();
        for (int[] old : merges) {
            int[] x = old.clone();
            if (x[0] >= at) x[0]++;
            if (x[2] >= at) x[2]++;
            // A row added inside a merged area (not above its first row) widens it.
            if (old[0] < at && old[2] >= at) x[2] = old[2] + 1;
            m.add(x);
        }
        return new Table(t, cols, f, a, m, border, header);
    }

    /** A new empty column before column `at`; it takes half the width of its neighbour. */
    Table insertColumn(int at) {
        int n = rows(), w = columns();
        CharSequence[][] t = new CharSequence[n][w + 1];
        int[][] f = new int[n][w + 1], a = new int[n][w + 1];
        int like = Math.max(0, Math.min(w - 1, at == 0 ? 0 : at - 1));
        for (int r = 0; r < n; r++) {
            for (int c = 0, s = 0; c <= w; c++) {
                if (c == at) {
                    t[r][c] = "";
                    f[r][c] = w == 0 ? 0 : fill[r][like];
                    a[r][c] = w == 0 ? 0 : align[r][like];
                } else {
                    t[r][c] = text[r][s];
                    f[r][c] = fill[r][s];
                    a[r][c] = align[r][s];
                    s++;
                }
            }
        }
        float[] widths = new float[w + 1];
        float half = w == 0 ? 1 : cols[like] / 2;
        for (int c = 0, s = 0; c <= w; c++) {
            if (c == at) widths[c] = half;
            else {
                widths[c] = s == like ? cols[s] - half : cols[s];
                s++;
            }
        }
        ArrayList<int[]> m = new ArrayList<>();
        for (int[] old : merges) {
            int[] x = old.clone();
            if (x[1] >= at) x[1]++;
            if (x[3] >= at) x[3]++;
            if (old[1] < at && old[3] >= at) x[3] = old[3] + 1;
            m.add(x);
        }
        return new Table(t, widths, f, a, m, border, header);
    }

    /** Removes rows r0 to r1. Text in a merged area's first cell moves down to its new first cell. */
    Table deleteRows(int r0, int r1) {
        int n = rows(), gone = r1 - r0 + 1;
        if (gone >= n) return null;
        CharSequence[][] t0 = copy(text);
        int[][] f0 = copy(fill), a0 = copy(align);
        ArrayList<int[]> m = new ArrayList<>();
        for (int[] old : merges) {
            int top = old[0], bottom = old[2];
            int keepTop = top >= r0 && top <= r1 ? r1 + 1 : top;
            if (keepTop > bottom) continue;
            if (keepTop != top) {
                t0[keepTop][old[1]] = text[top][old[1]];
                f0[keepTop][old[1]] = fill[top][old[1]];
                a0[keepTop][old[1]] = align[top][old[1]];
            }
            int removedInside = Math.max(0, Math.min(bottom, r1) - Math.max(keepTop, r0) + 1);
            int newTop = keepTop > r1 ? keepTop - gone : keepTop;
            int newBottom = newTop + (bottom - keepTop) - removedInside;
            if (newBottom < newTop) continue;
            int[] x = {newTop, old[1], newBottom, old[3]};
            if (x[0] != x[2] || x[1] != x[3]) m.add(x);
        }
        CharSequence[][] t = new CharSequence[n - gone][];
        int[][] f = new int[n - gone][], a = new int[n - gone][];
        for (int r = 0, d = 0; r < n; r++) {
            if (r >= r0 && r <= r1) continue;
            t[d] = t0[r];
            f[d] = f0[r];
            a[d] = a0[r];
            d++;
        }
        return new Table(t, cols, f, a, m, border, header && r0 > 0);
    }

    /** Removes columns c0 to c1; the others widen to fill the table. */
    Table deleteColumns(int c0, int c1) {
        int n = rows(), w = columns(), gone = c1 - c0 + 1;
        if (gone >= w) return null;
        CharSequence[][] t0 = copy(text);
        int[][] f0 = copy(fill), a0 = copy(align);
        ArrayList<int[]> m = new ArrayList<>();
        for (int[] old : merges) {
            int left = old[1], right = old[3];
            int keepLeft = left >= c0 && left <= c1 ? c1 + 1 : left;
            if (keepLeft > right) continue;
            if (keepLeft != left) {
                t0[old[0]][keepLeft] = text[old[0]][left];
                f0[old[0]][keepLeft] = fill[old[0]][left];
                a0[old[0]][keepLeft] = align[old[0]][left];
            }
            int removedInside = Math.max(0, Math.min(right, c1) - Math.max(keepLeft, c0) + 1);
            int newLeft = keepLeft > c1 ? keepLeft - gone : keepLeft;
            int newRight = newLeft + (right - keepLeft) - removedInside;
            if (newRight < newLeft) continue;
            int[] x = {old[0], newLeft, old[2], newRight};
            if (x[0] != x[2] || x[1] != x[3]) m.add(x);
        }
        CharSequence[][] t = new CharSequence[n][w - gone];
        int[][] f = new int[n][w - gone], a = new int[n][w - gone];
        float[] widths = new float[w - gone];
        float kept = 0;
        for (int c = 0; c < w; c++) if (c < c0 || c > c1) kept += cols[c];
        for (int c = 0, d = 0; c < w; c++) {
            if (c >= c0 && c <= c1) continue;
            for (int r = 0; r < n; r++) {
                t[r][d] = t0[r][c];
                f[r][d] = f0[r][c];
                a[r][d] = a0[r][c];
            }
            widths[d] = kept > 0 ? cols[c] / kept : 1f / (w - gone);
            d++;
        }
        return new Table(t, widths, f, a, m, border, header);
    }

    /** Text, widths and formatting in a short form, to tell whether anything changed. */
    String key() {
        StringBuilder b = new StringBuilder();
        for (CharSequence[] row : text) {
            for (CharSequence cell : row) {
                String sig = cell instanceof android.text.Spanned ? RichText.signature((android.text.Spanned) cell) : String.valueOf(cell == null ? "" : cell);
                b.append(sig.hashCode()).append(',');
            }
        }
        b.append(':');
        for (float c : cols) b.append(Math.round(c * 1000)).append(',');
        b.append(':').append(Arrays.deepHashCode(fill)).append(':').append(Arrays.deepHashCode(align)).append(':');
        for (int[] m : merges) b.append(Arrays.toString(m));
        b.append(':').append(border).append(header ? "H" : "");
        return b.toString();
    }
}
