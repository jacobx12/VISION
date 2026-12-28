package sk.vision.assistant;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor;
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Voice ID (v2.8): on-device speaker verification with sherpa-onnx
 *  speaker embeddings (3D-Speaker ERes2Net base, Apache-2.0, model
 *  ~40 MB downloaded on request with SHA-256 verification). The
 *  enrolled embedding is stored encrypted (AndroidKeyStore AES-GCM,
 *  key voiceid_embedding_enc — excluded from export like other
 *  secrets) and never leaves the phone; recordings are processed in
 *  memory and not saved. Experimental: if verification fails, the
 *  PIN confirmation remains the fallback — Voice ID never locks
 *  Používateľ out of his own phone. */
public final class VoiceId {
    private VoiceId() {}

    public static final String MODEL_NAME =
            "3dspeaker_speech_eres2net_base_sv_zh-cn_3dspeaker_16k.onnx";
    private static final String MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/"
            + "speaker-recongition-models/" + MODEL_NAME;
    public static final long MODEL_SIZE = 39593761L;
    public static final String MODEL_SHA256 =
            "1a331345f04805badbb495c775a6ddffcdd1a732567d5ec8b3d5749e3c7a5e4b";
    public static final float DEFAULT_THRESHOLD = 0.55f;

    public static File modelFile(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "voiceid");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, MODEL_NAME);
    }

    public static boolean modelReady(Context ctx) {
        File f = modelFile(ctx);
        return f.isFile() && f.length() == MODEL_SIZE;
    }

    public static String sizeText() {
        return String.format(Locale.ROOT, "%.0f MB", MODEL_SIZE / 1e6);
    }

    public interface Progress {
        void onProgress(long done, long total);
        void onDone(boolean ok, String message);
    }

    private static final AtomicBoolean downloading = new AtomicBoolean(false);
    private static final AtomicBoolean cancelFlag = new AtomicBoolean(false);

    public static boolean isDownloading() { return downloading.get(); }
    public static void cancelDownload() { cancelFlag.set(true); }

    /** Download with Range resume + SHA-256 verification. */
    public static void download(Context ctx, boolean en, Progress cb) {
        if (!downloading.compareAndSet(false, true)) {
            cb.onDone(false, en ? "A download is already running."
                    : "Sťahovanie už beží.");
            return;
        }
        cancelFlag.set(false);
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String fail = null;
            try {
                File target = modelFile(app);
                File part = new File(target.getParentFile(),
                        MODEL_NAME + ".part");
                long have = part.isFile() ? part.length() : 0;
                if (have > MODEL_SIZE) { part.delete(); have = 0; }
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(MODEL_URL).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(true);
                if (have > 0) {
                    conn.setRequestProperty("Range", "bytes=" + have + "-");
                }
                int code = conn.getResponseCode();
                if (code != 200 && code != 206) {
                    throw new Exception("HTTP " + code);
                }
                if (code == 200) have = 0;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(part, have > 0)) {
                    byte[] buf = new byte[65536];
                    long done = have;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelFlag.get()) {
                            throw new Exception(en ? "cancelled" : "zrušené");
                        }
                        out.write(buf, 0, n);
                        done += n;
                        cb.onProgress(done, MODEL_SIZE);
                    }
                }
                if (part.length() != MODEL_SIZE) {
                    throw new Exception(en ? "incomplete download"
                            : "neúplné stiahnutie");
                }
                if (!MODEL_SHA256.equals(sha256(part))) {
                    part.delete();
                    throw new Exception(en ? "SHA-256 mismatch, file deleted"
                            : "SHA-256 nesedí, súbor zmazaný");
                }
                if (target.exists()) target.delete();
                if (!part.renameTo(target)) {
                    throw new Exception(en ? "cannot save model"
                            : "model sa nedá uložiť");
                }
            } catch (Exception e) {
                fail = e.getMessage() == null ? "error" : e.getMessage();
            } finally {
                downloading.set(false);
            }
            cb.onDone(fail == null, fail == null
                    ? (en ? "Voice ID model ready." : "Voice ID model je pripravený.")
                    : fail);
        }).start();
    }

    public static boolean deleteModel(Context ctx) {
        File f = modelFile(ctx);
        File part = new File(f.getParentFile(), MODEL_NAME + ".part");
        boolean ok = !f.exists() || f.delete();
        if (part.exists()) part.delete();
        return ok;
    }

    static String sha256(File f) throws Exception {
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

    // ---------- recording + embedding ----------
    /** Record seconds of 16 kHz mono audio in memory (not saved). */
    public static float[] record(int seconds) throws Exception {
        int rate = 16000;
        int minBuf = AudioRecord.getMinBufferSize(rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = new AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minBuf, rate * 2));
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            throw new Exception("microphone unavailable");
        }
        float[] out = new float[rate * seconds];
        short[] buf = new short[1600];
        int filled = 0;
        try {
            rec.startRecording();
            while (filled < out.length) {
                int n = rec.read(buf, 0,
                        Math.min(buf.length, out.length - filled));
                if (n <= 0) break;
                for (int i = 0; i < n; i++) {
                    out[filled + i] = buf[i] / 32768f;
                }
                filled += n;
            }
        } finally {
            try { rec.stop(); } catch (Exception ignored) {}
            rec.release();
        }
        if (filled < rate) throw new Exception("too short recording");
        float[] trimmed = new float[filled];
        System.arraycopy(out, 0, trimmed, 0, filled);
        return trimmed;
    }

    /** RMS level, to reject silence during enrollment. */
    public static double rms(float[] samples) {
        if (samples == null || samples.length == 0) return 0;
        double sum = 0;
        for (float s : samples) sum += (double) s * s;
        return Math.sqrt(sum / samples.length);
    }

    public static float[] embedding(Context ctx, float[] samples)
            throws Exception {
        if (!modelReady(ctx)) throw new Exception("model not downloaded");
        SpeakerEmbeddingExtractor extractor = new SpeakerEmbeddingExtractor(
                null, new SpeakerEmbeddingExtractorConfig(
                        modelFile(ctx).getAbsolutePath(), 2, false, "cpu"));
        try {
            OnlineStream stream = extractor.createStream();
            try {
                stream.acceptWaveform(samples, 16000);
                stream.inputFinished();
                if (!extractor.isReady(stream)) {
                    throw new Exception("not enough speech");
                }
                return extractor.compute(stream);
            } finally {
                stream.release();
            }
        } finally {
            extractor.release();
        }
    }

    public static float[] average(float[][] embeddings) {
        if (embeddings == null || embeddings.length == 0) return null;
        int dim = embeddings[0].length;
        float[] out = new float[dim];
        for (float[] e : embeddings) {
            for (int i = 0; i < dim && i < e.length; i++) out[i] += e[i];
        }
        for (int i = 0; i < dim; i++) out[i] /= embeddings.length;
        return out;
    }

    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null) return -1;
        int n = Math.min(a.length, b.length);
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < n; i++) {
            dot += (double) a[i] * b[i];
            na += (double) a[i] * a[i];
            nb += (double) b[i] * b[i];
        }
        if (na == 0 || nb == 0) return -1;
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    public static boolean matches(float[] enrolled, float[] probe,
                                  float threshold) {
        return cosine(enrolled, probe) >= threshold;
    }

    // ---------- encrypted enrollment storage ----------
    public static boolean saveEnrollment(Context ctx, float[] embedding) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < embedding.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT, "%.6f", embedding[i]));
        }
        return Net.saveSecret(ctx, "voiceid_embedding_enc", sb.toString());
    }

    public static float[] loadEnrollment(Context ctx) {
        String s = Net.loadSecret(ctx, "voiceid_embedding_enc");
        if (s == null || s.isEmpty()) return null;
        String[] parts = s.split(",");
        float[] out = new float[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                out[i] = Float.parseFloat(parts[i]);
            }
        } catch (Exception e) {
            return null;
        }
        return out;
    }

    public static boolean enrolled(Context ctx) {
        return loadEnrollment(ctx) != null;
    }

    public static void clearEnrollment(Context ctx) {
        Net.clearSecret(ctx, "voiceid_embedding_enc");
    }
}
