package sk.vision.assistant;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 5.9 Výsledky/Galéria: pure logic (no Android imports,
 *  unit-tested off-device).
 *
 *  Every team / creative result (page proposal, HTML draft,
 *  text proposal, Dve správy report) is stored locally with
 *  date + title so Používateľ can always open and test it later.
 *  Page previews run in a WebView with JavaScript OFF and no
 *  network; this class additionally strips scripts, frames,
 *  forms and event handlers from stored HTML before preview,
 *  and extracts a real HTML document out of an agent's text
 *  answer when the team produced one. */
public final class Results {
    private Results() {}

    public static final String KIND_TEAM = "tim";
    public static final String KIND_PAGE = "stranka";
    public static final String KIND_TEXT = "text";
    public static final String KIND_REPORT = "report";

    public static final int MAX_ENTRIES = 60;
    public static final int MAX_TEXT = 30000;
    public static final int MAX_HTML = 250000;

    public static String kindLabel(String kind, boolean en) {
        switch (kind == null ? "" : kind) {
            case KIND_TEAM: return en ? "🤖 Agent team" : "🤖 Tím agentov";
            case KIND_PAGE: return en ? "🌐 Page draft" : "🌐 Návrh stránky";
            case KIND_REPORT: return en ? "📰 Two messages report"
                    : "📰 Report Dve správy";
            default: return en ? "📝 Text proposal" : "📝 Textový návrh";
        }
    }

    public static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** Short human title from a task / first line, never empty. */
    public static String titleFrom(String raw, String fallback) {
        String t = raw == null ? "" : raw.trim()
                .replaceAll("\\s+", " ");
        if (t.isEmpty()) t = fallback == null ? "Výsledok" : fallback;
        if (t.length() > 70) t = t.substring(0, 67).trim() + "…";
        return t;
    }

    public static boolean looksLikeHtml(String s) {
        if (s == null) return false;
        String f = s.toLowerCase(Locale.ROOT);
        return f.contains("<!doctype html") || f.contains("<html")
                || (f.contains("<body") && f.contains("</"));
    }

    private static final Pattern FENCED_HTML = Pattern.compile(
            "```(?:html)?\\s*(<!DOCTYPE html[\\s\\S]*?</html>|<html[\\s\\S]*?</html>)\\s*```",
            Pattern.CASE_INSENSITIVE);

    /** Pull a complete HTML document out of an agent answer
     *  (fenced code block or bare document); "" when there is
     *  none, so a plain text proposal stays a text proposal. */
    public static String extractHtml(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = FENCED_HTML.matcher(text);
        if (m.find()) return clip(m.group(1).trim(), MAX_HTML);
        String f = text.toLowerCase(Locale.ROOT);
        int start = f.indexOf("<!doctype html");
        if (start < 0) start = f.indexOf("<html");
        if (start < 0) return "";
        int end = f.lastIndexOf("</html>");
        if (end <= start) return "";
        return clip(text.substring(start, end + 7).trim(), MAX_HTML);
    }

    /** Preview-safe HTML: scripts, frames, objects, forms,
     *  base/meta-refresh and inline event handlers / javascript:
     *  URLs are removed. The WebView also runs with JS off and
     *  network blocked — this is defence in depth, and the
     *  stored original is never modified. */
    public static String sanitizeForPreview(String html) {
        if (html == null) return "";
        String s = html;
        s = s.replaceAll("(?is)<script\\b[^>]*>.*?</script\\s*>", "");
        s = s.replaceAll("(?is)<script\\b[^>]*/>", "");
        s = s.replaceAll("(?is)<iframe\\b[^>]*>.*?</iframe\\s*>", "");
        s = s.replaceAll("(?is)<object\\b[^>]*>.*?</object\\s*>", "");
        s = s.replaceAll("(?is)<embed\\b[^>]*>", "");
        s = s.replaceAll("(?is)<form\\b[^>]*>.*?</form\\s*>", "");
        s = s.replaceAll("(?is)<base\\b[^>]*>", "");
        s = s.replaceAll("(?is)<meta\\b[^>]*http-equiv\\s*=\\s*\"?refresh\"?[^>]*>", "");
        s = s.replaceAll("(?i)\\son\\w+\\s*=\\s*\"[^\"]*\"", "");
        s = s.replaceAll("(?i)\\son\\w+\\s*=\\s*'[^']*'", "");
        s = s.replaceAll("(?i)(href|src|action)\\s*=\\s*\"\\s*javascript:[^\"]*\"",
                "$1=\"#\"");
        s = s.replaceAll("(?i)(href|src|action)\\s*=\\s*'\\s*javascript:[^']*'",
                "$1='#'");
        return s;
    }

    public static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Honest page-like preview for a text-only proposal: the
     *  text itself, wrapped — clearly a preview of the text,
     *  not a published website. */
    public static String wrapTextAsHtml(String title, String text,
                                        boolean en) {
        StringBuilder body = new StringBuilder();
        for (String para : (text == null ? "" : text).split("\\n\\s*\\n")) {
            String p = para.trim();
            if (!p.isEmpty()) {
                body.append("<p>").append(escapeHtml(p)
                        .replace("\n", "<br>")).append("</p>\n");
            }
        }
        return "<!DOCTYPE html><html lang=\"" + (en ? "en" : "sk")
                + "\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,"
                + "initial-scale=1\"><title>" + escapeHtml(title)
                + "</title><style>body{font-family:sans-serif;"
                + "background:#05080c;color:#e8f0f6;margin:0;"
                + "padding:24px;line-height:1.55}h1{color:#00e5ff;"
                + "font-size:24px}.note{color:#8ca0af;font-size:13px}"
                + "</style></head><body><h1>" + escapeHtml(title)
                + "</h1><p class=\"note\">" + (en
                        ? "Text proposal preview — stored locally in "
                                + "VISION, not a published website."
                        : "Náhľad textového návrhu — uložené lokálne "
                                + "v VISION, nie publikovaný web.")
                + "</p>" + body + "</body></html>";
    }

    /** HTML to preview/export for an entry: the stored document
     *  when there is one, otherwise the wrapped text. */
    public static String previewHtml(String title, String text,
                                     String html, boolean en) {
        if (html != null && !html.trim().isEmpty()) {
            return sanitizeForPreview(html);
        }
        String extracted = extractHtml(text);
        if (!extracted.isEmpty()) return sanitizeForPreview(extracted);
        return wrapTextAsHtml(title, text, en);
    }

    public static boolean hasRealHtml(String text, String html) {
        return (html != null && looksLikeHtml(html))
                || !extractHtml(text).isEmpty();
    }

    public static String slug(String title) {
        String s = Commands.fold(title == null ? "" : title)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (s.isEmpty()) s = "vysledok";
        return s.length() > 48 ? s.substring(0, 48) : s;
    }

    /** Dedupe fingerprint: same kind + same content saved again
     *  (report re-opened, same page regenerated) reuses the
     *  existing gallery entry instead of piling up copies. */
    public static String fingerprint(String kind, String text,
                                     String html) {
        String base = (kind == null ? "" : kind) + "\n"
                + (text == null ? "" : text.trim()) + "\n"
                + (html == null ? "" : html.trim());
        return Integer.toHexString(base.hashCode()) + ":"
                + base.length();
    }
}
