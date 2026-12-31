package app.voyager;

import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.Outline;
import android.graphics.PointF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Photos on the monitor; the tablet shows the same photo with thumbnails and controls. */
public class PhotoActivity extends GlassActivity {
    private static final int PICK = 1;

    private final ArrayList<Uri> photos = new ArrayList<>();
    private int index = -1;
    private final Zoom zoom = new Zoom();
    private Bitmap current;
    private StageView preview;
    private StageView[] monitorViews;
    private int front;
    private boolean slideshow;
    /** False after the user stops showing, so returning to this screen does not restart it. */
    private boolean wantMonitor;
    private GlyphIcon slideIcon;
    private LinearLayout thumbs;
    private HorizontalScrollView thumbScroll;
    private View top, row, strip, empty;
    private SharedPreferences prefs;
    private final ExecutorService thumbWorker = Executors.newSingleThreadExecutor();

    private final Runnable slideTick = new Runnable() {
        public void run() {
            if (!slideshow) return;
            go(1);
            handler.postDelayed(this, interval());
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("photos", MODE_PRIVATE);
        zoom.fill = prefs.getBoolean("fill", false);

        preview = new StageView(this, zoom);
        root.addView(preview, match());
        attachGestures();

        empty = emptyState("OPEN PHOTOS", GlyphIcon.OPEN, this::open);

        top = topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), null);
        title.setText("Photos");
        subtitle.setText("Pick photos to show on the monitor");

        slideIcon = circle(GlyphIcon.PLAY, 0.3f, this::toggleSlideshow);
        row = fiveRow(circle(GlyphIcon.STOP, 0.4f, this::stopShowing),
                circle(GlyphIcon.PREV_PAGE, 0.4f, () -> go(-1)),
                slideIcon,
                circle(GlyphIcon.NEXT_PAGE, 0.4f, () -> go(1)),
                circle(GlyphIcon.OPEN, 0.42f, this::open));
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
        thumbScroll.addView(thumbs, new FrameLayout.LayoutParams(-2, -1));
        capsule.addView(thumbScroll, at(-2, -1, Gravity.CENTER));
        strip = capsule;
        FrameLayout.LayoutParams sp = at(-1, Ui.dp(88), Gravity.BOTTOM);
        sp.leftMargin = sp.rightMargin = sp.bottomMargin = Ui.dp(28);
        root.addView(strip, sp);

