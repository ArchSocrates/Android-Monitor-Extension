package app.voyager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads the objects of a PDF so its pages can be copied into a new file unchanged: text stays
 * text and pictures stay as they are. Handles cross-reference tables and streams, object
 * streams and incremental updates, and rebuilds the table by scanning when it is damaged.
 * Password-protected files are refused, since their contents can't be copied as they are.
 */
final class PdfFile {
    // ---------------------------------------------------------------- objects

    /** A name, kept as written (without the slash). */
    static final class Name {
        final String raw;
        Name(String raw) { this.raw = raw; }
        @Override public boolean equals(Object o) { return o instanceof Name && ((Name) o).raw.equals(raw); }
        @Override public int hashCode() { return raw.hashCode(); }
        @Override public String toString() { return "/" + raw; }
    }

    /** A number, kept as written so it is copied exactly. */
    static final class Num {
        final String raw;
        Num(String raw) { this.raw = raw; }
        Num(double v) { this.raw = format(v); }
        double value() {
            try { return Double.parseDouble(raw); } catch (NumberFormatException e) { return 0; }
        }
        int intValue() { return (int) Math.round(value()); }
        @Override public String toString() { return raw; }
    }

    static final class Ref {
        final int num, gen;
        Ref(int num, int gen) { this.num = num; this.gen = gen; }
        @Override public boolean equals(Object o) { return o instanceof Ref && ((Ref) o).num == num; }
        @Override public int hashCode() { return num; }
        @Override public String toString() { return num + " " + gen + " R"; }
    }

    /** A string, kept as its bytes in the file, brackets included. */
    static final class Str {
        final byte[] raw;
        Str(byte[] raw) { this.raw = raw; }
    }

    static final class Dict extends LinkedHashMap<String, Object> {
        Dict() { }
        Dict(Map<String, Object> m) { super(m); }
    }

    static final class Stream {
        final Dict dict;
        final byte[] data;
        Stream(Dict dict, byte[] data) { this.dict = dict; this.data = data; }
    }

    static final Object NULL = new Object() { @Override public String toString() { return "null"; } };

