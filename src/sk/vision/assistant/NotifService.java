package sk.vision.assistant;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

/** Notification listener (v2.2). Only works after Používateľ enables it in
 *  system settings. Stores the last notifications locally for the
 *  briefing; never replies or dismisses anything by itself. */
public final class NotifService extends NotificationListenerService {

    public static boolean isEnabled(Context ctx) {
        try {
            String flat = Settings.Secure.getString(
                    ctx.getContentResolver(),
                    "enabled_notification_listeners");
            if (flat == null) return false;
            ComponentName cn = new ComponentName(ctx, NotifService.class);
            return flat.contains(cn.flattenToString())
                    || flat.contains(ctx.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || getPackageName().equals(sbn.getPackageName())) {
                return;
            }
            Store store = new Store(this);
            String blocked = store.get("notif_blocked", "");
            for (String b : blocked.split(",")) {
                if (b.trim().equals(sbn.getPackageName())) return;
            }
            Notification n = sbn.getNotification();
            Bundle ex = n == null ? null : n.extras;
            String title = ex == null ? ""
                    : String.valueOf(ex.getCharSequence(Notification.EXTRA_TITLE));
            String text = ex == null ? ""
                    : String.valueOf(ex.getCharSequence(Notification.EXTRA_TEXT));
            if ("null".equals(title)) title = "";
            if ("null".equals(text)) text = "";
            if (title.isEmpty() && text.isEmpty()) return;
            JSONArray arr = store.jsonArray("notif_recent");
            JSONObject o = new JSONObject();
            o.put("pkg", sbn.getPackageName());
            o.put("title", ConnectorCore.truncate(title, 120));
            o.put("text", ConnectorCore.truncate(text, 220));
            o.put("at", System.currentTimeMillis());
            JSONArray out = new JSONArray();
            out.put(o);
            for (int i = 0; i < arr.length() && i < 49; i++) {
                out.put(arr.get(i));
            }
            store.putJsonArray("notif_recent", out);
        } catch (Exception ignored) {}
    }

    public static String summary(Store store, boolean en, int max) {
        JSONArray arr = store.jsonArray("notif_recent");
        if (arr.length() == 0) {
            return en ? "No notifications captured yet."
                      : "Zatiaľ žiadne zachytené notifikácie.";
        }
        StringBuilder sb = new StringBuilder();
        long dayAgo = System.currentTimeMillis() - 24L * 3600 * 1000;
        int shown = 0;
        for (int i = 0; i < arr.length() && shown < max; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || o.optLong("at") < dayAgo) continue;
            sb.append("• ").append(o.optString("title"));
            if (!o.optString("text").isEmpty()) {
                sb.append(": ").append(o.optString("text"));
            }
            sb.append(" (").append(o.optString("pkg")).append(")\n");
            shown++;
        }
        return shown == 0
                ? (en ? "No notifications in the last 24 h."
                      : "Za posledných 24 h žiadne notifikácie.")
                : sb.toString().trim();
    }

    public static int recentCount(Store store) {
        JSONArray arr = store.jsonArray("notif_recent");
        long dayAgo = System.currentTimeMillis() - 24L * 3600 * 1000;
        int n = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("at") >= dayAgo) n++;
        }
        return n;
    }
}
