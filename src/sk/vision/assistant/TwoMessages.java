package sk.vision.assistant;

import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** „Dve správy" (3.8) — pure report logic, no Android deps.
 *
 *  This is NOT web news. It is the report of what happened while
 *  Používateľ was away, in the Jarvis sense:
 *   - BAD  = what came in / went wrong / is pressing: unread mail,
 *            notifications, missed or near deadlines, open tasks
 *            that are due, failed jobs, connector errors, Sentry
 *            findings, critically low battery.
 *   - GOOD = what Ultron itself did or finished while he was away:
 *            background/away tasks completed, research, drafts and
 *            proposals prepared, monitor/maintenance actually run,
 *            a watched price reaching its target, a watched repo
 *            changing.
 *   - DECISIONS = what is waiting for the user's decision (proposals,
 *            queued work, confirmations).
 *
 *  Filler is refused by construction: weather, "battery OK", fact
 *  counts, "routine is on", an empty calendar, an empty inbox and
 *  web headlines / watched topics never enter the report (headlines
 *  belong to the optional part of the briefing, not here). When a
 *  side is empty the report says so honestly and names the sources
 *  that were actually checked. Nothing is invented. */
public final class TwoMessages {
    private TwoMessages() {}

    public enum Choice { NONE, GOOD, BAD, BOTH }

    // Item kinds. Only whitelisted kinds may enter a report.
    public static final String MAIL = "mail";
    public static final String NOTIFICATION = "notification";
    public static final String DEADLINE = "deadline";
    public static final String TASK_OPEN = "task_open";
    public static final String FAILED = "failed";
    public static final String ERROR = "error";
    public static final String SENTRY = "sentry";
    public static final String BATTERY_LOW = "battery_low";
    public static final String DONE = "done";
    public static final String RESEARCH = "research";
    public static final String DRAFT = "draft";
    public static final String PROPOSAL = "proposal";
    public static final String MONITOR = "monitor";
    public static final String PRICE = "price";
    public static final String CHANGE = "change";
    public static final String DECISION = "decision";

    private static final Set<String> BAD_KINDS = new HashSet<>();
    private static final Set<String> GOOD_KINDS = new HashSet<>();
    static {
        Collections.addAll(BAD_KINDS, MAIL, NOTIFICATION, DEADLINE,
                TASK_OPEN, FAILED, ERROR, SENTRY, BATTERY_LOW);
        Collections.addAll(GOOD_KINDS, DONE, RESEARCH, DRAFT, PROPOSAL,
                MONITOR, PRICE, CHANGE);
    }

    public static final class Item {
        public final String kind;
        public final String text;
        public final long at;
        public final int priority; // higher = more pressing / important
        public Item(String kind, String text, long at, int priority) {
            this.kind = kind == null ? "" : kind;
            this.text = text == null ? "" : text.trim();
            this.at = at;
            this.priority = priority;
        }
    }

    public static final class Report {
        public final List<Item> bad = new ArrayList<>();
        public final List<Item> good = new ArrayList<>();
        public final List<Item> decisions = new ArrayList<>();
        public final List<String> checked = new ArrayList<>();
        public final List<String> unavailable = new ArrayList<>();
        public int badOverflow, goodOverflow;
        public long since, now;
        public boolean en, formal;

        /** Exact opening, spoken and in chat. */
        public String intro() {
            if (en) return "I have two messages. "
                    + "Which would you like to hear first?";
            return formal
                    ? "Mám dve správy. Ktorú chcete počuť prvú?"
                    : "Mám dve správy. Ktorú chceš počuť prvú?";
        }

        /** Spoken/chat opening: exact question plus a short count
         *  summary, so the voice report always says what is in
         *  the bad and the good message before asking. */
        public String summaryIntro() {
            if (en) {
                return "I have two messages. The bad one has "
                        + bad.size() + " item(s), the good one "
                        + good.size()
                        + (decisions.isEmpty() ? ""
                            : ", and " + decisions.size()
                              + " thing(s) wait for your decision")
                        + ". Which would you like to hear first?";
            }
            return "Mám dve správy. Zlá má " + bad.size()
                    + " položiek, dobrá " + good.size()
                    + (decisions.isEmpty() ? ""
                        : " a na tvoje rozhodnutie čaká "
                          + decisions.size())
                    + ". " + (formal ? "Ktorú chcete počuť prvú?"
                                     : "Ktorú chceš počuť prvú?");
        }

