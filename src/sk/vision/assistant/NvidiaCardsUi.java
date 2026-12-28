package sk.vision.assistant;

import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

/** 6.4 NVIDIA modely osobitne: every NVIDIA free model from
 *  the user's screenshots is its own separate agent card on one
 *  screen — role, job, when it is used, honest status, its
 *  OWN API key field (encrypted, app only; empty = shared
 *  NVIDIA key) and its own Test button. Používateľ adds the keys
 *  himself here, model by model. Filters keep 32 cards
 *  manageable. Specialized / catalog-unverified models say
 *  plainly why a chat Test cannot run yet instead of faking
 *  one. Nothing here runs on app startup. */
public final class NvidiaCardsUi {
    private NvidiaCardsUi() {}

    static final String ALL = "all";
    static final String CHAT = "chat";
    static final String VERIFY = "verify";
    static final String SPECIAL = "special";
    static final String NOKEY = "nokey";

    static String filter = ALL;

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    static boolean matches(MainActivity a, NvidiaAgents.Agent ag) {
        switch (filter) {
            case CHAT: return ag.chat();
            case VERIFY: return !ag.idKnown()
                    && a.nvidiaAgentId(ag).isEmpty();
            case SPECIAL: return ag.specialized();
            case NOKEY: return !a.nvidiaAgentHasOwnKey(ag);
            default: return true;
        }
    }

    public static void build(MainActivity a) {
        a.content.removeAllViews();
        boolean en = en(a);
        java.util.Set<String> verified = a.nvidiaVerifiedModels();
        int own = a.nvidiaOwnKeyCount();

        LinearLayout head = a.card(L(a,
                "🤖 NVIDIA MODELY OSOBITNE",
                "🤖 NVIDIA MODELS, ONE BY ONE"));
        head.addView(a.text(L(a,
                "Každý NVIDIA free model má vlastnú kartu agenta: "
                        + "rolu, úlohu, vlastné pole API kľúča a "
                        + "vlastný Test. Kľúče si pridávaš ty, "
                        + "model po modeli, len sem do appky "
                        + "(šifrovane, nikdy sa nezobrazia). Bez "
                        + "vlastného kľúča agent použije spoločný "
                        + "NVIDIA kľúč. Špecializované modely nie "
                        + "sú chat a presné ID niektorých overí "
                        + "až Obnoviť katalóg modelov.",
                "Every NVIDIA free model has its own agent card: "
                        + "role, job, its own API key field and "
                        + "its own Test. You add the keys yourself, "
                        + "model by model, only here in the app "
                        + "(encrypted, never shown). Without an own "
                        + "key the agent uses the shared NVIDIA "
                        + "key. Specialized models are not chat and "
                        + "some exact ids are verified only by "
                        + "Refresh model catalog."),
                13, MainActivity.MUTED, false));
        head.addView(a.text(L(a,
                "Modelov: " + NvidiaAgents.ALL.length
                        + " · chat: " + NvidiaAgents.chatCount()
                        + " · špecializované: "
                        + NvidiaAgents.specializedCount()
                        + " · vlastný kľúč má: " + own
                        + " · spoločný kľúč: "
                        + (a.nvidiaSharedKey() ? "pridaný" : "chýba"),
                "Models: " + NvidiaAgents.ALL.length
                        + " · chat: " + NvidiaAgents.chatCount()
                        + " · specialized: "
                        + NvidiaAgents.specializedCount()
                        + " · with own key: " + own
                        + " · shared key: "
                        + (a.nvidiaSharedKey() ? "added" : "missing")),
                13, a.accent(), true));

        LinearLayout filters = a.row();
        String[][] defs = {
            {ALL, L(a, "Všetky", "All")},
            {CHAT, "Chat"},
            {VERIFY, L(a, "Na overenie", "To verify")},
            {SPECIAL, L(a, "Špecializované", "Specialized")},
            {NOKEY, L(a, "Bez kľúča", "No key")},
        };
        for (String[] d : defs) {
            Button b = a.button(d[1], d[0].equals(filter));
            b.setTextSize(12);
            final String f = d[0];
            b.setOnClickListener(v -> {
                filter = f;
                a.showScreen("nvidia");
            });
            filters.addView(b);
        }
        head.addView(filters);

        LinearLayout nav = a.row();
        Button ai = a.button(L(a, "🔑 AI a kľúče",
                "🔑 AI and keys"), false);
        ai.setOnClickListener(v -> a.showScreen("ai"));
        nav.addView(ai);
        Button team = a.button(L(a, "🤖 Tím agentov",
                "🤖 Agent team"), false);
        team.setOnClickListener(v -> a.showScreen("tim"));
        nav.addView(team);
        head.addView(nav);
        a.content.addView(head);

        int shown = 0;
        for (NvidiaAgents.Agent ag : NvidiaAgents.ALL) {
            if (!matches(a, ag)) continue;
            shown++;
            a.content.addView(agentCard(a, ag, verified, en));
        }
        if (shown == 0) {
            LinearLayout empty = a.card(L(a, "NIČ TU",
                    "NOTHING HERE"));
            empty.addView(a.text(L(a,
                    "V tomto filtri zatiaľ nie je žiadny model. "
                            + "Skús filter Všetky.",
                    "No model in this filter yet. Try All."),
                    14, MainActivity.TEXT, false));
            a.content.addView(empty);
        }
    }

