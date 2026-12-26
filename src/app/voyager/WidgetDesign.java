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
import android.view.View;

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
    static final String[] SIZES = {"Square", "Wide", "Slim (one row)", "Tall"};
    /** Height for a width of 1. */
    static final float[] ASPECTS = {1f, 0.5f, 0.25f, 2f};

    static final int TEXT = 0, CLOCK = 1, DATE = 2, STICKER = 3, PHOTO = 4, SHAPE = 5, EVENT = 6, NOTE = 7, GREETING = 8,
            DRAWING = 9, STICKY = 10, TABLE = 11, CHART = 12,
            MONTH = 13, AGENDA = 14, WEEK = 15, COUNTDOWN = 16, BADGE = 17, ANALOG = 18, CHECKLIST = 19, STARRED = 20, BUTTON = 21,
            SPINNER = 22, DICE = 23, COIN = 24, COUNTER = 25, BUBBLES = 26, BUDS = 27, MUSIC = 28;
    static final String[] KINDS = {"Text", "Clock", "Date", "Sticker", "Photo", "Shape", "Next event", "Note", "Greeting",
            "Drawing", "Sticky note", "Table", "Chart",
            "Month", "Agenda", "Week", "Countdown", "Date badge", "Analog clock", "Checklist", "Starred files", "Quick button",
            "Fidget spinner", "Dice", "Coin", "Counter", "Bubble wrap", "Earbuds", "Music"};
    static final String[] WEEK_STARTS = {"As this phone does", "Monday", "Sunday"};
    static final String[] AGENDAS = {"Coming up", "Today only"};
    static final String[] DIALS = ClockFaces.NAMES;
    static final String[] BUTTON_LOOKS = {"Pill with words", "Round, icon only"};
    static final String[] BRUSHES = {"Pen", "Marker", "Highlighter"};
    static final String[] EFFECTS = {"None", "Drop shadow", "Lift", "Glow", "Echo", "Glitch", "Neon", "Outline"};
    static final int FX_NONE = 0, FX_DROP = 1, FX_LIFT = 2, FX_GLOW = 3, FX_ECHO = 4, FX_GLITCH = 5, FX_NEON = 6, FX_OUTLINE = 7;
    /** Ways in; "Path" is set by dragging the part along a path. */
    static final String[] ANIMS = {"None", "Rise", "Fade", "Pop", "Slide", "Wipe", "Drift", "Tumble", "Bounce", "Path"};
    static final int AN_PATH = 9;
    static final String[] LOOPS = {"None", "Rotate", "Flicker", "Pulse", "Wiggle"};
    static final String[] TRANSITIONS = {"None", "Fade", "Slide", "Rise", "Zoom"};
    static final String[] CHARTS = {"Columns", "Bars", "Line", "Pie", "Donut"};
    static final int[] CHART_COLOURS = {0xFFE3A857, 0xFFD0603F, 0xFF4F8A8B, 0xFF8E6BBF, 0xFF6FA35C, 0xFFE88FA4, 0xFF3F6FB5, 0xFFB0884F};

    /** One stroke of a drawing: points as shares of the drawing's box, and a width as a share of its width. */
    static final class Ink {
        int color = 0xFF22170F, brush;
        float width = 0.02f;
        float[] pts = new float[0];

        JSONObject toJson() throws Exception {
            JSONArray a = new JSONArray();
            for (float v : pts) a.put(Math.round(v * 10000) / 10000.0);
            return new JSONObject().put("c", color).put("b", brush).put("w", width).put("p", a);
        }

        static Ink fromJson(JSONObject o) {
            Ink k = new Ink();
            k.color = o.optInt("c", 0xFF22170F);
            k.brush = Math.max(0, Math.min(BRUSHES.length - 1, o.optInt("b", 0)));
            k.width = (float) o.optDouble("w", 0.02);
            JSONArray a = o.optJSONArray("p");
            int n = a == null ? 0 : a.length() / 2 * 2;
            k.pts = new float[n];
            for (int i = 0; i < n; i++) k.pts[i] = (float) a.optDouble(i, 0);
            return k;
        }
    }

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
            "Draw", "Videos", "Make PDF", "Bluetooth settings"};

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
        // Drawings, tables and charts.
        ArrayList<Ink> ink = new ArrayList<>();
        int fill = 0xFFE3A857;
        boolean labels = true;
        // Effects: which, its colour, and how strong.
        int effect, effectColor = 0x80000000;
        float effectSize = 0.5f;
        // Animation: the way in, a loop after it, whether it waits for a tap, and a dragged path.
        int anim, loop;
        boolean onClick;
        /** Centres along the path, in units of the design's width, ending where the part is. */
        float[] motion;
        // A gradient from the main colour to a second one: 0 none, 1 across at an angle, 2 out from the middle.
        int gradient, color2 = 0xFF6B4BD8;
        float gradAngle;
        // Calendar and clock options: bits of what to show, how today looks, the title, which month, days ahead.
        int opts, look, title, shift, days;
        // Photos: cropped by zooming and moving inside the frame; a frame; more photos for strips and stacks.
        float zoom = 1, panX, panY;
        int frame;
        ArrayList<String> more = new ArrayList<>();
        // Toys: where the spinner stopped, the die's face, the coin's side, the count, the bubbles popped.
        int state;
        /** When it was last played with (uptime), to move for a moment; not kept. */
        transient long playedAt;

        Element(int type) { this.type = type; }

        /** Parts with words inside a box of their own: sticky notes, tables and charts. */
        boolean boxed() { return type == STICKY || type == TABLE || type == CHART || live(); }

        /** Calendar, clock, list and button parts that show what is true now. */
        boolean live() { return type >= MONTH && type <= MUSIC; }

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
            if (effect != 0) o.put("effect", effect).put("effectColor", effectColor).put("effectSize", effectSize);
            if (anim != 0) o.put("anim", anim);
            if (loop != 0) o.put("loop", loop);
            if (onClick) o.put("onClick", true);
            if (gradient != 0) o.put("gradient", gradient).put("color2", color2).put("gradAngle", gradAngle);
            if (opts != 0) o.put("opts", opts);
            if (look != 0) o.put("look", look);
            if (title != 0) o.put("title", title);
            if (shift != 0) o.put("shift", shift);
            if (days != 0) o.put("days", days);
            if (zoom != 1) o.put("zoom", zoom);
            if (panX != 0) o.put("panX", panX);
            if (panY != 0) o.put("panY", panY);
            if (frame != 0) o.put("frame", frame);
            if (state != 0) o.put("state", state);
            if (!more.isEmpty()) {
                JSONArray mo = new JSONArray();
                for (String r : more) mo.put(r);
                o.put("more", mo);
            }
            if (type == PHOTO && frame != 0) o.put("fill", fill);
            if (motion != null) {
                JSONArray m = new JSONArray();
                for (float v : motion) m.put(Math.round(v * 10000) / 10000.0);
                o.put("motion", m);
            }
            if (type == DRAWING) {
                JSONArray a = new JSONArray();
                for (Ink k : ink) a.put(k.toJson());
                o.put("ink", a);
            }
            if (boxed()) {
                o.put("stroke", stroke).put("fill", fill).put("labels", labels).put("strokeW", strokeW);
                if (bold) o.put("bold", true);
                if (italic) o.put("italic", true);
            }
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
            e.fill = o.optInt("fill", 0xFFE3A857);
            e.effect = Math.max(0, Math.min(EFFECTS.length - 1, o.optInt("effect", 0)));
            e.effectColor = o.optInt("effectColor", 0x80000000);
            e.effectSize = Math.max(0, Math.min(1, (float) o.optDouble("effectSize", 0.5)));
            e.anim = Math.max(0, Math.min(ANIMS.length - 1, o.optInt("anim", 0)));
            e.loop = Math.max(0, Math.min(LOOPS.length - 1, o.optInt("loop", 0)));
            e.onClick = o.optBoolean("onClick", false);
            e.gradient = Math.max(0, Math.min(2, o.optInt("gradient", 0)));
            e.color2 = o.optInt("color2", 0xFF6B4BD8);
            e.gradAngle = (float) o.optDouble("gradAngle", 0);
            e.opts = o.optInt("opts", 0);
            e.look = Math.max(0, Math.min(3, o.optInt("look", 0)));
            e.title = Math.max(0, Math.min(MONTH_TITLES.length - 1, o.optInt("title", 0)));
            e.shift = Math.max(0, Math.min(2, o.optInt("shift", 0)));
            e.days = Math.max(0, Math.min(60, o.optInt("days", 0)));
            e.zoom = Math.max(1, Math.min(6, (float) o.optDouble("zoom", 1)));
            e.panX = Math.max(-1, Math.min(1, (float) o.optDouble("panX", 0)));
            e.panY = Math.max(-1, Math.min(1, (float) o.optDouble("panY", 0)));
            e.state = o.optInt("state", 0);
            e.frame = Math.max(0, Math.min(PhotoFrames.FRAMES.length - 1, o.optInt("frame", 0)));
            JSONArray more = o.optJSONArray("more");
            if (more != null) for (int i = 0; i < more.length(); i++) if (!more.optString(i, "").isEmpty()) e.more.add(more.optString(i));
            JSONArray mo = o.optJSONArray("motion");
            if (mo != null && mo.length() >= 4) {
                e.motion = new float[mo.length() / 2 * 2];
                for (int i = 0; i < e.motion.length; i++) e.motion[i] = (float) mo.optDouble(i, 0);
            }
            if (e.anim == AN_PATH && e.motion == null) e.anim = 0;
            e.labels = o.optBoolean("labels", true);
            JSONArray a = o.optJSONArray("ink");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject k = a.optJSONObject(i);
                if (k != null) e.ink.add(Ink.fromJson(k));
            }
            return e;
        }

        /** A copy to draw a preview with, changes and all. */
        Element copyForPreview() {
            try {
                return fromJson(toJson());
            } catch (Exception e) {
                return new Element(type);
            }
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
        /** How the page comes in when presenting. */
        int transition;

        Page(WidgetStyle style) { this.style = style; }

        JSONObject toJson() throws Exception {
            JSONArray els = new JSONArray();
            for (Element e : elements) els.put(e.toJson());
            JSONObject o = new JSONObject().put("style", new JSONObject(style.toJson())).put("elements", els);
            if (!notes.isEmpty()) o.put("notes", notes);
            if (transition != 0) o.put("transition", transition);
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
            p.transition = Math.max(0, Math.min(TRANSITIONS.length - 1, o.optInt("transition", 0)));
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
    /** The project folder it is kept in; empty for none. */
    String folder = "";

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
            if (!folder.isEmpty()) o.put("folder", folder);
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
            d.folder = o.optString("folder", "");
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
        for (Page p : pages) for (Element e : p.elements) if (e.type == PHOTO) {
            if (e.ref != null && e.ref.startsWith(photoDir(c).getPath())) new File(e.ref).delete();
            for (String m : e.more) if (m.startsWith(photoDir(c).getPath())) new File(m).delete();
        }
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

    static String nextEvent(Context c) { return live("next event", () -> readNextEvent(c)); }

    private static String readNextEvent(Context c) {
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

    static String latestNote(Context c) { return live("latest note", () -> readLatestNote(c)); }

    private static String readLatestNote(Context c) {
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

    /** Laid-out text, kept while nothing that changes it changes: laying text out is slow, and the editor draws often. */
    private static final LruCache<String, StaticLayout> layouts = new LruCache<>(200);

    static StaticLayout layout(Context c, Element e, float width) {
        int boxW = Math.max(1, Math.round(e.w * width));
        String s = styled(say(c, e), e);
        String key = s + "\u0000" + e.type + "," + boxW + "," + width + "," + e.size + "," + e.font + "," + e.bold + e.italic + e.underline + e.strike
                + "," + e.letter + "," + e.line + "," + e.align + "," + e.color + "," + e.opacity + "," + e.shadow
                + "," + e.gradient + "," + e.color2 + "," + e.gradAngle;
        StaticLayout got = layouts.get(key);
        if (got != null) return got;
        got = buildLayout(e, width, boxW, s);
        if (e.gradient != 0) got.getPaint().setShader(gradient(e, new RectF(0, 0, got.getWidth(), got.getHeight()), e.color));
        layouts.put(key, got);
        return got;
    }

    private static StaticLayout buildLayout(Element e, float width, int boxW, String s) {
        TextPaint p = textPaint(e, width);
        Layout.Alignment a = e.align == 0 ? Layout.Alignment.ALIGN_NORMAL : e.align == 2 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_CENTER;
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
        if (e.effect == FX_NONE) drawPlain(c, cv, e, width, height);
        else drawWithEffect(c, cv, e, width, height);
    }

    // ---------------------------------------------------------------- calendar, clocks, lists and buttons

    /** Raised when the calendar, notes or starred files change, so pictures of live parts are made again. */
    static volatile long liveStamp;

    private static final java.util.HashMap<String, Object> liveCache = new java.util.HashMap<>();
    private static String liveCacheOf = "";

    /**
     * What a live part shows, worked out once a minute and again when the calendar, notes or
     * starred files change, not on every frame: reading them is slow, and the editor draws often.
     */
    @SuppressWarnings("unchecked")
    static synchronized <T> T live(String key, java.util.function.Supplier<T> make) {
        String now = liveStamp + "|" + System.currentTimeMillis() / 60_000;
        if (!now.equals(liveCacheOf)) {
            liveCache.clear();
            liveCacheOf = now;
        }
        Object v = liveCache.get(key);
        if (v == null && !liveCache.containsKey(key)) {
            v = make.get();
            liveCache.put(key, v);
        }
        return (T) v;
    }

    /** The first day of the week: the phone's, or Monday, or Sunday. */
    static java.time.DayOfWeek firstDay(Element e) {
        if (e.format == 1) return java.time.DayOfWeek.MONDAY;
        if (e.format == 2) return java.time.DayOfWeek.SUNDAY;
        return java.time.temporal.WeekFields.of(Locale.getDefault()).getFirstDayOfWeek();
    }

    /** Days with something on, between two days. Empty when the calendar cannot be read. */
    static java.util.Set<LocalDate> busyDays(Context c, LocalDate from, LocalDate to) {
        return live("busy " + from + " " + to, () -> readBusyDays(c, from, to));
    }

    private static java.util.Set<LocalDate> readBusyDays(Context c, LocalDate from, LocalDate to) {
        java.util.HashSet<LocalDate> out = new java.util.HashSet<>();
        try {
            CalendarStore store = CalendarStore.open(c);
            for (CalendarStore.Occurrence o : store.between(store.startOfDay(from), store.startOfDay(to.plusDays(1)))) {
                if (o.done()) continue;
                LocalDate d = store.dateOf(o.start), end = store.dateOf(Math.max(o.start, o.end - 1));
                for (LocalDate k = d; !k.isAfter(end) && !k.isAfter(to); k = k.plusDays(1)) if (!k.isBefore(from)) out.add(k);
            }
        } catch (RuntimeException ex) {
            // Nothing to show.
        }
        return out;
    }

    /** What is on from now: the next two weeks, or today only; done tasks and past events left out. */
    static List<CalendarStore.Occurrence> upcoming(Context c, boolean todayOnly) { return upcoming(c, todayOnly ? 1 : 14); }

    static List<CalendarStore.Occurrence> upcoming(Context c, int days) {
        return live("upcoming " + days + " " + LocalDate.now(), () -> readUpcoming(c, days));
    }

    private static List<CalendarStore.Occurrence> readUpcoming(Context c, int days) {
        ArrayList<CalendarStore.Occurrence> out = new ArrayList<>();
        try {
            CalendarStore store = CalendarStore.open(c);
            long now = System.currentTimeMillis();
            LocalDate today = LocalDate.now();
            for (CalendarStore.Occurrence o : store.between(store.startOfDay(today), store.startOfDay(today.plusDays(Math.max(1, days))))) {
                if (o.done() || (o.end <= now && !o.event.allDay)) continue;
                out.add(o);
            }
            java.util.Collections.sort(out, (a, b) -> {
                LocalDate da = store.dateOf(a.start), db = store.dateOf(b.start);
                int k = da.compareTo(db);
                return k != 0 ? k : a.compareTo(b);
            });
        } catch (RuntimeException ex) {
            // Nothing to show.
        }
        return out;
    }

    private static TextPaint partPaint(Element e, float width, float size, int colour, boolean bold) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create(FAMILIES[e.font], bold ? Typeface.BOLD : Typeface.NORMAL));
        if (bold && !p.getTypeface().isBold()) p.setFakeBoldText(true);
        p.setTextSize(Math.max(1, size));
        p.setColor(withOpacity(colour, e.opacity));
        return p;
    }

    static void centredText(Canvas cv, String s, float x, float y, TextPaint p) { centred(cv, s, x, y, p); }

    /** A gradient from one colour to the element's second, across it at its angle or out from its middle; null for none. */
    static android.graphics.Shader gradient(Element e, RectF b, int from) {
        if (e.gradient == 0 || b.width() <= 0 || b.height() <= 0) return null;
        int c1 = withOpacity(from, e.opacity), c2 = withOpacity(e.color2, e.opacity);
        if (e.gradient == 2) {
            return new android.graphics.RadialGradient(b.centerX(), b.centerY(), Math.max(1, Math.max(b.width(), b.height()) * 0.6f), c1, c2,
                    android.graphics.Shader.TileMode.CLAMP);
        }
        double a = Math.toRadians(e.gradAngle);
        float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
        float half = (Math.abs(dx) * b.width() + Math.abs(dy) * b.height()) / 2;
        return new android.graphics.LinearGradient(b.centerX() - dx * half, b.centerY() - dy * half, b.centerX() + dx * half, b.centerY() + dy * half,
                c1, c2, android.graphics.Shader.TileMode.CLAMP);
    }

    /** Text centred on a point, up and down as well as across. */
    private static void centred(Canvas cv, String s, float x, float y, TextPaint p) {
        Paint.FontMetrics fm = p.getFontMetrics();
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(s, x, y - (fm.ascent + fm.descent) / 2, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    /** The colour that reads on a background: dark ink on light, white on dark. */
    static int inkOn(int bg) { return (bg >>> 24) < 60 || luminance(bg) > 0.6f ? 0xFF22170F : 0xFFFFFFFF; }

    // Options for the calendar parts, as bits of Element.opts.
    static final int MO_NO_TITLE = 1, MO_NO_DAYS = 2, MO_WEEK_NUMBERS = 4, MO_DIM_PAST = 8, MO_WEEKENDS = 16, MO_GRID = 32,
            MO_NO_DOTS = 64, MO_OTHER_DAYS = 128;
    static final int WK_NO_DAYS = 1, WK_DIM_PAST = 2, WK_NO_DOTS = 4, WK_WEEKENDS = 8, WK_LETTERS = 16;
    static final int AG_NO_HEADINGS = 1, AG_NO_TIMES = 2, AG_PLACES = 4, AG_NO_BARS = 8, AG_NO_ALL_DAY = 16;
    static final int CD_WEEKS = 1, CD_NO_LABEL = 2, CD_RING = 4;
    static final int BD_NO_WEEKDAY = 1;
    static final String[] TODAY_LOOKS = {"Filled circle", "Ring", "Square", "Underline"};
    static final String[] MONTH_TITLES = {"December 2026", "December", "DEC 2026", "Dec"};
    static final String[] MONTH_SHOWN = {"This month", "Next month", "Last month"};
    static final int[] AGENDA_DAYS = {1, 3, 7, 14, 30};
    static final String[] BADGE_LOOKS = {"Desk calendar", "Round stamp", "Simple"};

    static String monthTitle(LocalDate d, int style) {
        switch (style) {
            case 1: return d.format(DateTimeFormatter.ofPattern("LLLL", Locale.getDefault()));
            case 2: return d.format(DateTimeFormatter.ofPattern("LLL yyyy", Locale.getDefault())).toUpperCase(Locale.getDefault()).replace(".", "");
            case 3: return d.format(DateTimeFormatter.ofPattern("LLL", Locale.getDefault())).replace(".", "");
            default: return d.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()));
        }
    }

    private static boolean weekend(LocalDate d) {
        java.time.DayOfWeek w = d.getDayOfWeek();
        return w == java.time.DayOfWeek.SATURDAY || w == java.time.DayOfWeek.SUNDAY;
    }

    /** Today marked: a filled circle, a ring, a square or a line under it. Returns the ink for its number. */
    private static int markToday(Canvas cv, Element e, float cx, float cy, float rad, float textH) {
        Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
        m.setColor(withOpacity(e.fill, e.opacity));
        switch (e.look) {
            case 1:
                m.setStyle(Paint.Style.STROKE);
                m.setStrokeWidth(Math.max(1, rad * 0.14f));
                cv.drawCircle(cx, cy, rad * 0.92f, m);
                return e.color;
            case 2:
                cv.drawRoundRect(cx - rad, cy - rad, cx + rad, cy + rad, rad * 0.25f, rad * 0.25f, m);
                return inkOn(e.fill);
            case 3:
                m.setStrokeWidth(Math.max(1, rad * 0.16f));
                m.setStrokeCap(Paint.Cap.ROUND);
                cv.drawLine(cx - rad * 0.55f, cy + textH * 0.62f, cx + rad * 0.55f, cy + textH * 0.62f, m);
                return e.fill;
            default:
                cv.drawCircle(cx, cy, rad, m);
                return inkOn(e.fill);
        }
    }

    /** A month: its name, the days of the week, and the days, today marked, days with something on dotted. */
    static void drawMonth(Context c, Canvas cv, Element e, RectF b, float width) {
        LocalDate today = LocalDate.now();
        int shift = e.shift == 2 ? -1 : e.shift;
        LocalDate first = today.withDayOfMonth(1).plusMonths(shift);
        java.time.DayOfWeek start = firstDay(e);
        int lead = (first.getDayOfWeek().getValue() - start.getValue() + 7) % 7;
        int days = first.lengthOfMonth(), weeks = (lead + days + 6) / 7;
        boolean title = (e.opts & MO_NO_TITLE) == 0, names = (e.opts & MO_NO_DAYS) == 0, numbers = (e.opts & MO_WEEK_NUMBERS) != 0;
        float top = (title ? 1.3f : 0) + (names ? 1f : 0);
        float rows = weeks + top, rh = b.height() / rows;
        int cols = numbers ? 8 : 7;
        float cw = b.width() / (cols - (numbers ? 0.4f : 0)), left = b.left + (numbers ? cw * 0.6f : 0);
        float ts = Math.min(e.size * width, rh * 0.52f);
        if (title) {
            TextPaint head = partPaint(e, width, ts * 1.15f, e.color, true);
            head.setShader(gradient(e, b, e.color));
            Paint.FontMetrics fm = head.getFontMetrics();
            String t = monthTitle(first, e.title);
            float x = e.align == 1 ? b.centerX() - head.measureText(t) / 2 : e.align == 2 ? b.right - head.measureText(t) - cw * 0.2f : left + cw * 0.2f;
            cv.drawText(t, x, b.top + rh * 0.65f - (fm.ascent + fm.descent) / 2, head);
        }
        float rowsTop = b.top + rh * top;
        if (names) {
            TextPaint dayNames = partPaint(e, width, ts * 0.8f, (e.color & 0xFFFFFF) | 0x99000000, true);
            for (int k = 0; k < 7; k++) {
                java.time.DayOfWeek d = start.plus(k);
                String n = d.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault());
                if ((e.opts & MO_WEEKENDS) != 0 && (d == java.time.DayOfWeek.SATURDAY || d == java.time.DayOfWeek.SUNDAY)) {
                    dayNames.setColor(withOpacity((e.stroke & 0xFFFFFF) | 0xCC000000, e.opacity));
                } else {
                    dayNames.setColor(withOpacity((e.color & 0xFFFFFF) | 0x99000000, e.opacity));
                }
                centred(cv, n, left + cw * (k + 0.5f), rowsTop - rh * 0.35f, dayNames);
            }
        }
        if ((e.opts & MO_GRID) != 0) {
            Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
            g.setColor(withOpacity((e.color & 0xFFFFFF) | 0x26000000, e.opacity));
            g.setStrokeWidth(Math.max(1, width * 0.0015f));
            for (int r = 0; r <= weeks; r++) cv.drawLine(left, rowsTop + rh * r, left + cw * 7, rowsTop + rh * r, g);
            for (int k = 0; k <= 7; k++) cv.drawLine(left + cw * k, rowsTop, left + cw * k, rowsTop + rh * weeks, g);
        }
        java.util.Set<LocalDate> busy = (e.opts & MO_NO_DOTS) != 0 ? new java.util.HashSet<>()
                : busyDays(c, first.minusDays(lead), first.plusDays(weeks * 7L - lead - 1));
        TextPaint num = partPaint(e, width, ts, e.color, false);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(withOpacity(e.fill, e.opacity));
        Paint.FontMetrics nm = num.getFontMetrics();
        float textH = nm.descent - nm.ascent;
        if (numbers) {
            TextPaint wn = partPaint(e, width, ts * 0.7f, (e.color & 0xFFFFFF) | 0x80000000, false);
            java.time.temporal.WeekFields wf = java.time.temporal.WeekFields.of(start, 4);
            for (int r = 0; r < weeks; r++) {
                LocalDate d = first.minusDays(lead).plusDays(r * 7L);
                centred(cv, String.valueOf(d.get(wf.weekOfWeekBasedYear())), b.left + cw * 0.3f, rowsTop + rh * (r + 0.5f), wn);
            }
        }
        for (int cell = 0; cell < weeks * 7; cell++) {
            int i = cell - lead, row = cell / 7, col = cell % 7;
            boolean inMonth = i >= 0 && i < days;
            if (!inMonth && (e.opts & MO_OTHER_DAYS) == 0) continue;
            LocalDate d = first.plusDays(i);
            float cx = left + cw * (col + 0.5f), cy = rowsTop + rh * (row + 0.5f);
            boolean isToday = d.equals(today);
            int ink = e.color;
            if ((e.opts & MO_WEEKENDS) != 0 && weekend(d)) ink = e.stroke;
            int alpha = 0xFF;
            if (!inMonth) alpha = 0x55;
            else if ((e.opts & MO_DIM_PAST) != 0 && d.isBefore(today)) alpha = 0x66;
            if (isToday) ink = markToday(cv, e, cx, cy, Math.min(cw, rh) * 0.46f, textH);
            num.setColor(withOpacity((ink & 0xFFFFFF) | (alpha << 24), e.opacity));
            num.setFakeBoldText(isToday);
            centred(cv, String.valueOf(d.getDayOfMonth()), cx, cy, num);
            if (busy.contains(d) && !(isToday && e.look != 1 && e.look != 3)) cv.drawCircle(cx, cy + rh * 0.36f, Math.max(1, rh * 0.06f), dot);
        }
    }

    /** This week, a day a column: its name and date, today lit, days with something on dotted. */
    static void drawWeek(Context c, Canvas cv, Element e, RectF b, float width) {
        LocalDate today = LocalDate.now();
        java.time.DayOfWeek start = firstDay(e);
        LocalDate first = today.minusDays((today.getDayOfWeek().getValue() - start.getValue() + 7) % 7);
        java.util.Set<LocalDate> busy = (e.opts & WK_NO_DOTS) != 0 ? new java.util.HashSet<>() : busyDays(c, first, first.plusDays(6));
        boolean names = (e.opts & WK_NO_DAYS) == 0;
        float cw = b.width() / 7, ts = Math.min(e.size * width, b.height() * (names ? 0.3f : 0.45f));
        Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
        pill.setColor(withOpacity(e.fill, e.opacity));
        for (int k = 0; k < 7; k++) {
            LocalDate d = first.plusDays(k);
            float cx = b.left + cw * (k + 0.5f);
            boolean isToday = d.equals(today);
            int ink = (e.opts & WK_WEEKENDS) != 0 && weekend(d) ? e.stroke : e.color;
            if (isToday) {
                float r = Math.min(cw * 0.42f, b.height() * 0.3f);
                if (e.look == 1) {
                    Paint ring = new Paint(pill);
                    ring.setStyle(Paint.Style.STROKE);
                    ring.setStrokeWidth(Math.max(1, r * 0.12f));
                    cv.drawRoundRect(cx - r, b.top + b.height() * 0.04f, cx + r, b.bottom - b.height() * 0.04f, r, r, ring);
                } else if (e.look == 3 || e.look == 2) {
                    cv.drawRoundRect(cx - r * 0.6f, b.bottom - b.height() * 0.1f, cx + r * 0.6f, b.bottom - b.height() * 0.04f, r, r, pill);
                    ink = e.fill;
                } else {
                    cv.drawRoundRect(cx - r, b.top + b.height() * 0.04f, cx + r, b.bottom - b.height() * 0.04f, r, r, pill);
                    ink = inkOn(e.fill);
                }
            }
            int a = (e.opts & WK_DIM_PAST) != 0 && d.isBefore(today) ? 0x66 : 0xFF;
            if (names) {
                TextPaint letter = partPaint(e, width, ts * 0.75f, (ink & 0xFFFFFF) | ((isToday ? 0xFF : 0x99) * a / 0xFF << 24), true);
                String n = d.getDayOfWeek().getDisplayName((e.opts & WK_LETTERS) != 0 ? java.time.format.TextStyle.NARROW : java.time.format.TextStyle.SHORT,
                        Locale.getDefault());
                centred(cv, n, cx, b.top + b.height() * 0.3f, letter);
            }
            TextPaint num = partPaint(e, width, ts, (ink & 0xFFFFFF) | (a << 24), isToday);
            centred(cv, String.valueOf(d.getDayOfMonth()), cx, b.top + b.height() * (names ? 0.62f : 0.48f), num);
            if (busy.contains(d)) {
                Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                dot.setColor(withOpacity(isToday && e.look == 0 ? ink : e.fill, e.opacity));
                cv.drawCircle(cx, b.top + b.height() * 0.84f, Math.max(1, b.height() * 0.035f), dot);
            }
        }
    }

    /** How many days the agenda looks ahead. */
    static int agendaDays(Element e) {
        if (e.days > 0) return e.days;
        return e.format == 1 ? 1 : 14;
    }

    /** What is on, by day: a colour bar for each event's calendar, its time and its name. */
    static void drawAgenda(Context c, Canvas cv, Element e, RectF b, float width) {
        int ahead = agendaDays(e);
        List<CalendarStore.Occurrence> list = upcoming(c, ahead);
        if ((e.opts & AG_NO_ALL_DAY) != 0) {
            ArrayList<CalendarStore.Occurrence> timed = new ArrayList<>();
            for (CalendarStore.Occurrence o : list) if (!o.event.allDay) timed.add(o);
            list = timed;
        }
        boolean headings = (e.opts & AG_NO_HEADINGS) == 0 && ahead > 1, times = (e.opts & AG_NO_TIMES) == 0, bars = (e.opts & AG_NO_BARS) == 0;
        boolean places = (e.opts & AG_PLACES) != 0;
        float ts = e.size * width, line = ts * (places ? 2.4f : 1.55f);
        TextPaint head = partPaint(e, width, ts * 0.82f, e.fill, true);
        TextPaint name = partPaint(e, width, ts, e.color, false);
        TextPaint when = partPaint(e, width, ts * 0.82f, (e.color & 0xFFFFFF) | 0xA6000000, false);
        cv.save();
        cv.clipRect(b);
        float y = b.top;
        if (list.isEmpty()) {
            TextPaint t = partPaint(e, width, ts, (e.color & 0xFFFFFF) | 0xB3000000, false);
            Paint.FontMetrics fm = t.getFontMetrics();
            cv.drawText(ahead == 1 ? "Nothing today" : "Nothing planned", b.left, y - fm.ascent, t);
            cv.restore();
            return;
        }
        CalendarStore store = live("store", () -> CalendarStore.open(c));
        LocalDate shown = null, today = LocalDate.now();
        boolean h24 = android.text.format.DateFormat.is24HourFormat(c);
        DateTimeFormatter tf = DateTimeFormatter.ofPattern(h24 ? "HH:mm" : "h:mm a", Locale.getDefault());
        for (CalendarStore.Occurrence o : list) {
            LocalDate d = store.dateOf(o.start);
            if (d.isBefore(today)) d = today;
            if (!d.equals(shown) && headings) {
                float hl = ts * 1.55f;
                if (y + hl > b.bottom) break;
                String label = d.equals(today) ? "Today" : d.equals(today.plusDays(1)) ? "Tomorrow"
                        : d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()));
                Paint.FontMetrics fm = head.getFontMetrics();
                cv.drawText(label.toUpperCase(Locale.getDefault()), b.left, y + hl * 0.5f - (fm.ascent + fm.descent) / 2, head);
                y += hl * 0.9f;
                shown = d;
            }
            if (y + line > b.bottom + 1) break;
            float bw = bars ? Math.max(2, ts * 0.22f) : 0;
            if (bars) {
                Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
                bar.setColor(withOpacity(store.colorOf(o.event) | 0xFF000000, e.opacity));
                cv.drawRoundRect(b.left, y + line * 0.12f, b.left + bw, y + line * 0.88f, bw / 2, bw / 2, bar);
            }
            float tx = b.left + (bars ? bw + ts * 0.6f : 0);
            Paint.FontMetrics fm = name.getFontMetrics();
            float base = places ? y + line * 0.36f - (fm.ascent + fm.descent) / 2 : y + line / 2 - (fm.ascent + fm.descent) / 2;
            float nx = tx;
            if (times) {
                String t = o.event.allDay ? "All day" : java.time.Instant.ofEpochMilli(o.start).atZone(java.time.ZoneId.systemDefault()).toLocalTime().format(tf);
                cv.drawText(t, tx, base, when);
                nx = tx + when.measureText(h24 ? "00:00" : "00:00 AM") + ts * 0.7f;
            }
            String title = o.event.title.isEmpty() ? "(No title)" : o.event.title;
            cv.drawText(android.text.TextUtils.ellipsize(title, name, Math.max(1, b.right - nx), android.text.TextUtils.TruncateAt.END).toString(), nx, base, name);
            if (places && !o.event.place.isEmpty()) {
                cv.drawText(android.text.TextUtils.ellipsize(o.event.place, when, Math.max(1, b.right - nx), android.text.TextUtils.TruncateAt.END).toString(),
                        nx, base + ts * 1.1f, when);
            }
            y += line;
        }
        cv.restore();
    }

    /** The date counted to, kept as yyyy-mm-dd; a month from today when it is not set. */
    static LocalDate countdownDate(Element e) {
        try {
            if (e.ref != null) return LocalDate.parse(e.ref);
        } catch (RuntimeException ignored) {
            // Falls back.
        }
        return LocalDate.now().plusMonths(1);
    }

    /** Days to go, as a big number and what for; on the day, and after it, says so. */
    static String[] countdownWords(Element e) {
        long n = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), countdownDate(e));
        String what = e.text.trim().isEmpty() ? "the day" : e.text.trim();
        if (n == 0) return new String[] {"Today", what + "!"};
        long a = Math.abs(n);
        String to = n < 0 ? " since " : " to ";
        if ((e.opts & CD_WEEKS) != 0 && a >= 7) {
            long wk = a / 7, dd = a % 7;
            String big = wk + (wk == 1 ? " week" : " weeks") + (dd > 0 ? " " + dd + (dd == 1 ? " day" : " days") : "");
            return new String[] {big, to.trim() + " " + what};
        }
        return new String[] {String.valueOf(a), (a == 1 ? "day" : "days") + to + what};
    }

    static void drawCountdown(Canvas cv, Element e, RectF b, float width) {
        String[] w = countdownWords(e);
        boolean label = (e.opts & CD_NO_LABEL) == 0;
        float ts = e.size * width;
        RectF area = new RectF(b);
        if ((e.opts & CD_RING) != 0) {
            // A ring that fills up as the day comes, over the last 30 days (or since the countdown began).
            long n = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), countdownDate(e));
            float f = n <= 0 ? 1 : Math.max(0, 1 - n / 30f);
            float r = Math.min(b.width(), b.height()) / 2 * 0.92f;
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(r * 0.12f);
            ring.setStrokeCap(Paint.Cap.ROUND);
            ring.setColor(withOpacity((e.fill & 0xFFFFFF) | 0x40000000, e.opacity));
            RectF o = new RectF(b.centerX() - r, b.centerY() - r, b.centerX() + r, b.centerY() + r);
            cv.drawArc(o, 0, 360, false, ring);
            ring.setColor(withOpacity(e.fill, e.opacity));
            ring.setShader(gradient(e, o, e.fill));
            cv.drawArc(o, -90, 360 * f, false, ring);
            float in = r * 0.72f;
            area.set(b.centerX() - in, b.centerY() - in, b.centerX() + in, b.centerY() + in);
        }
        TextPaint big = partPaint(e, width, Math.min(ts * 2.6f, area.height() * (label ? 0.62f : 0.8f)), e.color, true);
        while (big.measureText(w[0]) > area.width() * 0.95f && big.getTextSize() > 4) big.setTextSize(big.getTextSize() * 0.9f);
        TextPaint small = partPaint(e, width, Math.min(ts, area.height() * 0.22f), e.fill, false);
        while (small.measureText(w[1]) > area.width() && small.getTextSize() > 4) small.setTextSize(small.getTextSize() * 0.92f);
        float total = big.getTextSize() * 1.02f + (label ? small.getTextSize() * 1.3f : 0);
        float top = area.centerY() - total / 2;
        boolean ringed = (e.opts & CD_RING) != 0;
        float x = ringed || e.align == 1 ? area.centerX() : e.align == 0 ? area.left : area.right;
        Paint.Align al = ringed || e.align == 1 ? Paint.Align.CENTER : e.align == 0 ? Paint.Align.LEFT : Paint.Align.RIGHT;
        big.setTextAlign(al);
        small.setTextAlign(al);
        big.setShader(gradient(e, area, e.color));
        cv.drawText(w[0], x, top - big.getFontMetrics().ascent * 0.92f, big);
        if (label) cv.drawText(w[1], x, top + big.getTextSize() * 1.02f - small.getFontMetrics().ascent, small);
    }

    /** Today's date as a page torn off a desk calendar, a round stamp, or simply. */
    static void drawBadge(Canvas cv, Element e, RectF b, float width) {
        LocalDate d = LocalDate.now();
        boolean weekday = (e.opts & BD_NO_WEEKDAY) == 0;
        String month = d.format(DateTimeFormatter.ofPattern("MMM", Locale.getDefault())).toUpperCase(Locale.getDefault()).replace(".", "");
        String wd = d.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault());
        int ink = Math.abs(luminance(e.color) - luminance(e.stroke)) < 0.35f ? inkOn(e.stroke) : e.color;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (e.look == 1) {
            float r = Math.min(b.width(), b.height()) / 2;
            p.setColor(withOpacity(e.stroke, e.opacity));
            p.setShadowLayer(width * 0.01f, 0, width * 0.004f, 0x40000000);
            cv.drawCircle(b.centerX(), b.centerY(), r, p);
            p.clearShadowLayer();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r * 0.06f);
            p.setColor(withOpacity(e.fill, e.opacity));
            p.setShader(gradient(e, b, e.fill));
            cv.drawCircle(b.centerX(), b.centerY(), r * 0.86f, p);
            p.setShader(null);
            TextPaint m = partPaint(e, width, r * 0.24f, e.fill, true);
            m.setLetterSpacing(0.12f);
            centred(cv, month, b.centerX(), b.centerY() - r * 0.42f, m);
            TextPaint day = partPaint(e, width, r * 0.62f, ink, true);
            centred(cv, String.valueOf(d.getDayOfMonth()), b.centerX(), b.centerY() + r * 0.04f, day);
            if (weekday) centred(cv, wd, b.centerX(), b.centerY() + r * 0.5f, partPaint(e, width, r * 0.16f, (ink & 0xFFFFFF) | 0xA6000000, false));
            return;
        }
        if (e.look == 2) {
            TextPaint m = partPaint(e, width, b.height() * 0.2f, e.fill, true);
            m.setLetterSpacing(0.12f);
            centred(cv, month, b.centerX(), b.top + b.height() * 0.16f, m);
            TextPaint day = partPaint(e, width, b.height() * 0.55f, e.color, true);
            day.setShader(gradient(e, b, e.color));
            centred(cv, String.valueOf(d.getDayOfMonth()), b.centerX(), b.top + b.height() * 0.55f, day);
            if (weekday) centred(cv, wd, b.centerX(), b.top + b.height() * 0.9f, partPaint(e, width, b.height() * 0.13f, (e.color & 0xFFFFFF) | 0xA6000000, false));
            return;
        }
        float r = Math.min(b.width(), b.height()) * 0.16f;
        p.setColor(withOpacity(e.stroke, e.opacity));
        p.setShadowLayer(width * 0.01f, 0, width * 0.004f, 0x40000000);
        cv.drawRoundRect(b, r, r, p);
        p.clearShadowLayer();
        float band = b.height() * 0.28f;
        p.setColor(withOpacity(e.fill, e.opacity));
        p.setShader(gradient(e, b, e.fill));
        cv.save();
        cv.clipRect(b.left, b.top, b.right, b.top + band);
        cv.drawRoundRect(b, r, r, p);
        cv.restore();
        p.setShader(null);
        TextPaint m = partPaint(e, width, band * 0.5f, inkOn(e.fill), true);
        m.setLetterSpacing(0.12f);
        centred(cv, month, b.centerX(), b.top + band / 2, m);
        float body = b.height() - band;
        TextPaint day = partPaint(e, width, body * (weekday ? 0.5f : 0.62f), ink, true);
        centred(cv, String.valueOf(d.getDayOfMonth()), b.centerX(), b.top + band + body * (weekday ? 0.42f : 0.5f), day);
        if (weekday) {
            TextPaint w = partPaint(e, width, body * 0.15f, (ink & 0xFFFFFF) | 0xA6000000, false);
            centred(cv, wd, b.centerX(), b.top + band + body * 0.8f, w);
        }
    }

    /**
     * A clock face, hands at a time. What is drawn: 1 the face, 2 the hands, 3 both; or 4 the
     * hour hand alone and 8 the minute hand alone, upright, for the home screen to turn.
     */
    static void drawAnalog(Canvas cv, Element e, RectF b, LocalTime t, boolean centre, int what) {
        ClockFaces.draw(cv, e, b, t);
    }

    /** Items, one a line; a line starting "[x] " is ticked off. */
    static void drawChecklist(Canvas cv, Element e, RectF b, float width) {
        float ts = e.size * width, line = ts * 1.7f;
        cv.save();
        cv.clipRect(b);
        float y = b.top;
        Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (String raw : e.text.split("\n")) {
            if (raw.trim().isEmpty()) continue;
            if (y + line > b.bottom + 1) break;
            boolean done = raw.startsWith("[x] ") || raw.startsWith("[X] ");
            String item = raw.startsWith("[x] ") || raw.startsWith("[X] ") || raw.startsWith("[ ] ") ? raw.substring(4) : raw;
            float s = ts * 0.95f, bx = b.left, by = y + (line - s) / 2;
            RectF sq = new RectF(bx, by, bx + s, by + s);
            if (done) {
                box.setStyle(Paint.Style.FILL);
                box.setColor(withOpacity(e.fill, e.opacity));
                cv.drawRoundRect(sq, s * 0.25f, s * 0.25f, box);
                box.setStyle(Paint.Style.STROKE);
                box.setStrokeWidth(s * 0.14f);
                box.setStrokeCap(Paint.Cap.ROUND);
                box.setStrokeJoin(Paint.Join.ROUND);
                box.setColor(withOpacity(inkOn(e.fill), e.opacity));
                Path tick = new Path();
                tick.moveTo(bx + s * 0.24f, by + s * 0.52f);
                tick.lineTo(bx + s * 0.43f, by + s * 0.7f);
                tick.lineTo(bx + s * 0.76f, by + s * 0.32f);
                cv.drawPath(tick, box);
            } else {
                box.setStyle(Paint.Style.STROKE);
                box.setStrokeWidth(Math.max(1, s * 0.1f));
                box.setColor(withOpacity((e.color & 0xFFFFFF) | 0xB3000000, e.opacity));
                cv.drawRoundRect(sq, s * 0.25f, s * 0.25f, box);
            }
            TextPaint t = partPaint(e, width, ts, done ? (e.color & 0xFFFFFF) | 0x80000000 : e.color, false);
            t.setStrikeThruText(done);
            float tx = bx + s + ts * 0.6f;
            Paint.FontMetrics fm = t.getFontMetrics();
            cv.drawText(android.text.TextUtils.ellipsize(item, t, Math.max(1, b.right - tx), android.text.TextUtils.TruncateAt.END).toString(),
                    tx, y + line / 2 - (fm.ascent + fm.descent) / 2, t);
            y += line;
        }
        cv.restore();
    }

    /** Starred files from Files, newest star first, a star before each. */
    static void drawStarred(Context c, Canvas cv, Element e, RectF b, float width) {
        List<File> files = live("starred", () -> {
            try {
                return FilesActivity.starred(c);
            } catch (RuntimeException ex) {
                return new ArrayList<File>();
            }
        });
        float ts = e.size * width, line = ts * 1.7f;
        cv.save();
        cv.clipRect(b);
        TextPaint t = partPaint(e, width, ts, e.color, false);
        Paint.FontMetrics fm = t.getFontMetrics();
        if (files.isEmpty()) {
            TextPaint q = partPaint(e, width, ts, (e.color & 0xFFFFFF) | 0xB3000000, false);
            String none = "No starred files yet";
            while (q.measureText(none) > b.width() && q.getTextSize() > 4) q.setTextSize(q.getTextSize() * 0.92f);
            cv.drawText(none, b.left, b.top - q.getFontMetrics().ascent, q);
            cv.restore();
            return;
        }
        float y = b.top;
        Path star = new Path();
        for (File f : files) {
            if (y + line > b.bottom + 1) break;
            float s = ts * 0.95f;
            Element st = new Element(SHAPE);
            st.shape = STAR;
            star = shapePath(st, new RectF(b.left, y + (line - s) / 2, b.left + s, y + (line + s) / 2), width);
            Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            sp.setColor(withOpacity(e.fill, e.opacity));
            cv.drawPath(star, sp);
            float tx = b.left + s + ts * 0.6f;
            cv.drawText(android.text.TextUtils.ellipsize(f.getName(), t, Math.max(1, b.right - tx), android.text.TextUtils.TruncateAt.END).toString(),
                    tx, y + line / 2 - (fm.ascent + fm.descent) / 2, t);
            y += line;
        }
        cv.restore();
    }

    /** The icon for what a button opens. */
    static int buttonIcon(int action) {
        int[] icons = {GlyphIcon.STAR, GlyphIcon.HOME, GlyphIcon.CALENDAR, GlyphIcon.ADD, GlyphIcon.NOTE, GlyphIcon.ADD, GlyphIcon.FILES,
                GlyphIcon.WRITE, GlyphIcon.PHOTO, GlyphIcon.BRUSH, GlyphIcon.PLAY, GlyphIcon.DOC};
        return icons[Math.max(0, Math.min(icons.length - 1, action))];
    }

    /** A button: an icon for where it goes, and its words, on a pill or a circle. */
    static void drawButton(Context c, Canvas cv, Element e, RectF b, float width) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(withOpacity(e.fill, e.opacity));
        boolean round = e.format == 1;
        RectF shape = new RectF(b);
        if (round) {
            float d = Math.min(b.width(), b.height());
            shape.set(b.centerX() - d / 2, b.centerY() - d / 2, b.centerX() + d / 2, b.centerY() + d / 2);
        }
        float r = Math.min(shape.width(), shape.height()) / 2;
        p.setShader(gradient(e, shape, e.fill));
        cv.drawRoundRect(shape, r, r, p);
        p.setShader(null);
        int ink = inkOn(e.fill);
        float icon = Math.min(shape.height() * 0.62f, shape.width() * 0.62f);
        String words = e.text.trim().isEmpty() ? (e.action > 0 ? ACTIONS[e.action] : "Button") : e.text.trim();
        TextPaint t = partPaint(e, width, Math.min(e.size * width, shape.height() * 0.4f), ink, true);
        float textW = round ? 0 : Math.min(t.measureText(words), shape.width() - icon - shape.height() * 0.6f);
        float total = round ? icon : icon * 0.8f + shape.height() * 0.12f + textW;
        float ix = round ? shape.centerX() - icon / 2 : shape.centerX() - total / 2 - icon * 0.1f;
        try {
            GlyphIcon g = new GlyphIcon(c, buttonIcon(e.action), false, 0.62f);
            g.setColor(withOpacity(ink, e.opacity));
            int s = Math.max(1, Math.round(icon));
            g.measure(View.MeasureSpec.makeMeasureSpec(s, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(s, View.MeasureSpec.EXACTLY));
            g.layout(0, 0, s, s);
            cv.save();
            cv.translate(ix, shape.centerY() - icon / 2);
            g.draw(cv);
            cv.restore();
        } catch (RuntimeException ignored) {
            // No icon: words alone.
        }
        if (!round && textW > 0) {
            Paint.FontMetrics fm = t.getFontMetrics();
            String s = android.text.TextUtils.ellipsize(words, t, textW + 1, android.text.TextUtils.TruncateAt.END).toString();
            cv.drawText(s, ix + icon * 0.9f + shape.height() * 0.12f, shape.centerY() - (fm.ascent + fm.descent) / 2, t);
        }
    }

    // ---------------------------------------------------------------- effects

    private static final LruCache<String, Bitmap> effects = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };

    /** How far an effect reaches past the part, in pixels. */
    static float effectReach(Element e, float width) {
        float s = 0.3f + e.effectSize;
        switch (e.effect) {
            case FX_LIFT: return width * 0.06f * s;
            case FX_GLOW: case FX_NEON: return width * 0.05f * s;
            case FX_ECHO: return width * 0.06f * s;
            default: return width * 0.04f * s;
        }
    }

    /**
     * The part drawn alone into a picture, then the effect drawn from its shape: shadows,
     * glows and copies come from where it is painted, so any part can have any effect.
     */
    static void drawWithEffect(Context c, Canvas cv, Element e, float width, float height) {
        RectF b = box(c, e, width, height);
        float reach = effectReach(e, width);
        int side = (int) Math.ceil(Math.hypot(b.width(), b.height()) + reach * 2 + 4);
        float shrink = side > 3000 ? 3000f / side : 1f;
        int px = Math.max(1, Math.round(side * shrink));
        String key;
        try {
            // Where the part is does not change its picture, so moving it uses the same one.
            JSONObject o = e.toJson();
            o.remove("x");
            o.remove("y");
            key = o.toString() + "|" + Math.round(width) + "x" + Math.round(height) + "|" + px + "|" + (e.type == PHOTO ? e.ref : "")
                    + (e.live() || e.type == EVENT || e.type == NOTE || e.type == GREETING ? "|" + System.currentTimeMillis() / 60_000 + "|" + liveStamp : "")
                    + (Toys.playing(e) ? "|" + android.os.SystemClock.uptimeMillis() : "");
        } catch (Exception ex) {
            key = null;
        }
        Bitmap out = key == null ? null : effects.get(key);
        if (out == null) {
            Bitmap plain = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            Canvas pc = new Canvas(plain);
            pc.scale(shrink, shrink);
            pc.translate(side / 2f - b.centerX(), side / 2f - b.centerY());
            drawPlain(c, pc, e, width, height);
            out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            composite(new Canvas(out), plain, e, width * shrink);
            plain.recycle();
            if (key != null) effects.put(key, out);
        }
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        cv.drawBitmap(out, null, new RectF(b.centerX() - side / 2f, b.centerY() - side / 2f, b.centerX() + side / 2f, b.centerY() + side / 2f), p);
    }

    /** Draws the part's shape in one colour, blurred by r pixels, moved by dx, dy. */
    private static void silhouette(Canvas cv, Bitmap plain, int colour, float r, float dx, float dy) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (r >= 0.5f) {
            Paint blur = new Paint();
            blur.setMaskFilter(new android.graphics.BlurMaskFilter(r, android.graphics.BlurMaskFilter.Blur.NORMAL));
            int[] off = new int[2];
            Bitmap a = plain.extractAlpha(blur, off);
            p.setColor(colour);
            cv.drawBitmap(a, off[0] + dx, off[1] + dy, p);
            a.recycle();
        } else {
            p.setColorFilter(new android.graphics.PorterDuffColorFilter(colour, android.graphics.PorterDuff.Mode.SRC_IN));
            cv.drawBitmap(plain, dx, dy, p);
        }
    }

    private static void composite(Canvas cv, Bitmap plain, Element e, float width) {
        float s = 0.3f + e.effectSize, d = width * 0.02f * s, r = width * 0.018f * s;
        int col = e.effectColor;
        switch (e.effect) {
            case FX_DROP:
                silhouette(cv, plain, col, r * 0.6f, d, d);
                break;
            case FX_LIFT:
                silhouette(cv, plain, (col & 0xFFFFFF) | (Math.round(((col >>> 24) & 0xFF) * 0.7f) << 24), r * 2.2f, 0, d * 1.4f);
                break;
            case FX_GLOW:
                silhouette(cv, plain, col, r * 1.6f, 0, 0);
                silhouette(cv, plain, col, r * 0.7f, 0, 0);
                break;
            case FX_ECHO: {
                Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                for (int k = 3; k >= 1; k--) {
                    p.setAlpha(k == 3 ? 50 : k == 2 ? 95 : 150);
                    cv.drawBitmap(plain, -d * k, -d * k * 0.6f, p);
                }
                break;
            }
            case FX_GLITCH: {
                silhouette(cv, plain, 0xD900E5FF, 0, -d * 0.8f, 0);
                silhouette(cv, plain, 0xD9FF2D95, 0, d * 0.8f, 0);
                break;
            }
            case FX_NEON: {
                int glow = (col >>> 24) == 0x80 && (col & 0xFFFFFF) == 0 ? mainColour(e) | 0xFF000000 : col | 0xFF000000;
                silhouette(cv, plain, (glow & 0xFFFFFF) | 0xCC000000, r * 2f, 0, 0);
                silhouette(cv, plain, (glow & 0xFFFFFF) | 0xFF000000, r * 0.8f, 0, 0);
                Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                cv.drawBitmap(plain, 0, 0, p);
                // A bright core, like a lit tube.
                silhouette(cv, plain, 0x99FFFFFF, 0, 0, 0);
                return;
            }
            case FX_OUTLINE: {
                float t = Math.max(1, width * 0.01f * s);
                int c = col | 0xFF000000;
                for (int k = 0; k < 16; k++) {
                    double a = k * Math.PI / 8;
                    silhouette(cv, plain, c, 0, (float) Math.cos(a) * t, (float) Math.sin(a) * t);
                }
                break;
            }
            default:
                break;
        }
        cv.drawBitmap(plain, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    /** The colour a part mostly is: its text or fill. */
    static int mainColour(Element e) {
        if (e.type == DRAWING) return e.ink.isEmpty() ? 0xFFFFFFFF : e.ink.get(0).color;
        if (e.type == STICKY) return e.color;
        return e.color;
    }

    /** The colour an effect starts with: a soft black shadow, or a glow in the part's own colour. */
    static int defaultEffectColour(Element e, int effect) {
        switch (effect) {
            case FX_GLOW: return (mainColour(e) & 0xFFFFFF) | 0xB3000000;
            case FX_NEON: return mainColour(e) | 0xFF000000;
            case FX_OUTLINE: return 0xFFFFFFFF;
            case FX_LIFT: return 0x80000000;
            default: return 0x80000000;
        }
    }

    // ---------------------------------------------------------------- animation

    /** How long a way in takes, in seconds. */
    static float animLength(Element e) {
        if (e.anim == AN_PATH) return 2f;
        switch (e.anim) {
            case 6: return 1.4f;
            case 8: return 0.9f;
            case 0: return 0f;
            default: return 0.6f;
        }
    }

    /**
     * When each part comes in, in seconds from the page's start: one after another, a little
     * apart; parts that wait for a tap come at their tap, or never (NaN) before it.
     */
    static float[] schedule(List<Element> els, float[] taps) {
        float[] at = new float[els.size()];
        float t = 0.15f;
        int tap = 0;
        for (int i = 0; i < els.size(); i++) {
            Element e = els.get(i);
            if (e.onClick) {
                at[i] = taps != null && tap < taps.length ? taps[tap] : Float.NaN;
                tap++;
            } else if (e.anim != 0) {
                at[i] = t;
                t += 0.14f;
            } else {
                at[i] = 0;
            }
        }
        return at;
    }

    static int clickCount(List<Element> els) {
        int n = 0;
        for (Element e : els) if (e.onClick) n++;
        return n;
    }

    /** When everything on the page is in, in seconds, counting only parts that do not wait. */
    static float settled(List<Element> els) {
        float[] at = schedule(els, null);
        float end = 0;
        for (int i = 0; i < els.size(); i++) if (!Float.isNaN(at[i])) end = Math.max(end, at[i] + animLength(els.get(i)));
        return end;
    }

    private static float ease(float p) { return 1 - (1 - p) * (1 - p) * (1 - p); }

    private static float back(float p) {
        float c = 1.7f;
        float q = p - 1;
        return 1 + (c + 1) * q * q * q + c * q * q;
    }

    private static float bounce(float p) {
        if (p < 1 / 2.75f) return 7.5625f * p * p;
        if (p < 2 / 2.75f) { p -= 1.5f / 2.75f; return 7.5625f * p * p + 0.75f; }
        if (p < 2.5f / 2.75f) { p -= 2.25f / 2.75f; return 7.5625f * p * p + 0.9375f; }
        p -= 2.625f / 2.75f;
        return 7.5625f * p * p + 0.984375f;
    }

    /** A point along a path of centres, a share p of the way. */
    static float[] along(float[] m, float p) {
        int n = m.length / 2;
        if (n == 1) return new float[] {m[0], m[1]};
        float total = 0;
        for (int i = 1; i < n; i++) total += Math.hypot(m[i * 2] - m[i * 2 - 2], m[i * 2 + 1] - m[i * 2 - 1]);
        float want = total * Math.max(0, Math.min(1, p)), done = 0;
        for (int i = 1; i < n; i++) {
            float seg = (float) Math.hypot(m[i * 2] - m[i * 2 - 2], m[i * 2 + 1] - m[i * 2 - 1]);
            if (done + seg >= want && seg > 0) {
                float f = (want - done) / seg;
                return new float[] {m[i * 2 - 2] + (m[i * 2] - m[i * 2 - 2]) * f, m[i * 2 - 1] + (m[i * 2 + 1] - m[i * 2 - 1]) * f};
            }
            done += seg;
        }
        return new float[] {m[m.length - 2], m[m.length - 1]};
    }

    /**
     * A part as it is t seconds after the page started, given when it comes in: moved, scaled,
     * turned, faded or uncovered by its way in, then its loop. Nothing before it comes in.
     */
    static void drawAnimated(Context c, Canvas cv, Element e, float width, float height, float t, float at) {
        if (Float.isNaN(at)) return;
        float len = animLength(e), local = t - at;
        if (e.anim != 0 && local < 0) return;
        float p = e.anim == 0 || len <= 0 ? 1 : Math.max(0, Math.min(1, local / len));
        RectF b = box(c, e, width, height);
        float cx = b.centerX(), cy = b.centerY();
        float alpha = 1, scale = 1, turn = 0, dx = 0, dy = 0, wipe = 1;
        float q = ease(p);
        switch (e.anim) {
            case 1: dy = (1 - q) * height * 0.06f; alpha = q; break;
            case 2: alpha = q; break;
            case 3: scale = 0.5f + 0.5f * back(p); alpha = Math.min(1, p * 2.5f); break;
            case 4: dx = -(1 - q) * width * 0.18f; alpha = q; break;
            case 5: wipe = q; break;
            case 6: dy = (1 - q) * height * 0.025f; alpha = q; break;
            case 7: turn = -(1 - q) * 120; scale = 0.4f + 0.6f * q; alpha = Math.min(1, p * 2); break;
            case 8: dy = -(1 - bounce(p)) * height * 0.12f; alpha = Math.min(1, p * 4); break;
            case AN_PATH: {
                if (e.motion != null) {
                    float[] pt = along(e.motion, q);
                    dx = pt[0] * width - cx;
                    dy = pt[1] * width - cy;
                }
                break;
            }
            default: break;
        }
        float lt = Math.max(0, local - len);
        if (p >= 1 || e.anim == 0) {
            switch (e.loop) {
                case 1: turn += (lt * 90) % 360; break;
                case 2: alpha *= 0.55f + 0.45f * (float) Math.abs(Math.cos(lt * Math.PI * 1.3)); break;
                case 3: scale *= 1 + 0.06f * (float) Math.sin(lt * 2 * Math.PI / 1.2); break;
                case 4: turn += 6 * (float) Math.sin(lt * 2 * Math.PI / 0.8); break;
                default: break;
            }
        }
        if (alpha <= 0.003f) return;
        int saved = cv.save();
        cv.translate(dx, dy);
        if (turn != 0) cv.rotate(turn, cx, cy);
        if (scale != 1) cv.scale(scale, scale, cx, cy);
        if (wipe < 1) {
            float r = (float) Math.hypot(b.width(), b.height()) / 2 + effectReach(e, width);
            cv.clipRect(cx - r, cy - r, cx - r + 2 * r * wipe, cy + r);
        }
        if (alpha < 1) {
            float r = (float) Math.hypot(b.width(), b.height()) / 2 + effectReach(e, width) + 2;
            cv.saveLayerAlpha(cx - r, cy - r, cx + r, cy + r, Math.round(alpha * 255));
        }
        drawElement(c, cv, e, width, height);
        cv.restoreToCount(saved);
    }

    /** Whether anything on the page still moves at time t: a way in, or a loop forever. */
    static boolean moving(List<Element> els, float[] at, float t) {
        for (int i = 0; i < els.size(); i++) {
            Element e = els.get(i);
            if (e.hidden || Float.isNaN(at[i])) continue;
            if (e.loop != 0) return true;
            if (e.anim != 0 && t < at[i] + animLength(e) + 0.05f) return true;
        }
        return false;
    }

    static void drawPlain(Context c, Canvas cv, Element e, float width, float height) {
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
                PhotoFrames.draw(cv, e, b, width, shadowR, shadowY);
                break;
            }
            case SHAPE: {
                drawShape(cv, e, b, width, shadowR, shadowY);
                break;
            }
            case DRAWING: drawInk(cv, e, b);
                break;
            case STICKY: drawSticky(c, cv, e, b, width, shadowR, shadowY);
                break;
            case TABLE: drawTable(cv, e, b, width);
                break;
            case CHART: drawChart(cv, e, b, width);
                break;
            case MONTH: drawMonth(c, cv, e, b, width);
                break;
            case WEEK: drawWeek(c, cv, e, b, width);
                break;
            case AGENDA: drawAgenda(c, cv, e, b, width);
                break;
            case COUNTDOWN: drawCountdown(cv, e, b, width);
                break;
            case BADGE: drawBadge(cv, e, b, width);
                break;
            case ANALOG: drawAnalog(cv, e, b, LocalTime.now(), true, 3);
                break;
            case CHECKLIST: drawChecklist(cv, e, b, width);
                break;
            case STARRED: drawStarred(c, cv, e, b, width);
                break;
            case BUTTON: drawButton(c, cv, e, b, width);
                break;
            case SPINNER:
            case DICE:
            case COIN:
            case COUNTER:
            case BUBBLES: Toys.draw(cv, e, b, width);
                break;
            case BUDS: Phone.drawBuds(c, cv, e, b, width);
                break;
            case MUSIC: Phone.drawMusic(c, cv, e, b, width);
                break;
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

    // ---------------------------------------------------------------- drawings, notes, tables, charts

    static Paint inkPaint(Ink k, float boxW, int opacity) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        float w = Math.max(1, k.width * boxW);
        int col = k.color;
        switch (k.brush) {
            case 1:
                p.setStrokeCap(Paint.Cap.SQUARE);
                col = (col & 0xFFFFFF) | (Math.round(((col >>> 24) & 0xFF) * 0.9f) << 24);
                break;
            case 2:
                p.setStrokeCap(Paint.Cap.BUTT);
                col = (col & 0xFFFFFF) | 0x66000000;
                break;
            default:
                p.setStrokeCap(Paint.Cap.ROUND);
                break;
        }
        p.setStrokeWidth(w);
        p.setColor(withOpacity(col, opacity));
        return p;
    }

    /** A stroke through its points, smoothed. */
    static Path inkPath(float[] pts, float left, float top, float w, float h) {
        Path path = new Path();
        int n = pts.length / 2;
        if (n == 0) return path;
        float x0 = left + pts[0] * w, y0 = top + pts[1] * h;
        path.moveTo(x0, y0);
        if (n == 1) {
            path.lineTo(x0 + 0.01f, y0);
            return path;
        }
        for (int i = 1; i < n; i++) {
            float x = left + pts[i * 2] * w, y = top + pts[i * 2 + 1] * h;
            float px = left + pts[i * 2 - 2] * w, py = top + pts[i * 2 - 1] * h;
            if (i == n - 1) path.lineTo(x, y);
            else path.quadTo(px, py, (px + x) / 2, (py + y) / 2);
        }
        return path;
    }

    static void drawInk(Canvas cv, Element e, RectF b) {
        // Highlighter under pen, so writing over it stays clear.
        for (int pass = 0; pass < 2; pass++) {
            for (Ink k : e.ink) {
                if ((k.brush == 2) != (pass == 0)) continue;
                cv.drawPath(inkPath(k.pts, b.left, b.top, b.width(), b.height()), inkPaint(k, b.width(), e.opacity));
            }
        }
    }

    /**
     * Puts strokes into a drawing and fits its box round them. Points come in units of the
     * design's width, from its top left; widths in the same units.
     */
    static void fitInk(Element e, List<float[]> strokes, List<Ink> looks, float aspect) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int s = 0; s < strokes.size(); s++) {
            float[] pts = strokes.get(s);
            float r = looks.get(s).width / 2;
            for (int i = 0; i + 1 < pts.length; i += 2) {
                minX = Math.min(minX, pts[i] - r);
                maxX = Math.max(maxX, pts[i] + r);
                minY = Math.min(minY, pts[i + 1] - r);
                maxY = Math.max(maxY, pts[i + 1] + r);
            }
        }
        float w = Math.max(0.005f, maxX - minX), h = Math.max(0.005f, maxY - minY);
        e.ink.clear();
        for (int s = 0; s < strokes.size(); s++) {
            float[] pts = strokes.get(s);
            Ink k = new Ink();
            k.color = looks.get(s).color;
            k.brush = looks.get(s).brush;
            k.width = looks.get(s).width / w;
            k.pts = new float[pts.length];
            for (int i = 0; i + 1 < pts.length; i += 2) {
                k.pts[i] = (pts[i] - minX) / w;
                k.pts[i + 1] = (pts[i + 1] - minY) / h;
            }
            e.ink.add(k);
        }
        e.w = w;
        e.h = h;
        e.x = minX + w / 2;
        e.y = (minY + h / 2) / Math.max(0.0001f, aspect);
    }

    /** A drawing's strokes in units of the design's width, from its top left, and their looks. */
    static void inkOut(Element e, float aspect, List<float[]> strokes, List<Ink> looks) {
        float left = e.x - e.w / 2, top = e.y * aspect - e.h / 2;
        for (Ink k : e.ink) {
            float[] pts = new float[k.pts.length];
            for (int i = 0; i + 1 < pts.length; i += 2) {
                pts[i] = left + k.pts[i] * e.w;
                pts[i + 1] = top + k.pts[i + 1] * e.h;
            }
            Ink look = new Ink();
            look.color = k.color;
            look.brush = k.brush;
            look.width = k.width * e.w;
            strokes.add(pts);
            looks.add(look);
        }
    }

    static StaticLayout boxLayout(Element e, String s, float width, int boxW, int colour) {
        TextPaint p = textPaint(e, width);
        p.setColor(withOpacity(colour, e.opacity));
        Layout.Alignment a = e.align == 0 ? Layout.Alignment.ALIGN_NORMAL : e.align == 2 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_CENTER;
        String t = styled(s, e);
        return StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(1, boxW)).setAlignment(a).setIncludePad(true)
                .setLineSpacing(0, e.line).setMaxLines(30).setEllipsize(android.text.TextUtils.TruncateAt.END).build();
    }

    /** A square of paper with a turned-up corner, and words on it. */
    static void drawSticky(Context c, Canvas cv, Element e, RectF b, float width, float shadowR, float shadowY) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float fold = Math.min(b.width(), b.height()) * 0.14f;
        Path paper = new Path();
        paper.moveTo(b.left, b.top);
        paper.lineTo(b.right, b.top);
        paper.lineTo(b.right, b.bottom - fold);
        paper.lineTo(b.right - fold, b.bottom);
        paper.lineTo(b.left, b.bottom);
        paper.close();
        p.setColor(withOpacity(e.color, e.opacity));
        p.setShader(gradient(e, b, e.color));
        p.setShadowLayer(shadowR * (e.shadow ? 1.6f : 0.8f), 0, shadowY * (e.shadow ? 2 : 1), 0x55000000);
        cv.drawPath(paper, p);
        p.clearShadowLayer();
        p.setShader(null);
        Path corner = new Path();
        corner.moveTo(b.right, b.bottom - fold);
        corner.lineTo(b.right - fold, b.bottom - fold);
        corner.lineTo(b.right - fold, b.bottom);
        corner.close();
        p.setColor(withOpacity(darker(e.color, 0.82f), e.opacity));
        cv.drawPath(corner, p);
        float pad = b.width() * 0.1f;
        StaticLayout l = boxLayout(e, e.text, width, Math.round(b.width() - pad * 2), e.stroke);
        cv.save();
        cv.clipRect(b);
        cv.translate(b.left + pad, b.top + Math.max(pad, (b.height() - l.getHeight()) / 2));
        l.draw(cv);
        cv.restore();
    }

    static int darker(int c, float by) {
        int r = Math.round(((c >> 16) & 0xFF) * by), g = Math.round(((c >> 8) & 0xFF) * by), bl = Math.round((c & 0xFF) * by);
        return (c & 0xFF000000) | (r << 16) | (g << 8) | bl;
    }

    /** A table's cells: rows split by new lines, cells by tabs. */
    static String[][] cells(String text) {
        String[] rows = (text == null || text.isEmpty() ? "" : text).split("\n", -1);
        int cols = 1;
        String[][] out = new String[rows.length][];
        for (int r = 0; r < rows.length; r++) {
            out[r] = rows[r].split("\t", -1);
            cols = Math.max(cols, out[r].length);
        }
        for (int r = 0; r < rows.length; r++) {
            if (out[r].length < cols) {
                String[] full = new String[cols];
                for (int k = 0; k < cols; k++) full[k] = k < out[r].length ? out[r][k] : "";
                out[r] = full;
            }
        }
        return out;
    }

    static String joinCells(String[][] cells) {
        StringBuilder b = new StringBuilder();
        for (int r = 0; r < cells.length; r++) {
            if (r > 0) b.append('\n');
            for (int k = 0; k < cells[r].length; k++) {
                if (k > 0) b.append('\t');
                b.append(cells[r][k].replace('\n', ' ').replace('\t', ' '));
            }
        }
        return b.toString();
    }

    /** A table: the first row in the header colour when it is bold, lines between the cells. */
    static void drawTable(Canvas cv, Element e, RectF b, float width) {
        String[][] cells = cells(e.text);
        int rows = cells.length, cols = cells[0].length;
        float cw = b.width() / cols, rh = b.height() / rows;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (e.bold && (e.fill >>> 24) > 0) {
            p.setColor(withOpacity(e.fill, e.opacity));
            cv.drawRect(b.left, b.top, b.right, b.top + rh, p);
        }
        TextPaint t = textPaint(e, width);
        float pad = Math.min(cw, rh) * 0.12f;
        for (int r = 0; r < rows; r++) {
            for (int k = 0; k < cols; k++) {
                TextPaint tp = new TextPaint(t);
                boolean head = r == 0 && e.bold;
                tp.setTypeface(Typeface.create(FAMILIES[e.font], (head ? Typeface.BOLD : 0) | (e.italic ? Typeface.ITALIC : 0)));
                tp.setFakeBoldText(head && !tp.getTypeface().isBold());
                tp.setColor(withOpacity(head && (e.fill >>> 24) > 0 && luminance(e.fill) < 0.45f ? 0xFFFFFFFF : e.color, e.opacity));
                String s = android.text.TextUtils.ellipsize(cells[r][k], tp, Math.max(1, cw - pad * 2), android.text.TextUtils.TruncateAt.END).toString();
                float tw = tp.measureText(s);
                float x = e.align == 0 ? b.left + k * cw + pad : e.align == 2 ? b.left + (k + 1) * cw - pad - tw : b.left + k * cw + (cw - tw) / 2;
                Paint.FontMetrics fm = tp.getFontMetrics();
                float y = b.top + r * rh + rh / 2 - (fm.ascent + fm.descent) / 2;
                cv.drawText(s, x, y, tp);
            }
        }
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Math.max(1, e.strokeW * width * 0.5f));
        line.setColor(withOpacity(e.stroke, e.opacity));
        cv.drawRect(b, line);
        for (int r = 1; r < rows; r++) cv.drawLine(b.left, b.top + r * rh, b.right, b.top + r * rh, line);
        for (int k = 1; k < cols; k++) cv.drawLine(b.left + k * cw, b.top, b.left + k * cw, b.bottom, line);
    }

    static float luminance(int c) {
        return (0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF)) / 255f;
    }

    /** A chart's numbers: one "label, number" a line; a colon or a tab works too. */
    static ArrayList<Object[]> chartData(String text) {
        ArrayList<Object[]> out = new ArrayList<>();
        for (String line : (text == null ? "" : text).split("\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            int at = Math.max(l.lastIndexOf(','), Math.max(l.lastIndexOf(':'), l.lastIndexOf('\t')));
            String label = at > 0 ? l.substring(0, at).trim() : "";
            String num = at >= 0 ? l.substring(at + 1).trim() : l;
            try {
                out.add(new Object[] {label, Math.max(0f, Float.parseFloat(num.replace("%", "")))});
            } catch (NumberFormatException ignored) {
                // Not a number: left out.
            }
        }
        return out;
    }

    /** The first colour is the chart's own; the rest follow from the palette, leaving out that one. */
    static int chartColour(Element e, int i) {
        if (i == 0) return e.fill;
        int[] rest = new int[CHART_COLOURS.length];
        int n = 0;
        for (int c : CHART_COLOURS) if ((c & 0xFFFFFF) != (e.fill & 0xFFFFFF)) rest[n++] = c;
        return rest[(i - 1) % n];
    }

    static String num(float v) {
        return v == Math.round(v) ? String.valueOf(Math.round(v)) : String.format(Locale.getDefault(), "%.1f", v);
    }

    /** Columns, bars, a line, a pie or a donut, with labels in the text colour. */
    static void drawChart(Canvas cv, Element e, RectF b, float width) {
        ArrayList<Object[]> data = chartData(e.text);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextPaint t = textPaint(e, width);
        t.setColor(withOpacity(e.color, e.opacity));
        float ts = t.getTextSize();
        if (data.isEmpty()) {
            t.setTextAlign(Paint.Align.CENTER);
            cv.drawText("Add numbers to the chart", b.centerX(), b.centerY(), t);
            return;
        }
        float max = 0, sum = 0;
        for (Object[] d : data) {
            max = Math.max(max, (Float) d[1]);
            sum += (Float) d[1];
        }
        if (max <= 0) max = 1;
        int n = data.size();
        switch (e.format) {
            case 3:
            case 4: {
                float legendW = e.labels ? b.width() * 0.38f : 0;
                float d = Math.min(b.width() - legendW, b.height()) * 0.94f;
                RectF o = new RectF(b.left + (b.width() - legendW - d) / 2, b.centerY() - d / 2, b.left + (b.width() - legendW + d) / 2, b.centerY() + d / 2);
                float a = -90;
                boolean ring = e.format == 4;
                if (ring) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(d * 0.22f);
                    o.inset(d * 0.11f, d * 0.11f);
                }
                for (int i = 0; i < n; i++) {
                    float sweep = sum <= 0 ? 360f / n : 360f * (Float) data.get(i)[1] / sum;
                    p.setColor(withOpacity(chartColour(e, i), e.opacity));
                    cv.drawArc(o, a, sweep, !ring, p);
                    a += sweep;
                }
                p.setStyle(Paint.Style.FILL);
                if (e.labels) {
                    float y = b.centerY() - n * ts * 1.5f / 2 + ts;
                    float lx = b.right - legendW + ts * 0.4f;
                    for (int i = 0; i < n; i++) {
                        p.setColor(withOpacity(chartColour(e, i), e.opacity));
                        cv.drawCircle(lx + ts * 0.35f, y - ts * 0.35f, ts * 0.35f, p);
                        String s = android.text.TextUtils.ellipsize(data.get(i)[0] + "  " + num((Float) data.get(i)[1]), t, Math.max(1, legendW - ts * 1.4f), android.text.TextUtils.TruncateAt.END).toString();
                        cv.drawText(s, lx + ts, y, t);
                        y += ts * 1.5f;
                    }
                }
                break;
            }
            case 1: {
                float labelW = e.labels ? b.width() * 0.3f : 0;
                float row = b.height() / n, bar = row * 0.66f;
                for (int i = 0; i < n; i++) {
                    float v = (Float) data.get(i)[1];
                    float y = b.top + i * row + (row - bar) / 2;
                    float len = (b.width() - labelW - (e.labels ? ts * 2.4f : 0)) * v / max;
                    p.setColor(withOpacity(chartColour(e, i), e.opacity));
                    float r = bar * 0.18f;
                    cv.drawRoundRect(b.left + labelW, y, b.left + labelW + Math.max(r * 2, len), y + bar, r, r, p);
                    if (e.labels) {
                        Paint.FontMetrics fm = t.getFontMetrics();
                        float cy = y + bar / 2 - (fm.ascent + fm.descent) / 2;
                        String lab = android.text.TextUtils.ellipsize((String) data.get(i)[0], t, Math.max(1, labelW - ts * 0.4f), android.text.TextUtils.TruncateAt.END).toString();
                        cv.drawText(lab, b.left, cy, t);
                        cv.drawText(num(v), b.left + labelW + len + ts * 0.3f, cy, t);
                    }
                }
                break;
            }
            default: {
                float bottomRoom = e.labels ? ts * 1.6f : 0, topRoom = e.labels ? ts * 1.4f : 0;
                float plotH = b.height() - bottomRoom - topRoom, base = b.bottom - bottomRoom;
                float col = b.width() / n;
                Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
                axis.setColor(withOpacity((e.color & 0xFFFFFF) | 0x55000000, e.opacity));
                axis.setStrokeWidth(Math.max(1, width * 0.002f));
                cv.drawLine(b.left, base, b.right, base, axis);
                t.setTextAlign(Paint.Align.CENTER);
                Path line = new Path();
                for (int i = 0; i < n; i++) {
                    float v = (Float) data.get(i)[1];
                    float h = plotH * v / max, cx = b.left + col * i + col / 2;
                    if (e.format == 2) {
                        if (i == 0) line.moveTo(cx, base - h);
                        else line.lineTo(cx, base - h);
                    } else {
                        float bw = col * 0.62f, r = bw * 0.14f;
                        p.setColor(withOpacity(chartColour(e, i), e.opacity));
                        cv.drawRoundRect(cx - bw / 2, base - h, cx + bw / 2, base + 0.5f, r, r, p);
                    }
                    if (e.labels) {
                        String lab = android.text.TextUtils.ellipsize((String) data.get(i)[0], t, Math.max(1, col * 0.96f), android.text.TextUtils.TruncateAt.END).toString();
                        cv.drawText(lab, cx, b.bottom - ts * 0.3f, t);
                        cv.drawText(num(v), cx, base - h - ts * 0.35f, t);
                    }
                }
                if (e.format == 2) {
                    Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    lp.setStyle(Paint.Style.STROKE);
                    lp.setStrokeWidth(Math.max(2, width * 0.008f));
                    lp.setStrokeJoin(Paint.Join.ROUND);
                    lp.setStrokeCap(Paint.Cap.ROUND);
                    lp.setColor(withOpacity(e.fill, e.opacity));
                    cv.drawPath(line, lp);
                    p.setColor(withOpacity(e.fill, e.opacity));
                    for (int i = 0; i < n; i++) {
                        float v = (Float) data.get(i)[1];
                        cv.drawCircle(b.left + col * i + col / 2, base - plotH * v / max, Math.max(3, width * 0.01f), p);
                    }
                }
                break;
            }
        }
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
            p.setShader(gradient(e, b, e.color));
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

    // ---------------------------------------------------------------- project folders

    private static android.content.SharedPreferences folderPrefs(Context c) {
        return c.getSharedPreferences("craft", Context.MODE_PRIVATE);
    }

    /** Folders, in the order made; with any a design names that the list lost. */
    static List<String> folders(Context c) {
        ArrayList<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(folderPrefs(c).getString("folders", "[]"));
            for (int i = 0; i < a.length(); i++) if (!out.contains(a.getString(i))) out.add(a.getString(i));
        } catch (Exception ignored) {
            // A broken list starts again.
        }
        for (WidgetDesign d : all(c)) if (!d.folder.isEmpty() && !out.contains(d.folder)) out.add(d.folder);
        return out;
    }

    private static void keepFolders(Context c, List<String> names) {
        folderPrefs(c).edit().putString("folders", new JSONArray(names).toString()).apply();
    }

    /** Makes a folder; false if the name is empty or taken. */
    static boolean addFolder(Context c, String name) {
        String n = name == null ? "" : name.trim();
        List<String> all = folders(c);
        if (n.isEmpty() || all.contains(n)) return false;
        all.add(n);
        keepFolders(c, all);
        return true;
    }

    static void renameFolder(Context c, String from, String to) {
        String n = to == null ? "" : to.trim();
        List<String> all = folders(c);
        if (n.isEmpty() || all.contains(n) || !all.contains(from)) return;
        all.set(all.indexOf(from), n);
        keepFolders(c, all);
        for (WidgetDesign d : all(c)) if (d.folder.equals(from)) {
            d.folder = n;
            d.saveQuietly(c);
        }
    }

    /** Deletes a folder; its designs are kept, with no folder. */
    static void deleteFolder(Context c, String name) {
        List<String> all = folders(c);
        all.remove(name);
        keepFolders(c, all);
        for (WidgetDesign d : all(c)) if (d.folder.equals(name)) {
            d.folder = "";
            d.saveQuietly(c);
        }
    }

    /** Saves without counting as a change, so the order of designs stays. */
    void saveQuietly(Context c) {
        File f = new File(dir(c), id + ".json");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(toJson().getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            Ui.warn("Design not saved", e);
        }
    }

    // ---------------------------------------------------------------- ready-made pages

    static final String[] PAGE_TEMPLATES = {"Event poster", "Birthday card", "Weekly planner", "Quote post", "Story", "Report slide"};

    private static Element words(String s, float x, float y, float w, float size, int font, int colour, int align) {
        Element e = new Element(TEXT);
        e.text = s;
        e.x = x;
        e.y = y;
        e.w = w;
        e.size = size;
        e.font = font;
        e.color = colour;
        e.align = align;
        return e;
    }

    private static Element shape(int kind, float x, float y, float w, float h, int colour) {
        Element e = new Element(SHAPE);
        e.shape = kind;
        e.x = x;
        e.y = y;
        e.w = w;
        e.h = h;
        e.color = colour;
        return e;
    }

    /** A ready-made page design: the size of its kind, with words, shapes and pictures to change. */
    static WidgetDesign pageTemplate(Context c, int which) {
        WidgetDesign d;
        switch (which) {
            case 0: {
                d = page(PAPER_PX[1][0], PAPER_PX[1][1], 2);
                d.style.color = 0xFF1D2A44;
                Element sun = shape(BURST, 0.78f, 0.17f, 0.36f, 0.36f, 0xFFE3A857);
                sun.sides = 16;
                sun.angle = 8;
                d.elements.add(sun);
                Element when = words("SAT\n14 JUNE", 0.78f, 0.17f, 0.3f, 0.042f, 2, 0xFF1D2A44, 1);
                when.angle = 8;
                d.elements.add(when);
                Element head = words("Summer\nfair", 0.42f, 0.42f, 0.78f, 0.16f, 2, 0xFFFFFFFF, 0);
                head.line = 0.9f;
                d.elements.add(head);
                Element line = shape(LINE, 0.3f, 0.6f, 0.52f, 0.008f, 0xFFE3A857);
                d.elements.add(line);
                Element more = words("Music · food · games\nOn the green, from noon\nEveryone welcome", 0.42f, 0.7f, 0.76f, 0.04f, 0, 0xD9FFFFFF, 0);
                more.line = 1.3f;
                d.elements.add(more);
                Element tag = shape(PILL, 0.3f, 0.88f, 0.48f, 0.09f, 0xFFD0603F);
                d.elements.add(tag);
                d.elements.add(words("Free entry", 0.3f, 0.88f, 0.44f, 0.04f, 2, 0xFFFFFFFF, 1));
                break;
            }
            case 1: {
                d = page(PAPER_PX[9][0], PAPER_PX[9][1], 1);
                d.style.color = 0xFFF8DDE3;
                d.style.texture = WidgetStyle.DOTS;
                Element ring = shape(CIRCLE, 0.5f, 0.42f, 0.74f, 0.74f, 0xFFFFFFFF);
                d.elements.add(ring);
                Element hb = words("Happy\nbirthday!", 0.5f, 0.42f, 0.7f, 0.13f, 6, 0xFFB03A5B, 1);
                hb.line = 0.95f;
                d.elements.add(hb);
                d.elements.add(words("Wishing you a wonderful year ahead", 0.5f, 0.82f, 0.8f, 0.05f, 4, 0xFF6A3848, 1));
                String[][] picks = {{"balloon", "0.18", "0.14", "0.24", "-12"}, {"party popper", "0.84", "0.66", "0.22", "10"}, {"birthday cake", "0.2", "0.66", "0.2", "-6"}};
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
            case 2: {
                d = page(PAPER_PX[1][1], PAPER_PX[1][0], 2);
                d.style.color = 0xFFF6F1EA;
                d.style.texture = WidgetStyle.PAPER;
                d.elements.add(words("This week", 0.06f + 0.3f, 0.1f, 0.6f, 0.05f, 2, 0xFF22170F, 0));
                Element t = new Element(TABLE);
                t.text = "Mon\tTue\tWed\tThu\tFri\tSat\tSun\n\t\t\t\t\t\t\n\t\t\t\t\t\t\n\t\t\t\t\t\t\n\t\t\t\t\t\t";
                t.x = 0.39f;
                t.y = 0.58f;
                t.w = 0.7f;
                t.h = 0.5f;
                t.size = 0.016f;
                t.bold = true;
                t.fill = 0xFF4F8A8B;
                t.color = 0xFF22170F;
                t.stroke = 0x6622170F;
                t.strokeW = 0.003f;
                d.elements.add(t);
                Element todo = new Element(STICKY);
                todo.text = "To do\n\n·\n·\n·";
                todo.x = 0.88f;
                todo.y = 0.55f;
                todo.w = 0.18f;
                todo.h = 0.24f;
                todo.size = 0.018f;
                todo.font = 6;
                todo.align = 0;
                todo.color = 0xFFFFE58A;
                todo.stroke = 0xFF3A2A12;
                todo.angle = 3;
                d.elements.add(todo);
                break;
            }
            case 3: {
                d = page(PAPER_PX[6][0], PAPER_PX[6][1], 0);
                d.style.color = 0xFF22170F;
                d.elements.add(words("“", 0.2f, 0.2f, 0.3f, 0.3f, 4, 0xFFE3A857, 0));
                Element q = words("Small steps every day add up to big things.", 0.5f, 0.5f, 0.78f, 0.075f, 4, 0xFFF6ECDF, 0);
                q.line = 1.15f;
                d.elements.add(q);
                d.elements.add(shape(LINE, 0.2f, 0.74f, 0.18f, 0.006f, 0xFFE3A857));
                d.elements.add(words("YOUR NAME", 0.5f, 0.8f, 0.78f, 0.032f, 0, 0xB3F6ECDF, 0));
                d.elements.get(d.elements.size() - 1).letter = 0.2f;
                break;
            }
            case 4: {
                d = page(PAPER_PX[7][0], PAPER_PX[7][1], 0);
                d.style.color = 0xFFE9DCC6;
                d.style.texture = WidgetStyle.LINEN;
                Element ph = new Element(PHOTO);
                ph.x = 0.5f;
                ph.y = 0.38f;
                ph.w = 0.84f;
                ph.h = 1.0f;
                ph.shadow = true;
                d.elements.add(ph);
                d.elements.add(words("Weekend away", 0.5f, 0.75f, 0.84f, 0.1f, 6, 0xFF2B2118, 1));
                d.elements.add(words("Tap the photo frame, then Replace, to put your own picture in.", 0.5f, 0.84f, 0.8f, 0.04f, 0, 0xB32B2118, 1));
                break;
            }
            default: {
                d = page(PAPER_PX[5][0], PAPER_PX[5][1], 0);
                d.style.color = 0xFFFFFFFF;
                d.elements.add(shape(SQUARE, 0.02f, 0.5f, 0.04f, 0.5625f, 0xFF4F8A8B));
                d.elements.add(words("How the year went", 0.3f, 0.14f, 0.5f, 0.04f, 2, 0xFF22170F, 0));
                Element t = words("Sales grew every quarter\nSpring was the best season\nNew shop opened in May", 0.27f, 0.55f, 0.42f, 0.02f, 0, 0xFF3A2A1E, 0);
                t.list = 1;
                t.line = 1.6f;
                d.elements.add(t);
                Element ch = new Element(CHART);
                ch.text = "Q1, 12\nQ2, 18\nQ3, 26\nQ4, 31";
                ch.x = 0.72f;
                ch.y = 0.55f;
                ch.w = 0.44f;
                ch.h = 0.36f;
                ch.size = 0.016f;
                ch.color = 0xFF3A2A1E;
                ch.fill = 0xFF4F8A8B;
                d.elements.add(ch);
                break;
            }
        }
        d.name = PAGE_TEMPLATES[which];
        return d;
    }

    // ---------------------------------------------------------------- ready-made starts

    static final String[] TEMPLATES = {"Blank", "Clock and date", "Today", "Photo frame", "Quote", "Sticker board",
            "Month calendar", "Week ahead", "Analog clock", "Countdown", "Quick buttons",
            "Slim clock", "Slim counter", "Slim next event", "Fidget spinner", "Bubble wrap", "Dice and coin",
            "Now playing", "Earbuds battery", "Glass clock"};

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
            case 6: {
                d.sizeKind = 0;
                d.style.color = 0xFFFFFBF4;
                d.style.texture = WidgetStyle.PAPER;
                d.style.effects = WidgetStyle.SHADOW;
                Element m = new Element(MONTH);
                m.x = 0.5f; m.y = 0.5f; m.w = 0.88f; m.h = 0.86f; m.size = 0.06f; m.color = 0xFF2B2118; m.fill = 0xFFD9573B; m.action = 2;
                d.elements.add(m);
                break;
            }
            case 7: {
                d.sizeKind = 3;
                d.style.color = 0xFF1D2A44;
                d.style.opacity = 85;
                d.style.texture = WidgetStyle.FROSTED;
                d.style.effects = WidgetStyle.GRADIENT;
                Element hi = new Element(DATE);
                hi.x = 0.5f; hi.y = 0.07f; hi.w = 0.88f; hi.size = 0.075f; hi.align = 0; hi.format = 1; hi.font = 2; hi.action = 2;
                Element wk = new Element(WEEK);
                wk.x = 0.5f; wk.y = 0.21f; wk.w = 0.9f; wk.h = 0.14f; wk.size = 0.06f; wk.color = 0xFFFFFFFF; wk.fill = Theme.accent; wk.action = 2;
                Element ag = new Element(AGENDA);
                ag.x = 0.5f; ag.y = 0.6f; ag.w = 0.86f; ag.h = 1.1f; ag.size = 0.058f; ag.color = 0xFFFFFFFF; ag.fill = Theme.accent; ag.action = 2;
                Element add = new Element(BUTTON);
                add.x = 0.84f; add.y = 0.93f; add.w = 0.16f; add.h = 0.16f; add.format = 1; add.fill = Theme.accent; add.action = 3; add.size = 0.05f;
                d.elements.add(hi);
                d.elements.add(wk);
                d.elements.add(ag);
                d.elements.add(add);
                break;
            }
            case 8: {
                d.sizeKind = 0;
                d.style.color = 0xFF101010;
                d.style.opacity = 0;
                Element a8 = new Element(ANALOG);
                a8.x = 0.5f; a8.y = 0.5f; a8.w = 0.92f; a8.h = 0.92f; a8.color = 0xFF2B2118; a8.fill = 0xFFFFFBF4; a8.stroke = 0xFFD9573B;
                a8.format = 1; a8.action = 1;
                d.elements.add(a8);
                break;
            }
            case 9: {
                d.sizeKind = 1;
                d.style.color = 0xFFF4A3B5;
                d.style.texture = WidgetStyle.DOTS;
                d.style.effects = WidgetStyle.GRADIENT | WidgetStyle.SHEEN;
                Element cd = new Element(COUNTDOWN);
                cd.x = 0.5f; cd.y = 0.5f; cd.w = 0.84f; cd.h = 0.42f; cd.size = 0.07f; cd.color = 0xFFFFFFFF; cd.fill = 0xFF5A1F33;
                cd.text = "the holiday"; cd.ref = LocalDate.now().plusDays(30).toString(); cd.font = 2;
                d.elements.add(cd);
                break;
            }
            case 10: {
                d.sizeKind = 1;
                d.style.color = 0xFF101010;
                d.style.opacity = 70;
                d.style.texture = WidgetStyle.FROSTED;
                d.style.effects = WidgetStyle.SHEEN;
                int[] acts = {3, 5, 9, 8};
                for (int i = 0; i < acts.length; i++) {
                    Element b = new Element(BUTTON);
                    b.format = 1; b.action = acts[i]; b.fill = i == 0 ? Theme.accent : 0x33FFFFFF; b.color = 0xFFFFFFFF;
                    b.x = 0.14f + i * 0.24f; b.y = 0.5f; b.w = 0.2f; b.h = 0.4f; b.size = 0.05f;
                    d.elements.add(b);
                }
                break;
            }
            case 11: {
                // One row: the time, then the date.
                d.sizeKind = 2;
                d.style.color = 0xFF101010;
                d.style.opacity = 70;
                d.style.texture = WidgetStyle.FROSTED;
                Element clock = new Element(CLOCK);
                clock.x = 0.24f; clock.y = 0.5f; clock.w = 0.4f; clock.size = 0.11f; clock.font = 1; clock.action = 1;
                Element date = new Element(DATE);
                date.x = 0.7f; date.y = 0.5f; date.w = 0.52f; date.size = 0.045f; date.format = 1; date.align = 0; date.color = Theme.accent; date.action = 2;
                d.elements.add(clock);
                d.elements.add(date);
                break;
            }
            case 12: {
                d.sizeKind = 2;
                d.style.color = 0xFF1D2A44;
                d.style.opacity = 85;
                Element n = new Element(COUNTER);
                n.x = 0.5f; n.y = 0.5f; n.w = 0.9f; n.h = 0.2f; n.size = 0.05f; n.fill = 0xFF5AA8E8; n.color = 0xFFFFFFFF;
                n.text = "Glasses of water"; n.days = 8;
                d.elements.add(n);
                break;
            }
            case 13: {
                d.sizeKind = 2;
                d.style.color = 0xFF2B2118;
                d.style.opacity = 80;
                d.style.texture = WidgetStyle.FROSTED;
                Element bar = new Element(SHAPE);
                bar.shape = 2; bar.x = 0.05f; bar.y = 0.5f; bar.w = 0.012f; bar.h = 0.14f; bar.color = Theme.accent;
                Element ev = new Element(EVENT);
                ev.x = 0.52f; ev.y = 0.5f; ev.w = 0.86f; ev.size = 0.05f; ev.align = 0; ev.action = 2;
                d.elements.add(bar);
                d.elements.add(ev);
                break;
            }
            case 14: {
                d.sizeKind = 0;
                d.style.color = 0xFF101010;
                d.style.opacity = 0;
                Element sp = new Element(SPINNER);
                sp.x = 0.5f; sp.y = 0.5f; sp.w = 0.9f; sp.h = 0.9f; sp.fill = Theme.accent; sp.color = 0xFFD9D4CC; sp.stroke = 0xFF2B2118;
                d.elements.add(sp);
                break;
            }
            case 15: {
                d.sizeKind = 1;
                d.style.color = 0xFF101010;
                d.style.opacity = 40;
                d.style.texture = WidgetStyle.FROSTED;
                Element bw = new Element(BUBBLES);
                bw.x = 0.5f; bw.y = 0.5f; bw.w = 0.92f; bw.h = 0.44f; bw.format = 1; bw.fill = 0xFFBFE3F7;
                d.elements.add(bw);
                break;
            }
            case 16: {
                d.sizeKind = 1;
                d.style.color = 0xFF2E5E3A;
                d.style.opacity = 90;
                d.style.texture = WidgetStyle.FROSTED;
                Element die = new Element(DICE);
                die.x = 0.28f; die.y = 0.5f; die.w = 0.38f; die.h = 0.38f; die.fill = 0xFFFFFDF8; die.color = 0xFF2B2118; die.stroke = 0xFFE8534A; die.state = 5;
                Element coin = new Element(COIN);
                coin.x = 0.72f; coin.y = 0.5f; coin.w = 0.36f; coin.h = 0.36f; coin.fill = 0xFFE3A857;
                d.elements.add(die);
                d.elements.add(coin);
                break;
            }
            case 17: {
                d.sizeKind = 1;
                d.style.color = 0xFF101010;
                d.style.opacity = 75;
                d.style.texture = WidgetStyle.FROSTED;
                d.style.effects = WidgetStyle.SHEEN;
                Element m = new Element(MUSIC);
                m.x = 0.5f; m.y = 0.5f; m.w = 0.88f; m.h = 0.38f; m.size = 0.055f; m.fill = Theme.accent; m.color = 0xFFFFFFFF;
                d.elements.add(m);
                break;
            }
            case 18: {
                d.sizeKind = 2;
                d.style.color = 0xFF101010;
                d.style.opacity = 75;
                d.style.texture = WidgetStyle.FROSTED;
                Element b = new Element(BUDS);
                b.x = 0.5f; b.y = 0.5f; b.w = 0.9f; b.h = 0.2f; b.size = 0.05f; b.fill = 0xFF5FB85A; b.color = 0xFFFFFFFF; b.action = 12;
                d.elements.add(b);
                break;
            }
            case 19: {
                // Clear glass over the home screen, as phones' own folders are.
                d.sizeKind = 1;
                d.style.color = 0xFFDDE6F5;
                d.style.opacity = 22;
                d.style.texture = WidgetStyle.SMOOTH;
                d.style.effects = WidgetStyle.LIQUID;
                d.style.ink = WidgetStyle.INK_LIGHT;
                Element clock = new Element(CLOCK);
                clock.x = 0.5f; clock.y = 0.42f; clock.w = 0.9f; clock.size = 0.2f; clock.font = 1; clock.action = 1; clock.color = 0xFFFFFFFF;
                Element date = new Element(DATE);
                date.x = 0.5f; date.y = 0.78f; date.w = 0.9f; date.size = 0.055f; date.format = 4; date.color = 0xE6FFFFFF; date.action = 2;
                d.elements.add(clock);
                d.elements.add(date);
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