        public String periodLabel() {
            SimpleDateFormat df = new SimpleDateFormat(
                    sameDay(since, now) ? "HH:mm" : "dd.MM. HH:mm",
                    Locale.forLanguageTag(en ? "en" : "sk"));
            String when = df.format(new Date(since));
            return en ? "Report of what happened while you were away, since "
                            + when + "."
                      : "Report, čo sa udialo, kým si bol preč, od "
                            + when + ".";
        }

        public String badText() { return badText(true); }

        public String badText(boolean withDecisions) {
            StringBuilder sb = new StringBuilder(en ? "Bad news. "
                    : "Zlá správa. ");
            if (bad.isEmpty()) {
                sb.append(en
                    ? "Honestly, I have no bad news: while you were away "
                      + "nothing bad came in, and I found no problem and "
                      + "no pressing deadline."
                    : "Úprimne, zlú správu nemám: kým si bol preč, nič "
                      + "zlé neprišlo a nenašiel som problém ani termín, "
                      + "ktorý by ťa tlačil.");
                sb.append(checkedLine());
            } else {
                sb.append(en ? "This came in or needs attention:\n"
                             : "Toto prišlo alebo si pýta pozornosť:\n");
                appendItems(sb, bad, badOverflow);
            }
            if (withDecisions) sb.append(decisionsText());
            return sb.toString().trim();
        }

        public String goodText() { return goodText(true); }

        public String goodText(boolean withDecisions) {
            StringBuilder sb = new StringBuilder(en ? "Good news. "
                    : "Dobrá správa. ");
            if (good.isEmpty()) {
                sb.append(en
                    ? "Honestly, I have no good news yet: while you were "
                      + "away I finished nothing on my own. Give me work "
                      + "for next time, for example „while I am away, "
                      + "prepare…“, and I will report the result here."
                    : "Úprimne, dobrú správu zatiaľ nemám: kým si bol "
                      + "preč, nič som sám nedokončil. Zadaj mi prácu na "
                      + "nabudúce, napríklad „kým budem preč, priprav…“, "
                      + "a výsledok ti ohlásim tu.");
                sb.append(checkedLine());
            } else {
                sb.append(en ? "This is what I did or finished meanwhile:\n"
                             : "Toto som medzitým urobil alebo dokončil:\n");
                appendItems(sb, good, goodOverflow);
            }
            if (withDecisions) sb.append(decisionsText());
            return sb.toString().trim();
        }

        public String bothText() {
            return badText(false) + "\n\n" + goodText(true);
        }

        public String decisionsText() {
            if (decisions.isEmpty()) return "";
            StringBuilder sb = new StringBuilder(en
                    ? "\nWaiting for your decision:\n"
                    : "\nČaká na tvoje rozhodnutie:\n");
            appendItems(sb, decisions, 0);
            return sb.toString();
        }

        private String checkedLine() {
            if (checked.isEmpty() && unavailable.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            if (!checked.isEmpty()) {
                sb.append(en ? " I checked: " : " Skontroloval som: ")
                  .append(join(checked)).append('.');
            }
            if (!unavailable.isEmpty()) {
                sb.append(en ? " Not connected, so I could not check: "
                             : " Nepripojené, takže som nemohol skontrolovať: ")
                  .append(join(unavailable)).append('.');
            }
            return sb.toString();
        }

        private void appendItems(StringBuilder sb, List<Item> items,
                                 int overflow) {
            for (Item it : items) sb.append("• ").append(it.text)
                    .append('\n');
            if (overflow > 0) {
                sb.append(en ? "• …and " + overflow + " more.\n"
                             : "• …a ďalších " + overflow + ".\n");
            }
        }
    }

