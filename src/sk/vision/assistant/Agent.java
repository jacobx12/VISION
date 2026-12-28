package sk.vision.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Jarvis brain, pure logic (no Android imports, unit-testable):
 * follow-up context resolution SK/EN, relevant-memory selection,
 * persona prompt, plan parsing, proactive suggestions from real data,
 * verdict wording and example tasks. The agent loop itself lives in
 * MainActivity; Gemini native function calling in Net2.
 */
public final class Agent {
    private Agent() {}

    // ---------------- follow-up context ----------------
    /** True for short follow-ups that only make sense with context:
     *  „a zajtra?“, „ešte raz“, „to isté“, „tam“, „and tomorrow?“… */
    public static boolean isFollowUp(String raw) {
        if (raw == null) return false;
        String f = Commands.fold(raw).trim().replaceAll("[?.!]+$", "");
        if (f.isEmpty() || f.length() > 40) return false;
        String[] keys = {
            "a zajtra", "a dnes", "a pozajtra", "a potom", "a dalej",
            "este raz", "znova", "to iste", "rovnako", "tam", "to",
            "pokracuj", "pokracuj dalej", "dokoncuj", "dokoncit",
            "dokonci", "dorob", "pokračuj", "pokračuj ďalej",
            "dokonči", "and continue", "continue", "resume", "finish it",
            "a co", "preco", "ako to", "kedy", "kde", "kolko",
            "and tomorrow", "and today", "and then", "again", "same",
            "there", "why", "when", "where", "how much", "what about"
        };
        for (String k : keys) {
            if (f.equals(k) || f.startsWith(k + " ")) return true;
        }
        return false;
    }

    /** Rewrites a follow-up into a self-contained request using the last
     *  user request. Returns raw unchanged when not a follow-up. */
    public static String expandFollowUp(String raw, String lastRequest,
                                        boolean en) {
        if (!isFollowUp(raw) || lastRequest == null
                || lastRequest.trim().isEmpty()) {
            return raw;
        }
        String f = Commands.fold(raw);
        if (f.contains("este raz") || f.contains("znova")
                || f.contains("again") || f.contains("to iste")
                || f.contains("same")) {
            return lastRequest;
        }
        return (en ? "Previous request: „" : "Predchádzajúca požiadavka: „")
                + lastRequest.trim() + "“. "
                + (en ? "Follow-up: " : "Nadväzujúca otázka: ") + raw.trim();
    }

    // ---------------- relevant memory ----------------
    /** Picks the facts most relevant to the query by token overlap
     *  (diacritics folded), newest first on ties. Falls back to the
     *  most recent facts when nothing overlaps. */
    public static List<String> relevantFacts(String query,
                                             List<String> facts, int max) {
        List<String> out = new ArrayList<>();
        if (facts == null || facts.isEmpty() || max <= 0) return out;
        String q = Commands.fold(query == null ? "" : query);
        String[] qTokens = q.split("[^a-z0-9]+");
        int n = facts.size();
        int[] score = new int[n];
        for (int i = 0; i < n; i++) {
            String doc = Commands.fold(facts.get(i));
            for (String t : qTokens) {
                if (t.length() >= 3 && doc.contains(t)) score[i]++;
            }
        }
        int maxScore = 0;
        for (int s : score) maxScore = Math.max(maxScore, s);
        boolean[] used = new boolean[n];
        for (int pick = 0; pick < Math.min(max, n); pick++) {
            int best = -1;
            for (int i = 0; i < n; i++) {
                if (used[i]) continue;
                // facts are newest-first, so the earlier index wins ties
                if (best < 0 || score[i] > score[best]) best = i;
            }
            if (best < 0) break;
            // with any real match, do not pad with irrelevant facts
            if (maxScore > 0 && score[best] == 0) break;
            used[best] = true;
            out.add(facts.get(best));
        }
        return out;
    }

