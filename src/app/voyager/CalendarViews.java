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
import android.view.View;
import android.widget.OverScroller;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** The calendar's drawn views: a month grid and a timeline of one or more days. */
final class CalendarViews {
    private CalendarViews() { }

    interface Listener {
        void onDay(LocalDate day, boolean again);
        void onEvent(CalendarStore.Occurrence o);
        void onSlot(LocalDateTime at);
        void onSwipe(int direction);
    }

    static final int TODAY = Ui.RED;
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

    /** Detects taps and sideways flings over a view. */
    private static GestureDetector gestures(View v, Listener[] l, java.util.function.BiConsumer<Float, Float> tap,
                                            java.util.function.BiConsumer<Float, Float> twice) {
        return new GestureDetector(v.getContext(), new GestureDetector.SimpleOnGestureListener() {
            public boolean onDown(MotionEvent e) { return true; }
            public boolean onSingleTapUp(MotionEvent e) {
                tap.accept(e.getX(), e.getY());
                return true;
            }
            public boolean onDoubleTap(MotionEvent e) {
                if (twice != null) twice.accept(e.getX(), e.getY());
                return true;
            }
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || l[0] == null) return false;
                if (Math.abs(vx) > Math.abs(vy) * 1.4f && Math.abs(vx) > 900) {
                    l[0].onSwipe(vx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
    }

    // ---------------------------------------------------------------- month

    static final class Month extends View {
        private CalendarStore store;
        private LocalDate month = LocalDate.now().withDayOfMonth(1), selected = LocalDate.now(), first;
        private DayOfWeek weekStart = DayOfWeek.MONDAY;
        private final HashMap<LocalDate, List<CalendarStore.Occurrence>> byDay = new HashMap<>();
        private final Listener[] listener = new Listener[1];
        private final GestureDetector detector;
        private final TextPaint dayNames = paint(11, 0x99FFF1E0, true), number = paint(13, Ui.WHITE, false),
                chip = paint(10.5f, Ui.WHITE, false), more = paint(10, 0xB3FFF1E0, false);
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
            }, null);
        }

        /** Larger lettering, for the monitor. */
        void setBig(boolean on) {
            big = on;
            float k = on ? 1.7f : 1f;
            dayNames.setTextSize(11 * k * textScale);
            number.setTextSize(13 * k * textScale);
            chip.setTextSize(10.5f * k * textScale);
            more.setTextSize(10 * k * textScale);
        }

        void setListener(Listener l) { listener[0] = l; }

        void show(CalendarStore store, LocalDate month, LocalDate selected, DayOfWeek weekStart) {
            this.store = store;
            this.month = month.withDayOfMonth(1);
            this.selected = selected;
            this.weekStart = weekStart;
            int back = (this.month.getDayOfWeek().getValue() - weekStart.getValue() + 7) % 7;
            first = this.month.minusDays(back);
            byDay.clear();
            for (CalendarStore.Occurrence o : store.between(store.startOfDay(first), store.startOfDay(first.plusDays(42)))) {
                // Shows an event on every day it covers; an end at midnight belongs to the day before.
                LocalDate d = store.dateOf(o.start), last = store.dateOf(Math.max(o.start, o.end - 1));
                if (d.isBefore(first)) d = first;
                for (int i = 0; !d.isAfter(last) && i < 42; i++, d = d.plusDays(1)) {
                    byDay.computeIfAbsent(d, k -> new ArrayList<>()).add(o);
                }
            }
            invalidate();
        }

        List<CalendarStore.Occurrence> on(LocalDate d) {
            List<CalendarStore.Occurrence> l = byDay.get(d);
            return l == null ? new ArrayList<>() : l;
        }

        private float header() { return big ? Ui.dp(44) : Ui.dp(26); }

        private LocalDate dayAt(float x, float y) {
            if (first == null || y < header()) return null;
            float cw = getWidth() / 7f, ch = (getHeight() - header()) / 6f;
            int col = (int) Math.min(6, Math.max(0, x / cw)), row = (int) Math.min(5, Math.max(0, (y - header()) / ch));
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
            float w = getWidth(), top = header(), cw = w / 7f, ch = (getHeight() - top) / 6f;
            for (int i = 0; i < 7; i++) {
                String n = weekStart.plus(i).getDisplayName(TextStyle.SHORT, Locale.getDefault());
                c.drawText(n, i * cw + (cw - dayNames.measureText(n)) / 2, top * 0.68f, dayNames);
            }
            LocalDate today = LocalDate.now(store.zone());
            float pad = Ui.dp(big ? 4 : 2);
            for (int r = 0; r < 6; r++) {
                for (int col = 0; col < 7; col++) {
                    LocalDate d = first.plusDays(r * 7L + col);
                    float x = col * cw, y = top + r * ch;
                    boolean inMonth = d.getMonth() == month.getMonth();
                    if (d.equals(selected)) {
                        fill.setColor(0x33FFE6CC);
                        box.set(x + pad, y + pad, x + cw - pad, y + ch - pad);
                        c.drawRoundRect(box, Ui.dp(10), Ui.dp(10), fill);
                    }
                    String num = String.valueOf(d.getDayOfMonth());
                    float nx = x + Ui.dp(big ? 10 : 6), ny = y + number.getTextSize() + Ui.dp(big ? 8 : 5);
                    if (d.equals(today)) {
                        fill.setColor(TODAY);
                        float r0 = number.getTextSize() * 0.78f;
                        c.drawCircle(nx + number.measureText(num) / 2, ny - number.getTextSize() * 0.36f, r0, fill);
                    }
                    number.setColor(inMonth ? Ui.WHITE : 0x59FFF1E0);
                    number.setFakeBoldText(d.equals(today));
                    c.drawText(num, nx, ny, number);
                    // Event chips, as many as fit, then "+2".
                    List<CalendarStore.Occurrence> list = on(d);
                    float lineH = chip.getTextSize() + Ui.dp(big ? 8 : 5);
                    float cy = ny + Ui.dp(big ? 8 : 5);
                    int room = (int) ((y + ch - pad - cy) / lineH);
                    if (room <= 1 && list.size() > room) {
                        // No room for chips and a count: a dot for each event, up to four.
                        for (int i = 0; i < Math.min(4, list.size()); i++) {
                            fill.setColor(inMonth ? list.get(i).event.color : faded(list.get(i).event.color, 0.45f));
                            c.drawCircle(x + cw / 2 + (i - (Math.min(4, list.size()) - 1) / 2f) * Ui.dp(big ? 12 : 7),
                                    y + ch - pad - Ui.dp(big ? 10 : 6), Ui.dp(big ? 4 : 2.5f), fill);
                        }
                        continue;
                    }
                    int shown = list.size() > room ? Math.max(0, room - 1) : list.size();
                    for (int i = 0; i < shown; i++) {
                        CalendarStore.Occurrence o = list.get(i);
                        box.set(x + pad + Ui.dp(1), cy, x + cw - pad - Ui.dp(1), cy + lineH - Ui.dp(2));
                        fill.setColor(faded(o.event.color, inMonth ? 0.85f : 0.4f));
                        c.drawRoundRect(box, Ui.dp(4), Ui.dp(4), fill);
                        String t = o.event.allDay || cw < chip.getTextSize() * 11 ? o.event.title
                                : CalendarActivity.clock(store.timeOf(o.start).toLocalTime()) + " " + o.event.title;
                        chip.setColor(inMonth ? Ui.WHITE : 0x99FFFFFF);
                        c.save();
                        c.clipRect(box);
                        c.drawText(fit(t, chip, box.width() - Ui.dp(6)), box.left + Ui.dp(3),
                                box.bottom - (lineH - chip.getTextSize()) / 2 - Ui.dp(1.5f), chip);
                        c.restore();
                        cy += lineH;
                    }
                    if (shown < list.size()) {
                        c.drawText("+" + (list.size() - shown), x + pad + Ui.dp(4), cy + more.getTextSize(), more);
                    }
                }
            }
            for (int r = 1; r < 6; r++) c.drawLine(0, top + r * ch, w, top + r * ch, rule);
            for (int col = 1; col < 7; col++) c.drawLine(col * cw, top, col * cw, getHeight(), rule);
        }
    }

