package app.voyager;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The calendar's events, kept in one file on the phone (files/calendar.json). Events can repeat
 * every day, week, month or year; between() lists every time an event happens in a range.
 * Reads and writes iCalendar (.ics) files so events move to and from other calendar apps
 * without a network.
 */
final class CalendarStore {
    static final int NONE = 0, DAILY = 1, WEEKLY = 2, MONTHLY = 3, YEARLY = 4;
    static final String[] REPEATS = {"Does not repeat", "Every day", "Every week", "Every month", "Every year"};
    /** Minutes before the start; NO_REMINDER for none. */
    static final int NO_REMINDER = -1;
    static final int[] REMINDERS = {NO_REMINDER, 0, 5, 10, 15, 30, 60, 120, 1440};
    // Jupiter's colours, as on the home screen cards.
    static final int[] COLORS = {0xFFD0603F, 0xFFE3A857, 0xFF3F9A88, 0xFF4F86B8, 0xFF7A5BA8, 0xFFB04C66, 0xFF8E5B3C};
    static final String[] COLOR_NAMES = {"Red spot", "Ochre", "Teal", "Blue", "Violet", "Rose", "Belt brown"};

    static final class Event {
        long id;
        String title = "", place = "", notes = "";
        long start, end;      // epoch ms; all-day events run from local midnight to the next
        boolean allDay;
        int color = COLORS[0];
        int repeat = NONE;
        int remind = NO_REMINDER;

        Event copy() {
            Event e = new Event();
            e.id = id; e.title = title; e.place = place; e.notes = notes;
            e.start = start; e.end = end; e.allDay = allDay; e.color = color; e.repeat = repeat; e.remind = remind;
            return e;
        }

        long length() { return Math.max(0, end - start); }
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
        public int compareTo(Occurrence o) {
            if (event.allDay != o.event.allDay) return event.allDay ? -1 : 1;
            int c = Long.compare(start, o.start);
            return c != 0 ? c : Long.compare(o.end - o.start, end - start);
        }
    }

    final ArrayList<Event> events = new ArrayList<>();
    private final File file;
    private final ZoneId zone;
    private long nextId = 1;

    CalendarStore(File file, ZoneId zone) {
        this.file = file;
        this.zone = zone;
        load();
    }

    static CalendarStore open(Context c) {
        return new CalendarStore(new File(c.getFilesDir(), "calendar.json"), ZoneId.systemDefault());
    }

    ZoneId zone() { return zone; }

    // ---------------------------------------------------------------- reading and saving

