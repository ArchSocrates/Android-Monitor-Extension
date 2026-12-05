package test.display;

import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** A pageless writing app: type on the tablet, read it large on the monitor. */
public class WriteActivity extends GlassActivity {
    private static final int OPEN = 1, SAVE_DOCX = 2, SAVE_MD = 3;
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final float[] MONITOR_SIZES = {26, 32, 40};

    private EditText editor;
    private int margin;
    private DotText words;
    private SharedPreferences prefs;
    private boolean applying;
    private int insertAt = -1;
    private String inserted = "";

    private Uri file;
    private String fileName = "Untitled";
    private boolean ownFile;
    private boolean dirty;
    private boolean wantMonitor = true;
    private long leaveArmedAt;

    // Monitor views; null when not showing.
    private MirrorText mirror;
    private ScrollView mirrorScroll;
    private float mirrorScale = 1;

    private final ArrayList<SpannableStringBuilder> history = new ArrayList<>();
    private final ArrayList<Integer> historyCaret = new ArrayList<>();
    private int historyAt = -1;

    private final Runnable mirrorNow = this::updateMirror;
    private final Runnable snapshotNow = this::snapshot;

    /** The monitor's copy of the text, with a red caret where the tablet's cursor is. */
    static final class MirrorText extends TextView {
        int caret = -1;
        private final Paint caretPaint = new Paint();

        MirrorText(android.content.Context c) {
            super(c);
            caretPaint.setColor(Ui.RED);
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            Layout l = getLayout();
            if (l == null || caret < 0 || caret > length()) return;
            int line = l.getLineForOffset(caret);
            float x = l.getPrimaryHorizontal(caret) + getTotalPaddingLeft();
            float top = l.getLineTop(line) + getTotalPaddingTop(), bottom = l.getLineBottom(line) + getTotalPaddingTop();
            c.drawRect(x - 1.5f, top + 4, x + 1.5f, bottom - 4, caretPaint);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("write", MODE_PRIVATE);
        margin = Ui.dp(28);

        // Formatting toolbar: four on each side of the centre line.
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER);
        bar.setBackground(new Ui.Glass(-1, Ui.GLASS));
        bar.setPadding(Ui.dp(10), Ui.dp(4), Ui.dp(10), Ui.dp(4));
        View[] tools = {
                labelCircle("H1", () -> block(RichText.H1)),
                labelCircle("H2", () -> block(RichText.H2)),
                labelCircle("B", () -> inline(Typeface.BOLD)),
                labelCircle("I", () -> inline(Typeface.ITALIC)),
                circle(GlyphIcon.BULLETS, 0.42f, () -> block(RichText.BULLET)),
                circle(GlyphIcon.NUMBERS, 0.42f, () -> block(RichText.NUMBER)),
                circle(GlyphIcon.UNDO, 0.42f, this::undo),
                circle(GlyphIcon.REDO, 0.42f, this::redo)};
        int size = Ui.dp(44);
        for (int i = 0; i < tools.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, size);
            if (i > 0) p.leftMargin = Ui.dp(i == 4 ? 28 : 8);
            bar.addView(tools[i], p);
        }
        topBar(circle(GlyphIcon.BACK, 0.5f, this::leave), circle(GlyphIcon.SETTINGS, 0.44f, () -> openSheet(settings())), bar);

