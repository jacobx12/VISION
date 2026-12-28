package sk.vision.assistant;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Small, bounded, on-device journal for VISION's multi-step work.
 *
 * It records the user's objective, the plan returned by the model, real tool
 * calls/results and the final reported answer. A model-reported result is
 * deliberately stored as REPORTED, not as verified completion. This gives
 * follow-up turns useful continuity without pretending that work continued
 * in the background or that a task was independently verified.
 *
 * Storage is injected so the class can be tested without Android APIs.
 */
public final class JarvisWorkJournal {
    public interface Storage {
        String read();
        void write(String value);
    }

    public enum Status { ACTIVE, REPORTED, BLOCKED }

    public static final class ToolEvent {
        public final String tool;
        public final boolean success;
        public final String resultSummary;
        public final long at;

        ToolEvent(String tool, boolean success, String resultSummary, long at) {
            this.tool = tool;
            this.success = success;
            this.resultSummary = resultSummary;
            this.at = at;
        }
    }

    public static final class TaskEntry {
        public final String id;
        public final String objective;
        public Status status;
        public final long createdAt;
        public long updatedAt;
        public final List<String> plan = new ArrayList<>();
        public final List<ToolEvent> tools = new ArrayList<>();
        public String summary = "";

        TaskEntry(String id, String objective, Status status, long createdAt,
                  long updatedAt) {
            this.id = id;
            this.objective = objective;
            this.status = status;
            this.createdAt = createdAt;
            this.updatedAt = updatedAt;
        }
    }