    private static boolean sameDay(long a, long b) {
        SimpleDateFormat df = new SimpleDateFormat("yyyyMMdd",
                Locale.ROOT);
        return df.format(new Date(a)).equals(df.format(new Date(b)));
    }

    private static String join(List<String> xs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < xs.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(xs.get(i));
        }
        return sb.toString();
    }

    /** Builds the report from collected items. Unknown/filler kinds
     *  are dropped, duplicates removed, each side sorted by priority
     *  then recency and capped (overflow is counted, not hidden). */
    public static Report build(List<Item> items, List<String> checked,
                               List<String> unavailable, long since,
                               long now, boolean en, boolean formal) {
        Report r = new Report();
        r.since = since; r.now = now; r.en = en; r.formal = formal;
        if (checked != null) r.checked.addAll(checked);
        if (unavailable != null) r.unavailable.addAll(unavailable);
        Set<String> seen = new HashSet<>();
        List<Item> bad = new ArrayList<>(), good = new ArrayList<>();
        if (items != null) {
            for (Item it : items) {
                if (it == null || it.text.isEmpty()) continue;
                if (isFiller(it.text)) continue;
                String key = fold(it.text);
                if (!seen.add(key)) continue;
                if (BAD_KINDS.contains(it.kind)) bad.add(it);
                else if (GOOD_KINDS.contains(it.kind)) good.add(it);
                else if (DECISION.equals(it.kind)) r.decisions.add(it);
                // anything else (weather, news, topics, status filler)
                // is not part of Dve správy and is dropped
            }
        }
        sort(bad); sort(good); sort(r.decisions);
        r.badOverflow = cap(bad, r.bad, 10);
        r.goodOverflow = cap(good, r.good, 10);
        cap(r.decisions, new ArrayList<Item>(), 0); // no-op, clarity
        while (r.decisions.size() > 6) {
            r.decisions.remove(r.decisions.size() - 1);
        }
        return r;
    }

    private static void sort(List<Item> xs) {
        Collections.sort(xs, (a, b) -> {
            if (a.priority != b.priority) {
                return Integer.compare(b.priority, a.priority);
            }
            return Long.compare(b.at, a.at);
        });
    }

    private static int cap(List<Item> from, List<Item> to, int max) {
        int overflow = Math.max(0, from.size() - max);
        for (int i = 0; i < Math.min(max, from.size()); i++) {
            to.add(from.get(i));
        }
        return overflow;
    }

    /** Status filler that must never be dressed up as a message. */
    public static boolean isFiller(String text) {
        String f = fold(text);
        String[] filler = {
            "bateria v poriadku", "battery is fine", "battery ok",
            "pocasie:", "weather:", "ziadne udalosti",
            "no events", "ziadne neprecitane maily",
            "no unread e-mails", "no unread emails",
            "v pamati mam", "ranny briefing je zapnuty",
            "sledovane temy", "watched topics", "ceny pod kontrolou",
            "prices under control", "ziadna cudzia appka",
            "no foreign app", "hotovych uloh/projektov",
            "nedokoncnych uloh", "nedokoncnenych uloh",
            "dve spravy zostavene",
        };
        for (String x : filler) if (f.contains(x)) return true;
        return false;
    }

