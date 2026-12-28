package sk.vision.assistant;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Wake word on background (v2.4): offline keyword spotting with
 * sherpa-onnx (Apache-2.0) and the small English KWS zipformer model
 * (3.3M params, int8, Apache-2.0). Audio never leaves the phone and
 * nothing is recorded or stored — the engine only listens for the
 * wake word. The model (~5 MB) is downloaded on request like the
 * offline brain, with resume and SHA-256 verification per file.
 *
 * Engine choice, honestly: sherpa-onnx KWS is purpose-built keyword
 * spotting (lower battery than a full ASR), its BPE tokens can spell
 * ULTRON/JARVIS (verified against the model's bpe.model:
 * ULTRON = "▁ UL T RO N", JARVIS = "▁JA R VI S"), and the native libs
 * fit the manual toolchain. Vosk (full ASR, 40 MB model, wake word
 * may be out of vocabulary) and openWakeWord (only pre-trained
 * "hey jarvis", CC BY-NC-SA weights) were worse fits.
 */
public final class WakeWord {
    private WakeWord() {}

    // ---- model files (official ModelScope repo, hashes cross-checked
    // against the sherpa-onnx GitHub kws-models release tarball) ----
    public static final class ModelFile {
        public final String name, sha256;
        public final long size;
        ModelFile(String name, long size, String sha256) {
            this.name = name; this.size = size; this.sha256 = sha256;
        }
    }

    private static final String BASE =
            "https://modelscope.cn/models/pkufool/"
            + "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01"
            + "/resolve/master/";

    public static final ModelFile[] FILES = {
        new ModelFile("encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                4807159L,
                "1e721676515bcd42a186979733981213c66c80db680e1cc582dfedf3be76e678"),
        new ModelFile("decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                277985L,
                "e40ff43297abe815e8898494c17e71bba2152d9d40fa3eb803f75d0f7533329a"),
        new ModelFile("joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                163380L,
                "eae9da0c7e1e6c6a3f4cc42d167899c388f6c6701b94cb96320e4f55df79624c"),
        new ModelFile("tokens.txt", 5006L,
                "fd2ded4050a55d2b1578870ba8697d02371980217806b7558bd0a5cc60f3ba53"),
    };

    public static long totalBytes() {
        long t = 0;
        for (ModelFile f : FILES) t += f.size;
        return t;
    }

    public static String sizeText() {
        return String.format(Locale.ROOT, "%.1f MB", totalBytes() / 1e6);
    }