    // ---------------------------------------------------------------- timeline

    /** One to seven days side by side, hours down the side, all-day events along the top. */
    static final class Timeline extends View {
        private CalendarStore store;
        private LocalDate first = LocalDate.now();
        private int days = 7;
        private final Listener[] listener = new Listener[1];
        private final GestureDetector detector;
        private final OverScroller scroller;
        private float scroll = -1, hourH = Ui.dp(52);
        private boolean fit, big;
        private final TextPaint hours = paint(10.5f, 0x99FFF1E0, false), head = paint(12, 0xCCFFF1E0, false),
                headNum = paint(18, Ui.WHITE, true), block = paint(11.5f, Ui.WHITE, true), blockSub = paint(10.5f, 0xDDFFFFFF, false);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rule = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        /** What is drawn where, for taps: {left, top, right, bottom} and the occurrence. */
        private final ArrayList<RectF> hitBoxes = new ArrayList<>();
        private final ArrayList<CalendarStore.Occurrence> hitEvents = new ArrayList<>();
        private final ArrayList<ArrayList<CalendarStore.Occurrence>> allDay = new ArrayList<>(), timed = new ArrayList<>();

        Timeline(Context c) {
            super(c);
            scroller = new OverScroller(c);
            rule.setColor(0x1FFFE6CC);
            rule.setStrokeWidth(Math.max(1, Ui.dp(0.6f)));
            detector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                public boolean onDown(MotionEvent e) {
                    scroller.forceFinished(true);
                    return true;
                }
                public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                    if (fit) return false;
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
        }

