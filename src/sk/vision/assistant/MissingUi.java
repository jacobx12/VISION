package sk.vision.assistant;

import android.graphics.Color;
import android.os.StatFs;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** "Čo chýba" screen (v3.6): Máme/Čiastočne/Chýba checklist, every
 *  downloadable model with size/state/download button and free
 *  space, and every connector with connected/missing state and a
 *  short guide — all on one screen, as Používateľ asked. Downloads reuse
 *  the existing verified (SHA-256, resumable) downloaders. */
public final class MissingUi {
    private MissingUi() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    private static long freeBytes(MainActivity a) {
        try {
            return new StatFs(a.getFilesDir().getAbsolutePath())
                    .getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    /** Voice ID partial bytes (3.6 helper kept here to avoid touching
     *  VoiceId's API surface more than needed). */
    private static long voiceIdBytes(MainActivity a) {
        java.io.File f = VoiceId.modelFile(a);
        if (f.isFile()) return Math.min(f.length(), VoiceId.MODEL_SIZE);
        java.io.File part = new java.io.File(f.getParentFile(),
                VoiceId.MODEL_NAME + ".part");
        return part.isFile()
                ? Math.min(part.length(), VoiceId.MODEL_SIZE) : 0;
    }

    public static void build(MainActivity a) {
        long free = freeBytes(a);

        // ---- summary ----
        int modelsReady = 0;
        if (OfflineBrain.isReady(a, OfflineBrain.SPECS[0])
                || OfflineBrain.isReady(a, OfflineBrain.SPECS[1])) {
            modelsReady++;
        }
        if (WakeWord.isReady(a)) modelsReady++;
        if (VoiceId.modelReady(a)) modelsReady++;
        if (Transcribe.modelReady(a, Transcribe.TINY)
                || Transcribe.modelReady(a, Transcribe.BASE)) {
            modelsReady++;
        }
        int connOn = 0;
        for (Connectors.Conn c : Connectors.ALL) {
            if (ConnectorTools.connected(a, c.key)) connOn++;
        }
        LinearLayout head = a.card(L(a, "ČO CHÝBA — PREHĽAD",
                "WHAT IS MISSING — OVERVIEW"));
        head.addView(a.text(Missing.summary(en(a), modelsReady, 4,
                connOn, Connectors.ALL.length,
                WakeService.running && WakeService.listeningNow,
                firstMissing(a)), 14, MainActivity.TEXT, false));
        head.addView(a.text(L(a, "Voľné miesto v telefóne: ",
                "Free space on the phone: ")
                + (free < 0 ? "?" : Missing.sizeText(free))
                + L(a, ". Modely sa sťahujú len keď ťukneš, každý sa "
                        + "overí SHA-256 a po prerušení pokračuje. "
                        + "Kľúče/tokeny patria len do appky, nikdy "
                        + "do chatu.",
                        ". Models download only when you tap, each is "
                        + "SHA-256 verified and resumes after "
                        + "interruption. Keys/tokens belong only in "
                        + "the app, never in chat."),
                13, MainActivity.MUTED, false));
        LinearLayout hrow = a.row();
        Button wakeBtn = a.button(L(a, "👂 Wake diagnostika",
                "👂 Wake diagnostics"), true);
        wakeBtn.setOnClickListener(v -> a.showScreen("wakeword"));
        hrow.addView(wakeBtn);
        Button connBtn = a.button(L(a, "🔌 Prepojenia", "🔌 Connections"),
                false);
        connBtn.setOnClickListener(v -> a.showScreen("prepojenia"));
        hrow.addView(connBtn);
        Button refresh = a.button(L(a, "↻ Obnoviť", "↻ Refresh"), false);
        refresh.setOnClickListener(v -> a.showScreen("chyba"));
        hrow.addView(refresh);
        head.addView(hrow);
        a.content.addView(head);

        buildDownloads(a, free);
        buildChecklist(a, modelsReady, connOn);
        buildConnectors(a);
    }

    private static String firstMissing(MainActivity a) {
        boolean e = en(a);
        if (!WakeWord.isReady(a)) {
            return e ? "wake word model (5 MB)" : "wake word model (5 MB)";
        }
        if (!OfflineBrain.isReady(a, OfflineBrain.SPECS[0])
                && !OfflineBrain.isReady(a, OfflineBrain.SPECS[1])) {
            return e ? "offline brain Qwen (547 MB)"
                    : "offline mozog Qwen (547 MB)";
        }
        if (!VoiceId.modelReady(a)) return "Voice ID (40 MB)";
        if (!Transcribe.modelReady(a, Transcribe.TINY)
                && !Transcribe.modelReady(a, Transcribe.BASE)) {
            return e ? "Whisper transcription (103/161 MB)"
                    : "Whisper prepis (103/161 MB)";
        }
        return "";
    }

    // ---------------- downloads ----------------
    private static void buildDownloads(MainActivity a, long free) {
        LinearLayout card = a.card(L(a, "SÚBORY NA STIAHNUTIE (MODELY)",
                "DOWNLOADABLE FILES (MODELS)"));

        for (OfflineBrain.Spec spec : OfflineBrain.SPECS) {
            long have = Math.min(OfflineBrain.downloadedBytes(a, spec),
                    spec.sizeBytes);
            int st = OfflineBrain.isReady(a, spec) ? Missing.READY
                    : Missing.state(have, spec.sizeBytes);
            modelRow(a, card, free,
                    "🧠 " + spec.title,
                    L(a, "Offline mozog bez siete a kľúča. ",
                            "Offline brain, no network or key. ")
                            + (en(a) ? spec.noteEn : spec.noteSk),
                    st, have, spec.sizeBytes,
                    OfflineBrain.isDownloading(),
                    progress -> {
                        a.store.put("offline_model", spec.key);
                        OfflineBrain.download(a, spec, en(a),
                                new OfflineBrain.Progress() {
                            @Override public void onProgress(long d,
                                                             long t) {
                                postProgress(a, progress, d, t);
                            }
                            @Override public void onDone(boolean ok,
                                                         String msg) {
                                done(a, ok, msg);
                            }
                        });
                    }, "nastavenia");
        }

        {
            long have = WakeWord.downloadedBytes(a);
            int st = WakeWord.isReady(a) ? Missing.READY
                    : Missing.state(have, WakeWord.totalBytes());
            modelRow(a, card, free,
                    L(a, "👂 Wake word model", "👂 Wake word model"),
                    L(a, "Offline počúvanie „VISION“ na pozadí "
                            + "(sherpa-onnx). Bez neho wake word "
                            + "nefunguje vôbec.",
                            "Offline background listening for "
                            + "“VISION” (sherpa-onnx). Without "
                            + "it wake word cannot work at all."),
                    st, have, WakeWord.totalBytes(),
                    WakeWord.isDownloading(),
                    progress -> WakeWord.download(a, en(a),
                            new WakeWord.Progress() {
                        @Override public void onProgress(long d, long t) {
                            postProgress(a, progress, d, t);
                        }
                        @Override public void onDone(boolean ok,
                                                     String msg) {
                            done(a, ok, msg);
                        }
                    }), "wakeword");
        }

        {
            long have = voiceIdBytes(a);
            int st = VoiceId.modelReady(a) ? Missing.READY
                    : Missing.state(have, VoiceId.MODEL_SIZE);
            modelRow(a, card, free, "🎤 Voice ID model",
                    L(a, "Rozpozná tvoj hlas pre citlivé potvrdenia "
                            + "(odtlačok šifrovaný v telefóne). Po "
                            + "stiahnutí zapíš hlas v Proaktivite.",
                            "Recognises your voice for sensitive "
                            + "confirmations (voiceprint encrypted on "
                            + "the phone). Enrol in Proactivity after "
                            + "downloading."),
                    st, have, VoiceId.MODEL_SIZE,
                    VoiceId.isDownloading(),
                    progress -> VoiceId.download(a, en(a),
                            new VoiceId.Progress() {
                        @Override public void onProgress(long d, long t) {
                            postProgress(a, progress, d, t);
                        }
                        @Override public void onDone(boolean ok,
                                                     String msg) {
                            done(a, ok, msg);
                        }
                    }), "proaktivita");
        }

        for (String id : Transcribe.modelIds()) {
            long total = Transcribe.modelTotalSize(id);
            long have = Transcribe.downloadedBytes(a, id);
            int st = Transcribe.modelReady(a, id) ? Missing.READY
                    : Missing.state(have, total);
            modelRow(a, card, free,
                    "🎙 Whisper " + id + L(a, " (prepis nahrávok)",
                            " (transcription)"),
                    Transcribe.BASE.equals(id)
                            ? L(a, "Offline prepis, pre slovenčinu lepší "
                                    + "(SK experimentálne, EN dobré).",
                                    "Offline transcription, better for "
                                    + "Slovak (SK experimental, EN good).")
                            : L(a, "Offline prepis, menší a rýchlejší, "
                                    + "slovenčina slabšia.",
                                    "Offline transcription, smaller and "
                                    + "faster, weaker Slovak."),
                    st, have, total, Transcribe.isDownloading(),
                    progress -> Transcribe.download(a, id, en(a),
                            new Transcribe.Progress() {
                        @Override public void onProgress(long d, long t) {
                            postProgress(a, progress, d, t);
                        }
                        @Override public void onDone(boolean ok,
                                                     String msg) {
                            done(a, ok, msg);
                        }
                    }), "prepis");
        }
        a.content.addView(card);
    }

    private interface Starter { void start(TextView progress); }

    private static void modelRow(MainActivity a, LinearLayout card,
                                 long free, String title, String desc,
                                 int state, long have, long total,
                                 boolean downloading, Starter starter,
                                 String detailScreen) {
        card.addView(a.text(title + " · " + Missing.sizeText(total),
                14, MainActivity.TEXT, true));
        card.addView(a.text(desc, 12, MainActivity.MUTED, false));
        int color = state == Missing.READY
                ? Color.rgb(90, 230, 140)
                : state == Missing.PARTIAL
                        ? Color.rgb(255, 190, 90) : MainActivity.MUTED;
        card.addView(a.text(Missing.stateText(en(a), state, have, total)
                + (downloading
                        ? L(a, " · sťahuje sa…", " · downloading…") : ""),
                13, color, true));
        TextView progress = a.text("", 13, a.accent(), true);
        card.addView(progress);
        LinearLayout row = a.row();
        if (state != Missing.READY) {
            Button dl = a.button(state == Missing.PARTIAL
                    ? L(a, "Pokračovať v sťahovaní", "Resume download")
                    : L(a, "Stiahnuť", "Download"), true);
            dl.setOnClickListener(v -> {
                if (!Missing.fits(freeBytes(a), have, total)) {
                    a.toast(L(a, "Málo voľného miesta: treba ešte "
                            + Missing.sizeText(total - have) + ".",
                            "Not enough free space: still needs "
                            + Missing.sizeText(total - have) + "."));
                    return;
                }
                progress.setText(L(a, "Sťahujem…", "Downloading…"));
                starter.start(progress);
            });
            row.addView(dl);
        }
        Button detail = a.button(L(a, "Detail", "Details"), false);
        detail.setOnClickListener(v -> a.showScreen(detailScreen));
        row.addView(detail);
        card.addView(row);
    }

    private static long lastPost = 0;
    private static void postProgress(MainActivity a, TextView progress,
                                     long d, long t) {
        long now = System.currentTimeMillis();
        if (now - lastPost < 400 && d < t) return;
        lastPost = now;
        a.ui.post(() -> progress.setText(
                Missing.sizeText(d) + " / " + Missing.sizeText(t)
                + (t > 0 ? " (" + (d * 100 / t) + " %)" : "")));
    }

    private static void done(MainActivity a, boolean ok, String msg) {
        a.ui.post(() -> {
            a.toast(msg);
            a.store.log(ok ? "hotové" : "zlyhalo", "Čo chýba: " + msg);
            if ("chyba".equals(a.currentScreen)) a.showScreen("chyba");
        });
    }

    // ---------------- checklist ----------------
    private static void buildChecklist(MainActivity a, int modelsReady,
                                       int connOn) {
        LinearLayout card = a.card(L(a,
                "CHECKLIST " + AppVersion.NAME
                        + " — MÁME / ČIASTOČNE / CHÝBA",
                "CHECKLIST " + AppVersion.NAME
                        + " — HAVE / PARTIAL / MISSING"));
        boolean wake = WakeService.running && WakeService.listeningNow;
        boolean gemini = ConnectorTools.connected(a, "gemini");
        boolean google = ConnectorTools.connected(a, "google");
        boolean youtube = ConnectorTools.connected(a, "youtube");
        boolean access = AccessService.isEnabled(a);
        boolean notif = NotifService.isEnabled(a);
        card.addView(a.text(L(a,
                "✅ MÁME\n"
                + "• Tvár kovová hlava + lip-sync, hlas SK/EN, HUD\n"
                + "• AI a kľúče: OpenRouter/NVIDIA/Google free, "
                + "Claude/OpenAI paid len zapnuté, offline záloha; "
                + "Google kľúč " + (gemini ? "pripojený" : "CHÝBA v appke")
                + "\n• Google: " + (google ? "pripojený" : "nepripojený")
                + " · YouTube: " + (youtube ? "pripojený" : "nepripojený")
                + "\n• Konektory pripojené: " + connOn + "/"
                + Connectors.ALL.length + " (zoznam nižšie)\n"
                + "• Modely stiahnuté: " + modelsReady + "/4 skupiny "
                + "(vyššie)\n"
                + "• Wake word: " + (wake ? "práve počúva"
                        : "nepočúva — diagnostika vo Wake obrazovke")
                + "\n• Ovládanie appiek (Accessibility): "
                + (access ? "zapnuté" : "vypnuté (zapínaš ty v nastaveniach)")
                + "\n• Notifikácie čítanie: " + (notif ? "zapnuté" : "vypnuté")
                + "\n• Pamäť Cerebro, rutiny, briefing, Sentry, oči "
                + "(OCR/QR), Pilot, PC párovanie, Hacker/Štít/CS2 "
                + "otváranie modulov\n\n"
                + "◐ ČIASTOČNE\n"
                + "• Štít stav/log a CS2 pumpy: bez verejného API, "
                + "čísla zostávajú v Hacker Appke\n"
                + "• Platený hovor: Twilio pripravené, bez vlastného "
                + "účtu/tokenu nefunguje\n"
                + "• Browser rezervácie: posledný krok (odoslať/"
                + "zaplatiť) vždy ty\n"
                + "• Full-duplex prerušenie, Voice ID, gestá: "
                + "experimentálne, hluk/batéria\n"
                + "• Offline mozog a Whisper SK: slabšie než Gemini/EN\n\n"
                + "○ CHÝBA / NEJDE NA MOBILE\n"
                + "• Live test " + AppVersion.NAME + " tvojím hlasom na telefóne (wake, "
                + "zamknutá obrazovka, falošné zobudenia, batéria)\n"
                + "• Generovaný kód ako nástroj: vedome nikdy, len "
                + "dátové makrá so schválením\n"
                + "• AppFunctions iných appiek, reálny hovor bez "
                + "plateného čísla, ovládanie PC bez PC agenta",
                "✅ HAVE\n"
                + "• Metal face + lip-sync, SK/EN voice, HUD\n"
                + "• AI and keys: OpenRouter/NVIDIA/Google free, "
                + "Claude/OpenAI paid only while on, offline fallback; "
                + "Google key " + (gemini ? "connected" : "MISSING in app")
                + "\n• Google: " + (google ? "connected" : "not connected")
                + " · YouTube: " + (youtube ? "connected" : "not connected")
                + "\n• Connectors connected: " + connOn + "/"
                + Connectors.ALL.length + " (list below)\n"
                + "• Model groups downloaded: " + modelsReady + "/4 "
                + "(above)\n"
                + "• Wake word: " + (wake ? "listening now"
                        : "not listening — diagnostics in Wake screen")
                + "\n• App control (Accessibility): "
                + (access ? "on" : "off (you enable it in settings)")
                + "\n• Notification reading: " + (notif ? "on" : "off")
                + "\n• Cerebro memory, routines, briefing, Sentry, "
                + "eyes (OCR/QR), Pilot, PC pairing, Hacker/Štít/CS2 "
                + "module opening\n\n"
                + "◐ PARTIAL\n"
                + "• Štít status/log and CS2 pumps: no public API, "
                + "numbers stay in Hacker Appka\n"
                + "• Paid calls: Twilio ready, needs your own "
                + "account/token\n"
                + "• Browser bookings: final step always yours\n"
                + "• Full-duplex interruption, Voice ID, gestures: "
                + "experimental, noise/battery\n"
                + "• Offline brain and Whisper SK: weaker than "
                + "Gemini/EN\n\n"
                + "○ MISSING / NOT POSSIBLE ON MOBILE\n"
                + "• Live test of " + AppVersion.NAME + " with your voice on the phone "
                + "(wake, locked screen, false wakes, battery)\n"
                + "• Generated code as a tool: deliberately never, "
                + "only approved data macros\n"
                + "• Other apps' AppFunctions, real calls without a "
                + "paid number, PC control without a PC agent"),
                13, MainActivity.TEXT, false));
        // video checklist, honest states updated in 6.5
        card.addView(a.text(L(a,
                "\n🎬 VIDEO CHECKLIST (" + AppVersion.NAME + ")\n",
                "\n🎬 VIDEO CHECKLIST (" + AppVersion.NAME + ")\n")
                + Video60.checklistText(en(a)),
                13, MainActivity.TEXT, false));
        Button video = a.button(L(a, "🎬 Video 6.0",
                "🎬 Video 6.0"), true);
        video.setOnClickListener(v -> a.showScreen("video60"));
        card.addView(video);
        a.content.addView(card);
    }

    // ---------------- connectors ----------------
    private static void buildConnectors(MainActivity a) {
        LinearLayout card = a.card(L(a, "KONEKTORY — PRIPOJENÉ / CHÝBA",
                "CONNECTORS — CONNECTED / MISSING"));
        card.addView(a.text(L(a,
                "Pripojenie a kľúče rieš v Centre prepojení (tlačidlo "
                        + "pri každom). Citlivé akcie vždy čakajú na "
                        + "tvoje potvrdenie.",
                "Connect and enter keys in the Connections centre "
                        + "(button on each). Sensitive actions always "
                        + "wait for your confirmation."),
                12, MainActivity.MUTED, false));
        for (Connectors.Conn c : Connectors.ALL) {
            boolean enabled = a.store.getBool("connector_" + c.key, true);
            boolean connected = ConnectorTools.connected(a, c.key);
            String err = a.store.get("conn_err_" + c.key, "");
            String status = !enabled
                    ? L(a, "○ Vypnuté", "○ Switched off")
                    : connected
                            ? L(a, "● Pripojené", "● Connected")
                                    + (err.isEmpty() ? ""
                                            : L(a, ", posledná chyba: ",
                                                    ", last error: ") + err)
                            : L(a, "○ Chýba / nepripojené",
                                    "○ Missing / not connected")
                                    + (err.isEmpty() ? "" : " — " + err);
            int color = connected && enabled
                    ? Color.rgb(90, 230, 140) : MainActivity.MUTED;
            card.addView(a.text(c.icon + " " + c.title + " — " + status,
                    13, color, true));
            card.addView(a.text(L(a, "Treba: ", "Needs: ") + c.needs,
                    12, MainActivity.MUTED, false));
        }
        Button open = a.button(L(a, "Otvoriť Centrum prepojení",
                "Open Connections centre"), true);
        open.setOnClickListener(v -> a.showScreen("prepojenia"));
        card.addView(open);
        a.content.addView(card);
    }
}
