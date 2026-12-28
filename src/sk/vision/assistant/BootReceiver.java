package sk.vision.assistant;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restores reminders and routines after reboot or app update.
 *  Wake word restarts only if Používateľ had it switched on. Starting a
 *  microphone foreground service from boot can be refused by Android
 *  or Xiaomi — then the persistent notification / opening the app
 *  starts it, and the failure is logged, never hidden. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        Alarms.rescheduleAll(ctx);
        MonitorReceiver.schedule(ctx);
        try {
            Store store = new Store(ctx);
            if (WakeWord.enabled(store) && WakeWord.isReady(ctx)) {
                WakeService.start(ctx);
            }
            // 3.2 batch queue after reboot: only log + notify that
            // tasks are waiting — nothing runs by itself
            try {
                java.util.List<Batch.Task> tasks = Batch.decodeTasks(
                        store.get("batch_tasks", ""));
                Batch.Task next = Batch.nextPending(tasks, false);
                if (next != null) {
                    int pending = 0;
                    for (Batch.Task t : tasks) {
                        if (t != null && "pending".equals(t.status)) {
                            pending++;
                        }
                    }
                    boolean en = "en".equals(store.lastLang());
                    String msg = en
                            ? "Batch queue restored: " + pending
                                    + " task(s) waiting. Next: "
                                    + next.title
                            : "Batch fronta obnovená: čaká " + pending
                                    + " úloha/úloh. Ďalšia: "
                                    + next.title;
                    store.log("neoverené", msg
                            + " (po reboote, nič sa nespustilo samo)");
                    MonitorReceiver.notify(ctx, store, msg, false, en);
                }
            } catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }
}
