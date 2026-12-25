package app.voyager;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A calendar kept on the phone, laid out the way Fossify Calendar is: a search bar with a view
 * switcher (daily, weekly, monthly, monthly and daily, yearly, simple event list) and a filter,
 * colour-coded calendars along the bottom to show or hide, events and tasks with repeat rules
 * and up to three reminders, and .ics files in and out. Shows on a monitor too.
 */
public class CalendarActivity extends GlassActivity {
    static final String DAY = "day", NEW_EVENT = "newEvent";
    static final int DAILY = 0, WEEKLY = 1, MONTHLY = 2, MONTH_DAY = 3, YEARLY = 4, LIST = 5;
    static final String[] VIEWS = {"Daily view", "Weekly view", "Monthly view", "Monthly and daily view", "Yearly view", "Simple event list"};
    private static final int IMPORT = 51, EXPORT = 52;
    private static final int ONLY = 0, FUTURE = 1, ALL = 2;
    /** Set from the phone's 12/24-hour setting. */
    static boolean h24 = true;

    private CalendarStore store;
    private int view = MONTHLY;
    private LocalDate selected;
    private final CalendarViews.Look look = new CalendarViews.Look();
    private int weekDays = 7;
    private FrameLayout body;
    private LinearLayout strip;
    private EditText search;
    private String query = "";
    private View viewBody;
    private CalendarViews.Month month, monitorMonth;
    private CalendarViews.Timeline timeline, monitorTimeline;
    private CalendarViews.Year year, monitorYear;
    private TextView monitorTitle;
    private LinearLayout dayList;
    private boolean wantMonitor;
    private CalendarStore.Event draft, lastDeleted;
    /** The time of the series the editor was opened on, or 0 for a new event. */
    private long draftAt;

    private final CalendarViews.Listener listener = new CalendarViews.Listener() {
        public void onDay(LocalDate day, boolean again) {
            if (view == YEARLY) {
                selected = day.getMonth() == LocalDate.now().getMonth() && day.getYear() == LocalDate.now().getYear() ? LocalDate.now() : day;
                setView(MONTHLY);
                return;
            }
            if (again && (view == MONTH_DAY)) {
                newEvent(day.atTime(defaultStart()));
                return;
            }
            selected = day;
            if (again && view == MONTHLY || view == WEEKLY && again) setView(DAILY); else refresh();
        }
        public void onEvent(CalendarStore.Occurrence o) { edit(o); }
        public void onSlot(LocalDateTime at) { newEvent(at); }
        public void onSwipe(int direction) { step(direction); }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        h24 = android.text.format.DateFormat.is24HourFormat(this);
        CalendarViews.textScale = getResources().getDisplayMetrics().scaledDensity;
        store = CalendarStore.open(this);
        readSettings();
        selected = LocalDate.now();
        long day = getIntent().getLongExtra(DAY, 0);
        if (day != 0) selected = store.dateOf(day);
        build();
        finishLayout();
        refresh();
        CalendarAlarm.schedule(this);
        // Opened from a file manager or from Files with an .ics file: its events are added.
        if (state == null && getIntent().getData() != null) importFrom(getIntent().getData());
        // From Home or a widget: a new event on the chosen day.
        if (state == null && getIntent().getBooleanExtra(NEW_EVENT, false)) newEvent(selected.atTime(defaultStart()));
    }

    private SharedPreferences prefs() { return getSharedPreferences("calendar", MODE_PRIVATE); }

    private void readSettings() {
        SharedPreferences p = prefs();
        view = p.getInt("view", p.contains("mode") ? new int[] {MONTH_DAY, WEEKLY, DAILY, LIST}[Math.max(0, Math.min(3, p.getInt("mode", 0)))] : MONTHLY);
        int ws = p.getInt("weekStart", 0);
        look.weekStart = ws == 0 ? WeekFields.of(Locale.getDefault()).getFirstDayOfWeek() : DayOfWeek.of(ws);
        look.weekNumbers = p.getBoolean("weekNumbers", false);
        look.weekends = p.getBoolean("weekends", false);
        look.dimPast = p.getBoolean("dimPast", true);
        look.dimDone = p.getBoolean("dimDone", true);
        weekDays = p.getInt("weekDays", 7);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        long day = i.getLongExtra(DAY, 0);
        if (day != 0) {
            selected = store.dateOf(day);
            refresh();
        }
        if (i.getBooleanExtra(NEW_EVENT, false)) newEvent(selected.atTime(defaultStart()));
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        Ui.init(this);
        // Turning the phone moves the day's list beside the month; rebuild that part.
        forget();
        refresh();
    }

    private void forget() {
        body.removeAllViews();
        viewBody = null;
        month = null;
        timeline = null;
        year = null;
    }

    private int side() { return Ui.dp(Ui.compact(this) ? 10 : 24); }

    private void build() {
        topBar(circle(GlyphIcon.BACK, 0.5f, this::onBack), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), null);

