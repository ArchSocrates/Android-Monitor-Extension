package app.voyager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * A design: a widget, or a page (or several) of any size, like a poster, card or A4 sheet.
 * A widget you design yourself: a background (any {@link WidgetStyle}) and things placed on it:
 * text, a clock, the date, stickers, photos, shapes, and live lines such as your next event.
 * Positions are shares of the design's width and height, so it fits any widget size.
 */
final class WidgetDesign {
    static final String[] SIZES = {"Square", "Wide", "Banner", "Tall"};
    /** Height for a width of 1. */
    static final float[] ASPECTS = {1f, 0.5f, 0.25f, 2f};

    static final int TEXT = 0, CLOCK = 1, DATE = 2, STICKER = 3, PHOTO = 4, SHAPE = 5, EVENT = 6, NOTE = 7, GREETING = 8;
    static final String[] KINDS = {"Text", "Clock", "Date", "Sticker", "Photo", "Shape", "Next event", "Note", "Greeting"};

    static final String[] FONTS = {"Sans", "Light", "Heavy", "Condensed", "Serif", "Mono", "Handwriting"};
    static final String[] FAMILIES = {"sans-serif", "sans-serif-light", "sans-serif-black", "sans-serif-condensed", "serif", "monospace", "cursive"};

    /** Shapes, by number; the first six are the ones there were at first, so old designs keep theirs. */
    static final String[] SHAPES = {"Rounded square", "Circle", "Pill", "Line", "Star", "Heart",
            "Square", "Triangle", "Diamond", "Pentagon", "Hexagon", "Octagon", "Polygon", "Burst",
            "Arrow right", "Arrow left", "Double arrow", "Chevron", "Slanted box", "Document", "Cylinder",
            "Speech bubble", "Cross", "Ring", "Arrow up", "Arrow down", "Right triangle", "Trapezoid", "Moon", "Cloud"};
    static final int ROUNDED = 0, CIRCLE = 1, PILL = 2, LINE = 3, STAR = 4, HEART = 5, SQUARE = 6, TRIANGLE = 7, DIAMOND = 8,
            PENTAGON = 9, HEXAGON = 10, OCTAGON = 11, POLYGON = 12, BURST = 13, ARROW_RIGHT = 14, ARROW_LEFT = 15,
            DOUBLE_ARROW = 16, CHEVRON = 17, SLANTED = 18, DOCUMENT = 19, CYLINDER = 20, BUBBLE = 21, CROSS = 22,
            RING = 23, ARROW_UP = 24, ARROW_DOWN = 25, RIGHT_TRIANGLE = 26, TRAPEZOID = 27, MOON = 28, CLOUD = 29;
    /** Groups of shapes for the Elements panel. */
    static final String[] SHAPE_GROUPS = {"Basic shapes", "Polygons", "Stars", "Arrows", "Flowchart", "More"};
    static final int[][] SHAPE_GROUP_ITEMS = {
            {SQUARE, ROUNDED, CIRCLE, PILL, TRIANGLE, RIGHT_TRIANGLE, DIAMOND, HEART, CROSS, RING},
            {PENTAGON, HEXAGON, OCTAGON, POLYGON, TRAPEZOID},
            {STAR, BURST},
            {ARROW_RIGHT, ARROW_LEFT, ARROW_UP, ARROW_DOWN, DOUBLE_ARROW, CHEVRON},
            {SQUARE, DIAMOND, PILL, SLANTED, DOCUMENT, CYLINDER},
            {BUBBLE, MOON, CLOUD}};
    /** Kinds of shape that can have their number of sides or points changed, and the number they start with. */
    static int defaultSides(int shape) {
        switch (shape) {
            case STAR: return 5;
            case BURST: return 12;
            case POLYGON: return 7;
            case TRIANGLE: return 3;
            case PENTAGON: return 5;
            case HEXAGON: return 6;
            case OCTAGON: return 8;
            default: return 0;
        }
    }

    static final String[] STROKES = {"None", "Solid", "Dashed", "Dotted"};
    static final String[] CASES = {"As typed", "UPPER CASE", "lower case", "Title Case"};
    static final String[] LISTS = {"No list", "Bullets", "Numbers"};

    static final String[] DATE_FORMATS = {"EEEE", "EEE d MMM", "d MMMM yyyy", "MMMM", "EEEE d MMMM"};

    /** Units for sizes: a design pixel is 1/96 inch, as on the web. */
    static final String[] UNITS = {"px", "in", "mm", "cm"};
    static final float[] PER_PX = {1f, 1f / 96, 25.4f / 96, 2.54f / 96};

    /** Popular sizes, in pixels, upright. */
    static final String[] PAPERS = {"US Letter", "A4", "A3", "A5", "Legal", "Presentation", "Square post", "Story", "Poster", "Card 5 × 7 in"};
    static final float[][] PAPER_PX = {{816, 1056}, {793.7008f, 1122.5197f}, {1122.5197f, 1587.4016f}, {559.3701f, 793.7008f}, {816, 1344}, {1920, 1080},
            {1080, 1080}, {1080, 1920}, {1728, 2304}, {480, 672}};
    /** The unit each size is usually given in. */
    static final int[] PAPER_UNIT = {1, 2, 2, 2, 1, 0, 0, 0, 1, 1};

    static final String[] ACTIONS = {"Nothing", "Open Voyager", "Calendar", "New event", "Notes", "New note", "Files", "Write", "Photos",
            "Draw", "Videos", "Make PDF"};

    /** One thing on the design. */
    static final class Element {
        int type;
        float x = 0.5f, y = 0.5f;   // centre, as shares of width and height
        float w = 0.5f;             // width, as a share of the design's width
        float h = 0.3f;             // shapes and photos: height, as a share of the design's width
        float size = 0.1f;          // text size, as a share of the design's width
        float angle;
        int color = 0xFFFFFFFF;
        int opacity = 100;
        int font;
        int align = 1;
        int shape;
        int format;
        boolean shadow;
        int action;
        String text = "";
        String ref;                 // the sticker's id, or the photo's file
        boolean locked, hidden;
        // Shapes and lines: the border (or a line's own look), rounding, and sides or points.
        int stroke = 0xFF22170F, strokeStyle;
        float strokeW = 0.008f, round;
        int sides;
        /** A line's end: 0 plain, 1 an arrowhead, 2 arrowheads at both ends. */
        int ends;
        // Text.
        boolean bold, italic, underline, strike;
        int textCase, list;
        float letter, line = 1f;

