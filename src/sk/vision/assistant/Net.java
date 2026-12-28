package sk.vision.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Network helpers: Open-Meteo weather (no key) and optional Gemini chat.
 *  The Gemini API key is encrypted with AndroidKeyStore AES-GCM and is
 *  never logged or shown in full. */
public final class Net {
    private Net() {}

    // ---------------- weather ----------------
    public static final class Weather {
        public boolean ok;
        public String city = "";
        public double temp, wind, max, min;
        public int code;
        public String error = "";
        public String describe() {
            if (!ok) return "Počasie sa nepodarilo načítať (" + error + ").";
            return city + ": " + Math.round(temp) + " °C, " + codeText(code)
                    + ", vietor " + Math.round(wind) + " km/h. Dnes "
                    + Math.round(min) + " až " + Math.round(max) + " °C.";
        }
        public String shortText() {
            if (!ok) return "počasie nedostupné";
            return Math.round(temp) + " °C · " + codeText(code);
        }
    }

    public static String codeText(int code) {
        if (code == 0) return "jasno";
        if (code <= 2) return "polojasno";
        if (code == 3) return "zamračené";
        if (code == 45 || code == 48) return "hmla";
        if (code >= 51 && code <= 57) return "mrholenie";
        if (code >= 61 && code <= 67) return "dážď";
        if (code >= 71 && code <= 77) return "sneženie";
        if (code >= 80 && code <= 82) return "prehánky";
        if (code == 85 || code == 86) return "snehové prehánky";
        if (code >= 95) return "búrka";
        return "premenlivo";
    }

    /** Blocking call — run on a background thread. */
    public static Weather fetchWeather(String cityName) {
        Weather w = new Weather();
        w.city = cityName;
        try {
            String geo = httpGet("https://geocoding-api.open-meteo.com/v1/search?name="
                    + URLEncoder.encode(cityName, "UTF-8") + "&count=1&language=sk&format=json");
            JSONObject g = new JSONObject(geo);
            JSONArray results = g.optJSONArray("results");
            if (results == null || results.length() == 0) {
                w.error = "mesto sa nenašlo";
                return w;
            }
            JSONObject place = results.getJSONObject(0);
            double lat = place.getDouble("latitude");
            double lon = place.getDouble("longitude");
            w.city = place.optString("name", cityName);
            String fc = httpGet("https://api.open-meteo.com/v1/forecast?latitude=" + lat
                    + "&longitude=" + lon
                    + "&current=temperature_2m,weather_code,wind_speed_10m"
                    + "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1");
            JSONObject f = new JSONObject(fc);
            JSONObject cur = f.getJSONObject("current");
            w.temp = cur.optDouble("temperature_2m");
            w.code = cur.optInt("weather_code");
            w.wind = cur.optDouble("wind_speed_10m");
            JSONObject daily = f.optJSONObject("daily");
            if (daily != null) {
                w.max = daily.getJSONArray("temperature_2m_max").optDouble(0, w.temp);
                w.min = daily.getJSONArray("temperature_2m_min").optDouble(0, w.temp);
            }
            w.ok = true;
        } catch (Exception e) {
            w.ok = false;
            // 8.11: the user used to see a raw exception class name
            // ("IOException"); say what actually went wrong instead.
            w.error = e instanceof java.io.IOException
                    ? "spojenie zlyhalo"
                    : "odpoveď služby sa nepodarila prečítať";
        }
        return w;
    }

    private static String httpGet(String url) throws Exception {
        HttpURLConnection c = trackHttp(
                (HttpURLConnection) new URL(url).openConnection());
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "VISION/2.1 (Android)");
        try {
            return readAll(c.getInputStream());
        } finally {
            untrackHttp(c);
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }

    // ---------------- cancellable HTTP (8.10 D4) ----------------
    // Chat-path connections register here so the Stop button can
    // abort a call that is blocked in a socket read: interrupting
    // the thread alone does not unblock HttpURLConnection, but
    // disconnect() does. Weak set: a connection a caller forgot to
    // untrack can still be garbage-collected.
    private static final java.util.Set<HttpURLConnection> ACTIVE_HTTP =
            java.util.Collections.synchronizedSet(
                    java.util.Collections.newSetFromMap(
                            new java.util.WeakHashMap<>()));

    static HttpURLConnection trackHttp(HttpURLConnection c) {
        if (c != null) ACTIVE_HTTP.add(c);
        return c;
    }

    static void untrackHttp(HttpURLConnection c) {
        if (c != null) ACTIVE_HTTP.remove(c);
    }

