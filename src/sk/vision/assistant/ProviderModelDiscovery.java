package sk.vision.assistant;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Live model discovery. Catalog presence is NOT proof that a model can
 * perform chat/tool/vision calls. The user must run the provider test.
 * Blocking network calls: invoke only from a worker thread.
 */
public final class ProviderModelDiscovery {
    private ProviderModelDiscovery() {}

    public static final class ModelOption {
        public final String id;
        public final String name;
        public final boolean free;
        public final boolean chatCandidate;
        public final String costLabel;
        ModelOption(String id, String name, boolean free, boolean chatCandidate,
                    String costLabel) {
            this.id = id;
            this.name = name;
            this.free = free;
            this.chatCandidate = chatCandidate;
            this.costLabel = costLabel;
        }
        @Override public String toString() { return name + " (" + id + ")"; }
    }

    public static final class Result {
        public final String providerId;
        public final List<ModelOption> models;
        public final int httpCode;
        public final String error;
        Result(String providerId, List<ModelOption> models, int httpCode, String error) {
            this.providerId = providerId;
            this.models = Collections.unmodifiableList(models);
            this.httpCode = httpCode;
            this.error = error == null ? "" : error;
        }
        public boolean ok() { return httpCode >= 200 && httpCode < 300 && !models.isEmpty(); }
    }

    public static Result fetch(String providerId, String apiKey) {
        return fetch(providerId, apiKey, "");
    }

