package sk.vision.assistant;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Android persistence adapter for TaskRuntime. Uses the existing encrypted-
 * settings Store only as a local SharedPreferences-backed key/value layer.
 * All runtime operations must be called from a worker thread because commits
 * are synchronous to make checkpoints survive process termination.
 */
public final class AndroidTaskRepository implements TaskRuntime.Repository {
    private static final String KEY = "task_runtime_v1";
    private final Store store;
    private final Map<String, TaskRuntime.Task> tasks = new LinkedHashMap<>();
    private boolean loaded;

    public AndroidTaskRepository(Store store) {
        if (store == null) throw new IllegalArgumentException("store is required");
        this.store = store;
        loadOnce();
    }

    @Override public synchronized void save(TaskRuntime.Task task) {
        loadOnce();
        tasks.put(task.spec.id, task);
        persistAll();
    }

    @Override public synchronized TaskRuntime.Task get(String taskId) {
        loadOnce();
        return tasks.get(taskId);
    }

    @Override public synchronized List<TaskRuntime.Task> all() {
        loadOnce();
        return new ArrayList<>(tasks.values());
    }

    private void loadOnce() {
        if (loaded) return;
        loaded = true;
        String raw = store.get(KEY, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                TaskRuntime.Task task = decodeTask(array.getJSONObject(i));
                if (task != null) tasks.put(task.spec.id, task);
            }
        } catch (Exception ignored) {
            // Preserve the original value for diagnosis; never overwrite it
            // until the first intentional save from the runtime.
        }
    }

    private void persistAll() {
        JSONArray array = new JSONArray();
        for (TaskRuntime.Task task : tasks.values()) {
            array.put(encodeTask(task));
        }
        store.putSync(KEY, array.toString());
    }

    private static JSONObject encodeTask(TaskRuntime.Task task) {
        JSONObject out = new JSONObject();
        try {
            TaskRuntime.TaskSpec spec = task.spec;
            out.put("id", spec.id);
            out.put("objective", spec.objective);
            out.put("constraints", spec.constraints);
            out.put("risk", spec.risk.name());
            out.put("approvalRequired", spec.approvalRequired);
            out.put("maxRetries", spec.maxRetries);
            out.put("completionCriteria", strings(spec.completionCriteria));
            out.put("createdAt", spec.createdAt);
            out.put("status", task.status.name());
            out.put("lastError", task.lastError);
            out.put("updatedAt", task.updatedAt);
            JSONObject evidence = new JSONObject();
            for (Map.Entry<String, String> entry : task.evidence.entrySet()) {
                evidence.put(entry.getKey(), entry.getValue());
            }
            out.put("evidence", evidence);

            JSONArray steps = new JSONArray();
            for (TaskRuntime.Step step : task.steps.values()) {
                JSONObject item = new JSONObject();
                item.put("id", step.spec.id);
                item.put("title", step.spec.title);
                item.put("role", step.spec.role);
                item.put("dependsOn", strings(step.spec.dependsOn));
                item.put("requiredEvidence", strings(step.spec.requiredEvidence));
                item.put("status", step.status.name());
                item.put("attempts", step.attempts);
                item.put("startedAt", step.startedAt);
                item.put("finishedAt", step.finishedAt);
                item.put("output", step.output);
                item.put("lastError", step.lastError);
                JSONObject stepEvidence = new JSONObject();
                for (Map.Entry<String, String> entry : step.evidence.entrySet()) {
                    stepEvidence.put(entry.getKey(), entry.getValue());
                }
                item.put("evidence", stepEvidence);
                steps.put(item);
            }
            out.put("steps", steps);
        } catch (Exception ignored) {}
        return out;
    }

    private static TaskRuntime.Task decodeTask(JSONObject in) {
        try {
            String id = in.getString("id");
            TaskRuntime.Risk risk = enumValue(TaskRuntime.Risk.class,
                    in.optString("risk"), TaskRuntime.Risk.MEDIUM);
            TaskRuntime.TaskSpec spec = new TaskRuntime.TaskSpec(
                    id, in.getString("objective"), in.optString("constraints", ""),
                    risk, in.optBoolean("approvalRequired", false),
                    in.optInt("maxRetries", 1),
                    readStrings(in.optJSONArray("completionCriteria")),
                    in.optLong("createdAt", System.currentTimeMillis()));
            TaskRuntime.Task task = new TaskRuntime.Task(spec);
            task.status = enumValue(TaskRuntime.TaskStatus.class,
                    in.optString("status"), TaskRuntime.TaskStatus.CREATED);
            task.lastError = in.optString("lastError", "");
            task.updatedAt = in.optLong("updatedAt", System.currentTimeMillis());
            readMap(in.optJSONObject("evidence"), task.evidence);

            JSONArray steps = in.optJSONArray("steps");
            if (steps != null) {
                for (int i = 0; i < steps.length(); i++) {
                    JSONObject item = steps.optJSONObject(i);
                    if (item == null) continue;
                    TaskRuntime.StepSpec stepSpec = new TaskRuntime.StepSpec(
                            item.getString("id"), item.getString("title"),
                            item.optString("role", "general"),
                            readStrings(item.optJSONArray("dependsOn")),
                            readStrings(item.optJSONArray("requiredEvidence")));
                    TaskRuntime.Step step = new TaskRuntime.Step(stepSpec);
                    step.status = enumValue(TaskRuntime.StepStatus.class,
                            item.optString("status"), TaskRuntime.StepStatus.PENDING);
                    step.attempts = Math.max(0, item.optInt("attempts", 0));
                    step.startedAt = item.optLong("startedAt", 0L);
                    step.finishedAt = item.optLong("finishedAt", 0L);
                    step.output = item.optString("output", "");
                    step.lastError = item.optString("lastError", "");
                    readMap(item.optJSONObject("evidence"), step.evidence);
                    task.steps.put(stepSpec.id, step);
                }
            }
            return task;
        } catch (Exception invalid) {
            return null;
        }
    }

    private static JSONArray strings(List<String> values) {
        JSONArray out = new JSONArray();
        if (values != null) for (String value : values) out.put(value);
        return out;
    }

    private static List<String> readStrings(JSONArray array) {
        List<String> out = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String value = array.optString(i, "");
                if (!value.trim().isEmpty()) out.add(value);
            }
        }
        return out;
    }

    private static void readMap(JSONObject object, Map<String, String> target) {
        if (object == null) return;
        JSONArray names = object.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i, "");
            String value = object.optString(key, "");
            if (!key.trim().isEmpty() && !value.trim().isEmpty()) target.put(key, value);
        }
    }

    private static <T extends Enum<T>> T enumValue(Class<T> type, String value, T fallback) {
        try { return Enum.valueOf(type, value); }
        catch (Exception ignored) { return fallback; }
    }
}
