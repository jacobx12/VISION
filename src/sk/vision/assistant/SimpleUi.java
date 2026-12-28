package sk.vision.assistant;

import android.graphics.Color;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

/** 6.2 Jednoduché úlohy: big task buttons like in the
 *  videos. Používateľ taps one simple thing, agents split the
 *  work themselves (TeamUi), Používateľ only approves. Money
 *  part counts only expenses Používateľ entered - no bank
 *  access, nothing invented, nothing cancelled or sent
 *  by the app. New Store keys only; startup untouched. */
public final class SimpleUi {
    private SimpleUi() {}

    private static String mode = "home";

    static boolean en(MainActivity a) {
        return "en".equals(a.uiLang());
    }

    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    // ---------- expenses storage ----------
    static JSONArray expenses(MainActivity a) {
        return a.store.jsonArray("simple_exp62");
    }

    static void saveExpenses(MainActivity a, JSONArray arr) {
        a.store.putJsonArray("simple_exp62", arr);
    }

    static void addExpense(MainActivity a, String name,
            double amount, boolean monthly) {
        JSONArray arr = expenses(a);
        JSONObject o = new JSONObject();
        try {
            o.put("id", System.currentTimeMillis());
            o.put("name", name);
            o.put("amount", amount);
            o.put("monthly", monthly);
            o.put("cancelled", false);
        } catch (Exception ignored) {}
        JSONArray kept = new JSONArray();
        kept.put(o);
        for (int i = 0; i < arr.length() && kept.length() < 120; i++) {
            kept.put(arr.opt(i));
        }
        saveExpenses(a, kept);
    }

