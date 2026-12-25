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
    static final int ZONES = 24, FONTS_SLOTS = 2;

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
            for (Class<?> k : new Class<?>[] {CustomWidget.class, SlimWidget.class}) {
                int[] ids = m.getAppWidgetIds(new ComponentName(app, k));
                if (ids != null && ids.length > 0) new CustomWidget().onUpdate(app, m, ids);
            }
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
        if (MUSIC.equals(i.getAction())) {
            Phone.control(c, i.getIntExtra(SPOT, Phone.PLAY_PAUSE));
            // The music app answers in a moment; the widget then shows it.
            final PendingResult pending = goAsync();
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                Widgets.refreshAll(c);
                if (pending != null) pending.finish();
            }, 600);
            return;
        }
        if (PLAY.equals(i.getAction())) {
            play(c, i.getStringExtra(WidgetMakerActivity.DESIGN), i.getIntExtra(PART, -1), i.getIntExtra(SPOT, 0));
            return;
        }
        if (TICK.equals(i.getAction())) {
            // A new minute: draw the widgets again; those with an analog clock ask for the next one.
            refresh(c);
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
            case 12: return new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS);
            default: return new Intent(c, HomeActivity.class);
        }
    }

    @Override
    RemoteViews build(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_custom);
        int[] px = Widgets.pixels(c, m, id, 250, 125);
        int W = px[0], H = px[1];
        WidgetDesign d = WidgetDesign.load(c, designOf(c, id));
        if (d != null) for (int k = 0; k < d.elements.size(); k++) {
            Long at = Toys.started.get(d.id + ":" + k);
            if (at != null) d.elements.get(k).playedAt = at;
        }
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
        cv.translate(ox, oy);
        d.draw(c, cv, dw, dh, false);
        // Analog clocks are drawn into the picture, so they show on every home screen; the
        // widget is drawn again at each new minute while there is one.
        boolean analog = false;
        // Earbuds' battery is looked at again each minute too.
        for (WidgetDesign.Element e : d.elements) if ((e.type == WidgetDesign.ANALOG || e.type == WidgetDesign.BUDS) && !e.hidden) analog = true;
        if (analog) tickNextMinute(c);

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
            for (int index = 0; index < d.elements.size(); index++) {
                WidgetDesign.Element e = d.elements.get(index);
                if (e.hidden || zone >= ZONES) continue;
                if (e.type == WidgetDesign.MUSIC) {
                    RectF b = WidgetDesign.box(c, e, dw, dh);
                    boolean allowed = Phone.musicAllowed(c);
                    if (allowed) for (int k = 0; k < 3 && zone < ZONES; k++) {
                        RectF r = new RectF(Phone.musicButtons(e, b)[k]);
                        r.inset(-r.width() * 0.2f, -r.height() * 0.2f);
                        int zid = place(c, v, zone, r, ox, oy, f);
                        Intent mi = new Intent(c, CustomWidget.class).setAction(MUSIC).putExtra(SPOT, k);
                        v.setOnClickPendingIntent(zid, android.app.PendingIntent.getBroadcast(c, 800_000 + k, mi,
                                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE));
                        zone++;
                    }
                    if (zone < ZONES) {
                        // The cover and the words open the app playing, or the settings to allow it.
                        RectF top = new RectF(b.left, b.top, b.right, allowed ? Phone.musicButtons(e, b)[0].top : b.bottom);
                        if (allowed && e.format != 1 && b.width() > b.height() * 1.6f) top = new RectF(b.left, b.top, b.left + b.height(), b.bottom);
                        int zid = place(c, v, zone, top, ox, oy, f);
                        Phone.Song song = allowed ? Phone.song(c) : null;
                        if (song != null && song.open != null) v.setOnClickPendingIntent(zid, song.open);
                        else v.setOnClickPendingIntent(zid, Widgets.activity(c, 6000 + id * ZONES + zone,
                                new Intent(allowed ? android.provider.Settings.ACTION_SOUND_SETTINGS : "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));
                        zone++;
                    }
                    continue;
                }
                if (plays(e)) {
                    RectF b = WidgetDesign.box(c, e, dw, dh);
                    for (float[] z : Toys.zones(c, e, b, dw)) {
                        if (zone >= ZONES) break;
                        int zid = zoneId(c, zone);
                        v.setViewVisibility(zid, View.VISIBLE);
                        v.setViewLayoutMargin(zid, RemoteViews.MARGIN_LEFT, (z[0] + ox) * f, TypedValue.COMPLEX_UNIT_PX);
                        v.setViewLayoutMargin(zid, RemoteViews.MARGIN_TOP, (z[1] + oy) * f, TypedValue.COMPLEX_UNIT_PX);
                        v.setViewLayoutWidth(zid, (z[2] - z[0]) * f, TypedValue.COMPLEX_UNIT_PX);
                        v.setViewLayoutHeight(zid, (z[3] - z[1]) * f, TypedValue.COMPLEX_UNIT_PX);
                        v.setOnClickPendingIntent(zid, playIntent(c, id, zone, d.id, index, (int) z[4]));
                        zone++;
                    }
                    continue;
                }
                if (e.action <= 0) continue;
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
            // No places to tap here: the first toy, or the first part with a tap, answers for the whole widget.
            boolean toy = false;
            for (int index = 0; index < d.elements.size() && !toy; index++) {
                WidgetDesign.Element e = d.elements.get(index);
                if (!plays(e) || e.type == WidgetDesign.CHECKLIST || e.type == WidgetDesign.BUBBLES || e.type == WidgetDesign.COUNTER) continue;
                v.setOnClickPendingIntent(android.R.id.background, playIntent(c, id, 0, d.id, index, 0));
                toy = true;
            }
            if (!toy) for (WidgetDesign.Element e : d.elements) if (e.action > 0) {
                v.setOnClickPendingIntent(android.R.id.background, Widgets.activity(c, 5000 + id, intentFor(c, e.action)));
                break;
            }
        }
        return v;
    }

    static final String TICK = "app.voyager.CLOCK_TICK";
    static final String PLAY = "app.voyager.PLAY", PART = "part", SPOT = "spot", MUSIC = "app.voyager.MUSIC";

    /**
     * A tap on a toy or a checklist line: it changes and is kept. A spinner, die or coin then moves
     * for a moment, the widget drawn again several times a second until it settles.
     */
    void play(Context c, String design, int index, int spot) {
        if (design == null || !Toys.playSaved(c, design, index, spot)) return;
        WidgetDesign d = WidgetDesign.load(c, design);
        boolean moves = d != null && index < d.elements.size() && Toys.moves(d.elements.get(index).type);
        if (!moves) {
            refresh(c);
            return;
        }
        String key = design + ":" + index;
        long start = android.os.SystemClock.uptimeMillis();
        Toys.started.put(key, start);
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                for (long k = 0; k < Toys.WIDGET_MS / 160; k++) {
                    refresh(c);
                    Thread.sleep(160);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                Toys.started.remove(key);
                refresh(c);
                if (pending != null) pending.finish();
            }
        }, "toy").start();
    }

    /**
     * Asks to be woken at the start of the next minute to move the hands. Not a wake-up alarm:
     * while the screen is off it waits, so a sleeping phone is not kept busy.
     */
    static void tickNextMinute(Context c) {
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(c, CustomWidget.class).setAction(TICK);
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, 4242, i,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            long now = System.currentTimeMillis(), next = now - now % 60_000 + 60_000 + 200;
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExact(android.app.AlarmManager.RTC, next, pi);
            else am.setWindow(android.app.AlarmManager.RTC, next, 15_000, pi);
        } catch (RuntimeException e) {
            Ui.warn("Clock tick not set", e);
        }
    }

    private static final int[][] CLOCKS = {
            {R.id.clock_0_0, R.id.clock_0_1},
            {R.id.clock_1_0, R.id.clock_1_1},
            {R.id.clock_2_0, R.id.clock_2_1},
            {R.id.clock_3_0, R.id.clock_3_1},
            {R.id.clock_4_0, R.id.clock_4_1},
            {R.id.clock_5_0, R.id.clock_5_1},
            {R.id.clock_6_0, R.id.clock_6_1}};
    private static final int[] ZONE_IDS = {R.id.zone_0, R.id.zone_1, R.id.zone_2, R.id.zone_3, R.id.zone_4, R.id.zone_5, R.id.zone_6, R.id.zone_7, R.id.zone_8, R.id.zone_9,
            R.id.zone_10, R.id.zone_11, R.id.zone_12, R.id.zone_13, R.id.zone_14, R.id.zone_15, R.id.zone_16, R.id.zone_17, R.id.zone_18, R.id.zone_19, R.id.zone_20, R.id.zone_21, R.id.zone_22, R.id.zone_23};

    static int clockId(Context c, int font, int slot) { return CLOCKS[font][slot]; }

    /** Shows a place to tap, over part of the widget. */
    private static int place(Context c, RemoteViews v, int zone, RectF r, float ox, float oy, float f) {
        int zid = zoneId(c, zone);
        v.setViewVisibility(zid, View.VISIBLE);
        v.setViewLayoutMargin(zid, RemoteViews.MARGIN_LEFT, (r.left + ox) * f, TypedValue.COMPLEX_UNIT_PX);
        v.setViewLayoutMargin(zid, RemoteViews.MARGIN_TOP, (r.top + oy) * f, TypedValue.COMPLEX_UNIT_PX);
        v.setViewLayoutWidth(zid, r.width() * f, TypedValue.COMPLEX_UNIT_PX);
        v.setViewLayoutHeight(zid, r.height() * f, TypedValue.COMPLEX_UNIT_PX);
        return zid;
    }

    /** Parts played with on the home screen: toys, and checklists with no other tap. */
    static boolean plays(WidgetDesign.Element e) {
        return Toys.isToy(e.type) || (e.type == WidgetDesign.CHECKLIST && e.action <= 0);
    }

    static android.app.PendingIntent playIntent(Context c, int widget, int zone, String design, int index, int spot) {
        Intent i = new Intent(c, CustomWidget.class).setAction(PLAY).putExtra(WidgetMakerActivity.DESIGN, design)
                .putExtra(PART, index).putExtra(SPOT, spot);
        return android.app.PendingIntent.getBroadcast(c, 700_000 + (widget % 2000) * ZONES + zone, i,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
    }

    static int zoneId(Context c, int zone) { return ZONE_IDS[zone]; }
}
