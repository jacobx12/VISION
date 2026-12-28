package sk.vision.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Proactivity+ (v2.8): monitor logic, grouping, quiet hours,
 *  dedup/cooldown, habit routine suggestions, deep-research citation
 *  verification and hand-gesture motion classification. Pure logic,
 *  unit-testable; Android parts live in MonitorReceiver/ProactiveUi.
 *  Nothing here executes or sends anything — events become „Mám
 *  návrh“ cards / notifications that Používateľ approves. */
public final class Proactive {
    private Proactive() {}

    public static final int URG_LOW = 0, URG_NORMAL = 1, URG_HIGH = 2;

    public static final class Event {
        public final String kind, title, body, command, dedupKey;
        public final int urgency;
        public Event(String kind, String title, String body,
                     String command, int urgency, String dedupKey) {
            this.kind = kind; this.title = title; this.body = body;
            this.command = command; this.urgency = urgency;
            this.dedupKey = dedupKey;
        }
    }

    /** Snapshot of real data the monitor evaluated. -1 = unknown. */
    public static final class Inputs {
        public long now;
        public int remindersSoon;      // within 60 min
        public int remindersOverdue;
        public String nextReminder = "";
        public int openProjects;
        public int batteryPct = -1;
        public boolean charging;
        public boolean rainLikely;
        public int unreadMail = -1;
        public int notifications = -1;
        public boolean githubChanges;
        public String priceAlert = "";   // filled when target reached
        public String topicAlert = "";
        public int awayDone;
    }

    /** level: off/low/normal/high. Returns grouped, capped events. */
    public static List<Event> evaluate(Inputs in, String level, boolean en) {
        List<Event> out = new ArrayList<>();
        if (in == null || level == null || "off".equals(level)) return out;
        boolean low = "low".equals(level);
        if (in.remindersOverdue > 0) {
            out.add(new Event("deadline",
                en ? "Overdue reminder" : "Zmeškaná pripomienka",
                (en ? in.remindersOverdue + " reminder(s) overdue. "
                    : in.remindersOverdue + " pripomienka/y po termíne. ")
                    + in.nextReminder,
                "briefing", URG_HIGH, "overdue"));
        } else if (in.remindersSoon > 0) {
            out.add(new Event("deadline",
                en ? "Deadline soon" : "Termín čoskoro",
                (en ? "Within an hour: " : "Do hodiny: ") + in.nextReminder,
                "briefing", URG_HIGH, "soon:" + in.nextReminder));
        }
        if (!in.priceAlert.isEmpty()) {
            out.add(new Event("price",
                en ? "Price target reached" : "Cena dosiahla cieľ",
                in.priceAlert, en ? "price watch" : "sledovanie cien",
                URG_NORMAL, "price:" + in.priceAlert));
        }
        if (in.batteryPct >= 0 && in.batteryPct <= 15 && !in.charging) {
            out.add(new Event("battery",
                en ? "Battery low" : "Slabá batéria",
                en ? "Battery at " + in.batteryPct + " %. Plug in the charger."
                   : "Batéria na " + in.batteryPct + " %. Pripoj nabíjačku.",
                en ? "chill mode" : "režim chill", URG_NORMAL, "battery"));
        }
        if (low) return cap(out, 2);
        if (in.unreadMail > 0) {
            out.add(new Event("mail",
                en ? "New e-mails" : "Nové maily",
                en ? in.unreadMail + " unread. Summarise and draft replies?"
                   : in.unreadMail + " neprečítaných. Zhrnúť a pripraviť odpovede?",
                en ? "check my emails and tasks and propose a plan"
                   : "skontroluj maily a úlohy a navrhni plán",
                URG_NORMAL, "mail:" + in.unreadMail));
        }
        if (!in.topicAlert.isEmpty()) {
            out.add(new Event("topic",
                en ? "Watched topic" : "Sledovaná téma", in.topicAlert,
                en ? "topic watch" : "sledovanie tem",
                URG_LOW, "topic:" + in.topicAlert));
        }
        if (in.githubChanges) {
            out.add(new Event("github",
                en ? "GitHub changes" : "GitHub zmeny",
                en ? "Watched repositories changed. Show what is new?"
                   : "Sledované repozitáre sa zmenili. Ukázať novinky?",
                en ? "my repositories" : "moje repozitare",
                URG_LOW, "github"));
        }
        if (in.rainLikely) {
            out.add(new Event("weather",
                en ? "Rain likely" : "Pravdepodobne dážď",
                en ? "Take an umbrella. Show hourly forecast?"
                   : "Vezmi dáždnik. Ukázať hodinovú predpoveď?",
                en ? "weather" : "počasie", URG_LOW, "rain"));
        }
        if (in.notifications >= 5) {
            out.add(new Event("notifications",
                en ? "Notifications piling up" : "Hromadia sa notifikácie",
                en ? in.notifications + " notifications. Summarise them?"
                   : in.notifications + " notifikácií. Zhrnúť ich?",
                en ? "my notifications" : "moje notifikácie",
                URG_LOW, "notif"));
        }
        if (in.awayDone > 0) {
            out.add(new Event("away",
                en ? "Work while away done" : "Práca kým si bol preč hotová",
                en ? in.awayDone + " background task(s) finished. Report in Two messages."
                   : in.awayDone + " úloha/y na pozadí hotová/é. Report v Dvoch správach.",
                en ? "two messages" : "dve spravy", URG_NORMAL, "away"));
        }
        if ("high".equals(level) && in.openProjects > 0) {
            out.add(new Event("projects",
                en ? "Open projects" : "Otvorené projekty",
                en ? in.openProjects + " open. Propose an order for today?"
                   : in.openProjects + " otvorených. Navrhnúť poradie na dnes?",
                en ? "what would you suggest for today"
                   : "čo by si mi dnes navrhol",
                URG_LOW, "projects"));
        }
        return cap(out, "high".equals(level) ? 6 : 4);
    }

