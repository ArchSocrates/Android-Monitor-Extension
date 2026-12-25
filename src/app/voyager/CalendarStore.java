package app.voyager;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * The calendar's events and calendars (Personal, Work…), kept in one file on the phone
 * (files/calendar.json). Events can repeat by rules like "every 2 weeks on Monday and Thursday",
 * "the fourth Tuesday of each month" or "the last day of the month", forever, until a date or a
 * number of times, with single dates left out. Tasks are events that can be ticked off.
 * Reads and writes iCalendar (.ics) files without a network.
 */
final class CalendarStore {
    static final int NONE = 0, DAILY = 1, WEEKLY = 2, MONTHLY = 3, YEARLY = 4;
    static final String[] REPEATS = {"Does not repeat", "Daily", "Weekly", "Monthly", "Yearly"};
    /** How a monthly or yearly event picks its day. */
    static final int SAME_DAY = 0, NTH_WEEKDAY = 1, LAST_WEEKDAY = 2, LAST_DAY = 3;
    /** Minutes before the start; NO_REMINDER for none. */
    static final int NO_REMINDER = -1;
    static final int[] REMINDERS = {NO_REMINDER, 0, 5, 10, 15, 30, 60, 120, 1440, 2880, 10080};
    // Jupiter's colours, as on the home screen cards.
    static final int[] COLORS = {0xFFD0603F, 0xFFE3A857, 0xFF3F9A88, 0xFF4F86B8, 0xFF7A5BA8, 0xFFB04C66,
            0xFF8E5B3C, 0xFF6B9A4A, 0xFF4BA3C3, 0xFFC77B30, 0xFF8A8F98, 0xFFD98BA8};
    static final String[] COLOR_NAMES = {"Red spot", "Ochre", "Teal", "Blue", "Violet", "Rose",
            "Belt brown", "Green", "Sky", "Amber", "Grey", "Pink"};

    /** A group of events with a colour, which can be shown or hidden. */
    static final class Cal {
        long id;
        String name;
        int color;
        boolean visible = true;
        Cal(long id, String name, int color) {
            this.id = id;
            this.name = name;
            this.color = color;
        }
    }

    static final class Event {
        long id;
        String title = "", place = "", notes = "";
        long start, end;      // epoch ms of the first time; all-day events run midnight to midnight
        boolean allDay;
        long calendar = 1;
        /** 0 takes the calendar's colour. */
        int color;
        boolean task;
        // Repeating.
        int repeat = NONE;
        int interval = 1;
        /** Weekly: days as bits, Monday = bit 0. 0 means the start's day. */
        int weekdays;
        int monthly = SAME_DAY;
        /** Last start that can happen, 0 for none. */
        long until;
        /** How many times it happens, 0 for no limit. */
        int count;
        final TreeSet<Long> skipped = new TreeSet<>();
        /** Starts of the times a task was ticked off. */
        final TreeSet<Long> done = new TreeSet<>();
        int[] reminders = {NO_REMINDER, NO_REMINDER, NO_REMINDER};

        Event copy() {
            Event e = new Event();
            e.id = id; e.title = title; e.place = place; e.notes = notes;
            e.start = start; e.end = end; e.allDay = allDay; e.calendar = calendar; e.color = color; e.task = task;
            e.repeat = repeat; e.interval = interval; e.weekdays = weekdays; e.monthly = monthly; e.until = until; e.count = count;
            e.skipped.addAll(skipped);
            e.done.addAll(done);
            e.reminders = reminders.clone();
            return e;
        }

        long length() { return Math.max(0, end - start); }

        boolean hasReminder() {
            for (int r : reminders) if (r != NO_REMINDER) return true;
            return false;
        }
    }

    /** One time an event happens. */
    static final class Occurrence implements Comparable<Occurrence> {
        final Event event;
        final long start, end;
        Occurrence(Event event, long start, long end) {
            this.event = event;
            this.start = start;
            this.end = end;
        }
        boolean done() { return event.task && event.done.contains(start); }
        public int compareTo(Occurrence o) {
            if (event.allDay != o.event.allDay) return event.allDay ? -1 : 1;
            int c = Long.compare(start, o.start);
            return c != 0 ? c : Long.compare(o.end - o.start, end - start);
        }
    }

    final ArrayList<Event> events = new ArrayList<>();
    final ArrayList<Cal> calendars = new ArrayList<>();
    private final File file;
    private final ZoneId zone;
    private long nextId = 1, nextCal = 1;

