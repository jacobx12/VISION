package sk.vision.assistant;

/** 8.11 D5: per-model call history and circuit breaker (pure logic,
 *  no Android imports, unit-tested off-device in TestModelHealth).
 *
 *  The router used to decide only by registration order and a global
 *  rotation cursor (diagnostics B7): no model had a memory of its own
 *  failures, so a model that timed out on every call was tried first
 *  again on the next request. This class is that memory. State is one
 *  compact string the caller persists (Store key mhealth_<provider>_
 *  <model>):
 *
 *      v1|ok|fail|consecTrans|opens|openUntil|sumMs|nMs|hist
 *
 *  hist holds the last 20 outcomes, oldest first:
 *  1 ok, T timeout, R HTTP 429, S HTTP 5xx, N network/IO fault,
 *  A auth 401/403, Q quota 402, M model 404, E empty reply,
 *  F other failure.
 *
 *  Circuit breaker: 3 consecutive transient failures (timeout, 429,
 *  5xx, network) open the breaker for a cooldown that doubles per
 *  consecutive opening (10 min, cap 60 min). After the cooldown the
 *  model is half-open: the next recorded call decides — success
 *  closes the breaker and resets everything, a transient failure
 *  re-opens it with the next cooldown. Auth/quota/404 failures never
 *  open the breaker: a wrong key or a retired model is a config
 *  problem the user fixes, not flakiness, and fail-fast handling for
 *  those lives in FallbackPolicy. */
final class ModelHealth {
    private ModelHealth() {}

    static final int OK = 0, TIMEOUT = 1, RATE = 2, SERVER = 3,
            NETWORK = 4, AUTH = 5, QUOTA = 6, MODEL = 7, EMPTY = 8,
            OTHER = 9;
    static final int OPEN_AFTER = 3;
    static final int HIST_MAX = 20;
    static final long BASE_COOLDOWN_MS = 10L * 60_000L;
    static final long MAX_COOLDOWN_MS = 60L * 60_000L;

    static String key(String provider, String model) {
        return "mhealth_" + provider + "_" + model;
    }

    /** Fault category of one finished call. */
    static int classify(boolean ok, int httpCode, ModelTrace.Fault fault) {
        if (ok) return OK;
        if (fault == ModelTrace.Fault.TIMEOUT) return TIMEOUT;
        if (httpCode == 429) return RATE;
        if (httpCode == 401 || httpCode == 403) return AUTH;
        if (httpCode == 402) return QUOTA;
        if (httpCode == 404) return MODEL;
        if (httpCode >= 500) return SERVER;
        if (fault != null) return NETWORK;
        if (httpCode >= 200 && httpCode < 300) return EMPTY;
        return OTHER;
    }

    static boolean transientCategory(int cat) {
        return cat == TIMEOUT || cat == RATE || cat == SERVER
                || cat == NETWORK;
    }

    private static char histChar(int cat) {
        switch (cat) {
            case OK: return '1';
            case TIMEOUT: return 'T';
            case RATE: return 'R';
            case SERVER: return 'S';
            case NETWORK: return 'N';
            case AUTH: return 'A';
            case QUOTA: return 'Q';
            case MODEL: return 'M';
            case EMPTY: return 'E';
            default: return 'F';
        }
    }

    static final class State {
        int ok, fail, consec, opens, nMs;
        long openUntil, sumMs;
        String hist = "";
    }

    static State parse(String s) {
        State st = new State();
        if (s == null || s.isEmpty()) return st;
        try {
            String[] p = s.split("\\|", -1);
            if (p.length < 9 || !"v1".equals(p[0])) return st;
            st.ok = Integer.parseInt(p[1]);
            st.fail = Integer.parseInt(p[2]);
            st.consec = Integer.parseInt(p[3]);
            st.opens = Integer.parseInt(p[4]);
            st.openUntil = Long.parseLong(p[5]);
            st.sumMs = Long.parseLong(p[6]);
            st.nMs = Integer.parseInt(p[7]);
            st.hist = p[8];
            if (st.hist.length() > HIST_MAX) {
                st.hist = st.hist.substring(st.hist.length() - HIST_MAX);
            }
        } catch (Exception ignored) {
            return new State();
        }
        return st;
    }

    static String format(State st) {
        return "v1|" + st.ok + "|" + st.fail + "|" + st.consec + "|"
                + st.opens + "|" + st.openUntil + "|" + st.sumMs + "|"
                + st.nMs + "|" + st.hist;
    }

    static long cooldownMs(int opens) {
        long c = BASE_COOLDOWN_MS;
        for (int i = 1; i < opens && c < MAX_COOLDOWN_MS; i++) {
            c = Math.min(MAX_COOLDOWN_MS, c * 2);
        }
        return c;
    }

    /** Fold one finished call into the state; returns the new state
     *  string to persist. nowMs is the wall clock (breaker timing). */
    static String record(String state, boolean ok, long ms, int httpCode,
                         ModelTrace.Fault fault, long nowMs) {
        State st = parse(state);
        int cat = classify(ok, httpCode, fault);
        st.hist += histChar(cat);
        if (st.hist.length() > HIST_MAX) {
            st.hist = st.hist.substring(st.hist.length() - HIST_MAX);
        }
        if (ok) {
            st.ok++;
            st.consec = 0;
            st.opens = 0;
            st.openUntil = 0;
            if (ms > 0) { st.sumMs += ms; st.nMs++; }
        } else {
            st.fail++;
            if (transientCategory(cat)) {
                st.consec++;
                if (st.consec >= OPEN_AFTER) {
                    st.opens++;
                    st.openUntil = nowMs + cooldownMs(st.opens);
                }
            }
        }
        return format(st);
    }

    static boolean isOpen(String state, long nowMs) {
        State st = parse(state);
        return st.openUntil > nowMs;
    }

    /** Ordering score: success rate over the recorded history, with a
     *  small latency penalty so a proven fast model wins ties against
     *  a proven slow one. No data = neutral 0.5 (today's behaviour:
     *  registration order + rotation decides). Range roughly 0..1. */
    static double score(String state) {
        State st = parse(state);
        if (st.hist.isEmpty()) return 0.5;
        int good = 0;
        for (int i = 0; i < st.hist.length(); i++) {
            if (st.hist.charAt(i) == '1') good++;
        }
        double rate = (double) good / st.hist.length();
        double avg = st.nMs > 0 ? (double) st.sumMs / st.nMs : 0;
        return rate - Math.min(avg, 10_000) / 100_000.0;
    }

    static long avgMs(String state) {
        State st = parse(state);
        return st.nMs > 0 ? st.sumMs / st.nMs : 0;
    }
}