    static void updateExpense(MainActivity a, long id,
            String key, boolean value) {
        JSONArray arr = expenses(a);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) {
                try { o.put(key, value); } catch (Exception ignored) {}
            }
        }
        saveExpenses(a, arr);
    }

    static void deleteExpense(MainActivity a, long id) {
        JSONArray arr = expenses(a);
        JSONArray kept = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") != id) kept.put(o);
        }
        saveExpenses(a, kept);
    }

    static String[] names(JSONArray arr, boolean activeOnly) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (activeOnly && o.optBoolean("cancelled")) continue;
            out.add(o.optString("name"));
        }
        return out.toArray(new String[0]);
    }

    static double[] amounts(JSONArray arr, boolean activeOnly) {
        java.util.List<Double> out = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (activeOnly && o.optBoolean("cancelled")) continue;
            out.add(o.optDouble("amount"));
        }
        double[] r = new double[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    static boolean[] monthlyFlags(JSONArray arr,
            boolean activeOnly) {
        java.util.List<Boolean> out = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (activeOnly && o.optBoolean("cancelled")) continue;
            out.add(o.optBoolean("monthly"));
        }
        boolean[] r = new boolean[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    // ---------- big button ----------
    static void big(MainActivity a, LinearLayout parent,
            String label, String sub, boolean primary,
            Runnable onTap) {
        Button b = a.button(label, primary);
        b.setTextSize(17);
        b.setMinHeight(a.dp(58));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, a.dp(5), 0, a.dp(1));
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> onTap.run());
        parent.addView(b);
        if (sub != null && !sub.isEmpty()) {
            parent.addView(a.text(sub, 12,
                    MainActivity.MUTED, false));
        }
    }

    static void backRow(MainActivity a, LinearLayout parent) {
        Button back = a.button(L(a, "⬅ Všetky úlohy",
                "⬅ All tasks"), false);
        back.setOnClickListener(v -> { mode = "home"; build(a); });
        parent.addView(back);
    }

    // ---------- screen ----------
    public static void build(MainActivity a) {
        a.content.removeAllViews();
        if ("money".equals(mode)) { buildMoney(a, false); return; }
        if ("subs".equals(mode)) { buildMoney(a, true); return; }
        if ("page".equals(mode)) { buildPage(a); return; }
        if ("customers".equals(mode)) { buildCustomers(a); return; }
        if ("problem".equals(mode)) { buildProblem(a); return; }
        if ("night".equals(mode)) { buildNight(a); return; }
        mode = "home";

        LinearLayout head = a.card(L(a,
                "⚡ JEDNODUCHÉ ÚLOHY",
                "⚡ SIMPLE TASKS"));
        head.addView(a.text(L(a,
                "Ako vo videách: ťukneš jednu vec, agenti si "
                        + "prácu rozdelia sami a ty len "
                        + "schvaľuješ výsledok vo 🖼 Výsledky. "
                        + "Nič sa neposiela, neruší ani "
                        + "nepublikuje samo.",
                "Like in the videos: tap one thing, agents "
                        + "split the work themselves and you "
                        + "only approve the result in "
                        + "🖼 Results. Nothing is sent, "
                        + "cancelled or published by itself."),
                13, MainActivity.MUTED, false));
        a.content.addView(head);

        LinearLayout c = a.card(L(a, "ČO MÁM UROBIŤ?",
                "WHAT SHOULD I DO?"));
        big(a, c, L(a, "💶 Koľko som minul?",
                "💶 How much did I spend?"),
                L(a, "Spočíta výdavky, ktoré zadáš. Bez banky, "
                        + "nič vymyslené.",
                        "Counts expenses you enter. No bank, "
                        + "nothing invented."),
                true, () -> { mode = "money"; build(a); });
        big(a, c, L(a, "✂️ Zrušiť zbytočné predplatné",
                "✂️ Cancel wasteful subscriptions"),
                L(a, "Agenti nájdu zbytočné a spočítajú úsporu. "
                        + "Rušenie schvaľuješ ty.",
                        "Agents find waste and count savings. "
                        + "You approve cancelling."),
                false, () -> { mode = "subs"; build(a); });
        big(a, c, L(a, "🍕 Vytvor stránku",
                "🍕 Build a website"),
                L(a, "Prémiová stránka pre jedlo/firmu ako vo "
                        + "videu, návrh vo Výsledkoch.",
                        "Premium food/business page like in the "
                        + "video, draft in Results."),
                true, () -> { mode = "page"; build(a); });
        big(a, c, L(a, "🎯 Nájdi zákazníkov",
                "🎯 Find customers"),
                L(a, "Firmy s problémom, ponuka na schválenie, "
                        + "žiadne vymyslené kontakty.",
                        "Firms with a problem, offer for "
                        + "approval, no invented contacts."),
                false, () -> { mode = "customers"; build(a); });
        big(a, c, L(a, "📬 Dve správy",
                "📬 Two messages"),
                L(a, "Zlá správa, dobrá správa a rozhodnutia "
                        + "na teba.",
                        "Bad news, good news and decisions "
                        + "waiting for you."),
                true, () -> {
                    a.showScreen("chat");
                    a.runCommand("dve spravy", false);
                });
        big(a, c, L(a, "🆘 Mám problém",
                "🆘 I have a problem"),
                L(a, "Popíšeš problém, agenti pripravia plán "
                        + "záchrany krok za krokom.",
                        "Describe the problem, agents prepare "
                        + "a rescue plan step by step."),
                false, () -> { mode = "problem"; build(a); });
        big(a, c, L(a, "🌙 Pracuj, kým spím",
                "🌙 Work while I sleep"),
                L(a, "Zadáš úlohu na noc, ráno nájdeš návrh "
                        + "vo Výsledkoch a report.",
                        "Give a night task, find the draft in "
                        + "Results and a morning report."),
                false, () -> { mode = "night"; build(a); });
        big(a, c, L(a, "📞 Zavolaj mi s problémom",
                "📞 Call me with a problem"),
                L(a, "Full-screen upozornenie s hlasom, keď "
                        + "sa niečo dôležité deje.",
                        "Full-screen alert with voice when "
                        + "something important happens."),
                false, () -> a.showScreen("proaktivita"));
        a.content.addView(c);

        LinearLayout go = a.card(L(a, "VÝSLEDKY A SCHVÁLENIE",
                "RESULTS AND APPROVAL"));
        LinearLayout row = a.row();
        Button res = a.button(L(a, "🖼 Výsledky",
                "🖼 Results"), true);
        res.setOnClickListener(v -> a.showScreen("vysledky"));
        row.addView(res);
        Button team = a.button(L(a, "🤖 Nástenka agentov",
                "🤖 Agent board"), false);
        team.setOnClickListener(v -> a.showScreen("tim"));
        row.addView(team);
        go.addView(row);
        a.content.addView(go);
    }

    // ---------- money / subscriptions ----------
    static void buildMoney(MainActivity a, boolean subsOnly) {
        boolean en = en(a);
        LinearLayout head = a.card(subsOnly
                ? L(a, "✂️ ZBYTOČNÉ PREDPLATNÉ",
                      "✂️ WASTEFUL SUBSCRIPTIONS")
                : L(a, "💶 KOĽKO SOM MINUL?",
                      "💶 HOW MUCH DID I SPEND?"));
        backRow(a, head);
        JSONArray arr = expenses(a);
        head.addView(a.text(SimpleTasks.financeSummary(
                names(arr, true), amounts(arr, true),
                monthlyFlags(arr, true), en),
                15, MainActivity.TEXT, true));
        head.addView(a.text(L(a,
                "Úprimne: VISION nemá prístup do banky. "
                        + "Počíta len to, čo tu zadáš.",
                "Honestly: VISION has no bank access. It "
                        + "counts only what you enter here."),
                12, MainActivity.MUTED, false));
        a.content.addView(head);

        LinearLayout add = a.card(L(a, "PRIDAŤ VÝDAVOK",
                "ADD EXPENSE"));
        EditText nameIn = a.input(L(a,
                "Názov, napr. Netflix / nájom / nákup",
                "Name, e.g. Netflix / rent / shopping"));
        add.addView(nameIn);
        EditText amountIn = a.input(L(a, "Suma v €, napr. 12,99",
                "Amount in €, e.g. 12.99"));
        amountIn.setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType
                        .TYPE_NUMBER_FLAG_DECIMAL);
        add.addView(amountIn);
        CheckBox monthly = new CheckBox(a);
        monthly.setText(L(a, "Platím každý mesiac (predplatné)",
                "I pay every month (subscription)"));
        monthly.setTextColor(MainActivity.TEXT);
        monthly.setChecked(subsOnly);
        add.addView(monthly);
        Button addBtn = a.button(L(a, "➕ Pridať",
                "➕ Add"), true);
        addBtn.setOnClickListener(v -> {
            String name = nameIn.getText().toString().trim();
            double amount = SimpleTasks.parseAmount(
                    amountIn.getText().toString());
            if (name.isEmpty() || amount < 0) {
                a.toast(L(a, "Zadaj názov a sumu.",
                        "Enter a name and amount."));
                return;
            }
            addExpense(a, name, amount, monthly.isChecked());
            a.toast(L(a, "Pridané: " + name,
                    "Added: " + name));
            build(a);
        });
        add.addView(addBtn);
        a.content.addView(add);

        LinearLayout list = a.card(L(a, "MOJE VÝDAVKY",
                "MY EXPENSES"));
        boolean any = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (subsOnly && !o.optBoolean("monthly")) continue;
            any = true;
            final long id = o.optLong("id");
            final String name = o.optString("name");
            boolean cancelled = o.optBoolean("cancelled");
            String line = (cancelled ? "✅ " : "")
                    + name + " — "
                    + SimpleTasks.eur(o.optDouble("amount"))
                    + (o.optBoolean("monthly")
                            ? L(a, " / mesiac", " / month") : "")
                    + (cancelled
                            ? L(a, " (zrušené)", " (cancelled)")
                            : "");
            list.addView(a.text(line, 15,
                    cancelled ? MainActivity.MUTED
                            : MainActivity.TEXT, !cancelled));
            LinearLayout row = a.row();
            if (o.optBoolean("monthly") && !cancelled) {
                Button prep = a.button(L(a,
                        "🤖 Priprav zrušenie",
                        "🤖 Prepare cancelling"), false);
                prep.setOnClickListener(v -> TeamUi.start(a,
                        L(a, "Priprav jednoduchý návod, ako "
                                + "zrušiť predplatné " + name
                                + " (" + SimpleTasks.eur(
                                        o.optDouble("amount"))
                                + " mesačne). Kroky v poradí, "
                                + "na čo si dať pozor, koľko "
                                + "ročne ušetrím. Nič neruš "
                                + "sám, zrušenie schvaľuje a "
                                + "robí Používateľ.",
                                "Prepare simple steps to cancel "
                                + "the " + name + " subscription ("
                                + SimpleTasks.eur(
                                        o.optDouble("amount"))
                                + " monthly). Steps in order, "
                                + "what to watch, yearly saving. "
                                + "Cancel nothing yourself, "
                                + "Používateľ approves and does it.")));
                row.addView(prep);
                Button done = a.button(L(a, "✅ Zrušil som",
                        "✅ I cancelled it"), false);
                done.setOnClickListener(v -> {
                    updateExpense(a, id, "cancelled", true);
                    a.toast(L(a, "Označené ako zrušené: "
                            + name, "Marked cancelled: " + name));
                    build(a);
                });
                row.addView(done);
            }
            Button del = a.button(L(a, "🗑 Zmazať",
                    "🗑 Delete"), false);
            del.setOnClickListener(v -> a.confirm(
                    L(a, "Zmazať výdavok?", "Delete expense?"),
                    name, () -> { deleteExpense(a, id); build(a); }));
            row.addView(del);
            list.addView(row);
        }
        if (!any) {
            list.addView(a.text(L(a,
                    "Zatiaľ nič. Pridaj prvý výdavok hore.",
                    "Nothing yet. Add the first expense above."),
                    13, MainActivity.MUTED, false));
        }
        a.content.addView(list);

        LinearLayout agents = a.card(L(a, "AGENTI",
                "AGENTS"));
        big(a, agents, L(a, "🤖 Agenti: nájdite zbytočné",
                "🤖 Agents: find the waste"),
                L(a, "Rozdelia si prácu, výsledok a úsporu "
                        + "nájdeš vo Výsledkoch. Nič nerušia "
                        + "sami.",
                        "They split the work, result and "
                        + "savings land in Results. They "
                        + "cancel nothing themselves."),
                true, () -> {
                    JSONArray cur = expenses(a);
                    if (names(cur, true).length == 0) {
                        a.toast(L(a, "Najprv pridaj výdavky.",
                                "Add expenses first."));
                        return;
                    }
                    TeamUi.start(a, SimpleTasks.wasteTask(
                            names(cur, true), amounts(cur, true),
                            monthlyFlags(cur, true), en(a)));
                });
        a.content.addView(agents);
    }

    // ---------- page ----------
    static void buildPage(MainActivity a) {
        LinearLayout c = a.card(L(a, "🍕 VYTVOR STRÁNKU",
                "🍕 BUILD A WEBSITE"));
        backRow(a, c);
        c.addView(a.text(L(a,
                "Agenti postavia prémiový návrh ako vo videu. "
                        + "HTML náhľad stránky sa hneď uloží do "
                        + "Výsledkov a tím k nemu dorobí textový "
                        + "návrh. Ty len schváliš výsledok.",
                "Agents build a premium draft like in the "
                        + "video. An HTML page preview is saved "
                        + "to Results right away and the team adds "
                        + "a text proposal. You only approve."),
                13, MainActivity.MUTED, false));
        EditText firm = a.input(L(a,
                "Názov firmy, napr. Pizza Luna",
                "Business name, e.g. Pizza Luna"));
        c.addView(firm);
        EditText kind = a.input(L(a,
                "Čo to je? pizzeria / reštaurácia / kaderníctvo",
                "What is it? pizzeria / restaurant / salon"),
                L(a, "pizzeria / jedlo", "pizzeria / food"));
        c.addView(kind);
        big(a, c, L(a, "🤖 Agenti, postavte stránku",
                "🤖 Agents, build the page"), null, true,
                () -> {
                    String firmName = firm.getText().toString()
                            .trim();
                    String kindText = kind.getText().toString()
                            .trim();
                    // 6.5: real HTML preview first (SiteBuilder,
                    // offline, no key needed), team text second.
                    String pageName = firmName.isEmpty()
                            ? L(a, "Môj podnik", "My business")
                            : firmName;
                    String type = SimpleTasks.siteTypeFor(kindText);
                    String html = SiteBuilder.buildHtml(pageName,
                            type, "", "", "", "");
                    ResultsUi.save(a, Results.KIND_PAGE,
                            L(a, "Návrh stránky: ",
                                    "Page draft: ") + pageName,
                            L(a, "HTML náhľad stránky pre „"
                                            + pageName + "“ ("
                                            + type + ") z Vytvor "
                                            + "stránku. Je to návrh "
                                            + "uložený v telefóne, "
                                            + "nie publikovaný web. "
                                            + "Textový návrh tímu "
                                            + "pribudne do Výsledkov "
                                            + "tiež; chýbajúce údaje "
                                            + "treba doplniť, kontakty "
                                            + "nie sú vymyslené.",
                                    "HTML page preview for \""
                                            + pageName + "\" ("
                                            + type + ") from Build "
                                            + "a website. A draft "
                                            + "saved in the phone, "
                                            + "not a published site. "
                                            + "The team text proposal "
                                            + "lands in Results too; "
                                            + "missing data is to "
                                            + "fill in, contacts are "
                                            + "not invented."),
                            html, "jednoducha-stranka");
                    a.store.log("hotové",
                            "HTML náhľad stránky uložený: "
                                    + pageName);
                    a.toast(L(a, "🌐 HTML náhľad uložený vo "
                                    + "Výsledkoch, tím pracuje…",
                            "🌐 HTML preview saved in Results, "
                                    + "team working…"));
                    TeamUi.start(a, SimpleTasks.pageTask(
                            firmName, kindText, en(a)));
                });
        a.content.addView(c);
    }

    // ---------- customers ----------
    static void buildCustomers(MainActivity a) {
        LinearLayout c = a.card(L(a, "🎯 NÁJDI ZÁKAZNÍKOV",
                "🎯 FIND CUSTOMERS"));
        backRow(a, c);
        c.addView(a.text(L(a,
                "Agenti hľadajú firmy s viditeľným problémom. "
                        + "Kontakty si nevymýšľajú a nič "
                        + "neposielajú bez tvojho schválenia.",
                "Agents look for firms with a visible "
                        + "problem. They invent no contacts "
                        + "and send nothing without your "
                        + "approval."),
                13, MainActivity.MUTED, false));
        EditText city = a.input(L(a, "Mesto / okolie",
                "City / area"));
        c.addView(city);
        EditText kind = a.input(L(a, "Aké firmy?",
                "What firms?"),
                L(a, "pizzerie a reštaurácie",
                        "pizzerias and restaurants"));
        c.addView(kind);
        big(a, c, L(a, "🤖 Agenti, nájdite zákazníkov",
                "🤖 Agents, find customers"), null, true,
                () -> TeamUi.start(a, SimpleTasks.customersTask(
                        city.getText().toString(),
                        kind.getText().toString(), en(a))));
        Button pipe = a.button(L(a,
                "🎬 Lead Finder a pipeline",
                "🎬 Lead Finder and pipeline"), false);
        pipe.setOnClickListener(v -> a.showScreen("video60"));
        c.addView(pipe);
        a.content.addView(c);
    }

    // ---------- problem ----------
    static void buildProblem(MainActivity a) {
        LinearLayout c = a.card(L(a, "🆘 MÁM PROBLÉM",
                "🆘 I HAVE A PROBLEM"));
        backRow(a, c);
        EditText problem = a.input(L(a,
                "Čo sa stalo? Napíš jednou vetou.",
                "What happened? One sentence is enough."));
        c.addView(problem);
        big(a, c, L(a, "🤖 Agenti, zachráňte ma",
                "🤖 Agents, rescue me"),
                L(a, "Plán krok za krokom, nič nevratné bez "
                        + "tvojho schválenia.",
                        "Step-by-step plan, nothing "
                        + "irreversible without your approval."),
                true, () -> {
                    String p = problem.getText().toString().trim();
                    if (p.isEmpty()) {
                        a.toast(L(a, "Najprv popíš problém.",
                                "Describe the problem first."));
                        return;
                    }
                    TeamUi.start(a, SimpleTasks.rescueTask(
                            p, en(a)));
                });
        Button rescue = a.button(L(a, "🎬 Záchrana / Threat",
                "🎬 Rescue / Threat"), false);
        rescue.setOnClickListener(v -> a.showScreen("video60"));
        c.addView(rescue);
        a.content.addView(c);
    }

    // ---------- night ----------
    static void buildNight(MainActivity a) {
        LinearLayout c = a.card(L(a, "🌙 PRACUJ, KÝM SPÍM",
                "🌙 WORK WHILE I SLEEP"));
        backRow(a, c);
        c.addView(a.text(L(a,
                "Úprimne: telefón nesmie byť zabitý Xiaomi "
                        + "šetrením batérie. Úloha sa uloží a "
                        + "agenti ju môžu spustiť hneď, výsledok "
                        + "bude vo Výsledkoch a v rannom reporte.",
                "Honestly: Xiaomi battery saving must not "
                        + "kill the app. The task is saved and "
                        + "agents can start it now, the result "
                        + "lands in Results and the morning "
                        + "report."),
                13, MainActivity.MUTED, false));
        EditText task = a.input(L(a,
                "Čo majú agenti urobiť? Napr. návrh stránky "
                        + "pre pizzeriu a zoznam zákazníkov",
                "What should agents do? E.g. page draft "
                        + "for a pizzeria and customer list"));
        c.addView(task);
        big(a, c, L(a, "🤖 Spustiť agentov",
                "🤖 Start the agents"), null, true, () -> {
                    String t = task.getText().toString().trim();
                    if (t.isEmpty()) {
                        a.toast(L(a, "Najprv zadaj úlohu.",
                                "Enter a task first."));
                        return;
                    }
                    JSONArray q = a.store.jsonArray(
                            "simple_night62");
                    JSONObject o = new JSONObject();
                    try {
                        o.put("task", t);
                        o.put("time", System.currentTimeMillis());
                    } catch (Exception ignored) {}
                    JSONArray kept = new JSONArray();
                    kept.put(o);
                    for (int i = 0; i < q.length()
                            && kept.length() < 30; i++) {
                        kept.put(q.opt(i));
                    }
                    a.store.putJsonArray("simple_night62", kept);
                    TeamUi.start(a, SimpleTasks.nightTask(
                            t, en(a)));
                });
        JSONArray q = a.store.jsonArray("simple_night62");
        if (q.length() > 0) {
            c.addView(a.text(L(a, "Zadané nočné úlohy:",
                    "Night tasks given:"), 13,
                    MainActivity.MUTED, true));
            for (int i = 0; i < Math.min(q.length(), 5); i++) {
                JSONObject o = q.optJSONObject(i);
                if (o != null) {
                    c.addView(a.text("🌙 " + o.optString("task"),
                            13, MainActivity.TEXT, false));
                }
            }
        }
        a.content.addView(c);
    }

    // ---------- commands ----------
    public static boolean handleCommand(MainActivity a,
            String raw) {
        if (raw == null) return false;
        String f = Commands.fold(raw).trim();
        if (f.contains("jednoducha uloha")
                || f.contains("jednoduché úlohy")
                || f.contains("jednoduche ulohy")
                || f.equals("ulohy") || f.equals("tasks")
                || f.contains("simple tasks")) {
            mode = "home";
            a.showScreen("jednoduche");
            a.reply(L(a,
                    "Jednoduché úlohy: ťukni jednu vec, agenti "
                            + "si prácu rozdelia a ty len "
                            + "schvaľuješ.",
                    "Simple tasks: tap one thing, agents "
                            + "split the work and you only "
                            + "approve."));
            return true;
        }
        if (f.contains("kolko som minul")
                || f.contains("koľko som minul")
                || f.contains("how much did i spend")
                || f.contains("moje vydavky")
                || f.contains("moje výdavky")) {
            mode = "money";
            a.showScreen("jednoduche");
            JSONArray arr = expenses(a);
            a.reply(SimpleTasks.financeSummary(
                    names(arr, true), amounts(arr, true),
                    monthlyFlags(arr, true), en(a)));
            return true;
        }
        if (f.contains("zrusit predplatne")
                || f.contains("zrušiť predplatné")
                || f.contains("zbytocne predplatne")
                || f.contains("cancel subscription")) {
            mode = "subs";
            a.showScreen("jednoduche");
            a.reply(L(a,
                    "Zbytočné predplatné: agenti nájdu zbytočné "
                            + "a spočítajú úsporu, rušenie "
                            + "schvaľuješ ty.",
                    "Wasteful subscriptions: agents find the "
                            + "waste and count savings, you "
                            + "approve cancelling."));
            return true;
        }
        if (f.contains("najdi zakaznikov")
                || f.contains("nájdi zákazníkov")
                || f.contains("find customers")) {
            mode = "customers";
            a.showScreen("jednoduche");
            a.reply(L(a,
                    "Nájdi zákazníkov: zadaj mesto a aké firmy, "
                            + "agenti urobia zvyšok.",
                    "Find customers: enter city and firm "
                            + "type, agents do the rest."));
            return true;
        }
        if (f.contains("pracuj kym spim")
                || f.contains("pracuj, kým spím")
                || f.contains("work while i sleep")) {
            mode = "night";
            a.showScreen("jednoduche");
            a.reply(L(a,
                    "Pracuj, kým spím: zadaj úlohu a agenti ju "
                            + "urobia, ráno máš výsledok a "
                            + "report.",
                    "Work while I sleep: give a task and "
                            + "agents do it, morning brings "
                            + "result and report."));
            return true;
        }
        return false;
    }
}
