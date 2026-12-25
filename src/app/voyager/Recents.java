package app.voyager;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Files opened or made recently, newest first, for the home screen. Keeps Android's read
 * permission for each file so it still opens after a restart, and gives it back when the
 * file leaves the list. Everything stays on the phone.
 */
final class Recents {
    static final String PHOTOS = "photos", PDF = "pdf", WRITE = "write", VIDEOS = "videos";
    static final int MAX = 12;

    static final class Entry {
        final String tool, name;
        final List<Uri> uris;
        final long time;
        Entry(String tool, String name, List<Uri> uris, long time) {
            this.tool = tool;
            this.name = name;
            this.uris = uris;
            this.time = time;
        }
        Uri first() { return uris.get(0); }
    }

    private Recents() { }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("recents", Context.MODE_PRIVATE);
    }

    static List<Entry> load(Context c) {
        ArrayList<Entry> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                JSONArray u = o.getJSONArray("uris");
                ArrayList<Uri> uris = new ArrayList<>();
                for (int k = 0; k < u.length(); k++) uris.add(Uri.parse(u.getString(k)));
                if (!uris.isEmpty()) list.add(new Entry(o.getString("tool"), o.getString("name"), uris, o.optLong("time")));
            }
        } catch (JSONException e) {
            Ui.warn("Recent files list unreadable; starting a new one", e);
        }
        return list;
    }

    private static void save(Context c, List<Entry> list) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : list) {
                JSONArray u = new JSONArray();
                for (Uri uri : e.uris) u.put(uri.toString());
                a.put(new JSONObject().put("tool", e.tool).put("name", e.name).put("uris", u).put("time", e.time));
            }
        } catch (JSONException e) {
            Ui.warn("Could not store recent files", e);
            return;
        }
        prefs(c).edit().putString("list", a.toString()).apply();
        Widgets.refreshAll(c);
    }

    static void add(Context c, String tool, String name, Uri uri) {
        ArrayList<Uri> one = new ArrayList<>();
        one.add(uri);
        add(c, tool, name, one);
    }

    /** Puts the files at the front of the list; the same files opened again move up instead of repeating. */
    static void add(Context c, String tool, String name, List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        for (Uri u : uris) keep(c, u);
        List<Entry> list = load(c);
        ArrayList<Entry> dropped = new ArrayList<>();
        for (int i = list.size() - 1; i >= 0; i--) {
            Entry e = list.get(i);
            if (e.tool.equals(tool) && e.uris.equals(uris)) list.remove(i);
        }
        list.add(0, new Entry(tool, name == null || name.isEmpty() ? "Untitled" : name, new ArrayList<>(uris), System.currentTimeMillis()));
        while (list.size() > MAX) dropped.add(list.remove(list.size() - 1));
        save(c, list);
        release(c, dropped, list);
    }

    static void remove(Context c, Entry gone) {
        List<Entry> list = load(c);
        for (int i = list.size() - 1; i >= 0; i--) {
            Entry e = list.get(i);
            if (e.tool.equals(gone.tool) && e.uris.equals(gone.uris)) list.remove(i);
        }
        save(c, list);
        ArrayList<Entry> dropped = new ArrayList<>();
        dropped.add(gone);
        release(c, dropped, list);
    }

    /** How to open an entry in its tool. */
    static Intent intent(Context c, Entry e) {
        Class<?> screen;
        switch (e.tool) {
            case PHOTOS: screen = PhotoActivity.class; break;
            case WRITE: screen = WriteActivity.class; break;
            case VIDEOS: screen = PlayerActivity.class; break;
            default: screen = PdfActivity.class; break;
        }
        Intent i = new Intent(c, screen).setData(e.first());
        if (e.uris.size() > 1) {
            ClipData clip = ClipData.newRawUri(e.name, e.uris.get(0));
            for (int k = 1; k < e.uris.size(); k++) clip.addItem(new ClipData.Item(e.uris.get(k)));
            i.setClipData(clip);
        }
        return i;
    }

    /** The files an intent carries, as Recents.intent or a file picker hands them over. */
    static ArrayList<Uri> uris(Intent i) {
        ArrayList<Uri> out = new ArrayList<>();
        if (i == null) return out;
        ClipData clip = i.getClipData();
        if (clip != null) {
            for (int k = 0; k < clip.getItemCount(); k++) if (clip.getItemAt(k).getUri() != null) out.add(clip.getItemAt(k).getUri());
        }
        if (out.isEmpty() && i.getData() != null) out.add(i.getData());
        if (out.isEmpty()) {
            // Shared from another app: the files come as streams.
            try {
                if (Intent.ACTION_SEND.equals(i.getAction())) {
                    Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                    if (u != null) out.add(u);
                } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
                    ArrayList<Uri> list = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                    if (list != null) out.addAll(list);
                }
            } catch (RuntimeException e) {
                Ui.warn("Unreadable shared files", e);
            }
        }
        return out;
    }

    /** Keeps read (and, where granted, write) access across restarts. Only picker results can be kept. */
    private static void keep(Context c, Uri u) {
        if (!"content".equals(u.getScheme())) return;
        try {
            c.getContentResolver().takePersistableUriPermission(u,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            return;
        } catch (SecurityException readWriteRefused) {
            // Most opened files grant reading only.
        }
        try {
            c.getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            Ui.warn("Cannot keep access to " + u + "; it may not open after a restart", e);
        }
    }

    /** Gives back access to files that left the list, unless another entry still uses them. */
    private static void release(Context c, List<Entry> dropped, List<Entry> kept) {
        HashSet<Uri> inUse = new HashSet<>();
        for (Entry e : kept) inUse.addAll(e.uris);
        for (Entry e : dropped) {
            for (Uri u : e.uris) {
                if (inUse.contains(u)) continue;
                for (android.content.UriPermission p : c.getContentResolver().getPersistedUriPermissions()) {
                    if (!p.getUri().equals(u)) continue;
                    int flags = (p.isReadPermission() ? Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                            | (p.isWritePermission() ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
                    try {
                        c.getContentResolver().releasePersistableUriPermission(u, flags);
                    } catch (SecurityException ex) {
                        Ui.warn("Could not give back access to " + u, ex);
                    }
                }
            }
        }
    }
}