        Element(int type) { this.type = type; }

        boolean isText() { return type == TEXT || type == CLOCK || type == DATE || type == EVENT || type == NOTE || type == GREETING; }

        /** Clocks and dates tick on the home screen by themselves, upright. */
        boolean ticks() { return type == CLOCK || type == DATE; }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject().put("type", type).put("x", x).put("y", y).put("w", w).put("h", h).put("size", size)
                    .put("angle", angle).put("color", color).put("opacity", opacity).put("font", font).put("align", align)
                    .put("shape", shape).put("format", format).put("shadow", shadow).put("action", action).put("text", text);
            if (ref != null) o.put("ref", ref);
            if (locked) o.put("locked", true);
            if (hidden) o.put("hidden", true);
            if (type == SHAPE) {
                o.put("stroke", stroke).put("strokeStyle", strokeStyle).put("strokeW", strokeW).put("round", round).put("sides", sides).put("ends", ends);
            }
            if (isText()) {
                if (bold) o.put("bold", true);
                if (italic) o.put("italic", true);
                if (underline) o.put("underline", true);
                if (strike) o.put("strike", true);
                if (textCase != 0) o.put("case", textCase);
                if (list != 0) o.put("list", list);
                if (letter != 0) o.put("letter", letter);
                if (line != 1f) o.put("line", line);
            }
            return o;
        }

        static Element fromJson(JSONObject o) {
            Element e = new Element(Math.max(0, Math.min(KINDS.length - 1, o.optInt("type", TEXT))));
            e.x = (float) o.optDouble("x", 0.5);
            e.y = (float) o.optDouble("y", 0.5);
            e.w = (float) o.optDouble("w", 0.5);
            e.h = (float) o.optDouble("h", 0.3);
            e.size = (float) o.optDouble("size", 0.1);
            e.angle = (float) o.optDouble("angle", 0);
            e.color = o.optInt("color", 0xFFFFFFFF);
            e.opacity = Math.max(0, Math.min(100, o.optInt("opacity", 100)));
            e.font = Math.max(0, Math.min(FONTS.length - 1, o.optInt("font", 0)));
            e.align = Math.max(0, Math.min(2, o.optInt("align", 1)));
            e.shape = Math.max(0, Math.min(SHAPES.length - 1, o.optInt("shape", 0)));
            e.format = Math.max(0, o.optInt("format", 0));
            e.shadow = o.optBoolean("shadow", false);
            e.action = Math.max(0, Math.min(ACTIONS.length - 1, o.optInt("action", 0)));
            e.text = o.optString("text", "");
            e.ref = o.has("ref") ? o.optString("ref", null) : null;
            e.locked = o.optBoolean("locked", false);
            e.stroke = o.optInt("stroke", 0xFF22170F);
            e.strokeStyle = Math.max(0, Math.min(STROKES.length - 1, o.optInt("strokeStyle", 0)));
            e.strokeW = (float) o.optDouble("strokeW", 0.008);
            e.round = Math.max(0, Math.min(1, (float) o.optDouble("round", 0)));
            e.sides = Math.max(0, Math.min(40, o.optInt("sides", 0)));
            e.ends = Math.max(0, Math.min(2, o.optInt("ends", 0)));
            e.bold = o.optBoolean("bold", false);
            e.italic = o.optBoolean("italic", false);
            e.underline = o.optBoolean("underline", false);
            e.strike = o.optBoolean("strike", false);
            e.textCase = Math.max(0, Math.min(CASES.length - 1, o.optInt("case", 0)));
            e.list = Math.max(0, Math.min(LISTS.length - 1, o.optInt("list", 0)));
            e.letter = (float) o.optDouble("letter", 0);
            e.line = Math.max(0.5f, Math.min(3f, (float) o.optDouble("line", 1)));
            e.hidden = o.optBoolean("hidden", false);
            return e;
        }

        /** For tests: the part as kept. */
        org.json.JSONObject toJsonForTest() {
            try {
                return toJson();
            } catch (Exception e) {
                return new org.json.JSONObject();
            }
        }

