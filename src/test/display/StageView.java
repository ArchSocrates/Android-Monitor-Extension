package test.display;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PointF;
import android.view.View;

import java.util.List;

/** Draws a picture or page with the shared zoom, plus any ink on top. */
final class StageView extends View {
    private Bitmap bitmap;
    private List<Stroke> strokes;
    private final Zoom zoom;
    private final float[] lay = new float[3];
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean pageShadow;

    StageView(Context c, Zoom zoom) {
        super(c);
        this.zoom = zoom;
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        shadow.setColor(0x66000000);
    }

    void setBitmap(Bitmap b) {
        bitmap = b;
        invalidate();
    }

    Bitmap bitmap() { return bitmap; }

    void setStrokes(List<Stroke> s) {
        strokes = s;
        invalidate();
    }

    void setPageShadow(boolean on) { pageShadow = on; }

    /** Converts a touch point to fractions of the image, or null outside it. */
    PointF toImage(float x, float y) {
        if (bitmap == null) return null;
        zoom.layout(getWidth(), getHeight(), bitmap.getWidth(), bitmap.getHeight(), lay);
        float u = (x - lay[1]) / lay[0] / bitmap.getWidth(), v = (y - lay[2]) / lay[0] / bitmap.getHeight();
        return new PointF(u, v);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (bitmap == null || getWidth() == 0) return;
        int bw = bitmap.getWidth(), bh = bitmap.getHeight();
        zoom.layout(getWidth(), getHeight(), bw, bh, lay);
        c.save();
        c.translate(lay[1], lay[2]);
        c.scale(lay[0], lay[0]);
        if (pageShadow) {
            float d = 6 / lay[0];
            c.drawRect(d, d, bw + d, bh + d, shadow);
        }
        c.drawBitmap(bitmap, 0, 0, image);
        if (strokes != null) {
            for (Stroke s : strokes) {
                ink.setColor(s.color);
                ink.setStrokeWidth(s.width * bw);
                c.drawPath(s.path(bw, bh), ink);
            }
        }
        c.restore();
    }
}
