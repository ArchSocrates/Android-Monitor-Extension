package app.voyager;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.widget.RemoteViews;

/** Home-screen widget: Pinned and recent notes. */
public class NotesWidget extends Widgets.Provider {
    @Override
    RemoteViews build(Context c, AppWidgetManager m, int id) { return Widgets.notes(c, m, id); }
}
