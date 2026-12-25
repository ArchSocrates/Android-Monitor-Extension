package app.voyager;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Makes a PDF from pictures: pick several, put them in order, rotate, crop and clean them up,
 * choose a paper size (or a page the shape of each picture), then save.
 */
public class PdfMakerActivity extends GlassActivity {
    /** Off when Send to monitor was off at the start, until Show on monitor is switched on here. */
    private boolean wantMonitor;
    private static final int PICK = 1, SAVE = 2, SAVE_FOLDER = 3;
    private static final String[] FILTERS = {"Original", "Enhance", "Grayscale", "Black & white (document)"};
    private static final String[] ORIENTATIONS = {"Auto (match each picture)", "Portrait", "Landscape"};
    private static final String[] FITS = {"Fit (whole picture)", "Fill page (crop edges)"};
    private static final String[] MARGIN_NAMES = {"None", "Small (0.25\")", "Normal (0.5\")", "Large (1\")"};
    private static final float[] MARGINS = {0, 0.25f, 0.5f, 1f};
    private static final String[] QUALITIES = {"Smaller file", "Standard", "High (for printing)"};
    private static final int[] DPI = {100, 150, 300};
    private static final int[] JPEG = {72, 85, 92};

    /** A picture and how it is edited. The crop is in fractions of the turned picture. */
    private static final class Item {
        final Uri uri;
        String name = "";
        int rotation;
        float[] crop = {0, 0, 1, 1};
        int filter;
        Bitmap source, edited, thumb;
        ImageView thumbView;
        Item(Uri uri) { this.uri = uri; }
    }

    private final ArrayList<Item> items = new ArrayList<>();
    private int index = -1;
    private SharedPreferences prefs;
    private PagePreview preview, monitorPreview;
    private LinearLayout thumbs;
    private HorizontalScrollView thumbScroll;
    private View top, row, strip, empty;
    private CropView cropper;
    private View cropLayer;
    boolean busy;
    private Item dragging;
    private final ExecutorService thumbWorker = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("pdfmaker", MODE_PRIVATE);
        wantMonitor = Ui.sendToMonitor(this);

