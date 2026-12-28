package sk.vision.assistant;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/** 8.12 D7/D10: the structured agent plan — parsing, binding,
 *  the one-retry rule, final failure, checklist and code verdict. */
public class TestAgentPlan {
    static int n;
    static void ok(boolean cond, String what) {
        n++;
        if (!cond) throw new AssertionError("FAIL: " + what);
    }

    public static void main(String[] args) {
        Set<String> tools = new LinkedHashSet<>(Arrays.asList(
                "weather", "news", "remember", "memory_search"));

        // Empty replies produce an empty plan and no verdict override.
        AgentPlan empty = AgentPlan.fromReply("Len text bez plánu.", tools);
        ok(empty.isEmpty(), "no plan without PLAN/TOOL");
        ok(empty.verdict() == null, "empty plan verdict null");
        ok(AgentPlan.fromReply(null, tools).isEmpty(), "null reply empty plan");

        // PLAN titles + first TOOL call bound in order.
        String reply = "PLAN: zisti počasie; ulož fakt\nTOOL: weather | Bratislava";
        AgentPlan p = AgentPlan.fromReply(reply, tools);
        ok(p.steps().size() == 2, "two declared steps");
        ok("weather".equals(p.steps().get(0).tool), "first step bound to weather");
        ok(p.steps().get(1).tool == null, "second step unbound");
        ok(p.toolSteps() == 1, "one tool step so far");
        ok(p.header(false).startsWith("Plán: zisti počasie"), "header from titles");

        // Executor runs step 1: attach + complete OK.
        AgentPlan.Step s1 = p.attachCall("weather", "Bratislava");
        ok(s1.status == AgentPlan.Status.RUNNING && s1.attempts == 1, "step1 running, attempt 1");
        ok(p.complete(s1, true, "slnečno") == AgentPlan.Outcome.OK, "step1 ok");
        ok(s1.status == AgentPlan.Status.DONE, "step1 done");

        // Step 2 binds on its call; first failure is retryable.
        AgentPlan.Step s2 = p.attachCall("remember", "Používateľ má rád kávu");
        ok(s2.index == 2, "second call binds declared step 2");
        ok(p.complete(s2, false, "chyba zápisu") == AgentPlan.Outcome.RETRY,
                "first failure offers retry");
        ok(s2.retryable() && !s2.finalFailed(), "step2 retryable");
        ok(Agent.UNVERIFIED.equals(p.verdict()), "verdict unverified while retry open");

        // The retry reattaches the same step; second failure is final.
        AgentPlan.Step s2b = p.attachCall("remember", "Používateľ má rád kávu");
        ok(s2b == s2 && s2.attempts == 2, "retry reattaches same step, attempt 2");
        ok(p.complete(s2b, false, "znova chyba") == AgentPlan.Outcome.FINAL_FAIL,
                "second failure is final");
        ok(s2.finalFailed() && p.anyFinalFailed(), "final failure visible");
        ok(p.firstFinalFailed() == s2, "first final failed is step2");
        ok(Agent.FAILED.equals(p.verdict()), "verdict failed after final fail");
        String cl = p.checklist(false);
        ok(cl.contains("1. ✓ zisti počasie"), "checklist shows done step");
        ok(cl.contains("2. ✗ ulož fakt"), "checklist shows failed step");
        ok(cl.contains("po 2 pokusoch"), "checklist notes attempts");

        // A plan where all tool steps succeed earns DONE from code.
        AgentPlan q = AgentPlan.fromReply(
                "PLAN: správy\nTOOL: news | svet", tools);
        AgentPlan.Step qs = q.attachCall("news", "svet");
        q.complete(qs, true, "5 správ");
        ok(q.allToolStepsDone(), "all tool steps done");
        ok(Agent.DONE.equals(q.verdict()), "verdict done");

        // No PLAN line: calls alone become steps titled by tool.
        AgentPlan r = AgentPlan.fromReply("TOOL: weather | Žilina", tools);
        ok(r.steps().size() == 1 && "weather".equals(r.steps().get(0).title),
                "call-only plan titles step by tool");

        // Unknown tools never enter the plan.
        AgentPlan u = AgentPlan.fromReply("TOOL: send_money | 100", tools);
        ok(u.isEmpty(), "unregistered tool ignored");

        // A call binds the next declared step; only a call beyond
        // the declared plan appends an ad-hoc step.
        AgentPlan v = AgentPlan.fromReply("PLAN: počasie\nTOOL: weather | X", tools);
        AgentPlan.Step v1 = v.attachCall("weather", "X");
        ok(v1.index == 1 && v.steps().size() == 1, "call binds declared step");
        v.complete(v1, true, "ok");
        AgentPlan.Step vs = v.attachCall("memory_search", "káva");
        ok(v.steps().size() == 2 && vs.index == 2, "ad-hoc call appended");
        ok(v.toolSteps() == 2, "ad-hoc step counts as tool step");

        // A retry with a corrected argument (another city after a
        // failed lookup) is still the same step's second attempt.
        AgentPlan w = AgentPlan.fromReply("PLAN: počasie\nTOOL: weather | X", tools);
        AgentPlan.Step ws = w.attachCall("weather", "X");
        w.complete(ws, false, "mesto sa nenašlo");
        AgentPlan.Step ws2 = w.attachCall("weather", "Y");
        ok(ws2 == ws && ws.attempts == 2 && "Y".equals(ws.arg),
                "corrected-arg retry reattaches the same step");

        System.out.println("TestAgentPlan PASS (" + n + ")");
    }
}
