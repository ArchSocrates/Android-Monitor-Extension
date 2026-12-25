package app.voyager;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.widget.RemoteViews;

/** Home-screen widget: This month, with dots for events. */
public class MonthWidget extends Widgets.Provider {
    @Override
    RemoteViews build(Context c, AppWidgetManager m, int id) { return Widgets.month(c, m, id); }
}
