package sk.vision.assistant;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** PC pairing + control over the local network (v2.9).
 *
 *  How it works: a small Python agent (AGENT_PY below, stdlib only)
 *  runs visibly on the user's computer on port 8765. At start it prints
 *  the computer's LAN IP and a 6-digit pairing code valid 10 minutes.
 *  Používateľ enters IP + code in the app; the app POSTs /pair {code} and
 *  receives a random token, stored encrypted (pc_token_enc via
 *  Net.saveSecret, AndroidKeyStore AES-GCM). The host goes to the
 *  store key pc_host. Every command is POST /cmd with
 *  "Authorization: Bearer <token>" and JSON {action, args}; the agent
 *  answers {ok, result} or {ok:false, error} and only ever runs an
 *  allowlist of actions — no free shell command, no hidden control:
 *  closing the agent window stops control immediately, and screenshot
 *  / lock / closing a PC window happen only on an authenticated
 *  command from the app (window close also needs UI confirmation).
 *
 *  All network methods here are BLOCKING — call them on a background
 *  thread. Without pairing they honestly fail; nothing pretends the
 *  PC is reachable. LAN only: the agent must never be port-forwarded
 *  from the internet (plain HTTP on the home network by design, the
 *  token is the credential; the agent stores only its SHA-256 hash).
 */
public final class PcLink {
    private PcLink() {}

    public static final int PORT = 8765;
    public static final String TOKEN_KEY = "pc_token_enc";
    public static final String HOST_KEY = "pc_host";
    public static final String NAME_KEY = "pc_name";
    public static final String PLATFORM_KEY = "pc_platform";
    public static final String AGENT_FILE_NAME = "ultron_pc_agent.py";

    /** Actions the agent allowlists; mirrored here for local checks. */
    public static final String[] ACTIONS = {
        "ping", "status", "open_url", "open_app",
        "volume_set", "volume_up", "volume_down", "volume_mute",
        "media", "clipboard_get", "clipboard_set",
        "notify", "screenshot", "lock",
        "window_list", "window_focus", "window_minimize",
        "window_maximize", "window_close",
    };

    /** App names the agent allowlists for open_app (per-OS mapping
     *  lives in the agent; anything else is refused there). */
    public static final String[] APP_NAMES = {
        "notepad", "calculator", "paint", "explorer", "files",
        "chrome", "firefox", "edge", "spotify", "vscode",
        "terminal", "settings", "taskmanager",
    };

    /** Outcome of a pairing/command. text is human-readable (already
     *  in the user's language); data carries the structured result object
     *  when the agent returned one (status, clipboard_get, screenshot
     *  with mime+base64), otherwise null. */
    public static final class Result {
        public final boolean ok;
        public final String text;
        public final JSONObject data;

        Result(boolean ok, String text, JSONObject data) {
            this.ok = ok;
            this.text = text == null ? "" : text;
            this.data = data;
        }

        static Result ok(String text, JSONObject data) {
            return new Result(true, text, data);
        }

        static Result fail(String text) {
            return new Result(false, text, null);
        }
    }

    // ---------------- pure helpers (unit-testable) ----------------

