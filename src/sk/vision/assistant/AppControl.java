package sk.vision.assistant;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** App control core (v2.3): pure logic, no Android imports, unit-testable.
 *  Screen tree model, step planner, allowlist and safety gates.
 *  Rules that never bend:
 *   - bank / payment / password-manager apps are always forbidden;
 *   - password fields are never read for content and never typed into;
 *   - send / pay / delete / install steps are "sensitive" and need
 *     the user's explicit confirmation before they run;
 *   - only allowlisted apps may be controlled (default: the user's own
 *     sk.vision.* apps; he adds others himself). */
public final class AppControl {
    private AppControl() {}

    // ---------------- screen tree model ----------------
    public static final class Node {
        public String text = "";
        public String desc = "";
        public String className = "";
        public String viewId = "";
        public boolean clickable, longClickable, editable, password,
                scrollable, checkable, checked, enabled = true;
        public int left, top, right, bottom;
        public final List<Node> children = new ArrayList<>();
        public Node parent;

        public String label() {
            String t = text == null ? "" : text.trim();
            if (!t.isEmpty()) return t;
            return desc == null ? "" : desc.trim();
        }
        public Node add(Node c) { c.parent = this; children.add(c); return c; }
    }

    /** Flatten visible labelled nodes (password content never included). */
    public static List<Node> flatten(Node root, int max) {
        List<Node> out = new ArrayList<>();
        flattenInto(root, out, max, 0);
        return out;
    }
    private static void flattenInto(Node n, List<Node> out, int max, int depth) {
        if (n == null || depth > 16 || out.size() >= max) return;
        if (!n.label().isEmpty() || n.editable) out.add(n);
        for (Node c : n.children) flattenInto(c, out, max, depth + 1);
    }

    /** Human summary of the screen for voice/chat. */
    public static String summarize(Node root, String pkg, boolean en) {
        if (root == null) return en ? "Screen is not readable right now."
                : "Obrazovku teraz neviem prečítať.";
        List<Node> nodes = flatten(root, 80);
        List<String> texts = new ArrayList<>();
        List<String> buttons = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        for (Node n : nodes) {
            String label = n.password
                    ? (en ? "password field (hidden)" : "heslové pole (skryté)")
                    : truncate(n.label(), 90);
            if (label.isEmpty()) continue;
            if (n.editable) { if (!fields.contains(label)) fields.add(label); }
            else if (n.clickable) { if (!buttons.contains(label)) buttons.add(label); }
            else if (!texts.contains(label)) texts.add(label);
        }
        if (texts.isEmpty() && buttons.isEmpty() && fields.isEmpty()) {
            return en ? "No readable text on screen (the app may protect it)."
                    : "Na obrazovke nie je čitateľný text (appka ho môže chrániť).";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "Screen (" : "Obrazovka (").append(pkg).append("):");
        appendGroup(sb, en ? "Texts" : "Texty", texts, 25);
        appendGroup(sb, en ? "Buttons" : "Tlačidlá", buttons, 25);
        appendGroup(sb, en ? "Fields" : "Polia", fields, 10);
        return truncate(sb.toString(), 2600);
    }
    private static void appendGroup(StringBuilder sb, String title,
                                    List<String> items, int max) {
        if (items.isEmpty()) return;
        sb.append("\n").append(title).append(":");
        for (int i = 0; i < Math.min(items.size(), max); i++) {
            sb.append("\n• ").append(items.get(i));
        }
        if (items.size() > max) sb.append("\n• … +").append(items.size() - max);
    }

    /** Best element matching wanted text (exact > starts > contains).
     *  Password nodes never match. Returns null when nothing fits. */
    public static Node find(Node root, String wanted) {
        if (root == null || wanted == null || wanted.trim().isEmpty()) return null;
        String w = Commands.fold(wanted);
        Node best = null;
        int bestScore = 0;
        for (Node n : flatten(root, 400)) {
            if (n.password) continue;
            String label = Commands.fold(n.label());
            if (label.isEmpty()) continue;
            int score = 0;
            if (label.equals(w)) score = 100;
            else if (label.startsWith(w)) score = 80;
            else if (label.contains(w)) score = 60;
            else if (w.contains(label) && label.length() >= 3) score = 40;
            if (score > 0 && n.clickable) score += 5;
            if (score > bestScore) { bestScore = score; best = n; }
        }
        return bestScore >= 40 ? best : null;
    }

    /** First editable, non-password field (optionally matching a hint). */
    public static Node findField(Node root, String hint) {
        if (root == null) return null;
        Node first = null;
        for (Node n : flatten(root, 400)) {
            if (!n.editable || n.password) continue;
            if (first == null) first = n;
            if (hint != null && !hint.trim().isEmpty()
                    && Commands.fold(n.label()).contains(Commands.fold(hint))) {
                return n;
            }
        }
        return first;
    }

    public static boolean hasPasswordField(Node root) {
        if (root == null) return false;
        for (Node n : flatten(root, 400)) if (n.password) return true;
        return false;
    }

