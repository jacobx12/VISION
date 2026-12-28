package sk.vision.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Eyes core (v2.6): pure logic, no Android imports, unit-testable.
 *  OCR/barcode/label result model, numbered screen elements merged
 *  from the accessibility tree + OCR lines, QR payload classification
 *  and the privacy gate for screen vision. Rules that never bend:
 *   - bank / payment / password apps are never screenshotted or OCR'd;
 *   - a screen with a password field is never screenshotted;
 *   - numbered elements never include password content;
 *   - clicking a numbered element always needs the user's confirmation
 *     (enforced by the caller / Pilot plan). */
public final class VisionCore {
    private VisionCore() {}

    // ---------------- result model ----------------
    public static final class OcrLine {
        public final String text;
        public final int left, top, right, bottom;
        public OcrLine(String text, int l, int t, int r, int b) {
            this.text = text == null ? "" : text.trim();
            left = l; top = t; right = r; bottom = b;
        }
        public int cx() { return (left + right) / 2; }
        public int cy() { return (top + bottom) / 2; }
    }

    public static final class BarcodeInfo {
        public final String format;   // QR_CODE, EAN_13, ...
        public final String value;
        public BarcodeInfo(String format, String value) {
            this.format = format == null ? "" : format;
            this.value = value == null ? "" : value.trim();
        }
    }

    public static final class LabelInfo {
        public final String text;
        public final float confidence; // 0..1
        public LabelInfo(String text, float confidence) {
            this.text = text == null ? "" : text.trim();
            this.confidence = confidence;
        }
    }

    /** One numbered, tappable thing on screen (tree node or OCR line). */
    public static final class Element {
        public int number;
        public final String label;
        public final int cx, cy;
        public final boolean clickable;
        public final boolean fromOcr;
        public Element(String label, int cx, int cy,
                       boolean clickable, boolean fromOcr) {
            this.label = label == null ? "" : label.trim();
            this.cx = cx; this.cy = cy;
            this.clickable = clickable; this.fromOcr = fromOcr;
        }
        public boolean sensitive() {
            return AppControl.isSensitiveTarget(label);
        }
    }

