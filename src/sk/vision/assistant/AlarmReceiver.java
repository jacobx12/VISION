package sk.vision.assistant;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Vibrator;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Fires for reminders, timers and the morning routine. */
public final class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        try {
            String kind = intent.getStringExtra("kind");
            if (kind == null) kind = "reminder";
            Store store = new Store(ctx);
            vibrate(ctx);
            if ("routine".equals(kind)) {
                final Context app = ctx.getApplicationContext();
                final PendingResult pending = goAsync();
                new Thread(() -> {
                    try {
                        StringBuilder sb = new StringBuilder();
                        SimpleDateFormat df = new SimpleDateFormat(
                                "EEEE d. MMMM, HH:mm", Locale.forLanguageTag("sk"));
                        sb.append(df.format(new Date())).append(". ");
                        Net.Weather w = Net.fetchWeather(store.city());
                        if (w.ok) sb.append(w.describe()).append(' ');
                        int pendingCount = 0;
                        long now = System.currentTimeMillis();
                        for (Store.Reminder r : store.reminders()) {
                            if (r.triggerAt > now) pendingCount++;
                        }
                        if (pendingCount > 0) {
                            sb.append("Čaká ťa ").append(pendingCount)
                              .append(pendingCount == 1 ? " pripomienka." : " pripomienok.");
                        } else {
                            sb.append("Žiadne čakajúce pripomienky.");
                        }
                        Alarms.notify(app, Alarms.CH_ROUTINES,
                                store.assistantName() + " — ranný briefing",
                                sb.toString(), 9001);
                        store.log("hotové", "Ranný briefing odoslaný.");
                    } catch (Exception ignored) {
                    } finally {
                        Alarms.scheduleRoutine(app);
                        pending.finish();
                    }
                }).start();
                return;
            }
            long id = intent.getLongExtra("id", 0);
            String text = intent.getStringExtra("text");
            if (text == null) text = "Pripomienka";
            if ("timer".equals(kind)) {
                Alarms.notify(ctx, Alarms.CH_REMINDERS,
                        store.assistantName() + " — časovač", "Čas vypršal: " + text, 9002);
                store.log("hotové", "Časovač dobehol: " + text);
            } else {
                Alarms.notify(ctx, Alarms.CH_REMINDERS,
                        store.assistantName() + " — pripomienka", text, 9003);
                store.log("hotové", "Pripomienka: " + text);
            }
            if (id != 0) store.removeReminder(id);
        } catch (Exception ignored) {}
    }

    private void vibrate(Context ctx) {
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(new long[]{0, 250, 120, 250}, -1);
        } catch (Exception ignored) {}
    }

    private void handleV2Routine(Context context, Intent intent, String type) {
        Store store = new Store(context);
        Alarms.ensureChannels(context);
        Alarms.scheduleCustomRoutines(context, store);
        boolean en = "en".equals(store.lastLang());
        String title;
        String body;
        if ("evening".equals(type)) {
            title = en ? "Evening briefing" : "Večerný briefing";
            int pending = store.reminders().size();
            int open = 0;
            for (Store.Project p : store.projects()) if (!p.done) open++;
            body = (en ? "Open projects: " : "Otvorené projekty: ") + open
                    + (en ? ", upcoming reminders: " : ", nadchádzajúce pripomienky: ")
                    + pending + ".";
        } else if ("checkin".equals(type)) {
            title = store.assistantName();
            body = en ? "Quiet for a while. Anything you need? Open me and say the word."
                    : "Dlho ticho. Potrebuješ niečo? Otvor ma a povedz.";
        } else {
            title = intent.getStringExtra("name");
            if (title == null) title = en ? "Routine" : "Rutina";
            String command = intent.getStringExtra("command");
            body = (en ? "Routine command: " : "Príkaz rutiny: ")
                    + (command == null ? "" : command)
                    + (en ? ". Open VISION to run it." : ". Otvor VISION na spustenie.");
        }
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String command = intent.getStringExtra("command");
        if (command != null) open.putExtra("run_command", command);
        PendingIntent pi = PendingIntent.getActivity(context, 777, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(context, Alarms.CH_ROUTINES)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try { nm.notify(9000 + (int) (System.currentTimeMillis() % 1000), n); }
        catch (Exception ignored) {}
        store.log("hotové", "Rutina/notifikácia: " + title);
    }
}
