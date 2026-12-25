package app.voyager;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaScannerConnection;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Files: the device's storage laid out like Google Drive, working offline. Home shows recent
 * files, kinds of file, starred files, the storage and the usual folders; folders open as a list
 * or a grid with pictures. Files open in Voyager's own tools when it has one, or in another app.
 * Rename, copy, move, delete, star, share and new folders work as in a file manager.
 *
 * Other apps can also pick a file from here (Voyager is offered when they ask for a file).
 */
public class FilesActivity extends GlassActivity {
    /** Extras: text to search for, or a category to open, when started from the home screen or a widget. */
    static final String SEARCH = "search", CATEGORY = "category", PLACE = "place", OPEN_FOLDER = "folder";
    /** For tests: whether Voyager may read all files, in place of asking Android. */
    static Boolean accessForTest;
    /** Tests make pictures on the main thread: Robolectric's graphics abort when used from others. */
    static boolean picturesInlineForTest;

    // The kinds of file, each with its icon and colour.
    static final int FOLDER = 0, IMAGE = 1, VIDEO = 2, AUDIO = 3, PDF = 4, DOC = 5, SHEET = 6, SLIDES = 7,
            ARCHIVE = 8, DRAWING = 9, CALENDAR = 10, OTHER = 11;
    private static final int[] ICONS = {GlyphIcon.FOLDER, GlyphIcon.PHOTO, GlyphIcon.PLAY, GlyphIcon.AUDIO, GlyphIcon.DOC,
            GlyphIcon.WRITE, GlyphIcon.TABLE, GlyphIcon.PAGES, GlyphIcon.ARCHIVE, GlyphIcon.BRUSH, GlyphIcon.CALENDAR,
            GlyphIcon.NOTE};
    private static final int[] TINTS = {0xFFD9A24A, 0xFFD0603F, 0xFFB04C66, 0xFF7A5BA8, 0xFFC9573D, 0xFF4F86B8,
            0xFF5E9A58, 0xFFE0913C, 0xFF9A7859, 0xFFC2654E, 0xFFA8643A, 0xFF8C8279};

    /** Categories on Home: name, kinds shown. "Downloads" is a folder instead. */
    static final String[] CATEGORIES = {"Images", "Videos", "Audio", "Documents", "Archives", "Downloads"};
    private static final int[] CATEGORY_ICONS = {GlyphIcon.PHOTO, GlyphIcon.PLAY, GlyphIcon.AUDIO, GlyphIcon.WRITE,
            GlyphIcon.ARCHIVE, GlyphIcon.SAVE};

    // Places.
    static final int HOME = 0, BROWSE = 1, IN_CATEGORY = 2, STARRED = 3, RECENT = 4, SEARCHING = 5;

    static final String[] SORTS = {"Name", "Last modified", "Size", "Type"};

    /** One file or folder, read once. */
    static final class Item {
        final File file;
        final String name;
        final boolean dir;
        final long size, time;
        final int kind;
        Item(File f) {
            file = f;
            name = f.getName();
            dir = f.isDirectory();
            size = dir ? 0 : f.length();
            time = f.lastModified();
            kind = dir ? FOLDER : kindOf(name);
        }
    }

    private static final class Place {
        final int type;
        final File folder;
        final int category;
        Place(int type, File folder, int category) {
            this.type = type;
            this.folder = folder;
            this.category = category;
        }
    }

