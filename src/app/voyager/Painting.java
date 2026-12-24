package app.voyager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * A raster painting made of layers, the way Krita keeps one: each layer is a picture with its
 * own visibility, opacity, blend mode and alpha lock, over a paper colour. Changes can be undone
 * a step at a time. Saved and opened as OpenRaster (.ora), which Krita, GIMP and MyPaint read.
 */
final class Painting {
    static final String[] BLEND_NAMES = {"Normal", "Multiply", "Screen", "Overlay", "Darken", "Lighten", "Add",
            "Colour dodge", "Colour burn", "Hard light", "Soft light", "Difference", "Hue", "Saturation", "Colour", "Luminosity"};
    /** The same, as OpenRaster names them. */
    static final String[] BLEND_ORA = {"svg:src-over", "svg:multiply", "svg:screen", "svg:overlay", "svg:darken", "svg:lighten", "svg:plus",
            "svg:color-dodge", "svg:color-burn", "svg:hard-light", "svg:soft-light", "svg:difference", "svg:hue", "svg:saturation", "svg:color", "svg:luminosity"};
    static final int NORMAL = 0;
    /** Undo keeps steps up to this many bytes of pictures. */
    static final long UNDO_BYTES = 72L << 20;

    static final class Layer {
        String name;
        Bitmap bitmap;
        boolean visible = true, alphaLock;
        float opacity = 1;
        int blend = NORMAL;
        /** Changed since its PNG was last made. */
        volatile boolean dirty = true;
        volatile byte[] png;

        Layer(String name, Bitmap bitmap) {
            this.name = name;
            this.bitmap = bitmap;
        }
    }

    final int width, height;
    String name = "Drawing";
    int background = 0xFFFFFFFF;
    int grid;
    final ArrayList<Layer> layers = new ArrayList<>();
    int current;
    private int made;
    private final Sketch paper = new Sketch();

    Painting(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }

    /** A painting about this long on its longer side, in this shape (width / height). */
    static Painting sized(int longSide, float aspect) {
        int w = aspect >= 1 ? longSide : Math.round(longSide * aspect);
        int h = aspect >= 1 ? Math.round(longSide / aspect) : longSide;
        return new Painting(w, h);
    }

    float aspect() { return width / (float) height; }

    Layer layer() { return layers.get(Math.max(0, Math.min(layers.size() - 1, current))); }

