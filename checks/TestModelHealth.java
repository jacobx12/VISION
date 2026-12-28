package sk.vision.assistant;

import java.util.*;

/** 8.11 D5/D8: per-model health history, circuit breaker, unified
 *  fallback policy, scored pool ordering, manual-choice fallback
 *  chain and the unusable-answer check. Before 8.11 the router had
 *  no memory of failures (ModelTrace was display-only), ladders
 *  climbed only on 404 in chat, a manual model pick had zero
 *  backup, and a bare "weather" leftover could reach the user. */
public class TestModelHealth {
    static int checks;
    static void check(boolean b) {
        if (!b) throw new AssertionError("case " + (checks + 1));
        checks++;
    }

    static String fail(String s, int code, ModelTrace.Fault f, long now) {
        return ModelHealth.record(s, false, 0, code, f, now);
    }
    static String ok(String s, long ms, long now) {
        return ModelHealth.record(s, true, ms, 200, null, now);
    }

    public static void main(String[] args) {
        long t0 = 1_000_000L;

        // ---- classification ----
        check(ModelHealth.classify(true, 200, null) == ModelHealth.OK);
        check(ModelHealth.classify(false, 0, ModelTrace.Fault.TIMEOUT) == ModelHealth.TIMEOUT);
        check(ModelHealth.classify(false, 429, null) == ModelHealth.RATE);
        check(ModelHealth.classify(false, 503, null) == ModelHealth.SERVER);
        check(ModelHealth.classify(false, 401, null) == ModelHealth.AUTH);
        check(ModelHealth.classify(false, 403, null) == ModelHealth.AUTH);
        check(ModelHealth.classify(false, 402, null) == ModelHealth.QUOTA);
        check(ModelHealth.classify(false, 404, null) == ModelHealth.MODEL);
        check(ModelHealth.classify(false, 0, ModelTrace.Fault.NETWORK) == ModelHealth.NETWORK);
        check(ModelHealth.classify(false, 200, null) == ModelHealth.EMPTY);

        // ---- breaker: closed below 3 consecutive transient fails ----
        String s = "";
        s = fail(s, 429, null, t0);
        s = fail(s, 0, ModelTrace.Fault.TIMEOUT, t0);
        check(!ModelHealth.isOpen(s, t0));
        // a non-transient failure neither resets nor advances the count
        s = fail(s, 404, null, t0);
        check(!ModelHealth.isOpen(s, t0));
        // third consecutive transient failure opens the breaker
        s = fail(s, 503, null, t0);
        check(ModelHealth.isOpen(s, t0));
        check(ModelHealth.isOpen(s, t0 + ModelHealth.BASE_COOLDOWN_MS - 1));
        // after the cooldown the model is half-open again
        long t1 = t0 + ModelHealth.BASE_COOLDOWN_MS;
        check(!ModelHealth.isOpen(s, t1));

        // ---- half-open success closes and resets everything ----
        String closed = ok(s, 800, t1);
        check(!ModelHealth.isOpen(closed, t1));
        check(ModelHealth.parse(closed).consec == 0
                && ModelHealth.parse(closed).opens == 0);

        // ---- half-open transient failure re-opens, longer cooldown ----
        String re = fail(s, 429, null, t1);
        check(ModelHealth.isOpen(re, t1));
        check(ModelHealth.isOpen(re, t1 + ModelHealth.BASE_COOLDOWN_MS));
        check(!ModelHealth.isOpen(re, t1 + 2 * ModelHealth.BASE_COOLDOWN_MS));

        // ---- auth failures never open the breaker (config, not flaky) ----
        String a = "";
        for (int i = 0; i < 5; i++) a = fail(a, 401, null, t0 + i);
        check(!ModelHealth.isOpen(a, t0 + 10));
        // ---- a success resets the consecutive-transient run ----
        String m = "";
        m = fail(m, 429, null, t0);
        m = fail(m, 429, null, t0);
        m = ok(m, 500, t0);
        m = fail(m, 429, null, t0);
        m = fail(m, 429, null, t0);
        check(!ModelHealth.isOpen(m, t0));

        // ---- score: proven good > unknown > proven bad ----
        String good = "", bad = "", slow = "";
        for (int i = 0; i < 5; i++) good = ok(good, 400, t0 + i);
        for (int i = 0; i < 5; i++) bad = fail(bad, 503, null, t0 + i);
        for (int i = 0; i < 5; i++) slow = ok(slow, 9000, t0 + i);
        check(ModelHealth.score(good) > ModelHealth.score(""));
        check(ModelHealth.score("") == 0.5);
        check(ModelHealth.score(bad) < ModelHealth.score(""));
        check(ModelHealth.score(good) > ModelHealth.score(slow));
        check(ModelHealth.avgMs(good) == 400);

        // ---- history is capped at 20 outcomes ----
        String h = "";
        for (int i = 0; i < 30; i++) h = ok(h, 100, t0 + i);
        check(ModelHealth.parse(h).hist.length() == ModelHealth.HIST_MAX);
        // corrupt persisted state parses as empty, never crashes
        check(ModelHealth.parse("garbage||x").hist.isEmpty());
        check(!ModelHealth.isOpen("garbage", t0));

        // ---- FallbackPolicy: climb / retry / fail-fast ----
        check(FallbackPolicy.climb(404, null, false));
        check(FallbackPolicy.climb(429, null, false));
        check(FallbackPolicy.climb(503, null, false));
        check(FallbackPolicy.climb(0, ModelTrace.Fault.TIMEOUT, false));
        check(FallbackPolicy.climb(0, ModelTrace.Fault.NETWORK, false));
        check(FallbackPolicy.climb(200, null, false)); // empty reply
        check(!FallbackPolicy.climb(401, null, false));
        check(!FallbackPolicy.climb(403, null, false));
        check(!FallbackPolicy.climb(402, null, false));
        check(!FallbackPolicy.climb(400, null, false));
        check(!FallbackPolicy.climb(200, null, true)); // success
        check(FallbackPolicy.retrySame(429, null, false));
        check(FallbackPolicy.retrySame(0, ModelTrace.Fault.TIMEOUT, false));
        check(!FallbackPolicy.retrySame(404, null, false));
        check(!FallbackPolicy.retrySame(200, null, false)); // empty: no same-model retry
        check(!FallbackPolicy.retrySame(401, null, false));
        check(FallbackPolicy.failFast(401, null, false));
        check(FallbackPolicy.failFast(402, null, false));
        check(!FallbackPolicy.failFast(429, null, false));
        check(FallbackPolicy.backoffMs(0) == 900
                && FallbackPolicy.backoffMs(1) == 1800
                && FallbackPolicy.backoffMs(2) == 3600
                && FallbackPolicy.backoffMs(9) == 5000);
        FallbackPolicy.Budget b = new FallbackPolicy.Budget(2);
        check(b.consume() && b.consume() && !b.consume() && b.left() == 0);

        // ---- Rotation.orderByScore: health order, FREE FIRST kept ----
        Map<String, Double> sc = new HashMap<>();
        sc.put("bad", 0.1); sc.put("good", 0.95); sc.put("mid", 0.5);
        sc.put("paid1", 0.99);
        List<String> ord = Rotation.orderByScore(
                Arrays.asList("bad", "good", "mid"),
                Collections.singletonList("paid1"), sc::get, 0);
        check(ord.equals(Arrays.asList("good", "mid", "bad", "paid1")));
        // no health data: all tied -> plain rotation, as before 8.11
        List<String> rot = Rotation.orderByScore(
                Arrays.asList("a", "b", "c"), Collections.emptyList(),
                x -> 0.5, 1);
        check(rot.equals(Arrays.asList("b", "c", "a")));
        // ties at the top rotate, a strictly best model stays first
        Map<String, Double> sc2 = new HashMap<>();
        sc2.put("x", 0.9); sc2.put("y", 0.9); sc2.put("z", 0.2);
        List<String> tie = Rotation.orderByScore(
                Arrays.asList("x", "y", "z"), Collections.emptyList(),
                sc2::get, 1);
        check(tie.equals(Arrays.asList("y", "x", "z")));

        // ---- manual provider choice gets the Auto chain as backup ----
        Set<String> avail = new HashSet<>(Arrays.asList(
                "openrouter", "google", "offline", "openai"));
        Set<String> on = new HashSet<>(avail);
        List<String> manual = AiProviders.routeOrderWithFallback(
                "google", avail, on, true);
        check(manual.get(0).equals("google"));
        check(manual.contains("openrouter") && manual.contains("offline")
                && manual.contains("openai") && manual.size() == 4);
        // auto and *_first are unchanged; offline mode stays pure
        check(AiProviders.routeOrderWithFallback("auto", avail, on, true)
                .equals(AiProviders.routeOrder("auto", avail, on, true)));
        check(AiProviders.routeOrderWithFallback("google_first", avail, on, true)
                .equals(AiProviders.routeOrder("google_first", avail, on, true)));
        check(AiProviders.routeOrderWithFallback("offline", avail, on, true)
                .equals(Collections.singletonList("offline")));
        // chosen provider off -> chain still answers without it
        Set<String> onNoGoogle = new HashSet<>(on);
        onNoGoogle.remove("google");
        List<String> noG = AiProviders.routeOrderWithFallback(
                "google", avail, onNoGoogle, true);
        check(!noG.contains("google") && !noG.isEmpty());

        // ---- Verify: bare technical leftovers are not answers ----
        check(!Verify.usable(null));
        check(!Verify.usable(""));
        check(!Verify.usable("   "));
        check(!Verify.usable("weather"));
        check(!Verify.usable("Weather."));
        check(!Verify.usable("TOOL: weather"));
        check(!Verify.usable("tool: memory_search"));
        check(Verify.usable("Počasie v Bratislave: 12 °C, jasno."));
        check(Verify.usable("TOOL: weather | Bratislava"));
        check(Verify.usable("weather report for tomorrow is ready"));

        System.out.println("TestModelHealth PASS (" + checks + ")");
    }
}
