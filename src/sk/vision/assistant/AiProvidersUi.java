package sk.vision.assistant;

import android.app.AlertDialog;

import android.graphics.Color;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;

/** 4.3 AI and keys screen (the user's screenshot): OpenRouter Free,
 *  NVIDIA Free, Google Free, Claude Paid, OpenAI Paid, offline
 *  model in the phone, Another AI with an OpenAI-style address.
 *  Each card: state (key added/missing), on/off switch, model
 *  choice from a list plus a custom model name, key entered only
 *  in the app (encrypted, outside export/log) and a live test.
 *  5.1 Etapa 2: free first, local offline next, paid/custom last
 *  and only when Používateľ explicitly enables them. */
public final class AiProvidersUi {
    private AiProvidersUi() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    public static void build(MainActivity a) {
        a.ensureAi43Migration();
        ModelPanel.attach(a);
        ModelPanel.line(a,a.content,L(a,"SLUŽBY A KĽÚČE","SERVICES AND KEYS"),12,ModelPanel.SKY,true);
        ModelPanel.line(a,a.content,L(a,"Prepínač povoľuje službu. Klepnutím na kartu zmeníš model alebo kľúč. Test sa spúšťa ručne aj pri vypnutej službe. Kľúče zadávaj iba tu.",
                "Switches enable routing. Tap a card to edit the model or key. Manual tests can also run for disabled services. Only enter keys here."),12,ModelPanel.SOFT,false);
        Button cloud=a.button("OpenRouter · overiť všetky free modely",true);
        cloud.setOnClickListener(v->CloudModelsUi.open(a));
        a.content.addView(cloud);
        a.content.addView(providerCard(a,AiProviders.byId(AiProviders.GOOGLE)));
        for (AiProviders.Provider p : AiProviders.ALL) {
            if(!AiProviders.GOOGLE.equals(p.id) && !AiProviders.OFFLINE.equals(p.id)) a.content.addView(providerCard(a,p));
        }
    }

