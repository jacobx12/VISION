package sk.vision.assistant;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.List;

/** Proactive monitor (v2.8): periodic background checks with
 *  checkpoints, quiet hours and dedup cooldown. Events are grouped
 *  into one notification (no spam) and logged; nothing is sent or
 *  executed — Používateľ approves from the „Mám návrh“ cards / Dve
 *  správy. „Zavolaj mi“ = full-screen alert for high urgency when
 *  Používateľ enabled it; a real phone call would need a paid
 *  number/service (stated honestly in UI). */
public final class MonitorReceiver extends BroadcastReceiver {
    public static final String CH_MONITOR = "ultron_monitor";
    private static final int REQUEST = 880001;
    private static final long COOLDOWN_MS = 6L * 3600_000L;

    public static void schedule(Context ctx) {
        try {
            Store store = new Store(ctx);
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, MonitorReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, REQUEST, i,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            if (!store.getBool("monitor_on", false)
                    || "off".equals(store.get("proactivity", "normal"))) {
                am.cancel(pi);
                return;
            }
            int mins = Math.max(30, store.getInt("monitor_interval_min", 120));
            long at = System.currentTimeMillis() + mins * 60000L;
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception ignored) {}
    }

    @Override public void onReceive(Context ctx, Intent intent) {
        final Context app = ctx.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                runCheck(app, false);
            } catch (Exception ignored) {
            } finally {
                schedule(app);
                pending.finish();
            }
        }).start();
    }

    /** One monitor pass. Returns grouped text ("" when nothing new).
     *  manual=true ignores quiet hours/cooldown for the test button. */
    public static String runCheck(Context ctx, boolean manual) {
        Store store = new Store(ctx);
        boolean en = "en".equals(store.lastLang());
        String level = store.get("proactivity", "normal");
        if (!manual && (!store.getBool("monitor_on", false)
                || "off".equals(level))) {
            return "";
        }
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean quiet = Proactive.inQuietHours(hour,
                store.getInt("quiet_from", 22), store.getInt("quiet_to", 7));
        Proactive.Inputs in = gather(ctx, store);
        List<Proactive.Event> events = Proactive.evaluate(in, level, en);
        // 3.2 sensor rules (battery/storage) via Batch.sensorAlerts;
        // rain probability / silent-device hours are not measured
        // here, so they are passed as unknown (-1 / 0), never faked
        try {
            int storageUsedPct = -1;
            try {
                android.os.StatFs sf = new android.os.StatFs(
                        android.os.Environment.getDataDirectory()
                                .getPath());
                long total = sf.getTotalBytes();
                if (total > 0) {
                    storageUsedPct = (int) (100
                            - sf.getAvailableBytes() * 100 / total);
                }
            } catch (Exception ignored) {}
            boolean batteryEvent = false;
            for (Proactive.Event e : events) {
                if ("battery".equals(e.kind)) batteryEvent = true;
            }
            for (String alert : Batch.sensorAlerts(in.batteryPct,
                    in.charging, storageUsedPct, -1, 0, en)) {
                boolean isBattery = alert.startsWith("Batéria")
                        || alert.startsWith("Battery");
                if (isBattery && batteryEvent) continue; // no dupes
                events.add(new Proactive.Event("sensor",
                        en ? "Sensor" : "Senzor", alert, "batch",
                        Proactive.URG_NORMAL,
                        "sensor:" + alert.hashCode()));
            }
        } catch (Exception ignored) {}
        // 3.3 presence (Jarvis pattern): arrival/departure by home
        // Wi-Fi or geofence, only when Používateľ enabled it
        try {
            if (store.getBool("presence_on", false)) {
                String prev = store.get("presence_state", "unknown");
                String out = Batch33Ui.checkPresence(ctx, store, en);
                String nowState = store.get("presence_state", "unknown");
                if (!nowState.equals(prev)
                        && ("home".equals(nowState)
                                || "away".equals(nowState))
                        && !"unknown".equals(prev)) {
                    events.add(new Proactive.Event("presence",
                            en ? "Presence" : "Presence", out, "batch33",
                            Proactive.URG_NORMAL,
                            "presence:" + nowState + ":"
                                    + (System.currentTimeMillis()
                                            / 3600000L)));
                    if (store.getBool("presence_scenes", false)) {
                        store.put("active_scene",
                                "home".equals(nowState)
                                        ? "chill" : "sentry");
                    }
                }
            }
        } catch (Exception ignored) {}
        if (!manual) {
            events = Proactive.fresh(events,
                    store.get("monitor_seen", ""),
                    System.currentTimeMillis(), COOLDOWN_MS);
        }
        store.put("monitor_last_check",
                String.valueOf(System.currentTimeMillis()));
        if (events.isEmpty()) {
            store.log("hotové", en ? "Monitor: nothing new."
                    : "Monitor: nič nové.");
            return "";
        }
        // 3.2: quiet hours / game mode silence via Batch.shouldNotify
        // (only high importance breaks through; manual test bypasses)
        List<Proactive.Event> alert = new java.util.ArrayList<>();
        boolean gameMode = store.getBool("game_mode", false);
        for (Proactive.Event e : events) {
            String importance = e.urgency >= Proactive.URG_HIGH
                    ? "high" : e.urgency == Proactive.URG_NORMAL
                            ? "normal" : "low";
            if (manual || Batch.shouldNotify(importance, gameMode,
                    quiet)) {
                alert.add(e);
            }
        }
        String text = Proactive.groupedText(
                alert.isEmpty() ? events : alert, en);
        store.put("monitor_seen", Proactive.markSeen(
                store.get("monitor_seen", ""), events,
                System.currentTimeMillis()));
        store.put("monitor_last_events", text);
        store.log("hotové", (en ? "Monitor: " : "Monitor: ")
                + events.size() + (en ? " event(s)." : " udalosť/i."));
        if (!alert.isEmpty()) {
            boolean high = false;
            for (Proactive.Event e : alert) {
                if (e.urgency >= Proactive.URG_HIGH) high = true;
            }
            notify(ctx, store, text, high
                    && store.getBool("callme_on", false), en);
        }
        return text;
    }

    static Proactive.Inputs gather(Context ctx, Store store) {
        Proactive.Inputs in = new Proactive.Inputs();
        long now = System.currentTimeMillis();
        in.now = now;
        for (Store.Reminder r : store.reminders()) {
            if (r.triggerAt < now) {
                in.remindersOverdue++;
                if (in.nextReminder.isEmpty()) in.nextReminder = r.text;
            } else if (r.triggerAt - now <= 3600_000L) {
                in.remindersSoon++;
                if (in.nextReminder.isEmpty()) in.nextReminder = r.text;
            }
        }
        for (Store.Project p : store.projects()) if (!p.done) in.openProjects++;
        for (Store.AwayTask t : store.awayTasks()) {
            if ("hotové".equals(t.status)) in.awayDone++;
        }
        try {
            Intent i = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                in.batteryPct = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                in.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
            }
        } catch (Exception ignored) {}
        try {
            Net.Weather w = Net.fetchWeather(store.city());
            in.rainLikely = w.ok && w.code >= 61;
        } catch (Exception ignored) {}
        // price watches: alert only when a target is reached
        try {
            JSONArray arr = store.jsonArray("price_watches");
            boolean changed = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                double price = Net2.fetchPrice(o.optString("url"));
                if (price < 0) continue;
                o.put("last", price);
                changed = true;
                double target = o.optDouble("target");
                if (target > 0 && price <= target
                        && in.priceAlert.isEmpty()) {
                    in.priceAlert = o.optString("name") + ": "
                            + Tools.num(price) + " €";
                }
            }
            if (changed) store.putJsonArray("price_watches", arr);
        } catch (Exception ignored) {}
        // topic watches: newest headline as a low-urgency note
        try {
            JSONArray arr = store.jsonArray("topic_watches");
            if (arr.length() > 0) {
                JSONObject o = arr.optJSONObject(0);
                if (o != null) {
                    List<Net2.Source> sources =
                            Net2.searchWeb(o.optString("topic"), 1);
                    if (!sources.isEmpty()) {
                        in.topicAlert = o.optString("topic") + ": "
                                + sources.get(0).title;
                    }
                }
            }
        } catch (Exception ignored) {}
        return in;
    }

    static void notify(Context ctx, Store store, String text,
                       boolean fullScreen, boolean en) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CH_MONITOR,
                    en ? "Proactive monitor" : "Proaktívny monitor",
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription(en
                    ? "Grouped proactive alerts from VISION"
                    : "Zoskupené proaktívne upozornenia VISION");
            nm.createNotificationChannel(ch);
            Intent open = new Intent(ctx, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            open.putExtra("proactive_alert", text);
            PendingIntent pi = PendingIntent.getActivity(ctx, 880002, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = new Notification.Builder(ctx, CH_MONITOR)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(store.assistantName()
                            + (en ? " — I have a suggestion"
                                  : " — mám návrh"))
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            if (fullScreen) {
                // „Zavolaj mi“: full-screen alert + vibration. A real
                // phone call needs a paid number/service.
                b.setFullScreenIntent(pi, true);
                b.setCategory(Notification.CATEGORY_CALL);
                b.setVibrate(new long[]{0, 500, 200, 500, 200, 500});
            }
            nm.notify(880003, b.build());
        } catch (Exception ignored) {}
    }
}
