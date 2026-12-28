package sk.vision.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 6.4 Prehliadač hotového kódu: pure logic (no Android).
 *
 *  Používateľ wants to actually look at the finished code a result
 *  contains — through the web or another way that is worth it.
 *  A stored result is split into its real parts: the full HTML
 *  document, the CSS inside <style>, the JS inside <script>
 *  and the plain text proposal. Each part can be read with
 *  line numbers in the app, copied, shared and exported, and
 *  the whole thing is also served as a small local web page
 *  (CodeWeb, on demand only, token in the URL, same Wi-Fi)
 *  so Používateľ can open preview + code in a PC browser.
 *  Nothing is published anywhere: the web page exists only
 *  while Používateľ keeps the local server running. */
public final class CodeViewer {
    private CodeViewer() {}

    public static final String HTML = "html";
    public static final String CSS = "css";
    public static final String JS = "js";
    public static final String TEXT = "text";

    public static final class Section {
        public final String kind;   // html/css/js/text
        public final String code;   // exact stored code, unmodified

        Section(String kind, String code) {
            this.kind = kind;
            this.code = code == null ? "" : code;
        }

        public String fileExt() {
            switch (kind) {
                case CSS: return "css";
                case JS: return "js";
                case TEXT: return "txt";
                default: return "html";
            }
        }

        public String mime() {
            switch (kind) {
                case CSS: return "text/css";
                case JS: return "text/javascript";
                case TEXT: return "text/plain";
                default: return "text/html";
            }
        }

        public int lines() { return CodeViewer.lines(code); }
        public int chars() { return code.length(); }
    }

    public static String label(String kind, boolean en) {
        switch (kind == null ? "" : kind) {
            case HTML: return en ? "🌐 HTML — whole page"
                    : "🌐 HTML — celá stránka";
            case CSS: return en ? "🎨 CSS — styles"
                    : "🎨 CSS — štýly";
            case JS: return en ? "⚙️ JS — scripts"
                    : "⚙️ JS — skripty";
            default: return en ? "📝 Text of the result"
                    : "📝 Text výsledku";
        }
    }

    private static final Pattern STYLE = Pattern.compile(
            "(?is)<style\\b[^>]*>(.*?)</style\\s*>");
    private static final Pattern SCRIPT = Pattern.compile(
            "(?is)<script\\b[^>]*>(.*?)</script\\s*>");

