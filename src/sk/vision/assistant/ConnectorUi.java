package sk.vision.assistant;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Color;
import android.net.Uri;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

/** Centrum prepojení screen (v2.2): one card per connector with
 *  status, setup, test and disconnect. Secrets are typed here by
 *  Používateľ himself and stored encrypted; they never leave the phone
 *  except to the service they belong to. */
public final class ConnectorUi {
    private ConnectorUi() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    public static void build(MainActivity a) {
        LinearLayout head = a.card(L(a, "CENTRUM PREPOJENÍ",
                "CONNECTIONS CENTRE"));
        head.addView(a.text(L(a,
                "Pripoj služby a VISION ich nástroje automaticky pridá AI "
                + "mozgu aj offline príkazom. Kľúče a tokeny vkladáš len "
                + "sem do appky, ukladajú sa šifrovane v telefóne a nikdy "
                + "sa neposielajú do chatu ani do exportu. Odosielanie, "
                + "prepínanie zariadení a klikanie v iných appkách vždy "
                + "čaká na tvoje potvrdenie.",
                "Connect services and VISION adds their tools to the AI "
                + "brain and offline commands automatically. Keys and "
                + "tokens are entered only here, stored encrypted on the "
                + "phone, never sent to chat or exports. Sending, device "
                + "switching and clicking in other apps always wait for "
                + "your confirmation."),
                13, MainActivity.MUTED, false));
        a.content.addView(head);
        resumePendingGoogle(a);

        for (Connectors.Conn c : Connectors.ALL) {
            a.content.addView(connectorCard(a, c));
        }
    }

