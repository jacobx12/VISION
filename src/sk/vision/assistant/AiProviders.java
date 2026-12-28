package sk.vision.assistant;

/** 4.3 AI and keys: provider registry + routing rules (pure logic,
 *  no Android imports, unit-tested off-device).
 *
 *  the user's screenshot spec: OpenRouter Free, NVIDIA Free, Google
 *  Free, Claude Paid, OpenAI Paid, offline model in the phone and
 *  Another AI with an OpenAI-style address. Free providers take
 *  turns when one is busy or fails; a paid provider is used only
 *  while Používateľ switches it on, and only after free and local options
 *  in Auto; the offline model is the no-API-cost fallback.
 *  Keys live only in the app, encrypted (*_enc), never in export
 *  or logs. Existing Gemini/Nvidia/OpenAI keys keep their old
 *  preference keys, so nothing is lost in the update. */
public final class AiProviders {
    private AiProviders() {}

    public static final String OPENROUTER = "openrouter";
    public static final String NVIDIA = "nvidia";
    public static final String GOOGLE = "google";
    public static final String GROQ = "groq";
    public static final String CLOUDFLARE = "cloudflare";
    public static final String CLAUDE = "claude";
    public static final String OPENAI = "openai";
    public static final String OFFLINE = "offline";
    public static final String CUSTOM = "custom";

    public static final class Provider {
        public final String id, title, tier; // tier: free/paid/offline/custom
        public final String endpoint, defaultModel, keyPref, modelPref;
        public final String[] models;
        public final String guideSk, guideEn;
        Provider(String id, String title, String tier, String endpoint,
                 String defaultModel, String keyPref, String modelPref,
                 String[] models, String guideSk, String guideEn) {
            this.id = id; this.title = title; this.tier = tier;
            this.endpoint = endpoint; this.defaultModel = defaultModel;
            this.keyPref = keyPref; this.modelPref = modelPref;
            this.models = models; this.guideSk = guideSk; this.guideEn = guideEn;
        }
        public boolean paid() { return "paid".equals(tier) || "custom".equals(tier); }
        public boolean free() { return "free".equals(tier); }
    }

