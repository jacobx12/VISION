package sk.vision.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotterResult;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

import java.io.File;

/**
 * Wake word foreground service (v2.4). Listens offline for
 * "Ultron"/"VISION" with sherpa-onnx keyword spotting, even with the
 * screen locked. Audio is processed in this process only, never
 * recorded, stored or sent anywhere. Pauses itself while Ultron
 * speaks or listens to a command (echo guard), during quiet hours
 * (if enabled) and on the user's tap in the notification.
 */
public final class WakeService extends Service {
    public static final String ACTION_START = "sk.vision.assistant.WAKE_START";
    public static final String ACTION_STOP = "sk.vision.assistant.WAKE_STOP";
    public static final String ACTION_PAUSE = "sk.vision.assistant.WAKE_PAUSE";
    public static final String ACTION_RESUME = "sk.vision.assistant.WAKE_RESUME";
    public static final String ACTION_OFF = "sk.vision.assistant.WAKE_OFF";
    static final String CH_WAKE = "ultron_wake";
    static final int NOTIF_ID = 4243;
    private static final int SAMPLE_RATE = 16000;

    public static volatile boolean running = false;
    static volatile String lexiconInfo="—";
    static volatile boolean micHeld;
    static volatile float testPeak;
    static volatile long testSamples;
    public static volatile float lastLevel = 0f;
    public static volatile String lastLabel = "";
    public static volatile long lastWakeAt = 0;
    public static volatile String lastError = "";
    // 3.6 diagnostics: live gate reason + heartbeat
    public static volatile String gateReason = "";
    public static volatile boolean listeningNow = false;
    public static volatile long lastChunkAt = 0;
    public static volatile long heartbeatAt = 0;
    /** 4.2: true while MainActivity is resumed (same process). */
    public static volatile boolean foregroundApp = false;

    private volatile boolean stopFlag = false;
    private volatile boolean restartRequested = false;

    /** Internal control flow: rebuild spotter with new settings. */
    private static final class RestartSignal extends RuntimeException {}
    private Thread worker;
    private Store store;

