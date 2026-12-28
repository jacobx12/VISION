package sk.vision.assistant;

/**
 * Conservative on-device model admission policy.
 *
 * RAM figures are safety recommendations, not guaranteed runtime
 * requirements: Android may reclaim memory and MediaPipe/native
 * allocations vary by device. Storage admission is strict.
 */
public final class LocalModelPolicy {
    private LocalModelPolicy() {}

    public static long minimumAvailableRamBytes(String modelKey) {
        if ("qwen15".equals(modelKey)) return 3L * 1024 * 1024 * 1024;
        return 1536L * 1024 * 1024;
    }

    public static long minimumFreeStorageBytes(long modelBytes,
                                                long partialBytes) {
        long remaining = Math.max(0L, modelBytes - Math.max(0L, partialBytes));
        return remaining + 128L * 1024 * 1024;
    }

    public static boolean enoughStorage(long freeBytes, long modelBytes,
                                        long partialBytes) {
        return freeBytes < 0 || freeBytes >= minimumFreeStorageBytes(
                modelBytes, partialBytes);
    }

    public static boolean ramRecommended(long availableRamBytes,
                                         String modelKey) {
        return availableRamBytes >= minimumAvailableRamBytes(modelKey);
    }
}
