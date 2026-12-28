package sk.vision.assistant;

import android.app.AlertDialog;
import android.content.Intent;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;

import org.json.JSONArray;
import org.json.JSONObject;

/** 3.1 quick wins from the deeper Jarvis research: Genesis smart
 *  scenes, Chronos basics, plugin/macro packages without code and
 *  Face Lock basics (PIN + Voice ID). Safe by design: scenes only
 *  flip phone modes and, when connected, a named Home Assistant
 *  scene entity; plugin packages are data (macro steps), never code. */
public final class Power {
    private Power() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) { return en(a) ? en : sk; }

    // ---------------- Genesis smart scenes ----------------
    public static void applyScene(MainActivity a, String scene) {
        String mode = "blackout".equals(scene) ? "chill" : scene;
        a.applyMode(mode, false);
        switch (scene) {
            case "gaming":
                a.store.putBool("night_mode", false);
                a.store.putInt("app_brightness", 100);
                break;
            case "chill":
                a.store.putBool("night_mode", true);
                a.store.putInt("app_brightness", 55);
                break;
            case "sentry":
                a.store.putBool("night_mode", false);
                a.store.putInt("app_brightness", 80);
                break;
            case "blackout":
                a.store.putBool("night_mode", true);
                a.store.putInt("app_brightness", 18);
                break;
        }
        a.applyAppBrightness();
        a.store.put("active_scene", scene);
        a.store.log("hotové", "Scéna: " + scene);
        boolean ha = ConnectorTools.connected(a, "homeassistant");
        if (ha) {
            Ext.bg(() -> {
                String out;
                try {
                    out = ConnectorApi.haSwitch(a, a.store,
                            "scene." + scene, true, en(a));
                } catch (Exception e) {
                    out = L(a, "Home Assistant scéna scene." + scene
                            + " sa nenašla — telefónna scéna beží.",
                            "Home Assistant scene scene." + scene
                            + " not found — phone scene is on.");
                }
                final String text = out;
                a.ui.post(() -> a.reply(sceneText(a, scene) + "\n" + text));
            });
        } else {
            a.reply(sceneText(a, scene) + L(a,
                    " Home Assistant nie je pripojený, beží telefónna scéna.",
                    " Home Assistant is not connected, phone scene is on."));
        }
        if ("hud".equals(a.currentScreen)) a.showScreen("hud");
    }

    private static String sceneText(MainActivity a, String scene) {
        switch (scene) {
            case "gaming": return L(a, "🎮 Gaming scéna aktívna.",
                    "🎮 Gaming scene active.");
            case "chill": return L(a, "🎬 Chill scéna aktívna.",
                    "🎬 Chill scene active.");
            case "sentry": return L(a, "🛡 Sentry scéna aktívna.",
                    "🛡 Sentry scene active.");
            default: return L(a, "🌑 Blackout scéna aktívna.",
                    "🌑 Blackout scene active.");
        }
    }

    // ---------------- Chronos basics ----------------
    /** Long-session fatigue + gaming overdrive suggestion. Returns a
     *  suggestion or "" — never forces anything. */
    public static String chronosCheck(MainActivity a) {
        long now = System.currentTimeMillis();
        long start = a.store.getLong("chronos_session_start", 0);
        if (start == 0 || now - start > 12L * 3600_000L) {
            a.store.putLong("chronos_session_start", now);
            start = now;
        }
        long mins = (now - start) / 60_000L;
        String mode = a.store.mode();
        if ("gaming".equals(mode) && a.batteryFraction() >= 0
                && a.batteryFraction() < 0.25f) {
            return L(a, "Chronos: gaming režim a batéria pod 25 % — "
                    + "navrhujem nabíjačku alebo Chill scénu.",
                    "Chronos: gaming mode and battery under 25% — "
                    + "charger or Chill scene suggested.");
        }
        if (mins >= 90) {
            long last = a.store.getLong("chronos_last_tip", 0);
            if (now - last > 30L * 60_000L) {
                a.store.putLong("chronos_last_tip", now);
                return L(a, "Chronos: si tu už " + mins + " minút. "
                        + "Navrhujem krátku prestávku, vodu a pohľad "
                        + "z okna — únava znižuje presnosť.",
                        "Chronos: you have been here " + mins
                        + " minutes. A short break, water and looking "
                        + "out of the window are suggested.");
            }
        }
        return "";
    }

    public static String chronosStatus(MainActivity a) {
        long start = a.store.getLong("chronos_session_start", 0);
        long mins = start == 0 ? 0
                : (System.currentTimeMillis() - start) / 60_000L;
        String tip = chronosCheck(a);
        return L(a, "Chronos: relácia " + mins + " min, režim "
                + a.store.mode() + ", scéna "
                + a.store.get("active_scene", "—") + ".",
                "Chronos: session " + mins + " min, mode "
                + a.store.mode() + ", scene "
                + a.store.get("active_scene", "—") + ".")
                + (tip.isEmpty() ? "" : "\n" + tip);
    }

    // ---------------- plugin / macro packages (data, no code) ----------------
    public static String exportPackage(MainActivity a) {
        try {
            JSONObject o = new JSONObject();
            o.put("app", "UltronPlugin");
            o.put("version", 1);
            o.put("macros", a.store.jsonArray("macros"));
            o.put("custom_routines", a.store.jsonArray("custom_routines"));
            o.put("topic_watches", a.store.jsonArray("topic_watches"));
            return o.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    /** Imports a plugin package. Only macro/routine/topic data is
     *  accepted, steps are plain Ultron commands, secrets and code
     *  are rejected by construction. Returns count or -1. */
    public static int importPackage(MainActivity a, String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!"UltronPlugin".equals(o.optString("app"))) return -1;
            int added = 0;
            String[] keys = {"macros", "custom_routines", "topic_watches"};
            for (String key : keys) {
                JSONArray incoming = o.optJSONArray(key);
                if (incoming == null) continue;
                JSONArray current = a.store.jsonArray(key);
                for (int i = 0; i < incoming.length() && added < 200; i++) {
                    JSONObject item = incoming.optJSONObject(i);
                    if (item == null) continue;
                    String s = item.toString().toLowerCase();
                    if (s.contains("_enc") || s.contains("pin_hash")
                            || s.contains("api_key") || s.contains("token")) {
                        continue;
                    }
                    current.put(item);
                    added++;
                }
                a.store.putJsonArray(key, current);
            }
            a.store.log("hotové", "Plugin balíček importovaný: " + added);
            return added;
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------------- HUD card ----------------
    public static void addHudCard(MainActivity a) {
        LinearLayout c = a.card(L(a, "SCÉNY · CHRONOS · PLUGINY",
                "SCENES · CHRONOS · PLUGINS"));
        LinearLayout r = a.row();
        String[][] scenes = {{"gaming", "🎮 Gaming"}, {"chill", "🎬 Chill"},
                {"sentry", "🛡 Sentry"}, {"blackout", "🌑 Blackout"}};
        for (String[] s : scenes) {
            Button b = a.button(s[1],
                    s[0].equals(a.store.get("active_scene", "")));
            b.setTextSize(12);
            b.setOnClickListener(v -> applyScene(a, s[0]));
            r.addView(b);
        }
        c.addView(r);
        c.addView(a.text(chronosStatus(a), 13, MainActivity.MUTED, false));
        LinearLayout r2 = a.row();
        Button export = a.button(L(a, "Export pluginov", "Export plugins"), false);
        export.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "VISION plugin balíček");
            i.putExtra(Intent.EXTRA_TEXT, exportPackage(a));
            try {
                a.startActivity(Intent.createChooser(i,
                        L(a, "Zdieľať plugin balíček", "Share plugin package")));
            } catch (Exception e) {
                a.toast(L(a, "Zdieľanie zlyhalo.", "Sharing failed."));
            }
        });
        r2.addView(export);
        Button imp = a.button(L(a, "Import pluginov", "Import plugins"), false);
        imp.setOnClickListener(v -> {
            EditText in = a.input(L(a, "Vlož JSON balíčka",
                    "Paste package JSON"));
            in.setMinLines(4);
            new AlertDialog.Builder(a)
                    .setTitle(L(a, "Import plugin balíčka (bez kódu)",
                            "Import plugin package (no code)"))
                    .setView(in)
                    .setPositiveButton(L(a, "Importovať", "Import"), (d, w) -> {
                        int n = importPackage(a, in.getText().toString());
                        a.reply(n < 0
                                ? L(a, "Balíček sa nepodarilo importovať — "
                                        + "skontroluj JSON.",
                                        "Package import failed — check the JSON.")
                                : L(a, "Importované položky: " + n
                                        + ". Protokoly nájdeš v karte Protokoly.",
                                        "Imported items: " + n
                                        + ". Protocols are in the Protocols card."));
                        a.showScreen("hud");
                    })
                    .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                    .show();
        });
        r2.addView(imp);
        c.addView(r2);
        a.content.addView(c);
    }

    // ---------------- Face Lock basics ----------------
    public static void addFaceLockToggle(MainActivity a, LinearLayout parent) {
        Switch sw = new Switch(a);
        sw.setText(L(a, "Face Lock: odomknutie hlasom (Voice ID) + PIN",
                "Face Lock: unlock by voice (Voice ID) + PIN"));
        sw.setTextColor(MainActivity.TEXT);
        sw.setChecked(a.store.getBool("face_lock_on", false));
        sw.setOnCheckedChangeListener((b, checked) -> {
            a.store.putBool("face_lock_on", checked);
            if (checked && !a.store.contains("pin_hash")) {
                a.toast(L(a, "Najprv nastav PIN — Face Lock ho potrebuje "
                        + "ako zálohu.", "Set a PIN first — Face Lock "
                        + "needs it as fallback."));
            } else if (checked && !VoiceId.enrolled(a)) {
                a.toast(L(a, "Zapíš si hlas v Proaktivite → Voice ID.",
                        "Enroll your voice in Proactivity → Voice ID."));
            } else {
                a.toast(checked ? L(a, "Face Lock zapnutý.", "Face Lock on.")
                        : L(a, "Face Lock vypnutý.", "Face Lock off."));
            }
        });
        parent.addView(sw);
    }
}