    /** One separate card per model: own key + own Test. */
    static LinearLayout agentCard(MainActivity a,
            NvidiaAgents.Agent ag, java.util.Set<String> verified,
            boolean en) {
        String id = a.nvidiaAgentId(ag);
        boolean ver = verified.contains(id);
        boolean ownKey = a.nvidiaAgentHasOwnKey(ag);

        LinearLayout c = a.card(ag.role.toUpperCase(
                java.util.Locale.ROOT));
        c.addView(a.text(ag.name, 17, MainActivity.TEXT, true));
        c.addView(a.text(NvidiaAgents.statusLine(ag, id, ver, en),
                12, a.accent(), false));
        c.addView(a.text(L(a, "Úloha: ", "Job: ") + ag.task
                + "\n" + L(a, "Kedy sa použije: ", "When used: ")
                + ag.when, 13, MainActivity.MUTED, false));
        c.addView(a.text(NvidiaAgents.keyStatusLine(ownKey,
                a.nvidiaSharedKey(), en), 13,
                MainActivity.TEXT, true));

        EditText key = a.input(ownKey
                ? L(a, "Vlastný kľúč pridaný — zadaj nový na prepísanie",
                        "Own key added — enter a new one to replace")
                : L(a, "🔑 Vlastný API kľúč tohto modelu…",
                        "🔑 This model's own API key…"), "");
        key.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        c.addView(key);

        LinearLayout row = a.row();
        Button save = a.button(L(a, "💾 Uložiť kľúč",
                "💾 Save key"), true);
        save.setOnClickListener(v -> {
            String k = key.getText().toString().trim();
            if (k.isEmpty()) {
                a.toast(L(a, "Pole kľúča je prázdne — nič sa "
                                + "nezmenilo. Bez vlastného kľúča "
                                + "sa použije spoločný NVIDIA kľúč.",
                        "Key field is empty — nothing changed. "
                                + "Without an own key the shared "
                                + "NVIDIA key is used."));
                return;
            }
            boolean ok = Net.saveSecret(a,
                    NvidiaAgents.keyPref(ag), k);
            if (ok) {
                a.store.log("hotové", "NVIDIA model " + ag.name
                        + ": vlastný API kľúč uložený šifrovane.");
                a.toast(L(a, "🔑 Kľúč uložený: " + ag.name,
                        "🔑 Key saved: " + ag.name));
            } else {
                a.toast(L(a, "Kľúč sa nepodarilo uložiť.",
                        "Could not save the key."));
            }
            a.showScreen("nvidia");
        });
        row.addView(save);

        Button test = a.button(L(a, "▶ Uložiť a test",
                "▶ Save and test"), false);
        test.setOnClickListener(v -> saveAndTest(a, ag, key));
        row.addView(test);
        c.addView(row);

        LinearLayout row2 = a.row();
        if (ownKey) {
            Button del = a.button(L(a, "🗑 Zmazať vlastný kľúč",
                    "🗑 Delete own key"), false);
            del.setTextSize(12);
            del.setOnClickListener(v -> {
                Net.clearSecret(a, NvidiaAgents.keyPref(ag));
                a.store.log("hotové", "NVIDIA model " + ag.name
                        + ": vlastný API kľúč zmazaný.");
                a.toast(L(a, "Vlastný kľúč zmazaný: " + ag.name,
                        "Own key deleted: " + ag.name));
                a.showScreen("nvidia");
            });
            row2.addView(del);
        }
        if (!ag.specialized() && !id.isEmpty()
                && (ag.chat() || ver)) {
            Button use = a.button(L(a, "Použiť ako NVIDIA model",
                    "Use as NVIDIA model"), false);
            use.setTextSize(12);
            use.setOnClickListener(v -> {
                a.store.putSync("nvidia_model", id);
                a.store.log("hotové", "NVIDIA model vybraný: "
                        + id + " (" + ag.role + ")");
                a.toast(L(a, "Model nastavený: " + ag.name
                                + " (mozog použije "
                                + a.nvidiaKeySourceText(false) + ")",
                        "Model set: " + ag.name
                                + " (brain will use "
                                + a.nvidiaKeySourceText(true) + ")"));
                a.showScreen("nvidia");
            });
            row2.addView(use);
        }
        if (row2.getChildCount() > 0) c.addView(row2);

        if (ag.specialized()) {
            c.addView(a.text(L(a,
                    "Špecializovaný model — chat Test sa naň "
                            + "nehodí. Kľúč si môžeš pridať už "
                            + "teraz, použije sa pri jeho "
                            + "špecializovanej úlohe.",
                    "Specialized model — a chat Test does not "
                            + "fit it. You can add its key already "
                            + "now; it will be used for its "
                            + "specialized job."),
                    12, MainActivity.MUTED, false));
        } else if (id.isEmpty()) {
            c.addView(a.text(L(a,
                    "Presné ID zatiaľ nevieme — v AI a kľúče "
                            + "stlač Obnoviť katalóg modelov na "
                            + "karte NVIDIA a appka ho spáruje z "
                            + "katalógu tvojho účtu. Kľúč si "
                            + "môžeš pridať už teraz.",
                    "Exact id unknown yet — in AI and keys tap "
                            + "Refresh model catalog on the NVIDIA "
                            + "card and the app matches it from "
                            + "your account catalog. You can add "
                            + "the key already now."),
                    12, MainActivity.MUTED, false));
        }
        return c;
    }

