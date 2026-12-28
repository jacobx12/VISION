package sk.vision.assistant;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Batch update 3.4 logic: pure Java (no Android, no org.json), Java 8
 * compatible, unit-testable on a desktop JVM. Every feature follows a
 * Jarvis/Ultron pattern:
 *  - Project Prometheus self-evolution, safely: repeated tasks become
 *    a proposed tool/macro that Používateľ approves or rejects; a sandbox
 *    simulates the steps and validates them against an allowlist;
 *    the result is stored as a data-only plugin package (the existing
 *    UltronPlugin macro format). No generated code ever runs.
 *  - Predictive Chronos: usage patterns (session times/lengths,
 *    gaming), fatigue break suggestion, gaming/render overdrive
 *    suggestions (brightness, DND, battery) and deadline-risk
 *    prediction from calendar/tasks. Suggestions only, nothing runs
 *    by itself.
 *  - Hacker Appka / Stit / CS2 integration data (modules, own apps,
 *    honest status text) and paid-call (Twilio) preparation helpers:
 *    validation, TwiML, form body, response parsing, cost warning.
 *    Without the user's own Twilio account/token nothing can call.
 *
 * All methods are null-tolerant: null inputs behave like empty ones
 * unless documented otherwise.
 */
public final class Batch34 {
    private Batch34() {}

    public static String fold(String s) { return Batch33.fold(s); }

    private static String trim(String s) { return s == null ? "" : s.trim(); }

    private static boolean has(String folded, String... keys) {
        for (String k : keys) if (folded.contains(k)) return true;
        return false;
    }

    // ================================================================
    // 1. Project Prometheus — safe self-evolution (Jarvis pattern:
    //    the assistant proposes new tools from repeated work; here
    //    the proposal is data only, sandbox-tested, Používateľ approves)
    // ================================================================

    public static final class Proposal {
        public final String id, name, source, reason;
        public final List<String> steps;
        public final int count;
        public Proposal(String name, String source, String reason,
                        List<String> steps, int count) {
            this.name = trim(name);
            this.source = trim(source);
            this.reason = trim(reason);
            this.steps = steps == null
                    ? new ArrayList<String>()
                    : new ArrayList<String>(steps);
            this.count = count;
            this.id = slug(this.source + "-" + this.name + "-"
                    + String.join(";", this.steps));
        }
        public boolean hasSensitive() {
            for (String s : steps) if (isSensitiveStep(s)) return true;
            return false;
        }
        public String describe(boolean en) {
            StringBuilder sb = new StringBuilder();
            sb.append(name).append("  (").append(source)
              .append(", ").append(count).append("×)\n");
            if (!reason.isEmpty()) sb.append(reason).append('\n');
            for (int i = 0; i < steps.size(); i++) {
                sb.append(i + 1).append(". ").append(steps.get(i));
                if (isSensitiveStep(steps.get(i))) {
                    sb.append(en ? "  ⚠ sensitive — confirmation"
                                 : "  ⚠ citlivé — potvrdenie");
                }
                sb.append('\n');
            }
            return sb.toString().trim();
        }
    }

    static String slug(String s) {
        String f = fold(s).replaceAll("[^a-z0-9]+", "-");
        f = f.replaceAll("^-+|-+$", "");
        if (f.length() > 80) f = f.substring(0, 80);
        return f.isEmpty() ? "prometheus" : f;
    }

    /** Steps that change the outside world / send / pay / control an
     *  app. They may be proposed and sandbox-simulated, but running
     *  them always needs the user's confirmation. */
    public static boolean isSensitiveStep(String step) {
        String f = fold(step);
        return has(f, "odosli", "odoslat", "posli spravu", "send ",
                "zavolaj", "call ", "twilio", "sms", "zaplat", "pay ",
                "kup ", "buy ", "objednaj", "vymaz", "zmaz", "delete",
                "instaluj", "install", "klikni", "click:", "pilot plan",
                "ovladaj", "napis do", "type:", "stream start",
                "obs_stream", "mcp_call", "gmail_send", "telegram_send");
    }

    private static final String[] FORBIDDEN_STEP_PARTS = {
        "_enc", "api_key", "api key", "token", "heslo", "password",
        "pin_hash", "javascript", "dexclassloader", ".apk", ".dex",
        "shell", "su -", "rm -", "chmod", "eval(", "exec(",
        "classloader", "reflection", "http://", "https://"
    };

    /** Code/secret-bearing steps are forbidden by construction: a
     *  Prometheus tool is a list of plain Ultron commands, never code. */
    public static boolean isForbiddenStep(String step) {
        String f = fold(step);
        if (f.isEmpty() || f.length() > 220) return true;
        for (String p : FORBIDDEN_STEP_PARTS) if (f.contains(p)) return true;
        return false;
    }

    private static final String[] ALLOWED_STEP_PREFIXES = {
        "briefing", "pocasie", "weather", "spravy", "news",
        "dve spravy", "two messages", "otvor ", "open ",
        "cena cs2", "cs2 cena", "cs2 price", "chronos", "prometheus",
        "hacker ", "stit ", "stav stitu", "cs2 pumpy", "pumpy",
        "protokol ", "macro ", "pilot plan:", "zapamataj", "remember",
        "pripomen", "remind", "kalendar", "calendar", "moje maily",
        "my emails", "google ulohy", "discord", "obs stav",
        "obs status", "sentry", "telemetria", "bateria", "battery",
        "kolko je hodin", "what time", "scena ", "scene ",
        "rezim ", "mode ", "jas ", "brightness", "nerusit", "dnd",
        "hlasitost", "volume", "baterka", "flashlight",
        "hladaj v pamati", "search memory", "moje notifikacie",
        "my notifications", "youtube", "hladaj na youtube",
        "search youtube", "wikipedia", "krypto", "crypto",
        "kurz", "prevod jednotiek", "vypocitaj", "calculate"
    };

