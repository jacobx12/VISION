package sk.vision.assistant;

import java.util.Locale;

/** 8.11 D8 (light): is this text an answer at all? Pure logic,
 *  unit-tested in TestModelHealth.
 *
 *  Models sometimes echo back a bare technical token instead of
 *  answering — the known case is a lone "weather" (the UI already
 *  special-cased exactly that one word). An empty reply was handled
 *  in pool mode since 8.8; this check generalises the leftover case
 *  so every path can treat it as a failed attempt and try another
 *  model before bothering the user. Deliberately conservative: only
 *  a reply that is NOTHING but a tool/meta token counts as unusable,
 *  so a real answer that merely mentions a tool still passes. */
final class Verify {
    private Verify() {}

    private static final String[] BARE_TOKENS = {
        "weather", "news", "time", "battery", "search",
        "memory_search", "create_website", "test_website",
        "create_website_pro", "test_website_pro",
    };

    static boolean usable(String cleaned) {
        if (cleaned == null) return false;
        String t = cleaned.trim();
        if (t.isEmpty()) return false;
        String low = t.toLowerCase(Locale.ROOT);
        // strip a leading "tool:" / "tool" meta prefix and any
        // trailing punctuation, then compare the whole remainder
        if (low.startsWith("tool:")) low = low.substring(5).trim();
        else if (low.startsWith("tool ")) low = low.substring(5).trim();
        low = low.replaceAll("[.!?…\\s]+$", "").trim();
        for (String token : BARE_TOKENS) {
            if (low.equals(token)) return false;
        }
        return true;
    }
}
