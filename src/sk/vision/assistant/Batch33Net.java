package sk.vision.assistant;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SSLSocketFactory;

/** 3.3 batch network clients: Discord digest, OBS Studio control
 *  (obs-websocket v5 over a minimal hand-rolled WebSocket client)
 *  and a Model Context Protocol (MCP) streamable-HTTP client, plus
 *  SSID / last-known-location helpers for place-based routines.
 *
 *  All network methods are BLOCKING — call them on a background
 *  thread (Ext.bg). Every method returns human text (SK or EN by
 *  the {@code en} flag), errors included; success is claimed only
 *  after evidence from the wire (HTTP 2xx, OBS RequestResponse with
 *  a positive result, MCP result object). Tokens/passwords come
 *  from encrypted storage (Net.loadSecret) and are never put into
 *  the returned text or any log (BatchNet.scrub, defensively).
 *
 *  Pure message building/parsing lives in Batch33:
 *    String  obsIdentify(String password, String salt, String challenge)
 *            -> full {"op":1,...} Identify JSON
 *    String  obsRequest(String type, String dataJson, String id)
 *            -> full {"op":6,...} Request JSON
 *    boolean obsResultOk(String requestResponseJson)
 *    String  mcpInitialize(String id) / mcpListTools(String id)
 *    String  mcpCallTool(String id, String name, String argsJson)
 *    List<String> mcpToolNames(String toolsListResponseJson)
 *    boolean validWsUrl(String url) / validMcpUrl(String url)
 *    String  discordDigest(List<String[]> rows, boolean en)
 *            rows are {author, content, mentionFlag "1"/"0"},
 *            oldest first. */
public final class Batch33Net {
    private Batch33Net() {}

    private static final int TIMEOUT_MS = 5000;
    private static final SecureRandom RANDOM = new SecureRandom();

    // ---------------- shared helpers ----------------

