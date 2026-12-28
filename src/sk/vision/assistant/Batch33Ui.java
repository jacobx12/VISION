package sk.vision.assistant;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** 3.3 batch screen + commands. Every feature follows a Jarvis/Ultron
 *  pattern (Mark LVIII / AbuZar Ultron / Jarvis videos): presence
 *  scenes, browser reservations with confirmation, Discord digest,
 *  OBS streaming, MCP tools, Cerebro TF-IDF memory, cross-device
 *  memory sync, PC windows, audio device picker, full-duplex
 *  barge-in and session continuity. Secrets only in the app,
 *  encrypted via Net.saveSecret. */
public final class Batch33Ui {
    private Batch33Ui() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    private static String result = "";

    private static void refresh(MainActivity a) {
        if ("batch33".equals(a.currentScreen)) a.showScreen("batch33");
    }

    private static Button btn(MainActivity a, LinearLayout parent,
                              String label, boolean primary,
                              View.OnClickListener click) {
        Button b = a.button(label, primary);
        b.setOnClickListener(click);
        parent.addView(b);
        return b;
    }

    private static Switch switchRow(MainActivity a, LinearLayout parent,
                                    String label, String key, boolean def) {
        Switch sw = new Switch(a);
        sw.setText(label);
        sw.setTextColor(MainActivity.TEXT);
        sw.setChecked(a.store.getBool(key, def));
        sw.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool(key, checked);
            a.toast(label + ": " + (checked
                    ? L(a, "zapnuté", "on") : L(a, "vypnuté", "off")));
        });
        parent.addView(sw);
        return sw;
    }

    private static void runAsync(MainActivity a, String label,
                                 java.util.concurrent.Callable<String> job) {
        result = L(a, "Pracujem…", "Working…");
        refresh(a);
        new Thread(() -> {
            String out;
            try {
                out = job.call();
            } catch (Exception e) {
                out = L(a, "Zlyhalo: ", "Failed: ")
                        + e.getClass().getSimpleName();
            }
            final String text = out == null ? "" : out;
            a.ui.post(() -> {
                result = text;
                BatchUi.logActivity(a, label,
                        ConnectorCore.truncate(text, 120), "hotové");
                refresh(a);
            });
        }).start();
    }

    // ================= screen =================

    public static void build(MainActivity a) {
        LinearLayout head = a.card(L(a, "⚡ BATCH 3.3 · PODĽA JARVIS VZORU",
                "⚡ BATCH 3.3 · JARVIS PATTERN"));
        head.addView(a.text(L(a,
                "Každá vec má vzor v Jarvis/Ultron AI: presence scény, "
                + "browser rezervácie s potvrdením, Discord digest, OBS "
                + "streaming, MCP nástroje, Cerebro vektorová pamäť, "
                + "sync pamäte medzi zariadeniami, PC okná, audio "
                + "zariadenia, full-duplex prerušenie a pokračovanie "
                + "relácie. Starý Batch 3.2 je nižšie tlačidlom.",
                "Every feature follows a Jarvis/Ultron pattern: presence "
                + "scenes, browser reservations with confirmation, "
                + "Discord digest, OBS streaming, MCP tools, Cerebro "
                + "vector memory, cross-device memory sync, PC windows, "
                + "audio devices, full-duplex barge-in and session "
                + "continuity."),
                13, MainActivity.MUTED, false));
        btn(a, head, L(a, "Otvoriť Batch 3.2", "Open Batch 3.2"), false,
                v -> a.showScreen("batch"));
        if (!result.isEmpty()) {
            head.addView(a.text(result, 13, MainActivity.TEXT, false));
        }
        a.content.addView(head);
        buildPresence(a);
        buildBrowser(a);
        buildDiscord(a);
        buildObs(a);
        buildMcp(a);
        buildMemory(a);
        buildPcWindows(a);
        buildAudioVoice(a);
    }

    // ---------------- presence (Jarvis: scenes on arrival) ----------------

    private static void buildPresence(MainActivity a) {
        LinearLayout card = a.card(L(a, "🏠 PRESENCE · PRÍCHOD / ODCHOD",
                "🏠 PRESENCE · ARRIVE / LEAVE"));
        card.addView(a.text(L(a,
                "Podľa domácej Wi-Fi alebo polohy zistím príchod/odchod "
                + "a navrhnem scénu. Stav: ",
                "Home Wi-Fi or location detects arrival/departure and "
                + "suggests a scene. State: ")
                + a.store.get("presence_state", "unknown")
                + " · SSID: " + Batch33Net.currentSsid(a),
                13, MainActivity.MUTED, false));
        switchRow(a, card, L(a, "Presence monitor", "Presence monitor"),
                "presence_on", false);
        switchRow(a, card, L(a, "Po príchode scéna Chill, po odchode Sentry",
                "Arrive = Chill scene, leave = Sentry"),
                "presence_scenes", false);
        EditText ssids = a.input(L(a, "Domáce Wi-Fi siete (čiarkou)",
                "Home Wi-Fi networks (comma separated)"),
                a.store.get("presence_home_ssids", ""));
        card.addView(ssids);
        LinearLayout row = a.row();
        btn(a, row, L(a, "💾 Uložiť siete", "💾 Save networks"), true, v -> {
            a.store.put("presence_home_ssids",
                    ssids.getText().toString().trim());
            a.toast(L(a, "Uložené.", "Saved."));
        });
        btn(a, row, L(a, "📍 Toto je domov", "📍 This is home"), false, v -> {
            double[] loc = Batch33Net.currentLocation(a);
            if (loc == null) {
                a.toast(L(a, "Polohu nevidím — povoľ polohu a skús vonku.",
                        "No location — allow location and retry."));
                return;
            }
            a.store.put("presence_home_lat", String.valueOf(loc[0]));
            a.store.put("presence_home_lon", String.valueOf(loc[1]));
            a.toast(L(a, "Domov uložený.", "Home saved."));
            refresh(a);
        });
        card.addView(row);
        btn(a, card, L(a, "Skontrolovať teraz", "Check now"), false, v -> {
            String out = checkPresence(a, a.store, en(a));
            result = out;
            if (a.store.getBool("presence_scenes", false)) {
                if (out.contains("arrived") || out.contains("prišiel")) {
                    Power.applyScene(a, "chill");
                } else if (out.contains("left") || out.contains("odišiel")) {
                    Power.applyScene(a, "sentry");
                }
            }
            refresh(a);
        });
        a.content.addView(card);
    }

    /** One presence pass; also used by the proactive monitor. */
    public static String checkPresence(Context ctx, Store store,
                                       boolean en) {
        String ssid = Batch33Net.currentSsid(ctx);
        double dist = -1;
        try {
            double[] loc = Batch33Net.currentLocation(ctx);
            String lat = store.get("presence_home_lat", "");
            String lon = store.get("presence_home_lon", "");
            if (loc != null && !lat.isEmpty() && !lon.isEmpty()) {
                dist = Batch33.haversineMeters(loc[0], loc[1],
                        Double.parseDouble(lat), Double.parseDouble(lon));
            }
        } catch (Exception ignored) {}
        String prev = store.get("presence_state", "unknown");
        String state = Batch33.presenceState(prev, ssid,
                store.get("presence_home_ssids", ""), dist,
                store.getInt("presence_radius_m", 150));
        if ("arrived".equals(state)) store.put("presence_state", "home");
        else if ("left".equals(state)) store.put("presence_state", "away");
        else if ("home".equals(state) || "away".equals(state)) {
            store.put("presence_state", state);
        }
        store.putLong("presence_last_check", System.currentTimeMillis());
        switch (state) {
            case "arrived":
                return en ? "Welcome home — arrived (SSID " + ssid + ")."
                          : "Vitaj doma — prišiel si (Wi-Fi " + ssid + ").";
            case "left":
                return en ? "You left home."
                          : "Odišiel si z domu.";
            case "home":
                return en ? "At home (SSID " + ssid + ")."
                          : "Doma (Wi-Fi " + ssid + ").";
            case "away":
                return en ? "Away from home." : "Mimo domu.";
            default:
                return en ? "Presence unknown — set home Wi-Fi or "
                            + "location first."
                          : "Presence neviem — nastav domácu Wi-Fi "
                            + "alebo polohu domova.";
        }
    }

    // ---------------- browser / reservations ----------------

    private static void buildBrowser(MainActivity a) {
        LinearLayout card = a.card(L(a, "🌐 BROWSER · REZERVÁCIE",
                "🌐 BROWSER · RESERVATIONS"));
        card.addView(a.text(L(a,
                "Ako VISION v prehliadači: nájdem a pripravím rezerváciu, "
                + "posledný krok (odoslať/zaplatiť) vždy potvrdíš ty. "
                + "Pilot vie na stránke čítať a klikať s tvojím plánom.",
                "Like VISION in a browser: I find and prepare the "
                + "booking, the final step (submit/pay) is always yours. "
                + "Pilot can read and click with your approved plan."),
                13, MainActivity.MUTED, false));
        EditText query = a.input(L(a,
                "Čo rezervovať? napr. reštaurácia Bratislava piatok 19:00",
                "What to book? e.g. restaurant Bratislava Friday 19:00"));
        card.addView(query);
        LinearLayout row = a.row();
        btn(a, row, L(a, "🔎 Pripraviť rezerváciu", "🔎 Prepare booking"),
                true, v -> {
                    String q = query.getText().toString().trim();
                    if (q.isEmpty()) {
                        a.toast(L(a, "Napíš, čo rezervovať.",
                                "Type what to book."));
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    for (String step : Batch33.reservationSteps(q, en(a))) {
                        sb.append("• ").append(step).append('\n');
                    }
                    result = sb.toString().trim();
                    a.confirm(L(a, "Otvoriť vyhľadávanie?",
                                    "Open the search?"),
                            q + "\n\n" + result,
                            () -> openUrl(a, "https://www.google.com/search?q="
                                    + Uri.encode(q + " rezervácia booking")));
                    refresh(a);
                });
        btn(a, row, L(a, "🧭 Pilot plán", "🧭 Pilot plan"), false, v -> {
            String q = query.getText().toString().trim();
            if (q.isEmpty()) q = L(a, "rezervácia", "booking");
            AppControl.Plan plan = new AppControl.Plan(
                    L(a, "Browser rezervácia", "Browser booking"))
                    .add(AppControl.StepType.OPEN_APP, "chrome")
                    .add(AppControl.StepType.CLICK,
                            L(a, "Hľadať", "Search"));
            a.ui.post(() -> AppControlRunner.propose(a, plan, en(a), true));
        });
        card.addView(row);
        a.content.addView(card);
    }

    private static void openUrl(MainActivity a, String url) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            a.toast(L(a, "Prehliadač sa nepodarilo otvoriť.",
                    "Could not open the browser."));
        }
    }

    // ---------------- Discord ----------------

    private static void buildDiscord(MainActivity a) {
        LinearLayout card = a.card("💬 DISCORD DIGEST");
        card.addView(a.text(L(a,
                "Zhrnutie posledných správ z kanála a zmienky o tebe. "
                + "Bot token len v appke, šifrovaný. Bot musí byť na "
                + "serveri a vidieť kanál.",
                "Summary of recent channel messages and mentions of you. "
                + "Bot token only in the app, encrypted. The bot must be "
                + "on the server and see the channel."),
                13, MainActivity.MUTED, false));
        EditText token = a.input(L(a, "Bot token (neukáže sa znova)",
                "Bot token (never shown again)"));
        token.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(token);
        EditText channel = a.input(L(a, "ID kanála", "Channel ID"),
                a.store.get("discord_channel_id", ""));
        card.addView(channel);
        EditText userId = a.input(L(a, "Tvoje Discord ID (zmienky, voliteľné)",
                "Your Discord ID (mentions, optional)"),
                a.store.get("discord_user_id", ""));
        card.addView(userId);
        LinearLayout row = a.row();
        btn(a, row, L(a, "💾 Uložiť", "💾 Save"), true, v -> {
            String t = token.getText().toString().trim();
            // 8.10 D3: "Saved." only after the secret verifiably
            // stored (saveSecret does commit + read-back); on
            // failure keep the text so it can be retried.
            boolean ok = t.isEmpty()
                    || Net.saveSecret(a, "discord_key_enc", t);
            a.store.put("discord_channel_id",
                    channel.getText().toString().trim());
            a.store.put("discord_user_id",
                    userId.getText().toString().trim());
            if (ok) {
                token.setText("");
                a.toast(L(a, "Uložené.", "Saved."));
            } else {
                a.toast(L(a, "Token sa nepodarilo uložiť, skús znova.",
                        "Could not store the token, try again."));
            }
        });
        btn(a, row, "Digest", false, v -> runAsync(a, "Discord digest",
                () -> Batch33Net.discordDigest(a, a.store, en(a))));
        card.addView(row);
        a.content.addView(card);
    }

    // ---------------- OBS ----------------

    private static void buildObs(MainActivity a) {
        LinearLayout card = a.card(L(a, "🎥 OBS · STREAMING",
                "🎥 OBS · STREAMING"));
        card.addView(a.text(L(a,
                "OBS Studio cez obs-websocket (Tools → WebSocket Server "
                + "Settings, port 4455). Štart/stop streamu a nahrávania "
                + "vždy s potvrdením.",
                "OBS Studio via obs-websocket (Tools → WebSocket Server "
                + "Settings, port 4455). Stream/record start and stop "
                + "always confirm first."),
                13, MainActivity.MUTED, false));
        EditText host = a.input(L(a, "OBS adresa, napr. ws://192.168.1.10:4455",
                "OBS address, e.g. ws://192.168.1.10:4455"),
                a.store.get("obs_host", ""));
        card.addView(host);
        EditText pass = a.input(L(a, "OBS heslo (neukáže sa znova)",
                "OBS password (never shown again)"));
        pass.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(pass);
        LinearLayout row = a.row();
        btn(a, row, L(a, "💾 Uložiť", "💾 Save"), true, v -> {
            a.store.put("obs_host", host.getText().toString().trim());
            String p = pass.getText().toString();
            // 8.10 D3: verified save or an honest error (see Discord).
            boolean ok = p.isEmpty()
                    || Net.saveSecret(a, "obs_key_enc", p);
            if (ok) {
                pass.setText("");
                a.toast(L(a, "Uložené.", "Saved."));
            } else {
                a.toast(L(a, "Heslo sa nepodarilo uložiť, skús znova.",
                        "Could not store the password, try again."));
            }
        });
        btn(a, row, L(a, "Stav", "Status"), false, v -> runAsync(a, "OBS",
                () -> Batch33Net.obsCommand(a, a.store, "status", en(a))));
        card.addView(row);
        LinearLayout row2 = a.row();
        obsBtn(a, row2, "▶ Stream", "start_stream");
        obsBtn(a, row2, "⏹ Stream", "stop_stream");
        obsBtn(a, row2, "⏺ Rec", "start_record");
        obsBtn(a, row2, "⏹ Rec", "stop_record");
        card.addView(row2);
        EditText scene = a.input(L(a, "Názov scény", "Scene name"));
        card.addView(scene);
        btn(a, card, L(a, "Prepnúť scénu", "Switch scene"), false, v -> {
            String name = scene.getText().toString().trim();
            if (name.isEmpty()) return;
            a.confirm(L(a, "OBS scéna?", "OBS scene?"), name,
                    () -> runAsync(a, "OBS scéna",
                            () -> Batch33Net.obsCommand(a, a.store,
                                    "scene:" + name, en(a))));
        });
        a.content.addView(card);
    }

    private static void obsBtn(MainActivity a, LinearLayout row,
                               String label, String action) {
        Button b = a.button(label, false);
        b.setTextSize(12);
        b.setOnClickListener(v -> a.confirm("OBS", label + "?",
                () -> runAsync(a, "OBS " + action,
                        () -> Batch33Net.obsCommand(a, a.store, action,
                                en(a)))));
        a.addDockBtn(row, b, 1f);
    }

    // ---------------- MCP ----------------

    private static void buildMcp(MainActivity a) {
        LinearLayout card = a.card(L(a, "🧩 MCP NÁSTROJE",
                "🧩 MCP TOOLS"));
        card.addView(a.text(L(a,
                "Model Context Protocol: pripoj MCP server (Streamable "
                + "HTTP), pozri jeho nástroje a volaj ich s potvrdením. "
                + "Token len v appke, šifrovaný.",
                "Model Context Protocol: connect an MCP server "
                + "(Streamable HTTP), list its tools and call them with "
                + "confirmation. Token only in the app, encrypted."),
                13, MainActivity.MUTED, false));
        EditText url = a.input(L(a, "MCP URL, napr. https://…/mcp",
                "MCP URL, e.g. https://…/mcp"),
                a.store.get("mcp_url", ""));
        card.addView(url);
        EditText token = a.input(L(a, "Token (voliteľný, neukáže sa znova)",
                "Token (optional, never shown again)"));
        token.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(token);
        LinearLayout row = a.row();
        btn(a, row, L(a, "💾 Uložiť", "💾 Save"), true, v -> {
            a.store.put("mcp_url", url.getText().toString().trim());
            String t = token.getText().toString().trim();
            // 8.10 D3: verified save or an honest error (see Discord).
            boolean ok = t.isEmpty()
                    || Net.saveSecret(a, "mcp_key_enc", t);
            if (ok) {
                token.setText("");
                a.toast(L(a, "Uložené.", "Saved."));
            } else {
                a.toast(L(a, "Token sa nepodarilo uložiť, skús znova.",
                        "Could not store the token, try again."));
            }
        });
        btn(a, row, L(a, "Zoznam nástrojov", "List tools"), false,
                v -> runAsync(a, "MCP tools",
                        () -> Batch33Net.mcpTools(a, a.store, en(a))));
        card.addView(row);
        EditText tool = a.input(L(a, "Názov nástroja", "Tool name"));
        card.addView(tool);
        EditText args = a.input(L(a, "Argumenty JSON, napr. {}",
                "JSON arguments, e.g. {}"), "{}");
        card.addView(args);
        btn(a, card, L(a, "Zavolať nástroj", "Call tool"), false, v -> {
            String name = tool.getText().toString().trim();
            String json = args.getText().toString().trim();
            if (name.isEmpty()) return;
            a.confirm(L(a, "Zavolať MCP nástroj?", "Call MCP tool?"),
                    name + "\n" + json,
                    () -> runAsync(a, "MCP " + name,
                            () -> Batch33Net.mcpCall(a, a.store, name,
                                    json.isEmpty() ? "{}" : json, en(a))));
        });
        a.content.addView(card);
    }

    // ---------------- memory: TF-IDF + sync ----------------

    private static void buildMemory(MainActivity a) {
        LinearLayout card = a.card(L(a, "🧠 CEREBRO · VEKTOROVÁ PAMÄŤ + SYNC",
                "🧠 CEREBRO · VECTOR MEMORY + SYNC"));
        card.addView(a.text(L(a,
                "TF-IDF vektorové hľadanie v pamäti ako Cerebro v "
                + "VISION — nájde súvisiace fakty aj bez presných slov. "
                + "Sync: export/import pamäte medzi zariadeniami, "
                + "voliteľne šifrovaný heslom. Kľúče sa nikdy "
                + "neexportujú.",
                "TF-IDF vector search over memory like Cerebro in "
                + "VISION — finds related facts without exact words. "
                + "Sync: export/import memory across devices, optionally "
                + "passphrase-encrypted. Keys are never exported."),
                13, MainActivity.MUTED, false));
        EditText query = a.input(L(a, "Hľadať v pamäti…",
                "Search memory…"));
        card.addView(query);
        btn(a, card, L(a, "🔎 Vektorové hľadanie", "🔎 Vector search"),
                true, v -> {
                    String q = query.getText().toString().trim();
                    if (q.isEmpty()) return;
                    result = memorySearch(a, q);
                    refresh(a);
                });
        EditText pass = a.input(L(a, "Heslo syncu (voliteľné)",
                "Sync passphrase (optional)"));
        pass.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(pass);
        LinearLayout row = a.row();
        btn(a, row, L(a, "📤 Export sync", "📤 Export sync"), false, v -> {
            try {
                String data = exportSync(a,
                        pass.getText().toString());
                ClipboardManager cm = (ClipboardManager)
                        a.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText(
                            "ultron-sync", data));
                }
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, data);
                a.startActivity(Intent.createChooser(share,
                        L(a, "Sync pamäte", "Memory sync")));
                result = L(a, "Sync balíček skopírovaný a zdieľaný ("
                                + data.length() + " znakov).",
                        "Sync package copied and shared ("
                                + data.length() + " chars).");
            } catch (Exception e) {
                result = L(a, "Export zlyhal.", "Export failed.");
            }
            refresh(a);
        });
        card.addView(row);
        EditText importBox = a.input(L(a, "Vlož sync balíček na import…",
                "Paste a sync package to import…"));
        card.addView(importBox);
        btn(a, card, L(a, "📥 Import sync", "📥 Import sync"), false, v -> {
            String data = importBox.getText().toString().trim();
            if (data.isEmpty()) return;
            a.confirm(L(a, "Importovať pamäť?", "Import memory?"),
                    L(a, "Nové fakty sa pridajú, duplicity preskočím. "
                            + "Nič sa nemaže.",
                       "New facts are added, duplicates skipped. "
                            + "Nothing is deleted."),
                    () -> {
                        result = importSync(a, data,
                                pass.getText().toString());
                        refresh(a);
                    });
        });
        a.content.addView(card);
    }

    static String memorySearch(MainActivity a, String query) {
        List<Store.Fact> facts = a.store.facts();
        List<String> docs = new ArrayList<>();
        for (Store.Fact f : facts) docs.add(f.text);
        List<Integer> hits = Batch33.tfidfSearch(query, docs, 8);
        if (hits.isEmpty()) {
            return L(a, "V pamäti som nič súvisiace nenašiel.",
                    "Nothing related in memory.");
        }
        StringBuilder sb = new StringBuilder(L(a,
                "Súvisiace fakty (Cerebro TF-IDF):\n",
                "Related facts (Cerebro TF-IDF):\n"));
        for (int i : hits) {
            sb.append("• ").append(facts.get(i).text).append('\n');
        }
        return sb.toString().trim();
    }

    private static String exportSync(MainActivity a, String passphrase)
            throws Exception {
        JSONArray arr = new JSONArray();
        List<String> texts = new ArrayList<>();
        for (Store.Fact f : a.store.facts()) {
            arr.put(f.text);
            texts.add(f.text);
        }
        JSONObject env = new JSONObject();
        env.put("app", "Ultron");
        env.put("kind", "memory-sync");
        env.put("version", 1);
        env.put("created", System.currentTimeMillis());
        if (passphrase != null && !passphrase.isEmpty()) {
            String payload = encrypt(arr.toString(), passphrase);
            env.put("encrypted", true);
            env.put("payload", payload);
            env.put("checksum", Batch33.sha256Hex(payload));
        } else {
            env.put("encrypted", false);
            env.put("facts", arr);
            env.put("checksum",
                    Batch33.sha256Hex(String.join("\n", texts)));
        }
        return env.toString();
    }

    private static String importSync(MainActivity a, String data,
                                     String passphrase) {
        try {
            if (!Batch33.validSyncEnvelope(data)) {
                return L(a, "Toto nie je VISION sync balíček.",
                        "That is not an VISION sync package.");
            }
            JSONObject env = new JSONObject(data);
            JSONArray arr;
            if (env.optBoolean("encrypted", false)) {
                if (passphrase == null || passphrase.isEmpty()) {
                    return L(a, "Balíček je šifrovaný — zadaj heslo syncu.",
                            "Package is encrypted — enter the passphrase.");
                }
                arr = new JSONArray(decrypt(
                        env.optString("payload", ""), passphrase));
            } else {
                arr = env.optJSONArray("facts");
                if (arr == null) arr = new JSONArray();
            }
            List<String> existing = new ArrayList<>();
            for (Store.Fact f : a.store.facts()) existing.add(f.text);
            List<String> incoming = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                Object item = arr.opt(i);
                String t = item instanceof JSONObject
                        ? ((JSONObject) item).optString("text", "")
                        : String.valueOf(item == null ? "" : item);
                if (!t.trim().isEmpty()) incoming.add(t.trim());
            }
            List<String> merged = Batch33.mergeFacts(existing, incoming);
            int added = 0;
            for (String t : merged) {
                boolean known = false;
                for (String e : existing) {
                    if (Batch33.fold(e).equals(Batch33.fold(t))) {
                        known = true;
                        break;
                    }
                }
                if (!known) {
                    a.store.addFact(t, "sync");
                    added++;
                }
            }
            BatchUi.logActivity(a, "Memory sync",
                    "import +" + added, "hotové");
            return L(a, "Sync hotový: pridaných " + added
                            + " faktov, duplicity preskočené.",
                    "Sync done: added " + added
                            + " facts, duplicates skipped.");
        } catch (Exception e) {
            return L(a, "Import zlyhal — skontroluj balíček a heslo.",
                    "Import failed — check the package and passphrase.");
        }
    }

    private static SecretKeySpec syncKey(String passphrase, byte[] salt)
            throws Exception {
        PBEKeySpec spec = new PBEKeySpec(passphrase.toCharArray(), salt,
                120_000, 256);
        byte[] key = SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();
        return new SecretKeySpec(key, "AES");
    }

    private static String encrypt(String plain, String passphrase)
            throws Exception {
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        SecureRandom rnd = new SecureRandom();
        rnd.nextBytes(salt);
        rnd.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, syncKey(passphrase, salt),
                new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[salt.length + iv.length + ct.length];
        System.arraycopy(salt, 0, all, 0, salt.length);
        System.arraycopy(iv, 0, all, salt.length, iv.length);
        System.arraycopy(ct, 0, all, salt.length + iv.length, ct.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private static String decrypt(String encoded, String passphrase)
            throws Exception {
        byte[] all = Base64.decode(encoded, Base64.NO_WRAP);
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        System.arraycopy(all, 0, salt, 0, 16);
        System.arraycopy(all, 16, iv, 0, 12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, syncKey(passphrase, salt),
                new GCMParameterSpec(128, iv));
        byte[] pt = c.doFinal(all, 28, all.length - 28);
        return new String(pt, StandardCharsets.UTF_8);
    }

    // ---------------- PC windows ----------------

    private static void buildPcWindows(MainActivity a) {
        LinearLayout card = a.card(L(a, "🪟 PC OKNÁ",
                "🪟 PC WINDOWS"));
        card.addView(a.text(L(a,
                "Ako Mark LVIII window_control: zoznam okien na PC, "
                + "focus, minimalizovať, maximalizovať, zavrieť s "
                + "potvrdením. Cez PC agenta v lokálnej sieti.",
                "Like Mark LVIII window_control: list PC windows, "
                + "focus, minimize, maximize, close with confirmation. "
                + "Via the PC agent on the LAN."),
                13, MainActivity.MUTED, false));
        btn(a, card, L(a, "Otvoriť PC párovanie a okná",
                "Open PC pairing and windows"), true,
                v -> a.showScreen("pc"));
        btn(a, card, L(a, "Zoznam okien", "List windows"), false,
                v -> runAsync(a, "PC okná",
                        () -> PcLink.windowList(a, a.store, en(a)).text));
        a.content.addView(card);
    }

    // ---------------- audio devices + voice ----------------

    private static void buildAudioVoice(MainActivity a) {
        LinearLayout card = a.card(L(a, "🎧 AUDIO ZARIADENIA · HLAS",
                "🎧 AUDIO DEVICES · VOICE"));
        card.addView(a.text(audioDevicesText(a), 13,
                MainActivity.MUTED, false));
        switchRow(a, card, L(a,
                "Full-duplex: preruš ma hlasom, kým hovorím",
                "Full-duplex: interrupt me by voice while I speak"),
                "barge_in", false);
        card.addView(a.text(L(a,
                "Keď hovorím, počúvam zároveň; tvoj hlas ma zastaví, "
                + "vlastnú ozvenu ignorujem. Na hlučnom mieste môže "
                + "zastaviť aj TV — preto predvolene vypnuté.",
                "While speaking I also listen; your voice stops me, "
                + "my own echo is ignored. TV may stop me in noise — "
                + "off by default."),
                12, MainActivity.MUTED, false));
        LinearLayout row = a.row();
        btn(a, row, L(a, "🎙 Preferovaný mikrofón",
                "🎙 Preferred microphone"), false, v -> {
            List<String> names = deviceNames(a, true);
            String pick = Batch33.pickAudioDevice(names,
                    a.store.get("audio_mic_pref", ""));
            a.store.put("audio_mic_pref", pick);
            result = L(a, "Mikrofón: ", "Microphone: ") + pick
                    + L(a, "\nPoznámka: rozpoznávanie reči si zariadenie "
                            + "vyberá systém; preferencia platí pre "
                            + "wake word a nahrávanie.",
                       "\nNote: speech recognition device is chosen by "
                            + "the system; preference applies to wake "
                            + "word and recording.");
            refresh(a);
        });
        btn(a, row, L(a, "🔊 Preferovaný výstup",
                "🔊 Preferred output"), false, v -> {
            List<String> names = deviceNames(a, false);
            String pick = Batch33.pickAudioDevice(names,
                    a.store.get("audio_out_pref", ""));
            a.store.put("audio_out_pref", pick);
            applyOutputDevice(a, pick);
            result = L(a, "Výstup: ", "Output: ") + pick;
            refresh(a);
        });
        card.addView(row);
        a.content.addView(card);
    }

    private static List<String> deviceNames(MainActivity a, boolean input) {
        List<String> names = new ArrayList<>();
        try {
            AudioManager am = (AudioManager)
                    a.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return names;
            AudioDeviceInfo[] devs = am.getDevices(input
                    ? AudioManager.GET_DEVICES_INPUTS
                    : AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : devs) {
                CharSequence n = d.getProductName();
                names.add((n == null ? "?" : n.toString())
                        + " (" + deviceType(d.getType()) + ")");
            }
        } catch (Exception ignored) {}
        return names;
    }

    private static String deviceType(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "mic";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "speaker";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "BT SCO";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "BT A2DP";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "wired";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: return "wired";
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "USB";
            case AudioDeviceInfo.TYPE_USB_HEADSET: return "USB";
            default: return "type " + type;
        }
    }

    private static String audioDevicesText(MainActivity a) {
        StringBuilder sb = new StringBuilder();
        sb.append(L(a, "Mikrofóny: ", "Microphones: "))
                .append(String.join(", ", deviceNames(a, true)))
                .append("\n")
                .append(L(a, "Výstupy: ", "Outputs: "))
                .append(String.join(", ", deviceNames(a, false)));
        String mic = a.store.get("audio_mic_pref", "");
        String out = a.store.get("audio_out_pref", "");
        if (!mic.isEmpty()) {
            sb.append("\n").append(L(a, "Preferovaný mikrofón: ",
                    "Preferred microphone: ")).append(mic);
        }
        if (!out.isEmpty()) {
            sb.append("\n").append(L(a, "Preferovaný výstup: ",
                    "Preferred output: ")).append(out);
        }
        return sb.toString();
    }

    private static void applyOutputDevice(MainActivity a, String pick) {
        if (Build.VERSION.SDK_INT < 31 || pick == null) return;
        try {
            AudioManager am = (AudioManager)
                    a.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                CharSequence n = d.getProductName();
                String label = (n == null ? "?" : n.toString())
                        + " (" + deviceType(d.getType()) + ")";
                if (label.equals(pick)) {
                    am.setCommunicationDevice(d);
                    return;
                }
            }
        } catch (Exception ignored) {}
    }

    // ---------------- session continuity ----------------

    public static void saveSession(MainActivity a) {
        try {
            String[] fields = {
                    a.currentScreen,
                    a.lastAnswer == null ? "" : a.lastAnswer,
                    a.voiceConversation ? "1" : "0",
                    String.valueOf(System.currentTimeMillis()),
                    "clean",
            };
            a.store.put("session_33", Batch33.encodeSession(fields));
        } catch (Exception ignored) {}
    }

    public static void onAppStart(MainActivity a) {
        try {
            String saved = a.store.get("session_33", "");
            boolean crashed = a.store.getBool("session_running", false);
            a.store.putBool("session_running", true);
            if (saved.isEmpty()) return;
            List<String> f = Batch33.decodeSession(saved);
            if (f.size() < 4) return;
            long at = 0;
            try { at = Long.parseLong(f.get(3)); } catch (Exception ignored) {}
            long age = System.currentTimeMillis() - at;
            boolean hasPending = !f.get(1).isEmpty();
            if (!Batch33.shouldRestoreSession(age, crashed, hasPending)) {
                return;
            }
            if (!f.get(1).isEmpty()) a.lastAnswer = f.get(1);
            a.voiceConversation = "1".equals(f.get(2));
            String note = L(a,
                    crashed
                            ? "Reláciu som obnovil po páde — pokračujeme "
                                    + "tam, kde sme skončili."
                            : "Reláciu som obnovil — pokračujeme tam, "
                                    + "kde sme skončili.",
                    crashed
                            ? "Session restored after a crash — continuing "
                                    + "where we left off."
                            : "Session restored — continuing where we "
                                    + "left off.");
            a.addAssistantMessage(note, false);
            BatchUi.logActivity(a, "Session continuity",
                    crashed ? "after crash" : "restore", "hotové");
        } catch (Exception ignored) {}
    }

    // ================= commands =================

    public static boolean handleCommand(MainActivity a, String raw) {
        if (raw == null) return false;
        String action = Batch33.parseCommand(raw);
        if (action == null) return false;
        boolean en = en(a);
        switch (action) {
            case "presence":
                a.reply(checkPresence(a, a.store, en));
                return true;
            case "discord":
                a.reply(L(a, "Pozerám Discord digest…",
                        "Checking the Discord digest…"));
                new Thread(() -> {
                    String out = Batch33Net.discordDigest(a, a.store, en);
                    a.ui.post(() -> a.reply(out));
                }).start();
                return true;
            case "obs":
                a.showScreen("batch33");
                a.reply(L(a, "OBS streaming je v Batch 3.3 — stav, "
                                + "stream, nahrávanie aj scény.",
                        "OBS streaming is in Batch 3.3 — status, "
                                + "stream, recording and scenes."));
                return true;
            case "mcp":
                a.showScreen("batch33");
                a.reply(L(a, "MCP nástroje sú v Batch 3.3.",
                        "MCP tools are in Batch 3.3."));
                return true;
            case "browser":
                a.showScreen("batch33");
                a.reply(L(a, "Browser rezervácie sú v Batch 3.3 — "
                                + "pripravím, posledný krok potvrdíš ty.",
                        "Browser reservations are in Batch 3.3 — I "
                                + "prepare, you confirm the final step."));
                return true;
            case "memory_search": {
                String q = raw.replaceFirst(
                        "(?iu)^(hľadaj v pamäti|hladaj v pamati|"
                                + "search memory|pamäť hľadaj|pamat hladaj)"
                                + "\\s*:?\\s*", "").trim();
                a.reply(q.isEmpty()
                        ? L(a, "Čo mám v pamäti hľadať?",
                                "What should I search in memory?")
                        : memorySearch(a, q));
                return true;
            }
            case "sync_export": case "sync_import":
                a.showScreen("batch33");
                a.reply(L(a, "Sync pamäte je v Batch 3.3, sekcia Cerebro.",
                        "Memory sync is in Batch 3.3, Cerebro section."));
                return true;
            case "pc_windows":
                a.reply(L(a, "Pozerám okná na PC…",
                        "Checking PC windows…"));
                new Thread(() -> {
                    String out = PcLink.windowList(a, a.store, en).text;
                    a.ui.post(() -> a.reply(out));
                }).start();
                return true;
            case "audio_devices":
                a.showScreen("batch33");
                a.reply(audioDevicesText(a));
                return true;
            case "barge_in": {
                boolean on = !a.store.getBool("barge_in", false);
                a.store.putBool("barge_in", on);
                a.reply(on
                        ? L(a, "Full-duplex zapnutý — preruš ma hlasom, "
                                        + "kedykoľvek hovorím.",
                                "Full-duplex on — interrupt me by voice "
                                        + "any time I speak.")
                        : L(a, "Full-duplex vypnutý.",
                                "Full-duplex off."));
                return true;
            }
            default:
                return false;
        }
    }
}
