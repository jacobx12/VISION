package sk.vision.assistant;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.ContactsContract;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

/** Executes connector tools for the AI and offline commands.
 *  Sensitive tools (send/switch/call/click) are only proposed to
 *  Používateľ — execution waits for his confirmation tap. */
public final class ConnectorTools {
    private ConnectorTools() {}

    static Set<String> presentSecrets(MainActivity a) {
        Set<String> present = new HashSet<>();
        for (Connectors.Conn c : Connectors.ALL) {
            for (String k : Connectors.secretKeys(c.key)) {
                if (a.store.contains(k)) present.add(k);
            }
        }
        if (!a.store.get("ha_url", "").isEmpty()) present.add("ha_url");
        if (!a.store.get("telegram_chat_id", "").isEmpty()) {
            present.add("telegram_chat_id");
        }
        if (!a.store.get("pc_host", "").isEmpty()) present.add("pc_host");
        // 3.2 batch connectors (host/MAC are config, not secrets)
        if (!a.store.get("tv_host", "").isEmpty()) present.add("tv_host");
        if (!a.store.get("wol_mac", "").isEmpty()) present.add("wol_mac");
        // 3.3 batch connectors config
        if (!a.store.get("discord_channel_id", "").isEmpty()) {
            present.add("discord_channel_id");
        }
        if (!a.store.get("obs_host", "").isEmpty()) present.add("obs_host");
        if (!a.store.get("mcp_url", "").isEmpty()) present.add("mcp_url");
        // 6.5: a per-agent NVIDIA key alone also connects NVIDIA
        for (NvidiaAgents.Agent ag : NvidiaAgents.ALL) {
            if (a.store.contains(NvidiaAgents.keyPref(ag))) {
                present.add("nvidia_key_enc");
                break;
            }
        }
        if (a.store.contains("google_access_key_enc")) {
            present.add("google_access_key_enc");
        }
        if (Transcribe.modelReady(a, Transcribe.TINY)
                || Transcribe.modelReady(a, Transcribe.BASE)) {
            present.add("transcribe_ready");
        }
        return present;
    }

    static Set<String> disabled(MainActivity a) {
        Set<String> out = new HashSet<>();
        for (Connectors.Conn c : Connectors.ALL) {
            if (!a.store.getBool("connector_" + c.key, true)) out.add(c.key);
        }
        return out;
    }

    static boolean wakeReady(MainActivity a) {
        return WakeWord.isReady(a) && WakeWord.enabled(a.store);
    }

    static boolean connected(MainActivity a, String key) {
        return Connectors.connected(key, presentSecrets(a),
                NotifService.isEnabled(a), AccessService.isEnabled(a),
                a.offlineReady(), wakeReady(a))
                && a.store.getBool("connector_" + key, true);
    }

    static Set<String> availableTools(MainActivity a) {
        return Connectors.availableTools(presentSecrets(a), disabled(a),
                NotifService.isEnabled(a), AccessService.isEnabled(a),
                a.offlineReady(), wakeReady(a));
    }

    static String promptBlock(MainActivity a, boolean en) {
        return Connectors.promptBlock(en, presentSecrets(a), disabled(a),
                NotifService.isEnabled(a), AccessService.isEnabled(a),
                a.offlineReady(), wakeReady(a));
    }

    static String statusLine(MainActivity a, boolean en) {
        return Connectors.statusLine(en, presentSecrets(a), disabled(a),
                NotifService.isEnabled(a), AccessService.isEnabled(a),
                a.offlineReady(), wakeReady(a));
    }