    private static String err(boolean en, String what, Exception e,
                              String secret) {
        String msg = e == null ? "" : e.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            msg = e == null ? "?" : e.getClass().getSimpleName();
        }
        return (en ? what + " failed: " : what + " zlyhalo: ")
                + BatchNet.scrub(msg.trim(), secret);
    }

    private static String httpError(boolean en, String what, int code,
                                    String body, String secret,
                                    String hint401, String hint404) {
        String hint = "";
        if (code == 401 || code == 403) hint = hint401;
        else if (code == 404) hint = hint404;
        else if (code == 429) {
            hint = en ? " Rate limit — try again later."
                    : " Limit požiadaviek — skús neskôr.";
        }
        return (en ? what + " failed (HTTP " : what + " zlyhalo (HTTP ")
                + code + "). " + BatchNet.scrub(
                ConnectorCore.safeError(code, body), secret) + hint;
    }

    private static final class Resp {
        int code;
        String body = "";
        String sessionId;   // Mcp-Session-Id response header, if any
        String location;    // Location header (redirects)
    }

    /** Minimal HTTP call with full control over the Authorization
     *  header value (Discord needs "Bot …", MCP "Bearer …"), which
     *  ConnectorApi.http does not offer. Does not follow redirects;
     *  the MCP caller handles 307/308 itself. */
    private static Resp http(String method, String url, String auth,
                             String contentType, byte[] payload,
                             int readTimeoutMs, String... headers)
            throws Exception {
        HttpURLConnection c =
                (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(readTimeoutMs);
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", "VISION/3.3 (Android)");
        if (auth != null && !auth.isEmpty()) {
            c.setRequestProperty("Authorization", auth);
        }
        for (int i = 0; i + 1 < headers.length; i += 2) {
            c.setRequestProperty(headers[i], headers[i + 1]);
        }
        if (payload != null) {
            c.setDoOutput(true);
            if (contentType != null) {
                c.setRequestProperty("Content-Type", contentType);
            }
            OutputStream os = c.getOutputStream();
            os.write(payload);
            os.close();
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        r.sessionId = c.getHeaderField("Mcp-Session-Id");
        r.location = c.getHeaderField("Location");
        InputStream in = r.code >= 200 && r.code < 400
                ? c.getInputStream() : c.getErrorStream();
        if (in != null) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 4 * 1024 * 1024) break;
            }
            in.close();
            r.body = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
        c.disconnect();
        return r;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    // ---------------- Discord ----------------

    private static final String DISCORD_API =
            "https://discord.com/api/v10";

    private static String discordMissing(boolean en, boolean token,
                                         boolean channel) {
        StringBuilder sb = new StringBuilder();
        if (token) {
            sb.append(en
                    ? "Discord bot token is missing — enter it in the "
                      + "app (stored encrypted, only in the app, "
                      + "never in chat). "
                    : "Chýba Discord bot token — zadaj ho v appke "
                      + "(uloží sa šifrovane, len v appke, nikdy do "
                      + "chatu). ");
        }
        if (channel) {
            sb.append(en
                    ? "Discord channel ID is missing or not numeric — "
                      + "in Discord enable Developer Mode, long-press "
                      + "the channel and Copy Channel ID."
                    : "Chýba ID Discord kanála alebo nie je číselné — "
                      + "v Discorde zapni Developer Mode, podrž kanál "
                      + "a zvoľ Copy Channel ID.");
        }
        return sb.toString().trim();
    }

    private static boolean validSnowflake(String id) {
        if (id.length() < 5 || id.length() > 25) return false;
        for (int i = 0; i < id.length(); i++) {
            if (!Character.isDigit(id.charAt(i))) return false;
        }
        return true;
    }

    /** Last 30 messages of the configured channel as a digest.
     *  Needs a bot token whose bot is in the server with View
     *  Channel + Read Message History; message text additionally
     *  needs the privileged Message Content intent in the Discord
     *  developer portal, otherwise Discord returns empty content. */
    public static String discordDigest(Context ctx, Store store,
                                       boolean en) {
        String token = trim(Net.loadSecret(ctx, "discord_key_enc"));
        String channel = trim(store.get("discord_channel_id", ""));
        if (token.isEmpty() || !validSnowflake(channel)) {
            return discordMissing(en, token.isEmpty(),
                    !validSnowflake(channel));
        }
        String myId = trim(store.get("discord_user_id", ""));
        try {
            Resp r = http("GET", DISCORD_API + "/channels/" + channel
                            + "/messages?limit=30",
                    "Bot " + token, null, null, 15000,
                    "Accept", "application/json");
            if (r.code < 200 || r.code >= 300) {
                return httpError(en, "Discord", r.code, r.body, token,
                        en ? " Check the bot token and that the bot is "
                                + "in the server with access to this "
                                + "channel."
                           : " Skontroluj bot token a či je bot na "
                                + "serveri s prístupom do tohto kanála.",
                        en ? " Channel not found — check the channel ID."
                           : " Kanál sa nenašiel — skontroluj ID kanála.");
            }
            JSONArray msgs = new JSONArray(r.body);
            List<String[]> rows = new ArrayList<>();
            int emptyContent = 0;
            // Discord returns newest first; digest reads oldest first.
            for (int i = msgs.length() - 1; i >= 0; i--) {
                JSONObject m = msgs.optJSONObject(i);
                if (m == null) continue;
                JSONObject author = m.optJSONObject("author");
                String name = author == null ? "?"
                        : author.optString("username", "?");
                String content = m.optString("content", "").trim();
                if (content.isEmpty()) {
                    emptyContent++;
                    boolean hasEmbed = m.optJSONArray("embeds") != null
                            && m.optJSONArray("embeds").length() > 0;
                    boolean hasFile = m.optJSONArray("attachments") != null
                            && m.optJSONArray("attachments").length() > 0;
                    if (hasEmbed || hasFile) {
                        content = en ? "[embed/attachment]"
                                : "[embed/príloha]";
                    } else {
                        content = en ? "[no text]" : "[bez textu]";
                    }
                }
                boolean mentionsMe = m.optBoolean("mention_everyone", false);
                JSONArray mentions = m.optJSONArray("mentions");
                if (!mentionsMe && !myId.isEmpty() && mentions != null) {
                    for (int j = 0; j < mentions.length(); j++) {
                        JSONObject u = mentions.optJSONObject(j);
                        if (u != null && myId.equals(u.optString("id"))) {
                            mentionsMe = true;
                            break;
                        }
                    }
                }
                rows.add(new String[]{name, content,
                        mentionsMe ? "1" : "0"});
            }
            String out = Batch33.discordDigest(rows, en);
            if (msgs.length() > 0 && emptyContent == msgs.length()) {
                out += en
                        ? "\n(Note: every message came back without "
                          + "text — the bot most likely lacks the "
                          + "Message Content intent in the Discord "
                          + "developer portal.)"
                        : "\n(Pozn.: všetky správy prišli bez textu — "
                          + "botovi najskôr chýba Message Content "
                          + "intent v Discord developer portáli.)";
            }
            return BatchNet.scrub(out, token);
        } catch (Exception e) {
            return err(en, "Discord", e, token);
        }
    }

    /** Prove token + channel read access with one real fetch. */
    public static String discordTest(Context ctx, Store store,
                                     boolean en) {
        String token = trim(Net.loadSecret(ctx, "discord_key_enc"));
        String channel = trim(store.get("discord_channel_id", ""));
        if (token.isEmpty() || !validSnowflake(channel)) {
            return discordMissing(en, token.isEmpty(),
                    !validSnowflake(channel));
        }
        try {
            Resp r = http("GET", DISCORD_API + "/channels/" + channel
                            + "/messages?limit=1",
                    "Bot " + token, null, null, 15000,
                    "Accept", "application/json");
            if (r.code < 200 || r.code >= 300) {
                return httpError(en, "Discord", r.code, r.body, token,
                        en ? " Check the bot token and that the bot is "
                                + "in the server with access to this "
                                + "channel."
                           : " Skontroluj bot token a či je bot na "
                                + "serveri s prístupom do tohto kanála.",
                        en ? " Channel not found — check the channel ID."
                           : " Kanál sa nenašiel — skontroluj ID kanála.");
            }
            JSONArray msgs = new JSONArray(r.body);
            if (msgs.length() == 0) {
                return en ? "Discord OK: token works and the channel "
                        + "is readable, it just has no messages yet."
                        : "Discord OK: token funguje a kanál sa dá "
                        + "čítať, len v ňom zatiaľ nie sú správy.";
            }
            String content = msgs.optJSONObject(0) == null ? ""
                    : msgs.optJSONObject(0).optString("content", "");
            String base = en
                    ? "Discord OK: token works and the channel is "
                      + "readable (latest message fetched)."
                    : "Discord OK: token funguje a kanál sa dá čítať "
                      + "(posledná správa načítaná).";
            if (content.trim().isEmpty()) {
                base += en
                        ? " But its text is empty — enable the Message "
                          + "Content intent for the bot in the Discord "
                          + "developer portal, or the digest will have "
                          + "no message text."
                        : " Ale jej text je prázdny — zapni botovi "
                          + "Message Content intent v Discord developer "
                          + "portáli, inak digest nebude mať text správ.";
            }
            return base;
        } catch (Exception e) {
            return err(en, "Discord", e, token);
        }
    }

    // ---------------- OBS (obs-websocket v5) ----------------

    /** Actions: "status", "start_stream", "stop_stream",
     *  "start_record", "stop_record", "scene:<name>",
     *  "mute_mic" (aliases "mute mic", "mute", "toggle_mute").
     *  Host from store obs_host — "192.168.1.10",
     *  "192.168.1.10:4455" or a full "ws://host:4455" URL
     *  (default port 4455). Password from encrypted obs_key_enc.
     *  wss:// works through SSLSocket, but a self-signed OBS
     *  certificate will be rejected by Android's trust store. */
    public static String obsCommand(Context ctx, Store store,
                                    String action, boolean en) {
        String act = trim(action).toLowerCase(java.util.Locale.ROOT);
        String sceneName = "";
        boolean known = "status".equals(act)
                || "start_stream".equals(act) || "stop_stream".equals(act)
                || "start_record".equals(act) || "stop_record".equals(act)
                || "mute_mic".equals(act) || "mute mic".equals(act)
                || "mute".equals(act) || "toggle_mute".equals(act);
        if (act.startsWith("scene:")) {
            // Scene names are case-sensitive: take from the raw action.
            sceneName = trim(action).substring(
                    trim(action).indexOf(':') + 1).trim();
            known = !sceneName.isEmpty();
            act = "scene";
            if (sceneName.isEmpty()) {
                return en ? "OBS: scene name is empty — use "
                        + "scene:<exact scene name>."
                        : "OBS: názov scény je prázdny — použi "
                        + "scene:<presný názov scény>.";
            }
        }
        if (!known) {
            return en ? "OBS: unknown action „" + trim(action)
                    + "“. Supported: status, start_stream, "
                    + "stop_stream, start_record, stop_record, "
                    + "scene:<name>, mute_mic."
                    : "OBS: neznáma akcia „" + trim(action)
                    + "“. Podporované: status, start_stream, "
                    + "stop_stream, start_record, stop_record, "
                    + "scene:<názov>, mute_mic.";
        }
        String rawHost = trim(store.get("obs_host", ""));
        if (rawHost.isEmpty()) {
            return en ? "OBS address is missing — enter the PC "
                    + "address in the app (e.g. ws://192.168.1.10:4455) "
                    + "and in OBS enable Tools → WebSocket Server "
                    + "Settings."
                    : "Chýba adresa OBS — zadaj v appke adresu PC "
                    + "(napr. ws://192.168.1.10:4455) a v OBS zapni "
                    + "Tools → WebSocket Server Settings.";
        }
        String url = rawHost.contains("://") ? rawHost
                : "ws://" + rawHost;
        if (!Batch33.validWsUrl(url)) {
            return en ? "OBS address „" + rawHost + "“ is not a valid "
                    + "ws:// address (expected e.g. "
                    + "ws://192.168.1.10:4455)."
                    : "Adresa OBS „" + rawHost + "“ nie je platná "
                    + "ws:// adresa (očakáva sa napr. "
                    + "ws://192.168.1.10:4455).";
        }
        String password = trim(Net.loadSecret(ctx, "obs_key_enc"));
        Ws ws = null;
        try {
            ws = Ws.connect(url);
            // Hello (op 0), possibly with authentication challenge.
            JSONObject hello = ws.readOp(0);
            JSONObject hd = hello.optJSONObject("d");
            String salt = "", challenge = "";
            JSONObject auth = hd == null ? null
                    : hd.optJSONObject("authentication");
            if (auth != null) {
                salt = auth.optString("salt", "");
                challenge = auth.optString("challenge", "");
                if (password.isEmpty()) {
                    return en ? "OBS requires a password — enter the "
                            + "WebSocket server password in the app "
                            + "(stored encrypted, only in the app)."
                            : "OBS vyžaduje heslo — zadaj v appke heslo "
                            + "WebSocket servera (uloží sa šifrovane, "
                            + "len v appke).";
                }
            }
            String identify = Batch33.obsIdentify(password, salt,
                    challenge);
            if (identify == null || identify.trim().isEmpty()) {
                return en ? "OBS: could not build the Identify "
                        + "message." : "OBS: nepodarilo sa zložiť "
                        + "Identify správu.";
            }
            ws.sendText(identify);
            ws.readOp(2);   // Identified; throws on close/auth failure

            if ("status".equals(act)) return obsStatus(ws, en);
            if ("start_stream".equals(act)) {
                return obsSimple(ws, "StartStream", null, en,
                        "OBS: stream started (OBS confirmed).",
                        "OBS: stream spustený (OBS potvrdilo).");
            }
            if ("stop_stream".equals(act)) {
                return obsSimple(ws, "StopStream", null, en,
                        "OBS: stream stopped (OBS confirmed).",
                        "OBS: stream zastavený (OBS potvrdilo).");
            }
            if ("start_record".equals(act)) {
                return obsSimple(ws, "StartRecord", null, en,
                        "OBS: recording started (OBS confirmed).",
                        "OBS: nahrávanie spustené (OBS potvrdilo).");
            }
            if ("stop_record".equals(act)) {
                return obsSimple(ws, "StopRecord", null, en,
                        "OBS: recording stopped (OBS confirmed).",
                        "OBS: nahrávanie zastavené (OBS potvrdilo).");
            }
            if ("scene".equals(act)) {
                JSONObject data = new JSONObject();
                data.put("sceneName", sceneName);
                return obsSimple(ws, "SetCurrentProgramScene",
                        data.toString(), en,
                        "OBS: scene switched to „" + sceneName
                                + "“ (OBS confirmed).",
                        "OBS: scéna prepnutá na „" + sceneName
                                + "“ (OBS potvrdilo).");
            }
            // mute_mic and aliases
            return obsMuteMic(ws, store, en);
        } catch (Ws.CloseException ce) {
            if (ce.code == 4009) {
                return en ? "OBS rejected the password "
                        + "(authentication failed, close 4009). Check "
                        + "the WebSocket password in the app against "
                        + "OBS → Tools → WebSocket Server Settings."
                        : "OBS odmietlo heslo (autentifikácia zlyhala, "
                        + "close 4009). Skontroluj WebSocket heslo "
                        + "v appke oproti OBS → Tools → WebSocket "
                        + "Server Settings.";
            }
            return en ? "OBS closed the connection (code " + ce.code
                    + (ce.reason.isEmpty() ? "" : ", " + ce.reason)
                    + "). Nothing was confirmed."
                    : "OBS zatvorilo spojenie (kód " + ce.code
                    + (ce.reason.isEmpty() ? "" : ", " + ce.reason)
                    + "). Nič sa nepotvrdilo.";
        } catch (Exception e) {
            String base = err(en, "OBS", e, password);
            return base + (en
                    ? " Check OBS is running with the WebSocket "
                      + "server enabled, phone and PC are on the same "
                      + "network, and the address/port are right."
                    : " Skontroluj, či OBS beží so zapnutým "
                      + "WebSocket serverom, telefón a PC sú v rovnakej "
                      + "sieti a adresa/port sedia.");
        } finally {
            if (ws != null) ws.closeQuietly();
        }
    }

    /** Send one request, wait for its RequestResponse (op 7).
     *  Events (op 5) and other opcodes are skipped. */
    private static JSONObject obsRequest(Ws ws, String type,
                                         String dataJson)
            throws Exception {
        String id = "ultron-" + System.currentTimeMillis() + "-"
                + RANDOM.nextInt(1000000);
        String msg = Batch33.obsRequest(type,
                dataJson == null ? "{}" : dataJson, id);
        if (msg == null || msg.trim().isEmpty()) {
            throw new Exception("could not build OBS request " + type);
        }
        ws.sendText(msg);
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            JSONObject o = ws.readMessage();
            if (o.optInt("op", -1) != 7) continue;
            JSONObject d = o.optJSONObject("d");
            if (d != null && id.equals(d.optString("requestId"))) {
                return o;
            }
        }
        throw new Exception("OBS did not answer " + type
                + " within " + (TIMEOUT_MS / 1000) + " s");
    }

    private static String obsFailure(boolean en, String type,
                                     JSONObject resp) {
        JSONObject d = resp == null ? null : resp.optJSONObject("d");
        JSONObject st = d == null ? null
                : d.optJSONObject("requestStatus");
        int code = st == null ? -1 : st.optInt("code", -1);
        String comment = st == null ? "" : st.optString("comment", "");
        return (en ? "OBS refused " : "OBS odmietlo ") + type
                + (code >= 0 ? " (code " + code + ")" : "")
                + (comment.isEmpty() ? "." : ": " + comment + ".");
    }

    private static String obsSimple(Ws ws, String type, String dataJson,
                                    boolean en, String okEn,
                                    String okSk) throws Exception {
        JSONObject resp = obsRequest(ws, type, dataJson);
        if (Batch33.obsResultOk(resp.toString())) {
            return en ? okEn : okSk;
        }
        return obsFailure(en, type, resp);
    }

    private static String obsStatus(Ws ws, boolean en) throws Exception {
        StringBuilder sb = new StringBuilder("OBS:\n");
        JSONObject stream = obsRequest(ws, "GetStreamStatus", null);
        if (Batch33.obsResultOk(stream.toString())) {
            JSONObject d = stream.optJSONObject("d");
            JSONObject rd = d == null ? null
                    : d.optJSONObject("responseData");
            boolean active = rd != null
                    && rd.optBoolean("outputActive", false);
            sb.append(en ? "• Stream: " : "• Stream: ")
                    .append(active ? (en ? "LIVE" : "BEŽÍ")
                            : (en ? "off" : "vypnutý"));
            if (active && rd != null) {
                String tc = rd.optString("outputTimecode", "");
                if (!tc.isEmpty()) sb.append(" · ").append(tc);
            }
            sb.append('\n');
        } else {
            sb.append("• ").append(obsFailure(en, "GetStreamStatus",
                    stream)).append('\n');
        }
        JSONObject record = obsRequest(ws, "GetRecordStatus", null);
        if (Batch33.obsResultOk(record.toString())) {
            JSONObject d = record.optJSONObject("d");
            JSONObject rd = d == null ? null
                    : d.optJSONObject("responseData");
            boolean active = rd != null
                    && rd.optBoolean("outputActive", false);
            boolean paused = rd != null
                    && rd.optBoolean("outputPaused", false);
            sb.append(en ? "• Recording: " : "• Nahrávanie: ")
                    .append(active
                            ? (paused ? (en ? "paused" : "pozastavené")
                                      : (en ? "recording" : "nahráva"))
                            : (en ? "off" : "vypnuté"));
            if (active && rd != null) {
                String tc = rd.optString("outputTimecode", "");
                if (!tc.isEmpty()) sb.append(" · ").append(tc);
            }
        } else {
            sb.append("• ").append(obsFailure(en, "GetRecordStatus",
                    record));
        }
        return sb.toString().trim();
    }

    private static String obsMuteMic(Ws ws, Store store, boolean en)
            throws Exception {
        List<String> candidates = new ArrayList<>();
        String configured = trim(store.get("obs_mic_input", ""));
        if (!configured.isEmpty()) candidates.add(configured);
        // Ask OBS which input is the default microphone (mic1…mic4).
        try {
            JSONObject special = obsRequest(ws, "GetSpecialInputs",
                    null);
            if (Batch33.obsResultOk(special.toString())) {
                JSONObject d = special.optJSONObject("d");
                JSONObject rd = d == null ? null
                        : d.optJSONObject("responseData");
                if (rd != null) {
                    for (int i = 1; i <= 4; i++) {
                        String name = trim(rd.optString("mic" + i, ""));
                        if (!name.isEmpty()
                                && !candidates.contains(name)) {
                            candidates.add(name);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to the well-known default names.
        }
        String[] defaults = {"Mic/Aux", "Microphone", "Mikrofón"};
        for (String name : defaults) {
            if (!candidates.contains(name)) candidates.add(name);
        }
        String lastFailure = "";
        for (String name : candidates) {
            JSONObject data = new JSONObject();
            data.put("inputName", name);
            JSONObject resp = obsRequest(ws, "ToggleInputMute",
                    data.toString());
            if (Batch33.obsResultOk(resp.toString())) {
                JSONObject d = resp.optJSONObject("d");
                JSONObject rd = d == null ? null
                        : d.optJSONObject("responseData");
                boolean muted = rd != null
                        && rd.optBoolean("inputMuted", false);
                return en ? "OBS: microphone „" + name + "“ is now "
                        + (muted ? "muted" : "unmuted")
                        + " (OBS confirmed)."
                        : "OBS: mikrofón „" + name + "“ je teraz "
                        + (muted ? "stlmený" : "odstlmený")
                        + " (OBS potvrdilo).";
            }
            lastFailure = obsFailure(en, "ToggleInputMute", resp);
        }
        return (en ? "OBS: no microphone input could be toggled. "
                + "Tried " : "OBS: nepodarilo sa prepnúť žiadny "
                + "mikrofónový vstup. Skúšané: ")
                + candidates + ". " + lastFailure + (en
                ? " Enter the exact input name from the OBS audio "
                  + "mixer as the microphone input in the app."
                : " Zadaj v appke presný názov vstupu z OBS audio "
                  + "mixéra ako mikrofónový vstup.");
    }

    /** Minimal RFC 6455 client: HTTP upgrade handshake, masked
     *  sending, text-frame reassembly, ping→pong, close handling.
     *  No permessage-deflate (not offered, so OBS won't use it). */
    private static final class Ws {
        static final class CloseException extends Exception {
            final int code;
            final String reason;
            CloseException(int code, String reason) {
                super("websocket close " + code);
                this.code = code;
                this.reason = reason == null ? "" : reason;
            }
        }

        private final Socket socket;
        private final InputStream in;
        private final OutputStream out;

        private Ws(Socket socket) throws Exception {
            this.socket = socket;
            this.in = socket.getInputStream();
            this.out = socket.getOutputStream();
        }

        static Ws connect(String url) throws Exception {
            URI uri = new URI(url);
            boolean tls = "wss".equalsIgnoreCase(uri.getScheme());
            String host = uri.getHost();
            if (host == null || host.isEmpty()) {
                throw new Exception("missing host in " + url);
            }
            int port = uri.getPort() > 0 ? uri.getPort() : 4455;
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) path = "/";
            if (uri.getRawQuery() != null) {
                path += "?" + uri.getRawQuery();
            }
            Socket socket = tls
                    ? SSLSocketFactory.getDefault().createSocket()
                    : new Socket();
            try {
                socket.connect(new InetSocketAddress(host, port),
                        TIMEOUT_MS);
                socket.setSoTimeout(TIMEOUT_MS);
                socket.setTcpNoDelay(true);
                Ws ws = new Ws(socket);
                ws.handshake(host, port, path);
                return ws;
            } catch (Exception e) {
                try { socket.close(); } catch (Exception ignored) {}
                throw e;
            }
        }

        private void handshake(String host, int port, String path)
                throws Exception {
            byte[] keyBytes = new byte[16];
            RANDOM.nextBytes(keyBytes);
            String key = android.util.Base64.encodeToString(keyBytes,
                    android.util.Base64.NO_WRAP);
            String hostHeader = host.contains(":")
                    ? "[" + host + "]" : host;
            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + hostHeader + ":" + port + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "Sec-WebSocket-Protocol: obswebsocket.json\r\n"
                    + "\r\n";
            out.write(req.getBytes(StandardCharsets.UTF_8));
            out.flush();
            String head = readHttpHead();
            String firstLine = head.split("\r\n")[0];
            if (!firstLine.contains(" 101")) {
                throw new Exception("WebSocket upgrade refused: "
                        + firstLine);
            }
            String expected = android.util.Base64.encodeToString(
                    MessageDigest.getInstance("SHA-1").digest(
                            (key + "258EAFA5-E914-47DA-95CA-"
                                    + "C5AB0DC85B11")
                                    .getBytes(StandardCharsets.UTF_8)),
                    android.util.Base64.NO_WRAP);
            boolean acceptOk = false;
            for (String line : head.split("\r\n")) {
                int colon = line.indexOf(':');
                if (colon > 0 && "sec-websocket-accept".equalsIgnoreCase(
                        line.substring(0, colon).trim())) {
                    acceptOk = expected.equals(
                            line.substring(colon + 1).trim());
                }
            }
            if (!acceptOk) {
                throw new Exception("WebSocket upgrade failed the "
                        + "Sec-WebSocket-Accept check");
            }
        }

        private String readHttpHead() throws Exception {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            int matched = 0;
            byte[] end = {'\r', '\n', '\r', '\n'};
            while (bos.size() < 16384) {
                int b = in.read();
                if (b < 0) break;
                bos.write(b);
                matched = (b == end[matched]) ? matched + 1
                        : (b == '\r' ? 1 : 0);
                if (matched == 4) break;
            }
            if (matched != 4) {
                throw new Exception("no complete HTTP response to "
                        + "the WebSocket upgrade");
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }

        void sendText(String text) throws Exception {
            sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
        }

        private void sendFrame(int opcode, byte[] payload)
                throws Exception {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bos.write(0x80 | opcode);
            int len = payload.length;
            if (len < 126) {
                bos.write(0x80 | len);
            } else if (len <= 0xffff) {
                bos.write(0x80 | 126);
                bos.write((len >> 8) & 0xff);
                bos.write(len & 0xff);
            } else {
                bos.write(0x80 | 127);
                for (int i = 7; i >= 0; i--) {
                    bos.write((int) (((long) len >> (8 * i)) & 0xff));
                }
            }
            byte[] mask = new byte[4];
            RANDOM.nextBytes(mask);
            bos.write(mask);
            for (int i = 0; i < len; i++) {
                bos.write(payload[i] ^ mask[i % 4]);
            }
            out.write(bos.toByteArray());
            out.flush();
        }

        /** Read one complete text message as JSON, answering pings
         *  and reassembling fragments along the way. */
        JSONObject readMessage() throws Exception {
            ByteArrayOutputStream assembled = null;
            while (true) {
                int b0 = readByte();
                int b1 = readByte();
                boolean fin = (b0 & 0x80) != 0;
                int opcode = b0 & 0x0f;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7f;
                if (len == 126) {
                    len = (readByte() << 8) | readByte();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | readByte();
                    }
                }
                if (len < 0 || len > 4 * 1024 * 1024) {
                    throw new Exception("WebSocket frame too large ("
                            + len + " bytes)");
                }
                byte[] mask = masked ? readFully(4) : null;
                byte[] payload = readFully((int) len);
                if (mask != null) {
                    for (int i = 0; i < payload.length; i++) {
                        payload[i] ^= mask[i % 4];
                    }
                }
                if (opcode == 0x9) {          // ping -> pong
                    sendFrame(0xA, payload);
                    continue;
                }
                if (opcode == 0xA) continue;  // pong
                if (opcode == 0x8) {          // close
                    int code = payload.length >= 2
                            ? ((payload[0] & 0xff) << 8)
                                    | (payload[1] & 0xff)
                            : 1005;
                    String reason = payload.length > 2
                            ? new String(payload, 2, payload.length - 2,
                                    StandardCharsets.UTF_8)
                            : "";
                    throw new CloseException(code, reason);
                }
                if (opcode == 0x1 || opcode == 0x2) {
                    if (fin) {
                        return new JSONObject(new String(payload,
                                StandardCharsets.UTF_8));
                    }
                    assembled = new ByteArrayOutputStream();
                    assembled.write(payload);
                    continue;
                }
                if (opcode == 0x0 && assembled != null) {
                    assembled.write(payload);
                    if (fin) {
                        return new JSONObject(new String(
                                assembled.toByteArray(),
                                StandardCharsets.UTF_8));
                    }
                    continue;
                }
                throw new Exception("unexpected WebSocket opcode "
                        + opcode);
            }
        }

        /** Read messages until one with the given obs op arrives. */
        JSONObject readOp(int op) throws Exception {
            long deadline = System.currentTimeMillis() + TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                JSONObject o = readMessage();
                if (o.optInt("op", -1) == op) return o;
            }
            throw new Exception("OBS did not send op " + op
                    + " within " + (TIMEOUT_MS / 1000) + " s");
        }

        private int readByte() throws Exception {
            int b = in.read();
            if (b < 0) {
                throw new Exception("OBS closed the connection");
            }
            return b;
        }

        private byte[] readFully(int n) throws Exception {
            byte[] buf = new byte[n];
            int got = 0;
            while (got < n) {
                int r = in.read(buf, got, n - got);
                if (r < 0) {
                    throw new Exception("OBS closed the connection "
                            + "mid-frame");
                }
                got += r;
            }
            return buf;
        }

        void closeQuietly() {
            try { sendFrame(0x8, new byte[0]); }
            catch (Exception ignored) {}
            try { socket.close(); } catch (Exception ignored) {}
        }
    }

    // ---------------- MCP (streamable HTTP) ----------------

    private static final class McpSession {
        String url;
        String token;
        String sessionId;
        boolean dropAuth;   // set after a cross-host redirect
        String protocolVersion = "2025-03-26";
        String serverName = "";
    }

    private static String mcpMissingUrl(boolean en) {
        return en ? "MCP server URL is missing or invalid — enter "
                + "it in the app (e.g. https://example.com/mcp)."
                : "Chýba URL MCP servera alebo je neplatná — zadaj "
                + "ju v appke (napr. https://example.com/mcp).";
    }

    /** Open a session: initialize + notifications/initialized.
     *  Returns null and fills {@code errorOut[0]} on failure. */
    private static McpSession mcpOpen(Context ctx, Store store,
                                      boolean en, String[] errorOut) {
        String url = trim(store.get("mcp_url", ""));
        if (url.isEmpty() || !Batch33.validMcpUrl(url)) {
            errorOut[0] = mcpMissingUrl(en);
            return null;
        }
        if (url.startsWith("ws://") || url.startsWith("wss://")) {
            errorOut[0] = en ? "MCP: this client speaks streamable "
                    + "HTTP only — enter the server's http(s):// "
                    + "endpoint (often ending in /mcp), not ws://."
                    : "MCP: tento klient hovorí len streamable HTTP "
                    + "— zadaj http(s):// endpoint servera (často "
                    + "končí na /mcp), nie ws://.";
            return null;
        }
        McpSession s = new McpSession();
        s.url = url;
        s.token = trim(Net.loadSecret(ctx, "mcp_key_enc"));
        try {
            Resp r = mcpPost(s, Batch33.mcpInitialize("1"), 15000);
            if (r.code < 200 || r.code >= 300) {
                errorOut[0] = httpError(en, "MCP", r.code, r.body,
                        s.token,
                        en ? " Check the MCP token in the app."
                           : " Skontroluj MCP token v appke.",
                        en ? " Endpoint not found — check the MCP URL "
                                + "(often it ends in /mcp)."
                           : " Endpoint sa nenašiel — skontroluj MCP "
                                + "URL (často končí na /mcp).");
                return null;
            }
            JSONObject resp = mcpParse(r.body, "1");
            if (resp == null) {
                errorOut[0] = en ? "MCP: initialize returned no "
                        + "JSON-RPC response (HTTP " + r.code + "). "
                        + "Is this really a streamable-HTTP MCP "
                        + "endpoint?"
                        : "MCP: initialize nevrátilo JSON-RPC odpoveď "
                        + "(HTTP " + r.code + "). Je to naozaj "
                        + "streamable-HTTP MCP endpoint?";
                return null;
            }
            String rpcErr = mcpRpcError(resp, en);
            if (rpcErr != null) {
                errorOut[0] = BatchNet.scrub(rpcErr, s.token);
                return null;
            }
            JSONObject result = resp.optJSONObject("result");
            if (result != null) {
                String pv = trim(result.optString("protocolVersion",
                        ""));
                if (!pv.isEmpty()) s.protocolVersion = pv;
                JSONObject info = result.optJSONObject("serverInfo");
                if (info != null) {
                    s.serverName = trim(info.optString("name", ""));
                    String ver = trim(info.optString("version", ""));
                    if (!s.serverName.isEmpty() && !ver.isEmpty()) {
                        s.serverName += " " + ver;
                    }
                }
            }
            // Required notification; 200/202/204 all count. A
            // failure here is not fatal by itself — the following
            // request is the real evidence — so it is not reported
            // unless that request then fails too.
            try {
                mcpPost(s, "{\"jsonrpc\":\"2.0\",\"method\":"
                        + "\"notifications/initialized\"}", 15000);
            } catch (Exception ignored) {}
            return s;
        } catch (Exception e) {
            errorOut[0] = err(en, "MCP", e, s.token);
            return null;
        }
    }

    /** POST one JSON-RPC message. Follows up to 3 redirects
     *  (307/308 keep the body; 301/302/303 are also re-POSTed
     *  because MCP endpoints commonly redirect /mcp → /mcp/),
     *  dropping the Authorization header if the host changes.
     *  Keeps Mcp-Session-Id up to date on the session. */
    private static Resp mcpPost(McpSession s, String json,
                                int readTimeoutMs) throws Exception {
        String url = s.url;
        String auth = (s.dropAuth || s.token.isEmpty()) ? null
                : "Bearer " + s.token;
        for (int hop = 0; hop <= 3; hop++) {
            List<String> headers = new ArrayList<>();
            headers.add("Accept");
            headers.add("application/json, text/event-stream");
            headers.add("MCP-Protocol-Version");
            headers.add(s.protocolVersion);
            if (s.sessionId != null && !s.sessionId.isEmpty()) {
                headers.add("Mcp-Session-Id");
                headers.add(s.sessionId);
            }
            Resp r = http("POST", url, auth, "application/json",
                    json.getBytes(StandardCharsets.UTF_8),
                    readTimeoutMs,
                    headers.toArray(new String[0]));
            if (r.sessionId != null && !r.sessionId.trim().isEmpty()) {
                s.sessionId = r.sessionId.trim();
            }
            boolean redirect = (r.code == 301 || r.code == 302
                    || r.code == 303 || r.code == 307 || r.code == 308)
                    && r.location != null && !r.location.trim().isEmpty();
            if (!redirect || hop == 3) {
                s.url = url;
                return r;
            }
            URL next = new URL(new URL(url), r.location.trim());
            if (!next.getHost().equalsIgnoreCase(
                    new URL(url).getHost())) {
                auth = null;   // never forward the token cross-host
                s.dropAuth = true;
            }
            url = next.toString();
        }
        throw new Exception("too many redirects");
    }

    /** Parse a streamable-HTTP response body: either plain JSON or
     *  SSE ("data:" lines). Picks the message whose id matches, or
     *  the last one carrying result/error. Null if none. */
    private static JSONObject mcpParse(String body, String wantId) {
        if (body == null || body.trim().isEmpty()) return null;
        List<String> candidates = new ArrayList<>();
        String trimmed = body.trim();
        if (trimmed.startsWith("{")) {
            candidates.add(trimmed);
        } else {
            StringBuilder data = new StringBuilder();
            for (String line : body.split("\r?\n")) {
                if (line.startsWith("data:")) {
                    if (data.length() > 0) data.append('\n');
                    data.append(line.substring(5).trim());
                } else if (line.trim().isEmpty()
                        && data.length() > 0) {
                    candidates.add(data.toString());
                    data.setLength(0);
                }
            }
            if (data.length() > 0) candidates.add(data.toString());
        }
        JSONObject fallback = null;
        for (String cand : candidates) {
            try {
                JSONObject o = new JSONObject(cand);
                if (!o.has("result") && !o.has("error")) continue;
                Object id = o.opt("id");
                if (id != null && wantId.equals(String.valueOf(id))) {
                    return o;
                }
                fallback = o;
            } catch (Exception ignored) {}
        }
        return fallback;
    }

    private static String mcpRpcError(JSONObject resp, boolean en) {
        JSONObject e = resp.optJSONObject("error");
        if (e == null) return null;
        return (en ? "MCP error" : "MCP chyba")
                + (e.has("code") ? " " + e.optInt("code") : "")
                + ": " + e.optString("message", "?") + ".";
    }

    public static String mcpTools(Context ctx, Store store,
                                  boolean en) {
        String[] error = new String[1];
        McpSession s = mcpOpen(ctx, store, en, error);
        if (s == null) return error[0];
        try {
            Resp r = mcpPost(s, Batch33.mcpListTools("2"), 15000);
            if (r.code < 200 || r.code >= 300) {
                return httpError(en, "MCP", r.code, r.body, s.token,
                        en ? " Check the MCP token in the app."
                           : " Skontroluj MCP token v appke.",
                        en ? " Endpoint not found — check the MCP URL."
                           : " Endpoint sa nenašiel — skontroluj MCP "
                                + "URL.");
            }
            JSONObject resp = mcpParse(r.body, "2");
            if (resp == null) {
                return en ? "MCP: tools/list returned no JSON-RPC "
                        + "response." : "MCP: tools/list nevrátilo "
                        + "JSON-RPC odpoveď.";
            }
            String rpcErr = mcpRpcError(resp, en);
            if (rpcErr != null) return BatchNet.scrub(rpcErr, s.token);
            List<String> names = Batch33.mcpToolNames(resp.toString());
            String server = s.serverName.isEmpty() ? ""
                    : " (" + s.serverName + ")";
            if (names == null || names.isEmpty()) {
                return en ? "MCP" + server + ": the server offers "
                        + "no tools." : "MCP" + server + ": server "
                        + "neponúka žiadne nástroje.";
            }
            StringBuilder sb = new StringBuilder(en
                    ? "MCP tools" + server + " (" + names.size()
                            + "):\n"
                    : "MCP nástroje" + server + " (" + names.size()
                            + "):\n");
            for (String name : names) {
                sb.append("• ").append(name).append('\n');
            }
            return BatchNet.scrub(sb.toString().trim(), s.token);
        } catch (Exception e) {
            return err(en, "MCP", e, s.token);
        }
    }

    public static String mcpCall(Context ctx, Store store, String tool,
                                 String argsJson, boolean en) {
        String name = trim(tool);
        if (name.isEmpty()) {
            return en ? "MCP: tool name is empty."
                    : "MCP: názov nástroja je prázdny.";
        }
        String args = trim(argsJson);
        if (args.isEmpty()) args = "{}";
        try {
            args = new JSONObject(args).toString();
        } catch (Exception e) {
            return en ? "MCP: arguments are not a valid JSON object: "
                    + ConnectorCore.truncate(args, 120)
                    : "MCP: argumenty nie sú platný JSON objekt: "
                    + ConnectorCore.truncate(args, 120);
        }
        String[] error = new String[1];
        McpSession s = mcpOpen(ctx, store, en, error);
        if (s == null) return error[0];
        try {
            Resp r = mcpPost(s, Batch33.mcpCallTool("3", name, args),
                    30000);
            if (r.code < 200 || r.code >= 300) {
                return httpError(en, "MCP", r.code, r.body, s.token,
                        en ? " Check the MCP token in the app."
                           : " Skontroluj MCP token v appke.",
                        en ? " Endpoint not found — check the MCP URL."
                           : " Endpoint sa nenašiel — skontroluj MCP "
                                + "URL.");
            }
            JSONObject resp = mcpParse(r.body, "3");
            if (resp == null) {
                return en ? "MCP: tools/call returned no JSON-RPC "
                        + "response." : "MCP: tools/call nevrátilo "
                        + "JSON-RPC odpoveď.";
            }
            String rpcErr = mcpRpcError(resp, en);
            if (rpcErr != null) return BatchNet.scrub(rpcErr, s.token);
            JSONObject result = resp.optJSONObject("result");
            if (result == null) {
                return en ? "MCP tool „" + name + "“ returned no "
                        + "result." : "MCP nástroj „" + name
                        + "“ nevrátil výsledok.";
            }
            boolean isError = result.optBoolean("isError", false);
            StringBuilder sb = new StringBuilder();
            JSONArray content = result.optJSONArray("content");
            if (content != null) {
                for (int i = 0; i < content.length(); i++) {
                    JSONObject item = content.optJSONObject(i);
                    if (item == null) continue;
                    String type = item.optString("type", "");
                    if ("text".equals(type)) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(item.optString("text", ""));
                    } else if (!type.isEmpty()) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(en ? "[" + type + " content]"
                                : "[" + type + " obsah]");
                    }
                }
            }
            if (sb.length() == 0 && result.has("structuredContent")) {
                sb.append(result.opt("structuredContent").toString());
            }
            if (sb.length() == 0) {
                sb.append(ConnectorCore.truncate(result.toString(),
                        2000));
            }
            String out = (isError
                    ? (en ? "MCP tool „" + name + "“ reported an "
                            + "error: " : "MCP nástroj „" + name
                            + "“ ohlásil chybu: ")
                    : "") + sb.toString().trim();
            return BatchNet.scrub(
                    ConnectorCore.truncate(out, 4000), s.token);
        } catch (Exception e) {
            return err(en, "MCP", e, s.token);
        }
    }

    // ---------------- place helpers ----------------

    /** Current Wi-Fi SSID without quotes, or "" when unknown.
     *  On Android 10+ the real SSID needs the location permission
     *  granted and location services on; otherwise Android reports
     *  "<unknown ssid>", which becomes "" here — never a guess. */
    public static String currentSsid(Context ctx) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return "";
            WifiInfo info = wm.getConnectionInfo();
            if (info == null) return "";
            String ssid = info.getSSID();
            if (ssid == null) return "";
            ssid = ssid.trim();
            if (ssid.length() >= 2 && ssid.startsWith("\"")
                    && ssid.endsWith("\"")) {
                ssid = ssid.substring(1, ssid.length() - 1);
            }
            if ("<unknown ssid>".equals(ssid) || ssid.isEmpty()) {
                return "";
            }
            return ssid;
        } catch (Exception e) {
            return "";
        }
    }

    /** Freshest last-known location as {latitude, longitude}, or
     *  null. Uses only already-granted permissions (no request is
     *  triggered) and rejects fixes older than an hour so callers
     *  never act on a stale "current" place. */
    public static double[] currentLocation(Context ctx) {
        try {
            LocationManager lm = (LocationManager) ctx
                    .getApplicationContext()
                    .getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            String[] providers = {LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER,
                    LocationManager.PASSIVE_PROVIDER, "fused"};
            Location best = null;
            for (String provider : providers) {
                try {
                    Location loc = lm.getLastKnownLocation(provider);
                    if (loc == null) continue;
                    if (loc.getLatitude() == 0.0
                            && loc.getLongitude() == 0.0) continue;
                    if (best == null
                            || loc.getTime() > best.getTime()) {
                        best = loc;
                    }
                } catch (Exception ignored) {
                    // Provider missing or permission not granted.
                }
            }
            if (best == null) return null;
            long age = System.currentTimeMillis() - best.getTime();
            if (age > 60L * 60L * 1000L) return null;
            return new double[]{best.getLatitude(),
                    best.getLongitude()};
        } catch (Exception e) {
            return null;
        }
    }
}
