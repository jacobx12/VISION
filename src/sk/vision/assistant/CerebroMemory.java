package sk.vision.assistant;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Bounded, searchable long-term memory for project facts and validated lessons.
 * Secrets are redacted before persistence. Callers must explicitly decide what
 * is worth remembering; raw conversation transcripts are never ingested.
 */
public final class CerebroMemory {
    public interface Storage { String read(); void write(String value); }
    public enum Kind { FACT, PROJECT, DECISION, LESSON, SKILL, PREFERENCE }
    public static final int MAX_RECORDS = 120;
    private static final int MAGIC = 0x56434D31; // VCM1

    public static final class Record {
        public final String id, scope, text;
        public final Kind kind;
        public final long createdAt;
        public final float confidence;
        Record(String id, Kind kind, String scope, String text,
               long createdAt, float confidence) {
            this.id=id; this.kind=kind; this.scope=scope; this.text=text;
            this.createdAt=createdAt; this.confidence=confidence;
        }
    }

    private final Storage storage;
    private final List<Record> records = new ArrayList<>();
    private boolean loaded;

    public CerebroMemory(Storage storage) {
        if (storage == null) throw new IllegalArgumentException("storage is required");
        this.storage = storage;
    }

    public synchronized boolean hasExact(Kind kind, String scope, String text) {
        load();
        if (kind == null || text == null) return false;
        String safeScope = clean(scope, 72);
        String safeText = CerebroAgentBus.redact(clean(text, 900));
        String folded = Commands.fold(safeText);
        for (Record record : records) {
            if (record.kind == kind && record.scope.equals(safeScope)
                    && Commands.fold(record.text).equals(folded)) return true;
        }
        return false;
    }

    public synchronized String remember(Kind kind, String scope,
                                        String text, float confidence) {
        load();
        if (kind == null) throw new IllegalArgumentException("kind is required");
        String safeScope = clean(scope, 72);
        String safeText = CerebroAgentBus.redact(clean(text, 900));
        if (safeText.length() < 4) return "";
        // Avoid duplicates in the same scope without growing the memory graph.
        String folded = Commands.fold(safeText);
        for (int i = records.size()-1; i >= 0; i--) {
            Record old = records.get(i);
            if (old.kind == kind && old.scope.equals(safeScope)
                    && Commands.fold(old.text).equals(folded)) {
                records.set(i, new Record(old.id, kind, safeScope, safeText,
                        System.currentTimeMillis(), clamp(confidence)));
                persist(); return old.id;
            }
        }
        String id = UUID.randomUUID().toString();
        records.add(new Record(id, kind, safeScope, safeText,
                System.currentTimeMillis(), clamp(confidence)));
        while (records.size() > MAX_RECORDS) records.remove(0);
        persist(); return id;
    }

    /** 8.9 Memory Engine 2.0: a user correction replaces the matching
     *  old record in place (same id, no duplicate). The match is the
     *  newest record of the same kind+scope whose folded text contains
     *  the folded fragment (at least 3 chars). When nothing matches,
     *  the correction is stored as a new record. Returns the record id,
     *  or "" when the new text is too short to store. */
    public synchronized String correct(Kind kind, String scope,
                                       String matchFragment, String newText,
                                       float confidence) {
        load();
        if (kind == null) throw new IllegalArgumentException("kind is required");
        String safeScope = clean(scope, 72);
        String safeText = CerebroAgentBus.redact(clean(newText, 900));
        if (safeText.length() < 4) return "";
        String frag = Commands.fold(matchFragment == null ? "" : matchFragment);
        if (frag.length() >= 3) {
            for (int i = records.size() - 1; i >= 0; i--) {
                Record old = records.get(i);
                if (old.kind == kind && old.scope.equals(safeScope)
                        && Commands.fold(old.text).contains(frag)) {
                    records.set(i, new Record(old.id, kind, safeScope, safeText,
                            System.currentTimeMillis(), clamp(confidence)));
                    persist(); return old.id;
                }
            }
        }
        return remember(kind, scope, newText, confidence);
    }

    public synchronized List<Record> search(String query, String scope, int limit) {
        load();
        final String q = Commands.fold(query == null ? "" : query);
        final String wantedScope = clean(scope, 72);
        List<Record> matches = new ArrayList<>();
        for (Record r : records) {
            if (!wantedScope.isEmpty() && !r.scope.isEmpty()
                    && !r.scope.equals(wantedScope)) continue;
            if (q.isEmpty() || score(q, r) > 0) matches.add(r);
        }
        Collections.sort(matches, new Comparator<Record>() {
            @Override public int compare(Record a, Record b) {
                int score = Float.compare(score(q,b), score(q,a));
                if (score != 0) return score;
                return Long.compare(b.createdAt, a.createdAt);
            }
        });
        int cap = Math.max(0, Math.min(20, limit));
        if (matches.size() > cap) matches = new ArrayList<>(matches.subList(0, cap));
        return Collections.unmodifiableList(matches);
    }

