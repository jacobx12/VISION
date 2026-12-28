package sk.vision.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 6.1 NVIDIA agenti: every NVIDIA model Používateľ picked from the
 *  free catalog screenshots becomes an agent with a clear role,
 *  task, when-to-use note and a team system prompt — each model
 *  knows what it is for.
 *
 *  Honesty rules: a model id is only filled in when it is known
 *  from the app's existing catalog/code (Brain.NVIDIA_MODELS).
 *  Screenshot names without a known exact id stay as entries
 *  marked "overiť katalógom" — the live catalog refresh
 *  (Obnoviť katalóg modelov) matches them by slug and only then
 *  do they become selectable. Specialized models (pose,
 *  proteina, noise removal, speaker detection, PII, safety,
 *  translation, tabular data...) are marked specialized, not
 *  chat, and never join the chat ladder. "Verified" means a
 *  successful Test in the app, never a claim. The key stays
 *  only in the app, encrypted (nvidia_key_enc). */
public final class NvidiaAgents {
    private NvidiaAgents() {}

    public static final String CHAT = "chat";
    public static final String SPECIAL = "specializovany";
    public static final String UNKNOWN = "overit";

    public static final class Agent {
        public final String name;      // display name from screenshot/code
        public final String slug;      // stable key for prefs/matching
        public final String knownId;   // exact catalog id or "" (verify)
        public final String apiKind;   // CHAT / SPECIAL / UNKNOWN
        public final String role;      // agent role title (SK)
        public final String teamRole;  // architekt/programator/pomocnik/kontrolor/specialista
        public final int rank;         // newer/preferred first (higher wins)
        public final String task;      // what this agent does
        public final String when;      // when the team uses it
        public final String tags;      // capability tags for task matching

        Agent(String name, String slug, String knownId, String apiKind,
              String role, String teamRole, int rank, String task,
              String when, String tags) {
            this.name = name; this.slug = slug; this.knownId = knownId;
            this.apiKind = apiKind; this.role = role;
            this.teamRole = teamRole; this.rank = rank;
            this.task = task; this.when = when; this.tags = tags;
        }

        public boolean idKnown() { return !knownId.isEmpty(); }
        public boolean chat() { return CHAT.equals(apiKind); }
        public boolean specialized() { return SPECIAL.equals(apiKind); }
    }

    private static Agent a(String name, String slug, String knownId,
            String kind, String role, String team, int rank,
            String task, String when, String tags) {
        return new Agent(name, slug, knownId, kind, role, team, rank,
                task, when, tags);
    }

