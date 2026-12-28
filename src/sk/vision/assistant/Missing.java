package sk.vision.assistant;

import java.util.Locale;

/** "Čo chýba" pure logic (v3.6): model download states, sizes and
 *  the Máme/Čiastočne/Chýba checklist summary. Android-free so it
 *  is unit-testable; MissingUi supplies the live states. */
public final class Missing {
    private Missing() {}

    public static final int MISSING = 0, PARTIAL = 1, READY = 2;

    /** Download state from bytes on disk vs catalog size. Pure. */
    public static int state(long downloaded, long total) {
        if (total <= 0) return MISSING;
        if (downloaded >= total) return READY;
        if (downloaded > 0) return PARTIAL;
        return MISSING;
    }

    public static String sizeText(long bytes) {
        if (bytes >= 1_000_000_000L) {
            return String.format(Locale.ROOT, "%.1f GB", bytes / 1e9);
        }
        if (bytes >= 1_000_000L) {
            return String.format(Locale.ROOT, "%.0f MB", bytes / 1e6);
        }
        if (bytes >= 1000L) {
            return String.format(Locale.ROOT, "%.0f kB", bytes / 1e3);
        }
        return bytes + " B";
    }

    public static String stateText(boolean en, int state,
                                   long downloaded, long total) {
        if (state == READY) {
            return en ? "✅ Downloaded" : "✅ Stiahnuté";
        }
        if (state == PARTIAL) {
            long pct = total > 0 ? downloaded * 100 / total : 0;
            return (en ? "◐ Partially downloaded " : "◐ Čiastočne stiahnuté ")
                    + sizeText(downloaded) + " / " + sizeText(total)
                    + " (" + pct + " %) — "
                    + (en ? "download resumes" : "sťahovanie pokračuje");
        }
        return en ? "○ Not downloaded" : "○ Nestiahnuté";
    }

    /** Enough free space for the remaining bytes (+ safety margin)? */
    public static boolean fits(long freeBytes, long downloaded, long total) {
        if (freeBytes < 0) return true; // unknown: do not block
        long need = Math.max(0, total - downloaded);
        return freeBytes >= need + 32L * 1024 * 1024;
    }

    /** One-line summary for chat/voice ("čo nám chýba"). Pure. */
    public static String summary(boolean en, int modelsReady,
                                 int modelsTotal, int connectorsOn,
                                 int connectorsTotal, boolean wakeListening,
                                 String firstMissingModel) {
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "Models downloaded: " : "Stiahnuté modely: ")
                .append(modelsReady).append("/").append(modelsTotal)
                .append(en ? ". Connectors connected: "
                        : ". Pripojené konektory: ")
                .append(connectorsOn).append("/").append(connectorsTotal)
                .append(en ? ". Wake word: " : ". Wake word: ")
                .append(wakeListening
                        ? (en ? "listening" : "počúva")
                        : (en ? "not listening (diagnostics in the "
                                + "Wake word screen)"
                                : "nepočúva (diagnostika je vo Wake "
                                + "word obrazovke)"))
                .append(".");
        if (firstMissingModel != null && !firstMissingModel.isEmpty()) {
            sb.append(en ? " First missing download: "
                    : " Prvé chýbajúce stiahnutie: ")
                    .append(firstMissingModel).append(".");
        }
        sb.append(en ? " Full list: “What is missing” screen (HUD)."
                : " Celý zoznam: obrazovka „Čo chýba“ (HUD).");
        return sb.toString();
    }
}