    static LinearLayout providerCard(MainActivity a, AiProviders.Provider p) {
        boolean hasKey = a.providerHasKey(p.id);
        // 6.5: NVIDIA may run on a per-agent key alone; the
        // shared-key field / remove button must say so honestly.
        boolean hasSharedKey = AiProviders.NVIDIA.equals(p.id)
                ? a.nvidiaSharedKey() : hasKey;
        boolean on = a.providerOn(p.id);
        LinearLayout outer = a.card(null);
        boolean configured = a.providerConfigured(p.id);
        outer.setBackground(a.panelBg(0xff0c1c33,on && configured?0xff285f94:0xff253e57));
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleRow = a.row();
        android.widget.TextView title = a.text(p.title, 17,
                MainActivity.TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);
        Switch sw = new Switch(a);
        sw.setContentDescription(p.title);
        sw.setMinHeight(a.dp(46));
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool(AiProviders.onPref(p.id), checked);
            a.store.log("hotové", "AI provider " + p.title + " "
                    + (checked ? "zapnutý" : "vypnutý") + ".");
            a.showScreen("ai");
        });
        titleRow.addView(sw);
        outer.addView(titleRow);
        String modelName="offline".equals(p.id)?a.offlineSpec().title:a.providerModel(p.id);
        String state=AiProviders.stateText(p, hasKey, on, a.offlineReady(), en(a));
        if(on && !configured && hasKey) state+=L(a," · Chýba nastavenie"," · Incomplete");
        ModelPanel.line(a,outer,state,13,!on?ModelPanel.SOFT:configured?ModelPanel.MINT:ModelPanel.AMBER,false);
        android.widget.TextView expand=ModelPanel.line(a,outer,"",14,ModelPanel.SKY,true);
        expand.setMinHeight(a.dp(40));
        expand.setGravity(android.view.Gravity.CENTER_VERTICAL);
        String caption="Modely a kľúč · "+Pools.ids(a,p).size()+" modelov";
        expand.setText(caption+"   ▾");
        card.setVisibility(android.view.View.GONE);
        outer.addView(card);
        outer.setOnClickListener(v->{
            boolean open=card.getVisibility()!=android.view.View.VISIBLE;
            card.setVisibility(open?android.view.View.VISIBLE:android.view.View.GONE);
            expand.setText(caption+(open?"   ▴":"   ▾"));
        });
        if (AiProviders.NVIDIA.equals(p.id)) {
            card.addView(a.text(L(a,
                    "Mozog a katalóg použijú: "
                            + a.nvidiaKeySourceText(false)
                            + ". Vlastných kľúčov agentov: "
                            + a.nvidiaOwnKeyCount() + ".",
                    "Brain and catalog will use: "
                            + a.nvidiaKeySourceText(true)
                            + ". Per-agent keys: "
                            + a.nvidiaOwnKeyCount() + "."),
                    12, MainActivity.TEXT, true));
        }
        card.addView(a.text(en(a) ? p.guideEn : p.guideSk, 12,
                MainActivity.MUTED, false));

        if (AiProviders.OFFLINE.equals(p.id)) {
            card.addView(a.text(L(a, "Model: ", "Model: ")
                    + a.offlineSpec().title + " · "
                    + a.offlineSpec().sizeText(), 13,
                    MainActivity.TEXT, false));
            LinearLayout row = a.row();
            Button manage = a.button(L(a, "Stiahnuť / spravovať model",
                    "Download / manage model"), true);
            manage.setOnClickListener(v -> a.showScreen("nastavenia"));
            row.setOrientation(LinearLayout.VERTICAL);
            row.addView(manage);
            Button test = a.button(L(a, "Test offline", "Test offline"), false);
            test.setOnClickListener(v -> runTest(a, p));
            row.addView(test);
            card.addView(row);
            return outer;
        }

        if (AiProviders.CUSTOM.equals(p.id)) {
            EditText endpoint = a.input(L(a,
                    "Adresa služby (https://…/v1)", "Service address (https://…/v1)"),
                    a.providerEndpoint(p.id));
            card.addView(endpoint);
            EditText model = a.input(L(a, "Názov modelu", "Model name"),
                    a.providerModel(p.id));
            card.addView(model);
            EditText key = keyInput(a, hasKey);
            card.addView(key);
            Pools.attach(a,p,card);
            card.addView(actionRow(a, p, endpoint, model, key, hasKey, null));
            return outer;
        }

        // 5.3 Etapa 4: Cloudflare needs Account ID next to the token.
        EditText accountId = null;
        if (AiProviders.CLOUDFLARE.equals(p.id)) {
            accountId = a.input("Cloudflare Account ID (32 znakov)",
                    a.store.get("cloudflare_account_id", ""));
            card.addView(accountId);
        }

        // 5.2 Etapa 3: live catalog from provider API. A catalog entry
        // is only a candidate; selection runs a real text test first.
        if (supportsLiveCatalog(p.id)) {
            Button refresh = a.button(L(a, "Obnoviť katalóg modelov",
                    "Refresh model catalog"), false);
            refresh.setOnClickListener(v -> refreshCatalog(a, p));
            card.addView(refresh);
        }

        EditText model = a.input(L(a, "Vlastný názov modelu",
                "Custom model name"), a.providerModel(p.id));
        Pools.attach(a,p,card);
        if (AiProviders.NVIDIA.equals(p.id)) {
            Button agents = a.button(L(a,
                    "🤖 NVIDIA modely osobitne (" + NvidiaAgents.ALL.length
                            + ") — karta, kľúč a Test pre každý",
                    "🤖 NVIDIA models one by one (" + NvidiaAgents.ALL.length
                            + ") — card, key and Test for each"), true);
            agents.setOnClickListener(v -> a.showScreen("nvidia"));
            card.addView(agents);
            card.addView(a.text(L(a,
                    "Každý model má agenta s rolou, úlohou a promptom. "
                            + "Špecializované modely nie sú chat. "
                            + "Overený = úspešný Test v appke.",
                    "Every model has an agent with a role, job and "
                            + "prompt. Specialized models are not "
                            + "chat. Verified = a successful in-app Test."),
                    12, MainActivity.MUTED, false));
        }
        card.addView(model);
        EditText key = keyInput(a, hasSharedKey);
        card.addView(key);
        card.addView(actionRow(a, p, null, model, key,
                hasSharedKey, accountId));
        if (AiProviders.GOOGLE.equals(p.id)) {
            Button auto=a.button(L(a,"Automaticky podľa úlohy","Auto by task"),false);
            auto.setOnClickListener(v->{
                a.store.putSync("gemini_model",Brain.DEFAULT_MODEL);
                a.store.putBool("google_model_pinned",false);
                a.showScreen("ai");
            });
            card.addView(auto);
            Button find = a.button(L(a, "Nájsť funkčný model",
                    "Find a working model"), false);
            find.setOnClickListener(v -> a.findWorkingModel());
            card.addView(find);
        }
        return outer;
    }

    static boolean supportsLiveCatalog(String id) {
        return AiProviders.OPENROUTER.equals(id)
                || AiProviders.NVIDIA.equals(id)
                || AiProviders.GOOGLE.equals(id)
                || AiProviders.GROQ.equals(id)
                || AiProviders.OPENAI.equals(id)
                || AiProviders.CLOUDFLARE.equals(id)
                || AiProviders.CLAUDE.equals(id);
    }

    static void refreshCatalog(MainActivity a, AiProviders.Provider p) {
        a.toast(L(a, "Načítavam modely z " + p.title + "…",
                "Loading models from " + p.title + "…"));
        new Thread(() -> {
            // 6.5: NVIDIA catalog also works with only a
            // per-agent key (providerKey falls back to it).
            String key = a.providerKey(p.id);
            ProviderModelDiscovery.Result result =
                    ProviderModelDiscovery.fetch(p.id, key,
                            a.store.get("cloudflare_account_id", ""));
            a.ui.post(() -> {
                if (!result.ok()) {
                    String error = result.error.isEmpty()
                            ? "HTTP " + result.httpCode : result.error;
                    a.toast(L(a, "Katalóg sa nepodarilo načítať: " + error,
                            "Could not load catalog: " + error));
                    a.store.log("zlyhalo", "Katalóg modelov " + p.id
                            + ": " + error);
                    return;
                }
                String[] labels = new String[result.models.size()];
                for (int i = 0; i < result.models.size(); i++) {
                    ProviderModelDiscovery.ModelOption m = result.models.get(i);
                    labels[i] = m.name + "  · " + m.costLabel
                            + "  [" + m.id + "]";
                }
                new AlertDialog.Builder(a)
                        .setTitle(L(a, p.title + " – modely (" + labels.length + ")",
                                p.title + " – models (" + labels.length + ")"))
                        .setItems(labels, (dialog, which) -> {
                            ProviderModelDiscovery.ModelOption selected =
                                    result.models.get(which);
                            a.toast(L(a, "Testujem model " + selected.id + "…",
                                    "Testing model " + selected.id + "…"));
                            new Thread(() -> {
                                Net.AiResult tested =
                                        a.testProviderModel(p.id, selected.id);
                                a.ui.post(() -> {
                                    if (tested != null && tested.ok) {
                                        if (AiProviders.NVIDIA.equals(p.id)
                                                && selected.id.equals(tested.model)) {
                                            a.markNvidiaVerified(selected.id);
                                        }
                                        a.store.put(p.modelPref, selected.id);
                                        a.store.log("hotové", "Model " + p.id
                                                + " prešiel textovým testom: "
                                                + selected.id);
                                        a.toast(L(a, "Model prešiel testom.",
                                                "Model passed the text test."));
                                        a.addAssistantMessage("Model " + selected.id
                                                + " – " + L(a, "textový test úspešný.",
                                                "text test passed."), true);
                                        a.showScreen("ai");
                                    } else {
                                        String error = tested == null ? "Neznáma chyba"
                                                : tested.error;
                                        a.store.log("zlyhalo", "Model " + p.id
                                                + " neprešiel testom: " + selected.id
                                                + " – " + error);
                                        a.toast(L(a, "Model testom neprešiel.",
                                                "Model failed the test."));
                                        a.addAssistantMessage("Model " + selected.id
                                                + " – " + error, false);
                                    }
                                });
                            }).start();
                        })
                        .setNegativeButton(L(a, "Zavrieť", "Close"), null)
                        .show();
                if (AiProviders.NVIDIA.equals(p.id)) {
                    // 6.1: match screenshot agents to exact catalog ids
                    java.util.List<String> ids = new java.util.ArrayList<>();
                    for (ProviderModelDiscovery.ModelOption m : result.models) {
                        ids.add(m.id);
                    }
                    org.json.JSONObject matched =
                            a.store.jsonObject("nvidia_agent_ids");
                    int found = 0;
                    for (NvidiaAgents.Agent ag : NvidiaAgents.ALL) {
                        String mid = NvidiaAgents.matchCatalogId(ag, ids);
                        if (!mid.isEmpty() && !ag.idKnown()) {
                            try { matched.put(ag.slug, mid); }
                            catch (Exception ignored) {}
                            found++;
                        }
                    }
                    a.store.putJsonObject("nvidia_agent_ids", matched);
                    a.store.log("hotové", "NVIDIA katalóg: agentov "
                            + "spárovaných s presným ID: " + found + ".");
                    a.toast(L(a, "NVIDIA agenti spárovaní s katalógom: "
                                    + found,
                            "NVIDIA agents matched to catalog: " + found));
                }
                a.store.put("model_catalog_last_" + p.id,
                        String.valueOf(System.currentTimeMillis()));
                a.store.putInt("model_catalog_count_" + p.id, labels.length);
            });
        }).start();
    }

    static EditText keyInput(MainActivity a, boolean hasKey) {
        EditText key = a.input(hasKey
                ? L(a, "Nový kľúč (prázdne = ponechať)",
                        "New key (empty = keep)")
                : L(a, "API kľúč (len sem do appky)",
                        "API key (only here in the app)"), "");
        key.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return key;
    }

    /** Save model + key and prove the key reads back. 4.4: Test
     *  uses this too, so typing a key and tapping Test can no
     *  longer lose it (Používateľ: "dal som nazov aj api key a neulozi"). */
    static boolean saveCard(MainActivity a, AiProviders.Provider p,
                            EditText endpoint, EditText model,
                            EditText key) {
        return saveCard(a, p, endpoint, model, key, null);
    }

    static boolean saveCard(MainActivity a, AiProviders.Provider p,
                            EditText endpoint, EditText model,
                            EditText key, EditText accountId) {
        if (accountId != null) {
            String account = accountId.getText().toString().trim();
            if (!account.isEmpty()
                    && !account.matches("(?i)[a-f0-9]{32}")) {
                a.toast(L(a,
                        "Account ID musí mať 32 hexadecimálnych znakov.",
                        "Account ID must be 32 hexadecimal characters."));
                return false;
            }
            a.store.putSync("cloudflare_account_id", account);
        }
        if (endpoint != null) {
            a.store.putSync("custom_endpoint",
                    endpoint.getText().toString().trim());
        }
        String m = model.getText().toString().trim();
        if (!m.isEmpty()) {
            if (AiProviders.GOOGLE.equals(p.id)
                    && Brain.isRetiredModel(m)) {
                m = Brain.DEFAULT_MODEL;
                a.toast(L(a, "Starý model Google vypol, nastavil som "
                        + Brain.DEFAULT_MODEL + ".",
                        "Google retired that model, set "
                        + Brain.DEFAULT_MODEL + "."));
            }
            if (AiProviders.NVIDIA.equals(p.id)) {
                String normalized = Brain.normalizeNvidiaModel(m);
                if (!normalized.equals(m)) {
                    a.toast(L(a, "Nvidia model upravený na "
                            + normalized + ".",
                            "NVIDIA model set to " + normalized + "."));
                }
                m = normalized;
            }
            a.store.putSync(p.modelPref, m);
            if(AiProviders.GOOGLE.equals(p.id)) a.store.putBool("google_model_pinned",true);
        }
        String k = key.getText().toString().trim();
        if (!k.isEmpty()) {
            a.store.putInt("generation_"+p.id,a.store.getInt("generation_"+p.id,0)+1);
            boolean ok = Net.saveSecret(a, p.keyPref, k)
                    && !a.providerSharedKey(p.id).isEmpty();
            a.toast(ok ? L(a, "Kľúč pridaný a uložený šifrovane.",
                            "Key added and stored encrypted.")
                    : L(a, "Kľúč sa nepodarilo uložiť, skús znova.",
                            "Could not store the key, try again."));
            a.store.log(ok ? "hotové" : "zlyhalo",
                    "AI kľúč " + p.title
                            + (ok ? " uložený (šifrovaný, overený)."
                                  : " sa neuložil."));
            if (ok) {
                // 5.1 Etapa 2: saving a key is not consent to spend.
                // Free providers join the free-first chain; paid/custom
                // stay off until Používateľ toggles them on explicitly.
                if (p.paid()) {
                    a.store.putBool(AiProviders.onPref(p.id), false);
                    a.toast(L(a,
                            "Platený provider zostal vypnutý. Zapni ho ručne, ak ho chceš ako zálohu.",
                            "Paid provider remains off. Enable it manually if you want it as a fallback."));
                }
                key.setText("");
            }
            return ok;
        }
        return true;
    }

    static LinearLayout actionRow(MainActivity a, AiProviders.Provider p,
                                  EditText endpoint, EditText model,
                                  EditText key, boolean hasKey,
                                  EditText accountId) {
        LinearLayout row = a.row();
        Button save = a.button(L(a, "Uložiť", "Save"), true);
        save.setOnClickListener(v -> {
            // 8.10 D3: success is claimed only after saveCard has
            // actually validated and stored (it toasts itself when
            // a key was given); the old order toasted "Uložené."
            // before any validation ran.
            boolean keyGiven = !key.getText().toString().trim().isEmpty();
            if (!saveCard(a, p, endpoint, model, key, accountId)) return;
            if (!keyGiven) a.toast(L(a, "Uložené.", "Saved."));
            a.showScreen("ai");
        });
        a.addDockBtn(row,save,1);
        Button test = a.button(L(a, "Uložiť a test", "Save and test"),
                false);
        test.setOnClickListener(v -> {
            if (!saveCard(a, p, endpoint, model, key, accountId)) return;
            a.showScreen("ai");
            runTest(a, p);
        });
        a.addDockBtn(row,test,1.5f);
        LinearLayout actions=new LinearLayout(a);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.addView(row);
        if (hasKey) {
            Button clear = a.button(L(a, "Odstrániť kľúč", "Remove key"),
                    false);
            clear.setOnClickListener(v -> a.confirm(
                    L(a, "Odstrániť kľúč " + p.title + "?",
                            "Remove " + p.title + " key?"),
                    L(a, "Provider prestane odpovedať, ostatní zostanú.",
                            "This provider stops answering, others stay."),
                    () -> {
                        Net.clearSecret(a, p.keyPref);
                        a.store.log("hotové",
                                "AI kľúč " + p.title + " odstránený.");
                        a.showScreen("ai");
                    }));
            actions.addView(clear);
        }
        return actions;
    }

    static void runTest(MainActivity a, AiProviders.Provider p) {
        a.toast(L(a, "Testujem " + p.title + "…",
                "Testing " + p.title + "…"));
        new Thread(() -> {
            Net.AiResult r = a.testProvider(p.id);
            a.ui.post(() -> {
                if (r.ok) {
                    if (AiProviders.NVIDIA.equals(p.id)) {
                        a.markNvidiaVerified(r.model);
                    }
                    a.toast(ModelTrace.resultName(r,en(a)) + " OK");
                    a.addAssistantMessage(L(a, "Test " + p.title
                            + " (" + ModelTrace.resultName(r,false) + "): ", "Test " + p.title
                            + " (" + ModelTrace.resultName(r,true) + "): ") + r.text, true);
                    a.store.log("hotové", "AI test OK: " + p.title
                            + " (" + r.model + ").");
                } else {
                    a.toast(p.title + " test zlyhal");
                    a.addAssistantMessage(L(a, "Test " + p.title
                            + " zlyhal: ", "Test " + p.title
                            + " failed: ") + r.error, false);
                    a.store.log("zlyhalo", "AI test " + p.title + ": "
                            + r.error);
                }
            });
        }).start();
    }

    /** 6.1 NVIDIA agenti: list with role + honest status. */
    static void nvidiaAgentsDialog(MainActivity a) {
        String[] labels = new String[NvidiaAgents.ALL.length];
        java.util.Set<String> verified = a.nvidiaVerifiedModels();
        for (int i = 0; i < NvidiaAgents.ALL.length; i++) {
            NvidiaAgents.Agent ag = NvidiaAgents.ALL[i];
            String id = a.nvidiaAgentId(ag);
            labels[i] = ag.role + " · " + ag.name + "\n"
                    + NvidiaAgents.statusLine(ag, id,
                            verified.contains(id), en(a))
                    + "\n" + NvidiaAgents.keyStatusLine(
                            a.nvidiaAgentHasOwnKey(ag),
                            a.nvidiaSharedKey(), en(a));
        }
        new AlertDialog.Builder(a)
                .setTitle(L(a, "🤖 NVIDIA agenti — každý model vie, "
                                + "čo má robiť",
                        "🤖 NVIDIA agents — every model knows its job"))
                .setItems(labels, (d, which) ->
                        nvidiaAgentDetail(a, NvidiaAgents.ALL[which]))
                .setNegativeButton(L(a, "Zavrieť", "Close"), null)
                .show();
    }

    /** 6.3 detail: role + own API key field per agent.
     *  Key is entered only here, stored encrypted in the app,
     *  never shown/logged/exported. Without an own key the
     *  shared NVIDIA key is used. Test uses the same key the
     *  team would use for this agent. */
    static void nvidiaAgentDetail(MainActivity a, NvidiaAgents.Agent ag) {
        String id = a.nvidiaAgentId(ag);
        boolean verified = a.nvidiaVerifiedModels().contains(id);
        boolean ownKey = a.nvidiaAgentHasOwnKey(ag);
        String body = ag.role + " · " + ag.name + "\n"
                + NvidiaAgents.statusLine(ag, id, verified, en(a))
                + "\n" + NvidiaAgents.keyStatusLine(ownKey,
                        a.nvidiaSharedKey(), en(a))
                + "\n\n" + L(a, "Úloha: ", "Job: ") + ag.task
                + "\n" + L(a, "Kedy sa použije: ", "When used: ")
                + ag.when
                + "\n" + L(a, "Tímová rola: ", "Team role: ")
                + (("specialista".equals(ag.teamRole))
                        ? L(a, "špecialista (mimo chat tímu)",
                                "specialist (outside chat team)")
                        : TeamAgents.roleTitle(ag.teamRole, en(a)))
                + (id.isEmpty()
                        ? "\n\n" + L(a, "Presné ID zatiaľ nevieme — "
                                        + "stlač Obnoviť katalóg modelov "
                                        + "na karte NVIDIA a appka ho "
                                        + "spáruje z katalógu tvojho účtu. "
                                        + "Nič si nevymýšľame. Vlastný "
                                        + "kľúč si môžeš pridať už teraz.",
                                "Exact id unknown yet — tap Refresh "
                                        + "model catalog on the NVIDIA card "
                                        + "and the app matches it from your "
                                        + "account catalog. Nothing is "
                                        + "guessed. You can add an own key "
                                        + "already now.")
                        : "");
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(18), a.dp(8), a.dp(18), a.dp(4));
        box.addView(a.text(body, 14, MainActivity.TEXT, false));
        box.addView(a.text(L(a,
                "\n🔑 Vlastný API kľúč tohto agenta (len sem do "
                        + "appky, šifrovane; prázdne = spoločný "
                        + "NVIDIA kľúč):",
                "\n🔑 This agent's own API key (only here in the "
                        + "app, encrypted; empty = shared NVIDIA "
                        + "key):"),
                13, MainActivity.MUTED, false));
        EditText key = a.input(ownKey
                ? L(a, "Vlastný kľúč je pridaný — zadaj nový na prepísanie",
                        "Own key added — enter a new one to replace")
                : L(a, "Vlastný API kľúč agenta…",
                        "Agent's own API key…"), "");
        key.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(key);
        android.widget.ScrollView scroll =
                new android.widget.ScrollView(a);
        scroll.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle(ag.name)
                .setView(scroll)
                .setNegativeButton(L(a, "Späť", "Back"),
                        (d, w) -> nvidiaAgentsDialog(a));
        // Save own key (and optionally test right after via Test)
        b.setPositiveButton(L(a, "💾 Uložiť kľúč agenta",
                "💾 Save agent key"), (d, w) -> {
            String k = key.getText().toString().trim();
            if (k.isEmpty()) {
                a.toast(L(a, "Pole kľúča je prázdne — nič sa "
                                + "nezmenilo. Bez vlastného kľúča sa "
                                + "použije spoločný NVIDIA kľúč.",
                        "Key field is empty — nothing changed. "
                                + "Without an own key the shared "
                                + "NVIDIA key is used."));
                nvidiaAgentDetail(a, ag);
                return;
            }
            boolean ok = Net.saveSecret(a,
                    NvidiaAgents.keyPref(ag), k);
            if (ok) {
                a.store.log("hotové", "NVIDIA agent " + ag.name
                        + ": vlastný API kľúč uložený šifrovane.");
                a.toast(L(a, "🔑 Vlastný kľúč agenta uložený: "
                                + ag.name,
                        "🔑 Agent's own key saved: " + ag.name));
            } else {
                a.toast(L(a, "Kľúč sa nepodarilo uložiť.",
                        "Could not save the key."));
            }
            nvidiaAgentDetail(a, ag);
        });
        if (!ag.specialized() && !id.isEmpty()
                && (ag.chat() || verified)) {
            b.setNeutralButton(L(a, "▶ Uložiť a test",
                    "▶ Save and test"), (d, w) -> {
                String k = key.getText().toString().trim();
                if (!k.isEmpty()
                        && !Net.saveSecret(a, NvidiaAgents.keyPref(ag), k)) {
                    // 8.10 D3: do not test as if the new key had
                    // saved when it did not.
                    a.toast(L(a, "Kľúč sa nepodarilo uložiť.",
                            "Could not save the key."));
                    nvidiaAgentDetail(a, ag);
                    return;
                }
                if (a.nvidiaAgentKey(ag).isEmpty()) {
                    a.toast(L(a, "Najprv pridaj kľúč tohto agenta "
                                    + "alebo spoločný NVIDIA kľúč "
                                    + "(len sem do appky, šifrovane).",
                            "Add this agent's key or the shared "
                                    + "NVIDIA key first (only here "
                                    + "in the app, encrypted)."));
                    nvidiaAgentDetail(a, ag);
                    return;
                }
                a.toast(L(a, "Testujem " + ag.name + "…",
                        "Testing " + ag.name + "…"));
                new Thread(() -> {
                    Net.AiResult r = a.callNvidiaAgent(ag,
                            NvidiaAgents.systemPrompt(ag, en(a)),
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
                                            + "agent ešte nie je overený.",
                                            "a different model answered ("
                                            + r.model + "), so this agent "
                                            + "is not verified yet."), false);
                        } else {
                            a.addAssistantMessage("❌ " + ag.name + " — "
                                    + L(a, "Test zlyhal: ",
                                            "Test failed: ")
                                    + (r == null ? "?" : r.error), false);
                        }
                        a.showScreen("ai");
                    });
                }).start();
            });
        }
        AlertDialog dlg = b.create();
        dlg.show();
        // extra actions under the key field: delete own key /
        // use as main NVIDIA model (kept from 6.1)
        if (ownKey) {
            Button del = a.button(L(a, "🗑 Zmazať vlastný kľúč "
                    + "(použije sa spoločný)",
                    "🗑 Delete own key (shared will be used)"), false);
            del.setOnClickListener(v -> {
                Net.clearSecret(a, NvidiaAgents.keyPref(ag));
                a.store.log("hotové", "NVIDIA agent " + ag.name
                        + ": vlastný API kľúč zmazaný.");
                a.toast(L(a, "Vlastný kľúč zmazaný: " + ag.name,
                        "Own key deleted: " + ag.name));
                dlg.dismiss();
                nvidiaAgentDetail(a, ag);
            });
            box.addView(del);
        }
        if (!ag.specialized() && !id.isEmpty()
                && (ag.chat() || verified)) {
            Button use = a.button(L(a, "Použiť ako NVIDIA model",
                    "Use as NVIDIA model"), false);
            use.setOnClickListener(v -> {
                a.store.putSync("nvidia_model", id);
                a.store.log("hotové", "NVIDIA model vybraný: " + id
                        + " (" + ag.role + ")");
                a.toast(L(a, "Model nastavený: " + ag.name
                                + " (mozog použije "
                                + a.nvidiaKeySourceText(false) + ")",
                        "Model set: " + ag.name
                                + " (brain will use "
                                + a.nvidiaKeySourceText(true) + ")"));
                dlg.dismiss();
                a.showScreen("ai");
            });
            box.addView(use);
        }
    }
}
