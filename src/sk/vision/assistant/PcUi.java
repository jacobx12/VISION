package sk.vision.assistant;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;

/** PC screen (v2.9): pairing with the Ultron PC agent on the local
 *  network and honest control of the user's computer — open web/app,
 *  volume, media, clipboard both ways, notification, PC windows
 *  (list/focus/minimize/maximize/close, close always confirmed),
 *  screenshot and lock, all only after pairing and only on the user's
 *  tap. Without
 *  pairing this screen says plainly that the PC cannot be controlled
 *  yet and walks through the setup step by step (share the agent,
 *  run it, enter IP + code). The agent source is shared as text
 *  (there is no FileProvider in the manifest), copied, or saved to
 *  the app files so Používateľ can move it to the computer himself.
 *
 *  Integration: MainActivity.showScreen("pc") -> PcUi.build(this),
 *  plus a nav entry. All network work runs on a background thread. */
public final class PcUi {
    private PcUi() {}

    public static final String SCREEN = "pc";

    private static Bitmap lastShot;
    private static String lastShotMime = "image/png";

    private static boolean en(MainActivity a) {
        return "en".equals(a.lang());
    }

    private static String L(MainActivity a, String sk, String en) {
        return Ext.L(a, sk, en);
    }

    public static void build(MainActivity a) {
        boolean paired = PcLink.paired(a, a.store);
        buildStatus(a, paired);
        buildPairing(a, paired);
        buildControl(a, paired);
    }

    // ---------------- status + honest limits ----------------
    private static void buildStatus(MainActivity a, boolean paired) {
        LinearLayout card = a.card(L(a, "💻 PC PREPOJENIE",
                "💻 PC CONNECTION"));
        if (paired) {
            String name = PcLink.pcName(a.store);
            card.addView(a.text("● " + L(a, "Spárované s ", "Paired with ")
                    + (name.isEmpty() ? PcLink.host(a.store) : name)
                    + " (" + PcLink.host(a.store) + ")",
                    14, MainActivity.TEXT, true));
            card.addView(a.text(L(a,
                    "Ovládam PC len cez agenta v lokálnej sieti a len "
                    + "keď ťukneš. Agent beží viditeľne v konzole "
                    + "počítača a každý príkaz tam vypíše — zatvorením "
                    + "jeho okna ovládanie okamžite končí. Screenshot, "
                    + "zámok a zavretie okna len na tvoj výslovný pokyn.",
                    "I control the PC only through the agent on the "
                    + "local network and only when you tap. The agent "
                    + "runs visibly in the computer's console and logs "
                    + "every command there — closing its window ends "
                    + "control at once. Screenshot, lock and closing a "
                    + "window only on your explicit command."),
                    13, MainActivity.MUTED, false));
        } else {
            card.addView(a.text("○ " + L(a, "Nespárované", "Not paired"),
                    14, MainActivity.TEXT, true));
            card.addView(a.text(L(a,
                    "Úprimne: bez spárovania PC ovládať neviem — žiadne "
                    + "skryté ovládanie neexistuje. Spáruj sa nižšie: "
                    + "agent na počítači ti dá IP a 6-miestny kód, "
                    + "appka si token uloží šifrovane a potom vie "
                    + "otvárať web/appky, hlasitosť, médiá, schránku, "
                    + "notifikácie, okná, screenshot a zámok.",
                    "Honestly: without pairing I cannot control the PC "
                    + "— there is no hidden control. Pair below: the "
                    + "agent on the computer gives you an IP and a "
                    + "6-digit code, the app stores the token encrypted "
                    + "and can then open web/apps, volume, media, "
                    + "clipboard, notifications, windows, screenshot "
                    + "and lock."),
                    13, MainActivity.MUTED, false));
        }
        a.content.addView(card);
    }