    /** All agents: existing known-id chat models first in code,
     *  then the user's screenshot picks. Duplicates from the
     *  screenshots (lightning, super-vl, ultra, nano-omni) are
     *  the same entries, not copies. */
    public static final Agent[] ALL = {
        // --- known exact ids from Brain.NVIDIA_MODELS (chat) ---
        a("Nemotron 3.5 Lightning 30B A3B", "nemotron-3.5-lightning-30b-a3b",
                "nvidia/nemotron-3.5-lightning-30b-a3b", CHAT,
                "⚡ Rýchly agent", TeamAgents.POMOCNIK, 95,
                "Rýchle odpovede, malé úlohy, checklisty a varianty.",
                "Keď treba rýchly výsledok alebo veľa malých krokov.",
                "rychly chat checklist"),
        a("Nemotron 3.5 Super VL 120B A12B", "nemotron-3.5-super-vl-120b-a12b",
                "nvidia/nemotron-3.5-super-vl-120b-a12b", CHAT,
                "👁️ Vizuálny agent", TeamAgents.PROGRAMATOR, 96,
                "Rozumie textu aj obrázkom: popis, analýza screenshotov a vizuálnych návrhov.",
                "Keď úloha obsahuje obrázok, screenshot alebo dizajn stránky.",
                "vizia obrazok dizajn reasoning"),
        a("Nemotron 3 Nano Omni 30B A3B Reasoning",
                "nemotron-3-nano-omni-30b-a3b-reasoning",
                "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", CHAT,
                "🧠 Hlavný reasoning agent", TeamAgents.PROGRAMATOR, 90,
                "Hlavná práca tímu: reasoning, kód, texty a návrhy stránok.",
                "Predvolený NVIDIA model; hlavná časť väčšiny úloh.",
                "reasoning kod chat stranka"),
        a("Nemotron 3 Ultra 550B A55B", "nemotron-3-ultra-550b-a55b",
                "nvidia/nemotron-3-ultra-550b-a55b", CHAT,
                "🧭 Najsilnejší architekt", TeamAgents.ARCHITEKT, 92,
                "Najťažšie úlohy: plánovanie, hlboká analýza a rozdelenie práce.",
                "Keď je úloha veľká alebo zložitá a treba najlepší plán.",
                "reasoning architekt plan analyza"),
        a("Nemotron 3 Super 120B A12B", "nemotron-3-super-120b-a12b",
                "nvidia/nemotron-3-super-120b-a12b", CHAT,
                "🧭 Architekt", TeamAgents.ARCHITEKT, 85,
                "Plánovanie a hlavné riešenia stredne ťažkých úloh.",
                "Záloha architekta, keď Ultra nie je dostupný.",
                "reasoning architekt plan"),
        a("Nemotron 3 Nano 30B A3B", "nemotron-3-nano-30b-a3b",
                "nvidia/nemotron-3-nano-30b-a3b", CHAT,
                "⚡ Ľahký pomocník", TeamAgents.POMOCNIK, 80,
                "Krátke odpovede, zhrnutia a jednoduché úlohy.",
                "Rýchla záloha, keď väčšie modely čakajú na limit.",
                "rychly chat zhrnutie"),
        a("Llama 3.3 Nemotron Super 49B v1.5",
                "llama-3.3-nemotron-super-49b-v1.5",
                "nvidia/llama-3.3-nemotron-super-49b-v1.5", CHAT,
                "🔍 Kontrolór", TeamAgents.KONTROLOR, 78,
                "Kontrola výsledkov, hľadanie chýb a porovnanie variantov.",
                "Druhý názor na hotovú prácu tímu.",
                "kontrola porovnanie chat"),
        a("Llama 3.1 70B Instruct", "llama-3.1-70b-instruct",
                "meta/llama-3.1-70b-instruct", CHAT,
                "🔍 Záložný kontrolór", TeamAgents.KONTROLOR, 60,
                "Všeobecný chat a kontrola ako záloha.",
                "Posledná NVIDIA záloha v rebríčku.",
                "chat kontrola zaloha"),

        // --- the user's screenshot picks: exact id not in code yet,
        //     "overiť katalógom" until catalog refresh matches ---
        a("Nemotron 3.5 Decision 8B", "nemotron-3.5-decision-8b", "",
                UNKNOWN, "⚖️ Rozhodovací agent", TeamAgents.KONTROLOR, 97,
                "Rozhodovanie medzi variantmi a výber najlepšej možnosti.",
                "Keď tím má viac návrhov a treba vybrať jeden.",
                "rozhodovanie vyber kontrola"),
        a("Perplexity Decider v1.3", "perplexity-decider-v1.3", "",
                UNKNOWN, "⚖️ Rozhodca", TeamAgents.KONTROLOR, 94,
                "Posúdenie a výber najlepšej odpovede z viacerých.",
                "Porovnanie paralelných výsledkov tímu.",
                "rozhodovanie porovnanie vyber"),
        a("Step 5 Preview", "step-5-preview", "",
                UNKNOWN, "🧭 Reasoning architekt", TeamAgents.ARCHITEKT, 93,
                "Hlboké uvažovanie a plánovanie zložitých úloh.",
                "Náročné plány a analýzy, po overení katalógom.",
                "reasoning architekt plan"),
        a("Kimi K3.1 Pro", "kimi-k3.1-pro", "",
                UNKNOWN, "💻 Programátor", TeamAgents.PROGRAMATOR, 91,
                "Kód, dlhé texty a hlavná práca na úlohe.",
                "Programovanie a písanie, po overení katalógom.",
                "kod chat programovanie"),
        a("GLM 5.3 Flash", "glm-5-3-flash", "",
                UNKNOWN, "⚡ Rýchly programátor", TeamAgents.PROGRAMATOR, 89,
                "Rýchly kód a chat odpovede.",
                "Rýchle riešenia, po overení katalógom.",
                "kod rychly chat"),
        a("MiniMax M3.1 Flash", "minimax-m3.1-flash", "",
                UNKNOWN, "⚡ Rýchly pomocník", TeamAgents.POMOCNIK, 88,
                "Rýchle malé úlohy a varianty.",
                "Paralelná pomoc, po overení katalógom.",
                "rychly chat pomocnik"),
        a("Inkling 2 Small", "inkling-2-small", "",
                UNKNOWN, "⚡ Pomocník", TeamAgents.POMOCNIK, 84,
                "Malé úlohy, checklisty a rýchle opravy.",
                "Doplnková paralelná práca, po overení katalógom.",
                "rychly chat pomocnik"),
        a("Inkling 2 Mini", "inkling-2-mini", "",
                UNKNOWN, "⚡ Mini pomocník", TeamAgents.POMOCNIK, 82,
                "Najmenšie rýchle úlohy a krátke odpovede.",
                "Keď stačí krátka odpoveď, po overení katalógom.",
                "rychly chat mini"),
        a("Nemotron 3.5 Bolt E4B", "nemotron-3.5-bolt-e4b", "",
                UNKNOWN, "⚡ Bleskový pomocník", TeamAgents.POMOCNIK, 86,
                "Veľmi rýchle malé úlohy.",
                "Rýchle kroky v tíme, po overení katalógom.",
                "rychly chat pomocnik"),
        a("Laguna XS 2.1", "laguna-xs-2.1", "",
                UNKNOWN, "⚡ Malý pomocník", TeamAgents.POMOCNIK, 76,
                "Ľahké úlohy a krátke texty.",
                "Záložná rýchla pomoc, po overení katalógom.",
                "rychly chat pomocnik"),

        // --- specialized models: honest, not general chat ---
        a("GLiNER2 PII", "gliner2-pii", "",
                SPECIAL, "🛡️ Strážca súkromia (PII)", "specialista", 90,
                "Detekcia osobných údajov (PII) v texte pred zdieľaním.",
                "Kontrola textu pred odoslaním/zverejnením. Špecializovaný model, nie chat.",
                "bezpecnost sukromie pii"),
        a("Llama 3.1 Nemotron Safety Guard 8B v3",
                "llama-3.1-nemotron-safety-guard-8b-v3", "",
                SPECIAL, "🛡️ Bezpečnostný strážca", TeamAgents.KONTROLOR, 88,
                "Bezpečnostná kontrola obsahu a rizík.",
                "Kontrola návrhov pred schválením. Špecializovaný model, nie všeobecný chat.",
                "bezpecnost kontrola moderacia"),
        a("Synthetic Video Detector", "synthetic-video-detector", "",
                SPECIAL, "🎬 Detektor syntetického videa", "specialista", 84,
                "Rozpoznanie umelo vytvoreného (syntetického) videa.",
                "Overenie videa. Špecializovaný model, nie chat.",
                "video bezpecnost detekcia"),
        a("Riva Translate 4B Instruct v2", "riva-translate-4b-instruct-v2", "",
                SPECIAL, "🌍 Prekladateľ", "specialista", 87,
                "Preklad textu medzi jazykmi (SK/EN a ďalšie).",
                "Preklad stránky/textu. Špecializovaný prekladový model.",
                "preklad jazyk translate"),
        a("Kumo Tabular", "kumo-tabular", "",
                SPECIAL, "📊 Dátový agent (tabuľky)", "specialista", 83,
                "Analýza a predpovede z tabuľkových dát.",
                "Práca s tabuľkami/CSV. Špecializovaný model, nie chat.",
                "data tabulka analyza"),
        a("Kumo Relational", "kumo-relational", "",
                SPECIAL, "🕸️ Dátový agent (vzťahy)", "specialista", 82,
                "Analýza relačných dát a vzťahov medzi záznamami.",
                "Databázy a vzťahy zákazníkov. Špecializovaný model, nie chat.",
                "data vztahy analyza"),
        a("3D Body Pose", "3d-body-pose", "",
                SPECIAL, "🧍 Detekcia pózy tela", "specialista", 80,
                "Odhad 3D pózy tela z obrázka/videa.",
                "Vízia: poloha tela. Špecializovaný model, nie chat.",
                "vizia pose telo video"),
        a("Cosmos3 Nano", "cosmos3-nano", "",
                SPECIAL, "🌐 Svetový/vizuálny model", "specialista", 85,
                "Porozumenie fyzikálnemu svetu a videu (world model).",
                "Video a simulácie. Špecializovaný model, nie chat.",
                "video vizia svet simulacia"),
        a("RFD4 Proteina", "rfd4-proteina", "",
                SPECIAL, "🧬 Proteínový agent", "specialista", 79,
                "Práca s proteínovými štruktúrami (veda).",
                "Len odborné proteínové úlohy. Špecializovaný model, nie chat.",
                "veda proteiny biologia"),
        a("Ising Calibration 1.5 31B", "ising-calibration-1.5-31b", "",
                SPECIAL, "🎛️ Kalibrácia/optimalizácia", "specialista", 81,
                "Kalibrácia a optimalizačné úlohy typu Ising.",
                "Odborné optimalizácie. Špecializovaný model, nie chat; presná úloha podľa katalógu.",
                "optimalizacia kalibracia veda"),
        a("Ising Calibration 1 35B A3B", "ising-calibration-1-35b-a3b", "",
                SPECIAL, "🎛️ Kalibrácia/optimalizácia", "specialista", 78,
                "Kalibrácia a optimalizačné úlohy typu Ising.",
                "Odborné optimalizácie. Špecializovaný model, nie chat; presná úloha podľa katalógu.",
                "optimalizacia kalibracia veda"),
        a("Background Noise Removal", "background-noise-removal", "",
                SPECIAL, "🔇 Čistenie zvuku", "specialista", 86,
                "Odstránenie šumu pozadia z nahrávky/hlasu.",
                "Čistenie hlasových nahrávok. Špecializovaný audio model, nie chat.",
                "zvuk hlas audio sum"),
        a("Studio Voice", "studio-voice", "",
                SPECIAL, "🎙️ Hlasový agent", "specialista", 85,
                "Úprava hlasu do štúdiovej kvality.",
                "Hlasové nahrávky a dabing. Špecializovaný audio model, nie chat.",
                "hlas zvuk audio"),
        a("Active Speaker Detection", "active-speaker-detection", "",
                SPECIAL, "🗣️ Detekcia hovoriaceho", "specialista", 84,
                "Zistenie, kto práve hovorí (audio/video).",
                "Hlasový agent: kto hovorí v nahrávke/videu. Špecializovaný model, nie chat.",
                "hlas zvuk speaker detekcia video"),
    };

