package sk.vision.assistant;

import android.content.Context;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Batch 3.4 network: Twilio paid-call preparation (Jarvis pattern:
 *  a real phone call via a paid number). Account SID / Auth token /
 *  Twilio number live only in the app, encrypted via Net.saveSecret
 *  (twilio_sid_enc / twilio_token_enc / twilio_from_enc, excluded
 *  from every export). Test connection is a read-only GET; placing
 *  a call is only ever invoked from Batch34Ui after Používateľ confirms
 *  the cost warning. Without his own account nothing is sent. */
public final class Batch34Net {
    private Batch34Net() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    public static boolean configured(Context ctx) {
        String sid = Net.loadSecret(ctx, Batch34.TWILIO_SID_KEY);
        String token = Net.loadSecret(ctx, Batch34.TWILIO_TOKEN_KEY);
        String from = Net.loadSecret(ctx, Batch34.TWILIO_FROM_KEY);
        return sid != null && !sid.trim().isEmpty()
                && token != null && !token.trim().isEmpty()
                && from != null && !from.trim().isEmpty();
    }

    private static String basicAuth(String sid, String token) {
        return "Basic " + Base64.encodeToString(
                (sid.trim() + ":" + token.trim())
                        .getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
    }

    private static final class Resp {
        int code; String body = "";
    }

    private static Resp http(String method, String url, String auth,
                             String formBody) throws Exception {
        HttpURLConnection c = (HttpURLConnection)
                new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestMethod(method);
        c.setRequestProperty("Authorization", auth);
        c.setRequestProperty("User-Agent", "VISION/3.4 (Android)");
        if (formBody != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type",
                    "application/x-www-form-urlencoded");
            OutputStream os = c.getOutputStream();
            os.write(formBody.getBytes(StandardCharsets.UTF_8));
            os.close();
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        InputStream in = r.code >= 200 && r.code < 300
                ? c.getInputStream() : c.getErrorStream();
        if (in != null) {
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            r.body = sb.toString();
        }
        c.disconnect();
        return r;
    }

    /** Read-only connection test (GET account). Blocking. */
    public static String testConnection(MainActivity a, boolean en) {
        String sid = Net.loadSecret(a, Batch34.TWILIO_SID_KEY);
        String token = Net.loadSecret(a, Batch34.TWILIO_TOKEN_KEY);
        String from = Net.loadSecret(a, Batch34.TWILIO_FROM_KEY);
        if (sid == null || token == null || from == null
                || sid.trim().isEmpty() || token.trim().isEmpty()
                || from.trim().isEmpty()) {
            return Batch34.twilioConfigStatus(
                    sid != null && !sid.trim().isEmpty(),
                    token != null && !token.trim().isEmpty(),
                    from != null && !from.trim().isEmpty(), en);
        }
        if (!Batch34.validTwilioSid(sid)) {
            return en ? "Account SID looks wrong (expected AC + 32"
                        + " hex characters). Check it in Twilio Console."
                      : "Account SID vyzerá zle (očakávam AC + 32 hex"
                        + " znakov). Skontroluj ho v Twilio Console.";
        }
        if (!Batch34.validE164(Batch34.normalizePhone(from))) {
            return en ? "Twilio number is not a valid E.164 number"
                        + " (+421…)."
                      : "Twilio číslo nie je platné E.164 číslo"
                        + " (+421…).";
        }
        try {
            Resp r = http("GET", Batch34.twilioAccountUrl(sid),
                    basicAuth(sid, token), null);
            if (r.code >= 200 && r.code < 300) {
                String status = Batch34.parseTwilioResponse(r.body)[0];
                a.store.put("twilio_last_test", "ok");
                return (en ? "Twilio connection OK"
                           : "Twilio pripojenie OK")
                        + (status.isEmpty() ? "." : " ("
                           + (en ? "account status: " : "stav účtu: ")
                           + status + ").")
                        + (en ? " No call was placed."
                              : " Žiadny hovor sa neuskutočnil.");
            }
            String err = Batch34.parseTwilioResponse(r.body)[2];
            a.store.put("twilio_last_test", "http" + r.code);
            return (en ? "Twilio test failed (HTTP " : "Twilio test"
                    + " zlyhal (HTTP ") + r.code + ")"
                    + (err.isEmpty() ? "." : ": " + err);
        } catch (Exception e) {
            return (en ? "Twilio test failed: "
                       : "Twilio test zlyhal: ")
                    + e.getClass().getSimpleName();
        }
    }

    /** Place the paid call. ONLY called after the user's confirmation
     *  of the cost warning in Batch34Ui / ConnectorTools. Blocking. */
    public static String placeCall(MainActivity a, String to,
                                   String message, boolean en) {
        String sid = Net.loadSecret(a, Batch34.TWILIO_SID_KEY);
        String token = Net.loadSecret(a, Batch34.TWILIO_TOKEN_KEY);
        String from = Net.loadSecret(a, Batch34.TWILIO_FROM_KEY);
        if (!configured(a)) {
            return Batch34.twilioConfigStatus(
                    sid != null && !sid.trim().isEmpty(),
                    token != null && !token.trim().isEmpty(),
                    from != null && !from.trim().isEmpty(), en);
        }
        String dest = Batch34.normalizePhone(to);
        if (!Batch34.validE164(dest)) {
            return en ? "Destination is not a valid phone number"
                        + " (use +421… or 09…). Nothing was sent."
                      : "Cieľ nie je platné telefónne číslo"
                        + " (použi +421… alebo 09…). Nič sa neodoslalo.";
        }
        if (message == null || message.trim().isEmpty()) {
            return en ? "No message to speak. Nothing was sent."
                      : "Chýba text na prečítanie. Nič sa neodoslalo.";
        }
        try {
            Resp r = http("POST", Batch34.twilioCallsUrl(sid),
                    basicAuth(sid, token),
                    Batch34.twilioCallBody(dest, from, message, en));
            String[] parsed = Batch34.parseTwilioResponse(r.body);
            if (r.code >= 200 && r.code < 300) {
                a.store.log("hotové", "Twilio hovor vytvorený na "
                        + dest + " (" + parsed[0] + ").");
                return (en ? "Paid call created to " : "Platený hovor"
                        + " vytvorený na ") + dest
                        + (parsed[0].isEmpty() ? "."
                           : " (" + (en ? "status: " : "stav: ")
                             + parsed[0] + ").")
                        + (en ? " Twilio charges your account per"
                                + " minute."
                              : " Twilio účtuje tvoj účet za minútu.");
            }
            a.store.log("zlyhalo", "Twilio hovor HTTP " + r.code);
            return (en ? "Twilio call failed (HTTP "
                       : "Twilio hovor zlyhal (HTTP ") + r.code + ")"
                    + (parsed[2].isEmpty() ? "." : ": " + parsed[2]);
        } catch (Exception e) {
            return (en ? "Twilio call failed: "
                       : "Twilio hovor zlyhal: ")
                    + e.getClass().getSimpleName();
        }
    }
}
