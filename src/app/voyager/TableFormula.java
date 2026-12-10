package app.voyager;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Word's table formulas: =SUM(ABOVE), =AVERAGE(LEFT), =MAX(B2:B9), =A2*B2 and so on. A formula
 * reads numbers from other cells (text that isn't a number is skipped), and its result is shown
 * as the cell's text in a number format such as "#,##0.00". Results are worked out again after
 * every change to the table.
 */
final class TableFormula {
    private TableFormula() { }

    /** Word's Number format list in the Formula dialog. */
    static final String[] FORMATS = {"", "#,##0", "#,##0.00", "$#,##0.00;($#,##0.00)", "0", "0%", "0.00", "0.00%"};

    /** The number in a cell's text, or null: "1,250", "$3.50", "(4)", "12%" all count. */
    static Double number(String s) {
        if (s == null) return null;
        String t = s.trim().replace(",", "").replace("$", "").replace("€", "").replace("£", "").replace(" ", "");
        if (t.isEmpty()) return null;
        boolean negative = t.startsWith("(") && t.endsWith(")");
        if (negative) t = t.substring(1, t.length() - 1);
        boolean percent = t.endsWith("%");
        if (percent) t = t.substring(0, t.length() - 1);
        try {
            double v = Double.parseDouble(t);
            if (percent) v /= 100;
            return negative ? -v : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Works out every formula in the table, top to bottom, left to right. */
    static void recalc(Table t) {
        for (int r = 0; r < t.rows(); r++) {
            for (int c = 0; c < t.columns(); c++) {
                String f = t.formula[r][c];
                if (f == null) continue;
                String result;
                try {
                    double v = new TableFormula.Parser(t, r, c, f).run();
                    result = format(v, t.format[r][c]);
                } catch (RuntimeException e) {
                    result = "!Syntax Error";
                }
                t.text[r][c] = result;
            }
        }
    }

    static String format(double v, String pattern) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "!Zero Divide";
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.US);
        if (pattern == null || pattern.isEmpty()) {
            // Word's general format: whole numbers as they are, others with up to 2 decimals.
            return new DecimalFormat("0.##", symbols).format(v);
        }
        return new DecimalFormat(pattern, symbols).format(v);
    }

    /** A column letter and row number for a cell, like Word and Excel: A1 is the top-left cell. */
    static String name(int r, int c) {
        StringBuilder b = new StringBuilder();
        for (int n = c + 1; n > 0; n = (n - 1) / 26) b.insert(0, (char) ('A' + (n - 1) % 26));
        return b.append(r + 1).toString();
    }

    /** The formula Word would suggest for a cell: a sum of the numbers above it, or to its left. */
    static String suggest(Table t, int r, int c) {
        for (int i = r - 1; i >= 0; i--) if (number(t.at(i, c)) != null) return "=SUM(ABOVE)";
        for (int i = c - 1; i >= 0; i--) if (number(t.at(r, i)) != null) return "=SUM(LEFT)";
        return "=SUM(ABOVE)";
    }

    /** Reads a formula: + - * / ^, parentheses, numbers, cell names, ranges and functions. */
    private static final class Parser {
        final Table t;
        final int row, col;
        final String s;
        int i;

        Parser(Table t, int row, int col, String formula) {
            this.t = t;
            this.row = row;
            this.col = col;
            String f = formula.trim();
            if (f.startsWith("=")) f = f.substring(1);
            this.s = f.toUpperCase(Locale.ROOT).replace(" ", "");
        }

        double run() {
            double v = sum();
            if (i != s.length()) throw new IllegalArgumentException();
            return v;
        }

        private double sum() {
            double v = product();
            while (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
                char op = s.charAt(i++);
                double w = product();
                v = op == '+' ? v + w : v - w;
            }
            return v;
        }

        private double product() {
            double v = power();
            while (i < s.length() && (s.charAt(i) == '*' || s.charAt(i) == '/')) {
                char op = s.charAt(i++);
                double w = power();
                v = op == '*' ? v * w : v / w;
            }
            return v;
        }

        private double power() {
            double v = unary();
            if (i < s.length() && s.charAt(i) == '^') {
                i++;
                v = Math.pow(v, power());
            }
            return v;
        }

        private double unary() {
            if (i < s.length() && s.charAt(i) == '-') {
                i++;
                return -unary();
            }
            if (i < s.length() && s.charAt(i) == '+') i++;
            return atom();
        }

        private double atom() {
            if (i >= s.length()) throw new IllegalArgumentException();
            char ch = s.charAt(i);
            if (ch == '(') {
                i++;
                double v = sum();
                expect(')');
                return v;
            }
            if (Character.isDigit(ch) || ch == '.') {
                int a = i;
                while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                double v = Double.parseDouble(s.substring(a, i));
                if (i < s.length() && s.charAt(i) == '%') {
                    i++;
                    v /= 100;
                }
                return v;
            }
            if (Character.isLetter(ch)) {
                int a = i;
                while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
                String word = s.substring(a, i);
                if (i < s.length() && s.charAt(i) == '(') {
                    i++;
                    ArrayList<Double> values = new ArrayList<>();
                    if (i < s.length() && s.charAt(i) != ')') {
                        do {
                            args(values);
                        } while (i < s.length() && s.charAt(i) == ',' && ++i > 0);
                    }
                    expect(')');
                    return apply(word, values);
                }
                // A cell name such as B3.
                int d = i;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
                if (d == i) throw new IllegalArgumentException();
                Double v = cell(word, Integer.parseInt(s.substring(d, i)));
                return v == null ? 0 : v;
            }
            throw new IllegalArgumentException();
        }

        private void expect(char ch) {
            if (i >= s.length() || s.charAt(i) != ch) throw new IllegalArgumentException();
            i++;
        }

        /** One argument of a function: ABOVE, BELOW, LEFT, RIGHT, a range like A1:B3, or a value. */
        private void args(ArrayList<Double> out) {
            for (String dir : new String[] {"ABOVE", "BELOW", "LEFT", "RIGHT"}) {
                if (s.startsWith(dir, i) && (i + dir.length() == s.length() || ",)".indexOf(s.charAt(i + dir.length())) >= 0)) {
                    i += dir.length();
                    direction(dir, out);
                    return;
                }
            }
            int save = i;
            int a = i;
            while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
            int d = i;
            while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            if (a < d && d < i && i < s.length() && s.charAt(i) == ':') {
                int r1 = Integer.parseInt(s.substring(d, i)) - 1, c1 = column(s.substring(a, d));
                i++;
                int b = i;
                while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
                int e = i;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
                if (b == e || e == i) throw new IllegalArgumentException();
                int r2 = Integer.parseInt(s.substring(e, i)) - 1, c2 = column(s.substring(b, e));
                for (int r = Math.min(r1, r2); r <= Math.max(r1, r2); r++) {
                    for (int c = Math.min(c1, c2); c <= Math.max(c1, c2); c++) add(r, c, out);
                }
                return;
            }
            i = save;
            out.add(sum());
        }

        private void direction(String dir, ArrayList<Double> out) {
            switch (dir) {
                case "ABOVE": for (int r = 0; r < row; r++) add(r, col, out); break;
                case "BELOW": for (int r = row + 1; r < t.rows(); r++) add(r, col, out); break;
                case "LEFT": for (int c = 0; c < col; c++) add(row, c, out); break;
                default: for (int c = col + 1; c < t.columns(); c++) add(row, c, out); break;
            }
        }

        private void add(int r, int c, ArrayList<Double> out) {
            if (r < 0 || c < 0 || r >= t.rows() || c >= t.columns() || !t.anchor(r, c) || r == row && c == col) return;
            Double v = number(t.at(r, c));
            if (v != null) out.add(v);
        }

        private Double cell(String letters, int number) {
            int r = number - 1, c = column(letters);
            if (r < 0 || c < 0 || r >= t.rows() || c >= t.columns()) return null;
            return number(t.at(r, c));
        }

        private static int column(String letters) {
            int c = 0;
            for (int k = 0; k < letters.length(); k++) c = c * 26 + (letters.charAt(k) - 'A' + 1);
            return c - 1;
        }

        private static double apply(String f, ArrayList<Double> v) {
            switch (f) {
                case "SUM": { double x = 0; for (double d : v) x += d; return x; }
                case "AVERAGE": { double x = 0; for (double d : v) x += d; return v.isEmpty() ? 0 : x / v.size(); }
                case "COUNT": return v.size();
                case "MAX": { double x = v.isEmpty() ? 0 : -Double.MAX_VALUE; for (double d : v) x = Math.max(x, d); return x; }
                case "MIN": { double x = v.isEmpty() ? 0 : Double.MAX_VALUE; for (double d : v) x = Math.min(x, d); return x; }
                case "PRODUCT": { double x = v.isEmpty() ? 0 : 1; for (double d : v) x *= d; return x; }
                case "ABS": return Math.abs(first(v));
                case "INT": return Math.floor(first(v));
                case "ROUND": return v.size() < 2 ? Math.round(first(v)) : Math.round(v.get(0) * Math.pow(10, v.get(1))) / Math.pow(10, v.get(1));
                case "MOD": return v.size() < 2 ? 0 : v.get(0) % v.get(1);
                case "SIGN": return Math.signum(first(v));
                default: throw new IllegalArgumentException();
            }
        }

        private static double first(ArrayList<Double> v) { return v.isEmpty() ? 0 : v.get(0); }
    }
}
