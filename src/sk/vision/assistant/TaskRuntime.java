package sk.vision.assistant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure-Java task execution core for Ultron 5.0.
 *
 * This module deliberately has no Android or provider dependencies. It owns
 * task state, step dependencies, retry policy, recovery and completion
 * verification. Android persistence and AI/tool execution are adapters around
 * this core, not part of it.
 */
public final class TaskRuntime {
    public enum TaskStatus {
        CREATED, PLANNED, WAITING_APPROVAL, QUEUED, RUNNING, BLOCKED, VERIFYING,
        COMPLETED, FAILED, CANCELLED
    }

    public enum StepStatus {
        PENDING, RUNNING, SUCCEEDED, FAILED, BLOCKED, SKIPPED
    }

    public enum Risk {
        LOW, MEDIUM, HIGH, CRITICAL
    }

    public static final class StepSpec {
        public final String id;
        public final String title;
        public final String role;
        public final List<String> dependsOn;
        public final List<String> requiredEvidence;

        public StepSpec(String id, String title, String role,
                        List<String> dependsOn, List<String> requiredEvidence) {
            this.id = required(id, "step id");
            this.title = required(title, "step title");
            this.role = role == null ? "general" : role.trim();
            this.dependsOn = immutableCopy(dependsOn);
            this.requiredEvidence = immutableCopy(requiredEvidence);
        }
    }

    public static final class TaskSpec {
        public final String id;
        public final String objective;
        public final String constraints;
        public final Risk risk;
        public final boolean approvalRequired;
        public final int maxRetries;
        public final List<String> completionCriteria;
        public final long createdAt;

        public TaskSpec(String id, String objective, String constraints,
                        Risk risk, boolean approvalRequired, int maxRetries,
                        List<String> completionCriteria, long createdAt) {
            this.id = required(id, "task id");
            this.objective = required(objective, "objective");
            this.constraints = constraints == null ? "" : constraints.trim();
            this.risk = risk == null ? Risk.MEDIUM : risk;
            this.approvalRequired = approvalRequired || this.risk == Risk.HIGH || this.risk == Risk.CRITICAL;
            this.maxRetries = Math.max(0, Math.min(10, maxRetries));
            this.completionCriteria = immutableCopy(completionCriteria);
            this.createdAt = createdAt;
            if (this.completionCriteria.isEmpty()) {
                throw new IllegalArgumentException("At least one completion criterion is required");
            }
        }
    }

    public static final class Step {
        public final StepSpec spec;
        public StepStatus status;
        public int attempts;
        public long startedAt;
        public long finishedAt;
        public String output;
        public String lastError;
        public final Map<String, String> evidence = new LinkedHashMap<>();

        Step(StepSpec spec) {
            this.spec = spec;
            this.status = StepStatus.PENDING;
            this.output = "";
            this.lastError = "";
        }
    }

    public static final class Task {
        public final TaskSpec spec;
        public TaskStatus status;
        public final Map<String, Step> steps = new LinkedHashMap<>();
        public final Map<String, String> evidence = new LinkedHashMap<>();
        public String lastError = "";
        public long updatedAt;

        Task(TaskSpec spec) {
            this.spec = spec;
            this.status = TaskStatus.CREATED;
            this.updatedAt = System.currentTimeMillis();
        }

        public List<Step> steps() {
            return Collections.unmodifiableList(new ArrayList<>(steps.values()));
        }
    }

    /** Persistence boundary. Android can implement this with SQLite/Room. */
    public interface Repository {
        void save(Task task);
        Task get(String taskId);
        List<Task> all();
    }

    /** Test adapter only. Do not use as durable Android storage. */
    public static final class InMemoryRepository implements Repository {
        private final Map<String, Task> data = new LinkedHashMap<>();
        @Override public synchronized void save(Task task) { data.put(task.spec.id, task); }
        @Override public synchronized Task get(String id) { return data.get(id); }
        @Override public synchronized List<Task> all() {
            return new ArrayList<>(data.values());
        }
    }

    public static final class RuntimeException extends Exception {
        public RuntimeException(String message) { super(message); }
    }

    private final Repository repository;

    public TaskRuntime(Repository repository) {
        if (repository == null) throw new IllegalArgumentException("repository is required");
        this.repository = repository;
    }

    public Task create(String objective, String constraints, Risk risk,
                       boolean approvalRequired, int maxRetries,
                       List<String> completionCriteria) {
        TaskSpec spec = new TaskSpec(UUID.randomUUID().toString(), objective,
                constraints, risk, approvalRequired, maxRetries,
                completionCriteria, System.currentTimeMillis());
        Task task = new Task(spec);
        persist(task);
        return task;
    }