    private static LinearLayout connectorCard(MainActivity a,
                                              Connectors.Conn c) {
        boolean connected = ConnectorTools.connected(a, c.key);
        boolean enabled = a.store.getBool("connector_" + c.key, true);
        String err = a.store.get("conn_err_" + c.key, "");
        LinearLayout card = a.card(c.icon + "  " + c.title.toUpperCase(
                Locale.ROOT));
        String status;
        int statusColor;
        if (!enabled) {
            status = L(a, "○ Vypnuté", "○ Switched off");
            statusColor = MainActivity.MUTED;
        } else if (connected && err.isEmpty()) {
            status = L(a, "● Pripojené", "● Connected");
            statusColor = Color.rgb(90, 230, 140);
        } else if (connected) {
            status = L(a, "● Pripojené, posledná chyba: ",
                    "● Connected, last error: ") + err;
            statusColor = Color.rgb(255, 190, 90);
        } else if ("google".equals(c.key)
                && GoogleOAuthService.hasPending(a.store)) {
            status = L(a, "◐ Prihlásenie čaká na dokončenie — ťukni Test",
                    "◐ Sign-in waiting to finish — tap Test");
            statusColor = Color.rgb(255, 190, 90);
        } else if (!err.isEmpty()) {
            status = L(a, "○ Nepripojené — chyba: ", "○ Not connected — error: ")
                    + err;
            statusColor = Color.rgb(255, 120, 120);
        } else {
            status = L(a, "○ Nepripojené", "○ Not connected");
            statusColor = MainActivity.MUTED;
        }
        String extra = statusExtra(a, c.key);
        if (!extra.isEmpty()) status += " · " + extra;
        card.addView(a.text(status, 14, statusColor, true));
        card.addView(a.text(c.desc, 13, MainActivity.TEXT, false));
        card.addView(a.text(L(a, "Treba: ", "Needs: ") + c.needs,
                12, MainActivity.MUTED, false));
        if (c.tools.length > 0) {
            StringBuilder sb = new StringBuilder(
                    L(a, "Nástroje pre AI: ", "AI tools: "));
            for (int i = 0; i < c.tools.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(c.tools[i]);
                if (Connectors.isSensitive(c.tools[i])) {
                    sb.append(L(a, " (potvrdenie)", " (confirmation)"));
                }
            }
            card.addView(a.text(sb.toString(), 12,
                    MainActivity.MUTED, false));
        }
        long tested = a.store.getLong("conn_test_" + c.key, 0);
        if (tested > 0) {
            card.addView(a.text(L(a, "Posledný test: ", "Last test: ")
                    + new SimpleDateFormat("dd.MM. HH:mm",
                            Locale.forLanguageTag("sk"))
                            .format(new Date(tested)),
                    12, MainActivity.MUTED, false));
        }

        Switch sw = new Switch(a);
        sw.setText(L(a, "Používať toto prepojenie",
                "Use this connection"));
        sw.setTextColor(MainActivity.TEXT);
        sw.setChecked(enabled);
        sw.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool("connector_" + c.key, checked);
            a.store.log("hotové", "Konektor " + c.key
                    + (checked ? " zapnutý." : " vypnutý."));
            a.showScreen("prepojenia");
        });
        card.addView(sw);

        LinearLayout row = a.row();
        Button setup = a.button(connected
                ? L(a, "Nastaviť", "Configure")
                : L(a, "Pripojiť", "Connect"), true);
        setup.setOnClickListener(v -> setup(a, c.key));
        row.addView(setup);
        Button test = a.button("Test", false);
        test.setOnClickListener(v -> runTest(a, c));
        row.addView(test);
        if (connected && disconnectable(c.key)) {
            Button off = a.button(L(a, "Odpojiť", "Disconnect"), false);
            off.setOnClickListener(v -> a.confirm(
                    L(a, "Odpojiť ", "Disconnect ") + c.title + "?",
                    L(a, "Tokeny a kľúče tohto prepojenia sa z telefónu "
                            + "vymažú. Znova sa pripojíš kedykoľvek.",
                            "Tokens and keys for this connection will be "
                            + "deleted from the phone. You can reconnect "
                            + "any time."),
                    () -> {
                        disconnect(a, c.key);
                        a.store.log("hotové", "Konektor odpojený: " + c.key);
                        a.showScreen("prepojenia");
                    }));
            row.addView(off);
        }
        card.addView(row);
        addExtraButtons(a, card, c.key);
        return card;
    }

    private static String statusExtra(MainActivity a, String key) {
        switch (key) {
            case "google": return a.store.get("google_email", "");
            case "github": return a.store.get("github_login", "");
            case "homeassistant": return a.store.get("ha_url", "");
            case "telegram":
                return a.store.get("telegram_chat_id", "").isEmpty() ? ""
                        : "chat " + a.store.get("telegram_chat_id", "");
            case "offline":
                return a.offlineReady()
                        ? a.offlineSpec().title : "";
            case "wakeword":
                return WakeService.running
                        ? L(a, "počúva", "listening")
                        : WakeWord.isReady(a)
                                ? L(a, "model pripravený", "model ready")
                                : L(a, "model chýba", "model missing");
            case "pc":
                return a.store.get("pc_host", "");
            case "tv":
                return a.store.get("tv_host", "");
            case "wol":
                return a.store.get("wol_mac", "");
            case "discord":
                return a.store.get("discord_channel_id", "").isEmpty()
                        ? "" : "kanál " + a.store.get("discord_channel_id", "");
            case "obs":
                return a.store.get("obs_host", "");
            case "mcp":
                return a.store.get("mcp_url", "");
            case "transcribe":
                return (Transcribe.modelReady(a, Transcribe.TINY) || Transcribe.modelReady(a, Transcribe.BASE))
                        ? L(a, "model pripravený", "model ready")
                        : L(a, "model chýba", "model missing");
            default: return "";
        }
    }

    private static boolean disconnectable(String key) {
        return !key.equals("phone") && !key.equals("web")
                && !key.equals("notifications") && !key.equals("appcontrol")
                && !key.equals("wakeword") && !key.equals("eyes")
                && !key.equals("transcribe");
    }

    static void disconnect(MainActivity a, String key) {
        for (String k : Connectors.secretKeys(key)) {
            Net.clearSecret(a, k);
        }
        switch (key) {
            case "google":
                a.store.remove("google_email");
                a.store.remove("google_exp");
                break;
            case "spotify": a.store.remove("spotify_exp"); break;
            case "pc": a.store.remove("pc_host"); break;
            case "github": a.store.remove("github_login"); break;
            case "tv":
                a.store.remove("tv_host");
                a.store.remove("tv_port");
                break;
            case "wol":
                a.store.remove("wol_mac");
                a.store.remove("wol_broadcast");
                break;
            case "discord":
                a.store.remove("discord_channel_id");
                a.store.remove("discord_user_id");
                break;
            case "obs": a.store.remove("obs_host"); break;
            case "mcp": a.store.remove("mcp_url"); break;
            case "offline":
                OfflineBrain.deleteModel(a, a.offlineSpec());
                break;
            default: break;
        }
        a.store.put("conn_err_" + key, "");
    }

    private static void runTest(MainActivity a, Connectors.Conn c) {
        a.toast(L(a, "Testujem ", "Testing ") + c.title + "…");
        new Thread(() -> {
            String result = ConnectorTools.test(a, c.key, en(a));
            a.ui.post(() -> {
                new AlertDialog.Builder(a)
                        .setTitle(c.icon + " " + c.title + " — test")
                        .setMessage(result)
                        .setPositiveButton("OK", null)
                        .show();
                a.store.log(result.contains("zlyhal")
                        || result.contains("failed") ? "zlyhalo" : "hotové",
                        "Test konektora " + c.key);
                a.showScreen("prepojenia");
            });
        }).start();
    }

    private static void addExtraButtons(MainActivity a, LinearLayout card,
                                        String key) {
        LinearLayout row = a.row();
        switch (key) {
            case "google": {
                Button guide = a.button(L(a, "Návod na Client ID",
                        "Client ID guide"), false);
                guide.setOnClickListener(v -> googleGuide(a));
                row.addView(guide);
                break;
            }
            case "spotify": {
                Button guide = a.button(L(a, "Návod na Client ID",
                        "Client ID guide"), false);
                guide.setOnClickListener(v -> spotifyGuide(a));
                row.addView(guide);
                break;
            }
            case "notifications": {
                Button open = a.button(L(a, "Systémové nastavenie",
                        "System setting"), false);
                open.setOnClickListener(v -> {
                    try {
                        a.startActivity(new Intent(
                                "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                    } catch (Exception e) {
                        a.toast(L(a, "Nastavenie sa nepodarilo otvoriť.",
                                "Could not open the setting."));
                    }
                });
                row.addView(open);
                Button filter = a.button(L(a, "Filtrovať appky",
                        "Filter apps"), false);
                filter.setOnClickListener(v -> notifFilter(a));
                row.addView(filter);
                break;
            }
            case "transcribe": {
                Button open = a.button(L(a, "Otvoriť prepis",
                        "Open transcription"), true);
                open.setOnClickListener(v -> a.showScreen("prepis"));
                row.addView(open);
                break;
            }
            case "pc": {
                Button open = a.button(L(a, "Otvoriť PC párovanie",
                        "Open PC pairing"), true);
                open.setOnClickListener(v -> a.showScreen("pc"));
                row.addView(open);
                break;
            }
            case "discord": case "obs": case "mcp": {
                Button open = a.button(L(a, "Nastaviť v Batch 3.3",
                        "Configure in Batch 3.3"), true);
                open.setOnClickListener(v -> a.showScreen("batch33"));
                row.addView(open);
                break;
            }
            case "wakeword": {
                Button open = a.button(L(a, "Nastavenia wake wordu",
                        "Wake word settings"), true);
                open.setOnClickListener(v -> a.showScreen("wakeword"));
                row.addView(open);
                Button testBtn = a.button(L(a, "Test wake slova",
                        "Wake word test"), false);
                testBtn.setOnClickListener(v -> a.showScreen("wakeword"));
                row.addView(testBtn);
                card.addView(a.text(L(a,
                        "Súkromie: počúva sa len wake slovo offline "
                        + "v telefóne, nahrávky sa neukladajú ani "
                        + "neposielajú. Trvalá notifikácia má tlačidlá "
                        + "Pozastaviť/Vypnúť. Na Xiaomi zapni Autostart "
                        + "a batériu Bez obmedzení — návod je v "
                        + "nastaveniach wake wordu.",
                        "Privacy: only the wake word is listened for, "
                        + "offline on the phone; nothing is recorded or "
                        + "sent. The persistent notification has "
                        + "Pause/Turn off buttons. On Xiaomi enable "
                        + "Autostart and unrestricted battery — guide "
                        + "is in wake word settings."),
                        12, MainActivity.MUTED, false));
                break;
            }
            case "appcontrol": {
                Button open = a.button(L(a, "Systémové nastavenie",
                        "System setting"), false);
                open.setOnClickListener(v -> {
                    try {
                        a.startActivity(new Intent(
                                Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Exception e) {
                        a.toast(L(a, "Nastavenie sa nepodarilo otvoriť.",
                                "Could not open the setting."));
                    }
                });
                row.addView(open);
                Button read = a.button(L(a, "Prečítať obrazovku",
                        "Read screen"), false);
                read.setOnClickListener(v -> a.runCommand(
                        "precitaj obrazovku", false));
                row.addView(read);
                Button allow = a.button(L(a, "Povolené appky",
                        "Allowed apps"), false);
                allow.setOnClickListener(v -> appControlAllowlist(a));
                row.addView(allow);
                Button examples = a.button(L(a, "Príklady úloh",
                        "Example tasks"), false);
                examples.setOnClickListener(v -> appControlExamples(a));
                row.addView(examples);
                Button logBtn = a.button(L(a, "Log akcií",
                        "Action log"), false);
                logBtn.setOnClickListener(v -> appControlLog(a));
                row.addView(logBtn);
                // Pilot+ (2.7): visible cursor/capsule, system
                // assistant, per-app memory panel.
                LinearLayout pilotRow = a.row();
                Button cursorBtn = a.button(L(a, "Pilot kurzor",
                        "Pilot cursor"), false);
                cursorBtn.setOnClickListener(v -> pilotOverlayGuide(a));
                pilotRow.addView(cursorBtn);
                Button assistBtn = a.button(L(a, "Systémový asistent",
                        "System assistant"), false);
                assistBtn.setOnClickListener(v -> pilotAssistantGuide(a));
                pilotRow.addView(assistBtn);
                Button memBtn = a.button(L(a, "Pamäť appiek",
                        "App memory"), false);
                memBtn.setOnClickListener(v -> pilotMemoryPanel(a));
                pilotRow.addView(memBtn);
                card.addView(pilotRow);
                card.addView(a.text(pilotStatusLine(a), 12,
                        MainActivity.MUTED, false));
                card.addView(a.text(L(a,
                        "Ako zapnúť: Nastavenia telefónu → Prístupnosť → "
                        + "Nainštalované appky → VISION ovládanie appiek → "
                        + "Zapnúť a potvrdiť. Na Xiaomi potom ešte "
                        + "Nastavenia → Aplikácie → VISION → Autostart "
                        + "zapnúť a Batéria → Bez obmedzení, inak môže "
                        + "systém službu na pozadí zabiť.\n"
                        + "Pravidlá: ovládam len povolené appky (predvolene "
                        + "tvoje sk.vision.* + systémové nastavenia, ďalšie "
                        + "pridáš tlačidlom Povolené appky). Bankové, "
                        + "platobné a heslové appky aj obrazovky vždy "
                        + "odmietnem, heslá nikdy nečítam ani nepíšem. "
                        + "Plán ukážem pred vykonaním, citlivé kroky "
                        + "(odoslať/zaplatiť/vymazať/inštalovať) sú v pláne "
                        + "označené a čakajú na tvoje potvrdenie. Počas "
                        + "úlohy svieti plávajúce STOP, zastavíš ma aj "
                        + "hlasom „stop“ alebo ťuknutím na tvár. Každú "
                        + "akciu zapisujem do logu.\n"
                        + "Limity úprimne: niektoré appky obrazovku chránia "
                        + "(banky, heslá, FLAG_SECURE) — tam nič neprečítam "
                        + "a zastavím. Hry a videá často nemajú čitateľné "
                        + "prvky. Xiaomi môže službu obmedziť na pozadí.",
                        "How to enable: phone Settings → Accessibility → "
                        + "Installed apps → VISION app control → turn on "
                        + "and confirm. On Xiaomi also Settings → Apps → "
                        + "VISION → Autostart on and Battery → No "
                        + "restrictions, otherwise the system may kill the "
                        + "service in background.\n"
                        + "Rules: I control only allowed apps (default your "
                        + "sk.vision.* + system settings; add more with the "
                        + "Allowed apps button). Bank, payment and password "
                        + "apps and screens are always refused; I never read "
                        + "or type passwords. I show the plan before running; "
                        + "sensitive steps (send/pay/delete/install) are "
                        + "marked and wait for your confirmation. A floating "
                        + "STOP shows during tasks; voice \u201cstop\u201d or "
                        + "tapping the face also stops me. Every action is "
                        + "logged.\n"
                        + "Honest limits: some apps protect their screen "
                        + "(banks, passwords, FLAG_SECURE) — I read nothing "
                        + "there and stop. Games and videos often have no "
                        + "readable elements. Xiaomi may restrict the "
                        + "service in background."),
                        12, MainActivity.MUTED, false));
                break;
            }
            case "phone": {
                Button perms = a.button(L(a, "Povolenia",
                        "Permissions"), false);
                perms.setOnClickListener(v -> a.showScreen("nastavenia"));
                row.addView(perms);
                break;
            }
            case "gemini": case "openai": case "nvidia": case "offline":
            case "openrouter": case "claude": case "custom": {
                Button open = a.button(L(a, "AI a kľúče",
                        "AI and keys"), false);
                open.setOnClickListener(v -> a.showScreen("ai"));
                row.addView(open);
                break;
            }
            default: break;
        }
        if (row.getChildCount() > 0) card.addView(row);
    }


    // ---------------- app control (2.3) ----------------
    private static void appControlAllowlist(MainActivity a) {
        String current = a.store.get("access_allowlist", "");
        EditText input = a.input(L(a,
                "Balíky oddelené čiarkou, napr. com.google.android.youtube",
                "Packages separated by commas, e.g. com.google.android.youtube"),
                current);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(a.text(L(a,
                "Predvolene smiem ovládať tvoje sk.vision.* appky a "
                + "systémové nastavenia. Sem pridaj ďalšie appky podľa "
                + "názvu balíka. Bankové/platobné/heslové appky odmietnem "
                + "vždy, aj keby tu boli. Rýchle pridanie:",
                "By default I may control your sk.vision.* apps and system "
                + "settings. Add more apps here by package name. Bank/"
                + "payment/password apps are always refused, even if "
                + "listed. Quick add:"), 13, MainActivity.TEXT, false));
        String[][] quick = {
            {"YouTube", "com.google.android.youtube"},
            {"Chrome", "com.android.chrome"},
            {"WhatsApp", "com.whatsapp"},
            {"Telegram", "org.telegram.messenger"},
            {"Spotify", "com.spotify.music"},
            {"Gmail", "com.google.android.gm"},
            {"Twitch", "tv.twitch.android.app"},
            {"Kick", "com.kick.mobile"},
        };
        for (String[] q : quick) {
            Button b = a.button("+ " + q[0], false);
            b.setOnClickListener(v -> {
                String cur = input.getText().toString().trim();
                if (!cur.contains(q[1])) {
                    input.setText(cur.isEmpty() ? q[1] : cur + "," + q[1]);
                }
            });
            box.addView(b);
        }
        box.addView(input);
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Povolené appky", "Allowed apps"))
                .setView(box)
                .setPositiveButton(L(a, "Uložiť", "Save"), (d, w) -> {
                    a.store.put("access_allowlist",
                            input.getText().toString().trim());
                    a.toast(L(a, "Zoznam povolených appiek uložený.",
                            "Allowed apps list saved."));
                    a.showScreen("prepojenia");
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    private static void appControlExamples(MainActivity a) {
        String[] titles = {
            L(a, "YouTube: vyhľadať mačky", "YouTube: search cats"),
            L(a, "Hacker Appka: otvoriť Štít", "Hacker Appka: open Štít"),
            L(a, "Nastavenia Wi-Fi", "Wi-Fi settings"),
            L(a, "Prečítať aktuálnu obrazovku", "Read current screen"),
        };
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Príklady úloh (plán najprv uvidíš)",
                        "Example tasks (you see the plan first)"))
                .setItems(titles, (d, which) -> {
                    boolean en = en(a);
                    switch (which) {
                        case 0:
                            AppControlRunner.propose(a,
                                    AppControl.templatePlan(
                                            "otvor youtube a vyhladaj macky"),
                                    en, true);
                            break;
                        case 1:
                            AppControlRunner.propose(a,
                                    AppControl.templatePlan(
                                            "v hacker appke otvor stit"),
                                    en, true);
                            break;
                        case 2:
                            AppControlRunner.propose(a,
                                    AppControl.templatePlan(
                                            "otvor nastavenia wifi"),
                                    en, true);
                            break;
                        default:
                            a.runCommand("precitaj obrazovku", false);
                            break;
                    }
                })
                .setNegativeButton(L(a, "Zavrieť", "Close"), null)
                .show();
    }

    private static void appControlLog(MainActivity a) {
        String log = a.store.get("access_log", "");
        if (log.isEmpty()) {
            log = L(a, "Zatiaľ žiadne akcie ovládania appiek.",
                    "No app-control actions yet.");
        }
        final String text = log;
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Log akcií ovládania", "App control action log"))
                .setMessage(text.length() > 4000
                        ? text.substring(text.length() - 4000) : text)
                .setPositiveButton(L(a, "Kopírovať", "Copy"), (d, w) -> {
                    ClipboardManager cm = (ClipboardManager)
                            a.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText(
                                "VISION ovládanie log", text));
                    }
                    a.toast(L(a, "Log skopírovaný.", "Log copied."));
                })
                .setNegativeButton(L(a, "Zavrieť", "Close"), null)
                .show();
    }

    // ---------------- Pilot+ (2.7) ----------------
    private static String pilotStatusLine(MainActivity a) {
        boolean overlay = PilotOverlay.canShow(a);
        boolean assistant = false;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm =
                        (android.app.role.RoleManager) a.getSystemService(
                                Context.ROLE_SERVICE);
                assistant = rm != null && rm.isRoleHeld(
                        android.app.role.RoleManager.ROLE_ASSISTANT);
            }
        } catch (Exception ignored) {}
        return L(a,
                "Pilot+ stav: kurzor a kapsula "
                        + (overlay ? "zapnuté (overlay povolené)"
                                   : "bez overlay povolenia — notifikácia + STOP")
                        + "; systémový asistent "
                        + (assistant ? "je VISION" : "nie je VISION")
                        + ". Každý krok overujem znova prečítaním "
                        + "obrazovky; pri zlyhaní skúsim iný postup "
                        + "(max 2×), potom sa opýtam namiesto hádania.",
                "Pilot+ status: cursor and capsule "
                        + (overlay ? "on (overlay allowed)"
                                   : "no overlay permission — notification + STOP")
                        + "; system assistant "
                        + (assistant ? "is VISION" : "is not VISION")
                        + ". I verify every step by re-reading the "
                        + "screen; on failure I try a different approach "
                        + "(max 2×), then ask instead of guessing.");
    }

    private static void pilotOverlayGuide(MainActivity a) {
        boolean allowed = PilotOverlay.canShow(a);
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Pilot kurzor a kapsula",
                        "Pilot cursor and capsule"))
                .setMessage(L(a,
                        (allowed
                            ? "Overlay je povolené. Počas úlohy uvidíš "
                              + "kurzor, ktorý sa presunie na cieľ pred "
                              + "klikom, ripple pri kliku a kapsulu "
                              + "s krokom a STOP tlačidlom. Po úlohe "
                              + "všetko zmizne.\n\n"
                            : "Overlay ešte nie je povolené. Bez neho "
                              + "Pilot ukazuje notifikáciu a plávajúce "
                              + "STOP. Pre viditeľný kurzor a kapsulu "
                              + "povoľ „Zobrazovať nad inými appkami“ "
                              + "pre VISION v systémovom nastavení.\n\n")
                        + "Kurzor sa zobrazuje len počas úlohy, ktorú "
                        + "si schválil. Žiadne skryté akcie.",
                        (allowed
                            ? "Overlay is allowed. During a task you "
                              + "will see a cursor move to the target "
                              + "before the click, a ripple on click "
                              + "and a capsule with the step and STOP. "
                              + "Everything disappears after the task.\n\n"
                            : "Overlay is not allowed yet. Without it "
                              + "Pilot shows a notification and the "
                              + "floating STOP. For the visible cursor "
                              + "and capsule, allow „Display over other "
                              + "apps“ for VISION in system settings.\n\n")
                        + "The cursor shows only during a task you "
                        + "approved. No hidden actions."))
                .setPositiveButton(L(a, "Otvoriť nastavenie",
                        "Open setting"), (d, w) -> {
                    try {
                        a.startActivity(new Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + a.getPackageName())));
                    } catch (Exception e) {
                        a.toast(L(a, "Nastavenie sa nepodarilo otvoriť.",
                                "Could not open the setting."));
                    }
                })
                .setNegativeButton(L(a, "Zavrieť", "Close"), null)
                .show();
    }

    private static void pilotAssistantGuide(MainActivity a) {
        new AlertDialog.Builder(a)
                .setTitle(L(a, "VISION ako systémový asistent",
                        "VISION as system assistant"))
                .setMessage(L(a,
                        "Keď vyberieš VISION ako asistenta telefónu, "
                        + "dlhé podržanie / gesto asistenta otvorí VISION "
                        + "a začne počúvať namiesto Gemini.\n\n"
                        + "Úprimne: funkcie iných appiek (AppFunctions) "
                        + "vie volať len systémový asistent na Androide "
                        + "16+, preto appky ovládam ďalej cez "
                        + "Accessibility Pilot s tvojím potvrdením. "
                        + "Na Xiaomi môže systém voľbu asistenta "
                        + "obmedziť — vtedy zostáva wake word a "
                        + "rýchla dlaždica.",
                        "When you pick VISION as the phone assistant, "
                        + "long-press / assist gesture opens VISION "
                        + "listening instead of Gemini.\n\n"
                        + "Honestly: other apps' functions "
                        + "(AppFunctions) can only be called by the "
                        + "system assistant on Android 16+, so I keep "
                        + "controlling apps via the Accessibility "
                        + "Pilot with your confirmation. Xiaomi may "
                        + "restrict the assistant choice — then wake "
                        + "word and the quick tile remain."))
                .setPositiveButton(L(a, "Vybrať asistenta",
                        "Choose assistant"), (d, w) -> {
                    try {
                        if (android.os.Build.VERSION.SDK_INT >= 29) {
                            android.app.role.RoleManager rm =
                                    (android.app.role.RoleManager)
                                            a.getSystemService(
                                                    Context.ROLE_SERVICE);
                            if (rm != null && rm.isRoleAvailable(
                                    android.app.role.RoleManager
                                            .ROLE_ASSISTANT)
                                    && !rm.isRoleHeld(
                                            android.app.role.RoleManager
                                                    .ROLE_ASSISTANT)) {
                                a.startActivity(rm.createRequestRoleIntent(
                                        android.app.role.RoleManager
                                                .ROLE_ASSISTANT));
                                return;
                            }
                        }
                        a.startActivity(new Intent(
                                Settings.ACTION_VOICE_INPUT_SETTINGS));
                    } catch (Exception e) {
                        a.toast(L(a,
                                "Voľbu asistenta sa nepodarilo otvoriť.",
                                "Could not open assistant choice."));
                    }
                })
                .setNegativeButton(L(a, "Zavrieť", "Close"), null)
                .show();
    }

    private static void pilotMemoryPanel(MainActivity a) {
        boolean en = en(a);
        String summary = PilotCore.appsSummary(
                a.store.get("pilot_apps", ""), en);
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Pilot pamäť appiek",
                        "Pilot app memory"))
                .setMessage(summary)
                .setPositiveButton(L(a, "Kopírovať export",
                        "Copy export"), (d, w) -> {
                    ClipboardManager cm = (ClipboardManager)
                            a.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText(
                                "VISION Pilot pamäť",
                                PilotCore.exportApps(
                                        a.store.get("pilot_apps", ""), en)));
                    }
                    a.toast(L(a, "Export skopírovaný (bez tajomstiev).",
                            "Export copied (no secrets)."));
                })
                .setNeutralButton(L(a, "Vymazať pamäť",
                        "Delete memory"), (d, w) -> a.confirm(
                        L(a, "Vymazať Pilot pamäť appiek?",
                                "Delete Pilot app memory?"),
                        L(a, "Zabudnem tlačidlá a cesty appiek. "
                                + "Ostatné dáta zostanú.",
                                "I will forget app buttons and paths. "
                                + "Other data stays."),
                        () -> {
                            a.store.put("pilot_apps", "");
                            a.toast(L(a, "Pilot pamäť vymazaná.",
                                    "Pilot memory deleted."));
                            a.showScreen("prepojenia");
                        }))
                .setNegativeButton(L(a, "Zavrieť", "Close"), null)
                .show();
    }

    // ---------------- setup dialogs ----------------
    private static EditText secretInput(MainActivity a, String hint) {
        EditText e = a.input(hint, "");
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private static void setup(MainActivity a, String key) {
        switch (key) {
            case "phone": case "web":
                new AlertDialog.Builder(a)
                        .setTitle(Connectors.byKey(key).title)
                        .setMessage(L(a,
                                "Toto prepojenie nepotrebuje kľúč. Stačí "
                                + "povoliť kalendár/kontakty v Nastavenia "
                                + "→ Povolenia a zdieľať text do VISION "
                                + "z iných appiek cez tlačidlo Zdieľať.",
                                "This connection needs no key. Allow "
                                + "calendar/contacts in Settings → "
                                + "Permissions and share text into VISION "
                                + "from other apps."))
                        .setPositiveButton("OK", null)
                        .show();
                break;
            case "google": googleSetup(a); break;
            case "spotify": spotifySetup(a); break;
            case "youtube":
                secretDialog(a, key, L(a, "YouTube Data API kľúč",
                        "YouTube Data API key"),
                        L(a, "Kľúč vytvoríš v Google Cloud Console → "
                                + "APIs & Services → Credentials → API key "
                                + "a zapneš YouTube Data API v3.",
                                "Create the key in Google Cloud Console → "
                                + "APIs & Services → Credentials → API key "
                                + "and enable YouTube Data API v3."),
                        "youtube_key_enc");
                break;
            case "github":
                secretDialog(a, key, L(a, "GitHub osobný token",
                        "GitHub personal token"),
                        L(a, "GitHub → Settings → Developer settings → "
                                + "Personal access tokens. Stačí čítanie "
                                + "repozitárov a issues.",
                                "GitHub → Settings → Developer settings → "
                                + "Personal access tokens. Read access to "
                                + "repositories and issues is enough."),
                        "github_key_enc");
                break;
            case "homeassistant": haSetup(a); break;
            case "telegram": telegramSetup(a); break;
            case "notion":
                secretDialog(a, key, L(a, "Notion integration token",
                        "Notion integration token"),
                        L(a, "Notion → Settings → My integrations → "
                                + "New integration, skopíruj Internal "
                                + "Integration Secret. Potom v Notion "
                                + "zdieľaj stránky/databázy s touto "
                                + "integráciou, inak ich neuvidím. "
                                + "Token vkladáš len sem do appky.",
                                "Notion → Settings → My integrations "
                                + "→ New integration, copy the Internal "
                                + "Integration Secret, then share the "
                                + "pages/databases with that "
                                + "integration. Enter the token only "
                                + "here in the app."),
                        "notion_key_enc");
                break;
            case "todoist":
                secretDialog(a, key, L(a, "Todoist API token",
                        "Todoist API token"),
                        L(a, "Todoist → Settings → Integrations → "
                                + "Developer → API token. Token "
                                + "vkladáš len sem do appky, ukladá sa "
                                + "šifrovane.",
                                "Todoist → Settings → Integrations → "
                                + "Developer → API token. Enter it "
                                + "only here; it is stored encrypted."),
                        "todoist_key_enc");
                break;
            case "tv": tvSetup(a); break;
            case "wol": wolSetup(a); break;
            case "wakeword":
                a.showScreen("wakeword");
                break;
            case "notifications": case "appcontrol":
                new AlertDialog.Builder(a)
                        .setTitle(Connectors.byKey(key).title)
                        .setMessage(L(a,
                                "Zapína sa len v systémových nastaveniach "
                                + "tlačidlom na karte. VISION si to sám "
                                + "zapnúť nevie — a tak to má byť.",
                                "Enabled only in system settings via the "
                                + "card button. VISION cannot switch it on "
                                + "by itself — as it should be."))
                        .setPositiveButton("OK", null)
                        .show();
                break;
            default:
                a.showScreen("nastavenia");
                break;
        }
    }

    private static void secretDialog(MainActivity a, String key,
                                     String title, String help,
                                     String secretKey) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(help, 13, MainActivity.MUTED, false));
        EditText input = secretInput(a, a.store.contains(secretKey)
                ? L(a, "Nový kľúč/token (prázdne = ponechať)",
                        "New key/token (empty = keep)")
                : L(a, "Kľúč/token", "Key/token"));
        box.addView(input);
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(L(a, "Uložiť šifrovane", "Save encrypted"),
                        (d, w) -> {
                            String v = input.getText().toString().trim();
                            if (!v.isEmpty()) {
                                boolean ok = Net.saveSecret(a, secretKey, v);
                                a.toast(ok ? L(a, "Uložené šifrovane.",
                                                "Saved encrypted.")
                                        : L(a, "Uloženie zlyhalo.",
                                                "Saving failed."));
                                a.store.log(ok ? "hotové" : "zlyhalo",
                                        "Kľúč konektora " + key + " uložený.");
                            }
                            a.showScreen("prepojenia");
                        })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    private static void haSetup(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(L(a,
                "URL tvojho Home Assistant (napr. http://192.168.1.10:8123 "
                + "alebo https://… ) a long-lived token z HA profilu "
                + "(Security → Long-lived access tokens). Pozor: http "
                + "v lokálnej sieti Android môže blokovať, https je istejšie.",
                "Your Home Assistant URL and a long-lived token from your "
                + "HA profile (Security → Long-lived access tokens). "
                + "Note: plain http on LAN may be blocked by Android; "
                + "https is safer."),
                13, MainActivity.MUTED, false));
        EditText url = a.input("URL", a.store.get("ha_url", ""));
        EditText token = secretInput(a, L(a, "Long-lived token",
                "Long-lived token"));
        box.addView(url);
        box.addView(token);
        new AlertDialog.Builder(a)
                .setTitle("Home Assistant")
                .setView(box)
                .setPositiveButton(L(a, "Uložiť", "Save"), (d, w) -> {
                    a.store.put("ha_url", url.getText().toString().trim());
                    String t = token.getText().toString().trim();
                    // 8.10 D3: no success claim unless the token
                    // verifiably stored (saveSecret = commit +
                    // read-back).
                    boolean ok = t.isEmpty()
                            || Net.saveSecret(a, "ha_key_enc", t);
                    if (ok) {
                        a.store.log("hotové", "Home Assistant nastavený.");
                    } else {
                        a.store.log("zlyhalo",
                                "HA token sa nepodarilo uložiť.");
                        a.toast(L(a, "Token sa nepodarilo uložiť, "
                                        + "skús znova.",
                                "Could not store the token, try again."));
                    }
                    a.showScreen("prepojenia");
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    private static void telegramSetup(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(L(a,
                "Bot token od @BotFather a tvoje chat ID (zistíš napr. "
                + "cez @userinfobot, alebo napíš botovi a pozri "
                + "getUpdates). Správy posielam len tebe a len s "
                + "potvrdením.",
                "Bot token from @BotFather and your chat ID. Messages "
                + "go only to you and only with confirmation."),
                13, MainActivity.MUTED, false));
        EditText token = secretInput(a, "Bot token");
        EditText chat = a.input("Chat ID",
                a.store.get("telegram_chat_id", ""));
        box.addView(token);
        box.addView(chat);
        new AlertDialog.Builder(a)
                .setTitle("Telegram bot")
                .setView(box)
                .setPositiveButton(L(a, "Uložiť", "Save"), (d, w) -> {
                    String t = token.getText().toString().trim();
                    // 8.10 D3: verified save or an honest error.
                    boolean ok = t.isEmpty()
                            || Net.saveSecret(a, "telegram_key_enc", t);
                    a.store.put("telegram_chat_id",
                            chat.getText().toString().trim());
                    if (ok) {
                        a.store.log("hotové", "Telegram bot nastavený.");
                    } else {
                        a.store.log("zlyhalo",
                                "Telegram token sa nepodarilo uložiť.");
                        a.toast(L(a, "Token sa nepodarilo uložiť, "
                                        + "skús znova.",
                                "Could not store the token, try again."));
                    }
                    a.showScreen("prepojenia");
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    /** 3.2 TV: host (+ optional port) on the LAN, no secret. */
    private static void tvSetup(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(L(a,
                "IP adresa TV v rovnakej Wi-Fi (napr. 192.168.1.50). "
                + "Port nechaj prázdny, ak nevieš — použije sa "
                + "predvolený pre sieťové ovládanie. Závisí od "
                + "značky/modelu, každá TV to nemusí podporovať. "
                + "Tlačidlá posielam len s tvojím potvrdením.",
                "TV IP on the same Wi-Fi (e.g. 192.168.1.50). Leave "
                + "the port empty unless you know it. Depends on "
                + "brand/model; keys are sent only with your "
                + "confirmation."),
                13, MainActivity.MUTED, false));
        EditText host = a.input(L(a, "IP / host TV", "TV IP / host"),
                a.store.get("tv_host", ""));
        EditText port = a.input(L(a, "Port (voliteľné)",
                "Port (optional)"), a.store.get("tv_port", ""));
        box.addView(host);
        box.addView(port);
        new AlertDialog.Builder(a)
                .setTitle(L(a, "TV (lokálna sieť)", "TV (local network)"))
                .setView(box)
                .setPositiveButton(L(a, "Uložiť", "Save"), (d, w) -> {
                    a.store.put("tv_host",
                            host.getText().toString().trim());
                    a.store.put("tv_port",
                            port.getText().toString().trim());
                    a.store.log("hotové", "TV nastavená (host uložený).");
                    a.showScreen("prepojenia");
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    /** 3.2 Wake-on-LAN: PC MAC (+ optional broadcast address). */
    private static void wolSetup(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(L(a,
                "MAC adresa PC (napr. AA:BB:CC:DD:EE:FF) a voliteľne "
                + "broadcast adresa siete (predvolene "
                + "255.255.255.255). PC musí mať Wake-on-LAN zapnuté "
                + "v BIOSe a sieťovej karte.",
                "PC MAC address (e.g. AA:BB:CC:DD:EE:FF) and "
                + "optionally the LAN broadcast address (default "
                + "255.255.255.255). Enable Wake-on-LAN in the PC "
                + "BIOS/NIC first."),
                13, MainActivity.MUTED, false));
        EditText mac = a.input("MAC", a.store.get("wol_mac", ""));
        EditText bcast = a.input(L(a, "Broadcast (voliteľné)",
                "Broadcast (optional)"),
                a.store.get("wol_broadcast", ""));
        box.addView(mac);
        box.addView(bcast);
        new AlertDialog.Builder(a)
                .setTitle("Wake-on-LAN")
                .setView(box)
                .setPositiveButton(L(a, "Uložiť", "Save"), (d, w) -> {
                    a.store.put("wol_mac",
                            mac.getText().toString().trim());
                    a.store.put("wol_broadcast",
                            bcast.getText().toString().trim());
                    a.store.log("hotové", "Wake-on-LAN nastavené.");
                    a.showScreen("prepojenia");
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    private static void notifFilter(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(L(a,
                "Balíky appiek, ktorých notifikácie nemám ukladať, "
                + "oddelené čiarkou (napr. com.android.systemui).",
                "App packages whose notifications I should not store, "
                + "comma separated."),
                13, MainActivity.MUTED, false));
        EditText input = a.input("com.example.app, …",
                a.store.get("notif_blocked", ""));
        box.addView(input);
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Filter notifikácií",
                        "Notification filter"))
                .setView(box)
                .setPositiveButton(L(a, "Uložiť", "Save"), (d, w) -> {
                    a.store.put("notif_blocked",
                            input.getText().toString().trim());
                    a.toast(L(a, "Filter uložený.", "Filter saved."));
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    // ---------------- Google OAuth ----------------
    private static void googleSetup(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(L(a,
                "Bez vlastného Client ID Google pripojenie nejde — free "
                + "účet stačí, predplatné netreba. Návod je na karte. "
                + "Client ID a secret vlož sem, potom ťukni Prihlásiť.",
                "Without your own Client ID Google cannot connect — a "
                + "free account is enough, no subscription. The guide "
                + "is on the card. Paste Client ID and secret here, "
                + "then tap Sign in."),
                13, MainActivity.MUTED, false));
        EditText clientId = a.input("Client ID",
                a.store.get("google_client_id", ""));
        EditText secret = secretInput(a, a.store.contains("google_secret_key_enc")
                ? L(a, "Client secret (prázdne = ponechať)",
                        "Client secret (empty = keep)")
                : "Client secret");
        box.addView(clientId);
        box.addView(secret);
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Google pripojenie", "Google connection"))
                .setView(box)
                .setPositiveButton(L(a, "Uložiť a prihlásiť",
                        "Save and sign in"), (d, w) -> {
                    a.store.put("google_client_id",
                            clientId.getText().toString().trim());
                    String s = secret.getText().toString().trim();
                    // 8.10 D3: a failed secret save must not flow
                    // into sign-in as if it had succeeded.
                    boolean ok = s.isEmpty()
                            || Net.saveSecret(a, "google_secret_key_enc", s);
                    if (!ok) {
                        a.toast(L(a, "Client secret sa nepodarilo "
                                        + "uložiť, skús znova.",
                                "Could not store the client secret, "
                                        + "try again."));
                        return;
                    }
                    startGoogleAuth(a);
                })
                .setNeutralButton(L(a, "Len uložiť", "Save only"), (d, w) -> {
                    a.store.put("google_client_id",
                            clientId.getText().toString().trim());
                    String s = secret.getText().toString().trim();
                    boolean ok = s.isEmpty()
                            || Net.saveSecret(a, "google_secret_key_enc", s);
                    if (!ok) {
                        a.toast(L(a, "Client secret sa nepodarilo "
                                        + "uložiť, skús znova.",
                                "Could not store the client secret, "
                                        + "try again."));
                    }
                    a.showScreen("prepojenia");
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    /** Loopback OAuth runs in GoogleOAuthService (foreground), so
     *  Xiaomi cannot kill the exchange while Používateľ is in the browser. */
    private static void startGoogleAuth(MainActivity a) {
        String clientId = a.store.get("google_client_id", "");
        if (clientId.isEmpty()) {
            a.toast(L(a, "Najprv vlož Client ID.", "Enter Client ID first."));
            return;
        }
        a.store.putSync("google_oauth_status", "waiting");
        a.toast(L(a, "Otváram Google prihlásenie…",
                "Opening Google sign-in…"));
        GoogleOAuthService.start(a, false);
    }

    /** After returning to the app: finish a pending code exchange and
     *  surface the result once, refreshing the card. */
    static void resumePendingGoogle(MainActivity a) {
        if (GoogleOAuthService.hasPending(a.store)
                && !GoogleOAuthService.running) {
            GoogleOAuthService.start(a, true);
            a.ui.postDelayed(() -> {
                if ("prepojenia".equals(a.currentScreen)) {
                    a.showScreen("prepojenia");
                }
            }, 4000);
        }
        String st = a.store.get("google_oauth_status", "");
        if ("done".equals(st) || "error".equals(st)) {
            a.store.putSync("google_oauth_status", "");
            String err = a.store.get("conn_err_google", "");
            a.ui.post(() -> a.toast("done".equals(st)
                    ? L(a, "Google pripojený", "Google connected")
                    : L(a, "Google prihlásenie zlyhalo: ",
                            "Google sign-in failed: ") + err));
        }
    }

    static String signingSha1(MainActivity a) {
        try {
            PackageInfo info = a.getPackageManager().getPackageInfo(
                    a.getPackageName(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            Signature[] sigs = info.signingInfo.getApkContentsSigners();
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < digest.length; i++) {
                if (i > 0) sb.append(':');
                sb.append(String.format(Locale.ROOT, "%02X", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "?";
        }
    }

    private static void googleGuide(MainActivity a) {
        String sha1 = signingSha1(a);
        String sk = "GOOGLE CLIENT ID — NÁVOD (zadarmo, ~10 minút)\n\n"
                + "1. Otvor console.cloud.google.com a vytvor nový projekt "
                + "(napr. VISION).\n"
                + "2. APIs & Services → Library: zapni Gmail API, Google "
                + "Calendar API, Google Drive API a Google Tasks API.\n"
                + "3. APIs & Services → OAuth consent screen: typ External, "
                + "vyplň názov VISION a svoj e-mail. Pridaj seba ako "
                + "Test user (citlivé scope Gmailu v testovacom režime "
                + "fungujú len pre testovacích používateľov — to si ty).\n"
                + "4. APIs & Services → Credentials → Create credentials → "
                + "OAuth client ID → Application type: Desktop app. "
                + "Názov: VISION.\n"
                + "5. Skopíruj Client ID a Client secret sem do appky "
                + "(karta Google → Pripojiť) a ťukni Uložiť a prihlásiť. "
                + "Otvorí sa Google prihlásenie v prehliadači; po "
                + "schválení sa vrátiš do VISION.\n\n"
                + "Identita appky (ak by Google pýtal Android klienta):\n"
                + "Package: sk.vision.assistant\n"
                + "SHA-1 odtlačok podpisu:\n" + sha1 + "\n\n"
                + "Úprimne: bez vlastného Client ID to nejde, lebo Google "
                + "musí vedieť, komu dáva prístup k tvojmu účtu. Free "
                + "účet stačí, predplatné netreba. Tokeny zostávajú "
                + "šifrované v telefóne; odpojenie ich vymaže.";
        String enText = "GOOGLE CLIENT ID — GUIDE (free, ~10 minutes)\n\n"
                + "1. Open console.cloud.google.com and create a project "
                + "(e.g. VISION).\n"
                + "2. APIs & Services → Library: enable Gmail API, Google "
                + "Calendar API, Google Drive API, Google Tasks API.\n"
                + "3. OAuth consent screen: External, app name VISION, add "
                + "yourself as a Test user (sensitive Gmail scopes work "
                + "for test users in testing mode — that is you).\n"
                + "4. Credentials → Create credentials → OAuth client ID "
                + "→ Desktop app. Name: VISION.\n"
                + "5. Paste Client ID and Client secret into the app "
                + "(Google card → Connect) and tap Save and sign in.\n\n"
                + "App identity (if Google asks for an Android client):\n"
                + "Package: sk.vision.assistant\nSHA-1 fingerprint:\n" + sha1
                + "\n\nHonestly: without your own Client ID it cannot "
                + "work, because Google must know who gets access to "
                + "your account. A free account is enough.";
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Návod na Google Client ID",
                        "Google Client ID guide"))
                .setMessage(en(a) ? enText : sk)
                .setPositiveButton("OK", null)
                .setNeutralButton(L(a, "Kopírovať SHA-1", "Copy SHA-1"),
                        (d, w) -> copy(a, sha1))
                .show();
    }

    // ---------------- Spotify OAuth ----------------
    private static void spotifySetup(MainActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), 0);
        box.addView(a.text(L(a,
                "Client ID z developer.spotify.com (návod na karte). "
                + "Ovládanie prehrávania môže vyžadovať Spotify Premium.",
                "Client ID from developer.spotify.com (guide on the "
                + "card). Playback control may require Spotify Premium."),
                13, MainActivity.MUTED, false));
        EditText clientId = a.input("Client ID",
                a.store.get("spotify_client_id", ""));
        box.addView(clientId);
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Spotify pripojenie", "Spotify connection"))
                .setView(box)
                .setPositiveButton(L(a, "Uložiť a prihlásiť",
                        "Save and sign in"), (d, w) -> {
                    a.store.put("spotify_client_id",
                            clientId.getText().toString().trim());
                    startSpotifyAuth(a);
                })
                .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                .show();
    }

    private static void startSpotifyAuth(MainActivity a) {
        String clientId = a.store.get("spotify_client_id", "");
        if (clientId.isEmpty()) {
            a.toast(L(a, "Najprv vlož Client ID.", "Enter Client ID first."));
            return;
        }
        String verifier = ConnectorCore.pkceVerifier();
        String state = ConnectorCore.randomState();
        a.store.put("spotify_oauth_verifier", verifier);
        a.store.put("spotify_oauth_state", state);
        String url = ConnectorCore.spotifyAuthUrl(clientId,
                ConnectorCore.pkceChallenge(verifier), state);
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            a.toast(L(a, "Prehliadač sa nepodarilo otvoriť.",
                    "Could not open the browser."));
        }
    }

    /** Called from MainActivity when the Spotify redirect returns. */
    static boolean handleSpotifyRedirect(MainActivity a, Uri uri) {
        if (uri == null || !"sk.vision.assistant".equals(uri.getScheme())
                || !"spotify-callback".equals(uri.getHost())) {
            return false;
        }
        String code = uri.getQueryParameter("code");
        String state = uri.getQueryParameter("state");
        String expected = a.store.get("spotify_oauth_state", "");
        String verifier = a.store.get("spotify_oauth_verifier", "");
        a.store.remove("spotify_oauth_state");
        a.store.remove("spotify_oauth_verifier");
        if (code == null || !expected.equals(state)) {
            a.toast(L(a, "Spotify prihlásenie zrušené.",
                    "Spotify sign-in cancelled."));
            return true;
        }
        new Thread(() -> {
            try {
                ConnectorApi.spotifyExchange(a, a.store, code, verifier);
                a.store.log("hotové", "Spotify pripojený.");
                a.ui.post(() -> {
                    a.toast(L(a, "Spotify pripojený.", "Spotify connected."));
                    a.showScreen("prepojenia");
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                a.store.put("conn_err_spotify", msg);
                a.ui.post(() -> a.toast(L(a,
                        "Spotify prihlásenie zlyhalo: ",
                        "Spotify sign-in failed: ") + msg));
            }
        }).start();
        return true;
    }

    private static void spotifyGuide(MainActivity a) {
        new AlertDialog.Builder(a)
                .setTitle(L(a, "Návod na Spotify Client ID",
                        "Spotify Client ID guide"))
                .setMessage(L(a,
                        "1. Otvor developer.spotify.com/dashboard a vytvor "
                        + "appku (názov VISION).\n"
                        + "2. V nastaveniach appky pridaj Redirect URI "
                        + "presne takto:\n"
                        + ConnectorCore.SPOTIFY_REDIRECT + "\n"
                        + "3. Skopíruj Client ID sem do appky a prihlás sa.\n\n"
                        + "Úprimne: čítanie aktuálne hraného funguje aj "
                        + "zadarmo, ovládanie (play/pauza/next) Spotify "
                        + "zvyčajne dovoľuje len s Premium a aktívnym "
                        + "zariadením.",
                        "1. Open developer.spotify.com/dashboard and "
                        + "create an app (name VISION).\n"
                        + "2. Add this exact Redirect URI:\n"
                        + ConnectorCore.SPOTIFY_REDIRECT + "\n"
                        + "3. Paste the Client ID here and sign in.\n\n"
                        + "Honestly: reading now-playing works free; "
                        + "playback control usually needs Premium and an "
                        + "active device."))
                .setPositiveButton("OK", null)
                .setNeutralButton(L(a, "Kopírovať Redirect URI",
                        "Copy Redirect URI"),
                        (d, w) -> copy(a, ConnectorCore.SPOTIFY_REDIRECT))
                .show();
    }

    private static void copy(MainActivity a, String text) {
        ClipboardManager cm = (ClipboardManager)
                a.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Ultron", text));
            a.toast(L(a, "Skopírované.", "Copied."));
        }
    }
}