    private void load() {
        events.clear();
        if (file == null || !file.exists()) return;
        try {
            byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
            JSONArray a = new JSONObject(new String(bytes, StandardCharsets.UTF_8)).getJSONArray("events");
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
                e.color = o.optInt("color", COLORS[0]);
                e.repeat = o.optInt("repeat", NONE);
                e.remind = o.optInt("remind", NO_REMINDER);
                events.add(e);
                nextId = Math.max(nextId, e.id + 1);
            }
        } catch (Exception e) {
            Ui.warn("Calendar file unreadable; keeping it and starting empty", e);
            if (file.exists()) file.renameTo(new File(file.getPath() + ".unreadable"));
        }
    }

    void save() {
        if (file == null) return;
        try {
            JSONArray a = new JSONArray();
            for (Event e : events) {
                a.put(new JSONObject().put("id", e.id).put("title", e.title).put("place", e.place)
                        .put("notes", e.notes).put("start", e.start).put("end", e.end).put("allDay", e.allDay)
                        .put("color", e.color).put("repeat", e.repeat).put("remind", e.remind));
            }
            byte[] bytes = new JSONObject().put("events", a).toString().getBytes(StandardCharsets.UTF_8);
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
    }

    Event find(long id) {
        for (Event e : events) if (e.id == id) return e;
        return null;
    }

    /** Adds a new event or replaces the one with the same id. */
    void put(Event e) {
        if (e.id == 0) e.id = nextId++;
        if (e.end < e.start) e.end = e.start;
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

    /** The n-th repeat of an event's start, counted in local calendar steps. */
    private long shifted(Event e, long n) {
        ZonedDateTime z = Instant.ofEpochMilli(e.start).atZone(zone);
        switch (e.repeat) {
            case DAILY: z = z.plusDays(n); break;
            case WEEKLY: z = z.plusWeeks(n); break;
            case MONTHLY: z = z.plusMonths(n); break;
            case YEARLY: z = z.plusYears(n); break;
            default: break;
        }
        return z.toInstant().toEpochMilli();
    }

    /** Every time any event overlaps [from, to), in order: all-day first, then by start. */
    List<Occurrence> between(long from, long to) {
        ArrayList<Occurrence> out = new ArrayList<>();
        for (Event e : events) {
            long len = e.length();
            if (e.repeat == NONE) {
                if (overlaps(e.start, e.start + len, from, to)) out.add(new Occurrence(e, e.start, e.start + len));
                continue;
            }
            if (e.start >= to) continue;
            // Jump close to the range, then walk; months and years have uneven lengths.
            long n = 0;
            if (from - len > e.start) {
                long gap = from - len - e.start;
                long step = e.repeat == DAILY ? 86_400_000L : e.repeat == WEEKLY ? 604_800_000L
                        : e.repeat == MONTHLY ? 2_419_200_000L : 31_536_000_000L - 86_400_000L;
                n = Math.max(0, gap / step - 2);
            }
            for (int guard = 0; guard < 5000; guard++, n++) {
                long s = shifted(e, n);
                if (s >= to) break;
                if (overlaps(s, s + len, from, to)) out.add(new Occurrence(e, s, s + len));
            }
        }
        Collections.sort(out);
        return out;
    }

    private static boolean overlaps(long s, long e, long from, long to) {
        // A zero-length event counts on the instant it starts.
        return s < to && (e > from || (e == s && s >= from));
    }

    List<Occurrence> on(LocalDate d) { return between(startOfDay(d), startOfDay(d.plusDays(1))); }

    /** Reminder times in (after, until], soonest first: {time, event id, occurrence start}. */
    List<long[]> reminders(long after, long until) {
        ArrayList<long[]> out = new ArrayList<>();
        // A reminder can come up to a day before its event.
        for (Occurrence o : between(after, until + 86_400_000L + 1)) {
            if (o.event.remind == NO_REMINDER) continue;
            long t = o.start - o.event.remind * 60_000L;
            if (t > after && t <= until) out.add(new long[] {t, o.event.id, o.start});
        }
        out.sort((a, b) -> Long.compare(a[0], b[0]));
        return out;
    }

    // ---------------------------------------------------------------- iCalendar

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String[] FREQ = {"", "DAILY", "WEEKLY", "MONTHLY", "YEARLY"};

    String toIcs() {
        StringBuilder b = new StringBuilder();
        b.append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Voyager//Calendar//EN\r\nCALSCALE:GREGORIAN\r\n");
        String stamp = UTC.format(Instant.now().atZone(ZoneOffset.UTC));
        for (Event e : events) {
            b.append("BEGIN:VEVENT\r\n");
            fold(b, "UID:" + e.id + "-" + e.start + "@voyager.local");
            fold(b, "DTSTAMP:" + stamp);
            if (e.allDay) {
                LocalDate first = dateOf(e.start);
                LocalDate after = dateOf(Math.max(e.end, e.start + 1) - 1).plusDays(1);
                fold(b, "DTSTART;VALUE=DATE:" + DAY.format(first));
                fold(b, "DTEND;VALUE=DATE:" + DAY.format(after));
            } else {
                fold(b, "DTSTART:" + UTC.format(Instant.ofEpochMilli(e.start).atZone(ZoneOffset.UTC)));
                fold(b, "DTEND:" + UTC.format(Instant.ofEpochMilli(e.end).atZone(ZoneOffset.UTC)));
            }
            fold(b, "SUMMARY:" + escape(e.title));
            if (!e.place.isEmpty()) fold(b, "LOCATION:" + escape(e.place));
            if (!e.notes.isEmpty()) fold(b, "DESCRIPTION:" + escape(e.notes));
            if (e.repeat != NONE) fold(b, "RRULE:FREQ=" + FREQ[e.repeat]);
            if (e.remind != NO_REMINDER) {
                b.append("BEGIN:VALARM\r\nACTION:DISPLAY\r\n");
                fold(b, "DESCRIPTION:" + escape(e.title));
                fold(b, "TRIGGER:-PT" + e.remind + "M");
                b.append("END:VALARM\r\n");
            }
            b.append("END:VEVENT\r\n");
        }
        b.append("END:VCALENDAR\r\n");
        return b.toString();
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
        int added = 0;
        Event e = null;
        boolean inAlarm = false;
        long endMs = Long.MIN_VALUE, durationMs = -1;
        for (String l : lines) {
            int colon = l.indexOf(':');
            if (colon < 0) continue;
            String head = l.substring(0, colon), value = l.substring(colon + 1);
            String name = head.contains(";") ? head.substring(0, head.indexOf(';')) : head;
            name = name.toUpperCase(java.util.Locale.ROOT);
            if (name.equals("BEGIN") && value.equalsIgnoreCase("VEVENT")) {
                e = new Event();
                e.start = Long.MIN_VALUE;
                endMs = Long.MIN_VALUE;
                durationMs = -1;
                continue;
            }
            if (e == null) continue;
            if (name.equals("BEGIN") && value.equalsIgnoreCase("VALARM")) { inAlarm = true; continue; }
            if (name.equals("END") && value.equalsIgnoreCase("VALARM")) { inAlarm = false; continue; }
            if (inAlarm) {
                if (name.equals("TRIGGER")) {
                    long m = durationMinutes(value);
                    if (m <= 0 && m != Long.MIN_VALUE) e.remind = nearestReminder((int) -m);
                }
                continue;
            }
            switch (name) {
                case "SUMMARY": e.title = unescape(value); break;
                case "LOCATION": e.place = unescape(value); break;
                case "DESCRIPTION": e.notes = unescape(value); break;
                case "DTSTART": {
                    long[] t = parseTime(head, value);
                    if (t != null) { e.start = t[0]; e.allDay = t[1] == 1; }
                    break;
                }
                case "DTEND": {
                    long[] t = parseTime(head, value);
                    if (t != null) endMs = t[0];
                    break;
                }
                case "DURATION": {
                    long m = durationMinutes(value);
                    if (m != Long.MIN_VALUE) durationMs = m * 60_000L;
                    break;
                }
                case "RRULE": {
                    String v = value.toUpperCase(java.util.Locale.ROOT);
                    for (int i = 1; i < FREQ.length; i++) if (v.contains("FREQ=" + FREQ[i])) e.repeat = i;
                    break;
                }
                case "END":
                    if (value.equalsIgnoreCase("VEVENT")) {
                        if (e.start != Long.MIN_VALUE) {
                            if (endMs != Long.MIN_VALUE) e.end = endMs;
                            else if (durationMs >= 0) e.end = e.start + durationMs;
                            else e.end = e.allDay ? startOfDay(dateOf(e.start).plusDays(1)) : e.start + 3_600_000L;
                            if (e.title.isEmpty()) e.title = "Event";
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
            String h = head.toUpperCase(java.util.Locale.ROOT);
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
        v = v.trim().toUpperCase(java.util.Locale.ROOT);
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