    /** Attach a validated DAG plan. Cycles, missing dependencies and duplicate IDs are rejected. */
    public void setPlan(String taskId, List<StepSpec> plan) throws RuntimeException {
        Task task = requireTask(taskId);
        requireMutable(task);
        if (plan == null || plan.isEmpty()) throw new RuntimeException("Plan cannot be empty");
        if (plan.size() > 250) throw new RuntimeException("Plan exceeds 250 steps");

        Map<String, Step> candidate = new LinkedHashMap<>();
        for (StepSpec spec : plan) {
            if (spec == null) throw new RuntimeException("Plan contains an empty step");
            if (candidate.containsKey(spec.id)) throw new RuntimeException("Duplicate step: " + spec.id);
            candidate.put(spec.id, new Step(spec));
        }
        for (Step step : candidate.values()) {
            for (String dependency : step.spec.dependsOn) {
                if (!candidate.containsKey(dependency)) {
                    throw new RuntimeException("Missing dependency " + dependency + " for " + step.spec.id);
                }
                if (dependency.equals(step.spec.id)) {
                    throw new RuntimeException("Step cannot depend on itself: " + dependency);
                }
            }
        }
        if (hasCycle(candidate)) throw new RuntimeException("Plan contains a dependency cycle");

        task.steps.clear();
        task.steps.putAll(candidate);
        task.status = task.spec.approvalRequired
                ? TaskStatus.WAITING_APPROVAL : TaskStatus.PLANNED;
        task.updatedAt = System.currentTimeMillis();
        persist(task);
    }

    /** Explicit approval is required before an approval-gated task can be queued. */
    public void approve(String taskId) throws RuntimeException {
        Task task = requireTask(taskId);
        if (task.status != TaskStatus.WAITING_APPROVAL || !task.spec.approvalRequired) {
            throw new RuntimeException("This task is not waiting for approval");
        }
        if (task.steps.isEmpty()) throw new RuntimeException("Cannot approve a task without a plan");
        task.status = TaskStatus.QUEUED;
        touch(task);
    }

    public void enqueue(String taskId) throws RuntimeException {
        Task task = requireTask(taskId);
        if (task.status != TaskStatus.PLANNED) {
            throw new RuntimeException("Only a planned task can be queued");
        }
        task.status = TaskStatus.QUEUED;
        touch(task);
    }

    /** Returns the next step whose dependencies are all complete, or null. */
    public Step nextReadyStep(String taskId) throws RuntimeException {
        Task task = requireTask(taskId);
        if (task.status != TaskStatus.QUEUED && task.status != TaskStatus.RUNNING) {
            throw new RuntimeException("Task is not queued or running");
        }
        for (Step step : task.steps.values()) {
            if (step.status == StepStatus.PENDING && dependenciesDone(task, step)) {
                return step;
            }
        }
        return null;
    }

    public void startStep(String taskId, String stepId) throws RuntimeException {
        Task task = requireTask(taskId);
        if (task.status != TaskStatus.QUEUED && task.status != TaskStatus.RUNNING) {
            throw new RuntimeException("Task is not runnable");
        }
        Step step = requireStep(task, stepId);
        if (step.status != StepStatus.PENDING || !dependenciesDone(task, step)) {
            throw new RuntimeException("Step is not ready: " + stepId);
        }
        step.status = StepStatus.RUNNING;
        step.attempts++;
        step.startedAt = System.currentTimeMillis();
        step.finishedAt = 0L;
        task.status = TaskStatus.RUNNING;
        touch(task);
    }

    public void completeStep(String taskId, String stepId, String output,
                             Map<String, String> evidence) throws RuntimeException {
        Task task = requireTask(taskId);
        Step step = requireStep(task, stepId);
        if (step.status != StepStatus.RUNNING) throw new RuntimeException("Step is not running");
        Map<String, String> safeEvidence = cleanEvidence(evidence);
        for (String key : step.spec.requiredEvidence) {
            if (!safeEvidence.containsKey(key)) {
                throw new RuntimeException("Missing step evidence: " + key);
            }
        }
        step.output = output == null ? "" : output;
        step.evidence.putAll(safeEvidence);
        step.status = StepStatus.SUCCEEDED;
        step.finishedAt = System.currentTimeMillis();
        step.lastError = "";
        task.evidence.putAll(safeEvidence);
        touch(task);
    }

    public void failStep(String taskId, String stepId, String error) throws RuntimeException {
        Task task = requireTask(taskId);
        Step step = requireStep(task, stepId);
        if (step.status != StepStatus.RUNNING) throw new RuntimeException("Step is not running");
        step.lastError = error == null ? "Unknown error" : error;
        step.finishedAt = System.currentTimeMillis();
        if (step.attempts <= task.spec.maxRetries) {
            step.status = StepStatus.PENDING;
            task.status = TaskStatus.QUEUED;
        } else {
            step.status = StepStatus.FAILED;
            task.status = TaskStatus.FAILED;
            task.lastError = "Step " + stepId + " exceeded retry limit: " + step.lastError;
        }
        touch(task);
    }