        void show(CalendarStore store, LocalDate first, int days) {
            this.store = store;
            this.first = first;
            this.days = days;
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
                int hour = first.equals(LocalDate.now()) || days == 7 ? Math.max(0, LocalTime.now().getHour() - 1) : 8;
                scroll = Math.min(hour, 8) * hourH;
            }
            scroll = clampScroll(scroll);
        }

        void scrollToHour(int hour) {
            scroll = clampScroll(hour * hourH);
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            detector.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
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

            // Hours and the day's lines, scrolled, under the header.
            c.save();
            c.clipRect(0, top, w, getHeight());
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
                fill.setColor(TODAY);
                c.drawRect(g + ti * colW, y - Ui.dp(1), g + (ti + 1) * colW, y + Ui.dp(1), fill);
                c.drawCircle(g + ti * colW, y, Ui.dp(4), fill);
            }
            c.restore();

            // Day names, then the all-day strip.
            for (int i = 0; i < days; i++) {
                LocalDate d = first.plusDays(i);
                float x = g + i * colW, cx = x + colW / 2;
                String name = d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.getDefault());
                c.drawText(name, cx - head.measureText(name) / 2, head.getTextSize() + Ui.dp(4), head);
                String num = String.valueOf(d.getDayOfMonth());
                float ny = headerH() - Ui.dp(big ? 12 : 9);
                if (d.equals(today)) {
                    fill.setColor(TODAY);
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
                    fill.setColor(faded(o.event.color, 0.9f));
                    c.drawRoundRect(r, Ui.dp(5), Ui.dp(5), fill);
                    c.save();
                    c.clipRect(r);
                    c.drawText(fit(o.event.title, block, r.width() - Ui.dp(8)), r.left + Ui.dp(4),
                            r.centerY() + block.getTextSize() * 0.35f, block);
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
                float bw = (colW - Ui.dp(3)) / columns[i];
                RectF r = new RectF(x + Ui.dp(1.5f) + column[i] * bw, top + s[i] * hourH - scroll + Ui.dp(1),
                        x + Ui.dp(1.5f) + (column[i] + 1) * bw - Ui.dp(1.5f), top + e[i] * hourH - scroll - Ui.dp(1));
                fill.setColor(faded(o.event.color, 0.88f));
                c.drawRoundRect(r, Ui.dp(6), Ui.dp(6), fill);
                fill.setColor(o.event.color);
                c.drawRect(r.left, r.top + Ui.dp(3), r.left + Ui.dp(3), r.bottom - Ui.dp(3), fill);
                float tx = r.left + Ui.dp(6), room = r.width() - Ui.dp(9);
                float ty = r.top + block.getTextSize() + Ui.dp(3);
                c.save();
                c.clipRect(r);
                c.drawText(fit(o.event.title, block, room), tx, ty, block);
                if (r.height() > block.getTextSize() * 2.4f) {
                    String sub = CalendarActivity.clock(store.timeOf(o.start).toLocalTime()) + " – "
                            + CalendarActivity.clock(store.timeOf(o.end).toLocalTime());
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