    Bitmap blank() { return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888); }

    String nextName() {
        made = Math.max(made, layers.size());
        return "Paint layer " + (++made);
    }

    Layer addLayer(String name) {
        Layer l = new Layer(name == null ? nextName() : name, blank());
        layers.add(current + (layers.isEmpty() ? 0 : 1), l);
        current = layers.indexOf(l);
        return l;
    }

    /** About how many more layers fit in this phone's memory. */
    static int layerRoom(long bytesFree, Painting p) {
        long each = (long) p.width * p.height * 4;
        return (int) Math.max(0, bytesFree / Math.max(1, each) - 3);
    }

    // ---------------------------------------------------------------- drawing it

    private static final class Modern {
        static final android.graphics.BlendMode[] MODES = {
                android.graphics.BlendMode.SRC_OVER, android.graphics.BlendMode.MULTIPLY, android.graphics.BlendMode.SCREEN,
                android.graphics.BlendMode.OVERLAY, android.graphics.BlendMode.DARKEN, android.graphics.BlendMode.LIGHTEN,
                android.graphics.BlendMode.PLUS, android.graphics.BlendMode.COLOR_DODGE, android.graphics.BlendMode.COLOR_BURN,
                android.graphics.BlendMode.HARD_LIGHT, android.graphics.BlendMode.SOFT_LIGHT, android.graphics.BlendMode.DIFFERENCE,
                android.graphics.BlendMode.HUE, android.graphics.BlendMode.SATURATION, android.graphics.BlendMode.COLOR,
                android.graphics.BlendMode.LUMINOSITY};
        static void set(Paint p, int mode) { p.setBlendMode(MODES[mode]); }
    }

    /** Sets a paint to draw a layer in its blend mode. Before Android 10 only some modes exist. */
    static void blend(Paint p, int mode) {
        if (Build.VERSION.SDK_INT >= 29) {
            Modern.set(p, Math.max(0, Math.min(BLEND_NAMES.length - 1, mode)));
            return;
        }
        PorterDuff.Mode m;
        switch (mode) {
            case 2: m = PorterDuff.Mode.SCREEN; break;
            case 3: m = PorterDuff.Mode.OVERLAY; break;
            case 4: m = PorterDuff.Mode.DARKEN; break;
            case 5: m = PorterDuff.Mode.LIGHTEN; break;
            case 6: m = PorterDuff.Mode.ADD; break;
            default: m = null; break;
        }
        p.setXfermode(m == null ? null : new PorterDuffXfermode(m));
    }

    static boolean blendWorksHere(int mode) {
        return Build.VERSION.SDK_INT >= 29 || mode == NORMAL || (mode >= 2 && mode <= 6);
    }

    void drawPaper(Canvas c, Paint p) {
        paper.background = background;
        paper.grid = grid;
        paper.drawPaper(c, width, height, p);
    }

    /** A stroke being painted on the current layer, shown before it is put down. */
    static final class Wet {
        Bitmap bitmap;
        float alpha = 1;
        boolean erase;
    }

    /**
     * Draws the paper and every shown layer, in painting pixels; scale the canvas first.
     * Smooth turns on filtering, for when the picture is drawn smaller than it is.
     */
    void compose(Canvas c, Wet wet, boolean smooth) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        drawPaper(c, p);
        Layer on = layers.isEmpty() ? null : layer();
        for (Layer l : layers) {
            if (!l.visible) continue;
            Paint lp = new Paint(smooth ? Paint.FILTER_BITMAP_FLAG : 0);
            lp.setAlpha(Math.round(l.opacity * 255));
            if (l.blend != NORMAL) blend(lp, l.blend);
            if (l == on && wet != null && wet.bitmap != null) {
                int save = c.saveLayer(0, 0, width, height, lp);
                Paint plain = new Paint(smooth ? Paint.FILTER_BITMAP_FLAG : 0);
                c.drawBitmap(l.bitmap, 0, 0, plain);
                Paint wp = new Paint(smooth ? Paint.FILTER_BITMAP_FLAG : 0);
                wp.setAlpha(Math.round(wet.alpha * 255));
                if (wet.erase) wp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                else if (l.alphaLock) wp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP));
                c.drawBitmap(wet.bitmap, 0, 0, wp);
                c.restoreToCount(save);
            } else {
                c.drawBitmap(l.bitmap, 0, 0, lp);
            }
        }
    }

    /** The whole picture this many pixels wide. */
    Bitmap flatten(int w) {
        int h = Math.max(1, Math.round(w * height / (float) width));
        Bitmap b = Bitmap.createBitmap(Math.max(1, w), h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(w / (float) width, h / (float) height);
        compose(c, null, true);
        return b;
    }

    /** The colour shown at a point, with every layer. */
    int pick(int x, int y) {
        Bitmap b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.translate(-x, -y);
        compose(c, null, false);
        int color = b.getPixel(0, 0);
        b.recycle();
        return color | 0xFF000000;
    }

    // ---------------------------------------------------------------- undo

    interface Step {
        void undo();
        void redo();
        long bytes();
    }

    /** Pixels of one layer before and after a change in a rectangle. */
    static final class PixelStep implements Step {
        final Layer layer;
        final Rect rect;
        final Bitmap before;
        Bitmap after;

        PixelStep(Layer layer, Rect rect, Bitmap before) {
            this.layer = layer;
            this.rect = new Rect(rect);
            this.before = before;
        }

        /** Copies what a layer has in a rectangle, for undoing a change about to be made. */
        static PixelStep before(Layer l, Rect r) {
            Rect c = new Rect(r);
            if (!c.intersect(0, 0, l.bitmap.getWidth(), l.bitmap.getHeight())) return null;
            return new PixelStep(l, c, Bitmap.createBitmap(l.bitmap, c.left, c.top, c.width(), c.height()));
        }

        private void put(Bitmap b) {
            Canvas c = new Canvas(layer.bitmap);
            Paint p = new Paint();
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
            c.drawBitmap(b, rect.left, rect.top, p);
            layer.dirty = true;
        }

        public void undo() {
            if (after == null) after = Bitmap.createBitmap(layer.bitmap, rect.left, rect.top, rect.width(), rect.height());
            put(before);
        }

        public void redo() { if (after != null) put(after); }

        public long bytes() { return 2L * rect.width() * rect.height() * 4; }
    }

    /** The layer list, the current layer and each layer's settings, before and after. */
    final class StackStep implements Step {
        private final Object[] before, after;
        private final Step pixels;

        StackStep(Object[] before, Step pixels) {
            this.before = before;
            this.after = state();
            this.pixels = pixels;
        }

        public void undo() {
            restore(before);
            if (pixels != null) pixels.undo();
        }

        public void redo() {
            if (pixels != null) pixels.redo();
            restore(after);
        }

        public long bytes() {
            long b = pixels == null ? 0 : pixels.bytes();
            // A layer only this step remembers.
            for (Object o : (Object[]) before[0]) if (!layers.contains(o)) b += (long) width * height * 4;
            return b;
        }
    }

    /** Remembers the layers as they are, to undo a change to them. */
    Object[] state() {
        Object[] ls = layers.toArray();
        Object[] props = new Object[ls.length];
        for (int i = 0; i < ls.length; i++) {
            Layer l = (Layer) ls[i];
            props[i] = new Object[] {l.name, l.visible, l.alphaLock, l.opacity, l.blend};
        }
        return new Object[] {ls, props, current};
    }

    void restore(Object[] s) {
        Object[] ls = (Object[]) s[0], props = (Object[]) s[1];
        layers.clear();
        for (int i = 0; i < ls.length; i++) {
            Layer l = (Layer) ls[i];
            Object[] p = (Object[]) props[i];
            l.name = (String) p[0];
            l.visible = (Boolean) p[1];
            l.alphaLock = (Boolean) p[2];
            l.opacity = (Float) p[3];
            l.blend = (Integer) p[4];
            layers.add(l);
        }
        current = Math.max(0, Math.min(layers.size() - 1, (Integer) s[2]));
    }

    final ArrayList<Step> done = new ArrayList<>(), undone = new ArrayList<>();

    void push(Step s) {
        if (s == null) return;
        done.add(s);
        undone.clear();
        long total = 0;
        for (int i = done.size() - 1; i >= 0; i--) {
            total += done.get(i).bytes();
            if (total > UNDO_BYTES || done.size() - i > 60) {
                done.subList(0, i + 1).clear();
                break;
            }
        }
    }

    boolean undo() {
        if (done.isEmpty()) return false;
        Step s = done.remove(done.size() - 1);
        s.undo();
        undone.add(s);
        return true;
    }

    boolean redo() {
        if (undone.isEmpty()) return false;
        Step s = undone.remove(undone.size() - 1);
        s.redo();
        done.add(s);
        return true;
    }

    // ---------------------------------------------------------------- layer changes, each undoable

    void newLayer() {
        Object[] s = state();
        addLayer(null);
        push(new StackStep(s, null));
    }

    void duplicate() {
        Object[] s = state();
        Layer from = layer();
        Layer l = new Layer(from.name + " copy", from.bitmap.copy(Bitmap.Config.ARGB_8888, true));
        l.opacity = from.opacity;
        l.blend = from.blend;
        l.alphaLock = from.alphaLock;
        layers.add(current + 1, l);
        current++;
        push(new StackStep(s, null));
    }

    void removeLayer() {
        Object[] s = state();
        layers.remove(current);
        if (layers.isEmpty()) addLayer(null);
        current = Math.max(0, Math.min(layers.size() - 1, current - 1));
        push(new StackStep(s, null));
    }

    /** Moves the current layer up (towards the top) or down. */
    boolean move(int by) {
        int to = current + by;
        if (to < 0 || to >= layers.size()) return false;
        Object[] s = state();
        Layer l = layers.remove(current);
        layers.add(to, l);
        current = to;
        push(new StackStep(s, null));
        return true;
    }

    /** Puts the current layer onto the one under it, in its blend mode and opacity. */
    boolean mergeDown() {
        if (current == 0) return false;
        Object[] s = state();
        Layer top = layer(), under = layers.get(current - 1);
        PixelStep px = PixelStep.before(under, new Rect(0, 0, width, height));
        Canvas c = new Canvas(under.bitmap);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setAlpha(Math.round(top.opacity * 255));
        blend(p, top.blend);
        if (top.visible) c.drawBitmap(top.bitmap, 0, 0, p);
        under.dirty = true;
        layers.remove(top);
        current--;
        push(new StackStep(s, px));
        return true;
    }

    /** All layers made into one, as shown. */
    void flattenAll() {
        Object[] s = state();
        Bitmap all = blank();
        Canvas c = new Canvas(all);
        for (Layer l : layers) {
            if (!l.visible) continue;
            Paint p = new Paint();
            p.setAlpha(Math.round(l.opacity * 255));
            blend(p, l.blend);
            c.drawBitmap(l.bitmap, 0, 0, p);
        }
        layers.clear();
        Layer one = new Layer("Background", all);
        layers.add(one);
        current = 0;
        push(new StackStep(s, null));
    }

    /** A setting of the current layer changed: name, opacity, blend, visibility or alpha lock. */
    void changeLayer(Runnable change) {
        Object[] s = state();
        change.run();
        push(new StackStep(s, null));
    }

    void clearLayer() {
        Layer l = layer();
        PixelStep px = PixelStep.before(l, new Rect(0, 0, width, height));
        l.bitmap.eraseColor(0);
        l.dirty = true;
        push(px);
    }

    /** Puts a picture on a new layer, fitted inside the page. */
    void addPicture(Bitmap b, String name) {
        Object[] s = state();
        Layer l = addLayer(name);
        Canvas c = new Canvas(l.bitmap);
        float k = Math.min(width / (float) b.getWidth(), height / (float) b.getHeight());
        float w = b.getWidth() * k, h = b.getHeight() * k;
        c.drawBitmap(b, null, new RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
        push(new StackStep(s, null));
    }

    // ---------------------------------------------------------------- fill

    /**
     * Fills the area around a point that has about the same colour, as Krita's fill tool does,
     * looking at the current layer or at the whole picture. Returns false if nothing changed.
     */
    boolean fill(int x, int y, int color, float tolerance, boolean wholePicture) {
        if (x < 0 || y < 0 || x >= width || y >= height) return false;
        Layer l = layer();
        int[] ref = new int[width * height];
        if (wholePicture) {
            Bitmap all = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(all);
            for (Layer k : layers) {
                if (!k.visible) continue;
                Paint p = new Paint();
                p.setAlpha(Math.round(k.opacity * 255));
                blend(p, k.blend);
                c.drawBitmap(k.bitmap, 0, 0, p);
            }
            all.getPixels(ref, 0, width, 0, 0, width, height);
            all.recycle();
        } else {
            l.bitmap.getPixels(ref, 0, width, 0, 0, width, height);
        }
        int target = ref[y * width + x];
        int tol = Math.round(tolerance * 255);
        boolean[] in = new boolean[width * height];
        int[] stack = new int[Math.max(16, width * 4)];
        int sp = 0;
        stack[sp++] = y * width + x;
        int minX = x, maxX = x, minY = y, maxY = y;
        while (sp > 0) {
            int at = stack[--sp];
            int ay = at / width, ax = at % width;
            if (in[at] || !near(ref[at], target, tol)) continue;
            // Walk left and right along the row.
            int row = ay * width, lx = ax, rx = ax;
            while (lx > 0 && !in[row + lx - 1] && near(ref[row + lx - 1], target, tol)) lx--;
            while (rx < width - 1 && !in[row + rx + 1] && near(ref[row + rx + 1], target, tol)) rx++;
            for (int i = lx; i <= rx; i++) in[ay * width + i] = true;
            minX = Math.min(minX, lx);
            maxX = Math.max(maxX, rx);
            minY = Math.min(minY, ay);
            maxY = Math.max(maxY, ay);
            for (int dy = -1; dy <= 1; dy += 2) {
                int ny = ay + dy;
                if (ny < 0 || ny >= height) continue;
                boolean open = false;
                for (int i = lx; i <= rx; i++) {
                    int k = ny * width + i;
                    boolean ok = !in[k] && near(ref[k], target, tol);
                    if (ok && !open) {
                        if (sp >= stack.length) stack = java.util.Arrays.copyOf(stack, stack.length * 2);
                        stack[sp++] = k;
                    }
                    open = ok;
                }
            }
        }
        // One pixel more all round, so the fill meets soft line edges without a gap.
        Rect r = new Rect(Math.max(0, minX - 1), Math.max(0, minY - 1), Math.min(width, maxX + 2), Math.min(height, maxY + 2));
        PixelStep step = PixelStep.before(l, r);
        if (step == null) return false;
        int[] px = new int[r.width() * r.height()];
        l.bitmap.getPixels(px, 0, r.width(), r.left, r.top, r.width(), r.height());
        boolean any = false;
        for (int yy = r.top; yy < r.bottom; yy++) {
            for (int xx = r.left; xx < r.right; xx++) {
                boolean mark = in[yy * width + xx]
                        || (xx > 0 && in[yy * width + xx - 1]) || (xx < width - 1 && in[yy * width + xx + 1])
                        || (yy > 0 && in[(yy - 1) * width + xx]) || (yy < height - 1 && in[(yy + 1) * width + xx]);
                if (!mark) continue;
                int k = (yy - r.top) * r.width() + (xx - r.left);
                int was = px[k];
                if (l.alphaLock && (was >>> 24) == 0) continue;
                int now = over(color, was);
                if (l.alphaLock) now = (now & 0xFFFFFF) | (was & 0xFF000000);
                if (now != was) any = true;
                px[k] = now;
            }
        }
        if (!any) return false;
        l.bitmap.setPixels(px, 0, r.width(), r.left, r.top, r.width(), r.height());
        l.dirty = true;
        push(step);
        return true;
    }

    private static boolean near(int a, int b, int tol) {
        // Fully clear pixels match whatever colour they hold.
        if ((a >>> 24) == 0 && (b >>> 24) == 0) return true;
        return Math.abs((a >>> 24) - (b >>> 24)) <= tol && Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) <= tol
                && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) <= tol && Math.abs((a & 255) - (b & 255)) <= tol;
    }

    /** One non-premultiplied colour over another. */
    static int over(int src, int dst) {
        float sa = (src >>> 24) / 255f, da = (dst >>> 24) / 255f;
        float oa = sa + da * (1 - sa);
        if (oa <= 0) return 0;
        int r = Math.round((((src >> 16) & 255) * sa + ((dst >> 16) & 255) * da * (1 - sa)) / oa);
        int g = Math.round((((src >> 8) & 255) * sa + ((dst >> 8) & 255) * da * (1 - sa)) / oa);
        int b = Math.round(((src & 255) * sa + (dst & 255) * da * (1 - sa)) / oa);
        return (Math.round(oa * 255) << 24) | (r << 16) | (g << 8) | b;
    }

    // ---------------------------------------------------------------- OpenRaster files

    static byte[] png(Bitmap b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    private static String attr(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    String stackXml() {
        StringBuilder b = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>\n");
        b.append("<image version=\"0.0.5\" w=\"").append(width).append("\" h=\"").append(height)
                .append("\" xmlns:voyager=\"urn:voyager:draw\" voyager:name=\"").append(attr(name))
                .append("\" voyager:background=\"").append(String.format(Locale.ROOT, "#%06X", background & 0xFFFFFF))
                .append("\" voyager:grid=\"").append(grid).append("\">\n<stack>\n");
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer l = layers.get(i);
            b.append("<layer name=\"").append(attr(l.name)).append("\" src=\"data/layer").append(i).append(".png\" x=\"0\" y=\"0\" opacity=\"")
                    .append(String.format(Locale.ROOT, "%.3f", l.opacity)).append("\" visibility=\"").append(l.visible ? "visible" : "hidden")
                    .append("\" composite-op=\"").append(BLEND_ORA[l.blend]).append('"');
            if (l.alphaLock) b.append(" voyager:alpha-lock=\"true\"");
            if (i == current) b.append(" selected=\"true\"");
            b.append("/>\n");
        }
        b.append("</stack>\n</image>\n");
        return b.toString();
    }

    /** Writes an .ora file: the layers' PNGs (top layer last in the list), the whole picture and a thumbnail. */
    static void writeOra(OutputStream os, String stackXml, java.util.List<byte[]> layerPngs, byte[] merged, byte[] thumb) throws Exception {
        ZipOutputStream z = new ZipOutputStream(os);
        // The type comes first and uncompressed, so other apps know the file at a glance.
        byte[] type = "image/openraster".getBytes(StandardCharsets.US_ASCII);
        ZipEntry m = new ZipEntry("mimetype");
        m.setMethod(ZipEntry.STORED);
        m.setSize(type.length);
        CRC32 crc = new CRC32();
        crc.update(type);
        m.setCrc(crc.getValue());
        z.putNextEntry(m);
        z.write(type);
        z.closeEntry();
        put(z, "stack.xml", stackXml.getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < layerPngs.size(); i++) put(z, "data/layer" + i + ".png", layerPngs.get(i));
        put(z, "mergedimage.png", merged);
        put(z, "Thumbnails/thumbnail.png", thumb);
        z.finish();
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws Exception {
        ZipEntry e = new ZipEntry(name);
        // PNGs are packed already.
        z.putNextEntry(e);
        z.write(data);
        z.closeEntry();
    }

    /**
     * Reads an .ora file. Pictures bigger than longest on a side are made smaller to fit;
     * layers inside groups come out as plain layers.
     */
    static Painting readOra(InputStream in, int longest) throws Exception {
        HashMap<String, byte[]> files = new HashMap<>();
        long total = 0;
        try (ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String n = e.getName();
                if (!n.equals("stack.xml") && !(n.endsWith(".png") && !n.startsWith("Thumbnails/") && !n.equals("mergedimage.png"))) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int k;
                while ((k = z.read(buf)) > 0) {
                    out.write(buf, 0, k);
                    total += k;
                    if (total > 400L << 20) throw new java.io.IOException("too big");
                }
                files.put(n, out.toByteArray());
            }
        }
        byte[] xml = files.get("stack.xml");
        if (xml == null) throw new java.io.IOException("not an OpenRaster file");
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        x.setInput(new java.io.ByteArrayInputStream(xml), "UTF-8");
        Painting p = null;
        float k = 1;
        ArrayList<Layer> topFirst = new ArrayList<>();
        int selected = -1;
        for (int ev = x.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = x.next()) {
            if (ev != XmlPullParser.START_TAG) continue;
            if (x.getName().equals("image") && p == null) {
                int w = Integer.parseInt(x.getAttributeValue(null, "w")), h = Integer.parseInt(x.getAttributeValue(null, "h"));
                k = Math.min(1f, longest / (float) Math.max(w, h));
                p = new Painting(Math.round(w * k), Math.round(h * k));
                String nm = x.getAttributeValue(null, "voyager:name");
                if (nm != null) p.name = nm;
                String bg = x.getAttributeValue(null, "voyager:background");
                if (bg != null) try { p.background = 0xFF000000 | Integer.parseInt(bg.substring(1), 16); } catch (Exception ignored) { }
                String gr = x.getAttributeValue(null, "voyager:grid");
                if (gr != null) try { p.grid = Math.max(0, Math.min(Sketch.GRID_NAMES.length - 1, Integer.parseInt(gr))); } catch (Exception ignored) { }
            } else if (x.getName().equals("layer") && p != null) {
                byte[] data = files.get(x.getAttributeValue(null, "src"));
                if (data == null) continue;
                Bitmap src = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (src == null) continue;
                Layer l = new Layer(orElse(x.getAttributeValue(null, "name"), "Layer"), p.blank());
                float lx = num(x.getAttributeValue(null, "x"), 0) * k, ly = num(x.getAttributeValue(null, "y"), 0) * k;
                new Canvas(l.bitmap).drawBitmap(src, null, new RectF(lx, ly, lx + src.getWidth() * k, ly + src.getHeight() * k), new Paint(Paint.FILTER_BITMAP_FLAG));
                src.recycle();
                l.opacity = Math.max(0, Math.min(1, num(x.getAttributeValue(null, "opacity"), 1)));
                l.visible = !"hidden".equals(x.getAttributeValue(null, "visibility"));
                l.alphaLock = "true".equals(x.getAttributeValue(null, "voyager:alpha-lock"));
                String op = x.getAttributeValue(null, "composite-op");
                for (int i = 0; i < BLEND_ORA.length; i++) if (BLEND_ORA[i].equals(op)) l.blend = i;
                if ("true".equals(x.getAttributeValue(null, "selected"))) selected = topFirst.size();
                topFirst.add(l);
            }
        }
        if (p == null) throw new java.io.IOException("not an OpenRaster file");
        for (int i = topFirst.size() - 1; i >= 0; i--) p.layers.add(topFirst.get(i));
        if (p.layers.isEmpty()) p.addLayer("Background");
        p.current = selected < 0 ? p.layers.size() - 1 : topFirst.size() - 1 - selected;
        p.made = p.layers.size();
        for (Layer l : p.layers) l.dirty = true;
        return p;
    }

    private static String orElse(String s, String d) { return s == null || s.isEmpty() ? d : s; }

    private static float num(String s, float d) {
        try {
            return s == null ? d : Float.parseFloat(s);
        } catch (NumberFormatException e) {
            return d;
        }
    }

    // ---------------------------------------------------------------- drawings from version 3.2

    /** A drawing kept as pen marks before 3.4, painted onto a layer; its photo goes on a layer under it. */
    static Painting fromSketch(Sketch s, Bitmap photo, int longSide) {
        Painting p = sized(longSide, s.aspect);
        p.name = s.name;
        p.background = s.background;
        p.grid = s.grid;
        if (photo != null) p.addPicture(photo, "Picture");
        Layer ink = p.addLayer("Ink");
        Canvas c = new Canvas(ink.bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (Sketch.Mark m : s.marks) Sketch.draw(c, m, p.width, p.height, paint);
        p.done.clear();
        p.undone.clear();
        return p;
    }
}