    /** Screenshot order: free first, then paid, offline, another AI. */
    public static final Provider[] ALL = {
        new Provider(OPENROUTER, "OpenRouter", "free",
                "https://openrouter.ai/api/v1", "openrouter/free",
                "openrouter_key_enc", "openrouter_model",
                new String[]{"openrouter/free",
                        "google/gemma-4-31b-it:free",
                        "nvidia/nemotron-3-ultra-550b-a55b:free",
                        "nvidia/nemotron-3.5-lightning:free",
                        "liquid/lfm-3-1.7b:free"},
                "Kľúč získaš na openrouter.ai (Keys → Create Key). "
                        + "Free modely majú limity, preto sa striedajú s ostatnými free.",
                "Get a key at openrouter.ai (Keys → Create Key). "
                        + "Free models have limits, so they take turns with other free ones."),
        new Provider(NVIDIA, "NVIDIA", "free",
                Brain.NVIDIA_ENDPOINT, Brain.NVIDIA_DEFAULT_MODEL,
                "nvidia_key_enc", "nvidia_model", Brain.NVIDIA_MODELS,
                "Kľúč získaš na build.nvidia.com (prihlás sa, vyber model, Get API Key).",
                "Get a key at build.nvidia.com (sign in, pick a model, Get API Key)."),
        new Provider(GOOGLE, "Google", "free",
                "https://generativelanguage.googleapis.com/v1beta",
                Brain.DEFAULT_MODEL,
                "gemini_key_enc", "gemini_model", Brain.googleChoices(),
                "Použi API kľúč z Google AI Studio. Cena a limity závisia od projektu Google.",
                "Use your Google AI Studio API key. Billing and limits depend on your project."),
        new Provider(GROQ, "Groq (Free tier)", "free",
                "https://api.groq.com/openai/v1", "openai/gpt-oss-120b",
                "groq_key_enc", "groq_model",
                new String[]{"openai/gpt-oss-120b", "openai/gpt-oss-20b",
                        "qwen/qwen3.8-27b"},
                "Groq má bezplatný plán s limitmi podľa modelu a účtu. "
                        + "Modely sa načítajú z tvojho účtu cez Obnoviť katalóg; "
                        + "po prekročení limitu provider vráti 429. "
                        + "Kľúč získaš na console.groq.com.",
                "Groq has a free plan with model- and account-specific limits. "
                        + "Models load from your account via Refresh catalog; "
                        + "exceeding a limit returns 429. "
                        + "Get a key at console.groq.com."),
        // 5.3 Etapa 4: Cloudflare Workers AI, metered/paid tier,
        // off by default, saving the token does not enable it.
        new Provider(CLOUDFLARE, "Cloudflare Workers AI (kvóta + spotreba)", "paid",
                "", "@cf/meta/llama-3.1-8b-instruct",
                "cloudflare_token_enc", "cloudflare_model", new String[]{},
                "Vyžaduje Account ID a API token s oprávneniami Workers AI Read + Edit.\n"
                        + "10 000 Neurons denne bez poplatku; nad limitom sa účtuje spotreba. Niektoré modely vyžadujú platený plán.\n"
                        + "Provider je platený/meraný a ostane vypnutý, kým ho nezapneš.",
                "Requires Account ID and an API token with Workers AI Read + Edit.\n"
                        + "10,000 Neurons per day free; usage above the limit is billed. Some models require a paid plan.\n"
                        + "This metered provider stays off until you enable it."),
        new Provider(CLAUDE, "Claude", "paid",
                "https://api.anthropic.com/v1", "claude-sonnet-5-6",
                "claude_key_enc", "claude_model",
                new String[]{"claude-sonnet-5-6", "claude-opus-5-6",
                        "claude-sonnet-5-5", "claude-haiku-5-5",
                        "claude-opus-5-5", "claude-fable-5-2"},
                "Platený. Kľúč získaš na console.anthropic.com (API Keys). "
                        + "Po zapnutí sa použije až po free a lokálnych možnostiach.",
                "Paid. Get a key at console.anthropic.com (API Keys). "
                        + "When enabled, it is tried after free and local options."),
        new Provider(OPENAI, "OpenAI", "paid",
                "https://api.openai.com/v1", "gpt-6-luna",
                "openai_key_enc", "openai_model",
                new String[]{"gpt-6.3-astra", "gpt-6.2-sol", "gpt-6.1-terra",
                        "gpt-6-luna", "gpt-5-mini", "gpt-5",
                        "gpt-4o-mini"},
                "Platený. Kľúč získaš na platform.openai.com (API keys). "
                        + "Po zapnutí sa použije až po free a lokálnych možnostiach. "
                        + "Existujúci OpenAI kľúč zostáva.",
                "Paid. Get a key at platform.openai.com (API keys). "
                        + "When enabled, it is tried after free and local options. "
                        + "Your existing OpenAI key stays."),
        new Provider(OFFLINE, "Offline v telefóne", "offline",
                "", "qwen05", "", "offline_model",
                new String[]{"qwen05", "qwen15"},
                "Model beží priamo v telefóne, bez internetu a bez kľúča. "
                        + "Je to Qwen2.5 (Gemma bola zamknutá za licenciou), "
                        + "slabší než cloud, ale vždy záloha.",
                "The model runs in this phone, no internet and no key. "
                        + "It is Qwen2.5 (Gemma was licence-gated), weaker "
                        + "than cloud, but always the fallback."),
        new Provider(CUSTOM, "Another AI", "custom",
                "", "", "custom_key_enc", "custom_model",
                new String[]{},
                "Ľubovoľná služba s OpenAI-style adresou (…/v1). Cena podľa "
                        + "služby, preto sa použije len keď ju zapneš.",
                "Any service with an OpenAI-style address (…/v1). Price "
                        + "depends on the service, so it runs only while on."),
    };

    public static Provider byId(String id) {
        if (id == null) return null;
        // old brain/provider names keep working
        if ("gemini".equals(id)) id = GOOGLE;
        for (Provider p : ALL) if (p.id.equals(id)) return p;
        return null;
    }

