package sk.vision.assistant;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * VISION 7.3 Android-to-PC Code Studio API bridge.
 *
 * The class does not persist or log the bearer token. Keep it in the app's
 * existing encrypted connection store and pass it only at construction.
 * Callbacks run on this client's background IO thread; post to the Android
 * main thread before updating Views.
 */
public final class CodeStudioApiClient implements Closeable {
    public interface Callback {
        void onSuccess(String json);
        void onError(String message);
    }

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    private final String baseUrl;
    private final String bearerToken;
    private final ExecutorService io;
    private volatile boolean closed;

    public CodeStudioApiClient(String baseUrl, String bearerToken) {
        this.baseUrl = normalizeAndValidateBaseUrl(baseUrl);
        if (bearerToken == null || bearerToken.trim().length() < 24) {
            throw new IllegalArgumentException("Neplatný VISION PC token.");
        }
        this.bearerToken = bearerToken.trim();
        this.io = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "vision-code-studio-api");
            t.setDaemon(true);
            return t;
        });
    }

    public static String normalizeAndValidateBaseUrl(String value) {
        try {
            URI uri = new URI(value == null ? "" : value.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!("http".equals(scheme) || "https".equals(scheme)) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException("Zadaj platnú HTTP(S) adresu VISION PC.");
            }
            // Pairing is intended for a trusted private LAN, not a public host.
            InetAddress address = InetAddress.getByName(uri.getHost());
            if (!(address.isSiteLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress())) {
                throw new IllegalArgumentException("VISION PC musí byť na súkromnej lokálnej sieti.");
            }
            String path = uri.getPath();
            if (path != null && !path.isEmpty() && !"/".equals(path)) {
                throw new IllegalArgumentException("Adresa VISION PC nesmie obsahovať podcestu.");
            }
            int port = uri.getPort();
            if (port == 0 || port > 65535) throw new IllegalArgumentException("Neplatný port PC uzla.");
            return scheme + "://" + uri.getRawAuthority();
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Neplatná adresa VISION PC.", ex);
        }
    }

    /** Builds a VISION PC URL from a LAN IP/hostname, defaulting to port 8766. */
    public static String baseUrlForHost(String hostInput) {
        String value = hostInput == null ? "" : hostInput.trim();
        if (value.startsWith("http://")) value = value.substring(7);
        else if (value.startsWith("https://")) value = value.substring(8);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (value.isEmpty() || value.indexOf('/') >= 0 || value.indexOf('@') >= 0) {
            throw new IllegalArgumentException("Zadaj IP adresu VISION PC bez podcesty.");
        }
        // VISION PC Browser Engine listens on 8766. Existing host strings
        // without an explicit port get the correct Code Studio port here.
        if (value.lastIndexOf(':') < 0) value += ":8766";
        return normalizeAndValidateBaseUrl("http://" + value);
    }

    private static String enc(String value) {
        try { return URLEncoder.encode(value == null ? "" : value, "UTF-8"); }
        catch (Exception ex) { throw new IllegalArgumentException(ex); }
    }

    private static String q(String value) {
        String s = value == null ? "" : value;
        StringBuilder out = new StringBuilder(s.length() + 16).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        return out.append('"').toString();
    }

    private void request(String method, String path, String body, Callback callback) {
        if (closed) {
            if (callback != null) callback.onError("VISION Code Studio klient je zatvorený.");
            return;
        }
        io.execute(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(baseUrl + path);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod(method);
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
                connection.setRequestProperty("X-Content-Type-Options", "nosniff");
                if (body != null) {
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    connection.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
                }
                int code = connection.getResponseCode();
                InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
                String response = readBounded(stream);
                if (code < 200 || code >= 300) {
                    if (callback != null) callback.onError("VISION PC HTTP " + code + ": " + response);
                } else if (callback != null) {
                    callback.onSuccess(response);
                }
            } catch (Exception ex) {
                if (callback != null) callback.onError(ex.getMessage() == null ? "Spojenie s VISION PC zlyhalo." : ex.getMessage());
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private static String readBounded(InputStream input) throws Exception {
        if (input == null) return "";
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0, count;
            while ((count = in.read(buffer)) != -1) {
                total += count;
                if (total > MAX_RESPONSE_BYTES) throw new IllegalStateException("Odpoveď VISION PC prekročila limit 2 MB.");
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    public void getProjects(Callback cb) { request("GET", "/api/code/projects", null, cb); }
    public void createProject(String name, String template, Callback cb) {
        request("POST", "/api/code/projects/create", "{\"name\":" + q(name) + ",\"template\":" + q(template) + "}", cb);
    }
    public void getTree(String project, Callback cb) {
        request("GET", "/api/code/tree?project=" + enc(project), null, cb);
    }
    public void readFile(String project, String path, Callback cb) {
        request("GET", "/api/code/file?project=" + enc(project) + "&path=" + enc(path), null, cb);
    }
    public void stageWrite(String project, String path, String content, String baseHash, Callback cb) {
        String json = "{\"project\":" + q(project) + ",\"path\":" + q(path)
                + ",\"content\":" + q(content) + ",\"baseHash\":" + (baseHash == null ? "null" : q(baseHash)) + "}";
        request("POST", "/api/code/changes/stage", json, cb);
    }
    public void getChanges(Callback cb) { request("GET", "/api/code/changes", null, cb); }
    public void approveChange(String changeId, Callback cb) { request("POST", "/api/code/changes/" + enc(changeId) + "/approve", "{}", cb); }
    public void rejectChange(String changeId, Callback cb) { request("POST", "/api/code/changes/" + enc(changeId) + "/reject", "{}", cb); }
    public void getExecutions(Callback cb) { request("GET", "/api/code/executions", null, cb); }
    public void planExecution(String project, String profile, int timeoutSeconds, Callback cb) {
        String json = "{\"project\":" + q(project) + ",\"profile\":" + q(profile) + ",\"timeoutSeconds\":" + Math.max(5, Math.min(120, timeoutSeconds)) + "}";
        request("POST", "/api/code/executions/plan", json, cb);
    }
    public void approveExecution(String executionId, boolean confirmCodeExecution, Callback cb) {
        String json = "{\"confirmCodeExecution\":" + confirmCodeExecution + "}";
        request("POST", "/api/code/executions/" + enc(executionId) + "/approve", json, cb);
    }
    public void rejectExecution(String executionId, Callback cb) { request("POST", "/api/code/executions/" + enc(executionId) + "/reject", "{}", cb); }
    public void cancelExecution(String executionId, Callback cb) { request("POST", "/api/code/executions/" + enc(executionId) + "/cancel", "{}", cb); }

    @Override public void close() {
        closed = true;
        io.shutdownNow();
    }
}