    /** Trim, drop an http:// prefix and trailing slashes. */
    public static String normalizeHost(String input) {
        if (input == null) return "";
        String h = input.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("http://")) h = h.substring(7);
        if (h.startsWith("https://")) h = h.substring(8);
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        return h.trim();
    }

    /** Accepts an IPv4 address or a hostname, optionally with :port
     *  (e.g. 192.168.1.10, 192.168.1.10:8765, moj-pc.local).
     *  Rejects spaces, paths, empty labels and bad octets/ports. */
    public static boolean isValidHost(String input) {
        String h = normalizeHost(input);
        if (h.isEmpty() || h.length() > 253) return false;
        if (h.indexOf(' ') >= 0 || h.indexOf('/') >= 0
                || h.indexOf('\\') >= 0 || h.indexOf('@') >= 0) {
            return false;
        }
        String host = h;
        int colon = h.lastIndexOf(':');
        if (colon >= 0) {
            host = h.substring(0, colon);
            String port = h.substring(colon + 1);
            if (port.isEmpty() || port.length() > 5) return false;
            for (int i = 0; i < port.length(); i++) {
                if (!Character.isDigit(port.charAt(i))) return false;
            }
            int p = Integer.parseInt(port);
            if (p < 1 || p > 65535) return false;
        }
        if (host.isEmpty()) return false;
        // IPv4?
        String[] parts = host.split("\\.", -1);
        boolean allNumeric = true;
        for (String part : parts) {
            if (part.isEmpty()) return false;
            for (int i = 0; i < part.length(); i++) {
                if (!Character.isDigit(part.charAt(i))) {
                    allNumeric = false;
                    break;
                }
            }
        }
        if (allNumeric) {
            if (parts.length != 4) return false;
            for (String part : parts) {
                if (part.length() > 3) return false;
                if (Integer.parseInt(part) > 255) return false;
            }
            return true;
        }
        // Hostname labels: letters/digits/hyphen, no leading/trailing '-'
        for (String label : parts) {
            if (label.length() > 63) return false;
            if (label.startsWith("-") || label.endsWith("-")) return false;
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                if (!Character.isLetterOrDigit(c) && c != '-') return false;
            }
        }
        return true;
    }

    /** Base URL for a stored/entered host; adds the default port. */
    public static String baseUrl(String hostInput) {
        String h = normalizeHost(hostInput);
        if (h.lastIndexOf(':') < 0) h = h + ":" + PORT;
        return "http://" + h;
    }

    /** Strip spaces/dashes from a typed pairing code. */
    public static String normalizePairingCode(String input) {
        if (input == null) return "";
        return input.replace(" ", "").replace("-", "").trim();
    }

    public static boolean isValidPairingCode(String input) {
        String c = normalizePairingCode(input);
        if (c.length() != 6) return false;
        for (int i = 0; i < c.length(); i++) {
            if (!Character.isDigit(c.charAt(i))) return false;
        }
        return true;
    }

    /** "123456" -> "123 456" for display; invalid input returned
     *  normalized but ungrouped. */
    public static String formatPairingCode(String input) {
        String c = normalizePairingCode(input);
        if (c.length() == 6) return c.substring(0, 3) + " " + c.substring(3);
        return c;
    }

    public static boolean isAllowedAction(String action) {
        if (action == null) return false;
        for (String a : ACTIONS) if (a.equals(action)) return true;
        return false;
    }

    /** Small builder: args("url", u, "percent", 40). */
    public static JSONObject args(Object... keyValues) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                o.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
            }
        } catch (Exception ignored) {}
        return o;
    }

    /** Wire format of a command: {"action": ..., "args": {...}}. */
    public static JSONObject buildCommandJson(String action,
                                              JSONObject args) {
        JSONObject o = new JSONObject();
        try {
            o.put("action", action == null ? "" : action);
            o.put("args", args == null ? new JSONObject() : args);
        } catch (Exception ignored) {}
        return o;
    }

    /** Wire format of pairing: {"code": "123456"}. */
    public static JSONObject buildPairJson(String code) {
        JSONObject o = new JSONObject();
        try {
            o.put("code", normalizePairingCode(code));
        } catch (Exception ignored) {}
        return o;
    }

    /** Agent errors are bilingual "SK / EN"; pick the user's side. */
    static String localizeAgentError(String error, boolean en) {
        if (error == null) return "";
        int sep = error.indexOf(" / ");
        if (sep < 0) return error;
        return en ? error.substring(sep + 3) : error.substring(0, sep);
    }

    /** Parse an agent reply {ok, result|error} into a Result.
     *  A string result becomes text; an object result becomes data
     *  (and text falls back to a short summary). Malformed JSON and
     *  missing fields fail honestly instead of throwing. */
    public static Result parseResponse(String body, boolean en) {
        if (body == null || body.trim().isEmpty()) {
            return Result.fail(en ? "The PC agent sent an empty reply."
                    : "PC agent poslal prázdnu odpoveď.");
        }
        JSONObject o;
        try {
            o = new JSONObject(body);
        } catch (Exception e) {
            return Result.fail(en
                    ? "The PC agent sent an unreadable reply — is that "
                      + "really the VISION agent on this address?"
                    : "PC agent poslal nečitateľnú odpoveď — je na tej "
                      + "adrese naozaj VISION agent?");
        }
        if (!o.optBoolean("ok", false)) {
            String err = localizeAgentError(o.optString("error", ""), en);
            return Result.fail(err.isEmpty()
                    ? (en ? "The PC refused the command."
                          : "PC príkaz odmietol.")
                    : err);
        }
        Object result = o.opt("result");
        if (result instanceof JSONObject) {
            return Result.ok("", (JSONObject) result);
        }
        if (result == null || result == JSONObject.NULL) {
            return Result.ok(en ? "Done." : "Hotovo.", null);
        }
        return Result.ok(String.valueOf(result), null);
    }

    public static Result parseResponse(String body) {
        return parseResponse(body, false);
    }

    /** Human status line from a status result object. */
    public static String describeStatus(JSONObject data, boolean en) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(data.optString("name", "?"));
        String os = data.optString("os", data.optString("platform", ""));
        if (!os.isEmpty()) sb.append(" · ").append(os);
        String ip = data.optString("ip", "");
        if (!ip.isEmpty()) sb.append(" · IP ").append(ip);
        long up = data.optLong("uptime_s", -1);
        if (up >= 0) {
            sb.append(" · ").append(en ? "agent up " : "agent beží ");
            if (up < 3600) sb.append(Math.max(1, up / 60)).append(" min");
            else sb.append(up / 3600).append(" h ")
                    .append((up % 3600) / 60).append(" min");
        }
        return sb.toString();
    }

    /** Human window list from a window_list result object
     *  ({windows: [titles], count: total}). Titles are shown as-is
     *  so Používateľ can copy one into the title field. */
    public static String describeWindows(JSONObject data, boolean en) {
        if (data == null) return "";
        JSONArray windows = data.optJSONArray("windows");
        int shown = windows == null ? 0 : windows.length();
        int total = data.optInt("count", shown);
        if (shown == 0) {
            return en ? "No visible titled windows on the PC."
                      : "Na PC nie sú žiadne viditeľné okná s titulkom.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "PC windows (" : "Okná PC (").append(total)
                .append("):");
        for (int i = 0; i < shown; i++) {
            sb.append("\n• ").append(windows.optString(i, ""));
        }
        if (total > shown) {
            sb.append("\n… ").append(en ? "and " : "a ďalších ")
                    .append(total - shown).append(en ? " more" : "");
        }
        return sb.toString();
    }

    // ---------------- pairing state ----------------

    public static String host(Store store) {
        return store == null ? "" : store.get(HOST_KEY, "");
    }

    public static String pcName(Store store) {
        return store == null ? "" : store.get(NAME_KEY, "");
    }

    public static boolean paired(Context ctx, Store store) {
        if (ctx == null || store == null) return false;
        String token = Net.loadSecret(ctx, TOKEN_KEY);
        return token != null && !token.isEmpty() && !host(store).isEmpty();
    }

    /** Forget the PC on this phone. The agent keeps its token hash
     *  until re-paired or its state file is deleted on the PC —
     *  re-pairing replaces the token, which revokes this phone. */
    public static void unpair(Context ctx, Store store) {
        Net.clearSecret(ctx, TOKEN_KEY);
        if (store != null) {
            store.remove(HOST_KEY);
            store.remove(NAME_KEY);
            store.remove(PLATFORM_KEY);
            store.remove("pc_paired_at");
        }
    }

    // ---------------- network (blocking) ----------------

    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int SCREENSHOT_TIMEOUT_MS = 30000;
    private static final int MAX_RESPONSE_BYTES = 10 * 1024 * 1024;

    private static String readBody(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 400
                ? c.getInputStream() : c.getErrorStream();
        if (in == null) return "";
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_RESPONSE_BYTES) {
                    throw new Exception("response too large");
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static String friendlyError(Exception e, boolean en) {
        if (e instanceof UnknownHostException) {
            return en ? "That address was not found — check the IP the "
                        + "agent printed."
                      : "Adresa sa nenašla — skontroluj IP, ktorú agent "
                        + "vypísal.";
        }
        if (e instanceof ConnectException) {
            return en ? "Cannot reach the PC. Is the agent running, are "
                        + "phone and PC on the same Wi-Fi, and did the "
                        + "firewall allow Python?"
                      : "PC sa nedá dosiahnuť. Beží agent, sú telefón aj "
                        + "PC na rovnakej Wi-Fi a povolil firewall Python?";
        }
        if (e instanceof SocketTimeoutException) {
            return en ? "The PC did not answer in time — same Wi-Fi? "
                        + "Agent still running?"
                      : "PC neodpovedal včas — rovnaká Wi-Fi? Agent ešte "
                        + "beží?";
        }
        String msg = e.getMessage();
        return (en ? "PC connection failed" : "Spojenie s PC zlyhalo")
                + (msg == null || msg.isEmpty() ? "." : ": " + msg);
    }

    private static String post(String url, String bearer, JSONObject body,
                               int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(CONNECT_TIMEOUT_MS);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestMethod("POST");
        c.setRequestProperty("User-Agent", "VISION/2.9 (Android)");
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        if (bearer != null && !bearer.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + bearer);
        }
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(payload.length);
        OutputStream os = c.getOutputStream();
        os.write(payload);
        os.close();
        try {
            return readBody(c);
        } finally {
            c.disconnect();
        }
    }

    /** Is an Ultron agent answering at this host? (Unauthenticated
     *  info page; useful before pairing / when diagnosing.) */
    public static Result probe(String hostInput, boolean en) {
        if (!isValidHost(hostInput)) {
            return Result.fail(en
                    ? "Enter the computer's IP, e.g. 192.168.1.10."
                    : "Zadaj IP počítača, napr. 192.168.1.10.");
        }
        try {
            HttpURLConnection c = (HttpURLConnection)
                    new URL(baseUrl(hostInput) + "/").openConnection();
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            c.setRequestProperty("User-Agent", "VISION/2.9 (Android)");
            String body;
            try {
                body = readBody(c);
            } finally {
                c.disconnect();
            }
            if (body.contains("VISION PC agent") || body.contains("Ultron PC agent")) {
                return Result.ok(en
                        ? "Agent found at " + normalizeHost(hostInput)
                          + ". Now enter the pairing code from its console."
                        : "Agent nájdený na " + normalizeHost(hostInput)
                          + ". Teraz zadaj párovací kód z jeho konzoly.",
                        null);
            }
            return Result.fail(en
                    ? "Something answered, but it is not the VISION agent."
                    : "Niečo odpovedalo, ale nie je to VISION agent.");
        } catch (Exception e) {
            return Result.fail(friendlyError(e, en));
        }
    }

    /** Exchange the 6-digit code for a token and store it encrypted.
     *  Blocking — background thread only. */
    public static Result pair(Context ctx, Store store, String hostInput,
                              String code, boolean en) {
        if (!isValidHost(hostInput)) {
            return Result.fail(en
                    ? "Enter the computer's IP, e.g. 192.168.1.10 "
                      + "(the agent prints it at start)."
                    : "Zadaj IP počítača, napr. 192.168.1.10 "
                      + "(agent ju vypíše pri štarte).");
        }
        if (!isValidPairingCode(code)) {
            return Result.fail(en
                    ? "The pairing code is 6 digits from the agent console."
                    : "Párovací kód je 6 číslic z konzoly agenta.");
        }
        String host = normalizeHost(hostInput);
        String body;
        try {
            body = post(baseUrl(host) + "/pair", null,
                    buildPairJson(code), READ_TIMEOUT_MS);
        } catch (Exception e) {
            return Result.fail(friendlyError(e, en));
        }
        JSONObject o;
        try {
            o = new JSONObject(body);
        } catch (Exception e) {
            return parseResponse(body, en);
        }
        if (!o.optBoolean("ok", false)) {
            return parseResponse(body, en);
        }
        String token = o.optString("token", "");
        if (token.isEmpty()) {
            return Result.fail(en
                    ? "The agent did not send a token — pair again."
                    : "Agent neposlal token — spáruj znova.");
        }
        if (!Net.saveSecret(ctx, TOKEN_KEY, token)) {
            return Result.fail(en
                    ? "Could not store the token encrypted on this phone."
                    : "Token sa nepodarilo uložiť šifrovane v telefóne.");
        }
        String name = o.optString("name", host);
        String platform = o.optString("platform", "");
        store.put(HOST_KEY, host);
        store.put(NAME_KEY, name);
        store.put(PLATFORM_KEY, platform);
        store.putLong("pc_paired_at", System.currentTimeMillis());
        return Result.ok(en
                ? "Paired with " + name
                  + (platform.isEmpty() ? "" : " (" + platform + ")")
                  + ". The token is stored encrypted in the phone."
                : "Spárované s " + name
                  + (platform.isEmpty() ? "" : " (" + platform + ")")
                  + ". Token je uložený šifrovane v telefóne.", o);
    }

    /** Run one allowlisted action on the paired PC. Blocking. */
    public static Result command(Context ctx, Store store, String action,
                                 JSONObject args, boolean en) {
        int timeout = "screenshot".equals(action)
                ? SCREENSHOT_TIMEOUT_MS : READ_TIMEOUT_MS;
        return command(ctx, store, action, args, en, timeout);
    }

    public static Result command(Context ctx, Store store, String action,
                                 JSONObject args, boolean en,
                                 int readTimeoutMs) {
        if (!isAllowedAction(action)) {
            return Result.fail(en
                    ? "Action \"" + action + "\" is not allowed."
                    : "Akcia „" + action + "“ nie je povolená.");
        }
        String token = Net.loadSecret(ctx, TOKEN_KEY);
        String host = host(store);
        if (token == null || token.isEmpty() || host.isEmpty()) {
            return Result.fail(en
                    ? "Not paired with a PC yet — pair first on the PC "
                      + "screen, until then I honestly cannot control it."
                    : "S PC ešte nie sme spárovaní — najprv spáruj na "
                      + "obrazovke PC, dovtedy ho úprimne ovládať neviem.");
        }
        try {
            String body = post(baseUrl(host) + "/cmd", token,
                    buildCommandJson(action, args), readTimeoutMs);
            Result r = parseResponse(body, en);
            if (r.ok && r.text.isEmpty() && r.data != null
                    && "status".equals(action)) {
                return Result.ok(describeStatus(r.data, en), r.data);
            }
            if (r.ok && r.text.isEmpty() && r.data != null
                    && "window_list".equals(action)) {
                return Result.ok(describeWindows(r.data, en), r.data);
            }
            return r;
        } catch (Exception e) {
            return Result.fail(friendlyError(e, en));
        }
    }

    // ---------------- convenience wrappers (blocking) ----------------

    public static Result ping(Context ctx, Store store, boolean en) {
        return command(ctx, store, "ping", null, en);
    }

    public static Result status(Context ctx, Store store, boolean en) {
        return command(ctx, store, "status", null, en);
    }

    public static Result openUrl(Context ctx, Store store, String url,
                                 boolean en) {
        String u = url == null ? "" : url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            u = "https://" + u;
        }
        return command(ctx, store, "open_url", args("url", u), en);
    }

    public static Result openApp(Context ctx, Store store, String app,
                                 boolean en) {
        return command(ctx, store, "open_app",
                args("app", app == null ? "" : app.trim().toLowerCase(
                        Locale.ROOT)), en);
    }

    public static Result volumeSet(Context ctx, Store store, int percent,
                                   boolean en) {
        int p = Math.max(0, Math.min(100, percent));
        return command(ctx, store, "volume_set", args("percent", p), en);
    }

    public static Result volumeUp(Context ctx, Store store, boolean en) {
        return command(ctx, store, "volume_up", null, en);
    }

    public static Result volumeDown(Context ctx, Store store, boolean en) {
        return command(ctx, store, "volume_down", null, en);
    }

    public static Result volumeMute(Context ctx, Store store, boolean en) {
        return command(ctx, store, "volume_mute", null, en);
    }

    /** cmd: play_pause / next / prev / stop. */
    public static Result media(Context ctx, Store store, String cmd,
                               boolean en) {
        return command(ctx, store, "media", args("cmd", cmd), en);
    }

    /** Result.data.text holds the PC clipboard text. */
    public static Result clipboardGet(Context ctx, Store store, boolean en) {
        return command(ctx, store, "clipboard_get", null, en);
    }

    public static Result clipboardSet(Context ctx, Store store, String text,
                                      boolean en) {
        return command(ctx, store, "clipboard_set",
                args("text", text == null ? "" : text), en);
    }

    public static Result notifyPc(Context ctx, Store store, String title,
                                  String text, boolean en) {
        return command(ctx, store, "notify",
                args("title", title == null || title.isEmpty()
                                ? "Ultron" : title,
                     "text", text == null ? "" : text), en);
    }

    /** Result.data: {mime, base64}. Only ever on the user's explicit
     *  command — never polled or taken in the background. */
    public static Result screenshot(Context ctx, Store store, boolean en) {
        return command(ctx, store, "screenshot", null, en);
    }

    /** Lock the PC. The UI must confirm with Používateľ first. */
    public static Result lockPc(Context ctx, Store store, boolean en) {
        return command(ctx, store, "lock", null, en);
    }

    // ---------------- PC windows (blocking) ----------------
    // The title is only ever data for the agent: it matches a visible
    // window title exactly first, then by substring, and refuses when
    // several windows match (type a more precise title). No shell.

    /** Result.data: {windows: [titles], count: total}; text is the
     *  formatted list (describeWindows). */
    public static Result windowList(Context ctx, Store store, boolean en) {
        return command(ctx, store, "window_list", null, en);
    }

    private static Result windowCommand(Context ctx, Store store,
                                        String action, String title,
                                        boolean en) {
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) {
            return Result.fail(en
                    ? "Type a window title first (see the window list)."
                    : "Najprv napíš titulok okna (pozri Zoznam okien).");
        }
        return command(ctx, store, action, args("title", t), en);
    }

    public static Result windowFocus(Context ctx, Store store,
                                     String title, boolean en) {
        return windowCommand(ctx, store, "window_focus", title, en);
    }

    public static Result windowMinimize(Context ctx, Store store,
                                        String title, boolean en) {
        return windowCommand(ctx, store, "window_minimize", title, en);
    }

    public static Result windowMaximize(Context ctx, Store store,
                                        String title, boolean en) {
        return windowCommand(ctx, store, "window_maximize", title, en);
    }

    /** Ask the PC app to close that window (it may still prompt to
     *  save). Sensitive — the UI must confirm with Používateľ first,
     *  exactly like lockPc. */
    public static Result windowClose(Context ctx, Store store,
                                     String title, boolean en) {
        return windowCommand(ctx, store, "window_close", title, en);
    }

    // ---------------- the PC agent (Python, stdlib only) ----------------
    // Shared from the app as text (no FileProvider in the manifest) or
    // saved/copied so Používateľ can put it on the computer and run:
    //     python3 ultron_pc_agent.py     (Windows: py ultron_pc_agent.py)
    public static final String AGENT_PY = ""
            + "#!/usr/bin/env python3\n"
            + "# -*- coding: utf-8 -*-\n"
            + "\"\"\"\n"
            + "VISION PC agent (v2.9) - ovladanie pocitaca z VISION appky v lokalnej sieti.\n"
            + "VISION PC agent (v2.9) - control this computer from the VISION app on your LAN.\n"
            + "\n"
            + "Len Python 3 standardna kniznica, ziadne instalacie. / Python 3 stdlib only.\n"
            + "\n"
            + "Pouzitie / Usage:\n"
            + "    python3 ultron_pc_agent.py            (Windows: py ultron_pc_agent.py)\n"
            + "\n"
            + "Agent vypise IP adresu pocitaca a 6-miestny parovaci kod (plati 10 minut).\n"
            + "V VISION appke (obrazovka PC) zadaj IP + kod. Appka dostane token, ktory\n"
            + "si ulozi sifrovane; dalsie prikazy idu len s tymto tokenom. Kod sa po\n"
            + "uspesnom sparovani zneplatni a dalsie parovanie prepise stary token.\n"
            + "The agent prints this computer's IP and a 6-digit pairing code (valid\n"
            + "10 minutes). Enter IP + code in the VISION app (PC screen). The app\n"
            + "receives a token it stores encrypted; every command needs that token.\n"
            + "The code is invalidated after pairing; re-pairing replaces the token.\n"
            + "\n"
            + "Bezpecnost / Safety:\n"
            + "  - Ziadne skryte ovladanie: agent bezi viditelne v konzole a kazdy\n"
            + "    prikaz vypise. Zatvor okno / Ctrl+C a ovladanie okamzite konci.\n"
            + "    No hidden control: the agent runs visibly in a console and logs\n"
            + "    every command. Close the window / Ctrl+C to stop control at once.\n"
            + "  - Len allowlist akcii (ziadny volny shell prikaz). Screenshot a\n"
            + "    zamok len cez autentifikovany prikaz z appky.\n"
            + "    Allowlist of actions only (no free shell command). Screenshot,\n"
            + "    lock and closing a window only via an authenticated command\n"
            + "    from the app (window close asks for confirmation there).\n"
            + "  - Token sa na disku uklada len ako SHA-256 hash (~/.ultron_pc_agent.json).\n"
            + "    Zmaza ten subor = zrusene parovanie. / The token is stored on disk\n"
            + "    only as a SHA-256 hash; delete that file to revoke pairing.\n"
            + "  - Pocuvaj len v domacej sieti. Port 8765 nikdy nepresmerovavaj z\n"
            + "    internetu (ziadny port-forward). / LAN only: never port-forward 8765.\n"
            + "\"\"\"\n"
            + "\n"
            + "import base64\n"
            + "import hashlib\n"
            + "import hmac\n"
            + "import json\n"
            + "import os\n"
            + "import platform\n"
            + "import secrets\n"
            + "import shutil\n"
            + "import socket\n"
            + "import struct\n"
            + "import subprocess\n"
            + "import sys\n"
            + "import threading\n"
            + "import time\n"
            + "import webbrowser\n"
            + "import zlib\n"
            + "from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer\n"
            + "from urllib.parse import urlparse\n"
            + "\n"
            + "PORT = 8765\n"
            + "PAIR_TTL = 600          # parovaci kod plati 10 minut / code valid 10 min\n"
            + "MAX_PAIR_TRIES = 5      # potom novy kod / then a fresh code is generated\n"
            + "MAX_BODY = 262144       # 256 KB strop tela poziadavky / request body cap\n"
            + "STATE_FILE = os.path.join(os.path.expanduser(\"~\"), \".ultron_pc_agent.json\")\n"
            + "STARTED = time.time()\n"
            + "SYSTEM = platform.system()  # Windows / Darwin / Linux\n"
            + "\n"
            + "_lock = threading.Lock()\n"
            + "_pair_code = \"\"\n"
            + "_pair_expires = 0.0\n"
            + "_pair_tries = 0\n"
            + "_token_hash = \"\"\n"
            + "\n"
            + "\n"
            + "# ---------------------------------------------------------------- state\n"
            + "def _load_state():\n"
            + "    global _token_hash\n"
            + "    try:\n"
            + "        with open(STATE_FILE, \"r\", encoding=\"utf-8\") as f:\n"
            + "            _token_hash = str(json.load(f).get(\"token_sha256\", \"\"))\n"
            + "    except Exception:\n"
            + "        _token_hash = \"\"\n"
            + "\n"
            + "\n"
            + "def _save_state():\n"
            + "    try:\n"
            + "        with open(STATE_FILE, \"w\", encoding=\"utf-8\") as f:\n"
            + "            json.dump({\"token_sha256\": _token_hash}, f)\n"
            + "        try:\n"
            + "            os.chmod(STATE_FILE, 0o600)\n"
            + "        except Exception:\n"
            + "            pass\n"
            + "    except Exception as e:\n"
            + "        print(\"  ! Nepodarilo sa ulozit stav / could not save state:\", e)\n"
            + "\n"
            + "\n"
            + "def _new_pair_code():\n"
            + "    global _pair_code, _pair_expires, _pair_tries\n"
            + "    _pair_code = \"%06d\" % secrets.randbelow(1000000)\n"
            + "    _pair_expires = time.time() + PAIR_TTL\n"
            + "    _pair_tries = 0\n"
            + "    return _pair_code\n"
            + "\n"
            + "\n"
            + "def _local_ip():\n"
            + "    try:\n"
            + "        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)\n"
            + "        s.connect((\"8.8.8.8\", 80))\n"
            + "        ip = s.getsockname()[0]\n"
            + "        s.close()\n"
            + "        return ip\n"
            + "    except Exception:\n"
            + "        try:\n"
            + "            return socket.gethostbyname(socket.gethostname())\n"
            + "        except Exception:\n"
            + "            return \"?\"\n"
            + "\n"
            + "\n"
            + "def _log(msg):\n"
            + "    print(\"[%s] %s\" % (time.strftime(\"%H:%M:%S\"), msg), flush=True)\n"
            + "\n"
            + "\n"
            + "# ---------------------------------------------------------------- helpers\n"
            + "def _run(argv, timeout=10):\n"
            + "    \"\"\"Spusti prikaz bez shellu. / Run a command without a shell.\"\"\"\n"
            + "    return subprocess.run(argv, stdout=subprocess.PIPE,\n"
            + "                          stderr=subprocess.PIPE, timeout=timeout)\n"
            + "\n"
            + "\n"
            + "def _need(tool):\n"
            + "    path = shutil.which(tool)\n"
            + "    if not path:\n"
            + "        raise RuntimeError(\"na tomto PC chyba nastroj '%s' / \"\n"
            + "                           \"tool '%s' is missing on this PC\" % (tool, tool))\n"
            + "    return path\n"
            + "\n"
            + "\n"
            + "def _run_ok(argv, timeout=10):\n"
            + "    r = _run(argv, timeout=timeout)\n"
            + "    if r.returncode != 0:\n"
            + "        msg = r.stderr.decode(\"utf-8\", \"replace\").strip()\n"
            + "        raise RuntimeError(msg or (\"prikaz zlyhal / command failed: \"\n"
            + "                                   + \" \".join(argv)))\n"
            + "    return r\n"
            + "\n"
            + "\n"
            + "def _osascript(script):\n"
            + "    r = _run([\"osascript\", \"-e\", script])\n"
            + "    if r.returncode != 0:\n"
            + "        raise RuntimeError(r.stderr.decode(\"utf-8\", \"replace\").strip()\n"
            + "                           or \"osascript zlyhal / failed\")\n"
            + "    return r.stdout.decode(\"utf-8\", \"replace\").strip()\n"
            + "\n"
            + "\n"
            + "def _win_key(vk):\n"
            + "    import ctypes\n"
            + "    user32 = ctypes.windll.user32\n"
            + "    user32.keybd_event(vk, 0, 0, 0)          # stlac / press\n"
            + "    user32.keybd_event(vk, 0, 2, 0)          # uvolni / release (KEYEVENTF_KEYUP)\n"
            + "\n"
            + "\n"
            + "# ---------------------------------------------------------------- actions\n"
            + "def act_status(args):\n"
            + "    return {\n"
            + "        \"name\": socket.gethostname(),\n"
            + "        \"platform\": SYSTEM,\n"
            + "        \"os\": platform.platform(),\n"
            + "        \"python\": platform.python_version(),\n"
            + "        \"ip\": _local_ip(),\n"
            + "        \"uptime_s\": int(time.time() - STARTED),\n"
            + "        \"paired\": bool(_token_hash),\n"
            + "    }\n"
            + "\n"
            + "\n"
            + "def act_open_url(args):\n"
            + "    url = str(args.get(\"url\", \"\")).strip()\n"
            + "    p = urlparse(url)\n"
            + "    if p.scheme not in (\"http\", \"https\") or not p.netloc:\n"
            + "        raise RuntimeError(\"povolene su len http/https adresy / \"\n"
            + "                           \"only http/https URLs are allowed\")\n"
            + "    if not webbrowser.open(url):\n"
            + "        raise RuntimeError(\"prehliadac sa nepodarilo otvorit / \"\n"
            + "                           \"could not open the browser\")\n"
            + "    return \"otvorene / opened: \" + url\n"
            + "\n"
            + "\n"
            + "# Allowlist appiek: nazov -> prikaz podla systemu. Ziadne ine sa nespustia.\n"
            + "# App allowlist: name -> command per OS. Nothing else will ever run.\n"
            + "APPS = {\n"
            + "    \"notepad\":     {\"Windows\": [\"notepad.exe\"], \"Darwin\": [\"open\", \"-a\", \"TextEdit\"],\n"
            + "                    \"Linux\": [\"gedit\"]},\n"
            + "    \"calculator\":  {\"Windows\": [\"calc.exe\"], \"Darwin\": [\"open\", \"-a\", \"Calculator\"],\n"
            + "                    \"Linux\": [\"gnome-calculator\"]},\n"
            + "    \"calc\":        {\"Windows\": [\"calc.exe\"], \"Darwin\": [\"open\", \"-a\", \"Calculator\"],\n"
            + "                    \"Linux\": [\"gnome-calculator\"]},\n"
            + "    \"paint\":       {\"Windows\": [\"mspaint.exe\"], \"Darwin\": [\"open\", \"-a\", \"Preview\"],\n"
            + "                    \"Linux\": [\"gimp\"]},\n"
            + "    \"explorer\":    {\"Windows\": [\"explorer.exe\"], \"Darwin\": [\"open\", \"-a\", \"Finder\"],\n"
            + "                    \"Linux\": [\"nautilus\"]},\n"
            + "    \"files\":       {\"Windows\": [\"explorer.exe\"], \"Darwin\": [\"open\", \"-a\", \"Finder\"],\n"
            + "                    \"Linux\": [\"nautilus\"]},\n"
            + "    \"chrome\":      {\"Windows\": [\"chrome.exe\"], \"Darwin\": [\"open\", \"-a\", \"Google Chrome\"],\n"
            + "                    \"Linux\": [\"google-chrome\"]},\n"
            + "    \"firefox\":     {\"Windows\": [\"firefox.exe\"], \"Darwin\": [\"open\", \"-a\", \"Firefox\"],\n"
            + "                    \"Linux\": [\"firefox\"]},\n"
            + "    \"edge\":        {\"Windows\": [\"msedge.exe\"], \"Darwin\": [\"open\", \"-a\", \"Microsoft Edge\"],\n"
            + "                    \"Linux\": [\"microsoft-edge\"]},\n"
            + "    \"spotify\":     {\"Windows\": [\"spotify.exe\"], \"Darwin\": [\"open\", \"-a\", \"Spotify\"],\n"
            + "                    \"Linux\": [\"spotify\"]},\n"
            + "    \"vscode\":      {\"Windows\": [\"code.cmd\"], \"Darwin\": [\"open\", \"-a\", \"Visual Studio Code\"],\n"
            + "                    \"Linux\": [\"code\"]},\n"
            + "    \"terminal\":    {\"Windows\": [\"wt.exe\"], \"Darwin\": [\"open\", \"-a\", \"Terminal\"],\n"
            + "                    \"Linux\": [\"gnome-terminal\"]},\n"
            + "    \"settings\":    {\"Windows\": [\"explorer.exe\", \"ms-settings:\"],\n"
            + "                    \"Darwin\": [\"open\", \"-a\", \"System Settings\"],\n"
            + "                    \"Linux\": [\"gnome-control-center\"]},\n"
            + "    \"taskmanager\": {\"Windows\": [\"taskmgr.exe\"], \"Darwin\": [\"open\", \"-a\", \"Activity Monitor\"],\n"
            + "                    \"Linux\": [\"gnome-system-monitor\"]},\n"
            + "}\n"
            + "\n"
            + "\n"
            + "def act_open_app(args):\n"
            + "    name = str(args.get(\"app\", \"\")).strip().lower()\n"
            + "    entry = APPS.get(name)\n"
            + "    if not entry or SYSTEM not in entry:\n"
            + "        raise RuntimeError(\n"
            + "            \"appka '%s' nie je v allowliste. Povolene / not allowlisted. \"\n"
            + "            \"Allowed: %s\" % (name, \", \".join(sorted(APPS))))\n"
            + "    argv = entry[SYSTEM]\n"
            + "    if SYSTEM != \"Darwin\":\n"
            + "        _need(argv[0])\n"
            + "    subprocess.Popen(argv, stdout=subprocess.DEVNULL,\n"
            + "                     stderr=subprocess.DEVNULL)\n"
            + "    return \"spustene / started: \" + name\n"
            + "\n"
            + "\n"
            + "def _volume_windows_set(percent):\n"
            + "    # IAudioEndpointVolume cez COM/ctypes (stdlib). / via COM + ctypes.\n"
            + "    import ctypes\n"
            + "    from ctypes import POINTER, byref, c_float, c_int, c_void_p\n"
            + "\n"
            + "    class GUID(ctypes.Structure):\n"
            + "        _fields_ = [(\"Data1\", ctypes.c_ulong), (\"Data2\", ctypes.c_ushort),\n"
            + "                    (\"Data3\", ctypes.c_ushort),\n"
            + "                    (\"Data4\", ctypes.c_ubyte * 8)]\n"
            + "\n"
            + "    def guid(s):\n"
            + "        parts = s.split(\"-\")\n"
            + "        g = GUID()\n"
            + "        g.Data1 = int(parts[0], 16)\n"
            + "        g.Data2 = int(parts[1], 16)\n"
            + "        g.Data3 = int(parts[2], 16)\n"
            + "        raw = bytes.fromhex(parts[3] + parts[4])\n"
            + "        for i in range(8):\n"
            + "            g.Data4[i] = raw[i]\n"
            + "        return g\n"
            + "\n"
            + "    ole32 = ctypes.windll.ole32\n"
            + "    ole32.CoInitialize(None)\n"
            + "    try:\n"
            + "        clsid = guid(\"BCDE0395-E52F-467C-8E3D-C4579291692E\")   # MMDeviceEnumerator\n"
            + "        iid_enum = guid(\"A95664D2-9614-4F35-A746-DE8DB63617E6\")\n"
            + "        enumerator = c_void_p()\n"
            + "        hr = ole32.CoCreateInstance(byref(clsid), None, 1,\n"
            + "                                    byref(iid_enum), byref(enumerator))\n"
            + "        if hr != 0:\n"
            + "            raise RuntimeError(\"COM enumerator zlyhal / failed (0x%08x)\" % hr)\n"
            + "\n"
            + "        def vcall(obj, index, restype, argtypes, *call_args):\n"
            + "            vtbl = ctypes.cast(obj, POINTER(POINTER(c_void_p))).contents\n"
            + "            fn = ctypes.WINFUNCTYPE(restype, c_void_p, *argtypes)(vtbl[index])\n"
            + "            return fn(obj, *call_args)\n"
            + "\n"
            + "        device = c_void_p()\n"
            + "        # IMMDeviceEnumerator::GetDefaultAudioEndpoint(eRender=0, eConsole=0)\n"
            + "        hr = vcall(enumerator, 4, c_int, [c_int, c_int, POINTER(c_void_p)],\n"
            + "                   0, 0, byref(device))\n"
            + "        if hr != 0:\n"
            + "            raise RuntimeError(\"ziadne zvukove zariadenie / no audio device\")\n"
            + "        iid_vol = guid(\"5CDF2C82-841E-4546-9722-0CF74078229A\")  # IAudioEndpointVolume\n"
            + "        volume = c_void_p()\n"
            + "        # IMMDevice::Activate\n"
            + "        hr = vcall(device, 3, c_int,\n"
            + "                   [POINTER(GUID), c_int, c_void_p, POINTER(c_void_p)],\n"
            + "                   byref(iid_vol), 1, None, byref(volume))\n"
            + "        if hr != 0:\n"
            + "            raise RuntimeError(\"ovladanie hlasitosti zlyhalo / volume failed\")\n"
            + "        # IAudioEndpointVolume::SetMasterVolumeLevelScalar (index 7)\n"
            + "        hr = vcall(volume, 7, c_int, [c_float, c_void_p],\n"
            + "                   c_float(percent / 100.0), None)\n"
            + "        if hr != 0:\n"
            + "            raise RuntimeError(\"nastavenie hlasitosti zlyhalo / set volume failed\")\n"
            + "    finally:\n"
            + "        ole32.CoUninitialize()\n"
            + "\n"
            + "\n"
            + "def act_volume(args):\n"
            + "    action = args.get(\"_action\", \"\")\n"
            + "    if action == \"volume_set\":\n"
            + "        try:\n"
            + "            percent = int(args.get(\"percent\", -1))\n"
            + "        except Exception:\n"
            + "            percent = -1\n"
            + "        if percent < 0 or percent > 100:\n"
            + "            raise RuntimeError(\"percent musi byt 0-100 / percent must be 0-100\")\n"
            + "        if SYSTEM == \"Windows\":\n"
            + "            _volume_windows_set(percent)\n"
            + "        elif SYSTEM == \"Darwin\":\n"
            + "            _osascript(\"set volume output volume %d\" % percent)\n"
            + "        else:\n"
            + "            _run_ok([_need(\"pactl\"), \"set-sink-volume\", \"@DEFAULT_SINK@\",\n"
            + "                     \"%d%%\" % percent])\n"
            + "        return \"hlasitost / volume: %d%%\" % percent\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        _win_key({\"volume_up\": 0xAF, \"volume_down\": 0xAE,\n"
            + "                  \"volume_mute\": 0xAD}[action])\n"
            + "    elif SYSTEM == \"Darwin\":\n"
            + "        if action == \"volume_mute\":\n"
            + "            _osascript(\"set volume output muted not (output muted of \"\n"
            + "                       \"(get volume settings))\")\n"
            + "        else:\n"
            + "            delta = 10 if action == \"volume_up\" else -10\n"
            + "            _osascript(\"set volume output volume ((output volume of \"\n"
            + "                       \"(get volume settings)) + %d)\" % delta)\n"
            + "    else:\n"
            + "        pactl = _need(\"pactl\")\n"
            + "        if action == \"volume_mute\":\n"
            + "            _run_ok([pactl, \"set-sink-mute\", \"@DEFAULT_SINK@\", \"toggle\"])\n"
            + "        else:\n"
            + "            _run_ok([pactl, \"set-sink-volume\", \"@DEFAULT_SINK@\",\n"
            + "                  \"+5%\" if action == \"volume_up\" else \"-5%\"])\n"
            + "    return \"ok\"\n"
            + "\n"
            + "\n"
            + "def act_media(args):\n"
            + "    cmd = str(args.get(\"cmd\", \"\")).strip().lower()\n"
            + "    if cmd not in (\"play_pause\", \"next\", \"prev\", \"stop\"):\n"
            + "        raise RuntimeError(\"cmd musi byt play_pause/next/prev/stop\")\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        _win_key({\"play_pause\": 0xB3, \"next\": 0xB0, \"prev\": 0xB1,\n"
            + "                  \"stop\": 0xB2}[cmd])\n"
            + "    elif SYSTEM == \"Darwin\":\n"
            + "        verb = {\"play_pause\": \"playpause\", \"next\": \"next track\",\n"
            + "                \"prev\": \"previous track\", \"stop\": \"stop\"}[cmd]\n"
            + "        try:\n"
            + "            _osascript('tell application \"Music\" to %s' % verb)\n"
            + "        except RuntimeError:\n"
            + "            _osascript('tell application \"Spotify\" to %s' % verb)\n"
            + "    else:\n"
            + "        playerctl = _need(\"playerctl\")\n"
            + "        _run_ok([playerctl, {\"play_pause\": \"play-pause\", \"next\": \"next\",\n"
            + "                          \"prev\": \"previous\", \"stop\": \"stop\"}[cmd]])\n"
            + "    return \"media: \" + cmd\n"
            + "\n"
            + "\n"
            + "def act_clipboard_get(args):\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        import ctypes\n"
            + "        user32, kernel32 = ctypes.windll.user32, ctypes.windll.kernel32\n"
            + "        if not user32.OpenClipboard(None):\n"
            + "            raise RuntimeError(\"schranka nedostupna / clipboard unavailable\")\n"
            + "        try:\n"
            + "            handle = user32.GetClipboardData(13)  # CF_UNICODETEXT\n"
            + "            if not handle:\n"
            + "                return {\"text\": \"\"}\n"
            + "            ptr = kernel32.GlobalLock(handle)\n"
            + "            try:\n"
            + "                text = ctypes.c_wchar_p(ptr).value or \"\"\n"
            + "            finally:\n"
            + "                kernel32.GlobalUnlock(handle)\n"
            + "            return {\"text\": text}\n"
            + "        finally:\n"
            + "            user32.CloseClipboard()\n"
            + "    if SYSTEM == \"Darwin\":\n"
            + "        r = _run([\"pbpaste\"])\n"
            + "        return {\"text\": r.stdout.decode(\"utf-8\", \"replace\")}\n"
            + "    for tool, argv in ((\"xclip\", [\"xclip\", \"-selection\", \"clipboard\", \"-o\"]),\n"
            + "                       (\"xsel\", [\"xsel\", \"--clipboard\", \"--output\"]),\n"
            + "                       (\"wl-paste\", [\"wl-paste\"])):\n"
            + "        if shutil.which(tool):\n"
            + "            r = _run(argv)\n"
            + "            return {\"text\": r.stdout.decode(\"utf-8\", \"replace\")}\n"
            + "    raise RuntimeError(\"chyba xclip/xsel/wl-paste / install xclip or wl-clipboard\")\n"
            + "\n"
            + "\n"
            + "def act_clipboard_set(args):\n"
            + "    text = str(args.get(\"text\", \"\"))\n"
            + "    if len(text) > 100000:\n"
            + "        raise RuntimeError(\"text je prilis dlhy / text too long\")\n"
            + "    data = text.encode(\"utf-8\")\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        import ctypes\n"
            + "        user32, kernel32 = ctypes.windll.user32, ctypes.windll.kernel32\n"
            + "        if not user32.OpenClipboard(None):\n"
            + "            raise RuntimeError(\"schranka nedostupna / clipboard unavailable\")\n"
            + "        try:\n"
            + "            user32.EmptyClipboard()\n"
            + "            buf = kernel32.GlobalAlloc(0x0002, (len(text) + 1) * 2)  # GMEM_MOVEABLE\n"
            + "            ptr = kernel32.GlobalLock(buf)\n"
            + "            ctypes.memmove(ptr, text.encode(\"utf-16-le\") + b\"\\x00\\x00\",\n"
            + "                           (len(text) + 1) * 2)\n"
            + "            kernel32.GlobalUnlock(buf)\n"
            + "            if not user32.SetClipboardData(13, buf):  # CF_UNICODETEXT\n"
            + "                raise RuntimeError(\"zapis do schranky zlyhal / clipboard write failed\")\n"
            + "        finally:\n"
            + "            user32.CloseClipboard()\n"
            + "        return \"ok\"\n"
            + "    if SYSTEM == \"Darwin\":\n"
            + "        subprocess.run([\"pbcopy\"], input=data, timeout=10)\n"
            + "        return \"ok\"\n"
            + "    for tool, argv in ((\"xclip\", [\"xclip\", \"-selection\", \"clipboard\"]),\n"
            + "                       (\"xsel\", [\"xsel\", \"--clipboard\", \"--input\"]),\n"
            + "                       (\"wl-copy\", [\"wl-copy\"])):\n"
            + "        if shutil.which(tool):\n"
            + "            subprocess.run(argv, input=data, timeout=10)\n"
            + "            return \"ok\"\n"
            + "    raise RuntimeError(\"chyba xclip/xsel/wl-copy / install xclip or wl-clipboard\")\n"
            + "\n"
            + "\n"
            + "def act_notify(args):\n"
            + "    title = str(args.get(\"title\", \"VISION\"))[:120]\n"
            + "    text = str(args.get(\"text\", \"\"))[:500]\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        # Viditelne okno v samostatnom vlakne (ziadny skryty toast hack).\n"
            + "        # Visible dialog on its own thread (no hidden toast hack).\n"
            + "        def show():\n"
            + "            import ctypes\n"
            + "            ctypes.windll.user32.MessageBoxW(None, text, title, 0x40)\n"
            + "        threading.Thread(target=show, daemon=True).start()\n"
            + "    elif SYSTEM == \"Darwin\":\n"
            + "        esc = lambda s: s.replace(\"\\\\\", \"\\\\\\\\\").replace('\"', '\\\\\"')\n"
            + "        _osascript('display notification \"%s\" with title \"%s\"'\n"
            + "                   % (esc(text), esc(title)))\n"
            + "    else:\n"
            + "        _run_ok([_need(\"notify-send\"), title, text])\n"
            + "    return \"ok\"\n"
            + "\n"
            + "\n"
            + "def _png_encode(width, height, rgb_rows):\n"
            + "    \"\"\"Minimalny PNG enkoder (stdlib zlib). rgb_rows: list of bytes (RGB).\"\"\"\n"
            + "    def chunk(tag, data):\n"
            + "        c = struct.pack(\">I\", len(data)) + tag + data\n"
            + "        return c + struct.pack(\">I\", zlib.crc32(tag + data) & 0xffffffff)\n"
            + "    raw = b\"\".join(b\"\\x00\" + row for row in rgb_rows)\n"
            + "    return (b\"\\x89PNG\\r\\n\\x1a\\n\"\n"
            + "            + chunk(b\"IHDR\", struct.pack(\">IIBBBBB\", width, height, 8, 2, 0, 0, 0))\n"
            + "            + chunk(b\"IDAT\", zlib.compress(raw, 6))\n"
            + "            + chunk(b\"IEND\", b\"\"))\n"
            + "\n"
            + "\n"
            + "def _screenshot_windows():\n"
            + "    import ctypes\n"
            + "    from ctypes import byref, c_int, c_void_p\n"
            + "\n"
            + "    class BITMAPINFOHEADER(ctypes.Structure):\n"
            + "        _fields_ = [(\"biSize\", c_int), (\"biWidth\", c_int), (\"biHeight\", c_int),\n"
            + "                    (\"biPlanes\", ctypes.c_short), (\"biBitCount\", ctypes.c_short),\n"
            + "                    (\"biCompression\", c_int), (\"biSizeImage\", c_int),\n"
            + "                    (\"biXPelsPerMeter\", c_int), (\"biYPelsPerMeter\", c_int),\n"
            + "                    (\"biClrUsed\", c_int), (\"biClrImportant\", c_int)]\n"
            + "\n"
            + "    user32, gdi32 = ctypes.windll.user32, ctypes.windll.gdi32\n"
            + "    width = user32.GetSystemMetrics(0)   # SM_CXSCREEN\n"
            + "    height = user32.GetSystemMetrics(1)  # SM_CYSCREEN\n"
            + "    hdc_screen = user32.GetDC(None)\n"
            + "    hdc_mem = gdi32.CreateCompatibleDC(hdc_screen)\n"
            + "    bmp = gdi32.CreateCompatibleBitmap(hdc_screen, width, height)\n"
            + "    gdi32.SelectObject(hdc_mem, bmp)\n"
            + "    gdi32.BitBlt(hdc_mem, 0, 0, width, height, hdc_screen, 0, 0, 0x00CC0020)\n"
            + "    info = BITMAPINFOHEADER()\n"
            + "    info.biSize = ctypes.sizeof(BITMAPINFOHEADER)\n"
            + "    info.biWidth = width\n"
            + "    info.biHeight = -height  # top-down\n"
            + "    info.biPlanes = 1\n"
            + "    info.biBitCount = 32\n"
            + "    buf = ctypes.create_string_buffer(width * height * 4)\n"
            + "    gdi32.GetDIBits(hdc_mem, bmp, 0, height, buf, byref(info), 0)\n"
            + "    gdi32.DeleteObject(bmp)\n"
            + "    gdi32.DeleteDC(hdc_mem)\n"
            + "    user32.ReleaseDC(None, hdc_screen)\n"
            + "    # Zmensi na max 1280 px sirku vzorkovanim. / Downscale to max 1280 wide.\n"
            + "    step = 1\n"
            + "    while width // step > 1280:\n"
            + "        step += 1\n"
            + "    out_w, out_h = width // step, height // step\n"
            + "    src = buf.raw\n"
            + "    rows = []\n"
            + "    for y in range(out_h):\n"
            + "        base = (y * step) * width * 4\n"
            + "        row = bytearray(out_w * 3)\n"
            + "        for x in range(out_w):\n"
            + "            i = base + (x * step) * 4\n"
            + "            row[x * 3] = src[i + 2]      # R (zdroj je BGRA / source is BGRA)\n"
            + "            row[x * 3 + 1] = src[i + 1]  # G\n"
            + "            row[x * 3 + 2] = src[i]      # B\n"
            + "        rows.append(bytes(row))\n"
            + "    return _png_encode(out_w, out_h, rows), \"image/png\"\n"
            + "\n"
            + "\n"
            + "def act_screenshot(args):\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        data, mime = _screenshot_windows()\n"
            + "    else:\n"
            + "        tmp = os.path.join(os.path.expanduser(\"~\"), \".ultron_shot.tmp\")\n"
            + "        try:\n"
            + "            if SYSTEM == \"Darwin\":\n"
            + "                _run_ok([\"screencapture\", \"-x\", \"-t\", \"jpg\", tmp], timeout=20)\n"
            + "                mime = \"image/jpeg\"\n"
            + "            elif shutil.which(\"gnome-screenshot\"):\n"
            + "                _run_ok([\"gnome-screenshot\", \"-f\", tmp], timeout=20)\n"
            + "                mime = \"image/png\"\n"
            + "            elif shutil.which(\"scrot\"):\n"
            + "                _run_ok([\"scrot\", \"-o\", tmp], timeout=20)\n"
            + "                mime = \"image/png\"\n"
            + "            elif shutil.which(\"grim\"):\n"
            + "                _run_ok([\"grim\", tmp], timeout=20)\n"
            + "                mime = \"image/png\"\n"
            + "            elif shutil.which(\"import\"):\n"
            + "                _run_ok([\"import\", \"-window\", \"root\", tmp], timeout=20)\n"
            + "                mime = \"image/png\"\n"
            + "            else:\n"
            + "                raise RuntimeError(\"chyba nastroj na screenshot \"\n"
            + "                                   \"(gnome-screenshot/scrot/grim) / \"\n"
            + "                                   \"no screenshot tool found\")\n"
            + "            if not os.path.isfile(tmp) or os.path.getsize(tmp) == 0:\n"
            + "                raise RuntimeError(\"screenshot sa nepodaril (zamknuta \"\n"
            + "                                   \"obrazovka?) / screenshot failed \"\n"
            + "                                   \"(locked screen?)\")\n"
            + "            with open(tmp, \"rb\") as f:\n"
            + "                data = f.read()\n"
            + "        finally:\n"
            + "            try:\n"
            + "                os.remove(tmp)\n"
            + "            except Exception:\n"
            + "                pass\n"
            + "    if len(data) > 6 * 1024 * 1024:\n"
            + "        raise RuntimeError(\"screenshot je prilis velky / screenshot too large\")\n"
            + "    return {\"mime\": mime, \"base64\": base64.b64encode(data).decode(\"ascii\")}\n"
            + "\n"
            + "\n"
            + "def act_lock(args):\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        import ctypes\n"
            + "        if not ctypes.windll.user32.LockWorkStation():\n"
            + "            raise RuntimeError(\"zamok zlyhal / lock failed\")\n"
            + "    elif SYSTEM == \"Darwin\":\n"
            + "        _run_ok([\"pmset\", \"displaysleepnow\"])\n"
            + "    else:\n"
            + "        done = False\n"
            + "        for argv in ([\"loginctl\", \"lock-session\"],\n"
            + "                     [\"gnome-screensaver-command\", \"-l\"],\n"
            + "                     [\"xdg-screensaver\", \"lock\"]):\n"
            + "            if shutil.which(argv[0]):\n"
            + "                _run_ok(argv)\n"
            + "                done = True\n"
            + "                break\n"
            + "        if not done:\n"
            + "            raise RuntimeError(\"zamok sa nepodarilo / could not lock\")\n"
            + "    return \"zamknute / locked\"\n"
            + "\n"
            + "\n"
            + "# ---------------------------------------------------------------- windows\n"
            + "# Okna PC: zoznam / focus / minimalizovat / maximalizovat / zavriet.\n"
            + "# PC windows: list / focus / minimize / maximize / close.\n"
            + "# Titulok je vzdy len data (ziadny shell): zhoda presna (bez ohladu na\n"
            + "# velkost pismen), inak podretazec; viac zhod = odmietnute, napis\n"
            + "# presnejsi titulok. The title is only ever data (no shell): exact\n"
            + "# match first (case-insensitive), then substring; several matches are\n"
            + "# refused so a close never hits a guessed window.\n"
            + "def _window_query(args):\n"
            + "    title = str(args.get(\"title\", \"\"))\n"
            + "    title = \"\".join(c if 32 <= ord(c) != 127 else \" \" for c in title)\n"
            + "    title = title.strip()\n"
            + "    if not title:\n"
            + "        raise RuntimeError(\"chyba titulok okna / window title is missing\")\n"
            + "    if len(title) > 200:\n"
            + "        raise RuntimeError(\"titulok je prilis dlhy / title too long\")\n"
            + "    return title\n"
            + "\n"
            + "\n"
            + "def _pick_window(candidates, query):\n"
            + "    # candidates: [(key, title)]; key je HWND / (proces, titulok) / id.\n"
            + "    q = query.lower()\n"
            + "    exact = [c for c in candidates if c[1].lower() == q]\n"
            + "    pool = exact or [c for c in candidates if q in c[1].lower()]\n"
            + "    if not pool:\n"
            + "        raise RuntimeError(\"okno sa nenaslo, skus Zoznam okien / \"\n"
            + "                           \"window not found, try the window list: \" + query)\n"
            + "    if len(pool) > 1:\n"
            + "        raise RuntimeError(\n"
            + "            \"viac okien (%d) sedi na titulok, napis presnejsi / \"\n"
            + "            \"%d windows match, type a more precise title: %s\"\n"
            + "            % (len(pool), len(pool), query))\n"
            + "    return pool[0]\n"
            + "\n"
            + "\n"
            + "_WINDOW_DONE = {\n"
            + "    \"window_focus\": \"okno vpredu / window focused: \",\n"
            + "    \"window_minimize\": \"okno minimalizovane / window minimized: \",\n"
            + "    \"window_maximize\": \"okno maximalizovane / window maximized: \",\n"
            + "    \"window_close\": (\"poziadavka na zatvorenie odoslana (appka moze \"\n"
            + "                     \"pytat ulozenie) / close requested (the app may \"\n"
            + "                     \"ask to save): \"),\n"
            + "}\n"
            + "\n"
            + "\n"
            + "# ---- Windows (ctypes user32) ----\n"
            + "def _win_windows():\n"
            + "    import ctypes\n"
            + "    from ctypes import c_bool, c_int, c_void_p, c_wchar_p\n"
            + "    user32 = ctypes.windll.user32\n"
            + "    enum_proc = ctypes.WINFUNCTYPE(c_bool, c_void_p, c_void_p)\n"
            + "    user32.EnumWindows.argtypes = [enum_proc, c_void_p]\n"
            + "    user32.EnumWindows.restype = c_bool\n"
            + "    user32.IsWindowVisible.argtypes = [c_void_p]\n"
            + "    user32.IsWindowVisible.restype = c_bool\n"
            + "    user32.GetWindowTextLengthW.argtypes = [c_void_p]\n"
            + "    user32.GetWindowTextLengthW.restype = c_int\n"
            + "    user32.GetWindowTextW.argtypes = [c_void_p, c_wchar_p, c_int]\n"
            + "    user32.GetWindowTextW.restype = c_int\n"
            + "    found = []\n"
            + "\n"
            + "    def callback(hwnd, _lparam):\n"
            + "        try:\n"
            + "            if user32.IsWindowVisible(hwnd):\n"
            + "                length = user32.GetWindowTextLengthW(hwnd)\n"
            + "                if length > 0:\n"
            + "                    buf = ctypes.create_unicode_buffer(length + 1)\n"
            + "                    if user32.GetWindowTextW(hwnd, buf, length + 1) > 0:\n"
            + "                        title = buf.value.strip()\n"
            + "                        if title:\n"
            + "                            found.append((hwnd, title))\n"
            + "        except Exception:\n"
            + "            pass\n"
            + "        return True\n"
            + "\n"
            + "    if not user32.EnumWindows(enum_proc(callback), None):\n"
            + "        raise RuntimeError(\"zoznam okien zlyhal / listing windows failed\")\n"
            + "    return found\n"
            + "\n"
            + "\n"
            + "def _win_window_action(action, query):\n"
            + "    import ctypes\n"
            + "    from ctypes import c_bool, c_int, c_void_p\n"
            + "    user32 = ctypes.windll.user32\n"
            + "    hwnd, title = _pick_window(_win_windows(), query)\n"
            + "    user32.ShowWindow.argtypes = [c_void_p, c_int]\n"
            + "    user32.ShowWindow.restype = c_bool\n"
            + "    user32.IsIconic.argtypes = [c_void_p]\n"
            + "    user32.IsIconic.restype = c_bool\n"
            + "    user32.SetForegroundWindow.argtypes = [c_void_p]\n"
            + "    user32.SetForegroundWindow.restype = c_bool\n"
            + "    user32.PostMessageW.argtypes = [c_void_p, c_int, c_void_p, c_void_p]\n"
            + "    user32.PostMessageW.restype = c_bool\n"
            + "    if action == \"window_focus\":\n"
            + "        # SW_RESTORE=9 ak je minimalizovane, inak SW_SHOW=5.\n"
            + "        user32.ShowWindow(hwnd, 9 if user32.IsIconic(hwnd) else 5)\n"
            + "        if not user32.SetForegroundWindow(hwnd):\n"
            + "            raise RuntimeError(\n"
            + "                \"Windows nedovolil presunut okno dopredu / Windows \"\n"
            + "                \"would not bring the window to the front: \" + title)\n"
            + "    elif action == \"window_minimize\":\n"
            + "        user32.ShowWindow(hwnd, 6)            # SW_MINIMIZE\n"
            + "    elif action == \"window_maximize\":\n"
            + "        user32.ShowWindow(hwnd, 3)            # SW_MAXIMIZE\n"
            + "        user32.SetForegroundWindow(hwnd)      # best effort\n"
            + "    elif action == \"window_close\":\n"
            + "        if not user32.PostMessageW(hwnd, 0x0010, 0, 0):   # WM_CLOSE\n"
            + "            raise RuntimeError(\"zatvorenie zlyhalo / close failed: \" + title)\n"
            + "    else:\n"
            + "        raise RuntimeError(\"neznama akcia okna / unknown window action\")\n"
            + "    return _WINDOW_DONE[action] + title\n"
            + "\n"
            + "\n"
            + "# ---- macOS (osascript System Events; Accessibility povolenie) ----\n"
            + "def _as_quote(text):\n"
            + "    # AppleScript retazcovy literal: titulok zostava data, nikdy kod.\n"
            + "    # AppleScript string literal: the title stays data, never code.\n"
            + "    clean = \"\".join(c if 32 <= ord(c) != 127 else \" \" for c in text)\n"
            + "    return '\"' + clean.replace(\"\\\\\", \"\\\\\\\\\").replace('\"', '\\\\\"') + '\"'\n"
            + "\n"
            + "\n"
            + "def _mac_osascript(script):\n"
            + "    try:\n"
            + "        return _osascript(script)\n"
            + "    except RuntimeError as e:\n"
            + "        raise RuntimeError(\n"
            + "            \"macOS akciu odmietol (povol Accessibility pre Terminal/\"\n"
            + "            \"Python: Nastavenia > Sukromie a bezpecnost > Accessibility, \"\n"
            + "            \"alebo okno akciu nepodporuje) / macOS refused the action \"\n"
            + "            \"(allow Accessibility for Terminal/Python in Settings > \"\n"
            + "            \"Privacy & Security > Accessibility, or the window does \"\n"
            + "            \"not support it): \" + str(e))\n"
            + "\n"
            + "\n"
            + "def _mac_windows():\n"
            + "    script = (\n"
            + "        'tell application \"System Events\"\\n'\n"
            + "        'set out to \"\"\\n'\n"
            + "        'repeat with p in (every process whose background only is false)\\n'\n"
            + "        'try\\n'\n"
            + "        'repeat with w in windows of p\\n'\n"
            + "        'try\\n'\n"
            + "        'set t to name of w\\n'\n"
            + "        'if t is not missing value and t is not \"\" then '\n"
            + "        'set out to out & (name of p) & tab & t & linefeed\\n'\n"
            + "        'end try\\n'\n"
            + "        'end repeat\\n'\n"
            + "        'end try\\n'\n"
            + "        'end repeat\\n'\n"
            + "        'return out\\n'\n"
            + "        'end tell')\n"
            + "    raw = _mac_osascript(script)\n"
            + "    windows = []\n"
            + "    for line in raw.splitlines():\n"
            + "        if \"\\t\" in line:\n"
            + "            proc, title = line.split(\"\\t\", 1)\n"
            + "            proc, title = proc.strip(), title.strip()\n"
            + "            if proc and title:\n"
            + "                windows.append(((proc, title), title))\n"
            + "    return windows\n"
            + "\n"
            + "\n"
            + "def _mac_window_action(action, query):\n"
            + "    (proc, title), _t = _pick_window(_mac_windows(), query)\n"
            + "    proc_q, title_q = _as_quote(proc), _as_quote(title)\n"
            + "    focus = (\n"
            + "        'tell application \"System Events\"\\n'\n"
            + "        'tell process %s\\n'\n"
            + "        'set frontmost to true\\n'\n"
            + "        'try\\n'\n"
            + "        'perform action \"AXRaise\" of (first window whose name is %s)\\n'\n"
            + "        'end try\\n'\n"
            + "        'end tell\\n'\n"
            + "        'end tell') % (proc_q, title_q)\n"
            + "    if action == \"window_focus\":\n"
            + "        _mac_osascript(focus)                 # activate + AXRaise\n"
            + "    elif action == \"window_minimize\":\n"
            + "        _mac_osascript(\n"
            + "            'tell application \"System Events\"\\n'\n"
            + "            'tell process %s\\n'\n"
            + "            'set value of attribute \"AXMinimized\" of '\n"
            + "            '(first window whose name is %s) to true\\n'\n"
            + "            'end tell\\n'\n"
            + "            'end tell' % (proc_q, title_q))\n"
            + "    elif action == \"window_maximize\":\n"
            + "        # macOS nema prave maximalizovanie: AXZoomed / AXZoom best-effort.\n"
            + "        _mac_osascript(\n"
            + "            'tell application \"System Events\"\\n'\n"
            + "            'tell process %s\\n'\n"
            + "            'set frontmost to true\\n'\n"
            + "            'set w to first window whose name is %s\\n'\n"
            + "            'try\\n'\n"
            + "            'set value of attribute \"AXZoomed\" of w to true\\n'\n"
            + "            'on error\\n'\n"
            + "            'perform action \"AXZoom\" of w\\n'\n"
            + "            'end try\\n'\n"
            + "            'end tell\\n'\n"
            + "            'end tell' % (proc_q, title_q))\n"
            + "    elif action == \"window_close\":\n"
            + "        try:\n"
            + "            _mac_osascript(\n"
            + "                'tell application \"System Events\"\\n'\n"
            + "                'tell process %s\\n'\n"
            + "                'set w to first window whose name is %s\\n'\n"
            + "                'click (first button of w whose subrole is '\n"
            + "                '\"AXCloseButton\")\\n'\n"
            + "                'end tell\\n'\n"
            + "                'end tell' % (proc_q, title_q))\n"
            + "        except RuntimeError:\n"
            + "            # Zalozna cesta: dopredu + Cmd+W (prehliadac moze zavriet\n"
            + "            # len kartu). Fallback: raise + Cmd+W (a browser may\n"
            + "            # close only a tab).\n"
            + "            _mac_osascript(focus)\n"
            + "            _mac_osascript('tell application \"System Events\" to '\n"
            + "                           'keystroke \"w\" using command down')\n"
            + "            return _WINDOW_DONE[action] + title + \" (macOS Cmd+W)\"\n"
            + "    else:\n"
            + "        raise RuntimeError(\"neznama akcia okna / unknown window action\")\n"
            + "    return _WINDOW_DONE[action] + title\n"
            + "\n"
            + "\n"
            + "# ---- Linux (wmctrl / xdotool, ak su nainstalovane; X11) ----\n"
            + "def _linux_windows():\n"
            + "    if shutil.which(\"wmctrl\"):\n"
            + "        r = _run_ok([\"wmctrl\", \"-l\"])\n"
            + "        windows = []\n"
            + "        for line in r.stdout.decode(\"utf-8\", \"replace\").splitlines():\n"
            + "            parts = line.split(None, 3)   # id, desktop, host, titulok\n"
            + "            if len(parts) == 4 and parts[0].startswith(\"0x\") \\\n"
            + "                    and parts[3].strip():\n"
            + "                windows.append(((\"wmctrl\", parts[0]), parts[3].strip()))\n"
            + "        return windows\n"
            + "    if shutil.which(\"xdotool\"):\n"
            + "        r = _run([\"xdotool\", \"search\", \"--onlyvisible\",\n"
            + "                  \"--name\", \".+\"])\n"
            + "        if r.returncode not in (0, 1):    # 1 = ziadne okno / no window\n"
            + "            raise RuntimeError(\n"
            + "                r.stderr.decode(\"utf-8\", \"replace\").strip()\n"
            + "                or \"xdotool zlyhal / failed\")\n"
            + "        windows = []\n"
            + "        for wid in r.stdout.decode(\"utf-8\", \"replace\").split():\n"
            + "            if not wid.isdigit():\n"
            + "                continue\n"
            + "            name = _run([\"xdotool\", \"getwindowname\", wid])\n"
            + "            title = name.stdout.decode(\"utf-8\", \"replace\").strip()\n"
            + "            if title:\n"
            + "                windows.append(((\"xdotool\", wid), title))\n"
            + "        return windows\n"
            + "    raise RuntimeError(\n"
            + "        \"na Linuxe chyba wmctrl aj xdotool, nainstaluj jeden z nich \"\n"
            + "        \"(na Waylande mozu okna ostat skryte aj tak) / wmctrl and \"\n"
            + "        \"xdotool are both missing on this Linux, install one of them \"\n"
            + "        \"(on Wayland windows may stay hidden anyway)\")\n"
            + "\n"
            + "\n"
            + "def _linux_window_action(action, query):\n"
            + "    (tool, wid), title = _pick_window(_linux_windows(), query)\n"
            + "    if tool == \"wmctrl\":\n"
            + "        argv = {\n"
            + "            \"window_focus\": [\"wmctrl\", \"-i\", \"-a\", wid],\n"
            + "            \"window_minimize\": [\"wmctrl\", \"-i\", \"-r\", wid,\n"
            + "                                \"-b\", \"add,hidden\"],\n"
            + "            \"window_maximize\": [\"wmctrl\", \"-i\", \"-r\", wid, \"-b\",\n"
            + "                                \"add,maximized_vert,maximized_horz\"],\n"
            + "            \"window_close\": [\"wmctrl\", \"-i\", \"-c\", wid],\n"
            + "        }.get(action)\n"
            + "    else:\n"
            + "        argv = {\n"
            + "            \"window_focus\": [\"xdotool\", \"windowactivate\", wid],\n"
            + "            \"window_minimize\": [\"xdotool\", \"windowminimize\", wid],\n"
            + "            \"window_maximize\": [\"xdotool\", \"windowstate\", \"--add\",\n"
            + "                                \"MAXIMIZED_VERT,MAXIMIZED_HORZ\", wid],\n"
            + "            \"window_close\": [\"xdotool\", \"windowclose\", wid],\n"
            + "        }.get(action)\n"
            + "    if argv is None:\n"
            + "        raise RuntimeError(\"neznama akcia okna / unknown window action\")\n"
            + "    _run_ok(argv)     # id okna je argv data, ziadny shell / no shell\n"
            + "    return _WINDOW_DONE[action] + title\n"
            + "\n"
            + "\n"
            + "def act_window(args):\n"
            + "    action = args.get(\"_action\", \"\")\n"
            + "    if action == \"window_list\":\n"
            + "        if SYSTEM == \"Windows\":\n"
            + "            candidates = _win_windows()\n"
            + "        elif SYSTEM == \"Darwin\":\n"
            + "            candidates = _mac_windows()\n"
            + "        else:\n"
            + "            candidates = _linux_windows()\n"
            + "        titles = [title for _key, title in candidates]\n"
            + "        return {\"windows\": titles[:100], \"count\": len(titles)}\n"
            + "    query = _window_query(args)\n"
            + "    if SYSTEM == \"Windows\":\n"
            + "        return _win_window_action(action, query)\n"
            + "    if SYSTEM == \"Darwin\":\n"
            + "        return _mac_window_action(action, query)\n"
            + "    return _linux_window_action(action, query)\n"
            + "\n"
            + "\n"
            + "\n"
            + "ACTIONS = {\n"
            + "    \"ping\": lambda a: \"pong\",\n"
            + "    \"status\": act_status,\n"
            + "    \"open_url\": act_open_url,\n"
            + "    \"open_app\": act_open_app,\n"
            + "    \"volume_set\": act_volume,\n"
            + "    \"volume_up\": act_volume,\n"
            + "    \"volume_down\": act_volume,\n"
            + "    \"volume_mute\": act_volume,\n"
            + "    \"media\": act_media,\n"
            + "    \"clipboard_get\": act_clipboard_get,\n"
            + "    \"clipboard_set\": act_clipboard_set,\n"
            + "    \"notify\": act_notify,\n"
            + "    \"screenshot\": act_screenshot,\n"
            + "    \"lock\": act_lock,\n"
            + "    \"window_list\": act_window,\n"
            + "    \"window_focus\": act_window,\n"
            + "    \"window_minimize\": act_window,\n"
            + "    \"window_maximize\": act_window,\n"
            + "    \"window_close\": act_window,\n"
            + "}\n"
            + "\n"
            + "\n"
            + "# ---------------------------------------------------------------- server\n"
            + "class Handler(BaseHTTPRequestHandler):\n"
            + "    server_version = \"UltronPcAgent/2.9\"\n"
            + "\n"
            + "    def log_message(self, fmt, *args):\n"
            + "        pass  # vlastny log nizsie / own logging below\n"
            + "\n"
            + "    def _send(self, code, obj):\n"
            + "        body = json.dumps(obj).encode(\"utf-8\")\n"
            + "        self.send_response(code)\n"
            + "        self.send_header(\"Content-Type\", \"application/json; charset=utf-8\")\n"
            + "        self.send_header(\"Content-Length\", str(len(body)))\n"
            + "        self.end_headers()\n"
            + "        self.wfile.write(body)\n"
            + "\n"
            + "    def _body_json(self):\n"
            + "        length = int(self.headers.get(\"Content-Length\") or 0)\n"
            + "        if length <= 0 or length > MAX_BODY:\n"
            + "            raise ValueError(\"bad body size\")\n"
            + "        return json.loads(self.rfile.read(length).decode(\"utf-8\"))\n"
            + "\n"
            + "    def do_GET(self):\n"
            + "        if self.path != \"/\":\n"
            + "            self._send(404, {\"ok\": False, \"error\": \"not found\"})\n"
            + "            return\n"
            + "        html = (\"<html><head><meta charset='utf-8'>\"\n"
            + "                \"<title>VISION PC agent</title></head><body>\"\n"
            + "                \"<h2>VISION PC agent bezi / is running</h2>\"\n"
            + "                \"<p>Pocitac / computer: %s (%s)</p>\"\n"
            + "                \"<p>Sparovany / paired: %s</p>\"\n"
            + "                \"<p>Parovaci kod je v konzole agenta. / \"\n"
            + "                \"The pairing code is in the agent console.</p>\"\n"
            + "                \"</body></html>\"\n"
            + "                % (socket.gethostname(), SYSTEM,\n"
            + "                   \"ano/yes\" if _token_hash else \"nie/no\"))\n"
            + "        body = html.encode(\"utf-8\")\n"
            + "        self.send_response(200)\n"
            + "        self.send_header(\"Content-Type\", \"text/html; charset=utf-8\")\n"
            + "        self.send_header(\"Content-Length\", str(len(body)))\n"
            + "        self.end_headers()\n"
            + "        self.wfile.write(body)\n"
            + "\n"
            + "    def do_POST(self):\n"
            + "        try:\n"
            + "            if self.path == \"/pair\":\n"
            + "                self._pair()\n"
            + "            elif self.path == \"/cmd\":\n"
            + "                self._cmd()\n"
            + "            else:\n"
            + "                self._send(404, {\"ok\": False, \"error\": \"not found\"})\n"
            + "        except Exception as e:\n"
            + "            _log(\"chyba / error: %s\" % e)\n"
            + "            try:\n"
            + "                self._send(500, {\"ok\": False, \"error\": str(e)})\n"
            + "            except Exception:\n"
            + "                pass\n"
            + "\n"
            + "    def _pair(self):\n"
            + "        global _pair_code, _pair_expires, _token_hash, _pair_tries\n"
            + "        data = self._body_json()\n"
            + "        code = str(data.get(\"code\", \"\")).replace(\" \", \"\").replace(\"-\", \"\")\n"
            + "        with _lock:\n"
            + "            if time.time() > _pair_expires:\n"
            + "                _new_pair_code()\n"
            + "                _log(\"parovaci kod vyprsal, novy je v konzole / \"\n"
            + "                     \"pairing code expired, a new one is in the console\")\n"
            + "                self._send(410, {\"ok\": False, \"error\":\n"
            + "                                 \"kod vyprsal, pozri novy v konzole agenta / \"\n"
            + "                                 \"code expired, see the new one in the \"\n"
            + "                                 \"agent console\"})\n"
            + "                return\n"
            + "            if not hmac.compare_digest(code, _pair_code):\n"
            + "                _pair_tries += 1\n"
            + "                left = MAX_PAIR_TRIES - _pair_tries\n"
            + "                if left <= 0:\n"
            + "                    _new_pair_code()\n"
            + "                    _log(\"prilis vela zlych kodov, vygenerovany novy / \"\n"
            + "                         \"too many wrong codes, generated a new one\")\n"
            + "                self._send(401, {\"ok\": False, \"error\":\n"
            + "                                 \"nespravny kod / wrong code\"})\n"
            + "                return\n"
            + "            token = secrets.token_urlsafe(32)\n"
            + "            _token_hash = hashlib.sha256(token.encode(\"utf-8\")).hexdigest()\n"
            + "            _pair_code = \"\"          # kod je jednorazovy / one-time code\n"
            + "            _pair_expires = 0\n"
            + "            _save_state()\n"
            + "        _log(\"SPAROVANE s VISION appkou / PAIRED with the VISION app\")\n"
            + "        self._send(200, {\"ok\": True, \"token\": token,\n"
            + "                         \"name\": socket.gethostname(), \"platform\": SYSTEM})\n"
            + "\n"
            + "    def _cmd(self):\n"
            + "        auth = self.headers.get(\"Authorization\", \"\")\n"
            + "        token = auth[7:] if auth.startswith(\"Bearer \") else \"\"\n"
            + "        digest = hashlib.sha256(token.encode(\"utf-8\")).hexdigest()\n"
            + "        if not _token_hash or not hmac.compare_digest(digest, _token_hash):\n"
            + "            _log(\"odmietnuty prikaz (zly/chybajuci token) / \"\n"
            + "                 \"rejected command (bad/missing token)\")\n"
            + "            self._send(401, {\"ok\": False, \"error\":\n"
            + "                             \"nesparovane alebo token uz neplati, sparuj \"\n"
            + "                             \"znova / not paired or token revoked, pair again\"})\n"
            + "            return\n"
            + "        data = self._body_json()\n"
            + "        action = str(data.get(\"action\", \"\"))\n"
            + "        args = data.get(\"args\") or {}\n"
            + "        if not isinstance(args, dict):\n"
            + "            args = {}\n"
            + "        fn = ACTIONS.get(action)\n"
            + "        if fn is None:\n"
            + "            self._send(400, {\"ok\": False, \"error\":\n"
            + "                             \"akcia '%s' nie je povolena / action not \"\n"
            + "                             \"allowed. Allowed: %s\"\n"
            + "                             % (action, \", \".join(sorted(ACTIONS)))})\n"
            + "            return\n"
            + "        args = dict(args)\n"
            + "        args[\"_action\"] = action\n"
            + "        # Log bez obsahu schranky/tokenu. / Log without clipboard/token.\n"
            + "        _log(\"prikaz / command: %s\" % action)\n"
            + "        try:\n"
            + "            result = fn(args)\n"
            + "        except Exception as e:\n"
            + "            _log(\"  -> zlyhalo / failed: %s\" % e)\n"
            + "            self._send(200, {\"ok\": False, \"error\": str(e)})\n"
            + "            return\n"
            + "        self._send(200, {\"ok\": True, \"result\": result})\n"
            + "\n"
            + "\n"
            + "def main():\n"
            + "    _load_state()\n"
            + "    code = _new_pair_code()\n"
            + "    server = ThreadingHTTPServer((\"0.0.0.0\", PORT), Handler)\n"
            + "    print(\"=\" * 62)\n"
            + "    print(\"  VISION PC agent 2.9 - %s (%s)\" % (socket.gethostname(), SYSTEM))\n"
            + "    print(\"  IP pocitaca / computer IP : %s\" % _local_ip())\n"
            + "    print(\"  Port                      : %d\" % PORT)\n"
            + "    print(\"  PAROVACI KOD / PAIRING CODE: %s %s   (plati 10 min / valid 10 min)\"\n"
            + "          % (code[:3], code[3:]))\n"
            + "    print(\"  Stav / state              : %s\"\n"
            + "          % (\"uz sparovany (nove parovanie prepise token) / already paired \"\n"
            + "             \"(re-pairing replaces the token)\" if _token_hash\n"
            + "             else \"nesparovany / not paired\"))\n"
            + "    print(\"-\" * 62)\n"
            + "    print(\"  V VISION appke: obrazovka PC -> zadaj IP + kod -> Sparovat.\")\n"
            + "    print(\"  In the VISION app: PC screen -> enter IP + code -> Pair.\")\n"
            + "    print(\"  Telefon aj PC musia byt na rovnakej Wi-Fi sieti.\")\n"
            + "    print(\"  Phone and PC must be on the same Wi-Fi network.\")\n"
            + "    print(\"  Firewall moze pytat povolenie pre Python - povol v sukromnej sieti.\")\n"
            + "    print(\"  The firewall may ask to allow Python - allow on private network.\")\n"
            + "    print(\"  Koniec: Ctrl+C alebo zatvor okno. Kazdy prikaz sa tu vypise.\")\n"
            + "    print(\"  Stop: Ctrl+C or close this window. Every command is logged here.\")\n"
            + "    print(\"=\" * 62, flush=True)\n"
            + "    try:\n"
            + "        server.serve_forever()\n"
            + "    except KeyboardInterrupt:\n"
            + "        print(\"\\nAgent zastaveny. / Agent stopped.\")\n"
            + "\n"
            + "\n"
            + "if __name__ == \"__main__\":\n"
            + "    main()\n"
            ;
}
