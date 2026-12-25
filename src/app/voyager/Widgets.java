package app.voyager;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.RemoteViews;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Home-screen widgets: an agenda, a month, notes and files. Built for Android 12 and newer
 * (scrolling lists, the launcher's own corners, sizes in cells), tablets included; older
 * versions get the same widgets with a fixed number of rows. Everything shown is read from
 * the device; the widgets refresh when the calendar, notes or recent files change, when the
 * day changes, and every half hour.
 */
final class Widgets {
    private Widgets() { }

    static final String REFRESH = "app.voyager.widgets.REFRESH";
    static final String PREV = "app.voyager.widgets.PREV", NEXT = "app.voyager.widgets.NEXT";
    static final int CREAM = 0xFFF6ECDF, OCHRE = 0xFFE3A857;

    /** While a look is being chosen: the widget it is for, drawn with this look instead of its saved one. */
    static WidgetStyle preview;
    static int previewId = -1;

    /** What each widget last showed, for the tests. */
    static final android.util.SparseArray<RemoteViews> last = new android.util.SparseArray<>();

    /** Base for Voyager's widgets: draws each one, and answers refreshes and the month buttons. */
    abstract static class Provider extends AppWidgetProvider {
        abstract RemoteViews build(Context c, AppWidgetManager m, int id);

        @Override
        public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
            for (int id : ids) {
                try {
                    RemoteViews v = build(c, m, id);
                    last.put(id, v);
                    m.updateAppWidget(id, v);
                } catch (RuntimeException e) {
                    Ui.warn("Widget could not be drawn", e);
                }
            }
            scheduleMidnight(c);
        }

        @Override
        public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
            // Resized: the month picture and the number of rows follow the new size.
            onUpdate(c, m, new int[] {id});
        }

        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (REFRESH.equals(a)) {
                refreshAll(c);
                return;
            }
            if (PREV.equals(a) || NEXT.equals(a)) {
                int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0);
                String key = "month" + id;
                android.content.SharedPreferences p = c.getSharedPreferences("widgets", Context.MODE_PRIVATE);
                p.edit().putInt(key, p.getInt(key, 0) + (NEXT.equals(a) ? 1 : -1)).apply();
                onUpdate(c, AppWidgetManager.getInstance(c), new int[] {id});
                return;
            }
            super.onReceive(c, i);
        }

        @Override
        public void onDeleted(Context c, int[] ids) {
            android.content.SharedPreferences.Editor e = c.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit();
            for (int id : ids) e.remove("month" + id);
            e.apply();
            for (int id : ids) WidgetStyle.forget(c, id);
        }
    }

    @SuppressWarnings("unchecked")
    static final Class<? extends Provider>[] ALL = new Class[] {AgendaWidget.class, MonthWidget.class, NotesWidget.class, FilesWidget.class};

    /** Every widget to redraw when something changes: the four above and your own designs. */
    @SuppressWarnings("unchecked")
    static final Class<? extends Provider>[] EVERY = new Class[] {AgendaWidget.class, MonthWidget.class, NotesWidget.class, FilesWidget.class,
            CustomWidget.class, SlimWidget.class};

    /** Redraws every Voyager widget on the home screen. Cheap when there are none. */
    static void refreshAll(Context c) {
        WidgetDesign.liveStamp++;
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        AppWidgetManager m;
        try {
            m = AppWidgetManager.getInstance(app);
        } catch (RuntimeException e) {
            return;
        }
        if (m == null) return;
        for (Class<? extends Provider> k : EVERY) {
            int[] ids = m.getAppWidgetIds(new ComponentName(app, k));
            if (ids == null || ids.length == 0) continue;
            try {
                k.getDeclaredConstructor().newInstance().onUpdate(app, m, ids);
            } catch (ReflectiveOperationException e) {
                Ui.warn("Widget provider unavailable", e);
            }
        }
    }

    /** Asks for a refresh just after midnight, so "today" moves on. */
    static void scheduleMidnight(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long at = LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() + 30_000;
        PendingIntent p = PendingIntent.getBroadcast(c, 900, new Intent(c, AgendaWidget.class).setAction(REFRESH),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.set(AlarmManager.RTC, at, p);
    }

    // ---------------------------------------------------------------- shared pieces

    static boolean lists() { return Build.VERSION.SDK_INT >= 31; }

    /** One of Voyager's line icons as a picture, since widgets cannot hold custom views. */
    static Bitmap icon(Context c, int type, int sizeDp, int color) {
        int px = Math.max(1, Math.round(sizeDp * c.getResources().getDisplayMetrics().density));
        if (Ui.dp(1) <= 0) Ui.init(c);
        GlyphIcon g = new GlyphIcon(c, type, false, 0.8f);
        g.setColor(color);
        g.measure(View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY));
        g.layout(0, 0, px, px);
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        g.draw(new Canvas(b));
        return b;
    }

    static PendingIntent activity(Context c, int code, Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** For a list's items, which fill in their own details. Must be changeable on Android 12 and newer. */
    static PendingIntent template(Context c, int code, Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        return PendingIntent.getActivity(c, code, i, flags);
    }

    /** How many rows fit, for Android versions without scrolling lists in widgets. */
    static int rowsThatFit(AppWidgetManager m, int id, int headerDp, int rowDp) {
        Bundle o = m.getAppWidgetOptions(id);
        int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
        if (h <= 0) h = 180;
        return Math.max(1, Math.min(8, (h - headerDp) / rowDp));
    }

    /**
     * Fills a list: a scrolling list on Android 12 and newer, or rows added one by one before.
     * Each item opens through the template, with its own details filled in.
     */
    static void fill(Context c, RemoteViews v, List<RemoteViews> items, List<Intent> fills, int viewTypes, int fitRows,
            Class<?> target, int code, int[] itemIds) {
        PendingIntent template = template(c, code, new Intent(c, target));
        boolean none = items.isEmpty();
        v.setViewVisibility(R.id.empty, none ? View.VISIBLE : View.GONE);
        if (lists()) {
            v.setViewVisibility(R.id.list, none ? View.GONE : View.VISIBLE);
            v.setViewVisibility(R.id.rows, View.GONE);
            RemoteViews.RemoteCollectionItems.Builder b = new RemoteViews.RemoteCollectionItems.Builder();
            for (int i = 0; i < items.size(); i++) {
                RemoteViews item = items.get(i);
                Intent f = fills.get(i);
                if (f != null) for (int id : itemIds) item.setOnClickFillInIntent(id, f);
                b.addItem(i, item);
            }
            b.setViewTypeCount(viewTypes).setHasStableIds(true);
            v.setRemoteAdapter(R.id.list, b.build());
            v.setPendingIntentTemplate(R.id.list, template);
        } else {
            v.setViewVisibility(R.id.list, View.GONE);
            v.setViewVisibility(R.id.rows, none ? View.GONE : View.VISIBLE);
            v.removeAllViews(R.id.rows);
            for (int i = 0; i < Math.min(fitRows, items.size()); i++) {
                RemoteViews item = items.get(i);
                Intent f = fills.get(i);
                if (f != null) {
                    // No templates here: each row gets its own way in.
                    Intent own = new Intent(f).setClass(c, target);
                    for (int id : itemIds) item.setOnClickPendingIntent(id, activity(c, code * 100 + i, own));
                }
                v.addView(R.id.rows, item);
            }
        }
    }

    /** This widget's size in pixels for its pictures, kept within what a widget may hold. */
    static int[] pixels(Context c, AppWidgetManager m, int id, int wDefault, int hDefault) {
        Bundle o = m.getAppWidgetOptions(id);
        boolean land = c.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int wDp = o == null ? 0 : o.getInt(land ? AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH : AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
        int hDp = o == null ? 0 : o.getInt(land ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT : AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
        if (wDp <= 0) wDp = wDefault;
        if (hDp <= 0) hDp = hDefault;
        float scale = Math.min(c.getResources().getDisplayMetrics().density, 2f);
        // A big widget on a tablet: fewer pixels per dp, so two pictures stay under the limit.
        while (wDp * hDp * scale * scale > 900_000 && scale > 1) scale -= 0.25f;
        return new int[] {Math.round(wDp * scale), Math.round(hDp * scale), Math.round(scale * 100)};
    }

    /** Puts this widget's own look on it (see {@link WidgetStyle}) and returns it, for the text colours. */
    static WidgetStyle styled(Context c, AppWidgetManager m, int id, RemoteViews v, int wDefault, int hDefault) {
        WidgetStyle st = preview != null && previewId == id ? preview : WidgetStyle.load(c, id);
        int[] px = pixels(c, m, id, wDefault, hDefault);
        float radius = 24 * px[2] / 100f;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                radius = c.getResources().getDimension(android.R.dimen.system_app_widget_background_radius) * (px[2] / 100f)
                        / c.getResources().getDisplayMetrics().density;
            } catch (RuntimeException ignored) {
                // Older resources: keep 24dp.
            }
        }
        try {
            v.setImageViewBitmap(R.id.style_bg, st.background(c, px[0], px[1], radius));
            Bitmap deco = st.stickers(c, px[0], px[1]);
            if (deco != null) v.setImageViewBitmap(R.id.style_deco, deco);
            v.setViewVisibility(R.id.style_deco, deco != null ? View.VISIBLE : View.GONE);
        } catch (RuntimeException | OutOfMemoryError e) {
            Ui.warn("Widget style could not be drawn", e);
        }
        return st;
    }

    /** Text and buttons on a light widget: dark text and darker glass. */
    static void ink(RemoteViews v, WidgetStyle st, int[] primary, int[] secondary, int[] faint, int[] accent, int[] buttons) {
        for (int i : primary) v.setTextColor(i, st.primary());
        for (int i : secondary) v.setTextColor(i, st.secondary());
        for (int i : faint) v.setTextColor(i, st.faint());
        for (int i : accent) v.setTextColor(i, st.accentColor());
        if (st.darkInk()) for (int i : buttons) v.setInt(i, "setBackgroundResource", R.drawable.widget_button_bg_dark);
    }

    static void inkItem(RemoteViews r, WidgetStyle st, int item, int primary, int secondary) {
        r.setTextColor(primary, st.primary());
        if (secondary != 0) r.setTextColor(secondary, st.secondary());
        if (st.darkInk()) r.setInt(item, "setBackgroundResource", R.drawable.widget_item_bg_dark);
    }

    // ---------------------------------------------------------------- the agenda

    static RemoteViews agenda(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_agenda);
        WidgetStyle st = styled(c, m, id, v, 250, 250);
        ink(v, st, new int[] {R.id.day_number}, new int[] {R.id.month}, new int[] {R.id.empty}, new int[] {R.id.weekday}, new int[] {R.id.add});
        LocalDate today = LocalDate.now();
        Locale l = Locale.getDefault();
        v.setTextViewText(R.id.day_number, String.valueOf(today.getDayOfMonth()));
        v.setTextViewText(R.id.weekday, today.getDayOfWeek().getDisplayName(TextStyle.FULL, l));
        v.setTextViewText(R.id.month, today.format(DateTimeFormatter.ofPattern("MMMM yyyy", l)));
        v.setImageViewBitmap(R.id.add, icon(c, GlyphIcon.ADD, 22, st.primary()));
        v.setOnClickPendingIntent(R.id.add, activity(c, 101, new Intent(c, CalendarActivity.class).putExtra(CalendarActivity.NEW_EVENT, true)));
        v.setOnClickPendingIntent(R.id.header, activity(c, 102, new Intent(c, CalendarActivity.class)));

        CalendarStore store = CalendarStore.open(c);
        long from = System.currentTimeMillis();
        long to = store.startOfDay(today.plusDays(14));
        List<CalendarStore.Occurrence> list = new ArrayList<>();
        for (CalendarStore.Occurrence o : store.between(store.startOfDay(today), to)) {
            if (o.end > from || o.event.allDay) list.add(o);
        }
        list.sort((a, b) -> {
            int d = store.dateOf(a.start).compareTo(store.dateOf(b.start));
            return d != 0 ? d : a.compareTo(b);
        });
        ArrayList<RemoteViews> items = new ArrayList<>();
        ArrayList<Intent> fills = new ArrayList<>();
        LocalDate shownDay = null;
        for (CalendarStore.Occurrence o : list) {
            if (items.size() >= 40) break;
            LocalDate d = store.dateOf(o.start);
            if (d.isBefore(today)) d = today;
            if (!d.equals(shownDay)) {
                shownDay = d;
                RemoteViews h = new RemoteViews(c.getPackageName(), R.layout.widget_agenda_day);
                String label = d.equals(today) ? "TODAY" : d.equals(today.plusDays(1)) ? "TOMORROW"
                        : d.format(DateTimeFormatter.ofPattern("EEE d MMM", l)).toUpperCase(l);
                h.setTextViewText(R.id.label, label);
                h.setTextColor(R.id.label, st.accentColor());
                items.add(h);
                fills.add(new Intent().putExtra(CalendarActivity.DAY, store.startOfDay(d)));
            }
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_agenda_item);
            r.setTextViewText(R.id.title, CalendarViews.label(o));
            r.setTextViewText(R.id.when, when(c, o) + (o.event.place.isEmpty() ? "" : "  ·  " + o.event.place));
            r.setInt(R.id.bar, "setBackgroundColor", store.colorOf(o.event));
            inkItem(r, st, R.id.item, R.id.title, R.id.when);
            if (o.done()) r.setTextColor(R.id.title, st.faint());
            items.add(r);
            fills.add(new Intent().putExtra(CalendarActivity.DAY, store.startOfDay(d)));
        }
        fill(c, v, items, fills, 2, rowsThatFit(m, id, 80, 30),
                CalendarActivity.class, 103, new int[] {R.id.item, R.id.label});
        return v;
    }

    private static String when(Context c, CalendarStore.Occurrence o) {
        if (o.event.allDay) return "All day";
        int f = DateUtils.FORMAT_SHOW_TIME;
        return DateUtils.formatDateTime(c, o.start, f) + " – " + DateUtils.formatDateTime(c, o.end, f);
    }

    // ---------------------------------------------------------------- the month

    static RemoteViews month(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_month);
        WidgetStyle st = styled(c, m, id, v, 300, 280);
        ink(v, st, new int[] {R.id.month_title}, new int[0], new int[0], new int[0], new int[] {R.id.prev, R.id.next, R.id.add});
        int offset = c.getSharedPreferences("widgets", Context.MODE_PRIVATE).getInt("month" + id, 0);
        YearMonth ym = YearMonth.now().plusMonths(offset);
        Locale l = Locale.getDefault();
        v.setTextViewText(R.id.month_title, ym.format(DateTimeFormatter.ofPattern("MMMM yyyy", l)));
        v.setImageViewBitmap(R.id.prev, icon(c, GlyphIcon.BACK, 18, st.primary()));
        v.setImageViewBitmap(R.id.next, icon(c, GlyphIcon.NEXT, 18, st.primary()));
        v.setImageViewBitmap(R.id.add, icon(c, GlyphIcon.ADD, 18, st.primary()));
        v.setOnClickPendingIntent(R.id.prev, PendingIntent.getBroadcast(c, 2000 + id * 2,
                new Intent(c, MonthWidget.class).setAction(PREV).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        v.setOnClickPendingIntent(R.id.next, PendingIntent.getBroadcast(c, 2001 + id * 2,
                new Intent(c, MonthWidget.class).setAction(NEXT).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        v.setOnClickPendingIntent(R.id.add, activity(c, 201, new Intent(c, CalendarActivity.class).putExtra(CalendarActivity.NEW_EVENT, true)));
        CalendarStore store = CalendarStore.open(c);
        long first = store.startOfDay(ym.atDay(1));
        v.setOnClickPendingIntent(R.id.grid, activity(c, 202 + id, new Intent(c, CalendarActivity.class)
                .putExtra(CalendarActivity.DAY, offset == 0 ? store.startOfDay(LocalDate.now()) : first)));

        Bundle o = m.getAppWidgetOptions(id);
        float density = c.getResources().getDisplayMetrics().density;
        int wDp = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0);
        int hDp = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
        if (wDp <= 0) wDp = 300;
        if (hDp <= 0) hDp = 280;
        // The picture fits under the title; kept small enough for the widget's memory limit.
        float scale = Math.min(density, 2.5f);
        int w = Math.round((wDp - 24) * scale), h = Math.round((hDp - 24 - 44) * scale);
        v.setImageViewBitmap(R.id.grid, monthPicture(c, store, ym, Math.max(160, w), Math.max(140, h), scale, st));
        return v;
    }

    /** The month as a picture: weekday letters, the days, today ringed, and up to three dots for events. */
    static Bitmap monthPicture(Context c, CalendarStore store, YearMonth ym, int w, int h, float scale) {
        return monthPicture(c, store, ym, w, h, scale, new WidgetStyle());
    }

    static Bitmap monthPicture(Context c, CalendarStore store, YearMonth ym, int w, int h, float scale, WidgetStyle st) {
        int ink = st.primary(), dim = st.secondary(), faint = st.darkInk() ? 0x4022170F : 0x40FFF1E0;
        int weekendInk = st.darkInk() ? 0xCC5A3D22 : 0xCCE3C9A8, todayFill = st.accentColor();
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setTextAlign(Paint.Align.CENTER);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        DayOfWeek start = WeekFields.of(Locale.getDefault()).getFirstDayOfWeek();
        LocalDate today = LocalDate.now();
        LocalDate first = ym.atDay(1);
        int lead = (first.getDayOfWeek().getValue() - start.getValue() + 7) % 7;
        LocalDate gridStart = first.minusDays(lead);
        int weeks = (int) Math.ceil((lead + ym.lengthOfMonth()) / 7.0);
        float headH = 18 * scale;
        float cellW = w / 7f, cellH = (h - headH) / weeks;
        text.setTextSize(10.5f * scale);
        text.setColor(dim);
        for (int i = 0; i < 7; i++) {
            DayOfWeek d = start.plus(i);
            cv.drawText(d.getDisplayName(TextStyle.NARROW, Locale.getDefault()), cellW * (i + 0.5f), headH * 0.7f, text);
        }
        // Events per day, for the dots.
        List<CalendarStore.Occurrence> all = store.between(store.startOfDay(gridStart), store.startOfDay(gridStart.plusDays(weeks * 7L)));
        float numberSize = Math.min(cellH * 0.42f, 15 * scale);
        text.setTextSize(numberSize);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        for (int k = 0; k < weeks * 7; k++) {
            LocalDate d = gridStart.plusDays(k);
            float cx = cellW * (k % 7 + 0.5f), top = headH + cellH * (k / 7);
            float cy = top + cellH * 0.42f;
            boolean inMonth = d.getMonth() == ym.getMonth();
            if (d.equals(today)) {
                fill.setColor(todayFill);
                float r = Math.min(cellW, cellH) * 0.34f;
                cv.drawCircle(cx, cy - numberSize * 0.35f, r, fill);
                text.setColor(Theme.lightness(todayFill) > 0.5f ? 0xFF2A1A0E : 0xFFFFF6EA);
            } else {
                boolean weekend = d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY;
                text.setColor(!inMonth ? faint : weekend ? weekendInk : ink);
            }
            cv.drawText(String.valueOf(d.getDayOfMonth()), cx, cy, text);
            // Dots in the calendars' colours.
            long s = store.startOfDay(d), e = store.startOfDay(d.plusDays(1));
            int dots = 0;
            ArrayList<Integer> colors = new ArrayList<>();
            for (CalendarStore.Occurrence o : all) {
                if (o.start < e && (o.end > s || (o.end == o.start && o.start >= s))) {
                    int col = store.colorOf(o.event);
                    if (!colors.contains(col)) colors.add(col);
                    if (++dots >= 3 && colors.size() >= 3) break;
                }
            }
            float dr = 2.2f * scale, gap = 6 * scale;
            float dy = top + cellH * 0.76f;
            int n = Math.min(3, Math.max(colors.size(), Math.min(dots, 3)));
            for (int i = 0; i < n; i++) {
                fill.setColor(colors.isEmpty() ? todayFill : colors.get(Math.min(i, colors.size() - 1)));
                fill.setAlpha(inMonth ? 255 : 90);
                cv.drawCircle(cx + (i - (n - 1) / 2f) * gap, dy, dr, fill);
                fill.setAlpha(255);
            }
        }
        return b;
    }

    // ---------------------------------------------------------------- notes

    static RemoteViews notes(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_notes);
        WidgetStyle st = styled(c, m, id, v, 250, 250);
        ink(v, st, new int[] {R.id.heading}, new int[0], new int[] {R.id.empty}, new int[0], new int[] {R.id.add, R.id.checklist});
        v.setImageViewBitmap(R.id.icon, icon(c, GlyphIcon.NOTE, 26, st.accentColor()));
        v.setImageViewBitmap(R.id.add, icon(c, GlyphIcon.ADD, 20, st.primary()));
        v.setImageViewBitmap(R.id.checklist, icon(c, GlyphIcon.CHECKLIST, 20, st.primary()));
        v.setOnClickPendingIntent(R.id.add, activity(c, 301, new Intent(c, NotesActivity.class).putExtra(NotesActivity.NEW, true)));
        v.setOnClickPendingIntent(R.id.checklist, activity(c, 302, new Intent(c, NotesActivity.class).putExtra("checklist", true)));
        v.setOnClickPendingIntent(R.id.heading, activity(c, 303, new Intent(c, NotesActivity.class)));
        NotesStore store = NotesStore.open(c);
        ArrayList<RemoteViews> items = new ArrayList<>();
        ArrayList<Intent> fills = new ArrayList<>();
        for (NotesStore.Note n : store.shown("", false)) {
            if (n.isEmpty()) continue;
            if (items.size() >= 30) break;
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_note_item);
            String title = n.title.trim();
            String snippet;
            if (n.checklist) {
                int done = 0;
                StringBuilder b = new StringBuilder();
                for (NotesStore.Item i : n.items) {
                    if (i.done) done++;
                    else if (b.length() < 120 && !i.text.trim().isEmpty()) b.append(b.length() == 0 ? "" : "\n").append("☐ ").append(i.text.trim());
                }
                snippet = done + " of " + n.items.size() + " done" + (b.length() > 0 ? "\n" + b : "");
            } else {
                snippet = n.body.trim();
            }
            if (title.isEmpty()) {
                String firstLine = snippet.split("\n", 2)[0];
                title = firstLine.isEmpty() ? "Note" : firstLine;
                snippet = snippet.contains("\n") && !n.checklist ? snippet.substring(snippet.indexOf('\n') + 1) : n.checklist ? snippet : "";
            }
            inkItem(r, st, R.id.item, R.id.title, R.id.snippet);
            r.setTextViewText(R.id.title, (n.pinned ? "📌 " : "") + title);
            r.setTextViewText(R.id.snippet, snippet);
            r.setViewVisibility(R.id.snippet, snippet.isEmpty() ? View.GONE : View.VISIBLE);
            r.setInt(R.id.bar, "setBackgroundColor", n.color != 0 ? n.color | 0xFF000000 : st.accentColor());
            items.add(r);
            fills.add(new Intent().putExtra(NotesActivity.NOTE, n.id));
        }
        fill(c, v, items, fills, 1, rowsThatFit(m, id, 64, 58),
                NotesActivity.class, 304, new int[] {R.id.item});
        return v;
    }

    // ---------------------------------------------------------------- files

    static RemoteViews files(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_files);
        WidgetStyle st = styled(c, m, id, v, 320, 300);
        ink(v, st, new int[0], new int[] {R.id.search_hint, R.id.act1_label, R.id.act2_label, R.id.act3_label, R.id.act4_label},
                new int[] {R.id.empty}, new int[] {R.id.recent_heading},
                new int[] {R.id.act1_icon, R.id.act2_icon, R.id.act3_icon, R.id.act4_icon});
        if (st.darkInk()) v.setInt(R.id.search, "setBackgroundResource", R.drawable.widget_pill_bg_dark);
        v.setImageViewBitmap(R.id.lens, icon(c, GlyphIcon.SEARCH, 22, st.secondary()));
        v.setOnClickPendingIntent(R.id.search, activity(c, 401, new Intent(c, FilesActivity.class).putExtra(FilesActivity.SEARCH, "")));
        int[][] acts = {{R.id.act1, R.id.act1_icon, R.id.act1_label, GlyphIcon.WRITE}, {R.id.act2, R.id.act2_icon, R.id.act2_label, GlyphIcon.DOC},
                {R.id.act3, R.id.act3_icon, R.id.act3_label, GlyphIcon.STAR}, {R.id.act4, R.id.act4_icon, R.id.act4_label, GlyphIcon.FILES}};
        String[] labels = {"Document", "Make PDF", "Starred", "Files"};
        Intent[] go = {new Intent(c, WriteActivity.class).putExtra(WriteActivity.NEW, true), new Intent(c, PdfMakerActivity.class),
                new Intent(c, FilesActivity.class).putExtra(FilesActivity.PLACE, FilesActivity.STARRED), new Intent(c, FilesActivity.class)};
        for (int i = 0; i < acts.length; i++) {
            v.setImageViewBitmap(acts[i][1], icon(c, acts[i][3], 24, st.primary()));
            v.setTextViewText(acts[i][2], labels[i]);
            v.setOnClickPendingIntent(acts[i][0], activity(c, 410 + i, go[i]));
        }
        // Few rows: the quick actions hide on a short widget, as Drive's do.
        Bundle o = m.getAppWidgetOptions(id);
        int hDp = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
        v.setViewVisibility(R.id.actions, hDp > 0 && hDp < 150 ? View.GONE : View.VISIBLE);
        boolean roomForList = hDp == 0 || hDp >= 200;
        v.setViewVisibility(R.id.recent_heading, roomForList ? View.VISIBLE : View.GONE);

        ArrayList<RemoteViews> items = new ArrayList<>();
        ArrayList<Intent> fills = new ArrayList<>();
        if (roomForList) for (Recents.Entry e : Recents.load(c)) {
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_file_item);
            String badge;
            int color;
            switch (e.tool) {
                case Recents.PHOTOS: badge = "IMG"; color = 0xFFD0603F; break;
                case Recents.WRITE: badge = "DOC"; color = 0xFF6FA0D0; break;
                case Recents.VIDEOS: badge = "VID"; color = 0xFFD07090; break;
                default: badge = "PDF"; color = 0xFFE07A5A; break;
            }
            inkItem(r, st, R.id.item, R.id.title, R.id.when);
            r.setTextViewText(R.id.badge, badge);
            r.setTextColor(R.id.badge, color);
            r.setTextViewText(R.id.title, e.name);
            r.setTextViewText(R.id.when, e.time > 0 ? Ui.ago(e.time) : "");
            items.add(r);
            ArrayList<String> uris = new ArrayList<>();
            for (android.net.Uri u : e.uris) uris.add(u.toString());
            fills.add(new Intent().putExtra(WidgetLaunch.TOOL, e.tool).putExtra(WidgetLaunch.NAME, e.name)
                    .putStringArrayListExtra(WidgetLaunch.URIS, uris));
        }
        if (!roomForList) v.setViewVisibility(R.id.empty, View.GONE);
        fill(c, v, items, fills, 1, rowsThatFit(m, id, 170, 52), WidgetLaunch.class, 420, new int[] {R.id.item});
        if (!roomForList) {
            v.setViewVisibility(R.id.empty, View.GONE);
            v.setViewVisibility(R.id.list, View.GONE);
            v.setViewVisibility(R.id.rows, View.GONE);
        }
        return v;
    }
}