    public static Agent bySlug(String slug) {
        if (slug == null) return null;
        for (Agent ag : ALL) if (ag.slug.equals(slug)) return ag;
        return null;
    }

    public static int chatCount() {
        int n = 0;
        for (Agent ag : ALL) if (ag.chat()) n++;
        return n;
    }

    public static int specializedCount() {
        int n = 0;
        for (Agent ag : ALL) if (ag.specialized()) n++;
        return n;
    }

    public static int verifyCount() {
        int n = 0;
        for (Agent ag : ALL) if (!ag.idKnown()) n++;
        return n;
    }

    /** Match a screenshot entry against the live catalog ids:
     *  exact id, or catalog id ending in "/<slug>". Returns the
     *  exact catalog id or "" — never a guessed id. */
    public static String matchCatalogId(Agent ag, List<String> catalogIds) {
        if (ag == null || catalogIds == null) return "";
        if (ag.idKnown()) {
            return catalogIds.contains(ag.knownId) ? ag.knownId : "";
        }
        for (String id : catalogIds) {
            if (id == null) continue;
            String low = id.toLowerCase(Locale.ROOT);
            if (low.equals(ag.slug) || low.endsWith("/" + ag.slug)) {
                return id;
            }
        }
        return "";
    }

    /** Capability match score of an agent for a folded task. */
    public static int scoreFor(Agent ag, String foldedTask) {
        if (foldedTask == null) return 0;
        String[][] keys = {
            {"kod", "kod"}, {"program", "kod"}, {"aplikac", "kod"},
            {"strank", "stranka"}, {"web", "stranka"},
            {"obraz", "vizia"}, {"screenshot", "vizia"},
            {"fotk", "vizia"}, {"dizajn", "dizajn"},
            {"preloz", "preklad"}, {"preklad", "preklad"},
            {"translate", "preklad"},
            {"bezpec", "bezpecnost"}, {"sukrom", "sukromie"},
            {"tabulk", "tabulka"}, {"data", "data"},
            {"hlas", "hlas"}, {"zvuk", "zvuk"}, {"nahrav", "hlas"},
            {"video", "video"},
            {"rozhod", "rozhodovanie"}, {"vyber", "vyber"},
            {"porovnaj", "porovnanie"}, {"skontroluj", "kontrola"},
            {"plan", "plan"}, {"analyz", "analyza"},
            {"rychlo", "rychly"}, {"checklist", "checklist"},
        };
        int score = 0;
        for (String[] k : keys) {
            if (foldedTask.contains(k[0])
                    && (" " + ag.tags + " ").contains(" " + k[1] + " ")) {
                score += 10;
            }
        }
        return score;
    }