    // ---------------- safety gates ----------------
    private static final String[] FORBIDDEN_PKG_PARTS = {
        "bank", "banka", "pay", "wallet", "penazenka", "password",
        "heslo", "keychain", "authenticator", "1password", "bitwarden",
        "lastpass", "keepass", "dashlane", "nordpass", "protonpass",
        "revolut", "wise", "paypal", "coinbase", "binance", "crypto",
        "tatrabanka", "slsp", "vub", "csob", "unicredit", "fio",
        "mbank", "365bank", "primabanka", "postovabanka", "otpbanka",
        "gpay", "samsungpay", "curve", "n26", "bunq"
    };

    /** Bank/payment/password apps: never controlled, no exceptions. */
    public static boolean isForbiddenPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        String p = pkg.toLowerCase(java.util.Locale.ROOT);
        if (p.startsWith("sk.vision.")) return false;
        for (String part : FORBIDDEN_PKG_PARTS) if (p.contains(part)) return true;
        return false;
    }

    /** May Ultron control this package? Default allowlist is the user's own
     *  apps; extra packages are ones Používateľ added himself (comma list).
     *  System settings are allowed (Wi-Fi example) but see sensitive
     *  step gates. Forbidden packages lose even if allowlisted. */
    public static boolean isAllowed(String pkg, String extraAllowlistCsv) {
        if (pkg == null || pkg.isEmpty()) return false;
        if (isForbiddenPackage(pkg)) return false;
        if (pkg.startsWith("sk.vision.")) return true;
        if ("com.android.settings".equals(pkg)
                || "com.miui.securitycenter".equals(pkg)) return true;
        if (extraAllowlistCsv != null) {
            for (String e : extraAllowlistCsv.split(",")) {
                if (e.trim().equals(pkg)) return true;
            }
        }
        return false;
    }

    private static final String[] SENSITIVE_WORDS = {
        "odoslat", "odosli", "poslat", "posli", "send", "zaplatit",
        "platba", "pay", "kupit", "buy", "objednat", "order", "vymazat",
        "zmazat", "odstranit", "delete", "remove", "instalovat",
        "install", "odinstalovat", "uninstall", "potvrdit platbu",
        "confirm payment", "prevod", "transfer", "prihlasit",
        "sign in", "log in", "login", "zaregistrovat", "povolit",
        "allow", "grant", "zdielat polohu", "share location"
    };

    /** A click/type step whose target looks like send/pay/delete/etc. */
    public static boolean isSensitiveTarget(String label) {
        if (label == null) return false;
        String f = Commands.fold(label);
        for (String w : SENSITIVE_WORDS) {
            if (f.equals(w) || f.startsWith(w + " ") || f.contains(" " + w)) {
                return true;
            }
        }
        return false;
    }

    // ---------------- steps & plans ----------------
    public enum StepType { OPEN_APP, CLICK, LONG_CLICK, TYPE, SCROLL,
                           BACK, HOME, RECENTS, WAIT, READ }

    public static final class Step {
        public final StepType type;
        public final String arg;    // app name / element text / typed text
        public final String arg2;   // field hint for TYPE, direction SCROLL
        public Step(StepType t, String a, String a2) {
            type = t; arg = a == null ? "" : a; arg2 = a2 == null ? "" : a2;
        }
        public boolean sensitive() {
            return (type == StepType.CLICK || type == StepType.LONG_CLICK)
                    && isSensitiveTarget(arg);
        }
        public String describe(boolean en) {
            switch (type) {
                case OPEN_APP: return (en ? "Open app: " : "Otvoriť appku: ") + arg;
                case CLICK: return (en ? "Click: " : "Kliknúť: ") + arg
                        + (sensitive() ? (en ? "  ⚠ needs confirmation"
                                              : "  ⚠ treba potvrdiť") : "");
                case LONG_CLICK: return (en ? "Long-press: " : "Podržať: ") + arg;
                case TYPE: return (en ? "Type: „" : "Napísať: „") + arg + "“"
                        + (arg2.isEmpty() ? "" : (en ? " into " : " do ") + arg2);
                case SCROLL: return (en ? "Scroll " : "Scrollovať ")
                        + (arg.isEmpty() ? "down" : arg);
                case BACK: return en ? "Back" : "Späť";
                case HOME: return en ? "Home screen" : "Domovská obrazovka";
                case RECENTS: return en ? "Recent apps" : "Nedávne appky";
                case WAIT: return (en ? "Wait " : "Počkať ") + arg + " s";
                case READ: return en ? "Read the screen" : "Prečítať obrazovku";
                default: return type.name();
            }
        }
    }

    public static final class Plan {
        public final String title;
        public final List<Step> steps = new ArrayList<>();
        public Plan(String title) { this.title = title; }
        public Plan add(StepType t, String a) { steps.add(new Step(t, a, "")); return this; }
        public Plan add(StepType t, String a, String a2) {
            steps.add(new Step(t, a, a2)); return this;
        }
        public boolean hasSensitive() {
            for (Step s : steps) if (s.sensitive()) return true;
            return false;
        }
        public String describe(boolean en) {
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Plan: " : "Plán: ").append(title);
            for (int i = 0; i < steps.size(); i++) {
                sb.append("\n").append(i + 1).append(". ")
                  .append(steps.get(i).describe(en));
            }
            return sb.toString();
        }
    }

    /** Parse an AI-proposed plan: steps separated by ';', each
     *  "open:YouTube", "click:Hľadať", "type:text", "type:text|field",
     *  "scroll:down", "back", "home", "recents", "wait:2", "read".
     *  Unknown or empty steps are dropped; max 12 steps. */
    public static Plan parsePlan(String title, String spec) {
        Plan plan = new Plan(title == null || title.isEmpty()
                ? "Úloha v appke" : title);
        if (spec == null) return plan;
        for (String raw : spec.split(";")) {
            if (plan.steps.size() >= 12) break;
            String s = raw.trim();
            if (s.isEmpty()) continue;
            int colon = s.indexOf(':');
            String verb = Commands.fold(colon >= 0 ? s.substring(0, colon) : s);
            String rest = colon >= 0 ? s.substring(colon + 1).trim() : "";
            switch (verb) {
                case "open": case "otvor":
                    if (!rest.isEmpty()) plan.add(StepType.OPEN_APP, rest); break;
                case "click": case "klikni":
                    if (!rest.isEmpty()) plan.add(StepType.CLICK, rest); break;
                case "long": case "longclick": case "podrz":
                    if (!rest.isEmpty()) plan.add(StepType.LONG_CLICK, rest); break;
                case "type": case "napis": {
                    String[] p = rest.split("\\|", 2);
                    if (!p[0].trim().isEmpty()) {
                        plan.add(StepType.TYPE, p[0].trim(),
                                p.length > 1 ? p[1].trim() : "");
                    }
                    break;
                }
                case "scroll": case "scrolluj":
                    plan.add(StepType.SCROLL,
                            rest.isEmpty() ? "down" : Commands.fold(rest)); break;
                case "back": case "spat": plan.add(StepType.BACK, ""); break;
                case "home": case "domov": plan.add(StepType.HOME, ""); break;
                case "recents": case "nedavne":
                    plan.add(StepType.RECENTS, ""); break;
                case "wait": case "pockaj":
                    plan.add(StepType.WAIT, rest.isEmpty() ? "2" : rest); break;
                case "read": case "precitaj": plan.add(StepType.READ, ""); break;
                default: break;
            }
        }
        return plan;
    }

    /** Built-in task templates from a spoken/typed command (SK/EN).
     *  Returns null when the command is not a known multi-step task. */
    public static Plan templatePlan(String raw) {
        if (raw == null) return null;
        String f = Commands.fold(raw);
        // "otvor youtube a vyhladaj X" / "open youtube and search X"
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^(?:otvor|open)\\s+youtube\\s+(?:a\\s+|and\\s+)?(?:vyhladaj|hladaj|search(?:\\s+for)?)\\s+(.+)$")
                .matcher(f);
        if (m.find()) {
            String q = originalTail(raw, m.group(1));
            return new Plan("YouTube: " + q)
                    .add(StepType.OPEN_APP, "youtube")
                    .add(StepType.WAIT, "2")
                    .add(StepType.CLICK, "Hľadať")
                    .add(StepType.WAIT, "1")
                    .add(StepType.TYPE, q)
                    .add(StepType.READ, "");
        }
        // "v hacker appke otvor stit" / "in hacker appka open stit"
        m = java.util.regex.Pattern.compile(
                "^(?:v|in)\\s+hacker appke?\\s+(?:otvor|open)\\s+(.+)$").matcher(f);
        if (m.find()) {
            String what = m.group(1).trim();
            return new Plan("Hacker Appka: " + what)
                    .add(StepType.OPEN_APP, "hacker appka")
                    .add(StepType.WAIT, "2")
                    .add(StepType.CLICK, capitalize(what))
                    .add(StepType.READ, "");
        }
        // "otvor nastavenia wifi" / "open wifi settings"
        if (f.contains("nastavenia wifi") || f.contains("wifi nastavenia")
                || f.contains("wifi settings") || f.contains("settings wifi")) {
            return new Plan("Nastavenia Wi-Fi")
                    .add(StepType.OPEN_APP, "nastavenia telefonu")
                    .add(StepType.WAIT, "2")
                    .add(StepType.CLICK, "Wi-Fi")
                    .add(StepType.READ, "");
        }
        // "napis poznamku do ... : text" handled as single type step elsewhere
        return null;
    }

    private static String originalTail(String raw, String foldedTail) {
        // Best effort: last words of the original matching tail length.
        String[] words = raw.trim().split("\\s+");
        int n = foldedTail.trim().split("\\s+").length;
        if (words.length <= n) return raw.trim();
        return String.join(" ",
                Arrays.copyOfRange(words, words.length - n, words.length));
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