    public static boolean start(Context ctx) {
        Intent i = new Intent(ctx, WakeService.class).setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
            return true;
        } catch (Exception e) {
            // Android 14+/Xiaomi refuse a microphone FGS started from
            // the background (boot, update) — record it visibly, the
            // app-open ensureRunning() below is the recovery path.
            lastError = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            Store st = new Store(ctx);
            st.put("conn_err_wakeword", lastError);
            st.put("wake_last_error", lastError);
            st.log("zlyhalo",
                    "Wake službu sa nepodarilo spustiť: " + lastError);
            return false;
        }
    }

    /** Stop the service WITHOUT touching wake_enabled (3.6: the old
     *  ACTION_STOP flipped the master switch off, so changing the
     *  word/sensitivity in settings killed wake word for good).
     *  Callers that mean "off" set wake_enabled themselves, or use
     *  the notification Turn off (ACTION_OFF). */
    public static void stop(Context ctx) {
        try {
            ctx.startService(new Intent(ctx, WakeService.class)
                    .setAction(ACTION_STOP));
        } catch (Exception e) {
            // background startService can be refused; the loop also
            // exits by itself when wake_enabled/test turn off
            lastError = e.getClass().getSimpleName();
        }
    }

    /** 3.6 self-heal: if Používateľ left wake word on but the service is
     *  dead (Xiaomi kill, app update, reboot refusal), restart it
     *  whenever the app comes to the foreground. */
    public static void ensureRunning(Context ctx) {
        try {
            Store st = new Store(ctx);
            if (!WakeWord.enabled(st) || running) return;
            if (!WakeWord.isReady(ctx)) return;
            if (ctx.checkSelfPermission(
                    android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) return;
            st.log("hotové", "Wake word bol zapnutý, ale služba "
                    + "nebežala — reštartujem ju.");
            start(ctx);
        } catch (Exception ignored) {}
    }

    /** 4.2 foreground fallback: app open = "Ultron" reacts even
     *  with background listening off. Only when model + mic ready;
     *  never prompts from here. */
    public static void ensureForeground(Context ctx) {
        try {
            Store st = new Store(ctx);
            if (!WakeWord.fgEnabled(st) || running) return;
            if (!WakeWord.isReady(ctx)) return;
            if (ctx.checkSelfPermission(
                    android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) return;
            start(ctx);
        } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        store = new Store(this);
        ensureChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_OFF.equals(action)) {
            store.putBool("wake_enabled", false);
            store.putBool("wake_paused_manual", false);
            shutdown();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            shutdown(); // wake_enabled untouched (3.6)
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(action)) {
            store.putBool("wake_paused_manual", true);
            if (!running) { stopSelf(); return START_NOT_STICKY; }
            updateNotification();
            return START_STICKY;
        }
        if (ACTION_RESUME.equals(action)) {
            store.putBool("wake_paused_manual", false);
            if (!running) {
                // fall through to the START path below
                action = ACTION_START;
            } else {
                updateNotification();
                return START_STICKY;
            }
        }
        // START
        try {
            Notification n = buildNotification();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            store.put("wake_last_error", lastError);
            store.put("conn_err_wakeword", lastError);
            store.log("zlyhalo", "Wake foreground štart: " + lastError);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            stopFlag = false;
            running = true;
            worker = new Thread(this::listenLoop, "ultron-wake");
            worker.start();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        stopFlag = true;
        running = false;
        super.onDestroy();
    }

    private void shutdown() {
        stopFlag = true;
        running = false;
        try { stopForeground(true); } catch (Exception ignored) {}
        stopSelf();
    }

    private void listenLoop() {
        KeywordSpotter spotter = null;
        OnlineStream stream = null;
        AudioRecord recorder = null;
        try {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new IllegalStateException("mic-permission");
            }
            if (!WakeWord.isReady(this)) {
                throw new IllegalStateException("model-missing");
            }
            File dir = WakeWord.modelDir(this);
            String selectedWord=WakeWord.word(store);
            String sensitivity=WakeWord.effectiveSensitivity(store,foregroundApp);
            String builtFor=selectedWord+"|"+sensitivity;
            File keywords=WakeWord.writeKeywords(this,selectedWord,sensitivity);
            OnlineTransducerModelConfig transducer =
                    new OnlineTransducerModelConfig();
            transducer.setEncoder(new File(dir,
                    "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx")
                    .getAbsolutePath());
            transducer.setDecoder(new File(dir,
                    "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx")
                    .getAbsolutePath());
            transducer.setJoiner(new File(dir,
                    "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx")
                    .getAbsolutePath());
            OnlineModelConfig model = new OnlineModelConfig();
            model.setTransducer(transducer);
            model.setTokens(new File(dir, "tokens.txt").getAbsolutePath());
            model.setNumThreads(1);
            model.setProvider("cpu");
            model.setModelType("zipformer2");
            float[] st=WakeWord.scoreThreshold(sensitivity);
            KeywordSpotterConfig config = new KeywordSpotterConfig();
            config.setFeatConfig(new FeatureConfig(SAMPLE_RATE, 80, 0.0f));
            config.setModelConfig(model);
            config.setMaxActivePaths(4);
            config.setKeywordsFile(keywords.getAbsolutePath());
            config.setKeywordsScore(st[0]);
            config.setKeywordsThreshold(st[1]);
            config.setNumTrailingBlanks(2);
            spotter = new KeywordSpotter(null, config);
            stream = spotter.createStream("");
            CommLog.add(this,"WAKE "+selectedWord+" • "+lexiconInfo);

            // 4.2: recorder opens lazily in the loop and is RELEASED
            // whenever a gate blocks listening (echo pause while
            // Ultron speaks / STT listens). Before, the service held
            // the mic open through the whole pause, so the speech
            // recognizer after a wake could get silence on Xiaomi.
            lastError = "";
            store.put("wake_last_error", "");
            store.put("conn_err_wakeword", "");
            heartbeatAt = System.currentTimeMillis();
            store.putLong("wake_heartbeat", heartbeatAt);
            store.log("hotové", "Wake word počúva ("
                    + WakeWord.word(store) + ", citlivosť "
                    + WakeWord.sensitivity(store) + ").");
            updateNotification();

            short[] pcm = new short[SAMPLE_RATE / 10]; // 100 ms chunks
            float[] samples = new float[pcm.length];
            PowerManager pm = (PowerManager)
                    getSystemService(Context.POWER_SERVICE);
            long listenedMs = 0;
            long lastSave = System.currentTimeMillis();
            long lastWakeLocal = 0;
            boolean wasListening = true;

            int readErrors = 0;
            float smoothGain = 1.0f;

            while (!stopFlag) {
                long nowMs = System.currentTimeMillis();
                // word/sensitivity changed in settings: rebuild the
                // spotter in place (3.6 — no stop/start, switch stays)
                if (!builtFor.equals(WakeWord.configSignature(store,
                        foregroundApp))) {
                    throw new RestartSignal();
                }
                // master switch off, no test, app not in foreground:
                // exit cleanly (4.2 foreground fallback keeps it)
                if (!WakeWord.enabled(store)
                        && store.getLong("wake_test_until", 0) <= nowMs
                        && !WakeWord.shouldListenFg(
                                WakeWord.fgEnabled(store), foregroundApp,
                                0, nowMs)) {
                    break;
                }
                boolean screenOn = pm == null || pm.isInteractive();
                boolean test = store.getLong("wake_test_until", 0) > nowMs;
                boolean fg = WakeWord.shouldListenFg(
                        WakeWord.fgEnabled(store), foregroundApp,
                        store.getLong("wake_pause_until", 0), nowMs);
                boolean listen = fg || WakeWord.shouldListen(
                        WakeWord.enabled(store),
                        store.getBool("wake_paused_manual", false),
                        store.getLong("wake_pause_until", 0), nowMs,
                        WakeWord.respectQuiet(store),
                        WakeWord.inQuietHours(store),
                        WakeWord.screenOffOnly(store), screenOn,
                        store.getLong("wake_test_until", 0));
                gateReason = test ? "test"
                        : listen ? (fg && !WakeWord.enabled(store)
                                ? "foreground" : "")
                        : store.getLong("wake_pause_until", 0) > nowMs
                                ? "echo"
                        : !WakeWord.enabled(store) ? "disabled"
                        : store.getBool("wake_paused_manual", false)
                                ? "paused"
                        : store.getLong("wake_pause_until", 0) > nowMs
                                ? "echo"
                        : WakeWord.respectQuiet(store)
                                && WakeWord.inQuietHours(store) ? "quiet"
                        : "screenoff";
                listeningNow = listen && recorder!=null;
                if (!listen) {
                    // release the mic so STT/TTS own it (4.2)
                    if (recorder != null) {
                        try { recorder.stop(); } catch (Exception ignored) {}
                        try { recorder.release(); } catch (Exception ignored) {}
                        recorder = null;
                        micHeld=false;
                    }
                    if (wasListening) {
                        try { spotter.reset(stream); } catch (Exception ignored) {}
                        wasListening = false;
                    }
                    lastLevel = 0f;
                    heartbeatAt = nowMs;
                    Thread.sleep(200);
                    continue;
                }
                if (recorder == null) {
                    micHeld=true;
                    recorder = openRecorder();
                    if (recorder == null) {
                        micHeld=false;
                        if (++readErrors > 25) {
                            throw new IllegalStateException("mic-init");
                        }
                        Thread.sleep(300);
                        continue;
                    }
                    readErrors = 0;
                }
                int read = recorder.read(pcm, 0, pcm.length);
                if (read < 0) {
                    if (++readErrors > 50) {
                        throw new IllegalStateException(
                                "mic-read-error " + read);
                    }
                    Thread.sleep(200);
                    continue;
                }
                readErrors = 0;
                lastChunkAt = System.currentTimeMillis();
                if (lastChunkAt - heartbeatAt > 5000) {
                    heartbeatAt = lastChunkAt;
                    store.putLong("wake_heartbeat", heartbeatAt);
                }
                // level meter always moves (3.6) so the test shows the
                // mic works even when a gate blocks detection
                double sum = 0;
                for (int i = 0; i < read; i++) {
                    sum += (double) pcm[i] * pcm[i];
                }
                double rms = read > 0 ? Math.sqrt(sum / read) / 32768.0 : 0;
                lastLevel = (float) Math.min(1.0, rms * 6.0);
                listeningNow=true;
                if(test){testPeak=Math.max(testPeak,lastLevel);testSamples+=read;}
                wasListening = true;
                float targetGain = WakeWord.gainForRms(rms);
                smoothGain += (targetGain - smoothGain) * 0.3f;
                for (int i = 0; i < read; i++) {
                    float v = pcm[i] / 32768.0f * smoothGain;
                    samples[i] = Math.max(-1.0f, Math.min(1.0f, v));
                }
                float[] chunk = samples;
                if (read != samples.length) {
                    chunk = new float[read];
                    System.arraycopy(samples, 0, chunk, 0, read);
                }
                stream.acceptWaveform(chunk, SAMPLE_RATE);
                listenedMs += read * 1000L / SAMPLE_RATE;
                while (spotter.isReady(stream)) {
                    spotter.decode(stream);
                    KeywordSpotterResult result = spotter.getResult(stream);
                    String keyword = result == null ? ""
                            : result.getKeyword();
                    if (keyword != null && !keyword.isEmpty()) {
                        long now = System.currentTimeMillis();
                        spotter.reset(stream);
                        if (now - lastWakeLocal > 3000 && selectedWord.equals(WakeWord.word(store))) {
                            lastWakeLocal = now;
                            onWake(keyword);
                        }
                    }
                }
                long now = System.currentTimeMillis();
                if (now - lastSave > 60000) {
                    lastSave = now;
                    store.putLong("wake_listen_seconds",
                            store.getLong("wake_listen_seconds", 0)
                                    + listenedMs / 1000);
                    listenedMs = 0;
                }
            }
            if (listenedMs > 0) {
                store.putLong("wake_listen_seconds",
                        store.getLong("wake_listen_seconds", 0)
                                + listenedMs / 1000);
            }
        } catch (RestartSignal r) {
            restartRequested = true;
        } catch (Throwable t) {
            lastError = t.getMessage() == null
                    ? t.getClass().getSimpleName() : t.getMessage();
            store.put("conn_err_wakeword", lastError);
            store.put("wake_last_error", lastError);
            store.log("zlyhalo", "Wake word: " + lastError);
            CommLog.add(this, "WAKE chyba: " + lastError);
        } finally {
            listeningNow = false;
            gateReason = "";
            running = false;
            try { if (recorder != null) { recorder.stop(); recorder.release(); } }
            catch (Exception ignored) {}
            micHeld=false;
            try { if (stream != null) stream.release(); } catch (Exception ignored) {}
            try { if (spotter != null) spotter.release(); } catch (Exception ignored) {}
            if (restartRequested && !stopFlag) {
                restartRequested = false;
                running = true;
                worker = new Thread(this::listenLoop, "ultron-wake");
                worker.start();
                return;
            }
            if (!stopFlag) {
                if (lastError.isEmpty()) {
                    // clean self-exit (switched off / test ended)
                    try { stopForeground(true); } catch (Exception ignored) {}
                } else {
                    // engine failed: do not spin, tell Používateľ
                    try {
                        NotificationManager nm = (NotificationManager)
                                getSystemService(
                                        Context.NOTIFICATION_SERVICE);
                        if (nm != null) {
                            nm.notify(NOTIF_ID, buildNotification());
                        }
                    } catch (Exception ignored) {}
                }
                stopSelf();
            }
        }
    }

    /** Open the mic (VOICE_RECOGNITION first — less aggressive noise
     *  suppression than MIC on Xiaomi — MIC fallback). Null on fail. */
    private AudioRecord openRecorder() {
        try {
            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            int bufSize = Math.max(minBuf, SAMPLE_RATE);
            AudioRecord r = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufSize);
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                try { r.release(); } catch (Exception ignored) {}
                r = new AudioRecord(MediaRecorder.AudioSource.MIC,
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, bufSize);
            }
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                try { r.release(); } catch (Exception ignored) {}
                return null;
            }
            r.startRecording();
            if (r.getRecordingState()
                    != AudioRecord.RECORDSTATE_RECORDING) {
                try { r.release(); } catch (Exception ignored) {}
                return null;
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    private void onWake(String label) {
        lastLabel = label;
        lastWakeAt = System.currentTimeMillis();
        WakeWord.logWake(this, label);
        CommLog.add(this, "WAKE zachytené: " + label
                + (foregroundApp ? " (v appke)" : " (pozadie)"));
        if (WakeWord.testActive(store)) {
            // in-app test: beep/vibrate only, do not hijack the
            // screen into a command conversation (3.6)
            try {
                Vibrator v = (Vibrator) getSystemService(
                        Context.VIBRATOR_SERVICE);
                if (v != null && Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(120,
                            VibrationEffect.DEFAULT_AMPLITUDE));
                }
            } catch (Exception ignored) {}
            return;
        }
        // echo guard: stay quiet while the command conversation runs
        WakeWord.pauseFor(this, 15000);
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) {
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(120,
                            VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(120);
                }
            }
        } catch (Exception ignored) {}
        try {
            ToneGenerator tone = new ToneGenerator(
                    AudioManager.STREAM_NOTIFICATION, 60);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 180);
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(tone::release, 400);
        } catch (Exception ignored) {}

        Intent open = new Intent(this, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.putExtra("action", "wake");
        open.putExtra("wake_label", label);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        // Full-screen intent wakes the lock screen; also try a direct
        // launch (works when the app is already in foreground).
        try {
            PendingIntent full = PendingIntent.getActivity(this, 4244, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            boolean en = "en".equals(store.get("last_lang", "sk"));
            Notification n = new Notification.Builder(this, CH_WAKE)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(store.assistantName())
                    .setContentText(en ? "Listening…" : "Počúvam…")
                    .setContentIntent(full)
                    .setFullScreenIntent(full, true)
                    .setCategory(Notification.CATEGORY_CALL)
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build();
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID + 1, n);
        } catch (Exception ignored) {}
        try { startActivity(open); } catch (Exception ignored) {}
        updateNotification();
    }

    private void ensureChannel() {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(CH_WAKE) != null) return;
            NotificationChannel ch = new NotificationChannel(CH_WAKE,
                    "VISION wake word", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Offline počúvanie wake slova VISION");
            nm.createNotificationChannel(ch);
        } catch (Exception ignored) {}
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && running) nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {}
    }

    private Notification buildNotification() {
        boolean en = "en".equals(store.get("last_lang", "sk"));
        boolean paused = store.getBool("wake_paused_manual", false);
        String word = WakeWord.word(store);
        String wordText = word;
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("action", "wake_settings");
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 4243, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pausePi = PendingIntent.getService(this, 4245,
                new Intent(this, WakeService.class)
                        .setAction(paused ? ACTION_RESUME : ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stopPi = PendingIntent.getService(this, 4246,
                new Intent(this, WakeService.class).setAction(ACTION_OFF),
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        String text;
        if (!lastError.isEmpty() && !running) {
            text = en ? "Wake word error: " + lastError
                    : "Wake word chyba: " + lastError;
        } else if (paused) {
            text = en ? "Paused — tap Resume to listen again."
                    : "Pozastavené — ťukni Pokračovať.";
        } else {
            text = en ? "Listening offline for “" + wordText + "”. "
                            + "Audio never leaves the phone."
                      : "Offline počúvam „" + wordText + "“. "
                            + "Audio nikdy neodchádza z telefónu.";
        }
        return new Notification.Builder(this, CH_WAKE)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(store.assistantName() + " wake word")
                .setContentText(text)
                .setContentIntent(content)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null,
                        paused ? (en ? "Resume" : "Pokračovať")
                               : (en ? "Pause" : "Pozastaviť"),
                        pausePi).build())
                .addAction(new Notification.Action.Builder(null,
                        en ? "Turn off" : "Vypnúť", stopPi).build())
                .build();
    }
}