    // ---------------- pairing ----------------
    private static void buildPairing(MainActivity a, boolean paired) {
        LinearLayout card = a.card(L(a, "PÁROVANIE KROK ZA KROKOM",
                "PAIRING STEP BY STEP"));
        card.addView(a.text(L(a,
                "1. Zdieľaj/kopíruj agenta (ultron_pc_agent.py) do "
                + "počítača — stačí mu Python 3, nič sa neinštaluje.\n"
                + "2. Spusti ho:  python3 ultron_pc_agent.py"
                + "   (Windows: py ultron_pc_agent.py)\n"
                + "3. Agent vypíše IP počítača a párovací kód "
                + "(platí 10 minút). Telefón aj PC musia byť na "
                + "rovnakej Wi-Fi; firewall povoľ pre Python "
                + "v súkromnej sieti.\n"
                + "4. Zadaj IP + kód nižšie a ťukni Spárovať. "
                + "QR kód agent negeneruje (bez knižníc by bol "
                + "nespoľahlivý) — kód je jednorazový a po "
                + "spárovaní prestane platiť.",
                "1. Share/copy the agent (ultron_pc_agent.py) to the "
                + "computer — it only needs Python 3, nothing to "
                + "install.\n"
                + "2. Run it:  python3 ultron_pc_agent.py"
                + "   (Windows: py ultron_pc_agent.py)\n"
                + "3. The agent prints the computer's IP and a "
                + "pairing code (valid 10 minutes). Phone and PC "
                + "must share the same Wi-Fi; allow Python in the "
                + "firewall on the private network.\n"
                + "4. Enter IP + code below and tap Pair. The agent "
                + "does not generate a QR code (unreliable without "
                + "libraries) — the code is one-time and stops "
                + "working after pairing."),
                13, MainActivity.MUTED, false));

        LinearLayout shareRow = a.row();
        Button share = a.button(L(a, "Zdieľať agenta",
                "Share agent"), true);
        share.setOnClickListener(v -> shareAgent(a));
        shareRow.addView(share);
        Button copy = a.button(L(a, "Kopírovať agenta",
                "Copy agent"), false);
        copy.setOnClickListener(v -> {
            copyToPhone(a, PcLink.AGENT_FILE_NAME, PcLink.AGENT_PY);
            a.toast(L(a,
                    "Agent skopírovaný — vlož ho do súboru "
                    + "ultron_pc_agent.py na počítači.",
                    "Agent copied — paste it into a file "
                    + "ultron_pc_agent.py on the computer."));
        });
        shareRow.addView(copy);
        card.addView(shareRow);

        Button save = a.button(L(a, "Uložiť agenta do telefónu",
                "Save agent on phone"), false);
        save.setOnClickListener(v -> {
            try {
                File f = new File(a.getFilesDir(), PcLink.AGENT_FILE_NAME);
                FileOutputStream out = new FileOutputStream(f);
                out.write(PcLink.AGENT_PY.getBytes(StandardCharsets.UTF_8));
                out.close();
                a.toast(L(a, "Uložené: ", "Saved: ") + f.getAbsolutePath());
            } catch (Exception e) {
                a.toast(L(a, "Uloženie zlyhalo.", "Saving failed."));
            }
        });
        card.addView(save);
        card.addView(a.text(L(a,
                "Poznámka: niektoré appky pri zdieľaní dlhý text "
                + "skrátia — ak agent na PC neštartuje, použi "
                + "Kopírovať a vlož celý text ručne.",
                "Note: some apps truncate long shared text — if the "
                + "agent does not start on the PC, use Copy and paste "
                + "the whole text manually."),
                12, MainActivity.MUTED, false));

        EditText ipIn = a.input(L(a, "IP počítača (napr. 192.168.1.10)",
                "Computer IP (e.g. 192.168.1.10)"), PcLink.host(a.store));
        ipIn.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(ipIn);
        EditText codeIn = a.input(L(a, "Párovací kód (6 číslic)",
                "Pairing code (6 digits)"), "");
        codeIn.setInputType(InputType.TYPE_CLASS_NUMBER);
        card.addView(codeIn);

        TextView status = a.text("", 13, MainActivity.TEXT, false);
        card.addView(status);

        LinearLayout row = a.row();
        Button pair = a.button(paired
                ? L(a, "Spárovať znova", "Pair again")
                : L(a, "Spárovať", "Pair"), true);
        pair.setOnClickListener(v -> {
            String ip = ipIn.getText().toString();
            String code = codeIn.getText().toString();
            run(a, status, () -> PcLink.pair(a, a.store, ip, code, en(a)),
                    r -> {
                        if (r.ok) {
                            a.store.log("hotové", L(a,
                                    "PC spárované: ", "PC paired: ")
                                    + PcLink.pcName(a.store));
                            a.reply(r.text);
                            a.showScreen(SCREEN);
                        }
                    });
        });
        row.addView(pair);
        Button test = a.button(L(a, "Test", "Test"), false);
        test.setOnClickListener(v -> {
            if (PcLink.paired(a, a.store)) {
                run(a, status, () -> PcLink.status(a, a.store, en(a)), null);
            } else {
                String ip = ipIn.getText().toString();
                run(a, status, () -> PcLink.probe(ip, en(a)), null);
            }
        });
        row.addView(test);
        if (paired) {
            Button unpair = a.button(L(a, "Odpojiť", "Unpair"), false);
            unpair.setOnClickListener(v -> a.confirm(
                    L(a, "Odpojiť PC?", "Unpair the PC?"),
                    L(a,
                      "Token sa z telefónu zmaže a PC prestanem ovládať. "
                      + "Nové spárovanie prepíše token aj na PC, takže "
                      + "starý telefón stratí prístup.",
                      "The token is deleted from the phone and I stop "
                      + "controlling the PC. Pairing again replaces the "
                      + "token on the PC too, so the old phone loses "
                      + "access."),
                    () -> {
                        PcLink.unpair(a, a.store);
                        a.store.log("hotové", L(a, "PC odpojené",
                                "PC unpaired"));
                        a.toast(L(a, "PC odpojené.", "PC unpaired."));
                        a.showScreen(SCREEN);
                    }));
            row.addView(unpair);
        }
        card.addView(row);
        a.content.addView(card);
    }

