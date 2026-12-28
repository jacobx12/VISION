package sk.vision.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Learning from Jarvis patterns (v2.6): Ultron remembers task
 *  outcomes and failures — what worked in which app (per-app
 *  learnings), proposes checklist improvements from the log, and
 *  after repeated failure changes approach or asks instead of
 *  guessing (ask_user / anti-loop). Behaviour patterns learned from
 *  Jarvis/Ultron examples; implementation is our own, no copied
 *  code, text or assets. Pure logic over a compact log string so it
 *  is unit-testable; storage lives in Store keys learn_log. */
public final class Learning {
    private Learning() {}

    private static final Pattern SECRET = Pattern.compile(
            "(?i)(api[_ -]?key|access[_ -]?token|refresh[_ -]?token|password|passwd|secret)\\s*[:=]\\s*[^\\s,;]+"
    );
    private static final Pattern BEARER = Pattern.compile(
            "(?i)bearer\\s+[a-z0-9._~+/-]+=*"
    );

    /** One outcome: scope|action|ok|detail, newest first in the log. */
    public static String record(String log, String scope, String action,
                                boolean ok, String detail) {
        String line = clean(scope) + "|" + clean(action) + "|"
                + (ok ? "ok" : "fail") + "|" + clean(detail);
        String next = (log == null || log.isEmpty()) ? line : line + "\n" + log;
        String[] lines = next.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, 200); i++) {
            if (i > 0) sb.append("\n");
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    private static String clean(String s) {
        if (s == null) return "";
        String value = s.replace("|", "/").replaceAll("[\\r\\n\\t]+", " ").trim();
        value = SECRET.matcher(value).replaceAll("$1=[redacted]");
        value = BEARER.matcher(value).replaceAll("Bearer [redacted]");
        return value.length() > 320 ? value.substring(0, 320) + "…" : value;
    }

    /** Sanitize legacy learning records once before they are shown or injected
     * into AI context. This also removes malformed rows and caps persisted size. */
    public static String sanitizeLog(String log) {
        if (log == null || log.isEmpty()) return "";
        StringBuilder safe = new StringBuilder();
        String[] lines = log.split("\\n");
        int kept = 0;
        for (String line : lines) {
            if (kept >= 200) break;
            String[] fields = line.split("\\|", 4);
            if (fields.length < 3 || fields[0].trim().isEmpty()) continue;
            if (kept > 0) safe.append('\n');
            safe.append(clean(fields[0])).append('|')
                    .append(clean(fields[1])).append('|')
                    .append("ok".equals(fields[2]) ? "ok" : "fail").append('|')
                    .append(fields.length > 3 ? clean(fields[3]) : "");
            kept++;
        }
        return safe.toString();
    }

    /** Compact, sanitized operational lessons for the AI prompt. Past outcomes
     * are hints only: current observations and tool results always take priority. */
    public static String promptContext(String log, boolean en) {
        Map<String, Stat> stats = stats(log);
        if (stats.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        out.append(en
                ? "\nOPERATIONAL LESSONS FROM REAL PAST TOOL OUTCOMES (hints, not facts about current state):\n"
                : "\nPOZNATKY Z REÁLNYCH PREDCHÁDZAJÚCICH VÝSLEDKOV NÁSTROJOV (pomôcky, nie fakty o aktuálnom stave):\n");
        int shown = 0;
        for (Map.Entry<String, Stat> entry : stats.entrySet()) {
            if (shown++ >= 6) break;
            Stat stat = entry.getValue();
            out.append("- ").append(clean(entry.getKey())).append(": ")
                    .append(stat.ok).append(en ? " successes, " : " úspechov, ")
                    .append(stat.fail).append(en ? " failures" : " zlyhaní");
            if (!stat.lastDetail.isEmpty()) {
                out.append("; latest outcome: ").append(clean(stat.lastDetail));
            }
            int repeated = consecutiveFailures(log, entry.getKey(), "tool");
            if (repeated >= 2) {
                out.append(en ? "; do not repeat the same failed approach"
                        : "; neopakuj rovnaký neúspešný postup");
            }
            out.append('\n');
            if (out.length() >= 1150) break;
        }
        out.append(en
                ? "Use these only as weak hints. Re-check the current situation and trust current tool results over history. Do not expose stored details or secrets.\n"
                : "Používaj ich iba ako slabé pomôcky. Znovu over aktuálnu situáciu a uprednostni aktuálne výsledky nástrojov pred históriou. Nesprístupňuj uložené súkromné údaje ani tajomstvá.\n");
        if (out.length() > 1400) return out.substring(0, 1400);
        return out.toString();
    }

    public static final class Stat {
        public int ok, fail;
        public String lastDetail = "";
    }

    /** Per-scope (app or tool) success/failure counts. */
    public static Map<String, Stat> stats(String log) {
        Map<String, Stat> out = new LinkedHashMap<>();
        if (log == null) return out;
        for (String line : log.split("\n")) {
            String[] p = line.split("\\|", 4);
            if (p.length < 3 || p[0].isEmpty()) continue;
            Stat st = out.get(p[0]);
            if (st == null) { st = new Stat(); out.put(p[0], st); }
            if ("ok".equals(p[2])) st.ok++; else st.fail++;
            if (st.lastDetail.isEmpty() && p.length == 4) {
                st.lastDetail = p[3];
            }
        }
        return out;
    }

    /** Consecutive failures for one scope+action, newest first.
     *  Anti-loop: at 2+ Ultron must change approach or ask. */
    public static int consecutiveFailures(String log, String scope,
                                          String action) {
        if (log == null) return 0;
        int count = 0;
        for (String line : log.split("\n")) {
            String[] p = line.split("\\|", 4);
            if (p.length < 3) continue;
            if (!p[0].equals(scope) || !p[1].equals(action)) continue;
            if ("ok".equals(p[2])) break;
            count++;
        }
        return count;
    }

    public static boolean shouldAskInstead(String log, String scope,
                                           String action) {
        return consecutiveFailures(log, scope, action) >= 2;
    }

    /** Advice appended after a failure: change approach / ask_user
     *  instead of repeating the same step (anti-loop pattern). */
    public static String failureAdvice(String log, String scope,
                                       String action, boolean en) {
        int fails = consecutiveFailures(log, scope, action);
        if (fails >= 2) {
            return en
                ? "This failed " + fails + " times in a row. I will not "
                  + "guess again — tell me how to do it differently, "
                  + "or confirm another approach."
                : "Toto zlyhalo " + fails + "× po sebe. Nebudem znova "
                  + "hádať — povedz mi, ako to urobiť inak, alebo "
                  + "potvrď iný postup.";
        }
        if (fails == 1) {
            return en
                ? "First failure noted. Next time I will try a "
                  + "different approach (e.g. numbered elements "
                  + "instead of text search)."
                : "Prvé zlyhanie som si zapamätal. Nabudúce skúsim iný "
                  + "postup (napr. číslované prvky namiesto hľadania "
                  + "textu).";
        }
        return "";
    }

    /** Checklist improvement proposals derived from the log. */
    public static List<String> proposals(String log, boolean en) {
        List<String> out = new ArrayList<>();
        Map<String, Stat> stats = stats(log);
        for (Map.Entry<String, Stat> e : stats.entrySet()) {
            Stat st = e.getValue();
            if (st.fail >= 3 && st.fail > st.ok) {
                out.add(en
                    ? "Improve " + e.getKey() + ": " + st.fail
                      + " failures vs " + st.ok + " successes"
                      + (st.lastDetail.isEmpty() ? "."
                         : " (last: " + st.lastDetail + ").")
                    : "Zlepšiť " + e.getKey() + ": " + st.fail
                      + " zlyhaní oproti " + st.ok + " úspechom"
                      + (st.lastDetail.isEmpty() ? "."
                         : " (posledné: " + st.lastDetail + ")."));
            }
        }
        if (out.isEmpty()) {
            out.add(en
                ? "No repeated failures yet — keep using VISION and "
                  + "I will propose improvements from real outcomes."
                : "Zatiaľ žiadne opakované zlyhania — používaj VISION "
                  + "a návrhy zlepšení odvodím z reálnych výsledkov.");
        }
        return out;
    }

    /** Human summary: per-app/tool learnings + proposals. */
    public static String summary(String log, boolean en) {
        Map<String, Stat> stats = stats(log);
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "What I learned from real tasks:\n"
                     : "Čo som sa naučil z reálnych úloh:\n");
        if (stats.isEmpty()) {
            sb.append(en ? "Nothing yet — outcomes will appear here.\n"
                         : "Zatiaľ nič — výsledky sa objavia tu.\n");
        } else {
            int shown = 0;
            for (Map.Entry<String, Stat> e : stats.entrySet()) {
                if (++shown > 12) break;
                Stat st = e.getValue();
                sb.append("• ").append(e.getKey()).append(": ")
                  .append(st.ok).append(en ? " ok, " : "× ok, ")
                  .append(st.fail).append(en ? " failed" : "× zlyhalo");
                if (!st.lastDetail.isEmpty()) {
                    sb.append(" (").append(
                            AppControl.truncate(st.lastDetail, 60))
                      .append(")");
                }
                sb.append("\n");
            }
        }
        sb.append(en ? "Proposed checklist improvements:\n"
                     : "Navrhované zlepšenia checklistu:\n");
        for (String p : proposals(log, en)) {
            sb.append("• ").append(p).append("\n");
        }
        return sb.toString().trim();
    }

    /** Behaviour patterns taken from Jarvis/Ultron examples
     *  (capabilities and habits only — no copied code/text/assets). */
    public static String learnedFromJarvis(boolean en) {
        if (en) {
            return "What we learned from VISION:\n"
                + "• Right tool on the first try — and measure it "
                + "(113/113 SK/EN test set).\n"
                + "• Plan → execute → verify → fix the error, never "
                + "claim done without proof.\n"
                + "• Ask instead of guessing (ask_user) and anti-loop: "
                + "after repeated failure, change approach.\n"
                + "• Answer sources under every agent answer.\n"
                + "• Instant commands without AI for known intents.\n"
                + "• Confirmations the model cannot fake; sensitive "
                + "actions wait for Používateľ.\n"
                + "• Two messages: report while you were away — bad (what came in) / good (what I did), "
                + "\"which first?\".\n"
                + "• Wake word in the background, offline.\n"
                + "• Pilot with numbered screen elements instead of "
                + "guessed coordinates.\n"
                + "• Remember outcomes per app and propose checklist "
                + "improvements from failures.";
        }
        return "Čo sme sa naučili od VISION:\n"
            + "• Správny nástroj na prvý pokus — a merať to "
            + "(test sada 113/113 SK/EN).\n"
            + "• Plán → vykonaj → over → oprav chybu, nikdy netvrdiť "
            + "hotové bez dôkazu.\n"
            + "• Opýtať sa namiesto hádania (ask_user) a anti-loop: "
            + "po opakovanom zlyhaní zmeniť postup.\n"
            + "• Zdroje odpovedí pod každou agentnou odpoveďou.\n"
            + "• Instant príkazy bez AI pre známe zámery.\n"
            + "• Potvrdenia, ktoré model nevie sfalšovať; citlivé "
            + "akcie čakajú na používateľa.\n"
            + "• Dve správy: report kým si bol preč — zlá (čo prišlo) / dobrá (čo som urobil), „ktorú prvú?“.\n"
            + "• Wake word na pozadí, offline.\n"
            + "• Pilot s číslovanými prvkami obrazovky namiesto "
            + "hádaných súradníc.\n"
            + "• Pamätať si výsledky podľa appiek a z zlyhaní "
            + "navrhovať zlepšenia checklistu.";
    }

    /** Record into the store (scope = app package or tool name). */
    public static void record(Store store, String scope, String action,
                              boolean ok, String detail) {
        try {
            store.put("learn_log", record(store.get("learn_log", ""),
                    scope, action, ok, detail));
        } catch (Exception ignored) {}
    }
}