    // ---------------- persona / settings ----------------
    public static final String PERSONA_JARVIS = "jarvis";
    public static final String PERSONA_ULTRON = "ultron";

    /** Temperature from creativity setting 0..100. */
    public static double temperature(int creativity) {
        int c = Math.max(0, Math.min(100, creativity));
        return 0.2 + (c / 100.0) * 0.9; // 0.2 .. 1.1
    }

    /** Max output tokens from answer-length setting: short/normal/long. */
    public static int maxTokens(String length) {
        if ("short".equals(length)) return 384;
        if ("long".equals(length)) return 2048;
        return 1024;
    }

    /** Persona block for the system prompt. */
    public static String personaPrompt(String persona, boolean formal,
                                       boolean voice, String length,
                                       boolean en) {
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "You are VISION. Calm, polite, precise, with dry British humour. Anticipate the next step."
                : "Si VISION. Si pokojný, zdvorilý a presný. Používaš jemný suchý humor a predvídaš ďalší krok.");
        sb.append(formal
                ? (en ? " Address the user formally." : " Používateľovi vykaj.")
                : (en ? " Address the user informally, by name."
                      : " Používateľovi tykaj a oslovuj ho menom."));
        if (voice) {
            sb.append(en
                ? " This answer will be spoken aloud: max 3 short sentences, "
                        + "no lists, no markdown."
                : " Táto odpoveď sa bude čítať nahlas: max 3 krátke vety, "
                        + "žiadne zoznamy ani markdown.");
        } else if ("long".equals(length)) {
            sb.append(en ? " Detailed answer in chat is welcome."
                    : " V chate môžeš odpovedať podrobne.");
        } else if ("short".equals(length)) {
            sb.append(en ? " Keep the answer short."
                    : " Odpovedaj krátko.");
        }
        return sb.toString();
    }

    /** Agent instructions: plan, tools, self-check, honesty. */
    public static String agentPrompt(boolean en) {
        if (en) {
            return "You are an agent, not just a chatbot. For multi-step tasks "
                + "start with one line: PLAN: step 1; step 2; step 3. Then call "
                + "tools one at a time and use their real results. If something "
                + "is unclear, ask one short question instead of guessing. Never "
                + "claim an action happened unless a tool result confirms it; "
                + "if unsure, say so. End task reports with the verdict: done / "
                + "unverified / failed, with the reason. Sensitive actions "
                + "(sending, paying, deleting) are only proposed — the user "
                + "confirms them, never you.";
        }
        return "Si agent, nie len chatbot. Pri viackrokových úlohách začni "
            + "jedným riadkom: PLAN: krok 1; krok 2; krok 3. Potom volaj "
            + "nástroje po jednom a používaj ich reálne výsledky. Ak je niečo "
            + "nejasné, polož jednu krátku otázku namiesto hádania. Nikdy "
            + "netvrď, že sa akcia stala, ak to výsledok nástroja "
            + "nepotvrdzuje; ak si nie si istý, priznaj to. Správy o úlohách "
            + "konči verdiktom: hotové / neoverené / zlyhalo, s dôvodom. "
            + "Citlivé akcie (odoslanie, platba, mazanie) len navrhuješ — "
            + "potvrdzuje ich používateľ, nikdy ty.";
    }

    /** Extracts PLAN: steps from model text (empty list when none). */
    public static List<String> parsePlan(String modelText) {
        List<String> steps = new ArrayList<>();
        if (modelText == null) return steps;
        for (String line : modelText.split("\n")) {
            String t = line.trim();
            if (t.toUpperCase(Locale.ROOT).startsWith("PLAN:")) {
                for (String s : t.substring(5).split(";")) {
                    String step = s.trim();
                    if (!step.isEmpty()) steps.add(step);
                }
                break;
            }
        }
        return steps;
    }

    /** Model text without PLAN:/TOOL: lines, for display and speech. */
    public static String stripMeta(String modelText) {
        if (modelText == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String line : ToolCall.strip(modelText).split("\n")) {
            if (line.trim().toUpperCase(Locale.ROOT).startsWith("PLAN:")) {
                continue;
            }
            if (sb.length() > 0) sb.append("\n");
            sb.append(line);
        }
        return sb.toString().trim();
    }

    // ---------------- verdict / self-check ----------------
    public static final String DONE = "hotové";
    public static final String UNVERIFIED = "neoverené";
    public static final String FAILED = "zlyhalo";

    /** One-line verdict shown under an agent answer. */
    public static String verdictLine(String verdict, String brainLabel,
                                     int toolsUsed, boolean en) {
        String v = DONE.equals(verdict) ? (en ? "done" : "hotové")
                : FAILED.equals(verdict) ? (en ? "failed" : "zlyhalo")
                : (en ? "unverified" : "neoverené");
        StringBuilder sb = new StringBuilder(en ? "Verdict: " : "Verdikt: ");
        sb.append(v);
        if (toolsUsed > 0) {
            sb.append(en ? " · tools used: " : " · použité nástroje: ")
              .append(toolsUsed);
        }
        if (brainLabel != null && !brainLabel.isEmpty()) {
            sb.append(en ? " · brain: " : " · mozog: ").append(brainLabel);
        }
        return sb.toString();
    }

    /** True when the answer itself admits uncertainty — then the verdict
     *  must not claim "done" for facts. */
    public static boolean admitsUncertainty(String text) {
        if (text == null) return false;
        String f = Commands.fold(text);
        String[] keys = {"nie som si isty", "neviem", "mozno", "pravdepodobne",
            "neoverene", "i am not sure", "i don't know", "maybe",
            "probably", "unverified"};
        for (String k : keys) if (f.contains(k)) return true;
        return false;
    }

    // ---------------- proactive suggestions ----------------
    public static final class Suggestion {
        public final String title;
        public final String command; // run only after Používateľ approves
        public Suggestion(String title, String command) {
            this.title = title; this.command = command;
        }
    }

    /** Builds „Mám návrh“ cards from real local/connected data only.
     *  level: off / low / normal. Nothing here executes anything. */
    public static List<Suggestion> suggestions(String level, boolean en,
            int remindersToday, int unreadMailHint, int openTasks,
            boolean rainLikely, boolean githubChanges, int notifications,
            int batteryPct, boolean charging) {
        List<Suggestion> out = new ArrayList<>();
        if (level == null || "off".equals(level)) return out;
        boolean normal = "normal".equals(level);
        if (remindersToday > 0) {
            out.add(new Suggestion(en
                    ? "You have " + remindersToday + " reminder(s) today. "
                            + "Shall I read the day plan?"
                    : "Dnes máš " + remindersToday + " pripomienku/y. "
                            + "Prečítam ti plán dňa?",
                    en ? "briefing" : "briefing"));
        }
        if (unreadMailHint > 0) {
            out.add(new Suggestion(en
                    ? "New e-mails are waiting. Shall I summarise them and "
                            + "draft replies?"
                    : "Čakajú nové maily. Zhrniem ich a pripravím návrhy "
                            + "odpovedí?",
                    en ? "check my emails and tasks and propose a plan"
                       : "skontroluj maily a úlohy a navrhni plán"));
        }
        if (openTasks > 0 && normal) {
            out.add(new Suggestion(en
                    ? openTasks + " open task(s). Shall I propose an order "
                            + "for today?"
                    : openTasks + " otvorených úloh. Navrhnem poradie na "
                            + "dnešok?",
                    en ? "what would you suggest for today"
                       : "čo by si mi dnes navrhol"));
        }
        if (rainLikely) {
            out.add(new Suggestion(en
                    ? "Rain is likely. Take an umbrella — shall I show the "
                            + "hourly forecast?"
                    : "Pravdepodobne bude pršať. Vezmi si dáždnik — ukážem "
                            + "hodinovú predpoveď?",
                    en ? "weather" : "počasie"));
        }
        if (githubChanges && normal) {
            out.add(new Suggestion(en
                    ? "Watched GitHub repositories changed. Shall I show "
                            + "what is new?"
                    : "Sledované GitHub repozitáre sa zmenili. Ukážem, čo "
                            + "je nové?",
                    en ? "my repositories" : "moje repozitare"));
        }
        if (notifications >= 5 && normal) {
            out.add(new Suggestion(en
                    ? notifications + " notifications are piling up. Shall I "
                            + "summarise them?"
                    : "Hromadí sa " + notifications + " notifikácií. "
                            + "Zhrniem ich?",
                    en ? "my notifications" : "moje notifikácie"));
        }
        if (batteryPct > 0 && batteryPct <= 20 && !charging) {
            out.add(new Suggestion(en
                    ? "Battery is at " + batteryPct + " %. Plug in the "
                            + "charger; shall I switch to a quiet mode?"
                    : "Batéria je na " + batteryPct + " %. Pripoj nabíjačku; "
                            + "prepnem do tichého režimu?",
                    en ? "chill mode" : "režim chill"));
        }
        return out;
    }

    // ---------------- example Jarvis tasks ----------------
    public static String[] exampleTasks(boolean en) {
        return en ? new String[]{
            "prepare my morning",
            "check my emails and tasks and propose a plan",
            "open YouTube and find VISION videos",
            "remember that I like coffee and remind me tomorrow",
            "what would you suggest for today",
            "what do you know about me",
            "what is on screen",
            "open eyes"
        } : new String[]{
            "priprav mi ráno",
            "skontroluj maily a úlohy a navrhni plán",
            "otvor YouTube a nájdi videá o VISION",
            "zapamätaj si, že mám rád kávu, a pripomeň mi to zajtra",
            "čo by si mi dnes navrhol",
            "čo vieš o mne",
            "čo je na obrazovke",
            "otvor oči"
        };
    }

    /** True for the „čo vieš o mne“ profile question SK/EN. */
    public static boolean isProfileQuestion(String raw) {
        if (raw == null) return false;
        String f = Commands.fold(raw);
        return f.contains("co vies o mne") || f.contains("co si o mne pamat")
                || f.contains("what do you know about me")
                || f.contains("what do you remember about me");
    }

    // ---------------- sources, retry, brain tier (video pattern) ----------------
    /** Sources line under an answer: which tools and memory fed it. */
    public static String sourcesLine(java.util.List<String> tools,
                                     int memoryFacts, boolean en) {
        StringBuilder sb = new StringBuilder(en ? "Sources: " : "Zdroje: ");
        boolean any = false;
        if (tools != null && !tools.isEmpty()) {
            sb.append(String.join(", ", tools));
            any = true;
        }
        if (memoryFacts > 0) {
            if (any) sb.append(" · ");
            sb.append(en ? "memory (" + memoryFacts + " facts)"
                    : "pamäť (" + memoryFacts + " faktov)");
            any = true;
        }
        if (!any) sb.append(en ? "model knowledge only, unverified"
                : "len znalosti modelu, neoverené");
        return sb.toString();
    }

    /** True when a tool result reports failure, so the agent should
     *  retry with a different step instead of repeating itself. */
    public static boolean isToolFailure(String result) {
        if (result == null || result.trim().isEmpty()) return true;
        String f = Commands.fold(result);
        String[] keys = {"zlyhal", "nepodarilo", "nie je dostupn",
            "nedostupn", "nenasiel", "nenajden", "chyba", "failed",
            "unavailable", "not found", "error", "odmietnut"};
        for (String k : keys) if (f.contains(k)) return true;
        return false;
    }

    /** Instruction appended after a failed tool step. */
    public static String retryHint(boolean en) {
        return en ? "[That step failed. Do not repeat it. Try a different "
                + "tool or step, or ask the user one short question.]"
                : "[Tento krok zlyhal. Neopakuj ho. Skús iný nástroj alebo "
                + "krok, alebo polož používateľovi jednu krátku otázku.]";
    }

    /**
     * Fast vs smart brain by task: short factual asks go to the fast
     * model, planning/multi-step/analysis asks to the smart one.
     * Returns "fast" or "smart".
     */
    public static String brainTier(String request) {
        if (request == null) return "fast";
        String f = Commands.fold(request);
        String[] smartKeys = {"plan", "navrhni", "analyz", "porovnaj",
            "vysvetli", "preco", "priprav", "skontroluj", "zhrn",
            "rozhodni", "strateg", "napis", "vytvor", "propose",
            "analyse", "analyze", "compare", "explain", "prepare",
            "check", "summarise", "summarize", "write", "create"};
        for (String k : smartKeys) if (f.contains(k)) return "smart";
        if (f.length() > 140) return "smart";
        return "fast";
    }

    /** Gemini model for a tier (ladder still protects both). */
    public static String tierModel(String tier, String storedModel) {
        if (!Brain.isRetiredModel(storedModel) && !Brain.DEFAULT_MODEL.equals(storedModel))
            return storedModel.trim();
        if ("smart".equals(tier)) return "gemini-3.8-flash";
        return Brain.DEFAULT_MODEL;
    }

    /** „Jarvis vzor“ checklist from the videos Používateľ pointed at:
     *  capabilities only, no copied code or video content. */
    public static String jarvisPatternChecklist(boolean en) {
        if (en) {
            return "HAVE: wake word + voice conversation with interruption; "
                + "long-term memory with panel and answer sources; "
                + "multi-step task planning with visible plan; app control "
                + "with per-step verification and error retry; proactive "
                + "briefings and suggestions; calls/messages only with "
                + "confirmation; undo and honest done/unverified/failed log; "
                + "fast vs smart brain by task; offline mode.\n"
                + "PARTIAL: browser control (via app control and intents, "
                + "not a full browser agent); second brain sources "
                + "(memory + tools, not full document search).\n"
                + "eyes: screen vision (tree + OCR, numbered elements) "
                + "and camera OCR/QR/labels on-device; Pilot+ visible "
                + "cursor + status capsule, per-step verification with "
                + "retry/ask_user, per-app memory, system assistant "
                + "role (2.7).\n"
                + "proactivity+ monitor with grouped alerts and call-me "
                + "full-screen alert, Voice ID on-device, hand gestures, "
                + "habit routines, citation verification (2.8); "
                + "offline Whisper transcription (SK experimental), "
                + "full EN interface localization with its own UI "
                + "language switch, PC pairing with a companion "
                + "agent on the local network (2.9).\n"
                + "3.1 power: Hacker avatar face (silver metal head, "
                + "jaw lip-sync), Genesis scenes Gaming/Chill/Sentry/"
                + "Blackout (Home Assistant scene if connected, else "
                + "phone modes), Chronos basics (long-session fatigue "
                + "tip, gaming battery), plugin/macro packages as "
                + "shareable data without code, Face Lock basics "
                + "(PIN + Voice ID unlock).\n"
                + "3.2 batch update (30 things): Batch screen + slash "
                + "commands, task queue/checklist with priorities and "
                + "night window, permission modes ask/manual/auto/plan "
                + "+ trust 0-3 (send/delete/pay always confirm), "
                + "biometric confirm + Sentry face lock, instant stop, "
                + "cached phrases, Deep-Vocal voice, streaming TTS by "
                + "sentence, persona clean + self-review log, advisor "
                + "smart tier, game-mode silence, caller announce "
                + "(optional), rich chat bubbles, activity log, "
                + "Notion/Todoist/TV/Wake-on-LAN connectors, sensor "
                + "alerts in the monitor, boot queue restore (notify "
                + "only).\n"
                + "3.3 batch (VISION pattern): presence arrive/leave "
                + "by home Wi-Fi/geofence with scenes, browser "
                + "reservations prepared with final-step confirmation, "
                + "Discord digest connector, OBS streaming via "
                + "obs-websocket, MCP client (list/call tools with "
                + "confirmation), full-duplex voice barge-in with echo "
                + "guard, Cerebro TF-IDF vector memory search, "
                + "cross-device memory sync export/import (optional "
                + "passphrase encryption), PC window control via the "
                + "agent (list/focus/min/max/close), audio device "
                + "picker, session continuity after crash/restart.\n"
                + "3.4 batch (VISION pattern): Project Prometheus "
                + "self-evolution safely (proposals from repeated "
                + "tasks, sandbox simulation + allowlist, Používateľ "
                + "approves/rejects, data-only plugin macro, "
                + "sensitive steps confirm, no generated code), "
                + "predictive Chronos (usage patterns, fatigue "
                + "break, gaming/render overdrive, deadline risk, "
                + "suggestions only), Hacker Appka/Stit/CS2 via "
                + "intents + Pilot with honest limits (no Stit/pump "
                + "API), Twilio paid-call preparation (setup, test, "
                + "confirmed call, cost warning).\n"
                + "PARTIAL: paid phone call works only with the user's "
                + "own Twilio account/number; browser reservations "
                + "final step is Používateľ.\n"
                + "STILL MISSING: live test 3.4 on the user's phone, "
                + "generated-code tools (deliberately never).";
        }
        return "MÁME: wake word + hlasový rozhovor s prerušením; dlhodobá "
            + "pamäť s panelom a zdrojmi odpovedí; plánovanie viackrokových "
            + "úloh s viditeľným plánom; ovládanie appiek s overením "
            + "každého kroku a opravou chyby; proaktívne briefingy a "
            + "návrhy; hovory/správy len s potvrdením; undo a úprimný log "
            + "hotové/neoverené/zlyhalo; rýchly vs múdry mozog podľa úlohy; "
            + "offline režim.\n"
            + "ČIASTOČNÉ: ovládanie prehliadača (cez ovládanie appiek a "
            + "intenty, nie plný browser agent); second brain zdroje "
            + "(pamäť + nástroje, nie plné hľadanie v dokumentoch).\n"
            + "oči: videnie obrazovky (strom + OCR, číslované prvky) "
            + "a kamera OCR/QR/označky v telefóne; Pilot+ viditeľný "
            + "kurzor + status kapsula, overovanie krokov s retry/"
            + "ask_user, pamäť appiek, systémový asistent (2.7).\n"
            + "proaktivita+ monitor so zoskupenými upozorneniami a "
            + "„zavolaj mi“, Voice ID v telefóne, gestá rukou, rutiny "
            + "z návykov, kontrola citácií (2.8); offline Whisper "
            + "prepis nahrávok (SK experimentálne), plná EN "
            + "lokalizácia rozhrania s vlastným prepínačom jazyka "
            + "UI, PC párovanie so sprievodným agentom v lokálnej "
            + "sieti (2.9).\n"
            + "3.1 sila: tvár ako Hacker avatar (strieborná kovová "
            + "hlava, čeľusť podľa reči), Genesis scény Gaming/Chill/"
            + "Sentry/Blackout (Home Assistant scéna ak pripojené, inak "
            + "telefónne režimy), Chronos základ (únava z dlhej relácie, "
            + "gaming batéria), plugin/makro balíčky ako zdieľateľné "
            + "dáta bez kódu, Face Lock základ (PIN + Voice ID).\n"
            + "3.2 batch update (30 vecí): Batch obrazovka + slash "
            + "príkazy, fronta úloh/checklist s prioritami a nočným "
            + "oknom, režimy oprávnení ask/manual/auto/plan + trust "
            + "0-3 (send/delete/pay vždy potvrdenie), biometrické "
            + "potvrdenie + Sentry face lock, okamžitý stop, cached "
            + "frázy, Deep-Vocal hlas, streaming TTS po vetách, "
            + "persona clean + self-review log, advisor smart tier, "
            + "game mode ticho, ohlásenie volajúceho (voliteľné), "
            + "rich bubliny v chate, activity log, konektory Notion/"
            + "Todoist/TV/Wake-on-LAN, senzorové alerty v monitore, "
            + "obnova fronty po reboote (len notifikácia).\n"
            + "3.3 batch (VISION vzor): presence príchod/odchod "
            + "podľa domácej Wi-Fi/geofence so scénami, browser "
            + "rezervácie pripravené s potvrdením posledného kroku, "
            + "Discord digest konektor, OBS streaming cez "
            + "obs-websocket, MCP klient (zoznam/volanie nástrojov "
            + "s potvrdením), full-duplex prerušenie hlasom s echo "
            + "guardom, Cerebro TF-IDF vektorové hľadanie v pamäti, "
            + "cross-device sync pamäte export/import (voliteľne "
            + "šifrovaný heslom), PC window control cez agenta "
            + "(zoznam/focus/min/max/zavrieť), výber audio "
            + "zariadení, session continuity po páde/reštarte.\n"
            + "3.4 batch (VISION vzor): Project Prometheus "
            + "self-evolution bezpečne (návrhy z opakovaných úloh, "
            + "sandbox simulácia + allowlist, Používateľ schváli/"
            + "zamietne, plugin makro len ako dáta, citlivé kroky "
            + "s potvrdením, žiadny generovaný kód), prediktívny "
            + "Chronos (vzorce používania, únava/prestávka, "
            + "gaming/render overdrive, riziko termínov, len "
            + "návrhy), Hacker Appka/Štít/CS2 cez intenty + Pilot "
            + "s úprimnými limitmi (Štít/pump API neexistuje), "
            + "Twilio platený hovor príprava (nastavenie, test, "
            + "hovor s potvrdením, varovanie o cene).\n"
            + "ČIASTOČNÉ: platený hovor funguje len s používateľovým "
            + "vlastným Twilio účtom/číslom; browser rezervácie "
            + "posledný krok Používateľ.\n"
            + "EŠTE CHÝBA: live test 3.4 na používateľovom telefóne, "
            + "nástroje z generovaného kódu (vedome nikdy).";
    }

    // ---------------- instant routing + memory guard ----------------
    /**
     * Instant commands without AI: known intents route straight to the
     * right tool on the first try (measured by the SK/EN test set in
     * TestAgent). Returns tool name or "" when the brain should think.
     * A short answer is not a task, and known things are not searched.
     */
    public static String routeIntent(String request) {
        if (request == null) return "";
        String f = Commands.fold(request).trim();
        if (f.isEmpty() || f.length() > 90) return "";
        // Only complete commands qualify for the shortcut.
        if (f.matches("(?:ake je |povedz mi |ukaz )?(?:pocasie|weather)(?: dnes| teraz)?"))
            return "weather";
        if (f.matches("(?:kolko je hodin|aky je cas|what time is it|current time)")) return "time";
        if (f.matches("(?:stav baterie|battery status|kolko baterie)")) return "battery";
        if (f.matches("(?:spravy|novinky|news|latest news)")) return "news";
        if (f.matches("(?:briefing|plan dna|day plan)")) return "briefing";
        if (f.matches("(?:sentry|skontroluj telefon|security check)")) return "sentry";
        if (f.matches("(?:co si pamatas|what do you remember)")) return "memory_search";
        return "";
    }

    private static boolean containsAny(String f, String... keys) {
        for (String k : keys) if (f.contains(k)) return true;
        return false;
    }

    /** A greeting or a question is never stored as a fact. */
    public static boolean shouldStoreFact(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.length() < 8) return false;
        if (t.endsWith("?")) return false;
        String f = Commands.fold(t);
        String[] greetings = {"ahoj", "cau", "hello", "hi ", "hey",
            "dobre rano", "dobry den", "good morning", "dakujem",
            "thank you", "thanks"};
        for (String g : greetings) {
            if (f.equals(g.trim()) || f.startsWith(g + " ")
                    || f.startsWith(g + ",")) return false;
        }
        String[] questions = {"co ", "ako ", "kedy ", "kde ", "preco ",
            "kolko ", "what ", "how ", "when ", "where ", "why ",
            "can you", "vies "};
        for (String q : questions) if (f.startsWith(q)) return false;
        return true;
    }

    /** Version roadmap from the deeper Jarvis pattern. */
    public static String roadmap(boolean en) {
        return en
            ? "Roadmap: 2.5 VISION brain (planning + verification, "
                + "100+ SK/EN tool-choice test set, memory sources, "
                + "instant commands, undo) \u2192 2.6 Eyes (screenshot "
                + "vision + OCR + camera/QR) \u2192 2.7 Pilot+ done (cursor, "
                + "per-app learnings, system assistant) \u2192 2.8 "
                + "Proactivity+ (monitor, Voice ID, gestures optional) "
                + "\u2192 2.9 offline transcription + full EN UI + "
                + "PC pairing (done) \u2192 3.1 Hacker avatar face + "
                + "scenes/Chronos/plugins/Face Lock \u2192 3.2 batch "
                + "update (30 things: Batch screen, permissions/trust, "
                + "biometrics, stop, Deep-Vocal, streaming TTS, "
                + "advisor, game mode, Notion/Todoist/TV/WoL) \u2192 "
                + "3.3 batch (presence, browser bookings, Discord, "
                + "OBS, MCP, full-duplex, TF-IDF memory, memory sync, "
                + "PC windows, audio devices, session continuity). "
                + "3.4 batch (Prometheus self-evolution safely, "
                + "predictive Chronos, Hacker/Stit/CS2 intents, "
                + "Twilio paid-call preparation). Remaining: live "
                + "test 3.4, the user's own Twilio account for real "
                + "calls."
            : "Pl\u00e1n verzi\u00ed: 2.5 VISION mozog (pl\u00e1novanie + overovanie, "
                + "test sada 100+ SK/EN viet na spr\u00e1vny n\u00e1stroj, pam\u00e4\u0165 "
                + "zdroje, instant pr\u00edkazy, undo) \u2192 2.6 O\u010di (screenshot "
                + "vision + OCR + kamera/QR) \u2192 2.7 Pilot+ hotové (kurzor, "
                + "per-app learnings, syst\u00e9mov\u00fd asistent) \u2192 2.8 "
                + "Proaktivita+ (monitor, Voice ID, gest\u00e1 volite\u013ene) "
                + "\u2192 2.9 offline prepis + pln\u00e1 EN lokaliz\u00e1cia + "
                + "PC p\u00e1rovanie (hotov\u00e9) \u2192 3.1 tv\u00e1r ako Hacker "
                + "avatar + sc\u00e9ny/Chronos/pluginy/Face Lock \u2192 3.2 "
                + "batch update (30 vec\u00ed: Batch obrazovka, "
                + "opr\u00e1vnenia/trust, biometria, stop, Deep-Vocal, "
                + "streaming TTS, advisor, game mode, Notion/Todoist/"
                + "TV/WoL) \u2192 3.3 batch (presence, browser "
                + "rezerv\u00e1cie, Discord, OBS, MCP, full-duplex, "
                + "TF-IDF pam\u00e4\u0165, sync pam\u00e4te, PC okn\u00e1, "
                + "audio zariadenia, session continuity). "
                + "3.4 batch (Prometheus self-evolution bezpe\u010dne, "
                + "predikt\u00edvny Chronos, Hacker/\u0160t\u00edt/CS2 intenty, "
                + "Twilio platen\u00fd hovor pr\u00edprava). Zost\u00e1va: live "
                + "test 3.4, používateľov vlastn\u00fd Twilio \u00fa\u010det na re\u00e1lne "
                + "hovory.";
    }
}
