package sk.vision.assistant;

/** 8.11 D5: one fallback policy for every chat path (pure logic,
 *  unit-tested in TestModelHealth). Until now each path improvised:
 *  the in-provider ladders climbed only on HTTP 404 in chat, so a
 *  429 or a timeout wrote off the whole provider after its first
 *  model (diagnostics B8/V2); nothing ever retried the same model;
 *  and a manual single-model choice had no backup at all.
 *
 *  The policy, following the pattern used by production LLM routers
 *  (diagnostics E2):
 *  - transient faults (429, 5xx, timeout, network) are worth one
 *    same-model retry after a backoff, and worth climbing a
 *    within-provider ladder to the provider's next model;
 *  - a retired/missing model (404) climbs the ladder but is never
 *    retried as-is;
 *  - auth (401/403) and quota (402) fail fast: no retry, no ladder
 *    climb — the next provider in the chain takes over and the final
 *    error names the real cause;
 *  - an empty reply climbs like a transient fault but is not
 *    retried as-is (the same prompt would likely stay empty);
 *  - all same-model retries in one request share one Budget, so
 *    retries cannot multiply across layers. */
final class FallbackPolicy {
    private FallbackPolicy() {}

    /** May a within-provider ladder try the provider's next model
     *  after this result? */
    static boolean climb(int httpCode, ModelTrace.Fault fault, boolean ok) {
        if (ok) return false;
        int cat = ModelHealth.classify(false, httpCode, fault);
        return cat == ModelHealth.MODEL || cat == ModelHealth.RATE
                || cat == ModelHealth.SERVER || cat == ModelHealth.TIMEOUT
                || cat == ModelHealth.NETWORK || cat == ModelHealth.EMPTY;
    }

    static boolean climb(Net.AiResult r) {
        return r != null && climb(r.httpCode, r.fault, r.ok);
    }

    /** Is this failure worth one more attempt at the SAME model
     *  after a backoff? */
    static boolean retrySame(int httpCode, ModelTrace.Fault fault, boolean ok) {
        if (ok) return false;
        int cat = ModelHealth.classify(false, httpCode, fault);
        return cat == ModelHealth.TIMEOUT || cat == ModelHealth.RATE
                || cat == ModelHealth.SERVER || cat == ModelHealth.NETWORK;
    }

    static boolean retrySame(Net.AiResult r) {
        return r != null && retrySame(r.httpCode, r.fault, r.ok);
    }

    /** Auth/quota: retrying cannot heal it; move on and say why. */
    static boolean failFast(int httpCode, ModelTrace.Fault fault, boolean ok) {
        if (ok) return false;
        int cat = ModelHealth.classify(false, httpCode, fault);
        return cat == ModelHealth.AUTH || cat == ModelHealth.QUOTA;
    }

    /** Backoff before retry number retryIndex (0-based):
     *  900 ms, 1.8 s, 3.6 s, then capped at 5 s. Deterministic so
     *  tests can assert it; the chat deadline still bounds the sum. */
    static long backoffMs(int retryIndex) {
        if (retryIndex < 0) retryIndex = 0;
        long b = 900L << Math.min(retryIndex, 3);
        return Math.min(b, 5_000L);
    }

    /** One shared same-model retry budget per user request. */
    static final class Budget {
        private int left;
        Budget(int total) { left = Math.max(0, total); }
        boolean consume() {
            if (left <= 0) return false;
            left--;
            return true;
        }
        int left() { return left; }
    }

    /** Default retries per request across all layers together. */
    static Budget newBudget() { return new Budget(2); }
}