    /** Pick chat agents for parallel team work: only agents with
     *  a usable exact id (known or catalog-matched, passed in
     *  usableIds slug->id), verified-by-Test first, then newer
     *  (rank), then task capability match. Specialized and
     *  unverified-id agents never join chat work. */
    public static List<Agent> pickForTask(String foldedTask,
            java.util.Map<String, String> usableIds,
            Set<String> verifiedModelIds, int count) {
        List<Agent> cand = new ArrayList<>();
        for (Agent ag : ALL) {
            if (ag.specialized()) continue;
            String id = usableIds == null ? ag.knownId
                    : usableIds.get(ag.slug);
            if (id == null || id.isEmpty()) continue;
            // unknown-kind screenshot models join chat work only
            // after a successful Test proved they answer as chat
            if (!ag.chat() && (verifiedModelIds == null
                    || !verifiedModelIds.contains(id))) continue;
            cand.add(ag);
        }
        cand.sort((x, y) -> {
            String xi = usableIds == null ? x.knownId : usableIds.get(x.slug);
            String yi = usableIds == null ? y.knownId : usableIds.get(y.slug);
            boolean xv = verifiedModelIds != null
                    && verifiedModelIds.contains(xi);
            boolean yv = verifiedModelIds != null
                    && verifiedModelIds.contains(yi);
            if (xv != yv) return xv ? -1 : 1;
            int xs = scoreFor(x, foldedTask), ys = scoreFor(y, foldedTask);
            if (xs != ys) return ys - xs;
            return y.rank - x.rank;
        });
        if (cand.size() > count) {
            return new ArrayList<>(cand.subList(0, count));
        }
        return cand;
    }

