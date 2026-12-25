package app.voyager;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Calendar reminders. One alarm is set for the soonest reminder; when it goes off, every
 * reminder due since the last one is shown as a notification and the next alarm is set.
 * After a restart of the phone the alarm is set again.
 */
public class CalendarAlarm extends BroadcastReceiver {
    private static final String FIRE = "app.voyager.CALENDAR_REMINDER";
    private static final String CHANNEL = "calendar";
    /** Reminders more than this late (the phone was off) are skipped. */
    private static final long STALE = 6 * 3_600_000L;

    @Override
    public void onReceive(Context c, Intent i) {
        if (FIRE.equals(i.getAction())) fire(c);
        schedule(c);
        // The clock, time zone or app changed: today may be another day for the widgets.
        if (!FIRE.equals(i.getAction())) Widgets.refreshAll(c);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("calendar", Context.MODE_PRIVATE);
    }

    /** Shows the reminders due since the last check. */
    static void fire(Context c) {
        long now = System.currentTimeMillis();
        long last = prefs(c).getLong("checked", now - 60_000L);
        last = Math.max(last, now - STALE);
        CalendarStore store = CalendarStore.open(c);
        List<long[]> due = store.reminders(last, now + 30_000L);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null && !due.isEmpty()) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Calendar reminders", NotificationManager.IMPORTANCE_HIGH));
            DateTimeFormatter time = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm");
            for (long[] r : due) {
                CalendarStore.Event e = store.find(r[1]);
                if (e == null) continue;
                String when = e.allDay ? "All day, " + store.dateOf(r[2]).format(DateTimeFormatter.ofPattern("EEE d MMM"))
                        : store.timeOf(r[2]).format(time);
                if (!e.place.isEmpty()) when += " · " + e.place;
                Intent open = new Intent(c, CalendarActivity.class).putExtra(CalendarActivity.DAY, r[2])
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent tap = PendingIntent.getActivity(c, (int) r[1], open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification n = new Notification.Builder(c, CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
                        .setContentTitle(e.title.isEmpty() ? "Event" : e.title)
                        .setContentText(when)
                        .setCategory(Notification.CATEGORY_REMINDER)
                        .setContentIntent(tap)
                        .setAutoCancel(true)
                        .build();
                try {
                    nm.notify((int) (r[1] * 31 + r[2] / 60_000L), n);
                } catch (SecurityException denied) {
                    Ui.warn("Notifications are off for Voyager", denied);
                }
            }
        }
        prefs(c).edit().putLong("checked", now + 30_000L).apply();
    }

    /** Sets the alarm for the next reminder, or clears it if there is none in the next month. */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        Intent i = new Intent(c, CalendarAlarm.class).setAction(FIRE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long now = System.currentTimeMillis();
        long checked = Math.max(prefs(c).getLong("checked", now), now);
        List<long[]> next = CalendarStore.open(c).reminders(checked, now + 31L * 86_400_000L);
        if (next.isEmpty()) {
            am.cancel(pi);
            return;
        }
        long at = next.get(0)[0];
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }
}