    static String joinBlocks(String html, Pattern p) {
        if (html == null) return "";
        Matcher m = p.matcher(html);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String block = m.group(1) == null ? "" : m.group(1).trim();
            if (block.isEmpty()) continue;
            if (out.length() > 0) out.append("\n\n");
            out.append(block);
        }
        return out.toString();
    }

    public static String extractCss(String html) {
        return joinBlocks(html, STYLE);
    }

    public static String extractJs(String html) {
        return joinBlocks(html, SCRIPT);
    }

    /** Split a stored result into viewable code sections.
     *  HTML = the real stored/extracted document (never the
     *  sanitized preview copy, so Používateľ sees the true code);
     *  CSS/JS are pulled out of it when present; the text
     *  proposal is always included when it differs. */
    public static List<Section> sections(String text, String html) {
        List<Section> out = new ArrayList<>();
        String doc = html == null ? "" : html.trim();
        if (doc.isEmpty()) doc = Results.extractHtml(text);
        if (!doc.isEmpty()) {
            out.add(new Section(HTML, doc));
            String css = extractCss(doc);
            if (!css.isEmpty()) out.add(new Section(CSS, css));
            String js = extractJs(doc);
            if (!js.isEmpty()) out.add(new Section(JS, js));
        }
        String body = text == null ? "" : text.trim();
        if (!body.isEmpty() && !body.equals(doc)) {
            out.add(new Section(TEXT, body));
        }
        if (out.isEmpty()) out.add(new Section(TEXT, ""));
        return out;
    }

    public static int lines(String code) {
        if (code == null || code.isEmpty()) return 0;
        int n = 1;
        for (int i = 0; i < code.length(); i++) {
            if (code.charAt(i) == '\n') n++;
        }
        return code.endsWith("\n") ? n - 1 : n;
    }

    /** Code with right-aligned line numbers for reading. The
     *  numbers are display only — copy/share/export always use
     *  the clean original code. */
    public static String numbered(String code) {
        if (code == null || code.isEmpty()) return "";
        String[] ls = code.split("\n", -1);
        int width = String.valueOf(ls.length).length();
        StringBuilder out = new StringBuilder(code.length()
                + ls.length * (width + 3));
        for (int i = 0; i < ls.length; i++) {
            String num = String.valueOf(i + 1);
            for (int pad = num.length(); pad < width; pad++) {
                out.append(' ');
            }
            out.append(num).append(" │ ").append(ls[i]);
            if (i < ls.length - 1) out.append('\n');
        }
        return out.toString();
    }

    public static String stats(Section s, boolean en) {
        return s.lines() + (en ? " lines · " : " riadkov · ")
                + s.chars() + (en ? " chars" : " znakov")
                + " · ." + s.fileExt();
    }

    /** Token gate for the local web view: exact match only. */
    public static boolean tokenOk(String expected, String given) {
        if (expected == null || expected.isEmpty()
                || given == null) return false;
        return expected.equals(given.trim());
    }

    /** Which route a local-web request path maps to:
     *  "page" (preview+code overview), "preview", a section
     *  kind for raw download, or "" for unknown. */
    public static String route(String path) {
        if (path == null) return "";
        String p = path.trim().toLowerCase(Locale.ROOT);
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        switch (p) {
            case "/": case "/index.html": case "/kod":
            case "/code": return "page";
            case "/preview": case "/nahlad": return "preview";
            case "/code.html": return HTML;
            case "/code.css": return CSS;
            case "/code.js": return JS;
            case "/code.txt": return TEXT;
            default: return "";
        }
    }

    /** Query value of t= (the token) from a request target. */
    public static String tokenFrom(String target) {
        if (target == null) return "";
        int q = target.indexOf('?');
        if (q < 0) return "";
        for (String pair : target.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && "t".equals(pair.substring(0, eq))) {
                return pair.substring(eq + 1);
            }
        }
        return "";
    }

    /** The local web page: preview link + every code section
     *  escaped, with download links. Served only on the user's
     *  Wi-Fi while he keeps it running, token required. */
    public static String webPage(String title, String text,
                                 String html, String token,
                                 boolean en) {
        List<Section> secs = sections(text, html);
        StringBuilder b = new StringBuilder();
        b.append("<!DOCTYPE html><html lang=\"")
                .append(en ? "en" : "sk")
                .append("\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=")
                .append("device-width,initial-scale=1\"><title>")
                .append(Results.escapeHtml(title))
                .append(" — VISION ")
                .append(en ? "code" : "kód")
                .append("</title><style>")
                .append("body{font-family:system-ui,sans-serif;")
                .append("background:#05080c;color:#e8f0f6;margin:0;")
                .append("padding:20px;line-height:1.5}")
                .append("h1{color:#ff3b30;font-size:22px}")
                .append("a{color:#00e5ff}details{background:#0b1118;")
                .append("border:1px solid #1c2a38;border-radius:12px;")
                .append("padding:12px 16px;margin:12px 0}")
                .append("summary{cursor:pointer;font-weight:700}")
                .append("pre{overflow:auto;font-size:13px;")
                .append("line-height:1.45;white-space:pre}")
                .append(".note{color:#8ca0af;font-size:13px}")
                .append("</style></head><body><h1>")
                .append(Results.escapeHtml(title)).append("</h1>")
                .append("<p class=\"note\">")
                .append(en
                        ? "Local view from the user's phone (VISION). "
                                + "Not published anywhere — it works "
                                + "only while the phone serves it on "
                                + "the same Wi-Fi."
                        : "Lokálny pohľad z používateľovho telefónu "
                                + "(VISION). Nikde nepublikované — "
                                + "funguje len kým to telefón "
                                + "poskytuje na rovnakej Wi-Fi.")
                .append("</p><p><a href=\"/preview?t=")
                .append(Results.escapeHtml(token)).append("\">👁 ")
                .append(en ? "Open page preview" : "Otvoriť náhľad stránky")
                .append("</a></p>");
        for (Section s : secs) {
            b.append("<details")
                    .append(HTML.equals(s.kind) ? " open" : "")
                    .append("><summary>")
                    .append(Results.escapeHtml(label(s.kind, en)))
                    .append(" · ").append(stats(s, en))
                    .append("</summary><p><a href=\"/code.")
                    .append(s.fileExt()).append("?t=")
                    .append(Results.escapeHtml(token))
                    .append("\" download=\"code.").append(s.fileExt())
                    .append("\">⬇ ")
                    .append(en ? "Download ." : "Stiahnuť .")
                    .append(s.fileExt()).append("</a></p><pre>")
                    .append(Results.escapeHtml(numbered(s.code)))
                    .append("</pre></details>");
        }
        b.append("</body></html>");
        return b.toString();
    }
}
