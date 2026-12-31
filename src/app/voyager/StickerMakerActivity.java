package app.voyager;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Makes a sticker from a photo: Auto finds the background and takes it away; Erase and Restore
 * paint it away or back by hand, with two fingers to zoom in on fine edges; Undo steps back; a
 * white outline makes it look like a real sticker. Saved stickers are kept on this device.
 */
public class StickerMakerActivity extends GlassActivity {
    static final String RESULT = "sticker";
    private static final int PICK = 1;
    private static final int LONGEST = 1400;

    private CutView cut;
    private View empty;
    private GlyphIcon eraseButton, restoreButton;
    private LineSeekBar sizeBar;
    private boolean erasing = true, outline = true, busy;
    private Bitmap photo, mask;
    private final ArrayList<Bitmap> undo = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        cut = new CutView(this);
        cut.setPadding(Ui.dp(24), Ui.dp(110), Ui.dp(24), Ui.dp(262));
        root.addView(cut, match());
        empty = emptyState("CHOOSE A PHOTO", GlyphIcon.PHOTO, this::pick);

        topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), null);
        title.setText("Make a sticker");
        subtitle.setText("Take the background away");

        eraseButton = circle(GlyphIcon.ERASER, 0.42f, () -> setErasing(true));
        restoreButton = circle(GlyphIcon.BRUSH, 0.42f, () -> setErasing(false));
        eraseButton.setContentDescription("Erase the background");
        restoreButton.setContentDescription("Restore the background");
        LinearLayout row = fiveRow(circle(GlyphIcon.UNDO, 0.42f, this::undo), eraseButton,
                labelCircle("AUTO", this::auto), restoreButton, labelCircle("SAVE", this::save));
        FrameLayout.LayoutParams rp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(40);
        root.addView(row, rp);

        // The brush's size.
        LinearLayout sizes = new LinearLayout(this);
        sizes.setGravity(Gravity.CENTER_VERTICAL);
        sizes.setBackground(new Ui.Glass(-1, Ui.GLASS));
        sizes.setPadding(Ui.dp(20), 0, Ui.dp(20), 0);
        TextView label = text(13, 0xB3FFF1E0, false);
        label.setText("Brush");
        sizes.addView(label);
        sizeBar = new LineSeekBar(this);
        sizeBar.setFraction(0.3f);
        sizeBar.setContentDescription("Brush size");
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, Ui.dp(48), 1);
        sp.leftMargin = Ui.dp(14);
        sizes.addView(sizeBar, sp);
        FrameLayout.LayoutParams zp = at(Math.min(Ui.dp(460), getResources().getDisplayMetrics().widthPixels - Ui.dp(48)), Ui.dp(56),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        zp.bottomMargin = Ui.dp(186);
        root.addView(sizes, zp);
        setErasing(true);
        finishLayout();

        Uri given = getIntent().getData();
        if (given == null) given = getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
        if (given != null) load(given);
        else showPhoto();
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Choose a photo"), PICK);
        } catch (android.content.ActivityNotFoundException e) {
            show("No app to choose a photo from");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK && result == RESULT_OK && data != null && data.getData() != null) load(data.getData());
    }

    private void load(Uri u) {
        try {
            setPhoto(Images.decode(this, u, LONGEST));
        } catch (Exception | OutOfMemoryError e) {
            Ui.warn("Photo unreadable", e);
            show("Could not open that photo");
        }
    }

    /** Starts over with a photo: all of it shown, nothing taken away yet. */
    void setPhoto(Bitmap b) {
        if (b == null) return;
        photo = b.copy(Bitmap.Config.ARGB_8888, false);
        mask = Bitmap.createBitmap(photo.getWidth(), photo.getHeight(), Bitmap.Config.ALPHA_8);
        mask.eraseColor(0xFF000000);
        undo.clear();
        cut.reset();
        showPhoto();
    }

    private void showPhoto() {
        empty.setVisibility(photo == null ? View.VISIBLE : View.GONE);
        cut.invalidate();
    }

    private void setErasing(boolean on) {
        erasing = on;
        eraseButton.setAlpha(on ? 1f : 0.55f);
        restoreButton.setAlpha(on ? 0.55f : 1f);
        eraseButton.setBarColor(on ? Ui.OCHRE : 0);
        restoreButton.setBarColor(on ? 0 : Ui.OCHRE);
    }

    private void remember() {
        if (mask == null) return;
        undo.add(mask.copy(Bitmap.Config.ALPHA_8, true));
        while (undo.size() > 20) undo.remove(0);
    }

    void undo() {
        if (undo.isEmpty()) {
            show("Nothing to undo");
            return;
        }
        mask = undo.remove(undo.size() - 1);
        cut.invalidate();
    }

    /** Finds the background and takes it away. The search runs off the main thread. */
    void auto() {
        if (photo == null) {
            pick();
            return;
        }
        if (busy) return;
        busy = true;
        show("Finding the background…");
        // Work on a smaller copy; the mask is scaled back up and its edge stays soft.
        float s = Math.min(1f, 420f / Math.max(photo.getWidth(), photo.getHeight()));
        int w = Math.max(1, Math.round(photo.getWidth() * s)), h = Math.max(1, Math.round(photo.getHeight() * s));
        Bitmap small = Bitmap.createScaledBitmap(photo, w, h, true);
        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);
        worker.execute(() -> {
            Cutout.Result r = Cutout.find(px, w, h);
            handler.post(() -> applyAuto(r, w, h));
        });
    }

    private void applyAuto(Cutout.Result r, int w, int h) {
        busy = false;
        if (photo == null) return;
        remember();
        int[] a = new int[w * h];
        for (int i = 0; i < a.length; i++) a[i] = (r.alpha[i] & 255) << 24;
        Bitmap small = Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888);
        mask.eraseColor(0);
        Canvas c = new Canvas(mask);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(small, null, new Rect(0, 0, mask.getWidth(), mask.getHeight()), p);
        cut.invalidate();
        show(r.confident ? "Background taken away. Erase or restore to tidy the edges."
                : "The subject is hard to tell from the background here. Use Erase and Restore to finish.");
    }

    /** Brings the whole background back. */
    void restoreAll() {
        if (mask == null) return;
        remember();
        mask.eraseColor(0xFF000000);
        cut.invalidate();
    }

    private Page settings() {
        return new Page("Sticker", list -> {
            action(list, "Choose another photo", () -> {
                closeSheet();
                pick();
            });
            toggle(list, "White outline, like a real sticker", outline, on -> outline = on);
            action(list, "Restore the whole background", () -> {
                restoreAll();
                closeSheet();
            });
        });
    }

    /** The sticker as it will be saved: the cut-out, trimmed, with its outline. Null if empty. */
    Bitmap render() {
        if (photo == null) return null;
        int w = photo.getWidth(), h = photo.getHeight();
        Bitmap cutOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new Canvas(cutOut).drawBitmap(mask, 0, 0, through());
        // Where the sticker is.
        int[] alpha = new int[w * h];
        cutOut.getPixels(alpha, 0, w, 0, 0, w, h);
        int left = w, top = h, right = -1, bottom = -1;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if ((alpha[y * w + x] >>> 24) > 24) {
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
            }
        }
        if (right < 0) return null;
        int border = outline ? Math.max(4, Math.round(Math.max(right - left, bottom - top) * 0.035f)) : 0;
        int margin = border + 4;
        int cw = right - left + 1 + 2 * margin, ch = bottom - top + 1 + 2 * margin;
        float scale = Math.min(1f, 640f / Math.max(cw, ch));
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(cw * scale)), Math.max(1, Math.round(ch * scale)), Bitmap.Config.ARGB_8888);
        Canvas oc = new Canvas(out);
        oc.scale(scale, scale);
        oc.translate(margin - left, margin - top);
        if (border > 0) {
            // The outline: the sticker's shape, grown and filled white, under it.
            Bitmap shape = cutOut.extractAlpha();
            Paint white = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            white.setColor(0xFFFFFFFF);
            int steps = 16;
            for (int i = 0; i < steps; i++) {
                double a = Math.PI * 2 * i / steps;
                for (int r = border / 2; r <= border; r += Math.max(1, border / 2)) {
                    oc.drawBitmap(shape, (float) (Math.cos(a) * r), (float) (Math.sin(a) * r), white);
                }
            }
        }
        oc.drawBitmap(cutOut, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    void save() {
        Bitmap b = render();
        if (b == null) {
            show(photo == null ? "Choose a photo first" : "Nothing left to save: restore some of the photo");
            return;
        }
        try {
            String id = Stickers.save(this, b);
            show("Saved to your stickers");
            setResult(RESULT_OK, new Intent().putExtra(RESULT, id));
            handler.postDelayed(this::finish, 700);
        } catch (java.io.IOException e) {
            Ui.warn("Sticker not saved", e);
            show("Could not save the sticker");
        }
    }

    Bitmap maskForTest() { return mask; }

    private Paint throughPaint;
    private Bitmap throughOf;

    /** Paints the photo through the mask: drawing the mask with this shows the photo where it is kept. */
    private Paint through() {
        if (throughPaint == null || throughOf != photo) {
            throughPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
            throughPaint.setShader(new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            throughOf = photo;
        }
        return throughPaint;
    }

    /** Paints along a path in the photo's own pixels; for tests and the view. */
    void paint(float[] xy, float radius) {
        if (mask == null) return;
        Canvas c = new Canvas(mask);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(radius * 2);
        if (erasing) p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        else p.setColor(0xFF000000);
        for (int i = 0; i + 1 < xy.length; i += 2) {
            if (i >= 2) c.drawLine(xy[i - 2], xy[i - 1], xy[i], xy[i + 1], p);
            else c.drawPoint(xy[i], xy[i + 1], p);
        }
        cut.invalidate();
    }

    void setErasingForTest(boolean on) { setErasing(on); }

    /** The photo over a checkerboard, with the background taken away; paint and zoom on it. */
    private final class CutView extends View {
        private final Paint checks = new Paint(), plain = new Paint(Paint.FILTER_BITMAP_FLAG), cursor = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix view = new Matrix(), inverse = new Matrix();
        private float zoom = 1, panX, panY;
        private float lastX, lastY, startSpan, startZoom, startMidX, startMidY, startPanX, startPanY;
        private boolean twoFingers, painting;
        private float cursorX = -1, cursorY = -1;
        private final ArrayList<Float> stroke = new ArrayList<>();

        CutView(Context c) {
            super(c);
            Bitmap b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            b.setPixel(0, 0, 0xFF3A3430);
            b.setPixel(1, 1, 0xFF3A3430);
            b.setPixel(0, 1, 0xFF4A443F);
            b.setPixel(1, 0, 0xFF4A443F);
            checks.setShader(new BitmapShader(Bitmap.createScaledBitmap(b, Ui.dp(16), Ui.dp(16), false), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
            cursor.setStyle(Paint.Style.STROKE);
            cursor.setStrokeWidth(Ui.dp(1.5f));
            setContentDescription("The photo; paint on it to erase or restore");
        }

        void reset() {
            zoom = 1;
            panX = panY = 0;
        }

        private void fit() {
            view.reset();
            if (photo == null) return;
            float aw = getWidth() - getPaddingLeft() - getPaddingRight(), ah = getHeight() - getPaddingTop() - getPaddingBottom();
            float s = Math.min(aw / photo.getWidth(), ah / photo.getHeight()) * zoom;
            float x = getPaddingLeft() + (aw - photo.getWidth() * s) / 2 + panX;
            float y = getPaddingTop() + (ah - photo.getHeight() * s) / 2 + panY;
            view.setScale(s, s);
            view.postTranslate(x, y);
            view.invert(inverse);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (photo == null) return;
            fit();
            RectF box = new RectF(0, 0, photo.getWidth(), photo.getHeight());
            view.mapRect(box);
            c.drawRect(box, checks);
            // What is taken away still shows, faintly, so Restore knows where to paint.
            Paint ghost = new Paint(Paint.FILTER_BITMAP_FLAG);
            ghost.setAlpha(46);
            c.drawBitmap(photo, view, ghost);
            c.save();
            c.concat(view);
            c.drawBitmap(mask, 0, 0, through());
            c.restore();
            if (cursorX >= 0) {
                float r = radius() * view.mapRadius(1);
                cursor.setColor(0xFFFFFFFF);
                c.drawCircle(cursorX, cursorY, r, cursor);
                cursor.setColor(erasing ? Ui.RED : Ui.OCHRE);
                c.drawCircle(cursorX, cursorY, r + Ui.dp(1.5f), cursor);
            }
        }

        /** The brush's radius in the photo's pixels. */
        private float radius() {
            float base = Math.max(photo.getWidth(), photo.getHeight());
            return (0.006f + sizeBar.fraction() * 0.07f) * base / zoom;
        }

        /** A mouse wheel zooms around the pointer. */
        @Override
        public boolean onGenericMotionEvent(MotionEvent e) {
            if (photo == null || e.getActionMasked() != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(e);
            float now = Math.max(1, Math.min(8, zoom * (float) Math.pow(1.15, e.getAxisValue(MotionEvent.AXIS_VSCROLL))));
            float x = e.getX() - (getPaddingLeft() + getWidth() - getPaddingRight()) / 2f;
            float y = e.getY() - (getPaddingTop() + getHeight() - getPaddingBottom()) / 2f;
            panX = now == 1 ? 0 : x - (x - panX) * now / zoom;
            panY = now == 1 ? 0 : y - (y - panY) * now / zoom;
            zoom = now;
            invalidate();
            return true;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (photo == null) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    twoFingers = false;
                    painting = true;
                    remember();
                    stroke.clear();
                    addPoint(e.getX(), e.getY());
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (e.getPointerCount() == 2) {
                        // Two fingers: zoom and move instead; the stroke just begun is taken back.
                        if (painting && !undo.isEmpty()) {
                            mask = undo.remove(undo.size() - 1);
                        }
                        painting = false;
                        twoFingers = true;
                        cursorX = -1;
                        startSpan = span(e);
                        startZoom = zoom;
                        startMidX = (e.getX(0) + e.getX(1)) / 2;
                        startMidY = (e.getY(0) + e.getY(1)) / 2;
                        startPanX = panX;
                        startPanY = panY;
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (twoFingers && e.getPointerCount() >= 2) {
                        zoom = Math.max(1, Math.min(8, startZoom * span(e) / Math.max(1, startSpan)));
                        panX = startPanX + (e.getX(0) + e.getX(1)) / 2 - startMidX;
                        panY = startPanY + (e.getY(0) + e.getY(1)) / 2 - startMidY;
                        invalidate();
                    } else if (painting) {
                        for (int h = 0; h < e.getHistorySize(); h++) addPoint(e.getHistoricalX(h), e.getHistoricalY(h));
                        addPoint(e.getX(), e.getY());
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    painting = false;
                    cursorX = -1;
                    invalidate();
                    break;
                default:
                    break;
            }
            return true;
        }

        private float span(MotionEvent e) {
            return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
        }

        private void addPoint(float x, float y) {
            fit();
            float[] p = {x, y};
            inverse.mapPoints(p);
            stroke.add(p[0]);
            stroke.add(p[1]);
            int n = stroke.size();
            float[] seg = n >= 4 ? new float[] {stroke.get(n - 4), stroke.get(n - 3), p[0], p[1]} : p;
            cursorX = x;
            cursorY = y;
            paint(seg, radius());
        }
    }
}