        FrameLayout card = new FrameLayout(this);
        card.setBackground(new Ui.Glass(Ui.dp(24), Ui.DARK_GLASS));
        editor = new EditText(this) {
            @Override
            protected void onSelectionChanged(int start, int end) {
                super.onSelectionChanged(start, end);
                if (mirrorNow != null) {
                    handler.removeCallbacks(mirrorNow);
                    handler.postDelayed(mirrorNow, 30);
                }
            }
        };
        editor.setBackground(null);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setTextColor(Ui.WHITE);
        editor.setHintTextColor(0x66FFFFFF);
        editor.setHint("Start writing...");
        editor.setTextSize(18);
        editor.setLineSpacing(0, 1.25f);
        editor.setPadding(Ui.dp(32), Ui.dp(28), Ui.dp(32), Ui.dp(28));
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        editor.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setSingleLine(false);
        editor.setHorizontallyScrolling(false);
        editor.setVerticalScrollBarEnabled(false);
        editor.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (applying) return;
                insertAt = start;
                inserted = s.subSequence(start, start + count).toString();
            }
            public void afterTextChanged(Editable e) {
                if (applying) return;
                applying = true;
                try {
                    afterEdit(e);
                } finally {
                    applying = false;
                }
                changed();
            }
        });
        card.addView(editor, match());
        int width = Math.min(Ui.dp(920), getResources().getDisplayMetrics().widthPixels - Ui.dp(56));
        FrameLayout.LayoutParams cp = at(width, -1, Gravity.CENTER_HORIZONTAL);
        cp.topMargin = Ui.dp(100);
        cp.bottomMargin = Ui.dp(100);
        root.addView(card, cp);

        FrameLayout count = new FrameLayout(this);
        count.setBackground(new Ui.Glass(-1, Ui.GLASS));
        count.setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
        words = new DotText(this, Ui.dp(2.6f), Ui.WHITE, false);
        count.addView(words, at(-2, -2, Gravity.CENTER));
        FrameLayout.LayoutParams wp = at(-2, Ui.dp(44), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        wp.bottomMargin = Ui.dp(32);
        root.addView(count, wp);

        finishLayout();
        loadDraft();
    }

    // ---------------------------------------------------------------- editing

    private void afterEdit(Editable e) {
        boolean enter = "\n".equals(inserted) && insertAt >= 0 && insertAt < e.length();
        if (enter) {
            int[] before = RichText.paragraph(e, insertAt);
            int type = RichText.blockAt(e, before[0]);
            boolean emptyItem = before[0] == before[1] && (type == RichText.BULLET || type == RichText.NUMBER);
            if (emptyItem) {
                // Enter on an empty list item ends the list instead of adding another item.
                e.delete(insertAt, insertAt + 1);
                RichText.normalize(e, margin);
                RichText.setBlock(e, before[0], RichText.NORMAL, margin);
                editor.setSelection(Math.min(before[0], e.length()));
                inserted = "";
                return;
            }
        }
        RichText.normalize(e, margin);
        if (enter) {
            int next = insertAt + 1;
            int[] after = RichText.paragraph(e, next);
            int type = RichText.blockAt(e, after[0]);
            // A new line after a heading is normal text again.
            if (after[0] == after[1] && (type == RichText.H1 || type == RichText.H2)) RichText.setBlock(e, after[0], RichText.NORMAL, margin);
        }
        inserted = "";
    }

    private void changed() {
        dirty = true;
        handler.removeCallbacks(mirrorNow);
        handler.postDelayed(mirrorNow, 40);
        handler.removeCallbacks(snapshotNow);
        handler.postDelayed(snapshotNow, 700);
        updateWords();
    }

    private void updateWords() {
        String t = editor.getText().toString().trim();
        int n = t.isEmpty() ? 0 : t.split("\\s+").length;
        words.setText(n + (n == 1 ? " WORD" : " WORDS"));
    }

    private void inline(int style) {
        Editable e = editor.getText();
        applying = true;
        try {
            RichText.toggleInline(e, editor.getSelectionStart(), editor.getSelectionEnd(), style);
        } finally {
            applying = false;
        }
        changed();
    }

    private void block(int type) {
        Editable e = editor.getText();
        applying = true;
        try {
            RichText.toggleBlock(e, editor.getSelectionStart(), editor.getSelectionEnd(), type, margin);
        } finally {
            applying = false;
        }
        changed();
    }

    // ---------------------------------------------------------------- undo

    private void snapshot() {
        handler.removeCallbacks(snapshotNow);
        SpannableStringBuilder copy = new SpannableStringBuilder(editor.getText());
        if (historyAt >= 0) {
            String last = RichText.toMarkdown(history.get(historyAt), false);
            if (last.equals(RichText.toMarkdown(copy, false))) return;
        }
        while (history.size() > historyAt + 1) {
            history.remove(history.size() - 1);
            historyCaret.remove(historyCaret.size() - 1);
        }
        history.add(copy);
        historyCaret.add(editor.getSelectionEnd());
        if (history.size() > 100) {
            history.remove(0);
            historyCaret.remove(0);
        }
        historyAt = history.size() - 1;
    }

    private void undo() {
        snapshot();
        if (historyAt > 0) restore(--historyAt);
    }

    private void redo() {
        if (historyAt < history.size() - 1) restore(++historyAt);
    }

    private void restore(int at) {
        applying = true;
        try {
            editor.setText(new SpannableStringBuilder(history.get(at)));
            editor.setSelection(Math.min(historyCaret.get(at), editor.length()));
        } finally {
            applying = false;
        }
        dirty = true;
        updateMirror();
        updateWords();
    }

    private void resetHistory() {
        history.clear();
        historyCaret.clear();
        historyAt = -1;
        snapshot();
    }

    // ---------------------------------------------------------------- monitor

    private float monitorTextPx() {
        int[] size = monitorSize();
        int level = prefs.getInt("size", 1);
        return MONITOR_SIZES[level] * Math.min(size[0], size[1]) / 1080f;
    }

    private void stage() {
        if (!ensureMonitor()) return;
        wantMonitor = true;
        boolean paper = prefs.getBoolean("paper", false);
        int[] size = monitorSize();
        float px = monitorTextPx();
        mirrorScale = px / editor.getTextSize();
        StageService.show(this, WriteActivity.class, ctx -> {
            FrameLayout f = new FrameLayout(ctx);
            f.setBackgroundColor(paper ? 0xFFF5F2EA : 0xFF111114);
            ScrollView scroll = new ScrollView(ctx);
            scroll.setVerticalScrollBarEnabled(false);
            MirrorText text = new MirrorText(ctx);
            text.setTextColor(paper ? 0xFF1A1A1A : 0xFFF2F2F2);
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
            text.setLineSpacing(0, 1.3f);
            text.setPadding(0, size[1] / 10, 0, size[1] / 2);
            scroll.addView(text);
            int column = Math.min(Math.round(px * 34), size[0] * 4 / 5);
            f.addView(scroll, new FrameLayout.LayoutParams(column, -1, Gravity.CENTER_HORIZONTAL));
            mirror = text;
            mirrorScroll = scroll;
            handler.post(this::updateMirror);
            return f;
        });
    }

    private void updateMirror() {
        if (mirror == null) return;
        mirror.setText(RichText.scaledCopy(editor.getText(), mirrorScale));
        mirror.caret = editor.getSelectionEnd();
        mirror.invalidate();
        mirror.post(() -> {
            Layout l = mirror == null ? null : mirror.getLayout();
            if (l == null) return;
            int line = l.getLineForOffset(Math.min(mirror.caret, mirror.length()));
            int y = l.getLineTop(line) + mirror.getTotalPaddingTop();
            int target = Math.max(0, y - (int) (mirrorScroll.getHeight() * 0.4f));
            if (Math.abs(target - mirrorScroll.getScrollY()) > l.getLineBottom(line) - l.getLineTop(line)) {
                mirrorScroll.smoothScrollTo(0, target);
            }
        });
    }

    private void stopShowing() {
        StageService.stop(this);
        wantMonitor = false;
        mirror = null;
        show("Stopped showing on the monitor");
    }

    // ---------------------------------------------------------------- files

    private void setDocument(SpannableStringBuilder text, String name, Uri uri, boolean own) {
        applying = true;
        try {
            editor.setText(text);
            editor.setSelection(editor.length());
        } finally {
            applying = false;
        }
        fileName = name;
        file = uri;
        ownFile = own;
        dirty = false;
        resetHistory();
        updateMirror();
        updateWords();
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        return "Document";
    }

    private static String stem(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private void openFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {DOCX, "text/markdown", "text/plain", "text/x-markdown", "application/octet-stream"});
        startActivityForResult(i, OPEN);
    }

    private void saveAs(boolean docx) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(docx ? DOCX : "text/markdown");
        i.putExtra(Intent.EXTRA_TITLE, stem(fileName) + (docx ? ".docx" : ".md"));
        startActivityForResult(i, docx ? SAVE_DOCX : SAVE_MD);
    }

    /** Saves over the file only if this app created it; anything opened from elsewhere gets "Save as". */
    private void save() {
        if (file != null && ownFile) write(file, fileName.toLowerCase().endsWith(".docx"));
        else openSheet(savePage());
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == OPEN) {
            read(uri);
        } else {
            fileName = displayName(uri);
            file = uri;
            ownFile = true;
            write(uri, request == SAVE_DOCX);
        }
    }

    private void read(Uri uri) {
        String name = displayName(uri);
        boolean docx = name.toLowerCase().endsWith(".docx");
        worker.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                SpannableStringBuilder text;
                if (docx) {
                    text = RichText.fromDocx(in, margin);
                } else {
                    java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                    byte[] chunk = new byte[16384];
                    for (int n; (n = in.read(chunk)) > 0; ) buffer.write(chunk, 0, n);
                    String body = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                    boolean markdown = name.toLowerCase().endsWith(".md") || name.toLowerCase().endsWith(".markdown");
                    text = markdown ? RichText.fromMarkdown(body, true, margin) : RichText.fromMarkdown(body.replace("\\", "\\\\").replace("*", "\\*").replace("_", "\\_"), false, margin);
                }
                handler.post(() -> {
                    setDocument(text, name, uri, false);
                    if (docx) show("Opened. Only text, headings, lists, bold and italic are kept; save as a new file.");
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not open this file: " + e.getMessage()));
            }
        });
    }

    private void write(Uri uri, boolean docx) {
        final SpannableStringBuilder copy = new SpannableStringBuilder(editor.getText());
        worker.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (docx) RichText.toDocx(copy, out);
                else out.write(RichText.toMarkdown(copy, true).getBytes(StandardCharsets.UTF_8));
                handler.post(() -> {
                    dirty = false;
                    show("Saved " + fileName);
                });
            } catch (Exception e) {
                handler.post(() -> show("Could not save: " + e.getMessage()));
            }
        });
    }

    /** Your writing is kept between visits, even if it was never saved to a file. */
    private void saveDraft() {
        try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "draft.md"))) {
            out.write(RichText.toMarkdown(editor.getText(), false).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
        prefs.edit().putString("name", fileName).putBoolean("dirty", dirty)
                .putString("uri", file == null ? null : file.toString()).putBoolean("own", ownFile).apply();
    }

    private void loadDraft() {
        File f = new File(getFilesDir(), "draft.md");
        String body = "";
        if (f.exists()) {
            try (InputStream in = new java.io.FileInputStream(f)) {
                byte[] all = new byte[(int) f.length()];
                int n = 0;
                while (n < all.length) {
                    int r = in.read(all, n, all.length - n);
                    if (r < 0) break;
                    n += r;
                }
                body = new String(all, 0, n, StandardCharsets.UTF_8);
            } catch (Exception ignored) { }
        }
        String uri = prefs.getString("uri", null);
        setDocument(RichText.fromMarkdown(body, false, margin), prefs.getString("name", "Untitled"),
                uri == null ? null : Uri.parse(uri), prefs.getBoolean("own", false));
        dirty = prefs.getBoolean("dirty", false);
    }

    // ---------------------------------------------------------------- settings, keys, leaving

    private Page savePage() {
        return new Page("SAVE AS", list -> {
            action(list, "Word document (.docx)", () -> {
                closeSheet();
                saveAs(true);
            });
            action(list, "Markdown (.md)", () -> {
                closeSheet();
                saveAs(false);
            });
        });
    }

    private Page settings() {
        return new Page("WRITE", list -> {
            if (file != null && ownFile) action(list, "Save " + fileName, () -> {
                closeSheet();
                save();
            });
            row(list, "Save as", "", () -> push(savePage()));
            action(list, "Open", () -> confirmThen(this::openFile));
            action(list, "New document", () -> confirmThen(() ->
                    setDocument(new SpannableStringBuilder(), "Untitled", null, false)));
            toggle(list, "Paper style on monitor", prefs.getBoolean("paper", false), on -> {
                prefs.edit().putBoolean("paper", on).apply();
                if (StageService.showing(WriteActivity.class)) stage();
            });
            row(list, "Text size on monitor", new String[] {"Small", "Medium", "Large"}[prefs.getInt("size", 1)],
                    () -> push(new Page("TEXT SIZE", l -> {
                        String[] names = {"Small", "Medium", "Large"};
                        for (int i = 0; i < names.length; i++) {
                            final int level = i;
                            choice(l, names[i], prefs.getInt("size", 1) == i, () -> {
                                prefs.edit().putInt("size", level).apply();
                                if (StageService.showing(WriteActivity.class)) stage();
                            });
                        }
                    })));
            if (StageService.showing(WriteActivity.class)) {
                danger(list, "Stop showing on monitor", () -> {
                    stopShowing();
                    closeSheet();
                });
            } else {
                action(list, "Show on monitor", () -> {
                    closeSheet();
                    stage();
                });
            }
        });
    }

    /** Runs the action now, or after asking if there are unsaved changes. */
    private void confirmThen(Runnable action) {
        if (!dirty || editor.length() == 0) {
            closeSheet();
            action.run();
            return;
        }
        push(new Page("UNSAVED CHANGES", l -> {
            danger(l, "Discard changes", () -> {
                closeSheet();
                action.run();
            });
            action(l, "Keep editing", this::pop);
        }));
    }

    private void leave() {
        // The draft is kept automatically, so leaving never loses writing.
        finish();
    }

    @Override
    protected boolean onKey(KeyEvent e) {
        if (!e.isCtrlPressed()) return false;
        int code = e.getKeyCode();
        boolean shift = e.isShiftPressed(), alt = e.isAltPressed();
        boolean used = code == KeyEvent.KEYCODE_B || code == KeyEvent.KEYCODE_I || code == KeyEvent.KEYCODE_Z
                || code == KeyEvent.KEYCODE_Y || code == KeyEvent.KEYCODE_S || code == KeyEvent.KEYCODE_O
                || code == KeyEvent.KEYCODE_N || (alt && (code == KeyEvent.KEYCODE_1 || code == KeyEvent.KEYCODE_2 || code == KeyEvent.KEYCODE_0))
                || (shift && (code == KeyEvent.KEYCODE_8 || code == KeyEvent.KEYCODE_7));
        if (!used || e.getAction() != KeyEvent.ACTION_DOWN) return used;
        switch (code) {
            case KeyEvent.KEYCODE_B: inline(Typeface.BOLD); break;
            case KeyEvent.KEYCODE_I: inline(Typeface.ITALIC); break;
            case KeyEvent.KEYCODE_Z: if (shift) redo(); else undo(); break;
            case KeyEvent.KEYCODE_Y: redo(); break;
            case KeyEvent.KEYCODE_S: save(); break;
            case KeyEvent.KEYCODE_O: confirmThen(this::openFile); break;
            case KeyEvent.KEYCODE_N: confirmThen(() -> setDocument(new SpannableStringBuilder(), "Untitled", null, false)); break;
            case KeyEvent.KEYCODE_1: block(RichText.H1); break;
            case KeyEvent.KEYCODE_2: block(RichText.H2); break;
            case KeyEvent.KEYCODE_0: setParagraphNormal(); break;
            case KeyEvent.KEYCODE_8: block(RichText.BULLET); break;
            case KeyEvent.KEYCODE_7: block(RichText.NUMBER); break;
            default: break;
        }
        return true;
    }

    private void setParagraphNormal() {
        Editable e = editor.getText();
        applying = true;
        try {
            RichText.setBlock(e, RichText.paragraph(e, editor.getSelectionStart())[0], RichText.NORMAL, margin);
        } finally {
            applying = false;
        }
        changed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (wantMonitor && !StageService.showing(WriteActivity.class) && PlayerService.monitor(this) != null
                && android.provider.Settings.canDrawOverlays(this)) {
            mirror = null;
            stage();
        }
    }

    @Override
    protected void onPause() {
        saveDraft();
        super.onPause();
    }
}
