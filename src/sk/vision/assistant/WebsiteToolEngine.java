package sk.vision.assistant;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local website creation and verification capability for VISION/CEREBRO.
 * It writes only HTML drafts inside the supplied app-private workspace.
 * It never publishes a page, executes generated JavaScript or runs shell commands.
 * Pure Java so its core can be regression-tested outside Android.
 */
public final class WebsiteToolEngine {
    public static final int MAX_HTML_BYTES = 250_000;
    private static final int MAX_NAME = 80;
    private static final int MAX_DESCRIPTION = 6000;
    private static final int MAX_ITEMS = 6000;
    private static final int MAX_CONTACT = 1200;

    private WebsiteToolEngine() {}

    public static final class Result {
        public final boolean ok;
        public final String fileName;
        public final long bytes;
        public final int passed;
        public final int failed;
        public final List<String> checks;
        public final String message;

        private Result(boolean ok, String fileName, long bytes,
                       List<String> checks, int passed, int failed,
                       String message) {
            this.ok = ok;
            this.fileName = fileName == null ? "" : fileName;
            this.bytes = bytes;
            this.checks = Collections.unmodifiableList(new ArrayList<>(checks));
            this.passed = passed;
            this.failed = failed;
            this.message = message == null ? "" : message;
        }
    }

    /** Create a self-contained HTML draft in the app-owned workspace. */
    public static Result create(File workspace, String name, String type,
                                String description, String itemsText,
                                String color, String contact) {
        if (workspace == null) return failure("Workspace is missing.");
        String safeName = clip(name, MAX_NAME).trim();
        if (safeName.isEmpty()) return failure("Website name is required.");
        String safeType = allowedType(type) ? type.trim() : "Landing page";
        String safeDescription = clip(description, MAX_DESCRIPTION).trim();
        String safeItems = clip(itemsText, MAX_ITEMS).trim();
        String safeColor = allowedColor(color) ? color.trim() : "Modrá";
        String safeContact = clip(contact, MAX_CONTACT).trim();
        // Do not generate fake phone numbers or e-mail addresses.
        if (safeContact.isEmpty()) safeContact = "Kontakt bude doplnený pred zverejnením";

        try {
            String html = SiteBuilder.buildHtml(safeName, safeType,
                    safeDescription, safeItems, safeColor, safeContact);
            byte[] data = html.getBytes(StandardCharsets.UTF_8);
            if (data.length == 0 || data.length > MAX_HTML_BYTES) {
                return failure("Generated HTML exceeds the allowed size.");
            }
            File root = workspace.getCanonicalFile();
            if (!root.exists() && !root.mkdirs()) {
                return failure("Cannot create the private website workspace.");
            }
            if (!root.isDirectory()) return failure("Website workspace is not a directory.");
            String fileName = slug(safeName) + ".html";
            File output = new File(root, fileName).getCanonicalFile();
            if (!root.equals(output.getParentFile())) {
                return failure("Unsafe website output path rejected.");
            }
            File temp = new File(root, fileName + ".tmp").getCanonicalFile();
            if (!root.equals(temp.getParentFile())) {
                return failure("Unsafe temporary path rejected.");
            }
            try (FileOutputStream stream = new FileOutputStream(temp)) {
                stream.write(data);
                stream.flush();
                stream.getFD().sync();
            }
            if (!temp.renameTo(output)) {
                // Android/Linux rename normally replaces atomically; the fallback
                // keeps the temp within this same app-private workspace.
                if (output.exists() && !output.delete()) {
                    temp.delete();
                    return failure("Cannot replace the previous draft.");
                }
                if (!temp.renameTo(output)) {
                    temp.delete();
                    return failure("Cannot finalize the HTML draft.");
                }
            }
            return new Result(true, fileName, data.length,
                    Collections.<String>emptyList(), 0, 0,
                    "Website draft created in the private VISION workspace.");
        } catch (Exception e) {
            return failure("Website creation failed: " + safeError(e));
        }
    }

