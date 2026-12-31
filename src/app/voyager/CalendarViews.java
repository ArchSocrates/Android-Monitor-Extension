package app.voyager;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** The calendar's drawn views: a month grid, a year of small months, and a timeline of days. */
final class CalendarViews {
    private CalendarViews() { }

    interface Listener {
        void onDay(LocalDate day, boolean again);
        void onEvent(CalendarStore.Occurrence o);
        void onSlot(LocalDateTime at);
        void onSwipe(int direction);
    }

    /** How the views look, from the calendar's settings. */
    static final class Look {
        DayOfWeek weekStart = DayOfWeek.MONDAY;
        boolean weekNumbers, weekends, dimPast = true, dimDone = true;
    }

    /** Today, in your accent's strong colour. */
    static int today() { return Ui.RED; }
    static final int WEEKEND = 0x14D0603F;
    /** Pixels per sp for drawn text; set by the screen from the phone's font size setting. */
    static float textScale = 2;

    private static TextPaint paint(float sp, int color, boolean bold) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(sp * textScale);
        p.setColor(color);
        p.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return p;
    }

    /** A colour at a share of its strength, for event chips on dark glass. */
    static int faded(int color, float alpha) {
        return (Math.round(alpha * 255) << 24) | (color & 0xFFFFFF);
    }

    private static String fit(String s, TextPaint p, float width) {
        return width <= 0 ? "" : TextUtils.ellipsize(s, p, width, TextUtils.TruncateAt.END).toString();
    }

    /** Past events and ticked tasks show fainter, as the settings ask. */
    static float strength(CalendarStore.Occurrence o, Look look) {
        if (look.dimDone && o.done()) return 0.38f;
        if (look.dimPast && o.end < System.currentTimeMillis() && !(o.end == o.start && o.start > System.currentTimeMillis() - 60_000)) return 0.5f;
        return 1f;
    }

    static String label(CalendarStore.Occurrence o) {
        String t = o.event.title.isEmpty() ? (o.event.task ? "Task" : "Event") : o.event.title;
        return o.event.task ? (o.done() ? "☑ " : "☐ ") + t : t;
    }

    static int weekNumber(LocalDate d, DayOfWeek start) {
        return d.get(WeekFields.of(start, start == DayOfWeek.MONDAY ? 4 : 1).weekOfWeekBasedYear());
    }

    /** Detects taps and sideways flings over a view. */
    private static GestureDetector gestures(View v, Listener[] l, java.util.function.BiConsumer<Float, Float> tap) {
        return new GestureDetector(v.getContext(), new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onSingleTapUp(MotionEvent e) {
                tap.accept(e.getX(), e.getY());
                return true;
            }
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || l[0] == null) return false;
                if (Math.abs(vx) > Math.abs(vy) * 1.4f && Math.abs(vx) > 900) {
                    l[0].onSwipe(vx < 0 ? 1 : -1);
                    return true;
                }
                if (Math.abs(vy) > Math.abs(vx) * 1.4f && Math.abs(vy) > 1400) {
                    // Flicking up or down moves on too, as in a paged calendar.
                    l[0].onSwipe(vy < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
    }

    // ---------------------------------------------------------------- month

    /**
     * Six weeks of days. Full: events as bars, a bar running across every day it covers.
     * Compact: a dot for each event under the day's number, for the month-and-day view.
     */
    static final class Month extends View {
        private CalendarStore store;
        private LocalDate month = LocalDate.now().withDayOfMonth(1), selected = LocalDate.now(), first;
        private Look look = new Look();
        private boolean compact;
        /** Per week row: the events in it, the column each starts and ends, and its slot. */
        private final ArrayList<ArrayList<Object[]>> rows = new ArrayList<>();
        private final HashMap<LocalDate, List<CalendarStore.Occurrence>> byDay = new HashMap<>();
        private final Listener[] listener = new Listener[1];
        private final GestureDetector detector;
        private final TextPaint dayNames = paint(11, 0x99FFF1E0, true), number = paint(13, Ui.WHITE, false),
                chip = paint(10.5f, Ui.WHITE, false), more = paint(10, 0xB3FFF1E0, false), week = paint(9.5f, 0x80FFF1E0, false);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private boolean big;

        Month(Context c) {
            super(c);
            rule.setColor(0x1FFFE6CC);
            rule.setStrokeWidth(Math.max(1, Ui.dp(0.6f)));
            detector = gestures(this, listener, (x, y) -> {
                LocalDate d = dayAt(x, y);
                if (d != null && listener[0] != null) listener[0].onDay(d, d.equals(selected));
            });
        }

        /** Larger lettering, for the monitor. */
        void setBig(boolean on) {
            big = on;
            float k = on ? 1.7f : 1f;
            dayNames.setTextSize(11 * k * textScale);
            number.setTextSize(13 * k * textScale);
            chip.setTextSize(10.5f * k * textScale);
            more.setTextSize(10 * k * textScale);
            week.setTextSize(9.5f * k * textScale);
        }

        void setCompact(boolean on) { compact = on; }

        void setListener(Listener l) { listener[0] = l; }

        void show(CalendarStore store, LocalDate month, LocalDate selected, Look look) {
            this.store = store;
            this.month = month.withDayOfMonth(1);
            this.selected = selected;
            this.look = look;
            int back = (this.month.getDayOfWeek().getValue() - look.weekStart.getValue() + 7) % 7;
            first = this.month.minusDays(back);
            byDay.clear();
            rows.clear();
            for (int r = 0; r < 6; r++) rows.add(new ArrayList<>());
            List<CalendarStore.Occurrence> all = store.between(store.startOfDay(first), store.startOfDay(first.plusDays(42)));
            // Longer events take the upper slots, so bars line up across the week.
            ArrayList<CalendarStore.Occurrence> sorted = new ArrayList<>(all);
            sorted.sort((a, b) -> {
                long la = spanDays(a), lb = spanDays(b);
                if (la != lb) return Long.compare(lb, la);
                return a.compareTo(b);
            });
            for (CalendarStore.Occurrence o : all) {
                LocalDate d = store.dateOf(o.start), last = store.dateOf(Math.max(o.start, o.end - 1));
                if (d.isBefore(first)) d = first;
                for (int i = 0; !d.isAfter(last) && i < 42; i++, d = d.plusDays(1)) {
                    byDay.computeIfAbsent(d, k -> new ArrayList<>()).add(o);
                }
            }
            for (int r = 0; r < 6; r++) {
                LocalDate ws = first.plusDays(r * 7L), we = ws.plusDays(6);
                ArrayList<boolean[]> used = new ArrayList<>();
                for (CalendarStore.Occurrence o : sorted) {
                    LocalDate s = store.dateOf(o.start), e = store.dateOf(Math.max(o.start, o.end - 1));
                    if (e.isBefore(ws) || s.isAfter(we)) continue;
                    int c0 = (int) Math.max(0, CalendarStore.days(ws, s)), c1 = (int) Math.min(6, CalendarStore.days(ws, e));
                    int slot = 0;
                    for (; ; slot++) {
                        if (slot == used.size()) used.add(new boolean[7]);
                        boolean free = true;
                        for (int c = c0; c <= c1; c++) free &= !used.get(slot)[c];
                        if (free) break;
                    }
                    for (int c = c0; c <= c1; c++) used.get(slot)[c] = true;
                    rows.get(r).add(new Object[] {o, c0, c1, slot, s.isBefore(ws), e.isAfter(we)});
                }
            }
            invalidate();
        }

        private long spanDays(CalendarStore.Occurrence o) {
            return CalendarStore.days(store.dateOf(o.start), store.dateOf(Math.max(o.start, o.end - 1)));
        }

        List<CalendarStore.Occurrence> on(LocalDate d) {
            List<CalendarStore.Occurrence> l = byDay.get(d);
            return l == null ? new ArrayList<>() : l;
        }

        private float header() { return big ? Ui.dp(44) : Ui.dp(26); }

        private float gutter() { return look.weekNumbers ? week.measureText("00") + Ui.dp(big ? 14 : 8) : 0; }

        private LocalDate dayAt(float x, float y) {
            if (first == null || y < header() || x < gutter()) return null;
            float cw = (getWidth() - gutter()) / 7f, ch = (getHeight() - header()) / 6f;
            int col = (int) Math.min(6, Math.max(0, (x - gutter()) / cw)), row = (int) Math.min(5, Math.max(0, (y - header()) / ch));
            return first.plusDays(row * 7L + col);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            detector.onTouchEvent(e);
            return true;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (first == null || store == null) return;
            float g = gutter(), w = getWidth() - g, top = header(), cw = w / 7f, ch = (getHeight() - top) / 6f;
            for (int i = 0; i < 7; i++) {
                DayOfWeek dow = look.weekStart.plus(i);
                String n = dow.getDisplayName(TextStyle.SHORT, Locale.getDefault());
                if (compact || cw < dayNames.measureText("Wed") * 1.6f) n = n.substring(0, 1);
                boolean weekend = dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY;
                dayNames.setColor(look.weekends && weekend ? 0xCCE8846A : 0x99FFF1E0);
                c.drawText(n, g + i * cw + (cw - dayNames.measureText(n)) / 2, top * 0.68f, dayNames);
            }
            LocalDate today = LocalDate.now(store.zone());
            float pad = Ui.dp(big ? 4 : 2);
            float lineH = chip.getTextSize() + Ui.dp(big ? 8 : 5);
            for (int r = 0; r < 6; r++) {
                float y = top + r * ch;
                if (look.weekNumbers) {
                    String wn = String.valueOf(weekNumber(first.plusDays(r * 7L), look.weekStart));
                    c.drawText(wn, (g - week.measureText(wn)) / 2, y + week.getTextSize() + Ui.dp(big ? 10 : 6), week);
                }
                for (int col = 0; col < 7; col++) {
                    LocalDate d = first.plusDays(r * 7L + col);
                    float x = g + col * cw;
                    boolean inMonth = d.getMonth() == month.getMonth();
                    boolean weekend = d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY;
                    if (look.weekends && weekend) {
                        fill.setColor(WEEKEND);
                        c.drawRect(x, y, x + cw, y + ch, fill);
                    }
                    if (d.equals(selected)) {
                        fill.setColor(0x33FFE6CC);
                        box.set(x + pad, y + pad, x + cw - pad, y + ch - pad);
                        c.drawRoundRect(box, Ui.dp(10), Ui.dp(10), fill);
                    }
                    String num = String.valueOf(d.getDayOfMonth());
                    float nx = compact ? x + (cw - number.measureText(num)) / 2 : x + Ui.dp(big ? 10 : 6);
                    float ny = compact ? y + ch * 0.45f + number.getTextSize() * 0.35f : y + number.getTextSize() + Ui.dp(big ? 8 : 5);
                    if (d.equals(today)) {
                        fill.setColor(today());
                        float r0 = number.getTextSize() * 0.78f;
                        c.drawCircle(nx + number.measureText(num) / 2, ny - number.getTextSize() * 0.36f, r0, fill);
                    }
                    number.setColor(inMonth ? (look.weekends && weekend && !d.equals(today) ? 0xFFE8846A : Ui.WHITE) : 0x59FFF1E0);
                    number.setFakeBoldText(d.equals(today));
                    c.drawText(num, nx, ny, number);
                    if (compact) {
                        // A dot for each event, up to four.
                        List<CalendarStore.Occurrence> list = on(d);
                        int n = Math.min(4, list.size());
                        for (int i = 0; i < n; i++) {
                            float a = strength(list.get(i), look) * (inMonth ? 1 : 0.45f);
                            fill.setColor(faded(store.colorOf(list.get(i).event), a));
                            c.drawCircle(x + cw / 2 + (i - (n - 1) / 2f) * Ui.dp(big ? 12 : 7), ny + Ui.dp(big ? 12 : 8), Ui.dp(big ? 4 : 2.6f), fill);
                        }
                    }
                }
                if (!compact) drawBars(c, r, g, y, cw, ch, pad, lineH);
            }
            for (int r = 1; r < 6; r++) c.drawLine(g, top + r * ch, getWidth(), top + r * ch, rule);
            for (int col = 1; col < 7; col++) c.drawLine(g + col * cw, top, g + col * cw, getHeight(), rule);
        }

        /** The week's events as bars in slots under the day numbers, then "+2" where they don't fit. */
        private void drawBars(Canvas c, int r, float g, float y, float cw, float ch, float pad, float lineH) {
            float top = y + number.getTextSize() + Ui.dp(big ? 16 : 10);
            int room = Math.max(0, (int) ((y + ch - pad - top) / lineH));
            int[] hidden = new int[7];
            int slots = 0;
            for (Object[] it : rows.get(r)) slots = Math.max(slots, (int) it[3] + 1);
            int usable = slots > room ? Math.max(0, room - 1) : room;
            for (Object[] it : rows.get(r)) {
                CalendarStore.Occurrence o = (CalendarStore.Occurrence) it[0];
                int c0 = (int) it[1], c1 = (int) it[2], slot = (int) it[3];
                if (slot >= usable) {
                    for (int k = c0; k <= c1; k++) hidden[k]++;
                    continue;
                }
                boolean cutLeft = (boolean) it[4], cutRight = (boolean) it[5];
                LocalDate firstDay = first.plusDays(r * 7L + c0);
                boolean inMonth = firstDay.getMonth() == month.getMonth() || first.plusDays(r * 7L + c1).getMonth() == month.getMonth();
                float a = strength(o, look) * (inMonth ? 0.88f : 0.4f);
                float by = top + slot * lineH;
                box.set(g + c0 * cw + (cutLeft ? 0 : pad + Ui.dp(1)), by, g + (c1 + 1) * cw - (cutRight ? 0 : pad + Ui.dp(1)), by + lineH - Ui.dp(2));
                fill.setColor(faded(store.colorOf(o.event), a));
                c.drawRoundRect(box, Ui.dp(4), Ui.dp(4), fill);
                boolean timed = !o.event.allDay && c0 == c1 && cw > chip.getTextSize() * 11;
                String t = timed ? CalendarActivity.clock(store.timeOf(o.start).toLocalTime()) + " " + label(o) : label(o);
                chip.setColor(faded(Ui.WHITE, inMonth ? Math.max(0.55f, strength(o, look)) : 0.6f));
                chip.setStrikeThruText(o.done());
                c.save();
                c.clipRect(box);
                c.drawText(fit(t, chip, box.width() - Ui.dp(6)), box.left + Ui.dp(3),
                        box.bottom - (lineH - chip.getTextSize()) / 2 - Ui.dp(1.5f), chip);
                c.restore();
                chip.setStrikeThruText(false);
            }
            for (int k = 0; k < 7; k++) {
                if (hidden[k] == 0) continue;
                float x = g + k * cw;
                c.drawText("+" + hidden[k], x + pad + Ui.dp(4), top + usable * lineH + more.getTextSize(), more);
            }
        }
    }

    // ---------------------------------------------------------------- year

    /** Twelve small months; a dot under each day with events. Tap a month to open it. */
    static final class Year extends View {
        private CalendarStore store;
        private int year;
        private Look look = new Look();
        private final HashSet<LocalDate> busy = new HashSet<>();
        private final Listener[] listener = new Listener[1];
        private final GestureDetector detector;
        private final TextPaint name = paint(13, Ui.OCHRE, true), day = paint(9, Ui.WHITE, false), letters = paint(8, 0x80FFF1E0, false);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        Year(Context c) {
            super(c);
            detector = gestures(this, listener, (x, y) -> {
                int[] grid = grid();
                int col = (int) (x / (getWidth() / (float) grid[0])), row = (int) (y / (getHeight() / (float) grid[1]));
                int m = row * grid[0] + col;
                if (m >= 0 && m < 12 && listener[0] != null) listener[0].onDay(LocalDate.of(year, m + 1, 1), true);
            });
        }

        void setListener(Listener l) { listener[0] = l; }

        void show(CalendarStore store, int year, Look look) {
            this.store = store;
            this.year = year;
            this.look = look;
            busy.clear();
            LocalDate a = LocalDate.of(year, 1, 1);
            for (CalendarStore.Occurrence o : store.between(store.startOfDay(a), store.startOfDay(a.plusYears(1)))) {
                LocalDate d = store.dateOf(o.start), e = store.dateOf(Math.max(o.start, o.end - 1));
                for (int i = 0; !d.isAfter(e) && i < 366; i++, d = d.plusDays(1)) busy.add(d);
            }
            invalidate();
        }

        private int[] grid() { return getWidth() > getHeight() * 1.1f ? new int[] {4, 3} : new int[] {3, 4}; }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            detector.onTouchEvent(e);
            return true;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (store == null) return;
            int[] grid = grid();
            float mw = getWidth() / (float) grid[0], mh = getHeight() / (float) grid[1];
            LocalDate today = LocalDate.now(store.zone());
            float pad = Ui.dp(6);
            float textSize = Math.min(mw / 7f * 0.42f, (mh - name.getTextSize() * 2) / 7f * 0.5f);
            day.setTextSize(Math.max(Ui.dp(7), textSize));
            letters.setTextSize(day.getTextSize() * 0.85f);
            for (int m = 0; m < 12; m++) {
                float x0 = (m % grid[0]) * mw + pad, y0 = (m / grid[0]) * mh + pad;
                LocalDate first = LocalDate.of(year, m + 1, 1);
                String n = first.getMonth().getDisplayName(TextStyle.FULL, Locale.getDefault());
                name.setColor(first.getMonth() == today.getMonth() && year == today.getYear() ? today() : Ui.OCHRE);
                c.drawText(n, x0, y0 + name.getTextSize(), name);
                float cw = (mw - 2 * pad) / 7f, top = y0 + name.getTextSize() * 1.6f, ch = (mh - 2 * pad - name.getTextSize() * 1.6f) / 7f;
                for (int i = 0; i < 7; i++) {
                    String l = look.weekStart.plus(i).getDisplayName(TextStyle.NARROW, Locale.getDefault());
                    c.drawText(l, x0 + i * cw + (cw - letters.measureText(l)) / 2, top + letters.getTextSize(), letters);
                }
                int back = (first.getDayOfWeek().getValue() - look.weekStart.getValue() + 7) % 7;
                for (int d = 0; d < first.lengthOfMonth(); d++) {
                    LocalDate date = first.plusDays(d);
                    int cell = back + d;
                    float cx = x0 + (cell % 7) * cw + cw / 2, cy = top + (cell / 7 + 1) * ch + day.getTextSize() * 0.7f;
                    String s = String.valueOf(d + 1);
                    if (date.equals(today)) {
                        fill.setColor(today());
                        c.drawCircle(cx, cy - day.getTextSize() * 0.36f, day.getTextSize() * 0.85f, fill);
                    }
                    boolean weekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
                    day.setColor(look.weekends && weekend && !date.equals(today) ? 0xFFE8846A : Ui.WHITE);
                    c.drawText(s, cx - day.measureText(s) / 2, cy, day);
                    if (busy.contains(date)) {
                        fill.setColor(Ui.OCHRE);
                        c.drawCircle(cx, cy + day.getTextSize() * 0.45f, Math.max(1.5f, day.getTextSize() * 0.13f), fill);
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- timeline

    /** One to fourteen days side by side, hours down the side, all-day events along the top. Pinch to zoom the hours. */
    static final class Timeline extends View {
        private CalendarStore store;
        private LocalDate first = LocalDate.now();
        private int days = 7;
        private Look look = new Look();
        private final Listener[] listener = new Listener[1];
        private final GestureDetector detector;
        private final ScaleGestureDetector pinch;
        private final OverScroller scroller;
        private float scroll = -1, hourH = Ui.dp(52);
        private boolean fit, big;
        private final TextPaint hours = paint(10.5f, 0x99FFF1E0, false), head = paint(12, 0xCCFFF1E0, false),
                headNum = paint(18, Ui.WHITE, true), block = paint(11.5f, Ui.WHITE, true), blockSub = paint(10.5f, 0xDDFFFFFF, false),
                week = paint(9.5f, 0x80FFF1E0, false);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** What is drawn where, for taps. */
        private final ArrayList<RectF> hitBoxes = new ArrayList<>();
        private final ArrayList<CalendarStore.Occurrence> hitEvents = new ArrayList<>();
        private final ArrayList<ArrayList<CalendarStore.Occurrence>> allDay = new ArrayList<>(), timed = new ArrayList<>();

        Timeline(Context c) {
            super(c);
            scroller = new OverScroller(c);
            rule.setColor(0x1FFFE6CC);
            rule.setStrokeWidth(Math.max(1, Ui.dp(0.6f)));
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                public boolean onScale(ScaleGestureDetector d) {
                    if (fit) return false;
                    // Keeps the hour under the fingers in place.
                    float focus = (d.getFocusY() - bodyTop() + scroll) / hourH;
                    hourH = Math.max(Ui.dp(24), Math.min(Ui.dp(180), hourH * d.getScaleFactor()));
                    scroll = clampScroll(focus * hourH - (d.getFocusY() - bodyTop()));
                    invalidate();
                    return true;
                }
            });
            detector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                public boolean onDown(MotionEvent e) {
                    scroller.forceFinished(true);
                    return true;
                }
                public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                    if (fit || pinch.isInProgress()) return false;
                    scroll = clampScroll(scroll + dy);
                    invalidate();
                    return true;
                }
                public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                    if (a != null && Math.abs(vx) > Math.abs(vy) * 1.4f && Math.abs(vx) > 900 && listener[0] != null) {
                        listener[0].onSwipe(vx < 0 ? 1 : -1);
                        return true;
                    }
                    if (fit) return false;
                    scroller.fling(0, (int) scroll, 0, (int) -vy, 0, 0, 0, (int) maxScroll());
                    postInvalidateOnAnimation();
                    return true;
                }
                public boolean onSingleTapUp(MotionEvent e) {
                    tap(e.getX(), e.getY());
                    return true;
                }
            });
        }

        void setListener(Listener l) { listener[0] = l; }

        float hourHeight() { return hourH; }

        void setHourHeight(float h) { if (h > 0) hourH = h; }

        /** Fits the whole day in the view with larger lettering, for the monitor. */
        void setFit(boolean on) {
            fit = on;
            big = on;
            float k = on ? 1.5f : 1f;
            hours.setTextSize(10.5f * k * textScale);
            head.setTextSize(12 * k * textScale);
            headNum.setTextSize(18 * k * textScale);
            block.setTextSize(11.5f * k * textScale);
            blockSub.setTextSize(10.5f * k * textScale);
            week.setTextSize(9.5f * k * textScale);
        }

        void show(CalendarStore store, LocalDate first, int days, Look look) {
            this.store = store;
            this.first = first;
            this.days = days;
            this.look = look;
            allDay.clear();
            timed.clear();
            for (int i = 0; i < days; i++) {
                allDay.add(new ArrayList<>());
                timed.add(new ArrayList<>());
            }
            long from = store.startOfDay(first), to = store.startOfDay(first.plusDays(days));
            for (CalendarStore.Occurrence o : store.between(from, to)) {
                LocalDate s = store.dateOf(o.start), e = store.dateOf(Math.max(o.start, o.end - 1));
                for (int i = 0; i < days; i++) {
                    LocalDate d = first.plusDays(i);
                    if (d.isBefore(s) || d.isAfter(e)) continue;
                    // Events over several days are drawn as all-day on each day they cover.
                    if (o.event.allDay || !s.equals(e)) allDay.get(i).add(o); else timed.get(i).add(o);
                }
            }
            if (fit) hourH = Math.max(1, (getHeight() - bodyTop()) / 24f);
            requestLayout();
            invalidate();
        }

        private float headerH() { return Ui.dp(big ? 72 : 56); }

        private int allDayRows() {
            int n = 0;
            for (ArrayList<CalendarStore.Occurrence> l : allDay) n = Math.max(n, l.size());
            return Math.min(n, 3);
        }

        private float allDayH() { int n = allDayRows(); return n == 0 ? 0 : n * Ui.dp(big ? 30 : 22) + Ui.dp(6); }

        private float gutter() { return hours.measureText(hourLabel(10)) + Ui.dp(12); }

        private static String hourLabel(int h) {
            if (CalendarActivity.h24) return String.format(Locale.ROOT, "%02d:00", h);
            return (h % 12 == 0 ? 12 : h % 12) + (h < 12 ? " AM" : " PM");
        }

        private float bodyTop() { return headerH() + allDayH(); }

        private float maxScroll() { return Math.max(0, 24 * hourH - (getHeight() - bodyTop())); }

        private float clampScroll(float s) { return Math.max(0, Math.min(maxScroll(), s)); }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (fit) hourH = Math.max(1, (h - bodyTop()) / 24f);
            if (scroll < 0) {
                // Opens on the working day: an hour before now, or 8:00.
                int hour = Math.min(8, Math.max(0, LocalTime.now().getHour() - 1));
                scroll = hour * hourH;
            }
            scroll = clampScroll(scroll);
        }

        void scrollToHour(int hour) {
            scroll = clampScroll(hour * hourH);
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            if (e.getPointerCount() == 1 || !pinch.isInProgress()) detector.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }

        /** A mouse wheel moves through the day; with Ctrl it makes the hours taller or shorter. */
        @Override
        public boolean onGenericMotionEvent(MotionEvent e) {
            if (fit || e.getActionMasked() != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(e);
            float turn = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if ((e.getMetaState() & android.view.KeyEvent.META_CTRL_ON) != 0) {
                float y = e.getY() - bodyTop(), hour = (y + scroll) / hourH;
                hourH = Math.max(Ui.dp(24), Math.min(Ui.dp(180), hourH * (float) Math.pow(1.15, turn)));
                scroll = clampScroll(hour * hourH - y);
            } else {
                scroller.forceFinished(true);
                scroll = clampScroll(scroll - turn * Ui.dp(64));
            }
            invalidate();
            return true;
        }

        @Override
        public void computeScroll() {
            if (scroller.computeScrollOffset()) {
                scroll = clampScroll(scroller.getCurrY());
                postInvalidateOnAnimation();
            }
        }

        private void tap(float x, float y) {
            if (listener[0] == null) return;
            for (int i = hitBoxes.size() - 1; i >= 0; i--) {
                if (hitBoxes.get(i).contains(x, y)) {
                    listener[0].onEvent(hitEvents.get(i));
                    return;
                }
            }
            float colW = (getWidth() - gutter()) / days;
            if (x < gutter()) return;
            int col = (int) Math.min(days - 1, (x - gutter()) / colW);
            LocalDate d = first.plusDays(col);
            if (y < headerH()) {
                listener[0].onDay(d, true);
                return;
            }
            if (y < bodyTop()) return;
            float hour = (y - bodyTop() + scroll) / hourH;
            int half = (int) Math.max(0, Math.min(47, hour * 2));
            listener[0].onSlot(d.atTime(half / 2, half % 2 * 30));
        }

        @Override
        protected void onDraw(Canvas c) {
            if (store == null) return;
            hitBoxes.clear();
            hitEvents.clear();
            float w = getWidth(), g = gutter(), colW = (w - g) / days, top = bodyTop();
            LocalDate today = LocalDate.now(store.zone());

            // Weekend columns, hours and the day's lines, scrolled, under the header.
            c.save();
            c.clipRect(0, top, w, getHeight());
            for (int i = 0; i < days && look.weekends; i++) {
                DayOfWeek dow = first.plusDays(i).getDayOfWeek();
                if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                    fill.setColor(WEEKEND);
                    c.drawRect(g + i * colW, top, g + (i + 1) * colW, getHeight(), fill);
                }
            }
            for (int h = 0; h <= 24; h++) {
                float y = top + h * hourH - scroll;
                if (h > 0 && h < 24) {
                    String t = hourLabel(h);
                    c.drawText(t, g - Ui.dp(6) - hours.measureText(t), y + hours.getTextSize() * 0.35f, hours);
                }
                c.drawLine(g, y, w, y, rule);
            }
            for (int i = 0; i < days; i++) {
                float x = g + i * colW;
                c.drawLine(x, top, x, getHeight(), rule);
                drawTimed(c, timed.get(i), first.plusDays(i), x, colW, top);
            }
            // Now: a red line across today's column.
            int ti = (int) CalendarStore.days(first, today);
            if (ti >= 0 && ti < days) {
                LocalTime now = LocalTime.now(store.zone());
                float y = top + (now.toSecondOfDay() / 3600f) * hourH - scroll;
                fill.setColor(today());
                c.drawRect(g + ti * colW, y - Ui.dp(1), g + (ti + 1) * colW, y + Ui.dp(1), fill);
                c.drawCircle(g + ti * colW, y, Ui.dp(4), fill);
            }
            c.restore();

            // The week number in the corner, day names, then the all-day strip.
            String wk = "wk " + weekNumber(first, look.weekStart);
            c.drawText(wk, Math.max(Ui.dp(2), (g - week.measureText(wk)) / 2), headerH() - Ui.dp(big ? 14 : 11), week);
            for (int i = 0; i < days; i++) {
                LocalDate d = first.plusDays(i);
                float x = g + i * colW, cx = x + colW / 2;
                String name = d.getDayOfWeek().getDisplayName(colW < head.measureText("Wed") * 1.3f ? TextStyle.NARROW : TextStyle.SHORT, Locale.getDefault());
                c.drawText(name, cx - head.measureText(name) / 2, head.getTextSize() + Ui.dp(4), head);
                String num = String.valueOf(d.getDayOfMonth());
                float ny = headerH() - Ui.dp(big ? 12 : 9);
                if (d.equals(today)) {
                    fill.setColor(today());
                    c.drawCircle(cx, ny - headNum.getTextSize() * 0.36f, headNum.getTextSize() * 0.7f, fill);
                }
                c.drawText(num, cx - headNum.measureText(num) / 2, ny, headNum);
                float rowH = Ui.dp(big ? 30 : 22);
                ArrayList<CalendarStore.Occurrence> list = allDay.get(i);
                int rows = allDayRows();
                for (int k = 0; k < list.size() && k < rows; k++) {
                    CalendarStore.Occurrence o = list.get(k);
                    RectF r = new RectF(x + Ui.dp(2), headerH() + k * rowH + Ui.dp(2), x + colW - Ui.dp(2), headerH() + (k + 1) * rowH);
                    if (k == rows - 1 && list.size() > rows) {
                        c.drawText("+" + (list.size() - k), r.left + Ui.dp(4), r.centerY() + blockSub.getTextSize() * 0.35f, blockSub);
                        continue;
                    }
                    fill.setColor(faded(store.colorOf(o.event), 0.9f * strength(o, look)));
                    c.drawRoundRect(r, Ui.dp(5), Ui.dp(5), fill);
                    c.save();
                    c.clipRect(r);
                    block.setStrikeThruText(o.done());
                    c.drawText(fit(label(o), block, r.width() - Ui.dp(8)), r.left + Ui.dp(4),
                            r.centerY() + block.getTextSize() * 0.35f, block);
                    block.setStrikeThruText(false);
                    c.restore();
                    hitBoxes.add(r);
                    hitEvents.add(o);
                }
            }
            c.drawLine(0, top, w, top, rule);
        }

        /** Overlapping events share the column side by side. */
        private void drawTimed(Canvas c, ArrayList<CalendarStore.Occurrence> list, LocalDate day, float x, float colW, float top) {
            int n = list.size();
            if (n == 0) return;
            long dayStart = store.startOfDay(day);
            float[] s = new float[n], e = new float[n];
            for (int i = 0; i < n; i++) {
                CalendarStore.Occurrence o = list.get(i);
                s[i] = Math.max(0, (o.start - dayStart) / 3_600_000f);
                // Short events still get room for their title.
                e[i] = Math.min(24, Math.max(s[i] + 0.5f, (o.end - dayStart) / 3_600_000f));
            }
            int[] column = new int[n], columns = new int[n];
            int clusterStart = 0;
            float clusterEnd = -1;
            ArrayList<Float> ends = new ArrayList<>();
            for (int i = 0; i <= n; i++) {
                if (i == n || s[i] >= clusterEnd) {
                    for (int k = clusterStart; k < i; k++) columns[k] = ends.size();
                    if (i == n) break;
                    clusterStart = i;
                    ends.clear();
                }
                int placed = -1;
                for (int k = 0; k < ends.size(); k++) if (ends.get(k) <= s[i]) { placed = k; break; }
                if (placed < 0) { ends.add(e[i]); placed = ends.size() - 1; } else ends.set(placed, e[i]);
                column[i] = placed;
                clusterEnd = Math.max(clusterEnd, e[i]);
            }
            for (int i = 0; i < n; i++) {
                CalendarStore.Occurrence o = list.get(i);
                int color = store.colorOf(o.event);
                float a = strength(o, look);
                float bw = (colW - Ui.dp(3)) / columns[i];
                RectF r = new RectF(x + Ui.dp(1.5f) + column[i] * bw, top + s[i] * hourH - scroll + Ui.dp(1),
                        x + Ui.dp(1.5f) + (column[i] + 1) * bw - Ui.dp(1.5f), top + e[i] * hourH - scroll - Ui.dp(1));
                fill.setColor(faded(color, 0.88f * a));
                c.drawRoundRect(r, Ui.dp(6), Ui.dp(6), fill);
                fill.setColor(faded(color, a));
                c.drawRect(r.left, r.top + Ui.dp(3), r.left + Ui.dp(3), r.bottom - Ui.dp(3), fill);
                float tx = r.left + Ui.dp(6), room = r.width() - Ui.dp(9);
                float ty = r.top + block.getTextSize() + Ui.dp(3);
                c.save();
                c.clipRect(r);
                block.setStrikeThruText(o.done());
                c.drawText(fit(label(o), block, room), tx, ty, block);
                block.setStrikeThruText(false);
                if (r.height() > block.getTextSize() * 2.4f) {
                    String sub = CalendarActivity.clock(store.timeOf(o.start).toLocalTime());
                    if (o.end > o.start) sub += " – " + CalendarActivity.clock(store.timeOf(o.end).toLocalTime());
                    if (!o.event.place.isEmpty()) sub += " · " + o.event.place;
                    c.drawText(fit(sub, blockSub, room), tx, ty + blockSub.getTextSize() + Ui.dp(3), blockSub);
                }
                c.restore();
                hitBoxes.add(r);
                hitEvents.add(o);
            }
        }
    }
}
