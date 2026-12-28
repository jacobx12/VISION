package sk.vision.assistant;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Real API clients for Centrum prepojení (v2.2). All calls blocking —
 *  run on a background thread. Keys/tokens come from encrypted storage
 *  (Net.saveSecret) and are never logged or put in error text. */
public final class ConnectorApi {
    private ConnectorApi() {}

    public static final class ApiException extends Exception {
        public final int code;
        ApiException(int code, String msg) { super(msg); this.code = code; }
    }

    static final class Resp {
        int code; String body = "";
    }

    static Resp http(String method, String url, String bearer,
                     String contentType, byte[] payload,
                     String... headers) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", "VISION/2.3 (Android)");
        c.setRequestProperty("Accept", "application/json");
        if (bearer != null && !bearer.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + bearer);
        }
        for (int i = 0; i + 1 < headers.length; i += 2) {
            c.setRequestProperty(headers[i], headers[i + 1]);
        }
        if (payload != null) {
            c.setDoOutput(true);
            if (contentType != null) c.setRequestProperty("Content-Type", contentType);
            OutputStream os = c.getOutputStream();
            os.write(payload);
            os.close();
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        InputStream in = r.code >= 200 && r.code < 400
                ? c.getInputStream() : c.getErrorStream();
        if (in != null) {
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
            br.close();
            r.body = sb.toString();
        }
        c.disconnect();
        return r;
    }

    static JSONObject jsonOk(Resp r) throws Exception {
        if (r.code < 200 || r.code >= 300) {
            throw new ApiException(r.code,
                    ConnectorCore.safeError(r.code, r.body));
        }
        return r.body.trim().isEmpty() ? new JSONObject()
                : new JSONObject(r.body);
    }

    static JSONObject getJson(String url, String bearer, String... headers)
            throws Exception {
        return jsonOk(http("GET", url, bearer, null, null, headers));
    }

    static JSONObject postJson(String url, String bearer, JSONObject body,
                               String... headers) throws Exception {
        return jsonOk(http("POST", url, bearer, "application/json",
                body.toString().getBytes(StandardCharsets.UTF_8), headers));
    }

    static JSONObject postForm(String url, java.util.Map<String, String> form)
            throws Exception {
        return jsonOk(http("POST", url, null,
                "application/x-www-form-urlencoded",
                ConnectorCore.form(form).getBytes(StandardCharsets.UTF_8)));
    }

    // ---------------- OAuth token handling ----------------
    /** 8.10 D3: returns whether the tokens verifiably stored.
     *  The expiry timestamp is written only when the access token
     *  really saved — before, a failed save still marked the
     *  connection fresh and the failure surfaced later as a
     *  mysterious "not connected". */
    static boolean saveTokens(Context ctx, Store store, String prefix,
                              JSONObject tok) {
        String access = tok.optString("access_token", "");
        String refresh = tok.optString("refresh_token", "");
        long expiresIn = tok.optLong("expires_in", 3600);
        boolean ok = true;
        if (!access.isEmpty()) {
            ok = Net.saveSecret(ctx, prefix + "_access_key_enc", access);
            if (ok) {
                store.putLong(prefix + "_exp",
                        System.currentTimeMillis()
                                + (expiresIn - 60) * 1000L);
            }
        }
        if (!refresh.isEmpty()) {
            ok = Net.saveSecret(ctx, prefix + "_refresh_key_enc",
                    refresh) && ok;
        }
        return ok;
    }

    /** Valid access token, refreshing when expired. prefix google/spotify. */
    static String accessToken(Context ctx, Store store, String prefix)
            throws Exception {
        String access = Net.loadSecret(ctx, prefix + "_access_key_enc");
        if (access != null && !access.isEmpty()
                && System.currentTimeMillis() < store.getLong(prefix + "_exp", 0)) {
            return access;
        }
        String refresh = Net.loadSecret(ctx, prefix + "_refresh_key_enc");
        if (refresh == null || refresh.isEmpty()) {
            throw new ApiException(401, "Nepripojené — pripoj sa v Centre prepojení.");
        }
        JSONObject tok;
        if ("google".equals(prefix)) {
            tok = postForm("https://oauth2.googleapis.com/token",
                    ConnectorCore.fields(
                            "client_id", store.get("google_client_id", ""),
                            "client_secret", secretOrEmpty(ctx, "google_secret_key_enc"),
                            "refresh_token", refresh,
                            "grant_type", "refresh_token"));
        } else {
            tok = postForm("https://accounts.spotify.com/api/token",
                    ConnectorCore.fields(
                            "client_id", store.get("spotify_client_id", ""),
                            "refresh_token", refresh,
                            "grant_type", "refresh_token"));
        }
        saveTokens(ctx, store, prefix, tok);
        String fresh = Net.loadSecret(ctx, prefix + "_access_key_enc");
        if (fresh == null || fresh.isEmpty()) {
            throw new ApiException(401, "Token sa nepodarilo obnoviť, pripoj sa znova.");
        }
        return fresh;
    }

    static String secretOrEmpty(Context ctx, String key) {
        String s = Net.loadSecret(ctx, key);
        return s == null ? "" : s;
    }

    public static String googleExchange(Context ctx, Store store, String code,
                                        String verifier, String redirect)
            throws Exception {
        JSONObject tok = postForm("https://oauth2.googleapis.com/token",
                ConnectorCore.fields(
                        "client_id", store.get("google_client_id", ""),
                        "client_secret", secretOrEmpty(ctx, "google_secret_key_enc"),
                        "code", code,
                        "code_verifier", verifier,
                        "redirect_uri", redirect,
                        "grant_type", "authorization_code"));
        saveTokens(ctx, store, "google", tok);
        // who am I (best effort, for the card status)
        try {
            String at = Net.loadSecret(ctx, "google_access_key_enc");
            JSONObject me = getJson(
                    "https://www.googleapis.com/oauth2/v2/userinfo", at);
            String email = me.optString("email", "");
            if (!email.isEmpty()) store.put("google_email", email);
            return email;
        } catch (Exception ignored) {
            return "";
        }
    }

    public static void spotifyExchange(Context ctx, Store store, String code,
                                       String verifier) throws Exception {
        JSONObject tok = postForm("https://accounts.spotify.com/api/token",
                ConnectorCore.fields(
                        "client_id", store.get("spotify_client_id", ""),
                        "code", code,
                        "code_verifier", verifier,
                        "redirect_uri", ConnectorCore.SPOTIFY_REDIRECT,
                        "grant_type", "authorization_code"));
        saveTokens(ctx, store, "spotify", tok);
    }

    // ---------------- Google: Gmail ----------------
    private static String header(JSONObject msg, String name) {
        JSONArray hs = msg.optJSONObject("payload") == null ? null
                : msg.optJSONObject("payload").optJSONArray("headers");
        if (hs == null) return "";
        for (int i = 0; i < hs.length(); i++) {
            JSONObject h = hs.optJSONObject(i);
            if (h != null && name.equalsIgnoreCase(h.optString("name"))) {
                return h.optString("value");
            }
        }
        return "";
    }

    public static String gmailList(Context ctx, Store store, String query,
                                   boolean en) throws Exception {
        String at = accessToken(ctx, store, "google");
        String url = "https://gmail.googleapis.com/gmail/v1/users/me/messages"
                + "?maxResults=6"
                + (query == null || query.isEmpty() ? ""
                        : "&q=" + ConnectorCore.enc(query));
        JSONObject list = getJson(url, at);
        JSONArray msgs = list.optJSONArray("messages");
        if (msgs == null || msgs.length() == 0) {
            return en ? "No e-mails found." : "Žiadne maily som nenašiel.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < msgs.length(); i++) {
            String id = msgs.getJSONObject(i).optString("id");
            JSONObject m = getJson("https://gmail.googleapis.com/gmail/v1"
                    + "/users/me/messages/" + id
                    + "?format=metadata&metadataHeaders=Subject"
                    + "&metadataHeaders=From&metadataHeaders=Date", at);
            sb.append("• ").append(header(m, "Subject"))
                    .append(" — ").append(header(m, "From"))
                    .append("\n  ").append(ConnectorCore.truncate(
                            m.optString("snippet"), 140)).append('\n');
        }
        store.put("conn_cache_gmail", sb.toString().trim());
        store.putLong("conn_cache_gmail_at", System.currentTimeMillis());
        return sb.toString().trim();
    }

    public static int gmailUnreadCount(Context ctx, Store store)
            throws Exception {
        String at = accessToken(ctx, store, "google");
        JSONObject list = getJson("https://gmail.googleapis.com/gmail/v1"
                + "/users/me/messages?maxResults=1&q=is:unread", at);
        return list.optInt("resultSizeEstimate", 0);
    }

    private static String extractText(JSONObject part) {
        if (part == null) return "";
        String mime = part.optString("mimeType");
        JSONObject body = part.optJSONObject("body");
        if (body != null && "text/plain".equals(mime)
                && !body.optString("data").isEmpty()) {
            try {
                return new String(ConnectorCore.base64UrlDecode(
                        body.optString("data")), StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }
        JSONArray parts = part.optJSONArray("parts");
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                String t = extractText(parts.optJSONObject(i));
                if (!t.isEmpty()) return t;
            }
        }
        return "";
    }

    public static String gmailRead(Context ctx, Store store, String query,
                                   boolean en) throws Exception {
        String at = accessToken(ctx, store, "google");
        JSONObject list = getJson("https://gmail.googleapis.com/gmail/v1"
                + "/users/me/messages?maxResults=1&q="
                + ConnectorCore.enc(query == null || query.isEmpty()
                        ? "in:inbox" : query), at);
        JSONArray msgs = list.optJSONArray("messages");
        if (msgs == null || msgs.length() == 0) {
            return en ? "No matching e-mail." : "Taký mail som nenašiel.";
        }
        String id = msgs.getJSONObject(0).optString("id");
        JSONObject m = getJson("https://gmail.googleapis.com/gmail/v1"
                + "/users/me/messages/" + id + "?format=full", at);
        String text = extractText(m.optJSONObject("payload"));
        if (text.isEmpty()) text = m.optString("snippet");
        return (en ? "Subject: " : "Predmet: ") + header(m, "Subject")
                + "\n" + (en ? "From: " : "Od: ") + header(m, "From")
                + "\n\n" + ConnectorCore.truncate(text.trim(), 2500);
    }

    public static String gmailDraft(Context ctx, Store store, String to,
                                    String subject, String body, boolean en)
            throws Exception {
        String at = accessToken(ctx, store, "google");
        JSONObject msg = new JSONObject().put("raw",
                ConnectorCore.gmailRaw(to, subject, body));
        JSONObject draft = new JSONObject().put("message", msg);
        postJson("https://gmail.googleapis.com/gmail/v1/users/me/drafts",
                at, draft);
        return en ? "Draft saved in Gmail (not sent)."
                  : "Návrh uložený v Gmaile (neodoslaný).";
    }

    public static String gmailSend(Context ctx, Store store, String to,
                                   String subject, String body, boolean en)
            throws Exception {
        String at = accessToken(ctx, store, "google");
        JSONObject msg = new JSONObject().put("raw",
                ConnectorCore.gmailRaw(to, subject, body));
        postJson("https://gmail.googleapis.com/gmail/v1/users/me/messages/send",
                at, msg);
        return en ? "E-mail sent to " + to + "."
                  : "Mail odoslaný na " + to + ".";
    }

    // ---------------- Google: Calendar ----------------
    private static String rfc3339(long ms) {
        SimpleDateFormat f = new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    public static String gcalendarList(Context ctx, Store store, boolean en)
            throws Exception {
        String at = accessToken(ctx, store, "google");
        long now = System.currentTimeMillis();
        JSONObject o = getJson("https://www.googleapis.com/calendar/v3"
                + "/calendars/primary/events?singleEvents=true"
                + "&orderBy=startTime&maxResults=8&timeMin="
                + ConnectorCore.enc(rfc3339(now))
                + "&timeMax=" + ConnectorCore.enc(rfc3339(now + 7L * 86400000)),
                at);
        JSONArray items = o.optJSONArray("items");
        if (items == null || items.length() == 0) {
            return en ? "No events in the next 7 days."
                      : "V najbližších 7 dňoch žiadne udalosti.";
        }
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat df = new SimpleDateFormat("dd.MM. HH:mm",
                Locale.forLanguageTag(en ? "en" : "sk"));
        for (int i = 0; i < items.length(); i++) {
            JSONObject e = items.getJSONObject(i);
            JSONObject start = e.optJSONObject("start");
            String when = start == null ? ""
                    : start.optString("dateTime", start.optString("date"));
            String nice = when;
            try {
                SimpleDateFormat in = new SimpleDateFormat(
                        "yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT);
                nice = df.format(in.parse(when));
            } catch (Exception ignored) {}
            sb.append("• ").append(nice).append("  ")
                    .append(e.optString("summary", "(bez názvu)")).append('\n');
        }
        store.put("conn_cache_gcalendar", sb.toString().trim());
        return sb.toString().trim();
    }

    public static String gcalendarAdd(Context ctx, Store store, String title,
                                      long minutesFromNow, boolean en)
            throws Exception {
        String at = accessToken(ctx, store, "google");
        long start = System.currentTimeMillis()
                + Math.max(1, minutesFromNow) * 60000L;
        JSONObject ev = new JSONObject()
                .put("summary", title)
                .put("start", new JSONObject().put("dateTime", rfc3339(start)))
                .put("end", new JSONObject().put("dateTime",
                        rfc3339(start + 3600000L)));
        JSONObject created = postJson("https://www.googleapis.com/calendar/v3"
                + "/calendars/primary/events", at, ev);
        store.put("conn_last_gcal_event", created.optString("id"));
        return (en ? "Event created: " : "Udalosť vytvorená: ") + title;
    }

    public static void gcalendarDeleteLast(Context ctx, Store store) {
        try {
            String id = store.get("conn_last_gcal_event", "");
            if (id.isEmpty()) return;
            String at = accessToken(ctx, store, "google");
            http("DELETE", "https://www.googleapis.com/calendar/v3"
                    + "/calendars/primary/events/" + ConnectorCore.enc(id),
                    at, null, null);
            store.put("conn_last_gcal_event", "");
        } catch (Exception ignored) {}
    }

    // ---------------- Google: Drive ----------------
    public static String driveList(Context ctx, Store store, String query,
                                   boolean en) throws Exception {
        String at = accessToken(ctx, store, "google");
        String q = query == null || query.isEmpty()
                ? "trashed=false"
                : "trashed=false and name contains '"
                        + query.replace("'", "") + "'";
        JSONObject o = getJson("https://www.googleapis.com/drive/v3/files"
                + "?pageSize=10&orderBy=modifiedTime desc"
                + "&fields=files(id,name,mimeType,modifiedTime,size)"
                + "&q=" + ConnectorCore.enc(q), at);
        JSONArray files = o.optJSONArray("files");
        if (files == null || files.length() == 0) {
            return en ? "No files found on Drive."
                      : "Na Drive som nič nenašiel.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            sb.append("• ").append(f.optString("name"))
                    .append(" (").append(f.optString("mimeType")).append(")\n");
        }
        return sb.toString().trim();
    }

    public static String driveRead(Context ctx, Store store, String name,
                                   boolean en) throws Exception {
        String at = accessToken(ctx, store, "google");
        String q = "trashed=false and name contains '"
                + name.replace("'", "") + "'";
        JSONObject o = getJson("https://www.googleapis.com/drive/v3/files"
                + "?pageSize=1&fields=files(id,name,mimeType)&q="
                + ConnectorCore.enc(q), at);
        JSONArray files = o.optJSONArray("files");
        if (files == null || files.length() == 0) {
            return en ? "File not found on Drive."
                      : "Súbor na Drive som nenašiel.";
        }
        JSONObject f = files.getJSONObject(0);
        String id = f.optString("id");
        String mime = f.optString("mimeType");
        String url;
        if (mime.startsWith("application/vnd.google-apps")) {
            url = "https://www.googleapis.com/drive/v3/files/" + id
                    + "/export?mimeType=text/plain";
        } else {
            url = "https://www.googleapis.com/drive/v3/files/" + id
                    + "?alt=media";
        }
        Resp r = http("GET", url, at, null, null);
        if (r.code < 200 || r.code >= 300) {
            throw new ApiException(r.code,
                    ConnectorCore.safeError(r.code, r.body));
        }
        return f.optString("name") + ":\n"
                + ConnectorCore.truncate(r.body.trim(), 3000);
    }

    public static String driveUpload(Context ctx, Store store, String name,
                                     String text, boolean en) throws Exception {
        String at = accessToken(ctx, store, "google");
        String boundary = "ultron" + System.currentTimeMillis();
        JSONObject meta = new JSONObject().put("name", name)
                .put("mimeType", "text/plain");
        String body = "--" + boundary + "\r\n"
                + "Content-Type: application/json; charset=UTF-8\r\n\r\n"
                + meta.toString() + "\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                + text + "\r\n--" + boundary + "--";
        Resp r = http("POST", "https://www.googleapis.com/upload/drive/v3"
                + "/files?uploadType=multipart", at,
                "multipart/related; boundary=" + boundary,
                body.getBytes(StandardCharsets.UTF_8));
        jsonOk(r);
        return en ? "Uploaded to Drive: " + name
                  : "Nahrané na Drive: " + name;
    }

    // ---------------- Google: Tasks ----------------
    private static String firstTaskList(Context ctx, Store store)
            throws Exception {
        String at = accessToken(ctx, store, "google");
        JSONObject o = getJson("https://tasks.googleapis.com/tasks/v1"
                + "/users/@me/lists?maxResults=1", at);
        JSONArray items = o.optJSONArray("items");
        if (items == null || items.length() == 0) {
            throw new ApiException(404, "Žiadny zoznam úloh.");
        }
        return items.getJSONObject(0).optString("id");
    }

    public static String gtasksList(Context ctx, Store store, boolean en)
            throws Exception {
        String at = accessToken(ctx, store, "google");
        String list = firstTaskList(ctx, store);
        JSONObject o = getJson("https://tasks.googleapis.com/tasks/v1/lists/"
                + ConnectorCore.enc(list) + "/tasks?showCompleted=false", at);
        JSONArray items = o.optJSONArray("items");
        if (items == null || items.length() == 0) {
            return en ? "No open Google tasks." : "Žiadne otvorené Google úlohy.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length(); i++) {
            JSONObject t = items.getJSONObject(i);
            sb.append("• ").append(t.optString("title"));
            if (!t.optString("due").isEmpty()) {
                sb.append(" (").append(t.optString("due").substring(0,
                        Math.min(10, t.optString("due").length()))).append(')');
            }
            sb.append('\n');
        }
        store.put("conn_cache_gtasks", sb.toString().trim());
        return sb.toString().trim();
    }

    public static String gtasksAdd(Context ctx, Store store, String title,
                                   boolean en) throws Exception {
        String at = accessToken(ctx, store, "google");
        String list = firstTaskList(ctx, store);
        JSONObject created = postJson("https://tasks.googleapis.com/tasks/v1"
                + "/lists/" + ConnectorCore.enc(list) + "/tasks", at,
                new JSONObject().put("title", title));
        store.put("conn_last_gtask", list + "|" + created.optString("id"));
        return (en ? "Task added: " : "Úloha pridaná: ") + title;
    }

    public static void gtasksDeleteLast(Context ctx, Store store) {
        try {
            String[] p = store.get("conn_last_gtask", "").split("\\|", 2);
            if (p.length != 2) return;
            String at = accessToken(ctx, store, "google");
            http("DELETE", "https://tasks.googleapis.com/tasks/v1/lists/"
                    + ConnectorCore.enc(p[0]) + "/tasks/"
                    + ConnectorCore.enc(p[1]), at, null, null);
            store.put("conn_last_gtask", "");
        } catch (Exception ignored) {}
    }

    public static String gtasksDone(Context ctx, Store store, String titlePart,
                                    boolean en) throws Exception {
        String at = accessToken(ctx, store, "google");
        String list = firstTaskList(ctx, store);
        JSONObject o = getJson("https://tasks.googleapis.com/tasks/v1/lists/"
                + ConnectorCore.enc(list) + "/tasks?showCompleted=false", at);
        JSONArray items = o.optJSONArray("items");
        String folded = Commands.fold(titlePart);
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject t = items.getJSONObject(i);
                if (Commands.fold(t.optString("title")).contains(folded)) {
                    JSONObject patch = new JSONObject()
                            .put("id", t.optString("id"))
                            .put("status", "completed");
                    Resp r = http("PATCH",
                            "https://tasks.googleapis.com/tasks/v1/lists/"
                            + ConnectorCore.enc(list) + "/tasks/"
                            + ConnectorCore.enc(t.optString("id")),
                            at, "application/json",
                            patch.toString().getBytes(StandardCharsets.UTF_8));
                    jsonOk(r);
                    return (en ? "Task done: " : "Úloha hotová: ")
                            + t.optString("title");
                }
            }
        }
        return en ? "Task not found." : "Úlohu som nenašiel.";
    }

    // ---------------- YouTube ----------------
    public static String youtubeSearch(Context ctx, Store store, String query,
                                       boolean en) throws Exception {
        String key = secretOrEmpty(ctx, "youtube_key_enc");
        if (key.isEmpty()) throw new ApiException(401, "Chýba YouTube API kľúč.");
        JSONObject o = getJson("https://www.googleapis.com/youtube/v3/search"
                + "?part=snippet&type=video,channel&maxResults=6&q="
                + ConnectorCore.enc(query) + "&key=" + ConnectorCore.enc(key),
                null);
        JSONArray items = o.optJSONArray("items");
        if (items == null || items.length() == 0) {
            return en ? "Nothing found on YouTube."
                      : "Na YouTube som nič nenašiel.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.getJSONObject(i);
            JSONObject sn = it.optJSONObject("snippet");
            JSONObject id = it.optJSONObject("id");
            String title = sn == null ? "" : sn.optString("title");
            String channel = sn == null ? "" : sn.optString("channelTitle");
            String link = "";
            if (id != null && !id.optString("videoId").isEmpty()) {
                link = "https://www.youtube.com/watch?v="
                        + id.optString("videoId");
            } else if (id != null && !id.optString("channelId").isEmpty()) {
                link = "https://www.youtube.com/channel/"
                        + id.optString("channelId");
            }
            sb.append("• ").append(title).append(" — ").append(channel);
            if (!link.isEmpty()) sb.append("\n  ").append(link);
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    // ---------------- GitHub ----------------
    private static String githubToken(Context ctx) throws Exception {
        String t = secretOrEmpty(ctx, "github_key_enc");
        if (t.isEmpty()) throw new ApiException(401, "Chýba GitHub token.");
        return t;
    }

    private static JSONObject githubGet(Context ctx, String path)
            throws Exception {
        return getJson("https://api.github.com" + path, githubToken(ctx),
                "Accept", "application/vnd.github+json",
                "X-GitHub-Api-Version", "2022-11-28");
    }

    private static JSONArray githubGetArray(Context ctx, String path)
            throws Exception {
        Resp r = http("GET", "https://api.github.com" + path,
                githubToken(ctx), null, null,
                "Accept", "application/vnd.github+json",
                "X-GitHub-Api-Version", "2022-11-28");
        if (r.code < 200 || r.code >= 300) {
            throw new ApiException(r.code,
                    ConnectorCore.safeError(r.code, r.body));
        }
        return new JSONArray(r.body);
    }

    public static String githubTest(Context ctx, Store store, boolean en)
            throws Exception {
        JSONObject me = githubGet(ctx, "/user");
        String login = me.optString("login");
        store.put("github_login", login);
        return (en ? "GitHub connected as " : "GitHub pripojený ako ") + login;
    }

    public static String githubRepos(Context ctx, boolean en) throws Exception {
        JSONArray repos = githubGetArray(ctx,
                "/user/repos?sort=updated&per_page=10");
        if (repos.length() == 0) {
            return en ? "No repositories." : "Žiadne repozitáre.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < repos.length(); i++) {
            JSONObject r = repos.getJSONObject(i);
            sb.append("• ").append(r.optString("full_name"))
                    .append(r.optBoolean("private") ? " (private)" : "")
                    .append(" — ").append(ConnectorCore.truncate(
                            r.optString("description"), 80)).append('\n');
        }
        return sb.toString().trim();
    }

    public static String githubIssues(Context ctx, boolean en) throws Exception {
        JSONArray issues = githubGetArray(ctx,
                "/issues?filter=assigned&state=open&per_page=10");
        if (issues.length() == 0) {
            return en ? "No open issues assigned to you."
                      : "Žiadne otvorené issues priradené tebe.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < issues.length(); i++) {
            JSONObject it = issues.getJSONObject(i);
            JSONObject repo = it.optJSONObject("repository");
            sb.append("• ").append(repo == null ? ""
                    : repo.optString("full_name"))
                    .append(" #").append(it.optInt("number")).append(' ')
                    .append(it.optString("title")).append('\n');
        }
        return sb.toString().trim();
    }

    public static String githubCommits(Context ctx, String ownerRepo,
                                       boolean en) throws Exception {
        JSONArray commits = githubGetArray(ctx, "/repos/" + ownerRepo
                + "/commits?per_page=6");
        if (commits.length() == 0) {
            return en ? "No commits." : "Žiadne commity.";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < commits.length(); i++) {
            JSONObject c = commits.getJSONObject(i);
            JSONObject commit = c.optJSONObject("commit");
            String msg = commit == null ? "" : commit.optString("message");
            sb.append("• ").append(c.optString("sha").substring(0,
                    Math.min(7, c.optString("sha").length())))
                    .append(' ').append(ConnectorCore.truncate(
                            msg.split("\n")[0], 90)).append('\n');
        }
        return sb.toString().trim();
    }

    /** Returns a change note when the watched repo has a new commit. */
    public static String githubWatchCheck(Context ctx, Store store, boolean en)
            throws Exception {
        String repo = store.get("github_watch_repo", "");
        if (repo.isEmpty()) return "";
        JSONArray commits = githubGetArray(ctx, "/repos/" + repo
                + "/commits?per_page=1");
        if (commits.length() == 0) return "";
        JSONObject c = commits.getJSONObject(0);
        String sha = c.optString("sha");
        String seen = store.get("github_watch_sha", "");
        JSONObject commit = c.optJSONObject("commit");
        String msg = commit == null ? "" : commit.optString("message")
                .split("\n")[0];
        store.put("github_watch_sha", sha);
        if (seen.isEmpty()) {
            return (en ? "Watching " : "Sledujem ") + repo
                    + (en ? ", latest: " : ", posledný commit: ") + msg;
        }
        if (!seen.equals(sha)) {
            return (en ? "New commit in " : "Nový commit v ") + repo
                    + ": " + msg;
        }
        return "";
    }

    // ---------------- Home Assistant ----------------
    private static String haBase(Store store) {
        String url = store.get("ha_url", "").trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url;
    }

    public static String haTest(Context ctx, Store store, boolean en)
            throws Exception {
        JSONObject o = getJson(haBase(store) + "/api/",
                secretOrEmpty(ctx, "ha_key_enc"));
        return (en ? "Home Assistant connected: " : "Home Assistant pripojený: ")
                + o.optString("message", "OK");
    }

    public static String haEntities(Context ctx, Store store, String filter,
                                    boolean en) throws Exception {
        Resp r = http("GET", haBase(store) + "/api/states",
                secretOrEmpty(ctx, "ha_key_enc"), null, null);
        if (r.code < 200 || r.code >= 300) {
            throw new ApiException(r.code,
                    ConnectorCore.safeError(r.code, r.body));
        }
        JSONArray states = new JSONArray(r.body);
        String folded = Commands.fold(filter == null ? "" : filter);
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (int i = 0; i < states.length() && shown < 25; i++) {
            JSONObject s = states.getJSONObject(i);
            String id = s.optString("entity_id");
            JSONObject attrs = s.optJSONObject("attributes");
            String name = attrs == null ? id
                    : attrs.optString("friendly_name", id);
            if (!folded.isEmpty()
                    && !Commands.fold(id + " " + name).contains(folded)) {
                continue;
            }
            sb.append("• ").append(name).append(" (").append(id)
                    .append("): ").append(s.optString("state")).append('\n');
            shown++;
        }
        if (shown == 0) {
            return en ? "No matching entities." : "Žiadne zodpovedajúce entity.";
        }
        return sb.toString().trim();
    }

    public static String haSwitch(Context ctx, Store store, String entityId,
                                  boolean on, boolean en) throws Exception {
        String domain = entityId.contains(".")
                ? entityId.substring(0, entityId.indexOf('.')) : "switch";
        postJson(haBase(store) + "/api/services/" + domain + "/"
                + (on ? "turn_on" : "turn_off"),
                secretOrEmpty(ctx, "ha_key_enc"),
                new JSONObject().put("entity_id", entityId));
        return entityId + (on ? (en ? " turned on." : " zapnuté.")
                              : (en ? " turned off." : " vypnuté."));
    }

    // ---------------- Telegram ----------------
    public static String telegramTest(Context ctx, Store store, boolean en)
            throws Exception {
        String token = secretOrEmpty(ctx, "telegram_key_enc");
        JSONObject o = getJson("https://api.telegram.org/bot" + token
                + "/getMe", null);
        JSONObject result = o.optJSONObject("result");
        String name = result == null ? "" : result.optString("username");
        return (en ? "Telegram bot connected: @" : "Telegram bot pripojený: @")
                + name;
    }

    public static String telegramSend(Context ctx, Store store, String text,
                                      boolean en) throws Exception {
        String token = secretOrEmpty(ctx, "telegram_key_enc");
        String chat = store.get("telegram_chat_id", "");
        postJson("https://api.telegram.org/bot" + token + "/sendMessage",
                null, new JSONObject().put("chat_id", chat)
                        .put("text", text));
        return en ? "Telegram message sent." : "Telegram správa odoslaná.";
    }

    // ---------------- Spotify ----------------
    public static String spotifyNow(Context ctx, Store store, boolean en)
            throws Exception {
        String at = accessToken(ctx, store, "spotify");
        Resp r = http("GET", "https://api.spotify.com/v1/me/player/"
                + "currently-playing", at, null, null);
        if (r.code == 204 || r.body.trim().isEmpty()) {
            return en ? "Nothing is playing on Spotify."
                      : "Na Spotify teraz nič nehrá.";
        }
        JSONObject o = jsonOk(r);
        JSONObject item = o.optJSONObject("item");
        if (item == null) {
            return en ? "Nothing is playing on Spotify."
                      : "Na Spotify teraz nič nehrá.";
        }
        StringBuilder artists = new StringBuilder();
        JSONArray arr = item.optJSONArray("artists");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                if (i > 0) artists.append(", ");
                artists.append(arr.getJSONObject(i).optString("name"));
            }
        }
        return (o.optBoolean("is_playing")
                ? (en ? "Playing: " : "Hrá: ")
                : (en ? "Paused: " : "Pozastavené: "))
                + item.optString("name") + " — " + artists;
    }

    public static String spotifyControl(Context ctx, Store store,
                                        String action, boolean en)
            throws Exception {
        String at = accessToken(ctx, store, "spotify");
        String a = Commands.fold(action);
        Resp r;
        if (a.contains("pause") || a.contains("pauz")) {
            r = http("PUT", "https://api.spotify.com/v1/me/player/pause",
                    at, null, null);
        } else if (a.contains("next") || a.contains("dals")) {
            r = http("POST", "https://api.spotify.com/v1/me/player/next",
                    at, null, null);
        } else if (a.contains("prev") || a.contains("predos")) {
            r = http("POST", "https://api.spotify.com/v1/me/player/previous",
                    at, null, null);
        } else {
            r = http("PUT", "https://api.spotify.com/v1/me/player/play",
                    at, "application/json", "{}".getBytes(StandardCharsets.UTF_8));
        }
        if (r.code == 403) {
            throw new ApiException(403, en
                ? "Spotify refused playback control (usually needs Premium "
                  + "and an active device)."
                : "Spotify odmietol ovládanie (zvyčajne treba Premium "
                  + "a aktívne zariadenie).");
        }
        if (r.code < 200 || r.code >= 300) {
            throw new ApiException(r.code,
                    ConnectorCore.safeError(r.code, r.body));
        }
        return en ? "Spotify: done." : "Spotify: hotové.";
    }

    // ---------------- Wikipedia ----------------
    public static String wikipedia(String query, boolean en) throws Exception {
        String lang = en ? "en" : "sk";
        JSONObject s2 = getJson("https://" + lang
                + ".wikipedia.org/w/rest.php/v1/search/page?limit=1&q="
                + ConnectorCore.enc(query), null);
        JSONArray pages = s2.optJSONArray("pages");
        if (pages == null || pages.length() == 0) {
            return en ? "Wikipedia found nothing."
                      : "Wikipedia nič nenašla.";
        }
        String title = pages.getJSONObject(0).optString("title");
        JSONObject summary = getJson("https://" + lang
                + ".wikipedia.org/api/rest_v1/page/summary/"
                + ConnectorCore.enc(title.replace(' ', '_')), null);
        return title + ": " + ConnectorCore.truncate(
                summary.optString("extract"), 900)
                + "\nhttps://" + lang + ".wikipedia.org/wiki/"
                + ConnectorCore.enc(title.replace(' ', '_'));
    }
}
