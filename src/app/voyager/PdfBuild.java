package app.voyager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.Deflater;

/**
 * Writes a new PDF from pages of one or more PDFs: merge, split, reorder, turn and delete are
 * all "these pages, in this order, turned so". Pages are copied object by object, so text stays
 * selectable and nothing is redrawn. Ink can be added on top of a page as vector lines, and
 * pictures can be made smaller (Compress). Bookmarks and form fields are not carried over.
 */
final class PdfBuild {
    /** One page of the new file. */
    static final class Part {
        final PdfFile src;
        final int page;
        /** Extra quarter turns clockwise, in degrees (0, 90, 180, 270). */
        int turn;
        /** Pen and highlighter lines in fractions of the page as shown, or null. */
        List<Stroke> ink;
        Part(PdfFile src, int page) {
            this.src = src;
            this.page = page;
        }
        Part(PdfFile src, int page, int turn) {
            this(src, page);
            this.turn = turn;
        }
    }

    /** How hard Compress works on pictures: the longest side kept and the JPEG quality. */
    static final class Squeeze {
        final int longest, quality;
        Squeeze(int longest, int quality) {
            this.longest = longest;
            this.quality = quality;
        }
    }

    static final String[] SQUEEZE_NAMES = {"Light (best quality)", "Recommended", "Strong (smallest file)"};
    static final Squeeze[] SQUEEZES = {new Squeeze(2400, 85), new Squeeze(1600, 72), new Squeeze(1000, 55)};

    interface Progress { void page(int done, int total); }

    // ---------------------------------------------------------------- writing

    private final OutputStream out;
    private long written;
    private final ArrayList<Long> offsets = new ArrayList<>();
    private final IdentityHashMap<PdfFile, HashMap<Integer, Integer>> numbers = new IdentityHashMap<>();
    /** Each source's page numbers, mapped to the new page objects that show them (the first, if shown twice). */
    private final IdentityHashMap<PdfFile, HashMap<Integer, Integer>> pageNumbers = new IdentityHashMap<>();
    private final ArrayDeque<Object[]> queue = new ArrayDeque<>();
    private final Squeeze squeeze;

    private PdfBuild(OutputStream out, Squeeze squeeze) {
        this.out = out;
        this.squeeze = squeeze;
    }

    /** Writes the parts as a new PDF. squeeze is null to copy pictures as they are. */
    static void write(List<Part> parts, OutputStream out, String title, Squeeze squeeze, Progress progress) throws IOException {
        if (parts.isEmpty()) throw new IOException("No pages to save");
        new PdfBuild(out, squeeze).run(parts, title, progress);
    }

    private int allocate() {
        offsets.add(-1L);
        return offsets.size();   // object numbers start at 1
    }