    static String[] parts(String arg, int n) {
        String[] p = (arg == null ? "" : arg).split("\\|", n);
        String[] out = new String[n];
        for (int i = 0; i < n; i++) out[i] = i < p.length ? p[i].trim() : "";
        return out;
    }

    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return def; }
    }

    /** Blocking execution. Returns result text for the model/user.
     *  Sensitive tools return a pending note and ask Používateľ first. */
    static String execute(MainActivity a, ToolCall.Call call, boolean en) {
        String tool = call.tool;
        String connector = Connectors.connectorOfTool(tool);
        if (connector != null && !connected(a, connector)) {
            Connectors.Conn c = Connectors.byKey(connector);
            return (en ? "Service not connected: " : "Služba nie je pripojená: ")
                    + (c == null ? connector : c.title)
                    + (en ? ". Connect it in the Connections centre."
                          : ". Pripoj ju v Centre prepojení.");
        }
        if (Connectors.isSensitive(tool)) {
            // 3.2 plan mode: sensitive actions are only planned
            if (Batch.planOnly(a.store.get("perm_mode", "ask"))) {
                a.store.log("neoverené", "Plan režim: citlivá akcia "
                        + "len naplánovaná: " + tool);
                try {
                    BatchUi.logActivity(a, tool,
                            ConnectorCore.truncate(call.arg, 80),
                            "plan");
                } catch (Exception ignored) {}
                return en ? "Plan mode is on: planned only, NOT "
                        + "executed. It is in the Batch checklist."
                        : "Plan režim je zapnutý: len naplánované, "
                        + "NEVYKONANÉ. Je to v Batch checkliste.";
            }
            proposeSensitive(a, call, en);
            return en ? "Proposed to the user for confirmation. It has NOT "
                    + "run yet — tell him to confirm or cancel."
                    : "Navrhnuté používateľovi na potvrdenie. Ešte to "
                    + "NEBEŽALO — povedz mu, nech potvrdí alebo zruší.";
        }
        try {
            switch (tool) {
                case "phone_calendar": {
                    List<String> events = a.todayEvents();
                    if (events == null) return en
                            ? "Calendar permission is off."
                            : "Kalendár nemám povolený.";
                    return events.isEmpty()
                            ? (en ? "No events today." : "Dnes žiadne udalosti.")
                            : String.join("\n• ", events);
                }
                case "phone_calendar_add": {
                    String[] p = parts(call.arg, 2);
                    return phoneCalendarAdd(a, p[0],
                            parseLong(p[1], 60), en);
                }
                case "phone_contact":
                    return phoneContact(a, call.arg, en);
                case "phone_clipboard": {
                    ClipboardManager cm = (ClipboardManager)
                            a.getSystemService(Context.CLIPBOARD_SERVICE);
                    ClipData cd = cm == null ? null : cm.getPrimaryClip();
                    if (cd == null || cd.getItemCount() == 0) {
                        return en ? "Clipboard is empty." : "Schránka je prázdna.";
                    }
                    CharSequence t = cd.getItemAt(0).coerceToText(a);
                    return t == null ? "" : ConnectorCore.truncate(
                            String.valueOf(t), 1500);
                }
                case "gmail_list":
                    return ConnectorApi.gmailList(a, a.store, "", en);
                case "gmail_search":
                    return ConnectorApi.gmailList(a, a.store, call.arg, en);
                case "gmail_read":
                    return ConnectorApi.gmailRead(a, a.store, call.arg, en);
                case "gmail_draft": {
                    String[] p = parts(call.arg, 3);
                    return ConnectorApi.gmailDraft(a, a.store, p[0], p[1], p[2], en);
                }
                case "gcalendar_list":
                    return ConnectorApi.gcalendarList(a, a.store, en);
                case "gcalendar_add": {
                    String[] p = parts(call.arg, 2);
                    String r = ConnectorApi.gcalendarAdd(a, a.store, p[0],
                            parseLong(p[1], 60), en);
                    a.ui.post(() -> a.showUndo(en ? "Event created (AI)."
                            : "Udalosť vytvorená (AI).",
                            () -> new Thread(() ->
                                    ConnectorApi.gcalendarDeleteLast(a, a.store))
                                    .start()));
                    return r;
                }
                case "drive_list":
                    return ConnectorApi.driveList(a, a.store, "", en);
                case "drive_search":
                    return ConnectorApi.driveList(a, a.store, call.arg, en);
                case "drive_read":
                    return ConnectorApi.driveRead(a, a.store, call.arg, en);
                case "gtasks_list":
                    return ConnectorApi.gtasksList(a, a.store, en);
                case "gtasks_add": {
                    String r = ConnectorApi.gtasksAdd(a, a.store, call.arg, en);
                    a.ui.post(() -> a.showUndo(en ? "Task added (AI)."
                            : "Úloha pridaná (AI).",
                            () -> new Thread(() ->
                                    ConnectorApi.gtasksDeleteLast(a, a.store))
                                    .start()));
                    return r;
                }
                case "gtasks_done":
                    return ConnectorApi.gtasksDone(a, a.store, call.arg, en);
                case "youtube_search":
                    return ConnectorApi.youtubeSearch(a, a.store, call.arg, en);
                case "github_repos":
                    return ConnectorApi.githubRepos(a, en);
                case "github_issues":
                    return ConnectorApi.githubIssues(a, en);
                case "github_commits":
                    return ConnectorApi.githubCommits(a, call.arg.trim(), en);
                case "github_watch": {
                    a.store.put("github_watch_repo", call.arg.trim());
                    a.store.put("github_watch_sha", "");
                    return ConnectorApi.githubWatchCheck(a, a.store, en);
                }
                case "ha_entities":
                    return ConnectorApi.haEntities(a, a.store, call.arg, en);
                case "spotify_now":
                    return ConnectorApi.spotifyNow(a, a.store, en);
                case "spotify_control":
                    return ConnectorApi.spotifyControl(a, a.store, call.arg, en);
                case "wikipedia":
                    return ConnectorApi.wikipedia(call.arg, en);
                case "wake_status":
                    return (WakeService.running
                            ? (en ? "Background wake word is listening "
                                    + "offline for VISION. "
                                  : "Wake word na pozadí počúva "
                                    + "offline na VISION. ")
                            : (en ? "Background wake word is not "
                                    + "listening now. "
                                  : "Wake word na pozadí práve "
                                    + "nepočúva. "))
                            + WakeWord.statsText(a.store, en);
                case "notifications_list":
                    return NotifService.summary(a.store, en, 12);
                case "screen_read": {
                    AccessService svc = AccessService.get();
                    if (svc == null) return en
                            ? "App control service is not running. Enable it "
                              + "in phone settings first."
                            : "Služba ovládania appiek nebeží. Zapni ju "
                              + "najprv v nastaveniach telefónu.";
                    return svc.readScreenText(en);
                }
                case "screen_vision":
                    return Vision.screenVision(a, en);
                case "camera_ocr": case "qr_scan": {
                    a.ui.post(() -> a.showScreen("oci"));
                    return en
                        ? "I opened the camera eyes. Point the camera "
                          + "and tap Analyse — OCR/QR runs on-device."
                        : "Otvoril som kamerové oči. Namier kameru a "
                          + "ťukni Analyzovať — OCR/QR beží v telefóne.";
                }
                case "image_analyze": {
                    if (VisionUi.lastAnalysisText().isEmpty()) {
                        a.ui.post(() -> a.showScreen("oci"));
                        return en
                            ? "No analysed image yet. I opened the eyes "
                              + "— analyse a photo or share an image "
                              + "into VISION first."
                            : "Zatiaľ nemám analyzovaný obrázok. Otvoril "
                              + "som oči — najprv analyzuj fotku alebo "
                              + "zdieľaj obrázok do VISION.";
                    }
                    return VisionUi.lastAnalysisText()
                            + (en ? "\nSource: eyes (on-device OCR/QR/labels)."
                                  : "\nZdroj: oči (OCR/QR/označky v telefóne).");
                }
                case "transcribe_open": {
                    a.ui.post(() -> a.showScreen("prepis"));
                    return en
                        ? "I opened offline transcription. Pick a "
                          + "recording and tap Transcribe — Whisper "
                          + "runs on the phone."
                        : "Otvoril som offline prepis. Vyber nahrávku "
                          + "a ťukni Prepísať — Whisper beží v telefóne.";
                }
                case "pc_status":
                    return PcLink.status(a, a.store, en).text;
                case "pc_open_url":
                    return PcLink.openUrl(a, a.store, call.arg.trim(), en).text;
                case "pc_open_app":
                    return PcLink.openApp(a, a.store, call.arg.trim(), en).text;
                case "pc_volume": {
                    String v = Commands.fold(call.arg.trim());
                    if (v.contains("up") || v.contains("hore")
                            || v.contains("zvys")) {
                        return PcLink.volumeUp(a, a.store, en).text;
                    }
                    if (v.contains("down") || v.contains("dole")
                            || v.contains("zniz")) {
                        return PcLink.volumeDown(a, a.store, en).text;
                    }
                    if (v.contains("mute") || v.contains("stl")) {
                        return PcLink.volumeMute(a, a.store, en).text;
                    }
                    int pct = 50;
                    try {
                        pct = Integer.parseInt(v.replaceAll("[^0-9]", ""));
                    } catch (Exception ignored) {}
                    return PcLink.volumeSet(a, a.store, pct, en).text;
                }
                case "pc_media":
                    return PcLink.media(a, a.store, call.arg.trim(), en).text;
                case "pc_clipboard_get": {
                    PcLink.Result r = PcLink.clipboardGet(a, a.store, en);
                    String txt = r.data == null ? ""
                            : r.data.optString("text", "");
                    return txt.isEmpty() ? r.text
                            : ConnectorCore.truncate(txt, 1500);
                }
                case "pc_clipboard_set":
                    return PcLink.clipboardSet(a, a.store, call.arg, en).text;
                case "pc_notify":
                    return PcLink.notifyPc(a, a.store, "Ultron", call.arg, en).text;
                // ---- 3.2 batch tools (BatchNet, blocking) ----
                case "notion_search":
                    return BatchNet.notionSearch(Net.loadSecret(a, "notion_key_enc"), en);
                case "todoist_tasks":
                    return BatchNet.todoistTasks(Net.loadSecret(a, "todoist_key_enc"), en);
                // ---- 3.3 batch tools (Jarvis pattern) ----
                case "discord_digest":
                    return Batch33Net.discordDigest(a, a.store, en);
                case "obs_status":
                    return Batch33Net.obsCommand(a, a.store, "status", en);
                case "mcp_tools":
                    return Batch33Net.mcpTools(a, a.store, en);
                case "pc_windows":
                    return PcLink.windowList(a, a.store, en).text;
                case "pc_window_focus":
                    return PcLink.windowFocus(a, a.store,
                            call.arg.trim(), en).text;
                case "pc_window_minimize":
                    return PcLink.windowMinimize(a, a.store,
                            call.arg.trim(), en).text;
                case "pc_window_maximize":
                    return PcLink.windowMaximize(a, a.store,
                            call.arg.trim(), en).text;
                // ---- 3.4 batch tools (Jarvis pattern) ----
                case "hacker_status":
                    return Batch34.cs2Text(
                            Batch34Ui.installed(a, Batch34.CS2_PKG),
                            Batch34Ui.installed(a, Batch34.HACKER_PKG),
                            en);
                case "stit_status":
                    return Batch34Ui.stitStatus(a);
                case "twilio_status":
                    return Batch34.twilioConfigStatus(
                            a.store.contains(Batch34.TWILIO_SID_KEY),
                            a.store.contains(Batch34.TWILIO_TOKEN_KEY),
                            a.store.contains(Batch34.TWILIO_FROM_KEY),
                            en);
                case "wol_wake":
                    String bcast = a.store.get("wol_broadcast", "");
                    return BatchNet.wakeOnLan(a.store.get("wol_mac", ""),
                            bcast.isEmpty() ? "255.255.255.255" : bcast);
                default:
                    return en ? "Unknown connector tool."
                              : "Neznámy nástroj prepojenia.";
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage();
            a.store.put("conn_err_" + (connector == null ? tool : connector), msg);
            return (en ? "Service error: " : "Chyba služby: ") + msg;
        }
    }

    /** Sensitive action: show confirmation, run only after Používateľ taps. */
    private static void proposeSensitive(MainActivity a, ToolCall.Call call,
                                         boolean en) {
        String[] p = parts(call.arg, 3);
        String title;
        String message;
        Runnable action;
        switch (call.tool) {
            case "gmail_send":
                title = en ? "Send e-mail?" : "Odoslať mail?";
                message = (en ? "To: " : "Komu: ") + p[0] + "\n"
                        + (en ? "Subject: " : "Predmet: ") + p[1]
                        + "\n\n" + ConnectorCore.truncate(p[2], 600);
                action = () -> runAsync(a, en, () ->
                        ConnectorApi.gmailSend(a, a.store, p[0], p[1], p[2], en));
                break;
            case "drive_upload":
                title = en ? "Upload to Drive?" : "Nahrať na Drive?";
                message = p[0] + "\n\n" + ConnectorCore.truncate(p[1], 400);
                action = () -> runAsync(a, en, () ->
                        ConnectorApi.driveUpload(a, a.store, p[0], p[1], en));
                break;
            case "ha_switch": {
                boolean on = !"off".equalsIgnoreCase(p[1])
                        && !"vypni".equals(Commands.fold(p[1]));
                title = en ? "Switch device?" : "Prepnúť zariadenie?";
                message = p[0] + " → " + (on ? "ON" : "OFF");
                action = () -> runAsync(a, en, () ->
                        ConnectorApi.haSwitch(a, a.store, p[0], on, en));
                break;
            }
            case "telegram_send":
                title = en ? "Send Telegram message?"
                           : "Odoslať Telegram správu?";
                message = ConnectorCore.truncate(call.arg, 600);
                action = () -> runAsync(a, en, () ->
                        ConnectorApi.telegramSend(a, a.store, call.arg, en));
                break;
            case "phone_call":
                title = en ? "Call?" : "Zavolať?";
                message = call.arg + (en
                        ? "\nI will open the dialer, you start the call."
                        : "\nOtvorím dialer, hovor spustíš ty.");
                action = () -> Ext.contact(a, call.arg, "call");
                break;
            case "phone_sms":
                title = en ? "Prepare SMS?" : "Pripraviť SMS?";
                message = p[0] + ": " + ConnectorCore.truncate(p[1], 400)
                        + (en ? "\nI will open the SMS editor, you send it."
                              : "\nOtvorím editor SMS, odošleš ty.");
                action = () -> {
                    try {
                        Intent i = new Intent(Intent.ACTION_SENDTO,
                                Uri.parse("smsto:"));
                        i.putExtra("sms_body", p[1]);
                        a.startActivity(i);
                        a.store.log("neoverené", "SMS návrh otvorený (AI).");
                    } catch (Exception e) {
                        a.toast(en ? "SMS editor not found."
                                   : "SMS editor sa nenašiel.");
                    }
                };
                break;
            case "screen_click_number": {
                int number = 0;
                try { number = Integer.parseInt(call.arg.trim()); }
                catch (Exception ignored) {}
                final int n = number;
                title = en ? "Click numbered element?"
                           : "Kliknúť na číslovaný prvok?";
                message = (en ? "Element number " : "Prvok číslo ") + n;
                action = () -> runAsync(a, en,
                        () -> Vision.clickNumbered(a, n, en));
                break;
            }
            case "todoist_add":
                title = en ? "Add Todoist task?" : "Pridať Todoist úlohu?";
                message = ConnectorCore.truncate(call.arg, 300);
                action = () -> runAsync(a, en, () ->
                        BatchNet.todoistAdd(Net.loadSecret(a, "todoist_key_enc"), call.arg, en));
                break;
            case "tv_key":
                title = en ? "Send TV key?" : "Poslať tlačidlo na TV?";
                message = (en ? "Key: " : "Tlačidlo: ") + call.arg.trim()
                        + " → " + a.store.get("tv_host", "");
                action = () -> runAsync(a, en, () ->
                        BatchNet.tvKey(a.store.get("tv_host", ""), call.arg.trim(), en));
                break;
            case "obs_stream": case "obs_record": case "obs_scene": {
                String act = "obs_scene".equals(call.tool)
                        ? "scene:" + call.arg.trim()
                        : ("stop".equalsIgnoreCase(call.arg.trim())
                                ? "stop_" : "start_")
                                + ("obs_stream".equals(call.tool)
                                        ? "stream" : "record");
                title = en ? "OBS action?" : "OBS akcia?";
                message = act;
                action = () -> runAsync(a, en,
                        () -> Batch33Net.obsCommand(a, a.store, act, en));
                break;
            }
            case "mcp_call": {
                String[] mp = parts(call.arg, 2);
                title = en ? "Call MCP tool?" : "Zavolať MCP nástroj?";
                message = mp[0] + "\n"
                        + ConnectorCore.truncate(mp[1], 400);
                action = () -> runAsync(a, en,
                        () -> Batch33Net.mcpCall(a, a.store, mp[0],
                                mp[1].isEmpty() ? "{}" : mp[1], en));
                break;
            }
            case "pc_window_close":
                title = en ? "Close PC window?" : "Zavrieť okno na PC?";
                message = call.arg.trim();
                action = () -> runAsync(a, en,
                        () -> PcLink.windowClose(a, a.store,
                                call.arg.trim(), en).text);
                break;
            case "hacker_open": {
                String[] mod = Batch34.hackerModule(call.arg.trim());
                title = en ? "Open Hacker Appka module?"
                           : "Otvoriť modul Hacker Appky?";
                message = mod == null ? call.arg.trim() : mod[1];
                action = () -> {
                    if (mod != null) {
                        Batch34Ui.openHackerModule(a, mod);
                    } else {
                        a.reply(en ? "Unknown Hacker module."
                                   : "Neznámy Hacker modul.");
                    }
                };
                break;
            }
            case "twilio_call": {
                String[] tp = parts(call.arg, 2);
                title = en ? "Paid call via Twilio?"
                           : "Platený hovor cez Twilio?";
                message = Batch34.twilioCostWarning(tp[0], en)
                        + "\n\n" + (en ? "Message: " : "Text: ")
                        + ConnectorCore.truncate(tp[1], 400);
                action = () -> runAsync(a, en, () ->
                        Batch34Net.placeCall(a, tp[0], tp[1], en));
                break;
            }
            case "pc_lock":
                title = en ? "Lock the PC?" : "Zamknúť PC?";
                message = en ? "The paired computer will lock now."
                             : "Spárovaný počítač sa teraz zamkne.";
                action = () -> runAsync(a, en,
                        () -> PcLink.lockPc(a, a.store, en).text);
                break;
            case "pc_screenshot":
                title = en ? "PC screenshot?" : "Screenshot PC?";
                message = en ? "Take a screenshot of the paired PC "
                             + "and show it in PC pairing."
                             : "Urobiť screenshot spárovaného PC "
                             + "a ukázať ho v PC párovaní.";
                action = () -> a.showScreen("pc");
                break;
            case "screen_click": case "screen_long_click":
            case "screen_type": case "screen_scroll": case "screen_back":
            case "screen_plan": {
                AppControl.Plan plan;
                switch (call.tool) {
                    case "screen_click":
                        plan = new AppControl.Plan(en ? "AI click" : "AI kliknutie")
                                .add(AppControl.StepType.CLICK, call.arg); break;
                    case "screen_long_click":
                        plan = new AppControl.Plan(en ? "AI long-press" : "AI podržanie")
                                .add(AppControl.StepType.LONG_CLICK, call.arg); break;
                    case "screen_type": {
                        String[] tp = parts(call.arg, 2);
                        plan = new AppControl.Plan(en ? "AI typing" : "AI písanie")
                                .add(AppControl.StepType.TYPE, tp[0], tp[1]); break;
                    }
                    case "screen_scroll":
                        plan = new AppControl.Plan(en ? "AI scroll" : "AI scroll")
                                .add(AppControl.StepType.SCROLL,
                                        call.arg.isEmpty() ? "down" : call.arg); break;
                    case "screen_back":
                        plan = new AppControl.Plan(en ? "AI back" : "AI späť")
                                .add(AppControl.StepType.BACK, ""); break;
                    default:
                        plan = AppControl.parsePlan(
                                en ? "AI app task" : "AI úloha v appke", call.arg);
                        break;
                }
                // Plan confirmation happens in the runner (single dialog).
                a.ui.post(() -> AppControlRunner.propose(a, plan, en, true));
                return;
            }
            default:
                return;
        }
        a.ui.post(() -> {
            a.confirm(title, message, () -> {
                a.store.log("hotové", "Citlivá akcia potvrdená: " + call.tool);
                action.run();
            });
            a.setHudState(FaceView.IDLE);
        });
    }

    interface BlockingCall { String run() throws Exception; }

    static void runAsync(MainActivity a, boolean en, BlockingCall call) {
        new Thread(() -> {
            String result;
            try {
                result = call.run();
            } catch (Exception e) {
                result = (en ? "Failed: " : "Zlyhalo: ")
                        + (e.getMessage() == null
                                ? e.getClass().getSimpleName() : e.getMessage());
            }
            String r = result;
            a.ui.post(() -> a.reply(r));
        }).start();
    }

    /** Offline "na pc ..." command mapping (blocking). */
    static String pcCommandText(MainActivity a, String arg, boolean en) {
        if (!PcLink.paired(a, a.store)) {
            return en ? "No PC is paired yet. Open PC pairing, run "
                    + "the agent on your computer and enter the code."
                    : "Žiadny PC ešte nie je spárovaný. Otvor PC "
                    + "párovanie, spusti agenta na počítači a zadaj kód.";
        }
        String f = Commands.fold(arg == null ? "" : arg);
        if (f.contains("zamkni") || f.contains("lock")) {
            a.ui.post(() -> a.confirm(
                    en ? "Lock the PC?" : "Zamknúť PC?",
                    en ? "The paired computer will lock now."
                       : "Spárovaný počítač sa teraz zamkne.",
                    () -> runAsync(a, en,
                            () -> PcLink.lockPc(a, a.store, en).text)));
            return en ? "Confirm locking the PC."
                      : "Potvrď zamknutie PC.";
        }
        if (f.startsWith("otvor ") || f.startsWith("open ")) {
            String what = arg.substring(arg.indexOf(' ') + 1).trim();
            if (what.contains(".") && !what.contains(" ")) {
                String url = what.startsWith("http") ? what
                        : "https://" + what;
                return PcLink.openUrl(a, a.store, url, en).text;
            }
            return PcLink.openApp(a, a.store, what, en).text;
        }
        if (f.contains("hlasitost") || f.contains("volume")) {
            if (f.contains("hore") || f.contains("up")) {
                return PcLink.volumeUp(a, a.store, en).text;
            }
            if (f.contains("dole") || f.contains("down")) {
                return PcLink.volumeDown(a, a.store, en).text;
            }
            if (f.contains("stl") || f.contains("mute")) {
                return PcLink.volumeMute(a, a.store, en).text;
            }
        }
        if (f.contains("pauza") || f.contains("pause")
                || f.contains("prehravaj") || f.contains("play")) {
            return PcLink.media(a, a.store, "play_pause", en).text;
        }
        if (f.contains("dalsia") || f.contains("next")) {
            return PcLink.media(a, a.store, "next", en).text;
        }
        if (f.contains("schranka") || f.contains("clipboard")) {
            PcLink.Result r = PcLink.clipboardGet(a, a.store, en);
            String txt = r.data == null ? "" : r.data.optString("text", "");
            return txt.isEmpty() ? r.text
                    : ConnectorCore.truncate(txt, 1500);
        }
        if (f.contains("stav") || f.contains("status")
                || f.contains("ping")) {
            return PcLink.status(a, a.store, en).text;
        }
        a.ui.post(() -> a.showScreen("pc"));
        return en ? "I opened PC pairing — pick the action there."
                  : "Otvoril som PC párovanie — vyber akciu tam.";
    }

    // ---------------- phone connector ----------------
    static String phoneCalendarAdd(MainActivity a, String title,
                                   long minutesFromNow, boolean en) {
        if (a.checkSelfPermission(Manifest.permission.WRITE_CALENDAR)
                != PackageManager.PERMISSION_GRANTED
                || a.checkSelfPermission(Manifest.permission.READ_CALENDAR)
                != PackageManager.PERMISSION_GRANTED) {
            a.ui.post(() -> a.requestPermissions(new String[]{
                    Manifest.permission.READ_CALENDAR,
                    Manifest.permission.WRITE_CALENDAR}, 610));
            return en ? "Calendar permission needed — I asked for it, "
                    + "then try again."
                    : "Treba povolenie kalendára — vypýtal som si ho, "
                    + "skús potom znova.";
        }
        try {
            long calendarId = -1;
            try (Cursor cur = a.getContentResolver().query(
                    CalendarContract.Calendars.CONTENT_URI,
                    new String[]{CalendarContract.Calendars._ID},
                    CalendarContract.Calendars.VISIBLE + "=1", null, null)) {
                if (cur != null && cur.moveToFirst()) calendarId = cur.getLong(0);
            }
            if (calendarId < 0) {
                return en ? "No writable calendar found."
                          : "Nenašiel som zapisovateľný kalendár.";
            }
            long start = System.currentTimeMillis()
                    + Math.max(1, minutesFromNow) * 60000L;
            ContentValues values = new ContentValues();
            values.put(CalendarContract.Events.DTSTART, start);
            values.put(CalendarContract.Events.DTEND, start + 3600000L);
            values.put(CalendarContract.Events.TITLE, title);
            values.put(CalendarContract.Events.CALENDAR_ID, calendarId);
            values.put(CalendarContract.Events.EVENT_TIMEZONE,
                    TimeZone.getDefault().getID());
            Uri uri = a.getContentResolver().insert(
                    CalendarContract.Events.CONTENT_URI, values);
            if (uri == null) {
                return en ? "Event could not be created."
                          : "Udalosť sa nepodarilo vytvoriť.";
            }
            a.ui.post(() -> a.showUndo(en ? "Calendar event created."
                    : "Udalosť v kalendári vytvorená.",
                    () -> a.getContentResolver().delete(uri, null, null)));
            return (en ? "Event created: " : "Udalosť vytvorená: ") + title;
        } catch (Exception e) {
            return (en ? "Calendar error: " : "Chyba kalendára: ")
                    + e.getClass().getSimpleName();
        }
    }

    static String phoneContact(MainActivity a, String name, boolean en) {
        if (a.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            a.ui.post(() -> a.requestPermissions(
                    new String[]{Manifest.permission.READ_CONTACTS}, 611));
            return en ? "Contacts permission needed."
                      : "Treba povolenie kontaktov.";
        }
        try (Cursor cur = a.getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER},
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                new String[]{"%" + name.trim() + "%"}, null)) {
            if (cur != null && cur.moveToFirst()) {
                return cur.getString(0) + " · " + cur.getString(1);
            }
        } catch (Exception ignored) {}
        return en ? "Contact not found: " + name
                  : "Kontakt som nenašiel: " + name;
    }

    // ---------------- offline commands ----------------
    /** Handles connector command types. Returns true when handled. */
    static boolean command(MainActivity a, Commands.Parsed cmd, String raw) {
        boolean en = "en".equals(a.lang());
        String tool = null;
        String arg = cmd.arg == null ? "" : cmd.arg;
        switch (cmd.type) {
            case TRANSCRIBE_PANEL:
                a.showScreen("prepis");
                a.setHudState(FaceView.IDLE);
                return true;
            case PC_PANEL:
                a.showScreen("pc");
                a.setHudState(FaceView.IDLE);
                return true;
            case PC_CMD: {
                String pcArg = arg;
                runAsync(a, en, () -> pcCommandText(a, pcArg, en));
                return true;
            }
            case WAKE_PANEL:
                a.showScreen("wakeword");
                a.setHudState(FaceView.IDLE);
                return true;
            case WAKE_STATUS: tool = "wake_status"; break;
            case CONNECTOR_PANEL:
                a.showScreen("prepojenia");
                a.setHudState(FaceView.IDLE);
                return true;
            case GMAIL_LIST: tool = "gmail_list"; break;
            case GMAIL_SEARCH: tool = "gmail_search"; break;
            case GTASKS_LIST: tool = "gtasks_list"; break;
            case GTASKS_ADD: tool = "gtasks_add"; break;
            case GCALENDAR_LIST: tool = "gcalendar_list"; break;
            case DRIVE_LIST: tool = "drive_list"; break;
            case DRIVE_SEARCH: tool = "drive_search"; break;
            case YOUTUBE_SEARCH: tool = "youtube_search"; break;
            case GITHUB_REPOS: tool = "github_repos"; break;
            case GITHUB_ISSUES: tool = "github_issues"; break;
            case HA_ENTITIES: tool = "ha_entities"; break;
            case SPOTIFY_NOW: tool = "spotify_now"; break;
            case SPOTIFY_CONTROL: tool = "spotify_control"; break;
            case WIKIPEDIA: tool = "wikipedia"; break;
            case NOTIFICATIONS_LIST: tool = "notifications_list"; break;
            case SCREEN_READ: tool = "screen_read"; break;
            case SCREEN_VISION: tool = "screen_vision"; break;
            case LEARNED:
                a.reply(Learning.learnedFromJarvis(en) + "\n\n"
                        + Learning.summary(a.store.get("learn_log", ""),
                                en));
                return true;
            case EYES_PANEL: case CAMERA_EYES: case QR_SCAN:
                a.showScreen("oci");
                a.setHudState(FaceView.IDLE);
                a.reply(en ? "Eyes open. Point the camera and tap Analyse."
                           : "Oči otvorené. Namier kameru a ťukni Analyzovať.");
                return true;
            case CLICK_NUMBER: {
                final int n = (int) cmd.number;
                a.confirm(en ? "Click numbered element?"
                             : "Kliknúť na číslovaný prvok?",
                        (en ? "Element number " : "Prvok číslo ") + n,
                        () -> new Thread(() -> {
                            String result = Vision.clickNumbered(a, n, en);
                            a.ui.post(() -> a.reply(result));
                        }).start());
                return true;
            }
            case SCREEN_STOP:
                AppControlRunner.stop(a, en);
                a.setHudState(FaceView.IDLE);
                return true;
            case SCREEN_CLICK: case SCREEN_LONG_CLICK: case SCREEN_TYPE:
            case SCREEN_SCROLL: case SCREEN_BACK: case SCREEN_HOME:
            case SCREEN_RECENTS: case APP_TASK: {
                AppControl.Plan plan;
                boolean confirmPlan = true;
                switch (cmd.type) {
                    case SCREEN_CLICK:
                        plan = new AppControl.Plan(en ? "Click" : "Kliknutie")
                                .add(AppControl.StepType.CLICK, arg);
                        confirmPlan = AppControl.isSensitiveTarget(arg);
                        break;
                    case SCREEN_LONG_CLICK:
                        plan = new AppControl.Plan(en ? "Long-press" : "Podržanie")
                                .add(AppControl.StepType.LONG_CLICK, arg);
                        confirmPlan = AppControl.isSensitiveTarget(arg);
                        break;
                    case SCREEN_TYPE:
                        plan = new AppControl.Plan(en ? "Typing" : "Písanie")
                                .add(AppControl.StepType.TYPE, arg);
                        confirmPlan = false;
                        break;
                    case SCREEN_SCROLL:
                        plan = new AppControl.Plan(en ? "Scroll" : "Scroll")
                                .add(AppControl.StepType.SCROLL, arg);
                        confirmPlan = false;
                        break;
                    case SCREEN_BACK:
                        plan = new AppControl.Plan(en ? "Back" : "Späť")
                                .add(AppControl.StepType.BACK, "");
                        confirmPlan = false;
                        break;
                    case SCREEN_HOME:
                        plan = new AppControl.Plan(en ? "Home" : "Domov")
                                .add(AppControl.StepType.HOME, "");
                        confirmPlan = false;
                        break;
                    case SCREEN_RECENTS:
                        plan = new AppControl.Plan(en ? "Recent apps" : "Nedávne appky")
                                .add(AppControl.StepType.RECENTS, "");
                        confirmPlan = false;
                        break;
                    default:
                        plan = AppControl.templatePlan(raw);
                        if (plan == null) return false;
                        break;
                }
                AppControlRunner.propose(a, plan, en, confirmPlan);
                return true;
            }
            default: return false;
        }
        final String t = tool;
        final String argument = arg;
        a.reply(en ? "Checking the connected service…"
                   : "Pozerám pripojenú službu…");
        new Thread(() -> {
            String result = execute(a, new ToolCall.Call(t, argument), en);
            a.ui.post(() -> a.reply(result));
        }).start();
        return true;
    }

    // ---------------- connector test ----------------
    static String test(MainActivity a, String key, boolean en) {
        try {
            String result;
            switch (key) {
                case "phone":
                    result = en ? "Phone connector ready (calendar, "
                            + "contacts, share, apps)."
                            : "Telefón pripravený (kalendár, kontakty, "
                            + "zdieľanie, appky).";
                    break;
                case "web":
                    result = ConnectorApi.wikipedia("Bratislava", en);
                    result = (en ? "Web services OK. " : "Web služby OK. ")
                            + ConnectorCore.truncate(result, 160);
                    break;
                case "google":
                    if (GoogleOAuthService.hasPending(a.store)) {
                        String ex = GoogleOAuthService.exchangePending(a);
                        if (ex != null && ex.contains("zlyhalo")) {
                            result = (en ? "Test failed: " : "Test zlyhal: ") + ex;
                            break;
                        }
                    }
                    if (!connected(a, "google")) {
                        String err = a.store.get("conn_err_google", "");
                        result = (en ? "Test failed: not connected"
                                : "Test zlyhal: nepripojené")
                                + (err.isEmpty() ? (en
                                    ? " — tap Connect and sign in."
                                    : " — ťukni Pripojiť a prihlás sa.")
                                    : " — " + err);
                        break;
                    }
                    result = ConnectorApi.gmailList(a, a.store, "", en);
                    result = (en ? "Google OK" : "Google OK")
                            + (a.store.get("google_email", "").isEmpty() ? ""
                                    : " (" + a.store.get("google_email", "") + ")")
                            + ":\n" + ConnectorCore.truncate(result, 500);
                    break;
                case "youtube":
                    result = ConnectorApi.youtubeSearch(a, a.store,
                            "Ultron", en);
                    result = (en ? "YouTube OK:\n" : "YouTube OK:\n")
                            + ConnectorCore.truncate(result, 400);
                    break;
                case "github":
                    result = ConnectorApi.githubTest(a, a.store, en);
                    break;
                case "homeassistant":
                    result = ConnectorApi.haTest(a, a.store, en);
                    break;
                case "telegram":
                    result = ConnectorApi.telegramTest(a, a.store, en);
                    break;
                case "spotify":
                    result = ConnectorApi.spotifyNow(a, a.store, en);
                    break;
                case "gemini": case "openai": case "nvidia":
                case "openrouter": case "claude": case "custom": {
                    String pid = "gemini".equals(key) ? AiProviders.GOOGLE : key;
                    Net.AiResult pr = a.testProvider(pid);
                    result = pr.ok
                            ? AiProviders.label(pid, en)
                                    + (en ? " works: " : " funguje: ") + pr.text
                            : AiProviders.label(pid, en)
                                    + (en ? " test failed: " : " test zlyhal: ")
                                    + pr.error;
                    break;
                }
                case "offline":
                    result = a.offlineReady()
                            ? (en ? "Offline model ready."
                                  : "Offline model pripravený.")
                            : (en ? "Offline model not downloaded yet."
                                  : "Offline model ešte nie je stiahnutý.");
                    break;
                case "notifications":
                    result = NotifService.isEnabled(a)
                            ? NotifService.summary(a.store, en, 5)
                            : (en ? "Not enabled in system settings yet."
                                  : "Zatiaľ nezapnuté v systémových "
                                    + "nastaveniach.");
                    break;
                case "appcontrol": {
                    AccessService svc = AccessService.get();
                    result = AccessService.isEnabled(a) && svc != null
                            ? (en ? "App control ON. Current app: "
                                    + svc.currentPackage()
                                    + ". Allowed: your sk.vision.* apps + your list."
                                  : "Ovládanie appiek ZAPNUTÉ. Aktuálna appka: "
                                    + svc.currentPackage()
                                    + ". Povolené: tvoje sk.vision.* appky + tvoj zoznam.")
                            : (en ? "Not enabled. Turn on VISION app control "
                                    + "in Settings, Accessibility, Installed apps."
                                  : "Nezapnuté. Zapni VISION ovládanie appiek "
                                    + "v Nastavenia, Prístupnosť, Nainštalované appky.");
                    break;
                }
                case "eyes":
                    result = en
                        ? "Eyes ready: ML Kit OCR/QR/labels on-device; "
                          + "screen vision needs Accessibility "
                          + (AccessService.isEnabled(a) ? "(on)." : "(off).")
                        : "Oči pripravené: ML Kit OCR/QR/označky "
                          + "v telefóne; videnie obrazovky potrebuje "
                          + "Accessibility "
                          + (AccessService.isEnabled(a)
                                  ? "(zapnuté)." : "(vypnuté).");
                    break;
                case "wakeword":
                    result = !WakeWord.isReady(a)
                            ? (en ? "Wake model not downloaded yet "
                                    + "(Connections, Wake word)."
                                  : "Wake model ešte nie je stiahnutý "
                                    + "(Prepojenia, Wake word).")
                            : WakeService.running
                                    ? (en ? "Wake word listening offline. "
                                            : "Wake word počúva offline. ")
                                            + WakeWord.statsText(a.store, en)
                                    : (en ? "Model ready, service off. "
                                            + "Turn it on in Wake word "
                                            + "settings."
                                          : "Model pripravený, služba "
                                            + "vypnutá. Zapni ju v "
                                            + "nastaveniach wake wordu.");
                    break;
                case "notion":
                    result = ConnectorCore.truncate(
                            BatchNet.notionSearch(Net.loadSecret(a, "notion_key_enc"), en), 500);
                    break;
                case "todoist":
                    result = ConnectorCore.truncate(
                            BatchNet.todoistTasks(Net.loadSecret(a, "todoist_key_enc"), en), 500);
                    break;
                case "tv":
                    // test never presses a key on the TV
                    result = a.store.get("tv_host", "").isEmpty()
                            ? (en ? "TV host not set yet."
                                  : "Host TV ešte nie je nastavený.")
                            : (en ? "TV configured: " : "TV nastavená: ")
                                    + a.store.get("tv_host", "")
                                    + (en ? ". Keys are sent only with "
                                            + "confirmation."
                                          : ". Tlačidlá posielam len "
                                            + "s potvrdením.");
                    break;
                case "wol":
                    // test never wakes the PC
                    result = a.store.get("wol_mac", "").isEmpty()
                            ? (en ? "PC MAC not set yet."
                                  : "MAC PC ešte nie je nastavená.")
                            : (en ? "Wake-on-LAN configured for "
                                  : "Wake-on-LAN nastavené pre ")
                                    + a.store.get("wol_mac", "") + ".";
                    break;
                case "discord":
                    result = ConnectorCore.truncate(
                            Batch33Net.discordDigest(a, a.store, en), 500);
                    break;
                case "obs":
                    result = Batch33Net.obsCommand(a, a.store,
                            "status", en);
                    break;
                case "mcp":
                    result = ConnectorCore.truncate(
                            Batch33Net.mcpTools(a, a.store, en), 500);
                    break;
                default:
                    result = "?";
            }
            a.store.put("conn_err_" + key, "");
            a.store.putLong("conn_test_" + key, System.currentTimeMillis());
            return result;
        } catch (Exception e) {
            String msg = e.getMessage() == null
                    ? e.getClass().getSimpleName() : e.getMessage();
            a.store.put("conn_err_" + key, msg);
            return (en ? "Test failed: " : "Test zlyhal: ") + msg;
        }
    }

    /** Real-data extras for Dve správy / briefing from connected
     *  services. Blocking, best-effort, each source independent. */
    static List<String> briefingExtras(MainActivity a, boolean en,
                                       List<String> bad, List<String> good) {
        List<String> notes = new ArrayList<>();
        if (connected(a, "google")) {
            try {
                int unread = ConnectorApi.gmailUnreadCount(a, a.store);
                if (unread > 0) {
                    bad.add((en ? "Unread e-mails: " : "Neprečítané maily: ")
                            + unread + ".");
                } else {
                    good.add(en ? "Inbox: no unread e-mails."
                                : "Schránka: žiadne neprečítané maily.");
                }
            } catch (Exception ignored) {}
            try {
                String tasks = ConnectorApi.gtasksList(a, a.store, en);
                if (tasks.startsWith("•")) {
                    int count = tasks.split("\n").length;
                    bad.add((en ? "Open Google tasks: " : "Otvorené Google úlohy: ")
                            + count + " — " + tasks.split("\n")[0]
                                    .replace("• ", ""));
                } else {
                    good.add(tasks);
                }
            } catch (Exception ignored) {}
            try {
                String cal = ConnectorApi.gcalendarList(a, a.store, en);
                if (cal.startsWith("•")) {
                    good.add((en ? "Google calendar: " : "Google kalendár: ")
                            + cal.split("\n")[0].replace("• ", ""));
                }
            } catch (Exception ignored) {}
        }
        if (connected(a, "github")
                && !a.store.get("github_watch_repo", "").isEmpty()) {
            try {
                String change = ConnectorApi.githubWatchCheck(a, a.store, en);
                if (!change.isEmpty()) good.add("GitHub: " + change);
            } catch (Exception ignored) {}
        }
        if (connected(a, "notifications")) {
            int n = NotifService.recentCount(a.store);
            if (n > 0) {
                notes.add((en ? "Notifications (24 h): " : "Notifikácie (24 h): ")
                        + n + ". " + ConnectorCore.truncate(
                                NotifService.summary(a.store, en, 3), 300));
            }
        }
        return notes;
    }

    /** Real-data items for „Dve správy" (3.8): what came in while
     *  Používateľ was away. Blocking, best-effort, each source
     *  independent; a source that fails becomes an honest error
     *  item, a source that is not connected is named as unchecked.
     *  No filler: zero unread / no tasks / no events add nothing. */
    static void reportExtras(MainActivity a, boolean en, long since,
                             List<TwoMessages.Item> items,
                             List<String> checked,
                             List<String> unavailable) {
        long now = System.currentTimeMillis();
        if (connected(a, "google")) {
            checked.add(en ? "Gmail, Google Tasks and Calendar"
                           : "Gmail, Google úlohy a kalendár");
            try {
                int unread = ConnectorApi.gmailUnreadCount(a, a.store);
                if (unread > 0) {
                    String subjects = "";
                    try {
                        String list = ConnectorApi.gmailList(a, a.store,
                                "is:unread", en);
                        StringBuilder sb = new StringBuilder();
                        int shown = 0;
                        for (String line : list.split("\n")) {
                            if (line.startsWith("•") && shown < 3) {
                                sb.append(shown == 0 ? ": " : "; ")
                                  .append(line.substring(1).trim());
                                shown++;
                            }
                        }
                        subjects = sb.toString();
                    } catch (Exception ignored) {}
                    items.add(new TwoMessages.Item(TwoMessages.MAIL,
                            (en ? "Unread e-mails came in: " + unread
                                : "Prišli neprečítané maily: " + unread)
                                    + subjects + ".", now, 80));
                }
            } catch (Exception e) {
                items.add(new TwoMessages.Item(TwoMessages.ERROR,
                        (en ? "I could not check Gmail: "
                            : "Gmail sa mi nepodarilo skontrolovať: ")
                                + errText(e), now, 60));
            }
            try {
                String tasks = ConnectorApi.gtasksList(a, a.store, en);
                int shown = 0;
                for (String line : tasks.split("\n")) {
                    if (!line.startsWith("•") || shown >= 4) continue;
                    String t = line.substring(1).trim();
                    long due = parseDueDate(t);
                    boolean pressing = due > 0
                            && due < now + 24L * 3600 * 1000;
                    items.add(new TwoMessages.Item(
                            pressing ? TwoMessages.DEADLINE
                                     : TwoMessages.TASK_OPEN,
                            (pressing
                                ? (en ? "Task due soon/overdue: "
                                      : "Úloha s termínom, ktorý tlačí: ")
                                : (en ? "Open Google task: "
                                      : "Otvorená Google úloha: ")) + t,
                            due > 0 ? due : now, pressing ? 85 : 45));
                    shown++;
                }
            } catch (Exception e) {
                items.add(new TwoMessages.Item(TwoMessages.ERROR,
                        (en ? "I could not check Google Tasks: "
                            : "Google úlohy sa mi nepodarilo skontrolovať: ")
                                + errText(e), now, 55));
            }
            try {
                String cal = ConnectorApi.gcalendarList(a, a.store, en);
                for (String line : cal.split("\n")) {
                    if (!line.startsWith("•")) continue;
                    String t = line.substring(1).trim();
                    long at = parseDayTime(t, now);
                    if (at > 0 && at >= now - 3600_000L
                            && at < now + 24L * 3600 * 1000) {
                        items.add(new TwoMessages.Item(
                                TwoMessages.DEADLINE,
                                (en ? "Calendar deadline: "
                                    : "Termín v kalendári: ") + t,
                                at, at - now < 2L * 3600 * 1000 ? 90 : 65));
                    }
                }
            } catch (Exception e) {
                items.add(new TwoMessages.Item(TwoMessages.ERROR,
                        (en ? "I could not check Google Calendar: "
                            : "Google kalendár sa mi nepodarilo "
                              + "skontrolovať: ") + errText(e), now, 55));
            }
        } else {
            unavailable.add(en ? "Gmail / Google Tasks / Calendar "
                                    + "(not connected)"
                               : "Gmail / Google úlohy / kalendár "
                                    + "(nepripojené)");
        }
        if (connected(a, "todoist")) {
            checked.add("Todoist");
            try {
                String tasks = BatchNet.todoistTasks(
                        Net.loadSecret(a, "todoist_key_enc"), en);
                int shown = 0;
                for (String line : tasks.split("\n")) {
                    if (!line.startsWith("•") || shown >= 3) continue;
                    items.add(new TwoMessages.Item(
                            TwoMessages.TASK_OPEN,
                            (en ? "Open Todoist task: "
                                : "Otvorená Todoist úloha: ")
                                    + line.substring(1).trim(), now, 45));
                    shown++;
                }
            } catch (Exception ignored) {}
        }
        if (connected(a, "github")
                && !a.store.get("github_watch_repo", "").isEmpty()) {
            checked.add(en ? "watched GitHub repo"
                           : "sledované GitHub repo");
            try {
                String change = ConnectorApi.githubWatchCheck(
                        a, a.store, en);
                if (!change.isEmpty()
                        && !change.startsWith("Sledujem")
                        && !change.startsWith("Watching")) {
                    items.add(new TwoMessages.Item(TwoMessages.CHANGE,
                            (en ? "Monitor caught a change — GitHub: "
                                : "Monitor zachytil zmenu — GitHub: ")
                                    + change, now, 50));
                }
            } catch (Exception e) {
                items.add(new TwoMessages.Item(TwoMessages.ERROR,
                        (en ? "GitHub watch failed: "
                            : "Sledovanie GitHubu zlyhalo: ")
                                + errText(e), now, 40));
            }
        }
        if (connected(a, "notifications")) {
            checked.add(en ? "notifications" : "notifikácie");
            try {
                org.json.JSONArray arr = a.store.jsonArray("notif_recent");
                int shown = 0;
                for (int i = 0; i < arr.length() && shown < 5; i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o == null || o.optLong("at") < since) continue;
                    String title = o.optString("title");
                    String text = o.optString("text");
                    String body = title + (text.isEmpty()
                            ? "" : ": " + text);
                    if (body.trim().isEmpty()) continue;
                    items.add(new TwoMessages.Item(
                            TwoMessages.NOTIFICATION,
                            (en ? "Notification came in — "
                                : "Prišla notifikácia — ")
                                    + ConnectorCore.truncate(body, 180)
                                    + " (" + o.optString("pkg") + ").",
                            o.optLong("at"), 55));
                    shown++;
                }
            } catch (Exception ignored) {}
        } else {
            unavailable.add(en ? "notifications (listener not enabled)"
                               : "notifikácie (počúvanie nepovolené)");
        }
    }

    private static String errText(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty()
                ? e.getClass().getSimpleName()
                : ConnectorCore.truncate(m, 120);
    }

    /** „Title (2026-12-26)" → millis at start of that day, else 0. */
    private static long parseDueDate(String t) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{4})-(\\d{2})-(\\d{2})").matcher(t);
        if (!m.find()) return 0;
        try {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(Integer.parseInt(m.group(1)),
                    Integer.parseInt(m.group(2)) - 1,
                    Integer.parseInt(m.group(3)), 23, 59, 0);
            return c.getTimeInMillis();
        } catch (Exception e) { return 0; }
    }

    /** „26.12. 09:30 Title" → millis (rolls to next year), else 0. */
    private static long parseDayTime(String t, long now) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,2})\\.(\\d{1,2})\\.\\s+(\\d{1,2}):(\\d{2})")
                .matcher(t);
        if (!m.find()) return 0;
        try {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.set(java.util.Calendar.MONTH,
                    Integer.parseInt(m.group(2)) - 1);
            c.set(java.util.Calendar.DAY_OF_MONTH,
                    Integer.parseInt(m.group(1)));
            c.set(java.util.Calendar.HOUR_OF_DAY,
                    Integer.parseInt(m.group(3)));
            c.set(java.util.Calendar.MINUTE,
                    Integer.parseInt(m.group(4)));
            c.set(java.util.Calendar.SECOND, 0);
            if (c.getTimeInMillis() < now - 180L * 86400000L) {
                c.add(java.util.Calendar.YEAR, 1);
            }
            return c.getTimeInMillis();
        } catch (Exception e) { return 0; }
    }
}
