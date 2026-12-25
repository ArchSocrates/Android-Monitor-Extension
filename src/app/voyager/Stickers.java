package app.voyager;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Stickers: the built-in pack (Microsoft's Fluent Emoji, in the app, so no internet is needed)
 * and the ones you make from your own photos. A sticker is named by an id: "pack:1f98a" for one
 * from the pack, "mine:<file name>" for one of yours.
 */
final class Stickers {
    private Stickers() { }

    static final class Sticker {
        final String id, name, words;
        Sticker(String id, String name, String words) {
            this.id = id;
            this.name = name;
            this.words = words;
        }
    }

    static final class Group {
        final String name;
        final List<Sticker> items;
        Group(String name, List<Sticker> items) {
            this.name = name;
            this.items = items;
        }
    }

    private static List<Group> pack;
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };

    /** The built-in pack, by category. Read once. */
    static synchronized List<Group> pack(Context c) {
        if (pack != null) return pack;
        ArrayList<Group> out = new ArrayList<>();
        try (InputStream in = c.getAssets().open("stickers/index.json")) {
            String text = new String(readAll(in), StandardCharsets.UTF_8);
            JSONArray groups = new JSONObject(text).getJSONArray("groups");
            for (int g = 0; g < groups.length(); g++) {
                JSONObject o = groups.getJSONObject(g);
                JSONArray items = o.getJSONArray("items");
                ArrayList<Sticker> list = new ArrayList<>(items.length());
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.getJSONObject(i);
                    list.add(new Sticker("pack:" + it.getString("c"), it.getString("n"), it.optString("k")));
                }
                out.add(new Group(o.getString("name"), list));
            }
        } catch (Exception e) {
            Ui.warn("Sticker pack unreadable", e);
        }
        pack = out;
        return out;
    }

    static File mineDir(Context c) {
        File d = new File(c.getFilesDir(), "stickers");
        d.mkdirs();
        return d;
    }

    /** Your own stickers, newest first. */
    static List<Sticker> mine(Context c) {
        File[] files = mineDir(c).listFiles((d, n) -> n.endsWith(".png"));
        ArrayList<Sticker> out = new ArrayList<>();
        if (files == null) return out;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File f : files) out.add(new Sticker("mine:" + f.getName(), "Your sticker", ""));
        return out;
    }

    /** Stickers whose name or words contain all of the words searched for. */
    static List<Sticker> search(Context c, String query) {
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        ArrayList<Sticker> out = new ArrayList<>();
        for (Group g : pack(c)) {
            for (Sticker s : g.items) {
                String hay = (s.name + " " + s.words + " " + g.name).toLowerCase(Locale.ROOT);
                boolean all = true;
                for (String w : words) if (!w.isEmpty() && !hay.contains(w)) all = false;
                if (all) out.add(s);
            }
        }
        return out;
    }

    /** Saves a sticker you made; returns its id. */
    static String save(Context c, Bitmap b) throws java.io.IOException {
        File f = new File(mineDir(c), "sticker-" + System.currentTimeMillis() + ".png");
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return "mine:" + f.getName();
    }

    static boolean delete(Context c, String id) {
        if (!id.startsWith("mine:")) return false;
        cache.remove(id);
        return new File(mineDir(c), id.substring(5)).delete();
    }

    /** A sticker's picture, or null when it is gone. Cached. */
    static Bitmap load(Context c, String id) {
        if (id == null) return null;
        Bitmap b = cache.get(id);
        if (b != null) return b;
        try {
            if (id.startsWith("pack:")) {
                try (InputStream in = c.getAssets().open("stickers/" + id.substring(5) + ".webp")) {
                    b = BitmapFactory.decodeStream(in);
                }
            } else if (id.startsWith("mine:")) {
                String name = new File(id.substring(5)).getName();
                b = BitmapFactory.decodeFile(new File(mineDir(c), name).getPath());
            }
        } catch (Exception e) {
            Ui.warn("Sticker unreadable: " + id, e);
        }
        if (b != null) cache.put(id, b);
        return b;
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int r; (r = in.read(buf)) > 0; ) out.write(buf, 0, r);
        return out.toByteArray();
    }
}