    static String format(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        String s = String.format(java.util.Locale.ROOT, "%.4f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    // ---------------------------------------------------------------- the file

    final byte[] bytes;
    private final HashMap<Integer, long[]> xref = new HashMap<>();   // num → {type, a, b}
    private final HashMap<Integer, Object> cache = new HashMap<>();
    private final HashMap<Integer, Object[]> objectStreams = new HashMap<>();
    Dict trailer;
    /** Page dictionaries' object numbers in page order, and every node of the page tree. */
    final ArrayList<Page> pages = new ArrayList<>();
    final Set<Integer> treeNodes = new HashSet<>();
    int catalogNum = -1;
    /** True when the table was rebuilt by scanning, because the file's own was missing or damaged. */
    boolean repaired;

    /** A page with the values it takes from the page tree above it filled in. */
    static final class Page {
        final int num;
        final Dict dict;
        Object resources, mediaBox, cropBox;
        int rotate;
        Page(int num, Dict dict) { this.num = num; this.dict = dict; }
    }

    static class Protected extends IOException {
        Protected() { super("This PDF is password-protected, so Voyager can't change it"); }
    }

    PdfFile(byte[] bytes) throws IOException {
        this.bytes = bytes;
        if (indexOf("%PDF".getBytes(StandardCharsets.ISO_8859_1), 0, Math.min(bytes.length, 1024)) < 0) throw new IOException("Not a PDF file");
        try {
            readXref();
            loadPages();
        } catch (Protected p) {
            throw p;
        } catch (Exception | StackOverflowError e) {
            Ui.warn("PDF cross-reference damaged; scanning the file instead", e instanceof Exception ? (Exception) e : new IOException(e.toString()));
            xref.clear();
            cache.clear();
            objectStreams.clear();
            pages.clear();
            treeNodes.clear();
            scan();
            repaired = true;
            loadPages();
        }
        if (pages.isEmpty()) throw new IOException("No pages found in this PDF");
    }

    int pageCount() { return pages.size(); }

    // ---------------------------------------------------------------- cross-reference

    private void readXref() throws IOException {
        int tail = Math.max(0, bytes.length - 2048);
        int at = lastIndexOf("startxref".getBytes(StandardCharsets.ISO_8859_1), tail);
        if (at < 0) throw new IOException("no startxref");
        Lexer lx = new Lexer(at + 9);
        long offset = ((Num) lx.object()).intValue();
        HashSet<Long> seen = new HashSet<>();
        while (offset >= 0 && offset < bytes.length && seen.add(offset)) {
            Dict t = section((int) offset);
            if (trailer == null) trailer = t;
            Object stm = t.get("XRefStm");
            if (stm instanceof Num && seen.add((long) ((Num) stm).intValue())) section(((Num) stm).intValue());
            Object prev = t.get("Prev");
            offset = prev instanceof Num ? ((Num) prev).intValue() : -1;
        }
        if (trailer == null || !(trailer.get("Root") instanceof Ref)) throw new IOException("no Root");
        if (trailer.containsKey("Encrypt")) throw new Protected();
    }

    /** Reads one cross-reference section (table or stream); entries already known are newer and kept. */
    private Dict section(int offset) throws IOException {
        Lexer lx = new Lexer(offset);
        lx.skipSpace();
        if (lx.startsWith("xref")) {
            lx.pos += 4;
            while (true) {
                lx.skipSpace();
                if (lx.startsWith("trailer")) {
                    lx.pos += 7;
                    return (Dict) lx.object();
                }
                int start = ((Num) lx.object()).intValue(), count = ((Num) lx.object()).intValue();
                for (int i = 0; i < count; i++) {
                    long off = Long.parseLong(lx.word());
                    int gen = Integer.parseInt(lx.word());
                    String kind = lx.word();
                    if (!xref.containsKey(start + i)) xref.put(start + i, new long[] {kind.equals("n") ? 1 : 0, off, gen});
                }
            }
        }
        // A cross-reference stream.
        Object[] o = objectAt(offset);
        if (!(o[1] instanceof Stream)) throw new IOException("bad xref at " + offset);
        Stream s = (Stream) o[1];
        byte[] data = decode(s);
        List<Object> w = array(s.dict.get("W"));
        int w0 = ((Num) w.get(0)).intValue(), w1 = ((Num) w.get(1)).intValue(), w2 = ((Num) w.get(2)).intValue();
        List<Object> index = s.dict.get("Index") instanceof List ? array(s.dict.get("Index"))
                : java.util.Arrays.asList(new Num("0"), s.dict.get("Size"));
        int p = 0;
        for (int k = 0; k + 1 < index.size(); k += 2) {
            int start = ((Num) index.get(k)).intValue(), count = ((Num) index.get(k + 1)).intValue();
            for (int i = 0; i < count && p + w0 + w1 + w2 <= data.length; i++) {
                long type = w0 == 0 ? 1 : field(data, p, w0);
                long a = field(data, p + w0, w1), b = field(data, p + w0 + w1, w2);
                p += w0 + w1 + w2;
                if (!xref.containsKey(start + i)) xref.put(start + i, new long[] {type, a, b});
            }
        }
        return s.dict;
    }

    private static long field(byte[] d, int at, int width) {
        long v = 0;
        for (int i = 0; i < width; i++) v = (v << 8) | (d[at + i] & 0xFF);
        return v;
    }

    /** Rebuilds the table from every "n g obj" in the file; the last of each number wins. */
    private void scan() throws IOException {
        String s = new String(bytes, StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("(?<![0-9])(\\d{1,7})\\s+(\\d{1,5})\\s+obj\\b").matcher(s);
        while (m.find()) xref.put(Integer.parseInt(m.group(1)), new long[] {1, m.start(), Integer.parseInt(m.group(2))});
        // Objects inside object streams.
        for (Integer num : new ArrayList<>(xref.keySet())) {
            try {
                Object o = get(num);
                if (o instanceof Stream && new Name("ObjStm").equals(((Stream) o).dict.get("Type"))) {
                    Object[] parsed = objectStream(num);
                    int[] nums = (int[]) parsed[0];
                    for (int i = 0; i < nums.length; i++) if (!xref.containsKey(nums[i])) xref.put(nums[i], new long[] {2, num, i});
                }
            } catch (Exception e) {
                // Damaged objects are skipped; pages that need them fail later with a clear message.
            }
        }
        // The newest trailer that names a catalog, or else any catalog object.
        Matcher t = Pattern.compile("trailer").matcher(s);
        while (t.find()) {
            try {
                Lexer lx = new Lexer(t.end());
                Object d = lx.object();
                if (d instanceof Dict && ((Dict) d).get("Root") instanceof Ref) trailer = (Dict) d;
            } catch (Exception ignored) {
                // A damaged trailer: look for the catalog below.
            }
        }
        if (trailer != null && trailer.containsKey("Encrypt")) throw new Protected();
        if (trailer == null || !(trailer.get("Root") instanceof Ref)) {
            for (Integer num : xref.keySet()) {
                try {
                    Object o = get(num);
                    if (o instanceof Dict && new Name("Catalog").equals(((Dict) o).get("Type"))) {
                        trailer = new Dict();
                        trailer.put("Root", new Ref(num, 0));
                        break;
                    }
                } catch (Exception ignored) {
                    // keep looking
                }
            }
        }
        if (trailer == null) throw new IOException("This PDF is damaged and has no page list");
    }

    // ---------------------------------------------------------------- objects by number

    /** The object with this number, or null when there is none. */
    Object get(int num) throws IOException {
        if (cache.containsKey(num)) return cache.get(num);
        long[] e = xref.get(num);
        Object o = null;
        if (e != null && e[0] == 1) {
            Object[] at = objectAt((int) e[1]);
            o = at[1];
        } else if (e != null && e[0] == 2) {
            Object[] parsed = objectStream((int) e[1]);
            int[] nums = (int[]) parsed[0];
            Object[] objects = (Object[]) parsed[1];
            for (int i = 0; i < nums.length; i++) if (nums[i] == num) o = objects[i];
        }
        cache.put(num, o);
        return o;
    }

    /** A value with references followed. */
    Object resolve(Object o) throws IOException {
        int guard = 0;
        while (o instanceof Ref && guard++ < 32) o = get(((Ref) o).num);
        return o;
    }

    Dict dict(Object o) throws IOException {
        o = resolve(o);
        if (o instanceof Stream) return ((Stream) o).dict;
        return o instanceof Dict ? (Dict) o : null;
    }

    @SuppressWarnings("unchecked")
    static List<Object> array(Object o) { return o instanceof List ? (List<Object>) o : new ArrayList<>(); }

    /** {object number, object} for the "n g obj" at an offset. */
    private Object[] objectAt(int offset) throws IOException {
        Lexer lx = new Lexer(offset);
        int num = ((Num) lx.object()).intValue();
        lx.object();
        lx.skipSpace();
        if (!lx.startsWith("obj")) throw new IOException("no object at " + offset);
        lx.pos += 3;
        Object o = lx.object();
        lx.skipSpace();
        if (o instanceof Dict && lx.startsWith("stream")) {
            lx.pos += 6;
            if (lx.pos < bytes.length && bytes[lx.pos] == '\r') lx.pos++;
            if (lx.pos < bytes.length && bytes[lx.pos] == '\n') lx.pos++;
            int start = lx.pos, length = -1;
            Object len = ((Dict) o).get("Length");
            try {
                Object l = len instanceof Ref ? get(((Ref) len).num) : len;
                if (l instanceof Num) length = ((Num) l).intValue();
            } catch (IOException ignored) {
                // Fall back to finding endstream.
            }
            if (length < 0 || start + length > bytes.length || !endsStream(start + length)) {
                int end = indexOf("endstream".getBytes(StandardCharsets.ISO_8859_1), start, bytes.length);
                if (end < 0) throw new IOException("stream without end in object " + num);
                length = end - start;
                if (length > 0 && bytes[start + length - 1] == '\n') length--;
                if (length > 0 && bytes[start + length - 1] == '\r') length--;
            }
            byte[] data = new byte[length];
            System.arraycopy(bytes, start, data, 0, length);
            o = new Stream((Dict) o, data);
        }
        return new Object[] {num, o};
    }

    private boolean endsStream(int at) {
        Lexer lx = new Lexer(at);
        lx.skipSpace();
        return lx.startsWith("endstream");
    }

    private Object[] objectStream(int num) throws IOException {
        Object[] done = objectStreams.get(num);
        if (done != null) return done;
        Object o = get(num);
        if (!(o instanceof Stream)) throw new IOException("object stream " + num + " missing");
        Stream s = (Stream) o;
        byte[] data = decode(s);
        int n = ((Num) resolve(s.dict.get("N"))).intValue(), first = ((Num) resolve(s.dict.get("First"))).intValue();
        PdfFile.Lexer lx = new Lexer(data, 0);
        int[] nums = new int[n], offsets = new int[n];
        for (int i = 0; i < n; i++) {
            nums[i] = ((Num) lx.object()).intValue();
            offsets[i] = ((Num) lx.object()).intValue();
        }
        Object[] objects = new Object[n];
        for (int i = 0; i < n; i++) {
            try {
                objects[i] = new Lexer(data, first + offsets[i]).object();
            } catch (Exception e) {
                objects[i] = null;
            }
        }
        done = new Object[] {nums, objects};
        objectStreams.put(num, done);
        return done;
    }

    // ---------------------------------------------------------------- pages

    private void loadPages() throws IOException {
        Ref root = (Ref) trailer.get("Root");
        catalogNum = root.num;
        Dict catalog = dict(root);
        if (catalog == null) throw new IOException("no catalog");
        Object top = catalog.get("Pages");
        collect(top, new Dict(), new HashSet<>(), 0);
    }

    private void collect(Object node, Dict inherited, Set<Integer> seen, int depth) throws IOException {
        if (depth > 64) return;
        int num = node instanceof Ref ? ((Ref) node).num : -1;
        if (num >= 0 && !seen.add(num)) return;
        Dict d = dict(node);
        if (d == null) return;
        Dict here = new Dict(inherited);
        for (String k : new String[] {"Resources", "MediaBox", "CropBox", "Rotate"}) if (d.containsKey(k)) here.put(k, d.get(k));
        Object kids = resolve(d.get("Kids"));
        boolean isTree = new Name("Pages").equals(d.get("Type")) || (kids instanceof List && !new Name("Page").equals(d.get("Type")));
        if (isTree) {
            if (num >= 0) treeNodes.add(num);
            for (Object kid : array(kids)) collect(kid, here, seen, depth + 1);
            return;
        }
        if (num < 0) return;   // a page must be its own object so it can be referred to
        Page p = new Page(num, d);
        p.resources = here.get("Resources");
        p.mediaBox = here.get("MediaBox");
        p.cropBox = here.get("CropBox");
        Object r = resolve(here.get("Rotate"));
        p.rotate = r instanceof Num ? ((((Num) r).intValue() % 360) + 360) % 360 : 0;
        pages.add(p);
    }

    /** The visible area: the crop box if there is one, else the media box (US Letter if neither). */
    float[] box(Page p) throws IOException {
        Object b = resolve(p.cropBox != null ? p.cropBox : p.mediaBox);
        List<Object> a = array(b);
        if (a.size() < 4) {
            b = resolve(p.mediaBox);
            a = array(b);
        }
        if (a.size() < 4) return new float[] {0, 0, 612, 792};
        float[] r = new float[4];
        for (int i = 0; i < 4; i++) {
            Object v = resolve(a.get(i));
            r[i] = v instanceof Num ? (float) ((Num) v).value() : 0;
        }
        return new float[] {Math.min(r[0], r[2]), Math.min(r[1], r[3]), Math.max(r[0], r[2]), Math.max(r[1], r[3])};
    }

    // ---------------------------------------------------------------- stream data

    /** A stream's data with its filters undone (Flate with PNG and TIFF predictors, ASCII85, hex). */
    byte[] decode(Stream s) throws IOException { return decode(s, false); }

    /** True when the stream's last filter is DCTDecode, so decode(s, true) gives a JPEG file. */
    boolean isJpeg(Stream s) throws IOException {
        Object f = resolve(s.dict.get("Filter"));
        List<Object> filters = f instanceof List ? array(f) : f == null ? new ArrayList<>() : java.util.Collections.singletonList(f);
        if (filters.isEmpty()) return false;
        Object last = resolve(filters.get(filters.size() - 1));
        return last instanceof Name && (((Name) last).raw.equals("DCTDecode") || ((Name) last).raw.equals("DCT"));
    }

    /** Undoes the filters; with keepJpeg, a last DCTDecode is left so the result is the JPEG itself. */
    byte[] decode(Stream s, boolean keepJpeg) throws IOException {
        Object f = resolve(s.dict.get("Filter"));
        List<Object> filters = f instanceof List ? array(f) : f == null ? new ArrayList<>() : java.util.Collections.singletonList(f);
        Object p = resolve(s.dict.get("DecodeParms"));
        List<Object> parms = p instanceof List ? array(p) : java.util.Collections.singletonList(p);
        byte[] data = s.data;
        for (int i = 0; i < filters.size(); i++) {
            Object name = resolve(filters.get(i));
            String n = name instanceof Name ? ((Name) name).raw : "";
            Dict parm = i < parms.size() ? dict(parms.get(i)) : null;
            if (n.equals("FlateDecode") || n.equals("Fl")) data = predict(inflate(data), parm);
            else if (n.equals("ASCII85Decode") || n.equals("A85")) data = ascii85(data);
            else if (n.equals("ASCIIHexDecode") || n.equals("AHx")) data = hex(data);
            else if (keepJpeg && i == filters.size() - 1 && (n.equals("DCTDecode") || n.equals("DCT"))) return data;
            else throw new IOException("Unsupported filter " + n);
        }
        return data;
    }

    static byte[] ascii85(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length * 4 / 5 + 4);
        long tuple = 0;
        int count = 0;
        for (int i = 0; i < in.length; i++) {
            int c = in[i] & 0xFF;
            if (c == '~') break;
            if (space(c)) continue;
            if (c == 'z' && count == 0) {
                out.write(0); out.write(0); out.write(0); out.write(0);
                continue;
            }
            if (c < '!' || c > 'u') continue;
            tuple = tuple * 85 + (c - '!');
            if (++count == 5) {
                for (int k = 3; k >= 0; k--) out.write((int) (tuple >> (8 * k)) & 0xFF);
                tuple = 0;
                count = 0;
            }
        }
        if (count > 1) {
            for (int k = count; k < 5; k++) tuple = tuple * 85 + 84;
            for (int k = 0; k < count - 1; k++) out.write((int) (tuple >> (8 * (3 - k))) & 0xFF);
        }
        return out.toByteArray();
    }

    static byte[] hex(byte[] in) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(in.length / 2 + 1);
        int high = -1;
        for (byte b : in) {
            int c = b & 0xFF;
            if (c == '>') break;
            int v = Character.digit(c, 16);
            if (v < 0) continue;
            if (high < 0) high = v;
            else {
                out.write(high * 16 + v);
                high = -1;
            }
        }
        if (high >= 0) out.write(high * 16);
        return out.toByteArray();
    }

    static byte[] inflate(byte[] data) throws IOException {
        for (boolean raw : new boolean[] {false, true}) {
            Inflater inf = new Inflater(raw);
            inf.setInput(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, data.length * 3));
            byte[] buf = new byte[1 << 15];
            try {
                while (!inf.finished()) {
                    int n = inf.inflate(buf);
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                    out.write(buf, 0, n);
                }
                if (out.size() > 0 || inf.finished()) return out.toByteArray();
            } catch (DataFormatException e) {
                if (raw && out.size() > 0) return out.toByteArray();
            } finally {
                inf.end();
            }
        }
        throw new IOException("Could not decompress a stream");
    }

