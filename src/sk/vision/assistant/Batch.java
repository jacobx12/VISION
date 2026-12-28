package sk.vision.assistant;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Batch update 3.2 logic: pure Java (no Android, no org.json), Java 8
 * compatible, unit-testable on a desktop JVM. Covers agent modes and
 * trust, slash commands, the master task checklist, self-review and
 * persona cleanup, rich answers, sensor rules, cached phrases, stop
 * detection, calendar conflicts, shopping list and named timers,
 * per-person memory, Wake-on-LAN, game mode, JarvisBench, Deep-Vocal,
 * document Q&amp;A, update radar, caller announcement, advisor tier,
 * agent activity log and Android TV keys.
 */
public final class Batch {
    private Batch() {}

    // ------------------------------------------------------------- modes

    public static final String MODE_AUTO = "auto";
    public static final String MODE_MANUAL = "manual";
    public static final String MODE_PLAN = "plan";

    /**
     * Whether an action needs the user's confirmation.
     * actionKind: read/write/send/delete/pay/install/control.
     * Auto asks only for send/delete/pay/install; manual and plan ask for
     * everything except read. Trust 0..3 (suggest-don't-act): write/control
     * in auto mode run without asking only from trust 2 up, so trust 0 (and
     * 1) always asks for write. send/delete/pay/install ask ALWAYS,
     * regardless of mode and trust. Unknown modes/kinds fail safe (ask),
     * except read which never asks.
     */
    public static boolean needsConfirm(String mode, String actionKind,
                                       int trustLevel) {
        String kind = norm(actionKind);
        if ("read".equals(kind)) return false;
        if ("send".equals(kind) || "delete".equals(kind)
                || "pay".equals(kind) || "install".equals(kind)) {
            return true;
        }
        String m = norm(mode);
        if (MODE_MANUAL.equals(m) || MODE_PLAN.equals(m)) return true;
        if (MODE_AUTO.equals(m)) {
            if ("write".equals(kind) || "control".equals(kind)) {
                int trust = Math.max(0, Math.min(3, trustLevel));
                return trust < 2;
            }
            return true; // unknown kind: fail safe
        }
        return true; // unknown mode: fail safe
    }

    /** Plan mode only plans, it never executes. */
    public static boolean planOnly(String mode) {
        return MODE_PLAN.equals(norm(mode));
    }

    // ----------------------------------------------------- slash commands

    private static final String[] SLASH_COMMANDS = {
        "status", "undo", "checklist", "routines", "security", "tasks",
        "bench", "radar", "docs", "tv", "wol", "help", "missing", "chyba"
    };

    /**
     * Parses "/cmd optional argument". Returns {cmd, arg} (cmd without the
     * slash, arg "" when absent) or null when the input is not a known
     * slash command.
     */
    public static String[] parseSlash(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (!s.startsWith("/") || s.length() < 2) return null;
        String body = s.substring(1).trim();
        if (body.isEmpty()) return null;
        int sp = -1;
        for (int i = 0; i < body.length(); i++) {
            if (Character.isWhitespace(body.charAt(i))) { sp = i; break; }
        }
        String cmd = (sp < 0 ? body : body.substring(0, sp))
                .toLowerCase(Locale.ROOT);
        String arg = sp < 0 ? "" : body.substring(sp + 1).trim();
        for (String known : SLASH_COMMANDS) {
            if (known.equals(cmd)) return new String[]{cmd, arg};
        }
        return null;
    }

    public static String slashHelp(boolean en) {
        if (en) {
            return "Slash commands:\n"
                    + "/status - overall status\n"
                    + "/undo - undo the last action\n"
                    + "/checklist - master task checklist\n"
                    + "/routines - routines\n"
                    + "/security - security overview\n"
                    + "/tasks - task queue\n"
                    + "/bench - JarvisBench model test\n"
                    + "/radar - update radar\n"
                    + "/docs - documents Q&A\n"
                    + "/tv - TV control\n"
                    + "/wol - Wake-on-LAN\n"
                    + "/missing - what is missing (models, connectors)\n"
                    + "/help - this help";
        }
        return "Slash príkazy:\n"
                + "/status - celkový stav\n"
                + "/undo - vrátiť poslednú akciu\n"
                + "/checklist - master checklist úloh\n"
                + "/routines - rutiny\n"
                + "/security - bezpečnostný prehľad\n"
                + "/tasks - fronta úloh\n"
                + "/bench - JarvisBench test modelu\n"
                + "/radar - radar aktualizácií\n"
                + "/docs - dokumenty Q&A\n"
                + "/tv - ovládanie TV\n"
                + "/wol - Wake-on-LAN\n"
                + "/missing - čo chýba (modely, konektory)\n"
                + "/help - táto pomoc";
    }

    // ---------------------------------------------------- task checklist

    /** One master-checklist task. status: pending/running/done/failed/waiting. */
    public static final class Task {
        public long id;
        public String title;
        public String status;
        public String detail;
        public long created;
        public int priority;
        public boolean night;

        public Task(long id, String title, String status, String detail,
                    long created, int priority, boolean night) {
            this.id = id;
            this.title = title;
            this.status = status;
            this.detail = detail;
            this.created = created;
            this.priority = priority;
            this.night = night;
        }
    }

    private static final char SEP = '\u001f';

