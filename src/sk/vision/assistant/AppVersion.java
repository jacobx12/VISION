package sk.vision.assistant;

/** VISION 8.12.0 — repair phase 3, the road-to-9.0 core:
 *  D7 structured agent plan owned by code (AgentPlan: steps bind
 *  to real tool calls in both chat paths, complete only on real
 *  tool success, one retry per step, then a truthful stop; the
 *  verdict and the check-off list come from step states, and
 *  CerebroPlan local pipelines retry a failed step once too),
 *  D6 finished (Store facts and CerebroMemory are one mirrored
 *  fact set — corrections and deletions apply everywhere, voice
 *  facts reconcile at start), D10 core tests (TaskRuntime,
 *  orchestrator, bus, memory, backup policy, plan), D11 (crash
 *  handler with a saved record for the bug report, startup time
 *  measured, TTS/weather/away tasks start after the first
 *  frame). D9 SQLite stays a documented design — user data is
 *  not risked without an on-device test. On top of 8.11.0. */
public final class AppVersion {
    private AppVersion() {}
    public static final String NAME = "8.12.0";
    public static final int CODE = 101;
    public static final String PACKAGE = "sk.vision.assistant";
    public static final String BRAND = "VISION";
}
