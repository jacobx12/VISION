package sk.vision.assistant;

import android.content.Context;
import android.database.Cursor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Offline transcription (v2.9): Whisper tiny/base (MIT, int8 ONNX
 *  builds from csukuangfj/sherpa-onnx-whisper-*) running on-device
 *  through the sherpa-onnx JNI already in the APK. Models are
 *  downloaded on request (Range resume + SHA-256, like VoiceId) or
 *  imported through SAF; audio never leaves the phone.
 *
 *  Honest quality note: English is good even on tiny; Slovak is
 *  experimental — base is the recommended model for Slovak and
 *  mistakes (names, diacritics, quiet speech) are expected. The
 *  language must be chosen explicitly (sk/en): sherpa's Whisper
 *  config takes a language token, so there is no reliable "auto"
 *  here and anything unknown falls back to Slovak.
 *
 *  Long audio is decoded as a stream (MediaExtractor + MediaCodec
 *  to 16 kHz mono float) and transcribed in ~25 s windows (Whisper
 *  works on 30 s windows), so a long meeting does not need the
 *  whole recording in RAM. Each non-empty window becomes one
 *  "[mm:ss] text" line. */
public final class Transcribe {
    private Transcribe() {}

    public static final String TINY = "tiny";
    public static final String BASE = "base";
    public static final int SAMPLE_RATE = 16000;
    /** Transcription window; Whisper's own window is 30 s. */
    public static final int WINDOW_SEC = 25;
    /** decodeAudio() whole-file cap; transcribeFile() streams and
     *  has no such cap. 30 min of 16 kHz float is ~115 MB. */
    public static final int MAX_DECODE_SECONDS = 1800;

    // ---------------- model catalog ----------------
    public static final class ModelFile {
        public final String name;
        public final String url;
        public final long size;
        public final String sha256;

