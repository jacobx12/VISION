package sk.vision.assistant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Provider-neutral model recommendation logic.
 *
 * The catalog itself is populated by provider adapters (remote API model
 * lists and installed local models). This class never assumes that a model
 * exists or is free merely because its name looks familiar.
 */
public final class ModelCatalog {
    private ModelCatalog() {}

    public enum Capability {
        TEXT, REASONING, CODE, TOOL_CALLING, VISION, AUDIO,
        EMBEDDINGS, LONG_CONTEXT
    }

    public enum Task {
        CHAT, PLANNING, PROGRAMMING, SCREEN_UNDERSTANDING,
        VOICE, KNOWLEDGE_RETRIEVAL
    }

    public enum Tier { FREE, PAID, LOCAL }
    public enum Verification { UNTESTED, PASSED, FAILED }

    public static final class Model {
        public final String providerId;
        public final String modelId;
        public final String displayName;
        public final Tier tier;
        public final Set<Capability> capabilities;
        public final Verification verification;
        public final boolean enabled;
        public final boolean downloadable;
        public final long estimatedBytes;

        public Model(String providerId, String modelId, String displayName,
                     Tier tier, Set<Capability> capabilities,
                     Verification verification, boolean enabled,
                     boolean downloadable, long estimatedBytes) {
            this.providerId = clean(providerId);
            this.modelId = clean(modelId);
            this.displayName = clean(displayName);
            this.tier = tier == null ? Tier.FREE : tier;
            this.capabilities = capabilities == null || capabilities.isEmpty()
                    ? Collections.<Capability>emptySet()
                    : Collections.unmodifiableSet(EnumSet.copyOf(capabilities));
            this.verification = verification == null
                    ? Verification.UNTESTED : verification;
            this.enabled = enabled;
            this.downloadable = downloadable;
            this.estimatedBytes = Math.max(0L, estimatedBytes);
        }

        public boolean usable() {
            return !providerId.isEmpty() && !modelId.isEmpty()
                    && enabled && verification != Verification.FAILED;
        }
    }

    public static final class Recommendation {
        public final Model model;
        public final int score;
        public final String reason;

        Recommendation(Model model, int score, String reason) {
            this.model = model;
            this.score = score;
            this.reason = reason;
        }
    }

    public static List<Recommendation> recommend(List<Model> models,
            Task task, boolean allowPaid) {
        List<Recommendation> out = new ArrayList<>();
        if (models == null || task == null) return out;
        for (Model m : models) {
            if (m == null || !m.usable()) continue;
            if (m.tier == Tier.PAID && !allowPaid) continue;
            int score = 0;
            List<String> reasons = new ArrayList<>();
            switch (task) {
                case CHAT:
                    score += has(m, Capability.TEXT, 5, reasons);
                    score += has(m, Capability.REASONING, 2, reasons);
                    break;
                case PLANNING:
                    score += has(m, Capability.REASONING, 5, reasons);
                    score += has(m, Capability.TOOL_CALLING, 3, reasons);
                    break;
                case PROGRAMMING:
                    score += has(m, Capability.CODE, 6, reasons);
                    score += has(m, Capability.REASONING, 2, reasons);
                    score += has(m, Capability.TOOL_CALLING, 1, reasons);
                    break;
                case SCREEN_UNDERSTANDING:
                    score += has(m, Capability.VISION, 7, reasons);
                    score += has(m, Capability.TOOL_CALLING, 1, reasons);
                    break;
                case VOICE:
                    score += has(m, Capability.AUDIO, 7, reasons);
                    score += has(m, Capability.TEXT, 2, reasons);
                    break;
                case KNOWLEDGE_RETRIEVAL:
                    score += has(m, Capability.EMBEDDINGS, 7, reasons);
                    score += has(m, Capability.LONG_CONTEXT, 2, reasons);
                    break;
            }
            if (m.verification == Verification.PASSED) {
                score += 4;
                reasons.add("overený testom");
            } else {
                reasons.add("ešte neotestovaný");
            }
            if (m.tier == Tier.FREE) {
                score += 3;
                reasons.add("bezplatná API vrstva");
            } else if (m.tier == Tier.LOCAL) {
                score += 4;
                reasons.add("lokálny model bez poplatku za API");
            }
            if (score > 0) {
                out.add(new Recommendation(m, score,
                        join(reasons, ", ")));
            }
        }
        Collections.sort(out, new Comparator<Recommendation>() {
            @Override public int compare(Recommendation a, Recommendation b) {
                int score = Integer.compare(b.score, a.score);
                if (score != 0) return score;
                return a.model.modelId.compareToIgnoreCase(b.model.modelId);
            }
        });
        return out;
    }

    private static int has(Model m, Capability c, int points,
                           List<String> reasons) {
        if (m.capabilities.contains(c)) {
            reasons.add(label(c));
            return points;
        }
        return 0;
    }

    private static String label(Capability c) {
        switch (c) {
            case TOOL_CALLING: return "nástroje";
            case LONG_CONTEXT: return "dlhý kontext";
            case VISION: return "obraz";
            case AUDIO: return "audio";
            case EMBEDDINGS: return "embeddingy";
            case CODE: return "programovanie";
            case REASONING: return "uvažovanie";
            default: return "text";
        }
    }

    private static String join(List<String> values, String separator) {
        StringBuilder b = new StringBuilder();
        for (String value : values) {
            if (b.length() > 0) b.append(separator);
            b.append(value);
        }
        return b.toString();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
