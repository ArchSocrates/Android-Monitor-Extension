package app.voyager;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Craft designs as files: PNG or JPG pictures of pages, or one PDF of them, all drawn on the
 * phone. A page's pixels are its own size (96 to the inch) times a scale; a PDF page is the
 * page's real size, drawn at the format's resolution.
 */
final class CraftExport {
    private CraftExport() { }

    /** A page's size in pixels at a scale, never more than Export's longest side. */
    static int[] pixelSize(WidgetDesign d, float scale) {
        float w = d.widthPx() * scale, h = d.heightPx() * scale;
        float s = Math.min(1f, Export.MAX_SIDE / Math.max(w, h));
        return new int[] {Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s))};
    }

    /** One page drawn w × h; on white unless it may be see-through. */
    static Bitmap render(Context c, WidgetDesign d, int page, int w, int h, boolean clear) {
        int was = d.current;
        d.showPage(page);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        if (!clear && !d.widget) cv.drawColor(0xFFFFFFFF);
        d.draw(c, cv, w, h, true);
        d.showPage(was);
        if (!clear && d.widget) {
            // A widget's corners are round: on white for a picture without see-through.
            Bitmap white = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas wc = new Canvas(white);
            wc.drawColor(0xFFFFFFFF);
            wc.drawBitmap(b, 0, 0, null);
            b.recycle();
            return white;
        }
        return b;
    }

    private static List<Export.Page> pages(Context c, WidgetDesign d, List<Integer> which, boolean clear) {
        ArrayList<Export.Page> out = new ArrayList<>();
        for (int i : which) {
            final int page = i;
            out.add(new Export.Page() {
                public float widthPt() { return d.widthPx() * 0.75f; }
                public float heightPt() { return d.heightPx() * 0.75f; }
                public Bitmap render(int w, int h) { return CraftExport.render(c, d, page, w, h, clear); }
            });
        }
        return out;
    }

    private static void picture(Context c, WidgetDesign d, Export.Format f, int page, float scale, boolean clear, OutputStream out) throws IOException {
        int[] px = pixelSize(d, scale);
        Bitmap b = render(c, d, page, px[0], px[1], clear && f == Export.Format.PNG);
        boolean ok = b.compress(f == Export.Format.PNG ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, f == Export.Format.PNG ? 100 : 92, out);
        b.recycle();
        out.flush();
        if (!ok) throw new IOException("the picture could not be made");
    }

    /** One file: a PDF of the pages, or a picture of the first. */
    static void write(Context c, WidgetDesign d, Export.Format f, List<Integer> which, float scale, boolean clear, OutputStream raw) throws IOException {
        if (which.isEmpty()) throw new IOException("no pages");
        BufferedOutputStream out = new BufferedOutputStream(raw, 1 << 16);
        if (f.picture()) picture(c, d, f, which.get(0), scale, clear, out);
        else Export.write(f, pages(c, d, which, false), out, d.name, null);
        out.flush();
    }

    /** Files in a folder of Voyager's own, for sharing: one PDF, or a picture a page. */
    static List<File> toFolder(Context c, WidgetDesign d, Export.Format f, List<Integer> which, float scale, boolean clear, File folder, String name) throws IOException {
        folder.mkdirs();
        File[] old = folder.listFiles();
        if (old != null) for (File o : old) o.delete();
        ArrayList<File> out = new ArrayList<>();
        if (!f.picture() || which.size() == 1) {
            File file = new File(folder, name + "." + f.extension);
            try (FileOutputStream o = new FileOutputStream(file)) {
                write(c, d, f, which, scale, clear, o);
            }
            out.add(file);
            return out;
        }
        for (int i = 0; i < which.size(); i++) {
            File file = new File(folder, name + " " + (which.get(i) + 1) + "." + f.extension);
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(file))) {
                picture(c, d, f, which.get(i), scale, clear, o);
            }
            out.add(file);
        }
        return out;
    }

    /** A picture a page, "name 1.png" and on, into a folder the person chose. */
    static void toTree(Context c, WidgetDesign d, Export.Format f, List<Integer> which, float scale, boolean clear, Uri tree, String name) throws IOException {
        ContentResolver r = c.getContentResolver();
        Uri folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        for (int page : which) {
            Uri file = DocumentsContract.createDocument(r, folder, f.mime, name + " " + (page + 1) + "." + f.extension);
            if (file == null) throw new IOException("could not make a file in that folder");
            try (OutputStream o = r.openOutputStream(file)) {
                if (o == null) throw new IOException("could not write to that folder");
                picture(c, d, f, page, scale, clear, new BufferedOutputStream(o));
            }
        }
    }
}
