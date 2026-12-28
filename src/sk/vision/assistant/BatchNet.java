package sk.vision.assistant;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/** 3.2 batch network clients: Notion, Todoist, Android TV (ADB
 *  attempt), Wake-on-LAN and the GitHub release radar. All calls are
 *  blocking — run them on a background thread (Ext.bg). Every method
 *  returns human text, errors included; tokens are never put into
 *  the returned text or any log (scrubbed defensively). Nothing here
 *  claims success without evidence from the wire. */
public final class BatchNet {
    private BatchNet() {}

    // ---------------- helpers ----------------

    /** Remove a token (and anything token-shaped) from error text. */
    static String scrub(String text, String token) {
        if (text == null) return "";
        String out = text;
        if (token != null && token.length() >= 6) {
            out = out.replace(token, "***");
        }
        // Bearer values / long secret-looking runs never survive.
        out = out.replaceAll("(?i)bearer\\s+[A-Za-z0-9._\\-]{8,}",
                "Bearer ***");
        out = out.replaceAll("(?i)(token|api[_-]?key|secret|password)"
                + "[\"'\\s:=]+[A-Za-z0-9._\\-]{8,}", "$1 ***");
        return out;
    }

    private static String err(boolean en, String what, Exception e,
                              String token) {
        String msg = e == null ? "" : e.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            msg = e == null ? "?" : e.getClass().getSimpleName();
        }
        return (en ? what + " failed: " : what + " zlyhalo: ")
                + scrub(msg.trim(), token);
    }

    private static String httpError(boolean en, String what, int code,
                                    String body, String token) {
        String hint = "";
        if (code == 401 || code == 403) {
            hint = en ? " Check the token in the app (it is entered "
                    + "only there, never in chat)."
                    : " Skontroluj token v appke (zadáva sa len tam, "
                    + "nikdy do chatu).";
        } else if (code == 404) {
            hint = en ? " Not found — check the name/address."
                    : " Nenašlo sa — skontroluj názov/adresu.";
        } else if (code == 429) {
            hint = en ? " Rate limit — try again later."
                    : " Limit požiadaviek — skús neskôr.";
        }
        return (en ? what + " failed (HTTP " : what + " zlyhalo (HTTP ")
                + code + "). " + scrub(ConnectorCore.safeError(code, body),
                token) + hint;
    }

    // ---------------- Notion ----------------

    /** Search pages/databases shared with the integration. */
    public static String notionSearch(String token, boolean en) {
        if (token == null || token.trim().isEmpty()) {
            return en ? "Notion token is missing — enter it in the "
                    + "Batch screen (stored encrypted, only in the app)."
                    : "Chýba Notion token — zadaj ho v obrazovke Batch "
                    + "(uloží sa šifrovane, len v appke).";
        }
        try {
            JSONObject body = new JSONObject();
            body.put("page_size", 20);
            ConnectorApi.Resp r = ConnectorApi.http("POST",
                    "https://api.notion.com/v1/search", token.trim(),
                    "application/json",
                    body.toString().getBytes(StandardCharsets.UTF_8),
                    "Notion-Version", "2022-06-28");
            if (r.code < 200 || r.code >= 300) {
                return httpError(en, "Notion", r.code, r.body, token);
            }
            JSONArray results = new JSONObject(r.body)
                    .optJSONArray("results");
            if (results == null || results.length() == 0) {
                return en ? "Notion: nothing shared with this "
                        + "integration yet. In Notion open a page → "
                        + "••• → Connections → add your integration."
                        : "Notion: s touto integráciou zatiaľ nič nie je "
                        + "zdieľané. V Notione otvor stránku → ••• → "
                        + "Connections → pridaj svoju integráciu.";
            }
            StringBuilder sb = new StringBuilder(en
                    ? "Notion pages/databases:\n"
                    : "Notion stránky/databázy:\n");
            for (int i = 0; i < results.length(); i++) {
                JSONObject o = results.optJSONObject(i);
                if (o == null) continue;
                String kind = o.optString("object", "page");
                sb.append("• ").append(notionTitle(o, en))
                        .append(" (").append(kind).append(')');
                String edited = o.optString("last_edited_time", "");
                if (edited.length() >= 10) {
                    sb.append(" · ").append(edited.substring(0, 10));
                }
                sb.append('\n');
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return err(en, "Notion", e, token);
        }
    }

    private static String notionTitle(JSONObject o, boolean en) {
        // Database title lives in "title", page title in properties.
        String t = richText(o.optJSONArray("title"));
        if (!t.isEmpty()) return t;
        JSONObject props = o.optJSONObject("properties");
        if (props != null) {
            Iterator<String> keys = props.keys();
            while (keys.hasNext()) {
                JSONObject p = props.optJSONObject(keys.next());
                if (p == null) continue;
                if ("title".equals(p.optString("type"))) {
                    t = richText(p.optJSONArray("title"));
                    if (!t.isEmpty()) return t;
                }
            }
        }
        JSONObject child = o.optJSONObject("child_page");
        if (child != null && !child.optString("title").isEmpty()) {
            return child.optString("title");
        }
        return en ? "(untitled)" : "(bez názvu)";
    }

    private static String richText(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject part = arr.optJSONObject(i);
            if (part != null) sb.append(part.optString("plain_text", ""));
        }
        return sb.toString().trim();
    }

    // ---------------- Todoist (REST v2) ----------------

    public static String todoistTasks(String token, boolean en) {
        if (token == null || token.trim().isEmpty()) {
            return en ? "Todoist token is missing — enter it in the "
                    + "Batch screen (stored encrypted, only in the app)."
                    : "Chýba Todoist token — zadaj ho v obrazovke Batch "
                    + "(uloží sa šifrovane, len v appke).";
        }
        try {
            ConnectorApi.Resp r = ConnectorApi.http("GET",
                    "https://api.todoist.com/rest/v2/tasks",
                    token.trim(), null, null);
            if (r.code < 200 || r.code >= 300) {
                return httpError(en, "Todoist", r.code, r.body, token);
            }
            JSONArray tasks = new JSONArray(r.body);
            if (tasks.length() == 0) {
                return en ? "Todoist: no open tasks. Clean slate."
                        : "Todoist: žiadne otvorené úlohy. Čistý stôl.";
            }
            StringBuilder sb = new StringBuilder(en
                    ? "Todoist open tasks (" + tasks.length() + "):\n"
                    : "Todoist otvorené úlohy (" + tasks.length() + "):\n");
            int shown = Math.min(tasks.length(), 30);
            for (int i = 0; i < shown; i++) {
                JSONObject t = tasks.optJSONObject(i);
                if (t == null) continue;
                sb.append("• ").append(t.optString("content",
                        en ? "(untitled)" : "(bez názvu)"));
                JSONObject due = t.optJSONObject("due");
                if (due != null) {
                    String when = due.optString("datetime",
                            due.optString("date", ""));
                    if (!when.isEmpty()) sb.append(" · ").append(when);
                }
                int prio = t.optInt("priority", 1);
                if (prio > 1) sb.append(" · P").append(5 - prio);
                sb.append('\n');
            }
            if (tasks.length() > shown) {
                sb.append(en ? "…and " + (tasks.length() - shown)
                        + " more." : "…a ďalších "
                        + (tasks.length() - shown) + ".");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return err(en, "Todoist", e, token);
        }
    }

    public static String todoistAdd(String token, String content,
                                    boolean en) {
        if (token == null || token.trim().isEmpty()) {
            return en ? "Todoist token is missing — enter it in the "
                    + "Batch screen first."
                    : "Chýba Todoist token — najprv ho zadaj v "
                    + "obrazovke Batch.";
        }
        if (content == null || content.trim().isEmpty()) {
            return en ? "Nothing to add — the task text is empty."
                    : "Nič na pridanie — text úlohy je prázdny.";
        }
        try {
            JSONObject body = new JSONObject();
            body.put("content", content.trim());
            ConnectorApi.Resp r = ConnectorApi.http("POST",
                    "https://api.todoist.com/rest/v2/tasks",
                    token.trim(), "application/json",
                    body.toString().getBytes(StandardCharsets.UTF_8));
            if (r.code < 200 || r.code >= 300) {
                return httpError(en, "Todoist", r.code, r.body, token);
            }
            JSONObject created = r.body.trim().isEmpty()
                    ? new JSONObject() : new JSONObject(r.body);
            String name = created.optString("content", content.trim());
            return en ? "Todoist: added „" + name + "“."
                    : "Todoist: pridané „" + name + "“.";
        } catch (Exception e) {
            return err(en, "Todoist", e, token);
        }
    }

    // ---------------- Wake-on-LAN ----------------

    /** UDP magic packet to port 9. No language flag in the API, so
     *  the text is Slovak (the app's primary language). */
    public static String wakeOnLan(String mac, String broadcast) {
        byte[] packet = Batch.magicPacket(mac);
        if (packet == null) {
            return "Wake-on-LAN: neplatná MAC adresa „"
                    + (mac == null ? "" : mac.trim())
                    + "“. Formát je napr. AA:BB:CC:DD:EE:FF.";
        }
        String target = broadcast == null || broadcast.trim().isEmpty()
                ? "255.255.255.255" : broadcast.trim();
        DatagramSocket socket = null;
        try {
            InetAddress addr = InetAddress.getByName(target);
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            DatagramPacket dp = new DatagramPacket(packet, packet.length,
                    addr, 9);
            for (int i = 0; i < 3; i++) {
                socket.send(dp);
                if (i < 2) Thread.sleep(120);
            }
            return "Wake-on-LAN: magic packet odoslaný na " + mac.trim()
                    + " cez " + target + ":9 (3×). Úprimne: odoslanie "
                    + "nie je dôkaz zapnutia — zariadenie musí mať "
                    + "WoL povolené v BIOSe/sieti a byť na káble "
                    + "(Wi-Fi WoL väčšinou nefunguje).";
        } catch (Exception e) {
            return "Wake-on-LAN zlyhalo: " + scrub(
                    e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage(),
                    null);
        } finally {
            if (socket != null) socket.close();
        }
    }

    // ---------------- Android TV via ADB port 5555 ----------------

    private static final int ADB_CNXN = 0x4e584e43;
    private static final int ADB_AUTH = 0x48545541;
    private static final int ADB_OPEN = 0x4e45504f;
    private static final int ADB_OKAY = 0x59414b4f;
    private static final int ADB_CLSE = 0x45534c43;
    private static final int ADB_WRTE = 0x45545257;

    /** Honest TV attempt: TCP to ADB port 5555, minimal CNXN
     *  handshake, and only if the TV accepts the connection without
     *  RSA authorisation do we open a shell stream with the keyevent.
     *  Success is claimed only after the TV answers OKAY to OPEN. */
    public static String tvKey(String host, String keyName, boolean en) {
        String h = host == null ? "" : host.trim();
        if (!Batch.validTvHost(h)) {
            return en ? "TV: enter a valid TV address first "
                    + "(e.g. 192.168.1.50)."
                    : "TV: najprv zadaj platnú adresu TV "
                    + "(napr. 192.168.1.50).";
        }
        String command = Batch.tvKeyCommand(keyName);
        if (command == null || command.trim().isEmpty()) {
            return en ? "TV: unknown key „" + keyName + "“."
                    : "TV: neznáme tlačidlo „" + keyName + "“.";
        }
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(h, 5555), 3000);
            socket.setSoTimeout(4000);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            // CNXN: version 0x01000000, maxdata 4096, "host::\0"
            writeAdb(out, ADB_CNXN, 0x01000000, 4096,
                    "host::\0".getBytes(StandardCharsets.UTF_8));
            int[] head = readAdbHeader(in);
            if (head == null) {
                return en ? "TV " + h + ": port 5555 is open but the "
                        + "TV did not answer the ADB handshake. Key "
                        + "was NOT sent."
                        : "TV " + h + ": port 5555 je otvorený, ale TV "
                        + "neodpovedala na ADB handshake. Tlačidlo sa "
                        + "NEPOSLALO.";
            }
            skipFully(in, head[3]);
            if (head[0] == ADB_AUTH) {
                return en ? "TV " + h + " asks for ADB authorisation "
                        + "(RSA pairing). VISION has no paired ADB key, "
                        + "so the key was NOT sent. Pairing needs the "
                        + "Android TV remote pairing flow or a computer "
                        + "with adb once — honestly, this path cannot "
                        + "finish it alone."
                        : "TV " + h + " žiada ADB autorizáciu (RSA "
                        + "párovanie). VISION nemá spárovaný ADB kľúč, "
                        + "takže tlačidlo sa NEPOSLALO. Párovanie "
                        + "potrebuje párovací tok Android TV ovládača "
                        + "alebo raz počítač s adb — úprimne, táto cesta "
                        + "to sama nedokončí.";
            }
            if (head[0] != ADB_CNXN) {
                return en ? "TV " + h + " answered with an unexpected "
                        + "ADB packet. Key was NOT sent."
                        : "TV " + h + " odpovedala nečakaným ADB "
                        + "paketom. Tlačidlo sa NEPOSLALO.";
            }
            // Connected without auth: open shell stream with keyevent.
            // Batch.tvKeyCommand returns a KEYCODE_* name.
            String cmd = command.trim();
            if (!cmd.startsWith("input ")) {
                cmd = "input keyevent " + cmd;
            }
            String shell = "shell:" + cmd + "\0";
            writeAdb(out, ADB_OPEN, 1, 0,
                    shell.getBytes(StandardCharsets.UTF_8));
            long deadline = System.currentTimeMillis() + 4000;
            boolean opened = false;
            while (System.currentTimeMillis() < deadline) {
                int[] ph = readAdbHeader(in);
                if (ph == null) break;
                byte[] payload = readFully(in, ph[3]);
                if (ph[0] == ADB_OKAY) { opened = true; break; }
                if (ph[0] == ADB_WRTE) {
                    writeAdb(out, ADB_OKAY, ph[2], ph[1], new byte[0]);
                }
                if (ph[0] == ADB_CLSE) break;
                if (payload == null) break;
            }
            try {
                writeAdb(out, ADB_CLSE, 1, 0, new byte[0]);
            } catch (Exception ignored) {}
            if (opened) {
                return en ? "TV " + h + ": key „" + keyName
                        + "“ sent via ADB (" + cmd
                        + "), TV confirmed the stream."
                        : "TV " + h + ": tlačidlo „" + keyName
                        + "“ odoslané cez ADB (" + cmd
                        + "), TV stream potvrdila.";
            }
            return en ? "TV " + h + " accepted the ADB connection but "
                    + "did not confirm the shell stream, so I cannot "
                    + "prove the key landed."
                    : "TV " + h + " prijala ADB spojenie, ale "
                    + "nepotvrdila shell stream, takže neviem dokázať, "
                    + "že tlačidlo prešlo.";
        } catch (Exception e) {
            return en ? "TV " + h + " unreachable on ADB port 5555 ("
                    + scrub(e.getClass().getSimpleName(), null)
                    + "). Key was NOT sent. On the TV enable Developer "
                    + "options → Network debugging (USB/network "
                    + "debugging), keep phone and TV on the same "
                    + "Wi-Fi; newer Android TV may still require "
                    + "pairing."
                    : "TV " + h + " nedostupná na ADB porte 5555 ("
                    + scrub(e.getClass().getSimpleName(), null)
                    + "). Tlačidlo sa NEPOSLALO. Na TV zapni "
                    + "Vývojárske možnosti → Ladenie siete, telefón aj "
                    + "TV maj na rovnakej Wi-Fi; novší Android TV môže "
                    + "aj tak vyžadovať párovanie.";
        } finally {
            if (socket != null) {
                try { socket.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static void writeAdb(OutputStream out, int command, int arg0,
                                 int arg1, byte[] data) throws Exception {
        int crc = 0;
        for (byte b : data) crc += b & 0xff;
        byte[] head = new byte[24];
        putLe(head, 0, command);
        putLe(head, 4, arg0);
        putLe(head, 8, arg1);
        putLe(head, 12, data.length);
        putLe(head, 16, crc);
        putLe(head, 20, command ^ 0xffffffff);
        out.write(head);
        out.write(data);
        out.flush();
    }

    private static void putLe(byte[] b, int off, int v) {
        b[off] = (byte) v;
        b[off + 1] = (byte) (v >> 8);
        b[off + 2] = (byte) (v >> 16);
        b[off + 3] = (byte) (v >> 24);
    }

    private static int getLe(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8)
                | ((b[off + 2] & 0xff) << 16) | ((b[off + 3] & 0xff) << 24);
    }

    /** Returns {command, arg0, arg1, dataLength} or null on EOF. */
    private static int[] readAdbHeader(InputStream in) throws Exception {
        byte[] head = readFully(in, 24);
        if (head == null) return null;
        int len = getLe(head, 12);
        if (len < 0 || len > 1024 * 1024) return null;
        return new int[]{getLe(head, 0), getLe(head, 4),
                getLe(head, 8), len};
    }

    private static byte[] readFully(InputStream in, int n)
            throws Exception {
        if (n == 0) return new byte[0];
        byte[] buf = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(buf, got, n - got);
            if (r < 0) return got == 0 ? null : buf;
            got += r;
        }
        return buf;
    }

    private static void skipFully(InputStream in, int n) throws Exception {
        if (n > 0) readFully(in, n);
    }

    // ---------------- GitHub radar ----------------

    /** Latest release (or latest commit when there is no release)
     *  for each watched owner/repo. Token may be null — public repos
     *  work unauthenticated, with a lower rate limit. */
    public static String radar(String githubTokenOrNull, String[] repos,
                               boolean en) {
        if (repos == null || repos.length == 0) {
            return en ? "Radar: no watched repositories yet. Add "
                    + "owner/repo entries in the Batch screen."
                    : "Radar: zatiaľ žiadne sledované repozitáre. "
                    + "Pridaj owner/repo v obrazovke Batch.";
        }
        String token = githubTokenOrNull == null
                ? null : githubTokenOrNull.trim();
        if (token != null && token.isEmpty()) token = null;
        StringBuilder sb = new StringBuilder(en
                ? "Radar — latest releases/commits:\n"
                : "Radar — najnovšie vydania/commity:\n");
        int checked = 0;
        for (String rawRepo : repos) {
            if (rawRepo == null) continue;
            String repo = rawRepo.trim();
            if (repo.isEmpty()) continue;
            if (checked >= 10) {
                sb.append(en ? "…stopped at 10 repositories.\n"
                        : "…zastavené pri 10 repozitároch.\n");
                break;
            }
            checked++;
            if (!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
                sb.append("• ").append(repo).append(en
                        ? " — invalid format, use owner/repo\n"
                        : " — neplatný formát, použi owner/repo\n");
                continue;
            }
            try {
                ConnectorApi.Resp rel = ConnectorApi.http("GET",
                        "https://api.github.com/repos/" + repo
                                + "/releases/latest", token, null, null,
                        "Accept", "application/vnd.github+json",
                        "X-GitHub-Api-Version", "2022-11-28");
                if (rel.code >= 200 && rel.code < 300) {
                    JSONObject o = new JSONObject(rel.body);
                    String tag = o.optString("tag_name", "?");
                    String name = o.optString("name", "");
                    String when = o.optString("published_at", "");
                    sb.append("• ").append(repo).append(" — ")
                            .append(tag);
                    if (!name.isEmpty() && !name.equals(tag)) {
                        sb.append(" „").append(ConnectorCore.truncate(
                                name, 60)).append('“');
                    }
                    if (when.length() >= 10) {
                        sb.append(" · ").append(when.substring(0, 10));
                    }
                    // Own app: compare against the running version.
                    if (repo.toLowerCase().contains("ultron")) {
                        sb.append(Batch.isNewer(tag, "3.2")
                                ? (en ? " · NEWER than your 3.2"
                                      : " · NOVŠIE než tvoja 3.2")
                                : (en ? " · not newer than your 3.2"
                                      : " · nie je novšie než tvoja 3.2"));
                    }
                    sb.append('\n');
                    continue;
                }
                if (rel.code == 404) {
                    // No releases: fall back to the latest commit.
                    ConnectorApi.Resp com = ConnectorApi.http("GET",
                            "https://api.github.com/repos/" + repo
                                    + "/commits?per_page=1", token,
                            null, null,
                            "Accept", "application/vnd.github+json",
                            "X-GitHub-Api-Version", "2022-11-28");
                    if (com.code >= 200 && com.code < 300) {
                        JSONArray arr = new JSONArray(com.body);
                        if (arr.length() > 0) {
                            JSONObject c = arr.optJSONObject(0);
                            JSONObject commit = c == null ? null
                                    : c.optJSONObject("commit");
                            String msg = commit == null ? ""
                                    : commit.optString("message", "")
                                            .split("\n")[0];
                            JSONObject author = commit == null ? null
                                    : commit.optJSONObject("author");
                            String date = author == null ? ""
                                    : author.optString("date", "");
                            sb.append("• ").append(repo).append(en
                                    ? " — no release, latest commit: "
                                    : " — bez vydania, posledný commit: ")
                                    .append(ConnectorCore.truncate(msg, 70));
                            if (date.length() >= 10) {
                                sb.append(" · ")
                                        .append(date.substring(0, 10));
                            }
                            sb.append('\n');
                            continue;
                        }
                    }
                    sb.append("• ").append(repo).append(en
                            ? " — not found or private (HTTP "
                            : " — nenašlo sa alebo je súkromné (HTTP ")
                            .append(com.code).append(")\n");
                    continue;
                }
                sb.append("• ").append(repo).append(" — ")
                        .append(httpError(en, "GitHub", rel.code,
                                rel.body, token)).append('\n');
                if (rel.code == 429 || rel.code == 403) {
                    sb.append(en ? "Rate limit hit — stopping radar "
                            + "here.\n" : "Dosiahnutý limit — radar tu "
                            + "zastavujem.\n");
                    break;
                }
            } catch (Exception e) {
                sb.append("• ").append(repo).append(" — ")
                        .append(err(en, "GitHub", e, token)).append('\n');
            }
        }
        if (token == null) {
            sb.append(en ? "(No GitHub token — public repos only, "
                    + "lower rate limit.)"
                    : "(Bez GitHub tokenu — len verejné repozitáre, "
                    + "nižší limit.)");
        }
        return scrub(sb.toString().trim(), token);
    }
}