        setFading(new View[] {top, row, strip}, new float[] {-Ui.dp(18), Ui.dp(18), Ui.dp(18)});
        finishLayout();
        updateEmpty();
        // Opened from Recent files on the home screen.
        ArrayList<Uri> given = Recents.uris(getIntent());
        if (!given.isEmpty()) openPhotos(given);
    }

    private int interval() { return prefs.getInt("interval", 5000); }

    @Override
    protected boolean canAutoHide() { return slideshow; }

    private void updateEmpty() {
        boolean none = photos.isEmpty();
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        row.setVisibility(none ? View.GONE : View.VISIBLE);
        strip.setVisibility(none ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------- opening

    private void open() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK || result != RESULT_OK || data == null) return;
        ArrayList<Uri> picked = Recents.uris(data);
        if (picked.isEmpty()) return;
        Recents.add(this, Recents.PHOTOS, picked.size() == 1 ? name(picked.get(0)) : picked.size() + " photos", picked);
        openPhotos(picked);
    }

    /** Shows these photos, and puts them on the monitor when one is connected and Send to monitor is on. */
    private void openPhotos(ArrayList<Uri> picked) {
        photos.clear();
        photos.addAll(picked);
        buildThumbs();
        updateEmpty();
        index = 0;
        showPhoto();
        if (autoMonitor()) stage();
    }

    private void buildThumbs() {
        thumbs.removeAllViews();
        int size = Ui.dp(60);
        for (int i = 0; i < photos.size(); i++) {
            final int at = i;
            ImageView v = new ImageView(this);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline o) {
                    o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Ui.dp(14));
                }
            });
            v.setClipToOutline(true);
            v.setAlpha(0.55f);
            Ui.pressable(v, 0.9f, () -> {
                index = at;
                showPhoto();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, size);
            if (i > 0) p.leftMargin = Ui.dp(10);
            thumbs.addView(v, p);
            final Uri uri = photos.get(i);
            thumbWorker.execute(() -> {
                Bitmap b = decode(uri, Ui.dp(120), Ui.dp(120));
                if (b != null) handler.post(() -> v.setImageBitmap(b));
            });
        }
    }

    private Bitmap decode(Uri uri, int boxW, int boxH) {
        try {
            return Images.decodeToCover(this, uri, boxW, boxH);
        } catch (Exception | OutOfMemoryError e) {
            Ui.warn("Could not read photo " + uri, e);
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

    // ---------------------------------------------------------------- showing

    private void go(int delta) {
        if (photos.isEmpty()) return;
        index = (index + delta + photos.size()) % photos.size();
        showPhoto();
    }

    private void showPhoto() {
        if (index < 0 || index >= photos.size()) return;
        zoom.reset();
        final int at = index;
        final Uri uri = photos.get(at);
        title.setText("Photo " + (at + 1) + " of " + photos.size());
        subtitle.setText(name(uri));
        for (int i = 0; i < thumbs.getChildCount(); i++) {
            View t = thumbs.getChildAt(i);
            boolean on = i == at;
            t.animate().alpha(on ? 1f : 0.55f).scaleX(on ? 1.12f : 1f).scaleY(on ? 1.12f : 1f)
                    .setDuration(260).setInterpolator(Ui.EASE).start();
            GradientDrawable rim = null;
            if (on) {
                rim = new GradientDrawable();
                rim.setCornerRadius(Ui.dp(14));
                rim.setStroke(Ui.dp(2), Ui.WHITE);
            }
            t.setForeground(rim);
        }
        View selected = thumbs.getChildAt(at);
        if (selected != null) {
            thumbScroll.post(() -> thumbScroll.smoothScrollTo(
                    selected.getLeft() + selected.getWidth() / 2 - thumbScroll.getWidth() / 2, 0));
        }
        int[] box = monitorSize();
        int longest = Math.max(box[0], box[1]) * 3 / 2;
        worker.execute(() -> {
            Bitmap b = decode(uri, Math.min(longest, 4096), Math.min(longest, 4096));
            handler.post(() -> {
                if (at != index) return;
                if (b == null) {
                    show("Could not open this photo");
                    return;
                }
                current = b;
                preview.setBitmap(b);
                showOnMonitor(b);
                if (prefs.getBoolean("ambient", true)) setBackdrop(b);
            });
        });
    }

    private void stage() {
        if (photos.isEmpty() || !ensureMonitor()) return;
        wantMonitor = true;
        StageService.show(this, PhotoActivity.class, ctx -> {
            FrameLayout f = new FrameLayout(ctx);
            f.setBackgroundColor(0xFF000000);
            monitorViews = new StageView[] {new StageView(ctx, zoom), new StageView(ctx, zoom)};
            for (StageView v : monitorViews) f.addView(v, new FrameLayout.LayoutParams(-1, -1));
            front = 0;
            monitorViews[1].setAlpha(0f);
            if (current != null) monitorViews[0].setBitmap(current);
            return f;
        });
    }

    private void showOnMonitor(Bitmap b) {
        if (monitorViews == null) return;
        if (!prefs.getBoolean("crossfade", true)) {
            monitorViews[front].setBitmap(b);
            return;
        }
        StageView next = monitorViews[1 - front], old = monitorViews[front];
        next.setBitmap(b);
        next.bringToFront();
        next.setAlpha(0f);
        next.animate().alpha(1).setDuration(600).setInterpolator(Ui.EASE).withEndAction(() -> old.setAlpha(0f)).start();
        front = 1 - front;
    }

    private void refreshZoom() {
        preview.invalidate();
        if (monitorViews != null) for (StageView v : monitorViews) v.invalidate();
    }

    private void toggleSlideshow() {
        if (photos.isEmpty()) return;
        slideshow = !slideshow;
        slideIcon.animateMorph(slideshow ? 1 : 0);
        handler.removeCallbacks(slideTick);
        if (slideshow) {
            handler.postDelayed(slideTick, interval());
            scheduleHide();
        } else {
            wake();
        }
    }

    private void stopShowing() {
        if (slideshow) toggleSlideshow();
        StageService.stop(this);
        wantMonitor = false;
        monitorViews = null;
        show("Stopped showing on the monitor");
    }

    private void attachGestures() {
        ScaleGestureDetector pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoom.zoomBy(d.getScaleFactor());
                refreshZoom();
                return true;
            }
        });
        GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onSingleTapConfirmed(MotionEvent e) {
                setControls(!controlsShown);
                return true;
            }
            public boolean onDoubleTap(MotionEvent e) {
                if (zoom.scale > 1) {
                    zoom.reset();
                } else {
                    PointF p = preview.toImage(e.getX(), e.getY());
                    zoom.scale = 2.5f;
                    if (p != null) {
                        zoom.fx = Math.max(0, Math.min(1, p.x));
                        zoom.fy = Math.max(0, Math.min(1, p.y));
                    }
                }
                refreshZoom();
                return true;
            }
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                Bitmap bm = preview.bitmap();
                if (zoom.scale <= 1 || bm == null) return false;
                zoom.pan(dx, dy, preview.getWidth(), preview.getHeight(), bm.getWidth(), bm.getHeight());
                refreshZoom();
                return true;
            }
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (zoom.scale > 1 || Math.abs(vx) < Math.abs(vy) || Math.abs(vx) < 1200) return false;
                go(vx < 0 ? 1 : -1);
                return true;
            }
        });
        preview.setOnTouchListener((v, e) -> {
            pinch.onTouchEvent(e);
            if (!pinch.isInProgress()) gestures.onTouchEvent(e);
            return true;
        });
    }

    // ---------------------------------------------------------------- settings and keys

    private Page settings() {
        return new Page("PHOTOS", list -> {
            if (index >= 0 && index < photos.size()) action(list, "Edit this photo", () -> {
                closeSheet();
                editCurrent();
            });
            row(list, "Slideshow speed", (interval() / 1000) + " s", () -> push(new Page("SLIDESHOW", l -> {
                for (int s : new int[] {3, 5, 10, 20, 30}) {
                    choice(l, s + " seconds", interval() == s * 1000, () -> prefs.edit().putInt("interval", s * 1000).apply());
                }
            })));
            row(list, "Screen fit", zoom.fill ? "Fill" : "Fit", () -> push(new Page("SCREEN FIT", l -> {
                choice(l, "Fit (whole photo)", !zoom.fill, () -> setFill(false));
                choice(l, "Fill (crop edges)", zoom.fill, () -> setFill(true));
            })));
            toggle(list, "Crossfade", prefs.getBoolean("crossfade", true), on -> prefs.edit().putBoolean("crossfade", on).apply());
            toggle(list, "Ambient backdrop", prefs.getBoolean("ambient", true), on -> {
                prefs.edit().putBoolean("ambient", on).apply();
                if (on && current != null) setBackdrop(current); else clearBackdrop();
            });
            if (StageService.showing(PhotoActivity.class)) {
                danger(list, "Stop showing on monitor", () -> {
                    stopShowing();
                    closeSheet();
                });
            }
        });
    }

    /** Opens the photo on screen in the editor; the original file is never changed. */
    private void editCurrent() {
        if (index < 0 || index >= photos.size()) return;
        startActivity(new Intent(this, EditorActivity.class).setData(photos.get(index)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private void setFill(boolean fill) {
        zoom.fill = fill;
        prefs.edit().putBoolean("fill", fill).apply();
        refreshZoom();
    }

    @Override
    protected boolean onWheelZoom(float factor, MotionEvent e) {
        PointF p = inside(preview, e);
        Bitmap bm = preview.bitmap();
        if (p == null || bm == null) return false;
        zoom.zoomAt(factor, p.x, p.y, preview.getWidth(), preview.getHeight(), bm.getWidth(), bm.getHeight());
        refreshZoom();
        return true;
    }

    /** The wheel alone zooms too: there is nothing to scroll here. */
    @Override
    protected boolean onWheel(float down, float across, MotionEvent e) {
        return down != 0 && onWheelZoom((float) Math.pow(1.15, down), e);
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean used;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_PLUS: case KeyEvent.KEYCODE_EQUALS: case KeyEvent.KEYCODE_MINUS: case KeyEvent.KEYCODE_0:
            case KeyEvent.KEYCODE_S: case KeyEvent.KEYCODE_O: case KeyEvent.KEYCODE_F: case KeyEvent.KEYCODE_E:
            case KeyEvent.KEYCODE_PAGE_UP: case KeyEvent.KEYCODE_PAGE_DOWN:
                used = true;
                break;
            default:
                used = false;
        }
        if (!used || e.getAction() != KeyEvent.ACTION_DOWN) return used;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_PAGE_UP: go(-1); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_PAGE_DOWN: go(1); break;
            case KeyEvent.KEYCODE_SPACE: if (e.getRepeatCount() == 0) toggleSlideshow(); break;
            case KeyEvent.KEYCODE_PLUS: case KeyEvent.KEYCODE_EQUALS: zoom.zoomBy(1.25f); refreshZoom(); break;
            case KeyEvent.KEYCODE_MINUS: zoom.zoomBy(0.8f); refreshZoom(); break;
            case KeyEvent.KEYCODE_0: zoom.reset(); refreshZoom(); break;
            case KeyEvent.KEYCODE_S: stopShowing(); break;
            case KeyEvent.KEYCODE_O: open(); break;
            case KeyEvent.KEYCODE_F: setFill(!zoom.fill); break;
            case KeyEvent.KEYCODE_E: editCurrent(); break;
            default: break;
        }
        wake();
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Coming back after another tool used the monitor: put the photos back on it.
        if (wantMonitor && !photos.isEmpty() && !StageService.showing(PhotoActivity.class)) {
            monitorViews = null;
            stage();
        }
    }

    @Override
    protected void onDestroy() {
        thumbWorker.shutdownNow();
        super.onDestroy();
    }
}