    CalendarStore(File file, ZoneId zone) {
        this.file = file;
        this.zone = zone;
        load();
        if (calendars.isEmpty()) defaultCalendars();
    }

    static CalendarStore open(Context c) {
        CalendarStore s = new CalendarStore(new File(c.getFilesDir(), "calendar.json"), ZoneId.systemDefault());
        s.context = c.getApplicationContext();
        return s;
    }

    /** Set when opened for the app, so saving refreshes the home-screen widgets. */
    private Context context;

    ZoneId zone() { return zone; }

    private void defaultCalendars() {
        String[] names = {"Personal", "Work", "Family", "Birthdays", "Holidays"};
        int[] colors = {COLORS[1], COLORS[3], COLORS[2], COLORS[5], COLORS[0]};
        for (int i = 0; i < names.length; i++) calendars.add(new Cal(nextCal++, names[i], colors[i]));
    }

    Cal calendar(long id) {
        for (Cal c : calendars) if (c.id == id) return c;
        return calendars.isEmpty() ? null : calendars.get(0);
    }

    Cal addCalendar(String name, int color) {
        Cal c = new Cal(nextCal++, name, color);
        calendars.add(c);
        return c;
    }

    /** Removes a calendar; its events move to the first one left. */
    void removeCalendar(Cal c) {
        if (calendars.size() <= 1) return;
        calendars.remove(c);
        long to = calendars.get(0).id;
        for (Event e : events) if (e.calendar == c.id) e.calendar = to;
    }

    int colorOf(Event e) {
        if (e.color != 0) return e.color;
        Cal c = calendar(e.calendar);
        return c == null ? COLORS[1] : c.color;
    }

    boolean visible(Event e) {
        Cal c = calendar(e.calendar);
        return c == null || c.visible;
    }

    // ---------------------------------------------------------------- reading and saving

