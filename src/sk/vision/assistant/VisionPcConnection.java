package sk.vision.assistant;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Pairing and encrypted credential bridge for the VISION PC companion. */
public final class VisionPcConnection {
    private static final String HOST_KEY = "vision_pc_code_host";
    private static final String TOKEN_KEY = "vision_pc_code_token_enc";
    private static final String NAME_KEY = "vision_pc_code_name";
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 10000;
    private static final int MAX_RESPONSE = 64 * 1024;

    private VisionPcConnection() {}

    public static boolean paired(Context context, Store store) {
        String host = store.get(HOST_KEY, "");
        String token = Net.loadSecret(context, TOKEN_KEY);
        return host != null && !host.trim().isEmpty() && token != null && token.length() >= 24;
    }

    public static String host(Store store) { return store.get(HOST_KEY, ""); }
    public static String name(Store store) { return store.get(NAME_KEY, ""); }
    static String token(Context context) { return Net.loadSecret(context, TOKEN_KEY); }

    public static CodeStudioApiClient client(Context context, Store store) {
        String base = store.get(HOST_KEY, "");
        String token = Net.loadSecret(context, TOKEN_KEY);
        if (base == null || base.isEmpty() || token == null || token.length() < 24) {
            throw new IllegalStateException("VISION PC nie je spárované. Najprv zadaj IP adresu a párovací kód.");
        }
        return new CodeStudioApiClient(base, token);
    }

    /** Must be called from a worker thread. Never logs or returns the bearer token. */
    public static JSONObject pair(Context context, Store store, String hostInput, String code) throws Exception {
        String base = CodeStudioApiClient.baseUrlForHost(hostInput);
        String digits = code == null ? "" : code.replace(" ", "").replace("-", "");
        if (!digits.matches("[0-9]{6}")) throw new IllegalArgumentException("Párovací kód musí mať presne 6 číslic.");
        HttpURLConnection connection = null;
        try {
            URL url = new URL(base + "/pair");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] body = ("{\"code\":\"" + digits + "\"}").getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = connection.getOutputStream()) { out.write(body); }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String payload = readBounded(stream);
            JSONObject response = new JSONObject(payload);
            if (status < 200 || status >= 300 || !response.optBoolean("ok", false)) {
                throw new IllegalStateException(response.optString("error", "Párovanie zlyhalo (HTTP " + status + ")."));
            }
            String token = response.optString("token", "");
            if (token.length() < 24) throw new IllegalStateException("PC vrátilo neplatný párovací token.");
            if (!Net.saveSecret(context, TOKEN_KEY, token)) {
                throw new IllegalStateException("Token sa nepodarilo bezpečne uložiť do Android Keystore.");
            }
            store.put(HOST_KEY, base);
            store.put(NAME_KEY, response.optString("name", "VISION PC"));
            store.put("vision_pc_connection_version", response.optString("version", ""));
            return new JSONObject().put("ok", true)
                    .put("name", response.optString("name", "VISION PC"))
                    .put("platform", response.optString("platform", ""))
                    .put("version", response.optString("version", ""));
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static void unpair(Context context, Store store) {
        Net.clearSecret(context, TOKEN_KEY);
        store.remove(HOST_KEY);
        store.remove(NAME_KEY);
        store.remove("vision_pc_connection_version");
    }

    private static String readBounded(InputStream input) throws Exception {
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count, total = 0;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > MAX_RESPONSE) throw new IllegalStateException("PC odpoveď prekročila limit 64 KB.");
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
