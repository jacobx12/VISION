package sk.vision.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Google OAuth loopback in a foreground service (v3.5 fix).
 *  v3.4 ran the loopback + token exchange in a plain background thread:
 *  while Používateľ was in the browser, Xiaomi could kill the process after
 *  the "Hotovo" page, so the code was never exchanged and the card
 *  stayed "Nepripojené" with the error hidden. Now: foreground service
 *  with a visible notification, the pending code/verifier/redirect are
 *  persisted (encrypted, synchronous commit) BEFORE the browser page is
 *  answered, the exchange retries transient failures, and a pending
 *  code is retried when Používateľ returns to the app or taps Test. */
public final class GoogleOAuthService extends Service {
    public static final String ACTION_START = "sk.vision.assistant.GOOGLE_OAUTH_START";
    public static final String ACTION_RETRY = "sk.vision.assistant.GOOGLE_OAUTH_RETRY";
    static final String CH = "ultron_google_oauth";
    static final int NOTIF_ID = 4244;
    public static volatile boolean running = false;

    public static void start(Context ctx, boolean retry) {
        Intent i = new Intent(ctx, GoogleOAuthService.class)
                .setAction(retry ? ACTION_RETRY : ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception e) {
            Store s = new Store(ctx);
            String msg = "Službu prihlásenia sa nepodarilo spustiť: "
                    + e.getClass().getSimpleName();
            s.putSync("conn_err_google", msg);
            s.putSync("google_oauth_status", "error");
            s.log("zlyhalo", "Google prihlásenie: " + msg);
        }
    }

