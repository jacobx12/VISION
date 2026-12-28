package sk.vision.assistant;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.Calendar;
import java.util.List;

/** Reminder / routine scheduling and notifications. */
public final class Alarms {
    private Alarms() {}

    public static final String CH_REMINDERS = "ultron_pripomienky";
    public static final String CH_ROUTINES = "ultron_rutiny";
    private static final int ROUTINE_REQUEST = 777001;

    public static void ensureChannels(Context ctx) {
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CH_REMINDERS,
                "Pripomienky a časovače", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Upozornenia VISION na pripomienky a časovače");
        nm.createNotificationChannel(ch);
        NotificationChannel ch2 = new NotificationChannel(CH_ROUTINES,
                "Rutiny a briefing", NotificationManager.IMPORTANCE_DEFAULT);
        ch2.setDescription("Ranný briefing a pravidelné rutiny");
        nm.createNotificationChannel(ch2);
    }

    public static boolean canExact(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    private static PendingIntent pending(Context ctx, int request, Intent intent) {
        return PendingIntent.getBroadcast(ctx, request, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static void scheduleReminder(Context ctx, Store.Reminder r) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, AlarmReceiver.class);
            i.putExtra("kind", r.timer ? "timer" : "reminder");
            i.putExtra("id", r.id);
            i.putExtra("text", r.text);
            PendingIntent pi = pending(ctx, (int) (r.id & 0x3fffffff), i);
            if (canExact(ctx)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.triggerAt, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.triggerAt, pi);
            }
        } catch (Exception ignored) {}
    }

    public static void cancelReminder(Context ctx, long id) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, AlarmReceiver.class);
            am.cancel(pending(ctx, (int) (id & 0x3fffffff), i));
        } catch (Exception ignored) {}
    }

    public static long nextRoutineTime(Store store) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, store.getInt("routine_hour", 7));
        cal.set(Calendar.MINUTE, store.getInt("routine_min", 30));
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    public static void scheduleRoutine(Context ctx) {
        try {
            Store store = new Store(ctx);
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, AlarmReceiver.class);
            i.putExtra("kind", "routine");
            PendingIntent pi = pending(ctx, ROUTINE_REQUEST, i);
            if (!store.getBool("routine_on", false)) {
                am.cancel(pi);
                return;
            }
            long at = nextRoutineTime(store);
            if (canExact(ctx)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception ignored) {}
    }

    public static void rescheduleAll(Context ctx) {
        try {
            Store store = new Store(ctx);
            store.prunePastReminders();
            List<Store.Reminder> list = store.reminders();
            long now = System.currentTimeMillis();
            for (Store.Reminder r : list) {
                if (r.triggerAt > now) scheduleReminder(ctx, r);
            }
            scheduleRoutine(ctx);
        } catch (Exception ignored) {}
    }

    public static void notify(Context ctx, String channel, String title, String text, int id) {
        try {
            ensureChannels(ctx);
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Intent open = new Intent(ctx, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, id, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(ctx, channel)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(id, n);
        } catch (Exception ignored) {}
    }

    // ---------------- v2.0 custom routines ----------------
    public static void scheduleCustomRoutines(Context ctx, Store store) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        org.json.JSONArray routines = store.jsonArray("custom_routines");
        for (int i = 0; i < routines.length(); i++) {
            org.json.JSONObject r = routines.optJSONObject(i);
            if (r == null) continue;
            long at = nextRoutineTime(r);
            if (at <= 0) continue;
            Intent intent = new Intent(ctx, AlarmReceiver.class);
            intent.setAction("sk.vision.assistant.ROUTINE");
            intent.putExtra("type", "custom_routine");
            intent.putExtra("routine_id", r.optLong("id"));
            intent.putExtra("name", r.optString("name"));
            intent.putExtra("command", r.optString("command"));
            PendingIntent pi = PendingIntent.getBroadcast(ctx,
                    5000 + (int) (r.optLong("id") % 100000), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            scheduleExact(am, pi, at);
        }
        // evening briefing 20:00
        Intent evening = new Intent(ctx, AlarmReceiver.class);
        evening.setAction("sk.vision.assistant.ROUTINE");
        evening.putExtra("type", "evening");
        PendingIntent eveningPi = PendingIntent.getBroadcast(ctx, 4901, evening,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (store.getBool("evening_briefing", false)) {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, 20);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            if (c.getTimeInMillis() <= System.currentTimeMillis()) {
                c.add(Calendar.DAY_OF_YEAR, 1);
            }
            scheduleExact(am, eveningPi, c.getTimeInMillis());
        } else {
            am.cancel(eveningPi);
        }
        // check-in after 6h silence (re-armed on each app open)
        Intent checkin = new Intent(ctx, AlarmReceiver.class);
        checkin.setAction("sk.vision.assistant.ROUTINE");
        checkin.putExtra("type", "checkin");
        PendingIntent checkinPi = PendingIntent.getBroadcast(ctx, 4902, checkin,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (store.getBool("checkin_on", true)) {
            scheduleExact(am, checkinPi,
                    System.currentTimeMillis() + 6L * 3600_000L);
        } else {
            am.cancel(checkinPi);
        }
    }

    static void scheduleExact(AlarmManager am, PendingIntent pi, long at) {
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception e) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); }
            catch (Exception ignored) {}
        }
    }

    public static long nextRoutineTime(org.json.JSONObject r) {
        try {
            String kind = r.optString("kind");
            String detail = r.optString("detail").trim();
            Calendar c = Calendar.getInstance();
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            if ("interval".equals(kind)) {
                int mins = Integer.parseInt(detail.replaceAll("[^0-9]", ""));
                if (mins < 5) mins = 5;
                return System.currentTimeMillis() + mins * 60000L;
            }
            if ("daily".equals(kind)) {
                int[] hm = parseHm(detail);
                c.set(Calendar.HOUR_OF_DAY, hm[0]);
                c.set(Calendar.MINUTE, hm[1]);
                if (c.getTimeInMillis() <= System.currentTimeMillis()) {
                    c.add(Calendar.DAY_OF_YEAR, 1);
                }
                return c.getTimeInMillis();
            }
            if ("weekly".equals(kind)) {
                String[] parts = detail.split("\\s+");
                int day = Integer.parseInt(parts[0]); // 1=Mon..7=Sun
                int[] hm = parseHm(parts.length > 1 ? parts[1] : "08:30");
                int targetDow = day == 7 ? Calendar.SUNDAY : day + 1;
                c.set(Calendar.HOUR_OF_DAY, hm[0]);
                c.set(Calendar.MINUTE, hm[1]);
                for (int i = 0; i < 8; i++) {
                    if (c.get(Calendar.DAY_OF_WEEK) == targetDow
                            && c.getTimeInMillis() > System.currentTimeMillis()) {
                        return c.getTimeInMillis();
                    }
                    c.add(Calendar.DAY_OF_YEAR, 1);
                }
                return c.getTimeInMillis();
            }
            if ("monthly".equals(kind)) {
                String[] parts = detail.split("\\s+");
                int day = Integer.parseInt(parts[0]);
                int[] hm = parseHm(parts.length > 1 ? parts[1] : "09:00");
                c.set(Calendar.DAY_OF_MONTH, Math.min(day,
                        c.getActualMaximum(Calendar.DAY_OF_MONTH)));
                c.set(Calendar.HOUR_OF_DAY, hm[0]);
                c.set(Calendar.MINUTE, hm[1]);
                if (c.getTimeInMillis() <= System.currentTimeMillis()) {
                    c.add(Calendar.MONTH, 1);
                    c.set(Calendar.DAY_OF_MONTH, Math.min(day,
                            c.getActualMaximum(Calendar.DAY_OF_MONTH)));
                }
                return c.getTimeInMillis();
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private static int[] parseHm(String s) {
        try {
            String[] p = s.trim().split("[:.]");
            return new int[]{Integer.parseInt(p[0]),
                    p.length > 1 ? Integer.parseInt(p[1]) : 0};
        } catch (Exception e) {
            return new int[]{8, 30};
        }
    }
}
