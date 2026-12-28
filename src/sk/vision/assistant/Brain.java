package sk.vision.assistant;

/** Pure logic for AI brain selection, Gemini model migration and error
 *  messages. No Android imports so it can be unit-tested off-device. */
public final class Brain {
    private Brain() {}

    public static final String DEFAULT_MODEL = "gemini-flash-lite-latest";

    /** Candidates tried in order by "find a working model" and the ladder.
     *  The old 2.x/1.5 names are deliberately absent: Google returns 404
     *  "no longer available to new users" for them on new projects.
     *  8.8: "gemini-flash-latest" is absent too — it is a floating alias
     *  that kept timing out in real use (2026-12-28); only concrete,
     *  verified model names are tried automatically. */
    public static final String[] MODEL_CANDIDATES = {
        "gemini-flash-lite-latest",
        "gemini-3.5-flash-lite",
        "gemini-3.8-flash",
        "gemini-3.6-flash"
    };

    public static final String HELIUM = "gemini-helium";
    // Opt-in only. Automatic discovery never probes Helium on its own.
    static String[] googleChoices() { return ladder(HELIUM); }

    /** True for model names Google has retired for new projects, and
     *  (8.8) for the floating "gemini-flash-latest" alias, which is
     *  migrated to the concrete DEFAULT_MODEL instead of being used. */
    public static boolean isRetiredModel(String model) {
        if (model == null) return true;
        String m = model.trim().toLowerCase(java.util.Locale.ROOT);
        if (m.isEmpty()) return true;
        return m.startsWith("gemini-1.") || m.startsWith("gemini-2.")
                || m.equals("gemini-pro") || m.contains("-preview")
                || m.contains("exp") || m.equals("gemini-flash-latest");
    }

    /** Returns the model to use after migration, or null if unchanged. */
    public static String migratedModel(String stored) {
        if (stored == null || stored.trim().isEmpty()) return DEFAULT_MODEL;
        if (isRetiredModel(stored)) return DEFAULT_MODEL;
        return null;
    }