    private SharedPreferences prefs;
    private EditText search;
    private GlyphIcon viewToggle;
    private HorizontalScrollView crumbScroll;
    private LinearLayout crumbs, body, pasteBar;
    private TextView pasteText;
    private ScrollView scroll;
    private final ArrayList<Place> history = new ArrayList<>();
    private Place place = new Place(HOME, null, 0);
    private String query = "";
    private List<Item> shown = new ArrayList<>();
    /** What Copy or Move picked up, waiting for Paste. */
    private File clip;
    private boolean clipMove;
    /** Started by another app to pick a file: tapping a file hands it back. */
    private boolean picking;
    private String pickType = "*/*";
    private int generation;

    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap b) { return b.getByteCount(); }
    };
    private final ExecutorService thumbWorker = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Files pictures");
        t.setDaemon(true);
        return t;
    });

    // ---------------------------------------------------------------- layout

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("files", MODE_PRIVATE);
        String action = getIntent().getAction();
        picking = Intent.ACTION_GET_CONTENT.equals(action) || Intent.ACTION_PICK.equals(action);
        if (picking && getIntent().getType() != null) pickType = getIntent().getType();

        topBar(circle(GlyphIcon.BACK, 0.5f, this::onBack), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settingsPage())), null);
        title.setText(picking ? "Choose a file" : "Files");

        // The search bar, as in Drive, with the list or grid switch at its end.
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(new Ui.Glass(-1, Ui.GLASS));
        bar.setPadding(Ui.dp(8), 0, Ui.dp(6), 0);
        bar.addView(new GlyphIcon(this, GlyphIcon.SEARCH, false, 0.5f), new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        search = new EditText(this);
        search.setHint("Search in Files");
        search.setTextColor(Ui.WHITE);
        search.setHintTextColor(0x80FFF1E0);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setIncludeFontPadding(false);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                String q = s.toString().trim();
                if (q.equals(query)) return;
                query = q;
                handler.removeCallbacks(runSearch);
                handler.postDelayed(runSearch, 250);
            }
        });
        bar.addView(search, new LinearLayout.LayoutParams(0, -1, 1));
        viewToggle = new GlyphIcon(this, grid() ? GlyphIcon.LIST : GlyphIcon.GRID, false, 0.5f);
        viewToggle.setContentDescription("List or grid");
        Ui.pressable(viewToggle, 0.85f, () -> {
            prefs.edit().putBoolean("grid", !grid()).apply();
            viewToggle.setType(grid() ? GlyphIcon.LIST : GlyphIcon.GRID);
            refresh();
        });
        bar.addView(viewToggle, new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42)));
        FrameLayout.LayoutParams bp = at(-1, Ui.dp(48), Gravity.TOP);
        bp.topMargin = Ui.dp(92);
        bp.leftMargin = bp.rightMargin = side() + Ui.dp(4);
        root.addView(bar, bp);

        // Where we are: Internal storage › Download › …
        crumbScroll = new HorizontalScrollView(this);
        crumbScroll.setHorizontalScrollBarEnabled(false);
        crumbs = new LinearLayout(this);
        crumbs.setGravity(Gravity.CENTER_VERTICAL);
        crumbScroll.addView(crumbs, new FrameLayout.LayoutParams(-2, -1));
        FrameLayout.LayoutParams cp = at(-1, Ui.dp(40), Gravity.TOP);
        cp.topMargin = Ui.dp(146);
        cp.leftMargin = cp.rightMargin = side();
        root.addView(crumbScroll, cp);

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(side(), Ui.dp(8), side(), Ui.dp(24));
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, bodyParams(false));

        // Waiting to paste: Copy or Move picked something up.
        pasteBar = new LinearLayout(this);
        pasteBar.setGravity(Gravity.CENTER_VERTICAL);
        pasteBar.setBackground(new Ui.Glass(-1, 0xF2302018, 0xF21C120D));
        pasteBar.setPadding(Ui.dp(20), 0, Ui.dp(8), 0);
        pasteText = text(14, Ui.WHITE, false);
        pasteText.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        pasteBar.addView(pasteText, new LinearLayout.LayoutParams(0, -2, 1));
        TextView cancel = text(14, 0xB3FFFFFF, false);
        cancel.setText("Cancel");
        cancel.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
        Ui.pressable(cancel, 0.9f, () -> setClip(null, false));
        pasteBar.addView(cancel);
        TextView paste = text(15, 0xFF2A1A0E, true);
        paste.setText("Paste here");
        paste.setBackground(new Ui.Glass(-1, 0xFFEBC071, 0xFFD08A45));
        paste.setPadding(Ui.dp(18), Ui.dp(10), Ui.dp(18), Ui.dp(10));
        Ui.pressable(paste, 0.9f, this::paste);
        pasteBar.addView(paste);
        FrameLayout.LayoutParams pp = at(-1, Ui.dp(60), Gravity.BOTTOM);
        pp.bottomMargin = Ui.dp(124);
        pp.leftMargin = pp.rightMargin = side();
        pasteBar.setVisibility(View.GONE);
        root.addView(pasteBar, pp);

        // Home, Recent, New, Starred, Storage: the places Drive keeps at the bottom.
        LinearLayout row = fiveRow(
                circle(GlyphIcon.HOME, 0.46f, () -> go(new Place(HOME, null, 0), true)),
                circle(GlyphIcon.CLOCK, 0.44f, () -> go(new Place(RECENT, null, 0), true)),
                circle(GlyphIcon.ADD, 0.4f, () -> openSheet(newPage())),
                circle(GlyphIcon.STAR, 0.44f, () -> go(new Place(STARRED, null, 0), true)),
                circle(GlyphIcon.FOLDER, 0.46f, () -> go(new Place(BROWSE, Environment.getExternalStorageDirectory(), 0), true)));
        FrameLayout.LayoutParams rp = at(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rp.bottomMargin = Ui.dp(28);
        root.addView(row, rp);
        finishLayout();

        String q = getIntent().getStringExtra(SEARCH);
        int category = getIntent().getIntExtra(CATEGORY, -1);
        int asked = getIntent().getIntExtra(PLACE, HOME);
        String folder = getIntent().getStringExtra(OPEN_FOLDER);
        if (folder != null && new File(folder).isDirectory()) openFolder(new File(folder));
        else if (category >= 0 && category < CATEGORIES.length) openCategory(category);
        else if (asked == STARRED || asked == RECENT) go(new Place(asked, null, 0), false);
        else refresh();
        if (q != null) {
            search.setText(q);
            search.requestFocus();
        }
    }

    private int side() { return Ui.dp(Ui.compact(this) ? 16 : 28); }

    private FrameLayout.LayoutParams bodyParams(boolean withCrumbs) {
        FrameLayout.LayoutParams p = match();
        p.topMargin = Ui.dp(withCrumbs ? 188 : 148);
        p.bottomMargin = Ui.dp(116);
        return p;
    }

    private boolean grid() { return prefs.getBoolean("grid", false); }

    private int sort() { return prefs.getInt("sort", 0); }

    private boolean descending() { return prefs.getBoolean("descending", false); }

    private boolean hidden() { return prefs.getBoolean("hidden", false); }

    // ---------------------------------------------------------------- access

    /** True when Voyager may read and change the files on the device's storage. */
    boolean hasAccess() {
        if (accessForTest != null) return accessForTest;
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE") == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void askAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                // Some systems only have the list of all apps.
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            requestPermissions(new String[] {"android.permission.READ_EXTERNAL_STORAGE",
                    "android.permission.WRITE_EXTERNAL_STORAGE"}, 7);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        refresh();
    }

    // ---------------------------------------------------------------- moving between places

    private void go(Place p, boolean remember) {
        if (remember && !(place.type == p.type && place.type != BROWSE)) history.add(place);
        if (p.type == HOME) history.clear();
        place = p;
        if (!query.isEmpty()) {
            query = "";
            search.setText("");
        }
        refresh();
        scroll.scrollTo(0, 0);
    }

    void openFolder(File f) { go(new Place(BROWSE, f, 0), true); }

    void openCategory(int c) {
        if (c == 5) openFolder(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
        else go(new Place(IN_CATEGORY, null, c), true);
    }

    private final Runnable runSearch = this::refresh;

    @Override
    protected void onBack() {
        if (!pages.isEmpty()) {
            pop();
        } else if (!query.isEmpty()) {
            search.setText("");
        } else if (place.type == BROWSE && place.folder != null && !isRoot(place.folder) && place.folder.getParentFile() != null
                && (history.isEmpty() || history.get(history.size() - 1).type != BROWSE)) {
            // In a folder reached from Home: up one folder before going back.
            place = new Place(BROWSE, place.folder.getParentFile(), 0);
            refresh();
        } else if (!history.isEmpty()) {
            place = history.remove(history.size() - 1);
            refresh();
        } else if (place.type != HOME) {
            place = new Place(HOME, null, 0);
            refresh();
        } else {
            super.onBack();
        }
    }

    private boolean isRoot(File f) {
        for (File r : FileShare.roots(this)) if (r.equals(f)) return true;
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from Android's settings, perhaps with access now given.
        refresh();
    }

    // ---------------------------------------------------------------- filling the page

    void refresh() {
        int mine = ++generation;
        updateCrumbs();
        body.removeAllViews();
        boolean searching = !query.isEmpty();
        subtitle.setText(searching ? "Search" : placeName(place));
        if (!hasAccess()) {
            accessCard();
            if (place.type == HOME) recentFromVoyager();
            return;
        }
        if (place.type == HOME && !searching) {
            home();
            return;
        }
        TextView wait = text(14, 0x80FFFFFF, false);
        wait.setText(searching ? "Searching…" : "");
        body.addView(wait, new LinearLayout.LayoutParams(-1, Ui.dp(48)));
        final Place p = place;
        final String q = query;
        final int s = sort();
        final boolean desc = descending(), dots = hidden();
        worker.execute(() -> {
            List<Item> items = load(p, q, dots);
            sortItems(items, p.type == RECENT && q.isEmpty() ? 1 : s, p.type == RECENT && q.isEmpty() || desc);
            handler.post(() -> {
                if (mine != generation) return;
                shown = items;
                body.removeAllViews();
                showItems(items, !q.isEmpty() || p.type != BROWSE);
            });
        });
    }

    private String placeName(Place p) {
        switch (p.type) {
            case HOME: return picking ? "Tap a file to choose it" : "On this device";
            case IN_CATEGORY: return CATEGORIES[p.category];
            case STARRED: return "Starred";
            case RECENT: return "Recent";
            default: return p.folder == null ? "" : folderName(p.folder);
        }
    }

    private String folderName(File f) {
        for (File r : FileShare.roots(this)) if (r.equals(f)) return volumeName(r);
        return f.getName();
    }

    /** "Internal storage", "SD card" and so on. */
    private String volumeName(File r) {
        if (r.equals(Environment.getExternalStorageDirectory())) return "Internal storage";
        if (r.equals(getFilesDir())) return "Voyager";
        if (Build.VERSION.SDK_INT >= 24) {
            StorageManager sm = (StorageManager) getSystemService(STORAGE_SERVICE);
            StorageVolume v = sm == null ? null : sm.getStorageVolume(r);
            if (v != null) return v.getDescription(this);
        }
        return r.getName();
    }

    private void updateCrumbs() {
        crumbs.removeAllViews();
        boolean show = place.type == BROWSE && place.folder != null && query.isEmpty() && hasAccess();
        crumbScroll.setVisibility(show ? View.VISIBLE : View.GONE);
        scroll.setLayoutParams(bodyParams(show));
        if (!show) return;
        ArrayList<File> chain = new ArrayList<>();
        File top = null;
        for (File f = place.folder; f != null; f = f.getParentFile()) {
            chain.add(0, f);
            if (isRoot(f)) { top = f; break; }
        }
        if (top == null) {
            chain.clear();
            chain.add(place.folder);
        }
        for (int i = 0; i < chain.size(); i++) {
            File f = chain.get(i);
            if (i > 0) {
                TextView sep = text(14, 0x66FFFFFF, false);
                sep.setText("›");
                sep.setPadding(Ui.dp(4), 0, Ui.dp(4), 0);
                crumbs.addView(sep);
            }
            TextView c = text(14, i == chain.size() - 1 ? Ui.OCHRE : 0xCCFFFFFF, i == chain.size() - 1);
            c.setText(i == 0 ? folderName(f) : f.getName());
            c.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
            Ui.pressable(c, 0.92f, () -> { if (!f.equals(place.folder)) go(new Place(BROWSE, f, 0), true); });
            crumbs.addView(c);
        }
        crumbScroll.post(() -> crumbScroll.fullScroll(View.FOCUS_RIGHT));
    }

    private TextView heading(String s) {
        TextView t = new TextView(this);
        t.setTypeface(Ui.face(this, "Montserrat-Bold"));
        t.setTextSize(17);
        t.setTextColor(Ui.WHITE);
        t.setText(s);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = Ui.dp(body.getChildCount() == 0 ? 6 : 26);
        p.bottomMargin = Ui.dp(12);
        body.addView(t, p);
        return t;
    }

    private void accessCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new Ui.Glass(Ui.dp(26), 0x40FFE6CC, 0x1AFFE6CC));
        card.setPadding(Ui.dp(20), Ui.dp(18), Ui.dp(20), Ui.dp(18));
        TextView t = new TextView(this);
        t.setTypeface(Ui.face(this, "Montserrat-Bold"));
        t.setTextSize(17);
        t.setTextColor(Ui.WHITE);
        t.setText("Let Voyager see your files");
        card.addView(t);
        TextView why = new TextView(this);
        why.setTextSize(14);
        why.setTextColor(0xCCFFF1E0);
        why.setText("To browse, open and tidy the files on this device like a file manager, Android asks you to allow "
                + "\u201CAll files access\u201D for Voyager. Nothing leaves the device; Voyager has no internet access.");
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1, -2);
        wp.topMargin = Ui.dp(8);
        card.addView(why, wp);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        TextView allow = text(15, 0xFF2A1A0E, true);
        allow.setText("Allow");
        allow.setBackground(new Ui.Glass(-1, 0xFFEBC071, 0xFFD08A45));
        allow.setPadding(Ui.dp(22), Ui.dp(10), Ui.dp(22), Ui.dp(10));
        Ui.pressable(allow, 0.9f, this::askAccess);
        buttons.addView(allow);
        TextView pick = text(14, Ui.OCHRE, false);
        pick.setText("Open one file instead");
        pick.setPadding(Ui.dp(18), Ui.dp(10), Ui.dp(10), Ui.dp(10));
        Ui.pressable(pick, 0.9f, this::pickWithSystem);
        buttons.addView(pick);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = Ui.dp(14);
        card.addView(buttons, bp);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = Ui.dp(6);
        body.addView(card, cp);
    }

    /** Without access, Home still lists the files opened in Voyager's tools. */
    private void recentFromVoyager() {
        List<Recents.Entry> list = Recents.load(this);
        if (list.isEmpty()) return;
        heading("Opened in Voyager");
        for (Recents.Entry e : list) {
            int kind = Recents.PHOTOS.equals(e.tool) ? IMAGE : Recents.VIDEOS.equals(e.tool) ? VIDEO
                    : Recents.WRITE.equals(e.tool) ? DOC : PDF;
            View r = rowView(kind, null, e.name, e.time > 0 ? Ui.ago(e.time) : "", false, null);
            Ui.pressable(r, 0.97f, () -> {
                try {
                    startActivity(Recents.intent(this, e));
                } catch (RuntimeException ex) {
                    show("That file is no longer available");
                }
            });
            body.addView(r, new LinearLayout.LayoutParams(-1, Ui.dp(64)));
        }
    }

    private void pickWithSystem() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(picking ? pickType : "*/*");
        startActivityForResult(i, 31);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 31 || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (picking) {
            setResult(RESULT_OK, new Intent().setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            finish();
            return;
        }
        String name = String.valueOf(u.getLastPathSegment());
        openUri(u, getContentResolver().getType(u), name);
    }

    // ---------------------------------------------------------------- Home

    private void home() {
        final int mine = generation;
        // Recent files, as Drive's suggestions: filled in when found.
        heading("Recent");
        LinearLayout recentRow = new LinearLayout(this);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.addView(recentRow);
        body.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        TextView none = text(14, 0x80FFFFFF, false);
        none.setGravity(Gravity.START);
        none.setText("Looking…");
        recentRow.addView(none, new LinearLayout.LayoutParams(-2, Ui.dp(40)));
        boolean dots = hidden();
        worker.execute(() -> {
            List<Item> recent = load(new Place(RECENT, null, 0), "", dots);
            sortItems(recent, 1, true);
            List<Item> top = recent.subList(0, Math.min(10, recent.size()));
            handler.post(() -> {
                if (mine != generation) return;
                recentRow.removeAllViews();
                if (top.isEmpty()) {
                    TextView t = text(14, 0x80FFFFFF, false);
                    t.setText("No files yet.");
                    recentRow.addView(t, new LinearLayout.LayoutParams(-2, Ui.dp(40)));
                }
                for (int i = 0; i < top.size(); i++) {
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(150), Ui.dp(150));
                    if (i > 0) p.leftMargin = Ui.dp(12);
                    recentRow.addView(tile(top.get(i), false), p);
                }
            });
        });

        // Kinds of file.
        heading("Categories");
        int columns = Ui.compact(this) ? 3 : 6;
        LinearLayout line = null;
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (i % columns == 0) {
                line = new LinearLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(92));
                if (i > 0) lp.topMargin = Ui.dp(10);
                body.addView(line, lp);
            }
            final int c = i;
            LinearLayout t = new LinearLayout(this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER);
            t.setBackground(new Ui.Glass(Ui.dp(22), 0x33FFE6CC, 0x14FFE6CC));
            GlyphIcon g = new GlyphIcon(this, CATEGORY_ICONS[i], false, 0.6f);
            t.addView(g, new LinearLayout.LayoutParams(Ui.dp(34), Ui.dp(34)));
            TextView n = text(13, Ui.WHITE, false);
            n.setText(CATEGORIES[i]);
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
            np.topMargin = Ui.dp(6);
            t.addView(n, np);
            t.setContentDescription(CATEGORIES[i]);
            Ui.pressable(t, 0.94f, () -> openCategory(c));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % columns != 0) tp.leftMargin = Ui.dp(10);
            line.addView(t, tp);
        }

        // Starred, if any.
        List<File> starred = starred();
        if (!starred.isEmpty()) {
            heading("Starred");
            for (int i = 0; i < Math.min(3, starred.size()); i++) {
                File f = starred.get(i);
                if (f.exists()) addRow(new Item(f), true);
            }
            if (starred.size() > 3) more("All starred files", () -> go(new Place(STARRED, null, 0), true));
        }

        // Storage.
        heading("Storage");
        for (File r : FileShare.roots(this)) {
            if (r.equals(getFilesDir()) || r.equals(getExternalFilesDir(null))) continue;
            body.addView(storageRow(r), new LinearLayout.LayoutParams(-1, -2));
        }

        // The usual folders.
        heading("Folders");
        String[][] folders = {{Environment.DIRECTORY_DOWNLOADS, "Download"}, {Environment.DIRECTORY_DOCUMENTS, "Documents"},
                {Environment.DIRECTORY_DCIM, "Camera"}, {Environment.DIRECTORY_PICTURES, "Pictures"},
                {Environment.DIRECTORY_MOVIES, "Movies"}, {Environment.DIRECTORY_MUSIC, "Music"}};
        for (String[] f : folders) {
            File dir = Environment.getExternalStoragePublicDirectory(f[0]);
            if (!dir.isDirectory()) continue;
            View r = rowView(FOLDER, null, f[1], "", false, null);
            Ui.pressable(r, 0.97f, () -> openFolder(dir));
            body.addView(r, new LinearLayout.LayoutParams(-1, Ui.dp(60)));
        }
    }

    private void more(String words, Runnable action) {
        TextView t = text(14, Ui.OCHRE, false);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setText(words + "  ›");
        Ui.pressable(t, 0.95f, action);
        body.addView(t, new LinearLayout.LayoutParams(-1, Ui.dp(44)));
    }

    private View storageRow(File r) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(new Ui.Glass(Ui.dp(22), 0x33FFE6CC, 0x14FFE6CC));
        box.setPadding(Ui.dp(18), Ui.dp(14), Ui.dp(18), Ui.dp(14));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(new GlyphIcon(this, GlyphIcon.FILES, false, 0.6f), new LinearLayout.LayoutParams(Ui.dp(30), Ui.dp(30)));
        TextView name = text(15, Ui.WHITE, true);
        name.setGravity(Gravity.START);
        name.setText(volumeName(r));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = Ui.dp(12);
        head.addView(name, np);
        box.addView(head);
        long total = 0, free = 0;
        try {
            StatFs s = new StatFs(r.getAbsolutePath());
            total = s.getTotalBytes();
            free = s.getAvailableBytes();
        } catch (RuntimeException e) {
            Ui.warn("No storage figures for " + r, e);
        }
        final float used = total > 0 ? (float) (total - free) / total : 0;
        View bar = new View(this) {
            final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void onDraw(Canvas c) {
                float h = getHeight(), w = getWidth();
                p.setColor(0x26FFFFFF);
                c.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
                p.setColor(Ui.OCHRE);
                c.drawRoundRect(0, 0, Math.max(h, w * used), h, h / 2, h / 2, p);
            }
        };
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, Ui.dp(8));
        bp.topMargin = Ui.dp(12);
        box.addView(bar, bp);
        TextView figures = text(12, 0x99FFFFFF, false);
        figures.setGravity(Gravity.START);
        figures.setText(total > 0 ? Formatter.formatShortFileSize(this, total - free) + " used of "
                + Formatter.formatShortFileSize(this, total) + "  ·  " + Formatter.formatShortFileSize(this, free) + " free" : "");
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = Ui.dp(8);
        box.addView(figures, fp);
        Ui.pressable(box, 0.97f, () -> openFolder(r));
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(0, 0, 0, Ui.dp(10));
        wrap.addView(box);
        return wrap;
    }

    // ---------------------------------------------------------------- finding files

    /** The files for a place, read on the worker thread. */
    private List<Item> load(Place p, String q, boolean dots) {
        ArrayList<Item> out = new ArrayList<>();
        if (!q.isEmpty()) {
            String needle = q.toLowerCase(Locale.ROOT);
            List<File> found = mediaQuery(MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?", new String[] {"%" + q + "%"}, null, 300);
            if (found == null) {
                found = new ArrayList<>();
                walk(Environment.getExternalStorageDirectory(), f -> f.getName().toLowerCase(Locale.ROOT).contains(needle), found, 300, dots, true);
            }
            for (File f : found) if ((dots || !hiddenPath(f)) && f.exists() && fits(f)) out.add(new Item(f));
            return out;
        }
        switch (p.type) {
            case BROWSE: {
                File[] list = p.folder == null ? null : p.folder.listFiles();
                if (list != null) for (File f : list) if ((dots || !f.getName().startsWith(".")) && fits(f)) out.add(new Item(f));
                break;
            }
            case STARRED:
                for (File f : starred()) if (f.exists()) out.add(new Item(f));
                break;
            case RECENT: {
                List<File> found = mediaQuery(MediaStore.MediaColumns.MIME_TYPE + " IS NOT NULL", null,
                        MediaStore.MediaColumns.DATE_MODIFIED + " DESC", 60);
                if (found == null) {
                    found = new ArrayList<>();
                    walk(Environment.getExternalStorageDirectory(), f -> true, found, 2000, dots, false);
                }
                for (File f : found) if (f.isFile() && (dots || !hiddenPath(f)) && fits(f)) out.add(new Item(f));
                break;
            }
            case IN_CATEGORY: {
                final int c = p.category;
                List<File> found = null;
                String mime = c == 0 ? "image/%" : c == 1 ? "video/%" : c == 2 ? "audio/%" : null;
                if (mime != null) found = mediaQuery(MediaStore.MediaColumns.MIME_TYPE + " LIKE ?", new String[] {mime}, null, 3000);
                if (found == null) {
                    found = new ArrayList<>();
                    walk(Environment.getExternalStorageDirectory(), f -> inCategory(kindOf(f.getName()), c), found, 3000, dots, false);
                } else if (mime == null) {
                    found.removeIf(f -> !inCategory(kindOf(f.getName()), c));
                }
                for (File f : found) if (f.isFile() && (dots || !hiddenPath(f)) && fits(f)) out.add(new Item(f));
                break;
            }
            default: break;
        }
        return out;
    }

    static boolean inCategory(int kind, int category) {
        switch (category) {
            case 0: return kind == IMAGE || kind == DRAWING;
            case 1: return kind == VIDEO;
            case 2: return kind == AUDIO;
            case 3: return kind == PDF || kind == DOC || kind == SHEET || kind == SLIDES;
            case 4: return kind == ARCHIVE;
            default: return false;
        }
    }

    private static boolean hiddenPath(File f) {
        for (File p = f; p != null; p = p.getParentFile()) if (p.getName().startsWith(".")) return true;
        return false;
    }

    /** In picking mode, only files of the asked type (and folders) are shown. */
    private boolean fits(File f) {
        if (!picking || f.isDirectory() || "*/*".equals(pickType)) return true;
        String m = FileShare.mimeOf(f.getName());
        if (pickType.endsWith("/*")) return m.startsWith(pickType.substring(0, pickType.length() - 1));
        return m.equals(pickType);
    }

    /** Android's index of the files on the device; null when it cannot be asked, so the folders are walked instead. */
    private List<File> mediaQuery(String where, String[] args, String order, int limit) {
        if (accessForTest != null) return null;
        try (Cursor c = getContentResolver().query(MediaStore.Files.getContentUri("external"),
                new String[] {MediaStore.MediaColumns.DATA}, where, args, order)) {
            if (c == null) return null;
            ArrayList<File> out = new ArrayList<>();
            while (c.moveToNext() && out.size() < limit) {
                String path = c.getString(0);
                if (path != null) out.add(new File(path));
            }
            return out;
        } catch (RuntimeException e) {
            Ui.warn("File index unavailable; walking the folders", e);
            return null;
        }
    }

    private interface Test { boolean ok(File f); }

    /** Looks through folders, breadth first, skipping app data and (unless asked) hidden folders. */
    private static void walk(File top, Test test, List<File> out, int limit, boolean dots, boolean folders) {
        ArrayList<File> queue = new ArrayList<>();
        queue.add(top);
        int seen = 0;
        while (!queue.isEmpty() && out.size() < limit && seen < 60000) {
            File dir = queue.remove(0);
            File[] list = dir.listFiles();
            if (list == null) continue;
            for (File f : list) {
                seen++;
                if (!dots && f.getName().startsWith(".")) continue;
                if (f.isDirectory()) {
                    if (f.getName().equals("Android") && dir.equals(top)) continue;
                    queue.add(f);
                    if (folders && test.ok(f)) out.add(f);
                } else if (test.ok(f)) {
                    out.add(f);
                }
                if (out.size() >= limit) return;
            }
        }
    }

    private void sortItems(List<Item> items, int by, boolean desc) {
        Comparator<Item> c;
        switch (by) {
            case 1: c = Comparator.comparingLong(i -> i.time); break;
            case 2: c = Comparator.comparingLong(i -> i.size); break;
            case 3: c = Comparator.comparing(i -> extension(i.name)); break;
            default: c = (a, b) -> a.name.compareToIgnoreCase(b.name); break;
        }
        if (desc) c = c.reversed();
        Comparator<Item> byName = (a, b) -> a.name.compareToIgnoreCase(b.name);
        Collections.sort(items, ((Comparator<Item>) (a, b) -> Boolean.compare(b.dir, a.dir)).thenComparing(c).thenComparing(byName));
    }

    private static String extension(String n) {
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static int kindOf(String name) {
        switch (extension(name)) {
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "heic": case "heif": case "bmp": case "avif": case "dng":
                return IMAGE;
            case "mp4": case "mkv": case "webm": case "mov": case "avi": case "m4v": case "3gp": case "ts": case "wmv": case "flv":
                return VIDEO;
            case "mp3": case "m4a": case "aac": case "flac": case "wav": case "ogg": case "opus": case "amr": case "mid":
                return AUDIO;
            case "pdf": return PDF;
            case "doc": case "docx": case "odt": case "rtf": case "txt": case "md": case "markdown": case "pages":
                return DOC;
            case "xls": case "xlsx": case "ods": case "csv": case "numbers": return SHEET;
            case "ppt": case "pptx": case "odp": case "key": return SLIDES;
            case "zip": case "rar": case "7z": case "tar": case "gz": case "apk": case "xz": case "bz2": return ARCHIVE;
            case "ora": return DRAWING;
            case "ics": return CALENDAR;
            default: return OTHER;
        }
    }

    // ---------------------------------------------------------------- showing files

    private void showItems(List<Item> items, boolean showFolderOfEach) {
        if (items.isEmpty()) {
            TextView t = text(15, 0x80FFFFFF, false);
            t.setSingleLine(false);
            t.setText(!query.isEmpty() ? "Nothing matches \u201C" + query + "\u201D."
                    : place.type == STARRED ? "Star files and folders to find them here."
                    : place.type == BROWSE ? "This folder is empty." : "No files here yet.");
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = Ui.dp(40);
            body.addView(t, p);
            return;
        }
        if (grid()) {
            int columns = Math.max(2, (getResources().getConfiguration().screenWidthDp - 40) / 170);
            LinearLayout line = null;
            for (int i = 0; i < items.size(); i++) {
                if (i % columns == 0) {
                    line = new LinearLayout(this);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(170));
                    if (i > 0) lp.topMargin = Ui.dp(12);
                    body.addView(line, lp);
                }
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -1, 1);
                if (i % columns != 0) tp.leftMargin = Ui.dp(12);
                line.addView(tile(items.get(i), true), tp);
            }
            if (line != null) for (int k = items.size() % columns; k > 0 && k < columns; k++) {
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -1, 1);
                tp.leftMargin = Ui.dp(12);
                line.addView(new View(this), tp);
            }
        } else {
            for (Item i : items) addRow(i, showFolderOfEach);
        }
    }

    private void addRow(Item i, boolean showFolder) {
        String about;
        if (i.dir) {
            String[] in = i.file.list();
            int n = in == null ? 0 : in.length;
            about = n == 1 ? "1 item" : n + " items";
        } else {
            about = Formatter.formatShortFileSize(this, i.size);
        }
        about = Ui.ago(i.time) + "  ·  " + about;
        if (showFolder && i.file.getParentFile() != null) about = folderName(i.file.getParentFile()) + "  ·  " + about;
        View r = rowView(i.kind, i.file, i.name, about, isStarred(i.file), i);
        Ui.pressable(r, 0.98f, () -> openItem(i));
        r.setOnLongClickListener(v -> {
            openSheet(itemPage(i));
            return true;
        });
        body.addView(r, new LinearLayout.LayoutParams(-1, Ui.dp(64)));
    }

    /** One line: icon or small picture, name, what it is, a star, and the menu. */
    private View rowView(int kind, File f, String name, String about, boolean star, Item menuFor) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(4), 0, 0, 0);
        r.addView(badge(kind, f, Ui.dp(44)), new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(15, Ui.WHITE, false);
        n.setGravity(Gravity.START);
        n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        n.setText(name);
        words.addView(n, new LinearLayout.LayoutParams(-1, -2));
        if (!about.isEmpty()) {
            TextView a = text(12, 0x99FFFFFF, false);
            a.setGravity(Gravity.START);
            a.setText(about);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
            ap.topMargin = Ui.dp(2);
            words.addView(a, ap);
        }
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
        wp.leftMargin = Ui.dp(14);
        r.addView(words, wp);
        if (star) {
            GlyphIcon s = new GlyphIcon(this, GlyphIcon.STAR, false, 0.5f);
            s.setColor(Ui.OCHRE);
            r.addView(s, new LinearLayout.LayoutParams(Ui.dp(26), Ui.dp(26)));
        }
        if (menuFor != null) {
            GlyphIcon more = new GlyphIcon(this, GlyphIcon.MORE, false, 0.5f);
            more.setContentDescription("More for " + name);
            Ui.pressable(more, 0.85f, () -> openSheet(itemPage(menuFor)));
            r.addView(more, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
        }
        r.setContentDescription(name);
        return r;
    }

    /** A grid tile: a picture of the file (or its icon) above its name. */
    private View tile(Item i, boolean menu) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackground(new Ui.Glass(Ui.dp(20), 0x33FFE6CC, 0x14FFE6CC));
        t.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(4), Ui.dp(4));
        FrameLayout pic = new FrameLayout(this);
        pic.addView(badge(i.kind, i.file, Ui.dp(150)), match());
        t.addView(pic, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        GlyphIcon small = new GlyphIcon(this, ICONS[i.kind], false, 0.62f);
        small.setColor(TINTS[i.kind]);
        foot.addView(small, new LinearLayout.LayoutParams(Ui.dp(20), Ui.dp(20)));
        TextView n = text(13, Ui.WHITE, false);
        n.setGravity(Gravity.START);
        n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        n.setText(i.name);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = Ui.dp(6);
        foot.addView(n, np);
        if (menu) {
            GlyphIcon more = new GlyphIcon(this, GlyphIcon.MORE, false, 0.5f);
            Ui.pressable(more, 0.85f, () -> openSheet(itemPage(i)));
            foot.addView(more, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        }
        t.addView(foot, new LinearLayout.LayoutParams(-1, Ui.dp(36)));
        t.setContentDescription(i.name);
        Ui.pressable(t, 0.96f, () -> openItem(i));
        t.setOnLongClickListener(v -> {
            openSheet(itemPage(i));
            return true;
        });
        return t;
    }

    /** The file's icon on a soft round square of its colour; a picture of it, when it has one. */
    private View badge(int kind, File f, int size) {
        FrameLayout b = new FrameLayout(this);
        int tint = TINTS[kind];
        b.setBackground(new Ui.Glass(Ui.dp(12), (tint & 0x00FFFFFF) | 0x40000000, (tint & 0x00FFFFFF) | 0x1A000000));
        GlyphIcon g = new GlyphIcon(this, ICONS[kind], false, size > Ui.dp(60) ? 0.36f : 0.62f);
        g.setColor(0xFFFFF1E0);
        g.setAccent(tint);
        b.addView(g, match());
        if (f != null && (kind == IMAGE || kind == VIDEO || kind == PDF)) {
            ImageView pic = new ImageView(this);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pic.setClipToOutline(true);
            pic.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(12));
                }
            });
            b.addView(pic, match());
            loadThumb(f, kind, size, pic, g);
        }
        return b;
    }

    private void loadThumb(File f, int kind, int size, ImageView into, View icon) {
        String key = f.getAbsolutePath() + "@" + f.lastModified() + "/" + size;
        Bitmap cached = thumbs.get(key);
        if (cached != null) {
            into.setImageBitmap(cached);
            icon.setVisibility(View.INVISIBLE);
            return;
        }
        into.setTag(key);
        Runnable make = () -> {
            Bitmap b = null;
            try {
                b = makeThumb(f, kind, size);
            } catch (Exception | LinkageError | OutOfMemoryError e) {
                Ui.warn("No picture for " + f, e);
            }
            if (b == null) return;
            Bitmap done = b;
            thumbs.put(key, done);
            handler.post(() -> {
                if (!key.equals(into.getTag())) return;
                into.setImageBitmap(done);
                icon.setVisibility(View.INVISIBLE);
            });
        };
        if (picturesInlineForTest) make.run();
        else thumbWorker.execute(make);
    }

    private static Bitmap makeThumb(File f, int kind, int size) throws IOException {
        if (kind == IMAGE) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0) return null;
            o.inSampleSize = 1;
            while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= size) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        }
        if (kind == VIDEO) {
            if (Build.VERSION.SDK_INT >= 29) return ThumbnailUtils.createVideoThumbnail(f, new Size(size, size), null);
            return ThumbnailUtils.createVideoThumbnail(f.getAbsolutePath(), MediaStore.Images.Thumbnails.MINI_KIND);
        }
        if (kind == PDF) {
            try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer r = new PdfRenderer(fd)) {
                if (r.getPageCount() == 0) return null;
                try (PdfRenderer.Page page = r.openPage(0)) {
                    float scale = (float) size / Math.max(1, page.getWidth());
                    Bitmap b = Bitmap.createBitmap(size, Math.max(1, Math.round(page.getHeight() * scale)), Bitmap.Config.ARGB_8888);
                    b.eraseColor(Color.WHITE);
                    page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return b;
                }
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- opening

    void openItem(Item i) {
        if (i.dir) {
            openFolder(i.file);
            return;
        }
        Uri u = FileShare.uriFor(i.file);
        if (picking) {
            setResult(RESULT_OK, new Intent().setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            finish();
            return;
        }
        openUri(u, FileShare.mimeOf(i.name), i.name);
    }

    /** Opens in Voyager's own tool when there is one, or offers the other apps that can. */
    private void openUri(Uri u, String mime, String name) {
        Class<?> screen = screenFor(mime, name);
        if (screen != null) {
            startActivity(new Intent(this, screen).setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
        } else {
            openWith(u, mime);
        }
    }

    /** The Voyager tool that opens a file of this type, or null. */
    static Class<?> screenFor(String mime, String name) {
        String m = mime == null ? "" : mime;
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (m.equals("application/pdf") || n.endsWith(".pdf")) return PdfActivity.class;
        if (m.equals("image/openraster") || n.endsWith(".ora")) return DrawActivity.class;
        if (m.equals("text/calendar") || n.endsWith(".ics")) return CalendarActivity.class;
        if (m.startsWith("image/")) return PhotoActivity.class;
        if (m.startsWith("video/")) return PlayerActivity.class;
        if (m.contains("wordprocessingml") || m.equals("text/plain") || m.equals("text/markdown") || n.endsWith(".docx")
                || n.endsWith(".md") || n.endsWith(".txt")) return WriteActivity.class;
        return null;
    }

    private void openWith(Uri u, String mime) {
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(view, "Open with"));
        } catch (ActivityNotFoundException e) {
            show("No app on this device opens this kind of file");
        }
    }

    private void share(File f) {
        Intent send = new Intent(Intent.ACTION_SEND).setType(FileShare.mimeOf(f.getName()))
                .putExtra(Intent.EXTRA_STREAM, FileShare.uriFor(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newRawUri(f.getName(), FileShare.uriFor(f)));
        try {
            startActivity(Intent.createChooser(send, "Share"));
        } catch (ActivityNotFoundException e) {
            show("No app on this device can take it");
        }
    }

    // ---------------------------------------------------------------- stars

    private List<File> starred() { return starred(this); }

    /** Starred files and folders, newest star first: Files' Starred and Home's Favourites. */
    static List<File> starred(Context c) {
        ArrayList<File> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences("files", MODE_PRIVATE).getString("starred", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(new File(a.getString(i)));
        } catch (Exception e) {
            Ui.warn("Starred list unreadable", e);
        }
        return out;
    }

    boolean isStarred(File f) { return starred().contains(f); }

    void setStarred(File f, boolean on) { setStarred(this, f, on); }

    static void setStarred(Context c, File f, boolean on) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (on) set.add(f.getAbsolutePath());
        for (File s : starred(c)) set.add(s.getAbsolutePath());
        if (!on) set.remove(f.getAbsolutePath());
        c.getSharedPreferences("files", MODE_PRIVATE).edit().putString("starred", new JSONArray(set).toString()).apply();
        Widgets.refreshAll(c);
    }

    /** Opens a file or folder from elsewhere in Voyager, such as a favourite on Home. */
    static void open(Context c, File f) {
        if (f.isDirectory()) {
            c.startActivity(new Intent(c, FilesActivity.class).putExtra(OPEN_FOLDER, f.getAbsolutePath()));
            return;
        }
        Uri u = FileShare.uriFor(f);
        String mime = FileShare.mimeOf(f.getName());
        Class<?> screen = screenFor(mime, f.getName());
        Intent i = screen != null ? new Intent(c, screen).setData(u)
                : Intent.createChooser(new Intent(Intent.ACTION_VIEW).setDataAndType(u, mime), "Open with");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            c.startActivity(i);
        } catch (ActivityNotFoundException e) {
            android.widget.Toast.makeText(c, "No app on this device opens this kind of file", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void restar(File from, File to) {
        if (!isStarred(from)) return;
        setStarred(from, false);
        setStarred(to, true);
    }

    // ---------------------------------------------------------------- sheets

    private Page itemPage(Item i) {
        return new Page(i.name, list -> {
            if (picking) {
                action(list, i.dir ? "Open" : "Choose this file", () -> { closeSheet(); openItem(i); });
                return;
            }
            action(list, i.dir ? "Open" : screenFor(FileShare.mimeOf(i.name), i.name) != null ? "Open in Voyager" : "Open", () -> {
                closeSheet();
                openItem(i);
            });
            if (!i.dir) {
                action(list, "Open with another app", () -> { closeSheet(); openWith(FileShare.uriFor(i.file), FileShare.mimeOf(i.name)); });
                action(list, "Share", () -> { closeSheet(); share(i.file); });
            }
            boolean star = isStarred(i.file);
            action(list, star ? "Remove from Starred" : "Add to Starred", () -> {
                setStarred(i.file, !star);
                closeSheet();
                refresh();
            });
            row(list, "Rename", "", () -> push(renamePage(i.file)));
            action(list, "Copy", () -> { setClip(i.file, false); closeSheet(); });
            action(list, "Move", () -> { setClip(i.file, true); closeSheet(); });
            row(list, "Details", "", () -> push(detailsPage(i)));
            danger(list, "Delete", () -> push(deletePage(i.file)));
        });
    }

    private EditText field(LinearLayout list, String value) {
        EditText t = new EditText(this);
        t.setText(value);
        t.setSingleLine(true);
        t.setTextColor(Ui.WHITE);
        t.setTextSize(16);
        t.setBackground(new Ui.Glass(Ui.dp(14), Ui.GLASS));
        t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.leftMargin = np.rightMargin = Ui.dp(20);
        np.topMargin = Ui.dp(8);
        list.addView(t, np);
        return t;
    }

    private void hideKeyboard(View v) {
        InputMethodManager m = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (m != null) m.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private Page renamePage(File f) {
        return new Page("Rename", list -> {
            EditText name = field(list, f.getName());
            int dot = f.isDirectory() ? -1 : f.getName().lastIndexOf('.');
            name.setSelection(0, dot > 0 ? dot : f.getName().length());
            action(list, "Save", () -> {
                hideKeyboard(name);
                String n = name.getText().toString().trim();
                String why = rename(f, n);
                if (why != null) {
                    show(why);
                    return;
                }
                closeSheet();
                refresh();
            });
        });
    }

    /** Renames; returns why it could not, or null. */
    String rename(File f, String n) {
        if (n.isEmpty() || n.equals(f.getName())) return n.isEmpty() ? "Type a name" : null;
        if (n.contains("/")) return "A name can't have / in it";
        File to = new File(f.getParentFile(), n);
        if (to.exists()) return "Something here already has that name";
        if (!f.renameTo(to)) return "Could not rename it";
        restar(f, to);
        scan(f, to);
        return null;
    }

    private Page detailsPage(Item i) {
        return new Page("Details", list -> {
            row(list, "Kind", i.dir ? "Folder" : FileShare.mimeOf(i.name), () -> { });
            if (!i.dir) row(list, "Size", Formatter.formatFileSize(this, i.size), () -> { });
            row(list, "Modified", DateUtils.formatDateTime(this, i.time, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
                    | DateUtils.FORMAT_SHOW_YEAR), () -> { });
            TextView where = text(13, 0x99FFFFFF, false);
            where.setSingleLine(false);
            where.setGravity(Gravity.START);
            where.setText(i.file.getAbsolutePath());
            where.setPadding(Ui.dp(24), Ui.dp(12), Ui.dp(24), Ui.dp(8));
            list.addView(where);
        });
    }

    private Page deletePage(File f) {
        return new Page("Delete?", list -> {
            TextView t = text(14, 0xCCFFFFFF, false);
            t.setSingleLine(false);
            t.setText("\u201C" + f.getName() + "\u201D" + (f.isDirectory() ? " and everything in it" : "")
                    + " will be deleted from this device. This can't be undone.");
            t.setPadding(Ui.dp(24), Ui.dp(4), Ui.dp(24), Ui.dp(12));
            list.addView(t);
            danger(list, "Delete", () -> {
                closeSheet();
                worker.execute(() -> {
                    boolean ok = delete(f);
                    handler.post(() -> {
                        show(ok ? "Deleted" : "Could not delete all of it");
                        refresh();
                    });
                });
            });
        });
    }

    boolean delete(File f) {
        boolean ok = deleteAll(f);
        if (isStarred(f)) setStarred(f, false);
        scan(f);
        return ok;
    }

    private static boolean deleteAll(File f) {
        boolean ok = true;
        if (f.isDirectory()) {
            File[] in = f.listFiles();
            if (in != null) for (File c : in) ok &= deleteAll(c);
        }
        return f.delete() && ok;
    }

    private Page newPage() {
        return new Page("New", list -> {
            if (hasAccess()) row(list, "Folder", place.type == BROWSE ? folderName(place.folder) : "Internal storage",
                    () -> push(newFolderPage()));
            action(list, "Document", () -> {
                closeSheet();
                startActivity(new Intent(this, WriteActivity.class).putExtra(WriteActivity.NEW, true));
            });
            action(list, "Drawing", () -> { closeSheet(); startActivity(new Intent(this, DrawActivity.class)); });
            action(list, "PDF from photos", () -> { closeSheet(); startActivity(new Intent(this, PdfMakerActivity.class)); });
            action(list, "Note", () -> { closeSheet(); startActivity(new Intent(this, NotesActivity.class)); });
            action(list, "Open a file from elsewhere", () -> { closeSheet(); pickWithSystem(); });
        });
    }

    private File here() {
        return place.type == BROWSE && place.folder != null ? place.folder : Environment.getExternalStorageDirectory();
    }

    private Page newFolderPage() {
        return new Page("New folder", list -> {
            EditText name = field(list, "New folder");
            name.selectAll();
            action(list, "Make folder", () -> {
                hideKeyboard(name);
                String n = name.getText().toString().trim();
                File dir = new File(here(), n);
                if (n.isEmpty() || n.contains("/")) {
                    show("Type a name");
                } else if (dir.exists()) {
                    show("Something here already has that name");
                } else if (!dir.mkdirs()) {
                    show("Could not make the folder");
                } else {
                    closeSheet();
                    openFolder(dir);
                }
            });
        });
    }

    private Page settingsPage() {
        return new Page("Files", list -> {
            row(list, "Sort by", SORTS[sort()], () -> push(new Page("Sort by", p -> {
                for (int k = 0; k < SORTS.length; k++) {
                    final int v = k;
                    choice(p, SORTS[k], sort() == k, () -> { prefs.edit().putInt("sort", v).apply(); refresh(); });
                }
            })));
            toggle(list, "Reverse order", descending(), on -> { prefs.edit().putBoolean("descending", on).apply(); refresh(); });
            toggle(list, "Grid", grid(), on -> {
                prefs.edit().putBoolean("grid", on).apply();
                viewToggle.setType(on ? GlyphIcon.LIST : GlyphIcon.GRID);
                refresh();
            });
            toggle(list, "Show hidden files", hidden(), on -> { prefs.edit().putBoolean("hidden", on).apply(); refresh(); });
            if (!hasAccess()) action(list, "Allow All files access", this::askAccess);
            else row(list, "All files access", "Allowed", this::askAccess);
        });
    }

    // ---------------------------------------------------------------- copy and move

    void setClip(File f, boolean move) {
        clip = f;
        clipMove = move;
        pasteBar.setVisibility(f == null ? View.GONE : View.VISIBLE);
        if (f != null) {
            pasteText.setText((move ? "Move \u201C" : "Copy \u201C") + f.getName() + "\u201D: open a folder, then paste");
            if (place.type != BROWSE) go(new Place(BROWSE, f.getParentFile(), 0), true);
        }
    }

    void paste() {
        if (clip == null) return;
        if (place.type != BROWSE || place.folder == null) {
            show("Open the folder to put it in first");
            return;
        }
        File from = clip, into = place.folder;
        boolean move = clipMove;
        if (from.isDirectory() && (into.getAbsolutePath() + "/").startsWith(from.getAbsolutePath() + "/")) {
            show("A folder can't go inside itself");
            return;
        }
        setClip(null, false);
        show(move ? "Moving…" : "Copying…");
        worker.execute(() -> {
            String why = transfer(from, into, move);
            handler.post(() -> {
                show(why == null ? (move ? "Moved" : "Copied") : why);
                refresh();
            });
        });
    }

    /** Copies or moves into a folder, renaming as "name (2)" when the name is taken. Returns why it failed, or null. */
    String transfer(File from, File into, boolean move) {
        File to = free(into, from.getName());
        if (move && from.getParentFile() != null && from.getParentFile().equals(into)) return null;
        try {
            if (move && from.renameTo(to)) {
                restar(from, to);
                scan(from, to);
                return null;
            }
            copyAll(from, to);
            if (move) {
                restar(from, to);
                deleteAll(from);
                scan(from);
            }
            scan(to);
            return null;
        } catch (IOException e) {
            Ui.warn("Copy failed", e);
            return "Could not finish: " + e.getMessage();
        }
    }

    static File free(File into, String name) {
        File to = new File(into, name);
        if (!to.exists()) return to;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int n = 2; ; n++) {
            to = new File(into, base + " (" + n + ")" + ext);
            if (!to.exists()) return to;
        }
    }

    private static void copyAll(File from, File to) throws IOException {
        if (from.isDirectory()) {
            if (!to.mkdirs() && !to.isDirectory()) throw new IOException("could not make " + to.getName());
            File[] in = from.listFiles();
            if (in != null) for (File c : in) copyAll(c, new File(to, c.getName()));
            return;
        }
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        to.setLastModified(from.lastModified());
    }

    /** Tells Android's file index about changes, so galleries and other apps see them. */
    private void scan(File... files) {
        ArrayList<String> paths = new ArrayList<>();
        for (File f : files) paths.add(f.getAbsolutePath());
        try {
            MediaScannerConnection.scanFile(getApplicationContext(), paths.toArray(new String[0]), null, null);
        } catch (RuntimeException e) {
            Ui.warn("Could not update the file index", e);
        }
    }

    // ---------------------------------------------------------------- keys and the end

    @Override
    protected boolean onKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (search.hasFocus()) return false;
        boolean ctrl = (e.getMetaState() & KeyEvent.META_CTRL_ON) != 0;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_SLASH:
            case KeyEvent.KEYCODE_F:
                search.requestFocus();
                return true;
            case KeyEvent.KEYCODE_V:
                if (ctrl && clip != null) { paste(); return true; }
                return false;
            case KeyEvent.KEYCODE_DEL:
                onBack();
                return true;
            default:
                return false;
        }
    }

    @Override
    protected void onDestroy() {
        // Pictures still being made stop with the screen, and none outlive it.
        thumbWorker.shutdownNow();
        try {
            thumbWorker.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        super.onDestroy();
    }

    // For tests.
    Place place() { return place; }
    int placeType() { return place.type; }
    List<Item> shown() { return shown; }
    void setQuery(String q) { search.setText(q); }
    void goHome() { go(new Place(HOME, null, 0), true); }
    void goStarred() { go(new Place(STARRED, null, 0), true); }
    void openItemSheet(Item i) { openSheet(itemPage(i)); }
    void setGrid(boolean on) {
        prefs.edit().putBoolean("grid", on).apply();
        viewToggle.setType(on ? GlyphIcon.LIST : GlyphIcon.GRID);
        refresh();
    }
}
