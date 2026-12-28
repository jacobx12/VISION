package sk.vision.assistant;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 8.12 D10: the CEREBRO core that previously had no off-device
 *  coverage — TaskRuntime lifecycle and crash recovery, the
 *  orchestrator's evidence rules, the agent bus, CerebroMemory
 *  unification helpers (D6) and the BackupPolicy allowlist. */
public class TestCerebroCore {
    static int n;
    static void ok(boolean cond, String what) {
        n++;
        if (!cond) throw new AssertionError("FAIL: " + what);
    }
    interface Throwing { void run() throws Exception; }
    static void fails(Throwing t, String what) {
        n++;
        try { t.run(); } catch (Exception expected) { return; }
        throw new AssertionError("FAIL (expected exception): " + what);
    }

    static final class MemStorage implements CerebroMemory.Storage {
        String value = "";
        public String read() { return value; }
        public void write(String v) { value = v; }
    }
    static final class BusStorage implements CerebroAgentBus.Storage {
        String value = "";
        public String read() { return value; }
        public void write(String v) { value = v; }
    }

    public static void main(String[] args) throws Exception {
        // ---------- TaskRuntime lifecycle ----------
        TaskRuntime rt = new TaskRuntime(new TaskRuntime.InMemoryRepository());
        TaskRuntime.Task task = rt.create("Postav testovací web", "",
                TaskRuntime.Risk.MEDIUM, false, 1,
                Arrays.asList("review_report_received", "final_output_received"));
        List<TaskRuntime.StepSpec> plan = new ArrayList<>();
        plan.add(new TaskRuntime.StepSpec("s1", "Plán", "architekt",
                Collections.<String>emptyList(), Arrays.asList("agent_output")));
        plan.add(new TaskRuntime.StepSpec("s2", "Práca", "programator",
                Arrays.asList("s1"), Arrays.asList("agent_output")));
        rt.setPlan(task.spec.id, plan);
        rt.enqueue(task.spec.id);

        // Dependencies gate execution: s2 cannot start before s1.
        fails(() -> rt.startStep(task.spec.id, "s2"), "dependency gate");
        rt.startStep(task.spec.id, "s1");
        // A step cannot complete without its required evidence.
        fails(() -> rt.completeStep(task.spec.id, "s1", "výstup",
                new LinkedHashMap<String, String>()), "evidence required");
        Map<String, String> ev = new LinkedHashMap<>();
        ev.put("agent_output", "hotovo");
        rt.completeStep(task.spec.id, "s1", "výstup", ev);
        ok(rt.get(task.spec.id).steps.get("s1").status
                == TaskRuntime.StepStatus.SUCCEEDED, "s1 succeeded");

        // Retry budget: maxRetries=1 — first failure returns the step
        // to PENDING, the second failure fails the whole task.
        rt.startStep(task.spec.id, "s2");
        rt.failStep(task.spec.id, "s2", "dočasná chyba");
        ok(rt.get(task.spec.id).steps.get("s2").status
                == TaskRuntime.StepStatus.PENDING, "first failure retryable");
        rt.startStep(task.spec.id, "s2");
        rt.failStep(task.spec.id, "s2", "znova chyba");
        ok(rt.get(task.spec.id).status == TaskRuntime.TaskStatus.FAILED,
                "second failure fails task");

        // Plan validation: a cycle is rejected.
        TaskRuntime.Task t2 = rt.create("Cyklus", "", TaskRuntime.Risk.LOW,
                false, 0, Arrays.asList("done_marker"));
        List<TaskRuntime.StepSpec> cycle = new ArrayList<>();
        cycle.add(new TaskRuntime.StepSpec("a", "A", "r",
                Arrays.asList("b"), Collections.<String>emptyList()));
        cycle.add(new TaskRuntime.StepSpec("b", "B", "r",
                Arrays.asList("a"), Collections.<String>emptyList()));
        fails(() -> rt.setPlan(t2.spec.id, cycle), "cycle rejected");

        // ---------- Crash recovery (B17): a RUNNING step returns
        // to PENDING on a fresh runtime over the same repository.
        TaskRuntime.InMemoryRepository repo = new TaskRuntime.InMemoryRepository();
        TaskRuntime rtA = new TaskRuntime(repo);
        TaskRuntime.Task t3 = rtA.create("Obnova", "", TaskRuntime.Risk.LOW,
                false, 2, Arrays.asList("done_marker"));
        List<TaskRuntime.StepSpec> p3 = new ArrayList<>();
        p3.add(new TaskRuntime.StepSpec("only", "Krok", "r",
                Collections.<String>emptyList(), Collections.<String>emptyList()));
        rtA.setPlan(t3.spec.id, p3);
        rtA.enqueue(t3.spec.id);
        rtA.startStep(t3.spec.id, "only");
        TaskRuntime rtB = new TaskRuntime(repo); // simulated restart
        int recovered = rtB.recoverInterrupted();
        ok(recovered == 1, "one interrupted step recovered");
        ok(rtB.get(t3.spec.id).steps.get("only").status
                == TaskRuntime.StepStatus.PENDING, "step back to pending");
        ok(rtB.get(t3.spec.id).status == TaskRuntime.TaskStatus.QUEUED,
                "task re-queued after recovery");

        // ---------- Orchestrator: team task + evidence rules ----------
        CerebroAgentBus bus = new CerebroAgentBus(new BusStorage());
        CerebroMemory mem = new CerebroMemory(new MemStorage());
        CerebroToolRegistry reg = new CerebroToolRegistry();
        TaskRuntime rt2 = new TaskRuntime(new TaskRuntime.InMemoryRepository());
        CerebroOrchestrator orch = new CerebroOrchestrator(rt2, bus, mem, reg);
        String teamId = orch.startTeamTask("Cieľ tímu", "");
        ok(rt2.get(teamId).steps.size() == 5, "team plan has 5 steps");
        ok(bus.count(teamId) >= 2, "bus recorded task start + plan");
        orch.startStep(teamId, "architect_plan");
        orch.completeStep(teamId, "architect_plan", "architekt", "plán hotový", null);
        ok(rt2.get(teamId).steps.get("architect_plan").evidence
                .containsKey("agent_output"), "orchestrator adds output evidence");
        ok(rt2.get(teamId).steps.get("architect_plan").evidence
                .containsKey("agent_identity"), "orchestrator adds identity evidence");
        // Completion without all steps must fail.
        fails(() -> orch.completeTask(teamId, "review", "final"),
                "completeTask blocked by unfinished steps");
        // Agent tool boundary: an unregistered tool is refused.
        ok(!orch.invokeAgentTool("nope", "", false).ok, "unknown tool refused");

        // ---------- Agent bus ----------
        bus.post("taskX", "A", "*", "NOTE", "prvá správa");
        ok(bus.count("taskX") == 1, "bus post/count");
        ok(bus.contextFor("taskX", "B", 2000).contains("prvá správa"),
                "bus context carries the message");
        bus.clearTask("taskX");
        ok(bus.count("taskX") == 0, "bus clearTask");

        // ---------- CerebroMemory: dedup, correct, forgetText (D6)
        MemStorage ms = new MemStorage();
        CerebroMemory m2 = new CerebroMemory(ms);
        String id1 = m2.remember(CerebroMemory.Kind.FACT, "personal",
                "Používateľ má rád kávu", 0.9f);
        String id2 = m2.remember(CerebroMemory.Kind.FACT, "personal",
                "používateľ ma rad kavu", 0.9f);
        ok(id1.equals(id2) && m2.snapshot().size() == 1,
                "folded duplicate does not grow memory");
        ok(m2.hasExact(CerebroMemory.Kind.FACT, "personal", "POUŽÍVATEĽ MÁ RÁD KÁVU"),
                "hasExact is fold-insensitive");
        String cid = m2.correct(CerebroMemory.Kind.FACT, "personal",
                "kávu", "Používateľ má rád čaj", 0.95f);
        ok(cid.equals(id1) && m2.snapshot().size() == 1
                && m2.snapshot().get(0).text.contains("čaj"),
                "correct replaces in place, no duplicate");
        ok(m2.forgetText(CerebroMemory.Kind.FACT, "personal",
                "používateľ ma rad caj") == 1, "forgetText removes the mirrored fact");
        ok(m2.snapshot().isEmpty(), "memory empty after forgetText");
        ok(m2.forgetText(CerebroMemory.Kind.FACT, "personal", "nič") == 0,
                "forgetText on missing text removes nothing");
        // Persistence: a new instance over the same storage sees data.
        m2.remember(CerebroMemory.Kind.LESSON, "proj", "Lekcia jedna", 0.8f);
        CerebroMemory m3 = new CerebroMemory(ms);
        ok(m3.snapshot().size() == 1
                && m3.snapshot().get(0).kind == CerebroMemory.Kind.LESSON,
                "memory persists across instances");

        // ---------- BackupPolicy allowlist ----------
        ok(BackupPolicy.settingAllowed("brain_pref"), "brain_pref exportable");
        ok(BackupPolicy.settingAllowed("ai_on_google"), "provider switch exportable");
        ok(!BackupPolicy.settingAllowed("gemini_key_enc"), "encrypted key never exported");
        ok(!BackupPolicy.settingAllowed("pin_hash"), "pin material never exported");
        ok(!BackupPolicy.settingAllowed("oauth_token"), "oauth never exported");
        ok(!BackupPolicy.settingAllowed("history"), "history never exported");
        ok(!BackupPolicy.settingAllowed("random_unknown_key"), "unknown key denied by default");
        ok(BackupPolicy.contentAllowed("agents"), "agents content exportable");
        ok(!BackupPolicy.contentAllowed("facts"), "facts are not a content key");
        ok(!BackupPolicy.settingAllowed(null), "null key denied");

        // ---------- CrashGuard format (D11) ----------
        String rec = CrashGuard.format(0L, "main",
                new IllegalStateException("niečo zlyhalo",
                        new NullPointerException("vnútorná príčina")));
        ok(rec.contains("IllegalStateException"), "crash record names the exception");
        ok(rec.contains("NullPointerException"), "crash record walks the cause chain");
        ok(rec.contains("main"), "crash record names the thread");
        ok(rec.length() <= 6000, "crash record is bounded");

        System.out.println("TestCerebroCore PASS (" + n + ")");
    }
}