    public static File modelDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "wake-model");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static boolean isReady(Context ctx) {
        File d = modelDir(ctx);
        for (ModelFile f : FILES) {
            File file = new File(d, f.name);
            if (!file.exists() || file.length() != f.size) return false;
        }
        return true;
    }

    public static long downloadedBytes(Context ctx) {
        File d = modelDir(ctx);
        long t = 0;
        for (ModelFile f : FILES) {
            File file = new File(d, f.name);
            if (file.exists()) { t += Math.min(file.length(), f.size); continue; }
            File part = new File(d, f.name + ".part");
            if (part.exists()) t += Math.min(part.length(), f.size);
        }
        return t;
    }

    public static void deleteModel(Context ctx) {
        File d = modelDir(ctx);
        File[] files = d.listFiles();
        if (files != null) for (File f : files) f.delete();
    }

    // ---- settings (new keys only, data from 2.3 stays) ----
    public static boolean enabled(Store s) {
        return s.getBool("wake_enabled", false);
    }
    public static String word(Store s) { return WakeChoice.stored(s.get("wake_word","vision")); }
    public static String sensitivity(Store s) {
        return s.get("wake_sensitivity", "normal");
    }
    public static boolean respectQuiet(Store s) {
        return s.getBool("wake_quiet", false); // 3.6: default off, quiet blocked night listening
    }
    public static boolean screenOffOnly(Store s) {
        return s.getBool("wake_screen_off_only", false);
    }
    public static String action(Store s) {
        return s.get("wake_action", "hud");
    }
    /** 4.2 foreground fallback: while the app is open, "Ultron" must
     *  react even when background listening is off. Default on. */
    public static boolean fgEnabled(Store s) {
        return s.getBool("wake_fg_enabled", true);
    }
    /** Foreground uses high sensitivity: Slovak pronunciation at
     *  arm's length scored under the normal threshold (Používateľ:
     *  "poviem ultron a nereaguje"). */
    public static String effectiveSensitivity(Store s, boolean foreground) {
        return foreground && fgEnabled(s) ? "high" : sensitivity(s);
    }
    /** Foreground gate: bypasses master switch, manual pause, quiet
     *  hours and screen-off-only — never the echo pause. Pure. */
    public static boolean shouldListenFg(boolean fgEnabled,
                                         boolean foregroundApp,
                                         long pauseUntil, long now) {
        if (!fgEnabled || !foregroundApp) return false;
        return pauseUntil <= now;
    }

    /** Score/threshold per sensitivity. Higher threshold = stricter
     *  (fewer false wakes, may miss quiet speech). */
    public static float[] scoreThreshold(String sensitivity) {
        // 3.6: more sensitive at every level — Slovak pronunciation of
        // "Ultron" scored under the old normal threshold (0.25) and
        // the user's wake word never fired. High is for quiet/far speech.
        if ("low".equals(sensitivity)) return new float[]{1.2f, 0.30f};
        if ("high".equals(sensitivity)) return new float[]{2.5f, 0.10f};
        return new float[]{1.8f, 0.18f};
    }

    /** Soft gain for quiet/far speech (3.6): boost only quiet audio,
     *  clamp so room noise is not amplified into false wakes. Pure. */
    public static float gainForRms(double rms) {
        if (rms <= 0.0001) return 1.0f;
        if (rms >= 0.04) return 1.0f;
        return (float) Math.max(1.0, Math.min(4.0, 0.04 / rms));
    }

    /** Config signature; the service rebuilds the spotter when it
     *  changes instead of being stopped (3.6 restart bug fix). */
    public static String configSignature(Store s) {
        return configSignature(s, false);
    }
    public static String configSignature(Store s, boolean foreground) {
        return word(s) + "|" + effectiveSensitivity(s, foreground);
    }

    public static File writeKeywords(Context ctx, Store s) {
        return writeKeywords(ctx, s, false);
    }
    public static File writeKeywords(Context ctx, Store s,
                                     boolean foreground) {
        return writeKeywords(ctx,word(s),effectiveSensitivity(s,foreground));
    }
    static File writeKeywords(Context ctx,String word,String sensitivity){
        File dir=modelDir(ctx),f=new File(dir,"keywords.txt");
        float[] st=scoreThreshold(sensitivity);
        try{
            VisionWakeLexicon lex=new VisionWakeLexicon(new FileInputStream(new File(dir,"tokens.txt")));
            String keywords=lex.build(word,st[0],st[1]);
            try(OutputStream out=new FileOutputStream(f)){
                out.write(keywords.getBytes(StandardCharsets.UTF_8));
            }
            WakeService.lexiconInfo=keywords.split("\n").length+" • "+keywords.split(" :")[0];
            return f;
        }catch(Exception e){
            WakeService.lexiconInfo="chyba";
            throw new IllegalStateException("VISION slovník: "+e.getMessage(),e);
        }
    }

    /** Pure decision: should the service feed audio to the engine now? */
    public static boolean shouldListen(boolean enabled, boolean pausedManual,
                                       long pauseUntil, long now,
                                       boolean respectQuiet, boolean inQuiet,
                                       boolean screenOffOnly, boolean screenOn) {
        if (!enabled || pausedManual) return false;
        if (pauseUntil > now) return false;
        if (respectQuiet && inQuiet) return false;
        if (screenOffOnly && screenOn) return false;
        return true;
    }

    public static boolean inQuietHours(int hour, int from, int to) {
        if (from == to) return false;
        return from < to ? (hour >= from && hour < to)
                : (hour >= from || hour < to);
    }

    public static boolean inQuietHours(Store s) {
        return inQuietHours(
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                s.getInt("quiet_from", 22), s.getInt("quiet_to", 7));
    }

    /** 3.6: an explicit in-app test bypasses every gate (quiet hours,
     *  screen-off-only, echo pause, manual pause, even the master
     *  switch) — the old test silently listened to nothing at night. */
    public static boolean shouldListen(boolean enabled,
                                       boolean pausedManual,
                                       long pauseUntil, long now,
                                       boolean respectQuiet,
                                       boolean inQuiet,
                                       boolean screenOffOnly,
                                       boolean screenOn,
                                       long testUntil) {
        if (testUntil > now) return true;
        return shouldListen(enabled, pausedManual, pauseUntil, now,
                respectQuiet, inQuiet, screenOffOnly, screenOn);
    }

    public static boolean testActive(Store s) {
        return s.getLong("wake_test_until", 0) > System.currentTimeMillis();
    }

    /** Why is wake not listening right now? Pure diagnosis (3.6):
     *  returns codes in fix order; empty + "ok" appended by caller
     *  when nothing blocks. Warnings (battery/notifications) are
     *  included but do not block listening by themselves. */
    public static java.util.List<String> diagnoseCodes(
            boolean modelReady, boolean enabled, boolean running,
            boolean micPerm, boolean notifPerm,
            boolean batteryUnrestricted, boolean pausedManual,
            long pauseUntil, long now, boolean respectQuiet,
            boolean inQuiet, boolean screenOffOnly, boolean screenOn,
            String lastError) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!modelReady) out.add("model");
        if (!micPerm) out.add("mic");
        if (!enabled) out.add("disabled");
        if (enabled && modelReady && micPerm && !running) {
            out.add("service-dead");
        }
        if (pausedManual) out.add("paused");
        if (pauseUntil > now) out.add("echo");
        if (respectQuiet && inQuiet) out.add("quiet");
        if (screenOffOnly && screenOn) out.add("screenoff");
        if (!notifPerm) out.add("notifications");
        if (!batteryUnrestricted) out.add("battery");
        if (lastError != null && !lastError.isEmpty() && !running) {
            out.add("error");
        }
        return out;
    }

    /** Full SHA-256 check of the wake model files (3.6 diagnostics;
     *  isReady only compares sizes). ~5 MB, fast. */
    public static boolean verifyModel(Context ctx) {
        try {
            File d = modelDir(ctx);
            for (ModelFile f : FILES) {
                File file = new File(d, f.name);
                if (!file.isFile() || file.length() != f.size) return false;
                if (!f.sha256.equalsIgnoreCase(sha256(file))) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static String fileStates(Context ctx) {
        StringBuilder sb = new StringBuilder();
        File d = modelDir(ctx);
        for (ModelFile f : FILES) {
            File file = new File(d, f.name);
            File part = new File(d, f.name + ".part");
            if (sb.length() > 0) sb.append(" · ");
            sb.append(f.name.startsWith("encoder") ? "encoder"
                    : f.name.startsWith("decoder") ? "decoder"
                    : f.name.startsWith("joiner") ? "joiner" : "tokens")
              .append(file.isFile() && file.length() == f.size ? " ✓"
                    : part.isFile() ? " " + (part.length() * 100 / f.size) + " %"
                    : " ✗");
        }
        return sb.toString();
    }

    /** Echo guard: pause wake listening while Ultron speaks / listens
     *  to a command, so he never wakes on his own voice. */
    public static void pauseFor(Context ctx, long ms) {
        Store s = new Store(ctx);
        long until = System.currentTimeMillis() + ms;
        if (until > s.getLong("wake_pause_until", 0)) {
            s.putLong("wake_pause_until", until);
        }
    }

    public static void resumeNow(Context ctx) {
        new Store(ctx).putLong("wake_pause_until", 0);
    }

    /** 4.2: set the echo pause to an exact short value. pauseFor()
     *  only ever extends, so after STT ended the old 15 s pause kept
     *  wake deaf long after the conversation was over. */
    public static void pauseExact(Context ctx, long ms) {
        new Store(ctx).putLong("wake_pause_until",
                System.currentTimeMillis() + ms);
    }

    // ---- wake log + stats ----
    public static void logWake(Context ctx, String label) {
        Store s = new Store(ctx);
        s.putInt("wake_count", s.getInt("wake_count", 0) + 1);
        s.putLong("wake_last_at", System.currentTimeMillis());
        appendLog(s, label);
        s.log("hotové", "Wake word: " + label);
    }

    public static void markFalse(Context ctx) {
        Store s = new Store(ctx);
        s.putInt("wake_false_count", s.getInt("wake_false_count", 0) + 1);
        appendLog(s, "FALSE (označené používateľom)");
    }

    private static void appendLog(Store s, String label) {
        String when = new SimpleDateFormat("dd.MM. HH:mm:ss",
                Locale.forLanguageTag("sk")).format(new Date());
        String log = s.get("wake_log", "");
        log = when + "  " + label + "\n" + log;
        // keep at most 50 lines
        String[] lines = log.split("\n");
        if (lines.length > 50) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 50; i++) sb.append(lines[i]).append("\n");
            log = sb.toString();
        }
        s.put("wake_log", log);
    }

    public static String statsText(Store s, boolean en) {
        long secs = s.getLong("wake_listen_seconds", 0);
        String listened = secs >= 3600
                ? String.format(Locale.ROOT, "%.1f h", secs / 3600.0)
                : (secs / 60) + " min";
        long last = s.getLong("wake_last_at", 0);
        String lastText = last == 0 ? "—"
                : new SimpleDateFormat("dd.MM. HH:mm",
                        Locale.forLanguageTag("sk")).format(new Date(last));
        return (en
                ? "Wakes: " + s.getInt("wake_count", 0)
                        + " · marked false: " + s.getInt("wake_false_count", 0)
                        + " · listening time: " + listened
                        + " · last wake: " + lastText
                : "Zobudení: " + s.getInt("wake_count", 0)
                        + " · označených falošných: "
                        + s.getInt("wake_false_count", 0)
                        + " · čas počúvania: " + listened
                        + " · posledné: " + lastText);
    }

    // ---- download / import ----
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
    public static void resumeDownload() { pauseFlag.set(false); }

    public static void download(Context ctx, boolean en, Progress cb) {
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
                long free = freeBytes(app);
                long need = totalBytes() - downloadedBytes(app);
                if (free >= 0 && free < need + 32L * 1024 * 1024) {
                    throw new IllegalStateException(en
                            ? "Not enough free space for the wake model."
                            : "Na wake model nie je dosť voľného miesta.");
                }
                for (ModelFile f : FILES) {
                    downloadOne(app, f, en, cb);
                    if (cancelFlag.get()) throw new InterruptedException("cancel");
                }
                if (!isReady(app)) {
                    throw new IllegalStateException(en
                            ? "Model incomplete after download."
                            : "Model je po stiahnutí neúplný.");
                }
            } catch (InterruptedException e) {
                fail = en ? "Download cancelled/paused — tap download to resume."
                        : "Sťahovanie prerušené — ťukni znova, pokračuje ďalej.";
            } catch (Exception e) {
                fail = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                downloading.set(false);
            }
            final String f = fail;
            cb.onDone(f == null, f == null
                    ? (en ? "Wake model downloaded and verified (SHA-256)."
                          : "Wake model stiahnutý a overený (SHA-256).")
                    : f);
        }).start();
    }

    private static void downloadOne(Context app, ModelFile mf, boolean en,
                                    Progress cb) throws Exception {
        File dest = new File(modelDir(app), mf.name);
        if (dest.exists() && dest.length() == mf.size
                && mf.sha256.equalsIgnoreCase(sha256(dest))) {
            cb.onProgress(downloadedBytes(app), totalBytes());
            return;
        }
        if (dest.exists()) dest.delete();
        File part = new File(modelDir(app), mf.name + ".part");
        long have = part.exists() ? part.length() : 0;
        if (have > mf.size) { part.delete(); have = 0; }
        HttpURLConnection c = (HttpURLConnection)
                new URL(BASE + mf.name).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "VISION (Android)");
        if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        int code = c.getResponseCode();
        boolean append = have > 0 && code == 206;
        if (code != 200 && code != 206) {
            c.disconnect();
            throw new IllegalStateException("HTTP " + code + " (" + mf.name + ")");
        }
        if (!append) have = 0;
        long done = have;
        byte[] buf = new byte[64 * 1024];
        try (InputStream in = c.getInputStream();
             OutputStream out = new FileOutputStream(part, append)) {
            int n;
            long lastReport = 0;
            while ((n = in.read(buf)) > 0) {
                if (cancelFlag.get()) throw new InterruptedException("cancel");
                while (pauseFlag.get() && !cancelFlag.get()) Thread.sleep(400);
                out.write(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastReport > 400) {
                    lastReport = now;
                    cb.onProgress(downloadedBytes(app), totalBytes());
                }
            }
        } finally {
            c.disconnect();
        }
        if (done != mf.size) {
            throw new IllegalStateException(en
                    ? "Incomplete file " + mf.name + " — tap download to resume."
                    : "Neúplný súbor " + mf.name + " — ťukni znova, pokračuje.");
        }
        if (!mf.sha256.equalsIgnoreCase(sha256(part))) {
            part.delete();
            throw new IllegalStateException(en
                    ? "Checksum mismatch for " + mf.name + ", deleted. Retry."
                    : "Kontrolný súčet nesedí pre " + mf.name
                            + ", súbor zmazaný. Skús znova.");
        }
        if (!part.renameTo(dest)) {
            throw new IllegalStateException(en
                    ? "Could not save " + mf.name
                    : "Nepodarilo sa uložiť " + mf.name);
        }
        cb.onProgress(downloadedBytes(app), totalBytes());
    }

    /** Import via SAF: a .zip containing the model files, or a single
     *  model file (matched by name). Every file is SHA-256 verified. */
    public static void importModel(Context ctx, Uri uri, boolean en,
                                   Progress cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String fail = null;
            int imported = 0;
            try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("open failed");
                byte[] head = new byte[4];
                int hn = readFully(in, head);
                boolean zip = hn >= 2 && head[0] == 'P' && head[1] == 'K';
                if (zip) {
                    // re-open: head bytes already consumed
                    try (InputStream in2 = app.getContentResolver()
                            .openInputStream(uri);
                         ZipInputStream zis = new ZipInputStream(in2)) {
                        ZipEntry e;
                        while ((e = zis.getNextEntry()) != null) {
                            String base = new File(e.getName()).getName();
                            ModelFile mf = byName(base);
                            if (mf == null || e.isDirectory()) continue;
                            writeVerified(app, mf, zis, en);
                            imported++;
                        }
                    }
                } else {
                    // single file: figure out which by size
                    File tmp = new File(modelDir(app), "import.tmp");
                    try (InputStream in2 = app.getContentResolver()
                            .openInputStream(uri);
                         OutputStream out = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in2.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    ModelFile match = null;
                    String hash = sha256(tmp);
                    for (ModelFile mf : FILES) {
                        if (mf.sha256.equalsIgnoreCase(hash)) match = mf;
                    }
                    if (match == null) {
                        tmp.delete();
                        throw new IllegalStateException(en
                                ? "File does not match any wake model file "
                                        + "(SHA-256). Import the .zip with "
                                        + "encoder/decoder/joiner/tokens."
                                : "Súbor nesedí so žiadnym súborom wake "
                                        + "modelu (SHA-256). Importuj .zip "
                                        + "s encoder/decoder/joiner/tokens.");
                    }
                    File dest = new File(modelDir(app), match.name);
                    if (dest.exists()) dest.delete();
                    if (!tmp.renameTo(dest)) throw new IllegalStateException("save");
                    imported = 1;
                }
            } catch (Exception e) {
                fail = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
            }
            final String f = fail;
            final int imp = imported;
            cb.onDone(f == null && isReady(app), f != null ? f
                    : isReady(app)
                            ? (en ? "Wake model imported and verified."
                                  : "Wake model importovaný a overený.")
                            : (en ? "Imported " + imp + " file(s), model "
                                    + "still incomplete — import the rest "
                                    + "or download."
                                  : "Importovaných súborov: " + imp
                                    + ", model je stále neúplný — "
                                    + "importuj zvyšok alebo stiahni."));
        }).start();
    }

    private static ModelFile byName(String name) {
        for (ModelFile f : FILES) if (f.name.equals(name)) return f;
        return null;
    }

    private static void writeVerified(Context app, ModelFile mf,
                                      InputStream in, boolean en)
            throws Exception {
        File part = new File(modelDir(app), mf.name + ".part");
        long done = 0;
        byte[] buf = new byte[64 * 1024];
        try (OutputStream out = new FileOutputStream(part)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (done > mf.size) break;
            }
        }
        if (done != mf.size || !mf.sha256.equalsIgnoreCase(sha256(part))) {
            part.delete();
            throw new IllegalStateException(en
                    ? "Checksum mismatch for " + mf.name
                    : "Kontrolný súčet nesedí pre " + mf.name);
        }
        File dest = new File(modelDir(app), mf.name);
        if (dest.exists()) dest.delete();
        if (!part.renameTo(dest)) throw new IllegalStateException("save");
    }

    private static int readFully(InputStream in, byte[] buf) throws Exception {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static long freeBytes(Context ctx) {
        try {
            return new StatFs(ctx.getFilesDir().getAbsolutePath())
                    .getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[128 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
