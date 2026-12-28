package sk.vision.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 6.3 Viac NVIDIA agentov naraz: pure logic (no Android).
 *
 *  Používateľ chce NVIDIA free modely zo screenshotov používať viac
 *  naraz. Tím spustí 4–6 NVIDIA chat agentov paralelne, každý
 *  má vlastnú rolu a vlastný uhol úlohy (hlavné riešenie,
 *  alternatíva, checklist/riziká, dizajn/obsah, detail/kód,
 *  kontrola). Keď model narazí na limit (429) alebo chybu,
 *  dostane cooldown a jeho líniu prevezme náhradný agent
 *  z rezervy — práca sa nestratí. Výsledky sa porovnajú:
 *  lokálne skóre úplnosti (úprimne označené ako odhad) plus
 *  Kontrolór, ktorý vyberie najlepší a povie prečo.
 *  Špecializované modely (nie chat) do paralelného chatu
 *  nikdy nejdú; neznáme ID len po overení katalógom/Testom
 *  (rieši NvidiaAgents.pickForTask). Kľúč zostáva len
 *  v appke šifrovane, agenti len navrhujú text. */
public final class NvidiaParallel {
    private NvidiaParallel() {}

    public static final int MIN = 4;
    public static final int MAX = 6;
    public static final int DEFAULT = 5;
    /** Replacements per lane when a model hits limit/error. */
    public static final int MAX_ROTATIONS = 2;

    public static int clampCount(int n) {
        if (n < MIN) return MIN;
        if (n > MAX) return MAX;
        return n;
    }

    /** Distinct work angle per parallel lane, so 4–6 agents do
     *  not write the same thing six times. */
    public static String laneTitle(int lane, boolean en) {
        switch (lane) {
            case 0: return en ? "Main solution" : "Hlavné riešenie";
            case 1: return en ? "Alternative approach"
                    : "Alternatívny prístup";
            case 2: return en ? "Checklist and risks"
                    : "Checklist a riziká";
            case 3: return en ? "Design and content"
                    : "Dizajn a obsah";
            case 4: return en ? "Detail and code"
                    : "Detail a kód";
            default: return en ? "Review and gaps"
                    : "Kontrola a medzery";
        }
    }

    public static String laneBrief(int lane, boolean en) {
        switch (lane) {
            case 0: return en
                    ? "Do the main, complete solution to the task."
                    : "Urob hlavné, úplné riešenie úlohy.";
            case 1: return en
                    ? "Propose a genuinely different alternative "
                            + "approach and say when it is better."
                    : "Navrhni skutočne iný alternatívny prístup "
                            + "a povedz, kedy je lepší.";
            case 2: return en
                    ? "Make the step checklist, risks, missing "
                            + "inputs and what Používateľ must approve."
                    : "Urob checklist krokov, riziká, chýbajúce "
                            + "vstupy a čo musí Používateľ schváliť.";
            case 3: return en
                    ? "Focus on design, wording and content "
                            + "quality of the result."
                    : "Zameraj sa na dizajn, formulácie a "
                            + "kvalitu obsahu výsledku.";
            case 4: return en
                    ? "Focus on concrete detail: code, numbers, "
                            + "exact steps and edge cases."
                    : "Zameraj sa na konkrétny detail: kód, "
                            + "čísla, presné kroky a hraničné prípady.";
            default: return en
                    ? "Review the task critically: gaps, errors "
                            + "to avoid and how to verify success."
                    : "Skontroluj úlohu kriticky: medzery, chyby, "
                            + "ktorým sa vyhnúť, a ako overiť úspech.";
        }
    }

    /** Cooldown per model after a failed parallel call. Limits
     *  rest longer; a bad key rests longest so every lane does
     *  not retry it. Same policy as TeamAgents providers. */
    public static long cooldownMs(int httpCode) {
        return TeamAgents.cooldownMs(httpCode);
    }

    public static boolean coolingDown(String slug,
            Map<String, Long> cooldownUntil, long now) {
        if (slug == null || cooldownUntil == null) return false;
        Long until = cooldownUntil.get(slug);
        return until != null && until > now;
    }

    /** Split picks into the parallel lanes (first count) and
     *  the rotation reserve (the rest), skipping models in
     *  cooldown. If cooldown would leave fewer than MIN lanes,
     *  cooldown is ignored rather than running a tiny team —
     *  but a model that just failed in this run is excluded
     *  by the caller via the used set. */
    public static List<NvidiaAgents.Agent> lanes(
            List<NvidiaAgents.Agent> picks, int count,
            Map<String, Long> cooldownUntil, long now) {
        int want = clampCount(count);
        List<NvidiaAgents.Agent> ready = new ArrayList<>();
        List<NvidiaAgents.Agent> cooling = new ArrayList<>();
        if (picks != null) {
            for (NvidiaAgents.Agent ag : picks) {
                if (coolingDown(ag.slug, cooldownUntil, now)) {
                    cooling.add(ag);
                } else {
                    ready.add(ag);
                }
            }
        }
        List<NvidiaAgents.Agent> out = new ArrayList<>(ready);
        if (out.size() < Math.min(want, MIN)) out.addAll(cooling);
        if (out.size() > want) {
            return new ArrayList<>(out.subList(0, want));
        }
        return out;
    }