    /** Verify a previously created page. Empty fileName means newest HTML draft. */
    public static Result test(File workspace, String fileName) {
        if (workspace == null) return failure("Workspace is missing.");
        try {
            File root = workspace.getCanonicalFile();
            if (!root.isDirectory()) return failure("Website workspace does not exist.");
            String selected = fileName == null ? "" : fileName.trim();
            if (selected.isEmpty()) selected = newestHtml(root);
            if (!selected.matches("(?i)^[a-z0-9][a-z0-9-]{0,60}\\.html$")) {
                return failure("Invalid website filename; only a workspace HTML name is allowed.");
            }
            File page = new File(root, selected).getCanonicalFile();
            if (!root.equals(page.getParentFile()) || !page.isFile()) {
                return failure("Website draft was not found inside the VISION workspace.");
            }
            long length = page.length();
            if (length <= 0 || length > MAX_HTML_BYTES) {
                return failure("Website file is empty or exceeds the size limit.");
            }
            byte[] raw;
            try (FileInputStream in = new FileInputStream(page);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    if (out.size() > MAX_HTML_BYTES) return failure("Website file exceeded the read limit.");
                }
                raw = out.toByteArray();
            }
            String html = new String(raw, StandardCharsets.UTF_8);
            String lower = html.toLowerCase(Locale.ROOT);
            List<String> checks = new ArrayList<>();
            add(checks, "HTML5 doctype", lower.startsWith("<!doctype html>"));
            add(checks, "Slovak/English document language", lower.matches("(?s).*<html\\s+lang=[\\\"'][a-z]{2}.*"));
            add(checks, "UTF-8 charset", lower.contains("charset=\"utf-8\""));
            add(checks, "Responsive viewport", lower.contains("name=\"viewport\""));
            add(checks, "Page title", hasNonEmptyTag(lower, "title"));
            add(checks, "Main heading", Pattern.compile("(?is)<h1\\b[^>]*>\\s*.+?</h1>").matcher(html).find());
            add(checks, "Document closes correctly", lower.contains("</body>") && lower.contains("</html>"));
            add(checks, "Responsive layout rule", lower.contains("@media"));
            add(checks, "Reduced-motion support", lower.contains("prefers-reduced-motion"));
            add(checks, "No active executable content", !containsAny(lower,
                    "<script", "<iframe", "<object", "<embed", "<form", "javascript:"));
            add(checks, "No inline event handlers", !Pattern.compile("(?i)\\son[a-z]+\\s*=").matcher(html).find());
            add(checks, "No remote asset dependency", !Pattern.compile("(?i)(src|href)\\s*=\\s*[\\\"']https?://").matcher(html).find());
            add(checks, "All in-page links resolve", anchorsResolve(html));
            int passed = 0;
            for (String check : checks) if (check.startsWith("PASS")) passed++;
            int failed = checks.size() - passed;
            return new Result(failed == 0, page.getName(), length,
                    checks, passed, failed,
                    (failed == 0 ? "All website checks passed." : "Website checks found issues.")
                            + " " + passed + "/" + checks.size() + " passed.");
        } catch (Exception e) {
            return failure("Website test failed: " + safeError(e));
        }
    }

    public static String report(Result result) {
        if (result == null) return "No test result.";
        StringBuilder out = new StringBuilder();
        out.append(result.message);
        if (!result.fileName.isEmpty()) out.append("\nFile: ").append(result.fileName);
        if (result.bytes > 0) out.append("\nSize: ").append(result.bytes).append(" bytes");
        for (String check : result.checks) out.append("\n").append(check);
        return out.toString();
    }

    private static boolean allowedType(String type) {
        if (type == null) return false;
        for (String option : SiteBuilder.TYPES) if (option.equalsIgnoreCase(type.trim())) return true;
        return false;
    }
    private static boolean allowedColor(String color) {
        if (color == null) return false;
        for (String[] option : SiteBuilder.COLORS) if (option[0].equalsIgnoreCase(color.trim())) return true;
        return false;
    }
    private static String newestHtml(File root) {
        File[] files = root.listFiles();
        File newest = null;
        if (files != null) for (File file : files) {
            if (!file.isFile() || !file.getName().matches("(?i)^[a-z0-9][a-z0-9-]{0,60}\\.html$")) continue;
            if (newest == null || file.lastModified() > newest.lastModified()) newest = file;
        }
        return newest == null ? "" : newest.getName();
    }
    private static boolean anchorsResolve(String html) {
        Matcher links = Pattern.compile("(?is)href\\s*=\\s*[\\\"']#([^\\\"']+)[\\\"']").matcher(html);
        Matcher ids = Pattern.compile("(?is)\\bid\\s*=\\s*[\\\"']([^\\\"']+)[\\\"']").matcher(html);
        java.util.Set<String> known = new java.util.HashSet<>();
        while (ids.find()) known.add(ids.group(1));
        while (links.find()) if (!known.contains(links.group(1))) return false;
        return true;
    }
    private static boolean hasNonEmptyTag(String html, String tag) {
        return Pattern.compile("(?is)<" + tag + "\\b[^>]*>\\s*.+?\\s*</" + tag + "\\s*>")
                .matcher(html).find();
    }
    private static boolean containsAny(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }
    private static void add(List<String> checks, String label, boolean ok) {
        checks.add((ok ? "PASS: " : "FAIL: ") + label);
    }
    private static Result failure(String message) {
        return new Result(false, "", 0, Collections.<String>emptyList(), 0, 1, message);
    }
    private static String clip(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }
    private static String slug(String value) {
        String folded = Normalizer.normalize(value == null ? "" : value,
                Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        String result = folded.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (result.isEmpty()) result = "vision-web";
        return result.length() > 60 ? result.substring(0, 60) : result;
    }
    private static String safeError(Exception e) {
        String name = e == null ? "Exception" : e.getClass().getSimpleName();
        String message = e == null || e.getMessage() == null ? "" : e.getMessage();
        message = message.replaceAll("[\\r\\n\\t]+", " ").trim();
        return name + (message.isEmpty() ? "" : ": " + clip(message, 160));
    }
}