    private static List<Event> cap(List<Event> in, int max) {
        // highest urgency first, stable within urgency
        List<Event> sorted = new ArrayList<>(in);
        sorted.sort((a, b) -> Integer.compare(b.urgency, a.urgency));
        return sorted.size() <= max ? sorted
                : new ArrayList<>(sorted.subList(0, max));
    }

    /** Quiet hours [from,to) wrapping midnight; from==to = never. */
    public static boolean inQuietHours(int hour, int from, int to) {
        if (from == to) return false;
        if (from < to) return hour >= from && hour < to;
        return hour >= from || hour < to;
    }

    /** Filter events already shown within cooldown. seenLog lines:
     *  dedupKey|epochMillis, newest first. */
    public static List<Event> fresh(List<Event> events, String seenLog,
                                    long now, long cooldownMs) {
        Map<String, Long> seen = new LinkedHashMap<>();
        if (seenLog != null) {
            for (String line : seenLog.split("\n")) {
                int i = line.lastIndexOf('|');
                if (i <= 0) continue;
                try {
                    seen.put(line.substring(0, i),
                            Long.parseLong(line.substring(i + 1).trim()));
                } catch (Exception ignored) {}
            }
        }
        List<Event> out = new ArrayList<>();
        for (Event e : events) {
            Long at = seen.get(e.dedupKey);
            if (at == null || now - at >= cooldownMs) out.add(e);
        }
        return out;
    }

