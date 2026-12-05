package test.display;

import android.graphics.Canvas;
import android.graphics.Paint;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** A small 7-row dot-matrix alphabet, drawn as round dots. */
final class DotFont {
    private static final Map<Character, String[]> GLYPHS = new HashMap<>();

    private static void put(char c, String... rows) { GLYPHS.put(c, rows); }

    static {
        put('0', " ### ", "#   #", "#  ##", "# # #", "##  #", "#   #", " ### ");
        put('1', "  #  ", " ##  ", "  #  ", "  #  ", "  #  ", "  #  ", " ### ");
        put('2', " ### ", "#   #", "    #", "   # ", "  #  ", " #   ", "#####");
        put('3', "#####", "   # ", "  #  ", "   # ", "    #", "#   #", " ### ");
        put('4', "   # ", "  ## ", " # # ", "#  # ", "#####", "   # ", "   # ");
        put('5', "#####", "#    ", "#### ", "    #", "    #", "#   #", " ### ");
        put('6', "  ## ", " #   ", "#    ", "#### ", "#   #", "#   #", " ### ");
        put('7', "#####", "    #", "   # ", "  #  ", " #   ", " #   ", " #   ");
        put('8', " ### ", "#   #", "#   #", " ### ", "#   #", "#   #", " ### ");
        put('9', " ### ", "#   #", "#   #", " ####", "    #", "   # ", " ##  ");
        put('A', " ### ", "#   #", "#   #", "#####", "#   #", "#   #", "#   #");
        put('B', "#### ", "#   #", "#   #", "#### ", "#   #", "#   #", "#### ");
        put('C', " ### ", "#   #", "#    ", "#    ", "#    ", "#   #", " ### ");
        put('D', "#### ", "#   #", "#   #", "#   #", "#   #", "#   #", "#### ");
        put('E', "#####", "#    ", "#    ", "#### ", "#    ", "#    ", "#####");
        put('F', "#####", "#    ", "#    ", "#### ", "#    ", "#    ", "#    ");
        put('G', " ### ", "#   #", "#    ", "# ###", "#   #", "#   #", " ####");
        put('H', "#   #", "#   #", "#   #", "#####", "#   #", "#   #", "#   #");
        put('I', " ### ", "  #  ", "  #  ", "  #  ", "  #  ", "  #  ", " ### ");
        put('J', "  ###", "   # ", "   # ", "   # ", "   # ", "#  # ", " ##  ");
        put('K', "#   #", "#  # ", "# #  ", "##   ", "# #  ", "#  # ", "#   #");
        put('L', "#    ", "#    ", "#    ", "#    ", "#    ", "#    ", "#####");
        put('M', "#   #", "## ##", "# # #", "# # #", "#   #", "#   #", "#   #");
        put('N', "#   #", "#   #", "##  #", "# # #", "#  ##", "#   #", "#   #");
        put('O', " ### ", "#   #", "#   #", "#   #", "#   #", "#   #", " ### ");
        put('P', "#### ", "#   #", "#   #", "#### ", "#    ", "#    ", "#    ");
        put('Q', " ### ", "#   #", "#   #", "#   #", "# # #", "#  # ", " ## #");
        put('R', "#### ", "#   #", "#   #", "#### ", "# #  ", "#  # ", "#   #");
        put('S', " ####", "#    ", "#    ", " ### ", "    #", "    #", "#### ");
        put('T', "#####", "  #  ", "  #  ", "  #  ", "  #  ", "  #  ", "  #  ");
        put('U', "#   #", "#   #", "#   #", "#   #", "#   #", "#   #", " ### ");
        put('V', "#   #", "#   #", "#   #", "#   #", "#   #", " # # ", "  #  ");
        put('W', "#   #", "#   #", "#   #", "# # #", "# # #", "# # #", " # # ");
        put('X', "#   #", "#   #", " # # ", "  #  ", " # # ", "#   #", "#   #");
        put('Y', "#   #", "#   #", " # # ", "  #  ", "  #  ", "  #  ", "  #  ");
        put('Z', "#####", "    #", "   # ", "  #  ", " #   ", "#    ", "#####");
        put(':', " ", "#", " ", " ", " ", "#", " ");
        put('.', " ", " ", " ", " ", " ", " ", "#");
        put('-', "   ", "   ", "   ", "###", "   ", "   ", "   ");
        put('+', "     ", "  #  ", "  #  ", "#####", "  #  ", "  #  ", "     ");
        put('/', "    #", "   # ", "   # ", "  #  ", " #   ", " #   ", "#    ");
        put(' ', "  ", "  ", "  ", "  ", "  ", "  ", "  ");
    }

    private static String[] glyph(char c) {
        String[] g = GLYPHS.get(Character.toUpperCase(c));
        return g != null ? g : GLYPHS.get(' ');
    }

    /** Width in pixels, with one empty column between characters. */
    static float width(String text, float cell) {
        if (text.isEmpty()) return 0;
        int columns = 0;
        for (int i = 0; i < text.length(); i++) columns += glyph(text.charAt(i))[0].length() + 1;
        return (columns - 1) * cell;
    }

    /** Draws lit dots with {@code on}, and unlit ones with {@code off} if it is not null. */
    static void draw(Canvas c, String text, float x, float top, float cell, Paint on, Paint off) {
        float radius = cell * 0.36f;
        text = text.toUpperCase(Locale.ROOT);
        for (int i = 0; i < text.length(); i++) {
            String[] rows = glyph(text.charAt(i));
            int w = rows[0].length();
            for (int r = 0; r < 7; r++) {
                for (int col = 0; col < w; col++) {
                    boolean lit = rows[r].charAt(col) == '#';
                    if (!lit && off == null) continue;
                    c.drawCircle(x + (col + 0.5f) * cell, top + (r + 0.5f) * cell, radius, lit ? on : off);
                }
            }
            x += (w + 1) * cell;
        }
    }

    private DotFont() { }
}
