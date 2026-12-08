package app.voyager;

import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * PDF tools: open one or more PDFs, then arrange their order (select, turn, move, copy, delete,
 * undo) and save: one PDF (merge, reorder), several (split), a smaller one (compress) or
 * pictures. Pages are copied as they are, so text stays text (PdfFile and PdfBuild).
 */
public class PdfToolsActivity extends GlassActivity {
    private static final int PICK = 1, SAVE = 2, SAVE_FOLDER = 3;

    /** An opened PDF: its objects for saving and a renderer for thumbnails and pictures. */
    static final class Source {
        Uri uri;
        String name = "Document";
        PdfFile file;
        String problem;
        ParcelFileDescriptor fd;
        PdfRenderer renderer;
        /** Page sizes as shown, in points. */
        float[][] sizes;
    }

    /** One page in the new arrangement. */
    static final class Entry {
        final Source src;
        final int page;
        int turn;
        boolean selected;
        Entry(Source src, int page) {
            this.src = src;
            this.page = page;
        }
        Entry copy() {
            Entry e = new Entry(src, page);
            e.turn = turn;
            e.selected = selected;
            return e;
        }
        float[] shown() {
            float[] s = src.sizes != null && page < src.sizes.length ? src.sizes[page] : new float[] {612, 792};
            return turn % 180 == 0 ? s : new float[] {s[1], s[0]};
        }
    }

