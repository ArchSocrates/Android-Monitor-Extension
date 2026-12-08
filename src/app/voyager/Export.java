package app.voyager;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Saves pages (a photo design, or Make PDF's pages) as PDF, print PDF, JPG, PNG, PowerPoint or
 * Word, all on the phone with the Android framework only. Pages are rendered one at a time, so
 * a long document never has to be in memory at once.
 */
final class Export {
    private Export() { }

    enum Format {
        PDF("PDF", "Standard quality, small file", "application/pdf", "pdf", 150, 85),
        PRINT_PDF("PDF for printing", "300 dpi, best quality", "application/pdf", "pdf", 300, 95),
        JPG("JPG", "Picture, small file", "image/jpeg", "jpg", 200, 92),
        PNG("PNG", "Picture, sharpest, keeps every pixel", "image/png", "png", 200, 100),
        PPTX("PowerPoint (.pptx)", "One slide per page", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx", 150, 90),
        DOCX("Word (.docx)", "One page per page", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx", 150, 90);

        final String label, note, mime, extension;
        /** Pixels per inch the pages are drawn at. */
        final int dpi;
        /** JPEG quality inside the file (PNG ignores it). */
        final int quality;

        Format(String label, String note, String mime, String extension, int dpi, int quality) {
            this.label = label;
            this.note = note;
            this.mime = mime;
            this.extension = extension;
            this.dpi = dpi;
            this.quality = quality;
        }

        boolean picture() { return this == JPG || this == PNG; }
    }

    /** One page: its size in points (1/72 inch) and how to draw it at a pixel size. */
    interface Page {
        float widthPt();
        float heightPt();
        /** The whole page, exactly width × height pixels, opaque. */
        Bitmap render(int width, int height) throws IOException;
    }

    interface Progress { void page(int done, int total); }

    /** No side longer than this, so a print-quality Legal page still fits in memory. */
    static final int MAX_SIDE = 4800;

    /** Pixel size for a page at a resolution, never more than MAX_SIDE on the long side. */
    static int[] pixels(Page p, int dpi) {
        float w = p.widthPt() * dpi / 72f, h = p.heightPt() * dpi / 72f;
        float s = Math.min(1f, MAX_SIDE / Math.max(w, h));
        return new int[] {Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s))};
    }

    private static byte[] encode(Bitmap b, Format f, boolean png) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, f.quality, out);
        return out.toByteArray();
    }

    /** Writes every page into one file: PDF, PowerPoint or Word, or a single JPG or PNG. */
    static void write(Format f, List<? extends Page> pages, OutputStream out, String title, Progress progress) throws IOException {
        if (pages.isEmpty()) throw new IOException("Nothing to save");
        switch (f) {
            case PDF: case PRINT_PDF: pdf(f, pages, out, title, progress); break;
            case PPTX: pptx(f, pages, out, title, progress); break;
            case DOCX: docx(f, pages, out, title, progress); break;
            default: {
                Page p = pages.get(0);
                int[] px = pixels(p, f.dpi);
                Bitmap b = p.render(px[0], px[1]);
                out.write(encode(b, f, f == Format.PNG));
                b.recycle();
                if (progress != null) progress.page(1, 1);
            }
        }
        out.flush();
    }

    /** One picture file per page, named "name 1.jpg", "name 2.jpg"… in a folder the person chose. */
    static void writePictures(Format f, List<? extends Page> pages, ContentResolver r, Uri tree, String name, Progress progress) throws IOException {
        Uri folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        for (int i = 0; i < pages.size(); i++) {
            Uri file = DocumentsContract.createDocument(r, folder, f.mime, name + " " + (i + 1) + "." + f.extension);
            if (file == null) throw new IOException("Could not make a file in that folder");
            try (OutputStream out = r.openOutputStream(file)) {
                if (out == null) throw new IOException("Could not write to that folder");
                Page p = pages.get(i);
                int[] px = pixels(p, f.dpi);
                Bitmap b = p.render(px[0], px[1]);
                out.write(encode(b, f, f == Format.PNG));
                b.recycle();
            }
            if (progress != null) progress.page(i + 1, pages.size());
        }
    }

    // ---------------------------------------------------------------- PDF

    private static void pdf(Format f, List<? extends Page> pages, OutputStream out, String title, Progress progress) throws IOException {
        ImagePdf pdf = new ImagePdf(out);
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            int[] px = pixels(p, f.dpi);
            Bitmap b = p.render(px[0], px[1]);
            byte[] jpeg = encode(b, f, false);
            pdf.addPage(p.widthPt(), p.heightPt(), jpeg, b.getWidth(), b.getHeight(), 0, 0, p.widthPt(), p.heightPt());
            b.recycle();
            if (progress != null) progress.page(i + 1, pages.size());
        }
        pdf.finish(title);
    }

    // ---------------------------------------------------------------- shared OOXML parts

    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String P = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture";
    private static final String WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        put(zip, name, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static long emu(float points) { return Math.round(points * 12700.0); }

    private static String coreProps(String title) {
        String now = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT) {{
            setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        }}.format(new java.util.Date());
        return XML + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\""
                + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"><dc:title>" + esc(title) + "</dc:title>"
                + "<dc:creator>Voyager</dc:creator><dcterms:created xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:created>"
                + "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">" + now + "</dcterms:modified></cp:coreProperties>";
    }

    // ---------------------------------------------------------------- PowerPoint

    /**
     * A presentation has one slide size, so it takes the first page's. A page of another shape
     * is fitted onto its slide, centred on white, like PowerPoint's own "Ensure fit".
     */
    private static void pptx(Format f, List<? extends Page> pages, OutputStream out, String title, Progress progress) throws IOException {
        float slideW = pages.get(0).widthPt(), slideH = pages.get(0).heightPt();
        // PowerPoint accepts slides from 1 to 56 inches on a side.
        float s = Math.min(1f, 4032f / Math.max(slideW, slideH));
        s = Math.max(s, 72f / Math.min(slideW, slideH));
        slideW *= s;
        slideH *= s;
        long cx = emu(slideW), cy = emu(slideH);
        int n = pages.size();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            StringBuilder types = new StringBuilder(XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>"
                    + "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml\"/>"
                    + "<Override PartName=\"/ppt/slideMasters/slideMaster1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml\"/>"
                    + "<Override PartName=\"/ppt/slideLayouts/slideLayout1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml\"/>"
                    + "<Override PartName=\"/ppt/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>"
                    + "<Override PartName=\"/ppt/presProps.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.presProps+xml\"/>"
                    + "<Override PartName=\"/ppt/viewProps.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.viewProps+xml\"/>"
                    + "<Override PartName=\"/ppt/tableStyles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.tableStyles+xml\"/>"
                    + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>");
            for (int i = 1; i <= n; i++) {
                types.append("<Override PartName=\"/ppt/slides/slide").append(i)
                        .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>");
            }
            put(zip, "[Content_Types].xml", types.append("</Types>").toString());
            put(zip, "_rels/.rels", XML + "<Relationships xmlns=\"" + PKG_REL + "\">"
                    + "<Relationship Id=\"rId1\" Type=\"" + REL + "/officeDocument\" Target=\"ppt/presentation.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                    + "</Relationships>");
            put(zip, "docProps/core.xml", coreProps(title));

            StringBuilder pres = new StringBuilder(XML + "<p:presentation xmlns:a=\"" + A + "\" xmlns:r=\"" + REL + "\" xmlns:p=\"" + P + "\" saveSubsetFonts=\"1\">"
                    + "<p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>");
            StringBuilder presRels = new StringBuilder(XML + "<Relationships xmlns=\"" + PKG_REL + "\">"
                    + "<Relationship Id=\"rId1\" Type=\"" + REL + "/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"" + REL + "/theme\" Target=\"theme/theme1.xml\"/>"
                    + "<Relationship Id=\"rId3\" Type=\"" + REL + "/presProps\" Target=\"presProps.xml\"/>"
                    + "<Relationship Id=\"rId4\" Type=\"" + REL + "/viewProps\" Target=\"viewProps.xml\"/>"
                    + "<Relationship Id=\"rId5\" Type=\"" + REL + "/tableStyles\" Target=\"tableStyles.xml\"/>");
            for (int i = 1; i <= n; i++) {
                pres.append("<p:sldId id=\"").append(255 + i).append("\" r:id=\"rId").append(10 + i).append("\"/>");
                presRels.append("<Relationship Id=\"rId").append(10 + i).append("\" Type=\"").append(REL)
                        .append("/slide\" Target=\"slides/slide").append(i).append(".xml\"/>");
            }
            pres.append("</p:sldIdLst><p:sldSz cx=\"").append(cx).append("\" cy=\"").append(cy).append("\"/>")
                    .append("<p:notesSz cx=\"6858000\" cy=\"9144000\"/><p:defaultTextStyle/></p:presentation>");
            put(zip, "ppt/presentation.xml", pres.toString());
            put(zip, "ppt/_rels/presentation.xml.rels", presRels.append("</Relationships>").toString());
            put(zip, "ppt/presProps.xml", XML + "<p:presentationPr xmlns:a=\"" + A + "\" xmlns:r=\"" + REL + "\" xmlns:p=\"" + P + "\"/>");
            put(zip, "ppt/viewProps.xml", XML + "<p:viewPr xmlns:a=\"" + A + "\" xmlns:r=\"" + REL + "\" xmlns:p=\"" + P + "\">"
                    + "<p:normalViewPr><p:restoredLeft sz=\"15620\"/><p:restoredTop sz=\"94660\"/></p:normalViewPr>"
                    + "<p:slideViewPr><p:cSldViewPr><p:cViewPr varScale=\"1\"><p:scale><a:sx n=\"100\" d=\"100\"/><a:sy n=\"100\" d=\"100\"/></p:scale>"
                    + "<p:origin x=\"0\" y=\"0\"/></p:cViewPr><p:guideLst/></p:cSldViewPr></p:slideViewPr><p:gridSpacing cx=\"76200\" cy=\"76200\"/></p:viewPr>");
            put(zip, "ppt/tableStyles.xml", XML + "<a:tblStyleLst xmlns:a=\"" + A + "\" def=\"{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}\"/>");
            put(zip, "ppt/theme/theme1.xml", THEME);
            String emptyTree = "<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
                    + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr></p:spTree></p:cSld>";
            put(zip, "ppt/slideMasters/slideMaster1.xml", XML + "<p:sldMaster xmlns:a=\"" + A + "\" xmlns:r=\"" + REL + "\" xmlns:p=\"" + P + "\">"
                    + emptyTree.replace("<p:cSld>", "<p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg>")
                    + "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\""
                    + " accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>"
                    + "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst>"
                    + "<p:txStyles><p:titleStyle/><p:bodyStyle/><p:otherStyle/></p:txStyles></p:sldMaster>");
            put(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", XML + "<Relationships xmlns=\"" + PKG_REL + "\">"
                    + "<Relationship Id=\"rId1\" Type=\"" + REL + "/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"" + REL + "/theme\" Target=\"../theme/theme1.xml\"/></Relationships>");
            put(zip, "ppt/slideLayouts/slideLayout1.xml", XML + "<p:sldLayout xmlns:a=\"" + A + "\" xmlns:r=\"" + REL + "\" xmlns:p=\"" + P + "\" type=\"blank\" preserve=\"1\">"
                    + emptyTree.replace("<p:cSld>", "<p:cSld name=\"Blank\">") + "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>");
            put(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", XML + "<Relationships xmlns=\"" + PKG_REL + "\">"
                    + "<Relationship Id=\"rId1\" Type=\"" + REL + "/slideMaster\" Target=\"../slideMasters/slideMaster1.xml\"/></Relationships>");

            for (int i = 1; i <= n; i++) {
                Page p = pages.get(i - 1);
                // Fit the page onto the slide, centred.
                float fit = Math.min(slideW / p.widthPt(), slideH / p.heightPt());
                float w = p.widthPt() * fit, h = p.heightPt() * fit;
                int[] px = pixels(new Sized(w, h), f.dpi);
                Bitmap b = p.render(px[0], px[1]);
                put(zip, "ppt/media/image" + i + ".jpeg", encode(b, f, false));
                b.recycle();
                put(zip, "ppt/slides/slide" + i + ".xml", XML + "<p:sld xmlns:a=\"" + A + "\" xmlns:r=\"" + REL + "\" xmlns:p=\"" + P + "\">"
                        + "<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
                        + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"
                        + "<p:pic><p:nvPicPr><p:cNvPr id=\"2\" name=\"Page " + i + "\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>"
                        + "<p:blipFill><a:blip r:embed=\"rId2\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>"
                        + "<p:spPr><a:xfrm><a:off x=\"" + emu((slideW - w) / 2) + "\" y=\"" + emu((slideH - h) / 2) + "\"/><a:ext cx=\"" + emu(w) + "\" cy=\"" + emu(h) + "\"/></a:xfrm>"
                        + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic></p:spTree></p:cSld>"
                        + "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>");
                put(zip, "ppt/slides/_rels/slide" + i + ".xml.rels", XML + "<Relationships xmlns=\"" + PKG_REL + "\">"
                        + "<Relationship Id=\"rId1\" Type=\"" + REL + "/slideLayout\" Target=\"../slideLayouts/slideLayout1.xml\"/>"
                        + "<Relationship Id=\"rId2\" Type=\"" + REL + "/image\" Target=\"../media/image" + i + ".jpeg\"/></Relationships>");
                if (progress != null) progress.page(i, n);
            }
            zip.finish();
        }
    }

    /** A size only, for working out pixels. */
    private static final class Sized implements Page {
        final float w, h;
        Sized(float w, float h) { this.w = w; this.h = h; }
        public float widthPt() { return w; }
        public float heightPt() { return h; }
        public Bitmap render(int width, int height) { throw new UnsupportedOperationException(); }
    }

    /** The standard Office theme's colours, fonts and formats, which PowerPoint requires. */
    private static final String THEME = XML + "<a:theme xmlns:a=\"" + A + "\" name=\"Office Theme\"><a:themeElements>"
            + "<a:clrScheme name=\"Office\"><a:dk1><a:sysClr val=\"windowText\" lastClr=\"000000\"/></a:dk1><a:lt1><a:sysClr val=\"window\" lastClr=\"FFFFFF\"/></a:lt1>"
            + "<a:dk2><a:srgbClr val=\"44546A\"/></a:dk2><a:lt2><a:srgbClr val=\"E7E6E6\"/></a:lt2><a:accent1><a:srgbClr val=\"4472C4\"/></a:accent1>"
            + "<a:accent2><a:srgbClr val=\"ED7D31\"/></a:accent2><a:accent3><a:srgbClr val=\"A5A5A5\"/></a:accent3><a:accent4><a:srgbClr val=\"FFC000\"/></a:accent4>"
            + "<a:accent5><a:srgbClr val=\"5B9BD5\"/></a:accent5><a:accent6><a:srgbClr val=\"70AD47\"/></a:accent6><a:hlink><a:srgbClr val=\"0563C1\"/></a:hlink>"
            + "<a:folHlink><a:srgbClr val=\"954F72\"/></a:folHlink></a:clrScheme>"
            + "<a:fontScheme name=\"Office\"><a:majorFont><a:latin typeface=\"Calibri Light\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont>"
            + "<a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>"
            + "<a:fmtScheme name=\"Office\"><a:fillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
            + "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:fillStyleLst>"
            + "<a:lnStyleLst><a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"12700\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln>"
            + "<a:ln w=\"19050\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln></a:lnStyleLst>"
            + "<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>"
            + "<a:bgFillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
            + "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme></a:themeElements>"
            + "<a:objectDefaults/><a:extraClrSchemeLst/></a:theme>";

    // ---------------------------------------------------------------- Word

    /**
     * Each page is its own Word section with that page's size and orientation and no margins,
     * holding the page as one picture. Portrait and landscape pages can follow each other.
     */
    private static void docx(Format f, List<? extends Page> pages, OutputStream out, String title, Progress progress) throws IOException {
        int n = pages.size();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            put(zip, "[Content_Types].xml", XML + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>"
                    + "</Types>");
            put(zip, "_rels/.rels", XML + "<Relationships xmlns=\"" + PKG_REL + "\">"
                    + "<Relationship Id=\"rId1\" Type=\"" + REL + "/officeDocument\" Target=\"word/document.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>"
                    + "</Relationships>");
            put(zip, "docProps/core.xml", coreProps(title));
            StringBuilder doc = new StringBuilder(XML + "<w:document xmlns:w=\"" + W + "\" xmlns:r=\"" + REL + "\" xmlns:wp=\"" + WP
                    + "\" xmlns:a=\"" + A + "\" xmlns:pic=\"" + PIC + "\"><w:body>");
            StringBuilder rels = new StringBuilder(XML + "<Relationships xmlns=\"" + PKG_REL + "\">");
            for (int i = 1; i <= n; i++) {
                Page p = pages.get(i - 1);
                // Word pages are whole twips; the picture is a hair smaller so it never spills onto a new page.
                long wTw = Math.round(p.widthPt() * 20), hTw = Math.round(p.heightPt() * 20);
                float picW = p.widthPt() - 0.5f, picH = p.heightPt() - 0.5f;
                int[] px = pixels(p, f.dpi);
                Bitmap b = p.render(px[0], px[1]);
                put(zip, "word/media/image" + i + ".jpeg", encode(b, f, false));
                b.recycle();
                rels.append("<Relationship Id=\"rIdImg").append(i).append("\" Type=\"").append(REL).append("/image\" Target=\"media/image").append(i).append(".jpeg\"/>");
                long cx = emu(picW), cy = emu(picH);
                String section = "<w:sectPr><w:pgSz w:w=\"" + wTw + "\" w:h=\"" + hTw + "\"" + (wTw > hTw ? " w:orient=\"landscape\"" : "") + "/>"
                        + "<w:pgMar w:top=\"0\" w:right=\"0\" w:bottom=\"0\" w:left=\"0\" w:header=\"0\" w:footer=\"0\" w:gutter=\"0\"/></w:sectPr>";
                doc.append("<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/>");
                // Every section but the last ends in its paragraph; the last one closes the body.
                if (i < n) doc.append(section);
                doc.append("</w:pPr><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"").append(cx).append("\" cy=\"").append(cy)
                        .append("\"/><wp:docPr id=\"").append(i).append("\" name=\"Page ").append(i).append("\"/>")
                        .append("<a:graphic><a:graphicData uri=\"").append(PIC).append("\"><pic:pic><pic:nvPicPr><pic:cNvPr id=\"").append(i)
                        .append("\" name=\"image").append(i).append(".jpeg\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdImg").append(i)
                        .append("\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx)
                        .append("\" cy=\"").append(cy).append("\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>")
                        .append("</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>");
                if (i == n) doc.append(section);
                if (progress != null) progress.page(i, n);
            }
            put(zip, "word/document.xml", doc.append("</w:body></w:document>").toString());
            put(zip, "word/_rels/document.xml.rels", rels.append("</Relationships>").toString());
            zip.finish();
        }
    }

    // ---------------------------------------------------------------- helpers for pages

    /** Draws a picture onto a white page of the given pixel size, into box (fractions of the page). */
    static Bitmap onPaper(Bitmap picture, int width, int height, RectF box) {
        Bitmap page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(page);
        c.drawColor(0xFFFFFFFF);
        RectF dst = new RectF(box.left * width, box.top * height, box.right * width, box.bottom * height);
        c.drawBitmap(picture, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        return page;
    }
}