    /** Classifies one outcome-log entry, or null when it is routine
     *  noise (volume, flashlight, language switch, …) that does not
     *  belong in the report. status: hotové / zlyhalo / neoverené. */
    public static Item fromLog(String status, String text, long at,
                               boolean en) {
        if (text == null || text.trim().isEmpty()) return null;
        String f = fold(text);
        String[] noise = {
            "hlasitost", "baterka", "jazyk prepnut", "modul ",
            "rutina ", "tiche hodiny", "dve spravy", "profil pouzivatela",
            "vygenerovane heslo", "pin ", "cache vycistena",
            "rezim:", "prichadzajuci hovor", "tts", "stt",
            "pridane do pamate", "do pamate ulozene", "pamat vymazana",
            "identita a mesto", "kluc ulozeny", "kluc odstraneny",
            "konektor ", "nastaven", "zapnut", "vypnut",
            "appka otvorena", "otvorena appka", "casovac",
            "pripomienka nastavena", "monitor: nic nove",
            "monitor: nothing new", "sentry prehlad",
            "prichadzajuci", "zdielany text", "hlasovy",
            "volume", "flashlight", "language switched",
        };
        for (String n : noise) if (f.contains(n)) return null;
        String st = fold(status == null ? "" : status);
        if (st.contains("zlyhal") || st.contains("failed")) {
            return new Item(FAILED, (en ? "Something failed: "
                    : "Niečo zlyhalo: ") + text.trim(), at, 70);
        }
        if (st.contains("neoveren") || st.contains("unverified")) {
            if (containsAny(f, "cak", "potvrd", "navrh", "schval",
                    "confirm", "approve", "waiting", "proposal")) {
                return new Item(DECISION, text.trim(), at, 50);
            }
            return null;
        }
        // hotové: only work Ultron actually did counts as good news
        if (containsAny(f, "vyskum", "research", "navrh", "draft",
                "udrzba", "maintenance", "monitor:", "fronta",
                "agent", "protokol", "export", "dokonc",
                "pripraven", "zhrnut", "summary", "kontrola",
                "check", "odoslan", "sent", "vytvoren", "created",
                "web", "faktura", "invoice", "preklad",
                "translation", "nahravka", "recording")) {
            return new Item(DONE, (en ? "I did this: " : "Urobil som: ")
                    + text.trim(), at, 40);
        }
        return null;
    }

    private static boolean containsAny(String f, String... xs) {
        for (String x : xs) if (f.contains(x)) return true;
        return false;
    }

    /** Which message Používateľ asked for. Understands Slovak with and
     *  without diacritics and English: dobrú/zlú, dobrá/zlá,
     *  „najprv zlú", „nie dobrú, zlú", „obe", good/bad, „bad one
     *  first", „both". Token based, so „zle" inside another word or
     *  a greeting („dobrý deň") never triggers a choice. */
    public static Choice choice(String raw) {
        if (raw == null) return Choice.NONE;
        String f = " " + fold(raw).replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ") + " ";
        if (containsAny(f, " obe ", " oboje ", " obidve ", " both ",
                " vsetky ", " all of them ", " je mi to jedno ",
                " neviem ", " jedno ")) {
            // „neviem / je mi jedno" = start with the bad one, the
            // caller then offers the good one
            if (containsAny(f, " obe ", " oboje ", " obidve ",
                    " both ", " vsetky ", " all of them ")) {
                return Choice.BOTH;
            }
            return Choice.BAD;
        }
        int goodAt = firstIndex(f, " dobru ", " dobra ", " dobre ",
                " dobrej ", " dobruu ", " good ");
        int badAt = firstIndex(f, " zlu ", " zla ", " zle ", " zlej ",
                " bad ");
        if (goodAt < 0 && badAt < 0) return Choice.NONE;
        if (goodAt >= 0 && badAt >= 0) {
            // „nie dobrú, zlú" / „not the good one, the bad"
            String beforeFirst = f.substring(0,
                    Math.min(goodAt, badAt)) + " ";
            if (containsAny(beforeFirst, " nie ", " not ", " nechcem ",
                    " dont ", " don t ")) {
                return goodAt < badAt ? Choice.BAD : Choice.GOOD;
            }
            // „dobrú aj zlú" = both; otherwise the first named wins
            String between = f.substring(Math.min(goodAt, badAt),
                    Math.max(goodAt, badAt)) + " ";
            if (containsAny(between, " aj ", " and ", " i ")) {
                return Choice.BOTH;
            }
            return goodAt < badAt ? Choice.GOOD : Choice.BAD;
        }
        return goodAt >= 0 ? Choice.GOOD : Choice.BAD;
    }

    private static int firstIndex(String f, String... tokens) {
        int best = -1;
        for (String t : tokens) {
            int i = f.indexOf(t);
            if (i >= 0 && (best < 0 || i < best)) best = i;
        }
        return best;
    }

    /** Diacritics-free lowercase, same folding as Commands.fold. */
    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).trim();
    }
}