    /** Preference key of the on/off switch. Free providers are on by
     *  default (they only run with the user's key); paid/custom are off
     *  by default and answer first only while switched on. */
    public static String onPref(String id) { return "ai_on_" + id; }

    public static boolean defaultOn(String id) {
        Provider p = byId(id);
        return p != null && (p.free() || OFFLINE.equals(p.id));
    }

    /** State line under the title, screenshot spirit. */
    public static String stateText(Provider p, boolean hasKey, boolean on,
                                   boolean offlineReady, boolean en) {
        String tier = GOOGLE.equals(p.id) ? "Gemini API" : CLOUDFLARE.equals(p.id)
                ? (en ? "Metered · daily free allowance"
                        : "Merané · denná free kvóta")
                : p.free() ? "Free" : p.paid()
                    ? (CUSTOM.equals(p.id)
                            ? (en ? "Your service" : "Tvoja služba") : "Paid")
                    : (en ? "In phone" : "V telefóne");
        if (OFFLINE.equals(p.id)) {
            return tier + " · " + (offlineReady
                    ? (en ? "Ready, works without internet"
                          : "Pripravený, funguje bez internetu")
                    : (en ? "Not downloaded yet" : "Ešte nestiahnutý"))
                    + (on ? "" : (en ? ", off" : ", vypnutý"));
        }
        String key = hasKey
                ? (en ? "Key added" : "Kľúč pridaný")
                : (en ? "Add a key" : "Pridaj kľúč");
        String sw = on ? (en ? "on" : "zapnutý") : (en ? "off" : "vypnutý");
        return tier + " · " + key + ", " + sw;
    }

