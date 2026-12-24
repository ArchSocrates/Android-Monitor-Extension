package app.voyager;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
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
 * A calendar kept on the phone: month, week, day and agenda views, events that repeat, reminders,
 * and .ics files to move events to and from other calendars. Shows on a monitor too.
 */
public class CalendarActivity extends GlassActivity {
    static final String DAY = "day";
    static final int MONTH = 0, WEEK = 1, ONE_DAY = 2, AGENDA = 3;
    private static final String[] MODES = {"Month", "Week", "Day", "Agenda"};
    private static final int IMPORT = 51, EXPORT = 52;
    /** Set from the phone's 12/24-hour setting. */
    static boolean h24 = true;

    private CalendarStore store;
    private int mode = MONTH;
    private LocalDate selected;
    private DayOfWeek weekStart;
    private FrameLayout body;
    private LinearLayout chips;
    private CalendarViews.Month month, monitorMonth;
    private CalendarViews.Timeline timeline, monitorTimeline;
    private TextView monitorTitle;
    private LinearLayout dayList;
    private boolean wantMonitor;
    private CalendarStore.Event draft;

    private final CalendarViews.Listener listener = new CalendarViews.Listener() {
        public void onDay(LocalDate day, boolean again) {
            if (mode == MONTH && again) {
                newEvent(day.atTime(nextHour()));
                return;
            }
            selected = day;
            if (mode != MONTH) setMode(ONE_DAY); else refresh();
        }
        public void onEvent(CalendarStore.Occurrence o) { edit(o.event); }
        public void onSlot(LocalDateTime at) { newEvent(at); }
        public void onSwipe(int direction) { step(direction); }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        h24 = android.text.format.DateFormat.is24HourFormat(this);
        CalendarViews.textScale = getResources().getDisplayMetrics().scaledDensity;
        store = CalendarStore.open(this);
        SharedPreferences p = prefs();
        mode = p.getInt("mode", MONTH);
        int ws = p.getInt("weekStart", 0);
        weekStart = ws == 0 ? WeekFields.of(Locale.getDefault()).getFirstDayOfWeek() : DayOfWeek.of(ws);
        selected = LocalDate.now();
        long day = getIntent().getLongExtra(DAY, 0);
        if (day != 0) selected = store.dateOf(day);
        build();
        finishLayout();
        refresh();
        CalendarAlarm.schedule(this);
    }

