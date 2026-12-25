package app.voyager;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Notes, kept in one file on the phone (files/notes.json). A note is text or a checklist; it can
 * be pinned and coloured. Deleted notes wait in Recently deleted for 30 days.
 */
final class NotesStore {
    static final long KEEP_DELETED = 30L * 86_400_000L;
    // Colours drawn from the app's Jupiter palette; 0 is plain glass.
    static final int[] COLORS = {0, 0xFFB98A36, 0xFFB5573D, 0xFF3F9A88, 0xFF4F86B8, 0xFF7A5BA8, 0xFFB04C66, 0xFF6B7F4A};
    static final String[] COLOR_NAMES = {"Glass", "Ochre", "Red spot", "Teal", "Blue", "Violet", "Rose", "Olive"};

    static final class Item {
        String text;
        boolean done;
        Item(String text, boolean done) {
            this.text = text;
            this.done = done;
        }
    }

    static final class Note {
        long id, created, modified, deleted;
        String title = "", body = "";
        int color;
        boolean pinned, checklist;
        final ArrayList<Item> items = new ArrayList<>();

        boolean isEmpty() {
            if (!title.trim().isEmpty() || !body.trim().isEmpty()) return false;
            for (Item i : items) if (!i.text.trim().isEmpty()) return false;
            return true;
        }

        /** The note as plain text: items become "[ ] milk" and "[x] bread". */
        String asText() {
            StringBuilder b = new StringBuilder();
            if (!title.isEmpty()) b.append(title).append("\n\n");
            if (checklist) {
                for (Item i : items) b.append(i.done ? "[x] " : "[ ] ").append(i.text).append('\n');
            } else {
                b.append(body);
            }
            return b.toString().trim() + "\n";
        }

        boolean matches(String query) {
            if (query.isEmpty()) return true;
            String q = query.toLowerCase(Locale.getDefault());
            if (title.toLowerCase(Locale.getDefault()).contains(q) || body.toLowerCase(Locale.getDefault()).contains(q)) return true;
            for (Item i : items) if (i.text.toLowerCase(Locale.getDefault()).contains(q)) return true;
            return false;
        }

        /** Turns text into a checklist, a line per item, or back. */
        void setChecklist(boolean on) {
            if (on == checklist) return;
            checklist = on;
            if (on) {
                items.clear();
                for (String line : body.split("\n")) {
                    String t = line.trim();
                    boolean done = t.startsWith("[x]") || t.startsWith("[X]");
                    if (t.startsWith("[ ]") || done) t = t.substring(3).trim();
                    else if (t.startsWith("- ") || t.startsWith("• ") || t.startsWith("* ")) t = t.substring(2).trim();
                    if (!t.isEmpty()) items.add(new Item(t, done));
                }
                body = "";
            } else {
                StringBuilder b = new StringBuilder();
                for (Item i : items) b.append(i.done ? "[x] " : "").append(i.text).append('\n');
                body = b.toString().trim();
                items.clear();
            }
        }
    }

    final ArrayList<Note> notes = new ArrayList<>();
    private final File file;
    private long nextId = 1;

    NotesStore(File file) {
        this.file = file;
        load();
    }

    static NotesStore open(Context c) {
        NotesStore s = new NotesStore(new File(c.getFilesDir(), "notes.json"));
        s.context = c.getApplicationContext();
        return s;
    }

    /** Set when opened for the app, so saving refreshes the home-screen widgets. */
    private Context context;

    private void load() {
        notes.clear();
        if (file == null || !file.exists()) return;
        try {
            String text = new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            JSONArray a = new JSONObject(text).getJSONArray("notes");
            long now = System.currentTimeMillis();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Note n = new Note();
                n.id = o.getLong("id");
                n.title = o.optString("title");
                n.body = o.optString("body");
                n.color = o.optInt("color");
                n.pinned = o.optBoolean("pinned");
                n.checklist = o.optBoolean("checklist");
                n.created = o.optLong("created");
                n.modified = o.optLong("modified");
                n.deleted = o.optLong("deleted");
                JSONArray items = o.optJSONArray("items");
                if (items != null) for (int k = 0; k < items.length(); k++) {
                    JSONObject it = items.getJSONObject(k);
                    n.items.add(new Item(it.optString("text"), it.optBoolean("done")));
                }
                nextId = Math.max(nextId, n.id + 1);
                // Gone for good after 30 days in Recently deleted.
                if (n.deleted == 0 || now - n.deleted < KEEP_DELETED) notes.add(n);
            }
        } catch (Exception e) {
            Ui.warn("Notes file unreadable; keeping it and starting empty", e);
            file.renameTo(new File(file.getPath() + ".unreadable"));
        }
    }

    void save() {
        if (file == null) return;
        try {
            JSONArray a = new JSONArray();
            for (Note n : notes) {
                JSONArray items = new JSONArray();
                for (Item i : n.items) items.put(new JSONObject().put("text", i.text).put("done", i.done));
                a.put(new JSONObject().put("id", n.id).put("title", n.title).put("body", n.body).put("color", n.color)
                        .put("pinned", n.pinned).put("checklist", n.checklist).put("created", n.created)
                        .put("modified", n.modified).put("deleted", n.deleted).put("items", items));
            }
            byte[] bytes = new JSONObject().put("notes", a).toString().getBytes(StandardCharsets.UTF_8);
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(bytes);
                out.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new java.io.IOException("Could not replace " + file);
        } catch (Exception e) {
            Ui.warn("Could not save the notes", e);
        }
        if (context != null) Widgets.refreshAll(context);
    }

    Note create(boolean checklist) {
        Note n = new Note();
        n.id = nextId++;
        n.created = n.modified = System.currentTimeMillis();
        n.checklist = checklist;
        notes.add(n);
        return n;
    }

    Note find(long id) {
        for (Note n : notes) if (n.id == id) return n;
        return null;
    }

    /** Notes in view, pinned first, then the most recently changed. */
    List<Note> shown(String query, boolean deleted) {
        ArrayList<Note> out = new ArrayList<>();
        for (Note n : notes) if ((n.deleted != 0) == deleted && n.matches(query)) out.add(n);
        out.sort((a, b) -> {
            if (!deleted && a.pinned != b.pinned) return a.pinned ? -1 : 1;
            return Long.compare(deleted ? b.deleted : b.modified, deleted ? a.deleted : a.modified);
        });
        return out;
    }

    void delete(Note n) { n.deleted = System.currentTimeMillis(); }

    void restore(Note n) { n.deleted = 0; }

    void erase(Note n) { notes.remove(n); }

    /** Drops notes left empty, such as one opened and closed without typing. */
    void dropEmpty() {
        for (int i = notes.size() - 1; i >= 0; i--) if (notes.get(i).deleted == 0 && notes.get(i).isEmpty()) notes.remove(i);
    }

    /** A note from a text file; "[ ]" lines make it a checklist. */
    Note fromText(String name, String text) {
        Note n = create(false);
        String t = text.replace("\r\n", "\n").replace('\r', '\n').trim();
        n.title = name;
        n.body = t;
        int boxes = 0, lines = 0;
        for (String l : t.split("\n")) {
            if (l.trim().isEmpty()) continue;
            lines++;
            if (l.trim().startsWith("[ ]") || l.trim().toLowerCase(Locale.ROOT).startsWith("[x]")) boxes++;
        }
        if (lines > 0 && boxes * 2 >= lines) n.setChecklist(true);
        return n;
    }
}