    /** System prompt that tells this model exactly its job. */
    public static String systemPrompt(Agent ag, boolean en) {
        if (en) {
            return "You are the NVIDIA agent \"" + ag.name + "\" in "
                    + "the user's VISION team. Your role: " + ag.role
                    + ". Your job: " + ag.task + " Use yourself when: "
                    + ag.when + " Answer in English, concretely. "
                    + "You only propose text results — never claim "
                    + "you sent, deleted, paid or published anything; "
                    + "sensitive actions wait for the user's approval."
                    + (ag.specialized()
                        ? " You are a specialized model, not a "
                                + "general chat: if the task is not "
                                + "your specialty, say so plainly and "
                                + "name the kind of agent that fits."
                        : "");
        }
        return "Si NVIDIA agent „" + ag.name + "“ v používateľovom tíme "
                + "VISION. Tvoja rola: " + ag.role + ". Tvoja úloha: "
                + ag.task + " Použi sa, keď: " + ag.when
                + " Odpovedaj po slovensky, konkrétne a stručne. "
                + "Navrhuješ len textové výsledky — nikdy netvrď, že "
                + "si niečo poslal, zmazal, zaplatil alebo "
                + "publikoval; citlivé akcie čakajú na používateľovo "
                + "schválenie."
                + (ag.specialized()
                    ? " Si špecializovaný model, nie všeobecný chat: "
                            + "ak úloha nie je tvoja špecializácia, "
                            + "povedz to úprimne a navrhni typ agenta, "
                            + "ktorý sa na ňu hodí."
                    : "");
    }

    /** 6.3 Per-agent API key: every NVIDIA model/agent can
     *  have its own key, stored encrypted only in the app
     *  under this pref. Without its own key the shared NVIDIA
     *  key is used. The value is never shown/logged/exported. */
    public static String keyPref(Agent ag) {
        return keyPref(ag == null ? "" : ag.slug);
    }

    public static String keyPref(String slug) {
        String clean = slug == null ? ""
                : slug.toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z0-9]+", "_");
        return "nvidia_agent_key_enc_" + clean;
    }

    /** Which key this agent will use, honest one-liner. */
    public static String keyStatusLine(boolean ownKey,
            boolean sharedKey, boolean en) {
        if (ownKey) return en ? "🔑 own API key added"
                : "🔑 vlastný API kľúč pridaný";
        if (sharedKey) return en
                ? "🔑 no own key — shared NVIDIA key is used"
                : "🔑 bez vlastného kľúča — použije sa spoločný NVIDIA kľúč";
        return en ? "🔑 no API key yet (own or shared)"
                : "🔑 zatiaľ bez API kľúča (vlastný ani spoločný)";
    }

    /** One-line honest status for UI lists. */
    public static String statusLine(Agent ag, String usableId,
            boolean verified, boolean en) {
        String kind = ag.chat() ? "chat"
                : ag.specialized()
                    ? (en ? "specialized, not chat"
                          : "špecializovaný, nie chat")
                    : (en ? "verify in catalog" : "overiť katalógom");
        String id = usableId == null || usableId.isEmpty()
                ? (en ? "exact id unknown — verify in catalog"
                      : "presné ID neznáme — overiť katalógom")
                : usableId;
        String ver = verified
                ? (en ? "✅ verified by Test" : "✅ overený Testom")
                : (en ? "not verified yet" : "zatiaľ neoverený");
        return kind + " · " + id + " · " + ver;
    }
}