        preview = new PagePreview(this);
        preview.setPadding(Ui.dp(40), Ui.dp(112), Ui.dp(40), Ui.dp(268));
        root.addView(preview, match());
        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (current() != null) openSheet(imagePage());
                return true;
            }
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (Math.abs(vx) > Math.abs(vy) * 1.5f) go(vx < 0 ? 1 : -1);
                return true;
            }
        });
        preview.setOnTouchListener((v, e) -> gestures.onTouchEvent(e));

        empty = emptyState("ADD PICTURES", GlyphIcon.ADD, this::pick);

        top = topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), null);
        title.setText("Make PDF");
        subtitle.setText("Add pictures to turn into a PDF");

        row = fiveRow(circle(GlyphIcon.CLEAR, 0.36f, this::remove),
                circle(GlyphIcon.ROTATE, 0.42f, () -> rotate(1)),
                labelCircle("SAVE", () -> { if (ready()) openSheet(saveAs()); }),
                circle(GlyphIcon.CROP, 0.42f, this::openCrop),
                circle(GlyphIcon.ADD, 0.4f, this::pick));
        FrameLayout.LayoutParams rp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(136);
        root.addView(row, rp);

        FrameLayout capsule = new FrameLayout(this);
        capsule.setBackground(new Ui.Glass(-1, Ui.GLASS));
        thumbScroll = new HorizontalScrollView(this);
        thumbScroll.setHorizontalScrollBarEnabled(false);
        thumbs = new LinearLayout(this);
        thumbs.setGravity(Gravity.CENTER_VERTICAL);
        thumbs.setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
        thumbs.setOnDragListener(this::onDrag);
        thumbScroll.addView(thumbs, new FrameLayout.LayoutParams(-2, -1));
        capsule.addView(thumbScroll, at(-2, -1, Gravity.CENTER));
        strip = capsule;
        FrameLayout.LayoutParams sp = at(-1, Ui.dp(88), Gravity.BOTTOM);
        sp.leftMargin = sp.rightMargin = sp.bottomMargin = Ui.dp(28);
        root.addView(strip, sp);

        finishLayout();
        updateEmpty();
        // Pictures shared to Voyager from a gallery or a file manager.
        if (state == null) addPictures(Recents.uris(getIntent()));
    }

    private Item current() { return index >= 0 && index < items.size() ? items.get(index) : null; }

    private void updateEmpty() {
        boolean none = items.isEmpty();
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        row.setVisibility(none ? View.GONE : View.VISIBLE);
        strip.setVisibility(none ? View.GONE : View.VISIBLE);
        preview.setVisibility(none ? View.INVISIBLE : View.VISIBLE);
        if (none) {
            title.setText("Make PDF");
            subtitle.setText("Add pictures to turn into a PDF");
        }
    }

    // ---------------------------------------------------------------- adding pictures

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if ((request == SAVE || request == SAVE_FOLDER) && data.getData() != null) {
            if (loaded()) write(data.getData(), request == SAVE_FOLDER);
            else show("Pictures are still opening; save again in a moment");
            return;
        }
        if (request != PICK) return;
        ArrayList<Uri> picked = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) picked.add(clip.getItemAt(i).getUri());
        } else if (data.getData() != null) {
            picked.add(data.getData());
        }
        addPictures(picked);
    }

    /** Adds pictures to the PDF: picked here, or shared to Voyager from another app. */
    private void addPictures(ArrayList<Uri> picked) {
        if (picked.isEmpty()) return;
        int first = items.size();
        for (Uri u : picked) {
            Item it = new Item(u);
            items.add(it);
            load(it);
        }
        buildThumbs();
        updateEmpty();
        select(first);
        stage();
    }

    /** Decodes a picture at screen size for editing and the preview. */
    private void load(Item it) {
        thumbWorker.execute(() -> {
            String name = name(it.uri);
            Bitmap b = decode(it.uri, 1800);
            handler.post(() -> {
                it.name = name;
                if (b == null) {
                    show("Could not open " + (name.isEmpty() ? "a picture" : name));
                    int at = items.indexOf(it);
                    if (at >= 0) {
                        items.remove(at);
                        buildThumbs();
                        updateEmpty();
                        select(Math.min(index, items.size() - 1));
                    }
                    return;
                }
                it.source = b;
                refresh(it);
            });
        });
    }

    private Bitmap decode(Uri uri, int longest) {
        try {
            return Images.decode(this, uri, longest);
        } catch (Exception | OutOfMemoryError e) {
            Ui.warn("Could not read picture " + uri, e);
            return null;
        }
    }

    private String name(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception e) {
            Ui.warn("No file name for " + u, e);
        }
        return "";
    }

    // ---------------------------------------------------------------- edits

    /** The picture turned, cropped and filtered, at most `longest` pixels across, on white. */
    static Bitmap render(Bitmap src, int rotation, float[] crop, int filter, int longest) {
        int sw = src.getWidth(), sh = src.getHeight();
        boolean sideways = rotation % 2 == 1;
        int rw = sideways ? sh : sw, rh = sideways ? sw : sh;
        float cl = crop[0] * rw, ct = crop[1] * rh, cw = Math.max(1, (crop[2] - crop[0]) * rw), ch = Math.max(1, (crop[3] - crop[1]) * rh);
        float s = Math.min(1f, longest / Math.max(cw, ch));
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(cw * s)), Math.max(1, Math.round(ch * s)), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFFFFFFFF);
        Matrix m = new Matrix();
        m.postRotate(90 * rotation);
        switch (rotation) {
            case 1: m.postTranslate(sh, 0); break;
            case 2: m.postTranslate(sw, sh); break;
            case 3: m.postTranslate(0, sw); break;
            default: break;
        }
        m.postTranslate(-cl, -ct);
        m.postScale(s, s);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        ColorMatrix cm = colors(filter);
        if (cm != null) p.setColorFilter(new ColorMatrixColorFilter(cm));
        c.drawBitmap(src, m, p);
        return out;
    }

    private static ColorMatrix colors(int filter) {
        ColorMatrix m = new ColorMatrix();
        switch (filter) {
            case 1: {
                // Enhance: a little more contrast and colour.
                m.setSaturation(1.25f);
                m.postConcat(contrast(1.15f, 4));
                return m;
            }
            case 2:
                m.setSaturation(0);
                return m;
            case 3:
                // Document: grey, strong contrast, paper pushed to white.
                m.setSaturation(0);
                m.postConcat(contrast(2.1f, 42));
                return m;
            default:
                return null;
        }
    }

    private static ColorMatrix contrast(float c, float lift) {
        float t = 128 * (1 - c) + lift;
        return new ColorMatrix(new float[] {c, 0, 0, 0, t, 0, c, 0, 0, t, 0, 0, c, 0, t, 0, 0, 0, 1, 0});
    }

    /** Recomputes a picture's edited preview and thumbnail. */
    private void refresh(Item it) {
        if (it.source == null) return;
        final int rotation = it.rotation, filter = it.filter;
        final float[] crop = it.crop.clone();
        thumbWorker.execute(() -> {
            Bitmap edited = render(it.source, rotation, crop, filter, 1800);
            Bitmap thumb = render(it.source, rotation, crop, filter, Ui.dp(120));
            handler.post(() -> {
                it.edited = edited;
                it.thumb = thumb;
                shapeThumb(it);
                if (it == current()) showCurrent();
            });
        });
    }

    private void rotate(int quarter) {
        Item it = current();
        if (it == null) return;
        it.rotation = (it.rotation + quarter + 4) % 4;
        float[] c = it.crop;
        // Turn the crop with the picture.
        it.crop = quarter > 0 ? new float[] {1 - c[3], c[0], 1 - c[1], c[2]} : new float[] {c[1], 1 - c[2], c[3], 1 - c[0]};
        refresh(it);
    }

    private void remove() {
        Item it = current();
        if (it == null) return;
        items.remove(it);
        buildThumbs();
        updateEmpty();
        select(Math.min(index, items.size() - 1));
        if (items.isEmpty()) StageService.stop(this);
    }

    private void move(int delta) {
        Item it = current();
        int to = index + delta;
        if (it == null || to < 0 || to >= items.size()) return;
        items.remove(index);
        items.add(to, it);
        buildThumbs();
        select(to);
    }

    private Page imagePage() {
        Item it = current();
        return new Page("PICTURE " + (index + 1), list -> {
            row(list, "Look", FILTERS[it.filter], () -> push(new Page("LOOK", l -> {
                for (int f = 0; f < FILTERS.length; f++) {
                    final int filter = f;
                    choice(l, FILTERS[f], it.filter == f, () -> {
                        it.filter = filter;
                        refresh(it);
                    });
                }
            })));
            action(list, "Turn left", () -> rotate(-1));
            action(list, "Turn right", () -> rotate(1));
            action(list, "Crop", () -> {
                closeSheet();
                openCrop();
            });
            if (index > 0) action(list, "Move earlier", () -> {
                move(-1);
                closeSheet();
            });
            if (index < items.size() - 1) action(list, "Move later", () -> {
                move(1);
                closeSheet();
            });
            danger(list, "Remove from PDF", () -> {
                closeSheet();
                remove();
            });
        });
    }

    // ---------------------------------------------------------------- order and preview

    private void buildThumbs() {
        thumbs.removeAllViews();
        int size = Ui.dp(60);
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            ImageView v = new ImageView(this);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setBackground(new Ui.Glass(Ui.dp(6), Ui.GLASS));
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline o) {
                    o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Ui.dp(6));
                }
            });
            v.setClipToOutline(true);
            v.setAlpha(0.55f);
            it.thumbView = v;
            // Tap to select; hold and drag to change the order.
            final float[] down = new float[2];
            final Runnable lift = () -> {
                dragging = it;
                v.animate().cancel();
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                v.startDragAndDrop(null, new View.DragShadowBuilder(v), it, 0);
                v.setAlpha(0.2f);
            };
            v.setOnTouchListener((view, e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        down[0] = e.getRawX();
                        down[1] = e.getRawY();
                        view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(110).start();
                        handler.postDelayed(lift, 380);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) > Ui.dp(10)) handler.removeCallbacks(lift);
                        return true;
                    case MotionEvent.ACTION_UP:
                        handler.removeCallbacks(lift);
                        if (dragging == null && Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) < Ui.dp(10)) select(items.indexOf(it));
                        else highlightThumb();
                        return true;
                    default:
                        handler.removeCallbacks(lift);
                        if (dragging == null) highlightThumb();
                        return true;
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, size);
            if (i > 0) p.leftMargin = Ui.dp(10);
            thumbs.addView(v, p);
            shapeThumb(it);
        }
    }

    /** Draws a thumbnail as its page: the page's shape, with the picture where it will be. */
    private void shapeThumb(Item it) {
        if (it.thumb == null || it.thumbView == null) return;
        Layout l = layout(it.thumb.getWidth(), it.thumb.getHeight());
        int h = Ui.dp(60), w = Math.max(Ui.dp(34), Math.min(Ui.dp(106), Math.round(h * l.pageW / l.pageH)));
        Bitmap page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(page);
        float s = Math.min(w / l.pageW, h / l.pageH);
        float x = (w - l.pageW * s) / 2, y = (h - l.pageH * s) / 2;
        Paint white = new Paint();
        white.setColor(0xFFFFFFFF);
        c.drawRect(x, y, x + l.pageW * s, y + l.pageH * s, white);
        drawPicture(c, it.thumb, l, x, y, s, new Paint(Paint.FILTER_BITMAP_FLAG));
        it.thumbView.setImageBitmap(page);
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) it.thumbView.getLayoutParams();
        if (p != null && (p.width != w || p.height != h)) {
            p.width = w;
            p.height = h;
            it.thumbView.setLayoutParams(p);
        }
    }

    /** The picture drawn into its box on a page whose top left is (x, y), at s pixels per point. */
    static void drawPicture(Canvas c, Bitmap image, Layout l, float x, float y, float s, Paint pic) {
        float[] b = l.box, f = l.source;
        Rect src = new Rect(Math.round(f[0] * image.getWidth()), Math.round(f[1] * image.getHeight()),
                Math.round(f[2] * image.getWidth()), Math.round(f[3] * image.getHeight()));
        c.drawBitmap(image, src, new RectF(x + b[0] * s, y + b[1] * s, x + (b[0] + b[2]) * s, y + (b[1] + b[3]) * s), pic);
    }

    private boolean onDrag(View v, DragEvent e) {
        if (dragging == null) return false;
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return true;
            case DragEvent.ACTION_DRAG_LOCATION: {
                int to = 0;
                for (int i = 0; i < thumbs.getChildCount(); i++) {
                    View c = thumbs.getChildAt(i);
                    if (e.getX() > c.getLeft() + c.getWidth() / 2f) to = i;
                }
                if (e.getX() < thumbs.getChildAt(0).getLeft() + thumbs.getChildAt(0).getWidth() / 2f) to = 0;
                int from = items.indexOf(dragging);
                if (from >= 0 && to != from) {
                    Item selected = current();
                    items.remove(from);
                    items.add(to, dragging);
                    View view = thumbs.getChildAt(from);
                    thumbs.removeViewAt(from);
                    thumbs.addView(view, to);
                    for (int i = 0; i < thumbs.getChildCount(); i++) {
                        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) thumbs.getChildAt(i).getLayoutParams();
                        p.leftMargin = i > 0 ? Ui.dp(10) : 0;
                    }
                    thumbs.requestLayout();
                    index = items.indexOf(selected);
                    updateTitle();
                }
                // Scroll when dragging near the ends.
                float x = e.getX() - thumbScroll.getScrollX();
                if (x < Ui.dp(60)) thumbScroll.scrollBy(-Ui.dp(12), 0);
                else if (x > thumbScroll.getWidth() - Ui.dp(60)) thumbScroll.scrollBy(Ui.dp(12), 0);
                return true;
            }
            case DragEvent.ACTION_DRAG_ENDED:
                dragging = null;
                highlightThumb();
                return true;
            default:
                return true;
        }
    }

    private void go(int delta) {
        if (items.isEmpty()) return;
        select((index + delta + items.size()) % items.size());
    }

    private void select(int at) {
        index = at;
        if (current() == null) {
            preview.set(null, null);
            if (monitorPreview != null) monitorPreview.set(null, null);
            return;
        }
        highlightThumb();
        showCurrent();
    }

    private void highlightThumb() {
        for (int i = 0; i < thumbs.getChildCount(); i++) {
            View t = thumbs.getChildAt(i);
            boolean on = i == index;
            t.animate().alpha(on ? 1f : 0.55f).scaleX(on ? 1.12f : 1f).scaleY(on ? 1.12f : 1f)
                    .setDuration(260).setInterpolator(Ui.EASE).start();
            GradientDrawable rim = null;
            if (on) {
                rim = new GradientDrawable();
                rim.setCornerRadius(Ui.dp(6));
                rim.setStroke(Ui.dp(2), Ui.WHITE);
            }
            t.setForeground(rim);
        }
        View selected = thumbs.getChildAt(index);
        if (selected != null) {
            thumbScroll.post(() -> thumbScroll.smoothScrollTo(selected.getLeft() + selected.getWidth() / 2 - thumbScroll.getWidth() / 2, 0));
        }
    }

    private void updateTitle() {
        Item it = current();
        if (it == null) return;
        title.setText("Page " + (index + 1) + " of " + items.size());
        int paper = prefs.getInt("paper", 1);
        String size = paper == 0 ? "Fit to image" : ImagePdf.PAPER_NAMES[paper].substring(0, ImagePdf.PAPER_NAMES[paper].indexOf(' '));
        subtitle.setText(size + (paper == 0 ? "" : (prefs.getInt("fit", 0) == 1 ? " · Fill" : " · Fit")) + (it.filter > 0 ? " · " + FILTERS[it.filter] : ""));
    }

    private void showCurrent() {
        Item it = current();
        if (it == null) return;
        updateTitle();
        Layout l = it.edited == null ? null : layout(it.edited.getWidth(), it.edited.getHeight());
        preview.set(it.edited, l);
        if (monitorPreview != null) monitorPreview.set(it.edited, l);
    }

    // ---------------------------------------------------------------- page layout

    /** A page in points, with where the picture goes and which part of it shows. */
    static final class Layout {
        float pageW, pageH;
        float[] box;
        float[] source = {0, 0, 1, 1};
    }

    private Layout layout(int imageW, int imageH) {
        Layout l = new Layout();
        int paper = prefs.getInt("paper", 1);
        if (paper == 0) {
            // The page is the picture's shape, with its long side as long as a Short page's.
            float s = 792f / Math.max(imageW, imageH);
            l.pageW = imageW * s;
            l.pageH = imageH * s;
            l.box = new float[] {0, 0, l.pageW, l.pageH};
            return l;
        }
        float w = ImagePdf.PAPERS[paper][0] * 72, h = ImagePdf.PAPERS[paper][1] * 72;
        int orientation = prefs.getInt("orientation", 0);
        boolean landscape = orientation == 2 || (orientation == 0 && imageW > imageH);
        l.pageW = landscape ? h : w;
        l.pageH = landscape ? w : h;
        float margin = MARGINS[prefs.getInt("margin", 0)] * 72;
        if (prefs.getInt("fit", 0) == 1) {
            l.source = ImagePdf.fillCrop(l.pageW, l.pageH, margin, imageW, imageH);
            l.box = new float[] {margin, margin, l.pageW - 2 * margin, l.pageH - 2 * margin};
        } else {
            l.box = ImagePdf.place(l.pageW, l.pageH, margin, imageW, imageH, false);
        }
        return l;
    }

    /** A page drawn as white paper with the picture placed as it will be in the PDF. */
    static final class PagePreview extends View {
        private Bitmap image;
        private Layout layout;
        private final Paint sheet = new Paint(Paint.ANTI_ALIAS_FLAG), pic = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF page = new RectF();

        PagePreview(Context c) {
            super(c);
            sheet.setColor(0xFFFFFFFF);
            sheet.setShadowLayer(Ui.dp(14), 0, Ui.dp(4), 0x66000000);
        }

        void set(Bitmap image, Layout layout) {
            this.image = image;
            this.layout = layout;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (image == null || layout == null) return;
            float aw = getWidth() - getPaddingLeft() - getPaddingRight(), ah = getHeight() - getPaddingTop() - getPaddingBottom();
            float s = Math.min(aw / layout.pageW, ah / layout.pageH);
            float w = layout.pageW * s, h = layout.pageH * s;
            float x = getPaddingLeft() + (aw - w) / 2, y = getPaddingTop() + (ah - h) / 2;
            page.set(x, y, x + w, y + h);
            c.drawRect(page, sheet);
            drawPicture(c, image, layout, x, y, s, pic);
        }
    }

    // ---------------------------------------------------------------- monitor

    private void stage() {
        if (items.isEmpty() || PlayerService.monitor(this) == null || !Settings.canDrawOverlays(this)) return;
        if (!wantMonitor || !prefs.getBoolean("monitor", true)) return;
        StageService.show(this, PdfMakerActivity.class, ctx -> {
            FrameLayout f = new FrameLayout(ctx);
            f.setBackground(new Ui.Backdrop());
            monitorPreview = new PagePreview(ctx);
            int pad = Math.round(monitorSize()[1] * 0.05f);
            monitorPreview.setPadding(pad, pad, pad, pad);
            f.addView(monitorPreview, new FrameLayout.LayoutParams(-1, -1));
            handler.post(this::showCurrent);
            return f;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!items.isEmpty() && !StageService.showing(PdfMakerActivity.class)) stage();
    }

    @Override
    protected void onDestroy() {
        if (StageService.showing(PdfMakerActivity.class)) StageService.stop(this);
        thumbWorker.shutdownNow();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- settings

    private Page settings() {
        return new Page("PDF", list -> {
            int paper = prefs.getInt("paper", 1);
            row(list, "Page size", ImagePdf.PAPER_NAMES[paper], () -> push(new Page("PAGE SIZE", l -> {
                for (int i = 0; i < ImagePdf.PAPER_NAMES.length; i++) {
                    final int p = i;
                    choice(l, ImagePdf.PAPER_NAMES[i], prefs.getInt("paper", 1) == i, () -> setPref("paper", p));
                }
            })));
            if (paper != 0) {
                pick(list, "Orientation", "orientation", ORIENTATIONS);
                pick(list, "Picture", "fit", FITS);
                pick(list, "Margins", "margin", MARGIN_NAMES);
            }
            pick(list, "Quality", "quality", QUALITIES);
            toggle(list, "Show on monitor", prefs.getBoolean("monitor", true), on -> {
                prefs.edit().putBoolean("monitor", on).apply();
                wantMonitor = on;
                if (on) stage();
                else if (StageService.showing(PdfMakerActivity.class)) {
                    StageService.stop(this);
                    monitorPreview = null;
                }
            });
            if (!items.isEmpty()) danger(list, "Remove all pictures", () -> {
                items.clear();
                buildThumbs();
                select(-1);
                updateEmpty();
                StageService.stop(this);
                monitorPreview = null;
                closeSheet();
            });
        });
    }

    private void pick(android.widget.LinearLayout list, String name, String key, String[] options) {
        int now = Math.min(prefs.getInt(key, key.equals("quality") ? 1 : 0), options.length - 1);
        row(list, name, options[now], () -> push(new Page(name.toUpperCase(Locale.ROOT), l -> {
            for (int i = 0; i < options.length; i++) {
                final int v = i;
                choice(l, options[i], prefs.getInt(key, key.equals("quality") ? 1 : 0) == i, () -> setPref(key, v));
            }
        })));
    }

    private void setPref(String key, int value) {
        prefs.edit().putInt(key, value).apply();
        showCurrent();
        for (Item it : items) shapeThumb(it);
    }

    // ---------------------------------------------------------------- saving

    /** The format chosen in Save as, waiting for the file or folder picker. */
    Export.Format pending = Export.Format.PDF;

    /** Every picture is open and has its preview, so its page can be laid out. */
    boolean loaded() {
        for (Item it : items) if (it.source == null || it.edited == null) return false;
        return !items.isEmpty();
    }

    private boolean ready() {
        if (items.isEmpty() || busy) return false;
        if (!loaded()) show("Still opening pictures; try again in a moment");
        return loaded();
    }

    /** Save as: every format, each page keeping its own shape (PowerPoint has one slide size). */
    private Page saveAs() {
        return new Page("SAVE AS", list -> {
            boolean mixed = false;
            Layout first = null;
            for (Item it : items) {
                if (it.edited == null) continue;
                Layout l = layout(it.edited.getWidth(), it.edited.getHeight());
                if (first == null) first = l;
                else if (Math.abs(l.pageW / l.pageH - first.pageW / first.pageH) > 0.01f) mixed = true;
            }
            for (Export.Format f : Export.Format.values()) {
                String note = f.note;
                if (f == Export.Format.PDF) note = QUALITIES[Math.min(2, prefs.getInt("quality", 1))] + " · change in settings";
                if (f.picture() && items.size() > 1) note = "One picture per page, into a folder";
                if (f == Export.Format.PPTX && mixed) note = "One slide shape: the first page's; others fit inside";
                row(list, f.label, note, () -> {
                    closeSheet();
                    save(f);
                });
            }
        });
    }

    private void save(Export.Format f) {
        if (!ready()) return;
        pending = f;
        String stamp = "Pictures " + new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.ROOT).format(new Date());
        if (f.picture() && items.size() > 1) {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), SAVE_FOLDER);
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(f.mime);
        i.putExtra(Intent.EXTRA_TITLE, stamp + (f == Export.Format.PRINT_PDF ? " (print)" : "") + "." + f.extension);
        startActivityForResult(i, SAVE);
    }

    /** One page for Export: the picture placed on its page, drawn at whatever size is asked. */
    private final class MakerPage implements Export.Page {
        final Item it;
        final Layout l;
        MakerPage(Item it) {
            this.it = it;
            l = layout(it.edited.getWidth(), it.edited.getHeight());
        }
        public float widthPt() { return l.pageW; }
        public float heightPt() { return l.pageH; }
        public Bitmap render(int w, int h) throws java.io.IOException {
            float s = w / l.pageW;
            int longest = Math.round(Math.max(l.box[2] / (l.source[2] - l.source[0]), l.box[3] / (l.source[3] - l.source[1])) * s);
            float cropSide = Math.min(it.crop[2] - it.crop[0], it.crop[3] - it.crop[1]);
            Bitmap full = decode(it.uri, Math.min(5000, Math.round(longest / Math.max(0.2f, cropSide))));
            if (full == null) throw new java.io.IOException("could not read " + (it.name.isEmpty() ? "a picture" : it.name));
            Bitmap edited = PdfMakerActivity.render(full, it.rotation, it.crop, it.filter, Math.max(1, longest));
            full.recycle();
            Bitmap page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(page);
            c.drawColor(0xFFFFFFFF);
            drawPicture(c, edited, l, 0, 0, s, new Paint(Paint.FILTER_BITMAP_FLAG));
            edited.recycle();
            return page;
        }
    }

    /** Writes the chosen format, a page at a time, on the worker thread. */
    private void write(Uri uri, boolean folder) {
        busy = true;
        final Export.Format f = pending;
        final ArrayList<Item> chosen = new ArrayList<>(items);
        final ArrayList<MakerPage> pages = new ArrayList<>();
        for (Item it : chosen) pages.add(new MakerPage(it));
        final String docTitle = folder ? "Pictures" : name(uri).replaceAll("\\.[A-Za-z]+$", "");
        final String stamp = "Pictures " + new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.ROOT).format(new Date());
        Export.Progress progress = (done, total) -> handler.post(() -> subtitle.setText("Saved page " + done + " of " + total + "…"));
        handler.post(() -> subtitle.setText("Making page 1 of " + pages.size() + "…"));
        worker.execute(() -> {
            String error = null;
            long size = 0;
            try {
                if (folder) {
                    Export.writePictures(f, pages, getContentResolver(), uri, stamp, progress);
                } else {
                    try (OutputStream raw = getContentResolver().openOutputStream(uri, "wt")) {
                        if (raw == null) throw new java.io.IOException("could not open the file");
                        java.io.BufferedOutputStream out = new java.io.BufferedOutputStream(raw, 1 << 16);
                        if (f == Export.Format.PDF || f == Export.Format.PRINT_PDF) writePdf(chosen, out, docTitle, f == Export.Format.PRINT_PDF);
                        else Export.write(f, pages, out, docTitle, progress);
                        out.flush();
                    }
                }
            } catch (Exception | OutOfMemoryError e) {
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            if (!folder) {
                try (Cursor c = getContentResolver().query(uri, new String[] {OpenableColumns.SIZE}, null, null, null)) {
                    if (c != null && c.moveToFirst()) size = c.getLong(0);
                } catch (Exception e) {
                    Ui.warn("No file size for " + uri, e);
                }
            }
            final String failed = error;
            final long bytes = size;
            handler.post(() -> {
                busy = false;
                updateTitle();
                if (failed != null) {
                    show("Could not save: " + failed);
                    return;
                }
                if (!folder && (f == Export.Format.PDF || f == Export.Format.PRINT_PDF)) Recents.add(this, Recents.PDF, name(uri), uri);
                else if (!folder && f.picture()) Recents.add(this, Recents.PHOTOS, name(uri), uri);
                openSheet(donePage(f, uri, folder, pages, bytes));
            });
        });
    }

    /**
     * PDF pages hold only the picture as a JPEG, placed on the page; margins stay plain white
     * so the file is smaller than a full-page picture. Print uses 300 dpi and finer JPEG.
     */
    private void writePdf(ArrayList<Item> pages, OutputStream out, String docTitle, boolean print) throws java.io.IOException {
        final int quality = print ? 2 : prefs.getInt("quality", 1);
        final int jpegQuality = print ? 95 : JPEG[quality];
        final int paper = prefs.getInt("paper", 1);
        ImagePdf pdf = new ImagePdf(out);
        for (int n = 0; n < pages.size(); n++) {
            final int shown = n + 1;
            handler.post(() -> subtitle.setText("Making page " + shown + " of " + pages.size() + "…"));
            Item it = pages.get(n);
            // Pixels needed: the printed size at the chosen resolution, or a fixed size for "Fit to image".
            int longest;
            if (paper == 0) longest = new int[] {1600, 2400, 3600}[quality];
            else longest = Math.round(Math.max(ImagePdf.PAPERS[paper][0], ImagePdf.PAPERS[paper][1]) * DPI[quality]);
            float cropSide = Math.min(it.crop[2] - it.crop[0], it.crop[3] - it.crop[1]);
            Bitmap full = decode(it.uri, Math.min(5000, Math.round(longest / Math.max(0.2f, cropSide))));
            if (full == null) throw new java.io.IOException("could not read picture " + shown);
            Bitmap edited = render(full, it.rotation, it.crop, it.filter, longest);
            full.recycle();
            Layout l = layout(edited.getWidth(), edited.getHeight());
            Bitmap part = edited;
            if (l.source[0] > 0 || l.source[1] > 0 || l.source[2] < 1 || l.source[3] < 1) {
                int x = Math.round(l.source[0] * edited.getWidth()), y = Math.round(l.source[1] * edited.getHeight());
                int w = Math.max(1, Math.round(l.source[2] * edited.getWidth()) - x), h = Math.max(1, Math.round(l.source[3] * edited.getHeight()) - y);
                part = Bitmap.createBitmap(edited, x, y, Math.min(w, edited.getWidth() - x), Math.min(h, edited.getHeight() - y));
            }
            java.io.ByteArrayOutputStream jpeg = new java.io.ByteArrayOutputStream();
            part.compress(Bitmap.CompressFormat.JPEG, jpegQuality, jpeg);
            pdf.addPage(l.pageW, l.pageH, jpeg.toByteArray(), part.getWidth(), part.getHeight(), l.box[0], l.box[1], l.box[2], l.box[3]);
            if (part != edited) part.recycle();
            edited.recycle();
        }
        pdf.finish(docTitle);
    }

    /** "2 portrait, 1 landscape": so the page shapes can be checked without opening the file. */
    static String shapes(java.util.List<? extends Export.Page> pages) {
        int portrait = 0, landscape = 0, square = 0;
        for (Export.Page p : pages) {
            float r = p.widthPt() / p.heightPt();
            if (r > 1.02f) landscape++;
            else if (r < 0.98f) portrait++;
            else square++;
        }
        ArrayList<String> parts = new ArrayList<>();
        if (portrait > 0) parts.add(portrait + " portrait");
        if (landscape > 0) parts.add(landscape + " landscape");
        if (square > 0) parts.add(square + " square");
        return android.text.TextUtils.join(", ", parts);
    }

    private Page donePage(Export.Format f, Uri uri, boolean folder, ArrayList<MakerPage> pages, long bytes) {
        boolean pdf = f == Export.Format.PDF || f == Export.Format.PRINT_PDF;
        return new Page(pdf ? "PDF SAVED" : "SAVED", list -> {
            String size = bytes <= 0 ? "" : bytes < 1 << 20 ? Math.max(1, bytes >> 10) + " KB" : String.format(Locale.ROOT, "%.1f MB", bytes / 1048576f);
            int count = pages.size();
            LinearLayout info = rowShell(list);
            info.addView(label(folder ? count + " pictures" : name(uri), Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
            info.addView(label(f.picture() && folder ? f.label : count + (count == 1 ? " page" : " pages") + (size.isEmpty() ? "" : " · " + size), 0x99FFFFFF));
            LinearLayout shape = rowShell(list);
            shape.addView(label("Pages", Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
            shape.addView(label(shapes(pages), 0x99FFFFFF));
            if (folder) {
                action(list, "Done", this::closeSheet);
                return;
            }
            if (pdf) action(list, "Open in PDF viewer", () -> {
                closeSheet();
                startActivity(new Intent(this, PdfActivity.class).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            });
            else action(list, "Open", () -> {
                Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(view, "Open with"));
                } catch (Exception e) {
                    show("No app here opens " + f.label);
                }
            });
            action(list, "Share", () -> {
                Intent send = new Intent(Intent.ACTION_SEND).setType(f.mime).putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, "Share"));
            });
            action(list, "Done", this::closeSheet);
        });
    }

    // ---------------------------------------------------------------- cropping

    private void openCrop() {
        Item it = current();
        if (it == null || it.source == null || cropLayer != null) return;
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(0xF2050506);
        layer.setClickable(true);
        cropper = new CropView(this, render(it.source, it.rotation, new float[] {0, 0, 1, 1}, it.filter, 1800), it.crop.clone());
        cropper.setPadding(Ui.dp(48), Ui.dp(120), Ui.dp(48), Ui.dp(140));
        layer.addView(cropper, match());

        FrameLayout bar = new FrameLayout(this);
        int size = Ui.dp(52);
        bar.addView(circle(GlyphIcon.BACK, 0.5f, this::closeCrop), at(size, size, Gravity.START | Gravity.CENTER_VERTICAL));
        bar.addView(circle(GlyphIcon.CHECK, 0.5f, () -> {
            it.crop = cropper.crop.clone();
            refresh(it);
            closeCrop();
        }), at(size, size, Gravity.END | Gravity.CENTER_VERTICAL));
        LineText label = new LineText(this, Ui.dp(3), Ui.WHITE, false);
        label.setText("CROP");
        bar.addView(label, at(-2, -2, Gravity.CENTER));
        FrameLayout.LayoutParams bp = at(-1, size, Gravity.TOP);
        bp.topMargin = bp.leftMargin = bp.rightMargin = Ui.dp(28);
        layer.addView(bar, bp);

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER);
        View turn = circle(GlyphIcon.ROTATE, 0.42f, () -> {
            it.rotation = (it.rotation + 1) % 4;
            float[] c = cropper.crop;
            float[] turned = {1 - c[3], c[0], 1 - c[1], c[2]};
            cropper.setImage(render(it.source, it.rotation, new float[] {0, 0, 1, 1}, it.filter, 1800), turned);
            it.crop = turned.clone();
            refresh(it);
        });
        View reset = labelCircle("ALL", () -> cropper.setCrop(new float[] {0, 0, 1, 1}));
        tools.addView(turn, new LinearLayout.LayoutParams(Ui.dp(68), Ui.dp(68)));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Ui.dp(68), Ui.dp(68));
        rp.leftMargin = Ui.dp(36);
        tools.addView(reset, rp);
        FrameLayout.LayoutParams tp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tp.bottomMargin = Ui.dp(40);
        layer.addView(tools, tp);

        layer.setAlpha(0);
        root.addView(layer, match());
        layer.animate().alpha(1).setDuration(220).setInterpolator(Ui.EASE).start();
        cropLayer = layer;
    }

    private void closeCrop() {
        View layer = cropLayer;
        if (layer == null) return;
        cropLayer = null;
        cropper = null;
        layer.animate().alpha(0).setDuration(200).withEndAction(() -> root.removeView(layer)).start();
    }

    /** The whole picture with a crop frame: drag a corner or edge to resize, inside to move. */
    static final class CropView extends View {
        private Bitmap image;
        float[] crop;
        private final RectF shown = new RectF(), frame = new RectF();
        private final Paint shade = new Paint(), line = new Paint(Paint.ANTI_ALIAS_FLAG), handle = new Paint(Paint.ANTI_ALIAS_FLAG),
                pic = new Paint(Paint.FILTER_BITMAP_FLAG);
        private int grab = -1;
        private float lastX, lastY;

        CropView(Context c, Bitmap image, float[] crop) {
            super(c);
            this.image = image;
            this.crop = crop;
            shade.setColor(0xB3000000);
            line.setColor(0xFFFFFFFF);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Ui.dp(1.5f));
            handle.setColor(Ui.RED);
        }

        void setImage(Bitmap image, float[] crop) {
            this.image = image;
            this.crop = crop;
            invalidate();
        }

        void setCrop(float[] crop) {
            this.crop = crop;
            invalidate();
        }

        /** Width ÷ height the frame keeps, in the picture's pixels; 0 lets it be any shape. */
        float ratio;
        /** Called when a drag ends, with the new crop. */
        Runnable changed;

        /** Locks the frame to a shape and makes it as big as fits, around its current centre. */
        void setRatio(float r) {
            ratio = r;
            if (r > 0) {
                float iw = image.getWidth(), ih = image.getHeight();
                float w = Math.min(iw, ih * r), h = w / r;
                float cx = (crop[0] + crop[2]) / 2 * iw, cy = (crop[1] + crop[3]) / 2 * ih;
                float l = Math.max(0, Math.min(iw - w, cx - w / 2)), t = Math.max(0, Math.min(ih - h, cy - h / 2));
                crop = new float[] {l / iw, t / ih, (l + w) / iw, (t + h) / ih};
            }
            invalidate();
        }

        /** A resize with the shape locked: the side or corner held moves; the opposite one stays. */
        private float[] resizeLocked(float x, float y) {
            float W = shown.width(), H = shown.height(), r = ratio;
            float l = crop[0] * W, t = crop[1] * H, rt = crop[2] * W, b = crop[3] * H;
            boolean horizontal = (grab & 5) != 0, vertical = (grab & 10) != 0;
            float px = x - shown.left, py = y - shown.top;
            float min = Math.min(W, H) * 0.08f;
            float w, h, nl, nt;
            if (horizontal && vertical) {
                float ax = (grab & 1) != 0 ? rt : l, ay = (grab & 2) != 0 ? b : t;
                float roomX = (grab & 1) != 0 ? ax : W - ax, roomY = (grab & 2) != 0 ? ay : H - ay;
                w = (Math.abs(px - ax) + Math.abs(py - ay) * r) / 2;
                w = Math.max(min, Math.min(w, Math.min(roomX, roomY * r)));
                h = w / r;
                nl = (grab & 1) != 0 ? ax - w : ax;
                nt = (grab & 2) != 0 ? ay - h : ay;
            } else if (horizontal) {
                float ax = (grab & 1) != 0 ? rt : l, cy = (t + b) / 2;
                w = Math.max(min, Math.min(Math.abs(px - ax), Math.min((grab & 1) != 0 ? ax : W - ax, H * r)));
                h = w / r;
                nl = (grab & 1) != 0 ? ax - w : ax;
                nt = Math.max(0, Math.min(H - h, cy - h / 2));
            } else {
                float ay = (grab & 2) != 0 ? b : t, cx = (l + rt) / 2;
                h = Math.max(min / r, Math.min(Math.abs(py - ay), Math.min((grab & 2) != 0 ? ay : H - ay, W / r)));
                w = h * r;
                nt = (grab & 2) != 0 ? ay - h : ay;
                nl = Math.max(0, Math.min(W - w, cx - w / 2));
            }
            return new float[] {nl / W, nt / H, (nl + w) / W, (nt + h) / H};
        }

        private void measureShown() {
            float aw = getWidth() - getPaddingLeft() - getPaddingRight(), ah = getHeight() - getPaddingTop() - getPaddingBottom();
            float s = Math.min(aw / image.getWidth(), ah / image.getHeight());
            float w = image.getWidth() * s, h = image.getHeight() * s;
            float x = getPaddingLeft() + (aw - w) / 2, y = getPaddingTop() + (ah - h) / 2;
            shown.set(x, y, x + w, y + h);
            frame.set(x + crop[0] * w, y + crop[1] * h, x + crop[2] * w, y + crop[3] * h);
        }

        @Override
        protected void onDraw(Canvas c) {
            measureShown();
            c.drawBitmap(image, null, shown, pic);
            c.drawRect(shown.left, shown.top, shown.right, frame.top, shade);
            c.drawRect(shown.left, frame.bottom, shown.right, shown.bottom, shade);
            c.drawRect(shown.left, frame.top, frame.left, frame.bottom, shade);
            c.drawRect(frame.right, frame.top, shown.right, frame.bottom, shade);
            c.drawRect(frame, line);
            // Thirds, as in a camera's crop tool.
            line.setAlpha(80);
            for (int i = 1; i < 3; i++) {
                float x = frame.left + frame.width() * i / 3, y = frame.top + frame.height() * i / 3;
                c.drawLine(x, frame.top, x, frame.bottom, line);
                c.drawLine(frame.left, y, frame.right, y, line);
            }
            line.setAlpha(255);
            float r = Ui.dp(7);
            float[][] corners = {{frame.left, frame.top}, {frame.right, frame.top}, {frame.left, frame.bottom}, {frame.right, frame.bottom},
                    {frame.centerX(), frame.top}, {frame.centerX(), frame.bottom}, {frame.left, frame.centerY()}, {frame.right, frame.centerY()}};
            for (int i = 0; i < corners.length; i++) c.drawCircle(corners[i][0], corners[i][1], i < 4 ? r : r * 0.7f, handle);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            measureShown();
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    float reach = Ui.dp(36);
                    boolean nearL = Math.abs(x - frame.left) < reach, nearR = Math.abs(x - frame.right) < reach;
                    boolean nearT = Math.abs(y - frame.top) < reach, nearB = Math.abs(y - frame.bottom) < reach;
                    boolean inX = x > frame.left - reach && x < frame.right + reach, inY = y > frame.top - reach && y < frame.bottom + reach;
                    // Bits: 1 left, 2 top, 4 right, 8 bottom; 16 moves the whole frame.
                    grab = 0;
                    if (inY && nearL) grab |= 1;
                    if (inX && nearT) grab |= 2;
                    if (inY && nearR && (grab & 1) == 0) grab |= 4;
                    if (inX && nearB && (grab & 2) == 0) grab |= 8;
                    if (grab == 0 && frame.contains(x, y)) grab = 16;
                    if (grab == 0) grab = -1;
                    lastX = x;
                    lastY = y;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (grab < 0) return true;
                    float dx = (x - lastX) / shown.width(), dy = (y - lastY) / shown.height();
                    lastX = x;
                    lastY = y;
                    float min = 0.05f;
                    float[] c = crop.clone();
                    if (grab == 16) {
                        dx = Math.max(-c[0], Math.min(1 - c[2], dx));
                        dy = Math.max(-c[1], Math.min(1 - c[3], dy));
                        c[0] += dx;
                        c[2] += dx;
                        c[1] += dy;
                        c[3] += dy;
                    } else if (ratio > 0) {
                        // The ratio was set in picture pixels; the frame is drawn at the same scale both ways.
                        c = resizeLocked(x, y);
                    } else {
                        if ((grab & 1) != 0) c[0] = Math.max(0, Math.min(c[2] - min, c[0] + dx));
                        if ((grab & 4) != 0) c[2] = Math.min(1, Math.max(c[0] + min, c[2] + dx));
                        if ((grab & 2) != 0) c[1] = Math.max(0, Math.min(c[3] - min, c[1] + dy));
                        if ((grab & 8) != 0) c[3] = Math.min(1, Math.max(c[1] + min, c[3] + dy));
                    }
                    crop = c;
                    invalidate();
                    return true;
                }
                default:
                    if (grab >= 0 && changed != null) changed.run();
                    grab = -1;
                    return true;
            }
        }
    }

    // ---------------------------------------------------------------- keys

    @Override
    protected void onBack() {
        if (cropLayer != null) closeCrop();
        else super.onBack();
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (cropLayer != null) return false;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT: go(-1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: go(1); return true;
            case KeyEvent.KEYCODE_R: rotate(e.isShiftPressed() ? -1 : 1); return true;
            case KeyEvent.KEYCODE_FORWARD_DEL: case KeyEvent.KEYCODE_DEL: remove(); return true;
            case KeyEvent.KEYCODE_S: if (e.isCtrlPressed() && ready()) { openSheet(saveAs()); return true; } return false;
            default: return false;
        }
    }
}