        Element copy() {
            try {
                return fromJson(toJson());
            } catch (Exception ex) {
                return new Element(type);
            }
        }
    }

    /** One page: its background, what is on it, and notes to go with it. */
    static final class Page {
        WidgetStyle style;
        final ArrayList<Element> elements = new ArrayList<>();
        String notes = "";

        Page(WidgetStyle style) { this.style = style; }

        JSONObject toJson() throws Exception {
            JSONArray els = new JSONArray();
            for (Element e : elements) els.put(e.toJson());
            JSONObject o = new JSONObject().put("style", new JSONObject(style.toJson())).put("elements", els);
            if (!notes.isEmpty()) o.put("notes", notes);
            return o;
        }

        static Page fromJson(JSONObject o) throws Exception {
            WidgetStyle s = null;
            JSONObject st = o.optJSONObject("style");
            if (st != null) s = WidgetStyle.fromJson(st.toString());
            Page p = new Page(s == null ? new WidgetStyle() : s);
            JSONArray els = o.optJSONArray("elements");
            if (els != null) for (int i = 0; i < els.length(); i++) p.elements.add(Element.fromJson(els.getJSONObject(i)));
            p.notes = o.optString("notes", "");
            return p;
        }
    }

    String id = UUID.randomUUID().toString();
    String name = "My widget";
    /** A widget keeps one of the widget shapes; anything else is a page of any size. */
    boolean widget = true;
    int sizeKind;
    /** A page's size in design pixels (1/96 inch), and the unit it is shown in. */
    float pageW = 400, pageH = 400;
    int unit;
    /** A tap anywhere else on the widget. */
    int action = 1;
    final ArrayList<Page> pages = new ArrayList<>();
    /** The page being shown: its background and what is on it. */
    int current;
    WidgetStyle style;
    ArrayList<Element> elements;
    long modified = System.currentTimeMillis();

    WidgetDesign() {
        pages.add(new Page(new WidgetStyle()));
        showPage(0);
    }

    /** A blank page design, w by h design pixels: white, square cornered. */
    static WidgetDesign page(float w, float h, int unit) {
        WidgetDesign d = new WidgetDesign();
        d.widget = false;
        d.name = "Untitled design";
        d.pageW = Math.max(16, w);
        d.pageH = Math.max(16, h);
        d.unit = unit;
        d.action = 0;
        plainPage(d.style);
        return d;
    }

    static void plainPage(WidgetStyle s) {
        s.color = 0xFFFFFFFF;
        s.opacity = 100;
        s.texture = WidgetStyle.SMOOTH;
        s.effects = 0;
    }

    void showPage(int i) {
        current = Math.max(0, Math.min(pages.size() - 1, i));
        style = pages.get(current).style;
        elements = pages.get(current).elements;
    }

    /** A new page after the current one: blank in the same colour, or a copy. */
    void addPage(boolean copy) {
        Page now = pages.get(current), p;
        if (copy) {
            try {
                p = Page.fromJson(now.toJson());
            } catch (Exception e) {
                p = new Page(new WidgetStyle());
            }
        } else {
            WidgetStyle s = WidgetStyle.fromJson(now.style.toJson());
            if (s == null) s = new WidgetStyle();
            if (s.texture == WidgetStyle.PHOTO) s.texture = WidgetStyle.SMOOTH;
            p = new Page(s);
        }
        pages.add(current + 1, p);
        showPage(current + 1);
    }

    void deletePage(int i) {
        if (pages.size() <= 1) return;
        pages.remove(i);
        showPage(Math.min(current >= i && current > 0 ? current - 1 : current, pages.size() - 1));
    }

    void movePage(int from, int to) {
        if (from < 0 || to < 0 || from >= pages.size() || to >= pages.size()) return;
        pages.add(to, pages.remove(from));
        showPage(to);
    }

    /** Height for a width of 1. */
    float aspect() {
        if (!widget) return pageH / Math.max(1f, pageW);
        return ASPECTS[Math.max(0, Math.min(ASPECTS.length - 1, sizeKind))];
    }

    /** The design's width in design pixels, for sizes shown in units. */
    float widthPx() { return widget ? 400 : pageW; }

    float heightPx() { return widthPx() * aspect(); }

    /** Design pixels in the design's unit, as people write them. */
    String inUnit(float px) {
        float v = px * PER_PX[unit];
        String s = unit == 0 ? String.valueOf(Math.round(v)) : String.format(Locale.US, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
        return s + " " + UNITS[unit];
    }

    /** Corners: a widget's are round, a page's square. */
    float radius(float width, float height) { return widget ? Math.min(width, height) * 0.09f : 0; }

    // ---------------------------------------------------------------- saving

    String toJson() {
        try {
            JSONArray ps = new JSONArray();
            for (Page p : pages) ps.put(p.toJson());
            JSONObject o = new JSONObject().put("id", id).put("name", name).put("size", sizeKind).put("action", action);
            if (!widget) o.put("widget", false).put("pageW", pageW).put("pageH", pageH).put("unit", unit);
            return o.put("pages", ps).put("modified", modified).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    static WidgetDesign fromJson(String text) {
        try {
            JSONObject o = new JSONObject(text);
            WidgetDesign d = new WidgetDesign();
            d.id = o.optString("id", d.id);
            d.name = o.optString("name", d.name);
            d.sizeKind = Math.max(0, Math.min(SIZES.length - 1, o.optInt("size", 0)));
            d.action = Math.max(0, Math.min(ACTIONS.length - 1, o.optInt("action", 1)));
            d.widget = o.optBoolean("widget", true);
            d.pageW = Math.max(16, (float) o.optDouble("pageW", 400));
            d.pageH = Math.max(16, (float) o.optDouble("pageH", 400));
            d.unit = Math.max(0, Math.min(UNITS.length - 1, o.optInt("unit", 0)));
            JSONArray ps = o.optJSONArray("pages");
            if (ps != null && ps.length() > 0) {
                d.pages.clear();
                for (int i = 0; i < ps.length(); i++) d.pages.add(Page.fromJson(ps.getJSONObject(i)));
            } else {
                // Kept before there were pages: one page, at the top.
                d.pages.set(0, Page.fromJson(o));
            }
            d.showPage(0);
            d.modified = o.optLong("modified", d.modified);
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    WidgetDesign copy() {
        WidgetDesign d = fromJson(toJson());
        return d == null ? new WidgetDesign() : d;
    }

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "designs");
        d.mkdirs();
        return d;
    }

    void save(Context c) {
        modified = System.currentTimeMillis();
        File f = new File(dir(c), id + ".json");
        File tmp = new File(dir(c), id + ".json.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(toJson().getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            Ui.warn("Design not saved", e);
            return;
        }
        if (!tmp.renameTo(f)) Ui.warn("Design not saved", null);
        CustomWidget.refresh(c);
    }

    static WidgetDesign load(Context c, String id) {
        if (id == null) return null;
        File f = new File(dir(c), id + ".json");
        if (!f.exists()) return null;
        try {
            return fromJson(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** Your designs, the latest first. */
    static List<WidgetDesign> all(Context c) {
        ArrayList<WidgetDesign> out = new ArrayList<>();
        File[] files = dir(c).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) for (File f : files) {
            WidgetDesign d = load(c, f.getName().substring(0, f.getName().length() - 5));
            if (d != null) out.add(d);
        }
        out.sort((a, b) -> Long.compare(b.modified, a.modified));
        return out;
    }

    void delete(Context c) {
        new File(dir(c), id + ".json").delete();
        for (Page p : pages) for (Element e : p.elements) if (e.type == PHOTO && e.ref != null && e.ref.startsWith(photoDir(c).getPath())) new File(e.ref).delete();
        CustomWidget.refresh(c);
    }

    static File photoDir(Context c) {
        File d = new File(c.getFilesDir(), "design-photos");
        d.mkdirs();
        return d;
    }

    // ---------------------------------------------------------------- what live parts say

    static String clockText(Context c, LocalTime t) {
        boolean h24 = android.text.format.DateFormat.is24HourFormat(c);
        return t.format(DateTimeFormatter.ofPattern(h24 ? "HH:mm" : "h:mm", Locale.getDefault()));
    }

    static String dateFormat(int i) { return DATE_FORMATS[Math.max(0, Math.min(DATE_FORMATS.length - 1, i))]; }

    /** What a text part shows right now. */
    static String say(Context c, Element e) {
        switch (e.type) {
            case CLOCK: return clockText(c, LocalTime.now());
            case DATE: return LocalDate.now().format(DateTimeFormatter.ofPattern(dateFormat(e.format), Locale.getDefault()));
            case GREETING: return Theme.greeting(LocalTime.now().getHour());
            case EVENT: return nextEvent(c);
            case NOTE: return latestNote(c);
            default: return e.text.isEmpty() ? " " : e.text;
        }
    }

    static String nextEvent(Context c) {
        try {
            CalendarStore store = CalendarStore.open(c);
            long now = System.currentTimeMillis();
            LocalDate today = LocalDate.now();
            CalendarStore.Occurrence best = null;
            for (CalendarStore.Occurrence o : store.between(store.startOfDay(today), store.startOfDay(today.plusDays(14)))) {
                if (o.end <= now && !o.event.allDay) continue;
                if (o.done()) continue;
                if (best == null || o.start < best.start) best = o;
            }
            if (best == null) return "Nothing planned";
            LocalDate d = store.dateOf(best.start);
            String when = best.event.allDay ? "all day"
                    : android.text.format.DateUtils.formatDateTime(c, best.start, android.text.format.DateUtils.FORMAT_SHOW_TIME);
            String day = d.equals(today) ? "" : d.equals(today.plusDays(1)) ? "Tomorrow, " : d.format(DateTimeFormatter.ofPattern("EEE d, ", Locale.getDefault()));
            return CalendarViews.label(best) + " · " + day + when;
        } catch (RuntimeException ex) {
            return "Nothing planned";
        }
    }

    static String latestNote(Context c) {
        try {
            for (NotesStore.Note n : NotesStore.open(c).shown("", false)) {
                if (n.isEmpty()) continue;
                String t = n.title.trim();
                String body = n.checklist ? "" : n.body.trim();
                if (t.isEmpty()) return body.length() > 90 ? body.substring(0, 90) + "…" : body;
                return body.isEmpty() ? t : t + "\n" + (body.length() > 80 ? body.substring(0, 80) + "…" : body);
            }
        } catch (RuntimeException ex) {
            // Fall through.
        }
        return "No notes yet";
    }

    // ---------------------------------------------------------------- drawing

    private static final LruCache<String, Bitmap> photos = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    static Bitmap photo(String path) {
        if (path == null) return null;
        Bitmap b = photos.get(path);
        if (b == null && new File(path).exists()) {
            b = BitmapFactory.decodeFile(path);
            if (b != null) photos.put(path, b);
        }
        return b;
    }

    static void forgetPhoto(String path) {
        if (path != null) photos.remove(path);
    }

    static TextPaint textPaint(Element e, float width) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        int style = (e.bold ? Typeface.BOLD : 0) | (e.italic ? Typeface.ITALIC : 0);
        p.setTypeface(Typeface.create(FAMILIES[e.font], style));
        // Fonts without a real bold or slant get a drawn one.
        Typeface got = p.getTypeface();
        if (e.bold && (got == null || !got.isBold())) p.setFakeBoldText(true);
        if (e.italic && (got == null || !got.isItalic())) p.setTextSkewX(-0.22f);
        p.setTextSize(Math.max(1, e.size * width));
        p.setColor(withOpacity(e.color, e.opacity));
        p.setUnderlineText(e.underline);
        p.setStrikeThruText(e.strike);
        p.setLetterSpacing(e.letter);
        return p;
    }

    static int withOpacity(int c, int opacity) {
        int a = Math.round((c >>> 24) * opacity / 100f);
        return (c & 0x00FFFFFF) | (a << 24);
    }

    static StaticLayout layout(Context c, Element e, float width) {
        TextPaint p = textPaint(e, width);
        int boxW = Math.max(1, Math.round(e.w * width));
        Layout.Alignment a = e.align == 0 ? Layout.Alignment.ALIGN_NORMAL : e.align == 2 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_CENTER;
        String s = styled(say(c, e), e);
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, boxW).setAlignment(a).setIncludePad(true)
                .setLineSpacing(0, e.line)
                .setMaxLines(e.type == CLOCK || e.type == DATE ? 1 : 40).setEllipsize(android.text.TextUtils.TruncateAt.END).build();
    }

    /** Words as they are shown: in the chosen letter case, and as a list. */
    static String styled(String s, Element e) {
        switch (e.textCase) {
            case 1: s = s.toUpperCase(Locale.getDefault()); break;
            case 2: s = s.toLowerCase(Locale.getDefault()); break;
            case 3: {
                StringBuilder b = new StringBuilder(s.length());
                boolean start = true;
                for (char ch : s.toCharArray()) {
                    b.append(start ? Character.toUpperCase(ch) : ch);
                    start = Character.isWhitespace(ch);
                }
                s = b.toString();
                break;
            }
            default: break;
        }
        if (e.list != 0 && e.type == TEXT) {
            String[] lines = s.split("\n", -1);
            StringBuilder b = new StringBuilder();
            int n = 1;
            for (int i = 0; i < lines.length; i++) {
                if (i > 0) b.append('\n');
                if (lines[i].trim().isEmpty()) {
                    b.append(lines[i]);
                    continue;
                }
                b.append(e.list == 1 ? "•  " : (n++) + ".  ").append(lines[i]);
            }
            s = b.toString();
        }
        return s;
    }

    /** A part's box before it is turned, in pixels of a design drawn width by height. */
    static RectF box(Context c, Element e, float width, float height) {
        float cx = e.x * width, cy = e.y * height;
        float bw = e.w * width, bh;
        if (e.isText()) {
            bh = layout(c, e, width).getHeight();
        } else if (e.type == STICKER) {
            Bitmap b = Stickers.load(c, e.ref);
            bh = b == null ? bw : bw * b.getHeight() / Math.max(1f, b.getWidth());
        } else if (e.type == SHAPE && e.shape == 3) {
            bh = Math.max(2, e.h * width);
        } else {
            bh = e.h * width;
        }
        return new RectF(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
    }

    /** The design, width by height pixels. Clocks are left out when the home screen draws them itself. */
    void draw(Context c, Canvas cv, float width, float height, boolean withTickers) {
        float radius = radius(width, height);
        if (style.opacity > 0 || style.texture == WidgetStyle.PHOTO) {
            cv.drawBitmap(style.background(c, Math.max(1, Math.round(width)), Math.max(1, Math.round(height)), radius), 0, 0, null);
        }
        for (Element e : elements) {
            if (e.hidden || (!withTickers && e.ticks())) continue;
            drawElement(c, cv, e, width, height);
        }
    }

    static void drawElement(Context c, Canvas cv, Element e, float width, float height) {
        RectF b = box(c, e, width, height);
        cv.save();
        cv.rotate(e.ticks() ? 0 : e.angle, b.centerX(), b.centerY());
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float shadowR = width * 0.014f, shadowY = width * 0.006f;
        switch (e.type) {
            case STICKER: {
                Bitmap s = Stickers.load(c, e.ref);
                if (s != null) {
                    p.setAlpha(Math.round(255 * e.opacity / 100f));
                    cv.drawBitmap(s, null, b, p);
                }
                break;
            }
            case PHOTO: {
                Bitmap ph = photo(e.ref);
                float r = Math.min(b.width(), b.height()) * (e.shape == 1 ? 0.5f : 0.12f);
                Path clip = new Path();
                if (e.shape == 1) clip.addOval(b, Path.Direction.CW);
                else clip.addRoundRect(b, r, r, Path.Direction.CW);
                if (e.shadow) {
                    Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
                    sh.setColor(0x00000000);
                    sh.setShadowLayer(shadowR * 1.4f, 0, shadowY * 1.6f, 0x80000000);
                    sh.setColor(0xFF000000);
                    cv.drawPath(clip, sh);
                }
                cv.save();
                cv.clipPath(clip);
                if (ph != null) {
                    float s = Math.max(b.width() / ph.getWidth(), b.height() / ph.getHeight());
                    Matrix m = new Matrix();
                    m.setScale(s, s);
                    m.postTranslate(b.centerX() - ph.getWidth() * s / 2, b.centerY() - ph.getHeight() * s / 2);
                    p.setAlpha(Math.round(255 * e.opacity / 100f));
                    cv.drawBitmap(ph, m, p);
                } else {
                    // No photo yet: a soft placeholder.
                    p.setColor(0x33FFFFFF);
                    cv.drawRect(b, p);
                    p.setColor(0x80FFFFFF);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1, width * 0.006f));
                    float u = Math.min(b.width(), b.height()) * 0.18f;
                    cv.drawCircle(b.centerX() - u * 0.6f, b.centerY() - u * 0.5f, u * 0.35f, p);
                    Path hill = new Path();
                    hill.moveTo(b.centerX() - u * 1.4f, b.centerY() + u);
                    hill.lineTo(b.centerX() - u * 0.2f, b.centerY() - u * 0.1f);
                    hill.lineTo(b.centerX() + u * 0.5f, b.centerY() + u * 0.5f);
                    hill.lineTo(b.centerX() + u * 0.9f, b.centerY() + u * 0.1f);
                    hill.lineTo(b.centerX() + u * 1.4f, b.centerY() + u);
                    cv.drawPath(hill, p);
                    p.setStyle(Paint.Style.FILL);
                }
                cv.restore();
                break;
            }
            case SHAPE: {
                drawShape(cv, e, b, width, shadowR, shadowY);
                break;
            }
            default: {
                StaticLayout l = layout(c, e, width);
                if (e.shadow) l.getPaint().setShadowLayer(shadowR, 0, shadowY, 0x80000000);
                cv.translate(b.left, b.top);
                l.draw(cv);
                break;
            }
        }
        cv.restore();
    }

    /** A shape's fill, then its border; a line is drawn with its own look and ends. */
    static void drawShape(Canvas cv, Element e, RectF b, float width, float shadowR, float shadowY) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (e.shape == LINE) {
            float t = Math.max(1, b.height());
            p.setColor(withOpacity(e.color, e.opacity));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(t);
            if (e.shadow) p.setShadowLayer(shadowR, 0, shadowY, 0x66000000);
            float y = b.centerY(), x0 = b.left, x1 = b.right;
            float head = Math.min(b.width() / 3, t * 3.2f + width * 0.01f);
            float start = e.ends == 2 ? x0 + head * 0.8f : x0, end = e.ends >= 1 ? x1 - head * 0.8f : x1;
            int dash = e.strokeStyle == 0 ? 1 : e.strokeStyle;
            if (dash == 2) p.setPathEffect(new android.graphics.DashPathEffect(new float[] {t * 3, t * 2}, 0));
            else if (dash == 3) {
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[] {0.01f, t * 2}, 0));
            } else {
                p.setStrokeCap(e.ends == 0 ? Paint.Cap.ROUND : Paint.Cap.BUTT);
            }
            cv.drawLine(start, y, end, y, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            if (e.ends >= 1) cv.drawPath(arrowHead(x1, y, 1, head), p);
            if (e.ends == 2) cv.drawPath(arrowHead(x0, y, -1, head), p);
            return;
        }
        Path path = shapePath(e, b, width);
        boolean filled = (e.color >>> 24) > 0;
        if (filled) {
            p.setColor(withOpacity(e.color, e.opacity));
            if (e.shadow) p.setShadowLayer(shadowR, 0, shadowY, 0x66000000);
            if (e.round > 0 && rounds(e.shape)) p.setPathEffect(new android.graphics.CornerPathEffect(e.round * Math.min(b.width(), b.height()) * 0.3f));
            cv.drawPath(path, p);
        }
        if (e.strokeStyle > 0 && e.strokeW > 0) {
            Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
            float w = Math.max(1, e.strokeW * width);
            s.setStyle(Paint.Style.STROKE);
            s.setStrokeWidth(w);
            s.setStrokeJoin(Paint.Join.ROUND);
            s.setColor(withOpacity(e.stroke, e.opacity));
            if (!filled && e.shadow) s.setShadowLayer(shadowR, 0, shadowY, 0x66000000);
            android.graphics.PathEffect corner = e.round > 0 && rounds(e.shape)
                    ? new android.graphics.CornerPathEffect(e.round * Math.min(b.width(), b.height()) * 0.3f) : null;
            android.graphics.PathEffect dash = null;
            if (e.strokeStyle == 2) dash = new android.graphics.DashPathEffect(new float[] {w * 3, w * 2}, 0);
            else if (e.strokeStyle == 3) {
                s.setStrokeCap(Paint.Cap.ROUND);
                dash = new android.graphics.DashPathEffect(new float[] {0.01f, w * 2}, 0);
            }
            s.setPathEffect(corner != null && dash != null ? new android.graphics.ComposePathEffect(dash, corner) : dash != null ? dash : corner);
            cv.drawPath(path, s);
        }
    }

    private static Path arrowHead(float x, float y, int dir, float size) {
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x - dir * size, y - size * 0.62f);
        p.lineTo(x - dir * size, y + size * 0.62f);
        p.close();
        return p;
    }

    /** Shapes with sharp corners that the rounding softens; the rest round their own way. */
    static boolean rounds(int shape) {
        return shape != ROUNDED && shape != SQUARE && shape != CIRCLE && shape != PILL && shape != HEART && shape != RING
                && shape != MOON && shape != CLOUD && shape != CYLINDER;
    }

    /** Whether rounding applies at all: square corners, or any shape with corners. */
    static boolean canRound(int shape) { return shape == SQUARE || shape == ROUNDED || rounds(shape); }

    /** A shape of this kind with its usual settings, for previews. */
    static Path shapePath(int kind, RectF b, float width) {
        Element e = new Element(SHAPE);
        e.shape = kind;
        return shapePath(e, b, width);
    }

    /** A regular polygon or star in the box: n corners, every other one pulled in by inner (1 for none). */
    private static Path star(RectF b, int n, float inner, boolean pointsUp) {
        Path p = new Path();
        float cx = b.centerX(), cy = b.centerY();
        int steps = inner < 1 ? n * 2 : n;
        // Fit the shape to the box: work out its extent first, then stretch it.
        float minX = 1, maxX = -1, minY = 1, maxY = -1;
        float[][] pts = new float[steps][2];
        for (int i = 0; i < steps; i++) {
            double a = (pointsUp ? -Math.PI / 2 : -Math.PI / 2 + Math.PI / n) + i * 2 * Math.PI / steps;
            float r = inner < 1 && i % 2 == 1 ? inner : 1;
            pts[i][0] = (float) Math.cos(a) * r;
            pts[i][1] = (float) Math.sin(a) * r;
            minX = Math.min(minX, pts[i][0]);
            maxX = Math.max(maxX, pts[i][0]);
            minY = Math.min(minY, pts[i][1]);
            maxY = Math.max(maxY, pts[i][1]);
        }
        for (int i = 0; i < steps; i++) {
            float x = b.left + (pts[i][0] - minX) / Math.max(0.001f, maxX - minX) * b.width();
            float y = b.top + (pts[i][1] - minY) / Math.max(0.001f, maxY - minY) * b.height();
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.close();
        return p;
    }

    private static Path poly(float... xy) {
        Path p = new Path();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i + 1 < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        p.close();
        return p;
    }

    static Path shapePath(Element e, RectF b, float width) {
        int kind = e.shape;
        float l = b.left, t = b.top, r = b.right, bt = b.bottom, w = b.width(), h = b.height(), cx = b.centerX(), cy = b.centerY();
        int n = e.sides > 0 ? e.sides : defaultSides(kind);
        switch (kind) {
            case ROUNDED: {
                Path p = new Path();
                float rad = e.round > 0 ? e.round * Math.min(w, h) / 2 : Math.min(w, h) * 0.22f;
                p.addRoundRect(b, rad, rad, Path.Direction.CW);
                return p;
            }
            case SQUARE: {
                Path p = new Path();
                float rad = e.round * Math.min(w, h) / 2;
                p.addRoundRect(b, rad, rad, Path.Direction.CW);
                return p;
            }
            case TRIANGLE: return n == 3 ? poly(cx, t, r, bt, l, bt) : star(b, Math.max(3, n), 1, true);
            case RIGHT_TRIANGLE: return poly(l, t, r, bt, l, bt);
            case DIAMOND: return poly(cx, t, r, cy, cx, bt, l, cy);
            case PENTAGON:
            case HEXAGON:
            case OCTAGON:
            case POLYGON: return star(b, Math.max(3, n), 1, kind != HEXAGON || e.sides > 0);
            case STAR: return star(b, Math.max(3, n), 0.45f, true);
            case BURST: return star(b, Math.max(4, n), 0.72f, true);
            case TRAPEZOID: return poly(l + w * 0.2f, t, r - w * 0.2f, t, r, bt, l, bt);
            case SLANTED: return poly(l + w * 0.2f, t, r, t, r - w * 0.2f, bt, l, bt);
            case ARROW_RIGHT: return poly(l, t + h * 0.3f, r - w * 0.38f, t + h * 0.3f, r - w * 0.38f, t, r, cy, r - w * 0.38f, bt, r - w * 0.38f, bt - h * 0.3f, l, bt - h * 0.3f);
            case ARROW_LEFT: return poly(r, t + h * 0.3f, l + w * 0.38f, t + h * 0.3f, l + w * 0.38f, t, l, cy, l + w * 0.38f, bt, l + w * 0.38f, bt - h * 0.3f, r, bt - h * 0.3f);
            case ARROW_UP: return poly(l + w * 0.3f, bt, l + w * 0.3f, t + h * 0.38f, l, t + h * 0.38f, cx, t, r, t + h * 0.38f, r - w * 0.3f, t + h * 0.38f, r - w * 0.3f, bt);
            case ARROW_DOWN: return poly(l + w * 0.3f, t, l + w * 0.3f, bt - h * 0.38f, l, bt - h * 0.38f, cx, bt, r, bt - h * 0.38f, r - w * 0.3f, bt - h * 0.38f, r - w * 0.3f, t);
            case DOUBLE_ARROW: {
                float a = Math.min(w * 0.3f, h);
                return poly(l, cy, l + a, t, l + a, t + h * 0.3f, r - a, t + h * 0.3f, r - a, t, r, cy, r - a, bt, r - a, bt - h * 0.3f, l + a, bt - h * 0.3f, l + a, bt);
            }
            case CHEVRON: return poly(l, t, r - w * 0.3f, t, r, cy, r - w * 0.3f, bt, l, bt, l + w * 0.3f, cy);
            case CROSS: {
                float a = w / 3, c = h / 3;
                return poly(l + a, t, r - a, t, r - a, t + c, r, t + c, r, bt - c, r - a, bt - c, r - a, bt, l + a, bt, l + a, bt - c, l, bt - c, l, t + c, l + a, t + c);
            }
            case DOCUMENT: {
                Path p = new Path();
                p.moveTo(l, t);
                p.lineTo(r, t);
                p.lineTo(r, bt - h * 0.12f);
                p.cubicTo(r - w * 0.25f, bt - h * 0.3f, l + w * 0.3f, bt + h * 0.08f, l, bt - h * 0.1f);
                p.close();
                return p;
            }
            case CYLINDER: {
                Path p = new Path();
                float eh = Math.min(h * 0.3f, w * 0.3f);
                p.moveTo(l, t + eh / 2);
                p.lineTo(l, bt - eh / 2);
                p.arcTo(new RectF(l, bt - eh, r, bt), 180, -180);
                p.lineTo(r, t + eh / 2);
                p.arcTo(new RectF(l, t, r, t + eh), 0, -180);
                p.close();
                p.addOval(new RectF(l, t, r, t + eh), Path.Direction.CW);
                return p;
            }
            case BUBBLE: {
                Path p = new Path();
                float rad = Math.min(w, h) * 0.18f, bodyB = t + h * 0.78f;
                p.addRoundRect(new RectF(l, t, r, bodyB), rad, rad, Path.Direction.CW);
                p.moveTo(l + w * 0.22f, bodyB - 1);
                p.lineTo(l + w * 0.14f, bt);
                p.lineTo(l + w * 0.42f, bodyB - 1);
                p.close();
                Path out = new Path();
                out.op(p, new Path(), Path.Op.UNION);
                return out;
            }
            case RING: {
                Path p = new Path();
                p.addOval(b, Path.Direction.CW);
                RectF in = new RectF(b);
                in.inset(w * 0.22f, h * 0.22f);
                p.addOval(in, Path.Direction.CCW);
                p.setFillType(Path.FillType.EVEN_ODD);
                return p;
            }
            case MOON: {
                Path p = new Path();
                p.addOval(b, Path.Direction.CW);
                Path bite = new Path();
                bite.addOval(new RectF(l + w * 0.32f, t - h * 0.06f, r + w * 0.3f, bt - h * 0.1f), Path.Direction.CW);
                p.op(bite, Path.Op.DIFFERENCE);
                return p;
            }
            case CLOUD: {
                Path p = new Path();
                p.addOval(new RectF(l, t + h * 0.35f, l + w * 0.42f, bt), Path.Direction.CW);
                p.addOval(new RectF(l + w * 0.2f, t + h * 0.08f, l + w * 0.65f, t + h * 0.8f), Path.Direction.CW);
                p.addOval(new RectF(l + w * 0.48f, t + h * 0.25f, r, bt), Path.Direction.CW);
                p.addRect(new RectF(l + w * 0.2f, t + h * 0.6f, r - w * 0.2f, bt), Path.Direction.CW);
                Path out = new Path();
                out.op(p, new Path(), Path.Op.UNION);
                return out;
            }
            default: return shapePathOld(kind, b, width);
        }
    }

    private static Path shapePathOld(int kind, RectF b, float width) {
        Path p = new Path();
        switch (kind) {
            case 1:
                p.addOval(b, Path.Direction.CW);
                break;
            case 2: {
                float r = Math.min(b.width(), b.height()) / 2;
                p.addRoundRect(b, r, r, Path.Direction.CW);
                break;
            }
            case 3: {
                float t = Math.max(2, b.height());
                p.addRoundRect(new RectF(b.left, b.centerY() - t / 2, b.right, b.centerY() + t / 2), t / 2, t / 2, Path.Direction.CW);
                break;
            }
            case 4: {
                float cx = b.centerX(), cy = b.centerY(), ro = Math.min(b.width(), b.height()) / 2, ri = ro * 0.45f;
                for (int i = 0; i < 10; i++) {
                    double a = -Math.PI / 2 + i * Math.PI / 5;
                    float r = i % 2 == 0 ? ro : ri;
                    float x = cx + (float) Math.cos(a) * r * b.width() / Math.min(b.width(), b.height());
                    float y = cy + (float) Math.sin(a) * r * b.height() / Math.min(b.width(), b.height());
                    if (i == 0) p.moveTo(x, y);
                    else p.lineTo(x, y);
                }
                p.close();
                break;
            }
            case 5: {
                float l = b.left, t = b.top, w = b.width(), h = b.height();
                p.moveTo(l + w / 2, t + h * 0.95f);
                p.cubicTo(l - w * 0.15f, t + h * 0.55f, l + w * 0.12f, t - h * 0.12f, l + w / 2, t + h * 0.26f);
                p.cubicTo(l + w * 0.88f, t - h * 0.12f, l + w * 1.15f, t + h * 0.55f, l + w / 2, t + h * 0.95f);
                p.close();
                break;
            }
            default: {
                float r = Math.min(b.width(), b.height()) * 0.22f;
                p.addRoundRect(b, r, r, Path.Direction.CW);
                break;
            }
        }
        return p;
    }

    /** A picture of the design, for lists. */
    Bitmap thumbnail(Context c, int widthPx) {
        int h = Math.max(1, Math.round(widthPx * aspect()));
        Bitmap b = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888);
        draw(c, new Canvas(b), widthPx, h, true);
        return b;
    }

    /** A picture of one page, for the page grid. */
    Bitmap pageThumbnail(Context c, int page, int widthPx) {
        int was = current;
        showPage(page);
        Bitmap b = thumbnail(c, widthPx);
        showPage(was);
        return b;
    }

    // ---------------------------------------------------------------- ready-made starts

    static final String[] TEMPLATES = {"Blank", "Clock and date", "Today", "Photo frame", "Quote", "Sticker board"};

    static WidgetDesign template(Context c, int which) {
        WidgetDesign d = new WidgetDesign();
        d.name = TEMPLATES[which];
        switch (which) {
            case 1: {
                d.sizeKind = 1;
                d.style.color = 0xFF101010;
                d.style.opacity = 70;
                d.style.texture = WidgetStyle.FROSTED;
                d.style.effects = WidgetStyle.GRADIENT | WidgetStyle.SHEEN;
                Element clock = new Element(CLOCK);
                clock.x = 0.5f; clock.y = 0.42f; clock.w = 0.9f; clock.size = 0.2f; clock.font = 1; clock.action = 1;
                Element date = new Element(DATE);
                date.x = 0.5f; date.y = 0.78f; date.w = 0.9f; date.size = 0.055f; date.format = 4; date.color = Theme.accent; date.action = 2;
                d.elements.add(clock);
                d.elements.add(date);
                break;
            }
            case 2: {
                d.sizeKind = 1;
                d.style.color = 0xFF1D2A44;
                d.style.texture = WidgetStyle.STARS;
                d.style.effects = WidgetStyle.GRADIENT | WidgetStyle.AURORA;
                Element hi = new Element(GREETING);
                hi.x = 0.36f; hi.y = 0.2f; hi.w = 0.64f; hi.size = 0.05f; hi.align = 0; hi.color = 0xB3FFFFFF;
                Element date = new Element(DATE);
                date.x = 0.36f; date.y = 0.37f; date.w = 0.64f; date.size = 0.075f; date.align = 0; date.format = 1; date.font = 2;
                Element bar = new Element(SHAPE);
                bar.shape = 2; bar.x = 0.07f; bar.y = 0.71f; bar.w = 0.012f; bar.h = 0.14f; bar.color = Theme.accent;
                Element ev = new Element(EVENT);
                ev.x = 0.48f; ev.y = 0.71f; ev.w = 0.8f; ev.size = 0.048f; ev.align = 0; ev.action = 2;
                d.elements.add(hi);
                d.elements.add(date);
                d.elements.add(bar);
                d.elements.add(ev);
                String moon = first(c, "crescent moon");
                if (moon != null) {
                    Element s = new Element(STICKER);
                    s.ref = moon; s.x = 0.86f; s.y = 0.34f; s.w = 0.18f; s.angle = 12;
                    d.elements.add(s);
                }
                break;
            }
            case 3: {
                d.sizeKind = 0;
                d.style.color = 0xFFF6EFE6;
                d.style.texture = WidgetStyle.PAPER;
                d.style.effects = WidgetStyle.SHADOW;
                Element ph = new Element(PHOTO);
                ph.x = 0.5f; ph.y = 0.44f; ph.w = 0.8f; ph.h = 0.66f; ph.shadow = true; ph.action = 8; ph.angle = -3;
                Element cap = new Element(TEXT);
                cap.text = "Our summer"; cap.x = 0.5f; cap.y = 0.88f; cap.w = 0.8f; cap.size = 0.08f; cap.font = 6; cap.color = 0xFF3A2A1E;
                d.elements.add(ph);
                d.elements.add(cap);
                String heart = first(c, "red heart");
                if (heart != null) {
                    Element s = new Element(STICKER);
                    s.ref = heart; s.x = 0.84f; s.y = 0.16f; s.w = 0.2f; s.angle = 14;
                    d.elements.add(s);
                }
                break;
            }
            case 4: {
                d.sizeKind = 1;
                d.style.color = 0xFFE9DCC6;
                d.style.texture = WidgetStyle.LINEN;
                d.style.effects = 0;
                Element q = new Element(TEXT);
                q.text = "“Make it simple, but significant.”"; q.x = 0.5f; q.y = 0.42f; q.w = 0.84f; q.size = 0.062f; q.font = 4;
                q.color = 0xFF2B2118;
                Element by = new Element(TEXT);
                by.text = "— a note to self"; by.x = 0.5f; by.y = 0.78f; by.w = 0.84f; by.size = 0.038f; by.color = 0xB32B2118; by.font = 1;
                d.elements.add(q);
                d.elements.add(by);
                break;
            }
            case 5: {
                d.sizeKind = 0;
                d.style.color = 0xFFF4A3B5;
                d.style.texture = WidgetStyle.DOTS;
                d.style.effects = WidgetStyle.GRADIENT | WidgetStyle.SHEEN;
                Element t = new Element(TEXT);
                t.text = "Have a lovely day"; t.x = 0.5f; t.y = 0.8f; t.w = 0.86f; t.size = 0.085f; t.font = 6; t.color = 0xFFFFFFFF; t.shadow = true;
                d.elements.add(t);
                String[][] picks = {{"sun with face", "0.3", "0.3", "0.36", "-10"}, {"sparkles", "0.74", "0.24", "0.26", "8"}, {"hot beverage", "0.66", "0.52", "0.34", "6"}};
                for (String[] pk : picks) {
                    String id = first(c, pk[0]);
                    if (id == null) continue;
                    Element s = new Element(STICKER);
                    s.ref = id;
                    s.x = Float.parseFloat(pk[1]);
                    s.y = Float.parseFloat(pk[2]);
                    s.w = Float.parseFloat(pk[3]);
                    s.angle = Float.parseFloat(pk[4]);
                    d.elements.add(s);
                }
                break;
            }
            default:
                d.name = "My widget";
                break;
        }
        return d;
    }

    private static String first(Context c, String q) {
        List<Stickers.Sticker> s = Stickers.search(c, q);
        return s.isEmpty() ? null : s.get(0).id;
    }
}