        ModelFile(String name, String url, long size, String sha256) {
            this.name = name;
            this.url = url;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    private static final String HF =
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-";
    private static final String TOKENS_SHA256 =
            "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126";
    private static final long TOKENS_SIZE = 816730L;

    /** Order is always encoder, decoder, tokens. Sizes/hashes were
     *  verified on desktop against the Hugging Face files. */
    private static final ModelFile[] TINY_FILES = {
        new ModelFile("tiny-encoder.int8.onnx",
                HF + "tiny/resolve/main/tiny-encoder.int8.onnx",
                12937772L,
                "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434"),
        new ModelFile("tiny-decoder.int8.onnx",
                HF + "tiny/resolve/main/tiny-decoder.int8.onnx",
                89855401L,
                "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925"),
        new ModelFile("tiny-tokens.txt",
                HF + "tiny/resolve/main/tiny-tokens.txt",
                TOKENS_SIZE, TOKENS_SHA256),
    };

    private static final ModelFile[] BASE_FILES = {
        new ModelFile("base-encoder.int8.onnx",
                HF + "base/resolve/main/base-encoder.int8.onnx",
                29120534L,
                "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11"),
        new ModelFile("base-decoder.int8.onnx",
                HF + "base/resolve/main/base-decoder.int8.onnx",
                130672026L,
                "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d"),
        new ModelFile("base-tokens.txt",
                HF + "base/resolve/main/base-tokens.txt",
                TOKENS_SIZE, TOKENS_SHA256),
    };

    public static String[] modelIds() {
        return new String[]{TINY, BASE};
    }

    public static boolean isModel(String modelId) {
        return TINY.equals(modelId) || BASE.equals(modelId);
    }

    /** Unknown/null ids fall back to base, the recommended model. */
    public static String normalizeModel(String modelId) {
        return TINY.equalsIgnoreCase(modelId == null ? "" : modelId.trim())
                ? TINY : BASE;
    }

    /** Catalog files of a model (encoder, decoder, tokens). Pure. */
    public static ModelFile[] modelFiles(String modelId) {
        return (TINY.equals(normalizeModel(modelId))
                ? TINY_FILES : BASE_FILES).clone();
    }

    public static long modelTotalSize(String modelId) {
        long total = 0;
        for (ModelFile f : modelFiles(modelId)) total += f.size;
        return total;
    }

    public static String sizeText(long bytes) {
        if (bytes >= 1000000L) {
            return String.format(Locale.ROOT, "%.0f MB", bytes / 1e6);
        }
        if (bytes >= 1000L) {
            return String.format(Locale.ROOT, "%.0f kB", bytes / 1e3);
        }
        return bytes + " B";
    }

    public static String modelSizeText(String modelId) {
        return sizeText(modelTotalSize(modelId));
    }

    /** Match a picked file name against a model's catalog (exact
     *  base name, case-insensitive). Pure; null when no match. */
    public static ModelFile matchModelFile(String modelId, String displayName) {
        if (displayName == null) return null;
        String base = displayName.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.trim();
        for (ModelFile f : modelFiles(modelId)) {
            if (f.name.equalsIgnoreCase(base)) return f;
        }
        return null;
    }

    /** "sk"/"en" only; auto/unknown falls back to Slovak (see the
     *  class note — sherpa Whisper needs an explicit language). */
    public static String normalizeLanguage(String language) {
        return "en".equalsIgnoreCase(language == null ? "" : language.trim())
                ? "en" : "sk";
    }

    // ---------------- model files on disk ----------------
    public static File modelDir(Context ctx, String modelId) {
        File dir = new File(new File(ctx.getFilesDir(), "transcribe"),
                normalizeModel(modelId));
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File fileFor(Context ctx, String modelId, ModelFile f) {
        return new File(modelDir(ctx, modelId), f.name);
    }

    /** Fast readiness check (all 3 files present with exact size),
     *  same convention as VoiceId.modelReady. Use verifyModel()
     *  for the full SHA-256 check. */
    public static boolean modelReady(Context ctx, String modelId) {
        for (ModelFile f : modelFiles(modelId)) {
            File file = fileFor(ctx, modelId, f);
            if (!file.isFile() || file.length() != f.size) return false;
        }
        return true;
    }

    /** How many of the 3 catalog files are fully present (0..3). */
    public static int presentFiles(Context ctx, String modelId) {
        int n = 0;
        for (ModelFile f : modelFiles(modelId)) {
            File file = fileFor(ctx, modelId, f);
            if (file.isFile() && file.length() == f.size) n++;
        }
        return n;
    }

    /** Bytes already on disk for a model (finished files plus
     *  resumable .part files), capped at the catalog sizes. */
    public static long downloadedBytes(Context ctx, String modelId) {
        long total = 0;
        for (ModelFile f : modelFiles(modelId)) {
            File file = fileFor(ctx, modelId, f);
            if (file.isFile() && file.length() == f.size) {
                total += f.size;
                continue;
            }
            File part = new File(file.getParentFile(), f.name + ".part");
            if (part.isFile()) total += Math.min(part.length(), f.size);
        }
        return total;
    }

    /** Full SHA-256 verification of every catalog file. Slow-ish
     *  for base (~161 MB of hashing); call off the UI thread. */
    public static boolean verifyModel(Context ctx, String modelId) {
        try {
            for (ModelFile f : modelFiles(modelId)) {
                File file = fileFor(ctx, modelId, f);
                if (!file.isFile() || file.length() != f.size) return false;
                if (!f.sha256.equals(sha256(file))) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Delete a model's files (finished, .part and import temps).
     *  Refuses while that model is downloading/importing or a
     *  transcription is running. */
    public static boolean deleteModel(Context ctx, String modelId) {
        String id = normalizeModel(modelId);
        if (busy.get() && id.equals(busyModel)) return false;
        if (transcribing.get()) return false;
        boolean ok = true;
        for (ModelFile f : modelFiles(id)) {
            File file = fileFor(ctx, id, f);
            File part = new File(file.getParentFile(), f.name + ".part");
            File importing = new File(file.getParentFile(),
                    f.name + ".importing");
            if (file.exists() && !file.delete()) ok = false;
            if (part.exists()) part.delete();
            if (importing.exists()) importing.delete();
        }
        File tmp = new File(modelDir(ctx, id), "import.tmp");
        if (tmp.exists()) tmp.delete();
        return ok && presentFiles(ctx, id) == 0;
    }

    // ---------------- pure helpers ----------------
    /** "mm:ss", or "h:mm:ss" from one hour up. Pure. */
    public static String formatTimestamp(double seconds) {
        if (Double.isNaN(seconds) || seconds < 0) seconds = 0;
        long total = (long) Math.floor(seconds);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.ROOT, "%02d:%02d", m, s);
    }

    /** [start,end] second pairs of ~25 s windows covering the
     *  duration, no overlap. A final remainder under 2 s is merged
     *  into the previous window (still well under Whisper's 30 s)
     *  instead of transcribing a sliver on its own. Pure. */
    public static double[][] segmentPlan(double durationSec) {
        if (Double.isNaN(durationSec) || durationSec <= 0) {
            return new double[0][];
        }
        int n = (int) Math.ceil(durationSec / WINDOW_SEC);
        if (n > 1 && durationSec - (n - 1) * (double) WINDOW_SEC < 2.0) n--;
        double[][] plan = new double[n][2];
        for (int i = 0; i < n; i++) {
            plan[i][0] = i * (double) WINDOW_SEC;
            plan[i][1] = (i == n - 1) ? durationSec
                    : (i + 1) * (double) WINDOW_SEC;
        }
        return plan;
    }

    /** Strip the leading "[mm:ss] " from every transcript line. */
    public static String plainText(String timestamped) {
        if (timestamped == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String line : timestamped.split("\n")) {
            String clean = line.replaceFirst("^\\[[0-9:]+\\]\\s*", "").trim();
            if (clean.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(clean);
        }
        return sb.toString();
    }

    /** Offline extractive summary (Tools.summarize) of a transcript,
     *  with or without timestamps. */
    public static String summarize(String transcript, int maxSentences) {
        return Tools.summarize(plainText(transcript), maxSentences);
    }

    /** Linear-interpolation resample. Pure. */
    public static float[] resampleLinear(float[] in, int fromRate, int toRate) {
        if (in == null || in.length == 0 || fromRate <= 0 || toRate <= 0) {
            return new float[0];
        }
        if (fromRate == toRate) return in.clone();
        int outLen = Math.max(1,
                (int) Math.round(in.length * (double) toRate / fromRate));
        float[] out = new float[outLen];
        double ratio = (double) fromRate / toRate;
        for (int i = 0; i < outLen; i++) {
            double pos = i * ratio;
            int idx = (int) Math.floor(pos);
            if (idx >= in.length - 1) {
                out[i] = in[in.length - 1];
            } else {
                double frac = pos - idx;
                out[i] = (float) (in[idx] * (1 - frac) + in[idx + 1] * frac);
            }
        }
        return out;
    }

    public static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static final String[] AUDIO_EXT = {
        ".m4a", ".mp3", ".wav", ".ogg", ".oga", ".opus", ".aac",
        ".mp4", ".flac", ".amr", ".3gp", ".webm", ".mkv"
    };

    public static boolean isAudioFileName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        for (String ext : AUDIO_EXT) if (lower.endsWith(ext)) return true;
        return false;
    }

    /** Make a picked file name safe to store in app files. Pure. */
    public static String sanitizeFileName(String name) {
        if (name == null) return "subor";
        String base = name.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.replaceAll("[\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (base.startsWith(".")) base = base.substring(1).trim();
        if (base.isEmpty()) return "subor";
        if (base.length() > 120) {
            int dot = base.lastIndexOf('.');
            String ext = dot > 0 ? base.substring(dot) : "";
            if (ext.length() > 10) ext = "";
            base = base.substring(0, 120 - ext.length()) + ext;
        }
        return base;
    }

    // ---------------- recordings ----------------
    /** Meeting scribe recordings live here (Ext.meetingDialog). */
    public static File recordingsDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "nahravky");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Audio files in nahravky/, newest first. */
    public static File[] listRecordings(Context ctx) {
        File[] files = recordingsDir(ctx).listFiles();
        List<File> out = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && isAudioFileName(f.getName())) out.add(f);
            }
        }
        File[] arr = out.toArray(new File[0]);
        Arrays.sort(arr, new Comparator<File>() {
            @Override public int compare(File x, File y) {
                return Long.compare(y.lastModified(), x.lastModified());
            }
        });
        return arr;
    }

    // ---------------- download / import ----------------
    public interface Progress {
        void onProgress(long done, long total);
        void onDone(boolean ok, String message);
    }

    private static final AtomicBoolean busy = new AtomicBoolean(false);
    private static final AtomicBoolean cancelFlag = new AtomicBoolean(false);
    private static volatile String busyModel = "";

    /** True while a model download or import is running. */
    public static boolean isDownloading() { return busy.get(); }
    public static String downloadingModel() {
        return busy.get() ? busyModel : "";
    }
    /** Cancel the running download/import. A download keeps its
     *  .part files, so the next attempt resumes where it stopped. */
    public static void cancelDownload() { cancelFlag.set(true); }

    /** Download all 3 files of a model sequentially, each with
     *  Range resume and SHA-256 verification. Files already present
     *  and hash-correct are skipped (so this also repairs a model).
     *  Progress is bytes across the whole model. Callbacks run on
     *  the download thread. */
    public static void download(Context ctx, String modelId, boolean en,
                                Progress cb) {
        final String id = normalizeModel(modelId);
        if (!busy.compareAndSet(false, true)) {
            cb.onDone(false, en ? "A download or import is already running."
                    : "Sťahovanie alebo import už beží.");
            return;
        }
        busyModel = id;
        cancelFlag.set(false);
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String fail = null;
            try {
                long total = modelTotalSize(id);
                long doneBefore = 0;
                for (ModelFile f : modelFiles(id)) {
                    downloadOne(app, id, f, en, doneBefore, total, cb);
                    doneBefore += f.size;
                    cb.onProgress(doneBefore, total);
                }
            } catch (Exception e) {
                fail = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                busy.set(false);
                busyModel = "";
            }
            cb.onDone(fail == null, fail == null
                    ? (en ? "Whisper " + id + " model ready ("
                            + modelSizeText(id) + ")."
                          : "Whisper " + id + " model je pripravený ("
                            + modelSizeText(id) + ").")
                    : fail);
        }).start();
    }

