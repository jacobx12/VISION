package sk.vision.assistant;

/**
 * 8.12 D11: a global crash record. Before this, an uncaught
 * exception outside the isolated init blocks left no trace Používateľ
 * could send. The handler formats a bounded, secret-redacted
 * record, hands it to the sink (MainActivity persists it with a
 * synchronous store write) and then delegates to the previous
 * handler, so the platform's crash behaviour does not change.
 *
 * Pure formatting here; unit-tested off-device.
 */
public final class CrashGuard {
    public interface Sink { void save(String record); }

    private CrashGuard() {}

    public static String format(long whenMillis, String threadName, Throwable t) {
        StringBuilder sb = new StringBuilder();
        sb.append("Čas: ").append(new java.util.Date(whenMillis)).append('\n');
        sb.append("Vlákno: ").append(threadName == null || threadName.isEmpty()
                ? "?" : threadName).append('\n');
        int depth = 0;
        for (Throwable x = t; x != null && depth < 3; x = x.getCause(), depth++) {
            if (depth > 0) sb.append("Príčina: ");
            sb.append(x.getClass().getName()).append(": ")
              .append(String.valueOf(x.getMessage())).append('\n');
            StackTraceElement[] st = x.getStackTrace();
            int lim = Math.min(st.length, 24);
            for (int i = 0; i < lim; i++) {
                sb.append("  at ").append(st[i]).append('\n');
            }
        }
        String out = CerebroAgentBus.redact(sb.toString());
        return out.length() > 6000 ? out.substring(0, 6000) : out;
    }

    public static void install(final Sink sink) {
        final Thread.UncaughtExceptionHandler prev =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                if (sink != null) {
                    sink.save(format(System.currentTimeMillis(),
                            thread == null ? "" : thread.getName(), error));
                }
            } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(thread, error);
        });
    }
}