    /** Allowlist: only known Ultron command shapes may become a tool. */
    public static boolean isAllowedStep(String step) {
        if (isForbiddenStep(step)) return false;
        String f = fold(step).trim();
        for (String p : ALLOWED_STEP_PREFIXES) {
            // prefixes ending in a space need an argument ("open X",
            // never bare "open")
            if (p.endsWith(" ") ? f.startsWith(p)
                    : (f.equals(p) || f.startsWith(p))) return true;
        }
        return false;
    }

    public static final class Sandbox {
        public final boolean pass;
        public final List<String> lines;
        public final int sensitive;
        Sandbox(boolean pass, List<String> lines, int sensitive) {
            this.pass = pass; this.lines = lines;
            this.sensitive = sensitive;
        }
        public String describe(boolean en) {
            StringBuilder sb = new StringBuilder(en
                    ? "Sandbox test (simulation only, nothing ran, "
                      + "no code):\n"
                    : "Sandbox test (len simulácia, nič nebežalo, "
                      + "žiadny kód):\n");
            for (String l : lines) sb.append(l).append('\n');
            sb.append(pass
                    ? (en ? "Verdict: PASS — can be approved."
                          : "Verdikt: PREŠIEL — dá sa schváliť.")
                    : (en ? "Verdict: BLOCKED — cannot be approved."
                          : "Verdikt: BLOKOVANÝ — nedá sa schváliť."));
            if (sensitive > 0) {
                sb.append(en
                        ? " Sensitive steps: " + sensitive
                          + " (confirmation at run time)."
                        : " Citlivé kroky: " + sensitive
                          + " (potvrdenie pri spustení).");
            }
            return sb.toString().trim();
        }
    }

    /** Simulate a proposal without executing anything: validate the
     *  name and every step against the allowlist, flag sensitive
     *  steps, reject code/secrets/unknown commands. */
    public static Sandbox sandbox(Proposal p, boolean en) {
        List<String> lines = new ArrayList<String>();
        int sensitive = 0;
        boolean pass = true;
        if (p == null) {
            lines.add(en ? "✗ No proposal." : "✗ Žiadny návrh.");
            return new Sandbox(false, lines, 0);
        }
        if (p.name.isEmpty() || p.name.length() > 80) {
            pass = false;
            lines.add(en ? "✗ Bad tool name." : "✗ Zlý názov nástroja.");
        }
        if (p.steps.isEmpty() || p.steps.size() > 12) {
            pass = false;
            lines.add(en ? "✗ Steps must be 1–12."
                         : "✗ Krokov musí byť 1–12.");
        }
        for (int i = 0; i < p.steps.size(); i++) {
            String step = p.steps.get(i);
            if (isForbiddenStep(step)) {
                pass = false;
                lines.add("✗ " + (i + 1) + ". " + step + (en
                        ? " — forbidden (code/secret/too long)"
                        : " — zakázané (kód/tajomstvo/príliš dlhé)"));
            } else if (!isAllowedStep(step)) {
                pass = false;
                lines.add("✗ " + (i + 1) + ". " + step + (en
                        ? " — not on the command allowlist"
                        : " — nie je na allowliste príkazov"));
            } else if (isSensitiveStep(step)) {
                sensitive++;
                lines.add("⚠ " + (i + 1) + ". " + step + (en
                        ? " — simulated OK, sensitive: Používateľ confirms"
                          + " before it ever runs"
                        : " — simulácia OK, citlivé: Používateľ potvrdí,"
                          + " kým sa vôbec spustí"));
            } else {
                lines.add("✓ " + (i + 1) + ". " + step + (en
                        ? " — simulated OK"
                        : " — simulácia OK"));
            }
        }
        return new Sandbox(pass, lines, sensitive);
    }

    /** Map a learn_log action/tool name to a plain Ultron command,
     *  or "" when it cannot become a safe step. */
    static String commandForAction(String scope, String action) {
        String a = trim(action);
        String f = fold(a);
        Map<String, String> known = new HashMap<String, String>();
        known.put("weather", "pocasie");
        known.put("news", "spravy");
        known.put("briefing", "briefing");
        known.put("discord_digest", "discord digest");
        known.put("obs_status", "obs stav");
        known.put("memory_search", "hladaj v pamati");
        known.put("sentry", "sentry");
        known.put("battery", "bateria");
        known.put("cs2_price", "cena cs2");
        if (known.containsKey(f)) return known.get(f);
        if (isAllowedStep(a)) return a;
        if (trim(scope).startsWith("sk.vision.")) {
            return "otvor " + trim(scope);
        }
        return "";
    }

