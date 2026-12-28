package sk.vision.assistant;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;
import android.view.TextureView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Proactivity+ screen (v2.8): monitor, „zavolaj mi“ full-screen
 *  alert, Voice ID enrollment/test, hand gestures via front camera
 *  (basic motion detection, default off), habit routine proposals
 *  and the proactive log. Nothing here sends or executes sensitive
 *  actions — Používateľ approves. */
public final class ProactiveUi {
    private ProactiveUi() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    public static void build(MainActivity a) {
        buildMonitor(a);
        buildVoiceId(a);
        buildGestures(a);
        buildHabits(a);
    }

    // ---------------- monitor ----------------
    private static void buildMonitor(MainActivity a) {
        LinearLayout card = a.card(L(a, "PROAKTÍVNY MONITOR",
                "PROACTIVE MONITOR"));
        card.addView(a.text(L(a,
                "VISION v intervaloch skontroluje termíny a meškanie, "
                + "ceny, témy, počasie, batériu a hotové úlohy kým si "
                + "bol preč. Udalosti zoskupí do jednej notifikácie a "
                + "kariet „Mám návrh“ v Dvoch správach — žiadny spam, "
                + "tiché hodiny platia a nič sa samo neodosiela ani "
                + "nevykonáva.",
                "VISION periodically checks deadlines, prices, topics, "
                + "weather, battery and finished away tasks. Events are "
                + "grouped into one notification and „I have a "
                + "suggestion“ cards in Two messages — no spam, quiet "
                + "hours apply and nothing is sent or executed alone."),
                13, MainActivity.MUTED, false));
        Switch on = new Switch(a);
        on.setText(L(a, "Monitor zapnutý", "Monitor on"));
        on.setTextColor(MainActivity.TEXT);
        on.setChecked(a.store.getBool("monitor_on", false));
        on.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool("monitor_on", checked);
            MonitorReceiver.schedule(a);
            a.toast(checked ? L(a, "Monitor zapnutý.", "Monitor on.")
                    : L(a, "Monitor vypnutý.", "Monitor off."));
        });
        card.addView(on);

        LinearLayout levels = a.row();
        String[][] lv = {
            {"off", L(a, "Vyp", "Off")},
            {"low", L(a, "Málo", "Low")},
            {"normal", L(a, "Normál", "Normal")},
            {"high", L(a, "Veľa", "High")},
        };
        String cur = a.store.get("proactivity", "normal");
        for (String[] l : lv) {
            Button b = a.button(l[1], l[0].equals(cur));
            b.setOnClickListener(v -> {
                a.store.put("proactivity", l[0]);
                MonitorReceiver.schedule(a);
                a.showScreen("proaktivita");
            });
            levels.addView(b);
        }
        card.addView(a.text(L(a, "Miera proaktivity",
                "Proactivity level"), 13, MainActivity.MUTED, true));
        card.addView(levels);

        LinearLayout intervals = a.row();
        int curMin = a.store.getInt("monitor_interval_min", 120);
        for (int mins : new int[]{30, 60, 120, 360}) {
            Button b = a.button(mins < 60 ? mins + " min"
                    : (mins / 60) + " h", mins == curMin);
            b.setOnClickListener(v -> {
                a.store.putInt("monitor_interval_min", mins);
                MonitorReceiver.schedule(a);
                a.showScreen("proaktivita");
            });
            intervals.addView(b);
        }
        card.addView(a.text(L(a, "Interval kontrol",
                "Check interval"), 13, MainActivity.MUTED, true));
        card.addView(intervals);

        Switch callme = new Switch(a);
        callme.setText(L(a, "„Zavolaj mi“ pri dôležitom termíne",
                "„Call me“ for important deadlines"));
        callme.setTextColor(MainActivity.TEXT);
        callme.setChecked(a.store.getBool("callme_on", false));
        callme.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool("callme_on", checked);
            a.toast(checked
                    ? L(a, "Full-screen upozornenie zapnuté.",
                            "Full-screen alert on.")
                    : L(a, "Full-screen upozornenie vypnuté.",
                            "Full-screen alert off."));
        });
        card.addView(callme);
        card.addView(a.text(L(a,
                "Úprimne: „zavolaj mi“ je full-screen upozornenie s "
                + "vibráciou a hlasom po otvorení, nie reálny telefónny "
                + "hovor — ten by potreboval platené číslo/službu.",
                "Honestly: „call me“ is a full-screen alert with "
                + "vibration and voice on open, not a real phone call — "
                + "that would need a paid number/service."),
                12, MainActivity.MUTED, false));

        String last = a.store.get("monitor_last_events", "");
        if (!last.isEmpty()) {
            card.addView(a.text(L(a, "Posledné udalosti:\n",
                    "Last events:\n") + last, 13, MainActivity.TEXT, false));
        }
        LinearLayout row = a.row();
        Button check = a.button(L(a, "Skontrolovať teraz",
                "Check now"), true);
        check.setOnClickListener(v -> {
            a.toast(L(a, "Monitor kontroluje…", "Monitor checking…"));
            new Thread(() -> {
                String out = MonitorReceiver.runCheck(a, true);
                a.ui.post(() -> {
                    a.reply(out.isEmpty()
                            ? L(a, "Monitor: nič nové. Všetko pod kontrolou.",
                                    "Monitor: nothing new. All under control.")
                            : L(a, "Monitor našiel:\n", "Monitor found:\n")
                                    + out);
                    a.showScreen("proaktivita");
                });
            }).start();
        });
        row.addView(check);
        Button testCall = a.button(L(a, "Test „zavolaj mi“",
                "Test „call me“"), false);
        testCall.setOnClickListener(v -> {
            MonitorReceiver.notify(a, a.store, L(a,
                    "Test: takto vyzerá dôležité upozornenie.",
                    "Test: this is an important alert."), true, en(a));
            a.toast(L(a, "Testovacie upozornenie odoslané.",
                    "Test alert sent."));
        });
        row.addView(testCall);
        card.addView(row);
        a.content.addView(card);
    }

    // ---------------- Voice ID ----------------
    private static void buildVoiceId(MainActivity a) {
        LinearLayout card = a.card("VOICE ID");
        boolean ready = VoiceId.modelReady(a);
        boolean enrolled = VoiceId.enrolled(a);
        card.addView(a.text(L(a,
                "Odpovedá len tvojmu hlasu: model (" + VoiceId.sizeText()
                + ") beží offline v telefóne, odtlačok hlasu je "
                + "šifrovaný v telefóne a nahrávky sa neukladajú. "
                + "Experimentálne — keď overenie zlyhá, citlivé akcie "
                + "stále potvrdíš PINom, nezamkne ťa to von.",
                "Answers only to your voice: the model ("
                + VoiceId.sizeText() + ") runs offline on the phone, "
                + "the voiceprint is encrypted on the phone and "
                + "recordings are not saved. Experimental — if "
                + "verification fails, sensitive actions still confirm "
                + "by PIN; it never locks you out."),
                13, MainActivity.MUTED, false));
        card.addView(a.text(
                (ready ? "● " + L(a, "Model stiahnutý", "Model downloaded")
                       : "○ " + L(a, "Model nestiahnutý", "Model not downloaded"))
                + " · "
                + (enrolled ? L(a, "hlas zapísaný", "voice enrolled")
                            : L(a, "hlas nezapísaný", "voice not enrolled")),
                13, MainActivity.TEXT, true));

        TextView progress = a.text("", 13, MainActivity.MUTED, false);
        card.addView(progress);
        LinearLayout row = a.row();
        if (!ready) {
            Button dl = a.button(L(a, "Stiahnuť model",
                    "Download model"), true);
            dl.setOnClickListener(v -> {
                if (VoiceId.isDownloading()) {
                    VoiceId.cancelDownload();
                    progress.setText(L(a, "Ruším…", "Cancelling…"));
                    return;
                }
                progress.setText(L(a, "Sťahujem…", "Downloading…"));
                VoiceId.download(a, en(a), new VoiceId.Progress() {
                    @Override public void onProgress(long done, long total) {
                        a.ui.post(() -> progress.setText(
                                (done / 1000000) + " / "
                                + (total / 1000000) + " MB"));
                    }
                    @Override public void onDone(boolean ok, String msg) {
                        a.ui.post(() -> {
                            a.toast(msg);
                            a.showScreen("proaktivita");
                        });
                    }
                });
            });
            row.addView(dl);
        } else {
            Button enroll = a.button(enrolled
                    ? L(a, "Zapísať hlas znova", "Re-enroll voice")
                    : L(a, "Zapísať môj hlas", "Enroll my voice"), true);
            enroll.setOnClickListener(v -> enroll(a, progress));
            row.addView(enroll);
            if (enrolled) {
                Button test = a.button(L(a, "Otestovať hlas",
                        "Test voice"), false);
                test.setOnClickListener(v -> verify(a, progress, null));
                row.addView(test);
            }
        }
        card.addView(row);

        Switch on = new Switch(a);
        on.setText(L(a, "Voice ID pre citlivé potvrdenia",
                "Voice ID for sensitive confirmations"));
        on.setTextColor(MainActivity.TEXT);
        on.setChecked(a.store.getBool("voiceid_on", false));
        on.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool("voiceid_on", checked);
            a.toast(checked && !enrolled
                    ? L(a, "Najprv zapíš hlas, dovtedy platí PIN.",
                            "Enroll your voice first; PIN applies until then.")
                    : checked ? L(a, "Voice ID zapnuté.", "Voice ID on.")
                              : L(a, "Voice ID vypnuté.", "Voice ID off."));
        });
        card.addView(on);

        LinearLayout row2 = a.row();
        if (enrolled) {
            Button del = a.button(L(a, "Zmazať odtlačok",
                    "Delete voiceprint"), false);
            del.setOnClickListener(v -> a.confirm(
                    L(a, "Zmazať odtlačok hlasu?", "Delete voiceprint?"),
                    L(a, "Voice ID sa vypne.", "Voice ID will turn off."),
                    () -> {
                        VoiceId.clearEnrollment(a);
                        a.store.putBool("voiceid_on", false);
                        a.showScreen("proaktivita");
                    }));
            row2.addView(del);
        }
        if (ready) {
            Button delModel = a.button(L(a, "Zmazať model",
                    "Delete model"), false);
            delModel.setOnClickListener(v -> {
                VoiceId.deleteModel(a);
                a.showScreen("proaktivita");
            });
            row2.addView(delModel);
        }
        card.addView(row2);
        a.content.addView(card);
    }

    private static void enroll(MainActivity a, TextView status) {
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO}, 8801);
            a.toast(L(a, "Povoľ mikrofón a skús znova.",
                    "Allow the microphone and try again."));
            return;
        }
        status.setText(L(a,
                "Nahrávam 3 vzorky po 4 sekundy. Hovor prirodzene, "
                + "napríklad „VISION, toto je môj hlas“.",
                "Recording 3 samples of 4 seconds. Speak naturally, "
                + "e.g. „VISION, this is my voice“."));
        new Thread(() -> {
            try {
                float[][] embs = new float[3][];
                for (int i = 0; i < 3; i++) {
                    final int n = i + 1;
                    a.ui.post(() -> status.setText(
                            L(a, "Vzorka ", "Sample ") + n + "/3 — "
                            + L(a, "hovor…", "speak…")));
                    float[] samples = VoiceId.record(4);
                    if (VoiceId.rms(samples) < 0.01) {
                        throw new Exception(en(a)
                                ? "too quiet, try again closer"
                                : "príliš ticho, skús bližšie");
                    }
                    embs[i] = VoiceId.embedding(a, samples);
                }
                float[] avg = VoiceId.average(embs);
                boolean saved = VoiceId.saveEnrollment(a, avg);
                a.store.log(saved ? "hotové" : "zlyhalo",
                        en(a) ? "Voice ID enrollment" : "Voice ID zápis hlasu");
                a.ui.post(() -> {
                    a.toast(saved
                            ? L(a, "Hlas zapísaný. Otestuj ho.",
                                    "Voice enrolled. Test it.")
                            : L(a, "Uloženie zlyhalo.", "Saving failed."));
                    a.showScreen("proaktivita");
                });
            } catch (Exception e) {
                a.ui.post(() -> status.setText(
                        L(a, "Zápis zlyhal: ", "Enrollment failed: ")
                        + e.getMessage()));
            }
        }).start();
    }

    /** Verify the speaker; onYes runs only on match (or PIN fallback
     *  is offered by the caller when this reports failure). */
    static void verify(MainActivity a, TextView status, Runnable onYes) {
        verify(a, status, onYes, null);
    }

    static void verify(MainActivity a, TextView status, Runnable onYes,
                       Runnable onFail) {
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO}, 8801);
            if (status != null) status.setText(L(a,
                    "Povoľ mikrofón a skús znova.",
                    "Allow the microphone and try again."));
            return;
        }
        if (status != null) status.setText(L(a,
                "Počúvam 3 sekundy — povedz vetu…",
                "Listening 3 seconds — say a sentence…"));
        new Thread(() -> {
            try {
                float[] enrolled = VoiceId.loadEnrollment(a);
                if (enrolled == null) throw new Exception(en(a)
                        ? "voice not enrolled" : "hlas nie je zapísaný");
                float[] samples = VoiceId.record(3);
                float[] probe = VoiceId.embedding(a, samples);
                double score = VoiceId.cosine(enrolled, probe);
                float threshold = a.store.getInt("voiceid_threshold_pct",
                        (int) (VoiceId.DEFAULT_THRESHOLD * 100)) / 100f;
                boolean ok = score >= threshold;
                a.store.log(ok ? "hotové" : "neoverené",
                        (en(a) ? "Voice ID verify score "
                               : "Voice ID overenie skóre ")
                        + String.format("%.2f", score));
                a.ui.post(() -> {
                    String msg = (ok
                            ? L(a, "To si ty. Skóre ", "That's you. Score ")
                            : L(a, "Hlas nesedí. Skóre ",
                                    "Voice does not match. Score "))
                            + String.format("%.2f", score)
                            + " / " + String.format("%.2f", threshold);
                    if (status != null) status.setText(msg);
                    a.toast(msg);
                    if (ok && onYes != null) onYes.run();
                    if (!ok && onFail != null) onFail.run();
                });
            } catch (Exception e) {
                a.ui.post(() -> {
                    if (status != null) status.setText(
                            L(a, "Overenie zlyhalo: ",
                                    "Verification failed: ")
                            + e.getMessage());
                    if (onFail != null) onFail.run();
                });
            }
        }).start();
    }

    // ---------------- gestures ----------------
    private static CameraDevice gestureCamera;
    private static HandlerThread gestureThread;

    public static void closeGestures() {
        try {
            if (gestureCamera != null) gestureCamera.close();
        } catch (Exception ignored) {}
        gestureCamera = null;
        try {
            if (gestureThread != null) gestureThread.quitSafely();
        } catch (Exception ignored) {}
        gestureThread = null;
    }

    private static void buildGestures(MainActivity a) {
        LinearLayout card = a.card(L(a, "GESTÁ RUKOU",
                "HAND GESTURES"));
        card.addView(a.text(L(a,
                "Predvolene vypnuté. Základná detekcia pohybu pred "
                + "prednou kamerou (nie ML sledovanie ruky): mávnutie "
                + "= počúvaj, dlaň podržaná = stop, swipe = potvrď. "
                + "Kamera beží len na tejto obrazovke, nič sa "
                + "neukladá. Batéria: kamera žerie, používaj krátko.",
                "Off by default. Basic motion detection in front of "
                + "the front camera (not ML hand tracking): wave = "
                + "listen, palm hold = stop, swipe = confirm. Camera "
                + "runs only on this screen, nothing is saved. "
                + "Battery: the camera costs, use briefly."),
                13, MainActivity.MUTED, false));
        Switch on = new Switch(a);
        on.setText(L(a, "Gestá zapnuté", "Gestures on"));
        on.setTextColor(MainActivity.TEXT);
        on.setChecked(a.store.getBool("gestures_on", false));
        on.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool("gestures_on", checked);
            if (!checked) closeGestures();
            a.showScreen("proaktivita");
        });
        card.addView(on);
        if (a.store.getBool("gestures_on", false)) {
            TextView status = a.text(L(a,
                    "Namier prednú kameru na ruku a mávni…",
                    "Point the front camera at your hand and wave…"),
                    14, MainActivity.TEXT, true);
            card.addView(status);
            TextureView preview = new TextureView(a);
            card.addView(preview, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, a.dp(220)));
            startGestureCamera(a, preview, status);
        }
        a.content.addView(card);
    }

    private static void startGestureCamera(MainActivity a,
            TextureView preview, TextView status) {
        if (a.checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(
                    new String[]{Manifest.permission.CAMERA}, 8802);
            status.setText(L(a, "Povoľ kameru a otvor obrazovku znova.",
                    "Allow the camera and reopen this screen."));
            return;
        }
        gestureThread = new HandlerThread("ultron-gestures");
        gestureThread.start();
        Handler handler = new Handler(gestureThread.getLooper());
        ImageReader reader = ImageReader.newInstance(320, 240,
                ImageFormat.YUV_420_888, 2);
        final List<double[]> centroids = new ArrayList<>();
        final List<Double> areas = new ArrayList<>();
        final byte[][] prev = {null};
        final long[] lastGesture = {0};
        reader.setOnImageAvailableListener(r -> {
            Image img = null;
            try {
                img = r.acquireLatestImage();
                if (img == null) return;
                Image.Plane plane = img.getPlanes()[0];
                ByteBuffer buf = plane.getBuffer();
                int w = img.getWidth(), h = img.getHeight();
                int rowStride = plane.getRowStride();
                byte[] cur = new byte[w * h];
                for (int y = 0; y < h; y++) {
                    buf.position(y * rowStride);
                    buf.get(cur, y * w, w);
                }
                if (prev[0] != null && prev[0].length == cur.length) {
                    long sumX = 0, sumY = 0, count = 0;
                    for (int y = 0; y < h; y += 4) {
                        for (int x = 0; x < w; x += 4) {
                            int i = y * w + x;
                            int diff = Math.abs((cur[i] & 0xff)
                                    - (prev[0][i] & 0xff));
                            if (diff > 40) {
                                sumX += x; sumY += y; count++;
                            }
                        }
                    }
                    double area = count / (double) ((w / 4) * (h / 4));
                    if (count > 30) {
                        centroids.add(new double[]{
                                (sumX / (double) count) / w,
                                (sumY / (double) count) / h});
                        areas.add(area);
                        if (centroids.size() > 24) {
                            centroids.remove(0);
                            areas.remove(0);
                        }
                        Proactive.Gesture g =
                                Proactive.classifyGesture(centroids, areas);
                        long now = System.currentTimeMillis();
                        if (g != Proactive.Gesture.NONE
                                && now - lastGesture[0] > 2500) {
                            lastGesture[0] = now;
                            centroids.clear();
                            areas.clear();
                            a.ui.post(() -> onGesture(a, g, status));
                        }
                    }
                }
                prev[0] = cur;
            } catch (Exception ignored) {
            } finally {
                if (img != null) img.close();
            }
        }, handler);
        try {
            CameraManager cm = (CameraManager)
                    a.getSystemService(Context.CAMERA_SERVICE);
            String frontId = null;
            for (String id : cm.getCameraIdList()) {
                Integer facing = cm.getCameraCharacteristics(id).get(
                        CameraCharacteristics.LENS_FACING);
                if (facing != null && facing
                        == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontId = id;
                    break;
                }
            }
            if (frontId == null) {
                status.setText(L(a, "Predná kamera sa nenašla.",
                        "Front camera not found."));
                return;
            }
            cm.openCamera(frontId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    gestureCamera = camera;
                    try {
                        List<Surface> surfaces = Arrays.asList(
                                reader.getSurface());
                        camera.createCaptureSession(surfaces,
                                new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(
                                    CameraCaptureSession session) {
                                try {
                                    CaptureRequest.Builder b =
                                            camera.createCaptureRequest(
                                                    CameraDevice.TEMPLATE_PREVIEW);
                                    b.addTarget(reader.getSurface());
                                    session.setRepeatingRequest(b.build(),
                                            null, handler);
                                } catch (Exception ignored) {}
                            }
                            @Override public void onConfigureFailed(
                                    CameraCaptureSession session) {}
                        }, handler);
                    } catch (Exception ignored) {}
                }
                @Override public void onDisconnected(CameraDevice camera) {
                    camera.close();
                }
                @Override public void onError(CameraDevice camera,
                                              int error) {
                    camera.close();
                }
            }, handler);
        } catch (Exception e) {
            status.setText(L(a, "Kamera zlyhala: ", "Camera failed: ")
                    + e.getMessage());
        }
    }

    private static void onGesture(MainActivity a, Proactive.Gesture g,
                                  TextView status) {
        String name;
        switch (g) {
            case WAVE:
                name = L(a, "Mávnutie → počúvam", "Wave → listening");
                status.setText(name);
                a.store.log("hotové", "Gesto: mávnutie");
                a.showScreen("chat");
                a.startListening();
                break;
            case PALM_HOLD:
                name = L(a, "Dlaň → stop", "Palm → stop");
                status.setText(name);
                a.store.log("hotové", "Gesto: dlaň stop");
                a.stopSpeaking();
                if (AppControlRunner.isRunning()) {
                    AppControlRunner.stop(a, en(a));
                }
                break;
            case SWIPE_LEFT:
            case SWIPE_RIGHT:
                name = L(a, "Swipe → potvrdené", "Swipe → confirmed");
                status.setText(name);
                a.store.log("hotové", "Gesto: swipe potvrď");
                a.toast(name);
                break;
            default:
                break;
        }
    }

    // ---------------- habits + log ----------------
    private static void buildHabits(MainActivity a) {
        LinearLayout card = a.card(L(a, "NÁVYKY A LOG",
                "HABITS AND LOG"));
        List<String> habits = Proactive.habitRoutines(
                a.store.get("learn_log", ""), en(a));
        if (habits.isEmpty()) {
            card.addView(a.text(L(a,
                    "Zatiaľ žiadny návyk na rutinu. Keď úlohu úspešne "
                    + "zopakuješ 3×, navrhnem z nej rutinu — schváliš "
                    + "ju ty.",
                    "No habit for a routine yet. Repeat a task "
                    + "successfully 3× and I will propose a routine — "
                    + "you approve it."),
                    13, MainActivity.MUTED, false));
        } else {
            for (String h : habits) {
                card.addView(a.text("• " + h, 13,
                        MainActivity.TEXT, false));
            }
            Button routines = a.button(L(a, "Otvoriť rutiny",
                    "Open routines"), true);
            routines.setOnClickListener(v -> a.showScreen("rutiny"));
            card.addView(routines);
        }
        card.addView(a.text(Proactive.remainingPattern(en(a)),
                12, MainActivity.MUTED, false));
        a.content.addView(card);
    }
}