    public synchronized String contextFor(String query, String scope, int limit) {
        List<Record> found = search(query, scope, limit);
        if (found.isEmpty()) return "";
        StringBuilder out = new StringBuilder("CEREBRO LONG-TERM MEMORY (saved items, not guaranteed current):\n");
        for (Record r : found) {
            out.append("- [").append(r.kind.name()).append("] ");
            if (!r.scope.isEmpty()) out.append("{").append(r.scope).append("} ");
            out.append(r.text).append("\n");
        }
        out.append("Re-check time-sensitive details before acting.\n");
        return out.toString();
    }

    public synchronized List<Record> snapshot() {
        load(); return Collections.unmodifiableList(new ArrayList<>(records));
    }

    public synchronized void forget(String id) {
        if (id == null || id.trim().isEmpty()) return;
        load();
        for (int i = records.size() - 1; i >= 0; i--) {
            if (records.get(i).id.equals(id)) {
                records.remove(i);
                persist();
                return;
            }
        }
    }

    /** 8.12 D6: remove every record of this kind+scope whose folded
     *  text equals the given text. Used to mirror a Store.Fact
     *  deletion so the two fact stores cannot drift apart. Returns
     *  how many records were removed. */
    public synchronized int forgetText(Kind kind, String scope, String text) {
        load();
        if (kind == null || text == null) return 0;
        String safeScope = clean(scope, 72);
        String folded = Commands.fold(CerebroAgentBus.redact(clean(text, 900)));
        int removed = 0;
        for (int i = records.size() - 1; i >= 0; i--) {
            Record r = records.get(i);
            if (r.kind == kind && r.scope.equals(safeScope)
                    && Commands.fold(r.text).equals(folded)) {
                records.remove(i); removed++;
            }
        }
        if (removed > 0) persist();
        return removed;
    }

    public synchronized void forgetScope(String scope) {
        load(); String key = clean(scope,72);
        for (int i=records.size()-1;i>=0;i--) if(records.get(i).scope.equals(key)) records.remove(i);
        persist();
    }

    public synchronized void clearAll() {
        load(); records.clear(); persist();
    }

    private static float score(String query, Record r) {
        if (query == null || query.isEmpty()) return 1f;
        String hay = Commands.fold(r.scope + " " + r.kind.name() + " " + r.text);
        String[] parts = query.split("[^a-z0-9]+") ;
        int hits=0, total=0;
        for (String part : parts) {
            if (part.length() < 3) continue;
            total++;
            if (hay.contains(part)) hits++;
        }
        if (total == 0 || hits == 0) return 0f;
        float freshness = Math.max(0f, 1f - (System.currentTimeMillis()-r.createdAt)/(float)(180L*24*60*60*1000));
        return (hits/(float)total) * (0.75f + r.confidence*0.25f) + freshness*0.05f;
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        String encoded=storage.read(); if(encoded==null||encoded.isEmpty()) return;
        try (DataInputStream in=new DataInputStream(new ByteArrayInputStream(
                java.util.Base64.getDecoder().decode(encoded)))) {
            if(in.readInt()!=MAGIC) return;
            int n=Math.max(0,Math.min(MAX_RECORDS,in.readInt()));
            for(int i=0;i<n;i++) {
                String id=in.readUTF(); Kind kind=Kind.valueOf(in.readUTF());
                String scope=clean(in.readUTF(),72), text=CerebroAgentBus.redact(clean(in.readUTF(),900));
                long at=in.readLong(); float conf=in.readFloat();
                if(!text.isEmpty()) records.add(new Record(id,kind,scope,text,at,clamp(conf)));
            }
        } catch(Exception ignored) { records.clear(); }
    }

    private void persist() {
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(DataOutputStream out=new DataOutputStream(bytes)) {
                out.writeInt(MAGIC); out.writeInt(records.size());
                for(Record r:records) {
                    out.writeUTF(r.id); out.writeUTF(r.kind.name()); out.writeUTF(r.scope);
                    out.writeUTF(r.text); out.writeLong(r.createdAt); out.writeFloat(r.confidence);
                }
            }
            storage.write(java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()));
        } catch(Exception ignored) { }
    }

    private static float clamp(float value) { return Math.max(0f,Math.min(1f,value)); }
    private static String clean(String s,int max) {
        if(s==null)return ""; String v=s.replace('\u0000',' ').replaceAll("[\\r\\t]+"," ").trim();
        return v.length()>max?v.substring(0,max):v;
    }
}