    // ---------------- privacy gate ----------------
    /** May Ultron screenshot/OCR this screen? Forbidden packages and
     *  password fields: never. FLAG_SECURE screens return a failed /
     *  blank screenshot from Android itself and are reported honestly
     *  by the caller. */
    public static boolean mayCapture(String pkg, AppControl.Node tree) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (AppControl.isForbiddenPackage(pkg)) return false;
        if (tree != null && AppControl.hasPasswordField(tree)) return false;
        return true;
    }

    public static String captureRefusal(String pkg, AppControl.Node tree,
                                        boolean en) {
        if (pkg != null && AppControl.isForbiddenPackage(pkg)) {
            return en
                ? "I never look at bank, payment or password apps. "
                  + "That screen stays private."
                : "Na bankové, platobné a heslové appky sa nikdy "
                  + "nepozerám. Tá obrazovka zostáva súkromná.";
        }
        if (tree != null && AppControl.hasPasswordField(tree)) {
            return en
                ? "There is a password field on this screen, so I will "
                  + "not screenshot or OCR it."
                : "Na tejto obrazovke je heslové pole, takže ju "
                  + "neodfotím ani neprečítam OCR.";
        }
        return en ? "I cannot capture this screen."
                  : "Túto obrazovku neviem zachytiť.";
    }

    // ---------------- numbered elements ----------------
    /** Merge clickable/labelled tree nodes with OCR lines into one
     *  numbered list. Tree nodes win; OCR lines that duplicate a tree
     *  label (folded) or sit on top of one are skipped, so WebView /
     *  game / map text that the tree misses still gets a number. */
    public static List<Element> numberedElements(AppControl.Node tree,
                                                 List<OcrLine> ocr,
                                                 int max) {
        List<Element> out = new ArrayList<>();
        if (tree != null) {
            for (AppControl.Node n : AppControl.flatten(tree, 300)) {
                if (out.size() >= max) break;
                if (n.password) continue;
                String label = n.label();
                if (label.isEmpty()) continue;
                int cx = (n.left + n.right) / 2;
                int cy = (n.top + n.bottom) / 2;
                if (cx <= 0 || cy <= 0) continue;
                if (hasLabel(out, label)) continue;
                out.add(new Element(AppControl.truncate(label, 70),
                        cx, cy, n.clickable, false));
            }
        }
        if (ocr != null) {
            for (OcrLine line : ocr) {
                if (out.size() >= max) break;
                if (line.text.isEmpty() || line.text.length() < 2) continue;
                if (hasLabel(out, line.text)) continue;
                if (nearExisting(out, line.cx(), line.cy())) continue;
                out.add(new Element(AppControl.truncate(line.text, 70),
                        line.cx(), line.cy(), true, true));
            }
        }
        for (int i = 0; i < out.size(); i++) out.get(i).number = i + 1;
        return out;
    }

    private static boolean hasLabel(List<Element> out, String label) {
        String f = Commands.fold(label);
        for (Element e : out) {
            if (Commands.fold(e.label).equals(f)) return true;
        }
        return false;
    }

    private static boolean nearExisting(List<Element> out, int x, int y) {
        for (Element e : out) {
            if (Math.abs(e.cx - x) < 24 && Math.abs(e.cy - y) < 24) {
                return true;
            }
        }
        return false;
    }

    public static String formatNumbered(List<Element> elements, boolean en) {
        if (elements == null || elements.isEmpty()) {
            return en ? "No numbered elements found."
                      : "Nenašiel som žiadne číslované prvky.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "Numbered elements (say \"click number N\"):"
                     : "Číslované prvky (povedz „klikni na číslo N“):");
        for (Element e : elements) {
            sb.append("\n").append(e.number).append(". ").append(e.label);
            if (e.fromOcr) sb.append(" (OCR)");
            if (e.sensitive()) sb.append(" ⚠");
        }
        return sb.toString();
    }

    /** Parse "klikni na číslo 3" / "click number 3" / "číslo 3". -1 none. */
    public static int parseClickNumber(String raw) {
        if (raw == null) return -1;
        String s = Commands.fold(raw);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?:cislo|number|prvok|element)\\s*(\\d{1,3})").matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); }
            catch (Exception ignored) { return -1; }
        }
        return -1;
    }

    // ---------------- QR / barcode ----------------
    /** What a scanned code is, so Ultron can offer the right action
     *  (open link only after Používateľ confirms — never auto-open). */
    public static String classifyCode(String value) {
        if (value == null) return "text";
        String v = value.trim();
        String low = v.toLowerCase(Locale.ROOT);
        if (low.startsWith("http://") || low.startsWith("https://")) {
            return "url";
        }
        if (low.startsWith("wifi:")) return "wifi";
        if (low.startsWith("mailto:") || low.contains("@")
                && low.matches(".*@[^@\\s]+\\.[^@\\s]+.*")) return "email";
        if (low.startsWith("tel:")) return "phone";
        if (low.startsWith("sms:") || low.startsWith("smsto:")) return "sms";
        if (low.startsWith("geo:")) return "geo";
        if (low.startsWith("begin:vcard")) return "contact";
        if (v.matches("\\d{8,14}")) return "product";
        return "text";
    }

    public static String describeCode(BarcodeInfo b, boolean en) {
        String kind = classifyCode(b.value);
        String what;
        switch (kind) {
            case "url": what = en ? "link" : "odkaz"; break;
            case "wifi": what = "Wi-Fi"; break;
            case "email": what = "e-mail"; break;
            case "phone": what = en ? "phone number" : "telefónne číslo"; break;
            case "sms": what = "SMS"; break;
            case "geo": what = en ? "location" : "poloha"; break;
            case "contact": what = en ? "contact card" : "vizitka"; break;
            case "product": what = en ? "product code" : "kód produktu"; break;
            default: what = en ? "text" : "text"; break;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(b.format.isEmpty() ? "QR" : b.format)
          .append(" (").append(what).append("): ")
          .append(AppControl.truncate(b.value, 300));
        if ("url".equals(kind)) {
            sb.append(en
                ? "\nI will not open it by myself — say \"open it\" "
                  + "and confirm if you trust it."
                : "\nSám ho neotvorím — povedz „otvor to“ a potvrď, "
                  + "ak mu veríš.");
        }
        if ("wifi".equals(kind)) {
            sb.append(en
                ? "\nWi-Fi credentials stay on screen only, "
                  + "I do not save them."
                : "\nWi-Fi údaje zostávajú len na obrazovke, "
                  + "neukladám ich.");
        }
        return sb.toString();
    }

    // ---------------- analysis formatting ----------------
    /** Human summary of one image analysis (camera / shared / screen).
     *  Sources are named honestly: OCR, codes, labels. */
    public static String formatAnalysis(List<OcrLine> ocr,
                                        List<BarcodeInfo> codes,
                                        List<LabelInfo> labels,
                                        boolean en) {
        StringBuilder sb = new StringBuilder();
        if (codes != null && !codes.isEmpty()) {
            sb.append(en ? "Codes:\n" : "Kódy:\n");
            for (BarcodeInfo b : codes) {
                sb.append("• ").append(describeCode(b, en)).append("\n");
            }
        }
        if (ocr != null && !ocr.isEmpty()) {
            sb.append(en ? "Text I can read (OCR):\n"
                         : "Text, ktorý prečítam (OCR):\n");
            int shown = 0;
            for (OcrLine l : ocr) {
                if (l.text.isEmpty()) continue;
                sb.append("• ").append(AppControl.truncate(l.text, 160))
                  .append("\n");
                if (++shown >= 30) break;
            }
            if (ocr.size() > shown) {
                sb.append(en ? "… and more lines.\n" : "… a ďalšie riadky.\n");
            }
        }
        if (labels != null && !labels.isEmpty()) {
            sb.append(en ? "It looks like: " : "Vyzerá to ako: ");
            int shown = 0;
            for (LabelInfo l : labels) {
                if (l.confidence < 0.5f) continue;
                if (shown > 0) sb.append(", ");
                sb.append(l.text).append(" (")
                  .append(Math.round(l.confidence * 100)).append(" %)");
                if (++shown >= 6) break;
            }
            if (shown == 0) {
                sb.append(en ? "nothing I can name confidently"
                             : "nič, čo by som vedel isto pomenovať");
            }
            sb.append("\n");
        }
        if (sb.length() == 0) {
            return en
                ? "I do not see readable text, codes or objects I can "
                  + "name. Try better light or get closer."
                : "Nevidím čitateľný text, kódy ani objekty, ktoré by "
                  + "som vedel pomenovať. Skús lepšie svetlo alebo bližšie.";
        }
        return sb.toString().trim();
    }

    /** Plain OCR text joined for translation / memory / AI context. */
    public static String ocrPlainText(List<OcrLine> ocr, int maxChars) {
        if (ocr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (OcrLine l : ocr) {
            if (l.text.isEmpty()) continue;
            if (sb.length() > 0) sb.append("\n");
            sb.append(l.text);
            if (sb.length() >= maxChars) break;
        }
        return AppControl.truncate(sb.toString(), maxChars);
    }

    /** One eyes-log line (what was looked at, never the content). */
    public static String logLine(String what, String detail) {
        String d = detail == null ? "" : detail.trim();
        return what + (d.isEmpty() ? "" : " · " + AppControl.truncate(d, 80));
    }
}
