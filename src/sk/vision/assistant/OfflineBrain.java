package sk.vision.assistant;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;

import com.google.mediapipe.tasks.genai.llminference.LlmInference;
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Real on-device LLM ("modik"): Qwen2.5 Instruct converted for MediaPipe
 * LLM Inference by the official litert-community (Apache-2.0, ungated).
 * The model is NOT bundled in the APK; the app downloads it on request
 * with resume, SHA-256 verification and delete. Inference runs fully
 * offline in this process. Gemma 3 1B was considered first, but its
 * HuggingFace repo is gated behind a licence login, so an ungated
 * Apache-2.0 model that Používateľ can actually download was chosen.
 */
public final class OfflineBrain {
    private OfflineBrain() {}

    public static final class Spec {
        public final String key, title, fileName, url, sha256, noteSk, noteEn;
        public final long sizeBytes;
        Spec(String key, String title, String fileName, String url, String sha256,
             long sizeBytes, String noteSk, String noteEn) {
            this.key = key; this.title = title; this.fileName = fileName;
            this.url = url; this.sha256 = sha256; this.sizeBytes = sizeBytes;
            this.noteSk = noteSk; this.noteEn = noteEn;
        }
        public String sizeText() {
            return String.format(java.util.Locale.ROOT, "%.0f MB", sizeBytes / 1e6);
        }
    }

    public static final Spec[] SPECS = {
        new Spec("qwen05", "Qwen2.5 0.5B Instruct (odporúčaný)",
                "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/"
                        + "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                "e608953f169aeb1bd7b9155fec2559825e08453fc209b84eda3a781ed0452fd2",
                546660344L,
                "Rýchly, šetrný k batérii. Slovenčina jednoduchšia, angličtina lepšia.",
                "Fast and battery-friendly. Simpler Slovak, better English."),
        new Spec("qwen15", "Qwen2.5 1.5B Instruct (silnejší)",
                "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/"
                        + "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                "8d867a7c93a6acf2892f08e0174e2f6f351ad256b7e3cfb6d6cd9c89794b42e0",
                1597913616L,
                "Múdrejší, ale pomalší, viac RAM a telefón sa môže zahriať.",
                "Smarter but slower, more RAM, phone may warm up.")
    };

    public static Spec spec(String key) {
        for (Spec s : SPECS) if (s.key.equals(key)) return s;
        return SPECS[0];
    }