    /** 5.3 Etapa 4: Cloudflare needs the account id for its catalog. */
    public static Result fetch(String providerId, String apiKey,
                               String accountId) {
        if (AiProviders.CLOUDFLARE.equals(providerId)) {
            if (apiKey == null || apiKey.trim().isEmpty()) {
                return new Result(providerId, new ArrayList<ModelOption>(), 0,
                        "API token nie je uložený.");
            }
            return fetchCloudflare(apiKey, accountId);
        }
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return new Result(providerId, new ArrayList<ModelOption>(), 0,
                    "API kľúč nie je uložený.");
        }
        String url;
        if (AiProviders.GOOGLE.equals(providerId)) {
            url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000";
        } else if (AiProviders.CLAUDE.equals(providerId)) {
            url = "https://api.anthropic.com/v1/models?limit=1000&lifecycle%5B%5D=active";
        } else if (AiProviders.OPENROUTER.equals(providerId)) {
            url = "https://openrouter.ai/api/v1/models";
        } else if (AiProviders.NVIDIA.equals(providerId)) {
            url = "https://integrate.api.nvidia.com/v1/models";
        } else if (AiProviders.GROQ.equals(providerId)) {
            url = "https://api.groq.com/openai/v1/models";
        } else if (AiProviders.OPENAI.equals(providerId)) {
            url = "https://api.openai.com/v1/models";
        } else {
            return new Result(providerId, new ArrayList<ModelOption>(), 0,
                    "Tento provider zatiaľ nemá podporovaný katalóg.");
        }
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Accept", "application/json");
            if (AiProviders.GOOGLE.equals(providerId)) {
                c.setRequestProperty("x-goog-api-key", apiKey);
            } else if (AiProviders.CLAUDE.equals(providerId)) {
                c.setRequestProperty("x-api-key", apiKey);
                c.setRequestProperty("anthropic-version", "2026-10-21");
            } else {
                c.setRequestProperty("Authorization", "Bearer " + apiKey);
            }
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 300
                    ? c.getInputStream() : c.getErrorStream();
            String body = in == null ? "" : readAll(in);
            if (code < 200 || code >= 300) {
                return new Result(providerId, new ArrayList<ModelOption>(), code,
                        "HTTP " + code + (body.isEmpty() ? "" : ": " + safeError(body)));
            }
            List<ModelOption> models = parse(providerId, body);
            return new Result(providerId, models, code,
                    models.isEmpty() ? "API nevrátilo použiteľné modely." : "");
        } catch (Exception e) {
            return new Result(providerId, new ArrayList<ModelOption>(), 0,
                    e.getClass().getSimpleName() + ": " + safeError(e.getMessage()));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static Result fetchCloudflare(String apiKey, String accountId) {
        String account = accountId == null ? "" : accountId.trim();
        if (!isValidCloudflareAccountId(account)) {
            return new Result(AiProviders.CLOUDFLARE, new ArrayList<ModelOption>(), 0,
                    "Cloudflare Account ID musí mať 32 hexadecimálnych znakov.");
        }
        List<ModelOption> all = new ArrayList<>();
        int lastCode = 200;
        int totalPages = 1;
        for (int page = 1; page <= totalPages && page <= 100; page++) {
            HttpURLConnection c = null;
            try {
                String url = "https://api.cloudflare.com/client/v4/accounts/"
                        + account + "/ai/models?provider_id=workers-ai"
                        + "&modality=text-generation&per_page=100&page=" + page;
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setRequestProperty("Accept", "application/json");
                c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
                lastCode = c.getResponseCode();
                InputStream in = lastCode >= 200 && lastCode < 300
                        ? c.getInputStream() : c.getErrorStream();
                String body = in == null ? "" : readAll(in);
                if (lastCode < 200 || lastCode >= 300) {
                    return new Result(AiProviders.CLOUDFLARE,
                            new ArrayList<ModelOption>(), lastCode,
                            "HTTP " + lastCode + (body.isEmpty() ? ""
                                    : ": " + safeError(body)));
                }
                all.addAll(parse(AiProviders.CLOUDFLARE, body));
                JSONObject root = new JSONObject(body);
                JSONObject info = root.optJSONObject("result_info");
                if (info != null) {
                    int count = info.optInt("total_count", 0);
                    int perPage = Math.max(1, info.optInt("per_page", 100));
                    totalPages = Math.max(1, (count + perPage - 1) / perPage);
                } else if (page == 1) {
                    totalPages = 1;
                }
            } catch (Exception e) {
                return new Result(AiProviders.CLOUDFLARE,
                        new ArrayList<ModelOption>(), 0,
                        e.getClass().getSimpleName() + ": " + safeError(e.getMessage()));
            } finally {
                if (c != null) c.disconnect();
            }
        }
        Collections.sort(all, new Comparator<ModelOption>() {
            @Override public int compare(ModelOption a, ModelOption b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return new Result(AiProviders.CLOUDFLARE, all, lastCode,
                all.isEmpty() ? "Cloudflare nevrátil Workers AI text-generation modely." : "");
    }

    static boolean isValidCloudflareAccountId(String value) {
        return value != null && value.trim().matches("(?i)[a-f0-9]{32}");
    }

    /** Parse actual provider response. Kept package-visible for unit tests. */
    static List<ModelOption> parse(String providerId, String body) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray data = AiProviders.CLOUDFLARE.equals(providerId)
                ? root.optJSONArray("result")
                : AiProviders.GOOGLE.equals(providerId)
                    ? root.optJSONArray("models") : root.optJSONArray("data");
        List<ModelOption> out = new ArrayList<>();
        if (data == null) return out;
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item == null) continue;
            String id = AiProviders.CLOUDFLARE.equals(providerId)
                    ? item.optString("model_id", "") : item.optString("id", "");
            String name = AiProviders.CLOUDFLARE.equals(providerId)
                    ? item.optString("name", "")
                    : item.optString("displayName",
                        item.optString("display_name", ""));
            if (AiProviders.CLAUDE.equals(providerId)
                    && !"active".equals(item.optString("lifecycle", "active"))) {
                continue;
            }
            if (id.isEmpty() && AiProviders.GOOGLE.equals(providerId)) {
                id = item.optString("name", "");
            }
            if (id.startsWith("models/")) id = id.substring("models/".length());
            if (id.isEmpty()) continue;
            if (AiProviders.CLOUDFLARE.equals(providerId)
                    && !(id.startsWith("@cf/") || id.startsWith("@hf/"))) {
                continue; // Exclude non-Workers-AI catalog providers.
            }
            if (name.isEmpty()) name = id;
            boolean chat = true;
            if (AiProviders.CLOUDFLARE.equals(providerId)) {
                String modality = item.optString("modality", "");
                String task = item.optString("task", "");
                chat = "text-generation".equalsIgnoreCase(modality)
                        || "text generation".equalsIgnoreCase(task);
            } else if (AiProviders.GOOGLE.equals(providerId)) {
                JSONArray methods = item.optJSONArray("supportedGenerationMethods");
                chat = false;
                if (methods != null) {
                    for (int j = 0; j < methods.length(); j++) {
                        if ("generateContent".equalsIgnoreCase(methods.optString(j))) {
                            chat = true; break;
                        }
                    }
                }
            }
            boolean free = false;
            if (AiProviders.OPENROUTER.equals(providerId)) {
                free = isZeroPriced(item);
                // OpenRouter catalog contains paid and free models. Only
                // expose actual $0 entries in its free-tier picker.
                if (!free) continue;
            } else if (AiProviders.GROQ.equals(providerId)) {
                // Groq's /models endpoint lists models beyond its free plan.
                // Keep only model IDs published in the Free Plan Limits
                // table; this prevents selecting a metered model by accident.
                if (!isGroqFreeChatModel(id)) continue;
                free = true;
            }
            if (!chat) continue;
            out.add(new ModelOption(id, name, free, true,
                    costLabel(providerId, free)));
        }
        Collections.sort(out, new Comparator<ModelOption>() {
            @Override public int compare(ModelOption a, ModelOption b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    private static String costLabel(String providerId, boolean free) {
        if (AiProviders.CLOUDFLARE.equals(providerId))
            return "10k Neurons/day free; above that may be billed";
        if (AiProviders.OPENROUTER.equals(providerId) && free) return "FREE model";
        if (AiProviders.GROQ.equals(providerId) && free) return "FREE tier, quota";
        if (AiProviders.NVIDIA.equals(providerId)) return "NVIDIA endpoint; verify plan";
        if (AiProviders.GOOGLE.equals(providerId)) return "Google tier/quota; verify billing";
        if (AiProviders.OPENAI.equals(providerId)
                || AiProviders.CLAUDE.equals(providerId)) return "PAID API";
        return "pricing not verified";
    }

    private static boolean isGroqFreeChatModel(String id) {
        return "openai/gpt-oss-120b".equals(id)
                || "openai/gpt-oss-20b".equals(id)
                || "qwen/qwen3.8-27b".equals(id);
    }

    private static boolean isZeroPriced(JSONObject item) {
        JSONObject pricing = item.optJSONObject("pricing");
        if (pricing == null) return item.optString("id", "").endsWith(":free");
        String prompt = pricing.optString("prompt", "");
        String completion = pricing.optString("completion", "");
        try {
            return Double.parseDouble(prompt) == 0.0
                    && Double.parseDouble(completion) == 0.0;
        } catch (Exception ignored) {
            return item.optString("id", "").endsWith(":free");
        }
    }

    private static String readAll(InputStream in) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder();
        char[] buf = new char[4096];
        int n;
        while ((n = r.read(buf)) >= 0) b.append(buf, 0, n);
        r.close();
        return b.toString();
    }

    private static String safeError(String value) {
        if (value == null) return "";
        String v = value.replaceAll("(?i)(sk-[A-Za-z0-9_-]{8,}|gsk_[A-Za-z0-9_-]{8,}|nvapi-[A-Za-z0-9_-]{8,})",
                "[REDACTED]");
        return v.length() > 350 ? v.substring(0, 350) : v;
    }
}
