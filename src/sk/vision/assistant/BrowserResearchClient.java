package sk.vision.assistant;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;

/** Synchronous adapter used only from the TeamUi worker thread. */
public final class BrowserResearchClient {
    private static final int CONNECT_TIMEOUT_MS = 7000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_RESPONSE_BYTES = 512 * 1024;

    public static final class Result {
        public final boolean ok;
        public final String error;
        public final JSONObject data;
        public final int httpCode;
        Result(boolean ok, String error, JSONObject data, int httpCode) {
            this.ok = ok; this.error = error == null ? "" : error;
            this.data = data; this.httpCode = httpCode;
        }
    }

    private BrowserResearchClient() {}

    public static boolean paired(MainActivity a, Store store) {
        return VisionPcConnection.paired(a, store);
    }

    public static String pcName(Store store) {
        String value = VisionPcConnection.name(store);
        return value == null || value.isEmpty() ? "VISION PC" : value;
    }

    public static Result submitResearch(MainActivity a, Store store, String query) {
        try {
            String clean = query == null ? "" : query.trim();
            if (clean.length() < 3 || clean.length() > 500) {
                return new Result(false, "Výskumné zadanie musí mať 3 až 500 znakov.", null, 0);
            }
            String body = "{\"query\":" + quote(clean) + "}";
            return request(a, store, "POST", "/api/research", body);
        } catch (Exception ex) {
            return new Result(false, safeMessage(ex), null, 0);
        }
    }

    public static Result job(MainActivity a, Store store, String id) {
        if (id == null || !id.matches("[a-fA-F0-9]{8,32}")) {
            return new Result(false, "Neplatné ID výskumu.", null, 0);
        }
        return request(a, store, "GET", "/api/jobs/" + id, null);
    }

    public static Result cancel(MainActivity a, Store store, String id) {
        if (id == null || !id.matches("[a-fA-F0-9]{8,32}")) {
            return new Result(false, "Neplatné ID výskumu.", null, 0);
        }
        return request(a, store, "POST", "/api/cancel/" + id, "{}");
    }

    private static Result request(Context context, Store store, String method, String path, String body) {
        HttpURLConnection connection = null;
        try {
            String base = store.get("vision_pc_code_host", "");
            String token = VisionPcConnection.token(context);
            if (base.isEmpty() || token == null || token.length() < 24) {
                return new Result(false, "VISION PC nie je spárované.", null, 0);
            }
            // Revalidate the LAN endpoint on each call; the saved host is not trusted input.
            base = CodeStudioApiClient.normalizeAndValidateBaseUrl(base);
            connection = (HttpURLConnection) new URL(base + path).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String raw = readBounded(stream);
            JSONObject json = new JSONObject(raw);
            boolean ok = code >= 200 && code < 300 && json.optBoolean("ok", code < 300);
            return new Result(ok, ok ? "" : json.optString("error", "VISION PC HTTP " + code), json, code);
        } catch (Exception ex) {
            return new Result(false, safeMessage(ex), null, 0);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder(value.length() + 16).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default: if (c < 0x20) out.append(String.format("\\u%04x", (int)c)); else out.append(c);
            }
        }
        return out.append('"').toString();
    }

    private static String readBounded(InputStream input) throws Exception {
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192]; int n, total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_RESPONSE_BYTES) throw new IllegalStateException("PC odpoveď prekročila limit 512 KB.");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.trim().isEmpty()) return "Spojenie s VISION PC zlyhalo.";
        return message.length() > 240 ? message.substring(0, 240) : message;
    }
}
