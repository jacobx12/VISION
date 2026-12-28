package sk.vision.assistant;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 4.2 communication log: last wake/STT/TTS events and errors in one
 *  copyable place. Never stores transcript content — only event kind,
 *  wake label and error codes. */
public final class CommLog {
    private CommLog() {}

    public static synchronized void add(Context ctx, String event) {
        try {
            Store s = new Store(ctx);
            String when = new SimpleDateFormat("dd.MM. HH:mm:ss",
                    Locale.forLanguageTag("sk")).format(new Date());
            String log = when + "  " + event + "\n"
                    + s.get("comm_log", "");
            String[] lines = log.split("\n");
            if (lines.length > 50) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 50; i++) sb.append(lines[i]).append("\n");
                log = sb.toString();
            }
            s.put("comm_log", log);
        } catch (Exception ignored) {}
    }

    public static String text(Store s) {
        String log = s.get("comm_log", "");
        return log.isEmpty() ? "Zatiaľ žiadne udalosti komunikácie." : log;
    }
}