    private static List<String> jsonStrings(String json, String key) {
        List<String> out = new ArrayList<String>();
        if (json == null) return out;
        Matcher m = Pattern.compile("\"" + Pattern.quote(key)
                + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        while (m.find()) {
            out.add(m.group(1).replace("\\\"", "\"")
                    .replace("\\\\", "\\").replace("\\/", "/"));
        }
        return out;
    }

    /**
     * Proposals from real repeated work:
     *  - learn_log (scope|action|ok|detail, newest first): the same
     *    successful action 3+ times, and the same successful pair of
     *    consecutive actions 2+ times;
     *  - pilot_apps (pkg|ok|fail|lastTitle|path|buttons|title=count):
     *    the same app task succeeded 3+ times;
     *  - custom_routines JSON: the same routine command in 2+ routines.
     * Rejected ids and existing macro names (from macrosJson and/or
     * existingNamesCsv) are excluded. Sorted by count, max 8.
     */
    public static List<Proposal> prometheusProposals(String learnLog,
            String pilotApps, String routinesJson, String macrosJson,
            String rejectedIdsCsv, String existingNamesCsv, boolean en) {
        Set<String> rejected = new HashSet<String>();
        if (rejectedIdsCsv != null) {
            for (String s : rejectedIdsCsv.split("[,\\n]")) {
                if (!s.trim().isEmpty()) rejected.add(s.trim());
            }
        }
        Set<String> existing = new HashSet<String>();
        for (String n : jsonStrings(macrosJson, "name")) {
            existing.add(fold(n).trim());
        }
        if (existingNamesCsv != null) {
            for (String s : existingNamesCsv.split("[,\\n]")) {
                if (!s.trim().isEmpty()) existing.add(fold(s).trim());
            }
        }
        List<Proposal> out = new ArrayList<Proposal>();

        // --- learn_log singles + pairs ---
        List<String[]> okNewest = new ArrayList<String[]>();
        Map<String, Integer> singleCount =
                new LinkedHashMap<String, Integer>();
        Map<String, String> singleScope = new HashMap<String, String>();
        if (learnLog != null) {
            for (String line : learnLog.split("\\n")) {
                String[] p = line.split("\\|", 4);
                if (p.length < 3 || !"ok".equals(p[2].trim())) continue;
                String cmd = commandForAction(p[0], p[1]);
                if (cmd.isEmpty()) continue;
                okNewest.add(new String[]{p[0].trim(), cmd});
                Integer n = singleCount.get(cmd);
                singleCount.put(cmd, n == null ? 1 : n + 1);
                singleScope.put(cmd, p[0].trim());
            }
        }
        for (Map.Entry<String, Integer> e : singleCount.entrySet()) {
            if (e.getValue() < 3) continue;
            String name = "Prometheus: " + e.getKey();
            out.add(new Proposal(name, "learn_log",
                    en ? "You ran „" + e.getKey() + "“ successfully "
                         + e.getValue() + " times ("
                         + singleScope.get(e.getKey()) + ")."
                       : "„" + e.getKey() + "“ vyšlo úspešne "
                         + e.getValue() + "× ("
                         + singleScope.get(e.getKey()) + ").",
                    Arrays.asList(e.getKey()), e.getValue()));
        }
        Map<String, Integer> pairCount =
                new LinkedHashMap<String, Integer>();
        // chronological = reverse of newest-first
        for (int i = okNewest.size() - 1; i > 0; i--) {
            String first = okNewest.get(i)[1];
            String second = okNewest.get(i - 1)[1];
            if (first.equals(second)) continue;
            String key = first + "\n" + second;
            Integer n = pairCount.get(key);
            pairCount.put(key, n == null ? 1 : n + 1);
        }
        for (Map.Entry<String, Integer> e : pairCount.entrySet()) {
            if (e.getValue() < 2) continue;
            String[] two = e.getKey().split("\\n", 2);
            out.add(new Proposal(
                    "Prometheus: " + two[0] + " + " + two[1],
                    "learn_log",
                    en ? "This pair ran back-to-back " + e.getValue()
                         + " times."
                       : "Táto dvojica bežala po sebe " + e.getValue()
                         + "×.",
                    Arrays.asList(two[0], two[1]), e.getValue()));
        }

        // --- pilot_apps repeated app tasks ---
        if (pilotApps != null) {
            for (String line : pilotApps.split("\\n")) {
                String[] p = line.split("\\|", -1);
                if (p.length < 7 || p[0].trim().isEmpty()) continue;
                String pkg = p[0].trim();
                for (String t : p[6].split(",")) {
                    int eq = t.lastIndexOf('=');
                    if (eq <= 0) continue;
                    int n;
                    try {
                        n = Integer.parseInt(t.substring(eq + 1).trim());
                    } catch (Exception ex) { continue; }
                    if (n < 3) continue;
                    String title = t.substring(0, eq).trim();
                    out.add(new Proposal("Prometheus: " + title,
                            "pilot_apps",
                            en ? "Task „" + title + "“ succeeded " + n
                                 + " times in " + pkg + "."
                               : "Úloha „" + title + "“ vyšla " + n
                                 + "× v " + pkg + ".",
                            Arrays.asList("pilot plan: open:" + pkg
                                    + "; read"),
                            n));
                }
            }
        }

        // --- routines: same command in several routines ---
        Map<String, Integer> routineCount =
                new LinkedHashMap<String, Integer>();
        for (String cmd : jsonStrings(routinesJson, "command")) {
            String c = cmd.trim();
            if (c.isEmpty() || !isAllowedStep(c)) continue;
            Integer n = routineCount.get(c);
            routineCount.put(c, n == null ? 1 : n + 1);
        }
        for (Map.Entry<String, Integer> e : routineCount.entrySet()) {
            if (e.getValue() < 2) continue;
            out.add(new Proposal("Prometheus: " + e.getKey(), "routines",
                    en ? "Command is in " + e.getValue() + " routines."
                       : "Príkaz je v " + e.getValue() + " rutinách.",
                    Arrays.asList(e.getKey()), e.getValue()));
        }

        List<Proposal> kept = new ArrayList<Proposal>();
        Set<String> seenIds = new HashSet<String>();
        for (Proposal p : out) {
            if (rejected.contains(p.id)) continue;
            if (existing.contains(fold(p.name).trim())) continue;
            if (!seenIds.add(p.id)) continue;
            if (!sandbox(p, en).pass) continue;
            kept.add(p);
        }
        Collections.sort(kept, new Comparator<Proposal>() {
            @Override public int compare(Proposal a, Proposal b) {
                return Integer.compare(b.count, a.count);
            }
        });
        return kept.size() <= 8 ? kept
                : new ArrayList<Proposal>(kept.subList(0, 8));
    }

    private static String jsonEsc(String s) {
        return trim(s).replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r");
    }

    /** Existing plugin-package format (Power.exportPackage): data
     *  only — one macro with plain command steps, no code, no secrets. */
    public static String pluginPackageJson(Proposal p) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"app\": \"UltronPlugin\",\n  \"version\": 1,\n");
        sb.append("  \"source\": \"prometheus\",\n  \"macros\": [{\n");
        sb.append("    \"name\": \"").append(jsonEsc(p == null ? ""
                : p.name)).append("\",\n    \"steps\": [");
        if (p != null) {
            for (int i = 0; i < p.steps.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append('"').append(jsonEsc(p.steps.get(i)))
                  .append('"');
            }
        }
        sb.append("]\n  }],\n  \"custom_routines\": [],\n");
        sb.append("  \"topic_watches\": []\n}");
        return sb.toString();
    }

    // ================================================================
    // 2. Predictive Chronos (Jarvis pattern: anticipates fatigue,
    //    gaming load and deadline risk — suggestions only)
    // ================================================================

    /** One recorded session line: startMs|durationMin|mode. */
    public static String recordSession(String log, long startMs,
                                       long durationMin, String mode) {
        if (startMs <= 0 || durationMin < 1) {
            return log == null ? "" : log;
        }
        String line = startMs + "|" + Math.min(durationMin, 720) + "|"
                + trim(mode).replace("|", "/").replace("\n", " ");
        String next = (log == null || log.trim().isEmpty())
                ? line : line + "\n" + log.trim();
        String[] lines = next.split("\\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, 120); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    public static final class ChronosStats {
        public int sessions, gamingSessions, lateSessions, longSessions;
        public int avgMin, maxMin, peakHour = -1, gamingSharePct;
    }

    /** hourOfStart is supplied by the caller via a parallel parse:
     *  sessionsCsv lines startMs|durationMin|mode; the peak hour is
     *  computed in UTC here only as a stable bucket — the UI passes
     *  already-localised hour lines "hour|durationMin|mode" when it
     *  wants local time (see chronosStatsHours). */
    public static ChronosStats chronosStats(String sessionsCsv) {
        ChronosStats st = new ChronosStats();
        if (sessionsCsv == null) return st;
        long total = 0;
        int[] hours = new int[24];
        for (String line : sessionsCsv.split("\\n")) {
            String[] p = line.split("\\|", -1);
            if (p.length < 3) continue;
            long first, dur;
            try {
                first = Long.parseLong(p[0].trim());
                dur = Long.parseLong(p[1].trim());
            } catch (Exception e) { continue; }
            if (dur < 0 || dur > 1440) continue;
            int hour;
            if (first >= 0 && first < 24) {
                hour = (int) first; // local hour line from the UI
            } else {
                hour = (int) ((first / 3600000L) % 24);
            }
            st.sessions++;
            total += dur;
            st.maxMin = Math.max(st.maxMin, (int) dur);
            if (dur >= 90) st.longSessions++;
            if (hour >= 23 || hour < 5) st.lateSessions++;
            hours[hour]++;
            if ("gaming".equals(fold(p[2]).trim())) st.gamingSessions++;
        }
        if (st.sessions > 0) {
            st.avgMin = (int) (total / st.sessions);
            st.gamingSharePct = st.gamingSessions * 100 / st.sessions;
            int best = 0;
            for (int h = 0; h < 24; h++) {
                if (hours[h] > best) { best = hours[h]; st.peakHour = h; }
            }
        }
        return st;
    }

    public static final class Suggestion {
        public final String kind, title, body, action;
        public Suggestion(String kind, String title, String body,
                          String action) {
            this.kind = kind; this.title = title; this.body = body;
            this.action = action;
        }
        public String describe() {
            return "• " + title + " — " + body;
        }
    }

    /** Deadline risk 0..3 (none/low/medium/high) for one deadline. */
    public static int deadlineRisk(long nowMs, long deadlineMs,
                                   int openTasks) {
        if (deadlineMs < nowMs) return 3;
        long mins = (deadlineMs - nowMs) / 60000L;
        if (mins <= 120) return openTasks >= 3 ? 3 : 2;
        if (mins <= 24 * 60) return openTasks >= 5 ? 2 : 1;
        if (mins <= 72 * 60 && openTasks >= 8) return 1;
        return 0;
    }

    /**
     * Predictive suggestions. sessionsCsv: local-hour lines
     * hour|durationMin|mode (UI converts), deadlinesCsv lines
     * title|epochMs. Nothing here executes: each suggestion carries
     * an action code the UI only applies after Používateľ taps it.
     */
    public static List<Suggestion> chronosPredict(String sessionsCsv,
            long nowMs, int currentSessionMin, String mode, int hour,
            int batteryPct, boolean charging, String deadlinesCsv,
            int openTasks, boolean en) {
        List<Suggestion> out = new ArrayList<Suggestion>();
        ChronosStats st = chronosStats(sessionsCsv);
        String m = fold(mode).trim();
        boolean gaming = "gaming".equals(m);
        boolean render = gaming || "vyskum".equals(m)
                || "research".equals(m);

        // fatigue / break
        if (currentSessionMin >= 90
                || (currentSessionMin >= 60 && (hour >= 22 || hour < 5))
                || (st.avgMin >= 75 && currentSessionMin >= 75)) {
            out.add(new Suggestion("break",
                    en ? "Fatigue: break suggested"
                       : "Únava: návrh prestávky",
                    en ? "Session " + currentSessionMin + " min"
                         + (st.avgMin > 0
                            ? " (your average is " + st.avgMin + " min)"
                            : "")
                         + ". Water, window, 5 minutes away — accuracy"
                         + " drops when tired."
                       : "Relácia " + currentSessionMin + " min"
                         + (st.avgMin > 0
                            ? " (tvoj priemer je " + st.avgMin + " min)"
                            : "")
                         + ". Voda, okno, 5 minút preč — únava znižuje"
                         + " presnosť.",
                    "break_reminder"));
        } else if (st.lateSessions >= 3 && (hour >= 23 || hour < 5)) {
            out.add(new Suggestion("late",
                    en ? "Late-night pattern"
                       : "Nočný vzorec používania",
                    en ? st.lateSessions + " late sessions recorded."
                         + " Suggest winding down (Chill scene, lower"
                         + " brightness)?"
                       : "Zaznamenaných " + st.lateSessions
                         + " nočných relácií. Navrhujem stíšenie"
                         + " (Chill scéna, nižší jas)?",
                    "chill"));
        }

        // gaming / render overdrive
        if (render && batteryPct >= 0 && batteryPct < 30 && !charging) {
            out.add(new Suggestion("overdrive_battery",
                    en ? "Gaming/render overdrive: battery"
                       : "Gaming/render overdrive: batéria",
                    en ? "Battery " + batteryPct + "% in " + m
                         + " mode. Charger, or lower brightness + DND"
                         + " to stretch the session?"
                       : "Batéria " + batteryPct + " % v režime " + m
                         + ". Nabíjačka, alebo nižší jas + Nerušiť,"
                         + " aby relácia vydržala?",
                    "brightness_low"));
        }
        if (gaming && currentSessionMin >= 45) {
            out.add(new Suggestion("overdrive_dnd",
                    en ? "Gaming overdrive: focus"
                       : "Gaming overdrive: sústredenie",
                    en ? "Gaming for " + currentSessionMin
                         + " min. DND + brightness up for the game,"
                         + " or a break first?"
                       : "Gaming už " + currentSessionMin
                         + " min. Nerušiť + jas hore na hru, alebo"
                         + " najprv prestávka?",
                    "dnd"));
        }

        // deadline risk prediction
        List<String[]> deadlines = new ArrayList<String[]>();
        if (deadlinesCsv != null) {
            for (String line : deadlinesCsv.split("\\n")) {
                int i = line.lastIndexOf('|');
                if (i <= 0) continue;
                deadlines.add(new String[]{line.substring(0, i).trim(),
                        line.substring(i + 1).trim()});
            }
        }
        int shown = 0;
        for (String[] d : deadlines) {
            long at;
            try { at = Long.parseLong(d[1]); }
            catch (Exception e) { continue; }
            int risk = deadlineRisk(nowMs, at, openTasks);
            if (risk < 2 || shown >= 3) continue;
            shown++;
            long mins = (at - nowMs) / 60000L;
            String when = mins < 0
                    ? (en ? "overdue by " + (-mins) + " min"
                          : "po termíne o " + (-mins) + " min")
                    : (en ? "in " + mins + " min"
                          : "o " + mins + " min");
            out.add(new Suggestion("deadline",
                    (risk >= 3
                        ? (en ? "Deadline risk HIGH: "
                              : "Riziko termínu VYSOKÉ: ")
                        : (en ? "Deadline risk: "
                              : "Riziko termínu: ")) + d[0],
                    en ? "Due " + when + ", " + openTasks
                         + " open tasks. Start it now or move it?"
                       : "Termín " + when + ", otvorených úloh: "
                         + openTasks + ". Začať teraz, alebo presunúť?",
                    "plan_deadline"));
        }
        // clustered deadlines: two within an hour of each other
        List<Long> times = new ArrayList<Long>();
        for (String[] d : deadlines) {
            try { times.add(Long.parseLong(d[1])); }
            catch (Exception ignored) {}
        }
        Collections.sort(times);
        for (int i = 1; i < times.size(); i++) {
            if (times.get(i) - times.get(i - 1) <= 3600000L
                    && times.get(i) > nowMs) {
                out.add(new Suggestion("cluster",
                        en ? "Deadlines are clustered"
                           : "Termíny sú nahustené",
                        en ? "Two deadlines within an hour — plan the"
                             + " order now, one will slip otherwise."
                           : "Dva termíny do hodiny od seba — naplánuj"
                             + " poradie teraz, inak jeden skĺzne.",
                        "plan_deadline"));
                break;
            }
        }

        // usage pattern (info, only with real data)
        if (st.sessions >= 5 && st.peakHour >= 0) {
            out.add(new Suggestion("pattern",
                    en ? "Your usage pattern" : "Tvoj vzorec používania",
                    en ? st.sessions + " sessions, average "
                         + st.avgMin + " min, peak around "
                         + st.peakHour + ":00, gaming "
                         + st.gamingSharePct + "%."
                       : st.sessions + " relácií, priemer " + st.avgMin
                         + " min, špička okolo " + st.peakHour
                         + ":00, gaming " + st.gamingSharePct + " %.",
                    ""));
        }
        return out;
    }

    public static String chronosSummary(String sessionsCsv,
            List<Suggestion> suggestions, boolean en) {
        ChronosStats st = chronosStats(sessionsCsv);
        StringBuilder sb = new StringBuilder(en
                ? "Predictive Chronos (suggestions only, nothing runs"
                  + " by itself):\n"
                : "Prediktívny Chronos (len návrhy, nič sa nespustí"
                  + " samo):\n");
        if (st.sessions == 0) {
            sb.append(en
                    ? "No recorded sessions yet — patterns appear as"
                      + " you use VISION.\n"
                    : "Zatiaľ žiadne zaznamenané relácie — vzorce"
                      + " sa objavia, ako VISION používaš.\n");
        }
        if (suggestions == null || suggestions.isEmpty()) {
            sb.append(en ? "No risk predicted right now."
                         : "Práve teraz žiadne predpovedané riziko.");
        } else {
            for (Suggestion s : suggestions) {
                sb.append(s.describe()).append('\n');
            }
        }
        return sb.toString().trim();
    }

    // ================================================================
    // 4. Hacker Appka / Stit / CS2 integration (Jarvis pattern:
    //    the assistant drives the user's own ecosystem via intents)
    // ================================================================

    public static final String HACKER_PKG = "sk.vision.hackerappka";
    public static final String STIT_PKG = "sk.vision.stitsk";
    public static final String CS2_PKG = "sk.vision.cs2tracker";

    /** the user's own apps (sk.vision.*): {label, package}. */
    public static final String[][] OWN_APPS = {
        {"Hacker Appka", HACKER_PKG},
        {"Štít SK", STIT_PKG},
        {"CS2 Skin Tracker", CS2_PKG},
        {"Domácnosť", "sk.vision.tvovladac"},
        {"PokéScan SK", "sk.vision.pokescan"},
        {"Fiat Diagnostika", "sk.vision.fiatdiagnostika"},
        {"Leak Radar SK", "sk.vision.leakradar"},
        {"Kyber Radar SK", "sk.vision.kyberradar"},
        {"Slovenské Recepty", "sk.vision.slovenskerecepty"},
        {"Hlasový Prekladač", "sk.vision.hlasovyprekladac"},
    };

    /** Hacker Appka modules in the user's menu order:
     *  {key, label, pilot click label}. */
    public static final String[][] HACKER_MODULES = {
        {"pocasie", "Počasie", "Počasie"},
        {"spravy", "Správy", "Správy"},
        {"gmail", "Gmail", "Gmail"},
        {"kalendar", "Kalendár", "Kalendár"},
        {"twitch", "Twitch", "Twitch"},
        {"kick", "Kick", "Kick"},
        {"youtube", "YouTube", "YouTube"},
        {"stit", "Štít SK", "Štít"},
        {"cs2", "CS2 Skin Tracker", "CS2"},
        {"domacnost", "Domácnosť", "Domácnosť"},
        {"pokescan", "PokéScan SK", "PokéScan"},
        {"fiat", "Fiat Diagnostika", "Fiat"},
        {"leakradar", "Leak Radar SK", "Leak Radar"},
        {"kyberradar", "Kyber Radar SK", "Kyber Radar"},
        {"recepty", "Slovenské Recepty", "Recepty"},
        {"prekladac", "Hlasový Prekladač", "Prekladač"},
    };

    public static String[] hackerModule(String keyOrLabel) {
        String f = fold(keyOrLabel).trim();
        for (String[] mod : HACKER_MODULES) {
            if (mod[0].equals(f) || fold(mod[1]).equals(f)
                    || fold(mod[2]).equals(f)) {
                return mod;
            }
        }
        return null;
    }

    /** Honest Stit status: there is no public status API/intent, so
     *  this only reports what Android actually shows — installed,
     *  a VPN transport is active (Stit or another VPN), and any
     *  captured Stit/Hacker notification. Never invents a verdict. */
    public static String stitStatusText(boolean hackerInstalled,
            boolean stitInstalled, boolean vpnActive,
            String lastStitNotification, boolean en) {
        StringBuilder sb = new StringBuilder(en
                ? "Štít status (honest limits):\n"
                : "Stav Štítu (úprimné limity):\n");
        sb.append(en ? "• Hacker Appka installed: "
                     : "• Hacker Appka nainštalovaná: ")
          .append(hackerInstalled ? (en ? "yes" : "áno")
                                  : (en ? "no" : "nie")).append('\n');
        sb.append(en ? "• Štít SK (standalone) installed: "
                     : "• Štít SK (samostatný) nainštalovaný: ")
          .append(stitInstalled ? (en ? "yes" : "áno")
                                : (en ? "no" : "nie")).append('\n');
        sb.append(en ? "• VPN active on the phone: "
                     : "• VPN aktívna v telefóne: ")
          .append(vpnActive
                  ? (en ? "yes (Štít or another VPN — Android does"
                          + " not say which app)"
                        : "áno (Štít alebo iná VPN — Android nepovie,"
                          + " ktorá appka)")
                  : (en ? "no — Štít DNS protection is probably off"
                        : "nie — DNS ochrana Štítu je pravdepodobne"
                          + " vypnutá"))
          .append('\n');
        if (lastStitNotification != null
                && !lastStitNotification.trim().isEmpty()) {
            sb.append(en ? "• Last Štít/Hacker notification: "
                         : "• Posledná Štít/Hacker notifikácia: ")
              .append(lastStitNotification.trim()).append('\n');
        } else {
            sb.append(en
                    ? "• No Štít notification captured (enable"
                      + " notification access to see them).\n"
                    : "• Žiadna zachytená Štít notifikácia (zapni"
                      + " prístup k notifikáciám).\n");
        }
        sb.append(en
                ? "Štít exposes no public status API/intent, so I"
                  + " cannot read its log or blocked count directly —"
                  + " open Štít in Hacker Appka for the detail."
                : "Štít nemá verejné status API/intent, takže jeho log"
                  + " ani počet blokovaní neviem čítať priamo — detail"
                  + " je v Štíte v Hacker Appke.");
        return sb.toString().trim();
    }

    public static String cs2Text(boolean cs2Installed,
                                 boolean hackerInstalled, boolean en) {
        return (en
                ? "CS2: prices work here („CS2 price AK-47 Redline“"
                  + " from Steam Market). Pumps/outcomes live in"
                  + " Hacker Appka / CS2 Skin Tracker — there is no"
                  + " pump API I can read, so I open the module"
                  + " instead of inventing numbers. "
                : "CS2: ceny fungujú tu („cena CS2 AK-47 Redline“"
                  + " zo Steam Marketu). Pumpy/výsledky žijú v Hacker"
                  + " Appke / CS2 Skin Trackeri — pump API, ktoré by"
                  + " som vedel čítať, neexistuje, takže modul otvorím"
                  + " namiesto vymýšľania čísel. ")
                + (cs2Installed
                        ? (en ? "CS2 tracker is installed."
                              : "CS2 tracker je nainštalovaný.")
                        : hackerInstalled
                            ? (en ? "Open it inside Hacker Appka."
                                  : "Otvor ho vnútri Hacker Appky.")
                            : (en ? "Neither CS2 tracker nor Hacker"
                                    + " Appka is installed."
                                  : "Ani CS2 tracker, ani Hacker Appka"
                                    + " nie sú nainštalované."));
    }

    // ================================================================
    // 5. Paid call preparation — Twilio (Jarvis pattern: a real
    //    phone call via a paid number; without the user's own account
    //    and token it honestly does not work, nothing sends itself)
    // ================================================================

    public static final String TWILIO_SID_KEY = "twilio_sid_enc";
    public static final String TWILIO_TOKEN_KEY = "twilio_token_enc";
    public static final String TWILIO_FROM_KEY = "twilio_from_enc";

    public static boolean isSecretKey(String key) {
        return key != null && (key.contains("_enc")
                || key.contains("pin_hash"));
    }

    public static boolean validTwilioSid(String sid) {
        return sid != null && sid.trim().matches("AC[0-9a-fA-F]{32}");
    }

    /** E.164: + then 7–15 digits, first non-zero. */
    public static boolean validE164(String number) {
        return number != null
                && number.trim().matches("\\+[1-9][0-9]{6,14}");
    }

    /** Normalise a Slovak/international number to E.164 or "".
     *  09xx xxx xxx -> +4219xxxxxxxx, 00421… -> +421…, +421… kept. */
    public static String normalizePhone(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("[\\s\\-()./]", "");
        if (s.startsWith("00")) s = "+" + s.substring(2);
        if (s.startsWith("+")) {
            return validE164(s) ? s : "";
        }
        if (s.matches("0[0-9]{9}")) {
            String sk = "+421" + s.substring(1);
            return validE164(sk) ? sk : "";
        }
        return "";
    }

    public static String xmlEsc(String s) {
        return trim(s).replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    /** TwiML that speaks the message (SK voice if Slovak text). */
    public static String twimlSay(String message, boolean en) {
        String msg = trim(message);
        if (msg.length() > 600) msg = msg.substring(0, 600);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Response><Say language=\""
                + (en ? "en-US" : "sk-SK") + "\">"
                + xmlEsc(msg) + "</Say></Response>";
    }

    private static String urlEnc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    /** application/x-www-form-urlencoded body for Twilio Calls API. */
    public static String twilioCallBody(String to, String from,
                                        String message, boolean en) {
        return "To=" + urlEnc(normalizePhone(to))
                + "&From=" + urlEnc(normalizePhone(from))
                + "&Twiml=" + urlEnc(twimlSay(message, en));
    }

    public static String twilioAccountUrl(String sid) {
        return "https://api.twilio.com/2010-04-01/Accounts/"
                + trim(sid) + ".json";
    }

    public static String twilioCallsUrl(String sid) {
        return "https://api.twilio.com/2010-04-01/Accounts/"
                + trim(sid) + "/Calls.json";
    }

    /** {status, sid, error} parsed from a Twilio JSON response
     *  without org.json; missing fields are "". */
    public static String[] parseTwilioResponse(String json) {
        return new String[]{
                jsonField(json, "status"),
                jsonField(json, "sid"),
                jsonField(json, "message")};
    }

    private static String jsonField(String json, String key) {
        if (json == null) return "";
        Matcher m = Pattern.compile("\"" + Pattern.quote(key)
                + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    public static String twilioConfigStatus(boolean hasSid,
            boolean hasToken, boolean hasFrom, boolean en) {
        if (hasSid && hasToken && hasFrom) {
            return en ? "Twilio is configured (SID, token and number"
                        + " encrypted in the app). Test the connection,"
                        + " then propose a call — it still needs your"
                        + " confirmation and costs money per minute."
                      : "Twilio je nastavené (SID, token aj číslo"
                        + " šifrované v appke). Otestuj pripojenie,"
                        + " potom navrhni hovor — stále potrebuje tvoje"
                        + " potvrdenie a stojí peniaze za minútu.";
        }
        StringBuilder missing = new StringBuilder();
        if (!hasSid) missing.append("Account SID ");
        if (!hasToken) missing.append(en ? "Auth Token " : "Auth token ");
        if (!hasFrom) missing.append(en ? "Twilio number "
                                        : "Twilio číslo ");
        return (en
                ? "Paid call does not work yet — missing: "
                : "Platený hovor zatiaľ nefunguje — chýba: ")
                + missing.toString().trim() + ". "
                + (en ? "Create your own Twilio account, buy a number"
                        + " and enter SID/token/number here in the app"
                        + " (encrypted, never in chat). Without it I"
                        + " cannot place a real call and nothing is"
                        + " sent."
                      : "Vytvor si vlastný Twilio účet, kúp číslo a"
                        + " zadaj SID/token/číslo tu v appke (šifrované,"
                        + " nikdy do chatu). Bez toho reálny hovor"
                        + " neviem uskutočniť a nič sa neodosiela.");
    }

    public static String twilioCostWarning(String to, boolean en) {
        return en
                ? "⚠ Paid call to " + normalizePhone(to)
                  + " via your Twilio number. Twilio charges per"
                  + " minute (price depends on destination and your"
                  + " account; trial accounts can only call verified"
                  + " numbers). The call starts only after you"
                  + " confirm here."
                : "⚠ Platený hovor na " + normalizePhone(to)
                  + " cez tvoje Twilio číslo. Twilio účtuje za minútu"
                  + " (cena závisí od destinácie a tvojho účtu;"
                  + " trial účet volá len na overené čísla). Hovor sa"
                  + " spustí až po tvojom potvrdení tu.";
    }

    // ================================================================
    // 6. Jarvis checklist Máme/Čiastočne/Chýba (each item: pattern)
    // ================================================================

    public static String jarvisChecklist(boolean en) {
        if (en) {
            return "HAVE (pattern → feature):\n"
                + "• Wake word + voice, interruption (VISION voice)\n"
                + "• Avatar face with jaw lip-sync (VISION HUD)\n"
                + "• Memory Cerebro + sources (VISION Cerebro)\n"
                + "• App control Pilot, verified steps (Mark LVIII)\n"
                + "• Presence, Discord, OBS, MCP, memory sync (3.3)\n"
                + "• Prometheus self-evolution, safe: proposals from"
                + " repeated tasks, sandbox, approval, data-only"
                + " plugin, sensitive steps confirm (Project"
                + " Prometheus)\n"
                + "• Predictive Chronos: usage patterns, fatigue,"
                + " gaming/render overdrive, deadline risk —"
                + " suggestions only (Chronos)\n"
                + "• Hacker Appka/Stit/CS2 via intents + Pilot"
                + " (own-ecosystem VISION)\n"
                + "PARTIAL:\n"
                + "• Paid phone call: Twilio connector ready"
                + " (setup, test, confirmed call, cost warning) —"
                + " works only with the user's own Twilio account/"
                + "number, honestly not without it\n"
                + "• Browser reservations: prepared, final step Používateľ\n"
                + "• Full-duplex barge-in: echo guard, noise may stop\n"
                + "• Stit status: installed/VPN/notification only —"
                + " no public Stit API, log stays in Hacker Appka\n"
                + "• CS2 pumps: opened in Hacker Appka, no pump API\n"
                + "MISSING:\n"
                + "• Live test 3.4 on the user's phone\n"
                + "• Generated-code tools (deliberately never: data"
                + " macros only, sandbox + approval)";
        }
        return "MÁME (vzor → funkcia):\n"
            + "• Wake word + hlas, prerušenie (VISION hlas)\n"
            + "• Tvár ako avatar, čeľusť lip-sync (VISION HUD)\n"
            + "• Pamäť Cerebro + zdroje (VISION Cerebro)\n"
            + "• Ovládanie appiek Pilot, overované kroky (Mark LVIII)\n"
            + "• Presence, Discord, OBS, MCP, sync pamäte (3.3)\n"
            + "• Prometheus self-evolution bezpečne: návrhy z"
            + " opakovaných úloh, sandbox, schválenie, plugin ako"
            + " dáta, citlivé kroky s potvrdením (Project Prometheus)\n"
            + "• Prediktívny Chronos: vzorce používania, únava,"
            + " gaming/render overdrive, riziko termínov — len"
            + " návrhy (Chronos)\n"
            + "• Hacker Appka/Štít/CS2 cez intenty + Pilot"
            + " (vlastný ekosystém ako VISION)\n"
            + "ČIASTOČNE:\n"
            + "• Platený telefónny hovor: Twilio konektor pripravený"
            + " (nastavenie, test, hovor s potvrdením, varovanie o"
            + " cene) — funguje len s používateľovým vlastným Twilio"
            + " účtom/číslom, bez neho úprimne nie\n"
            + "• Browser rezervácie: príprava, posledný krok Používateľ\n"
            + "• Full-duplex prerušenie: echo guard, hluk môže zastaviť\n"
            + "• Stav Štítu: len nainštalovaný/VPN/notifikácia —"
            + " Štít nemá verejné API, log zostáva v Hacker Appke\n"
            + "• CS2 pumpy: otvorenie v Hacker Appke, pump API nie je\n"
            + "CHÝBA:\n"
            + "• Live test 3.4 na používateľovom telefóne\n"
            + "• Nástroje z generovaného kódu (vedome nikdy: len"
            + " dátové makrá, sandbox + schválenie)";
    }

    // ================================================================
    // command routing (SK/EN)
    // ================================================================

    /** Returns an action key or null. Deliberately specific phrases
     *  so existing commands (chronos, otvor štít, cena cs2) keep
     *  their old routing. */
    public static String parseCommand(String raw) {
        String f = fold(raw).trim();
        if (f.isEmpty()) return null;
        if (has(f, "batch 3.4", "batch34")) return "batch34";
        if (has(f, "prometheus", "self evolution", "self-evolution",
                "navrhni nastroj", "navrhni makro", "propose a tool",
                "evolucia nastrojov")) return "prometheus";
        if (has(f, "prediktivny chronos", "chronos predpoved",
                "predictive chronos", "chronos predict",
                "vzorce pouzivania", "usage patterns")) {
            return "chronos34";
        }
        if (has(f, "hacker moduly", "moduly hacker appky",
                "hacker modules", "moje appky", "my apps")) {
            return "hacker";
        }
        if (has(f, "stit stav", "stav stitu", "stit status",
                "shield status")) return "stit_status";
        if (has(f, "cs2 pumpy", "pumpy cs2", "cs2 pumps")) {
            return "cs2_pumps";
        }
        if (has(f, "twilio", "plateny hovor", "paid call",
                "zavolaj cez twilio")) return "twilio";
        if (has(f, "jarvis checklist", "checklist jarvis")) {
            return "checklist34";
        }
        return null;
    }
}