    /** Finalization succeeds only when all steps and all task criteria have evidence. */
    public void verifyAndComplete(String taskId, Map<String, String> finalEvidence)
            throws RuntimeException {
        Task task = requireTask(taskId);
        if (task.status != TaskStatus.QUEUED && task.status != TaskStatus.RUNNING
                && task.status != TaskStatus.VERIFYING) {
            throw new RuntimeException("Task is not ready for verification");
        }
        for (Step step : task.steps.values()) {
            if (step.status != StepStatus.SUCCEEDED) {
                throw new RuntimeException("Cannot complete: step " + step.spec.id
                        + " is " + step.status);
            }
        }
        task.status = TaskStatus.VERIFYING;
        task.evidence.putAll(cleanEvidence(finalEvidence));
        for (String criterion : task.spec.completionCriteria) {
            if (!hasEvidence(task, criterion)) {
                persist(task);
                throw new RuntimeException("Completion evidence missing: " + criterion);
            }
        }
        task.status = TaskStatus.COMPLETED;
        task.lastError = "";
        touch(task);
    }

    public void block(String taskId, String reason) throws RuntimeException {
        Task task = requireTask(taskId);
        if (isTerminal(task.status)) throw new RuntimeException("Task is already terminal");
        task.status = TaskStatus.BLOCKED;
        task.lastError = reason == null ? "Blocked" : reason;
        touch(task);
    }

    public void resume(String taskId) throws RuntimeException {
        Task task = requireTask(taskId);
        if (task.status != TaskStatus.BLOCKED) {
            throw new RuntimeException("Task cannot be resumed");
        }
        task.status = TaskStatus.QUEUED;
        task.lastError = "";
        touch(task);
    }

    public void cancel(String taskId) throws RuntimeException {
        Task task = requireTask(taskId);
        if (isTerminal(task.status)) throw new RuntimeException("Task is already terminal");
        task.status = TaskStatus.CANCELLED;
        touch(task);
    }

    /**
     * Call on app startup. A step interrupted while RUNNING is safely returned
     * to PENDING; its attempt count remains, so retry limits still apply.
     */
    public int recoverInterrupted() {
        int recovered = 0;
        for (Task task : repository.all()) {
            if (task.status == TaskStatus.RUNNING || task.status == TaskStatus.VERIFYING) {
                for (Step step : task.steps.values()) {
                    if (step.status == StepStatus.RUNNING) {
                        step.status = StepStatus.PENDING;
                        step.lastError = "Recovered after process interruption";
                        step.finishedAt = System.currentTimeMillis();
                        recovered++;
                    }
                }
                if (task.status != TaskStatus.FAILED) task.status = TaskStatus.QUEUED;
                touch(task);
            }
        }
        return recovered;
    }

    public Task get(String taskId) { return repository.get(taskId); }
    public List<Task> all() { return repository.all(); }

    private Task requireTask(String id) throws RuntimeException {
        Task task = repository.get(id);
        if (task == null) throw new RuntimeException("Task not found: " + id);
        return task;
    }

    private static Step requireStep(Task task, String id) throws RuntimeException {
        Step step = task.steps.get(id);
        if (step == null) throw new RuntimeException("Step not found: " + id);
        return step;
    }

    private static void requireMutable(Task task) throws RuntimeException {
        if (isTerminal(task.status) || task.status == TaskStatus.RUNNING) {
            throw new RuntimeException("Task plan can no longer be changed");
        }
    }

    private static boolean dependenciesDone(Task task, Step step) {
        for (String id : step.spec.dependsOn) {
            Step dependency = task.steps.get(id);
            if (dependency == null || dependency.status != StepStatus.SUCCEEDED) return false;
        }
        return true;
    }

    private static boolean hasEvidence(Task task, String key) {
        String value = task.evidence.get(key);
        return value != null && !value.trim().isEmpty();
    }

    private static Map<String, String> cleanEvidence(Map<String, String> input) {
        Map<String, String> out = new LinkedHashMap<>();
        if (input == null) return out;
        for (Map.Entry<String, String> entry : input.entrySet()) {
            if (entry.getKey() != null && !entry.getKey().trim().isEmpty()
                    && entry.getValue() != null && !entry.getValue().trim().isEmpty()) {
                out.put(entry.getKey().trim(), entry.getValue().trim());
            }
        }
        return out;
    }

    private static boolean isTerminal(TaskStatus status) {
        return status == TaskStatus.COMPLETED || status == TaskStatus.FAILED
                || status == TaskStatus.CANCELLED;
    }

    private static boolean hasCycle(Map<String, Step> steps) {
        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();
        for (String id : steps.keySet()) {
            if (visit(id, steps, visiting, visited)) return true;
        }
        return false;
    }

    private static boolean visit(String id, Map<String, Step> steps,
                                 Set<String> visiting, Set<String> visited) {
        if (visited.contains(id)) return false;
        if (!visiting.add(id)) return true;
        for (String dep : steps.get(id).spec.dependsOn) {
            if (visit(dep, steps, visiting, visited)) return true;
        }
        visiting.remove(id);
        visited.add(id);
        return false;
    }

    private static List<String> immutableCopy(List<String> values) {
        List<String> out = new ArrayList<>();
        if (values != null) {
            for (String value : values) {
                if (value != null && !value.trim().isEmpty()) out.add(value.trim());
            }
        }
        return Collections.unmodifiableList(out);
    }

    private static String required(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value.trim();
    }

    private void touch(Task task) {
        task.updatedAt = System.currentTimeMillis();
        persist(task);
    }

    private void persist(Task task) { repository.save(task); }
}
