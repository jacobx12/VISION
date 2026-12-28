package sk.vision.assistant;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** 3.4 batch screen + commands. Every feature follows a Jarvis/
 *  Ultron pattern: Project Prometheus self-evolution (propose →
 *  sandbox → Používateľ approves/rejects → data-only plugin macro,
 *  sensitive steps confirm at run time, no generated code ever),
 *  predictive Chronos (usage patterns, fatigue, gaming/render
 *  overdrive, deadline risk — suggestions only), Hacker Appka /
 *  Stit / CS2 integration via intents + Pilot with honest limits,
 *  and Twilio paid-call preparation (secrets only in the app,
 *  encrypted; test + confirmed call with cost warning; without
 *  the user's own account it honestly does not work). */
public final class Batch34Ui {
    private Batch34Ui() {}

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    private static String result = "";

    private static void refresh(MainActivity a) {
        if ("batch34".equals(a.currentScreen)) a.showScreen("batch34");
    }

    private static Button btn(MainActivity a, LinearLayout parent,
                              String label, boolean primary,
                              View.OnClickListener click) {
        Button b = a.button(label, primary);
        b.setOnClickListener(click);
        parent.addView(b);
        return b;
    }

    // ================= session recording for Chronos =================

    public static void onAppStart(MainActivity a) {
        long now = System.currentTimeMillis();
        long start = a.store.getLong("chronos34_session_start", 0);
        if (start == 0 || now - start > 12L * 3600_000L) {
            a.store.putLong("chronos34_session_start", now);
        }
    }

    public static void onAppPause(MainActivity a) {
        long now = System.currentTimeMillis();
        long start = a.store.getLong("chronos34_session_start", 0);
        if (start <= 0) return;
        long mins = (now - start) / 60000L;
        if (mins >= 1) {
            a.store.put("chronos_sessions", Batch34.recordSession(
                    a.store.get("chronos_sessions", ""), start, mins,
                    a.store.mode()));
        }
        a.store.putLong("chronos34_session_start", 0);
    }

    static int currentSessionMin(MainActivity a) {
        long start = a.store.getLong("chronos34_session_start", 0);
        if (start == 0) {
            start = a.store.getLong("chronos_session_start", 0);
        }
        if (start == 0) return 0;
        return (int) Math.max(0,
                (System.currentTimeMillis() - start) / 60000L);
    }

    /** chronos_sessions (startMs|dur|mode) -> local hour lines. */
    static String localHourSessions(MainActivity a) {
        StringBuilder sb = new StringBuilder();
        for (String line : a.store.get("chronos_sessions", "")
                .split("\\n")) {
            String[] p = line.split("\\|", -1);
            if (p.length < 3) continue;
            try {
                long start = Long.parseLong(p[0].trim());
                Calendar c = Calendar.getInstance();
                c.setTimeInMillis(start);
                if (sb.length() > 0) sb.append('\n');
                sb.append(c.get(Calendar.HOUR_OF_DAY)).append('|')
                  .append(p[1].trim()).append('|').append(p[2].trim());
            } catch (Exception ignored) {}
        }
        return sb.toString();
    }

    /** Deadlines from reminders + phone calendar (next 7 days). */
    static String deadlinesCsv(MainActivity a) {
        StringBuilder sb = new StringBuilder();
        long now = System.currentTimeMillis();
        for (Store.Reminder r : a.store.reminders()) {
            if (r.triggerAt < now - 24L * 3600_000L) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(r.text.replace("|", "/").replace("\n", " "))
              .append('|').append(r.triggerAt);
        }
        if (a.checkSelfPermission(Manifest.permission.READ_CALENDAR)
                == PackageManager.PERMISSION_GRANTED) {
            try {
                long end = now + 7L * 24 * 3600_000L;
                Uri uri = android.provider.CalendarContract.Instances
                        .CONTENT_URI.buildUpon()
                        .appendPath(String.valueOf(now - 3600_000L))
                        .appendPath(String.valueOf(end)).build();
                try (android.database.Cursor cur = a.getContentResolver()
                        .query(uri, new String[]{
                                android.provider.CalendarContract
                                        .Instances.TITLE,
                                android.provider.CalendarContract
                                        .Instances.BEGIN},
                                null, null,
                                android.provider.CalendarContract
                                        .Instances.BEGIN + " ASC")) {
                    int n = 0;
                    while (cur != null && cur.moveToNext() && n < 20) {
                        String title = cur.getString(0);
                        long at = cur.getLong(1);
                        if (sb.length() > 0) sb.append('\n');
                        sb.append((title == null ? "(bez názvu)" : title)
                                        .replace("|", "/")
                                        .replace("\n", " "))
                          .append('|').append(at);
                        n++;
                    }
                }
            } catch (Exception ignored) {}
        }
        return sb.toString();
    }

    static int openTasks(MainActivity a) {
        int n = 0;
        for (Store.Project p : a.store.projects()) if (!p.done) n++;
        return n;
    }

    static List<Batch34.Suggestion> chronosSuggestions(MainActivity a) {
        float bf = a.batteryFraction();
        return Batch34.chronosPredict(localHourSessions(a),
                System.currentTimeMillis(), currentSessionMin(a),
                a.store.mode(), Calendar.getInstance()
                        .get(Calendar.HOUR_OF_DAY),
                bf < 0 ? -1 : Math.round(bf * 100), a.isCharging(),
                deadlinesCsv(a), openTasks(a), en(a));
    }

    // ================= Prometheus =================

    static List<Batch34.Proposal> proposals(MainActivity a) {
        return Batch34.prometheusProposals(
                a.store.get("learn_log", ""),
                a.store.get("pilot_apps", ""),
                a.store.get("custom_routines", "[]"),
                a.store.get("macros", "[]"),
                a.store.get("prometheus_rejected", ""),
                "", en(a));
    }

    static void approve(MainActivity a, Batch34.Proposal p) {
        Batch34.Sandbox box = Batch34.sandbox(p, en(a));
        if (!box.pass) {
            a.reply(box.describe(en(a)));
            return;
        }
        a.confirm(L(a, "Schváliť nový nástroj?", "Approve new tool?"),
                p.describe(en(a)) + "\n\n" + box.describe(en(a))
                        + L(a, "\n\nUloží sa ako dátové makro (plugin"
                                + " balíček bez kódu). Citlivé kroky"
                                + " budú pri spustení pýtať potvrdenie.",
                              "\n\nSaved as a data macro (plugin"
                                + " package, no code). Sensitive steps"
                                + " will ask for confirmation at run"
                                + " time."),
                () -> {
                    try {
                        JSONObject m = new JSONObject();
                        m.put("name", p.name);
                        JSONArray steps = new JSONArray();
                        for (String s : p.steps) steps.put(s);
                        m.put("steps", steps);
                        m.put("source", "prometheus");
                        JSONArray macros = a.store.jsonArray("macros");
                        macros.put(m);
                        a.store.putJsonArray("macros", macros);
                        // existing plugin-package format, kept for
                        // sharing/export via Power plugin card
                        a.store.put("prometheus_last_package",
                                Batch34.pluginPackageJson(p));
                        a.store.log("hotové", "Prometheus nástroj"
                                + " schválený: " + p.name);
                        try {
                            BatchUi.logActivity(a, "Prometheus",
                                    p.name, "hotové");
                        } catch (Exception ignored) {}
                        a.reply(L(a, "Schválené a uložené ako makro „",
                                  "Approved and saved as macro „")
                                + p.name + L(a, "“. Spustíš ho nižšie"
                                        + " alebo príkazom „protokol "
                                        + p.name + "“.",
                                        "“. Run it below or with"
                                        + " „protocol " + p.name + "“."));
                    } catch (Exception e) {
                        a.reply(L(a, "Uloženie zlyhalo: ",
                                  "Save failed: ")
                                + e.getClass().getSimpleName());
                    }
                    refresh(a);
                });
    }

    static void reject(MainActivity a, Batch34.Proposal p) {
        String cur = a.store.get("prometheus_rejected", "");
        a.store.put("prometheus_rejected",
                cur.isEmpty() ? p.id : cur + "," + p.id);
        a.store.log("neoverené", "Prometheus návrh zamietnutý: "
                + p.name);
        a.toast(L(a, "Zamietnuté — tento návrh už neponúknem.",
                  "Rejected — I will not offer this again."));
        refresh(a);
    }

    /** Run an approved macro step by step; sensitive steps confirm
     *  one by one, pilot steps go through the Pilot plan dialog. */
    static void runSteps(MainActivity a, String name,
                         List<String> steps, int index) {
        if (index >= steps.size()) {
            a.reply(L(a, "Protokol „", "Protocol „") + name
                    + L(a, "“ hotový.", "“ done."));
            a.store.log("hotové", "Protokol: " + name);
            return;
        }
        String step = steps.get(index);
        if (!Batch34.isAllowedStep(step)) {
            a.reply(L(a, "Krok nie je na allowliste, zastavujem: ",
                      "Step is not allowlisted, stopping: ") + step);
            a.store.log("zlyhalo", "Prometheus krok blokovaný: " + step);
            return;
        }
        Runnable proceed = () -> {
            String f = Batch34.fold(step).trim();
            if (f.startsWith("pilot plan:")) {
                String spec = step.substring(step.indexOf(':') + 1)
                        .trim();
                AppControl.Plan plan = AppControl.parsePlan(name, spec);
                AppControlRunner.propose(a, plan, en(a), true);
                // Pilot runs in its own confirmed flow; do not chain
                // further steps behind it blindly.
                if (index + 1 < steps.size()) {
                    a.reply(L(a, "Pilot krok beží s potvrdením;"
                                    + " zvyšné kroky nespúšťam naslepo"
                                    + " za ním.",
                              "Pilot step runs with confirmation;"
                                    + " I will not chain the rest"
                                    + " blindly behind it."));
                }
                return;
            }
            if (f.startsWith("otvor sk.vision.")
                    || f.startsWith("open sk.vision.")) {
                String pkg = step.trim().split("\\s+")[1];
                if (!a.launchPackage(pkg, pkg)) {
                    a.reply(L(a, "Appka nie je nainštalovaná: ",
                              "App is not installed: ") + pkg);
                }
            } else {
                a.runCommand(step, false);
            }
            a.ui.postDelayed(() -> runSteps(a, name, steps, index + 1),
                    900);
        };
        if (Batch34.isSensitiveStep(step)) {
            a.confirm(L(a, "Citlivý krok protokolu?",
                        "Sensitive protocol step?"),
                    name + "\n" + (index + 1) + ". " + step
                            + L(a, "\nSpustiť tento krok?",
                                  "\nRun this step?"),
                    proceed);
        } else {
            proceed.run();
        }
    }

    // ================= Hacker / Stit / CS2 =================

    static boolean installed(MainActivity a, String pkg) {
        try {
            a.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean vpnActive(MainActivity a) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    a.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities cap =
                        cm.getNetworkCapabilities(n);
                if (cap != null && cap.hasTransport(
                        NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    static String lastStitNotification(MainActivity a) {
        JSONArray arr = a.store.jsonArray("notif_recent");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String pkg = o.optString("pkg");
            if (Batch34.HACKER_PKG.equals(pkg)
                    || Batch34.STIT_PKG.equals(pkg)) {
                String t = o.optString("title");
                String x = o.optString("text");
                return (t + (x.isEmpty() ? "" : ": " + x)).trim();
            }
        }
        return "";
    }

    static String stitStatus(MainActivity a) {
        return Batch34.stitStatusText(
                installed(a, Batch34.HACKER_PKG),
                installed(a, Batch34.STIT_PKG), vpnActive(a),
                lastStitNotification(a), en(a));
    }

    /** Open a Hacker Appka module via launch intent + module extra.
     *  Honest: if Hacker Appka ignores the extra, it just opens;
     *  the Pilot button clicks the module label with confirmation. */
    static void openHackerModule(MainActivity a, String[] mod) {
        Intent i = a.getPackageManager()
                .getLaunchIntentForPackage(Batch34.HACKER_PKG);
        if (i == null) {
            a.reply(L(a, "Hacker Appka (sk.vision.hackerappka) nie je"
                            + " nainštalovaná, modul „" + mod[1]
                            + "“ neviem otvoriť.",
                      "Hacker Appka (sk.vision.hackerappka) is not"
                            + " installed, I cannot open module „"
                            + mod[1] + "“."));
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra("module", mod[0]);
        i.putExtra("screen", mod[0]);
        i.putExtra("extra_module", mod[0]);
        try {
            a.startActivity(i);
            a.reply(L(a, "Otváram Hacker Appku, modul „" + mod[1]
                            + "“. Ak sa modul sám neotvorí, Hacker"
                            + " Appka extra ignoruje — použi Pilot"
                            + " tlačidlo, klikne na „" + mod[2]
                            + "“ s tvojím potvrdením.",
                      "Opening Hacker Appka, module „" + mod[1]
                            + "“. If the module does not open by"
                            + " itself, Hacker Appka ignores the extra"
                            + " — use the Pilot button, it clicks „"
                            + mod[2] + "“ with your confirmation."));
            a.store.log("hotové", "Hacker modul otvorený: " + mod[0]);
        } catch (Exception e) {
            a.reply(L(a, "Otvorenie zlyhalo: ", "Open failed: ")
                    + e.getClass().getSimpleName());
        }
    }

    static void pilotHackerModule(MainActivity a, String[] mod) {
        AppControl.Plan plan = new AppControl.Plan(
                "Hacker Appka: " + mod[1])
                .add(AppControl.StepType.OPEN_APP, "hacker appka")
                .add(AppControl.StepType.WAIT, "2")
                .add(AppControl.StepType.CLICK, mod[2])
                .add(AppControl.StepType.READ, "");
        AppControlRunner.propose(a, plan, en(a), true);
    }

    // ================= screen =================

    public static void build(MainActivity a) {
        boolean en = en(a);
        LinearLayout head = a.card(L(a,
                "⚡ BATCH 3.4 · PODĽA JARVIS VZORU",
                "⚡ BATCH 3.4 · JARVIS PATTERN"));
        head.addView(a.text(L(a,
                "Každá vec má vzor: Project Prometheus self-evolution"
                + " bezpečne (návrh → sandbox → tvoje schválenie →"
                + " dátové makro, žiadny generovaný kód), prediktívny"
                + " Chronos (vzorce, únava, gaming/render overdrive,"
                + " riziko termínov — len návrhy), Hacker Appka/Štít/"
                + "CS2 cez intenty a platený hovor cez Twilio"
                + " (príprava; bez tvojho účtu úprimne nefunguje).",
                "Every feature has a pattern: Project Prometheus"
                + " self-evolution safely (proposal → sandbox → your"
                + " approval → data macro, no generated code),"
                + " predictive Chronos (patterns, fatigue,"
                + " gaming/render overdrive, deadline risk —"
                + " suggestions only), Hacker Appka/Štít/CS2 via"
                + " intents and a paid Twilio call (preparation;"
                + " without your account it honestly does not work)."),
                13, MainActivity.MUTED, false));
        LinearLayout hr = a.row();
        Button b33 = a.button(L(a, "Batch 3.3", "Batch 3.3"), false);
        b33.setOnClickListener(v -> a.showScreen("batch33"));
        a.addDockBtn(hr, b33, 1f);
        Button b32 = a.button(L(a, "Batch 3.2", "Batch 3.2"), false);
        b32.setOnClickListener(v -> a.showScreen("batch"));
        a.addDockBtn(hr, b32, 1f);
        head.addView(hr);
        if (!result.isEmpty()) {
            head.addView(a.text(result, 13, MainActivity.TEXT, false));
        }
        a.content.addView(head);

        buildPrometheus(a, en);
        buildChronos(a, en);
        buildHacker(a, en);
        buildTwilio(a, en);

        LinearLayout check = a.card(L(a,
                "JARVIS CHECKLIST · MÁME / ČIASTOČNE / CHÝBA",
                "JARVIS CHECKLIST · HAVE / PARTIAL / MISSING"));
        check.addView(a.text(Batch34.jarvisChecklist(en), 13,
                MainActivity.TEXT, false));
        a.content.addView(check);
    }

    private static void buildPrometheus(MainActivity a, boolean en) {
        LinearLayout c = a.card(L(a,
                "🧬 PROJECT PROMETHEUS · SELF-EVOLUTION BEZPEČNE",
                "🧬 PROJECT PROMETHEUS · SAFE SELF-EVOLUTION"));
        c.addView(a.text(L(a,
                "Z opakovaných úloh (learn_log, pilot_apps, rutiny)"
                + " navrhnem nový nástroj/makro. Sandbox simuluje"
                + " kroky a validuje allowlist, citlivé kroky sú"
                + " označené. Schválené sa uloží ako plugin balíček"
                + " (existujúci formát, len dáta). Žiadny generovaný"
                + " kód sa nikdy nespúšťa.",
                "From repeated tasks (learn_log, pilot_apps, routines)"
                + " I propose a new tool/macro. The sandbox simulates"
                + " steps and validates the allowlist, sensitive steps"
                + " are flagged. Approved tools are stored as a plugin"
                + " package (existing format, data only). No generated"
                + " code ever runs."),
                13, MainActivity.MUTED, false));
        List<Batch34.Proposal> props = proposals(a);
        if (props.isEmpty()) {
            c.addView(a.text(L(a,
                    "Zatiaľ žiadny návrh — opakovaná úloha (3× úspech,"
                    + " dvojica 2×, app úloha 3×) sa tu objaví sama.",
                    "No proposal yet — a repeated task (3× success,"
                    + " pair 2×, app task 3×) will appear here."),
                    13, MainActivity.TEXT, false));
        }
        for (Batch34.Proposal p : props) {
            c.addView(a.text(p.describe(en), 13,
                    MainActivity.TEXT, true));
            c.addView(a.text(Batch34.sandbox(p, en).describe(en), 12,
                    MainActivity.MUTED, false));
            LinearLayout r = a.row();
            Button ok = a.button(L(a, "✓ Schváliť", "✓ Approve"), true);
            ok.setOnClickListener(v -> approve(a, p));
            a.addDockBtn(r, ok, 1f);
            Button no = a.button(L(a, "✕ Zamietnuť", "✕ Reject"),
                    false);
            no.setOnClickListener(v -> reject(a, p));
            a.addDockBtn(r, no, 1f);
            c.addView(r);
        }
        // approved Prometheus macros, runnable with sensitive confirms
        JSONArray macros = a.store.jsonArray("macros");
        boolean any = false;
        for (int i = 0; i < macros.length(); i++) {
            JSONObject m = macros.optJSONObject(i);
            if (m == null || !"prometheus".equals(
                    m.optString("source"))) continue;
            if (!any) {
                c.addView(a.text(L(a, "Schválené Prometheus nástroje:",
                        "Approved Prometheus tools:"), 13,
                        MainActivity.TEXT, true));
                any = true;
            }
            final String name = m.optString("name");
            JSONArray stepsArr = m.optJSONArray("steps");
            final List<String> steps = new ArrayList<String>();
            if (stepsArr != null) {
                for (int j = 0; j < stepsArr.length(); j++) {
                    steps.add(stepsArr.optString(j));
                }
            }
            LinearLayout r = a.row();
            r.addView(a.text("▶ " + name, 13, MainActivity.TEXT, false),
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Button run = a.button(L(a, "Spustiť", "Run"), true);
            run.setOnClickListener(v -> runSteps(a, name, steps, 0));
            r.addView(run);
            c.addView(r);
        }
        a.content.addView(c);
    }

    private static void buildChronos(MainActivity a, boolean en) {
        LinearLayout c = a.card(L(a, "⏳ PREDIKTÍVNY CHRONOS",
                "⏳ PREDICTIVE CHRONOS"));
        List<Batch34.Suggestion> sugg = chronosSuggestions(a);
        c.addView(a.text(Batch34.chronosSummary(localHourSessions(a),
                sugg, en), 13, MainActivity.TEXT, false));
        c.addView(a.text(L(a,
                "Relácia teraz: " + currentSessionMin(a) + " min,"
                + " režim " + a.store.mode() + ", batéria "
                + a.batteryText() + ". Návrhy nič nespustia samé —"
                + " akcia beží až po tvojom ťuknutí.",
                "Session now: " + currentSessionMin(a) + " min, mode "
                + a.store.mode() + ", battery " + a.batteryText()
                + ". Suggestions run nothing by themselves — an"
                + " action runs only after your tap."),
                12, MainActivity.MUTED, false));
        for (Batch34.Suggestion s : sugg) {
            if (s.action.isEmpty()) continue;
            Button b = a.button(s.title, false);
            b.setTextSize(12);
            final String action = s.action;
            b.setOnClickListener(v -> chronosAction(a, action));
            c.addView(b);
        }
        a.content.addView(c);
    }

    static void chronosAction(MainActivity a, String action) {
        boolean en = en(a);
        switch (action) {
            case "break_reminder": {
                Store.Reminder r = a.store.addReminder(
                        en ? "Chronos: break, water, window"
                           : "Chronos: prestávka, voda, okno",
                        System.currentTimeMillis() + 25L * 60000L,
                        true);
                Alarms.scheduleReminder(a, r);
                a.reply(L(a, "Prestávku ti pripomeniem o 25 minút."
                                + " Teraz voda a pohľad z okna.",
                          "I will remind you about a break in 25"
                                + " minutes. Water and window now."));
                break;
            }
            case "brightness_low":
                a.store.putInt("app_brightness", 45);
                a.applyAppBrightness();
                a.reply(L(a, "Jas appky znížený na 45 % (Chronos"
                                + " overdrive návrh, tvojim ťuknutím).",
                          "App brightness lowered to 45% (Chronos"
                                + " overdrive suggestion, by your tap)."));
                break;
            case "dnd": {
                NotificationManager nm = (NotificationManager)
                        a.getSystemService(
                                Context.NOTIFICATION_SERVICE);
                if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                    nm.setInterruptionFilter(NotificationManager
                            .INTERRUPTION_FILTER_PRIORITY);
                    a.reply(L(a, "Nerušiť (prioritné) zapnuté pre"
                                    + " gaming. Vypneš ho v rýchlych"
                                    + " nastaveniach.",
                              "Do Not Disturb (priority) on for"
                                    + " gaming. Turn it off in quick"
                                    + " settings."));
                } else {
                    a.reply(L(a, "Nerušiť neviem zapnúť bez povolenia"
                                    + " „Prístup k Nerušiť“. Otváram"
                                    + " nastavenia, povoľ ho tam.",
                              "I cannot enable DND without the"
                                    + " notification-policy permission."
                                    + " Opening settings, allow it there."));
                    try {
                        a.startActivity(new Intent(Settings
                                .ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                    } catch (Exception ignored) {}
                }
                break;
            }
            case "chill":
                Power.applyScene(a, "chill");
                break;
            case "plan_deadline":
                a.showScreen("rutiny");
                a.reply(L(a, "Otvoril som Rutiny — termíny a úlohy sú"
                                + " tam, poradie si určíš ty. Chronos"
                                + " len predpovedal riziko.",
                          "Opened Routines — deadlines and tasks are"
                                + " there, you set the order. Chronos"
                                + " only predicted the risk."));
                break;
            default:
                a.toast(L(a, "Len návrh, žiadna akcia.",
                          "Suggestion only, no action."));
        }
        refresh(a);
    }

    private static void buildHacker(MainActivity a, boolean en) {
        LinearLayout c = a.card(L(a,
                "🦾 HACKER APPKA · ŠTÍT · CS2",
                "🦾 HACKER APPKA · ŠTÍT · CS2"));
        c.addView(a.text(stitStatus(a), 13, MainActivity.TEXT, false));
        c.addView(a.text(Batch34.cs2Text(
                installed(a, Batch34.CS2_PKG),
                installed(a, Batch34.HACKER_PKG), en), 13,
                MainActivity.MUTED, false));
        c.addView(a.text(L(a, "Moduly Hacker Appky (intent + extra):",
                "Hacker Appka modules (intent + extra):"), 13,
                MainActivity.TEXT, true));
        for (int i = 0; i < Batch34.HACKER_MODULES.length; i += 4) {
            LinearLayout r = a.row();
            for (int j = i; j < Math.min(i + 4,
                    Batch34.HACKER_MODULES.length); j++) {
                final String[] mod = Batch34.HACKER_MODULES[j];
                Button b = a.button(mod[1], false);
                b.setTextSize(11);
                b.setOnClickListener(v -> openHackerModule(a, mod));
                a.addDockBtn(r, b, 1f);
            }
            c.addView(r);
        }
        LinearLayout r2 = a.row();
        Button pilot = a.button(L(a, "Pilot: kliknúť modul",
                "Pilot: click module"), false);
        pilot.setTextSize(12);
        pilot.setOnClickListener(v -> {
            String[] labels = new String[Batch34.HACKER_MODULES.length];
            for (int i = 0; i < labels.length; i++) {
                labels[i] = Batch34.HACKER_MODULES[i][1];
            }
            new AlertDialog.Builder(a)
                    .setTitle(L(a, "Pilot otvorí Hacker Appku a klikne"
                                    + " (s potvrdením)",
                                  "Pilot opens Hacker Appka and clicks"
                                    + " (with confirmation)"))
                    .setItems(labels, (d, which) -> pilotHackerModule(a,
                            Batch34.HACKER_MODULES[which]))
                    .show();
        });
        a.addDockBtn(r2, pilot, 1f);
        Button cs2 = a.button(L(a, "CS2 cena…", "CS2 price…"), false);
        cs2.setTextSize(12);
        cs2.setOnClickListener(v -> {
            EditText in = a.input(L(a, "Názov itemu, napr. AK-47"
                    + " Redline", "Item name, e.g. AK-47 Redline"));
            new AlertDialog.Builder(a)
                    .setTitle(L(a, "Cena CS2 itemu (Steam Market)",
                                  "CS2 item price (Steam Market)"))
                    .setView(in)
                    .setPositiveButton(L(a, "Zistiť", "Check"),
                            (d, w) -> a.runCommand("cena cs2 "
                                    + in.getText().toString(), false))
                    .setNegativeButton(L(a, "Zrušiť", "Cancel"), null)
                    .show();
        });
        a.addDockBtn(r2, cs2, 1f);
        Button pumps = a.button(L(a, "CS2 pumpy", "CS2 pumps"), false);
        pumps.setTextSize(12);
        pumps.setOnClickListener(v -> {
            String[] mod = Batch34.hackerModule("cs2");
            if (installed(a, Batch34.CS2_PKG)) {
                a.launchPackage(Batch34.CS2_PKG, "CS2 Skin Tracker");
            } else if (mod != null) {
                openHackerModule(a, mod);
            }
            a.reply(Batch34.cs2Text(installed(a, Batch34.CS2_PKG),
                    installed(a, Batch34.HACKER_PKG), en));
        });
        a.addDockBtn(r2, pumps, 1f);
        c.addView(r2);
        c.addView(a.text(L(a, "Tvoje appky (sk.vision.*):",
                "Your apps (sk.vision.*):"), 13, MainActivity.TEXT,
                true));
        for (int i = 0; i < Batch34.OWN_APPS.length; i += 3) {
            LinearLayout r = a.row();
            for (int j = i; j < Math.min(i + 3,
                    Batch34.OWN_APPS.length); j++) {
                final String[] app = Batch34.OWN_APPS[j];
                boolean here = installed(a, app[1]);
                Button b = a.button(app[0] + (here ? "" : " ✕"), false);
                b.setTextSize(11);
                b.setOnClickListener(v -> {
                    if (!a.launchPackage(app[1], app[0])) {
                        a.reply(L(a, app[0] + " (" + app[1]
                                        + ") nie je nainštalovaná.",
                                  app[0] + " (" + app[1]
                                        + ") is not installed."));
                    }
                });
                a.addDockBtn(r, b, 1f);
            }
            c.addView(r);
        }
        a.content.addView(c);
    }

    private static EditText secretInput(MainActivity a, String hint,
                                        boolean present) {
        EditText e = a.input(hint + (present
                ? L(a, " (uložené, prázdne = nemeniť)",
                      " (saved, empty = keep)")
                : ""));
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private static void buildTwilio(MainActivity a, boolean en) {
        LinearLayout c = a.card(L(a,
                "☎ PLATENÝ HOVOR · TWILIO (PRÍPRAVA)",
                "☎ PAID CALL · TWILIO (PREPARATION)"));
        boolean hasSid = a.store.contains(Batch34.TWILIO_SID_KEY);
        boolean hasToken = a.store.contains(Batch34.TWILIO_TOKEN_KEY);
        boolean hasFrom = a.store.contains(Batch34.TWILIO_FROM_KEY);
        c.addView(a.text(Batch34.twilioConfigStatus(hasSid, hasToken,
                hasFrom, en), 13, MainActivity.TEXT, false));
        c.addView(a.text(L(a,
                "Account SID, Auth token aj Twilio číslo zadávaš len"
                + " tu v appke, šifrované (AndroidKeyStore), mimo"
                + " exportu. Nikdy do chatu. Bez tvojho účtu/čísla"
                + " hovor nefunguje a nič sa neodosiela samo.",
                "Account SID, Auth token and Twilio number are entered"
                + " only here in the app, encrypted (AndroidKeyStore),"
                + " excluded from exports. Never in chat. Without your"
                + " account/number the call does not work and nothing"
                + " sends itself."),
                12, MainActivity.MUTED, false));
        EditText sid = secretInput(a, "Account SID (AC…)", hasSid);
        EditText token = secretInput(a, "Auth Token", hasToken);
        EditText from = secretInput(a,
                L(a, "Twilio číslo (+421…)", "Twilio number (+421…)"),
                hasFrom);
        from.setInputType(InputType.TYPE_CLASS_PHONE);
        c.addView(sid);
        c.addView(token);
        c.addView(from);
        LinearLayout r = a.row();
        Button save = a.button(L(a, "Uložiť šifrované",
                "Save encrypted"), true);
        save.setOnClickListener(v -> {
            boolean ok = true;
            String s = sid.getText().toString().trim();
            String t = token.getText().toString().trim();
            String f = from.getText().toString().trim();
            if (!s.isEmpty()) {
                if (!Batch34.validTwilioSid(s)) {
                    a.toast(L(a, "SID vyzerá zle (AC + 32 hex).",
                              "SID looks wrong (AC + 32 hex)."));
                    return;
                }
                ok &= Net.saveSecret(a, Batch34.TWILIO_SID_KEY, s);
            }
            if (!t.isEmpty()) {
                ok &= Net.saveSecret(a, Batch34.TWILIO_TOKEN_KEY, t);
            }
            if (!f.isEmpty()) {
                String norm = Batch34.normalizePhone(f);
                if (!Batch34.validE164(norm)) {
                    a.toast(L(a, "Číslo musí byť E.164 (+421…).",
                              "Number must be E.164 (+421…)."));
                    return;
                }
                ok &= Net.saveSecret(a, Batch34.TWILIO_FROM_KEY, norm);
            }
            a.toast(ok ? L(a, "Uložené šifrované v appke.",
                           "Saved encrypted in the app.")
                       : L(a, "Uloženie zlyhalo.", "Save failed."));
            refresh(a);
        });
        a.addDockBtn(r, save, 1f);
        Button test = a.button(L(a, "Test pripojenia",
                "Test connection"), false);
        test.setOnClickListener(v -> runAsync(a, "Twilio test",
                () -> Batch34Net.testConnection(a, en)));
        a.addDockBtn(r, test, 1f);
        Button clear = a.button(L(a, "Zmazať", "Clear"), false);
        clear.setOnClickListener(v -> a.confirm(
                L(a, "Zmazať Twilio údaje?", "Delete Twilio data?"),
                L(a, "SID, token aj číslo sa z appky odstránia.",
                  "SID, token and number will be removed."),
                () -> {
                    Net.clearSecret(a, Batch34.TWILIO_SID_KEY);
                    Net.clearSecret(a, Batch34.TWILIO_TOKEN_KEY);
                    Net.clearSecret(a, Batch34.TWILIO_FROM_KEY);
                    refresh(a);
                }));
        a.addDockBtn(r, clear, 1f);
        c.addView(r);

        EditText to = a.input(L(a, "Komu volať (+421… alebo 09…)",
                "Call to (+421… or 09…)"));
        to.setInputType(InputType.TYPE_CLASS_PHONE);
        EditText msg = a.input(L(a, "Text, ktorý hovor prečíta",
                "Message the call will speak"));
        c.addView(to);
        c.addView(msg);
        Button propose = a.button(L(a, "Navrhnúť platený hovor…",
                "Propose paid call…"), true);
        propose.setOnClickListener(v -> proposeCall(a,
                to.getText().toString(), msg.getText().toString()));
        c.addView(propose);
        a.content.addView(c);
    }

    static void proposeCall(MainActivity a, String to, String message) {
        boolean en = en(a);
        if (!Batch34Net.configured(a)) {
            a.reply(Batch34.twilioConfigStatus(
                    a.store.contains(Batch34.TWILIO_SID_KEY),
                    a.store.contains(Batch34.TWILIO_TOKEN_KEY),
                    a.store.contains(Batch34.TWILIO_FROM_KEY), en));
            a.showScreen("batch34");
            return;
        }
        String dest = Batch34.normalizePhone(to);
        if (!Batch34.validE164(dest)) {
            a.reply(L(a, "Cieľ nie je platné číslo (+421… alebo 09…)."
                            + " Nič sa neodoslalo.",
                      "Destination is not a valid number (+421… or"
                            + " 09…). Nothing was sent."));
            return;
        }
        if (message == null || message.trim().isEmpty()) {
            a.reply(L(a, "Chýba text hovoru. Nič sa neodoslalo.",
                      "Call message is missing. Nothing was sent."));
            return;
        }
        a.confirm(L(a, "Platený hovor cez Twilio?",
                    "Paid call via Twilio?"),
                Batch34.twilioCostWarning(dest, en)
                        + "\n\n" + L(a, "Text: ", "Message: ")
                        + message.trim(),
                () -> runAsync(a, "Twilio call",
                        () -> Batch34Net.placeCall(a, dest,
                                message.trim(), en)));
    }

    private static void runAsync(MainActivity a, String label,
                                 java.util.concurrent.Callable<String> job) {
        result = L(a, "Pracujem…", "Working…");
        refresh(a);
        new Thread(() -> {
            String out;
            try {
                out = job.call();
            } catch (Exception e) {
                out = L(a, "Zlyhalo: ", "Failed: ")
                        + e.getClass().getSimpleName();
            }
            final String text = out == null ? "" : out;
            a.ui.post(() -> {
                result = text;
                try {
                    BatchUi.logActivity(a, label,
                            ConnectorCore.truncate(text, 120),
                            "hotové");
                } catch (Exception ignored) {}
                a.reply(text);
                refresh(a);
            });
        }).start();
    }

    // ================= commands =================

    public static boolean handleCommand(MainActivity a, String raw) {
        if (raw == null) return false;
        String action = Batch34.parseCommand(raw);
        if (action == null) return false;
        boolean en = en(a);
        switch (action) {
            case "batch34":
                a.showScreen("batch34");
                a.reply(L(a, "Batch 3.4: Prometheus, prediktívny"
                                + " Chronos, Hacker/Štít/CS2 a Twilio.",
                          "Batch 3.4: Prometheus, predictive Chronos,"
                                + " Hacker/Štít/CS2 and Twilio."));
                return true;
            case "prometheus": {
                List<Batch34.Proposal> props = proposals(a);
                a.showScreen("batch34");
                if (props.isEmpty()) {
                    a.reply(L(a, "Prometheus: zatiaľ žiadny návrh z"
                                    + " opakovaných úloh. Používaj"
                                    + " VISION a návrh sa objaví.",
                              "Prometheus: no proposal from repeated"
                                    + " tasks yet. Keep using VISION"
                                    + " and one will appear."));
                } else {
                    StringBuilder sb = new StringBuilder(L(a,
                            "Prometheus návrhy (schváľ v Batch 3.4):\n",
                            "Prometheus proposals (approve in"
                                    + " Batch 3.4):\n"));
                    for (Batch34.Proposal p : props) {
                        sb.append("• ").append(p.name).append(" (")
                          .append(p.count).append("×)\n");
                    }
                    a.reply(sb.toString().trim());
                }
                return true;
            }
            case "chronos34":
                a.reply(Batch34.chronosSummary(localHourSessions(a),
                        chronosSuggestions(a), en));
                return true;
            case "hacker":
                a.showScreen("batch34");
                a.reply(L(a, "Hacker Appka moduly a tvoje appky sú v"
                                + " Batch 3.4, sekcia Hacker/Štít/CS2.",
                          "Hacker Appka modules and your apps are in"
                                + " Batch 3.4, Hacker/Štít/CS2 section."));
                return true;
            case "stit_status":
                a.reply(stitStatus(a));
                return true;
            case "cs2_pumps": {
                a.reply(Batch34.cs2Text(
                        installed(a, Batch34.CS2_PKG),
                        installed(a, Batch34.HACKER_PKG), en));
                if (installed(a, Batch34.CS2_PKG)) {
                    a.launchPackage(Batch34.CS2_PKG,
                            "CS2 Skin Tracker");
                } else {
                    String[] mod = Batch34.hackerModule("cs2");
                    if (mod != null
                            && installed(a, Batch34.HACKER_PKG)) {
                        openHackerModule(a, mod);
                    }
                }
                return true;
            }
            case "twilio":
                a.showScreen("batch34");
                a.reply(Batch34.twilioConfigStatus(
                        a.store.contains(Batch34.TWILIO_SID_KEY),
                        a.store.contains(Batch34.TWILIO_TOKEN_KEY),
                        a.store.contains(Batch34.TWILIO_FROM_KEY), en));
                return true;
            case "checklist34":
                a.reply(Batch34.jarvisChecklist(en));
                return true;
            default:
                return false;
        }
    }
}