    private static final int MAGIC = 0x56574A31; // VWJ1
    private static final int MAX_TASKS = 12;
    private static final int MAX_PLAN_STEPS = 10;
    private static final int MAX_TOOL_EVENTS = 24;
    private static final int MAX_OBJECTIVE = 1200;
    private static final int MAX_SUMMARY = 1200;
    private static final int MAX_TOOL_RESULT = 560;
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(api[_ -]?key|access[_ -]?token|refresh[_ -]?token|password|passwd|secret)\\s*[:=]\\s*[^\\s,;]+"
    );
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[a-z0-9._~+/-]+=*");

    private final Storage storage;
    private final List<TaskEntry> tasks = new ArrayList<>();
    private boolean loaded;

    public JarvisWorkJournal(Storage storage) {
        if (storage == null) throw new IllegalArgumentException("storage is required");
        this.storage = storage;
    }

    /** Explicit task-continuation phrases, separate from ordinary follow-up questions. */
    public static boolean isExplicitContinuation(String raw) {
        if (raw == null) return false;
        String folded = Commands.fold(raw).trim().replaceAll("[?.!]+$", "");
        String[] phrases = {"pokracuj", "pokracuj dalej", "pokracuj v ulohe",
                "dokoncuj", "dokonci", "dokoncit", "dorob", "pokračuj",
                "pokračuj ďalej", "dokonči", "continue", "continue the task",
                "resume", "resume task", "finish it", "keep going"};
        for (String phrase : phrases) {
            String key = Commands.fold(phrase);
            if (folded.equals(key) || folded.startsWith(key + " ")) return true;
        }
        return false;
    }

    /** Start a new deep-work record, or reopen the most recent unfinished/reported record for a follow-up. */
    public synchronized String beginOrResume(String objective, boolean continuation) {
        load();
        if (continuation) {
            TaskEntry previous = latestResumable();
            if (previous != null) {
                previous.status = Status.ACTIVE;
                previous.updatedAt = System.currentTimeMillis();
                persist();
                return previous.id;
            }
        }
        String safeObjective = clean(objective, MAX_OBJECTIVE);
        if (safeObjective.isEmpty()) safeObjective = "Nešpecifikovaná úloha";
        long now = System.currentTimeMillis();
        TaskEntry task = new TaskEntry(UUID.randomUUID().toString(), safeObjective,
                Status.ACTIVE, now, now);
        tasks.add(0, task);
        while (tasks.size() > MAX_TASKS) tasks.remove(tasks.size() - 1);
        persist();
        return task.id;
    }

    public synchronized void savePlan(String taskId, List<String> plan) {
        TaskEntry task = find(taskId);
        if (task == null || plan == null) return;
        task.plan.clear();
        for (String step : plan) {
            String value = clean(step, 180);
            if (!value.isEmpty()) task.plan.add(value);
            if (task.plan.size() >= MAX_PLAN_STEPS) break;
        }
        task.updatedAt = System.currentTimeMillis();
        persist();
    }

    /** Arguments are intentionally not stored; they may contain private data or credentials. */
    public synchronized void recordTool(String taskId, String tool,
                                         boolean success, String result) {
        TaskEntry task = find(taskId);
        if (task == null) return;
        task.tools.add(new ToolEvent(clean(tool, 80), success,
                clean(result, MAX_TOOL_RESULT), System.currentTimeMillis()));
        while (task.tools.size() > MAX_TOOL_EVENTS) task.tools.remove(0);
        task.updatedAt = System.currentTimeMillis();
        persist();
    }

    /** Store what the model reported, but do not label it independently verified. */
    public synchronized void markReported(String taskId, String summary) {
        TaskEntry task = find(taskId);
        if (task == null) return;
        task.summary = clean(summary, MAX_SUMMARY);
        task.status = Status.REPORTED;
        task.updatedAt = System.currentTimeMillis();
        persist();
    }

    public synchronized void markBlocked(String taskId, String reason) {
        TaskEntry task = find(taskId);
        if (task == null) return;
        task.summary = clean(reason, MAX_SUMMARY);
        task.status = Status.BLOCKED;
        task.updatedAt = System.currentTimeMillis();
        persist();
    }

    public synchronized int resumableCount() {
        load();
        int count = 0;
        for (TaskEntry task : tasks) {
            if (task.status == Status.ACTIVE || task.status == Status.REPORTED
                    || task.status == Status.BLOCKED) count++;
        }
        return count;
    }

    /** Count only work that is genuinely active or blocked, for startup greetings. */
    public synchronized int activeCount() {
        load();
        int count = 0;
        for (TaskEntry task : tasks) {
            if (task.status == Status.ACTIVE || task.status == Status.BLOCKED) count++;
        }
        return count;
    }

    /** Bounded continuation context. It describes prior work, not proof of completion. */
    public synchronized String contextFor(String taskId, boolean en) {
        load();
        TaskEntry task = find(taskId);
        if (task == null) return "";
        StringBuilder out = new StringBuilder();
        out.append(en ? "PERSISTED WORK JOURNAL (local device):\n"
                      : "ULOŽENÝ PRACOVNÝ DENNÍK (lokálne zariadenie):\n");
        out.append(en ? "Objective: " : "Cieľ: ").append(task.objective).append('\n');
        out.append(en ? "Status: " : "Stav: ").append(statusText(task.status, en)).append('\n');
        if (!task.plan.isEmpty()) {
            out.append(en ? "Previously proposed plan:\n" : "Predchádzajúci navrhnutý plán:\n");
            for (int i = 0; i < task.plan.size(); i++) {
                out.append(i + 1).append(". ").append(task.plan.get(i)).append('\n');
            }
        }
        if (!task.tools.isEmpty()) {
            out.append(en ? "Real tool calls and returned results:\n"
                          : "Skutočné volania nástrojov a vrátené výsledky:\n");
            int from = Math.max(0, task.tools.size() - 8);
            for (int i = from; i < task.tools.size(); i++) {
                ToolEvent event = task.tools.get(i);
                out.append("- ").append(event.tool).append(" [")
                        .append(event.success ? (en ? "success" : "úspech")
                                              : (en ? "failed" : "zlyhalo"))
                        .append("]: ").append(event.resultSummary).append('\n');
            }
        }
        if (!task.summary.isEmpty()) {
            out.append(en ? "Last reported summary (not independently verified): "
                          : "Posledné oznámené zhrnutie (nie je nezávisle overené): ")
                    .append(task.summary).append('\n');
        }
        out.append(en
                ? "Use this journal only as continuity context. Re-check current state before acting. A REPORTED status is not proof of completion. Do not claim background execution."
                : "Tento denník použi iba na nadviazanie kontextu. Pred konaním znovu over aktuálny stav. Stav OZNÁMENÉ nie je dôkazom dokončenia. Netvrď, že práca pokračovala na pozadí.");
        return out.toString();
    }

    public synchronized List<TaskEntry> snapshot() {
        load();
        return Collections.unmodifiableList(new ArrayList<>(tasks));
    }

    private TaskEntry latestResumable() {
        for (TaskEntry task : tasks) {
            if (task.status == Status.ACTIVE || task.status == Status.REPORTED
                    || task.status == Status.BLOCKED) return task;
        }
        return null;
    }

    private TaskEntry find(String id) {
        if (id == null || id.trim().isEmpty()) return null;
        load();
        for (TaskEntry task : tasks) if (id.equals(task.id)) return task;
        return null;
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        String encoded = storage.read();
        if (encoded == null || encoded.isEmpty()) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(
                Base64.getDecoder().decode(encoded)))) {
            if (in.readInt() != MAGIC) return;
            int count = bounded(in.readInt(), 0, MAX_TASKS);
            for (int i = 0; i < count; i++) {
                String id = readText(in, 80);
                String objective = readText(in, MAX_OBJECTIVE);
                Status status = Status.valueOf(readText(in, 20));
                long created = in.readLong();
                long updated = in.readLong();
                TaskEntry task = new TaskEntry(id, objective, status, created, updated);
                task.summary = readText(in, MAX_SUMMARY);
                int planCount = bounded(in.readInt(), 0, MAX_PLAN_STEPS);
                for (int p = 0; p < planCount; p++) task.plan.add(readText(in, 180));
                int toolCount = bounded(in.readInt(), 0, MAX_TOOL_EVENTS);
                for (int t = 0; t < toolCount; t++) {
                    String tool = readText(in, 80);
                    boolean success = in.readBoolean();
                    String result = readText(in, MAX_TOOL_RESULT);
                    long at = in.readLong();
                    task.tools.add(new ToolEvent(tool, success, result, at));
                }
                tasks.add(task);
            }
        } catch (Exception invalid) {
            // Corrupt/old data is left untouched until a new explicit write.
            tasks.clear();
        }
    }

    private void persist() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeInt(MAGIC);
                out.writeInt(tasks.size());
                for (TaskEntry task : tasks) {
                    writeText(out, task.id, 80);
                    writeText(out, task.objective, MAX_OBJECTIVE);
                    writeText(out, task.status.name(), 20);
                    out.writeLong(task.createdAt);
                    out.writeLong(task.updatedAt);
                    writeText(out, task.summary, MAX_SUMMARY);
                    out.writeInt(Math.min(task.plan.size(), MAX_PLAN_STEPS));
                    for (int i = 0; i < task.plan.size() && i < MAX_PLAN_STEPS; i++)
                        writeText(out, task.plan.get(i), 180);
                    int start = Math.max(0, task.tools.size() - MAX_TOOL_EVENTS);
                    out.writeInt(task.tools.size() - start);
                    for (int i = start; i < task.tools.size(); i++) {
                        ToolEvent event = task.tools.get(i);
                        writeText(out, event.tool, 80);
                        out.writeBoolean(event.success);
                        writeText(out, event.resultSummary, MAX_TOOL_RESULT);
                        out.writeLong(event.at);
                    }
                }
            }
            storage.write(Base64.getEncoder().encodeToString(bytes.toByteArray()));
        } catch (Exception ignored) {
            // Do not crash the assistant because local journal storage failed.
        }
    }

    private static void writeText(DataOutputStream out, String value, int max) throws Exception {
        String safe = clean(value, max);
        byte[] bytes = safe.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readText(DataInputStream in, int max) throws Exception {
        int length = bounded(in.readInt(), 0, max * 4);
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return clean(new String(bytes, StandardCharsets.UTF_8), max);
    }

    private static int bounded(int value, int min, int max) throws Exception {
        if (value < min || value > max) throw new Exception("Journal field out of bounds");
        return value;
    }

    private static String clean(String value, int max) {
        if (value == null) return "";
        String safe = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        safe = SECRET.matcher(safe).replaceAll("$1=[redacted]");
        safe = BEARER.matcher(safe).replaceAll("Bearer [redacted]");
        if (safe.length() > max) safe = safe.substring(0, max) + "…";
        return safe;
    }

    private static String statusText(Status status, boolean en) {
        if (status == Status.ACTIVE) return en ? "active in this session" : "aktívna v aktuálnej relácii";
        if (status == Status.BLOCKED) return en ? "blocked" : "zablokovaná";
        return en ? "reported; completion not independently verified"
                  : "oznámená; dokončenie nie je nezávisle overené";
    }
}
