package app.voyager;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.widget.RemoteViews;

/** Home-screen widget: Today's date and what is coming up. */
public class AgendaWidget extends Widgets.Provider {
    @Override
    RemoteViews build(Context c, AppWidgetManager m, int id) { return Widgets.agenda(c, m, id); }
}
