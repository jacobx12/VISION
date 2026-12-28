package sk.vision.assistant;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Persistent, bounded message bus shared by CEREBRO agents.
 * Pure Java: Android persistence is supplied through Storage.
 */
public final class CerebroAgentBus {
    public interface Storage { String read(); void write(String value); }

    public static final int MAX_MESSAGES = 180;
    public static final int MAX_MESSAGE_CHARS = 2800;
    private static final int MAGIC = 0x56434231; // VCB1
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(api[_ -]?key|access[_ -]?token|refresh[_ -]?token|password|passwd|secret|authorization|cookie)\\s*[:=]\\s*[^\\s,;]+"
    );
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[a-z0-9._~+/-]+=*");
    private static final Pattern JWT = Pattern.compile("(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{12,}\\.[A-Za-z0-9_-]{12,}\\.[A-Za-z0-9_-]{8,}(?![A-Za-z0-9_-])");

    public static final class Message {
        public final String id, taskId, from, to, type, body;
        public final long at;
        Message(String id, String taskId, String from, String to,
                String type, String body, long at) {
            this.id = id; this.taskId = taskId; this.from = from;
            this.to = to; this.type = type; this.body = body; this.at = at;
        }
    }

    private final Storage storage;
    private final List<Message> messages = new ArrayList<>();
    private boolean loaded;

    public CerebroAgentBus(Storage storage) {
        if (storage == null) throw new IllegalArgumentException("storage is required");
        this.storage = storage;
    }

    public synchronized Message post(String taskId, String from, String to,
                                     String type, String body) {
        load();
        String safeTask = clean(taskId, 80);
        if (safeTask.isEmpty()) throw new IllegalArgumentException("taskId is required");
        String safeBody = redact(clean(body, MAX_MESSAGE_CHARS));
        if (safeBody.isEmpty()) return null;
        Message message = new Message(UUID.randomUUID().toString(), safeTask,
                clean(from, 48), clean(to == null ? "*" : to, 48),
                clean(type == null ? "MESSAGE" : type, 32), safeBody,
                System.currentTimeMillis());
        messages.add(message);
        trim();
        persist();
        return message;
    }

    public synchronized List<Message> history(String taskId) {
        load();
        List<Message> out = new ArrayList<>();
        for (Message m : messages) if (m.taskId.equals(taskId)) out.add(m);
        return Collections.unmodifiableList(out);
    }

    /** Messages available to an agent: broadcast plus messages addressed to it. */
    public synchronized String contextFor(String taskId, String agentId, int maxChars) {
        load();
        int cap = Math.max(256, Math.min(14000, maxChars));
        StringBuilder out = new StringBuilder();
        for (Message m : messages) {
            if (!m.taskId.equals(taskId)) continue;
            if (!"*".equals(m.to) && !m.to.equals(agentId)) continue;
            String line = "[" + m.type + "] " + m.from + " -> " + m.to + ": " + m.body + "\n";
            if (out.length() + line.length() > cap) continue;
            out.append(line);
        }
        return out.toString();
    }

    public synchronized int count(String taskId) {
        load(); int count = 0;
        for (Message m : messages) if (m.taskId.equals(taskId)) count++;
        return count;
    }

    public synchronized void clearTask(String taskId) {
        load();
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).taskId.equals(taskId)) messages.remove(i);
        }
        persist();
    }

    private void trim() {
        while (messages.size() > MAX_MESSAGES) messages.remove(0);
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        String encoded = storage.read();
        if (encoded == null || encoded.isEmpty()) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(
                java.util.Base64.getDecoder().decode(encoded)))) {
            if (in.readInt() != MAGIC) return;
            int count = Math.max(0, Math.min(MAX_MESSAGES, in.readInt()));
            for (int i = 0; i < count; i++) {
                String id = in.readUTF(), task = in.readUTF(), from = in.readUTF();
                String to = in.readUTF(), type = in.readUTF(), body = in.readUTF();
                long at = in.readLong();
                if (!task.isEmpty() && !body.isEmpty()) {
                    messages.add(new Message(id, task, from, to, type,
                            redact(clean(body, MAX_MESSAGE_CHARS)), at));
                }
            }
        } catch (Exception ignored) { messages.clear(); }
        trim();
    }

    private void persist() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeInt(MAGIC); out.writeInt(messages.size());
                for (Message m : messages) {
                    out.writeUTF(m.id); out.writeUTF(m.taskId); out.writeUTF(m.from);
                    out.writeUTF(m.to); out.writeUTF(m.type); out.writeUTF(m.body);
                    out.writeLong(m.at);
                }
            }
            storage.write(java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()));
        } catch (Exception ignored) { }
    }

    static String redact(String value) {
        if (value == null) return "";
        String safe = SECRET.matcher(value).replaceAll("$1=[redacted]");
        safe = BEARER.matcher(safe).replaceAll("Bearer [redacted]");
        return JWT.matcher(safe).replaceAll("[redacted-token]");
    }

    private static String clean(String value, int max) {
        if (value == null) return "";
        String s = value.replace('\u0000', ' ').replaceAll("[\\r\\t]+", " ").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
