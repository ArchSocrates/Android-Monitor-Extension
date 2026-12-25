package app.voyager;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/**
 * Your own look: an accent colour, the planet behind every screen, how the tool cards are
 * coloured, and the name Home greets you by. Read once when a screen starts (by Ui.init) and
 * kept in Ui's colours, so every screen follows it.
 */
final class Theme {
    private Theme() { }

    static final String[] ACCENT_NAMES = {"Ochre", "Coral", "Rose", "Lavender", "Sky", "Teal", "Lime", "Gold", "Ivory", "Ruby", "Mint", "Peach"};
    static final int[] ACCENTS = {0xFFE3A857, 0xFFF08A5D, 0xFFEE8FB0, 0xFFB59CF2, 0xFF72B8F2, 0xFF4CC3B0,
            0xFFADD35E, 0xFFF4CB4F, 0xFFEFE4D2, 0xFFE0566B, 0xFF7FDDB2, 0xFFF6B48C};

    /** The planet behind the screens. */
    static final String[] PLANETS = {"Jupiter", "Neptune", "Earth", "Mars", "Saturn", "Midnight"};
    static final String[] PLANET_ABOUT = {"Warm bands, the Great Red Spot", "Deep blue and cold light",
            "Ocean blue and green land", "Rust and dust", "Pale gold with rings", "Plain dark, no planet"};

    /** How Home colours the tool cards. */
    static final String[] CARDS = {"Planet colours", "Your accent", "Clear glass"};

    static final int JUPITER = 0, NEPTUNE = 1, EARTH = 2, MARS = 3, SATURN = 4, MIDNIGHT = 5;
    static final int CARDS_PLANET = 0, CARDS_ACCENT = 1, CARDS_GLASS = 2;

    static int accent = ACCENTS[0], planet = JUPITER, cards = CARDS_PLANET;
    static String name = "";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("theme", Context.MODE_PRIVATE); }

    /** Reads the saved look and hands its colours to Ui. */
    static void load(Context c) {
        SharedPreferences p = prefs(c);
        accent = p.getInt("accent", ACCENTS[0]);
        planet = Math.max(0, Math.min(PLANETS.length - 1, p.getInt("planet", JUPITER)));
        cards = Math.max(0, Math.min(CARDS.length - 1, p.getInt("cards", CARDS_PLANET)));
        name = p.getString("name", "");
        apply();
    }

    static void save(Context c) {
        prefs(c).edit().putInt("accent", accent).putInt("planet", planet).putInt("cards", cards).putString("name", name).apply();
        apply();
    }

    static void reset(Context c) {
        accent = ACCENTS[0];
        planet = JUPITER;
        cards = CARDS_PLANET;
        name = "";
        save(c);
    }

    private static void apply() {
        Ui.OCHRE = accent;
        // The stronger colour for "on" and selection: the Great Red Spot by default, otherwise a
        // deeper, richer shade of the accent.
        Ui.RED = accent == ACCENTS[0] ? 0xFFD0603F : strong(accent);
        int[] b = bands(planet);
        Ui.TAN = b[0];
        Ui.BELT = b[2];
    }

    /** A deeper, richer shade of a colour. */
    static int strong(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 1.25f + 0.08f);
        hsv[2] = hsv[2] * 0.86f;
        return Color.HSVToColor(hsv);
    }

    /** A colour mixed toward another, by t from 0 to 1. */
    static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255, aa = a >>> 24;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255, ba = b >>> 24;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    /** How light a colour looks, 0 to 1. */
    static float lightness(int c) {
        return (0.2126f * ((c >> 16) & 255) + 0.7152f * ((c >> 8) & 255) + 0.0722f * (c & 255)) / 255f;
    }

    /** Light and dark band colours for a planet: tan, ochre, belt, spot. */
    static int[] bands(int planet) {
        switch (planet) {
            case NEPTUNE: return new int[] {0xFF9DB9E8, 0xFF6F94D8, 0xFF2E4A86, 0xFF8FD3F0};
            case EARTH: return new int[] {0xFF9CC7A4, 0xFF6EA6D8, 0xFF2F5E44, 0xFFE6E2D0};
            case MARS: return new int[] {0xFFE0A07A, 0xFFC9774E, 0xFF7A3520, 0xFFE8C4A0};
            case SATURN: return new int[] {0xFFEAD6A6, 0xFFD9BC7C, 0xFF9A7B45, 0xFFF3E6C2};
            case MIDNIGHT: return new int[] {0xFF9A948C, 0xFF7C766F, 0xFF3A3632, 0xFF9A948C};
            default: return new int[] {0xFFD8B48E, accent == ACCENTS[0] ? 0xFFE3A857 : 0xFFE3A857, 0xFF8E5B3C, 0xFFD0603F};
        }
    }

    /** The backdrop's sky gradient for a planet: top, middle, bottom. */
    static int[] sky(int planet) {
        switch (planet) {
            case NEPTUNE: return new int[] {0xFF06080E, 0xFF05070C, 0xFF0C1424};
            case EARTH: return new int[] {0xFF060908, 0xFF050807, 0xFF0B1A16};
            case MARS: return new int[] {0xFF0D0706, 0xFF0A0605, 0xFF22100A};
            case SATURN: return new int[] {0xFF0B0A07, 0xFF090806, 0xFF1C170D};
            case MIDNIGHT: return new int[] {0xFF0A0A0A, 0xFF080808, 0xFF121110};
            default: return new int[] {0xFF0B0908, 0xFF090706, 0xFF1A110C};
        }
    }

    /** The disc's shading for a planet: lit, middle, shadow; and its glow. */
    static int[] disc(int planet) {
        switch (planet) {
            case NEPTUNE: return new int[] {0xFF1C2C52, 0xFF101A33, 0xFF080C18, 0x334F7FD0};
            case EARTH: return new int[] {0xFF173A3A, 0xFF0D2222, 0xFF071111, 0x3346A0A0};
            case MARS: return new int[] {0xFF40200F, 0xFF26130A, 0xFF120906, 0x33D06A3A};
            case SATURN: return new int[] {0xFF3A2E18, 0xFF221B0E, 0xFF110D07, 0x33D9B86A};
            default: return new int[] {0xFF2E1D14, 0xFF1A110C, 0xFF0E0907, 0x33C77A45};
        }
    }

    /** "Good morning", "Good afternoon" or "Good evening", with your name when you gave one. */
    static String greeting(int hour) {
        String g = hour < 5 ? "Good night" : hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
        return name.trim().isEmpty() ? g : g + ", " + name.trim();
    }
}