    public static File modelDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "models");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File modelFile(Context ctx, Spec s) {
        return new File(modelDir(ctx), s.fileName);
    }

    private static File partFile(Context ctx, Spec s) {
        return new File(modelDir(ctx), s.fileName + ".part");
    }

    /** Ready = final file present with the exact expected size. */
    public static boolean isReady(Context ctx, Spec s) {
        File f = modelFile(ctx, s);
        return f.exists() && f.length() == s.sizeBytes;
    }

    public static long downloadedBytes(Context ctx, Spec s) {
        File f = modelFile(ctx, s);
        if (f.exists()) return f.length();
        File p = partFile(ctx, s);
        return p.exists() ? p.length() : 0;
    }

    public static long freeBytes(Context ctx) {
        try {
            StatFs st = new StatFs(ctx.getFilesDir().getAbsolutePath());
            return st.getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    public interface Progress {
        void onProgress(long done, long total);
        void onDone(boolean ok, String message);
    }

    private static final AtomicBoolean downloading = new AtomicBoolean(false);
    private static final AtomicBoolean cancelFlag = new AtomicBoolean(false);
    private static final AtomicBoolean pauseFlag = new AtomicBoolean(false);

    public static boolean isDownloading() { return downloading.get(); }
    public static void cancelDownload() { cancelFlag.set(true); }
    public static void pauseDownload() { pauseFlag.set(true); }

    /**
     * Downloads (or resumes) the model on a background thread.
     * Resume uses HTTP Range against the .part file; the final file is
     * only promoted after size + SHA-256 verification.
     */
    public static void download(Context ctx, Spec s, boolean en, Progress cb) {
        if (!downloading.compareAndSet(false, true)) {
            cb.onDone(false, en ? "A download is already running."
                    : "Sťahovanie už beží.");
            return;
        }
        cancelFlag.set(false);
        pauseFlag.set(false);
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String fail = null;
            try {
                File part = partFile(app, s);
                long have = part.exists() ? part.length() : 0;
                if (have > s.sizeBytes) { part.delete(); have = 0; }
                long free = freeBytes(app);
                if (free >= 0 && free < (s.sizeBytes - have) + 64L * 1024 * 1024) {
                    throw new IllegalStateException(en
                            ? "Not enough free space for the model."
                            : "Na model nie je dosť voľného miesta.");
                }
                HttpURLConnection c = (HttpURLConnection) new URL(s.url).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "VISION/2.1 (Android)");
                if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
                int code = c.getResponseCode();
                boolean append = have > 0 && code == 206;
                if (code != 200 && code != 206) {
                    throw new IllegalStateException("HTTP " + code);
                }
                if (!append) have = 0;
                long done = have;
                byte[] buf = new byte[128 * 1024];
                try (InputStream in = c.getInputStream();
                     OutputStream out = new FileOutputStream(part, append)) {
                    int n;
                    long lastReport = 0;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelFlag.get()) {
                            throw new InterruptedException("cancel");
                        }
                        while (pauseFlag.get() && !cancelFlag.get()) {
                            Thread.sleep(400);
                        }
                        out.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastReport > 400) {
                            lastReport = now;
                            final long d = done;
                            cb.onProgress(d, s.sizeBytes);
                        }
                    }
                } finally {
                    c.disconnect();
                }
                if (done != s.sizeBytes) {
                    throw new IllegalStateException(en
                            ? "Download incomplete (" + done + "/" + s.sizeBytes
                                    + "). Tap download again to resume."
                            : "Sťahovanie neúplné (" + done + "/" + s.sizeBytes
                                    + "). Ťukni znova na stiahnutie, pokračuje ďalej.");
                }
                cb.onProgress(done, s.sizeBytes);
                String hash = sha256(part);
                if (!s.sha256.equalsIgnoreCase(hash)) {
                    part.delete();
                    throw new IllegalStateException(en
                            ? "Checksum mismatch, file deleted. Try downloading again."
                            : "Kontrolný súčet nesedí, súbor som zmazal. Skús stiahnuť znova.");
                }
                File dest = modelFile(app, s);
                if (dest.exists()) dest.delete();
                if (!part.renameTo(dest)) {
                    throw new IllegalStateException(en
                            ? "Could not store the model file."
                            : "Model sa nepodarilo uložiť.");
                }
            } catch (InterruptedException e) {
                fail = en ? "Download cancelled. Partial file kept for resume."
                        : "Sťahovanie zrušené. Čiastočný súbor zostáva na pokračovanie.";
            } catch (Exception e) {
                fail = (en ? "Download failed: " : "Sťahovanie zlyhalo: ")
                        + e.getMessage()
                        + (en ? " Tap download again to resume."
                              : " Ťukni znova, pokračuje od miesta prerušenia.");
            } finally {
                downloading.set(false);
            }
            cb.onDone(fail == null, fail == null
                    ? (en ? "Offline model ready." : "Offline model je pripravený.")
                    : fail);
        }, "ultron-model-download").start();
    }

    /** Import a model file picked by the user (SAF) as a fallback path. */
    public static void importModel(Context ctx, Spec s, Uri uri, boolean en, Progress cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String fail = null;
            try {
                File part = partFile(app, s);
                long done = 0;
                byte[] buf = new byte[128 * 1024];
                try (InputStream in = app.getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(part, false)) {
                    if (in == null) throw new IllegalStateException("no stream");
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        cb.onProgress(done, s.sizeBytes);
                    }
                }
                if (done != s.sizeBytes || !s.sha256.equalsIgnoreCase(sha256(part))) {
                    part.delete();
                    throw new IllegalStateException(en
                            ? "That file is not the expected model (size/checksum)."
                            : "Ten súbor nie je očakávaný model (veľkosť/kontrolný súčet).");
                }
                File dest = modelFile(app, s);
                if (dest.exists()) dest.delete();
                if (!part.renameTo(dest)) throw new IllegalStateException("rename");
            } catch (Exception e) {
                fail = (en ? "Import failed: " : "Import zlyhal: ") + e.getMessage();
            }
            cb.onDone(fail == null, fail == null
                    ? (en ? "Offline model imported." : "Offline model importovaný.")
                    : fail);
        }, "ultron-model-import").start();
    }

    public static boolean deleteModel(Context ctx, Spec s) {
        closeEngine();
        boolean ok = true;
        File f = modelFile(ctx, s);
        if (f.exists()) ok = f.delete();
        File p = partFile(ctx, s);
        if (p.exists()) ok = p.delete() && ok;
        return ok;
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[256 * 1024];
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    // ---------------- inference ----------------
    private static LlmInference engine;
    private static String engineKey = "";
    // 8.10 D4: a reentrant lock instead of a monitor, so a second
    // generation request can WAIT WITH A TIMEOUT instead of
    // blocking on the global lock for up to a whole 180 s
    // generation (and Stop can interrupt the wait).
    private static final java.util.concurrent.locks.ReentrantLock LOCK =
            new java.util.concurrent.locks.ReentrantLock();

    public static void closeEngine() {
        LOCK.lock();
        try {
            try { if (engine != null) engine.close(); } catch (Throwable ignored) {}
            engine = null;
            engineKey = "";
        } finally {
            LOCK.unlock();
        }
    }

    public interface TokenCb { void onToken(String partial); }

    /**
     * Blocking generation on the caller's (background) thread with
     * streaming partial results. Never throws: errors come back in
     * AiResult.error so the app cannot crash on a native failure.
     */
    public static Net.AiResult generate(Context ctx, Spec s, String system,
                                        String user, TokenCb tokenCb) {
        return ModelTrace.track(AiProviders.OFFLINE, s.key, () -> generateRaw(ctx, s, system, user, tokenCb));
    }

    private static Net.AiResult generateRaw(Context ctx, Spec s, String system,
                                        String user, TokenCb tokenCb) {
        Net.AiResult r = new Net.AiResult();
        String stage="kontrola súboru";
        boolean locked;
        try {
            locked = LOCK.tryLock(20, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            r.fault = ModelTrace.Fault.LOCAL;
            r.error = "Čakanie na offline model bolo prerušené.";
            return r;
        }
        if (!locked) {
            r.fault = ModelTrace.Fault.LOCAL;
            r.error = "Offline model je zaneprázdnený inou požiadavkou. "
                    + "Skús o chvíľu znova.";
            return r;
        }
        try {
            try {
                if (!isReady(ctx, s)) {
                    r.error = "Offline model nie je stiahnutý.";
                    return r;
                }
                if (engine == null || !s.key.equals(engineKey)) {
                    closeEngineLocked();
                    stage="vytvorenie runtime";
                    LlmInference.LlmInferenceOptions opts =
                            LlmInference.LlmInferenceOptions.builder()
                                    .setModelPath(modelFile(ctx, s).getAbsolutePath())
                                    .setMaxTokens(1280)
                                    .setMaxTopK(40)
                                    .setPreferredBackend(LlmInference.Backend.CPU)
                                    .build();
                    engine = LlmInference.createFromOptions(
                            ctx.getApplicationContext(), opts);
                    engineKey = s.key;
                }
                stage="nastavenie relácie";
                LlmInferenceSession.LlmInferenceSessionOptions sopts =
                        LlmInferenceSession.LlmInferenceSessionOptions.builder()
                                .setTopK(40)
                                .setTopP(0.92f)
                                .setTemperature(0.7f)
                                .build();
                String prompt = "<|im_start|>system\n" + system + "<|im_end|>\n"
                        + "<|im_start|>user\n" + user + "<|im_end|>\n"
                        + "<|im_start|>assistant\n";
                StringBuilder sb = new StringBuilder();
                // 8.11 cleanup: the old err[]/latch pair was dead —
                // err was never assigned and the latch never awaited;
                // future.get() below is the real wait and its
                // failures reach the outer catch with the stage name.
                try (LlmInferenceSession session =
                             LlmInferenceSession.createFromOptions(engine, sopts)) {
                    session.addQueryChunk(prompt);
                    stage="generovanie";
                    com.google.common.util.concurrent.ListenableFuture<String> future =
                        session.generateResponseAsync((partial, done) -> {
                        if (partial != null) {
                            sb.append(partial);
                            if (tokenCb != null) tokenCb.onToken(sb.toString());
                        }
                    });
                    try {
                        String complete=future.get(180, TimeUnit.SECONDS);
                        if(sb.length()==0 && complete!=null) sb.append(complete);
                    } catch (java.util.concurrent.TimeoutException timeout) {
                        try { session.cancelGenerateResponseAsync(); }
                        catch (Throwable ignored) {}
                        r.fault=ModelTrace.Fault.TIMEOUT;
                        r.error = "Offline model odpovedal príliš pomaly, prerušil som to.";
                        return r;
                    }
                }
                String text = sb.toString()
                        .replace("<|im_end|>", "").replace("<|endoftext|>", "")
                        .trim();
                r.text = text;
                r.ok = !text.isEmpty();
                if (!r.ok) r.error = "Offline model nevrátil odpoveď.";
                return r;
            } catch (Throwable t) {
                // native load / OOM / incompatible model: stay alive, say so
                closeEngineLocked();
                r.ok = false;
                r.fault=ModelTrace.Fault.LOCAL;
                StackTraceElement[] frames=t.getStackTrace();
                String location=frames.length==0?"":frames[0].getClassName()+"."+frames[0].getMethodName();
                String detail=stage+" · "+t.getClass().getSimpleName()+" · "+location;
                CommLog.add(ctx,"Offline "+detail);
                r.error = "Offline model zlyhal · "+detail;
                return r;
            }
        } finally {
            LOCK.unlock();
        }
    }

    private static void closeEngineLocked() {
        try { if (engine != null) engine.close(); } catch (Throwable ignored) {}
        engine = null;
        engineKey = "";
    }
}
