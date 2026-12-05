package test.display;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Typeface;
import android.os.Build;

import java.util.IdentityHashMap;

/**
 * The bundled open fonts behind the font menu (assets/fonts, licences in assets/fonts/licenses).
 * Bold uses the font's own bold file when it has one; italic is slanted by Android.
 */
final class Fonts implements RichText.Faces {
    private static Fonts instance;
    private final AssetManager assets;
    private final Typeface[][] cache = new Typeface[RichText.FONT_FILES.length][4];
    private final IdentityHashMap<Typeface, int[]> known = new IdentityHashMap<>();

    static Fonts get(Context c) {
        if (instance == null) instance = new Fonts(c.getApplicationContext().getAssets());
        return instance;
    }

    private Fonts(AssetManager assets) { this.assets = assets; }

    private Typeface load(String file) {
        try {
            return Typeface.createFromAsset(assets, "fonts/" + file + ".ttf");
        } catch (RuntimeException missing) {
            return null;
        }
    }

    Typeface variant(int font, boolean bold, boolean italic) {
        if (font < 0 || font >= cache.length) font = 0;
        int k = (bold ? 1 : 0) | (italic ? 2 : 0);
        if (cache[font][k] != null) return cache[font][k];
        Typeface t;
        if (italic) {
            Typeface upright = variant(font, bold, false);
            t = Build.VERSION.SDK_INT >= 28 ? Typeface.create(upright, bold ? 700 : 400, true)
                    : Typeface.create(upright, bold ? Typeface.BOLD_ITALIC : Typeface.ITALIC);
        } else if (bold) {
            t = load(RichText.FONT_FILES[font] + "-Bold");
            if (t == null) t = Typeface.create(variant(font, false, false), Typeface.BOLD);
        } else {
            t = load(RichText.FONT_FILES[font]);
            if (t == null) t = Typeface.SANS_SERIF;
        }
        cache[font][k] = t;
        known.put(t, new int[] {font, bold ? 1 : 0, italic ? 1 : 0});
        return t;
    }

    @Override
    public Typeface font(int index, Typeface current) {
        int[] k = current == null ? null : known.get(current);
        boolean bold = k != null ? k[1] == 1 : current != null && current.isBold();
        boolean italic = k != null ? k[2] == 1 : current != null && current.isItalic();
        return variant(index, bold, italic);
    }

    @Override
    public Typeface style(Typeface current, int style) {
        int[] k = current == null ? null : known.get(current);
        if (k == null) return null;
        return variant(k[0], k[1] == 1 || (style & Typeface.BOLD) != 0, k[2] == 1 || (style & Typeface.ITALIC) != 0);
    }
}
