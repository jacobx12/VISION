package sk.vision.assistant;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;
import android.content.IntentFilter;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Home-screen widget: status + tap for voice, long layout tap opens app. */
public class WidgetProvider extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        Store store = new Store(context);
        for (int id : ids) {
            RemoteViews views = new RemoteViews(context.getPackageName(),
                    R.layout.widget_ultron);
            boolean en = "en".equals(store.lastLang());
            views.setTextViewText(R.id.widget_title,
                    store.assistantName().toUpperCase(Locale.ROOT));
            int battery = -1;
            try {
                Intent i = context.registerReceiver(null,
                        new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (i != null) {
                    int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    if (level >= 0 && scale > 0) battery = level * 100 / scale;
                }
            } catch (Exception ignored) {}
            String time = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date());
            int reminders = store.reminders().size();
            views.setTextViewText(R.id.widget_status,
                    time + (battery >= 0 ? " · " + battery + " %" : "")
                            + " · " + reminders + (en ? " reminders" : " pripomienok"));
            views.setTextViewText(R.id.widget_hint,
                    en ? "Tap for voice briefing" : "Ťukni pre hlasový briefing");
            Intent open = new Intent(context, MainActivity.class);
            open.setAction("sk.vision.assistant.VOICE");
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(context, id, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widget_title, pi);
            views.setOnClickPendingIntent(R.id.widget_status, pi);
            views.setOnClickPendingIntent(R.id.widget_hint, pi);
            manager.updateAppWidget(id, views);
        }
    }
}