    private static void downloadOne(Context app, String id, ModelFile f,
                                    boolean en, long doneBefore, long total,
                                    Progress cb) throws Exception {
        File target = fileFor(app, id, f);
        if (target.isFile() && target.length() == f.size) {
            if (f.sha256.equals(sha256(target))) return;
            target.delete(); // right size, wrong content: fetch again
        }
        File part = new File(target.getParentFile(), f.name + ".part");
        long have = part.isFile() ? part.length() : 0;
        if (have > f.size) { part.delete(); have = 0; }
        if (have == f.size) {
            if (f.sha256.equals(sha256(part))) {
                moveIntoPlace(part, target, en);
                return;
            }
            part.delete();
            have = 0;
        }
        HttpURLConnection conn = (HttpURLConnection)
                new URL(f.url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "VISION/2.9");
        if (have > 0) {
            conn.setRequestProperty("Range", "bytes=" + have + "-");
        }
        int code = conn.getResponseCode();
        if (code == 416 && have > 0) {
            // Range not satisfiable: the part is stale, start over.
            part.delete();
            throw new Exception(en
                    ? "Download of " + f.name + " restarted, try again."
                    : "Sťahovanie " + f.name + " sa reštartovalo, skús znova.");
        }
        if (code != 200 && code != 206) {
            throw new Exception("HTTP " + code + " (" + f.name + ")");
        }
        if (code == 200) {
            have = 0; // server ignored Range: full file follows
        } else {
            long rangeStart = contentRangeStart(
                    conn.getHeaderField("Content-Range"));
            if (rangeStart == 0 && have > 0) {
                have = 0; // redirect dropped the Range header
            } else if (rangeStart >= 0 && rangeStart != have) {
                throw new Exception(en
                        ? "Server resumed at the wrong offset for " + f.name
                        : "Server pokračoval od zlého miesta pre " + f.name);
            }
        }
        long lastReport = 0;
        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(part, have > 0)) {
            byte[] buf = new byte[65536];
            long done = have;
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelFlag.get()) {
                    throw new Exception(en
                            ? "Download cancelled; the partial file is kept "
                              + "and the next download resumes."
                            : "Sťahovanie zrušené; čiastočný súbor zostáva "
                              + "a ďalšie sťahovanie bude pokračovať.");
                }
                out.write(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastReport >= 250 || done == f.size) {
                    lastReport = now;
                    cb.onProgress(doneBefore + Math.min(done, f.size), total);
                }
            }
        }
        if (part.length() != f.size) {
            throw new Exception(en
                    ? "Incomplete download of " + f.name
                      + " — download again to resume."
                    : "Neúplné stiahnutie " + f.name
                      + " — stiahni znova, bude pokračovať.");
        }
        if (!f.sha256.equals(sha256(part))) {
            part.delete();
            throw new Exception(en
                    ? "SHA-256 mismatch for " + f.name + ", file deleted."
                    : "SHA-256 nesedí pre " + f.name + ", súbor zmazaný.");
        }
        moveIntoPlace(part, target, en);
    }

    private static long contentRangeStart(String header) {
        // "bytes 123-456/789"
        if (header == null) return -1;
        try {
            String h = header.trim().toLowerCase(Locale.ROOT);
            if (!h.startsWith("bytes ")) return -1;
            int dash = h.indexOf('-', 6);
            return Long.parseLong(h.substring(6, dash).trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static void moveIntoPlace(File from, File target, boolean en)
            throws Exception {
        if (target.exists()) target.delete();
        if (!from.renameTo(target)) {
            throw new Exception(en ? "Cannot save " + target.getName()
                    : "Nedá sa uložiť " + target.getName());
        }
    }

    /** Import picked model files (SAF) into a model: each file is
     *  matched by its display name against the catalog; a file with
     *  an unknown name is still accepted when its SHA-256 matches a
     *  catalog file of this model. Every imported file is size- and
     *  SHA-256-verified before it replaces anything. Partial import
     *  is fine — import the rest or download. Callbacks run on the
     *  import thread; ok=false when any picked file was refused. */
    public static void importModel(Context ctx, String modelId,
                                   List<Uri> uris, boolean en, Progress cb) {
        final String id = normalizeModel(modelId);
        if (uris == null || uris.isEmpty()) {
            cb.onDone(false, en ? "No file selected."
                    : "Nevybral sa žiadny súbor.");
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            cb.onDone(false, en ? "A download or import is already running."
                    : "Sťahovanie alebo import už beží.");
            return;
        }
        busyModel = id;
        cancelFlag.set(false);
        final Context app = ctx.getApplicationContext();
        final List<Uri> picked = new ArrayList<>(uris);
        new Thread(() -> {
            int imported = 0;
            String firstError = null;
            long totalEstimate = 0;
            for (Uri uri : picked) {
                ModelFile byName = matchModelFile(id, displayName(app, uri));
                if (byName != null) totalEstimate += byName.size;
            }
            long copiedTotal = 0;
            for (Uri uri : picked) {
                if (cancelFlag.get()) {
                    if (firstError == null) {
                        firstError = en ? "Import cancelled."
                                : "Import zrušený.";
                    }
                    break;
                }
                try {
                    copiedTotal += importOne(app, id, uri, en,
                            copiedTotal, totalEstimate, cb);
                    imported++;
                } catch (Exception e) {
                    if (firstError == null) {
                        firstError = e.getMessage() == null
                                ? e.getClass().getSimpleName()
                                : e.getMessage();
                    }
                }
            }
            busy.set(false);
            busyModel = "";
            boolean ready = modelReady(app, id);
            String message;
            if (firstError != null) {
                message = firstError + (imported > 0
                        ? (en ? " Imported " + imported + " file(s) anyway."
                              : " Napriek tomu importovaných súborov: "
                                + imported + ".")
                        : "");
            } else if (ready) {
                message = en ? "Whisper " + id + " model imported and verified."
                        : "Whisper " + id + " model importovaný a overený.";
            } else {
                message = en
                        ? "Imported " + imported + " file(s); the " + id
                          + " model is still incomplete (" + presentFiles(app, id)
                          + "/3) — import the rest or download."
                        : "Importovaných súborov: " + imported + "; model "
                          + id + " je stále neúplný (" + presentFiles(app, id)
                          + "/3) — importuj zvyšok alebo stiahni.";
            }
            cb.onDone(firstError == null && imported > 0, message);
        }).start();
    }

    public static void importModel(Context ctx, String modelId, Uri uri,
                                   boolean en, Progress cb) {
        List<Uri> one = new ArrayList<>();
        if (uri != null) one.add(uri);
        importModel(ctx, modelId, one, en, cb);
    }

    /** Copy+verify one picked file; returns bytes copied. */
    private static long importOne(Context app, String id, Uri uri, boolean en,
                                  long copiedBefore, long totalEstimate,
                                  Progress cb) throws Exception {
        String name = displayName(app, uri);
        ModelFile byName = matchModelFile(id, name);
        File dir = modelDir(app, id);
        File tmp = new File(dir, byName != null
                ? byName.name + ".importing" : "import.tmp");
        long copied = 0;
        long lastReport = 0;
        try (InputStream in = app.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new Exception(en ? "Cannot open the file."
                    : "Súbor sa nedá otvoriť.");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelFlag.get()) {
                    tmp.delete();
                    throw new Exception(en ? "Import cancelled."
                            : "Import zrušený.");
                }
                out.write(buf, 0, n);
                copied += n;
                if (byName != null && copied > byName.size) {
                    tmp.delete();
                    throw new Exception(en
                            ? name + " is larger than the catalog file, refused."
                            : name + " je väčší než katalógový súbor, odmietnutý.");
                }
                long now = System.currentTimeMillis();
                if (now - lastReport >= 250) {
                    lastReport = now;
                    long done = copiedBefore + copied;
                    cb.onProgress(done, Math.max(totalEstimate, done));
                }
            }
        }
        String hash = sha256(tmp);
        ModelFile match = byName;
        if (match == null) {
            for (ModelFile f : modelFiles(id)) {
                if (f.sha256.equals(hash)) match = f;
            }
        }
        if (match == null) {
            tmp.delete();
            String other = TINY.equals(id) ? BASE : TINY;
            for (ModelFile f : modelFiles(other)) {
                if (f.sha256.equals(hash)) {
                    throw new Exception(en
                            ? "That file belongs to the " + other
                              + " model, not " + id + "."
                            : "Ten súbor patrí modelu " + other
                              + ", nie " + id + ".");
                }
            }
            throw new Exception(en
                    ? "File " + (name == null ? "?" : name)
                      + " does not match any " + id
                      + " model file (name/SHA-256), refused."
                    : "Súbor " + (name == null ? "?" : name)
                      + " nesedí so žiadnym súborom modelu " + id
                      + " (názov/SHA-256), odmietnutý.");
        }
        if (tmp.length() != match.size || !match.sha256.equals(hash)) {
            tmp.delete();
            throw new Exception(en
                    ? "SHA-256 mismatch for " + match.name + ", refused."
                    : "SHA-256 nesedí pre " + match.name + ", odmietnutý.");
        }
        moveIntoPlace(tmp, fileFor(app, id, match), en);
        return copied;
    }

    static String displayName(Context ctx, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = ctx.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cursor.getString(idx);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        String last = uri == null ? null : uri.getLastPathSegment();
        return last == null ? null : sanitizeFileName(last);
    }

    // ---------------- transcription ----------------
    public static final class Result {
        /** "[mm:ss] text" lines, one per non-empty window. */
        public final String text;
        /** Same transcript without timestamps. */
        public final String plainText;
        public final double durationSec;
        /** Number of timestamped lines in text. */
        public final int segments;
        public final String modelId;
        public final String language;

        Result(String text, String plainText, double durationSec,
               int segments, String modelId, String language) {
            this.text = text;
            this.plainText = plainText;
            this.durationSec = durationSec;
            this.segments = segments;
            this.modelId = modelId;
            this.language = language;
        }
    }

    /** Thrown by the synchronous transcribe calls on cancel; carries
     *  the partial transcript gathered before the cancel. */
    public static final class CancelledException extends Exception {
        private static final long serialVersionUID = 1L;
        public final Result partial;

        CancelledException(String message, Result partial) {
            super(message);
            this.partial = partial;
        }
    }

    public interface TranscribeProgress {
        /** percent 0..100, or -1 when the duration is unknown.
         *  stage is a short localized status line. */
        void onProgress(int percent, String stage);
        /** One finished "[mm:ss] text" line, as soon as it is ready. */
        void onSegment(String line);
        /** result is null on failure, the partial transcript on
         *  cancel (when at least one segment finished). */
        void onDone(boolean ok, String message, Result result);
    }

    private static final AtomicBoolean transcribing = new AtomicBoolean(false);
    private static final AtomicBoolean transcribeCancel =
            new AtomicBoolean(false);
    private static volatile String transcribingModel = "";

    public static boolean isTranscribing() { return transcribing.get(); }
    public static String transcribingModel() {
        return transcribing.get() ? transcribingModel : "";
    }
    /** Ask the running transcription to stop. The current ~25 s
     *  window finishes first — native decoding cannot be cut. */
    public static void cancelTranscribe() { transcribeCancel.set(true); }

    /** Async transcription of an audio file (m4a/aac/mp3/wav/ogg
     *  and whatever else the phone's codecs decode). Only one
     *  transcription runs at a time. Callbacks run on the
     *  transcription thread. */
    public static void transcribeFile(Context ctx, File file, String modelId,
                                      String language, boolean en,
                                      TranscribeProgress cb) {
        final String id = normalizeModel(modelId);
        final String lang = normalizeLanguage(language);
        if (!transcribing.compareAndSet(false, true)) {
            cb.onDone(false, en ? "A transcription is already running."
                    : "Prepis už beží.", null);
            return;
        }
        transcribingModel = id;
        transcribeCancel.set(false);
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            Result result = null;
            String fail = null;
            boolean cancelled = false;
            try {
                result = transcribeFileSync(app, file, id, lang, en, cb);
            } catch (CancelledException e) {
                cancelled = true;
                result = e.partial;
                fail = e.getMessage();
            } catch (Exception e) {
                fail = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                transcribing.set(false);
                transcribingModel = "";
            }
            if (fail == null) {
                cb.onProgress(100, en ? "Done" : "Hotovo");
                cb.onDone(true, result != null && result.text.isEmpty()
                        ? (en ? "No speech recognized in the recording."
                              : "V nahrávke som nerozpoznal žiadnu reč.")
                        : (en ? "Transcription done (" + result.segments
                                + " segments, "
                                + formatTimestamp(result.durationSec) + ")."
                              : "Prepis hotový (" + result.segments
                                + " segmentov, "
                                + formatTimestamp(result.durationSec) + ")."),
                        result);
            } else {
                cb.onDone(false, fail, cancelled ? result : null);
            }
        }).start();
    }

    /** Synchronous streaming transcription; blocks the caller.
     *  progress may be null (its onDone is never called here). */
    public static Result transcribeFileSync(Context ctx, File file,
                                            String modelId, String language,
                                            boolean en,
                                            TranscribeProgress progress)
            throws Exception {
        String id = normalizeModel(modelId);
        String lang = normalizeLanguage(language);
        if (file == null || !file.isFile()) {
            throw new Exception(en ? "Recording file not found."
                    : "Súbor nahrávky sa nenašiel.");
        }
        if (!modelReady(ctx, id)) {
            throw new Exception(en
                    ? "Whisper " + id + " model is not downloaded yet."
                    : "Whisper " + id + " model ešte nie je stiahnutý.");
        }
        if (progress != null) {
            progress.onProgress(0, en ? "Decoding audio…"
                    : "Dekódujem zvuk…");
        }
        WindowTranscriber windows =
                new WindowTranscriber(ctx, id, lang, en, progress);
        try {
            double duration = decodeInternal(ctx, file, null, en,
                    transcribeCancel, windows);
            windows.finish();
            return windows.result(duration > 0 ? duration
                    : windows.totalSamples / (double) SAMPLE_RATE);
        } catch (CancelledException e) {
            throw new CancelledException(e.getMessage(),
                    windows.result(windows.totalSamples
                            / (double) SAMPLE_RATE));
        } finally {
            windows.release();
        }
    }

    /** Synchronous transcription of 16 kHz mono samples already in
     *  memory, windowed by segmentPlan(). progress may be null. */
    public static Result transcribeSamplesSync(Context ctx, float[] samples16k,
                                               String modelId, String language,
                                               boolean en,
                                               TranscribeProgress progress)
            throws Exception {
        String id = normalizeModel(modelId);
        String lang = normalizeLanguage(language);
        if (samples16k == null || samples16k.length == 0) {
            throw new Exception(en ? "No audio samples."
                    : "Žiadne zvukové vzorky.");
        }
        if (!modelReady(ctx, id)) {
            throw new Exception(en
                    ? "Whisper " + id + " model is not downloaded yet."
                    : "Whisper " + id + " model ešte nie je stiahnutý.");
        }
        double duration = samples16k.length / (double) SAMPLE_RATE;
        WindowTranscriber windows =
                new WindowTranscriber(ctx, id, lang, en, progress);
        windows.knownDuration = duration;
        try {
            for (double[] seg : segmentPlan(duration)) {
                if (transcribeCancel.get()) {
                    throw new CancelledException(en
                            ? "Transcription cancelled."
                            : "Prepis zrušený.", null);
                }
                int from = (int) Math.round(seg[0] * SAMPLE_RATE);
                int to = Math.min(samples16k.length,
                        (int) Math.round(seg[1] * SAMPLE_RATE));
                float[] window = Arrays.copyOfRange(samples16k, from, to);
                windows.transcribeWindow(window, seg[0]);
            }
            return windows.result(duration);
        } catch (CancelledException e) {
            throw new CancelledException(e.getMessage(),
                    windows.result(duration));
        } finally {
            windows.release();
        }
    }

    /** Holds the recognizer + accumulated lines; fed 16 kHz mono
     *  samples through accept(), emits 25 s windows (keeping a
     *  >=2 s remainder so a tiny tail merges into the last window,
     *  mirroring segmentPlan). */
    private static final class WindowTranscriber implements MonoSink {
        private final String modelId;
        private final String language;
        private final boolean en;
        private final TranscribeProgress progress;
        private final OfflineRecognizer recognizer;
        private final float[] buffer =
                new float[(WINDOW_SEC + 2) * SAMPLE_RATE];
        private int buffered = 0;
        private long emittedSamples = 0;
        long totalSamples = 0;
        double knownDuration = -1;
        private final StringBuilder lines = new StringBuilder();
        private final StringBuilder plain = new StringBuilder();
        private int lineCount = 0;

        WindowTranscriber(Context ctx, String modelId, String language,
                          boolean en, TranscribeProgress progress)
                throws Exception {
            this.modelId = modelId;
            this.language = language;
            this.en = en;
            this.progress = progress;
            this.recognizer = createRecognizer(ctx, modelId, language);
        }

        @Override public void accept(float[] samples, int off, int len,
                                     int sampleRate) throws Exception {
            // decodeInternal resamples to SAMPLE_RATE before here.
            totalSamples += len;
            int pos = off;
            int remaining = len;
            while (remaining > 0) {
                if (buffered == buffer.length) emitWindow(WINDOW_SEC
                        * SAMPLE_RATE);
                int take = Math.min(remaining, buffer.length - buffered);
                System.arraycopy(samples, pos, buffer, buffered, take);
                buffered += take;
                pos += take;
                remaining -= take;
            }
        }

        @Override public void finish() throws Exception {
            if (buffered == 0) return;
            // A sub-0.3 s tail after real segments is a cut-off
            // fragment; on its own (very short file) still try it.
            if (buffered < SAMPLE_RATE * 3 / 10 && emittedSamples > 0) {
                buffered = 0;
                return;
            }
            emitWindow(buffered);
        }

        private void emitWindow(int count) throws Exception {
            float[] window = Arrays.copyOf(buffer, count);
            double startSec = emittedSamples / (double) SAMPLE_RATE;
            int rest = buffered - count;
            if (rest > 0) {
                System.arraycopy(buffer, count, buffer, 0, rest);
            }
            buffered = rest;
            emittedSamples += count;
            transcribeWindow(window, startSec);
        }

        void transcribeWindow(float[] window, double startSec)
                throws Exception {
            if (transcribeCancel.get()) {
                throw new CancelledException(en
                        ? "Transcription cancelled." : "Prepis zrušený.",
                        null);
            }
            OfflineStream stream = recognizer.createStream();
            String text;
            float firstTimestamp = -1;
            try {
                stream.acceptWaveform(window, SAMPLE_RATE);
                recognizer.decode(stream);
                OfflineRecognizerResult r = recognizer.getResult(stream);
                text = r == null || r.getText() == null
                        ? "" : r.getText().trim().replaceAll("\\s+", " ");
                if (r != null && r.getTimestamps() != null
                        && r.getTimestamps().length > 0) {
                    firstTimestamp = r.getTimestamps()[0];
                }
            } finally {
                stream.release();
            }
            double windowSec = window.length / (double) SAMPLE_RATE;
            double lineStart = startSec;
            if (firstTimestamp > 0 && firstTimestamp < windowSec) {
                lineStart += firstTimestamp;
            }
            if (!text.isEmpty()) {
                String line = "[" + formatTimestamp(lineStart) + "] " + text;
                if (lines.length() > 0) lines.append('\n');
                lines.append(line);
                if (plain.length() > 0) plain.append(' ');
                plain.append(text);
                lineCount++;
                if (progress != null) progress.onSegment(line);
            }
            if (progress != null) {
                double endSec = startSec + windowSec;
                int percent = knownDuration > 0
                        ? Math.min(99, (int) Math.round(
                                endSec * 100.0 / knownDuration))
                        : -1;
                String stage = (en ? "Transcribing " : "Prepisujem ")
                        + formatTimestamp(endSec)
                        + (knownDuration > 0
                                ? " / " + formatTimestamp(knownDuration)
                                : "");
                progress.onProgress(percent, stage);
            }
        }

        Result result(double durationSec) {
            return new Result(lines.toString(), plain.toString(),
                    durationSec, lineCount, modelId, language);
        }

        void release() {
            try { recognizer.release(); } catch (Exception ignored) {}
        }
    }

    private static OfflineRecognizer createRecognizer(Context ctx,
                                                      String modelId,
                                                      String language) {
        ModelFile[] files = modelFiles(modelId);
        OfflineWhisperModelConfig whisper = new OfflineWhisperModelConfig();
        whisper.setEncoder(fileFor(ctx, modelId, files[0]).getAbsolutePath());
        whisper.setDecoder(fileFor(ctx, modelId, files[1]).getAbsolutePath());
        whisper.setLanguage(language);
        whisper.setTask("transcribe");
        whisper.setTailPaddings(1000);
        whisper.setEnableTokenTimestamps(true);
        whisper.setEnableSegmentTimestamps(false);
        OfflineModelConfig model = new OfflineModelConfig();
        model.setWhisper(whisper);
        model.setTokens(fileFor(ctx, modelId, files[2]).getAbsolutePath());
        model.setNumThreads(4);
        model.setProvider("cpu");
        OfflineRecognizerConfig config = new OfflineRecognizerConfig();
        config.setFeatConfig(new FeatureConfig(SAMPLE_RATE, 80, 0.0f));
        config.setModelConfig(model);
        return new OfflineRecognizer(null, config);
    }

    // ---------------- audio decoding ----------------
    private interface MonoSink {
        void accept(float[] samples, int off, int len, int sampleRate)
                throws Exception;
        default void finish() throws Exception {}
    }

    /** Whole-file decode to 16 kHz mono float (m4a/aac/mp3/wav/ogg
     *  and other codec-supported formats), linear resample when
     *  needed. Capped at MAX_DECODE_SECONDS; use transcribeFile()
     *  for long recordings — it streams. */
    public static float[] decodeAudio(Context ctx, File file) throws Exception {
        return decodeAudio(ctx, file, false);
    }

    public static float[] decodeAudio(Context ctx, File file, boolean en)
            throws Exception {
        final FloatBag bag = new FloatBag();
        decodeInternal(ctx, file, null, en, null, new MonoSink() {
            @Override public void accept(float[] samples, int off, int len,
                                         int sampleRate) throws Exception {
                bag.add(samples, off, len);
                if (bag.size() > (long) MAX_DECODE_SECONDS * SAMPLE_RATE) {
                    throw new Exception(en
                            ? "Recording is longer than "
                              + (MAX_DECODE_SECONDS / 60)
                              + " min; transcribe it directly instead "
                              + "of decoding it whole."
                            : "Nahrávka je dlhšia než "
                              + (MAX_DECODE_SECONDS / 60)
                              + " min; prepíš ju priamo namiesto "
                              + "celého dekódovania.");
                }
            }
        });
        return bag.toArray();
    }

    public static float[] decodeAudio(Context ctx, Uri uri, boolean en)
            throws Exception {
        final FloatBag bag = new FloatBag();
        decodeInternal(ctx, null, uri, en, null, new MonoSink() {
            @Override public void accept(float[] samples, int off, int len,
                                         int sampleRate) throws Exception {
                bag.add(samples, off, len);
                if (bag.size() > (long) MAX_DECODE_SECONDS * SAMPLE_RATE) {
                    throw new Exception(en
                            ? "Recording is too long to decode whole."
                            : "Nahrávka je príliš dlhá na celé dekódovanie.");
                }
            }
        });
        return bag.toArray();
    }

    /** Decode to 16 kHz mono and feed the sink. Returns the
     *  container duration in seconds, or -1 when unknown. */
    private static double decodeInternal(Context ctx, File file, Uri uri,
                                         boolean en, AtomicBoolean cancel,
                                         MonoSink sink16k) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        ResamplingSink sink = new ResamplingSink(sink16k);
        try {
            if (file != null) {
                extractor.setDataSource(file.getAbsolutePath());
            } else {
                extractor.setDataSource(ctx, uri, null);
            }
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    format = f;
                    break;
                }
            }
            if (track < 0 || format == null) {
                throw new Exception(en
                        ? "No audio track found in the file."
                        : "V súbore sa nenašla zvuková stopa.");
            }
            extractor.selectTrack(track);
            double duration = -1;
            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                long us = format.getLong(MediaFormat.KEY_DURATION);
                if (us > 0) duration = us / 1000000.0;
            }
            if (sink16k instanceof WindowTranscriber) {
                ((WindowTranscriber) sink16k).knownDuration = duration;
            }
            String mime = format.getString(MediaFormat.KEY_MIME);
            int sampleRate = intOr(format, MediaFormat.KEY_SAMPLE_RATE,
                    SAMPLE_RATE);
            int channels = Math.max(1,
                    intOr(format, MediaFormat.KEY_CHANNEL_COUNT, 1));
            int pcmEncoding = intOr(format, MediaFormat.KEY_PCM_ENCODING,
                    AudioFormat.ENCODING_PCM_16BIT);
            if ("audio/raw".equals(mime)) {
                decodeRaw(extractor, en, cancel, sink, sampleRate,
                        channels, pcmEncoding);
            } else {
                decodeWithCodec(extractor, format, mime, en, cancel, sink,
                        sampleRate, channels, pcmEncoding);
            }
            sink.finish();
            return duration;
        } finally {
            extractor.release();
        }
    }

    private static int intOr(MediaFormat format, String key, int fallback) {
        try {
            return format.containsKey(key) ? format.getInteger(key) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static void decodeRaw(MediaExtractor extractor, boolean en,
                                  AtomicBoolean cancel, MonoSink sink,
                                  int sampleRate, int channels,
                                  int pcmEncoding) throws Exception {
        ByteBuffer buf = ByteBuffer.allocate(262144);
        while (true) {
            checkCancel(cancel, en);
            buf.clear();
            int size = extractor.readSampleData(buf, 0);
            if (size < 0) break;
            if (size > 0) {
                buf.position(0);
                buf.limit(size);
                float[] mono = toMono(buf, channels, pcmEncoding);
                if (mono.length > 0) {
                    sink.accept(mono, 0, mono.length, sampleRate);
                }
            }
            if (!extractor.advance()) break;
        }
    }

    private static void decodeWithCodec(MediaExtractor extractor,
                                        MediaFormat format, String mime,
                                        boolean en, AtomicBoolean cancel,
                                        MonoSink sink, int sampleRate,
                                        int channels, int pcmEncoding)
            throws Exception {
        MediaCodec codec;
        try {
            codec = MediaCodec.createDecoderByType(mime);
        } catch (Exception e) {
            throw new Exception(en
                    ? "This phone has no decoder for " + mime + "."
                    : "Tento telefón nemá dekodér pre " + mime + ".");
        }
        int rate = sampleRate;
        int chans = channels;
        int encoding = pcmEncoding;
        try {
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputEos = false;
            boolean outputEos = false;
            while (!outputEos) {
                checkCancel(cancel, en);
                if (!inputEos) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        int size = inBuf == null ? -1
                                : extractor.readSampleData(inBuf, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputEos = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size,
                                    extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx >= 0) {
                    if (info.size > 0) {
                        ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                        if (outBuf != null) {
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            float[] mono = toMono(outBuf, chans, encoding);
                            if (mono.length > 0) {
                                sink.accept(mono, 0, mono.length, rate);
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            != 0) {
                        outputEos = true;
                    }
                } else if (outIdx
                        == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outFormat = codec.getOutputFormat();
                    rate = intOr(outFormat, MediaFormat.KEY_SAMPLE_RATE, rate);
                    chans = Math.max(1, intOr(outFormat,
                            MediaFormat.KEY_CHANNEL_COUNT, chans));
                    encoding = intOr(outFormat,
                            MediaFormat.KEY_PCM_ENCODING, encoding);
                }
            }
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release();
        }
    }

    private static void checkCancel(AtomicBoolean cancel, boolean en)
            throws Exception {
        if (cancel != null && cancel.get()) {
            throw new CancelledException(en
                    ? "Transcription cancelled." : "Prepis zrušený.", null);
        }
    }

    /** Interleaved PCM (16-bit / float / 8-bit) to mono float. */
    private static float[] toMono(ByteBuffer buf, int channels, int encoding) {
        buf.order(ByteOrder.nativeOrder());
        int chans = Math.max(1, channels);
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            FloatBuffer fb = buf.asFloatBuffer();
            int frames = fb.remaining() / chans;
            float[] out = new float[frames];
            for (int i = 0; i < frames; i++) {
                float sum = 0;
                for (int c = 0; c < chans; c++) sum += fb.get();
                out[i] = clamp(sum / chans);
            }
            return out;
        }
        if (encoding == AudioFormat.ENCODING_PCM_8BIT) {
            int frames = buf.remaining() / chans;
            float[] out = new float[frames];
            for (int i = 0; i < frames; i++) {
                float sum = 0;
                for (int c = 0; c < chans; c++) {
                    sum += ((buf.get() & 0xff) - 128) / 128f;
                }
                out[i] = clamp(sum / chans);
            }
            return out;
        }
        // Default: PCM 16-bit, what Android decoders normally emit.
        ShortBuffer sb = buf.asShortBuffer();
        int frames = sb.remaining() / chans;
        float[] out = new float[frames];
        for (int i = 0; i < frames; i++) {
            float sum = 0;
            for (int c = 0; c < chans; c++) sum += sb.get() / 32768f;
            out[i] = clamp(sum / chans);
        }
        return out;
    }

    private static float clamp(float v) {
        if (v > 1f) return 1f;
        if (v < -1f) return -1f;
        return v;
    }

    /** Stateful linear resampler to 16 kHz in front of a sink, so
     *  chunk boundaries do not click or drift. A mid-stream sample
     *  rate change flushes and restarts the resampler. */
    private static final class ResamplingSink implements MonoSink {
        private final MonoSink target;
        private int fromRate = -1;
        private float[] pending = new float[8192];
        private int pendingLen = 0;
        private long baseIndex = 0;   // global index of pending[0]
        private double nextPos = 0;   // next output position (input idx)
        private final float[] batch = new float[4096];
        private int batchLen = 0;

        ResamplingSink(MonoSink target) {
            this.target = target;
        }

        @Override public void accept(float[] samples, int off, int len,
                                     int sampleRate) throws Exception {
            if (sampleRate == SAMPLE_RATE) {
                flushResampler();
                fromRate = SAMPLE_RATE;
                target.accept(samples, off, len, SAMPLE_RATE);
                return;
            }
            if (fromRate != sampleRate) {
                flushResampler();
                fromRate = sampleRate;
                pendingLen = 0;
                baseIndex = 0;
                nextPos = 0;
            }
            ensureCapacity(pendingLen + len);
            System.arraycopy(samples, off, pending, pendingLen, len);
            pendingLen += len;
            emit(false);
        }

        @Override public void finish() throws Exception {
            flushResampler();
            target.finish();
        }

        private void flushResampler() throws Exception {
            if (fromRate > 0 && fromRate != SAMPLE_RATE && pendingLen > 0) {
                emit(true);
            }
            if (batchLen > 0) {
                target.accept(batch, 0, batchLen, SAMPLE_RATE);
                batchLen = 0;
            }
            pendingLen = 0;
            baseIndex = 0;
            nextPos = 0;
            fromRate = -1;
        }

        private void emit(boolean endOfStream) throws Exception {
            double ratio = (double) fromRate / SAMPLE_RATE;
            long lastIndex = baseIndex + pendingLen - 1;
            while (true) {
                long idx = (long) Math.floor(nextPos);
                if (idx > lastIndex) break;
                if (!endOfStream && idx >= lastIndex) break;
                int i0 = (int) (idx - baseIndex);
                double frac = nextPos - idx;
                float a = pending[i0];
                float b = i0 + 1 < pendingLen ? pending[i0 + 1] : a;
                batch[batchLen++] = (float) (a * (1 - frac) + b * frac);
                if (batchLen == batch.length) {
                    target.accept(batch, 0, batchLen, SAMPLE_RATE);
                    batchLen = 0;
                }
                nextPos += ratio;
            }
            // Drop input samples the output has passed.
            long keepFrom = (long) Math.floor(nextPos);
            if (keepFrom > baseIndex + 65536) {
                int drop = (int) Math.min(pendingLen, keepFrom - baseIndex);
                System.arraycopy(pending, drop, pending, 0,
                        pendingLen - drop);
                pendingLen -= drop;
                baseIndex += drop;
            }
        }

        private void ensureCapacity(int need) {
            if (need <= pending.length) return;
            int cap = pending.length;
            while (cap < need) cap *= 2;
            pending = Arrays.copyOf(pending, cap);
        }
    }

    private static final class FloatBag {
        private float[] data = new float[16000 * 10];
        private int size = 0;

        void add(float[] samples, int off, int len) {
            if (size + len > data.length) {
                int cap = data.length;
                while (cap < size + len) cap *= 2;
                data = Arrays.copyOf(data, cap);
            }
            System.arraycopy(samples, off, data, size, len);
            size += len;
        }

        int size() { return size; }

        float[] toArray() { return Arrays.copyOf(data, size); }
    }
}