    private static void shareAgent(MainActivity a) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, PcLink.AGENT_FILE_NAME);
            send.putExtra(Intent.EXTRA_TEXT, PcLink.AGENT_PY);
            a.startActivity(Intent.createChooser(send,
                    L(a, "Zdieľať PC agenta", "Share PC agent")));
        } catch (Exception e) {
            a.toast(L(a, "Zdieľanie sa nepodarilo, skús Kopírovať.",
                    "Sharing failed, try Copy."));
        }
    }

    // ---------------- control ----------------
    private static void buildControl(MainActivity a, boolean paired) {
        LinearLayout card = a.card(L(a, "OVLÁDANIE PC", "PC CONTROL"));
        if (!paired) {
            card.addView(a.text(L(a,
                    "Ovládanie sa odomkne po spárovaní vyššie. Dovtedy "
                    + "PC ovládať neviem a nebudem to predstierať.",
                    "Controls unlock after pairing above. Until then I "
                    + "cannot control the PC and will not pretend to."),
                    13, MainActivity.MUTED, false));
            a.content.addView(card);
            return;
        }
        TextView status = a.text("", 13, MainActivity.TEXT, false);

        // open web / app
        EditText urlIn = a.input(L(a, "Web adresa (napr. youtube.com)",
                "Web address (e.g. youtube.com)"), "");
        urlIn.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(urlIn);
        Button openWeb = a.button(L(a, "Otvoriť web na PC",
                "Open web on PC"), true);
        openWeb.setOnClickListener(v -> run(a, status,
                () -> PcLink.openUrl(a, a.store,
                        urlIn.getText().toString(), en(a)), null));
        card.addView(openWeb);

        EditText appIn = a.input(L(a, "Appka na PC (chrome, spotify…)",
                "App on PC (chrome, spotify…)"), "");
        card.addView(appIn);
        card.addView(a.text(L(a, "Povolené: ", "Allowed: ")
                + join(PcLink.APP_NAMES),
                12, MainActivity.MUTED, false));
        Button openApp = a.button(L(a, "Otvoriť appku na PC",
                "Open app on PC"), false);
        openApp.setOnClickListener(v -> run(a, status,
                () -> PcLink.openApp(a, a.store,
                        appIn.getText().toString(), en(a)), null));
        card.addView(openApp);

        // volume
        card.addView(a.text(L(a, "Hlasitosť PC", "PC volume"),
                13, MainActivity.MUTED, true));
        SeekBar volume = new SeekBar(a);
        volume.setMax(100);
        volume.setProgress(a.store.getInt("pc_volume", 50));
        card.addView(volume);
        LinearLayout volRow = a.row();
        Button volSet = a.button(L(a, "Nastaviť", "Set"), true);
        volSet.setOnClickListener(v -> {
            int p = volume.getProgress();
            a.store.putInt("pc_volume", p);
            run(a, status, () -> PcLink.volumeSet(a, a.store, p, en(a)),
                    null);
        });
        volRow.addView(volSet);
        Button volDown = a.button("−", false);
        volDown.setOnClickListener(v -> run(a, status,
                () -> PcLink.volumeDown(a, a.store, en(a)), null));
        volRow.addView(volDown);
        Button volUp = a.button("+", false);
        volUp.setOnClickListener(v -> run(a, status,
                () -> PcLink.volumeUp(a, a.store, en(a)), null));
        volRow.addView(volUp);
        Button mute = a.button(L(a, "Stlmiť", "Mute"), false);
        mute.setOnClickListener(v -> run(a, status,
                () -> PcLink.volumeMute(a, a.store, en(a)), null));
        volRow.addView(mute);
        card.addView(volRow);

        // media
        card.addView(a.text(L(a, "Médiá", "Media"),
                13, MainActivity.MUTED, true));
        LinearLayout mediaRow = a.row();
        Button prev = a.button("⏮", false);
        prev.setOnClickListener(v -> run(a, status,
                () -> PcLink.media(a, a.store, "prev", en(a)), null));
        mediaRow.addView(prev);
        Button playPause = a.button("⏯", true);
        playPause.setOnClickListener(v -> run(a, status,
                () -> PcLink.media(a, a.store, "play_pause", en(a)), null));
        mediaRow.addView(playPause);
        Button next = a.button("⏭", false);
        next.setOnClickListener(v -> run(a, status,
                () -> PcLink.media(a, a.store, "next", en(a)), null));
        mediaRow.addView(next);
        Button stop = a.button("⏹", false);
        stop.setOnClickListener(v -> run(a, status,
                () -> PcLink.media(a, a.store, "stop", en(a)), null));
        mediaRow.addView(stop);
        card.addView(mediaRow);

        // clipboard
        card.addView(a.text(L(a, "Schránka", "Clipboard"),
                13, MainActivity.MUTED, true));
        EditText clipIn = a.input(L(a, "Text do schránky PC",
                "Text for the PC clipboard"), "");
        card.addView(clipIn);
        LinearLayout clipRow = a.row();
        Button clipFrom = a.button(L(a, "Z PC", "From PC"), false);
        clipFrom.setOnClickListener(v -> run(a, status,
                () -> PcLink.clipboardGet(a, a.store, en(a)), r -> {
                    if (r.ok && r.data != null) {
                        String text = r.data.optString("text", "");
                        clipIn.setText(text);
                        copyToPhone(a, "VISION PC", text);
                        status.setText(L(a,
                                "Schránka z PC skopírovaná aj do telefónu"
                                + (text.isEmpty() ? " (prázdna)." : "."),
                                "PC clipboard also copied to the phone"
                                + (text.isEmpty() ? " (empty)." : ".")));
                    }
                }));
        clipRow.addView(clipFrom);
        Button clipTo = a.button(L(a, "Do PC", "To PC"), false);
        clipTo.setOnClickListener(v -> {
            String text = clipIn.getText().toString();
            if (text.isEmpty()) text = phoneClipboard(a);
            final String send = text;
            run(a, status,
                    () -> PcLink.clipboardSet(a, a.store, send, en(a)),
                    null);
        });
        clipRow.addView(clipTo);
        card.addView(clipRow);
        card.addView(a.text(L(a,
                "„Do PC“ pošle text z poľa, alebo schránku telefónu, "
                + "ak je pole prázdne.",
                "“To PC” sends the field text, or the phone clipboard "
                + "if the field is empty."),
                12, MainActivity.MUTED, false));

        // notify
        EditText notifyIn = a.input(L(a, "Notifikácia na PC",
                "Notification on PC"), "");
        card.addView(notifyIn);
        Button notify = a.button(L(a, "Poslať notifikáciu",
                "Send notification"), false);
        notify.setOnClickListener(v -> run(a, status,
                () -> PcLink.notifyPc(a, a.store, "Ultron",
                        notifyIn.getText().toString(), en(a)), null));
        card.addView(notify);

        // PC windows: list / focus / minimize / maximize / close.
        // Close is sensitive: confirmation dialog first, like lock.
        card.addView(a.text(L(a, "Okná PC", "PC windows"),
                13, MainActivity.MUTED, true));
        card.addView(a.text(L(a,
                "Zoznam ukáže titulky viditeľných okien na PC. Do "
                + "poľa napíš titulok — stačí časť, ale ak sedí na "
                + "viac okien, agent odmietne a vypýta presnejší, "
                + "aby sa nezavrelo nesprávne okno. Zavretie si "
                + "vždy pýta potvrdenie a appka na PC môže ešte "
                + "pýtať uloženie práce.",
                "The list shows titles of visible windows on the "
                + "PC. Type a title in the field — a part is enough, "
                + "but if it matches several windows the agent "
                + "refuses and asks for a more precise title, so the "
                + "wrong window never closes. Closing always asks "
                + "for confirmation and the PC app may still ask to "
                + "save your work."),
                12, MainActivity.MUTED, false));
        Button winList = a.button(L(a, "Zoznam okien",
                "Window list"), true);
        winList.setOnClickListener(v -> run(a, status,
                () -> PcLink.windowList(a, a.store, en(a)), null));
        card.addView(winList);
        EditText winIn = a.input(L(a,
                "Titulok okna (napr. Chrome)",
                "Window title (e.g. Chrome)"), "");
        card.addView(winIn);
        LinearLayout winRow = a.row();
        Button winFocus = a.button("Focus", true);
        winFocus.setOnClickListener(v -> run(a, status,
                () -> PcLink.windowFocus(a, a.store,
                        winIn.getText().toString(), en(a)), null));
        winRow.addView(winFocus);
        Button winMin = a.button(L(a, "Minimalizovať", "Minimize"),
                false);
        winMin.setOnClickListener(v -> run(a, status,
                () -> PcLink.windowMinimize(a, a.store,
                        winIn.getText().toString(), en(a)), null));
        winRow.addView(winMin);
        card.addView(winRow);
        LinearLayout winRow2 = a.row();
        Button winMax = a.button(L(a, "Maximalizovať", "Maximize"),
                false);
        winMax.setOnClickListener(v -> run(a, status,
                () -> PcLink.windowMaximize(a, a.store,
                        winIn.getText().toString(), en(a)), null));
        winRow2.addView(winMax);
        Button winClose = a.button(L(a, "Zavrieť okno",
                "Close window"), false);
        winClose.setOnClickListener(v -> {
            String title = winIn.getText().toString().trim();
            if (title.isEmpty()) {
                status.setText(L(a,
                        "Najprv napíš titulok okna (pozri Zoznam "
                        + "okien).",
                        "Type a window title first (see the window "
                        + "list)."));
                return;
            }
            a.confirm(
                    L(a, "Zavrieť okno na PC?",
                            "Close the window on the PC?"),
                    L(a,
                      "Okno „" + title + "“ na počítači "
                      + PcLink.pcName(a.store) + " sa zavrie. "
                      + "Neuložená práca sa môže stratiť — appka "
                      + "na PC môže ešte pýtať uloženie. Ak titulok "
                      + "sedí na viac okien, agent nič nezavrie a "
                      + "vypýta presnejší titulok.",
                      "Window “" + title + "” on computer "
                      + PcLink.pcName(a.store) + " will close. "
                      + "Unsaved work may be lost — the PC app may "
                      + "still ask to save. If the title matches "
                      + "several windows, the agent closes nothing "
                      + "and asks for a more precise title."),
                    () -> run(a, status,
                            () -> PcLink.windowClose(a, a.store,
                                    title, en(a)), r -> {
                                if (r.ok) a.store.log("hotové",
                                        L(a, "Zavretie okna na PC: ",
                                                "PC window close: ")
                                                + title);
                            }));
        });
        winRow2.addView(winClose);
        card.addView(winRow2);

        // screenshot (only on explicit tap; save only on explicit tap)
        card.addView(a.text(L(a, "Screenshot PC", "PC screenshot"),
                13, MainActivity.MUTED, true));
        card.addView(a.text(L(a,
                "Len na tvoj pokyn, nikdy na pozadí. Uloží sa len "
                + "keď ťukneš Uložiť.",
                "Only on your command, never in the background. Saved "
                + "only when you tap Save."),
                12, MainActivity.MUTED, false));
        ImageView shotView = new ImageView(a);
        shotView.setAdjustViewBounds(true);
        if (lastShot != null) shotView.setImageBitmap(lastShot);
        card.addView(shotView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout shotRow = a.row();
        Button shot = a.button(L(a, "Screenshot teraz",
                "Screenshot now"), true);
        shot.setOnClickListener(v -> run(a, status,
                () -> PcLink.screenshot(a, a.store, en(a)), r -> {
                    if (r.ok && r.data != null) {
                        try {
                            byte[] raw = Base64.decode(
                                    r.data.optString("base64", ""),
                                    Base64.DEFAULT);
                            Bitmap bmp = BitmapFactory.decodeByteArray(
                                    raw, 0, raw.length);
                            if (bmp == null) throw new Exception("decode");
                            lastShot = bmp;
                            lastShotMime = r.data.optString("mime",
                                    "image/png");
                            shotView.setImageBitmap(bmp);
                            status.setText(L(a,
                                    "Screenshot z PC (neuložený).",
                                    "Screenshot from PC (not saved)."));
                        } catch (Exception e) {
                            status.setText(L(a,
                                    "Screenshot sa nepodarilo zobraziť.",
                                    "Could not display the screenshot."));
                        }
                    }
                }));
        shotRow.addView(shot);
        Button saveShot = a.button(L(a, "Uložiť screenshot",
                "Save screenshot"), false);
        saveShot.setOnClickListener(v -> saveScreenshot(a, status));
        shotRow.addView(saveShot);
        card.addView(shotRow);

        // lock (confirmation dialog first)
        Button lock = a.button(L(a, "🔒 Zamknúť PC", "🔒 Lock PC"), false);
        lock.setOnClickListener(v -> a.confirm(
                L(a, "Zamknúť PC?", "Lock the PC?"),
                L(a,
                  "Počítač " + PcLink.pcName(a.store)
                  + " sa okamžite zamkne. Odomkneš ho heslom/PINom "
                  + "priamo na PC.",
                  "Computer " + PcLink.pcName(a.store)
                  + " will lock immediately. Unlock it with its "
                  + "password/PIN on the PC itself."),
                () -> run(a, status,
                        () -> PcLink.lockPc(a, a.store, en(a)), r -> {
                            if (r.ok) a.store.log("hotové",
                                    L(a, "PC zamknuté", "PC locked"));
                        })));
        card.addView(lock);

        card.addView(status);
        a.content.addView(card);
    }

    // ---------------- helpers ----------------
    private interface After {
        void run(PcLink.Result r);
    }

    /** Run a blocking PcLink call off-thread; show its text in the
     *  status line (and log failures), then the optional follow-up. */
    private static void run(MainActivity a, TextView status,
                            Callable<PcLink.Result> work, After after) {
        status.setText(L(a, "Posielam na PC…", "Sending to PC…"));
        new Thread(() -> {
            PcLink.Result r;
            try {
                r = work.call();
            } catch (Exception e) {
                r = PcLink.Result.fail(L(a, "Operácia zlyhala (",
                        "Operation failed (")
                        + e.getClass().getSimpleName() + ").");
            }
            final PcLink.Result result = r;
            a.ui.post(() -> {
                if (!result.text.isEmpty()) status.setText(result.text);
                if (!result.ok) {
                    a.store.log("zlyhalo", "PC: " + result.text);
                }
                if (after != null) after.run(result);
            });
        }).start();
    }

    private static String join(String[] items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(items[i]);
        }
        return sb.toString();
    }

    private static void copyToPhone(MainActivity a, String label,
                                    String text) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
            }
        } catch (Exception ignored) {}
    }

    private static String phoneClipboard(MainActivity a) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0)
                        .coerceToText(a);
                return t == null ? "" : t.toString();
            }
        } catch (Exception ignored) {}
        return "";
    }

    /** Save the last screenshot to Pictures/Ultron (MediaStore on
     *  Android 10+, app files on older) — only on the user's tap. */
    private static void saveScreenshot(MainActivity a, TextView status) {
        if (lastShot == null) {
            status.setText(L(a, "Najprv urob screenshot.",
                    "Take a screenshot first."));
            return;
        }
        final Bitmap bmp = lastShot;
        final boolean jpeg = "image/jpeg".equals(lastShotMime);
        new Thread(() -> {
            String where = null;
            try {
                String name = "ultron-pc-" + System.currentTimeMillis()
                        + (jpeg ? ".jpg" : ".png");
                Bitmap.CompressFormat format = jpeg
                        ? Bitmap.CompressFormat.JPEG
                        : Bitmap.CompressFormat.PNG;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                    values.put(MediaStore.Images.Media.MIME_TYPE,
                            jpeg ? "image/jpeg" : "image/png");
                    values.put(MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/Ultron");
                    Uri uri = a.getContentResolver().insert(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            values);
                    if (uri == null) throw new Exception("mediastore");
                    OutputStream out = a.getContentResolver()
                            .openOutputStream(uri);
                    if (out == null) throw new Exception("mediastore");
                    bmp.compress(format, 92, out);
                    out.close();
                    where = "Pictures/Ultron/" + name;
                } else {
                    File dir = a.getExternalFilesDir(
                            Environment.DIRECTORY_PICTURES);
                    if (dir == null) dir = a.getFilesDir();
                    File f = new File(dir, name);
                    FileOutputStream out = new FileOutputStream(f);
                    bmp.compress(format, 92, out);
                    out.close();
                    where = f.getAbsolutePath();
                }
            } catch (Exception ignored) {}
            final String savedTo = where;
            a.ui.post(() -> status.setText(savedTo != null
                    ? L(a, "Screenshot uložený: ", "Screenshot saved: ")
                            + savedTo
                    : L(a, "Screenshot sa nepodarilo uložiť.",
                            "Could not save the screenshot.")));
        }).start();
    }
}