        // The search bar, with the view switcher and the filter at its end.
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(new Ui.Glass(-1, Ui.GLASS));
        bar.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
        bar.addView(new GlyphIcon(this, GlyphIcon.SEARCH, false, 0.5f), new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        search = new EditText(this);
        search.setHint("Search");
        search.setTextColor(Ui.WHITE);
        search.setHintTextColor(0x80FFF1E0);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setIncludeFontPadding(false);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                forget();
                refresh();
            }
        });
        bar.addView(search, new LinearLayout.LayoutParams(0, -1, 1));
        GlyphIcon views = new GlyphIcon(this, GlyphIcon.DOTS, false, 0.5f);
        views.setContentDescription("Change view");
        Ui.pressable(views, 0.85f, () -> openSheet(viewPicker()));
        bar.addView(views, new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        GlyphIcon filter = new GlyphIcon(this, GlyphIcon.FILTER, false, 0.5f);
        filter.setContentDescription("Filter calendars");
        Ui.pressable(filter, 0.85f, () -> openSheet(filterPage()));
        bar.addView(filter, new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        FrameLayout.LayoutParams bp0 = at(-1, Ui.dp(48), Gravity.TOP);
        bp0.topMargin = Ui.dp(92);
        bp0.leftMargin = bp0.rightMargin = side() + Ui.dp(4);
        root.addView(bar, bp0);

        body = new FrameLayout(this);
        FrameLayout.LayoutParams bp = match();
        bp.topMargin = Ui.dp(150);
        bp.bottomMargin = Ui.dp(162);
        bp.leftMargin = bp.rightMargin = side();
        root.addView(body, bp);

        // The calendars, tap to show or hide each, like Fossify's quick filter.
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        strip = new LinearLayout(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(strip);
        FrameLayout.LayoutParams sp = at(-2, Ui.dp(40), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sp.bottomMargin = Ui.dp(116);
        sp.leftMargin = sp.rightMargin = side();
        root.addView(scroll, sp);

        GlyphIcon today = circle(GlyphIcon.CALENDAR, 0.44f, this::goToday);
        today.setContentDescription("Today");
        GlyphIcon add = circle(GlyphIcon.ADD, 0.42f, () -> newEvent(selected.atTime(defaultStart())));
        add.setContentDescription("New event");
        GlyphIcon monitor = circle(GlyphIcon.MONITOR, 0.44f, this::toggleMonitor);
        monitor.setContentDescription("Show on monitor");
        GlyphIcon prev = circle(GlyphIcon.PREV_PAGE, 0.4f, () -> step(-1));
        prev.setContentDescription("Earlier");
        GlyphIcon next = circle(GlyphIcon.NEXT_PAGE, 0.4f, () -> step(1));
        next.setContentDescription("Later");
        LinearLayout row = fiveRow(monitor, prev, add, next, today);
        FrameLayout.LayoutParams rp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(20);
        root.addView(row, rp);
    }

    private void fillStrip() {
        strip.removeAllViews();
        for (CalendarStore.Cal cal : store.calendars) {
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.VERTICAL);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(12), Ui.dp(4), Ui.dp(12), Ui.dp(2));
            TextView t = text(13, cal.visible ? Ui.WHITE : 0x66FFF1E0, false);
            t.setText(cal.name);
            if (!cal.visible) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            chip.addView(t);
            View line = new View(this);
            line.setBackground(new Ui.Glass(-1, cal.visible ? cal.color : CalendarViews.faded(cal.color, 0.35f)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(4));
            lp.topMargin = Ui.dp(4);
            chip.addView(line, lp);
            chip.setContentDescription(cal.name + (cal.visible ? ", shown" : ", hidden"));
            Ui.pressable(chip, 0.9f, () -> {
                cal.visible = !cal.visible;
                store.save();
                refresh();
            });
            strip.addView(chip, new LinearLayout.LayoutParams(-2, -1));
        }
    }

    private LocalTime defaultStart() {
        int m = prefs().getInt("defaultStart", -1);
        if (m >= 0) return LocalTime.of(m / 60, m % 60);
        LocalTime now = LocalTime.now();
        return now.getHour() >= 23 ? LocalTime.of(23, 0) : LocalTime.of(now.getHour() + 1, 0);
    }

    // ---------------------------------------------------------------- views

    private void setView(int v) {
        view = v;
        prefs().edit().putInt("view", v).remove("mode").apply();
        forget();
        refresh();
        if (wantMonitor) stage();
    }

    private LocalDate weekOf(LocalDate d) {
        if (weekDays != 7) return d;
        return d.minusDays((d.getDayOfWeek().getValue() - look.weekStart.getValue() + 7) % 7);
    }

    private void step(int direction) {
        switch (view) {
            case DAILY: selected = selected.plusDays(direction); break;
            case WEEKLY: selected = selected.plusDays((long) direction * weekDays); break;
            case YEARLY: selected = selected.plusYears(direction); break;
            default: selected = selected.plusMonths(direction); break;
        }
        refresh();
    }

    private void goToday() {
        selected = LocalDate.now();
        refresh();
        if (timeline != null) timeline.scrollToHour(Math.max(0, LocalTime.now().getHour() - 1));
    }

    static String clock(LocalTime t) {
        return t.format(DateTimeFormatter.ofPattern(h24 ? "HH:mm" : "h:mm a", Locale.getDefault()));
    }

    private String heading() {
        if (!query.isEmpty()) return "Search";
        switch (view) {
            case WEEKLY: {
                LocalDate a = weekOf(selected), b = a.plusDays(weekDays - 1);
                if (a.getMonth() == b.getMonth()) return a.format(DateTimeFormatter.ofPattern("MMMM yyyy"));
                return a.format(DateTimeFormatter.ofPattern("MMM")) + " – " + b.format(DateTimeFormatter.ofPattern("MMM yyyy"));
            }
            case DAILY: return selected.format(DateTimeFormatter.ofPattern("EEE d MMMM"));
            case YEARLY: return String.valueOf(selected.getYear());
            case LIST: return "Events";
            default: return selected.format(DateTimeFormatter.ofPattern("MMMM yyyy"));
        }
    }

    /** Draws the current view again after a change. */
    void refresh() {
        title.setText(heading());
        LocalDate today = LocalDate.now();
        String sub;
        if (!query.isEmpty()) sub = "\"" + query + "\"";
        else if (view == YEARLY || view == LIST) sub = VIEWS[view];
        else if (selected.equals(today)) sub = "Today";
        else if (selected.equals(today.plusDays(1))) sub = "Tomorrow";
        else if (selected.equals(today.minusDays(1))) sub = "Yesterday";
        else sub = selected.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy"));
        subtitle.setText(sub);
        fillStrip();
        if (!query.isEmpty()) {
            showSearch();
        } else {
            switch (view) {
                case MONTHLY: showMonth(false); break;
                case MONTH_DAY: showMonth(true); break;
                case WEEKLY: showTimeline(weekOf(selected), weekDays); break;
                case DAILY: showTimeline(selected, 1); break;
                case YEARLY: showYear(); break;
                default: showList(); break;
            }
        }
        updateMonitor();
    }

    private void showMonth(boolean withDay) {
        if (month == null) {
            body.removeAllViews();
            month = new CalendarViews.Month(this);
            month.setListener(listener);
            month.setCompact(withDay);
            if (!withDay) {
                body.addView(month, match());
            } else {
                boolean wide = getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
                LinearLayout split = new LinearLayout(this);
                split.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
                split.addView(month, wide ? new LinearLayout.LayoutParams(0, -1, 1.4f) : new LinearLayout.LayoutParams(-1, 0, 1f));
                ScrollView s = new ScrollView(this);
                s.setVerticalScrollBarEnabled(false);
                dayList = new LinearLayout(this);
                dayList.setOrientation(LinearLayout.VERTICAL);
                dayList.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
                s.addView(dayList);
                LinearLayout.LayoutParams lp = wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1.05f);
                if (wide) lp.leftMargin = Ui.dp(16);
                split.addView(s, lp);
                body.addView(split, match());
            }
        }
        month.show(store, selected, selected, look);
        if (!withDay) return;
        dayList.removeAllViews();
        dayList.addView(dayHeader(selected, true));
        List<CalendarStore.Occurrence> list = store.on(selected);
        if (list.isEmpty()) {
            TextView none = text(14, 0x80FFF1E0, false);
            none.setGravity(Gravity.START);
            none.setSingleLine(false);
            none.setText("Nothing planned. Tap + or tap the day again to add an event.");
            none.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), 0);
            dayList.addView(none);
        }
        for (CalendarStore.Occurrence o : list) dayList.addView(eventRow(o, selected), rowParams());
    }

    private TextView dayHeader(LocalDate d, boolean firstOne) {
        TextView head = text(13, d.equals(LocalDate.now()) ? Ui.OCHRE : 0x99FFF1E0, true);
        head.setGravity(Gravity.START);
        head.setText(d.format(DateTimeFormatter.ofPattern("d EEEE")));
        head.setPadding(Ui.dp(8), Ui.dp(firstOne ? 4 : 14), 0, Ui.dp(2));
        return head;
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(6);
        return p;
    }

    private void showTimeline(LocalDate first, int days) {
        if (timeline == null) {
            body.removeAllViews();
            timeline = new CalendarViews.Timeline(this);
            timeline.setListener(listener);
            timeline.setHourHeight(prefs().getFloat("hourHeight", 0) * Ui.dp(100) / 100f);
            body.addView(timeline, match());
        }
        timeline.show(store, first, days, look);
    }

    private void showYear() {
        if (year == null) {
            body.removeAllViews();
            year = new CalendarViews.Year(this);
            year.setListener(listener);
            body.addView(year, match());
        }
        year.show(store, selected.getYear(), look);
    }

    /** The simple event list: months and days as headings, an event card under each. */
    private void showList() {
        body.removeAllViews();
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, Ui.dp(12));
        s.addView(list);
        body.addView(s, match());
        LocalDate from = selected.withDayOfMonth(1).isAfter(LocalDate.now()) || selected.getMonth() != LocalDate.now().getMonth()
                ? selected.withDayOfMonth(1) : LocalDate.now();
        fillList(list, store.between(store.startOfDay(from), store.startOfDay(from.plusMonths(12))), from,
                "Nothing from " + from.format(DateTimeFormatter.ofPattern("d MMMM")) + " for a year.\nTap + to add an event.");
    }

    private void fillList(LinearLayout list, List<CalendarStore.Occurrence> all, LocalDate from, String empty) {
        LocalDate shown = null;
        java.time.YearMonth shownMonth = null;
        int count = 0;
        // By day, with each day's all-day events first.
        java.util.ArrayList<CalendarStore.Occurrence> sorted = new java.util.ArrayList<>(all);
        sorted.sort((x, y) -> {
            LocalDate dx = store.dateOf(x.start), dy = store.dateOf(y.start);
            if (from != null && dx.isBefore(from)) dx = from;
            if (from != null && dy.isBefore(from)) dy = from;
            int c = dx.compareTo(dy);
            return c != 0 ? c : x.compareTo(y);
        });
        for (CalendarStore.Occurrence o : sorted) {
            LocalDate d = store.dateOf(o.start);
            if (from != null && d.isBefore(from)) d = from;
            if (!java.time.YearMonth.from(d).equals(shownMonth)) {
                shownMonth = java.time.YearMonth.from(d);
                TextView m = text(17, Ui.WHITE, true);
                m.setTypeface(Ui.face(this, "Montserrat-Bold"));
                m.setGravity(Gravity.START);
                m.setText(d.format(DateTimeFormatter.ofPattern(d.getYear() == LocalDate.now().getYear() ? "MMMM" : "MMMM yyyy")));
                m.setPadding(Ui.dp(8), Ui.dp(count == 0 ? 2 : 22), 0, Ui.dp(2));
                list.addView(m);
            }
            if (!d.equals(shown)) {
                shown = d;
                list.addView(dayHeader(d, false));
            }
            list.addView(eventRow(o, d), rowParams());
            count++;
        }
        if (count == 0) {
            TextView none = text(15, 0x99FFF1E0, false);
            none.setSingleLine(false);
            none.setText(empty);
            none.setPadding(0, Ui.dp(48), 0, 0);
            list.addView(none, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void showSearch() {
        body.removeAllViews();
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        s.addView(list);
        body.addView(s, match());
        String q = query.toLowerCase(Locale.getDefault());
        java.util.ArrayList<CalendarStore.Occurrence> found = new java.util.ArrayList<>();
        LocalDate a = LocalDate.now().minusYears(1), b = LocalDate.now().plusYears(2);
        for (CalendarStore.Occurrence o : store.between(store.startOfDay(a), store.startOfDay(b))) {
            CalendarStore.Event e = o.event;
            if ((e.title + "\n" + e.place + "\n" + e.notes).toLowerCase(Locale.getDefault()).contains(q)) found.add(o);
            if (found.size() > 300) break;
        }
        found.sort((x, y) -> Long.compare(x.start, y.start));
        fillList(list, found, null, "No events with \"" + query + "\"");
    }

    /** One event as a card: its calendar's colour, its time, its title and its notes or place. */
    private View eventRow(CalendarStore.Occurrence o, LocalDate day) {
        CalendarStore.Event e = o.event;
        float strength = CalendarViews.strength(o, look);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(new Ui.Glass(Ui.dp(16), Ui.GLASS));
        r.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        View bar = new View(this);
        bar.setBackground(new Ui.Glass(-1, store.colorOf(e)));
        r.addView(bar, new LinearLayout.LayoutParams(Ui.dp(5), -1));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(15, Ui.WHITE, true);
        name.setGravity(Gravity.START);
        name.setText(e.title.isEmpty() ? (e.task ? "Task" : "Event") : e.title);
        if (o.done()) name.setPaintFlags(name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        words.addView(name);
        TextView when = text(13, 0xCCFFF1E0, false);
        when.setGravity(Gravity.START);
        String w;
        if (e.allDay) {
            w = "All day";
        } else {
            LocalDate s = store.dateOf(o.start);
            String start = s.equals(day) ? clock(store.timeOf(o.start).toLocalTime()) : store.timeOf(o.start).format(DateTimeFormatter.ofPattern("d MMM")) + " " + clock(store.timeOf(o.start).toLocalTime());
            w = o.start == o.end ? start : start + " – " + (store.dateOf(o.end).equals(s) ? clock(store.timeOf(o.end).toLocalTime())
                    : store.timeOf(o.end).format(DateTimeFormatter.ofPattern("d MMM")) + " " + clock(store.timeOf(o.end).toLocalTime()));
        }
        if (e.repeat != CalendarStore.NONE) w += "  ↻";
        when.setText(w);
        words.addView(when);
        String more = !e.notes.isEmpty() ? e.notes.replace('\n', ' ') : e.place;
        if (!more.isEmpty()) {
            TextView m = text(12, 0x99FFF1E0, false);
            m.setGravity(Gravity.START);
            m.setText(more);
            words.addView(m);
        }
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = Ui.dp(12);
        r.addView(words, np);
        if (e.task) {
            FrameLayout box = new FrameLayout(this);
            box.setBackground(new Ui.Glass(-1, o.done() ? 0x33E3A857 : Ui.GLASS));
            box.setContentDescription(o.done() ? "Done" : "Not done");
            if (o.done()) {
                GlyphIcon tick = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.55f);
                tick.setColor(Ui.OCHRE);
                box.addView(tick, match());
            }
            Ui.pressable(box, 0.85f, () -> {
                if (!e.done.remove(o.start)) e.done.add(o.start);
                saved(null);
            });
            r.addView(box, new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30)));
        }
        r.setAlpha(Math.max(0.55f, strength));
        Ui.pressable(r, 0.97f, () -> edit(o));
        return r;
    }

    // ---------------------------------------------------------------- the monitor

    private void toggleMonitor() {
        if (StageService.showing(CalendarActivity.class)) {
            StageService.stop(this);
            wantMonitor = false;
            monitorMonth = null;
            monitorTimeline = null;
            monitorYear = null;
            show("Stopped showing on the monitor");
        } else {
            stage();
        }
    }

    private void stage() {
        if (!ensureMonitor()) return;
        wantMonitor = true;
        StageService.show(this, CalendarActivity.class, ctx -> {
            LinearLayout f = new LinearLayout(ctx);
            f.setOrientation(LinearLayout.VERTICAL);
            f.setBackground(new Ui.Backdrop());
            f.setPadding(Ui.dp(40), Ui.dp(28), Ui.dp(40), Ui.dp(28));
            monitorTitle = new TextView(ctx);
            monitorTitle.setTextColor(Ui.WHITE);
            monitorTitle.setTextSize(30);
            monitorTitle.setTypeface(Ui.face(ctx, "Montserrat-Bold"));
            f.addView(monitorTitle, new LinearLayout.LayoutParams(-1, -2));
            monitorMonth = null;
            monitorTimeline = null;
            monitorYear = null;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
            lp.topMargin = Ui.dp(16);
            if (view == WEEKLY || view == DAILY) {
                monitorTimeline = new CalendarViews.Timeline(ctx);
                monitorTimeline.setFit(true);
                f.addView(monitorTimeline, lp);
            } else if (view == YEARLY) {
                monitorYear = new CalendarViews.Year(ctx);
                f.addView(monitorYear, lp);
            } else {
                monitorMonth = new CalendarViews.Month(ctx);
                monitorMonth.setBig(true);
                f.addView(monitorMonth, lp);
            }
            updateMonitor();
            return f;
        });
    }

    private void updateMonitor() {
        if (monitorTitle != null) monitorTitle.setText(heading());
        if (monitorMonth != null) monitorMonth.show(store, selected, selected, look);
        if (monitorYear != null) monitorYear.show(store, selected.getYear(), look);
        if (monitorTimeline != null) {
            if (view == DAILY) monitorTimeline.show(store, selected, 1, look);
            else monitorTimeline.show(store, weekOf(selected), weekDays, look);
        }
    }

    // ---------------------------------------------------------------- editing events

    private void newEvent(LocalDateTime at) {
        CalendarStore.Event e = new CalendarStore.Event();
        e.start = store.at(at);
        e.end = e.start + prefs().getInt("defaultLength", 60) * 60_000L;
        long cal = prefs().getLong("defaultCalendar", 0);
        e.calendar = store.calendar(cal) != null ? store.calendar(cal).id : store.calendars.get(0).id;
        e.reminders[0] = prefs().getInt("defaultReminder", CalendarStore.NO_REMINDER);
        draft = e;
        draftAt = 0;
        openSheet(editor());
    }

    /** Opens one time of an event, showing that time's date. */
    private void edit(CalendarStore.Occurrence o) {
        draft = o.event.copy();
        draftAt = o.event.repeat != CalendarStore.NONE ? o.start : 0;
        draft.start = o.start;
        draft.end = o.end;
        openSheet(editor());
    }

    private EditText field(String hint, String value, boolean multi, Consumer<String> changed) {
        EditText t = new EditText(this);
        t.setText(value);
        t.setHint(hint);
        t.setTextColor(Ui.WHITE);
        t.setHintTextColor(0x66FFF1E0);
        t.setTextSize(16);
        t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
        t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | (multi ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        if (multi) {
            t.setMinLines(2);
            t.setMaxLines(6);
            t.setGravity(Gravity.TOP | Gravity.START);
        } else {
            t.setSingleLine(true);
        }
        t.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { changed.accept(s.toString()); }
        });
        return t;
    }

    private void addField(LinearLayout list, EditText t) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = Ui.dp(20);
        p.topMargin = Ui.dp(8);
        p.bottomMargin = Ui.dp(4);
        list.addView(t, p);
    }

    private String whenText(long ms, boolean allDay) {
        LocalDateTime t = store.timeOf(ms);
        String day = t.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy"));
        return allDay ? day : day + ", " + clock(t.toLocalTime());
    }

    /** A choice that stays on the page, for pages with several settings. */
    private void pick(LinearLayout list, String name, boolean on, Runnable action) {
        LinearLayout r = rowShell(list);
        r.addView(label(name, on ? Ui.WHITE : 0xCCFFFFFF), new LinearLayout.LayoutParams(0, -2, 1));
        GlyphIcon check = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.6f);
        check.setColor(Ui.RED);
        check.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        r.addView(check, new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        Ui.pressable(r, 0.97f, () -> {
            action.run();
            refreshSheet();
        });
    }

    private void heading(LinearLayout list, String s) {
        TextView t = text(12, Ui.OCHRE, true);
        t.setGravity(Gravity.START);
        t.setText(s.toUpperCase(Locale.getDefault()));
        t.setPadding(Ui.dp(24), Ui.dp(16), Ui.dp(24), Ui.dp(4));
        list.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private void swatchFirst(LinearLayout list, int color) {
        LinearLayout r = (LinearLayout) list.getChildAt(list.getChildCount() - 1);
        View sw = new View(this);
        sw.setBackground(new Ui.Glass(-1, color));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18));
        sp.rightMargin = Ui.dp(14);
        r.addView(sw, 0, sp);
    }

    private Page editor() {
        boolean isNew = draft.id == 0;
        return new Page(isNew ? (draft.task ? "New task" : "New event") : (draft.task ? "Edit task" : "Edit event"), list -> {
            CalendarStore.Event e = draft;
            EditText name = field("Title", e.title, false, s -> e.title = s);
            addField(list, name);
            if (isNew && e.title.isEmpty()) name.post(() -> {
                name.requestFocus();
                InputMethodManager im = getSystemService(InputMethodManager.class);
                if (im != null) im.showSoftInput(name, 0);
            });
            addField(list, field("Place", e.place, false, s -> e.place = s));
            addField(list, field("Description", e.notes, true, s -> e.notes = s));
            toggle(list, "Task, to tick off", e.task, on -> {
                e.task = on;
                if (on) e.end = e.start;
                else if (e.end <= e.start) e.end = e.start + prefs().getInt("defaultLength", 60) * 60_000L;
                refreshSheet();
            });
            toggle(list, "All day", e.allDay, on -> {
                e.allDay = on;
                if (on) {
                    LocalDate a = store.dateOf(e.start), b = store.dateOf(Math.max(e.start, e.end - 1));
                    e.start = store.startOfDay(a);
                    e.end = e.task ? e.start : store.startOfDay(b.plusDays(1));
                } else {
                    e.start = store.at(store.dateOf(e.start).atTime(defaultStart()));
                    e.end = e.task ? e.start : e.start + 3_600_000L;
                }
                refreshSheet();
            });
            row(list, e.task ? "When" : "Starts", whenText(e.start, e.allDay), () -> pickWhen(e, true));
            if (!e.task) {
                long shownEnd = e.allDay ? Math.max(e.start, e.end - 1) : e.end;
                row(list, "Ends", whenText(shownEnd, e.allDay), () -> pickWhen(e, false));
            }
            for (int i = 0; i < 3; i++) {
                if (i > 0 && e.reminders[i - 1] == CalendarStore.NO_REMINDER && e.reminders[i] == CalendarStore.NO_REMINDER) break;
                final int k = i;
                row(list, i == 0 ? "Reminder" : "Reminder " + (i + 1), reminderName(e.reminders[i], e.allDay),
                        () -> push(new Page("Reminder", l -> {
                            for (int r : CalendarStore.REMINDERS) choice(l, reminderName(r, e.allDay), e.reminders[k] == r, () -> e.reminders[k] = r);
                        })));
            }
            row(list, "Repeat", CalendarStore.ruleText(e, store.dateOf(e.start)), () -> push(repeatPage()));
            CalendarStore.Cal cal = store.calendar(e.calendar);
            row(list, "Calendar", cal == null ? "" : cal.name, () -> push(new Page("Calendar", l -> {
                for (CalendarStore.Cal c : store.calendars) {
                    choice(l, c.name, c.id == e.calendar, () -> e.calendar = c.id);
                    swatchFirst(l, c.color);
                }
            })));
            int ci = -1;
            for (int i = 0; i < CalendarStore.COLORS.length; i++) if (CalendarStore.COLORS[i] == e.color) ci = i;
            row(list, "Colour", ci < 0 ? "Calendar's colour" : CalendarStore.COLOR_NAMES[ci], () -> push(new Page("Colour", l -> {
                choice(l, "Calendar's colour", e.color == 0, () -> e.color = 0);
                swatchFirst(l, cal == null ? CalendarStore.COLORS[1] : cal.color);
                for (int i = 0; i < CalendarStore.COLORS.length; i++) {
                    final int k = i;
                    choice(l, CalendarStore.COLOR_NAMES[i], e.color == CalendarStore.COLORS[i], () -> e.color = CalendarStore.COLORS[k]);
                    swatchFirst(l, CalendarStore.COLORS[i]);
                }
            })));
            action(list, isNew ? (e.task ? "Add task" : "Add event") : "Save changes", this::trySave);
            ((TextView) ((LinearLayout) list.getChildAt(list.getChildCount() - 1)).getChildAt(0)).setTextColor(Ui.OCHRE);
            if (!isNew) {
                if (e.task) {
                    boolean done = e.done.contains(e.start);
                    action(list, done ? "Mark as not done" : "Mark as done", () -> {
                        CalendarStore.Event real = store.find(e.id);
                        if (real != null) {
                            long at = draftAt != 0 ? draftAt : real.start;
                            if (!real.done.remove(at)) real.done.add(at);
                        }
                        saved(null);
                    });
                }
                action(list, "Duplicate", () -> {
                    CalendarStore.Event copy = e.copy();
                    copy.id = 0;
                    copy.skipped.clear();
                    copy.done.clear();
                    if (draftAt != 0) {
                        copy.repeat = CalendarStore.NONE;
                        copy.count = 0;
                        copy.until = 0;
                    }
                    store.put(copy);
                    saved("Duplicated");
                });
                danger(list, "Delete", () -> {
                    if (draftAt != 0) push(scopePage(true));
                    else delete(ALL);
                });
            }
        });
    }

    private Page repeatPage() {
        return new Page("Repeat", list -> {
            CalendarStore.Event e = draft;
            LocalDate first = store.dateOf(e.start);
            for (int i = 0; i < CalendarStore.REPEATS.length; i++) {
                final int r = i;
                pick(list, CalendarStore.REPEATS[i], e.repeat == i, () -> {
                    e.repeat = r;
                    e.weekdays = 0;
                    e.monthly = CalendarStore.SAME_DAY;
                });
            }
            if (e.repeat == CalendarStore.NONE) return;
            String[] unit = {"", "day", "week", "month", "year"};
            heading(list, "Every");
            row(list, "Repeat every", e.interval == 1 ? "1 " + unit[e.repeat] : e.interval + " " + unit[e.repeat] + "s",
                    () -> push(new Page("Repeat every", l -> {
                        for (int n : new int[] {1, 2, 3, 4, 5, 6, 7, 10, 12, 14, 30}) {
                            choice(l, n == 1 ? "Every " + unit[e.repeat] : "Every " + n + " " + unit[e.repeat] + "s", e.interval == n, () -> e.interval = n);
                        }
                    })));
            if (e.repeat == CalendarStore.WEEKLY) {
                heading(list, "Repeat on");
                int mask = e.weekdays == 0 ? CalendarStore.bit(first.getDayOfWeek()) : e.weekdays;
                for (int d = 0; d < 7; d++) {
                    DayOfWeek day = look.weekStart.plus(d);
                    int bit = CalendarStore.bit(day);
                    pick(list, day.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()), (mask & bit) != 0, () -> {
                        int m = (e.weekdays == 0 ? CalendarStore.bit(first.getDayOfWeek()) : e.weekdays) ^ bit;
                        // The start's own day always stays, as in Fossify.
                        e.weekdays = m | CalendarStore.bit(first.getDayOfWeek());
                    });
                }
            }
            if (e.repeat == CalendarStore.MONTHLY || e.repeat == CalendarStore.YEARLY) {
                heading(list, "Repeat on");
                pick(list, CalendarStore.monthlyText(CalendarStore.SAME_DAY, first), e.monthly == CalendarStore.SAME_DAY, () -> e.monthly = CalendarStore.SAME_DAY);
                if (CalendarStore.nth(first) <= 4) {
                    pick(list, CalendarStore.monthlyText(CalendarStore.NTH_WEEKDAY, first), e.monthly == CalendarStore.NTH_WEEKDAY, () -> e.monthly = CalendarStore.NTH_WEEKDAY);
                }
                if (CalendarStore.lastOfItsKind(first)) {
                    pick(list, CalendarStore.monthlyText(CalendarStore.LAST_WEEKDAY, first), e.monthly == CalendarStore.LAST_WEEKDAY, () -> e.monthly = CalendarStore.LAST_WEEKDAY);
                }
                if (first.getDayOfMonth() == first.lengthOfMonth()) {
                    pick(list, CalendarStore.monthlyText(CalendarStore.LAST_DAY, first), e.monthly == CalendarStore.LAST_DAY, () -> e.monthly = CalendarStore.LAST_DAY);
                }
            }
            heading(list, "Repeat till");
            pick(list, "Forever", e.until == 0 && e.count == 0, () -> { e.until = 0; e.count = 0; });
            row(list, "Till a date", e.until == 0 ? "" : store.dateOf(e.until).format(DateTimeFormatter.ofPattern("d MMM yyyy")), () -> {
                LocalDate d = e.until == 0 ? first.plusMonths(3) : store.dateOf(e.until);
                new DatePickerDialog(this, android.R.style.Theme_Material_Dialog, (v, y, m, day) -> {
                    e.until = store.startOfDay(LocalDate.of(y, m + 1, day).plusDays(1)) - 1;
                    e.count = 0;
                    refreshSheet();
                }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth()).show();
            });
            row(list, "A number of times", e.count == 0 ? "" : e.count + " times", () -> push(new Page("How many times", l -> {
                for (int n : new int[] {2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 26, 30, 52, 100}) {
                    choice(l, n + " times", e.count == n, () -> { e.count = n; e.until = 0; });
                }
            })));
        });
    }

    /** Which times of a repeating event a change or a delete applies to. */
    private Page scopePage(boolean deleting) {
        return new Page(deleting ? "Delete" : "Save changes", list -> {
            Consumer<Integer> go = deleting ? this::delete : this::save;
            action(list, deleting ? "Delete this one only" : "Change this one only", () -> go.accept(ONLY));
            action(list, deleting ? "Delete this and later ones" : "Change this and later ones", () -> go.accept(FUTURE));
            if (deleting) danger(list, "Delete all of them", () -> go.accept(ALL));
            else action(list, "Change all of them", () -> go.accept(ALL));
        });
    }

    private void trySave() {
        if (draftAt != 0 && draft.id != 0) push(scopePage(false));
        else save(ALL);
    }

    static String reminderName(int minutes, boolean allDay) {
        if (minutes == CalendarStore.NO_REMINDER) return "No reminder";
        if (minutes == 0) return allDay ? "At midnight" : "When it starts";
        if (minutes < 60) return minutes + " minutes before";
        if (minutes == 60) return "1 hour before";
        if (minutes < 1440) return minutes / 60 + " hours before";
        if (minutes == 10080) return "1 week before";
        return minutes == 1440 ? "1 day before" : minutes / 1440 + " days before";
    }

    private void pickWhen(CalendarStore.Event e, boolean start) {
        long ms = start ? e.start : (e.allDay ? Math.max(e.start, e.end - 1) : e.end);
        LocalDateTime t = store.timeOf(ms);
        long length = e.length();
        DatePickerDialog d = new DatePickerDialog(this, android.R.style.Theme_Material_Dialog, (v, y, m, day) -> {
            LocalDate date = LocalDate.of(y, m + 1, day);
            if (e.allDay) {
                setWhen(e, start, store.startOfDay(date), length);
                return;
            }
            new TimePickerDialog(this, android.R.style.Theme_Material_Dialog, (tv, h, min) ->
                    setWhen(e, start, store.at(date.atTime(h, min)), length), t.getHour(), t.getMinute(), h24).show();
        }, t.getYear(), t.getMonthValue() - 1, t.getDayOfMonth());
        d.show();
    }

    private void setWhen(CalendarStore.Event e, boolean start, long ms, long length) {
        if (start) {
            // Moving the start keeps the length, as calendars do.
            e.start = ms;
            e.end = e.task ? ms : ms + (e.allDay ? Math.max(length, 86_400_000L) : length);
            if (e.allDay && !e.task) e.end = store.startOfDay(store.dateOf(e.end - 1).plusDays(1));
        } else {
            e.end = e.allDay ? store.startOfDay(store.dateOf(ms).plusDays(1)) : ms;
            if (e.end < e.start) {
                show("The end can't be before the start");
                e.end = e.allDay ? store.startOfDay(store.dateOf(e.start).plusDays(1)) : e.start + 3_600_000L;
            }
        }
        refreshSheet();
    }

    private void save(int scope) {
        CalendarStore.Event e = draft;
        if (e.title.trim().isEmpty()) e.title = e.task ? "Task" : "Event";
        e.title = e.title.trim();
        CalendarStore.Event original = e.id == 0 ? null : store.find(e.id);
        if (original == null || draftAt == 0) {
            if (original != null && original.repeat == CalendarStore.NONE) e.done.retainAll(java.util.Collections.singleton(e.start));
            store.put(e);
        } else if (scope == ONLY) {
            store.skip(original, draftAt);
            CalendarStore.Event one = e.copy();
            one.id = 0;
            one.repeat = CalendarStore.NONE;
            one.count = 0;
            one.until = 0;
            one.skipped.clear();
            boolean wasDone = original.done.contains(draftAt);
            one.done.clear();
            if (wasDone) one.done.add(one.start);
            store.put(one);
        } else if (scope == FUTURE && store.indexOf(original, draftAt) > 0) {
            CalendarStore.Event rest = store.from(original, draftAt);
            CalendarStore.Event edited = e.copy();
            edited.id = 0;
            edited.count = rest.count == 0 ? e.count : rest.count;
            edited.skipped.clear();
            edited.skipped.addAll(rest.skipped);
            edited.done.clear();
            edited.done.addAll(rest.done);
            store.endBefore(original, draftAt);
            store.put(edited);
        } else {
            // Every time: the series moves by as much as this time was moved.
            long delta = e.start - draftAt;
            CalendarStore.Event all = e.copy();
            all.start = original.start + delta;
            all.end = all.start + e.length();
            all.skipped.clear();
            for (long s : original.skipped) all.skipped.add(s + delta);
            all.done.clear();
            for (long s : original.done) all.done.add(s + delta);
            store.put(all);
        }
        for (CalendarStore.Cal c : store.calendars) if (c.id == e.calendar && !c.visible) {
            c.visible = true;
            show("Showing the " + c.name + " calendar again");
        }
        selected = store.dateOf(e.start);
        if (e.hasReminder() && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 3);
        }
        saved(null);
    }

    private void delete(int scope) {
        CalendarStore.Event original = store.find(draft.id);
        if (original == null) {
            closeSheet();
            return;
        }
        lastDeleted = original.copy();
        if (draftAt != 0 && scope == ONLY) {
            store.skip(original, draftAt);
        } else if (draftAt != 0 && scope == FUTURE && store.endBefore(original, draftAt)) {
            // Ended before this time.
        } else {
            store.remove(original.id);
        }
        saved(null);
        show("Deleted \"" + (original.title.isEmpty() ? "Event" : original.title) + "\"");
    }

    private void saved(String message) {
        store.save();
        CalendarAlarm.schedule(this);
        hideKeyboard();
        if (!pages.isEmpty()) closeSheet();
        forget();
        refresh();
        if (message != null) show(message);
    }

    private void hideKeyboard() {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (im != null && getCurrentFocus() != null) im.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
    }

    // ---------------------------------------------------------------- sheets from the search bar

    private Page viewPicker() {
        return new Page("View", list -> {
            for (int i = 0; i < VIEWS.length; i++) {
                final int v = i;
                choice(list, VIEWS[i], view == i, () -> setView(v));
            }
            if (view == WEEKLY) row(list, "Days shown", weekDays + " days", () -> push(daysPage()));
        });
    }

    private Page daysPage() {
        return new Page("Days shown", l -> {
            for (int n : new int[] {1, 2, 3, 4, 5, 6, 7, 10, 14}) {
                choice(l, n == 7 ? "7 days, a week" : n + (n == 1 ? " day" : " days"), weekDays == n, () -> {
                    weekDays = n;
                    prefs().edit().putInt("weekDays", n).apply();
                    forget();
                    refresh();
                });
            }
        });
    }

    private Page filterPage() {
        return new Page("Show calendars", list -> {
            for (CalendarStore.Cal c : store.calendars) {
                toggle(list, c.name, c.visible, on -> {
                    c.visible = on;
                    store.save();
                    refresh();
                });
                swatchFirst(list, c.color);
            }
            row(list, "Manage calendars", String.valueOf(store.calendars.size()), () -> push(calendarsPage()));
        });
    }

    private Page calendarsPage() {
        return new Page("Calendars", list -> {
            for (CalendarStore.Cal c : store.calendars) {
                int n = 0;
                for (CalendarStore.Event e : store.events) if (e.calendar == c.id) n++;
                row(list, c.name, n + (n == 1 ? " event" : " events"), () -> push(calendarPage(c)));
                swatchFirst(list, c.color);
            }
            action(list, "Add a calendar", () -> {
                CalendarStore.Cal c = store.addCalendar("New calendar", CalendarStore.COLORS[store.calendars.size() % CalendarStore.COLORS.length]);
                store.save();
                push(calendarPage(c));
            });
        });
    }

    private Page calendarPage(CalendarStore.Cal c) {
        return new Page(c.name, list -> {
            EditText name = field("Name", c.name, false, s -> {
                if (!s.trim().isEmpty()) c.name = s.trim();
            });
            name.setOnFocusChangeListener((v, has) -> {
                if (!has) {
                    store.save();
                    fillStrip();
                }
            });
            addField(list, name);
            action(list, "Save name", () -> {
                store.save();
                hideKeyboard();
                fillStrip();
                pop();
            });
            heading(list, "Colour");
            for (int i = 0; i < CalendarStore.COLORS.length; i++) {
                final int k = i;
                pick(list, CalendarStore.COLOR_NAMES[i], c.color == CalendarStore.COLORS[i], () -> {
                    c.color = CalendarStore.COLORS[k];
                    store.save();
                    refresh();
                });
                swatchFirst(list, CalendarStore.COLORS[i]);
            }
            toggle(list, "New events go here", prefs().getLong("defaultCalendar", store.calendars.get(0).id) == c.id,
                    on -> prefs().edit().putLong("defaultCalendar", on ? c.id : store.calendars.get(0).id).apply());
            if (store.calendars.size() > 1) danger(list, "Delete this calendar", () -> {
                store.removeCalendar(c);
                store.save();
                pop();
                pop();
                push(calendarsPage());
                refresh();
                show("Deleted. Its events moved to " + store.calendars.get(0).name + ".");
            });
        });
    }

    // ---------------------------------------------------------------- settings

    private Page settings() {
        return new Page("Settings", list -> {
            heading(list, "Calendars");
            row(list, "Manage calendars", String.valueOf(store.calendars.size()), () -> push(calendarsPage()));
            heading(list, "Views");
            row(list, "View", VIEWS[view], () -> push(viewPicker()));
            row(list, "Start the week on", look.weekStart.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()),
                    () -> push(new Page("Start the week on", l -> {
                        for (DayOfWeek d : new DayOfWeek[] {DayOfWeek.MONDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY}) {
                            choice(l, d.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()), look.weekStart == d, () -> {
                                look.weekStart = d;
                                prefs().edit().putInt("weekStart", d.getValue()).apply();
                                refresh();
                            });
                        }
                    })));
            row(list, "Days in the weekly view", String.valueOf(weekDays), () -> push(daysPage()));
            toggle(list, "Show week numbers", look.weekNumbers, on -> setLook("weekNumbers", on));
            toggle(list, "Highlight weekends", look.weekends, on -> setLook("weekends", on));
            toggle(list, "Dim past events", look.dimPast, on -> setLook("dimPast", on));
            toggle(list, "Dim completed tasks", look.dimDone, on -> setLook("dimDone", on));
            heading(list, "New events");
            int defRemind = prefs().getInt("defaultReminder", CalendarStore.NO_REMINDER);
            row(list, "Default reminder", reminderName(defRemind, false), () -> push(new Page("Default reminder", l -> {
                for (int r : CalendarStore.REMINDERS) choice(l, reminderName(r, false), defRemind == r,
                        () -> prefs().edit().putInt("defaultReminder", r).apply());
            })));
            int defLength = prefs().getInt("defaultLength", 60);
            row(list, "Default length", lengthName(defLength), () -> push(new Page("Default length", l -> {
                for (int m : new int[] {0, 15, 30, 45, 60, 90, 120, 180}) choice(l, lengthName(m), defLength == m,
                        () -> prefs().edit().putInt("defaultLength", m).apply());
            })));
            int defStart = prefs().getInt("defaultStart", -1);
            row(list, "Default start time", defStart < 0 ? "Next full hour" : clock(LocalTime.of(defStart / 60, defStart % 60)),
                    () -> push(new Page("Default start time", l -> {
                        choice(l, "Next full hour", defStart < 0, () -> prefs().edit().putInt("defaultStart", -1).apply());
                        for (int h : new int[] {7, 8, 9, 10, 12, 14, 18}) {
                            choice(l, clock(LocalTime.of(h, 0)), defStart == h * 60, () -> prefs().edit().putInt("defaultStart", h * 60).apply());
                        }
                    })));
            heading(list, "Moving events");
            action(list, "Go to a date", () -> {
                closeSheet();
                new DatePickerDialog(this, android.R.style.Theme_Material_Dialog, (v, y, m, d) -> {
                    selected = LocalDate.of(y, m + 1, d);
                    refresh();
                }, selected.getYear(), selected.getMonthValue() - 1, selected.getDayOfMonth()).show();
            });
            action(list, "Import events from an .ics file", () -> {
                closeSheet();
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/calendar", "text/x-vcalendar", "application/ics", "text/plain", "application/octet-stream"});
                startActivityForResult(i, IMPORT);
            });
            action(list, "Export events to an .ics file", () -> {
                closeSheet();
                if (store.events.isEmpty()) {
                    show("No events to export yet");
                    return;
                }
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("text/calendar");
                i.putExtra(Intent.EXTRA_TITLE, "Voyager calendar.ics");
                startActivityForResult(i, EXPORT);
            });
            if (StageService.showing(CalendarActivity.class)) danger(list, "Stop showing on monitor", () -> {
                closeSheet();
                toggleMonitor();
            });
            else action(list, "Show on monitor", () -> {
                closeSheet();
                stage();
            });
            if (!store.events.isEmpty()) danger(list, "Delete all events and tasks", () -> push(new Page("Delete everything?", l -> {
                TextView warn = text(13, 0xCCFFF1E0, false);
                warn.setSingleLine(false);
                warn.setText("All " + store.events.size() + " events and tasks go. Your calendars and settings stay.");
                warn.setPadding(Ui.dp(24), Ui.dp(4), Ui.dp(24), Ui.dp(8));
                l.addView(warn);
                danger(l, "Delete all events and tasks", () -> {
                    store.events.clear();
                    saved("Deleted all events and tasks");
                });
            })));
            TextView about = text(12, 0x80FFF1E0, false);
            about.setSingleLine(false);
            about.setText(store.events.size() + (store.events.size() == 1 ? " event" : " events")
                    + ", kept on this phone only. Export them to keep a copy.");
            about.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), 0);
            list.addView(about);
        });
    }

    private static String lengthName(int m) {
        if (m == 0) return "No length";
        if (m < 60) return m + " minutes";
        if (m % 60 == 0) return m / 60 + (m == 60 ? " hour" : " hours");
        return m / 60 + " h " + m % 60 + " min";
    }

    private void setLook(String key, boolean on) {
        prefs().edit().putBoolean(key, on).apply();
        readSettings();
        forget();
        refresh();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == IMPORT) importFrom(uri);
        else if (request == EXPORT) exportTo(uri);
    }

    void importFrom(Uri uri) {
        worker.execute(() -> {
            String text;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    b.write(buf, 0, n);
                    if (b.size() > 20_000_000) throw new java.io.IOException("too big");
                }
                text = b.toString(StandardCharsets.UTF_8.name());
            } catch (Exception e) {
                handler.post(() -> show("Could not read this file"));
                return;
            }
            handler.post(() -> {
                if (!text.contains("BEGIN:VCALENDAR") && !text.contains("BEGIN:VEVENT")) {
                    show("This is not a calendar (.ics) file");
                    return;
                }
                int added = store.importIcs(text);
                saved(added == 0 ? "No new events in this file" : "Added " + added + (added == 1 ? " event" : " events"));
            });
        });
    }

    private void exportTo(Uri uri) {
        String ics = store.toIcs();
        worker.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                out.write(ics.getBytes(StandardCharsets.UTF_8));
                handler.post(() -> show("Exported " + store.events.size() + " events"));
            } catch (Exception e) {
                handler.post(() -> show("Could not save the file"));
            }
        });
    }

    // ---------------------------------------------------------------- back and keys

    @Override
    protected void onBack() {
        if (!pages.isEmpty()) pop();
        else if (!query.isEmpty()) search.setText("");
        else Ui.leave(this);
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        if (getCurrentFocus() instanceof EditText) return false;
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_PAGE_UP:
                if (down) step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                if (down) step(1);
                return true;
            case KeyEvent.KEYCODE_T:
                if (down) goToday();
                return true;
            case KeyEvent.KEYCODE_N:
                if (down) newEvent(selected.atTime(defaultStart()));
                return true;
            case KeyEvent.KEYCODE_D: if (down) setView(DAILY); return true;
            case KeyEvent.KEYCODE_W: if (down) setView(WEEKLY); return true;
            case KeyEvent.KEYCODE_M: if (down) setView(MONTHLY); return true;
            case KeyEvent.KEYCODE_Y: if (down) setView(YEARLY); return true;
            case KeyEvent.KEYCODE_L: if (down) setView(LIST); return true;
            case KeyEvent.KEYCODE_F:
            case KeyEvent.KEYCODE_SLASH:
                if (down) search.requestFocus();
                return true;
            case KeyEvent.KEYCODE_Z:
                if (down && e.isCtrlPressed() && lastDeleted != null) {
                    store.put(lastDeleted);
                    lastDeleted = null;
                    saved("Brought back");
                }
                return e.isCtrlPressed();
            default:
                return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The day may have changed while away.
        if (body != null) refresh();
    }

    @Override
    protected void onPause() {
        if (timeline != null) prefs().edit().putFloat("hourHeight", timeline.hourHeight() * 100f / Ui.dp(100)).apply();
        super.onPause();
    }

    // For tests.
    CalendarStore store() { return store; }
    int view() { return view; }
    void chooseView(int v) { setView(v); }
    LocalDate selected() { return selected; }
    CalendarStore.Event draft() { return draft; }
    void openNew(LocalDateTime at) { newEvent(at); }
    void openOccurrence(CalendarStore.Occurrence o) { edit(o); }
    void saveDraft(int scope) { save(scope); }
    void deleteDraft(int scope) { delete(scope); }
    void setQuery(String q) { search.setText(q); }
}