    static void saveAndTest(MainActivity a, NvidiaAgents.Agent ag,
                            EditText key) {
        boolean en = en(a);
        String k = key.getText().toString().trim();
        if (!k.isEmpty()) {
            Net.saveSecret(a, NvidiaAgents.keyPref(ag), k);
        }
        String id = a.nvidiaAgentId(ag);
        if (ag.specialized()) {
            a.toast(L(a, ag.name + " je špecializovaný model, "
                            + "nie chat — kľúč je uložený, chat "
                            + "Test by bol falošný.",
                    ag.name + " is a specialized model, not "
                            + "chat — key saved, a chat Test "
                            + "would be fake."));
            a.showScreen("nvidia");
            return;
        }
        if (id.isEmpty()) {
            a.toast(L(a, "Najprv Obnoviť katalóg modelov "
                            + "(AI a kľúče → NVIDIA), nech appka "
                            + "pozná presné ID modelu " + ag.name
                            + ". Kľúč je uložený.",
                    "First Refresh model catalog (AI and keys "
                            + "→ NVIDIA) so the app knows the "
                            + "exact id of " + ag.name
                            + ". Key is saved."));
            a.showScreen("nvidia");
            return;
        }
        if (a.nvidiaAgentKey(ag).isEmpty()) {
            a.toast(L(a, "Najprv pridaj kľúč tohto modelu alebo "
                            + "spoločný NVIDIA kľúč (len sem do "
                            + "appky, šifrovane).",
                    "Add this model's key or the shared NVIDIA "
                            + "key first (only here in the app, "
                            + "encrypted)."));
            return;
        }
        a.toast(L(a, "Testujem " + ag.name + "…",
                "Testing " + ag.name + "…"));
        new Thread(() -> {
            Net.AiResult r = a.callNvidiaAgent(ag,
                    NvidiaAgents.systemPrompt(ag, en),
                    L(a, "Povedz jednou vetou, čo je tvoja úloha.",
                            "Say in one sentence what your job is."));
            a.ui.post(() -> {
                if (r != null && r.ok && id.equals(r.model)) {
                    a.markNvidiaVerified(id);
                    a.addAssistantMessage("✅ " + ag.name + " — "
                            + L(a, "Test úspešný ("
                                    + (a.nvidiaAgentHasOwnKey(ag)
                                            ? "vlastný kľúč"
                                            : "spoločný kľúč")
                                    + "), model je overený. "
                                    + "Odpoveď: ",
                                    "Test passed ("
                                    + (a.nvidiaAgentHasOwnKey(ag)
                                            ? "own key"
                                            : "shared key")
                                    + "), model verified. "
                                    + "Answer: ") + r.text, true);
                } else if (r != null && r.ok) {
                    a.addAssistantMessage("⚠ " + ag.name + " — "
                            + L(a, "odpovedal iný model ("
                                    + r.model + "), takže tento "
                                    + "model ešte nie je overený.",
                                    "a different model answered ("
                                    + r.model + "), so this model "
                                    + "is not verified yet."), false);
                } else {
                    a.addAssistantMessage("❌ " + ag.name + " — "
                            + L(a, "Test zlyhal: ",
                                    "Test failed: ")
                            + (r == null ? "?" : r.error), false);
                }
                if ("nvidia".equals(a.currentScreen)) {
                    a.showScreen("nvidia");
                }
            });
        }).start();
    }

    /** Chat/voice: "nvidia modely", "nvidia agenti". */
    public static boolean handleCommand(MainActivity a, String raw) {
        if (raw == null) return false;
        String f = Commands.fold(raw).trim();
        if (f.equals("nvidia") || f.contains("nvidia model")
                || f.contains("nvidia agent")
                || f.contains("modely osobitne")) {
            a.showScreen("nvidia");
            a.reply(L(a, "Otváram NVIDIA modely osobitne — "
                            + NvidiaAgents.ALL.length
                            + " kariet, každý model má vlastné "
                            + "pole API kľúča a vlastný Test. "
                            + "Kľúče pridávaš ty, len do appky.",
                    "Opening NVIDIA models one by one — "
                            + NvidiaAgents.ALL.length
                            + " cards, every model has its own "
                            + "API key field and its own Test. "
                            + "You add the keys, only in the app."));
            return true;
        }
        return false;
    }
}
