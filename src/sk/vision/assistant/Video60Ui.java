package sk.vision.assistant;

import android.graphics.Color;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 6.0 Video batch screen (Blake/Hamza patterns, Používateľ
 *  allowed changing the look too).
 *
 *  Lead Finder (firms with a visible problem, scored),
 *  sales pipeline with the user's approval gate (drafts only —
 *  the app sends nothing), Incident/Záchrana triage,
 *  self-improvement loop (chyba -> pravidlo -> test ->
 *  meranie), crypto/finance guardian (warning with reason,
 *  never trades), Warning/Threat red HUD mode and the
 *  Máme/Čiastočne/Chýba checklist. Team creation lands in
 *  🖼 Výsledky via TeamUi. All state is new Store keys;
 *  startup is untouched. */
public final class Video60Ui {
    private Video60Ui() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    static String when(long t) {
        return new SimpleDateFormat("dd.MM. HH:mm",
                Locale.getDefault()).format(new Date(t));
    }

    public static boolean threatOn(MainActivity a) {
        return a.store.getBool("threat_mode", false);
    }

    static void setThreat(MainActivity a, boolean on) {
        a.store.putBool("threat_mode", on);
        a.store.log(on ? "varovanie" : "hotové",
                on ? "Warning/Threat režim zapnutý (červený HUD)."
                   : "Warning/Threat režim vypnutý.");
    }

    // ---------- leads / pipeline storage ----------
    static JSONArray leads(MainActivity a) {
        return a.store.jsonArray("leads60");
    }

    static void saveLeads(MainActivity a, JSONArray arr) {
        a.store.putJsonArray("leads60", arr);
    }

    static void addLead(MainActivity a, String firm, String city,
            int score, String angle, String problem) {
        JSONArray arr = leads(a);
        JSONObject o = new JSONObject();
        try {
            o.put("id", System.currentTimeMillis());
            o.put("firm", firm);
            o.put("city", city);
            o.put("score", score);
            o.put("angle", angle);
            o.put("problem", problem);
            o.put("stage", 0);
            o.put("time", System.currentTimeMillis());
        } catch (Exception ignored) {}
        JSONArray kept = new JSONArray();
        kept.put(o);
        for (int i = 0; i < arr.length() && kept.length() < 80; i++) {
            kept.put(arr.opt(i));
        }
        saveLeads(a, kept);
    }

