package sk.vision.assistant;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.app.NotificationManager;
import android.content.Context;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Wake word settings screen (v2.4): download the offline KWS model,
 *  switch the background listener on/off, pick the word, sensitivity,
 *  quiet hours, screen-off-only, wake action, live test with level
 *  meter, wake log and stats, Xiaomi guidance and privacy notes. */
public final class WakeUi {
    private WakeUi() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    public static void build(MainActivity a) {
        boolean ready = WakeWord.isReady(a);
        boolean enabled = WakeWord.enabled(a.store);
        boolean running = WakeService.running;

        LinearLayout head = a.card(L(a, "WAKE WORD NA POZADÍ",
                "BACKGROUND WAKE WORD"));
        String status = !ready
                ? L(a, "○ Model ešte nie je stiahnutý",
                        "○ Model not downloaded yet")
                : running
                        ? L(a, "● Počúvam offline", "● Listening offline")
                        : enabled
                                ? L(a, "○ Zapnuté, služba práve nebeží",
                                        "○ Enabled, service not running now")
                                : L(a, "○ Vypnuté", "○ Off");
        if (!WakeService.lastError.isEmpty() && !running) {
            status += " · " + WakeService.lastError;
        }
        head.addView(a.text(status, 14,
                running ? Color.rgb(90, 230, 140) : MainActivity.MUTED, true));
        head.addView(a.text(L(a,
                "Povieš „"+WakeWord.word(a.store)+"“ aj so zamknutou "
                + "obrazovkou a asistent sa zobudí a počúva príkaz. "
                + "Rozpoznávanie beží offline priamo v telefóne "
                + "(sherpa-onnx, model " + WakeWord.sizeText() + "). "
                + "Súkromie: počúva sa len wake slovo, nahrávky sa "
                + "neukladajú ani nikam neposielajú, službu vieš "
                + "kedykoľvek vypnúť tu alebo v notifikácii.",
                "Say “"+WakeWord.word(a.store)+"” even with the screen locked "
                + "and the assistant wakes and listens for a command. "
                + "Recognition runs offline on the phone (sherpa-onnx, "
                + WakeWord.sizeText() + " model). Privacy: only the wake "
                + "word is listened for, nothing is recorded, stored or "
                + "sent anywhere, and you can switch it off any time "
                + "here or in the notification."),
                13, MainActivity.TEXT, false));
        head.addView(a.text(WakeWord.statsText(a.store, en(a)), 12,
                MainActivity.MUTED, false));
        a.content.addView(head);
        buildDiagnostics(a);

        // ---- model ----
        LinearLayout model = a.card(L(a, "MODEL (OFFLINE)",
                "MODEL (OFFLINE)"));
        long done = WakeWord.downloadedBytes(a);
        model.addView(a.text(ready
                ? L(a, "Model je stiahnutý a overený (SHA-256), "
                        + WakeWord.sizeText() + ".",
                        "Model downloaded and verified (SHA-256), "
                        + WakeWord.sizeText() + ".")
                : L(a, "Na stiahnutie: " + WakeWord.sizeText()
                        + " (encoder/decoder/joiner/tokens, Apache-2.0). "
                        + "Stiahnuté: " + (done / 1000000) + " MB. "
                        + "Sťahovanie vie pokračovať po prerušení a "
                        + "každý súbor sa overí SHA-256.",
                        "Download size: " + WakeWord.sizeText()
                        + " (encoder/decoder/joiner/tokens, Apache-2.0). "
                        + "Downloaded: " + (done / 1000000) + " MB. "
                        + "Resumable, every file SHA-256 verified."),
                13, MainActivity.TEXT, false));
        TextView progress = a.text("", 13, a.accent(), true);
        model.addView(progress);
        LinearLayout mrow = a.row();
        Button dl = a.button(ready
                ? L(a, "Stiahnuť znova", "Download again")
                : L(a, "Stiahnuť model", "Download model"), true);
        dl.setOnClickListener(v -> {
            if (WakeWord.isDownloading()) {
                WakeWord.pauseDownload();
                a.toast(L(a, "Sťahovanie pozastavené.",
                        "Download paused."));
                return;
            }
            WakeWord.download(a, en(a), new WakeWord.Progress() {
                @Override public void onProgress(long d, long t) {
                    a.ui.post(() -> progress.setText(
                            (d / 1000000) + " / " + (t / 1000000) + " MB ("
                            + (t == 0 ? 0 : d * 100 / t) + " %)"));
                }
                @Override public void onDone(boolean ok, String msg) {
                    a.ui.post(() -> {
                        a.toast(msg);
                        a.store.log(ok ? "hotové" : "zlyhalo",
                                "Wake model: " + msg);
                        a.showScreen("wakeword");
                    });
                }
            });
            a.toast(L(a, "Sťahujem wake model…",
                    "Downloading wake model…"));
        });
        mrow.addView(dl);
        Button imp = a.button(L(a, "Importovať", "Import"), false);
        imp.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            try {
                a.startActivityForResult(i, MainActivity.REQ_WAKE_IMPORT);
            } catch (Exception e) {
                a.toast(L(a, "Výber súboru sa nepodarilo otvoriť.",
                        "Could not open the file picker."));
            }
        });
        mrow.addView(imp);
        if (ready || done > 0) {
            Button del = a.button(L(a, "Zmazať model",
                    "Delete model"), false);
            del.setOnClickListener(v -> a.confirm(
                    L(a, "Zmazať wake model?", "Delete wake model?"),
                    L(a, "Wake word prestane fungovať, kým model "
                            + "znova nestiahneš.",
                            "Wake word will stop working until you "
                            + "download the model again."),
                    () -> {
                        WakeService.stop(a);
                        a.store.putBool("wake_enabled", false);
                        WakeWord.deleteModel(a);
                        a.showScreen("wakeword");
                    }));
            mrow.addView(del);
        }
        model.addView(mrow);
        model.addView(a.text(L(a,
                "Import: .zip so súbormi modelu alebo jednotlivý súbor "
                + "(encoder/decoder/joiner/tokens) — každý sa overí "
                + "SHA-256, cudzí súbor odmietnem.",
                "Import: a .zip with the model files or a single file "
                + "(encoder/decoder/joiner/tokens) — each is SHA-256 "
                + "verified, foreign files are refused."),
                12, MainActivity.MUTED, false));
        a.content.addView(model);

        // ---- switch + settings ----
        LinearLayout set = a.card(L(a, "NASTAVENIA", "SETTINGS"));
        Switch on = new Switch(a);
        on.setText(L(a, "Počúvať wake word na pozadí",
                "Listen for wake word in background"));
        on.setTextColor(MainActivity.TEXT);
        on.setChecked(enabled);
        on.setOnCheckedChangeListener((v, checked) -> {
            if (checked && !WakeWord.isReady(a)) {
                a.toast(L(a, "Najprv stiahni model vyššie.",
                        "Download the model above first."));
                on.setChecked(false);
                return;
            }
            if (checked && a.checkSelfPermission(
                    Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.POST_NOTIFICATIONS}, 602);
                a.toast(L(a, "Povoľ mikrofón a zapni znova.",
                        "Allow the microphone and switch on again."));
                on.setChecked(false);
                return;
            }
            a.store.putBool("wake_enabled", checked);
            a.store.putBool("wake_paused_manual", false);
            if (checked) {
                WakeService.start(a);
                a.store.log("hotové", "Wake word zapnutý používateľom.");
            } else {
                WakeService.stop(a);
                a.store.log("hotové", "Wake word vypnutý používateľom.");
            }
            a.ui.postDelayed(() -> a.showScreen("wakeword"), 600);
        });
        set.addView(on);

        Button pick=a.button(L(a,"Aktivačné slovo • ","Wake word • ")+WakeWord.word(a.store),true);
        pick.setOnClickListener(v->chooseWord(a));
        set.addView(pick);
        set.addView(a.text(L(a,"Aktívne je jedno slovo. Po zmene ho vyskúšaj v teste nižšie.",
            "One word is active. Try it in the test below after changing it."),13,MainActivity.MUTED,false));

        set.addView(a.text(L(a, "Citlivosť:", "Sensitivity:"),
                13, MainActivity.MUTED, false));
        LinearLayout srow = a.row();
        String[][] sens = {{"low", L(a, "Nízka", "Low")},
                {"normal", L(a, "Normálna", "Normal")},
                {"high", L(a, "Vysoká", "High")}};
        for (String[] s : sens) {
            Button b = a.button(s[1],
                    s[0].equals(WakeWord.sensitivity(a.store)));
            b.setOnClickListener(v -> {
                a.store.put("wake_sensitivity", s[0]);
                restartIfRunning(a);
                a.showScreen("wakeword");
            });
            srow.addView(b);
        }
        set.addView(srow);
        set.addView(a.text(L(a,
                "Vysoká citlivosť zachytí aj tichšie povedanie, ale "
                + "môže priniesť falošné zobudenia. Nízka je prísnejšia.",
                "High sensitivity catches quieter speech but may bring "
                + "false wakes. Low is stricter."),
                12, MainActivity.MUTED, false));

        Switch quiet = new Switch(a);
        quiet.setText(L(a, "Tiché hodiny rešpektovať (nepočúvať v noci)",
                "Respect quiet hours (no listening at night)"));
        quiet.setTextColor(MainActivity.TEXT);
        quiet.setChecked(WakeWord.respectQuiet(a.store));
        quiet.setOnCheckedChangeListener((v, checked) ->
                a.store.putBool("wake_quiet", checked));
        set.addView(quiet);

        Switch screenOff = new Switch(a);
        screenOff.setText(L(a, "Len keď je obrazovka zhasnutá",
                "Only when the screen is off"));
        screenOff.setTextColor(MainActivity.TEXT);
        screenOff.setChecked(WakeWord.screenOffOnly(a.store));
        screenOff.setOnCheckedChangeListener((v, checked) ->
                a.store.putBool("wake_screen_off_only", checked));
        set.addView(screenOff);

        set.addView(a.text(L(a, "Po zobudení:", "After waking:"),
                13, MainActivity.MUTED, false));
        LinearLayout arow = a.row();
        Button hudBtn = a.button(L(a, "Otvoriť HUD a počúvať",
                "Open HUD and listen"),
                "hud".equals(WakeWord.action(a.store)));
        hudBtn.setOnClickListener(v -> {
            a.store.put("wake_action", "hud");
            a.showScreen("wakeword");
        });
        arow.addView(hudBtn);
        Button voiceBtn = a.button(L(a, "Len počúvať a odpovedať hlasom",
                "Just listen and answer by voice"),
                "voice".equals(WakeWord.action(a.store)));
        voiceBtn.setOnClickListener(v -> {
            a.store.put("wake_action", "voice");
            a.showScreen("wakeword");
        });
        arow.addView(voiceBtn);
        set.addView(arow);
        a.content.addView(set);

        // ---- live test ----
        LinearLayout test = a.card(L(a, "TEST WAKE SLOVA",
                "WAKE WORD TEST"));
        TextView level = a.text(L(a, "Merač: —", "Level: —"),
                14, a.accent(), true);
        test.addView(level);
        TextView result = a.text(L(a,
                "Ťukni Štart testu a povedz „"+WakeWord.word(a.store)+"“.",
                "Tap Start test and say “"+WakeWord.word(a.store)+"”."),
                13, MainActivity.TEXT, false);
        test.addView(result);
        Button startTest = a.button(L(a, "Štart testu", "Start test"), true);
        startTest.setOnClickListener(v -> {
            if (!WakeWord.isReady(a)) {
                a.toast(L(a, "Najprv stiahni model.",
                        "Download the model first."));
                return;
            }
            if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.POST_NOTIFICATIONS}, 602);
                a.toast(L(a, "Povoľ mikrofón a skús znova.",
                        "Allow the microphone and try again."));
                return;
            }
            // 3.6: test mode bypasses quiet hours / screen-off-only /
            // echo pause / manual pause and does NOT flip the master
            // switch, so it cannot silently test nothing at night.
            if(a.sttPending||a.listening){a.toast("Najprv dokonči rozpoznávanie reči.");return;}
            WakeService.testPeak=0;WakeService.testSamples=0;
            final long startedAt = System.currentTimeMillis();
            a.store.putLong("wake_test_until", startedAt + 35000);
            a.store.putLong("wake_pause_until", 0);
            if (!WakeService.start(a)) {
                result.setText(L(a, "❌ Službu sa nepodarilo spustiť: ",
                        "❌ Could not start the service: ")
                        + WakeService.lastError);
                return;
            }
            result.setText(L(a, "Počúvam (test obchádza tiché hodiny "
                    + "aj pauzy)… povedz „"+WakeWord.word(a.store)+"“.",
                    "Listening (test bypasses quiet hours and "
                    + "pauses)… say “"+WakeWord.word(a.store)+"”."));
            Runnable[] poll = new Runnable[1];
            poll[0] = () -> {
                if(a.store.getLong("wake_test_until",0)!=startedAt+35000)return;
                int bars = (int) (WakeService.lastLevel * 20);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 20; i++) sb.append(i < bars ? "█" : "░");
                level.setText(L(a, "Merač: ", "Level: ") + sb
                        + (WakeService.running
                                ? L(a, "  · služba beží", "  · service running")
                                : L(a, "  · služba NEBEŽÍ", "  · service NOT running")));
                if (WakeService.lastWakeAt >= startedAt) {
                    a.store.putLong("wake_test_until", 0);
                    result.setText(L(a, "✅ Zachytené: ",
                            "✅ Detected: ") + WakeService.lastLabel
                            + L(a, ". Wake word funguje — nechaj ho "
                                    + "zapnutý vyššie a skús so zamknutou "
                                    + "obrazovkou.",
                                    ". Wake word works — leave it on "
                                    + "above and try with the screen "
                                    + "locked."));
                    if (!WakeWord.enabled(a.store)) WakeService.stop(a);
                    return;
                }
                if (System.currentTimeMillis() - startedAt > 30000) {
                    a.store.putLong("wake_test_until", 0);
                    result.setText(L(a,
                            "⏱ Nič som nezachytil. Ak sa merač hýbal, "
                            + "mikrofón ide a treba vyššiu citlivosť / "
                            + "povedať bližšie a zreteľnejšie „"+WakeWord.word(a.store)+"“. "
                            + "Ak sa merač nehýbal, mikrofón je blokovaný "
                            + "(povolenie Vždy / iná appka). Chyba služby: "
                            + (WakeService.lastError.isEmpty() ? "—"
                                    : WakeService.lastError),
                            "⏱ Nothing detected. If the meter moved, "
                            + "the mic works — raise sensitivity / say "
                            + "“"+WakeWord.word(a.store)+"” closer and clearer. If it did "
                            + "not move, the mic is blocked (Allow "
                            + "always / another app). Service error: "
                            + (WakeService.lastError.isEmpty() ? "—"
                                    : WakeService.lastError)));
                    if (!WakeWord.enabled(a.store)) WakeService.stop(a);
                    return;
                }
                a.ui.postDelayed(poll[0], 150);
            };
            a.ui.postDelayed(poll[0], 400);
        });
        test.addView(startTest);
        a.content.addView(test);

        // ---- log + false wake ----
        LinearLayout log = a.card(L(a, "LOG ZOBUDENÍ", "WAKE LOG"));
        String logText = a.store.get("wake_log", "");
        log.addView(a.text(logText.isEmpty()
                ? L(a, "Zatiaľ žiadne zobudenie.", "No wakes yet.")
                : logText, 12, MainActivity.MUTED, false));
        LinearLayout lrow = a.row();
        Button falseBtn = a.button(L(a, "Posledné bolo falošné",
                "Last one was false"), false);
        falseBtn.setOnClickListener(v -> {
            WakeWord.markFalse(a);
            a.toast(L(a, "Zaznamenané. Ak sa to opakuje, zníž "
                    + "citlivosť.", "Noted. If it repeats, lower "
                    + "the sensitivity."));
            a.showScreen("wakeword");
        });
        lrow.addView(falseBtn);
        Button copy = a.button(L(a, "Kopírovať log", "Copy log"), false);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager)
                            a.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "wake log", WakeWord.statsText(a.store, en(a))
                                + "\n" + a.store.get("wake_log", "")));
                a.toast(L(a, "Log skopírovaný.", "Log copied."));
            }
        });
        lrow.addView(copy);
        log.addView(lrow);
        a.content.addView(log);

        // ---- Xiaomi guide + honest limits ----
        LinearLayout guide = a.card(L(a, "XIAOMI NÁVOD A LIMITY",
                "XIAOMI GUIDE AND LIMITS"));
        guide.addView(a.text(L(a,
                "Aby služba na Xiaomi prežila na pozadí:\n"
                + "1. Nastavenia → Aplikácie → VISION → Autostart zapnúť.\n"
                + "2. Batéria → Bez obmedzení.\n"
                + "3. Povolenia → Mikrofón → Povoliť vždy.\n"
                + "4. V nedávnych appkách VISION zamkni (podrž a zámok).\n"
                + "5. Notifikácie pre VISION povoľ — trvalá notifikácia "
                + "je povinná a má tlačidlá Pozastaviť/Vypnúť.\n\n"
                + "Limity úprimne: počúvanie na pozadí stojí batériu "
                + "(malý model, ale mikrofón beží stále). V hluku a "
                + "z diaľky môže wake slovo minúť, občas sa môže "
                + "zobudiť falošne — pomôže citlivosť. Po zobudení "
                + "so zamknutou obrazovkou sa otvorím nad zámkom, "
                + "ale citlivé akcie (odoslanie, platba, ovládanie "
                + "appiek) stále čakajú na tvoje potvrdenie a "
                + "bankové/heslové hranice z 2.3 platia. Ak máš PIN "
                + "zámok appky, najprv ho bude treba zadať. "
                + "Počas môjho hovorenia a počúvania príkazu wake "
                + "služba mlčí (echo guard), aby som sa nezobudil "
                + "na vlastný hlas.",
                "To keep the service alive on Xiaomi:\n"
                + "1. Settings → Apps → VISION → Autostart on.\n"
                + "2. Battery → No restrictions.\n"
                + "3. Permissions → Microphone → Allow always.\n"
                + "4. Lock VISION in recent apps (long-press, lock).\n"
                + "5. Allow notifications — the persistent notification "
                + "is required and has Pause/Turn off buttons.\n\n"
                + "Honest limits: background listening costs battery "
                + "(small model, but the mic runs constantly). In noise "
                + "or from far it may miss the word, occasionally it "
                + "may wake falsely — sensitivity helps. After waking "
                + "on a locked screen I open over the lock, but "
                + "sensitive actions (sending, payment, app control) "
                + "still wait for your confirmation and the "
                + "bank/password boundaries from 2.3 apply. If you set "
                + "an app PIN, you will need to enter it first. While "
                + "I speak or listen to a command the wake service "
                + "stays quiet (echo guard) so I never wake on my "
                + "own voice."),
                13, MainActivity.TEXT, false));
        LinearLayout grow = a.row();
        Button appSettings = a.button(L(a, "Nastavenia appky",
                "App settings"), false);
        appSettings.setOnClickListener(v -> {
            try {
                Intent i = new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.getPackageName()));
                a.startActivity(i);
            } catch (Exception e) {
                a.toast(L(a, "Nepodarilo sa otvoriť.",
                        "Could not open."));
            }
        });
        grow.addView(appSettings);
        Button battery = a.button(L(a, "Batéria bez obmedzení",
                "Battery unrestricted"), false);
        battery.setOnClickListener(v -> {
            try {
                PowerManager pm = (PowerManager)
                        a.getSystemService(android.content.Context
                                .POWER_SERVICE);
                if (pm != null && pm.isIgnoringBatteryOptimizations(
                        a.getPackageName())) {
                    a.toast(L(a, "Batéria už je bez obmedzení. ✅",
                            "Battery already unrestricted. ✅"));
                    return;
                }
                Intent i = new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + a.getPackageName()));
                a.startActivity(i);
            } catch (Exception e) {
                a.toast(L(a, "Otvor Nastavenia → Aplikácie → VISION "
                        + "→ Batéria.", "Open Settings → Apps → VISION "
                        + "→ Battery."));
            }
        });
        grow.addView(battery);
        if (Build.VERSION.SDK_INT >= 34) {
            Button fullScreen = a.button(L(a, "Celá obrazovka (zámok)",
                    "Full screen (lock)"), false);
            fullScreen.setOnClickListener(v -> {
                try {
                    Intent i = new Intent(
                            "android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT",
                            Uri.parse("package:" + a.getPackageName()));
                    a.startActivity(i);
                } catch (Exception e) {
                    a.toast(L(a, "Nastavenie sa nepodarilo otvoriť.",
                            "Could not open the setting."));
                }
            });
            grow.addView(fullScreen);
        }
        guide.addView(grow);
        a.content.addView(guide);
    }

    static void chooseWord(MainActivity a){
        String[] choices={"VISION","NOVA","ATLAS","ORION","ECHO",L(a,"Vlastné slovo…","Custom word…")};
        int selected=java.util.Arrays.asList(choices).indexOf(WakeWord.word(a.store));
        new AlertDialog.Builder(a).setTitle(L(a,"Aktivačné slovo","Wake word"))
            .setSingleChoiceItems(choices,selected<0?5:selected,(dialog,i)->{
                dialog.dismiss();
                if(i<5){applyWord(a,choices[i]);return;}
                android.widget.EditText field=a.input(L(a,"Napríklad Luna","For example Luna"),
                    selected<0?WakeWord.word(a.store):"");
                field.setSingleLine(true);
                AlertDialog box=new AlertDialog.Builder(a).setTitle(L(a,"Vlastné slovo","Custom wake word"))
                    .setMessage(L(a,"Zadaj jedno slovo so 4 až 12 písmenami. Diakritika sa odstráni. Anglický model nemusí rozpoznať každú výslovnosť.",
                        "Enter 4 to 12 letters. Accents are removed. The English model may miss some pronunciations."))
                    .setView(field).setPositiveButton(L(a,"Použiť","Use"),null)
                    .setNegativeButton(L(a,"Zrušiť","Cancel"),null).create();
                box.show();
                box.getButton(-1).setOnClickListener(v->{
                    String name=WakeChoice.normalize(field.getText().toString());
                    if(!name.equals(WakeChoice.stored(name))){
                        field.setError(L(a,"Zvoľ iné slovo s 4 až 12 písmenami.","Choose another word with 4 to 12 letters."));return;
                    }
                    if(applyWord(a,name))box.dismiss();
                });
            }).setNegativeButton(L(a,"Zrušiť","Cancel"),null).show();
    }
    private static boolean applyWord(MainActivity a,String word){
        if(!"VISION".equals(word)){
            if(!WakeWord.isReady(a)){
                a.toast(L(a,"Najprv stiahni model na prebudenie.","Download the wake model first."));return false;
            }
            try{
                new VisionWakeLexicon(new java.io.FileInputStream(new java.io.File(WakeWord.modelDir(a),"tokens.txt")))
                    .build(word,1.8f,0.18f);
            }catch(Exception ex){
                a.toast(L(a,"Slovník toto slovo nepodporuje. Pôvodné slovo zostáva.","Word unavailable. Previous word retained."));return false;
            }
        }
        a.store.putLong("wake_test_until",0);
        a.store.put("wake_word",word);
        restartIfRunning(a);
        a.showScreen(a.currentScreen);
        a.toast(L(a,"Aktivačné slovo • ","Wake word • ")+word);
        return true;
    }

    private static void restartIfRunning(MainActivity a) {
        // 3.6: no stop/start — the running service notices the new
        // word/sensitivity itself and rebuilds the spotter. The old
        // stop() flipped wake_enabled off and never restarted.
        if (!WakeService.running && WakeWord.enabled(a.store)) {
            WakeService.start(a);
        }
    }

    /** 3.6 diagnostics: every step that can stop wake word, with its
     *  concrete state and a fix button. */
    private static void buildDiagnostics(MainActivity a) {
        boolean ready = WakeWord.isReady(a);
        boolean enabled = WakeWord.enabled(a.store);
        boolean running = WakeService.running;
        boolean mic = a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        NotificationManager nm = (NotificationManager)
                a.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean notif = nm != null && nm.areNotificationsEnabled()
                && (Build.VERSION.SDK_INT < 33
                        || a.checkSelfPermission(
                                Manifest.permission.POST_NOTIFICATIONS)
                                == PackageManager.PERMISSION_GRANTED);
        PowerManager pm = (PowerManager)
                a.getSystemService(Context.POWER_SERVICE);
        boolean battery = pm != null
                && pm.isIgnoringBatteryOptimizations(a.getPackageName());
        boolean paused = a.store.getBool("wake_paused_manual", false);
        long pauseUntil = a.store.getLong("wake_pause_until", 0);
        long now = System.currentTimeMillis();
        boolean quietNow = WakeWord.respectQuiet(a.store)
                && WakeWord.inQuietHours(a.store);
        boolean screenOn = pm == null || pm.isInteractive();
        boolean screenBlock = WakeWord.screenOffOnly(a.store) && screenOn;
        String err = WakeService.lastError.isEmpty()
                ? a.store.get("wake_last_error", "")
                : WakeService.lastError;
        java.util.List<String> codes = WakeWord.diagnoseCodes(
                ready, enabled, running, mic, notif, battery, paused,
                pauseUntil, now, WakeWord.respectQuiet(a.store),
                WakeWord.inQuietHours(a.store),
                WakeWord.screenOffOnly(a.store), screenOn, err);
        boolean blocking = codes.contains("model") || codes.contains("mic")
                || codes.contains("disabled")
                || codes.contains("service-dead")
                || codes.contains("paused") || codes.contains("echo")
                || codes.contains("quiet") || codes.contains("screenoff");

        LinearLayout card = a.card(L(a, "DIAGNOSTIKA — PREČO (NE)POČÚVA",
                "DIAGNOSTICS — WHY IT (DOES NOT) LISTEN"));
        card.addView(a.text(blocking
                ? L(a, "❌ Práve teraz nepočúva. Oprav kroky s ❌ nižšie "
                        + "(každý má tlačidlo).",
                        "❌ Not listening right now. Fix the ❌ steps "
                        + "below (each has a button).")
                : running && WakeService.listeningNow
                        ? L(a, "✅ Počúva práve teraz. Povedz „"+WakeWord.word(a.store)+"“.",
                                "✅ Listening right now. Say “"+WakeWord.word(a.store)+"”.")
                        : L(a, "◐ Nič neblokuje, služba sa rozbieha — "
                                + "obnov diagnostiku o pár sekúnd.",
                                "◐ Nothing blocks it, service is "
                                + "starting — refresh in a few seconds."),
                14, blocking ? Color.rgb(255, 120, 120)
                        : Color.rgb(90, 230, 140), true));

        diagRow(a, card, ready,
                L(a, "1. Model stiahnutý (" + WakeWord.sizeText() + ") — "
                        + WakeWord.fileStates(a),
                        "1. Model downloaded (" + WakeWord.sizeText()
                        + ") — " + WakeWord.fileStates(a)),
                ready ? null : L(a, "Stiahnuť model", "Download model"),
                () -> a.showScreen("chyba"));
        diagRow(a, card, mic,
                L(a, "2. Mikrofón povolený (v Xiaomi nastav „Povoliť vždy“, "
                        + "inak na pozadí nepočuje)",
                        "2. Microphone allowed (set “Allow always” on "
                        + "Xiaomi, otherwise background hears nothing)"),
                L(a, "Povoliť / nastavenia", "Allow / settings"),
                () -> {
                    if (!mic) {
                        a.requestPermissions(new String[]{
                                Manifest.permission.RECORD_AUDIO,
                                Manifest.permission.POST_NOTIFICATIONS}, 602);
                    } else {
                        openAppSettings(a);
                    }
                });
        diagRow(a, card, enabled,
                L(a, "3. Wake word zapnutý (prepínač nižšie)",
                        "3. Wake word switched on (switch below)"),
                enabled ? null : L(a, "Zapnúť", "Turn on"),
                () -> {
                    if (!ready) {
                        a.toast(L(a, "Najprv stiahni model.",
                                "Download the model first."));
                        return;
                    }
                    a.store.putBool("wake_enabled", true);
                    a.store.putBool("wake_paused_manual", false);
                    a.store.putLong("wake_pause_until", 0);
                    WakeService.start(a);
                    a.ui.postDelayed(() -> a.showScreen("wakeword"), 800);
                });
        long hb = WakeService.heartbeatAt;
        diagRow(a, card, running,
                L(a, "4. Služba beží" + (running
                        ? " (heartbeat pred "
                                + Math.max(0, (now - hb) / 1000) + " s"
                                + (WakeService.listeningNow
                                        ? ", práve počúva" : ", brána: "
                                                + WakeService.gateReason)
                                + ")"
                        : " — Xiaomi ju mohlo zabiť / po update sa "
                                + "nespustila"),
                        "4. Service running" + (running
                                ? " (heartbeat "
                                        + Math.max(0, (now - hb) / 1000)
                                        + " s ago)"
                                : " — Xiaomi may have killed it / it "
                                        + "did not restart after update")),
                L(a, running ? "Reštartovať službu" : "Spustiť službu",
                        running ? "Restart service" : "Start service"),
                () -> {
                    if (running) {
                        WakeService.stop(a);
                        a.ui.postDelayed(() -> {
                            if (WakeWord.enabled(a.store)
                                    || WakeWord.testActive(a.store)) {
                                WakeService.start(a);
                            }
                            a.ui.postDelayed(
                                    () -> a.showScreen("wakeword"), 800);
                        }, 700);
                    } else {
                        a.store.putBool("wake_paused_manual", false);
                        a.store.putLong("wake_pause_until", 0);
                        if (!WakeService.start(a)) {
                            a.toast(WakeService.lastError);
                        }
                        a.ui.postDelayed(() -> a.showScreen("wakeword"), 800);
                    }
                });
        diagRow(a, card, !paused,
                L(a, "5. Nie je pozastavené z notifikácie",
                        "5. Not paused from the notification"),
                paused ? L(a, "Pokračovať", "Resume") : null,
                () -> {
                    a.store.putBool("wake_paused_manual", false);
                    WakeService.ensureRunning(a);
                    a.showScreen("wakeword");
                });
        diagRow(a, card, pauseUntil <= now,
                L(a, "6. Echo guard (mlčí, kým hovorím/počúvam príkaz)"
                        + (pauseUntil > now
                                ? " — zostáva "
                                        + ((pauseUntil - now) / 1000) + " s"
                                : ""),
                        "6. Echo guard (quiet while I speak/listen)"
                        + (pauseUntil > now
                                ? " — " + ((pauseUntil - now) / 1000)
                                        + " s left" : "")),
                pauseUntil > now ? L(a, "Zrušiť pauzu", "Cancel pause")
                        : null,
                () -> {
                    WakeWord.resumeNow(a);
                    a.showScreen("wakeword");
                });
        diagRow(a, card, !quietNow,
                L(a, "7. Tiché hodiny (" + a.store.getInt("quiet_from", 22)
                        + ":00–" + a.store.getInt("quiet_to", 7) + ":00, "
                        + "rešpektovať: "
                        + (WakeWord.respectQuiet(a.store) ? "áno" : "nie")
                        + (quietNow ? ") — PRÁVE TERAZ BLOKUJÚ" : ")"),
                        "7. Quiet hours (respect: "
                        + (WakeWord.respectQuiet(a.store) ? "yes" : "no")
                        + (quietNow ? ") — BLOCKING RIGHT NOW" : ")")),
                quietNow ? L(a, "Nerešpektovať pre wake",
                        "Ignore for wake") : null,
                () -> {
                    a.store.putBool("wake_quiet", false);
                    a.showScreen("wakeword");
                });
        diagRow(a, card, !screenBlock,
                L(a, "8. Len zhasnutá obrazovka: "
                        + (WakeWord.screenOffOnly(a.store) ? "áno" : "nie")
                        + (screenBlock
                                ? " — obrazovka svieti, preto nepočúva" : ""),
                        "8. Screen-off only: "
                        + (WakeWord.screenOffOnly(a.store) ? "yes" : "no")
                        + (screenBlock
                                ? " — screen is on, so not listening" : "")),
                screenBlock ? L(a, "Počúvať vždy", "Listen always") : null,
                () -> {
                    a.store.putBool("wake_screen_off_only", false);
                    a.showScreen("wakeword");
                });
        diagRow(a, card, notif,
                L(a, "9. Notifikácie povolené (trvalá notifikácia služby)",
                        "9. Notifications allowed (service notification)"),
                notif ? null : L(a, "Nastavenia", "Settings"),
                () -> openAppSettings(a));
        diagRow(a, card, battery,
                L(a, "10. Batéria bez obmedzení (Xiaomi inak službu zabije)",
                        "10. Battery unrestricted (Xiaomi kills it "
                        + "otherwise)"),
                battery ? null : L(a, "Povoliť", "Allow"),
                () -> {
                    try {
                        Intent i = new Intent(Settings
                                .ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + a.getPackageName()));
                        a.startActivity(i);
                    } catch (Exception e) {
                        openAppSettings(a);
                    }
                });
        // Autostart cannot be read from the app — honest manual step.
        LinearLayout arow = a.row();
        arow.addView(a.text(L(a, "◐ 11. Xiaomi Autostart + zamknúť "
                + "v nedávnych appkách — appka to nevie prečítať, "
                + "skontroluj ručne: Nastavenia → Aplikácie → VISION "
                + "→ Autostart zapnúť.",
                "◐ 11. Xiaomi Autostart + lock in recents — the app "
                + "cannot read this, check manually: Settings → Apps "
                + "→ VISION → Autostart on."),
                13, MainActivity.TEXT, false));
        card.addView(arow);
        Button autoBtn = a.button(L(a, "Otvoriť nastavenia appky",
                "Open app settings"), false);
        autoBtn.setOnClickListener(v -> openAppSettings(a));
        card.addView(autoBtn);
        card.addView(a.text(L(a, "Slovo: " + WakeWord.word(a.store)
                + " · citlivosť: " + WakeWord.sensitivity(a.store)
                + " (3.6 citlivejšia než predtým; ak stále minie, daj "
                + "Vysoká) · posledná chyba: "
                + (err.isEmpty() ? "—" : err),
                "Word: " + WakeWord.word(a.store) + " · sensitivity: "
                + WakeWord.sensitivity(a.store) + " (more sensitive "
                + "in 3.6; if it still misses, pick High) · last "
                + "error: " + (err.isEmpty() ? "—" : err)),
                12, MainActivity.MUTED, false));
        LinearLayout rrow = a.row();
        Button refresh = a.button(L(a, "↻ Obnoviť diagnostiku",
                "↻ Refresh diagnostics"), true);
        refresh.setOnClickListener(v -> a.showScreen("wakeword"));
        rrow.addView(refresh);
        Button copy = a.button(L(a, "Kopírovať diagnostiku",
                "Copy diagnostics"), false);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) a.getSystemService(
                            Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "wake diagnostics",
                        "codes=" + codes + " running=" + running
                                + " listening=" + WakeService.listeningNow
                                + " gate=" + WakeService.gateReason
                                + " level=" + WakeService.lastLevel
                                + " err=" + err + " files="
                                + WakeWord.fileStates(a) + " word="
                                + WakeWord.word(a.store) + " sens="
                                + WakeWord.sensitivity(a.store)));
                a.toast(L(a, "Diagnostika skopírovaná.",
                        "Diagnostics copied."));
            }
        });
        rrow.addView(copy);
        card.addView(rrow);
        a.content.addView(card);
    }

    private static void diagRow(MainActivity a, LinearLayout card,
                                boolean ok, String label,
                                String fixLabel, Runnable fix) {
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