    public static String markSeen(String seenLog, List<Event> events,
                                  long now) {
        StringBuilder sb = new StringBuilder();
        for (Event e : events) {
            sb.append(e.dedupKey.replace("\n", " ")).append('|')
              .append(now).append('\n');
        }
        if (seenLog != null) sb.append(seenLog);
        String[] lines = sb.toString().split("\n");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, 100); i++) {
            if (lines[i].isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(lines[i]);
        }
        return out.toString();
    }

    /** Group events into one notification text (no spam). */
    public static String groupedText(List<Event> events, boolean en) {
        if (events.isEmpty()) return "";
        if (events.size() == 1) {
            Event e = events.get(0);
            return e.title + ": " + e.body;
        }
        StringBuilder sb = new StringBuilder(en
                ? events.size() + " things need you:\n"
                : events.size() + " vecí ťa potrebuje:\n");
        for (Event e : events) {
            sb.append("• ").append(e.title).append(" — ")
              .append(e.body).append('\n');
        }
        return sb.toString().trim();
    }

    // ---------- habit routine suggestions ----------
    /** From Learning log (scope|action|ok|detail): actions that
     *  succeeded 3+ times become routine proposals Používateľ approves. */
    public static List<String> habitRoutines(String learnLog, boolean en) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (learnLog != null) {
            for (String line : learnLog.split("\n")) {
                String[] p = line.split("\\|", 4);
                if (p.length < 3 || !"ok".equals(p[2])) continue;
                String key = p[0] + ": " + p[1];
                counts.put(key, counts.containsKey(key)
                        ? counts.get(key) + 1 : 1);
            }
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() >= 3) {
                out.add(en
                    ? "You often do „" + e.getKey() + "“ (" + e.getValue()
                      + "×). Make it a routine?"
                    : "Často robíš „" + e.getKey() + "“ (" + e.getValue()
                      + "×). Urobiť z toho rutinu?");
            }
        }
        return out;
    }

    // ---------- deep research citation verification ----------
    public static final class CitationCheck {
        public int total, verified;
        public final List<String> unverified = new ArrayList<>();
    }

    private static String norm(String s) {
        return Commands.fold(s == null ? "" : s)
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ").trim();
    }

    /** Verify „quoted claims“ in an AI report against source corpus.
     *  A quote counts verified when its normalized text (or a long
     *  prefix of it) appears in the normalized corpus. */
    public static CitationCheck verifyCitations(String report,
                                                String corpus) {
        CitationCheck cc = new CitationCheck();
        if (report == null) return cc;
        String hay = norm(corpus);
        Matcher m = Pattern.compile("[„\"“]([^„\"“”]{12,})[\"“”]")
                .matcher(report);
        while (m.find()) {
            String quote = m.group(1).trim();
            String nq = norm(quote);
            if (nq.length() < 12) continue;
            cc.total++;
            String probe = nq.length() > 60 ? nq.substring(0, 60) : nq;
            if (hay.contains(probe)) cc.verified++;
            else cc.unverified.add(quote);
        }
        return cc;
    }

    public static String citationVerdict(CitationCheck cc, boolean en) {
        if (cc.total == 0) {
            return en ? "Citations: no quoted claims to verify — treat "
                      + "the summary as unverified."
                    : "Citácie: žiadne citované tvrdenia na overenie — "
                      + "zhrnutie ber ako neoverené.";
        }
        StringBuilder sb = new StringBuilder(en
                ? "Citations verified " + cc.verified + "/" + cc.total
                : "Citácie overené " + cc.verified + "/" + cc.total);
        if (!cc.unverified.isEmpty()) {
            sb.append(en ? ". Unverified: " : ". Neoverené: ");
            for (int i = 0; i < cc.unverified.size() && i < 3; i++) {
                if (i > 0) sb.append("; ");
                sb.append("„").append(cc.unverified.get(i)).append("“");
            }
        }
        sb.append('.');
        return sb.toString();
    }

    // ---------- hand gesture motion classification ----------
    public enum Gesture { NONE, WAVE, PALM_HOLD, SWIPE_LEFT, SWIPE_RIGHT }

    /** Classify from motion centroids (x,y in 0..1) sampled over
     *  ~1 s of front-camera frames. Wave = repeated direction
     *  changes; palm hold = large motion area then still; swipe =
     *  one strong horizontal move. Honest basic motion detection,
     *  not ML hand tracking. */
    public static Gesture classifyGesture(List<double[]> centroids,
                                          List<Double> areas) {
        if (centroids == null || centroids.size() < 6) return Gesture.NONE;
        int dirChanges = 0;
        int lastDir = 0;
        double minX = 1, maxX = 0, path = 0;
        for (int i = 1; i < centroids.size(); i++) {
            double dx = centroids.get(i)[0] - centroids.get(i - 1)[0];
            path += Math.abs(dx);
            minX = Math.min(minX, centroids.get(i)[0]);
            maxX = Math.max(maxX, centroids.get(i)[0]);
            int dir = dx > 0.02 ? 1 : (dx < -0.02 ? -1 : 0);
            if (dir != 0 && lastDir != 0 && dir != lastDir) dirChanges++;
            if (dir != 0) lastDir = dir;
        }
        double range = maxX - minX;
        double startX = centroids.get(0)[0];
        double endX = centroids.get(centroids.size() - 1)[0];
        if (dirChanges >= 3 && range > 0.15) return Gesture.WAVE;
        if (Math.abs(endX - startX) > 0.35 && dirChanges <= 1) {
            return endX > startX ? Gesture.SWIPE_RIGHT
                                  : Gesture.SWIPE_LEFT;
        }
        if (areas != null && areas.size() >= 6) {
            double maxArea = 0;
            for (double a : areas) maxArea = Math.max(maxArea, a);
            double lastArea = areas.get(areas.size() - 1);
            if (maxArea > 0.25 && lastArea > 0.2 && path < 0.2) {
                return Gesture.PALM_HOLD;
            }
        }
        return Gesture.NONE;
    }

    /** Remaining Jarvis-pattern items after 2.8, honestly. */
    public static String remainingPattern(boolean en) {
        return en
            ? "Still missing from the VISION pattern: offline recording "
              + "transcription, full English localization, PC pairing "
              + "(mouse/keyboard via a PC agent) and a real phone call "
              + "from the assistant (needs a paid number/service). "
              + "Voice ID and gestures in 2.8 are on-device and "
              + "experimental — test them before trusting them."
            : "Z VISION vzoru ešte chýba: offline prepis nahrávok, plná "
              + "anglická lokalizácia, párovanie s PC (myš/klávesnica "
              + "cez PC agenta) a reálny telefónny hovor od asistenta "
              + "(treba platené číslo/službu). Voice ID a gestá v 2.8 "
              + "sú v telefóne a experimentálne — otestuj ich, kým im "
              + "budeš veriť.";
    }
}