    /** True when an authorization code is waiting for token exchange. */
    public static boolean hasPending(Store s) {
        return s.contains("google_pending_code_enc");
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String action = intent == null ? ACTION_RETRY : intent.getAction();
        ensureChannel();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notification(
                        "Google prihlásenie prebieha…"),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, notification(
                        "Google prihlásenie prebieha…"));
            }
        } catch (Exception ignored) {}
        if (running) return START_NOT_STICKY;
        running = true;
        final boolean retry = ACTION_RETRY.equals(action);
        new Thread(() -> {
            try {
                if (retry) exchangePending(this);
                else runAuth();
            } finally {
                running = false;
                stopForeground(true);
                stopSelf();
            }
        }).start();
        return START_NOT_STICKY;
    }

    private void runAuth() {
        Store store = new Store(this);
        String clientId = store.get("google_client_id", "");
        if (clientId.isEmpty()) {
            fail(store, "Najprv vlož Client ID.");
            return;
        }
        String verifier = ConnectorCore.pkceVerifier();
        String state = ConnectorCore.randomState();
        store.putSync("google_oauth_status", "waiting");
        store.putSync("conn_err_google", "");
        ServerSocket server = null;
        try {
            server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            server.setSoTimeout(300000);
            String redirect = "http://127.0.0.1:" + server.getLocalPort() + "/";
            String url = ConnectorCore.googleAuthUrl(clientId, redirect,
                    ConnectorCore.pkceChallenge(verifier), state);
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(view);
            // Accept until the real redirect arrives (ignore favicon etc.)
            String code = null;
            long deadline = System.currentTimeMillis() + 300000;
            while (code == null && System.currentTimeMillis() < deadline) {
                Socket socket = server.accept();
                try {
                    socket.setSoTimeout(10000);
                    BufferedReader br = new BufferedReader(new InputStreamReader(
                            socket.getInputStream(), StandardCharsets.UTF_8));
                    String line = br.readLine();
                    Map<String, String> params = ConnectorCore.parseRedirect(line);
                    if (params.containsKey("code") || params.containsKey("error")) {
                        String err = params.get("error");
                        if (err != null) {
                            answer(socket, "Prihlásenie zrušené. / Sign-in cancelled.");
                            fail(store, "Google vrátil chybu: " + err);
                            return;
                        }
                        if (!state.equals(params.get("state"))) {
                            answer(socket, "Neplatné prihlásenie. / Invalid sign-in.");
                            fail(store, "Prihlásenie neplatné (state nesedí), skús znova.");
                            return;
                        }
                        code = params.get("code");
                        // Persist pending exchange BEFORE answering the
                        // browser, so a process kill cannot lose the code.
                        Net.saveSecret(this, "google_pending_code_enc", code);
                        Net.saveSecret(this, "google_pending_verifier_enc", verifier);
                        store.putSync("google_pending_redirect", redirect);
                        store.putLongSync("google_pending_at",
                                System.currentTimeMillis());
                        store.putSync("google_oauth_status", "exchanging");
                        answer(socket, "Hotovo, môžeš sa vrátiť do appky. "
                                + "/ Done, return to the app.");
                    } else {
                        answer(socket, "VISION čaká na Google…");
                    }
                } finally {
                    try { socket.close(); } catch (Exception ignored) {}
                }
            }
            if (code == null) {
                fail(store, "Čas na prihlásenie vypršal, skús znova.");
                return;
            }
            exchangePending(this);
        } catch (Exception e) {
            // If we already saved a pending code, keep it for retry.
            if (!hasPending(store)) fail(store, message(e));
            else store.log("zlyhalo", "Google OAuth: " + message(e)
                    + " (kód uložený, skúsim znova po návrate)");
        } finally {
            try { if (server != null) server.close(); } catch (Exception ignored) {}
        }
    }

    /** Exchange the persisted pending code. Retries transient network /
     *  5xx failures; a final error is stored visibly and the pending code
     *  is dropped only when Google definitively rejects it. Returns a
     *  human result string. Safe to call from a background thread. */
    public static String exchangePending(Context ctx) {
        Store store = new Store(ctx);
        String code = Net.loadSecret(ctx, "google_pending_code_enc");
        String verifier = Net.loadSecret(ctx, "google_pending_verifier_enc");
        String redirect = store.get("google_pending_redirect", "");
        if (code == null || code.isEmpty() || verifier == null
                || verifier.isEmpty() || redirect.isEmpty()) {
            return null; // nothing pending
        }
        long at = store.getLong("google_pending_at", 0);
        if (at > 0 && System.currentTimeMillis() - at > 10 * 60_000L) {
            clearPending(ctx, store);
            String msg = "Kód z Google prihlásenia vypršal (10 min), "
                    + "pripoj sa znova.";
            store.putSync("conn_err_google", msg);
            store.putSync("google_oauth_status", "error");
            return msg;
        }
        store.putSync("google_oauth_status", "exchanging");
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                String email = ConnectorApi.googleExchange(ctx, store, code,
                        verifier, redirect);
                clearPending(ctx, store);
                boolean refresh = store.contains("google_refresh_key_enc");
                store.putSync("google_oauth_status", "done");
                store.putSync("conn_err_google", refresh ? ""
                        : "Google nevrátil refresh token — pripojenie "
                        + "funguje, ale po vypršaní sa pripoj znova.");
                store.log("hotové", "Google pripojený"
                        + (email.isEmpty() ? "." : " (" + email + ")."));
                notifyResult(ctx, "Google pripojený"
                        + (email.isEmpty() ? "" : ": " + email));
                return "Google pripojený"
                        + (email.isEmpty() ? "" : " (" + email + ")");
            } catch (Exception e) {
                last = e;
                if (isDefinitive(e) || attempt == 3) break;
                try { Thread.sleep(attempt * 2000L); }
                catch (InterruptedException ie) { break; }
            }
        }
        String msg = message(last);
        store.putSync("conn_err_google", msg);
        store.putSync("google_oauth_status", "error");
        store.log("zlyhalo", "Google výmena kódu: " + msg);
        if (isDefinitive(last)) clearPending(ctx, store);
        notifyResult(ctx, "Google prihlásenie zlyhalo: " + msg);
        return "Google prihlásenie zlyhalo: " + msg;
    }

    private static boolean isDefinitive(Exception e) {
        if (e instanceof ConnectorApi.ApiException) {
            int c = ((ConnectorApi.ApiException) e).code;
            return c >= 400 && c < 500; // invalid_grant / bad secret etc.
        }
        return false;
    }

    private static void clearPending(Context ctx, Store store) {
        Net.clearSecret(ctx, "google_pending_code_enc");
        Net.clearSecret(ctx, "google_pending_verifier_enc");
        store.removeSync("google_pending_redirect");
        store.removeSync("google_pending_at");
    }

    private void fail(Store store, String msg) {
        store.putSync("conn_err_google", msg);
        store.putSync("google_oauth_status", "error");
        store.log("zlyhalo", "Google prihlásenie: " + msg);
        notifyResult(this, "Google prihlásenie zlyhalo: " + msg);
    }

    static String message(Exception e) {
        if (e == null) return "neznáma chyba";
        String m = e.getMessage();
        return (m == null || m.isEmpty()) ? e.getClass().getSimpleName() : m;
    }

    private static void answer(Socket socket, String text) {
        try {
            String html = "<html><body style='font-family:sans-serif;"
                    + "background:#05080c;color:#e8f0f6;text-align:center;"
                    + "padding-top:60px'><h2>VISION</h2><p>" + text
                    + "</p></body></html>";
            OutputStream os = socket.getOutputStream();
            os.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; "
                    + "charset=UTF-8\r\nContent-Length: "
                    + html.getBytes(StandardCharsets.UTF_8).length
                    + "\r\nConnection: close\r\n\r\n" + html)
                    .getBytes(StandardCharsets.UTF_8));
            os.flush();
        } catch (Exception ignored) {}
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CH) == null) {
            nm.createNotificationChannel(new NotificationChannel(CH,
                    "Google prihlásenie", NotificationManager.IMPORTANCE_LOW));
        }
    }

    private Notification notification(String text) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Ultron")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private static void notifyResult(Context ctx, String text) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26
                    && nm.getNotificationChannel(CH) == null) {
                nm.createNotificationChannel(new NotificationChannel(CH,
                        "Google prihlásenie",
                        NotificationManager.IMPORTANCE_DEFAULT));
            }
            Intent open = new Intent(ctx, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 1, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CH)
                    : new Notification.Builder(ctx);
            nm.notify(NOTIF_ID + 1, b
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Ultron")
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build());
        } catch (Exception ignored) {}
    }
}
