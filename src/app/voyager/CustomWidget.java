package app.voyager;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.RemoteViews;

/**
 * Home-screen widget: one of your own designs from the widget maker. It is drawn as a picture;
 * clocks and dates are real clocks laid over it, so they keep time by themselves, and each part
 * you gave a tap opens what you chose (on Android 12 and newer; before that, the whole widget does).
 */
public class CustomWidget extends Widgets.Provider {
    static final int ZONES = 10, FONTS_SLOTS = 2;

    static String designOf(Context c, int widgetId) {
        return c.getSharedPreferences("widgets", Context.MODE_PRIVATE).getString("design" + widgetId, null);
    }

    static void assign(Context c, int widgetId, String designId) {
        c.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit().putString("design" + widgetId, designId).apply();
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        new CustomWidget().onUpdate(c, m, new int[] {widgetId});
    }

    /** Redraws every one of your designed widgets, after a design changes. */
    static void refresh(Context c) {
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(app);
            if (m == null) return;
            int[] ids = m.getAppWidgetIds(new ComponentName(app, CustomWidget.class));
            if (ids != null && ids.length > 0) new CustomWidget().onUpdate(app, m, ids);
        } catch (RuntimeException e) {
            Ui.warn("Custom widgets not refreshed", e);
        }
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (WidgetMakerActivity.PINNED.equals(i.getAction())) {
            // The home screen added the widget asked for: show the design it was asked for.
            int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            String design = i.getStringExtra(WidgetMakerActivity.DESIGN);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID && design != null) assign(c, id, design);
            return;
        }
        super.onReceive(c, i);
    }

    @Override
    public void onDeleted(Context c, int[] ids) {
        super.onDeleted(c, ids);
        android.content.SharedPreferences.Editor e = c.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit();
        for (int id : ids) e.remove("design" + id);
        e.apply();
    }

    static Intent intentFor(Context c, int action) {
        switch (action) {
            case 2: return new Intent(c, CalendarActivity.class);
            case 3: return new Intent(c, CalendarActivity.class).putExtra(CalendarActivity.NEW_EVENT, true);
            case 4: return new Intent(c, NotesActivity.class);
            case 5: return new Intent(c, NotesActivity.class).putExtra(NotesActivity.NEW, true);
            case 6: return new Intent(c, FilesActivity.class);
            case 7: return new Intent(c, WriteActivity.class);
            case 8: return new Intent(c, PhotoActivity.class);
            case 9: return new Intent(c, DrawActivity.class);
            case 10: return new Intent(c, PlayerActivity.class);
            case 11: return new Intent(c, PdfMakerActivity.class);
            default: return new Intent(c, HomeActivity.class);
        }
    }

    @Override
    RemoteViews build(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_custom);
        int[] px = Widgets.pixels(c, m, id, 250, 125);
        int W = px[0], H = px[1];
        WidgetDesign d = WidgetDesign.load(c, designOf(c, id));
        Bitmap pic = Bitmap.createBitmap(Math.max(1, W), Math.max(1, H), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(pic);
        if (d == null) {
            // No design (yet, or it was deleted): an invitation to make one.
            WidgetDesign hint = new WidgetDesign();
            WidgetDesign.Element t = new WidgetDesign.Element(WidgetDesign.TEXT);
            t.text = "Tap to choose a design";
            t.w = 0.9f;
            t.size = Math.min(0.09f, 0.09f * H / (float) Math.max(1, W) * 2);
            t.color = 0xCCFFF1E0;
            hint.elements.add(t);
            hint.draw(c, cv, W, H, true);
            v.setImageViewBitmap(R.id.picture, pic);
            v.setOnClickPendingIntent(android.R.id.background, Widgets.activity(c, 5000 + id,
                    new Intent(c, WidgetMakerActivity.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)));
            return v;
        }
        // The design keeps its shape, as large as fits.
        float aspect = d.aspect();
        float dw = Math.min(W, H / aspect), dh = dw * aspect;
        float ox = (W - dw) / 2, oy = (H - dh) / 2;
        // From the picture's pixels to the widget's real ones.
        float f = c.getResources().getDisplayMetrics().density / (px[2] / 100f);
        // Analog clocks the home screen turns by itself, from Android 12; drawn as they are now before it.
        java.util.ArrayList<WidgetDesign.Element> turning = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            for (WidgetDesign.Element e : d.elements) {
                if (e.type != WidgetDesign.ANALOG || e.hidden || turning.size() >= ANALOGS.length) continue;
                turning.add(e);
                e.hidden = true;
            }
        }
        cv.translate(ox, oy);
        d.draw(c, cv, dw, dh, false);
        for (int i = 0; i < turning.size(); i++) {
            WidgetDesign.Element e = turning.get(i);
            e.hidden = false;
            RectF b = WidgetDesign.box(c, e, dw, dh);
            float side = Math.min(b.width(), b.height());
            int s = Math.max(1, Math.round(side * f));
            float cx = (b.centerX() + ox) * f, cy = (b.centerY() + oy) * f;
            int vid = ANALOGS[i];
            v.setViewVisibility(vid, View.VISIBLE);
            v.setViewLayoutMargin(vid, RemoteViews.MARGIN_LEFT, cx - s / 2f, TypedValue.COMPLEX_UNIT_PX);
            v.setViewLayoutMargin(vid, RemoteViews.MARGIN_TOP, cy - s / 2f, TypedValue.COMPLEX_UNIT_PX);
            v.setViewLayoutWidth(vid, s, TypedValue.COMPLEX_UNIT_PX);
            v.setViewLayoutHeight(vid, s, TypedValue.COMPLEX_UNIT_PX);
            v.setIcon(vid, "setDial", android.graphics.drawable.Icon.createWithBitmap(analogPart(e, s, 1)));
            v.setIcon(vid, "setHourHand", android.graphics.drawable.Icon.createWithBitmap(analogPart(e, s, 4)));
            v.setIcon(vid, "setMinuteHand", android.graphics.drawable.Icon.createWithBitmap(analogPart(e, s, 8)));
        }

        int[] used = new int[WidgetDesign.FONTS.length];
        for (WidgetDesign.Element e : d.elements) {
            if (!e.ticks() || e.hidden) continue;
            int slot = used[e.font]++;
            if (slot >= FONTS_SLOTS) {
                // More clocks in one font than there are places: drawn, and kept fresh by updates.
                WidgetDesign.drawElement(c, cv, e, dw, dh);
                continue;
            }
            int vid = clockId(c, e.font, slot);
            RectF b = WidgetDesign.box(c, e, dw, dh);
            b.offset(ox, oy);
            v.setViewVisibility(vid, View.VISIBLE);
            v.setViewPadding(vid, Math.round(b.left * f), Math.round(b.top * f), Math.round((W - b.right) * f), 0);
            v.setTextViewTextSize(vid, TypedValue.COMPLEX_UNIT_PX, e.size * dw * f);
            v.setTextColor(vid, WidgetDesign.withOpacity(e.color, e.opacity));
            int g = e.align == 0 ? Gravity.START : e.align == 2 ? Gravity.END : Gravity.CENTER_HORIZONTAL;
            v.setInt(vid, "setGravity", Gravity.TOP | g);
            if (e.type == WidgetDesign.CLOCK) {
                v.setCharSequence(vid, "setFormat12Hour", "h:mm");
                v.setCharSequence(vid, "setFormat24Hour", "HH:mm");
            } else {
                String fmt = WidgetDesign.dateFormat(e.format);
                v.setCharSequence(vid, "setFormat12Hour", fmt);
                v.setCharSequence(vid, "setFormat24Hour", fmt);
            }
        }
        v.setImageViewBitmap(R.id.picture, pic);

        // Taps: the whole widget, then each part with its own, the top ones last so they win.
        if (d.action > 0) v.setOnClickPendingIntent(android.R.id.background, Widgets.activity(c, 5000 + id, intentFor(c, d.action)));
        if (Build.VERSION.SDK_INT >= 31) {
            int zone = 0;
            for (WidgetDesign.Element e : d.elements) {
                if (e.action <= 0 || e.hidden || zone >= ZONES) continue;
                RectF b = WidgetDesign.box(c, e, dw, dh);
                if (!e.ticks() && e.angle != 0) {
                    Matrix m2 = new Matrix();
                    m2.setRotate(e.angle, b.centerX(), b.centerY());
                    m2.mapRect(b);
                }
                b.offset(ox, oy);
                int zid = zoneId(c, zone);
                v.setViewVisibility(zid, View.VISIBLE);
                v.setViewLayoutMargin(zid, RemoteViews.MARGIN_LEFT, b.left * f, TypedValue.COMPLEX_UNIT_PX);
                v.setViewLayoutMargin(zid, RemoteViews.MARGIN_TOP, b.top * f, TypedValue.COMPLEX_UNIT_PX);
                v.setViewLayoutWidth(zid, b.width() * f, TypedValue.COMPLEX_UNIT_PX);
                v.setViewLayoutHeight(zid, b.height() * f, TypedValue.COMPLEX_UNIT_PX);
                v.setOnClickPendingIntent(zid, Widgets.activity(c, 6000 + id * ZONES + zone, intentFor(c, e.action)));
                zone++;
            }
        } else if (d.action <= 0) {
            // No places to tap here: the first part with a tap answers for the whole widget.
            for (WidgetDesign.Element e : d.elements) if (e.action > 0) {
                v.setOnClickPendingIntent(android.R.id.background, Widgets.activity(c, 5000 + id, intentFor(c, e.action)));
                break;
            }
        }
        return v;
    }

    private static final int[] ANALOGS = {R.id.analog_0, R.id.analog_1};

    /** One layer of an analog clock, side pixels square: 1 the face, 4 the hour hand, 8 the minute hand, upright. */
    static Bitmap analogPart(WidgetDesign.Element e, int side, int what) {
        Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        WidgetDesign.drawAnalog(new Canvas(b), e, new RectF(0, 0, side, side), java.time.LocalTime.MIDNIGHT, what == 8, what);
        return b;
    }

    private static final int[][] CLOCKS = {
            {R.id.clock_0_0, R.id.clock_0_1},
            {R.id.clock_1_0, R.id.clock_1_1},
            {R.id.clock_2_0, R.id.clock_2_1},
            {R.id.clock_3_0, R.id.clock_3_1},
            {R.id.clock_4_0, R.id.clock_4_1},
            {R.id.clock_5_0, R.id.clock_5_1},
            {R.id.clock_6_0, R.id.clock_6_1}};
    private static final int[] ZONE_IDS = {R.id.zone_0, R.id.zone_1, R.id.zone_2, R.id.zone_3, R.id.zone_4, R.id.zone_5, R.id.zone_6, R.id.zone_7, R.id.zone_8, R.id.zone_9};

    static int clockId(Context c, int font, int slot) { return CLOCKS[font][slot]; }

    static int zoneId(Context c, int zone) { return ZONE_IDS[zone]; }
}