    /** Rotation reserve: picks not already in a lane, ready
     *  (not cooling) first, in pick order (verified/newer). */
    public static List<NvidiaAgents.Agent> reserve(
            List<NvidiaAgents.Agent> picks,
            List<NvidiaAgents.Agent> laneAgents,
            Map<String, Long> cooldownUntil, long now) {
        java.util.Set<String> inLane = new java.util.HashSet<>();
        if (laneAgents != null) {
            for (NvidiaAgents.Agent ag : laneAgents) inLane.add(ag.slug);
        }
        List<NvidiaAgents.Agent> ready = new ArrayList<>();
        List<NvidiaAgents.Agent> cooling = new ArrayList<>();
        if (picks != null) {
            for (NvidiaAgents.Agent ag : picks) {
                if (inLane.contains(ag.slug)) continue;
                if (coolingDown(ag.slug, cooldownUntil, now)) {
                    cooling.add(ag);
                } else {
                    ready.add(ag);
                }
            }
        }
        ready.addAll(cooling);
        return ready;
    }

    /** Next reserve agent that has not been used in this run. */
    public static NvidiaAgents.Agent nextReserve(
            List<NvidiaAgents.Agent> reserve, Set<String> usedSlugs) {
        if (reserve == null) return null;
        for (NvidiaAgents.Agent ag : reserve) {
            if (usedSlugs == null || !usedSlugs.contains(ag.slug)) {
                return ag;
            }
        }
        return null;
    }

    /** Local completeness estimate of one lane result, 0–100.
     *  Honest heuristic only: length, structure (lines/list),
     *  concrete markers (numbers, checklist, code) and no
     *  refusal/empty text. The Reviewer makes the real call. */
    public static int scoreResult(String text) {
        if (text == null) return 0;
        String t = text.trim();
        if (t.length() < 40) return t.isEmpty() ? 0 : 10;
        String low = t.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("nemôžem") || low.contains("nemozem")
                || low.contains("i cannot") || low.contains("i can't")
                || low.contains("as an ai")) {
            return 15;
        }
        int score = 30;
        if (t.length() >= 400) score += 15;
        if (t.length() >= 1000) score += 10;
        int lines = t.split("\n").length;
        if (lines >= 4) score += 10;
        if (lines >= 10) score += 5;
        if (t.contains("- ") || t.contains("•")
                || t.contains("1.")) score += 10;
        if (t.contains("```") || t.contains("<html")
                || t.contains("checklist")) score += 10;
        boolean digit = false;
        for (int i = 0; i < t.length(); i++) {
            if (Character.isDigit(t.charAt(i))) { digit = true; break; }
        }
        if (digit) score += 5;
        if (low.contains("schváli") || low.contains("approve")
                || low.contains("rizik") || low.contains("risk")) {
            score += 5;
        }
        return Math.min(100, score);
    }

    /** Index of the best-scoring lane result, or -1 when none
     *  produced text. Ties go to the earlier (main) lane. */
    public static int bestLane(String[] results) {
        if (results == null) return -1;
        int best = -1, bestScore = -1;
        for (int i = 0; i < results.length; i++) {
            if (results[i] == null
                    || results[i].trim().isEmpty()) continue;
            int s = scoreResult(results[i]);
            if (s > bestScore) { bestScore = s; best = i; }
        }
        return best;
    }

    /** Comparison summary for the board / Reviewer prompt. */
    public static String comparison(String[] laneNames,
            String[] results, boolean en) {
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "📊 NVIDIA parallel comparison (local "
                        + "completeness estimate, Reviewer decides):\n"
                     : "📊 Porovnanie NVIDIA paralelných výsledkov "
                        + "(lokálny odhad úplnosti, rozhodne "
                        + "Kontrolór):\n");
        int done = 0;
        if (results != null) {
            for (int i = 0; i < results.length; i++) {
                String name = laneNames != null && i < laneNames.length
                        && laneNames[i] != null ? laneNames[i]
                        : laneTitle(i, en);
                boolean ok = results[i] != null
                        && !results[i].trim().isEmpty();
                if (ok) done++;
                sb.append("• ").append(laneTitle(i, en)).append(" — ")
                        .append(name).append(": ")
                        .append(ok ? scoreResult(results[i]) + "/100"
                                : (en ? "no result"
                                      : "bez výsledku"))
                        .append("\n");
            }
        }
        int best = bestLane(results);
        if (best >= 0) {
            String name = laneNames != null && best < laneNames.length
                    && laneNames[best] != null ? laneNames[best] : "";
            sb.append(en ? "🏆 Best so far: " : "🏆 Najlepší zatiaľ: ")
                    .append(laneTitle(best, en))
                    .append(name.isEmpty() ? "" : " — " + name)
                    .append(" (").append(scoreResult(results[best]))
                    .append("/100), ")
                    .append(done).append("/")
                    .append(results == null ? 0 : results.length)
                    .append(en ? " lanes answered."
                               : " línií odpovedalo.");
        } else {
            sb.append(en ? "No NVIDIA lane answered — rotation "
                            + "reserve exhausted or limits hit."
                         : "Žiadna NVIDIA línia neodpovedala — "
                            + "rezerva rotácie vyčerpaná alebo "
                            + "limity.");
        }
        return sb.toString();
    }
}