    private void load() {
        events.clear();
        calendars.clear();
        if (file == null || !file.exists()) return;
        try {
            byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
            JSONObject root = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONArray cals = root.optJSONArray("calendars");
            if (cals != null) for (int i = 0; i < cals.length(); i++) {
                JSONObject o = cals.getJSONObject(i);
                Cal c = new Cal(o.getLong("id"), o.optString("name", "Calendar"), o.optInt("color", COLORS[1]));
                c.visible = o.optBoolean("visible", true);
                calendars.add(c);
                nextCal = Math.max(nextCal, c.id + 1);
            }
            if (calendars.isEmpty()) defaultCalendars();
            JSONArray a = root.getJSONArray("events");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Event e = new Event();
                e.id = o.getLong("id");
                e.title = o.optString("title");
                e.place = o.optString("place");
                e.notes = o.optString("notes");
                e.start = o.getLong("start");
                e.end = o.optLong("end", e.start);
                e.allDay = o.optBoolean("allDay");
                e.calendar = o.optLong("calendar", calendars.get(0).id);
                // Version 3.0 kept a colour on every event.
                e.color = o.optInt("color", 0);
                e.task = o.optBoolean("task");
                e.repeat = o.optInt("repeat", NONE);
                e.interval = Math.max(1, o.optInt("interval", 1));
                e.weekdays = o.optInt("weekdays");
                e.monthly = o.optInt("monthly", SAME_DAY);
                // Version 3.0 moved a monthly event on the 31st to the end of shorter months.
                if (!o.has("monthly") && e.repeat == MONTHLY && dateOf(e.start).getDayOfMonth() == 31) e.monthly = LAST_DAY;
                e.until = o.optLong("until");
                e.count = o.optInt("count");
                readSet(o.optJSONArray("skipped"), e.skipped);
                readSet(o.optJSONArray("done"), e.done);
                JSONArray r = o.optJSONArray("reminders");
                if (r != null) {
                    for (int k = 0; k < 3 && k < r.length(); k++) e.reminders[k] = r.getInt(k);
                } else {
                    e.reminders[0] = o.optInt("remind", NO_REMINDER);
                }
                events.add(e);
                nextId = Math.max(nextId, e.id + 1);
            }
        } catch (Exception e) {
            Ui.warn("Calendar file unreadable; keeping it and starting empty", e);
            events.clear();
            calendars.clear();
            if (file.exists()) file.renameTo(new File(file.getPath() + ".unreadable"));
        }
    }

    private static void readSet(JSONArray a, TreeSet<Long> into) throws Exception {
        if (a != null) for (int k = 0; k < a.length(); k++) into.add(a.getLong(k));
    }

    private static JSONArray set(TreeSet<Long> s) {
        JSONArray a = new JSONArray();
        for (long v : s) a.put(v);
        return a;
    }

    void save() {
        if (file == null) return;
        try {
            JSONArray cals = new JSONArray();
            for (Cal c : calendars) cals.put(new JSONObject().put("id", c.id).put("name", c.name).put("color", c.color).put("visible", c.visible));
            JSONArray a = new JSONArray();
            for (Event e : events) {
                JSONObject o = new JSONObject().put("id", e.id).put("title", e.title).put("place", e.place)
                        .put("notes", e.notes).put("start", e.start).put("end", e.end).put("allDay", e.allDay)
                        .put("calendar", e.calendar).put("color", e.color).put("task", e.task)
                        .put("repeat", e.repeat).put("interval", e.interval).put("weekdays", e.weekdays)
                        .put("monthly", e.monthly).put("until", e.until).put("count", e.count)
                        .put("skipped", set(e.skipped)).put("done", set(e.done))
                        .put("reminders", new JSONArray().put(e.reminders[0]).put(e.reminders[1]).put(e.reminders[2]));
                a.put(o);
            }
            byte[] bytes = new JSONObject().put("version", 2).put("calendars", cals).put("events", a)
                    .toString().getBytes(StandardCharsets.UTF_8);
            // Write a new file, then swap it in, so a crash mid-write keeps the old events.
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(bytes);
                out.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new java.io.IOException("Could not replace " + file);
        } catch (Exception e) {
            Ui.warn("Could not save the calendar", e);
        }
        if (context != null) Widgets.refreshAll(context);
    }

    Event find(long id) {
        for (Event e : events) if (e.id == id) return e;
        return null;
    }

    /** Adds a new event or replaces the one with the same id. */
    void put(Event e) {
        if (e.id == 0) e.id = nextId++;
        if (e.end < e.start) e.end = e.start;
        if (calendar(e.calendar) != null && calendar(e.calendar).id != e.calendar) e.calendar = calendar(e.calendar).id;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i).id == e.id) {
                events.set(i, e);
                return;
            }
        }
        events.add(e);
    }

    void remove(long id) {
        for (int i = events.size() - 1; i >= 0; i--) if (events.get(i).id == id) events.remove(i);
    }

    // ---------------------------------------------------------------- times

    long startOfDay(LocalDate d) { return d.atStartOfDay(zone).toInstant().toEpochMilli(); }

    LocalDate dateOf(long ms) { return Instant.ofEpochMilli(ms).atZone(zone).toLocalDate(); }

    LocalDateTime timeOf(long ms) { return Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime(); }

    long at(LocalDateTime t) { return t.atZone(zone).toInstant().toEpochMilli(); }

    /** Monday = bit 0 … Sunday = bit 6. */
    static int bit(DayOfWeek d) { return 1 << (d.getValue() - 1); }

    /** Which of its weeks of the month a date falls in: 1 to 5. */
    static int nth(LocalDate d) { return (d.getDayOfMonth() - 1) / 7 + 1; }

    static boolean lastOfItsKind(LocalDate d) { return d.plusWeeks(1).getMonth() != d.getMonth(); }

    /** The day an event happens in a given month, or null if it skips that month. */
    private static LocalDate dayIn(YearMonth m, LocalDate first, int mode) {
        switch (mode) {
            case NTH_WEEKDAY: {
                LocalDate d = m.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(nth(first), first.getDayOfWeek()));
                return d.getMonth() == m.getMonth() ? d : null;
            }
            case LAST_WEEKDAY: return m.atEndOfMonth().with(TemporalAdjusters.previousOrSame(first.getDayOfWeek()));
            case LAST_DAY: return m.atEndOfMonth();
            default: return first.getDayOfMonth() <= m.lengthOfMonth() ? m.atDay(first.getDayOfMonth()) : null;
        }
    }

    interface Each { boolean take(long start); }

    /**
     * Every start of an event in order, from the first, until each says stop or the rule ends.
     * Skipped dates are left out but still count towards a "number of times" limit.
     */
    void starts(Event e, long until, Each each) {
        if (e.repeat == NONE) {
            if (e.start < until) each.take(e.start);
            return;
        }
        LocalDateTime t0 = timeOf(e.start);
        LocalDate first = t0.toLocalDate();
        LocalTime time = t0.toLocalTime();
        int n = 0, step = Math.max(1, e.interval);
        for (long k = 0; k < 200_000; k++) {
            ArrayList<LocalDate> days = new ArrayList<>(7);
            switch (e.repeat) {
                case DAILY: days.add(first.plusDays(k * step)); break;
                case WEEKLY: {
                    int mask = e.weekdays == 0 ? bit(first.getDayOfWeek()) : e.weekdays;
                    LocalDate monday = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(k * step);
                    for (int d = 0; d < 7; d++) {
                        LocalDate day = monday.plusDays(d);
                        if ((mask & (1 << d)) != 0 && !day.isBefore(first)) days.add(day);
                    }
                    break;
                }
                case MONTHLY: {
                    LocalDate day = dayIn(YearMonth.from(first).plusMonths(k * step), first, e.monthly);
                    if (day != null && !day.isBefore(first)) days.add(day);
                    break;
                }
                default: {
                    YearMonth ym = YearMonth.from(first).plusYears(k * step);
                    LocalDate day = dayIn(ym, first, e.monthly);
                    if (day != null && !day.isBefore(first)) days.add(day);
                    break;
                }
            }
            for (LocalDate d : days) {
                long s = at(d.atTime(time));
                if (s >= until || (e.until != 0 && s > e.until)) return;
                if (e.count != 0 && n >= e.count) return;
                n++;
                if (!e.skipped.contains(s) && !each.take(s)) return;
            }
            // Stop once a whole period lies past the range or the rule's end.
            LocalDate period;
            switch (e.repeat) {
                case DAILY: period = first.plusDays(k * step); break;
                case WEEKLY: period = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(k * step); break;
                case MONTHLY: period = YearMonth.from(first).plusMonths(k * step).atDay(1); break;
                default: period = YearMonth.from(first).plusYears(k * step).atDay(1); break;
            }
            long p0 = startOfDay(period);
            if (p0 >= until || (e.until != 0 && p0 > e.until)) return;
        }
    }

    /** Every time any shown event overlaps [from, to), in order: all-day first, then by start. */
    List<Occurrence> between(long from, long to) { return between(from, to, false); }

    List<Occurrence> between(long from, long to, boolean hidden) {
        ArrayList<Occurrence> out = new ArrayList<>();
        for (Event e : events) {
            if (!hidden && !visible(e)) continue;
            long len = e.length();
            // Without a count, jump close to the range first; months and years walk from there.
            Event walk = e;
            if (e.count == 0 && (e.repeat == DAILY || e.repeat == WEEKLY) && from - len > e.start + 14L * 86_400_000L) {
                long period = (e.repeat == DAILY ? 1L : 7L) * Math.max(1, e.interval);
                long skip = ChronoUnit.DAYS.between(dateOf(e.start), dateOf(from - len)) / period - 1;
                if (skip > 0) {
                    walk = e.copy();
                    LocalDateTime t = timeOf(e.start);
                    LocalDate d = t.toLocalDate().plusDays(skip * period);
                    if (e.repeat == WEEKLY && e.weekdays == 0) walk.weekdays = bit(t.getDayOfWeek());
                    walk.start = at(d.atTime(t.toLocalTime()));
                }
            }
            starts(walk, to, s -> {
                if (overlaps(s, s + len, from, to)) out.add(new Occurrence(e, s, s + len));
                return true;
            });
        }
        Collections.sort(out);
        return out;
    }

    private static boolean overlaps(long s, long e, long from, long to) {
        // A zero-length event counts on the instant it starts.
        return s < to && (e > from || (e == s && s >= from));
    }

    List<Occurrence> on(LocalDate d) { return between(startOfDay(d), startOfDay(d.plusDays(1))); }

    /** Which time of its series this start is, from 0; -1 if it is not one. */
    int indexOf(Event e, long start) {
        int[] i = {0, -1};
        starts(e, start + 1, s -> {
            if (s == start) i[1] = i[0];
            i[0]++;
            return s < start;
        });
        return i[1];
    }

    /** Reminder times in (after, until], soonest first: {time, event id, occurrence start}. */
    List<long[]> reminders(long after, long until) {
        ArrayList<long[]> out = new ArrayList<>();
        // A reminder can come up to a week before its event.
        for (Occurrence o : between(after, until + 7L * 86_400_000L + 1, true)) {
            if (o.done()) continue;
            for (int r : o.event.reminders) {
                if (r == NO_REMINDER) continue;
                long t = o.start - r * 60_000L;
                if (t > after && t <= until) out.add(new long[] {t, o.event.id, o.start});
            }
        }
        out.sort((a, b) -> Long.compare(a[0], b[0]));
        return out;
    }

    // ---------------------------------------------------------------- changing one of a series

    /** Leaves one time out of a repeating event. */
    void skip(Event e, long start) { e.skipped.add(start); }

    /** Ends a series just before this time; returns false if this was its first time. */
    boolean endBefore(Event e, long start) {
        int index = indexOf(e, start);
        if (index <= 0) return false;
        if (e.count != 0) e.count = index;
        else e.until = start - 1;
        return true;
    }

    /** What is left of a series from this time on, as a new event starting then. */
    Event from(Event e, long start) {
        Event rest = e.copy();
        rest.id = 0;
        int index = indexOf(e, start);
        rest.start = start;
        rest.end = start + e.length();
        if (e.count != 0 && index > 0) rest.count = e.count - index;
        rest.skipped.removeIf(s -> s < start);
        rest.done.removeIf(s -> s < start);
        return rest;
    }

    // ---------------------------------------------------------------- words

    static String repeatText(Event e) {
        if (e.repeat == NONE) return REPEATS[0];
        return ruleText(e, e.start == 0 ? LocalDate.now() : Instant.ofEpochMilli(e.start).atZone(ZoneId.systemDefault()).toLocalDate());
    }

    static String ruleText(Event e, LocalDate first) {
        String[] unit = {"", "day", "week", "month", "year"};
        String s = e.interval <= 1 ? REPEATS[e.repeat] : "Every " + e.interval + " " + unit[e.repeat] + "s";
        if (e.repeat == WEEKLY) {
            int mask = e.weekdays == 0 ? bit(first.getDayOfWeek()) : e.weekdays;
            if (mask == 0x1F) s += " on weekdays";
            else if (mask != bit(first.getDayOfWeek())) {
                StringBuilder b = new StringBuilder();
                for (int d = 0; d < 7; d++) if ((mask & (1 << d)) != 0) {
                    if (b.length() > 0) b.append(", ");
                    b.append(DayOfWeek.of(d + 1).getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()));
                }
                s += " on " + b;
            }
        } else if (e.repeat == MONTHLY || e.repeat == YEARLY) {
            String month = e.repeat == YEARLY ? " of " + first.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()) : "";
            if (e.monthly == NTH_WEEKDAY) s += ", " + monthlyText(NTH_WEEKDAY, first) + month;
            else if (e.monthly == LAST_WEEKDAY) s += ", " + monthlyText(LAST_WEEKDAY, first) + month;
            else if (e.monthly == LAST_DAY) s += ", " + monthlyText(LAST_DAY, first) + month;
        }
        if (e.count > 0) s += ", " + e.count + (e.count == 1 ? " time" : " times");
        else if (e.until > 0) s += ", until " + Instant.ofEpochMilli(e.until).atZone(ZoneId.systemDefault()).toLocalDate()
                .format(DateTimeFormatter.ofPattern("d MMM yyyy"));
        return s;
    }

    static String monthlyText(int mode, LocalDate d) {
        String day = d.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault());
        String[] order = {"", "first", "second", "third", "fourth", "fifth"};
        switch (mode) {
            case NTH_WEEKDAY: return "on the " + order[nth(d)] + " " + day;
            case LAST_WEEKDAY: return "on the last " + day;
            case LAST_DAY: return "on the last day of the month";
            default: return "on day " + d.getDayOfMonth();
        }
    }

    // ---------------------------------------------------------------- iCalendar

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String[] FREQ = {"", "DAILY", "WEEKLY", "MONTHLY", "YEARLY"};
    private static final String[] BYDAY = {"MO", "TU", "WE", "TH", "FR", "SA", "SU"};

    private String stamp(long ms, boolean allDay) {
        return allDay ? DAY.format(dateOf(ms)) : UTC.format(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC));
    }

    String toIcs() {
        StringBuilder b = new StringBuilder();
        b.append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Voyager//Calendar//EN\r\nCALSCALE:GREGORIAN\r\n");
        String now = UTC.format(Instant.now().atZone(ZoneOffset.UTC));
        for (Event e : events) {
            b.append("BEGIN:VEVENT\r\n");
            fold(b, "UID:" + e.id + "-" + e.start + "@voyager.local");
            fold(b, "DTSTAMP:" + now);
            if (e.allDay) {
                LocalDate first = dateOf(e.start);
                LocalDate after = dateOf(Math.max(e.end, e.start + 1) - 1).plusDays(1);
                fold(b, "DTSTART;VALUE=DATE:" + DAY.format(first));
                fold(b, "DTEND;VALUE=DATE:" + DAY.format(after));
            } else {
                fold(b, "DTSTART:" + stamp(e.start, false));
                fold(b, "DTEND:" + stamp(e.end, false));
            }
            fold(b, "SUMMARY:" + escape(e.title));
            if (!e.place.isEmpty()) fold(b, "LOCATION:" + escape(e.place));
            if (!e.notes.isEmpty()) fold(b, "DESCRIPTION:" + escape(e.notes));
            Cal c = calendar(e.calendar);
            if (c != null) fold(b, "CATEGORIES:" + escape(c.name));
            if (e.task) {
                fold(b, "X-VOYAGER-TASK:1");
                if (!e.done.isEmpty()) {
                    StringBuilder d = new StringBuilder();
                    for (long t : e.done) d.append(d.length() == 0 ? "" : ",").append(t);
                    fold(b, "X-VOYAGER-DONE:" + d);
                }
            }
            if (e.repeat != NONE) fold(b, "RRULE:" + rrule(e));
            if (!e.skipped.isEmpty()) {
                StringBuilder x = new StringBuilder(e.allDay ? "EXDATE;VALUE=DATE:" : "EXDATE:");
                boolean firstOne = true;
                for (long s : e.skipped) {
                    x.append(firstOne ? "" : ",").append(stamp(s, e.allDay));
                    firstOne = false;
                }
                fold(b, x.toString());
            }
            for (int r : e.reminders) {
                if (r == NO_REMINDER) continue;
                b.append("BEGIN:VALARM\r\nACTION:DISPLAY\r\n");
                fold(b, "DESCRIPTION:" + escape(e.title));
                fold(b, "TRIGGER:-PT" + r + "M");
                b.append("END:VALARM\r\n");
            }
            b.append("END:VEVENT\r\n");
        }
        b.append("END:VCALENDAR\r\n");
        return b.toString();
    }

    private String rrule(Event e) {
        StringBuilder r = new StringBuilder("FREQ=" + FREQ[e.repeat]);
        if (e.interval > 1) r.append(";INTERVAL=").append(e.interval);
        LocalDate first = dateOf(e.start);
        String dayCode = BYDAY[first.getDayOfWeek().getValue() - 1];
        if (e.repeat == WEEKLY && e.weekdays != 0) {
            r.append(";BYDAY=");
            boolean firstOne = true;
            for (int d = 0; d < 7; d++) if ((e.weekdays & (1 << d)) != 0) {
                r.append(firstOne ? "" : ",").append(BYDAY[d]);
                firstOne = false;
            }
        }
        if (e.repeat == MONTHLY || e.repeat == YEARLY) {
            if (e.monthly == NTH_WEEKDAY) r.append(";BYDAY=").append(nth(first)).append(dayCode);
            else if (e.monthly == LAST_WEEKDAY) r.append(";BYDAY=-1").append(dayCode);
            else if (e.monthly == LAST_DAY) r.append(";BYMONTHDAY=-1");
            if (e.repeat == YEARLY && e.monthly != SAME_DAY) r.append(";BYMONTH=").append(first.getMonthValue());
        }
        if (e.count > 0) r.append(";COUNT=").append(e.count);
        else if (e.until > 0) r.append(";UNTIL=").append(stamp(e.until, false));
        return r.toString();
    }

    /** Lines longer than 75 bytes continue on the next line after a space (RFC 5545). */
    private static void fold(StringBuilder b, String line) {
        int used = 0;
        StringBuilder part = new StringBuilder();
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            int bytes = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (used + bytes > 74) {
                b.append(part).append("\r\n ");
                part.setLength(0);
                used = 1;
            }
            part.appendCodePoint(cp);
            used += bytes;
            i += Character.charCount(cp);
        }
        b.append(part).append("\r\n");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n");
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' || n == 'N' ? '\n' : n);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /** Adds the events in an .ics file; returns how many. Skips ones already here. */
    int importIcs(String text) {
        String[] raw = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        ArrayList<String> lines = new ArrayList<>();
        for (String l : raw) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && !lines.isEmpty()) {
                lines.set(lines.size() - 1, lines.get(lines.size() - 1) + l.substring(1));
            } else if (!l.isEmpty()) {
                lines.add(l);
            }
        }
        int added = 0, alarms = 0;
        Event e = null;
        boolean inAlarm = false;
        long endMs = Long.MIN_VALUE, durationMs = -1;
        String rule = null, category = null;
        ArrayList<String[]> exdates = new ArrayList<>();
        for (String l : lines) {
            int colon = l.indexOf(':');
            if (colon < 0) continue;
            String head = l.substring(0, colon), value = l.substring(colon + 1);
            String name = head.contains(";") ? head.substring(0, head.indexOf(';')) : head;
            name = name.toUpperCase(Locale.ROOT);
            if (name.equals("BEGIN") && (value.equalsIgnoreCase("VEVENT") || value.equalsIgnoreCase("VTODO"))) {
                e = new Event();
                e.task = value.equalsIgnoreCase("VTODO");
                e.start = Long.MIN_VALUE;
                endMs = Long.MIN_VALUE;
                durationMs = -1;
                rule = null;
                category = null;
                alarms = 0;
                exdates.clear();
                continue;
            }
            if (e == null) continue;
            if (name.equals("BEGIN") && value.equalsIgnoreCase("VALARM")) { inAlarm = true; continue; }
            if (name.equals("END") && value.equalsIgnoreCase("VALARM")) { inAlarm = false; continue; }
            if (inAlarm) {
                if (name.equals("TRIGGER") && alarms < 3) {
                    long m = durationMinutes(value);
                    if (m <= 0 && m != Long.MIN_VALUE) e.reminders[alarms++] = nearestReminder((int) -m);
                }
                continue;
            }
            switch (name) {
                case "SUMMARY": e.title = unescape(value); break;
                case "LOCATION": e.place = unescape(value); break;
                case "DESCRIPTION": e.notes = unescape(value); break;
                case "CATEGORIES": category = unescape(value).split(",")[0].trim(); break;
                case "X-VOYAGER-TASK": e.task = true; break;
                case "X-VOYAGER-DONE":
                    for (String t : value.split(",")) try { e.done.add(Long.parseLong(t.trim())); } catch (NumberFormatException ignored) { }
                    break;
                case "DTSTART": {
                    long[] t = parseTime(head, value);
                    if (t != null) { e.start = t[0]; e.allDay = t[1] == 1; }
                    break;
                }
                case "DTEND":
                case "DUE": {
                    long[] t = parseTime(head, value);
                    if (t != null) endMs = t[0];
                    break;
                }
                case "DURATION": {
                    long m = durationMinutes(value);
                    if (m != Long.MIN_VALUE) durationMs = m * 60_000L;
                    break;
                }
                case "RRULE": rule = value.toUpperCase(Locale.ROOT); break;
                case "EXDATE": exdates.add(new String[] {head, value}); break;
                case "END":
                    if (value.equalsIgnoreCase("VEVENT") || value.equalsIgnoreCase("VTODO")) {
                        if (e.start == Long.MIN_VALUE && endMs != Long.MIN_VALUE) e.start = endMs;
                        if (e.start != Long.MIN_VALUE) {
                            if (endMs != Long.MIN_VALUE) e.end = endMs;
                            else if (durationMs >= 0) e.end = e.start + durationMs;
                            else e.end = e.allDay ? startOfDay(dateOf(e.start).plusDays(1)) : e.start + (e.task ? 0 : 3_600_000L);
                            if (e.title.isEmpty()) e.title = e.task ? "Task" : "Event";
                            if (rule != null) applyRule(e, rule);
                            for (String[] x : exdates) for (String v : x[1].split(",")) {
                                long[] t = parseTime(x[0], v);
                                if (t != null) e.skipped.add(t[1] == 1 ? at(dateOf(t[0]).atTime(timeOf(e.start).toLocalTime())) : t[0]);
                            }
                            if (category != null && !category.isEmpty()) {
                                Cal found = null;
                                for (Cal c : calendars) if (c.name.equalsIgnoreCase(category)) found = c;
                                if (found == null) found = addCalendar(category, COLORS[calendars.size() % COLORS.length]);
                                e.calendar = found.id;
                            } else {
                                e.calendar = calendars.get(0).id;
                            }
                            if (!alreadyHere(e)) {
                                put(e);
                                added++;
                            }
                        }
                        e = null;
                    }
                    break;
                default: break;
            }
        }
        return added;
    }

    private void applyRule(Event e, String rule) {
        for (String part : rule.split(";")) {
            int eq = part.indexOf('=');
            if (eq < 0) continue;
            String k = part.substring(0, eq), v = part.substring(eq + 1);
            try {
                switch (k) {
                    case "FREQ":
                        for (int i = 1; i < FREQ.length; i++) if (v.equals(FREQ[i])) e.repeat = i;
                        break;
                    case "INTERVAL": e.interval = Math.max(1, Integer.parseInt(v)); break;
                    case "COUNT": e.count = Math.max(1, Integer.parseInt(v)); break;
                    case "UNTIL": {
                        long[] t = parseTime(v.length() == 8 ? "VALUE=DATE" : "", v);
                        if (t != null) e.until = t[1] == 1 ? startOfDay(dateOf(t[0]).plusDays(1)) - 1 : t[0];
                        break;
                    }
                    case "BYMONTHDAY":
                        if (v.equals("-1")) e.monthly = LAST_DAY;
                        break;
                    case "BYDAY": {
                        int mask = 0;
                        for (String d : v.split(",")) {
                            String code = d.replaceAll("[^A-Z]", "");
                            String num = d.replaceAll("[A-Z]", "");
                            for (int i = 0; i < 7; i++) if (BYDAY[i].equals(code)) mask |= 1 << i;
                            if (!num.isEmpty()) e.monthly = num.startsWith("-") ? LAST_WEEKDAY : NTH_WEEKDAY;
                        }
                        if (e.repeat == WEEKLY || rule.contains("FREQ=WEEKLY")) e.weekdays = mask;
                        break;
                    }
                    default: break;
                }
            } catch (NumberFormatException ignored) {
                // A part Voyager doesn't use.
            }
        }
        if (e.repeat != WEEKLY) e.weekdays = 0;
    }

    private boolean alreadyHere(Event n) {
        for (Event e : events) if (e.start == n.start && e.end == n.end && e.title.equals(n.title)) return true;
        return false;
    }

    private static int nearestReminder(int minutes) {
        int best = REMINDERS[1];
        for (int r : REMINDERS) if (r != NO_REMINDER && Math.abs(r - minutes) < Math.abs(best - minutes)) best = r;
        return best;
    }

    /** {epoch ms, 1 if a whole day}, or null. Times without a zone are taken as local. */
    private long[] parseTime(String head, String value) {
        try {
            String h = head.toUpperCase(Locale.ROOT);
            String v = value.trim();
            if (h.contains("VALUE=DATE") && !h.contains("VALUE=DATE-TIME") || v.length() == 8) {
                return new long[] {startOfDay(LocalDate.parse(v.substring(0, 8), DAY)), 1};
            }
            if (v.endsWith("Z")) {
                LocalDateTime t = LocalDateTime.parse(v.substring(0, 15), LOCAL);
                return new long[] {t.toInstant(ZoneOffset.UTC).toEpochMilli(), 0};
            }
            ZoneId z = zone;
            int tz = h.indexOf("TZID=");
            if (tz >= 0) {
                String id = head.substring(tz + 5);
                int semi = id.indexOf(';');
                if (semi >= 0) id = id.substring(0, semi);
                id = id.replace("\"", "");
                try {
                    z = ZoneId.of(id);
                } catch (Exception ignored) {
                    // Windows names and other custom zones: use the phone's.
                }
            }
            LocalDateTime t = LocalDateTime.parse(v.substring(0, 15), LOCAL);
            return new long[] {t.atZone(z).toInstant().toEpochMilli(), 0};
        } catch (Exception e) {
            return null;
        }
    }

    /** "-PT15M", "P1D", "-P1DT2H" in minutes, signed; Long.MIN_VALUE if not a duration. */
    static long durationMinutes(String v) {
        v = v.trim().toUpperCase(Locale.ROOT);
        int sign = 1, i = 0;
        if (v.startsWith("-")) { sign = -1; i = 1; } else if (v.startsWith("+")) { i = 1; }
        if (i >= v.length() || v.charAt(i) != 'P') return Long.MIN_VALUE;
        i++;
        long total = 0, num = 0;
        boolean any = false;
        for (; i < v.length(); i++) {
            char c = v.charAt(i);
            if (Character.isDigit(c)) { num = num * 10 + (c - '0'); any = true; continue; }
            switch (c) {
                case 'W': total += num * 7 * 1440; break;
                case 'D': total += num * 1440; break;
                case 'H': total += num * 60; break;
                case 'M': total += num; break;
                case 'S': total += num / 60; break;
                case 'T': break;
                default: return Long.MIN_VALUE;
            }
            num = 0;
        }
        return any ? sign * total : Long.MIN_VALUE;
    }

    /** Days between two dates, for laying out month grids. */
    static long days(LocalDate a, LocalDate b) { return ChronoUnit.DAYS.between(a, b); }
}