    static void setStage(MainActivity a, long id, int stage) {
        JSONArray arr = leads(a);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) {
                try { o.put("stage", stage); } catch (Exception ignored) {}
            }
        }
        saveLeads(a, arr);
    }

    static void deleteLead(MainActivity a, long id) {
        JSONArray arr = leads(a);
        JSONArray kept = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") != id) kept.put(o);
        }
        saveLeads(a, kept);
    }

    // ---------- screen ----------
    public static void build(MainActivity a) {
        boolean en = en(a);
        a.content.removeAllViews();
        boolean threat = threatOn(a);

        LinearLayout head = a.card(L(a,
                "🎬 VIDEO 6.0 · LEADY, PIPELINE, ZÁCHRANA",
                "🎬 VIDEO 6.0 · LEADS, PIPELINE, RESCUE"));
        if (threat) {
            head.addView(a.text(L(a,
                    "🔴 WARNING / THREAT REŽIM JE ZAPNUTÝ — HUD je "
                            + "červený. Je to režim pozornosti, "
                            + "nedáva žiadne extra práva.",
                    "🔴 WARNING / THREAT MODE IS ON — the HUD is "
                            + "red. It is an attention mode, it "
                            + "grants no extra powers."),
                    14, Color.rgb(255, 90, 70), true));
        }
        head.addView(a.text(L(a,
                "Podľa videí: nájdi firmy s problémom, priprav "
                        + "ponuku, nič neposielaj bez schválenia, "
                        + "incident rieš krok za krokom, z chýb "
                        + "rob pravidlá a krypto len stráž s "
                        + "varovaním a dôvodom. Výtvory tímu "
                        + "nájdeš vo 🖼 Výsledky.",
                "From the videos: find firms with a problem, "
                        + "prepare an offer, send nothing without "
                        + "approval, handle incidents step by step, "
                        + "turn errors into rules and only guard "
                        + "crypto with a warning and a reason. Team "
                        + "creations land in 🖼 Results."),
                13, MainActivity.MUTED, false));
        LinearLayout hrow = a.row();
        Button threatBtn = a.button(threat
                ? L(a, "⚪ Vypnúť Threat", "⚪ Threat off")
                : L(a, "🔴 Warning/Threat", "🔴 Warning/Threat"),
                threat);
        threatBtn.setOnClickListener(v -> {
            setThreat(a, !threatOn(a));
            a.toast(threatOn(a)
                    ? L(a, "🔴 Threat režim zapnutý, HUD červený.",
                            "🔴 Threat mode on, HUD red.")
                    : L(a, "Threat režim vypnutý.",
                            "Threat mode off."));
            build(a);
        });
        hrow.addView(threatBtn);
        Button teamBtn = a.button(L(a, "🤖 Tím agentov",
                "🤖 Agent team"), false);
        teamBtn.setOnClickListener(v -> a.showScreen("tim"));
        hrow.addView(teamBtn);
        Button resBtn = a.button(L(a, "🖼 Výsledky", "🖼 Results"),
                false);
        resBtn.setOnClickListener(v -> a.showScreen("vysledky"));
        hrow.addView(resBtn);
        head.addView(hrow);
        a.content.addView(head);

        buildLeadFinder(a, en);
        buildPipeline(a, en);
        buildIncident(a, en);
        buildSelfImprove(a, en);
        buildCryptoGuardian(a, en);
        buildChecklist(a, en);
    }

    // ---------- Lead Finder ----------
    static CheckBox check(MainActivity a, LinearLayout parent,
            String label) {
        CheckBox c = new CheckBox(a);
        c.setText(label);
        c.setTextColor(MainActivity.TEXT);
        c.setTextSize(14);
        parent.addView(c);
        return c;
    }

    static void buildLeadFinder(MainActivity a, boolean en) {
        LinearLayout card = a.card(L(a,
                "🎯 LEAD FINDER — FIRMY S PROBLÉMOM",
                "🎯 LEAD FINDER — FIRMS WITH A PROBLEM"));
        card.addView(a.text(L(a,
                "Zapíš firmu a označ viditeľné problémy. VISION "
                        + "spočíta skóre a navrhne uhol ponuky. "
                        + "Alebo nechaj tím navrhnúť kandidátov "
                        + "na overenie — žiadne vymyslené kontakty.",
                "Enter a firm and mark visible problems. VISION "
                        + "scores it and suggests an offer angle. "
                        + "Or let the team propose candidates to "
                        + "verify — no invented contacts."),
                13, MainActivity.MUTED, false));
        EditText firm = a.input(L(a, "Názov firmy",
                "Firm name"));
        card.addView(firm);
        EditText city = a.input(L(a, "Mesto / oblasť",
                "City / area"));
        card.addView(city);
        CheckBox noWeb = check(a, card, L(a, "Nemá web",
                "No website"));
        CheckBox oldWeb = check(a, card, L(a,
                "Starý alebo pomalý web", "Old or slow website"));
        CheckBox noOrder = check(a, card, L(a,
                "Bez online objednávok/rezervácií",
                "No online ordering/booking"));
        CheckBox weakRev = check(a, card, L(a, "Slabé recenzie",
                "Weak reviews"));
        CheckBox noSocial = check(a, card, L(a,
                "Bez sociálnych sietí", "No social media"));
        CheckBox busy = check(a, card, L(a,
                "Offline je rušno (zákazníci chodia)",
                "Busy offline (customers come in)"));
        LinearLayout row = a.row();
        Button add = a.button(L(a, "➕ Pridať lead",
                "➕ Add lead"), true);
        add.setOnClickListener(v -> {
            String f = firm.getText().toString().trim();
            if (f.isEmpty()) {
                a.toast(L(a, "Najprv napíš názov firmy.",
                        "Enter the firm name first."));
                return;
            }
            int score = Video60.leadScore(noWeb.isChecked(),
                    oldWeb.isChecked(), noOrder.isChecked(),
                    weakRev.isChecked(), noSocial.isChecked(),
                    busy.isChecked());
            String angle = Video60.leadAngle(noWeb.isChecked(),
                    noOrder.isChecked(), oldWeb.isChecked(), en);
            StringBuilder prob = new StringBuilder();
            if (noWeb.isChecked()) prob.append("bez webu; ");
            if (oldWeb.isChecked()) prob.append("starý/pomalý web; ");
            if (noOrder.isChecked()) prob.append("bez online "
                    + "objednávok; ");
            if (weakRev.isChecked()) prob.append("slabé recenzie; ");
            if (noSocial.isChecked()) prob.append("bez sociálnych "
                    + "sietí; ");
            if (busy.isChecked()) prob.append("offline rušno; ");
            addLead(a, f, city.getText().toString().trim(), score,
                    angle, prob.toString());
            a.store.log("hotové", "Lead Finder: pridaná firma "
                    + f + " (skóre " + score + ").");
            a.toast(Video60.leadVerdict(score, en) + " · "
                    + score + "/100");
            build(a);
        });
        row.addView(add);
        Button teamFind = a.button(L(a, "🤖 Tím: navrhni firmy",
                "🤖 Team: suggest firms"), false);
        teamFind.setOnClickListener(v -> {
            String c = city.getText().toString().trim();
            String f = firm.getText().toString().trim();
            String area = !c.isEmpty() ? c
                    : (!f.isEmpty() ? f
                            : L(a, "okolie používateľa",
                                    "the user's area"));
            TeamUi.start(a, L(a,
                    "Lead Finder: navrhni typy firiem v oblasti "
                            + area + ", ktoré majú viditeľný "
                            + "problém (bez webu, starý web, bez "
                            + "online objednávok) a oplatí sa im "
                            + "ponúknuť stránku. Nevymýšľaj "
                            + "kontakty ani telefónne čísla; "
                            + "označ, čo treba overiť verejne. "
                            + "Výsledok ulož ako návrh pre používateľa.",
                    "Lead Finder: suggest types of firms in "
                            + area + " with a visible problem "
                            + "(no website, old website, no "
                            + "online ordering) worth offering a "
                            + "page to. Do not invent contacts or "
                            + "phone numbers; mark what must be "
                            + "verified publicly. Save the result "
                            + "as a proposal for Používateľ."));
        });
        row.addView(teamFind);
        card.addView(row);
        a.content.addView(card);
    }

    // ---------- pipeline ----------
    static void buildPipeline(MainActivity a, boolean en) {
        LinearLayout card = a.card(L(a,
                "💼 PREDAJNÁ PIPELINE (SCHVÁLENIE = TY)",
                "💼 SALES PIPELINE (APPROVAL = YOU)"));
        JSONArray arr = leads(a);
        if (arr.length() == 0) {
            card.addView(a.text(L(a,
                    "Zatiaľ žiadne leady. Pridaj firmu vyššie "
                            + "alebo nechaj tím navrhnúť kandidátov.",
                    "No leads yet. Add a firm above or let the "
                            + "team suggest candidates."),
                    13, MainActivity.MUTED, false));
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final long id = o.optLong("id");
            final int stage = o.optInt("stage", 0);
            final String firm = o.optString("firm");
            final String angle = o.optString("angle");
            card.addView(a.text("• " + firm
                    + (o.optString("city").isEmpty() ? ""
                            : " · " + o.optString("city"))
                    + " · " + o.optInt("score") + "/100 "
                    + Video60.leadVerdict(o.optInt("score"), en),
                    15, MainActivity.TEXT, true));
            card.addView(a.text(L(a, "Problém: ", "Problem: ")
                    + o.optString("problem") + "\n"
                    + L(a, "Uhol: ", "Angle: ") + angle + "\n"
                    + L(a, "Stav: ", "Stage: ")
                    + Video60.stageLabel(stage, en) + " · "
                    + when(o.optLong("time")),
                    13, MainActivity.MUTED, false));
            LinearLayout row = a.row();
            if (stage < Video60.STAGES_SK.length - 1) {
                Button next = a.button("➡ "
                        + Video60.stageLabel(stage + 1, en), true);
                next.setTextSize(12);
                next.setOnClickListener(v -> {
                    int to = stage + 1;
                    if (Video60.needsApproval(stage, to)) {
                        a.confirm(L(a, "Schváliť oslovenie?",
                                "Approve contacting?"),
                                L(a, "Firma " + firm + " prejde na "
                                        + "„Schválené na oslovenie“. "
                                        + "Appka nič nepošle — "
                                        + "návrh správy si pozrieš "
                                        + "vo Výsledkoch a pošleš "
                                        + "sám.",
                                        "Firm " + firm + " moves to "
                                                + "“Approved to "
                                                + "contact”. The app "
                                                + "sends nothing — "
                                                + "review the draft "
                                                + "in Results and "
                                                + "send it yourself."),
                                () -> {
                                    setStage(a, id, to);
                                    a.store.log("hotové",
                                            "Pipeline: Používateľ "
                                                    + "schválil "
                                                    + "oslovenie "
                                                    + firm + ".");
                                    build(a);
                                });
                    } else if (to == Video60.STAGE_SENT) {
                        a.confirm(L(a, "Už si to poslal sám?",
                                "Did you send it yourself?"),
                                L(a, "Appka správy neposiela. "
                                        + "Označím „Odoslané "
                                        + "používateľom“ len ak si to "
                                        + "naozaj poslal ty.",
                                        "The app does not send "
                                                + "messages. I mark "
                                                + "“Sent by Používateľ” "
                                                + "only if you really "
                                                + "sent it."),
                                () -> {
                                    setStage(a, id, to);
                                    build(a);
                                });
                    } else {
                        setStage(a, id, to);
                        build(a);
                    }
                });
                row.addView(next);
            }
            Button draft = a.button(L(a, "✉ Návrh správy",
                    "✉ Draft message"), false);
            draft.setTextSize(12);
            draft.setOnClickListener(v -> {
                String text = Video60.outreachDraft(firm, angle, en);
                long rid = ResultsUi.save(a, Results.KIND_TEXT,
                        L(a, "Návrh oslovenia: ", "Outreach draft: ")
                                + firm, text, "", "pipeline60");
                a.toast(rid > 0
                        ? L(a, "Návrh uložený vo 🖼 Výsledky. "
                                + "Nič sa neposlalo.",
                                "Draft saved in 🖼 Results. "
                                        + "Nothing was sent.")
                        : L(a, "Návrh sa nepodarilo uložiť.",
                                "Could not save the draft."));
                if (stage < Video60.STAGE_APPROVAL) {
                    setStage(a, id, 2);
                }
                build(a);
            });
            row.addView(draft);
            Button page = a.button(L(a, "🌐 Tím: návrh stránky",
                    "🌐 Team: page draft"), false);
            page.setTextSize(12);
            page.setOnClickListener(v -> TeamUi.start(a, L(a,
                    "Vytvor návrh stránky pre firmu " + firm
                            + ". Problém: " + o.optString("problem")
                            + " Uhol ponuky: " + angle
                            + " Výsledok má byť návrh stránky "
                            + "(HTML ak vieš) uložený vo Výsledkoch "
                            + "na používateľovo schválenie. Nič "
                            + "nepublikuj ani neposielaj.",
                    "Create a page draft for firm " + firm
                            + ". Problem: " + o.optString("problem")
                            + " Offer angle: " + angle
                            + " The result should be a page draft "
                            + "(HTML if you can) saved in Results "
                            + "for the user's approval. Publish and "
                            + "send nothing.")));
            row.addView(page);
            Button del = a.button("🗑", false);
            del.setTextSize(12);
            del.setOnClickListener(v -> a.confirm(
                    L(a, "Zmazať lead?", "Delete lead?"), firm,
                    () -> { deleteLead(a, id); build(a); }));
            row.addView(del);
            card.addView(row);
        }
        a.content.addView(card);
    }

    // ---------- Incident / Záchrana ----------
    static void buildIncident(MainActivity a, boolean en) {
        LinearLayout card = a.card(L(a, "🆘 ZÁCHRANA / INCIDENT",
                "🆘 RESCUE / INCIDENT"));
        card.addView(a.text(L(a,
                "Popíš, čo sa stalo. VISION určí závažnosť, dá "
                        + "kroky a tím navrhne opravu. Pri vysokej "
                        + "závažnosti zapne červený Threat režim.",
                "Describe what happened. VISION rates severity, "
                        + "gives steps and the team proposes a "
                        + "fix. High severity turns on the red "
                        + "Threat mode."),
                13, MainActivity.MUTED, false));
        EditText desc = a.input(L(a,
                "Čo sa stalo? (napr. nefunguje prihlásenie)",
                "What happened? (e.g. login broken)"));
        card.addView(desc);
        JSONArray incidents = a.store.jsonArray("incidents60");
        if (incidents.length() > 0) {
            JSONObject last = incidents.optJSONObject(0);
            if (last != null) {
                card.addView(a.text(L(a, "Posledný incident: ",
                        "Last incident: ")
                        + last.optString("desc") + " · "
                        + Video60.severityLabel(
                                last.optInt("sev"), en) + " · "
                        + when(last.optLong("time")),
                        13, MainActivity.MUTED, false));
            }
        }
        LinearLayout row = a.row();
        Button go = a.button(L(a, "🆘 Vyhodnotiť incident",
                "🆘 Assess incident"), true);
        go.setOnClickListener(v -> {
            String d = desc.getText().toString().trim();
            if (d.isEmpty()) {
                a.toast(L(a, "Najprv popíš incident.",
                        "Describe the incident first."));
                return;
            }
            int sev = Video60.incidentSeverity(Commands.fold(d));
            if (Video60.threatFromSeverity(sev)) setThreat(a, true);
            String report = L(a, "Incident: ", "Incident: ") + d
                    + "\n" + L(a, "Závažnosť: ", "Severity: ")
                    + Video60.severityLabel(sev, en) + "\n\n"
                    + Video60.incidentSteps(sev, en);
            JSONArray arr = a.store.jsonArray("incidents60");
            JSONObject o = new JSONObject();
            try {
                o.put("desc", d);
                o.put("sev", sev);
                o.put("time", System.currentTimeMillis());
            } catch (Exception ignored) {}
            JSONArray kept = new JSONArray();
            kept.put(o);
            for (int i = 0; i < arr.length() && kept.length() < 40;
                    i++) kept.put(arr.opt(i));
            a.store.putJsonArray("incidents60", kept);
            ResultsUi.save(a, Results.KIND_REPORT,
                    L(a, "Incident: ", "Incident: ")
                            + Video60.clip(d, 50),
                    report, "", "incident60");
            a.store.log(sev == Video60.SEV_HIGH ? "varovanie"
                    : "hotové", "Incident vyhodnotený: " + d);
            a.reply(report + L(a,
                    "\n\nUložené vo 🖼 Výsledky.",
                    "\n\nSaved in 🖼 Results."));
            build(a);
        });
        row.addView(go);
        Button teamFix = a.button(L(a, "🤖 Tím: návrh opravy",
                "🤖 Team: fix proposal"), false);
        teamFix.setOnClickListener(v -> {
            String d = desc.getText().toString().trim();
            if (d.isEmpty()) {
                a.toast(L(a, "Najprv popíš incident.",
                        "Describe the incident first."));
                return;
            }
            TeamUi.start(a, L(a,
                    "Incident/Záchrana: " + d + ". Navrhnite "
                            + "bezpečný postup opravy krok za "
                            + "krokom, čo overiť a čo nerobiť. "
                            + "Citlivé akcie len ako návrh na "
                            + "používateľovo schválenie, nič "
                            + "nevykonávajte.",
                    "Incident/Rescue: " + d + ". Propose a "
                            + "safe step-by-step fix, what to "
                            + "verify and what not to do. "
                            + "Sensitive actions only as a "
                            + "proposal for the user's approval, "
                            + "execute nothing."));
        });
        row.addView(teamFix);
        card.addView(row);
        a.content.addView(card);
    }

    // ---------- self-improvement ----------
    static void buildSelfImprove(MainActivity a, boolean en) {
        LinearLayout card = a.card(L(a,
                "🧬 SEBAZLEPŠOVANIE: CHYBA → PRAVIDLO → TEST",
                "🧬 SELF-IMPROVEMENT: ERROR → RULE → TEST"));
        card.addView(a.text(L(a,
                "Z každej chyby urobíme pravidlo, test a meranie "
                        + "pred/po. Tak sa VISION učí z vlastných "
                        + "zlyhaní, nie z hádania.",
                "Every error becomes a rule, a test and a "
                        + "before/after measurement. That is how "
                        + "VISION learns from its own failures."),
                13, MainActivity.MUTED, false));
        EditText err = a.input(L(a,
                "Aká chyba sa stala?", "What error happened?"));
        card.addView(err);
        Button add = a.button(L(a, "🧬 Vytvoriť pravidlo a test",
                "🧬 Create rule and test"), true);
        add.setOnClickListener(v -> {
            String e = err.getText().toString().trim();
            if (e.isEmpty()) {
                a.toast(L(a, "Najprv napíš chybu.",
                        "Write the error first."));
                return;
            }
            JSONArray arr = a.store.jsonArray("selfimprove60");
            JSONObject o = new JSONObject();
            try {
                o.put("id", System.currentTimeMillis());
                o.put("error", e);
                o.put("rule", Video60.ruleFromError(e, en));
                o.put("test", Video60.testFromRule(en));
                o.put("before", 1);
                o.put("after", 1);
                o.put("tested", false);
                o.put("time", System.currentTimeMillis());
            } catch (Exception ignored) {}
            JSONArray kept = new JSONArray();
            kept.put(o);
            for (int i = 0; i < arr.length() && kept.length() < 60;
                    i++) kept.put(arr.opt(i));
            a.store.putJsonArray("selfimprove60", kept);
            a.store.log("hotové",
                    "Sebazlepšovanie: nové pravidlo z chyby.");
            build(a);
        });
        card.addView(add);
        JSONArray arr = a.store.jsonArray("selfimprove60");
        for (int i = 0; i < Math.min(arr.length(), 8); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final long id = o.optLong("id");
            card.addView(a.text("• " + o.optString("error")
                    + "\n" + o.optString("rule") + "\n"
                    + o.optString("test") + "\n"
                    + L(a, "Meranie: ", "Measurement: ")
                    + Video60.measureVerdict(o.optInt("before", 1),
                            o.optInt("after", 1), en)
                    + (o.optBoolean("tested")
                            ? L(a, " · test prešiel ✅",
                                    " · test passed ✅")
                            : L(a, " · test čaká",
                                    " · test pending")),
                    13, MainActivity.TEXT, false));
            LinearLayout row = a.row();
            Button pass = a.button(L(a, "✅ Test prešiel",
                    "✅ Test passed"), false);
            pass.setTextSize(12);
            pass.setOnClickListener(v -> {
                updateSelf(a, id, true, 0);
                build(a);
            });
            row.addView(pass);
            Button fail = a.button(L(a, "🔴 Znova zlyhalo",
                    "🔴 Failed again"), false);
            fail.setTextSize(12);
            fail.setOnClickListener(v -> {
                updateSelf(a, id, false, 1);
                build(a);
            });
            row.addView(fail);
            card.addView(row);
        }
        a.content.addView(card);
    }

    static void updateSelf(MainActivity a, long id, boolean tested,
            int addAfter) {
        JSONArray arr = a.store.jsonArray("selfimprove60");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) {
                try {
                    if (tested) {
                        o.put("tested", true);
                        o.put("after", 0);
                    } else {
                        o.put("after", o.optInt("after", 1)
                                + addAfter);
                    }
                } catch (Exception ignored) {}
            }
        }
        a.store.putJsonArray("selfimprove60", arr);
    }

    // ---------- crypto guardian ----------
    static void buildCryptoGuardian(MainActivity a, boolean en) {
        LinearLayout card = a.card(L(a,
                "🛡 KRYPTO / FINANČNÝ STRÁŽCA",
                "🛡 CRYPTO / FINANCE GUARDIAN"));
        double threshold = a.store.getInt("crypto_threshold_pct", 5);
        card.addView(a.text(L(a,
                "Strážca len varuje s dôvodom, nikdy neobchoduje "
                        + "a nič nekupuje/predáva. Prah varovania: ",
                "The guardian only warns with a reason, never "
                        + "trades. Warning threshold: ")
                + String.format(Locale.ROOT, "%.0f %%", threshold)
                + " / 24 h.",
                13, MainActivity.MUTED, false));
        String last = a.store.get("crypto_guardian_last", "");
        if (!last.isEmpty()) {
            card.addView(a.text(last, 14, MainActivity.TEXT,
                    false));
        }
        LinearLayout row = a.row();
        Button checkBtn = a.button(L(a, "🛡 Skontrolovať teraz",
                "🛡 Check now"), true);
        checkBtn.setOnClickListener(v -> {
            a.toast(L(a, "Kontrolujem ceny…",
                    "Checking prices…"));
            new Thread(() -> {
                String report = cryptoReport(a, en);
                a.store.put("crypto_guardian_last", report);
                ResultsUi.save(a, Results.KIND_REPORT,
                        L(a, "Krypto strážca", "Crypto guardian"),
                        report, "", "crypto60");
                a.ui.post(() -> {
                    a.reply(report);
                    if ("video60".equals(a.currentScreen)) build(a);
                });
            }, "ultron-crypto60").start();
        });
        row.addView(checkBtn);
        Button thr = a.button(L(a, "Prah: ",
                "Threshold: ")
                + String.format(Locale.ROOT, "%.0f %%", threshold),
                false);
        thr.setOnClickListener(v -> {
            int cur = a.store.getInt("crypto_threshold_pct", 5);
            int next = cur >= 15 ? 3 : cur + 2;
            a.store.putInt("crypto_threshold_pct", next);
            build(a);
        });
        row.addView(thr);
        card.addView(row);
        a.content.addView(card);
    }

    /** Blocking CoinGecko check; warning with reason per coin. */
    static String cryptoReport(MainActivity a, boolean en) {
        double threshold = a.store.getInt("crypto_threshold_pct", 5);
        try {
            String ids = "bitcoin,ethereum,solana,cardano,"
                    + "dogecoin,ripple";
            URL url = new URL("https://api.coingecko.com/api/v3/"
                    + "simple/price?ids=" + ids
                    + "&vs_currencies=eur&include_24hr_change=true");
            HttpURLConnection c = (HttpURLConnection)
                    url.openConnection();
            c.setConnectTimeout(9000);
            c.setReadTimeout(9000);
            c.setRequestProperty("User-Agent", "VISION/6.0");
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONObject o = new JSONObject(sb.toString());
            String[][] names = {{"bitcoin", "BTC"},
                    {"ethereum", "ETH"}, {"solana", "SOL"},
                    {"cardano", "ADA"}, {"dogecoin", "DOGE"},
                    {"ripple", "XRP"}};
            StringBuilder out = new StringBuilder(en
                    ? "🛡 Crypto guardian (CoinGecko):\n"
                    : "🛡 Krypto strážca (CoinGecko):\n");
            int worst = Video60.WARN_NONE;
            for (String[] n : names) {
                JSONObject coin = o.optJSONObject(n[0]);
                if (coin == null) continue;
                double eur = coin.optDouble("eur");
                double ch = coin.optDouble("eur_24h_change");
                worst = Math.max(worst,
                        Video60.cryptoWarn(ch, threshold));
                out.append("• ").append(n[1]).append(": ")
                        .append(Tools.num(eur)).append(" € — ")
                        .append(Video60.cryptoReason(n[1], ch,
                                threshold, en)).append("\n");
            }
            if (worst == Video60.WARN_ALERT) {
                setThreat(a, true);
                out.append(en
                        ? "\n🔴 Big move: Threat mode on so you "
                                + "notice. No trade was made."
                        : "\n🔴 Veľký pohyb: Threat režim zapnutý, "
                                + "aby si si to všimol. Žiadny "
                                + "obchod sa neurobil.");
            }
            a.store.log(worst == Video60.WARN_NONE ? "hotové"
                    : "varovanie",
                    "Krypto strážca skontroloval ceny.");
            return out.toString().trim();
        } catch (Exception e) {
            return L(a, "Krypto strážca: ceny sa nepodarilo "
                    + "načítať (", "Crypto guardian: could not "
                    + "load prices (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    // ---------- checklist ----------
    static void buildChecklist(MainActivity a, boolean en) {
        LinearLayout card = a.card(L(a,
                "✅ CHECKLIST Z VIDEÍ — MÁME / ČIASTOČNE / CHÝBA",
                "✅ VIDEO CHECKLIST — HAVE / PARTIAL / MISSING"));
        card.addView(a.text(Video60.checklistText(en), 13,
                MainActivity.TEXT, false));
        LinearLayout row = a.row();
        Button missing = a.button(L(a, "❓ Čo chýba",
                "❓ What is missing"), false);
        missing.setOnClickListener(v -> a.showScreen("chyba"));
        row.addView(missing);
        Button save = a.button(L(a, "🖼 Uložiť do Výsledkov",
                "🖼 Save to Results"), false);
        save.setOnClickListener(v -> {
            ResultsUi.save(a, Results.KIND_REPORT,
                    L(a, "Checklist z videí 6.0",
                            "Video checklist 6.0"),
                    Video60.checklistText(en), "", "video60");
            a.toast(L(a, "Checklist uložený vo 🖼 Výsledky.",
                    "Checklist saved in 🖼 Results."));
        });
        row.addView(save);
        card.addView(row);
        a.content.addView(card);
    }

    // ---------- commands ----------
    public static boolean handleCommand(MainActivity a, String raw) {
        if (raw == null) return false;
        String f = Commands.fold(raw).trim();
        boolean en = en(a);
        if (f.contains("lead finder") || f.contains("najdi firmy")
                || f.contains("firmy s problemom")
                || f.equals("leady") || f.equals("leads")
                || f.contains("pipeline") || f.contains("predajna")
                || f.contains("zachrana") || f.contains("incident")
                || f.contains("sebazleps") || f.contains("threat")
                || f.contains("warning rezim")
                || f.contains("krypto strazca")
                || f.contains("crypto guardian")
                || f.contains("video 6") || f.equals("video60")) {
            a.showScreen("video60");
            a.reply(L(a,
                    "Video 6.0: Lead Finder, predajná pipeline so "
                            + "schválením, Záchrana/Incident, "
                            + "sebazlepšovanie, krypto strážca a "
                            + "Warning/Threat červený HUD. Nič sa "
                            + "neposiela ani neobchoduje samo.",
                    "Video 6.0: Lead Finder, sales pipeline with "
                            + "approval, Rescue/Incident, "
                            + "self-improvement, crypto guardian "
                            + "and Warning/Threat red HUD. Nothing "
                            + "is sent or traded automatically."));
            return true;
        }
        return false;
    }
}