    /** Ladder order: chosen model first (if not retired), then candidates. */
    public static String[] ladder(String primary) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        if (primary != null && !primary.trim().isEmpty() && !isRetiredModel(primary)) {
            out.add(primary.trim());
        }
        for (String c : MODEL_CANDIDATES) out.add(c);
        return out.toArray(new String[0]);
    }

    /** Human explanation of an HTTP error from an AI provider, SK/EN.
     *  Never includes the API key. */
    public static String httpErrorText(int code, boolean en) {
        switch (code) {
            case 400:
                return en ? "HTTP 400 — the request was rejected. Check the model name."
                        : "HTTP 400 — požiadavka bola odmietnutá. Skontroluj názov modelu.";
            case 401:
            case 403:
                return en ? "HTTP " + code + " — the API key was not accepted. "
                        + "Create a new key in Google AI Studio and paste it here in the app."
                        : "HTTP " + code + " — API kľúč nebol prijatý. Vytvor si nový "
                        + "kľúč v Google AI Studio a vlož ho sem do appky.";
            case 404:
                return en ? "HTTP 404 — this model is not available for your key "
                        + "(Google retired older models for new projects). "
                        + "Tap „Find a working model“ and I will pick one that answers. "
                        + "No subscription is needed, a free key is enough."
                        : "HTTP 404 — tento model nie je pre tvoj kľúč dostupný "
                        + "(Google staršie modely novým projektom vypol). Ťukni na "
                        + "„Nájsť funkčný model“ a vyberiem taký, ktorý odpovedá. "
                        + "Predplatné netreba, stačí free kľúč.";
            case 429:
                return en ? "HTTP 429 — free quota exhausted for now. Try again later "
                        + "or use the offline model."
                        : "HTTP 429 — free kvóta je nateraz vyčerpaná. Skús neskôr "
                        + "alebo použi offline model.";
            default:
                if (code >= 500) {
                    return en ? "HTTP " + code + " — the AI service is having trouble. "
                            + "Try again in a moment."
                            : "HTTP " + code + " — AI služba má problém. Skús o chvíľu znova.";
                }
                return en ? "HTTP " + code + " — the AI service refused the request."
                        : "HTTP " + code + " — AI služba požiadavku odmietla.";
        }
    }

    // ---------------- brain selection ----------------
    public static final String BRAIN_AUTO = "auto";
    public static final String BRAIN_OFFLINE = "offline";
    public static final String BRAIN_GEMINI = "gemini";
    public static final String BRAIN_OPENAI = "openai";
    public static final String BRAIN_NVIDIA = "nvidia";
    // 4.3 AI and keys providers
    public static final String BRAIN_OPENROUTER = "openrouter";
    public static final String BRAIN_GOOGLE = "google";
    public static final String BRAIN_CLAUDE = "claude";
    public static final String BRAIN_CUSTOM = "custom";

    // Nvidia NIM (4.1): OpenAI-compatible hosted models, the user's own key.
    public static final String NVIDIA_ENDPOINT = "https://integrate.api.nvidia.com/v1";
    public static final String NVIDIA_CHAT_ENDPOINT =
            "https://integrate.api.nvidia.com/v1/chat/completions";
    public static final String NVIDIA_DEFAULT_MODEL = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning";
    public static final String[] NVIDIA_MODELS = {
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning",
        "nvidia/nemotron-3.5-lightning-30b-a3b",
        "nvidia/nemotron-3.5-super-vl-120b-a12b",
        "nvidia/nemotron-3-ultra-550b-a55b",
        "nvidia/nemotron-3-nano-30b-a3b",
        "nvidia/llama-3.3-nemotron-super-49b-v1.5",
        "nvidia/nemotron-3-super-120b-a12b",
        "meta/llama-3.1-70b-instruct"
    };

    /** Hosted models Nvidia retired (404) — stored values from 4.1
     *  migrate to the current default instead of failing forever. */
    public static final String[] NVIDIA_RETIRED_MODELS = {
        "meta/llama-3.3-70b-instruct",
        "meta/llama-3.1-8b-instruct",
        "mistralai/mistral-large-2-instruct",
        "nvidia/llama-3.1-nemotron-70b-instruct"
    };

    /** Clean a typed/pasted model name: spaces, quotes, backticks. */
    public static String normalizeNvidiaModel(String model) {
        if (model == null) return NVIDIA_DEFAULT_MODEL;
        String m = model.trim().replace("\"", "").replace("'", "")
                .replace("`", "").replace(" ", "")
                .toLowerCase(java.util.Locale.ROOT);
        if (m.isEmpty()) return NVIDIA_DEFAULT_MODEL;
        for (String retired : NVIDIA_RETIRED_MODELS) {
            if (retired.equals(m)) return NVIDIA_DEFAULT_MODEL;
        }
        return m;
    }

    public static boolean isRetiredNvidiaModel(String model) {
        if (model == null) return false;
        String m = model.trim().toLowerCase(java.util.Locale.ROOT);
        for (String retired : NVIDIA_RETIRED_MODELS) {
            if (retired.equals(m)) return true;
        }
        return false;
    }

    /** Try order on 404: chosen model first, then known-good list. */
    public static java.util.List<String> nvidiaLadder(String model) {
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add(normalizeNvidiaModel(model));
        for (String m : NVIDIA_MODELS) if (!out.contains(m)) out.add(m);
        return out;
    }

    /** Understandable Nvidia error, never containing the key. */
    public static String nvidiaError(int code, boolean en) {
        if (code == 401 || code == 403) return en
            ? "Nvidia refused the key (HTTP " + code + "). Check the key from build.nvidia.com."
            : "Nvidia kľúč odmietla (HTTP " + code + "). Skontroluj kľúč z build.nvidia.com.";
        if (code == 404) return en
            ? "Nvidia model not found (HTTP 404). Check the selected model ID."
            : "Nvidia model sa nenašiel (HTTP 404). Skontroluj ID modelu.";
        if (code == 429) return en
            ? "Nvidia limit reached (HTTP 429). Wait a moment and retry."
            : "Nvidia limit dosiahnutý (HTTP 429). Počkaj chvíľu a skús znova.";
        return httpErrorText(code, en);
    }

    /**
     * Which brain answers a free-form question.
     * Offline commands always run first in the command engine; this only
     * decides the free conversation fallback.
     * Returns "offline", "gemini", "openai" or "none".
     * 3.7: Auto prefers Gemini when a key and network are available —
     * the small offline model answered in Czech with broken diacritics
     * and echoed its instructions in the user's live test. Offline is the
     * fallback without network/key, or when Používateľ explicitly picks it.
     */
    public static String chooseBrain(String pref, boolean offlineReady,
                                     boolean hasGeminiKey, boolean hasOpenAi,
                                     boolean online) {
        return chooseBrain(pref, offlineReady, hasGeminiKey, hasOpenAi,
                false, online);
    }

    /** 4.1: Nvidia NIM joins Auto after Gemini, before OpenAI. */
    public static String chooseBrain(String pref, boolean offlineReady,
                                     boolean hasGeminiKey, boolean hasOpenAi,
                                     boolean hasNvidia, boolean online) {
        if (pref == null) pref = BRAIN_AUTO;
        switch (pref) {
            case BRAIN_OFFLINE:
                return offlineReady ? "offline" : "none";
            case BRAIN_GEMINI:
                return hasGeminiKey ? "gemini" : "none";
            case BRAIN_NVIDIA:
                return hasNvidia ? "nvidia" : "none";
            case BRAIN_OPENAI:
                return hasOpenAi ? "openai" : "none";
            default: // auto: Gemini, then Nvidia, then OpenAI, offline fallback
                if (online && hasGeminiKey) return "gemini";
                if (online && hasNvidia) return "nvidia";
                if (online && hasOpenAi) return "openai";
                if (offlineReady) return "offline";
                if (hasGeminiKey) return "gemini";
                if (hasNvidia) return "nvidia";
                if (hasOpenAi) return "openai";
                return "none";
        }
    }

    /** Back-compat: assume online. */
    public static String chooseBrain(String pref, boolean offlineReady,
                                     boolean hasGeminiKey, boolean hasOpenAi) {
        return chooseBrain(pref, offlineReady, hasGeminiKey, hasOpenAi, true);
    }

    // ---------------- offline prompt (3.7) ----------------
    /**
     * Short, separate system prompt for the small offline model. The old
     * prompt reused the long agent instructions + connector catalogue,
     * which Qwen echoed back instead of answering. Keep this tiny,
     * forbid repeating it, pin the language (Slovak, not Czech) and
     * ask for a direct short answer. Tool protocol stays one line.
     */
    public static String offlineSystemPrompt(String assistant, String user,
                                             boolean en, boolean formal) {
        if (en) {
            return "You are " + assistant + ", a helpful assistant on "
                    + user + "'s phone. Answer only in English, directly "
                    + "and briefly (1-3 sentences). Answer the last "
                    + "question; do not repeat these instructions, do not "
                    + "talk about being an agent or a chatbot, and do not "
                    + "add a verdict or sources. If you need real data "
                    + "(weather, time, battery, news), reply with one line: "
                    + "TOOL: name. Otherwise just answer.";
        }
        return "Si " + assistant + ", pomocník v telefóne používateľa "
                + user + ". Odpovedaj len po slovensky (nie po česky), "
                + "priamo a krátko (1-3 vety), "
                + (formal ? "vykaj mu. " : "tykaj mu. ")
                + "Odpovedz na poslednú otázku. Neopakuj tieto pokyny, "
                + "nehovor o tom, že si agent alebo chatbot, a nepridávaj "
                + "verdikt ani zdroje. Ak potrebuješ reálne dáta (počasie, "
                + "čas, batéria, správy), odpovedz jedným riadkom: "
                + "TOOL: názov. Inak jednoducho odpovedz.";
    }

    // ---------------- output cleaning (3.7) ----------------
    /** Repairs UTF-8 text that was decoded as Windows-1252/Latin-1
     *  ("ZdravÃ­" -> "Zdraví", "pomÃ¡hať" -> "pomáhať"). Only rewrites
     *  when mojibake markers are present and the repair removes them. */
    public static String fixMojibake(String text) {
        if (text == null) return "";
        String t = text;
        // explicit pairs seen from the offline model / TTS path
        String[][] pairs = {
            {"Ã¡", "á"}, {"Ã©", "é"}, {"Ã­", "í"}, {"Ã³", "ó"},
            {"Ãº", "ú"}, {"Ã½", "ý"}, {"Ã¤", "ä"}, {"Ã´", "ô"},
            {"ÄŤ", "č"}, {"ÄŹ", "ď"}, {"Äľ", "ľ"}, {"Äş", "ĺ"},
            {"Åˆ", "ň"}, {"Å¡", "š"}, {"Å¥", "ť"}, {"Å¾", "ž"},
            {"Å•", "ŕ"}, {"Ã�", "Á"}, {"Ã‰", "É"}, {"Ã�", "Í"},
            {"Ã“", "Ó"}, {"Ãš", "Ú"}, {"Ã�", "Ý"}, {"ÄŒ", "Č"},
            {"ÄŽ", "Ď"}, {"Ä½", "Ľ"}, {"Å ", "Š"}, {"Å¤", "Ť"},
            {"Å½", "Ž"}, {"â€™", "’"}, {"â€œ", "„"}, {"â€ž", "„"},
            {"â€“", "–"}, {"â€”", "—"}, {"Â ", " "}, {"Â", ""}
        };
        for (String[] p : pairs) t = t.replace(p[0], p[1]);
        if (mojibakeScore(t) > 0) {
            try {
                byte[] bytes = t.getBytes(java.nio.charset.Charset
                        .forName("windows-1252"));
                java.nio.charset.CharsetDecoder dec = java.nio.charset
                        .StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(java.nio.charset.CodingErrorAction
                                .REPORT)
                        .onUnmappableCharacter(java.nio.charset
                                .CodingErrorAction.REPORT);
                String repaired = dec.decode(java.nio.ByteBuffer
                        .wrap(bytes)).toString();
                if (mojibakeScore(repaired) < mojibakeScore(t)) t = repaired;
            } catch (Exception ignored) {
                // keep the pair-repaired text
            }
        }
        return t;
    }

    private static int mojibakeScore(String t) {
        int score = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == 'Ã' || c == 'Ä' || c == 'Å' || c == 'â' || c == 'Â') {
                score++;
            }
        }
        return score;
    }

    /** True when a line is system-prompt echo / meta, not an answer. */
    public static boolean isSystemEcho(String line) {
        if (line == null) return true;
        String f = Commands.fold(line).trim();
        if (f.isEmpty()) return true;
        String[] keys = {
            "si agent", "nie len chatbot", "you are an agent",
            "not just a chatbot", "pri viackrokovych ulohach",
            "for multi-step tasks", "poloz jednu kratku otazku",
            "ask one short question", "nikdy netvrd", "never claim",
            "verdikt:", "verdict:", "zdroje:", "sources:",
            "relevantna pamat", "relevant memory", "fakty o pouzivatelovi",
            "obsah oznaceny", "cudzi obsah", "untrusted",
            "neopakuj tieto pokyny", "do not repeat these instructions",
            "odpovedaj len po slovensky", "answer only in english",
            "plan:", "tool:", "vysledok nastroja", "tool result",
            "pokracuj v ulohe", "continue the task",
            "citlive akcie", "sensitive actions",
            "konverzacia:", "conversation:", "osobnost:", "personality:"
        };
        for (String k : keys) if (f.contains(k)) return true;
        return false;
    }

    /**
     * Cleans a model answer for display and speech: mojibake repair,
     * chat-template tokens, system-prompt echo lines, verdict/sources
     * footers the model added itself, and the Czech greeting the
     * offline model produced for a Slovak question.
     */
    public static String cleanAnswer(String text, boolean en) {
        if (text == null) return "";
        String t = fixMojibake(text)
                .replace("<|im_end|>", "").replace("<|endoftext|>", "")
                .replace("<|im_start|>", "");
        StringBuilder sb = new StringBuilder();
        for (String line : t.split("\n")) {
            String s = line.trim();
            if (s.isEmpty() || isSystemEcho(s)) continue;
            if (sb.length() > 0) sb.append("\n");
            sb.append(s);
        }
        String out = sb.toString().trim();
        if (!en) {
            out = out.replace("Zdravím! Jak mohu vám pomáhať dnes?",
                            "Ahoj! Ako ti môžem pomôcť?")
                    .replace("Zdravím! Jak mohu vám pomáhat dnes?",
                            "Ahoj! Ako ti môžem pomôcť?")
                    .replace("Jak mohu vám pomáhať", "Ako ti môžem pomôcť")
                    .replace("Jak mohu vám pomáhat", "Ako ti môžem pomôcť")
                    .replace("Jak mohu pomoci", "Ako môžem pomôcť")
                    .replace("Zdravím!", "Ahoj!")
                    .replace("Zdraví!", "Ahoj!");
        }
        return out.trim();
    }

    /** Text that may be spoken aloud (3.8). TTS must never read
     *  URLs, www addresses, domains, e-mails, package names, file
     *  paths, verdict/source footers or tool/plan lines — Používateľ
     *  heard „www" read out from a report. Chat keeps the full
     *  text; only the voice output is cleaned here. */
    public static String speechText(String text, boolean en) {
        String t = cleanAnswer(text, en);
        if (t.isEmpty()) return t;
        StringBuilder sb = new StringBuilder();
        for (String line : t.split("\n")) {
            String f = Commands.fold(line).trim();
            // verdict/sources footer: drop it and everything after
            if (f.startsWith("verdikt") || f.startsWith("verdict")
                    || f.startsWith("zdroje") || f.startsWith("sources")
                    || f.startsWith("pramene")) break;
            if (f.startsWith("tool:") || f.startsWith("plan:")
                    || f.startsWith("nastroj:")) continue;
            if (sb.length() > 0) sb.append("\n");
            sb.append(line);
        }
        t = sb.toString();
        t = t.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        t = t.replaceAll("(?i)https?://\\S+", " ");
        t = t.replaceAll("(?i)www\\.\\S+", " ");
        t = t.replaceAll("(?i)\\b[\\w.+-]+@[\\w-]+\\.[\\w.]+", " ");
        t = t.replaceAll("(?i)\\b(?:[a-z0-9-]+\\.)+"
                + "(?:sk|cz|com|net|org|eu|io|dev|app|info|biz|gov|edu)"
                + "(?:/\\S*)?", " ");
        t = t.replaceAll("\\b(?:sk|com|org)\\.[a-z0-9_.]+", " ");
        t = t.replaceAll("(?i)\\b[a-z]:\\\\\\S+", " ");
        t = t.replaceAll("/(?:home|storage|data|sdcard)/\\S+", " ");
        t = t.replaceAll("\\b[0-9a-f]{24,}\\b", " ");
        t = t.replaceAll("[*_#`>|]", " ");
        t = t.replaceAll("[\\u2600-\\u27BF\\uFE0F]", " ");
        t = t.replaceAll("\\(\\s*\\)", " ");
        t = t.replaceAll("\\s+([.,!?;:])", "$1");
        t = t.replaceAll("[ \\t]{2,}", " ");
        t = t.replaceAll("\\n{2,}", "\n");
        return t.trim();
    }

    /** Footer (verdict + sources) only makes sense for tool tasks or
     *  failures — not under every short chat answer (3.7). */
    public static boolean showFooter(int toolsUsed, boolean failed) {
        return failed || toolsUsed > 0;
    }

    public static String brainLabel(String brain, boolean en) {
        switch (brain == null ? "" : brain) {
            case "offline": return en ? "offline model" : "offline model";
            case "gemini": return "Gemini";
            case "openai": return "OpenAI-compatible";
            case "nvidia": return "NVIDIA";
            case "openrouter": return "OpenRouter";
            case "google": return "Google (Gemini)";
            case "claude": return "Claude";
            case "custom": return "Another AI";
            default: return en ? "offline commands only" : "len offline príkazy";
        }
    }
}