    private byte[] predict(byte[] data, Dict parm) throws IOException {
        if (parm == null) return data;
        Object pr = resolve(parm.get("Predictor"));
        int predictor = pr instanceof Num ? ((Num) pr).intValue() : 1;
        if (predictor < 2) return data;
        int colors = intOr(parm.get("Colors"), 1), bpc = intOr(parm.get("BitsPerComponent"), 8), columns = intOr(parm.get("Columns"), 1);
        int bpp = Math.max(1, colors * bpc / 8), row = (colors * bpc * columns + 7) / 8;
        if (predictor == 2) {
            if (bpc != 8) return data;
            for (int r = 0; r * row < data.length; r++) {
                for (int i = bpp; i < row && r * row + i < data.length; i++) data[r * row + i] += data[r * row + i - bpp];
            }
            return data;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        byte[] prev = new byte[row], cur = new byte[row];
        int p = 0;
        while (p + 1 + row <= data.length) {
            int type = data[p++] & 0xFF;
            System.arraycopy(data, p, cur, 0, row);
            p += row;
            for (int i = 0; i < row; i++) {
                int a = i >= bpp ? cur[i - bpp] & 0xFF : 0, b = prev[i] & 0xFF, c = i >= bpp ? prev[i - bpp] & 0xFF : 0;
                int x = cur[i] & 0xFF;
                switch (type) {
                    case 1: x += a; break;
                    case 2: x += b; break;
                    case 3: x += (a + b) / 2; break;
                    case 4: {
                        int pa = Math.abs(b - c), pb = Math.abs(a - c), pc = Math.abs(a + b - 2 * c);
                        x += pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
                        break;
                    }
                    default: break;
                }
                cur[i] = (byte) x;
            }
            out.write(cur, 0, row);
            byte[] t = prev;
            prev = cur;
            cur = t;
        }
        return out.toByteArray();
    }

    private int intOr(Object o, int fallback) throws IOException {
        o = resolve(o);
        return o instanceof Num ? ((Num) o).intValue() : fallback;
    }

    // ---------------------------------------------------------------- byte search

    private int indexOf(byte[] what, int from, int to) {
        outer:
        for (int i = Math.max(0, from); i <= to - what.length; i++) {
            for (int j = 0; j < what.length; j++) if (bytes[i + j] != what[j]) continue outer;
            return i;
        }
        return -1;
    }

    private int lastIndexOf(byte[] what, int from) {
        outer:
        for (int i = bytes.length - what.length; i >= from; i--) {
            for (int j = 0; j < what.length; j++) if (bytes[i + j] != what[j]) continue outer;
            return i;
        }
        return -1;
    }

    // ---------------------------------------------------------------- tokens

    /** Reads PDF values from bytes. */
    final class Lexer {
        final byte[] b;
        int pos;
        Lexer(int pos) { this(bytes, pos); }
        Lexer(byte[] b, int pos) {
            this.b = b;
            this.pos = pos;
        }

        boolean startsWith(String s) {
            if (pos + s.length() > b.length) return false;
            for (int i = 0; i < s.length(); i++) if (b[pos + i] != s.charAt(i)) return false;
            return true;
        }

        void skipSpace() {
            while (pos < b.length) {
                int c = b[pos] & 0xFF;
                if (c == '%') {
                    while (pos < b.length && b[pos] != '\n' && b[pos] != '\r') pos++;
                } else if (space(c)) {
                    pos++;
                } else {
                    return;
                }
            }
        }

        String word() {
            skipSpace();
            int start = pos;
            while (pos < b.length && !space(b[pos] & 0xFF) && !delimiter(b[pos] & 0xFF)) pos++;
            return new String(b, start, pos - start, StandardCharsets.ISO_8859_1);
        }

        Object object() throws IOException {
            skipSpace();
            if (pos >= b.length) throw new IOException("unexpected end");
            int c = b[pos] & 0xFF;
            switch (c) {
                case '/': {
                    pos++;
                    int start = pos;
                    while (pos < b.length && !space(b[pos] & 0xFF) && !delimiter(b[pos] & 0xFF)) pos++;
                    return new Name(new String(b, start, pos - start, StandardCharsets.ISO_8859_1));
                }
                case '(': {
                    int start = pos, depth = 0;
                    while (pos < b.length) {
                        int x = b[pos++] & 0xFF;
                        if (x == '\\') pos++;
                        else if (x == '(') depth++;
                        else if (x == ')' && --depth == 0) break;
                    }
                    return new Str(java.util.Arrays.copyOfRange(b, start, Math.min(pos, b.length)));
                }
                case '<': {
                    if (pos + 1 < b.length && b[pos + 1] == '<') {
                        pos += 2;
                        Dict d = new Dict();
                        while (true) {
                            skipSpace();
                            if (pos >= b.length) throw new IOException("unterminated dictionary");
                            if (b[pos] == '>' && pos + 1 < b.length && b[pos + 1] == '>') {
                                pos += 2;
                                return d;
                            }
                            Object k = object();
                            if (!(k instanceof Name)) continue;   // tolerate junk
                            skipSpace();
                            if (pos < b.length && b[pos] == '>' && pos + 1 < b.length && b[pos + 1] == '>') {
                                d.put(((Name) k).raw, NULL);
                                continue;
                            }
                            d.put(((Name) k).raw, object());
                        }
                    }
                    int start = pos;
                    while (pos < b.length && b[pos] != '>') pos++;
                    pos++;
                    return new Str(java.util.Arrays.copyOfRange(b, start, Math.min(pos, b.length)));
                }
                case '[': {
                    pos++;
                    ArrayList<Object> a = new ArrayList<>();
                    while (true) {
                        skipSpace();
                        if (pos >= b.length) throw new IOException("unterminated array");
                        if (b[pos] == ']') {
                            pos++;
                            return a;
                        }
                        a.add(object());
                    }
                }
                default: break;
            }
            if (c == '+' || c == '-' || c == '.' || (c >= '0' && c <= '9')) {
                String n = word();
                // "n g R" is a reference.
                if (n.matches("\\d+")) {
                    int save = pos;
                    String g = word();
                    if (g.matches("\\d+")) {
                        skipSpace();
                        if (pos < b.length && b[pos] == 'R' && (pos + 1 >= b.length || space(b[pos + 1] & 0xFF) || delimiter(b[pos + 1] & 0xFF))) {
                            pos++;
                            return new Ref(Integer.parseInt(n), Integer.parseInt(g));
                        }
                    }
                    pos = save;
                }
                return new Num(n);
            }
            String w = word();
            if (w.isEmpty()) {
                pos++;   // a stray delimiter
                return NULL;
            }
            if (w.equals("true")) return Boolean.TRUE;
            if (w.equals("false")) return Boolean.FALSE;
            if (w.equals("null")) return NULL;
            throw new IOException("unexpected " + w);
        }
    }

    static boolean space(int c) { return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32; }

    static boolean delimiter(int c) {
        return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}' || c == '/' || c == '%';
    }
}
