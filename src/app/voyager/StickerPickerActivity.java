package app.voyager;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Chooses a sticker: your own first, then the built-in pack by category, or by searching names
 * ("cat", "heart", "birthday"). "Make your own" turns a photo into a sticker.
 */
public class StickerPickerActivity extends GlassActivity {
    static final String RESULT = StickerMakerActivity.RESULT;
    private static final int MAKE = 2;

    private final ArrayList<Stickers.Sticker> shown = new ArrayList<>();
    private final ArrayList<TextView> tabs = new ArrayList<>();
    private GridView grid;
    private EditText search;
    private TextView none;
    private int tab = 1;
    private boolean mineTab;
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(10 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final Adapter adapter = new Adapter();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        View spacer = new View(this);
        spacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        topBar(circle(GlyphIcon.BACK, 0.5f, this::finish), spacer, null);
        title.setText("Stickers");
        subtitle.setText("Built in, and your own");

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int width = getResources().getDisplayMetrics().widthPixels;
        int pad = Ui.dp(Ui.compact(this) ? 16 : 32);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(new Ui.Glass(-1, Ui.GLASS));
        bar.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        bar.addView(new GlyphIcon(this, GlyphIcon.SEARCH, false, 0.5f), new LinearLayout.LayoutParams(Ui.dp(34), Ui.dp(34)));
        search = new EditText(this);
        search.setHint("Search stickers");
        search.setHintTextColor(0x80FFF1E0);
        search.setTextColor(Ui.WHITE);
        search.setTextSize(16);
        search.setSingleLine(true);
        search.setBackground(null);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { refresh(); }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, -2, 1);
        sp.leftMargin = Ui.dp(6);
        bar.addView(search, sp);
        column.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(50)));

        // Tabs: yours, then each category of the pack.
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setPadding(0, Ui.dp(12), 0, Ui.dp(8));
        List<Stickers.Group> pack = Stickers.pack(this);
        addTab(tabRow, "Yours", 0);
        for (int i = 0; i < pack.size(); i++) addTab(tabRow, pack.get(i).name, i + 1);
        tabScroll.addView(tabRow);
        column.addView(tabScroll, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout body = new FrameLayout(this);
        grid = new GridView(this);
        int cell = Ui.dp(Ui.compact(this) ? 76 : 96);
        grid.setColumnWidth(cell);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalSpacing(Ui.dp(6));
        grid.setHorizontalSpacing(Ui.dp(6));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setVerticalScrollBarEnabled(false);
        grid.setClipToPadding(false);
        grid.setPadding(0, Ui.dp(6), 0, Ui.dp(40));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> choose(pos));
        grid.setOnItemLongClickListener((p, v, pos, id) -> {
            Stickers.Sticker s = item(pos);
            if (s != null && s.id.startsWith("mine:")) openSheet(deletePage(s));
            return true;
        });
        body.addView(grid, match());
        none = text(15, 0x99FFF1E0, false);
        none.setSingleLine(false);
        none.setVisibility(View.GONE);
        body.addView(none, at(-1, -2, Gravity.CENTER));
        column.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        FrameLayout.LayoutParams cp = at(Math.min(width - 2 * pad, Ui.dp(1100)), -1, Gravity.CENTER_HORIZONTAL);
        cp.topMargin = Ui.dp(100);
        root.addView(column, cp);
        finishLayout();
        selectTab(Stickers.mine(this).isEmpty() ? 1 : 0);
    }

    private void addTab(LinearLayout row, String name, int index) {
        TextView t = text(14, Ui.WHITE, false);
        t.setText(name);
        t.setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(16), Ui.dp(8));
        Ui.pressable(t, 0.94f, () -> selectTab(index));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin = Ui.dp(8);
        row.addView(t, p);
        tabs.add(t);
    }

    void selectTab(int index) {
        tab = index;
        for (int i = 0; i < tabs.size(); i++) {
            boolean on = i == index;
            tabs.get(i).setBackground(new Ui.Glass(-1, on ? (Ui.OCHRE & 0x00FFFFFF) | 0x55000000 : Ui.GLASS));
            tabs.get(i).setTextColor(on ? Ui.WHITE : 0xB3FFF1E0);
        }
        if (search.getText().length() > 0) search.setText("");
        else refresh();
    }

    private void refresh() {
        shown.clear();
        String q = search.getText().toString().trim();
        mineTab = q.isEmpty() && tab == 0;
        if (!q.isEmpty()) shown.addAll(Stickers.search(this, q));
        else if (tab == 0) shown.addAll(Stickers.mine(this));
        else shown.addAll(Stickers.pack(this).get(tab - 1).items);
        none.setVisibility(!mineTab && shown.isEmpty() ? View.VISIBLE : View.GONE);
        none.setText("No stickers called “" + q + "”");
        adapter.notifyDataSetChanged();
        grid.setSelection(0);
    }

    /** The sticker in a cell; on the Yours tab the first cell is "Make your own". */
    private Stickers.Sticker item(int pos) {
        int i = mineTab ? pos - 1 : pos;
        return i >= 0 && i < shown.size() ? shown.get(i) : null;
    }

    void choose(int pos) {
        if (mineTab && pos == 0) {
            startActivityForResult(new Intent(this, StickerMakerActivity.class), MAKE);
            return;
        }
        Stickers.Sticker s = item(pos);
        if (s == null) return;
        setResult(RESULT_OK, new Intent().putExtra(RESULT, s.id));
        finish();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == MAKE && result == RESULT_OK && data != null && data.getStringExtra(RESULT) != null) {
            setResult(RESULT_OK, new Intent().putExtra(RESULT, data.getStringExtra(RESULT)));
            finish();
        } else if (request == MAKE) {
            refresh();
        }
    }

    private Page deletePage(Stickers.Sticker s) {
        return new Page("Your sticker", list -> danger(list, "Delete this sticker", () -> {
            Stickers.delete(this, s.id);
            thumbs.remove(s.id);
            closeSheet();
            refresh();
        }));
    }

    List<Stickers.Sticker> shownForTest() { return shown; }

    /** A small picture for the grid: the pack's at half size, decoded on the main thread. */
    private Bitmap thumb(String id) {
        Bitmap b = thumbs.get(id);
        if (b != null) return b;
        if (id.startsWith("pack:")) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            try (InputStream in = getAssets().open("stickers/" + id.substring(5) + ".webp")) {
                b = BitmapFactory.decodeStream(in, null, o);
            } catch (Exception e) {
                Ui.warn("Sticker unreadable", e);
            }
        } else {
            Bitmap full = Stickers.load(this, id);
            if (full != null) {
                float s = Math.min(1f, 192f / Math.max(full.getWidth(), full.getHeight()));
                b = Bitmap.createScaledBitmap(full, Math.max(1, Math.round(full.getWidth() * s)), Math.max(1, Math.round(full.getHeight() * s)), true);
            }
        }
        if (b != null) thumbs.put(id, b);
        return b;
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return shown.size() + (mineTab ? 1 : 0); }
        public Object getItem(int p) { return item(p); }
        public long getItemId(int p) { return p; }

        public View getView(int pos, View convert, ViewGroup parent) {
            FrameLayout cell = convert instanceof FrameLayout ? (FrameLayout) convert : null;
            if (cell == null) {
                cell = new FrameLayout(StickerPickerActivity.this);
                cell.setBackground(new Ui.Glass(Ui.dp(18), 0x14FFE6CC));
                ImageView img = new ImageView(StickerPickerActivity.this);
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int pad = Ui.dp(10);
                img.setPadding(pad, pad, pad, pad);
                cell.addView(img, new FrameLayout.LayoutParams(-1, -1));
                TextView words = text(12, Ui.WHITE, false);
                words.setSingleLine(false);
                cell.addView(words, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
                int size = ((GridView) parent).getColumnWidth();
                cell.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, size > 0 ? size : Ui.dp(88)));
            }
            ImageView img = (ImageView) cell.getChildAt(0);
            TextView words = (TextView) cell.getChildAt(1);
            if (mineTab && pos == 0) {
                img.setImageBitmap(null);
                words.setVisibility(View.VISIBLE);
                words.setText("＋\nMake your own");
                cell.setContentDescription("Make your own sticker from a photo");
            } else {
                Stickers.Sticker s = item(pos);
                words.setVisibility(View.GONE);
                img.setImageBitmap(s == null ? null : thumb(s.id));
                cell.setContentDescription(s == null ? null : s.name);
            }
            return cell;
        }
    }
}
