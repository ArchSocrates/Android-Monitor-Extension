package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.provider.OpenableColumns;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Files: Home, folders, search, stars, rename, copy, move, delete, the provider, and Open with. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FilesTest {
    private ActivityController<FilesActivity> controller;

    /**
     * Decodes a picture on the main thread first. Robolectric's native graphics set themselves
     * up on the first decode, and fail if that happens on a background thread, as Files'
     * thumbnails do. (Real Android has no such limit.)
     */
    @org.junit.Before
    public void warmUpGraphics() {
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, png);
        android.graphics.BitmapFactory.decodeByteArray(png.toByteArray(), 0, png.size());
    }

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
        FilesActivity.accessForTest = null;
    }

    private static void idle() throws Exception {
        for (int i = 0; i < 12; i++) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
            Thread.sleep(60);
        }
    }

    private static void write(File f, String text) throws Exception {
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes("UTF-8"));
        }
    }

    private static void picture(File f, int color) throws Exception {
        f.getParentFile().mkdirs();
        Bitmap b = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.JPEG, 90, out);
        }
    }

    private FilesActivity start(Intent intent) throws Exception {
        RuntimeEnvironment.setQualifiers("w400dp-h860dp-xhdpi");
        controller = intent == null ? Robolectric.buildActivity(FilesActivity.class).setup()
                : Robolectric.buildActivity(FilesActivity.class, intent).setup();
        idle();
        return controller.get();
    }

    private static List<String> names(FilesActivity a) {
        ArrayList<String> out = new ArrayList<>();
        for (FilesActivity.Item i : a.shown()) out.add(i.name);
        return out;
    }

    private static File storage() { return Environment.getExternalStorageDirectory(); }

    private static void fill() throws Exception {
        File s = storage();
        write(new File(s, "Documents/Plan.docx"), "not really word");
        write(new File(s, "Documents/Notes.txt"), "hello");
        write(new File(s, "Documents/Budget.pdf"), "%PDF-1.4 not really");
        write(new File(s, "Download/song.mp3"), "la la");
        write(new File(s, "Download/archive.zip"), "PK");
        picture(new File(s, "DCIM/Camera/beach.jpg"), 0xFF4F86B8);
        picture(new File(s, "Pictures/sunset.png"), 0xFFE0913C);
        write(new File(s, ".hidden/secret.txt"), "shh");
        new File(s, "Movies").mkdirs();
        new File(s, "Music").mkdirs();
    }

    @Test
    public void browseSearchStarAndTidy() throws Exception {
        fill();
        FilesActivity.accessForTest = true;
        FilesActivity a = start(null);
        assertEquals(FilesActivity.HOME, a.placeType());
        CalendarTest.shot(a, "files-home");

        // A folder, sorted by name, folders first.
        a.openFolder(new File(storage(), "Documents"));
        idle();
        assertEquals(List.of("Budget.pdf", "Notes.txt", "Plan.docx"), names(a));
        CalendarTest.shot(a, "files-folder");

        // Search finds files anywhere, but not in hidden folders.
        a.setQuery("e");
        idle();
        List<String> found = names(a);
        assertTrue(found.toString(), found.contains("beach.jpg") && found.contains("Notes.txt") && found.contains("sunset.png"));
        assertFalse(found.contains("secret.txt"));
        a.setQuery("");
        idle();

        // A category.
        a.openCategory(0);
        idle();
        assertEquals(2, a.shown().size());
        a.setGrid(true);
        idle();
        CalendarTest.shot(a, "files-images-grid");
        a.setGrid(false);

        // Stars.
        File notes = new File(storage(), "Documents/Notes.txt");
        a.setStarred(notes, true);
        assertTrue(a.isStarred(notes));
        a.goStarred();
        idle();
        assertEquals(List.of("Notes.txt"), names(a));

        // Rename keeps the star; a taken name is refused.
        assertEquals("Something here already has that name", a.rename(notes, "Plan.docx"));
        assertNull(a.rename(notes, "Ideas.txt"));
        File ideas = new File(storage(), "Documents/Ideas.txt");
        assertTrue(ideas.exists());
        assertTrue(a.isStarred(ideas));

        // Copy into the same folder gets a new name; move goes elsewhere.
        File docs = new File(storage(), "Documents");
        assertNull(a.transfer(ideas, docs, false));
        assertTrue(new File(docs, "Ideas (2).txt").exists());
        File dl = new File(storage(), "Download");
        assertNull(a.transfer(new File(docs, "Ideas (2).txt"), dl, true));
        assertTrue(new File(dl, "Ideas (2).txt").exists());
        assertFalse(new File(docs, "Ideas (2).txt").exists());
        // A folder with what is in it.
        assertNull(a.transfer(docs, new File(storage(), "Movies"), false));
        assertTrue(new File(storage(), "Movies/Documents/Plan.docx").exists());

        // Copy and paste through the screen.
        a.setClip(new File(dl, "song.mp3"), false);
        a.openFolder(new File(storage(), "Music"));
        idle();
        a.paste();
        idle();
        assertTrue(new File(storage(), "Music/song.mp3").exists());
        assertTrue(new File(dl, "song.mp3").exists());

        // Delete, folders too.
        assertTrue(a.delete(new File(storage(), "Movies/Documents")));
        assertFalse(new File(storage(), "Movies/Documents").exists());

        // The menu for a file.
        a.openFolder(docs);
        idle();
        a.openItemSheet(a.shown().get(0));
        idle();
        CalendarTest.shot(a, "files-menu");
    }

    @Test
    public void withoutAccessItAsks() throws Exception {
        FilesActivity.accessForTest = false;
        FilesActivity a = start(null);
        assertFalse(a.hasAccess());
        CalendarTest.shot(a, "files-no-access");
    }

    @Test
    public void providerAndOpenWith() throws Exception {
        fill();
        android.content.Context c = RuntimeEnvironment.getApplication();
        Robolectric.setupContentProvider(FileShare.class, FileShare.AUTHORITY);
        File pdf = new File(storage(), "Documents/Budget.pdf");
        Uri u = FileShare.uriFor(pdf);
        assertEquals(pdf, FileShare.fileFor(u));
        assertEquals("application/pdf", c.getContentResolver().getType(u));
        try (Cursor cur = c.getContentResolver().query(u, null, null, null, null)) {
            assertNotNull(cur);
            assertTrue(cur.moveToFirst());
            assertEquals("Budget.pdf", cur.getString(cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)));
            assertEquals(pdf.length(), cur.getLong(cur.getColumnIndex(OpenableColumns.SIZE)));
        }
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            assertEquals('%', in.read());
        }
        // Names with spaces and odd letters survive the trip.
        File odd = new File(storage(), "Documents/Trip #2 & más.txt");
        write(odd, "x");
        assertEquals(odd, FileShare.fileFor(FileShare.uriFor(odd)));
        // Files outside the storage are not served.
        boolean refused = false;
        try {
            c.getContentResolver().openInputStream(FileShare.uriFor(new File("/proc/version"))).close();
        } catch (Exception e) {
            refused = true;
        }
        assertTrue(refused);

        // Which tool opens what.
        assertEquals(PdfActivity.class, FilesActivity.screenFor("application/pdf", "a.pdf"));
        assertEquals(DrawActivity.class, FilesActivity.screenFor("image/openraster", "a.ora"));
        assertEquals(CalendarActivity.class, FilesActivity.screenFor(null, "x.ics"));
        assertEquals(PlayerActivity.class, FilesActivity.screenFor("video/mp4", "a.mp4"));
        assertEquals(WriteActivity.class, FilesActivity.screenFor(null, "a.docx"));
        assertNull(FilesActivity.screenFor("application/zip", "a.zip"));

        // File managers offer Voyager for these kinds of file.
        PackageManager pm = c.getPackageManager();
        String[][] cases = {{"application/pdf", "PdfActivity"}, {"image/jpeg", "PhotoActivity"}, {"video/mp4", "PlayerActivity"},
                {"application/vnd.openxmlformats-officedocument.wordprocessingml.document", "WriteActivity"},
                {"text/plain", "WriteActivity"}, {"image/openraster", "DrawActivity"}, {"text/calendar", "CalendarActivity"}};
        for (String[] k : cases) {
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/y"), k[0]);
            List<ResolveInfo> r = pm.queryIntentActivities(view, 0);
            boolean ours = false;
            for (ResolveInfo i : r) if (i.activityInfo.name.endsWith("." + k[1])) ours = true;
            assertTrue(k[0] + " opens in " + k[1], ours);
        }
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        boolean picker = false;
        for (ResolveInfo i : pm.queryIntentActivities(pick, 0)) if (i.activityInfo.name.endsWith(".FilesActivity")) picker = true;
        assertTrue(picker);
    }

    @Test
    public void otherAppsCanPickAFile() throws Exception {
        fill();
        FilesActivity.accessForTest = true;
        FilesActivity a = start(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"));
        a.openFolder(new File(storage(), "Download"));
        idle();
        assertTrue("only pictures are offered", a.shown().isEmpty());
        a.openFolder(new File(storage(), "Pictures"));
        idle();
        assertEquals(1, a.shown().size());
        a.openItem(a.shown().get(0));
        assertTrue(a.isFinishing());
        Intent result = shadowOf(a).getResultIntent();
        assertEquals(new File(storage(), "Pictures/sunset.png"), FileShare.fileFor(result.getData()));
    }
}
