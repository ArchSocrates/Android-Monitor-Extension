package app.voyager;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/**
 * Notes: text and checklists, pinned and coloured, found by searching. Each change is saved at
 * once; deleted notes wait 30 days in Recently deleted. The open note can be shown on a monitor.
 */
public class NotesActivity extends GlassActivity {
    private static final int IMPORT = 61, EXPORT = 62;

    private NotesStore store;
    private String query = "";
    private boolean trash;
    private NotesStore.Note current;
    private int focusItem = -1;

    private EditText search;
    private FrameLayout searchBox;
    private LinearLayout columns;
    private ScrollView listScroll;
    private View listRow;
    private FrameLayout editor;
    private LinearLayout page, itemsBox, editTools;
    private EditText titleField, bodyField;
    private GlyphIcon pinTool, checkTool;
    private View colorTool;
    private TextView monitorTitle, monitorBody;

    private final Runnable saveSoon = () -> store.save();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = NotesStore.open(this);
        topBar(circle(GlyphIcon.BACK, 0.5f, this::onBack), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(current != null ? noteSettings() : settings())), null);

        // The search field under the title.
        searchBox = new FrameLayout(this);
        searchBox.setBackground(new Ui.Glass(-1, Ui.GLASS));
        GlyphIcon lens = new GlyphIcon(this, GlyphIcon.SEARCH, false, 0.5f);
        FrameLayout.LayoutParams lp = at(Ui.dp(40), Ui.dp(40), Gravity.START | Gravity.CENTER_VERTICAL);
        lp.leftMargin = Ui.dp(8);
        searchBox.addView(lens, lp);
        search = new EditText(this);
        search.setHint("Search notes");
        search.setTextColor(Ui.WHITE);
        search.setHintTextColor(0x80FFF1E0);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.addTextChangedListener(watcher(s -> {
            query = s.trim();
            fillList();
        }));
        FrameLayout.LayoutParams sp = match();
        sp.leftMargin = Ui.dp(50);
        sp.rightMargin = Ui.dp(16);
        searchBox.addView(search, sp);
        FrameLayout.LayoutParams sb = at(-1, Ui.dp(48), Gravity.TOP);
        sb.topMargin = Ui.dp(94);
        sb.leftMargin = sb.rightMargin = side();
        root.addView(searchBox, sb);

        listScroll = new ScrollView(this);
        listScroll.setVerticalScrollBarEnabled(false);
        listScroll.setClipToPadding(false);
        listScroll.setPadding(0, 0, 0, Ui.dp(130));
        columns = new LinearLayout(this);
        listScroll.addView(columns);
        FrameLayout.LayoutParams lsp = match();
        lsp.topMargin = Ui.dp(156);
        lsp.leftMargin = lsp.rightMargin = side();
        root.addView(listScroll, lsp);

        GlyphIcon monitor = circle(GlyphIcon.MONITOR, 0.44f, this::toggleMonitor);
        monitor.setContentDescription("Show on monitor");
        GlyphIcon list = circle(GlyphIcon.CHECKLIST, 0.44f, () -> openNote(store.create(true)));
        list.setContentDescription("New checklist");
        GlyphIcon add = circle(GlyphIcon.ADD, 0.42f, () -> openNote(store.create(false)));
        add.setContentDescription("New note");
        GlyphIcon find = circle(GlyphIcon.SEARCH, 0.44f, this::focusSearch);
        find.setContentDescription("Search");
        GlyphIcon bin = circle(GlyphIcon.CLEAR, 0.44f, () -> setTrash(!trash));
        bin.setContentDescription("Recently deleted");
        LinearLayout row = fiveRow(monitor, list, add, find, bin);
        FrameLayout.LayoutParams rp = at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(20);
        root.addView(row, rp);
        listRow = row;

        buildEditor();
        finishLayout();
        fillList();
        handleIntent(getIntent());
    }

    /** Extras from Home or a widget: a new note or checklist, or one note to open. */
    static final String NEW = "new", NOTE = "note";

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (i.getBooleanExtra("checklist", false)) openNote(store.create(true));
        else if (i.getBooleanExtra(NEW, false)) openNote(store.create(false));
        else if (i.getLongExtra(NOTE, 0) != 0) {
            NotesStore.Note n = store.find(i.getLongExtra(NOTE, 0));
            if (n != null) openNote(n);
        }
    }

    private int side() { return Ui.dp(Ui.compact(this) ? 14 : 28); }

    private static TextWatcher watcher(java.util.function.Consumer<String> changed) {
        return new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { changed.accept(s.toString()); }
        };
    }

    private void focusSearch() {
        search.requestFocus();
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (im != null) im.showSoftInput(search, 0);
    }

    private void hideKeyboard() {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        View f = getCurrentFocus();
        if (im != null && f != null) im.hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        Ui.init(this);
        fillList();
    }

    // ---------------------------------------------------------------- the list

    private void setTrash(boolean on) {
        trash = on;
        fillList();
        if (on) show(store.shown("", true).isEmpty() ? "Nothing in Recently deleted"
                : "Recently deleted: notes stay here for 30 days. Tap one to bring it back.");
    }

    private void fillList() {
        if (columns == null) return;
        columns.removeAllViews();
        List<NotesStore.Note> notes = store.shown(query, trash);
        int live = store.shown("", false).size();
        title.setText(trash ? "Recently deleted" : "Notes");
        subtitle.setText(trash ? notes.size() + (notes.size() == 1 ? " note" : " notes")
                : live == 0 ? "Nothing yet" : live + (live == 1 ? " note" : " notes"));
        int width = getResources().getDisplayMetrics().widthPixels - 2 * side();
        int gap = Ui.dp(12);
        int count = Math.max(2, Math.min(5, (width + gap) / (Ui.dp(200) + gap)));
        LinearLayout[] cols = new LinearLayout[count];
        int[] heights = new int[count];
        for (int i = 0; i < count; i++) {
            cols[i] = new LinearLayout(this);
            cols[i].setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) p.leftMargin = gap;
            columns.addView(cols[i], p);
        }
        if (notes.isEmpty()) {
            columns.removeAllViews();
            TextView none = text(15, 0x99FFF1E0, false);
            none.setSingleLine(false);
            none.setText(!query.isEmpty() ? "No notes with \"" + query + "\""
                    : trash ? "Nothing in Recently deleted." : "No notes yet.\nTap + for a note or the list button for a checklist.");
            none.setPadding(0, Ui.dp(60), 0, 0);
            columns.addView(none, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        // Each card goes in the shortest column, like notes laid on a table.
        for (NotesStore.Note n : notes) {
            int k = 0;
            for (int i = 1; i < count; i++) if (heights[i] < heights[k]) k = i;
            View card = card(n);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.bottomMargin = gap;
            cols[k].addView(card, p);
            heights[k] += estimate(n) + 1;
        }
    }

    private static int estimate(NotesStore.Note n) {
        int lines = n.title.isEmpty() ? 0 : 2;
        if (n.checklist) lines += Math.min(8, n.items.size());
        else lines += Math.min(9, n.body.length() / 22 + n.body.split("\n").length);
        return lines;
    }

    private static int tint(int color, int alpha) { return color == 0 ? Ui.GLASS : (alpha << 24) | (color & 0xFFFFFF); }

    private View card(NotesStore.Note n) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(new Ui.Glass(Ui.dp(20), tint(n.color, 0x70)));
        c.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16), Ui.dp(16));
        c.setContentDescription("Note " + (n.title.isEmpty() ? "untitled" : n.title));
        if (!n.title.isEmpty() || n.pinned) {
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = text(16, Ui.WHITE, true);
            t.setGravity(Gravity.START);
            t.setSingleLine(false);
            t.setMaxLines(2);
            t.setText(n.title);
            head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            if (n.pinned) {
                GlyphIcon pin = new GlyphIcon(this, GlyphIcon.PIN, false, 0.6f);
                pin.setColor(Ui.OCHRE);
                head.addView(pin, new LinearLayout.LayoutParams(Ui.dp(20), Ui.dp(20)));
            }
            c.addView(head);
        }
        if (n.checklist) {
            int shown = 0, done = 0;
            for (NotesStore.Item i : n.items) {
                if (i.done) { done++; continue; }
                if (shown++ >= 7) continue;
                c.addView(preview("○  " + i.text, false));
            }
            if (shown > 7) c.addView(preview("+ " + (shown - 7) + " more", true));
            if (done > 0) c.addView(preview("✓  " + done + " ticked", true));
            if (n.items.isEmpty()) c.addView(preview("Empty list", true));
        } else if (!n.body.isEmpty()) {
            TextView b = preview(n.body, false);
            b.setMaxLines(9);
            c.addView(b);
        } else if (n.title.isEmpty()) {
            c.addView(preview("Empty note", true));
        }
        TextView when = text(11, 0x80FFF1E0, false);
        when.setGravity(Gravity.START);
        when.setText(trash ? "Deleted " + ago(n.deleted) : ago(n.modified));
        when.setPadding(0, Ui.dp(8), 0, 0);
        c.addView(when);
        Ui.pressable(c, 0.96f, () -> {
            if (trash) openSheet(deletedNote(n)); else openNote(n);
        });
        return c;
    }

    private TextView preview(String s, boolean dim) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(dim ? 0x99FFF1E0 : 0xE6FFF6EC);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, Ui.dp(4), 0, 0);
        return t;
    }

    static String ago(long ms) {
        long d = System.currentTimeMillis() - ms;
        if (d < 60_000L) return "Just now";
        if (d < 3_600_000L) return d / 60_000L + " min ago";
        if (d < 86_400_000L && new Date(ms).getDate() == new Date().getDate()) {
            return "Today, " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(ms));
        }
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(ms));
    }

    private Page deletedNote(NotesStore.Note n) {
        return new Page(n.title.isEmpty() ? "Deleted note" : n.title, list -> {
            action(list, "Bring it back", () -> {
                store.restore(n);
                store.save();
                closeSheet();
                fillList();
                show("Back in your notes");
            });
            danger(list, "Delete for good", () -> {
                store.erase(n);
                store.save();
                closeSheet();
                fillList();
            });
        });
    }

    private Page settings() {
        return new Page("Notes", list -> {
            row(list, "Recently deleted", String.valueOf(store.shown("", true).size()), () -> {
                closeSheet();
                setTrash(true);
            });
            if (trash && !store.shown("", true).isEmpty()) danger(list, "Empty Recently deleted", () -> {
                for (NotesStore.Note n : store.shown("", true)) store.erase(n);
                store.save();
                closeSheet();
                fillList();
            });
            action(list, "Import a text file", () -> {
                closeSheet();
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("text/*");
                startActivityForResult(i, IMPORT);
            });
            monitorRow(list);
            TextView about = text(12, 0x80FFF1E0, false);
            about.setSingleLine(false);
            about.setText("Notes are saved on this phone as you type, and nowhere else.");
            about.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), 0);
            list.addView(about);
        });
    }

    private void monitorRow(LinearLayout list) {
        if (StageService.showing(NotesActivity.class)) danger(list, "Stop showing on monitor", () -> {
            closeSheet();
            toggleMonitor();
        });
        else action(list, "Show on monitor", () -> {
            closeSheet();
            stage();
        });
    }

    // ---------------------------------------------------------------- editing a note

    private void buildEditor() {
        editor = new FrameLayout(this);
        editor.setVisibility(View.GONE);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(22), Ui.dp(14), Ui.dp(22), Ui.dp(24));
        titleField = plainField(24, true);
        titleField.setHint("Title");
        titleField.setTypeface(Ui.face(this, "Montserrat-Bold"));
        titleField.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        titleField.setSingleLine(true);
        titleField.addTextChangedListener(watcher(s -> {
            if (current == null || current.title.equals(s)) return;
            current.title = s;
            changed();
        }));
        page.addView(titleField, new LinearLayout.LayoutParams(-1, -2));
        bodyField = plainField(17, false);
        bodyField.setHint("Note");
        bodyField.setGravity(Gravity.TOP | Gravity.START);
        bodyField.setMinLines(8);
        bodyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        bodyField.setSingleLine(false);
        bodyField.addTextChangedListener(watcher(s -> {
            if (current == null || current.body.equals(s)) return;
            current.body = s;
            changed();
        }));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = Ui.dp(6);
        page.addView(bodyField, bp);
        itemsBox = new LinearLayout(this);
        itemsBox.setOrientation(LinearLayout.VERTICAL);
        page.addView(itemsBox, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(page);
        FrameLayout.LayoutParams sp = match();
        sp.topMargin = Ui.dp(98);
        sp.bottomMargin = Ui.dp(96);
        sp.leftMargin = sp.rightMargin = side();
        editor.addView(scroll, sp);
        scroll.setOnClickListener(v -> focusEnd());

        // Tools for the open note: checklist, pin, colour, monitor, delete.
        editTools = new LinearLayout(this);
        editTools.setGravity(Gravity.CENTER);
        editTools.setBackground(new Ui.Glass(-1, Ui.GLASS));
        editTools.setPadding(Ui.dp(14), Ui.dp(6), Ui.dp(14), Ui.dp(6));
        checkTool = tool(GlyphIcon.CHECKLIST, "Checklist", () -> {
            current.setChecklist(!current.checklist);
            changed();
            showNote();
        });
        pinTool = tool(GlyphIcon.PIN, "Pin", () -> {
            current.pinned = !current.pinned;
            changed();
            updateTools();
            show(current.pinned ? "Pinned to the top" : "Unpinned");
        });
        colorTool = new View(this);
        colorTool.setContentDescription("Colour");
        Ui.pressable(colorTool, 0.88f, () -> openSheet(colours()));
        GlyphIcon monitor = tool(GlyphIcon.MONITOR, "Show on monitor", this::toggleMonitor);
        GlyphIcon delete = tool(GlyphIcon.CLEAR, "Delete", this::deleteCurrent);
        View[] tools = {checkTool, pinTool, colorTool, monitor, delete};
        for (int i = 0; i < tools.length; i++) {
            int size = tools[i] == colorTool ? Ui.dp(28) : Ui.dp(46);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, size);
            p.leftMargin = p.rightMargin = Ui.dp(tools[i] == colorTool ? 13 : 4);
            editTools.addView(tools[i], p);
        }
        FrameLayout.LayoutParams tp = at(-2, Ui.dp(58), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tp.bottomMargin = Ui.dp(22);
        editor.addView(editTools, tp);
        root.addView(editor, match());
    }

    private GlyphIcon tool(int icon, String name, Runnable action) {
        GlyphIcon g = new GlyphIcon(this, icon, false, 0.5f);
        g.setContentDescription(name);
        Ui.pressable(g, 0.88f, action);
        return g;
    }

    private EditText plainField(int sp, boolean bold) {
        EditText t = new EditText(this);
        t.setTextSize(sp);
        t.setTextColor(Ui.WHITE);
        t.setHintTextColor(0x66FFF1E0);
        t.setBackground(null);
        t.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return t;
    }

    private void openNote(NotesStore.Note n) {
        current = n;
        focusItem = -1;
        searchBox.setVisibility(View.GONE);
        listScroll.setVisibility(View.GONE);
        listRow.setVisibility(View.GONE);
        editor.setVisibility(View.VISIBLE);
        editor.setAlpha(0f);
        editor.setTranslationY(Ui.dp(24));
        editor.animate().alpha(1).translationY(0).setDuration(320).setInterpolator(Ui.EASE).start();
        showNote();
        if (n.isEmpty()) {
            EditText first = n.checklist ? null : bodyField;
            if (n.checklist) {
                if (n.items.isEmpty()) n.items.add(new NotesStore.Item("", false));
                focusItem = 0;
                showNote();
            } else {
                first.requestFocus();
                first.post(() -> {
                    InputMethodManager im = getSystemService(InputMethodManager.class);
                    if (im != null) im.showSoftInput(first, 0);
                });
            }
        }
        updateMonitor();
    }

    private void closeNote() {
        hideKeyboard();
        current = null;
        store.dropEmpty();
        store.save();
        editor.setVisibility(View.GONE);
        searchBox.setVisibility(View.VISIBLE);
        listScroll.setVisibility(View.VISIBLE);
        listRow.setVisibility(View.VISIBLE);
        fillList();
        updateMonitor();
    }

    private void changed() {
        if (current == null) return;
        current.modified = System.currentTimeMillis();
        subtitle.setText("Edited just now");
        handler.removeCallbacks(saveSoon);
        handler.postDelayed(saveSoon, 600);
        updateMonitor();
    }

    private void showNote() {
        NotesStore.Note n = current;
        title.setText(n.checklist ? "Checklist" : "Note");
        subtitle.setText(n.isEmpty() ? "New" : "Edited " + ago(n.modified).toLowerCase(java.util.Locale.getDefault()));
        page.setBackground(new Ui.Glass(Ui.dp(26), tint(n.color, 0x55)));
        if (!titleField.getText().toString().equals(n.title)) titleField.setText(n.title);
        bodyField.setVisibility(n.checklist ? View.GONE : View.VISIBLE);
        itemsBox.setVisibility(n.checklist ? View.VISIBLE : View.GONE);
        if (!n.checklist && !bodyField.getText().toString().equals(n.body)) bodyField.setText(n.body);
        if (n.checklist) fillItems();
        updateTools();
    }

    private void updateTools() {
        if (current == null) return;
        pinTool.setColor(current.pinned ? Ui.OCHRE : Ui.WHITE);
        checkTool.setColor(current.checklist ? Ui.OCHRE : Ui.WHITE);
        int c = current.color == 0 ? 0x66FFF1E0 : current.color;
        colorTool.setBackground(new Ui.Glass(-1, c));
    }

    private void focusEnd() {
        if (current == null) return;
        EditText t = current.checklist ? null : bodyField;
        if (t != null) {
            t.requestFocus();
            t.setSelection(t.length());
        }
    }

    /** Items still to do, then the ticked ones under a line. */
    private void fillItems() {
        itemsBox.removeAllViews();
        NotesStore.Note n = current;
        int done = 0;
        for (int i = 0; i < n.items.size(); i++) if (!n.items.get(i).done) itemsBox.addView(itemRow(i));
        for (NotesStore.Item it : n.items) if (it.done) done++;
        TextView add = text(16, 0x99FFF1E0, false);
        add.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        add.setText("+   Add an item");
        add.setPadding(Ui.dp(6), 0, 0, 0);
        Ui.pressable(add, 0.97f, () -> addItem(n.items.size()));
        itemsBox.addView(add, new LinearLayout.LayoutParams(-1, Ui.dp(48)));
        if (done > 0) {
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = text(13, 0x99FFF1E0, true);
            t.setText(done + " TICKED");
            head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            TextView clear = text(13, Ui.OCHRE, true);
            clear.setText("Remove ticked");
            clear.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(4), Ui.dp(8));
            Ui.pressable(clear, 0.92f, () -> {
                n.items.removeIf(it -> it.done);
                changed();
                fillItems();
            });
            head.addView(clear);
            ((TextView) head.getChildAt(0)).setGravity(Gravity.START);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
            hp.topMargin = Ui.dp(10);
            itemsBox.addView(head, hp);
            for (int i = 0; i < n.items.size(); i++) if (n.items.get(i).done) itemsBox.addView(itemRow(i));
        }
    }

    private View itemRow(int index) {
        NotesStore.Item it = current.items.get(index);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout box = new FrameLayout(this);
        box.setBackground(new Ui.Glass(-1, it.done ? 0x33E3A857 : Ui.GLASS));
        box.setContentDescription(it.done ? "Ticked" : "Not ticked");
        if (it.done) {
            GlyphIcon tick = new GlyphIcon(this, GlyphIcon.CHECK, false, 0.55f);
            tick.setColor(Ui.OCHRE);
            box.addView(tick, match());
        }
        Ui.pressable(box, 0.85f, () -> {
            it.done = !it.done;
            changed();
            fillItems();
        });
        r.addView(box, new LinearLayout.LayoutParams(Ui.dp(28), Ui.dp(28)));
        EditText t = plainField(17, false);
        t.setText(it.text);
        t.setHint("Item");
        t.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        t.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        t.setSingleLine(false);
        t.setMaxLines(4);
        t.setHorizontallyScrolling(false);
        if (it.done) {
            t.setTextColor(0x8CFFF1E0);
            t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        }
        t.addTextChangedListener(watcher(s -> {
            if (s.contains("\n")) {
                // Enter starts the next item.
                String[] parts = s.split("\n", -1);
                it.text = parts[0];
                int at = current.items.indexOf(it);
                for (int k = parts.length - 1; k >= 1; k--) current.items.add(at + 1, new NotesStore.Item(parts[k], false));
                focusItem = at + 1;
                changed();
                t.post(this::fillItems);
                return;
            }
            if (!it.text.equals(s)) {
                it.text = s;
                changed();
            }
        }));
        t.setOnEditorActionListener((v, action, e) -> {
            addItem(current.items.indexOf(it) + 1);
            return true;
        });
        t.setOnKeyListener((v, key, e) -> {
            // Backspace in an empty item removes it and goes to the one above.
            if (key == KeyEvent.KEYCODE_DEL && e.getAction() == KeyEvent.ACTION_DOWN && t.length() == 0) {
                int at = current.items.indexOf(it);
                current.items.remove(it);
                focusItem = Math.max(-1, at - 1);
                changed();
                fillItems();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin = Ui.dp(12);
        r.addView(t, tp);
        GlyphIcon remove = new GlyphIcon(this, GlyphIcon.CLEAR, false, 0.42f);
        remove.setContentDescription("Remove item");
        remove.setAlpha(0.6f);
        Ui.pressable(remove, 0.85f, () -> {
            current.items.remove(it);
            changed();
            fillItems();
        });
        r.addView(remove, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        if (index == focusItem) {
            focusItem = -1;
            t.post(() -> {
                t.requestFocus();
                t.setSelection(t.length());
                InputMethodManager im = getSystemService(InputMethodManager.class);
                if (im != null) im.showSoftInput(t, 0);
            });
        }
        return r;
    }

    private void addItem(int at) {
        at = Math.max(0, Math.min(current.items.size(), at));
        current.items.add(at, new NotesStore.Item("", false));
        focusItem = at;
        changed();
        fillItems();
    }

    private void deleteCurrent() {
        NotesStore.Note n = current;
        boolean empty = n.isEmpty();
        if (!empty) store.delete(n);
        closeNote();
        if (!empty) show("Moved to Recently deleted. It stays there for 30 days.");
    }

    private Page colours() {
        return new Page("Colour", list -> {
            for (int i = 0; i < NotesStore.COLORS.length; i++) {
                final int c = NotesStore.COLORS[i];
                choice(list, NotesStore.COLOR_NAMES[i], current.color == c, () -> {
                    current.color = c;
                    changed();
                    showNote();
                });
                LinearLayout r = (LinearLayout) list.getChildAt(list.getChildCount() - 1);
                View sw = new View(this);
                sw.setBackground(new Ui.Glass(-1, c == 0 ? 0x66FFF1E0 : c));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18));
                p.rightMargin = Ui.dp(14);
                r.addView(sw, 0, p);
            }
        });
    }

    private Page noteSettings() {
        return new Page(current.checklist ? "Checklist" : "Note", list -> {
            row(list, "Colour", NotesStore.COLOR_NAMES[indexOf(current.color)], () -> push(colours()));
            toggle(list, "Pinned", current.pinned, on -> {
                current.pinned = on;
                changed();
                updateTools();
            });
            toggle(list, "Checklist", current.checklist, on -> {
                current.setChecklist(on);
                changed();
                showNote();
            });
            action(list, "Share", () -> {
                closeSheet();
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current.asText());
                if (!current.title.isEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, current.title);
                startActivity(Intent.createChooser(i, "Share note"));
            });
            action(list, "Save as a text file", () -> {
                closeSheet();
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TITLE, (current.title.isEmpty() ? "Note" : current.title) + ".txt");
                startActivityForResult(i, EXPORT);
            });
            monitorRow(list);
            danger(list, "Delete note", () -> {
                closeSheet();
                deleteCurrent();
            });
            TextView about = text(12, 0x80FFF1E0, false);
            about.setText("Made " + ago(current.created).toLowerCase(java.util.Locale.getDefault()));
            about.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), 0);
            list.addView(about);
        });
    }

    private static int indexOf(int color) {
        for (int i = 0; i < NotesStore.COLORS.length; i++) if (NotesStore.COLORS[i] == color) return i;
        return 0;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == IMPORT) importFrom(uri);
        else if (request == EXPORT && current != null) {
            String text = current.asText();
            worker.execute(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                    handler.post(() -> show("Saved"));
                } catch (Exception e) {
                    handler.post(() -> show("Could not save the file"));
                }
            });
        }
    }

    private void importFrom(Uri uri) {
        String name = displayName(uri);
        worker.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    b.write(buf, 0, n);
                    if (b.size() > 2_000_000) throw new java.io.IOException("too big");
                }
                String text = b.toString(StandardCharsets.UTF_8.name());
                handler.post(() -> {
                    String t = name.replaceAll("\\.(txt|md|text)$", "");
                    NotesStore.Note note = store.fromText(t, text);
                    store.save();
                    fillList();
                    openNote(note);
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not read this file. Notes take text files up to 2 MB."));
            }
        });
    }

    private String displayName(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception e) {
            Ui.warn("No file name for " + u, e);
        }
        return "Note";
    }

    // ---------------------------------------------------------------- the monitor

    private void toggleMonitor() {
        if (StageService.showing(NotesActivity.class)) {
            StageService.stop(this);
            monitorTitle = monitorBody = null;
            show("Stopped showing on the monitor");
        } else {
            stage();
        }
    }

    private void stage() {
        if (!ensureMonitor()) return;
        StageService.show(this, NotesActivity.class, ctx -> {
            LinearLayout f = new LinearLayout(ctx);
            f.setOrientation(LinearLayout.VERTICAL);
            f.setBackground(new Ui.Backdrop());
            f.setPadding(Ui.dp(72), Ui.dp(56), Ui.dp(72), Ui.dp(56));
            monitorTitle = new TextView(ctx);
            monitorTitle.setTextColor(Ui.WHITE);
            monitorTitle.setTextSize(40);
            monitorTitle.setTypeface(Ui.face(ctx, "Montserrat-Bold"));
            f.addView(monitorTitle);
            monitorBody = new TextView(ctx);
            monitorBody.setTextColor(0xF0FFF6EC);
            monitorBody.setTextSize(28);
            monitorBody.setLineSpacing(0, 1.2f);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = Ui.dp(20);
            f.addView(monitorBody, p);
            updateMonitor();
            return f;
        });
    }

    private void updateMonitor() {
        if (monitorTitle == null) return;
        NotesStore.Note n = current;
        if (n == null) {
            monitorTitle.setText("Notes");
            monitorBody.setText("Open a note on the phone to show it here.");
            return;
        }
        monitorTitle.setText(n.title);
        monitorTitle.setVisibility(n.title.isEmpty() ? View.GONE : View.VISIBLE);
        if (n.checklist) {
            StringBuilder b = new StringBuilder();
            for (NotesStore.Item i : n.items) if (!i.done) b.append("○  ").append(i.text).append('\n');
            for (NotesStore.Item i : n.items) if (i.done) b.append("✓  ").append(i.text).append('\n');
            monitorBody.setText(b.toString().trim());
        } else {
            monitorBody.setText(n.body);
        }
    }

    // ---------------------------------------------------------------- back, keys and saving

    @Override
    protected void onBack() {
        if (!pages.isEmpty()) pop();
        else if (current != null) closeNote();
        else if (trash) setTrash(false);
        else if (!query.isEmpty()) search.setText("");
        else Ui.leave(this);
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (e.isCtrlPressed()) {
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_N:
                    if (down) {
                        if (current != null) closeNote();
                        openNote(store.create(false));
                    }
                    return true;
                case KeyEvent.KEYCODE_F:
                    if (down && current == null) focusSearch();
                    return true;
                case KeyEvent.KEYCODE_S:
                    if (down) {
                        store.save();
                        show("Saved");
                    }
                    return true;
                default:
                    return false;
            }
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP) onBack();
            return true;
        }
        return false;
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(saveSoon);
        store.save();
        super.onPause();
    }

    // For tests.
    NotesStore store() { return store; }
    NotesStore.Note current() { return current; }
    void open(NotesStore.Note n) { openNote(n); }
    void close() { closeNote(); }
    void setQuery(String q) { search.setText(q); }
}