    final ArrayList<Source> sources = new ArrayList<>();
    final ArrayList<Entry> order = new ArrayList<>();
    private final ArrayDeque<ArrayList<Entry>> undo = new ArrayDeque<>();
    private final java.util.HashMap<String, Bitmap> thumbs = new java.util.HashMap<>();
    private LinearLayout grid, actions;
    private ScrollView scroll;
    private View empty, bottom;
    boolean busy;
    /** What the file or folder picker is choosing a place for. */
    private Runnable pendingSave;
    private Uri chosen;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xFF15151A, 0xFF050506, 0xFF1A1416}));

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setPadding(Ui.dp(16), Ui.dp(100), Ui.dp(16), Ui.dp(200));
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, match());

        empty = emptyState("OPEN PDFS", GlyphIcon.OPEN, this::pick);
        topBar(circle(GlyphIcon.BACK, 0.5f, this::onBack), circle(GlyphIcon.SAVE, 0.44f, this::openSave), null);
        title.setText("PDF tools");
        subtitle.setText("Merge, split, arrange and compress");

        FrameLayout capsule = new FrameLayout(this);
        capsule.setBackground(new Ui.Glass(Ui.dp(28), Ui.GLASS));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setFillViewport(true);
        actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(8), Ui.dp(8));
        hs.addView(actions, new FrameLayout.LayoutParams(-1, -2));
        capsule.addView(hs, match());
        bottom = capsule;
        FrameLayout.LayoutParams bp = at(-1, -2, Gravity.BOTTOM);
        bp.leftMargin = bp.rightMargin = Ui.dp(16);
        bp.bottomMargin = Ui.dp(28);
        root.addView(bottom, bp);

        finishLayout();
        update();
        ArrayList<Uri> given = Recents.uris(getIntent());
        if (!given.isEmpty()) add(given);
    }

    // ---------------------------------------------------------------- opening

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if (request == PICK) {
            ArrayList<Uri> picked = Recents.uris(data);
            if (picked.isEmpty() && data.getData() != null) picked.add(data.getData());
            add(picked);
        } else if ((request == SAVE || request == SAVE_FOLDER) && data.getData() != null && pendingSave != null) {
            chosen = data.getData();
            pendingSave.run();
            pendingSave = null;
        }
    }

    /** Opens PDFs and adds all their order at the end (that is merging). */
    void add(List<Uri> uris) {
        if (uris.isEmpty()) return;
        busy = true;
        subtitle.setText("Opening…");
        worker.execute(() -> {
            ArrayList<Source> opened = new ArrayList<>();
            ArrayList<String> refused = new ArrayList<>();
            for (Uri u : uris) {
                Source s = new Source();
                s.uri = u;
                s.name = displayName(u);
                try (InputStream in = getContentResolver().openInputStream(u)) {
                    if (in == null) throw new IOException("could not read the file");
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[1 << 16];
                    for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                    s.file = new PdfFile(b.toByteArray());
                } catch (PdfFile.Protected p) {
                    refused.add(s.name + ": password-protected");
                    continue;
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    Ui.warn("Can't rewrite " + u, e instanceof Exception ? (Exception) e : new IOException(e.toString()));
                    s.problem = e.getMessage() == null ? "damaged" : e.getMessage();
                }
                try {
                    s.fd = getContentResolver().openFileDescriptor(u, "r");
                    s.renderer = new PdfRenderer(s.fd);
                } catch (Exception | LinkageError e) {
                    Ui.warn("No preview for " + u, e instanceof Exception ? (Exception) e : new IOException(e.toString()));
                }
                int count = s.renderer != null ? s.renderer.getPageCount() : s.file != null ? s.file.pageCount() : 0;
                if (count == 0) {
                    refused.add(s.name + ": " + (s.problem != null ? s.problem : "no pages"));
                    close(s);
                    continue;
                }
                s.sizes = new float[count][];
                for (int i = 0; i < count; i++) s.sizes[i] = size(s, i);
                opened.add(s);
            }
            handler.post(() -> {
                busy = false;
                if (!opened.isEmpty()) snapshot();
                for (Source s : opened) {
                    sources.add(s);
                    for (int i = 0; i < s.sizes.length; i++) order.add(new Entry(s, i));
                    Recents.add(this, Recents.PDF, s.name, s.uri);
                }
                if (!refused.isEmpty()) show("Not opened: " + android.text.TextUtils.join("; ", refused));
                else for (Source s : opened) if (s.problem != null) show(s.name + " can only be saved as pictures (" + s.problem + ")");
                update();
                renderThumbs();
            });
        });
    }

    /** A page's size as shown, in points, from the PDF itself or else from the renderer. */
    private static float[] size(Source s, int i) {
        try {
            if (s.file != null && i < s.file.pageCount()) {
                PdfFile.Page p = s.file.pages.get(i);
                float[] b = s.file.box(p);
                float w = b[2] - b[0], h = b[3] - b[1];
                return p.rotate % 180 == 0 ? new float[] {w, h} : new float[] {h, w};
            }
            if (s.renderer != null) {
                PdfRenderer.Page p = s.renderer.openPage(i);
                float[] r = {p.getWidth(), p.getHeight()};
                p.close();
                return r;
            }
        } catch (Exception e) {
            Ui.warn("No size for page " + i, e);
        }
        return new float[] {612, 792};
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0).replaceAll("(?i)\\.pdf$", "");
        } catch (Exception e) {
            Ui.warn("No file name for " + u, e);
        }
        String last = u.getLastPathSegment();
        return last == null ? "Document" : last.substring(last.lastIndexOf('/') + 1).replaceAll("(?i)\\.pdf$", "");
    }

    private static void close(Source s) {
        try {
            if (s.renderer != null) s.renderer.close();
            if (s.fd != null) s.fd.close();
        } catch (Exception e) {
            Ui.warn("Could not close a PDF", e);
        }
    }

    private static String key(Source s, int page) { return System.identityHashCode(s) + ":" + page; }

    /** Draws small pictures of the order, one at a time, on the worker. */
    private void renderThumbs() {
        final ArrayList<Entry> todo = new ArrayList<>(order);
        worker.execute(() -> {
            int width = Ui.dp(110);
            for (Entry e : todo) {
                String k = key(e.src, e.page);
                if (thumbs.containsKey(k) || e.src.renderer == null) continue;
                try {
                    PdfRenderer.Page p = e.src.renderer.openPage(e.page);
                    int w = width, h = Math.max(1, Math.round(width * p.getHeight() / (float) p.getWidth()));
                    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    b.eraseColor(0xFFFFFFFF);
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    p.close();
                    Bitmap small = b.copy(Bitmap.Config.RGB_565, false);
                    b.recycle();
                    handler.post(() -> {
                        thumbs.put(k, small);
                        refreshThumb(e.src, e.page);
                    });
                } catch (Exception | OutOfMemoryError x) {
                    Ui.warn("No thumbnail for page " + e.page, x instanceof Exception ? (Exception) x : new IOException(x.toString()));
                }
            }
        });
    }

    // ---------------------------------------------------------------- the grid

    private void update() {
        boolean none = order.isEmpty();
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        scroll.setVisibility(none ? View.GONE : View.VISIBLE);
        bottom.setVisibility(none ? View.GONE : View.VISIBLE);
        int sel = selectedCount();
        if (!none) {
            title.setText(sources.size() == 1 ? sources.get(0).name : sources.size() + " PDFs");
            subtitle.setText(order.size() + (order.size() == 1 ? " page" : " pages") + (sel > 0 ? " · " + sel + " selected" : ""));
        } else {
            title.setText("PDF tools");
            subtitle.setText("Merge, split, arrange and compress");
        }
        buildGrid();
        buildActions();
    }

    int selectedCount() {
        int n = 0;
        for (Entry e : order) if (e.selected) n++;
        return n;
    }

    private void buildGrid() {
        grid.removeAllViews();
        int width = getResources().getDisplayMetrics().widthPixels - Ui.dp(32);
        int columns = Math.max(3, width / Ui.dp(118));
        int gap = Ui.dp(10), cell = (width - gap * (columns - 1)) / columns;
        LinearLayout row = null;
        for (int i = 0; i < order.size(); i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setGravity(Gravity.BOTTOM);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rp.topMargin = Ui.dp(14);
                grid.addView(row, rp);
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(cell, -2);
            if (i % columns > 0) p.leftMargin = gap;
            row.addView(tile(order.get(i), i, cell), p);
        }
    }

    /** A page: its picture in its shape (turned as it will be saved), its number, and a tick when selected. */
    private View tile(Entry e, int index, int cell) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        float[] s = e.shown();
        int boxH = Math.round(cell * 1.3f);
        int w = cell, h = Math.round(cell * s[1] / s[0]);
        if (h > boxH) {
            h = boxH;
            w = Math.round(boxH * s[0] / s[1]);
        }
        FrameLayout holder = new FrameLayout(this);
        ImageView pic = new ImageView(this);
        pic.setScaleType(ImageView.ScaleType.FIT_XY);
        pic.setBackgroundColor(0xFFFFFFFF);
        pic.setTag(e);
        Bitmap b = thumbs.get(key(e.src, e.page));
        if (b != null) pic.setImageBitmap(turned(b, e.turn));
        holder.addView(pic, new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        if (e.selected) {
            GradientDrawable rim = new GradientDrawable();
            rim.setStroke(Ui.dp(3), Ui.RED);
            View r = new View(this);
            r.setBackground(rim);
            holder.addView(r, new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
            GlyphIcon tick = new GlyphIcon(this, GlyphIcon.CHECK, true, 0.5f);
            FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(Ui.dp(28), Ui.dp(28), Gravity.TOP | Gravity.END);
            tp.topMargin = tp.rightMargin = Ui.dp(4);
            holder.addView(tick, tp);
        }
        t.addView(holder, new LinearLayout.LayoutParams(cell, boxH));
        TextView n = text(12, e.selected ? Ui.WHITE : 0x99FFFFFF, e.selected);
        n.setText(String.valueOf(index + 1) + (sources.size() > 1 ? " · " + shortName(e.src.name) : ""));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.topMargin = Ui.dp(4);
        t.addView(n, np);
        t.setContentDescription("Page " + (index + 1) + (e.selected ? ", selected" : ""));
        Ui.pressable(t, 0.94f, () -> {
            e.selected = !e.selected;
            update();
        });
        return t;
    }

    private static String shortName(String s) { return s.length() > 10 ? s.substring(0, 9) + "…" : s; }

    private static Bitmap turned(Bitmap b, int turn) {
        if (turn % 360 == 0) return b;
        Matrix m = new Matrix();
        m.setRotate(turn);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    private void refreshThumb(Source s, int page) {
        Bitmap b = thumbs.get(key(s, page));
        if (b == null) return;
        refreshIn(grid, s, page, b);
    }

    private void refreshIn(View v, Source s, int page, Bitmap b) {
        if (v instanceof ImageView && v.getTag() instanceof Entry) {
            Entry e = (Entry) v.getTag();
            if (e.src == s && e.page == page) ((ImageView) v).setImageBitmap(turned(b, e.turn));
        } else if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) refreshIn(g.getChildAt(i), s, page, b);
        }
    }

    // ---------------------------------------------------------------- page actions

    private void buildActions() {
        actions.removeAllViews();
        if (order.isEmpty()) return;
        boolean any = selectedCount() > 0;
        String scope = any ? "" : " ALL";
        chip("ADD PDF", this::pick);
        chip(any && selectedCount() == order.size() ? "NONE" : "SELECT ALL", () -> {
            boolean all = selectedCount() == order.size();
            for (Entry e : order) e.selected = !all;
            update();
        });
        chip("TURN L" + scope, () -> turn(-90));
        chip("TURN R" + scope, () -> turn(90));
        if (any) {
            chip("EARLIER", () -> move(-1));
            chip("LATER", () -> move(1));
            chip("FIRST", () -> moveToEnd(true));
            chip("LAST", () -> moveToEnd(false));
            chip("COPY", this::duplicate);
            chip("DELETE", this::delete);
        }
        chip("UNDO", this::undo).setAlpha(undo.isEmpty() ? 0.4f : 1f);
    }

    private View chip(String label, Runnable action) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(new Ui.Glass(-1, Ui.GLASS));
        DotText t = new DotText(this, Ui.dp(2.2f), Ui.WHITE, false);
        t.setText(label);
        f.addView(t, at(-2, -2, Gravity.CENTER));
        f.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
        f.setContentDescription(label.toLowerCase(Locale.ROOT));
        Ui.pressable(f, 0.9f, action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, Ui.dp(44));
        p.leftMargin = p.rightMargin = Ui.dp(4);
        actions.addView(f, p);
        return f;
    }

    private void snapshot() {
        ArrayList<Entry> copy = new ArrayList<>();
        for (Entry e : order) copy.add(e.copy());
        undo.push(copy);
        if (undo.size() > 50) undo.removeLast();
    }

    void undo() {
        if (undo.isEmpty()) return;
        order.clear();
        order.addAll(undo.pop());
        update();
    }

    /** Turns the selected order, or all when none is selected. */
    void turn(int degrees) {
        snapshot();
        boolean any = selectedCount() > 0;
        for (Entry e : order) if (!any || e.selected) e.turn = ((e.turn + degrees) % 360 + 360) % 360;
        update();
    }

    void delete() {
        if (selectedCount() == 0) return;
        if (selectedCount() == order.size()) {
            show("Keep at least one page");
            return;
        }
        snapshot();
        order.removeIf(e -> e.selected);
        update();
    }

    void duplicate() {
        snapshot();
        ArrayList<Entry> out = new ArrayList<>();
        for (Entry e : order) {
            out.add(e);
            if (e.selected) {
                Entry c = e.copy();
                c.selected = false;
                out.add(c);
            }
        }
        order.clear();
        order.addAll(out);
        update();
    }

    /** Moves each selected page one place earlier or later, keeping their order. */
    void move(int by) {
        snapshot();
        if (by < 0) {
            for (int i = 1; i < order.size(); i++) if (order.get(i).selected && !order.get(i - 1).selected) java.util.Collections.swap(order, i, i - 1);
        } else {
            for (int i = order.size() - 2; i >= 0; i--) if (order.get(i).selected && !order.get(i + 1).selected) java.util.Collections.swap(order, i, i + 1);
        }
        update();
    }

    void moveToEnd(boolean first) {
        snapshot();
        ArrayList<Entry> sel = new ArrayList<>(), rest = new ArrayList<>();
        for (Entry e : order) (e.selected ? sel : rest).add(e);
        order.clear();
        if (first) {
            order.addAll(sel);
            order.addAll(rest);
        } else {
            order.addAll(rest);
            order.addAll(sel);
        }
        update();
    }

    // ---------------------------------------------------------------- saving

    private void openSave() {
        if (order.isEmpty()) {
            pick();
            return;
        }
        if (busy) return;
        openSheet(new Page("SAVE", list -> {
            int sel = selectedCount();
            row(list, "Save as PDF", order.size() + " pages in this order", () -> {
                closeSheet();
                saveOne(new ArrayList<>(order), null, baseName() + ".pdf");
            });
            if (sel > 0 && sel < order.size()) row(list, "Save selected pages", sel + (sel == 1 ? " page" : " pages"), () -> {
                closeSheet();
                ArrayList<Entry> chosenPages = new ArrayList<>();
                for (Entry e : order) if (e.selected) chosenPages.add(e);
                saveOne(chosenPages, null, baseName() + " (pages).pdf");
            });
            row(list, "Split", "Several PDFs, into a folder", () -> push(new Page("SPLIT", l -> {
                for (int n : new int[] {1, 2, 5, 10}) {
                    if (n > 1 && n >= order.size()) continue;
                    row(l, n == 1 ? "Every page on its own" : "Every " + n + " pages", files(n) + " files", () -> {
                        closeSheet();
                        split(n);
                    });
                }
                if (sel > 0 && sel < order.size()) row(l, "At the selected pages", "A new file starts at each", () -> {
                    closeSheet();
                    splitAtSelected();
                });
            })));
            row(list, "Compress", "Smaller pictures, same text", () -> push(new Page("COMPRESS", l -> {
                for (int i = 0; i < PdfBuild.SQUEEZES.length; i++) {
                    final PdfBuild.Squeeze q = PdfBuild.SQUEEZES[i];
                    row(l, PdfBuild.SQUEEZE_NAMES[i], "Pictures up to " + q.longest + " px", () -> {
                        closeSheet();
                        saveOne(new ArrayList<>(order), q, baseName() + " (compressed).pdf");
                    });
                }
            })));
            row(list, "Save as pictures", "JPG or PNG, one per page", () -> push(new Page("PICTURES", l -> {
                for (Export.Format f : new Export.Format[] {Export.Format.JPG, Export.Format.PNG}) {
                    for (int dpi : new int[] {150, 300}) {
                        row(l, f.label + " · " + dpi + " dpi", dpi == 300 ? "Sharp, for printing" : "For screens", () -> {
                            closeSheet();
                            savePictures(f, dpi);
                        });
                    }
                }
            })));
            action(list, "Make a PDF from pictures", () -> {
                closeSheet();
                startActivity(new Intent(this, PdfMakerActivity.class));
            });
        }));
    }

    private int files(int every) { return (order.size() + every - 1) / every; }

    private String baseName() {
        return sources.size() == 1 ? sources.get(0).name + " (edited)" : "Merged " + new java.text.SimpleDateFormat("yyyy-MM-dd HHmm", Locale.ROOT).format(new java.util.Date());
    }

    /** Asks where to save one file, then writes it. */
    private void saveOne(ArrayList<Entry> chosenPages, PdfBuild.Squeeze squeeze, String fileName) {
        if (!rewritable(chosenPages)) return;
        pendingSave = () -> writeFiles(java.util.Collections.singletonList(chosenPages), squeeze, chosen, false);
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, fileName);
        startActivityForResult(i, SAVE);
    }

    void split(int every) {
        ArrayList<List<Entry>> groups = new ArrayList<>();
        for (int i = 0; i < order.size(); i += every) groups.add(new ArrayList<>(order.subList(i, Math.min(order.size(), i + every))));
        askFolder(groups);
    }

    void splitAtSelected() {
        ArrayList<List<Entry>> groups = new ArrayList<>();
        ArrayList<Entry> cur = new ArrayList<>();
        for (Entry e : order) {
            if (e.selected && !cur.isEmpty()) {
                groups.add(cur);
                cur = new ArrayList<>();
            }
            cur.add(e);
        }
        if (!cur.isEmpty()) groups.add(cur);
        askFolder(groups);
    }

    private void askFolder(List<List<Entry>> groups) {
        if (!rewritable(order)) return;
        pendingSave = () -> writeFiles(groups, null, chosen, true);
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), SAVE_FOLDER);
    }

    private boolean rewritable(List<Entry> list) {
        for (Entry e : list) {
            if (e.src.file == null) {
                show(e.src.name + " can't be rewritten (" + e.src.problem + "). Use Save as pictures instead.");
                return false;
            }
        }
        return true;
    }

    static List<PdfBuild.Part> parts(List<Entry> list) {
        ArrayList<PdfBuild.Part> parts = new ArrayList<>();
        for (Entry e : list) parts.add(new PdfBuild.Part(e.src.file, e.page, e.turn));
        return parts;
    }

    /** Writes each group as a PDF: one file, or several into a folder named "name 1.pdf"… */
    void writeFiles(List<? extends List<Entry>> groups, PdfBuild.Squeeze squeeze, Uri target, boolean folder) {
        busy = true;
        final String name = baseName().replace(" (edited)", "");
        worker.execute(() -> {
            String error = null;
            long bytes = 0;
            ArrayList<Uri> made = new ArrayList<>();
            try {
                Uri dir = folder ? DocumentsContract.buildDocumentUriUsingTree(target, DocumentsContract.getTreeDocumentId(target)) : null;
                for (int g = 0; g < groups.size(); g++) {
                    final int shown = g + 1;
                    handler.post(() -> subtitle.setText("Saving " + (groups.size() > 1 ? "file " + shown + " of " + groups.size() : "") + "…"));
                    Uri file = folder ? DocumentsContract.createDocument(getContentResolver(), dir, "application/pdf", name + " " + (g + 1) + ".pdf") : target;
                    if (file == null) throw new IOException("Could not make a file in that folder");
                    try (OutputStream raw = getContentResolver().openOutputStream(file, "wt")) {
                        if (raw == null) throw new IOException("Could not write the file");
                        java.io.BufferedOutputStream out = new java.io.BufferedOutputStream(raw, 1 << 16);
                        PdfBuild.write(parts(groups.get(g)), out, name, squeeze, (done, total) -> handler.post(() -> subtitle.setText("Page " + done + " of " + total + "…")));
                        out.flush();
                    }
                    made.add(file);
                }
                if (!folder) bytes = sizeOf(target);
            } catch (Exception | OutOfMemoryError e) {
                Ui.warn("Could not save", e instanceof Exception ? (Exception) e : new IOException(e.toString()));
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final String failed = error;
            final long size = bytes;
            handler.post(() -> {
                busy = false;
                update();
                if (failed != null) {
                    show("Could not save: " + failed);
                    return;
                }
                if (folder) {
                    show("Saved " + made.size() + " PDFs");
                    return;
                }
                Recents.add(this, Recents.PDF, displayName(target), target);
                long before = 0;
                for (Source s : sources) if (s.file != null) before += s.file.bytes.length;
                openSheet(done(target, size, squeeze != null ? before : 0));
            });
        });
    }

    private long sizeOf(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Exception e) {
            Ui.warn("No file size for " + u, e);
        }
        return 0;
    }

    static String bytes(long b) {
        return b < 1 << 20 ? Math.max(1, b >> 10) + " KB" : String.format(Locale.ROOT, "%.1f MB", b / 1048576f);
    }

    private Page done(Uri file, long size, long before) {
        return new Page("SAVED", list -> {
            LinearLayout info = rowShell(list);
            info.addView(label(displayName(file), Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
            info.addView(label(size <= 0 ? "" : before > 0 ? bytes(before) + " → " + bytes(size) : bytes(size), 0x99FFFFFF));
            action(list, "Open", () -> {
                closeSheet();
                startActivity(new Intent(this, PdfActivity.class).setData(file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            });
            action(list, "Share", () -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("application/pdf")
                    .putExtra(Intent.EXTRA_STREAM, file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share PDF")));
            action(list, "Done", this::closeSheet);
        });
    }

    /** Each page drawn as a picture: one file when there is one page, else one per page in a folder. */
    void savePictures(Export.Format f, int dpi) {
        for (Entry e : order) {
            if (e.src.renderer == null) {
                show("Pictures need the page preview, which isn't available for " + e.src.name);
                return;
            }
        }
        final Export.Format format = f == Export.Format.JPG ? Export.Format.JPG : Export.Format.PNG;
        final ArrayList<Entry> list = new ArrayList<>(order);
        boolean one = list.size() == 1;
        pendingSave = () -> {
            busy = true;
            worker.execute(() -> {
                String error = null;
                try {
                    ArrayList<Export.Page> out = new ArrayList<>();
                    for (Entry e : list) out.add(picturePage(e, dpi));
                    Export.Progress progress = (d, t) -> handler.post(() -> subtitle.setText("Picture " + d + " of " + t + "…"));
                    if (one) {
                        try (OutputStream o = getContentResolver().openOutputStream(chosen, "wt")) {
                            if (o == null) throw new IOException("Could not write the file");
                            Export.write(format, out, o, baseName(), progress);
                        }
                    } else {
                        Export.writePictures(format, out, getContentResolver(), chosen, baseName().replace(" (edited)", ""), progress);
                    }
                } catch (Exception | OutOfMemoryError x) {
                    Ui.warn("Could not save pictures", x instanceof Exception ? (Exception) x : new IOException(x.toString()));
                    error = x.getMessage() == null ? x.getClass().getSimpleName() : x.getMessage();
                }
                final String failed = error;
                handler.post(() -> {
                    busy = false;
                    update();
                    show(failed != null ? "Could not save: " + failed : one ? "Saved the picture" : "Saved " + list.size() + " pictures");
                });
            });
        };
        if (one) {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(format.mime);
            i.putExtra(Intent.EXTRA_TITLE, baseName() + "." + format.extension);
            startActivityForResult(i, SAVE);
        } else {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), SAVE_FOLDER);
        }
    }

    /** A page for Export at a resolution: the PDF page drawn by Android's renderer, then turned. */
    private Export.Page picturePage(Entry e, int dpi) {
        final float[] s = e.shown();
        return new Export.Page() {
            public float widthPt() { return s[0]; }
            public float heightPt() { return s[1]; }
            public Bitmap render(int w, int h) throws IOException {
                boolean side = e.turn % 180 != 0;
                int rw = side ? h : w, rh = side ? w : h;
                Bitmap b = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888);
                b.eraseColor(0xFFFFFFFF);
                PdfRenderer.Page p = e.src.renderer.openPage(e.page);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                p.close();
                if (e.turn == 0) return b;
                Bitmap t = turned(b, e.turn);
                b.recycle();
                return t;
            }
        };
    }

    // ---------------------------------------------------------------- leaving

    @Override
    protected void onBack() {
        if (!order.isEmpty() && pagesEmpty() && !undo.isEmpty() && !busy) {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Leave without saving?")
                    .setMessage("The page changes here are not saved. Your PDFs themselves are not changed.")
                    .setPositiveButton("Leave", (d, w) -> finish())
                    .setNegativeButton("Stay", null)
                    .show();
            return;
        }
        super.onBack();
    }

    private boolean pagesEmpty() { return super.pages.isEmpty(); }

    @Override
    protected boolean onKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || order.isEmpty()) return false;
        boolean ctrl = e.isCtrlPressed();
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_Z: if (ctrl) { undo(); return true; } return false;
            case KeyEvent.KEYCODE_S: if (ctrl) { openSave(); return true; } return false;
            case KeyEvent.KEYCODE_A: if (ctrl) { for (Entry x : order) x.selected = true; update(); return true; } return false;
            case KeyEvent.KEYCODE_R: turn(e.isShiftPressed() ? -90 : 90); return true;
            case KeyEvent.KEYCODE_FORWARD_DEL: case KeyEvent.KEYCODE_DEL: delete(); return true;
            default: return false;
        }
    }

    @Override
    protected void onDestroy() {
        worker.execute(() -> {
            for (Source s : sources) close(s);
        });
        super.onDestroy();
    }
}
