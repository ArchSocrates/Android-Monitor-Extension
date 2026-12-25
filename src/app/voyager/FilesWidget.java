package app.voyager;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.widget.RemoteViews;

/** Home-screen widget: Search, quick actions and recent files, like Drive's widget. */
public class FilesWidget extends Widgets.Provider {
    @Override
    RemoteViews build(Context c, AppWidgetManager m, int id) { return Widgets.files(c, m, id); }
}
