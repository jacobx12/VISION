package sk.vision.assistant;

import android.app.ActivityManager;
import android.content.Context;

import java.util.Locale;

/** Device-aware status for the existing MediaPipe .task local models. */
public final class LocalModelManager {
    private LocalModelManager() {}

    public static final class Assessment {
        public final long availableRamBytes;
        public final long totalRamBytes;
        public final long freeStorageBytes;
        public final long requiredStorageBytes;
        public final long recommendedRamBytes;
        public final boolean lowRamDevice;
        public final boolean enoughStorage;
        public final boolean ramRecommended;

        Assessment(long availableRamBytes, long totalRamBytes,
                   long freeStorageBytes, long requiredStorageBytes,
                   long recommendedRamBytes, boolean lowRamDevice,
                   boolean enoughStorage, boolean ramRecommended) {
            this.availableRamBytes = availableRamBytes;
            this.totalRamBytes = totalRamBytes;
            this.freeStorageBytes = freeStorageBytes;
            this.requiredStorageBytes = requiredStorageBytes;
            this.recommendedRamBytes = recommendedRamBytes;
            this.lowRamDevice = lowRamDevice;
            this.enoughStorage = enoughStorage;
            this.ramRecommended = ramRecommended;
        }
    }

    public static Assessment inspect(Context context, OfflineBrain.Spec spec) {
        long available = -1, total = -1;
        boolean lowRam = false;
        try {
            ActivityManager am = (ActivityManager)
                    context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(info);
                available = info.availMem;
                if (android.os.Build.VERSION.SDK_INT >= 16) total = info.totalMem;
                lowRam = android.os.Build.VERSION.SDK_INT >= 19 && am.isLowRamDevice();
            }
        } catch (Throwable ignored) {}
        long partial = OfflineBrain.downloadedBytes(context, spec);
        // A complete model already occupies its final size, so only
        // reserve the small safety margin when it is already present.
        boolean ready = OfflineBrain.isReady(context, spec);
        long required = ready ? 64L * 1024 * 1024
                : LocalModelPolicy.minimumFreeStorageBytes(spec.sizeBytes, partial);
        long free = OfflineBrain.freeBytes(context);
        boolean storageOk = free < 0 || free >= required;
        long minRam = LocalModelPolicy.minimumAvailableRamBytes(spec.key);
        boolean ramOk = available < 0 || LocalModelPolicy.ramRecommended(available, spec.key);
        return new Assessment(available, total, free, required, minRam,
                lowRam, storageOk, ramOk);
    }

    public static String describe(Assessment a, boolean en) {
        StringBuilder b = new StringBuilder();
        if (a.availableRamBytes >= 0) {
            b.append(en ? "Available RAM: " : "Voľná RAM: ")
                    .append(mb(a.availableRamBytes)).append(" MB");
            b.append(en ? " · recommended minimum " : " · odporúčané minimum ")
                    .append(mb(a.recommendedRamBytes)).append(" MB");
            if (!a.ramRecommended) {
                b.append(en ? " · low-memory warning" : " · upozornenie na nízku RAM");
            }
        } else {
            b.append(en ? "RAM status unavailable" : "Stav RAM nie je dostupný");
        }
        b.append('\n');
        if (a.freeStorageBytes >= 0) {
            b.append(en ? "Free storage: " : "Voľné úložisko: ")
                    .append(mb(a.freeStorageBytes)).append(" MB");
            if (!a.enoughStorage) {
                b.append(en ? " · insufficient for download" : " · nedostatok na stiahnutie");
            }
        } else {
            b.append(en ? "Storage status unavailable" : "Stav úložiska nie je dostupný");
        }
        if (a.lowRamDevice) {
            b.append('\n').append(en
                    ? "Android classifies this as a low-RAM device."
                    : "Android označuje toto zariadenie ako zariadenie s nízkou RAM.");
        }
        b.append('\n').append(en
                ? "RAM figures are estimates; close other apps before loading a model."
                : "RAM hodnoty sú odhad; pred spustením modelu zavri ostatné aplikácie.");
        return b.toString();
    }

    private static long mb(long bytes) {
        return Math.round(bytes / (1024.0 * 1024.0));
    }
}