    /** Escapes backslash, the unit separator and newlines. */
    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') b.append("\\\\");
            else if (c == SEP) b.append("\\u001f");
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else b.append(c);
        }
        return b.toString();
    }

    private static String unesc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                if (n == '\\') { b.append('\\'); i++; continue; }
                if (n == 'n') { b.append('\n'); i++; continue; }
                if (n == 'r') { b.append('\r'); i++; continue; }
                if (n == 'u' && s.startsWith("u001f", i + 1)) {
                    b.append(SEP); i += 5; continue;
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    /** Splits one encoded record on unescaped unit separators. */
    private static List<String> splitRecord(String line) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == SEP) {
                out.add(unesc(cur.toString()));
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(unesc(cur.toString()));
        return out;
    }

    private static String joinRecord(String[] fields) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) b.append(SEP);
            b.append(esc(fields[i]));
        }
        return b.toString();
    }

    /** Encodes tasks, one per line, fields separated by \u001f. */
    public static String encodeTasks(List<Task> tasks) {
        if (tasks == null || tasks.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (Task t : tasks) {
            if (t == null) continue;
            if (b.length() > 0) b.append('\n');
            b.append(joinRecord(new String[]{
                    String.valueOf(t.id), t.title, t.status, t.detail,
                    String.valueOf(t.created), String.valueOf(t.priority),
                    t.night ? "1" : "0"}));
        }
        return b.toString();
    }

    public static List<Task> decodeTasks(String encoded) {
        List<Task> out = new ArrayList<Task>();
        if (encoded == null || encoded.trim().isEmpty()) return out;
        for (String line : encoded.split("\n", -1)) {
            if (line.isEmpty()) continue;
            List<String> f = splitRecord(line);
            if (f.size() < 7) continue;
            out.add(new Task(parseLong(f.get(0), 0), f.get(1), f.get(2),
                    f.get(3), parseLong(f.get(4), 0),
                    (int) parseLong(f.get(5), 0), "1".equals(f.get(6))));
        }
        return out;
    }

    private static final Comparator<Task> QUEUE_ORDER = new Comparator<Task>() {
        @Override public int compare(Task a, Task b) {
            if (a.priority != b.priority) {
                return Integer.compare(b.priority, a.priority);
            }
            if (a.created != b.created) {
                return Long.compare(a.created, b.created);
            }
            return Long.compare(a.id, b.id);
        }
    };

    /** Priority queue order: priority desc, then created asc. Copy, input untouched. */
    public static List<Task> sortQueue(List<Task> tasks) {
        List<Task> out = new ArrayList<Task>();
        if (tasks != null) {
            for (Task t : tasks) if (t != null) out.add(t);
        }
        Collections.sort(out, QUEUE_ORDER);
        return out;
    }

    /**
     * Next pending task by priority (oldest first on ties). In the night
     * window only night tasks are eligible. Null when none is pending.
     */
    public static Task nextPending(List<Task> tasks, boolean nightWindow) {
        if (tasks == null) return null;
        Task best = null;
        for (Task t : tasks) {
            if (t == null || !"pending".equals(norm(t.status))) continue;
            if (nightWindow && !t.night) continue;
            if (best == null || QUEUE_ORDER.compare(t, best) < 0) best = t;
        }
        return best;
    }

    public static String taskSummary(List<Task> tasks, boolean en) {
        int pending = 0, running = 0, done = 0, failed = 0, waiting = 0;
        int total = 0;
        if (tasks != null) {
            for (Task t : tasks) {
                if (t == null) continue;
                total++;
                String s = norm(t.status);
                if ("pending".equals(s)) pending++;
                else if ("running".equals(s)) running++;
                else if ("done".equals(s)) done++;
                else if ("failed".equals(s)) failed++;
                else if ("waiting".equals(s)) waiting++;
            }
        }
        if (total == 0) {
            return en ? "No tasks on the checklist."
                      : "Na checkliste nie sú žiadne úlohy.";
        }
        if (en) {
            return "Tasks: " + total + " total, " + pending + " pending, "
                    + running + " running, " + done + " done, "
                    + failed + " failed, " + waiting + " waiting.";
        }
        return "Úlohy: " + total + " spolu, " + pending + " čaká, "
                + running + " beží, " + done + " hotových, "
                + failed + " zlyhalo, " + waiting + " pozastavených.";
    }

    // ---------------------------------------------- self-review / persona

    private static final Pattern LONG_TOKEN =
            Pattern.compile("[A-Za-z0-9_\\-]{24,}");
    private static final Pattern SECRET_ASSIGN = Pattern.compile(
            "(?i)(api[ _-]?key|heslo|password|passwd|token|secret|kluc)"
                    + "\\s*[:=]\\s*\\S+");
    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)(api[ _-]?key\\s+\\S{8,}|sk-[A-Za-z0-9]{8,}"
                    + "|ghp_[A-Za-z0-9]{8,})");
    private static final Pattern BEARER =
            Pattern.compile("(?i)bearer\\s+[A-Za-z0-9_\\-\\.]{8,}");
    private static final String[] DONE_CLAIMS = {
        "hotove", "hotovo", "done", "odoslane", "odoslany", "odoslala",
        "sent", "dokoncene", "dokonceny", "completed", "vybavene",
        "odoslal som", "i sent", "finished"
    };
    private static final String[] EVIDENCE = {
        "verdikt", "verdict", "potvrdene", "confirmed", "vysledok",
        "result", "uspesne", "success", "test", "ok", "✓", "%"
    };
    private static final String[] CHATBOT_PHRASES = {
        "ako ai", "as an ai", "samozrejme!", "certainly!",
        "ako jazykovy model", "as a language model"
    };

    /**
     * Reviews a draft answer before it is spoken/sent. Returns warnings;
     * an empty list means the draft is fine.
     */
    public static List<String> selfReview(String draft, boolean en) {
        List<String> warn = new ArrayList<String>();
        if (draft == null || draft.trim().isEmpty()) {
            warn.add(en ? "Empty answer." : "Prázdna odpoveď.");
            return warn;
        }
        String folded = fold(draft);
        boolean claims = false;
        for (String c : DONE_CLAIMS) {
            if (containsWord(folded, c)) { claims = true; break; }
        }
        if (claims) {
            boolean evidence = false;
            for (int i = 0; i < draft.length() && !evidence; i++) {
                if (Character.isDigit(draft.charAt(i))) evidence = true;
            }
            if (!evidence) {
                for (String e : EVIDENCE) {
                    if (containsWord(folded, e) || folded.contains(e)) {
                        evidence = true; break;
                    }
                }
            }
            if (!evidence) {
                warn.add(en
                        ? "Claims it is done/sent without any evidence "
                          + "(no number or verdict)."
                        : "Tvrdí, že je hotové/odoslané, bez dôkazu "
                          + "(bez čísla či verdiktu).");
            }
        }
        if (looksSecret(draft)) {
            warn.add(en ? "Contains something that looks like a secret."
                        : "Obsahuje niečo, čo vyzerá ako tajomstvo.");
        }
        if (draft.length() > 600) {
            warn.add(en ? "Too long for voice (" + draft.length()
                            + " characters)."
                        : "Príliš dlhé na hlas (" + draft.length()
                            + " znakov).");
        }
        for (String p : CHATBOT_PHRASES) {
            if (folded.contains(p)) {
                warn.add(en ? "Chatbot phrase: \"" + p + "\"."
                            : "Chatbot fráza: „" + p + "“.");
                break;
            }
        }
        return warn;
    }

    private static boolean looksSecret(String text) {
        if (SECRET_ASSIGN.matcher(text).find()) return true;
        if (BEARER.matcher(text).find()) return true;
        if (KEY_VALUE.matcher(text).find()) return true;
        Matcher m = LONG_TOKEN.matcher(text);
        while (m.find()) {
            String tok = m.group();
            boolean digit = false, letter = false;
            for (int i = 0; i < tok.length(); i++) {
                char c = tok.charAt(i);
                if (Character.isDigit(c)) digit = true;
                if (Character.isLetter(c)) letter = true;
            }
            // A long mixed letter+digit run is a token, a long plain word
            // (or a long number) is not.
            if (digit && letter) return true;
            if (tok.startsWith("sk-") || tok.startsWith("ghp_")) return true;
        }
        return false;
    }

    private static final Pattern PERSONA_LEAD = Pattern.compile(
            "(?iu)^(samozrejme|certainly)"
                    + "\\s*[!,.:]\\s*");
    private static final Pattern PERSONA_AI_SENTENCE = Pattern.compile(
            "(?iu)^(ako ai|as an ai|ako jazykový model|as a language model)"
                    + "\\b[^.!?]*[.!?]\\s*");

    /** Strips chatbot filler from the start of an answer and trims it. */
    public static String cleanPersona(String text) {
        if (text == null) return "";
        String s = text.trim();
        boolean changed = true;
        boolean removed = false;
        while (changed && !s.isEmpty()) {
            changed = false;
            Matcher ai = PERSONA_AI_SENTENCE.matcher(s);
            if (ai.find()) {
                s = s.substring(ai.end()).trim();
                changed = true; removed = true; continue;
            }
            Matcher lead = PERSONA_LEAD.matcher(s);
            if (lead.find()) {
                s = s.substring(lead.end()).trim();
                changed = true; removed = true;
            }
        }
        if (removed && !s.isEmpty()) {
            s = Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
        return s.trim();
    }

    // ----------------------------------------------------- rich answers

    private static final Pattern TIME_LINE = Pattern.compile(
            "^([01]?\\d|2[0-3]):[0-5]\\d\\b.*");
    private static final Pattern DATE_LINE = Pattern.compile(
            "^(\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}\\.\\d{1,2}\\.(\\d{4})?"
                    + "|\\d{1,2}/\\d{1,2}/\\d{2,4})(?=\\s|:|-|$).*");
    private static final Pattern BAR_LINE = Pattern.compile(
            "^(.{1,60}?):\\s*(\\d+(?:[.,]\\d+)?)\\s*%\\s*$");

    /**
     * Detects a rich-answer shape: "table" (rows with |), "timeline"
     * (rows starting with HH:mm or a date), "bars" (rows "label: N%"),
     * otherwise "none". Needs at least two matching rows so ordinary
     * sentences do not turn into widgets.
     */
    public static String richType(String text) {
        if (text == null || text.trim().isEmpty()) return "none";
        int table = 0, timeline = 0, bars = 0;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (t.contains("|")) table++;
            if (TIME_LINE.matcher(t).matches()
                    || DATE_LINE.matcher(t).matches()) timeline++;
            if (BAR_LINE.matcher(t).matches()
                    && !TIME_LINE.matcher(t).matches()) bars++;
        }
        if (table >= 2) return "table";
        if (timeline >= 2) return "timeline";
        if (bars >= 2) return "bars";
        return "none";
    }

    /** Parses pipe rows into trimmed cells; markdown separator rows skipped. */
    public static List<String[]> parseTable(String text) {
        List<String[]> rows = new ArrayList<String[]>();
        if (text == null) return rows;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (!t.contains("|")) continue;
            if (t.startsWith("|")) t = t.substring(1);
            if (t.endsWith("|") && t.length() > 0) {
                t = t.substring(0, t.length() - 1);
            }
            String[] cells = t.split("\\|", -1);
            boolean separator = true;
            for (int i = 0; i < cells.length; i++) {
                cells[i] = cells[i].trim();
                if (!cells[i].matches(":?-{2,}:?")) separator = false;
            }
            if (!separator) rows.add(cells);
        }
        return rows;
    }

    /** Parses "label: N%" rows into {label, Double fraction 0..1}. */
    public static List<Object[]> parseBars(String text) {
        List<Object[]> out = new ArrayList<Object[]>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (TIME_LINE.matcher(t).matches()) continue;
            Matcher m = BAR_LINE.matcher(t);
            if (!m.matches()) continue;
            double pct = Double.parseDouble(m.group(2).replace(',', '.'));
            double frac = Math.max(0.0, Math.min(1.0, pct / 100.0));
            out.add(new Object[]{m.group(1).trim(), Double.valueOf(frac)});
        }
        return out;
    }

    // ----------------------------------------------------- sensor rules

    public static List<String> sensorAlerts(int batteryPct, boolean charging,
            int storageUsedPct, int rainProbPct, int deviceSilentHours,
            boolean en) {
        List<String> out = new ArrayList<String>();
        if (batteryPct >= 0 && batteryPct < 20 && !charging) {
            out.add(en ? "Battery is low (" + batteryPct
                            + "%) and not charging."
                       : "Batéria je slabá (" + batteryPct
                            + " %) a nenabíja sa.");
        }
        if (storageUsedPct > 90) {
            out.add(en ? "Storage is almost full (" + storageUsedPct
                            + "% used)."
                       : "Úložisko je takmer plné (" + storageUsedPct
                            + " % obsadené).");
        }
        if (rainProbPct >= 60) {
            out.add(en ? "Rain is likely (" + rainProbPct + "%)."
                       : "Pravdepodobne bude pršať (" + rainProbPct + " %).");
        }
        if (deviceSilentHours >= 48) {
            out.add(en ? "A device has been silent for "
                            + deviceSilentHours + " hours."
                       : "Zariadenie je ticho už " + deviceSilentHours
                            + " hodín.");
        }
        return out;
    }

    public static String homeUpkeep(int lowBatteryDevices, int silentDevices,
                                    int pendingUpdates, boolean en) {
        int low = Math.max(0, lowBatteryDevices);
        int silent = Math.max(0, silentDevices);
        int updates = Math.max(0, pendingUpdates);
        if (low == 0 && silent == 0 && updates == 0) {
            return en ? "Home is fine: no low batteries, silent devices "
                            + "or pending updates."
                      : "Domácnosť je v poriadku: žiadne slabé batérie, "
                            + "tiché zariadenia ani čakajúce aktualizácie.";
        }
        List<String> parts = new ArrayList<String>();
        if (low > 0) {
            parts.add(en ? low + " device(s) with low battery"
                         : low + " zariadenie/zariadení so slabou batériou");
        }
        if (silent > 0) {
            parts.add(en ? silent + " silent device(s)"
                         : silent + " tiché zariadenie/zariadení");
        }
        if (updates > 0) {
            parts.add(en ? updates + " pending update(s)"
                         : updates + " čakajúca aktualizácia/aktualizácií");
        }
        return (en ? "Home upkeep: " : "Údržba domácnosti: ")
                + join(parts, ", ") + ".";
    }

    // ---------------------------------------------------- cached phrases

    /** Instant short phrases, no model round-trip. Unknown key -> "". */
    public static String cachedPhrase(String key, boolean en,
                                      String userName) {
        String k = norm(key);
        String name = userName == null ? "" : userName.trim();
        if ("ack".equals(k)) {
            if (!name.isEmpty()) {
                return en ? "Got it, " + name + "." : "Rozumiem, " + name + ".";
            }
            return en ? "Got it." : "Rozumiem.";
        }
        if ("listening".equals(k)) return en ? "Listening." : "Počúvam.";
        if ("done".equals(k)) return en ? "Done." : "Hotové.";
        if ("failed".equals(k)) {
            return en ? "That failed." : "Nepodarilo sa.";
        }
        if ("thinking".equals(k)) return en ? "Thinking." : "Premýšľam.";
        if ("stop".equals(k)) return en ? "Stopping." : "Zastavujem.";
        return "";
    }

    // ------------------------------------------------------------- stop

    private static final Set<String> STOP_PHRASES = new HashSet<String>(
            Arrays.asList("stop", "zastav", "prestan", "ultron stop",
                    "ultron zastav", "ultron prestan", "stop ultron"));

    /** Exact stop phrases, diacritics-insensitive ("prestaň" == "prestan"). */
    public static boolean isStop(String raw) {
        if (raw == null) return false;
        String s = fold(raw).trim();
        s = s.replaceAll("[.!?,;:]+", " ").trim();
        s = s.replaceAll("\\s+", " ");
        return STOP_PHRASES.contains(s);
    }

    // ------------------------------------------------- calendar conflicts

    /**
     * Finds overlaps and tight transfers (gap 0..15 minutes between one
     * event's end and the next start), ordered by time. Times are epoch
     * millis.
     */
    public static List<String> calendarConflicts(String[] titles,
            long[] starts, long[] ends, final boolean en) {
        List<String> out = new ArrayList<String>();
        if (titles == null || starts == null || ends == null) return out;
        int n = Math.min(titles.length,
                Math.min(starts.length, ends.length));
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = Integer.valueOf(i);
        final long[] st = starts, enArr = ends;
        Arrays.sort(order, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) {
                int c = Long.compare(st[a.intValue()], st[b.intValue()]);
                if (c != 0) return c;
                return Long.compare(enArr[a.intValue()],
                        enArr[b.intValue()]);
            }
        });
        // {sortTime, message}
        List<Object[]> found = new ArrayList<Object[]>();
        for (int i = 0; i < n; i++) {
            int a = order[i].intValue();
            for (int j = i + 1; j < n; j++) {
                int b = order[j].intValue();
                if (starts[b] >= ends[a]) break; // sorted: no more overlaps
                long overlapMin = Math.max(1L,
                        (Math.min(ends[a], ends[b]) - starts[b]) / 60000L);
                String msg = en
                        ? "\"" + title(titles, a) + "\" overlaps \""
                                + title(titles, b) + "\" by "
                                + overlapMin + " min."
                        : "„" + title(titles, a) + "“ sa prekrýva s „"
                                + title(titles, b) + "“ o "
                                + overlapMin + " min.";
                found.add(new Object[]{Long.valueOf(starts[b]), msg});
            }
        }
        for (int i = 0; i + 1 < n; i++) {
            int a = order[i].intValue();
            int b = order[i + 1].intValue();
            long gapMs = starts[b] - ends[a];
            if (gapMs >= 0 && gapMs <= 15L * 60000L) {
                long gapMin = gapMs / 60000L;
                String msg = en
                        ? "Tight transfer: only " + gapMin + " min between \""
                                + title(titles, a) + "\" and \""
                                + title(titles, b) + "\"."
                        : "Tesný presun: len " + gapMin + " min medzi „"
                                + title(titles, a) + "“ a „"
                                + title(titles, b) + "“.";
                found.add(new Object[]{Long.valueOf(starts[b]), msg});
            }
        }
        Collections.sort(found, new Comparator<Object[]>() {
            @Override public int compare(Object[] x, Object[] y) {
                return Long.compare(((Long) x[0]).longValue(),
                        ((Long) y[0]).longValue());
            }
        });
        for (Object[] f : found) out.add((String) f[1]);
        return out;
    }

    private static String title(String[] titles, int i) {
        String t = titles[i];
        return t == null || t.trim().isEmpty() ? "?" : t.trim();
    }

    // ------------------------------------------- shopping / named timer

    private static final Pattern SHOP_SK = Pattern.compile(
            "^pridaj\\s+(?:na|do)\\s+(?:nakupny zoznam|nakupneho zoznamu"
                    + "|zoznam nakupov|nakup)\\s*:?\\s+(.+)$");
    private static final Pattern SHOP_SK_TAIL = Pattern.compile(
            "^pridaj\\s+(.+?)\\s+(?:na|do)\\s+(?:nakupny zoznam"
                    + "|nakupneho zoznamu|zoznam nakupov)$");
    private static final Pattern SHOP_EN = Pattern.compile(
            "^add\\s+to\\s+(?:the\\s+)?shopping list\\s*:?\\s+(.+)$");
    private static final Pattern SHOP_EN_TAIL = Pattern.compile(
            "^add\\s+(.+?)\\s+to\\s+(?:the\\s+)?shopping list$");

    /**
     * "pridaj na nákupný zoznam mlieko a chlieb" / "add to shopping list
     * milk and bread" -> items; anything else -> empty list.
     */
    public static List<String> parseShoppingAdd(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) return out;
        String folded = fold(raw.trim());
        Pattern[] pats = {SHOP_SK, SHOP_SK_TAIL, SHOP_EN, SHOP_EN_TAIL};
        String itemsPart = null;
        for (Pattern p : pats) {
            Matcher m = p.matcher(folded);
            if (m.matches()) {
                // fold() keeps Slovak text the same length, so indices map
                // back onto the original and items keep their diacritics.
                String orig = raw.trim();
                itemsPart = orig.length() == folded.length()
                        ? orig.substring(m.start(1), m.end(1))
                        : m.group(1);
                break;
            }
        }
        if (itemsPart == null) return out;
        itemsPart = itemsPart.replaceAll("[.!?]+$", "").trim();
        for (String chunk : itemsPart.split("[,;]")) {
            for (String item : chunk.split(
                    "(?iu)\\s+(?:a|aj|and)\\s+")) {
                String it = item.trim().replaceAll("[.!?]+$", "").trim();
                it = it.replaceAll("(?iu)\\s+(prosím|prosim|please)$", "")
                        .trim();
                if (!it.isEmpty()) out.add(it);
            }
        }
        return out;
    }

    private static final Map<String, Integer> NUMBER_WORDS =
            new HashMap<String, Integer>();
    static {
        String[] sk = {"jedna", "dve", "tri", "styri", "pat", "sest",
                "sedem", "osem", "devat", "desat", "jedenast", "dvanast",
                "trinast", "strnast", "patnast", "sestnast", "sedemnast",
                "osemnast", "devatnast", "dvadsat", "tridsat", "styridsat",
                "patdesiat", "sestdesiat"};
        int[] skVal = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
                16, 17, 18, 19, 20, 30, 40, 50, 60};
        for (int i = 0; i < sk.length; i++) {
            NUMBER_WORDS.put(sk[i], Integer.valueOf(skVal[i]));
        }
        NUMBER_WORDS.put("jeden", Integer.valueOf(1));
        NUMBER_WORDS.put("jednu", Integer.valueOf(1));
        NUMBER_WORDS.put("dva", Integer.valueOf(2));
        String[] enw = {"one", "two", "three", "four", "five", "six",
                "seven", "eight", "nine", "ten", "eleven", "twelve",
                "fifteen", "twenty", "thirty", "forty", "fifty", "sixty"};
        int[] enVal = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 15, 20, 30,
                40, 50, 60};
        for (int i = 0; i < enw.length; i++) {
            NUMBER_WORDS.put(enw[i], Integer.valueOf(enVal[i]));
        }
    }

    private static final Pattern TIMER = Pattern.compile(
            "^(?:nastav\\s+|set\\s+)?(?:timer|casovac|odpocet)\\s+"
                    + "(?:na\\s+|for\\s+)?(.+?)\\s+"
                    + "(\\d+(?:[.,]\\d+)?|[a-z]+)\\s*"
                    + "(minut\\w*|min|minutes|mins|sekund\\w*|sek|seconds|secs"
                    + "|hodin\\w*|hod|hours|hrs|h|s)\\b\\.?$");

    /**
     * "timer cestoviny 8 minút" / "časovač čaj 3 min" / "timer pasta 8
     * minutes" -> {name, seconds} or null.
     */
    public static String[] parseNamedTimer(String raw) {
        if (raw == null) return null;
        String folded = fold(raw.trim()).replaceAll("[.!?]+$", "").trim();
        Matcher m = TIMER.matcher(folded);
        if (!m.matches()) return null;
        String nameFolded = m.group(1).trim();
        if (nameFolded.isEmpty()) return null;
        double amount;
        String num = m.group(2);
        if (Character.isDigit(num.charAt(0))) {
            amount = Double.parseDouble(num.replace(',', '.'));
        } else {
            Integer w = NUMBER_WORDS.get(num);
            if (w == null) return null;
            amount = w.doubleValue();
        }
        String unit = m.group(3);
        long mult;
        if (unit.startsWith("sek") || unit.startsWith("sec")
                || unit.equals("s")) {
            mult = 1L;
        } else if (unit.startsWith("hod") || unit.startsWith("hour")
                || unit.equals("hrs") || unit.equals("h")) {
            mult = 3600L;
        } else {
            mult = 60L;
        }
        long seconds = Math.round(amount * mult);
        if (seconds <= 0) return null;
        String orig = raw.trim().replaceAll("[.!?]+$", "").trim();
        String name = orig.length() == folded.length()
                ? orig.substring(m.start(1), m.end(1)).trim()
                : nameFolded;
        name = name.replaceAll("(?iu)^(na|for)\\s+", "").trim();
        if (name.isEmpty()) return null;
        return new String[]{name, String.valueOf(seconds)};
    }

    // ------------------------------------------------- per-person memory

    /** Normalised storage key for a person: folded, lower, single spaces. */
    public static String personKey(String name) {
        if (name == null) return "";
        String s = fold(name).trim();
        s = s.replaceAll("[^a-z0-9 ]+", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    private static final Pattern PERSON_FACT = Pattern.compile(
            "^(?:zapamataj si|zapamataj|pamataj si|remember)"
                    + "\\s+(?:o|about)\\s+(.+?)\\s*(?::|,?\\s+ze\\s+"
                    + "|,?\\s+that\\s+)\\s*(.+)$");

    /**
     * "zapamätaj si o mame: má rada kvety" / "remember about mum: likes
     * flowers" -> {person, fact} or null.
     */
    public static String[] parsePersonFact(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        String folded = fold(trimmed);
        Matcher m = PERSON_FACT.matcher(folded);
        if (!m.matches()) return null;
        String person, fact;
        if (trimmed.length() == folded.length()) {
            person = trimmed.substring(m.start(1), m.end(1)).trim();
            fact = trimmed.substring(m.start(2), m.end(2)).trim();
        } else {
            person = m.group(1).trim();
            fact = m.group(2).trim();
        }
        fact = fact.replaceAll("[.!?]+$", "").trim();
        person = person.replaceAll("[,;:]+$", "").trim();
        if (person.isEmpty() || fact.isEmpty()) return null;
        return new String[]{person, fact};
    }

    // ------------------------------------------------------ Wake-on-LAN

    /** Parses AA:BB:CC:DD:EE:FF (also - or . separated, or bare hex). */
    private static byte[] parseMac(String mac) {
        if (mac == null) return null;
        String s = mac.trim();
        String hex;
        if (s.matches("(?i)[0-9a-f]{12}")) {
            hex = s;
        } else if (s.matches("(?i)[0-9a-f]{2}([:\\-\\.])[0-9a-f]{2}"
                + "(\\1[0-9a-f]{2}){4}")) {
            hex = s.replaceAll("[:\\-\\.]", "");
        } else if (s.matches("(?i)[0-9a-f]{4}\\.[0-9a-f]{4}\\.[0-9a-f]{4}")) {
            hex = s.replace(".", "");
        } else {
            return null;
        }
        byte[] out = new byte[6];
        for (int i = 0; i < 6; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2),
                    16);
        }
        return out;
    }

    public static boolean validMac(String mac) {
        return parseMac(mac) != null;
    }

    /** 102-byte magic packet: 6x 0xFF then the MAC repeated 16 times. */
    public static byte[] magicPacket(String mac) {
        byte[] addr = parseMac(mac);
        if (addr == null) return null;
        byte[] packet = new byte[102];
        for (int i = 0; i < 6; i++) packet[i] = (byte) 0xFF;
        for (int r = 0; r < 16; r++) {
            System.arraycopy(addr, 0, packet, 6 + r * 6, 6);
        }
        return packet;
    }

    // -------------------------------------------------------- game mode

    /**
     * importance low/normal/high. Game mode and quiet hours let only high
     * through; otherwise everything notifies.
     */
    public static boolean shouldNotify(String importance, boolean gameMode,
                                       boolean quietHours) {
        boolean high = "high".equals(norm(importance));
        if (gameMode || quietHours) return high;
        return true;
    }

    // ------------------------------------------------------ JarvisBench

    /** Fraction of passed checks, 0..1. Empty/null -> 0. */
    public static double benchScore(boolean[] results) {
        if (results == null || results.length == 0) return 0.0;
        int pass = 0;
        for (boolean r : results) if (r) pass++;
        return (double) pass / (double) results.length;
    }

    /** Candidate must beat the current model by more than the margin. */
    public static boolean betterModel(double current, double candidate,
                                      double margin) {
        double m = Math.max(0.0, margin);
        return candidate > current + m;
    }

    public static String benchVerdict(double current, double candidate,
                                      boolean en) {
        String cur = pct(current, en);
        String cand = pct(candidate, en);
        double diff = (candidate - current) * 100.0;
        String diffTxt = (diff >= 0 ? "+" : "")
                + String.format(en ? Locale.US : new Locale("sk"),
                        "%.1f", Double.valueOf(diff));
        if (candidate > current) {
            return en ? "Candidate is better: " + cand + " vs " + cur
                            + " (" + diffTxt + " points)."
                      : "Kandidát je lepší: " + cand + " oproti " + cur
                            + " (" + diffTxt + " bodu).";
        }
        if (candidate < current) {
            return en ? "Keep the current model: " + cur + " vs candidate "
                            + cand + " (" + diffTxt + " points)."
                      : "Nechaj súčasný model: " + cur + " oproti "
                            + "kandidátovi " + cand + " (" + diffTxt
                            + " bodu).";
        }
        return en ? "Tie at " + cur + "; keep the current model."
                  : "Remíza na " + cur + "; nechaj súčasný model.";
    }

    private static String pct(double score, boolean en) {
        return String.format(en ? Locale.US : new Locale("sk"), "%.1f %%",
                Double.valueOf(score * 100.0));
    }

    // ------------------------------------------------------- Deep-Vocal

    /** {pitchFactor, rateFactor}: on = deeper and slightly slower. */
    public static float[] deepVocalParams(boolean on) {
        return on ? new float[]{0.72f, 0.94f} : new float[]{1.0f, 1.0f};
    }

    /** 5-band EQ in dB: bass boost, treble cut when on; flat when off. */
    public static int[] deepVocalEq(boolean on) {
        return on ? new int[]{6, 4, 2, -2, -4} : new int[]{0, 0, 0, 0, 0};
    }

    // ----------------------------------------------------- documents Q&A

    /**
     * Splits text into chunks of at most maxChars, preferring sentence
     * boundaries, then word boundaries; a single over-long word is hard
     * split. No empty chunks.
     */
    public static List<String> chunkText(String text, int maxChars) {
        List<String> out = new ArrayList<String>();
        if (text == null || text.trim().isEmpty() || maxChars < 1) {
            return out;
        }
        List<String> units = new ArrayList<String>();
        for (String para : text.trim().split("\\n+")) {
            for (String sent : para.split("(?<=[.!?])\\s+")) {
                String u = sent.trim();
                if (!u.isEmpty()) units.add(u);
            }
        }
        StringBuilder cur = new StringBuilder();
        for (String unit : units) {
            if (unit.length() > maxChars) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                addLongUnit(out, unit, maxChars);
                continue;
            }
            if (cur.length() == 0) {
                cur.append(unit);
            } else if (cur.length() + 1 + unit.length() <= maxChars) {
                cur.append(' ').append(unit);
            } else {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(unit);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static void addLongUnit(List<String> out, String unit,
                                    int maxChars) {
        StringBuilder cur = new StringBuilder();
        for (String word : unit.split("\\s+")) {
            if (word.isEmpty()) continue;
            if (word.length() > maxChars) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                for (int i = 0; i < word.length(); i += maxChars) {
                    out.add(word.substring(i,
                            Math.min(word.length(), i + maxChars)));
                }
                continue;
            }
            if (cur.length() == 0) {
                cur.append(word);
            } else if (cur.length() + 1 + word.length() <= maxChars) {
                cur.append(' ').append(word);
            } else {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(word);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
    }

    private static final Set<String> STOPWORDS = new HashSet<String>(
            Arrays.asList("ako", "pre", "pri", "nad", "pod", "the", "and",
                    "for", "with", "what", "when", "where", "which", "ako",
                    "kedy", "kde", "ktory", "ktora", "ktore", "toto",
                    "this", "that", "from", "about"));

    /**
     * Indices of the best-matching chunks, scored by occurrences of the
     * query words (diacritics-insensitive). Only positive scores, best
     * first, at most topN.
     */
    public static List<Integer> searchChunks(String query,
            List<String> chunks, int topN) {
        List<Integer> out = new ArrayList<Integer>();
        if (query == null || chunks == null || chunks.isEmpty()
                || topN <= 0) {
            return out;
        }
        List<String> words = new ArrayList<String>();
        for (String w : fold(query).split("[^a-z0-9]+")) {
            if (w.length() >= 3 && !STOPWORDS.contains(w)
                    && !words.contains(w)) {
                words.add(w);
            }
        }
        if (words.isEmpty()) {
            for (String w : fold(query).split("[^a-z0-9]+")) {
                if (!w.isEmpty() && !words.contains(w)) words.add(w);
            }
        }
        if (words.isEmpty()) return out;
        final Map<Integer, Integer> scores = new HashMap<Integer, Integer>();
        for (int i = 0; i < chunks.size(); i++) {
            String chunk = chunks.get(i);
            if (chunk == null) continue;
            String folded = fold(chunk);
            int score = 0;
            for (String w : words) {
                score += countStem(folded, w);
            }
            if (score > 0) scores.put(Integer.valueOf(i),
                    Integer.valueOf(score));
        }
        List<Integer> idx = new ArrayList<Integer>(scores.keySet());
        Collections.sort(idx, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) {
                int c = Integer.compare(scores.get(b).intValue(),
                        scores.get(a).intValue());
                return c != 0 ? c : Integer.compare(a.intValue(),
                        b.intValue());
            }
        });
        for (int i = 0; i < idx.size() && i < topN; i++) out.add(idx.get(i));
        return out;
    }

    /**
     * Best excerpt with a source label, or an honest "not found" when no
     * chunk matches the query.
     */
    public static String docAnswer(String query, List<String> chunks,
                                   boolean en) {
        List<Integer> best = searchChunks(query, chunks, 1);
        if (best.isEmpty()) {
            return en ? "I didn't find that in the documents."
                      : "V dokumentoch som to nenašiel.";
        }
        int i = best.get(0).intValue();
        String excerpt = chunks.get(i).trim();
        if (excerpt.length() > 600) {
            excerpt = excerpt.substring(0, 600).trim() + "…";
        }
        return en ? "From the document (excerpt " + (i + 1) + "): "
                        + excerpt
                  : "Podľa dokumentu (úryvok " + (i + 1) + "): " + excerpt;
    }

    // ------------------------------------------------------------- radar

    /**
     * Compares dotted versions ("3.10" &gt; "3.9", leading "v" ignored,
     * a release beats its pre-release: "1.0" &gt; "1.0-beta").
     */
    public static int compareVersions(String a, String b) {
        String[] pa = splitVersion(a);
        String[] pb = splitVersion(b);
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            long va = i < pa.length ? leadingNumber(pa[i]) : 0L;
            long vb = i < pb.length ? leadingNumber(pb[i]) : 0L;
            if (va != vb) return va < vb ? -1 : 1;
        }
        String sa = suffix(a), sb = suffix(b);
        if (sa.isEmpty() && sb.isEmpty()) return 0;
        if (sa.isEmpty()) return 1;
        if (sb.isEmpty()) return -1;
        return sa.compareTo(sb) < 0 ? -1 : (sa.compareTo(sb) > 0 ? 1 : 0);
    }

    public static boolean isNewer(String latest, String current) {
        return compareVersions(latest, current) > 0;
    }

    private static String[] splitVersion(String v) {
        if (v == null) return new String[0];
        String s = v.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("v")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        if (s.isEmpty()) return new String[0];
        return s.split("\\.");
    }

    private static String suffix(String v) {
        if (v == null) return "";
        String s = v.trim().toLowerCase(Locale.ROOT);
        int dash = s.indexOf('-');
        if (dash < 0) return "";
        String suf = s.substring(dash + 1);
        int plus = suf.indexOf('+');
        if (plus >= 0) suf = suf.substring(0, plus);
        return suf;
    }

    private static long leadingNumber(String part) {
        long val = 0;
        boolean any = false;
        for (int i = 0; i < part.length(); i++) {
            char c = part.charAt(i);
            if (!Character.isDigit(c)) break;
            val = val * 10 + (c - '0');
            any = true;
        }
        return any ? val : 0L;
    }

    // ------------------------------------------------------ who is calling

    public static String callerAnnounce(String name, boolean en) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) {
            return en ? "An unknown number is calling you."
                      : "Volá ti neznáme číslo.";
        }
        return en ? n + " is calling you." : "Volá ti " + n + ".";
    }

    // ----------------------------------------------------------- advisor

    private static final String[] SMART_HINTS = {
        "analyz", "porovnaj", "compare", "vysvetli", "explain", "navrhni",
        "design", "strateg", "plan", "preco", "why", "ako funguje",
        "how does", "how do", "zhrn", "summar", "napis", "write",
        "vytvor", "create", "kod", "code", "program", "vyskum",
        "research", "rozhodni", "decide", "vyhodnot", "evaluate",
        "preloz cely", "translate the whole", "esej", "essay"
    };

    /** "smart" for long or analytical requests, "fast" otherwise. */
    public static String advisorTier(String request) {
        if (request == null || request.trim().isEmpty()) return "fast";
        String s = request.trim();
        int words = s.split("\\s+").length;
        if (s.length() > 160 || words > 25) return "smart";
        String folded = fold(s);
        for (String hint : SMART_HINTS) {
            if (Pattern.compile("\\b" + Pattern.quote(hint))
                    .matcher(folded).find()) {
                return "smart";
            }
        }
        return "fast";
    }

    // ---------------------------------------------------- agent activity

    /** Encodes {time,title,detail,verdict} entries, same escaping as tasks. */
    public static String encodeActivity(List<String[]> entries) {
        if (entries == null || entries.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (String[] e : entries) {
            if (e == null) continue;
            String[] f = new String[4];
            for (int i = 0; i < 4; i++) {
                f[i] = i < e.length ? e[i] : "";
            }
            if (b.length() > 0) b.append('\n');
            b.append(joinRecord(f));
        }
        return b.toString();
    }

    public static List<String[]> decodeActivity(String encoded) {
        List<String[]> out = new ArrayList<String[]>();
        if (encoded == null || encoded.trim().isEmpty()) return out;
        for (String line : encoded.split("\n", -1)) {
            if (line.isEmpty()) continue;
            List<String> f = splitRecord(line);
            String[] e = new String[4];
            for (int i = 0; i < 4; i++) {
                e[i] = i < f.size() ? f.get(i) : "";
            }
            out.add(e);
        }
        return out;
    }

    // ---------------------------------------------------------------- TV

    /** IPv4 or hostname validation (no scheme, port or spaces). */
    public static boolean validTvHost(String host) {
        if (host == null) return false;
        String h = host.trim();
        if (h.isEmpty() || h.length() > 253) return false;
        if (h.contains(" ") || h.contains("/") || h.contains(":")
                || h.contains("_")) {
            return false;
        }
        if (h.matches("[0-9.]+")) {
            String[] octets = h.split("\\.", -1);
            if (octets.length != 4) return false;
            for (String o : octets) {
                if (o.isEmpty() || o.length() > 3) return false;
                int v = Integer.parseInt(o);
                if (v < 0 || v > 255) return false;
            }
            return true;
        }
        String[] labels = h.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return false;
            if (!label.matches("[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?")) {
                return false;
            }
        }
        return true;
    }

    /** Maps a friendly key name to an Android TV remote KEYCODE name. */
    public static String tvKeyCommand(String key) {
        if (key == null) return "";
        String k = key.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\-]+", "_");
        if ("power".equals(k)) return "KEYCODE_POWER";
        if ("volume_up".equals(k) || "vol_up".equals(k)) {
            return "KEYCODE_VOLUME_UP";
        }
        if ("volume_down".equals(k) || "vol_down".equals(k)) {
            return "KEYCODE_VOLUME_DOWN";
        }
        if ("mute".equals(k)) return "KEYCODE_VOLUME_MUTE";
        if ("home".equals(k)) return "KEYCODE_HOME";
        if ("back".equals(k)) return "KEYCODE_BACK";
        if ("ok".equals(k) || "enter".equals(k) || "select".equals(k)) {
            return "KEYCODE_DPAD_CENTER";
        }
        if ("up".equals(k)) return "KEYCODE_DPAD_UP";
        if ("down".equals(k)) return "KEYCODE_DPAD_DOWN";
        if ("left".equals(k)) return "KEYCODE_DPAD_LEFT";
        if ("right".equals(k)) return "KEYCODE_DPAD_RIGHT";
        return "";
    }

    // ------------------------------------------------------------ helpers

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static long parseLong(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (b.length() > 0) b.append(sep);
            b.append(p);
        }
        return b.toString();
    }

    /** Lowercase + strip diacritics. Slovak text keeps its length. */
    private static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) {
                continue;
            }
            b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    private static boolean containsWord(String folded, String word) {
        return countWord(folded, word) > 0;
    }

    /** Occurrences of a query word, tolerant of Slovak inflection:
     *  "kava" also matches "kavu", "dokument" matches "dokumentoch". */
    private static int countStem(String folded, String word) {
        if (word.length() < 4) return countWord(folded, word);
        String stem = word.substring(0, word.length() - 1);
        int count = 0, from = 0;
        while (true) {
            int idx = folded.indexOf(stem, from);
            if (idx < 0) break;
            boolean leftOk = idx == 0
                    || !Character.isLetterOrDigit(folded.charAt(idx - 1));
            if (leftOk) count++;
            from = idx + stem.length();
        }
        return count;
    }

    private static int countWord(String folded, String word) {
        int count = 0;
        int from = 0;
        while (true) {
            int idx = folded.indexOf(word, from);
            if (idx < 0) break;
            boolean leftOk = idx == 0
                    || !Character.isLetterOrDigit(folded.charAt(idx - 1));
            int end = idx + word.length();
            boolean rightOk = end >= folded.length()
                    || !Character.isLetterOrDigit(folded.charAt(end));
            if (leftOk && rightOk) count++;
            from = idx + 1;
        }
        return count;
    }
}
