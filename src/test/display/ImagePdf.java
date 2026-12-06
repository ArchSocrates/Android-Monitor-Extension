package test.display;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Writes a PDF of JPEG pictures, one or more per page, a page at a time. The JPEG bytes go
 * into the file as they are (DCTDecode), so photos stay small, unlike Android's PdfDocument.
 */
final class ImagePdf {
    private final OutputStream out;
    private long position;
    /** File offset of each object, by object number - 1. Objects 1 and 2 are written last. */
    private final ArrayList<Long> offsets = new ArrayList<>();
    private final ArrayList<Integer> pages = new ArrayList<>();

    ImagePdf(OutputStream out) throws IOException {
        this.out = out;
        offsets.add(0L);
        offsets.add(0L);
        write("%PDF-1.4\n%âãÏÓ\n".getBytes(StandardCharsets.ISO_8859_1));
    }

    private void write(byte[] b) throws IOException {
        out.write(b);
        position += b.length;
    }

    private void write(String s) throws IOException { write(s.getBytes(StandardCharsets.ISO_8859_1)); }

    private int begin() throws IOException {
        offsets.add(position);
        int n = offsets.size();
        write(n + " 0 obj\n");
        return n;
    }

    private void begin(int n) throws IOException {
        offsets.set(n - 1, position);
        write(n + " 0 obj\n");
    }

    private static String num(float f) {
        String s = String.format(Locale.ROOT, "%.3f", f);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    /**
     * Adds a page with one picture. Sizes are in points (1/72 inch), with y measured from the
     * top of the page as on screen.
     */
    void addPage(float pageWidth, float pageHeight, byte[] jpeg, int pixelsWide, int pixelsHigh,
            float x, float y, float width, float height) throws IOException {
        int image = begin();
        write("<< /Type /XObject /Subtype /Image /Width " + pixelsWide + " /Height " + pixelsHigh
                + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length " + jpeg.length + " >>\nstream\n");
        write(jpeg);
        write("\nendstream\nendobj\n");

        String draw = "q " + num(width) + " 0 0 " + num(height) + " " + num(x) + " " + num(pageHeight - y - height)
                + " cm /Im0 Do Q\n";
        byte[] content = draw.getBytes(StandardCharsets.ISO_8859_1);
        int contents = begin();
        write("<< /Length " + content.length + " >>\nstream\n");
        write(content);
        write("endstream\nendobj\n");

        int page = begin();
        write("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + num(pageWidth) + " " + num(pageHeight) + "] /Resources << /XObject << /Im0 "
                + image + " 0 R >> /ProcSet [/PDF /ImageC] >> /Contents " + contents + " 0 R >>\nendobj\n");
        pages.add(page);
    }

    int pageCount() { return pages.size(); }

    void finish(String title) throws IOException {
        begin(2);
        StringBuilder kids = new StringBuilder();
        for (int p : pages) kids.append(p).append(" 0 R ");
        write("<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>\nendobj\n");
        begin(1);
        write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        int info = begin();
        write("<< /Title " + pdfString(title) + " /Producer (Display) >>\nendobj\n");
        long xref = position;
        StringBuilder x = new StringBuilder("xref\n0 " + (offsets.size() + 1) + "\n0000000000 65535 f \n");
        for (long o : offsets) x.append(String.format(Locale.ROOT, "%010d 00000 n \n", o));
        x.append("trailer\n<< /Size ").append(offsets.size() + 1).append(" /Root 1 0 R /Info ").append(info)
                .append(" 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        write(x.toString());
        out.flush();
    }

    /** A title as UTF-16 so any language shows in the viewer's title bar. */
    private static String pdfString(String s) {
        StringBuilder b = new StringBuilder("<FEFF");
        for (char c : s.toCharArray()) b.append(String.format(Locale.ROOT, "%04X", (int) c));
        return b.append('>').toString();
    }

    // ---------------------------------------------------------------- page layout

    /** Paper sizes in inches, portrait. Short and Long are the Philippine bond paper names. */
    static final String[] PAPER_NAMES = {"Fit to image", "Short (8.5\" × 11\")", "Long (8.5\" × 13\")", "A4 (21 × 29.7 cm)",
            "Legal (8.5\" × 14\")", "A5 (14.8 × 21 cm)", "B5 (17.6 × 25 cm)"};
    static final float[][] PAPERS = {null, {8.5f, 11f}, {8.5f, 13f}, {8.27f, 11.69f}, {8.5f, 14f}, {5.83f, 8.27f}, {6.93f, 9.84f}};

    /**
     * Where a picture goes on a page, in the page's units: {x, y, width, height}. "fill" covers
     * the area inside the margins and leaves the overflow to be cropped by the caller.
     */
    static float[] place(float pageW, float pageH, float margin, float imageW, float imageH, boolean fill) {
        float boxW = Math.max(1, pageW - 2 * margin), boxH = Math.max(1, pageH - 2 * margin);
        float s = fill ? Math.max(boxW / imageW, boxH / imageH) : Math.min(boxW / imageW, boxH / imageH);
        float w = imageW * s, h = imageH * s;
        return new float[] {(pageW - w) / 2, (pageH - h) / 2, w, h};
    }

    /** For "fill": the part of the picture (as fractions) that shows inside the margins. */
    static float[] fillCrop(float pageW, float pageH, float margin, float imageW, float imageH) {
        float boxW = Math.max(1, pageW - 2 * margin), boxH = Math.max(1, pageH - 2 * margin);
        float boxRatio = boxW / boxH, imageRatio = imageW / imageH;
        if (imageRatio > boxRatio) {
            float keep = boxRatio / imageRatio;
            return new float[] {(1 - keep) / 2, 0, (1 + keep) / 2, 1};
        }
        float keep = imageRatio / boxRatio;
        return new float[] {0, (1 - keep) / 2, 1, (1 + keep) / 2};
    }
}
