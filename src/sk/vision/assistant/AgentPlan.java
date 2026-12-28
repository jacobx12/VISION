package sk.vision.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 8.12 D7: the agent plan as a data structure owned by code, not as
 * text quoted from the model reply. Steps come from the model's
 * PLAN: line (titles) bound in order to the TOOL: calls it actually
 * emits; the executor (MainActivity) drives every step through
 * begin/complete, so a step counts as done only when the real tool
 * result says so — never because the model claims it. A failed step
 * may be retried once (MAX_ATTEMPTS); a second failure is final and
 * the caller must stop and tell the user the truth.
 *
 * Pure logic, no Android imports: unit-tested off-device.
 */
public final class AgentPlan {
    public enum Status { PENDING, RUNNING, DONE, FAILED }
    public enum Outcome { OK, RETRY, FINAL_FAIL }
    public static final int MAX_ATTEMPTS = 2;

    public static final class Step {
        public final int index;
        public String title;
        public String tool;      // null until a real call binds
        public String arg = "";
        public Status status = Status.PENDING;
        public int attempts;
        public String result = "";
        Step(int index, String title) { this.index = index; this.title = title; }
        /** Failed but the one allowed retry has not been used yet. */
        public boolean retryable() {
            return status == Status.FAILED && attempts < MAX_ATTEMPTS;
        }
        public boolean finalFailed() {
            return status == Status.FAILED && attempts >= MAX_ATTEMPTS;
        }
    }

    private final List<Step> steps = new ArrayList<>();

    private AgentPlan() {}

    /** An empty plan the executor fills call by call (the Gemini
     *  function-calling path has no PLAN: text to parse). */
    public static AgentPlan create() { return new AgentPlan(); }

    public boolean isEmpty() { return steps.isEmpty(); }
    public List<Step> steps() { return java.util.Collections.unmodifiableList(steps); }

    /** Build from one model reply: PLAN: titles in order, then the
     *  TOOL: calls of the same reply bound to the first steps. With
     *  no titles, calls become steps titled by the tool name. */
    public static AgentPlan fromReply(String modelText, Set<String> allowedTools) {
        AgentPlan plan = new AgentPlan();
        if (modelText == null) return plan;
        List<String> titles = Agent.parsePlan(modelText);
        for (String t : titles) plan.steps.add(new Step(plan.steps.size() + 1, t));
        List<ToolCall.Call> calls = ToolCall.parseAll(modelText, allowedTools);
        for (ToolCall.Call c : calls) plan.bind(c.tool, c.arg);
        return plan;
    }

    private Step bind(String tool, String arg) {
        for (Step s : steps) {
            if (s.status == Status.PENDING && s.tool == null) {
                s.tool = tool; s.arg = arg == null ? "" : arg;
                return s;
            }
        }
        Step s = new Step(steps.size() + 1, tool);
        s.tool = tool; s.arg = arg == null ? "" : arg;
        steps.add(s);
        return s;
    }

    /** The executor is about to run this call: find its step (a
     *  retry of a failed step wins, then an unbound declared step,
     *  then a pending step of the same tool, else a new step) and
     *  mark it RUNNING with the attempt counted. */
    public synchronized Step attachCall(String tool, String arg) {
        String a = arg == null ? "" : arg;
        for (Step s : steps) {
            if (s.retryable() && tool.equals(s.tool)) {
                // The one retry of a failed step; the model may have
                // corrected the argument (e.g. another city), which
                // still counts as the same step's second attempt.
                s.arg = a;
                s.status = Status.RUNNING; s.attempts++;
                return s;
            }
        }
        for (Step s : steps) {
            if (s.status == Status.PENDING && tool.equals(s.tool)) {
                // Already bound to this tool by fromReply/earlier round.
                s.arg = a; s.status = Status.RUNNING; s.attempts++;
                return s;
            }
        }
        for (Step s : steps) {
            if (s.status == Status.PENDING && s.tool == null) {
                s.tool = tool; s.arg = a;
                s.status = Status.RUNNING; s.attempts++;
                return s;
            }
        }
        Step s = bind(tool, a);
        s.status = Status.RUNNING; s.attempts++;
        return s;
    }

    /** Record the real tool outcome. OK only when the executor says
     *  the tool succeeded; a failure with attempts left is RETRY, a
     *  second failure is FINAL_FAIL and the run must stop. */
    public synchronized Outcome complete(Step s, boolean ok, String resultExcerpt) {
        if (s == null) return ok ? Outcome.OK : Outcome.FINAL_FAIL;
        s.result = resultExcerpt == null ? ""
                : resultExcerpt.length() > 240 ? resultExcerpt.substring(0, 240) : resultExcerpt;
        if (ok) { s.status = Status.DONE; return Outcome.OK; }
        s.status = Status.FAILED;
        return s.attempts >= MAX_ATTEMPTS ? Outcome.FINAL_FAIL : Outcome.RETRY;
    }

    public int toolSteps() {
        int n = 0; for (Step s : steps) if (s.tool != null) n++;
        return n;
    }
    public int doneCount() {
        int n = 0; for (Step s : steps) if (s.status == Status.DONE) n++;
        return n;
    }
    public boolean anyFinalFailed() {
        for (Step s : steps) if (s.finalFailed()) return true;
        return false;
    }
    public Step firstFinalFailed() {
        for (Step s : steps) if (s.finalFailed()) return s;
        return null;
    }
    /** True when every step that has a tool finished successfully. */
    public boolean allToolStepsDone() {
        if (toolSteps() == 0) return false;
        for (Step s : steps) if (s.tool != null && s.status != Status.DONE) return false;
        return true;
    }

    /** Verdict owned by code (Agent.* constants), or null when the
     *  plan carries no tool evidence and the caller's own verdict
     *  logic should decide. */
    public String verdict() {
        if (toolSteps() == 0) return null;
        if (anyFinalFailed()) return Agent.FAILED;
        if (allToolStepsDone()) return Agent.DONE;
        return Agent.UNVERIFIED;
    }

    /** One-line plan header in the style the chat already used. */
    public String header(boolean en) {
        List<String> titles = new ArrayList<>();
        for (Step s : steps) titles.add(s.title);
        return (en ? "Plan: " : "Plán: ") + String.join(" → ", titles);
    }

    /** Check-off list rendered from real step states. */
    public String checklist(boolean en) {
        StringBuilder sb = new StringBuilder(en ? "Plan steps:" : "Kroky plánu:");
        for (Step s : steps) {
            sb.append('\n').append(s.index).append(". ");
            switch (s.status) {
                case DONE: sb.append("✓ "); break;
                case FAILED: sb.append("✗ "); break;
                case RUNNING: sb.append("… "); break;
                default: sb.append("• ");
            }
            sb.append(s.title);
            if (s.tool != null && !s.tool.equals(s.title)) {
                sb.append(" (").append(s.tool).append(')');
            }
            if (s.status == Status.FAILED) {
                sb.append(en ? " — failed" : " — zlyhal");
                if (s.retryable()) {
                    sb.append(en ? ", retry left" : ", zostáva opakovaný pokus");
                } else if (s.attempts > 0) {
                    sb.append(en ? " after " : " po ").append(s.attempts)
                      .append(en ? " attempts" : " pokusoch");
                }
            }
        }
        return sb.toString();
    }
}