    private SharedPreferences prefs() { return getSharedPreferences("calendar", MODE_PRIVATE); }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        long day = i.getLongExtra(DAY, 0);
        if (day != 0) {
            selected = store.dateOf(day);
            refresh();
        }
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        Ui.init(this);
        // Turning the phone moves the day's list beside the month; rebuild that part.
        body.removeAllViews();
        month = null;
        timeline = null;
        refresh();
    }

    private void build() {
        topBar(circle(GlyphIcon.BACK, 0.5f, () -> Ui.leave(this)), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), null);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER);
        for (int i = 0; i < MODES.length; i++) {
            final int m = i;
            TextView c = new TextView(this);
            c.setText(MODES[i]);
            c.setTextSize(14);
            c.setGravity(Gravity.CENTER);
            c.setPadding(Ui.dp(18), 0, Ui.dp(18), 0);
            c.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            Ui.pressable(c, 0.9f, () -> setMode(m));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, Ui.dp(40));
            if (i > 0) cp.leftMargin = Ui.dp(8);
            chips.addView(c, cp);
        }
        chipScroll.addView(chips);
        FrameLayout.LayoutParams cs = at(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cs.topMargin = Ui.dp(92);
        root.addView(chipScroll, cs);

        body = new FrameLayout(this);
        FrameLayout.LayoutParams bp = match();
        bp.topMargin = Ui.dp(142);
        bp.bottomMargin = Ui.dp(118);
        bp.leftMargin = bp.rightMargin = Ui.dp(Ui.compact(this) ? 10 : 24);
        root.addView(body, bp);

        GlyphIcon today = circle(GlyphIcon.CALENDAR, 0.44f, this::goToday);
        today.setContentDescription("Today");
        GlyphIcon add = circle(GlyphIcon.ADD, 0.42f, () -> newEvent(selected.atTime(nextHour())));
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

    private static LocalTime nextHour() {
        LocalTime now = LocalTime.now();
        return now.getHour() >= 23 ? LocalTime.of(23, 0) : LocalTime.of(now.getHour() + 1, 0);
    }

    // ---------------------------------------------------------------- views

    private void setMode(int m) {
        if (m == mode && body.getChildCount() > 0) return;
        mode = m;
        prefs().edit().putInt("mode", m).apply();
        body.removeAllViews();
        month = null;
        timeline = null;
        refresh();
        if (wantMonitor) stage();
    }

    private LocalDate weekOf(LocalDate d) {
        return d.minusDays((d.getDayOfWeek().getValue() - weekStart.getValue() + 7) % 7);
    }

    private void step(int direction) {
        switch (mode) {
            case MONTH: selected = selected.plusMonths(direction); break;
            case WEEK: selected = selected.plusWeeks(direction); break;
            case ONE_DAY: selected = selected.plusDays(direction); break;
            default: selected = selected.plusWeeks(direction * 2L); break;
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
        switch (mode) {
            case WEEK: {
                LocalDate a = weekOf(selected), b = a.plusDays(6);
                if (a.getMonth() == b.getMonth()) return a.format(DateTimeFormatter.ofPattern("MMMM yyyy"));
                return a.format(DateTimeFormatter.ofPattern("MMM")) + " – " + b.format(DateTimeFormatter.ofPattern("MMM yyyy"));
            }
            case ONE_DAY: return selected.format(DateTimeFormatter.ofPattern("EEE d MMMM"));
            default: return selected.format(DateTimeFormatter.ofPattern("MMMM yyyy"));
        }
    }

    private void updateChips() {
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView c = (TextView) chips.getChildAt(i);
            boolean on = i == mode;
            c.setBackground(on ? new Ui.Glass(-1, 0xFFEBC071, 0xFFD08A45) : new Ui.Glass(-1, Ui.GLASS));
            c.setTextColor(on ? 0xFF2A1A0E : Ui.WHITE);
            c.setSelected(on);
        }
    }

    /** Draws the current view again after a change. */
    void refresh() {
        updateChips();
        title.setText(heading());
        LocalDate today = LocalDate.now();
        String sub;
        if (selected.equals(today)) sub = "Today";
        else if (selected.equals(today.plusDays(1))) sub = "Tomorrow";
        else if (selected.equals(today.minusDays(1))) sub = "Yesterday";
        else sub = selected.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy"));
        subtitle.setText(sub);
        switch (mode) {
            case MONTH: showMonth(); break;
            case WEEK: showTimeline(weekOf(selected), 7); break;
            case ONE_DAY: showTimeline(selected, 1); break;
            default: showAgenda(); break;
        }
        updateMonitor();
    }

    private void showMonth() {
        if (month == null) {
            body.removeAllViews();
            boolean wide = getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            month = new CalendarViews.Month(this);
            month.setListener(listener);
            split.addView(month, wide ? new LinearLayout.LayoutParams(0, -1, 1.6f) : new LinearLayout.LayoutParams(-1, 0, 1.25f));
            ScrollView s = new ScrollView(this);
            s.setVerticalScrollBarEnabled(false);
            dayList = new LinearLayout(this);
            dayList.setOrientation(LinearLayout.VERTICAL);
            dayList.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
            s.addView(dayList);
            LinearLayout.LayoutParams lp = wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1);
            if (wide) lp.leftMargin = Ui.dp(16);
            split.addView(s, lp);
            body.addView(split, match());
        }
        month.show(store, selected, selected, weekStart);
        dayList.removeAllViews();
        TextView head = text(13, 0x99FFF1E0, true);
        head.setGravity(Gravity.START);
        head.setText(selected.format(DateTimeFormatter.ofPattern("EEEE d MMMM")).toUpperCase(Locale.getDefault()));
        head.setPadding(Ui.dp(8), Ui.dp(4), 0, Ui.dp(6));
        dayList.addView(head);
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
            body.addView(timeline, match());
        }
        timeline.show(store, first, days);
    }

    private void showAgenda() {
        body.removeAllViews();
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, Ui.dp(12));
        s.addView(list);
        body.addView(s, match());
        LocalDate from = selected;
        List<CalendarStore.Occurrence> all = store.between(store.startOfDay(from), store.startOfDay(from.plusDays(60)));
        LocalDate shown = null;
        int count = 0;
        for (CalendarStore.Occurrence o : all) {
            LocalDate d = store.dateOf(o.start);
            if (d.isBefore(from)) d = from;
            if (!d.equals(shown)) {
                shown = d;
                TextView head = text(13, d.equals(LocalDate.now()) ? Ui.OCHRE : 0x99FFF1E0, true);
                head.setGravity(Gravity.START);
                head.setText(d.format(DateTimeFormatter.ofPattern("EEEE d MMMM")).toUpperCase(Locale.getDefault()));
                head.setPadding(Ui.dp(8), Ui.dp(count == 0 ? 4 : 18), 0, Ui.dp(2));
                list.addView(head);
            }
            list.addView(eventRow(o, d), rowParams());
            count++;
        }
        if (count == 0) {
            TextView none = text(15, 0x99FFF1E0, false);
            none.setSingleLine(false);
            none.setText("Nothing in the next 60 days.\nTap + to add an event.");
            none.setPadding(0, Ui.dp(48), 0, 0);
            list.addView(none, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /** One event as a glass row: its colour, its time and its title. */
    private View eventRow(CalendarStore.Occurrence o, LocalDate day) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(new Ui.Glass(Ui.dp(16), Ui.GLASS));
        r.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        View bar = new View(this);
        bar.setBackground(new Ui.Glass(-1, o.event.color));
        r.addView(bar, new LinearLayout.LayoutParams(Ui.dp(5), Ui.dp(36)));
        TextView when = text(13, 0xCCFFF1E0, false);
        when.setGravity(Gravity.START);
        when.setSingleLine(false);
        when.setMaxLines(2);
        when.setEllipsize(null);
        if (o.event.allDay) {
            when.setText("All day");
        } else {
            LocalDate s = store.dateOf(o.start);
            String start = s.equals(day) ? clock(store.timeOf(o.start).toLocalTime()) : "…";
            String end = store.dateOf(o.end).equals(day) ? clock(store.timeOf(o.end).toLocalTime()) : "…";
            when.setText(o.start == o.end ? start : start + "\n" + end);
        }
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(Ui.dp(h24 ? 52 : 80), -2);
        wp.leftMargin = Ui.dp(12);
        r.addView(when, wp);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(15, Ui.WHITE, true);
        name.setGravity(Gravity.START);
        name.setText(o.event.title.isEmpty() ? "Event" : o.event.title);
        words.addView(name);
        String more = o.event.place;
        if (o.event.repeat != CalendarStore.NONE) more = (more.isEmpty() ? "" : more + " · ") + CalendarStore.REPEATS[o.event.repeat];
        if (!more.isEmpty()) {
            TextView place = text(12, 0x99FFF1E0, false);
            place.setGravity(Gravity.START);
            place.setText(more);
            words.addView(place);
        }
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = Ui.dp(10);
        r.addView(words, np);
        Ui.pressable(r, 0.97f, () -> edit(o.event));
        return r;
    }

    // ---------------------------------------------------------------- the monitor

    private void toggleMonitor() {
        if (StageService.showing(CalendarActivity.class)) {
            StageService.stop(this);
            wantMonitor = false;
            monitorMonth = null;
            monitorTimeline = null;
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
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
            lp.topMargin = Ui.dp(16);
            if (mode == WEEK || mode == ONE_DAY) {
                monitorTimeline = new CalendarViews.Timeline(ctx);
                monitorTimeline.setFit(true);
                f.addView(monitorTimeline, lp);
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
        if (monitorMonth != null) monitorMonth.show(store, selected, selected, weekStart);
        if (monitorTimeline != null) {
            if (mode == ONE_DAY) monitorTimeline.show(store, selected, 1);
            else monitorTimeline.show(store, weekOf(selected), 7);
        }
    }

    // ---------------------------------------------------------------- editing events

    private void newEvent(LocalDateTime at) {
        CalendarStore.Event e = new CalendarStore.Event();
        e.start = store.at(at);
        e.end = store.at(at.plusHours(1));
        e.color = CalendarStore.COLORS[prefs().getInt("lastColor", 0) % CalendarStore.COLORS.length];
        draft = e;
        openSheet(editor(true));
    }

    private void edit(CalendarStore.Event e) {
        draft = e.copy();
        openSheet(editor(false));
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

    private Page editor(boolean isNew) {
        return new Page(isNew ? "New event" : "Event", list -> {
            CalendarStore.Event e = draft;
            EditText name = field("Title", e.title, false, s -> e.title = s);
            addField(list, name);
            if (isNew && e.title.isEmpty()) name.post(() -> {
                name.requestFocus();
                android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (im != null) im.showSoftInput(name, 0);
            });
            toggle(list, "All day", e.allDay, on -> {
                e.allDay = on;
                if (on) {
                    LocalDate a = store.dateOf(e.start), b = store.dateOf(Math.max(e.start, e.end - 1));
                    e.start = store.startOfDay(a);
                    e.end = store.startOfDay(b.plusDays(1));
                } else {
                    LocalDate a = store.dateOf(e.start);
                    e.start = store.at(a.atTime(nextHour()));
                    e.end = e.start + 3_600_000L;
                }
                refreshSheet();
            });
            row(list, "Starts", whenText(e.start, e.allDay), () -> pickWhen(e, true));
            long shownEnd = e.allDay ? Math.max(e.start, e.end - 1) : e.end;
            row(list, "Ends", whenText(shownEnd, e.allDay), () -> pickWhen(e, false));
            row(list, "Repeat", CalendarStore.REPEATS[e.repeat], () -> push(new Page("Repeat", l -> {
                for (int i = 0; i < CalendarStore.REPEATS.length; i++) {
                    final int r = i;
                    choice(l, CalendarStore.REPEATS[i], e.repeat == i, () -> e.repeat = r);
                }
            })));
            row(list, "Reminder", reminderName(e.remind, e.allDay), () -> push(new Page("Reminder", l -> {
                for (int r : CalendarStore.REMINDERS) choice(l, reminderName(r, e.allDay), e.remind == r, () -> e.remind = r);
            })));
            int ci = 0;
            for (int i = 0; i < CalendarStore.COLORS.length; i++) if (CalendarStore.COLORS[i] == e.color) ci = i;
            row(list, "Colour", CalendarStore.COLOR_NAMES[ci], () -> push(new Page("Colour", l -> {
                for (int i = 0; i < CalendarStore.COLORS.length; i++) {
                    final int k = i;
                    choice(l, CalendarStore.COLOR_NAMES[i], e.color == CalendarStore.COLORS[i], () -> e.color = CalendarStore.COLORS[k]);
                    // A swatch at the start of each row.
                    LinearLayout r = (LinearLayout) l.getChildAt(l.getChildCount() - 1);
                    View sw = new View(this);
                    sw.setBackground(new Ui.Glass(-1, CalendarStore.COLORS[i]));
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18));
                    sp.rightMargin = Ui.dp(14);
                    r.addView(sw, 0, sp);
                }
            })));
            addField(list, field("Place", e.place, false, s -> e.place = s));
            addField(list, field("Notes", e.notes, true, s -> e.notes = s));
            action(list, isNew ? "Add event" : "Save changes", () -> save(e));
            ((TextView) ((LinearLayout) list.getChildAt(list.getChildCount() - 1)).getChildAt(0)).setTextColor(Ui.OCHRE);
            if (!isNew) {
                action(list, "Duplicate", () -> {
                    CalendarStore.Event copy = e.copy();
                    copy.id = 0;
                    store.put(copy);
                    saved("Duplicated");
                });
                danger(list, e.repeat == CalendarStore.NONE ? "Delete event" : "Delete event and all its repeats", () -> {
                    CalendarStore.Event old = store.find(e.id);
                    store.remove(e.id);
                    saved(null);
                    if (old != null) undoable(old);
                });
            }
        });
    }

    private void undoable(CalendarStore.Event old) {
        show("Deleted \"" + (old.title.isEmpty() ? "Event" : old.title) + "\"");
        lastDeleted = old;
    }

    private CalendarStore.Event lastDeleted;

    static String reminderName(int minutes, boolean allDay) {
        if (minutes == CalendarStore.NO_REMINDER) return "None";
        if (minutes == 0) return allDay ? "At midnight" : "When it starts";
        if (minutes < 60) return minutes + " minutes before";
        if (minutes == 60) return "1 hour before";
        if (minutes < 1440) return minutes / 60 + " hours before";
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
            e.end = ms + (e.allDay ? Math.max(length, 86_400_000L) : length);
            if (e.allDay) e.end = store.startOfDay(store.dateOf(e.end - 1).plusDays(1));
        } else {
            e.end = e.allDay ? store.startOfDay(store.dateOf(ms).plusDays(1)) : ms;
            if (e.end < e.start) {
                show("The end can't be before the start");
                e.end = e.allDay ? store.startOfDay(store.dateOf(e.start).plusDays(1)) : e.start + 3_600_000L;
            }
        }
        refreshSheet();
    }

    private void save(CalendarStore.Event e) {
        if (e.title.trim().isEmpty()) e.title = "Event";
        e.title = e.title.trim();
        for (int i = 0; i < CalendarStore.COLORS.length; i++) if (CalendarStore.COLORS[i] == e.color) prefs().edit().putInt("lastColor", i).apply();
        store.put(e);
        selected = store.dateOf(e.start);
        if (e.remind != CalendarStore.NO_REMINDER && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 3);
        }
        saved(null);
    }

    private void saved(String message) {
        store.save();
        CalendarAlarm.schedule(this);
        hideKeyboard();
        closeSheet();
        refresh();
        if (message != null) show(message);
    }

    private void hideKeyboard() {
        android.view.inputmethod.InputMethodManager im = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (im != null && getCurrentFocus() != null) im.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
    }

    // ---------------------------------------------------------------- settings

    private Page settings() {
        return new Page("Calendar", list -> {
            row(list, "View", MODES[mode], () -> push(new Page("View", l -> {
                for (int i = 0; i < MODES.length; i++) {
                    final int m = i;
                    choice(l, MODES[i], mode == i, () -> setMode(m));
                }
            })));
            row(list, "Week starts on", weekStart.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()),
                    () -> push(new Page("Week starts on", l -> {
                        for (DayOfWeek d : new DayOfWeek[] {DayOfWeek.MONDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY}) {
                            choice(l, d.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()), weekStart == d, () -> {
                                weekStart = d;
                                prefs().edit().putInt("weekStart", d.getValue()).apply();
                                refresh();
                            });
                        }
                    })));
            action(list, "Go to a date", () -> {
                closeSheet();
                new DatePickerDialog(this, android.R.style.Theme_Material_Dialog, (v, y, m, d) -> {
                    selected = LocalDate.of(y, m + 1, d);
                    refresh();
                }, selected.getYear(), selected.getMonthValue() - 1, selected.getDayOfMonth()).show();
            });
            action(list, "Import events (.ics)", () -> {
                closeSheet();
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/calendar", "text/x-vcalendar", "application/ics", "text/plain", "application/octet-stream"});
                startActivityForResult(i, IMPORT);
            });
            action(list, "Export all events (.ics)", () -> {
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
            TextView about = text(12, 0x80FFF1E0, false);
            about.setSingleLine(false);
            about.setText(store.events.size() + (store.events.size() == 1 ? " event" : " events")
                    + ", kept on this phone only. Export them to keep a copy.");
            about.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), 0);
            list.addView(about);
        });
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
                store.save();
                CalendarAlarm.schedule(this);
                refresh();
                show(added == 0 ? "No new events in this file" : "Added " + added + (added == 1 ? " event" : " events"));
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

    // ---------------------------------------------------------------- keys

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
                if (down) newEvent(selected.atTime(nextHour()));
                return true;
            case KeyEvent.KEYCODE_M: if (down) setMode(MONTH); return true;
            case KeyEvent.KEYCODE_W: if (down) setMode(WEEK); return true;
            case KeyEvent.KEYCODE_D: if (down) setMode(ONE_DAY); return true;
            case KeyEvent.KEYCODE_A: if (down) setMode(AGENDA); return true;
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

    // For tests.
    CalendarStore store() { return store; }
    int mode() { return mode; }
    LocalDate selected() { return selected; }
    CalendarStore.Event draft() { return draft; }
    void openNew(LocalDateTime at) { newEvent(at); }
    void saveDraft() { save(draft); }
}
