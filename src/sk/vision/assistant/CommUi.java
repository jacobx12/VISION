package sk.vision.assistant;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.SpeechRecognizer;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** 4.2 communication diagnostics in one place (Používateľ: "poviem ultron
 *  a nereaguje"): every link of the chain — wake model, microphone,
 *  foreground wake fallback, background service, gates, STT, TTS,
 *  conversation loop — with its state and a fix button, live tests
 *  (wake meter, mic, STT, TTS) and a copyable communication log. */
public final class CommUi {
    private CommUi() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    public static void build(MainActivity a) {
        boolean ready = WakeWord.isReady(a);
        boolean mic = a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean bgOn = WakeWord.enabled(a.store);
        boolean fgOn = WakeWord.fgEnabled(a.store);
        boolean running = WakeService.running;
        long now = System.currentTimeMillis();
        long pauseUntil = a.store.getLong("wake_pause_until", 0);
        PowerManager pm = (PowerManager)
                a.getSystemService(Context.POWER_SERVICE);
        boolean battery = pm != null
                && pm.isIgnoringBatteryOptimizations(a.getPackageName());
        boolean sttAvail = SpeechRecognizer.isRecognitionAvailable(a);
        AudioManager am = (AudioManager)
                a.getSystemService(Context.AUDIO_SERVICE);
        int vol = am == null ? -1
                : am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int volMax = am == null ? 0
                : am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);

        LinearLayout head = a.card(L(a, "🎙 KOMUNIKÁCIA — DIAGNOSTIKA",
                "🎙 COMMUNICATION — DIAGNOSTICS"));
        boolean canWake = ready && mic && (fgOn || bgOn);
        head.addView(a.text(canWake
                ? L(a, "✅ Povedz „"+WakeWord.word(a.store)+"“ — v appke počúvam vždy"
                        + (bgOn ? ", na pozadí tiež." : " (pozadie je "
                        + "vypnuté, zapneš nižšie)."),
                        "✅ Say “"+WakeWord.word(a.store)+"” — I listen in the app always"
                        + (bgOn ? ", in background too." : " (background "
                        + "is off, switch it on below)."))
                : L(a, "❌ „"+WakeWord.word(a.store)+"“ teraz nezachytím. Oprav kroky "
                        + "s ❌ nižšie, každý má tlačidlo.",
                        "❌ I cannot catch “"+WakeWord.word(a.store)+"” right now. Fix the "
                        + "❌ steps below, each has a button."),
                14, canWake ? Color.rgb(90, 230, 140)
                        : Color.rgb(255, 120, 120), true));
        a.content.addView(head);

        LinearLayout chain = a.card(L(a, "REŤAZ KOMUNIKÁCIE",
                "COMMUNICATION CHAIN"));
        row(a, chain, ready,
                L(a, "1. Wake model stiahnutý (" + WakeWord.sizeText()
                        + ") — " + WakeWord.fileStates(a),
                        "1. Wake model downloaded (" + WakeWord.sizeText()
                        + ") — " + WakeWord.fileStates(a)),
                ready ? null : L(a, "Stiahnuť model", "Download model"),
                () -> a.showScreen("chyba"));
        row(a, chain, mic,
                L(a, "2. Mikrofón povolený (Xiaomi: „Povoliť vždy“)",
                        "2. Microphone allowed (Xiaomi: “Allow always”)"),
                L(a, mic ? "Nastavenia appky" : "Povoliť mikrofón",
                        mic ? "App settings" : "Allow microphone"),
                () -> {
                    if (!mic) a.requestPermissions(new String[]{
                            Manifest.permission.RECORD_AUDIO,
                            Manifest.permission.POST_NOTIFICATIONS}, 602);
                    else openAppSettings(a);
                });
        Switch fg = new Switch(a);
        fg.setText(L(a, "3. Wake v appke na popredí (záloha bez "
                + "pozadia, vysoká citlivosť)",
                "3. Wake in the app foreground (fallback without "
                + "background, high sensitivity)"));
        fg.setTextColor(MainActivity.TEXT);
        fg.setChecked(fgOn);
        fg.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool("wake_fg_enabled", checked);
            if (checked) WakeService.ensureForeground(a);
            else if (!bgOn) WakeService.stop(a);
            a.ui.postDelayed(() -> a.showScreen("komunikacia"), 600);
        });
        chain.addView(fg);
        row(a, chain, bgOn,
                L(a, "4. Wake na pozadí (zamknutá obrazovka): "
                        + (bgOn ? "zapnuté" : "vypnuté"),
                        "4. Background wake (locked screen): "
                        + (bgOn ? "on" : "off")),
                L(a, bgOn ? "Nastavenia wake" : "Zapnúť pozadie",
                        bgOn ? "Wake settings" : "Turn background on"),
                () -> {
                    if (bgOn) { a.showScreen("wakeword"); return; }
                    if (!ready) {
                        a.toast(L(a, "Najprv stiahni model (krok 1).",
                                "Download the model first (step 1)."));
                        return;
                    }
                    if (!mic) {
                        a.requestPermissions(new String[]{
                                Manifest.permission.RECORD_AUDIO,
                                Manifest.permission.POST_NOTIFICATIONS}, 602);
                        return;
                    }
                    a.store.putBool("wake_enabled", true);
                    a.store.putBool("wake_paused_manual", false);
                    a.store.putLong("wake_pause_until", 0);
                    WakeService.start(a);
                    a.ui.postDelayed(() -> a.showScreen("komunikacia"),
                            800);
                });
        row(a, chain, running,
                L(a, "5. Wake služba beží" + (running
                        ? (WakeService.listeningNow
                                ? " a práve počúva"
                                : ", brána: " + WakeService.gateReason)
                        : " — Xiaomi ju mohlo zabiť"),
                        "5. Wake service running" + (running
                                ? "" : " — Xiaomi may have killed it")),
                L(a, "Spustiť / reštartovať", "Start / restart"),
                () -> {
                    a.store.putBool("wake_paused_manual", false);
                    a.store.putLong("wake_pause_until", 0);
                    if (running) {
                        WakeService.stop(a);
                        a.ui.postDelayed(() -> {
                            WakeService.ensureForeground(a);
                            if (WakeWord.enabled(a.store)) {
                                WakeService.start(a);
                            }
                            a.ui.postDelayed(
                                    () -> a.showScreen("komunikacia"), 800);
                        }, 700);
                    } else {
                        WakeService.ensureForeground(a);
                        if (bgOn) WakeService.start(a);
                        a.ui.postDelayed(
                                () -> a.showScreen("komunikacia"), 800);
                    }
                });
        boolean gateFree = pauseUntil <= now
                && !a.store.getBool("wake_paused_manual", false)
                && !(WakeWord.respectQuiet(a.store)
                        && WakeWord.inQuietHours(a.store))
                && !WakeWord.screenOffOnly(a.store);
        row(a, chain, gateFree,
                L(a, "6. Brány voľné (echo pauza"
                        + (pauseUntil > now
                                ? " ešte " + ((pauseUntil - now) / 1000)
                                        + " s" : " nie")
                        + ", pozastavené: "
                        + (a.store.getBool("wake_paused_manual", false)
                                ? "áno" : "nie")
                        + ", tiché hodiny pre wake: "
                        + (WakeWord.respectQuiet(a.store) ? "áno" : "nie")
                        + ", len zhasnutá obrazovka: "
                        + (WakeWord.screenOffOnly(a.store) ? "áno" : "nie")
                        + ")",
                        "6. Gates free (echo pause, manual pause, quiet "
                        + "hours, screen-off-only)"),
                gateFree ? null : L(a, "Uvoľniť všetky brány",
                        "Clear all gates"),
                () -> {
                    a.store.putLong("wake_pause_until", 0);
                    a.store.putBool("wake_paused_manual", false);
                    a.store.putBool("wake_quiet", false);
                    a.store.putBool("wake_screen_off_only", false);
                    WakeService.ensureForeground(a);
                    a.showScreen("komunikacia");
                });
        row(a, chain, battery,
                L(a, "7. Batéria bez obmedzení (Xiaomi inak službu "
                        + "na pozadí zabije; Autostart skontroluj "
                        + "ručne v nastaveniach appky)",
                        "7. Battery unrestricted (Xiaomi kills the "
                        + "background service otherwise; check Autostart "
                        + "manually in app settings)"),
                battery ? L(a, "Nastavenia appky", "App settings")
                        : L(a, "Povoliť", "Allow"),
                () -> {
                    if (battery) { openAppSettings(a); return; }
                    try {
                        a.startActivity(new Intent(Settings
                                .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + a.getPackageName())));
                    } catch (Exception e) { openAppSettings(a); }
                });
        row(a, chain, sttAvail,
                L(a, "8. Rozpoznávanie reči (STT "
                        + ("en".equals(a.lang()) ? "en-US" : "sk-SK")
                        + "): " + (sttAvail ? "dostupné" : "NEDOSTUPNÉ "
                        + "— treba Google rozpoznávanie v telefóne"),
                        "8. Speech recognition (STT): "
                        + (sttAvail ? "available" : "UNAVAILABLE")),
                null, null);
        row(a, chain, a.ttsReady && !a.ttsSlovakMissing && vol > 0,
                L(a, "9. Hlas (TTS): "
                        + (a.ttsReady ? "pripravený" : "štartuje/chýba")
                        + (a.ttsSlovakMissing
                                ? ", slovenský hlas chýba (záloha)" : "")
                        + ", hlasitosť médií " + vol + "/" + volMax
                        + ", odpovede nahlas: "
                        + (a.store.voiceOn() ? "áno" : "NIE"),
                        "9. Voice (TTS): "
                        + (a.ttsReady ? "ready" : "starting/missing")
                        + ", media volume " + vol + "/" + volMax),
                L(a, "Nastavenia hlasu", "Voice settings"),
                () -> a.showScreen("nastavenia"));
        row(a, chain, a.store.getBool("continuous_mode", true),
                L(a, "10. Kontinuálny rozhovor: "
                        + (a.store.getBool("continuous_mode", true)
                                ? "zapnutý" : "vypnutý")
                        + " · prerušenie hlasom (barge-in): "
                        + (a.store.getBool("barge_in", false)
                                ? "zapnuté" : "vypnuté (ťukni na tvár)"),
                        "10. Continuous conversation: "
                        + (a.store.getBool("continuous_mode", true)
                                ? "on" : "off")),
                null, null);
        Button refresh = a.button(L(a, "↻ Obnoviť diagnostiku",
                "↻ Refresh diagnostics"), true);
        refresh.setOnClickListener(v -> a.showScreen("komunikacia"));
        chain.addView(refresh);
        a.content.addView(chain);

        buildTests(a, ready, mic);
        buildLog(a);
    }

    private static void buildTests(MainActivity a, boolean ready,
                                   boolean mic) {
        LinearLayout test = a.card(L(a, "ŽIVÉ TESTY", "LIVE TESTS"));
        TextView out = a.text(L(a, "Vyber test nižšie.",
                "Pick a test below."), 13, MainActivity.TEXT, false);
        test.addView(out);
        TextView level = a.text(L(a, "Merač: —", "Level: —"), 14,
                a.accent(), true);
        test.addView(level);

        Button wakeTest = a.button(L(a, "🎙 Test wake wordu (povedz "
                + "„"+WakeWord.word(a.store)+"“)", "🎙 Wake word test (say “"+WakeWord.word(a.store)+"”)"), true);
        wakeTest.setOnClickListener(v -> {
            if (!ready) {
                out.setText(L(a, "❌ Najprv stiahni wake model (krok 1).",
                        "❌ Download the wake model first (step 1)."));
                return;
            }
            if (!mic) {
                a.requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.POST_NOTIFICATIONS}, 602);
                out.setText(L(a, "❌ Povoľ mikrofón a skús znova.",
                        "❌ Allow the microphone and try again."));
                return;
            }
            if(a.sttPending||a.listening){a.toast("Najprv dokonči rozpoznávanie reči.");return;}
            WakeService.testPeak=0;WakeService.testSamples=0;
            final long startedAt = System.currentTimeMillis();
            a.store.putLong("wake_test_until", startedAt + 35000);
            a.store.putLong("wake_pause_until", 0);
            if (!WakeService.start(a)) {
                out.setText("❌ " + WakeService.lastError);
                return;
            }
            out.setText(L(a, "Počúvam 30 s… povedz „"+WakeWord.word(a.store)+"“.",
                    "Listening 30 s… say “"+WakeWord.word(a.store)+"”."));
            Runnable[] poll = new Runnable[1];
            poll[0] = () -> {
                if(a.store.getLong("wake_test_until",0)!=startedAt+35000)return;
                int bars = (int) (WakeService.lastLevel * 20);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 20; i++) {
                    sb.append(i < bars ? "█" : "░");
                }
                level.setText(L(a, "Merač: ", "Level: ") + sb
                        + (WakeService.running
                                ? L(a, " · služba beží", " · running")
                                : L(a, " · služba NEBEŽÍ",
                                        " · NOT running")));
                if (WakeService.lastWakeAt >= startedAt) {
                    a.store.putLong("wake_test_until", 0);
                    out.setText(L(a, "✅ Zachytené: ",
                            "✅ Detected: ") + WakeService.lastLabel
                            + L(a, ". Wake word funguje.",
                                    ". Wake word works."));
                    CommLog.add(a, "TEST wake ✅ " + WakeService.lastLabel);
                    if (!WakeWord.enabled(a.store)
                            && !WakeWord.fgEnabled(a.store)) {
                        WakeService.stop(a);
                    }
                    return;
                }
                if (System.currentTimeMillis() - startedAt > 30000) {
                    a.store.putLong("wake_test_until", 0);
                    String message=WakeService.testSamples==0?
                        L(a,"Test nedostal zvukové dáta.","No audio samples received."):
                        WakeService.testPeak<0.015f?
                        L(a,"Zvuk bol veľmi slabý. Skontroluj mikrofón.","Audio was very quiet."):
                        L(a,"Zachytil som zvuk, ale nerozpoznal som slovo „"+WakeWord.word(a.store)+"“.","Audio received, but no wake word match.");
                    out.setText(message+" • "+WakeService.lastError);
                    CommLog.add(a, "TEST wake ⏱ nič, chyba="
                            + WakeService.lastError);
                    if (!WakeWord.enabled(a.store)
                            && !WakeWord.fgEnabled(a.store)) {
                        WakeService.stop(a);
                    }
                    return;
                }
                a.ui.postDelayed(poll[0], 150);
            };
            a.ui.postDelayed(poll[0], 400);
        });
        test.addView(wakeTest);

        Button micTest = a.button(L(a, "🎤 Test mikrofónu (3 s)",
                "🎤 Microphone test (3 s)"), false);
        micTest.setOnClickListener(v -> {
            if (!mic) {
                a.requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO}, 602);
                out.setText(L(a, "❌ Povoľ mikrofón a skús znova.",
                        "❌ Allow the microphone and try again."));
                return;
            }
            if(a.sttPending||a.listening){a.toast("Najprv dokonči rozpoznávanie reči.");return;}
            a.store.putLong("wake_test_until",0);
            // pause wake so the test owns the mic
            WakeWord.pauseExact(a, 6000);
            out.setText(L(a, "Hovor niečo… meriam 3 s.",
                    "Say something… measuring 3 s."));
            new Thread(() -> {
                double peak = 0;
                AudioRecord r = null;
                try {
                    for(int wait=0;wait<20&&WakeService.micHeld;wait++)Thread.sleep(60);
                    if(WakeService.micHeld)throw new IllegalStateException("Mikrofón je obsadený");
                    int min = AudioRecord.getMinBufferSize(16000,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT);
                    r = new AudioRecord(
                            MediaRecorder.AudioSource.VOICE_RECOGNITION,
                            16000, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            Math.max(min, 16000));
                    r.startRecording();
                    short[] pcm = new short[1600];
                    long end = System.currentTimeMillis() + 3000;
                    while (System.currentTimeMillis() < end) {
                        int read = r.read(pcm, 0, pcm.length);
                        double sum = 0;
                        for (int i = 0; i < Math.max(0, read); i++) {
                            sum += (double) pcm[i] * pcm[i];
                        }
                        double rms = read > 0
                                ? Math.sqrt(sum / read) / 32768.0 : 0;
                        peak = Math.max(peak, rms);
                        final double p = peak;
                        a.ui.post(() -> level.setText(
                                L(a, "Merač mikrofónu: ",
                                        "Mic level: ")
                                + String.format(java.util.Locale.ROOT,
                                        "%.3f", p)));
                    }
                } catch (Exception e) {
                    peak = -1;
                } finally {
                    try {
                        if (r != null) { r.stop(); r.release(); }
                    } catch (Exception ignored) {}
                }
                final double p = peak;
                WakeWord.pauseExact(a, 500);
                CommLog.add(a, "TEST mikrofón peak="
                        + String.format(java.util.Locale.ROOT, "%.3f", p));
                a.ui.post(() -> out.setText(p < 0
                        ? L(a, "❌ Mikrofón sa nepodarilo otvoriť.",
                                "❌ Could not open the microphone.")
                        : p > 0.01
                                ? L(a, "✅ Mikrofón funguje (peak "
                                        + String.format(
                                                java.util.Locale.ROOT,
                                                "%.3f", p) + ").",
                                        "✅ Microphone works.")
                                : L(a, "⚠ Mikrofón je takmer tichý "
                                        + "(peak " + String.format(
                                                java.util.Locale.ROOT,
                                                "%.3f", p)
                                        + ") — povolenie „Povoliť vždy“ "
                                        + "alebo iná appka drží mikrofón.",
                                        "⚠ Microphone almost silent.")));
            }).start();
        });
        test.addView(micTest);

        Button sttTest = a.button(L(a, "🗣 Test rozpoznávania (STT)",
                "🗣 Speech recognition test (STT)"), false);
        sttTest.setOnClickListener(v -> {
            out.setText(L(a, "Počkaj na „Počúvam“ a povedz vetu po slovensky.",
                    "Listening… say a sentence."));
            a.startListeningRaw(heard -> {
                CommLog.add(a, "TEST STT ✅ (" + heard.length()
                        + " znakov)");
                out.setText(L(a, "✅ STT počulo: „", "✅ STT heard: “")
                        + heard + "“");
            });
        });
        test.addView(sttTest);

        Button ttsTest = a.button(L(a, "🔊 Test hlasu (TTS)",
                "🔊 Voice test (TTS)"), false);
        ttsTest.setOnClickListener(v -> {
            CommLog.add(a, "TEST TTS");
            a.speakRequested(en(a)
                    ? "Communication test. I can hear you and I can speak."
                    : "Test komunikácie. Počujem ťa a viem hovoriť.",
                    true);
            out.setText(L(a, "🔊 Ak si ma počul, hlas funguje. "
                    + "Ak nie, skontroluj hlasitosť médií a krok 9.",
                    "🔊 If you heard me, voice works."));
        });
        test.addView(ttsTest);
        a.content.addView(test);
    }

    private static void buildLog(MainActivity a) {
        LinearLayout log = a.card(L(a, "LOG KOMUNIKÁCIE",
                "COMMUNICATION LOG"));
        log.addView(a.text(CommLog.text(a.store), 12,
                MainActivity.MUTED, false));
        LinearLayout r = a.row();
        Button copy = a.button(L(a, "Kopírovať log komunikácie",
                "Copy communication log"), true);
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager)
                    a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("comm log",
                        "VISION komunikácia\n"
                        + "model=" + WakeWord.isReady(a)
                        + " fg=" + WakeWord.fgEnabled(a.store)
                        + " bg=" + WakeWord.enabled(a.store)
                        + " running=" + WakeService.running
                        + " listening=" + WakeService.listeningNow
                        + " gate=" + WakeService.gateReason
                        + " word="+WakeWord.word(a.store)+" KWS=" + WakeService.lexiconInfo
                        + " wakeTestMs=" + WakeService.testSamples/16
                        + " wakePeak=" + WakeService.testPeak
                        + " micHeld=" + WakeService.micHeld
                        + " err=" + WakeService.lastError + "\n"
                        + CommLog.text(a.store)));
                a.toast(L(a, "Log skopírovaný — pošli mi ho, ak "
                        + "niečo nefunguje.",
                        "Log copied — send it to me if something fails."));
            }
        });
        r.addView(copy);
        Button wakeSettings = a.button(L(a, "Nastavenia wake wordu",
                "Wake word settings"), false);
        wakeSettings.setOnClickListener(v -> a.showScreen("wakeword"));
        r.addView(wakeSettings);
        log.addView(r);
        a.content.addView(log);
    }

    private static void row(MainActivity a, LinearLayout card,
                            boolean ok, String label, String fixLabel,
                            Runnable fix) {
        card.addView(a.text((ok ? "✅ " : "❌ ") + label, 13,
                ok ? MainActivity.TEXT : Color.rgb(255, 150, 130), false));
        if (fixLabel != null && fix != null) {
            Button b = a.button(fixLabel, true);
            b.setOnClickListener(v -> fix.run());
            card.addView(b);
        }
    }

    private static void openAppSettings(MainActivity a) {
        try {
            a.startActivity(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            a.toast(L(a, "Nepodarilo sa otvoriť.",
                    "Could not open."));
        }
    }
}