    /**
     * Routing order for one request.
     * pref: auto/offline/<provider id>/gemini (old name).
     * available: provider ids that have a key (offline: model ready).
     * switchedOn: provider ids whose switch is on.
     * Auto online: free cloud first, then local offline, then
     * paid/custom only if explicitly enabled. Auto offline: local
     * first, then free cloud, then enabled paid/custom.
     * Explicit provider: only that one, and only while switched on
     * (paid rule holds even when picked by name).
     */
    public static java.util.List<String> routeOrder(String pref,
            java.util.Set<String> available,
            java.util.Set<String> switchedOn, boolean online) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (pref == null || pref.isEmpty()) pref = "auto";
        if ("gemini".equals(pref)) pref = GOOGLE;
        Provider priority=pref.endsWith("_first")?byId(pref.substring(0,pref.length()-6)):null;
        boolean googleFirst=priority!=null && priority.free();
        if (!googleFirst && !"auto".equals(pref)) {
            Provider p = byId(pref);
            if (p != null && available.contains(p.id)
                    && switchedOn.contains(p.id)) out.add(p.id);
            return out;
        }
        java.util.List<String> free = new java.util.ArrayList<>();
        java.util.List<String> paid = new java.util.ArrayList<>();
        for (Provider p : ALL) {
            if (!available.contains(p.id) || !switchedOn.contains(p.id)) {
                continue;
            }
            if (p.free()) free.add(p.id);
            else if (p.paid()) paid.add(p.id);
        }
        boolean offline = available.contains(OFFLINE)
                && switchedOn.contains(OFFLINE);
        // 5.1 Etapa 2 cost-safe policy: free cloud, then local
        // model (no API charge), then paid/custom only if Používateľ
        // explicitly enabled them. Explicit choice bypasses Auto.
        String first=googleFirst?priority.id:NVIDIA;
        if(free.remove(first)) free.add(0,first);
        if (online) {
            out.addAll(free);
            if (offline) out.add(OFFLINE);
            out.addAll(paid);
        } else {
            if (offline) out.add(OFFLINE);
            out.addAll(free);
            out.addAll(paid);
        }
        return out;
    }

    /**
     * 8.11 D5: routing order with a unified fallback. An explicit
     * single-provider choice used to mean zero backup — if that one
     * provider failed, the request failed (diagnostics B8). Now the
     * chosen provider stays first, but the Auto chain is appended as
     * backup, exactly like Auto itself falls through providers.
     * "Len offline" is the one exception: it is a mode, not a model
     * pick, and stays purely offline. Auto and "*_first" preferences
     * already carry their own chain and are returned unchanged.
     */
    public static java.util.List<String> routeOrderWithFallback(
            String pref, java.util.Set<String> available,
            java.util.Set<String> switchedOn, boolean online) {
        java.util.List<String> primary = routeOrder(pref, available,
                switchedOn, online);
        if (pref == null || pref.isEmpty() || "auto".equals(pref)
                || pref.endsWith("_first") || OFFLINE.equals(pref)) {
            return primary;
        }
        if (byId(pref) == null) return primary;
        java.util.List<String> out = new java.util.ArrayList<>(primary);
        for (String id : routeOrder("auto", available, switchedOn,
                online)) {
            if (!out.contains(id)) out.add(id);
        }
        return out;
    }

    /** First provider that would answer, or "none". */
    public static String first(String pref, java.util.Set<String> available,
                               java.util.Set<String> switchedOn,
                               boolean online) {
        java.util.List<String> order = routeOrder(pref, available,
                switchedOn, online);
        return order.isEmpty() ? "none" : order.get(0);
    }

    /** Busy/failure worth trying the next free provider for. Auth
     *  errors also move on: another provider may still answer, and
     *  the final error names every provider that failed. */
    public static boolean shouldFallback(int httpCode, boolean ok) {
        return !ok;
    }

    /** Human error per provider, never containing the key. */
    public static String errorText(String id, int code, boolean en) {
        if (NVIDIA.equals(id)) return Brain.nvidiaError(code, en);
        if (GOOGLE.equals(id)) return Brain.httpErrorText(code, en);
        String name = byId(id) == null ? id : byId(id).title;
        if (code == 401 || code == 403) return en
                ? name + " refused the key (HTTP " + code + "). Check the key in AI and keys."
                : name + " kľúč odmietol (HTTP " + code + "). Skontroluj kľúč v AI a kľúče.";
        if (code == 402) return en
                ? name + " needs credit (HTTP 402). Top up or switch it off."
                : name + " potrebuje kredit (HTTP 402). Dobi kredit alebo ho vypni.";
        if (code == 404) return en
                ? name + " model not found (HTTP 404). Pick another model."
                : name + " model sa nenašiel (HTTP 404). Vyber iný model.";
        if (code == 429) return en
                ? name + " is busy / limit reached (HTTP 429). The next provider takes over."
                : name + " je busy / limit (HTTP 429). Preberá ďalší provider.";
        if (code >= 500) return en
                ? name + " service trouble (HTTP " + code + "). The next provider takes over."
                : name + " má problém služby (HTTP " + code + "). Preberá ďalší provider.";
        return en ? name + " refused the request (HTTP " + code + ")."
                : name + " požiadavku odmietol (HTTP " + code + ").";
    }

    /** Old OpenAI-compatible endpoint: api.openai.com stays OpenAI,
     *  anything else was the user's custom service -> Another AI. */
    public static boolean isCustomEndpoint(String endpoint) {
        if (endpoint == null || endpoint.trim().isEmpty()) return false;
        String e = endpoint.trim().toLowerCase(java.util.Locale.ROOT);
        return !e.contains("api.openai.com");
    }

    /** Model shown/used: stored custom name wins, else default. */
    public static String modelFor(Provider p, String stored) {
        if (NVIDIA.equals(p.id)) return Brain.normalizeNvidiaModel(stored);
        if (stored != null && !stored.trim().isEmpty()) return stored.trim();
        return p.defaultModel;
    }

    public static String label(String id, boolean en) {
        Provider p = byId(id);
        if (p == null) return en ? "offline commands only" : "len offline príkazy";
        if (GOOGLE.equals(p.id)) return "Google (Gemini)";
        if (OFFLINE.equals(p.id)) {
            return en ? "offline model" : "offline model";
        }
        return p.title;
    }
}