    /** Abort every in-flight HTTP call (chat Stop). */
    public static void cancelActiveHttp() {
        java.util.List<HttpURLConnection> copy;
        synchronized (ACTIVE_HTTP) {
            copy = new java.util.ArrayList<>(ACTIVE_HTTP);
        }
        for (HttpURLConnection c : copy) {
            try { c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    // ---------------- Gemini key storage ----------------
    private static final String ALIAS = "ultron_gemini_key";
    private static final String PREF = "ultron_store";

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return gen.generateKey();
    }

    public static boolean saveGeminiKey(Context ctx, String apiKey) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] enc = cipher.doFinal(apiKey.trim().getBytes(StandardCharsets.UTF_8));
            String stored = Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(enc, Base64.NO_WRAP);
            // 8.10 D3: commit + read-back, same discipline as
            // saveSecret (apply() could lose the key silently).
            boolean committed = ctx.getSharedPreferences(PREF,
                    Context.MODE_PRIVATE)
                    .edit().putString("gemini_key_enc", stored).commit();
            if (!committed) return false;
            String back = loadGeminiKey(ctx);
            return back != null && back.equals(apiKey.trim());
        } catch (Exception e) {
            return false;
        }
    }

    public static String loadGeminiKey(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            String stored = sp.getString("gemini_key_enc", null);
            if (stored == null) return null;
            String[] parts = stored.split(":");
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] enc = Base64.decode(parts[1], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** Generic encrypted secret storage (same AndroidKeyStore key). */
    public static boolean saveSecret(Context ctx, String prefKey, String value) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] enc = cipher.doFinal(value.trim().getBytes(StandardCharsets.UTF_8));
            String stored = Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(enc, Base64.NO_WRAP);
            boolean committed = ctx.getSharedPreferences(PREF,
                    Context.MODE_PRIVATE)
                    .edit().putString(prefKey, stored).commit();
            if (!committed) return false;
            // 4.4: prove the secret really reads back before the UI
            // may say "key added" (Používateľ: key did not save).
            String back = loadSecret(ctx, prefKey);
            return back != null && back.equals(value.trim());
        } catch (Exception e) {
            return false;
        }
    }

    public static String loadSecret(Context ctx, String prefKey) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            String stored = sp.getString(prefKey, null);
            if (stored == null) return null;
            String[] parts = stored.split(":");
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] enc = Base64.decode(parts[1], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public static void clearSecret(Context ctx, String prefKey) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().remove(prefKey).apply();
    }

    public static void clearGeminiKey(Context ctx) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().remove("gemini_key_enc").apply();
    }

    // ---------------- Gemini chat ----------------
    public static final class AiResult {
        public boolean ok;
        public String text = "";
        public String error = "";
        public int httpCode = 0;
        public String model = "";
        public String reportedModel = "";
        public boolean toolStarted;
        ModelTrace.Fault fault;
        public String provider = ""; // 4.3 which AI provider answered
    }

    /** Blocking call — run on a background thread. */
    public static AiResult geminiChat(String apiKey, String model, String systemPrompt,
                                      String userText) {
        return ModelTrace.track(AiProviders.GOOGLE, model, () -> geminiChatRaw(apiKey, model, systemPrompt, userText));
    }

    private static AiResult geminiChatRaw(String apiKey, String model, String systemPrompt,
                                      String userText) {
        AiResult r = new AiResult();
        try {
            String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + URLEncoder.encode(model.trim(), "UTF-8") + ":generateContent";
            JSONObject body = new JSONObject();
            JSONObject sys = new JSONObject();
            JSONArray sysParts = new JSONArray();
            sysParts.put(new JSONObject().put("text", systemPrompt));
            sys.put("parts", sysParts);
            body.put("systemInstruction", sys);
            JSONArray contents = new JSONArray();
            JSONObject turn = new JSONObject();
            turn.put("role", "user");
            JSONArray parts = new JSONArray();
            parts.put(new JSONObject().put("text", userText));
            turn.put("parts", parts);
            contents.put(turn);
            body.put("contents", contents);
            JSONObject genCfg = new JSONObject();
            if (!Brain.HELIUM.equals(model)) genCfg.put("temperature", 0.7);
            genCfg.put("maxOutputTokens", Brain.HELIUM.equals(model)?2048:1024);
            body.put("generationConfig", genCfg);

            HttpURLConnection c = trackHttp(
                    (HttpURLConnection) new URL(url).openConnection());
            c.setConnectTimeout(ModelTrace.timeout(15000,3500));
            c.setReadTimeout(ModelTrace.timeout(30000,9000));
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("x-goog-api-key", apiKey);
            OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            os.close();
            int code = c.getResponseCode();
            String resp = readAll(code >= 200 && code < 300
                    ? c.getInputStream() : c.getErrorStream());
            untrackHttp(c);
            c.disconnect();
            r.httpCode = code;
            r.model = model.trim();
            if (code < 200 || code >= 300) {
                r.error = Brain.httpErrorText(code, false);
                return r;
            }
            JSONObject o = new JSONObject(resp);
            r.reportedModel = o.optString("modelVersion", "");
            JSONArray candidates = o.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                r.error = "Model nevrátil odpoveď.";
                return r;
            }
            JSONArray outParts = candidates.getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < outParts.length(); i++) {
                if (!outParts.getJSONObject(i).optBoolean("thought", false)) sb.append(outParts.getJSONObject(i).optString("text"));
            }
            r.text = sb.toString().trim();
            r.ok = !r.text.isEmpty();
            if (!r.ok) r.error = "Prázdna odpoveď modelu.";
        } catch (Exception e) {
            r.fault=ModelTrace.Fault.from(e);
            r.error=r.fault.hint(false);
        }
        return r;
    }
}