    private void run(List<Part> parts, String title, Progress progress) throws IOException {
        raw("%PDF-1.7\n%âãÏÓ\n".getBytes(StandardCharsets.ISO_8859_1));
        int catalog = allocate(), tree = allocate(), info = allocate();
        int[] pageNums = new int[parts.size()];
        for (int i = 0; i < parts.size(); i++) {
            pageNums[i] = allocate();
            Part p = parts.get(i);
            HashMap<Integer, Integer> m = pageNumbers.get(p.src);
            if (m == null) pageNumbers.put(p.src, m = new HashMap<>());
            int srcNum = p.src.pages.get(p.page).num;
            if (!m.containsKey(srcNum)) m.put(srcNum, pageNums[i]);
        }
        for (int i = 0; i < parts.size(); i++) {
            writePage(parts.get(i), pageNums[i], tree);
            drain();
            if (progress != null) progress.page(i + 1, parts.size());
        }
        StringBuilder kids = new StringBuilder();
        for (int n : pageNums) kids.append(n).append(" 0 R ");
        begin(tree);
        text("<< /Type /Pages /Kids [" + kids.toString().trim() + "] /Count " + parts.size() + " >>\nendobj\n");
        begin(catalog);
        text("<< /Type /Catalog /Pages " + tree + " 0 R >>\nendobj\n");
        begin(info);
        text("<< /Producer (Voyager)" + (title == null || title.isEmpty() ? "" : " /Title " + pdfString(title)) + " >>\nendobj\n");
        long xref = written;
        StringBuilder x = new StringBuilder("xref\n0 " + (offsets.size() + 1) + "\n0000000000 65535 f \n");
        for (long o : offsets) {
            if (o < 0) x.append("0000000000 65535 f \n");
            else x.append(String.format(Locale.ROOT, "%010d 00000 n \n", o));
        }
        String id;
        try {
            byte[] h = java.security.MessageDigest.getInstance("MD5").digest((title + "|" + written + "|" + System.nanoTime()).getBytes(StandardCharsets.UTF_8));
            id = String.format(Locale.ROOT, "%032x", new java.math.BigInteger(1, h));
        } catch (java.security.NoSuchAlgorithmException e) {
            id = String.format(Locale.ROOT, "%032x", System.nanoTime());
        }
        x.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root ").append(catalog).append(" 0 R /Info ").append(info)
                .append(" 0 R /ID [<").append(id).append("> <").append(id).append(">] >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        text(x.toString());
        out.flush();
    }

    private void writePage(Part part, int num, int tree) throws IOException {
        PdfFile src = part.src;
        PdfFile.Page page = src.pages.get(part.page);
        PdfFile.Dict d = new PdfFile.Dict(page.dict);
        d.remove("Parent");
        d.put("Type", new PdfFile.Name("Page"));
        if (page.resources != null) d.put("Resources", page.resources);
        else if (!d.containsKey("Resources")) d.put("Resources", new PdfFile.Dict());
        if (page.mediaBox != null) d.put("MediaBox", page.mediaBox);
        else d.put("MediaBox", list(0, 0, 612, 792));
        if (page.cropBox != null) d.put("CropBox", page.cropBox);
        int rotate = ((page.rotate + part.turn) % 360 + 360) % 360;
        if (rotate != 0) d.put("Rotate", new PdfFile.Num(String.valueOf(rotate)));
        else d.remove("Rotate");
        // Thumbnails, piece info and structure links point at things not copied.
        d.remove("Thumb");
        d.remove("PieceInfo");
        d.remove("StructParents");
        d.remove("B");

        if (part.ink != null && !part.ink.isEmpty()) {
            // The page's own drawing is wrapped in q/Q so the ink starts from a clean state.
            Object contents = src.resolve(d.get("Contents"));
            ArrayList<Object> list = new ArrayList<>();
            int open = allocate(), ink = allocate();
            list.add(new Fresh(open));
            if (contents instanceof List) list.addAll(PdfFile.array(contents));
            else if (d.get("Contents") != null) list.add(d.get("Contents"));
            list.add(new Fresh(ink));
            d.put("Contents", list);
            PdfFile.Dict res = new PdfFile.Dict();
            PdfFile.Dict oldRes = src.dict(d.get("Resources"));
            if (oldRes != null) res.putAll(oldRes);
            PdfFile.Dict gs = new PdfFile.Dict();
            PdfFile.Dict oldGs = src.dict(res.get("ExtGState"));
            if (oldGs != null) gs.putAll(oldGs);
            StringBuilder ops = new StringBuilder("Q\n");
            inkOps(part.ink, src.box(page), page.rotate, gs, ops);
            res.put("ExtGState", gs);
            d.put("Resources", res);
            begin(open);
            streamObject(new PdfFile.Dict(), "q\n".getBytes(StandardCharsets.ISO_8859_1), src);
            begin(ink);
            streamObject(new PdfFile.Dict(), ops.toString().getBytes(StandardCharsets.ISO_8859_1), src);
        }

        begin(num);
        d.put("Parent", new Fresh(tree));
        value(d, src);
        text("\nendobj\n");
    }

    /** A reference to an object of the new file (not copied from a source). */
    private static final class Fresh {
        final int num;
        Fresh(int num) { this.num = num; }
    }

    private static List<Object> list(float... v) {
        ArrayList<Object> a = new ArrayList<>();
        for (float f : v) a.add(new PdfFile.Num(f));
        return a;
    }

    /** Copies every object reached so far, and what those reach in turn. */
    private void drain() throws IOException {
        while (!queue.isEmpty()) {
            Object[] job = queue.poll();
            PdfFile src = (PdfFile) job[0];
            int from = (Integer) job[1], to = (Integer) job[2];
            Object o;
            try {
                o = src.get(from);
            } catch (IOException e) {
                Ui.warn("Object " + from + " could not be read; writing null", e);
                o = null;
            }
            begin(to);
            if (o instanceof PdfFile.Stream) {
                PdfFile.Stream s = (PdfFile.Stream) o;
                if (squeeze != null) s = squeeze(src, s);
                streamObject(s.dict, s.data, src);
            } else {
                value(o == null ? PdfFile.NULL : o, src);
                text("\nendobj\n");
            }
        }
    }

    private void streamObject(PdfFile.Dict dict, byte[] data, PdfFile src) throws IOException {
        PdfFile.Dict d = new PdfFile.Dict(dict);
        d.put("Length", new PdfFile.Num(String.valueOf(data.length)));
        value(d, src);
        text("\nstream\n");
        raw(data);
        text("\nendstream\nendobj\n");
    }

    /** The new number for a source object, queueing it to be copied the first time. */
    private Object map(PdfFile src, PdfFile.Ref r) {
        HashMap<Integer, Integer> pages = pageNumbers.get(src);
        if (pages != null && pages.containsKey(r.num)) return new Fresh(pages.get(r.num));
        // Pages not in the new file, the old page tree and the old catalog are left out.
        if (r.num == src.catalogNum || src.treeNodes.contains(r.num)) return PdfFile.NULL;
        for (PdfFile.Page p : src.pages) if (p.num == r.num) return PdfFile.NULL;
        HashMap<Integer, Integer> m = numbers.get(src);
        if (m == null) numbers.put(src, m = new HashMap<>());
        Integer to = m.get(r.num);
        if (to == null) {
            to = allocate();
            m.put(r.num, to);
            queue.add(new Object[] {src, r.num, to});
        }
        return new Fresh(to);
    }

    @SuppressWarnings("unchecked")
    private void value(Object o, PdfFile src) throws IOException {
        if (o instanceof PdfFile.Ref) o = map(src, (PdfFile.Ref) o);
        if (o instanceof Fresh) {
            text(((Fresh) o).num + " 0 R");
        } else if (o instanceof PdfFile.Dict) {
            text("<<");
            for (Map.Entry<String, Object> e : ((PdfFile.Dict) o).entrySet()) {
                text("/" + e.getKey() + " ");
                value(e.getValue(), src);
                text(" ");
            }
            text(">>");
        } else if (o instanceof List) {
            text("[");
            boolean first = true;
            for (Object v : (List<Object>) o) {
                if (!first) text(" ");
                first = false;
                value(v, src);
            }
            text("]");
        } else if (o instanceof PdfFile.Str) {
            raw(((PdfFile.Str) o).raw);
        } else if (o instanceof PdfFile.Stream) {
            // A stream can't be written inside another object; it is always referred to, so this is a damaged file.
            text("null");
        } else if (o == null) {
            text("null");
        } else {
            text(o.toString());
        }
    }

    private void begin(int num) throws IOException {
        offsets.set(num - 1, written);
        text(num + " 0 obj\n");
    }

    private void text(String s) throws IOException { raw(s.getBytes(StandardCharsets.ISO_8859_1)); }

    private void raw(byte[] b) throws IOException {
        out.write(b);
        written += b.length;
    }

    static String pdfString(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 126) ascii = false;
        if (ascii) return "(" + s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)") + ")";
        StringBuilder h = new StringBuilder("<FEFF");
        for (int i = 0; i < s.length(); i++) h.append(String.format(Locale.ROOT, "%04X", (int) s.charAt(i)));
        return h.append(">").toString();
    }

    // ---------------------------------------------------------------- ink

    /**
     * Draws pen lines as PDF paths. Points are fractions of the page as it is shown (turned by
     * its /Rotate); they are mapped back to the page's own coordinates.
     */
    static void inkOps(List<Stroke> strokes, float[] box, int rotate, PdfFile.Dict gs, StringBuilder ops) {
        float x0 = box[0], y0 = box[1], x1 = box[2], y1 = box[3], w = x1 - x0, h = y1 - y0;
        float shownW = rotate % 180 == 0 ? w : h;
        HashMap<Integer, String> alphas = new HashMap<>();
        for (Stroke s : strokes) {
            float[] pts = s.points();
            int n = s.count();
            if (n < 2) continue;
            int alpha = (s.color >>> 24);
            String g = alphas.get(alpha);
            if (g == null) {
                g = "VoyagerInk" + alpha;
                PdfFile.Dict state = new PdfFile.Dict();
                state.put("Type", new PdfFile.Name("ExtGState"));
                state.put("CA", new PdfFile.Num(alpha / 255.0));
                state.put("ca", new PdfFile.Num(alpha / 255.0));
                if (s.highlight) state.put("BM", new PdfFile.Name("Multiply"));
                gs.put(g, state);
                alphas.put(alpha, g);
            }
            ops.append("q /").append(g).append(" gs ");
            ops.append(rgb(s.color)).append(" RG ");
            ops.append(PdfFile.format(Math.max(0.1, s.width * shownW))).append(" w 1 J 1 j\n");
            float[] p = new float[n];
            for (int i = 0; i + 1 < n; i += 2) {
                float[] q = toPage(pts[i], pts[i + 1], rotate, x0, y0, x1, y1);
                p[i] = q[0];
                p[i + 1] = q[1];
            }
            ops.append(num(p[0])).append(' ').append(num(p[1])).append(" m\n");
            if (n == 2) ops.append(num(p[0] + 0.1f)).append(' ').append(num(p[1])).append(" l\n");
            float cx = p[0], cy = p[1];
            for (int i = 2; i + 1 < n; i += 2) {
                // The same smoothing as on screen: quadratic curves through midpoints, written as cubics.
                float qx = p[i - 2], qy = p[i - 1], mx = (p[i - 2] + p[i]) / 2, my = (p[i - 1] + p[i + 1]) / 2;
                float c1x = cx + 2f / 3 * (qx - cx), c1y = cy + 2f / 3 * (qy - cy), c2x = mx + 2f / 3 * (qx - mx), c2y = my + 2f / 3 * (qy - my);
                ops.append(num(c1x)).append(' ').append(num(c1y)).append(' ').append(num(c2x)).append(' ').append(num(c2y)).append(' ')
                        .append(num(mx)).append(' ').append(num(my)).append(" c\n");
                cx = mx;
                cy = my;
            }
            ops.append(num(p[n - 2])).append(' ').append(num(p[n - 1])).append(" l S Q\n");
        }
    }

    /** A point given in fractions of the shown page, in the page's own coordinates. */
    static float[] toPage(float fx, float fy, int rotate, float x0, float y0, float x1, float y1) {
        float w = x1 - x0, h = y1 - y0;
        switch (rotate) {
            case 90: return new float[] {x0 + fy * w, y0 + fx * h};
            case 180: return new float[] {x1 - fx * w, y0 + fy * h};
            case 270: return new float[] {x1 - fy * w, y1 - fx * h};
            default: return new float[] {x0 + fx * w, y1 - fy * h};
        }
    }

    private static String num(float v) { return PdfFile.format(v); }

    private static String rgb(int c) {
        return PdfFile.format(((c >> 16) & 255) / 255.0) + " " + PdfFile.format(((c >> 8) & 255) / 255.0) + " " + PdfFile.format((c & 255) / 255.0);
    }

    // ---------------------------------------------------------------- compress

    /** A smaller version of a stream: pictures scaled down and saved as JPEG, plain data deflated. */
    private PdfFile.Stream squeeze(PdfFile src, PdfFile.Stream s) {
        try {
            PdfFile.Dict d = s.dict;
            boolean image = new PdfFile.Name("Image").equals(src.resolve(d.get("Subtype")));
            if (!image) {
                if (d.get("Filter") == null && s.data.length > 64 && !d.containsKey("DecodeParms")) {
                    byte[] z = deflate(s.data);
                    if (z.length < s.data.length) {
                        PdfFile.Dict nd = new PdfFile.Dict(d);
                        nd.put("Filter", new PdfFile.Name("FlateDecode"));
                        return new PdfFile.Stream(nd, z);
                    }
                }
                return s;
            }
            Bitmap b = picture(src, s);
            if (b == null) return s;
            int w = b.getWidth(), h = b.getHeight();
            float scale = Math.min(1f, squeeze.longest / (float) Math.max(w, h));
            if (scale < 1) {
                Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
                b.recycle();
                b = small;
            }
            ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, squeeze.quality, jpeg);
            int nw = b.getWidth(), nh = b.getHeight();
            b.recycle();
            if (jpeg.size() >= s.data.length * 0.9) return s;
            PdfFile.Dict nd = new PdfFile.Dict(d);
            nd.put("Filter", new PdfFile.Name("DCTDecode"));
            nd.remove("DecodeParms");
            nd.put("Width", new PdfFile.Num(String.valueOf(nw)));
            nd.put("Height", new PdfFile.Num(String.valueOf(nh)));
            nd.put("BitsPerComponent", new PdfFile.Num("8"));
            // Android writes colour JPEGs, so grey pictures become RGB ones that look the same.
            if (components(src, d.get("ColorSpace")) == 1) nd.put("ColorSpace", new PdfFile.Name("DeviceRGB"));
            return new PdfFile.Stream(nd, jpeg.toByteArray());
        } catch (Exception | OutOfMemoryError e) {
            Ui.warn("Picture left as it was", e instanceof Exception ? (Exception) e : new IOException(e.toString()));
            return s;
        }
    }

    /** Colour components of a grey or RGB colour space, or 0 for any other kind. */
    private static int components(PdfFile src, Object cs) throws IOException {
        cs = src.resolve(cs);
        if (cs instanceof PdfFile.Name) {
            String n = ((PdfFile.Name) cs).raw;
            return n.equals("DeviceRGB") || n.equals("RGB") ? 3 : n.equals("DeviceGray") || n.equals("G") ? 1 : 0;
        }
        List<Object> a = PdfFile.array(cs);
        if (a.size() == 2 && new PdfFile.Name("ICCBased").equals(src.resolve(a.get(0)))) {
            PdfFile.Dict icc = src.dict(a.get(1));
            Object n = icc == null ? null : src.resolve(icc.get("N"));
            int k = n instanceof PdfFile.Num ? ((PdfFile.Num) n).intValue() : 0;
            return k == 1 || k == 3 ? k : 0;
        }
        return 0;
    }

    /** The picture in an image stream, if it is a kind that can be safely re-saved as JPEG. */
    private static Bitmap picture(PdfFile src, PdfFile.Stream s) throws IOException {
        PdfFile.Dict d = s.dict;
        if (Boolean.TRUE.equals(src.resolve(d.get("ImageMask"))) || d.containsKey("Decode") || src.resolve(d.get("Mask")) instanceof List) return null;
        PdfFile.Dict smask = src.dict(d.get("SMask"));
        if (smask != null && smask.containsKey("Matte")) return null;
        Object bpc = src.resolve(d.get("BitsPerComponent"));
        if (!(bpc instanceof PdfFile.Num) || ((PdfFile.Num) bpc).intValue() != 8) return null;
        int comps = components(src, d.get("ColorSpace"));
        if (comps == 0) return null;
        int w = ((PdfFile.Num) src.resolve(d.get("Width"))).intValue(), h = ((PdfFile.Num) src.resolve(d.get("Height"))).intValue();
        if (w < 16 || h < 16 || (long) w * h > 40_000_000L) return null;
        if (src.isJpeg(s)) {
            byte[] jpeg = src.decode(s, true);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, o);
            return b != null && b.getWidth() == w && b.getHeight() == h ? b : null;
        }
        byte[] px = src.decode(s);
        if (px.length < (long) w * h * comps) return null;
        int[] argb = new int[w * h];
        for (int i = 0, p = 0; i < argb.length; i++) {
            if (comps == 3) {
                argb[i] = 0xFF000000 | ((px[p] & 255) << 16) | ((px[p + 1] & 255) << 8) | (px[p + 2] & 255);
                p += 3;
            } else {
                int g = px[p++] & 255;
                argb[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
            }
        }
        return Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
    }

    static byte[] deflate(byte[] data) {
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(data);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, data.length / 3));
        byte[] buf = new byte[1 << 15];
        while (!d.finished()) out.write(buf, 0, d.deflate(buf));
        d.end();
        return out.toByteArray();
    }
}
