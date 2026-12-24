package app.voyager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.view.View;
import android.widget.EditText;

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
import java.util.ArrayList;
import java.util.List;

/** Notes: saving, checklists, search, Recently deleted, and the screen. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NotesTest {
    private ActivityController<NotesActivity> controller;

    @After
    public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    private static void idle() {
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
    }

    @Test
    public void storeKeepsNotesAndChecklists() throws Exception {
        File f = File.createTempFile("notes", ".json");
        f.delete();
        NotesStore s = new NotesStore(f);
        NotesStore.Note a = s.create(false);
        a.title = "Shopping";
        a.body = "- milk\n[x] bread\n\n• eggs";
        a.setChecklist(true);
        assertEquals(3, a.items.size());
        assertEquals("milk", a.items.get(0).text);
        assertTrue(a.items.get(1).done);
        assertEquals("[ ] milk\n[x] bread\n[ ] eggs", a.asText().substring("Shopping\n\n".length()).trim());
        NotesStore.Note b = s.create(false);
        b.title = "Ideas";
        b.body = "A voyage to Jupiter";
        b.pinned = true;
        b.modified = 1;
        NotesStore.Note empty = s.create(false);
        assertTrue(empty.isEmpty());
        s.dropEmpty();
        s.save();

        NotesStore again = new NotesStore(f);
        assertEquals(2, again.notes.size());
        List<NotesStore.Note> shown = again.shown("", false);
        assertEquals("pinned first even when older", "Ideas", shown.get(0).title);
        assertEquals(1, again.shown("JUPITER", false).size());
        assertEquals("finds checklist items", 1, again.shown("bread", false).size());
        NotesStore.Note ideas = again.shown("", false).get(0);
        again.delete(ideas);
        assertEquals(1, again.shown("", false).size());
        assertEquals(1, again.shown("", true).size());
        again.restore(ideas);
        assertEquals(2, again.shown("", false).size());
        // Back to text keeps the ticks.
        NotesStore.Note list = again.shown("Shopping", false).get(0);
        list.setChecklist(false);
        assertEquals("milk\n[x] bread\neggs", list.body);

        // Deleted more than 30 days ago: gone the next time the notes are read.
        again.delete(ideas);
        ideas.deleted = System.currentTimeMillis() - NotesStore.KEEP_DELETED - 1000;
        again.save();
        assertEquals(1, new NotesStore(f).notes.size());

        NotesStore.Note imported = again.fromText("Packing", "[ ] passport\n[x] charger\n[ ] socks\n");
        assertTrue(imported.checklist);
        assertEquals(3, imported.items.size());
    }

    private NotesActivity start() {
        android.content.Context c = RuntimeEnvironment.getApplication();
        new File(c.getFilesDir(), "notes.json").delete();
        NotesStore s = NotesStore.open(c);
        String[][] notes = {
                {"Trip to Crete", "Ferry leaves Piraeus at 21:00. Book the cabin early, and the car if we take it. Ask Eleni about the house near Chania."},
                {"", "Call the plumber about the kitchen tap"},
                {"Book ideas", "The long voyage home\nA map of the outer planets\nLetters from Ithaca"},
                {"Quote", "\"We are all in the gutter, but some of us are looking at the stars.\""}};
        int[] colors = {NotesStore.COLORS[4], 0, NotesStore.COLORS[1], NotesStore.COLORS[5]};
        for (int i = 0; i < notes.length; i++) {
            NotesStore.Note n = s.create(false);
            n.title = notes[i][0];
            n.body = notes[i][1];
            n.color = colors[i];
            n.pinned = i == 2;
        }
        NotesStore.Note list = s.create(true);
        list.title = "Groceries";
        String[] items = {"Olive oil", "Feta", "Tomatoes", "Bread", "Oranges"};
        for (int i = 0; i < items.length; i++) list.items.add(new NotesStore.Item(items[i], i == 3));
        list.color = NotesStore.COLORS[3];
        s.save();
        RuntimeEnvironment.setQualifiers("w400dp-h860dp-xhdpi");
        controller = Robolectric.buildActivity(NotesActivity.class).setup();
        idle();
        return controller.get();
    }

    @Test
    public void listNoteAndChecklist() throws Exception {
        NotesActivity a = start();
        CalendarTest.shot(a, "notes-list");
        a.setQuery("crete");
        idle();
        ArrayList<View> cards = new ArrayList<>();
        find(a.getWindow().getDecorView(), cards);
        assertEquals(1, cards.size());
        a.setQuery("");
        idle();

        NotesStore.Note groceries = a.store().shown("Groceries", false).get(0);
        a.open(groceries);
        idle();
        CalendarTest.shot(a, "notes-checklist");
        NotesStore.Note trip = a.store().shown("Crete", false).get(0);
        a.close();
        a.open(trip);
        idle();
        CalendarTest.shot(a, "notes-note");

        // Typing changes the note and is saved.
        EditText body = null;
        ArrayList<View> fields = new ArrayList<>();
        collect(a.getWindow().getDecorView(), fields);
        for (View v : fields) if (((EditText) v).getText().toString().startsWith("Ferry")) body = (EditText) v;
        body.append(" Pack sunscreen.");
        a.close();
        assertNull(a.current());
        NotesStore fresh = NotesStore.open(RuntimeEnvironment.getApplication());
        assertTrue(fresh.shown("sunscreen", false).size() == 1);

        // A new note left empty is not kept.
        int before = a.store().notes.size();
        a.open(a.store().create(false));
        a.close();
        assertEquals(before, a.store().notes.size());
    }

    private static void find(View v, ArrayList<View> out) {
        if (v.getContentDescription() != null && v.getContentDescription().toString().startsWith("Note ") && v.isShown()) out.add(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) find(g.getChildAt(i), out);
        }
    }

    private static void collect(View v, ArrayList<View> out) {
        if (v instanceof EditText && v.isShown()) out.add(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }
}
