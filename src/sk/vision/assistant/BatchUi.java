package sk.vision.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.CalendarContract;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.Inflater;

/** 3.2 batch screen + commands: permission modes/trust, master
 *  checklist, agent activity, shopping + named timers, document
 *  Q&A, calendar conflicts, per-person memory, Wake-on-LAN, TV
 *  attempt, Notion/Todoist, Deep-Vocal, Sentry Face ID, game mode,
 *  night maintenance, JarvisBench, GitHub radar and sensor rules.
 *  Pure logic lives in Batch, network in BatchNet; this class is
 *  only UI glue over MainActivity helpers. Secrets are entered only
 *  here in the app and stored encrypted via Net.saveSecret — never
 *  shown, logged or exported. */
public final class BatchUi {
    private BatchUi() {}

    public static final int REQ_DOC_IMPORT = 7101;
    private static final int REQ_CALENDAR = 7102;
    private static final String VERSION = AppVersion.NAME;
    private static final int DOC_MAX_CHARS = 200_000;

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    // transient screen state (survives showScreen rebuilds)
    private static long expandedTask = -1;
    private static String docAnswerText = "";
    private static String notionResult = "";
    private static String todoistResult = "";
    private static String radarResult = "";
    private static String benchResult = "";
    private static String tvResult = "";
    private static boolean appStartDone = false;
    private static final Object ACTIVITY_LOCK = new Object();

    private static void refresh(MainActivity a) {
        if ("batch".equals(a.currentScreen)) a.showScreen("batch");
    }

    private static Switch switchRow(MainActivity a, LinearLayout parent,
                                    String label, String key, boolean def) {
        Switch sw = new Switch(a);
        sw.setText(label);
        sw.setTextColor(MainActivity.TEXT);
        sw.setChecked(a.store.getBool(key, def));
        sw.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool(key, checked);
            a.toast(label + ": " + (checked
                    ? L(a, "zapnuté", "on") : L(a, "vypnuté", "off")));
        });
        parent.addView(sw);
        return sw;
    }

    private static Button btn(MainActivity a, LinearLayout parent,
                              String label, boolean primary,
                              View.OnClickListener click) {
        Button b = a.button(label, primary);
        b.setOnClickListener(click);
        parent.addView(b);
        return b;
    }

    // ---------------- tasks / activity storage ----------------

    static List<Batch.Task> loadTasks(MainActivity a) {
        try {
            List<Batch.Task> tasks = Batch.decodeTasks(
                    a.store.get("batch_tasks", ""));
            return tasks == null ? new ArrayList<Batch.Task>() : tasks;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    static void saveTasks(MainActivity a, List<Batch.Task> tasks) {
        try {
            a.store.put("batch_tasks", Batch.encodeTasks(tasks));
        } catch (Exception ignored) {}
    }

    /** Agent Activity log: newest first, capped at 100 records.
     *  Callers must never pass secrets in title/detail. */
    public static void logActivity(MainActivity a, String title,
                                   String detail, String verdict) {
        synchronized (ACTIVITY_LOCK) {
            try {
                List<String[]> records = Batch.decodeActivity(
                        a.store.get("batch_activity", ""));
                if (records == null) records = new ArrayList<>();
                String time = new SimpleDateFormat("dd.MM. HH:mm",
                        Locale.forLanguageTag("sk")).format(new Date());
                records.add(0, new String[]{time,
                        title == null ? "" : title,
                        detail == null ? "" : detail,
                        verdict == null ? "" : verdict});
                while (records.size() > 100) {
                    records.remove(records.size() - 1);
                }
                a.store.put("batch_activity",
                        Batch.encodeActivity(records));
            } catch (Exception ignored) {}
        }
    }

    private static List<String[]> loadActivity(MainActivity a) {
        try {
            List<String[]> records = Batch.decodeActivity(
                    a.store.get("batch_activity", ""));
            return records == null ? new ArrayList<String[]>() : records;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static boolean isNightNow() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h >= 22 || h < 7;
    }

    // ================= screen =================

    public static void build(MainActivity a) {
        buildPermissions(a);
        buildTasks(a);
        buildActivity(a);
        buildShoppingTimers(a);
        buildDocs(a);
        buildCalendar(a);
        buildPersons(a);
        buildWol(a);
        buildTv(a);
        buildNotionTodoist(a);
        buildVoiceSafety(a);
        buildBench(a);
        buildRadar(a);
        buildSensors(a);
    }

    // ---------------- permission modes + trust ----------------

    private static void buildPermissions(MainActivity a) {
        LinearLayout card = a.card(L(a, "OPRÁVNENIA · REŽIM A DÔVERA",
                "PERMISSIONS · MODE AND TRUST"));
        card.addView(a.text(L(a,
                "Auto = bežné akcie bez pýtania, citlivé stále potvrdíš. "
                + "Manual = pýtam sa častejšie. Plan = len návrh plánu, "
                + "nič sa nevykoná. Stupeň dôvery 0–3 posúva hranicu, "
                + "čo ešte prejde bez potvrdenia.",
                "Auto = routine actions without asking, sensitive ones "
                + "still confirm. Manual = I ask more often. Plan = "
                + "plan only, nothing executes. Trust level 0–3 moves "
                + "the line for what passes without confirmation."),
                13, MainActivity.MUTED, false));
        String mode = a.store.get("perm_mode", Batch.MODE_MANUAL);
        LinearLayout row = a.row();
        String[][] modes = {
                {Batch.MODE_AUTO, "🤖 Auto"},
                {Batch.MODE_MANUAL, L(a, "✋ Manual", "✋ Manual")},
                {Batch.MODE_PLAN, L(a, "🗺 Plan", "🗺 Plan")},
        };
        for (String[] m : modes) {
            Button b = a.button(m[1], m[0].equals(mode));
            b.setOnClickListener(v -> setMode(a, m[0], true));
            a.addDockBtn(row, b, 1f);
        }
        card.addView(row);
        int trust = a.store.getInt("trust_level", 1);
        card.addView(a.text(L(a, "Stupeň dôvery", "Trust level"),
                13, MainActivity.MUTED, true));
        LinearLayout trow = a.row();
        String[] trustLabels = {
                L(a, "0 · opatrný", "0 · careful"),
                L(a, "1 · bežný", "1 · normal"),
                L(a, "2 · vysoký", "2 · high"),
                L(a, "3 · plný", "3 · full"),
        };
        for (int i = 0; i < 4; i++) {
            final int level = i;
            Button b = a.button(trustLabels[i], level == trust);
            b.setTextSize(12);
            b.setOnClickListener(v -> {
                a.store.putInt("trust_level", level);
                logActivity(a, L(a, "Dôvera", "Trust"),
                        trustLabels[level], "hotové");
                refresh(a);
            });
            a.addDockBtn(trow, b, 1f);
        }
        card.addView(trow);
        card.addView(a.text(permPreview(a, mode, trust), 12,
                MainActivity.MUTED, false));
        a.content.addView(card);
    }

    private static String permPreview(MainActivity a, String mode,
                                      int trust) {
        String[] kinds = {"read", "write", "send", "delete", "pay"};
        StringBuilder sb = new StringBuilder(L(a,
                "S týmto nastavením potvrdenie potrebuje: ",
                "With this setting confirmation is needed for: "));
        boolean any = false;
        for (String kind : kinds) {
            if (Batch.needsConfirm(mode, kind, trust)) {
                if (any) sb.append(", ");
                sb.append(kind);
                any = true;
            }
        }
        if (!any) sb.append(L(a, "nič (pozor)", "nothing (careful)"));
        if (Batch.planOnly(mode)) {
            sb.append(L(a, " · Plan režim: len návrhy, nič sa nevykoná.",
                    " · Plan mode: proposals only, nothing executes."));
        }
        return sb.toString();
    }

    private static void setMode(MainActivity a, String mode,
                                boolean redraw) {
        a.store.put("perm_mode", mode);
        logActivity(a, L(a, "Režim oprávnení", "Permission mode"),
                mode, "hotové");
        a.toast(L(a, "Režim: ", "Mode: ") + mode);
        if (redraw) refresh(a);
    }

    // ---------------- master checklist ----------------

    private static String statusIcon(String status) {
        if ("done".equals(status)) return "✓";
        if ("failed".equals(status)) return "✕";
        if ("running".equals(status)) return "▶";
        return "○";
    }

    private static String statusLabel(MainActivity a, String status) {
        if ("done".equals(status)) return L(a, "hotové", "done");
        if ("failed".equals(status)) return L(a, "zlyhalo", "failed");
        if ("running".equals(status)) return L(a, "beží", "running");
        if ("waiting".equals(status)) {
            return L(a, "čaká (pozastavená)", "waiting (paused)");
        }
        return L(a, "čaká", "pending");
    }

    private static void buildTasks(MainActivity a) {
        LinearLayout card = a.card(L(a, "MASTER CHECKLIST ÚLOH",
                "MASTER TASK CHECKLIST"));
        List<Batch.Task> tasks = loadTasks(a);
        card.addView(a.text(Batch.taskSummary(tasks, en(a)), 13,
                MainActivity.TEXT, true));
        EditText input = a.input(L(a, "Nová úloha…", "New task…"));
        card.addView(input);
        LinearLayout row = a.row();
        btn(a, row, L(a, "➕ Pridať úlohu", "➕ Add task"), true, v -> {
            String title = input.getText().toString().trim();
            if (title.isEmpty()) {
                a.toast(L(a, "Napíš názov úlohy.", "Type a task title."));
                return;
            }
            List<Batch.Task> list = loadTasks(a);
            list.add(new Batch.Task(System.currentTimeMillis(), title,
                    "pending", "", System.currentTimeMillis(), 2, false));
            saveTasks(a, list);
            logActivity(a, L(a, "Úloha pridaná", "Task added"), title,
                    "hotové");
            refresh(a);
        });
        btn(a, row, L(a, "▶ Ďalšia úloha", "▶ Next task"), false,
                v -> startNextTask(a, true));
        card.addView(row);

        List<Batch.Task> sorted = Batch.sortQueue(tasks);
        if (sorted == null) sorted = tasks;
        if (sorted.isEmpty()) {
            card.addView(a.text(L(a,
                    "Zatiaľ žiadne úlohy. Pridaj prvú hore — nočné "
                    + "úlohy sa zaradia do nočnej fronty.",
                    "No tasks yet. Add the first one above — night "
                    + "tasks join the night queue."),
                    13, MainActivity.MUTED, false));
        }
        SimpleDateFormat df = new SimpleDateFormat("dd.MM. HH:mm",
                Locale.forLanguageTag("sk"));
        for (Batch.Task t : sorted) {
            final long id = t.id;
            LinearLayout line = a.row();
            TextView title = a.text(statusIcon(t.status) + " " + t.title
                    + (t.night ? " 🌙" : "")
                    + "  · P" + t.priority + " · "
                    + statusLabel(a, t.status), 14,
                    "done".equals(t.status)
                            ? MainActivity.MUTED : MainActivity.TEXT,
                    "running".equals(t.status));
            title.setPadding(0, a.dp(6), 0, a.dp(6));
            title.setOnClickListener(v -> {
                expandedTask = expandedTask == id ? -1 : id;
                refresh(a);
            });
            line.addView(title, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(line);
            if (expandedTask == id) {
                if (t.detail != null && !t.detail.trim().isEmpty()) {
                    card.addView(a.text(t.detail, 13,
                            MainActivity.MUTED, false));
                }
                card.addView(a.text(L(a, "Vytvorená ", "Created ")
                        + df.format(new Date(t.created)), 12,
                        MainActivity.MUTED, false));
                EditText detail = a.input(
                        L(a, "Detail / poznámka…", "Detail / note…"),
                        t.detail == null ? "" : t.detail);
                card.addView(detail);
                LinearLayout r1 = a.row();
                btn(a, r1, L(a, "💾 Detail", "💾 Detail"), false, v -> {
                    updateTask(a, id, task -> task.detail =
                            detail.getText().toString().trim());
                    refresh(a);
                });
                btn(a, r1, "P" + t.priority + " →", false, v -> {
                    updateTask(a, id, task -> task.priority =
                            task.priority >= 3 ? 0 : task.priority + 1);
                    refresh(a);
                });
                btn(a, r1, t.night
                        ? L(a, "🌙 Nočná ✓", "🌙 Night ✓")
                        : L(a, "🌙 Nočná", "🌙 Night"), t.night, v -> {
                    updateTask(a, id, task -> task.night = !task.night);
                    refresh(a);
                });
                card.addView(r1);
                LinearLayout r2 = a.row();
                btn(a, r2, L(a, "▶ Beží", "▶ Running"), false, v -> {
                    updateTask(a, id, task -> task.status = "running");
                    logActivity(a, L(a, "Úloha beží", "Task running"),
                            t.title, "beží");
                    refresh(a);
                });
                btn(a, r2, L(a, "✓ Hotovo", "✓ Done"), true, v -> {
                    updateTask(a, id, task -> task.status = "done");
                    logActivity(a, L(a, "Úloha hotová", "Task done"),
                            t.title, "hotové");
                    refresh(a);
                });
                btn(a, r2, L(a, "✕ Zlyhalo", "✕ Failed"), false, v -> {
                    updateTask(a, id, task -> task.status = "failed");
                    logActivity(a, L(a, "Úloha zlyhala", "Task failed"),
                            t.title, "zlyhalo");
                    refresh(a);
                });
                btn(a, r2, L(a, "🗑 Zmazať", "🗑 Delete"), false, v ->
                        a.confirm(L(a, "Zmazať úlohu?", "Delete task?"),
                                t.title, () -> {
                                    List<Batch.Task> list = loadTasks(a);
                                    for (int i = list.size() - 1; i >= 0;
                                         i--) {
                                        if (list.get(i).id == id) {
                                            list.remove(i);
                                        }
                                    }
                                    saveTasks(a, list);
                                    expandedTask = -1;
                                    refresh(a);
                                }));
                card.addView(r2);
            }
        }
        a.content.addView(card);
    }

    private interface TaskEdit { void apply(Batch.Task t); }

    private static void updateTask(MainActivity a, long id,
                                   TaskEdit edit) {
        List<Batch.Task> list = loadTasks(a);
        for (Batch.Task t : list) if (t.id == id) edit.apply(t);
        saveTasks(a, list);
    }

    /** Mark the next pending task (night queue respected) running. */
    private static String startNextTask(MainActivity a, boolean redraw) {
        List<Batch.Task> tasks = loadTasks(a);
        Batch.Task next = Batch.nextPending(tasks, isNightNow());
        if (next == null) {
            // Tasks parked as "waiting" after a restart rejoin the
            // queue when Používateľ explicitly continues.
            boolean promoted = false;
            for (Batch.Task t : tasks) {
                if ("waiting".equals(t.status)
                        && (!isNightNow() || t.night)) {
                    t.status = "pending";
                    promoted = true;
                }
            }
            if (promoted) {
                saveTasks(a, tasks);
                next = Batch.nextPending(tasks, isNightNow());
            }
        }
        if (next == null) {
            String msg = L(a, "Žiadna čakajúca úloha vo fronte.",
                    "No waiting task in the queue.");
            a.reply(msg);
            return msg;
        }
        next.status = "running";
        saveTasks(a, tasks);
        logActivity(a, L(a, "Úloha beží", "Task running"), next.title,
                "beží");
        String msg = L(a, "▶ Beží úloha: ", "▶ Running task: ")
                + next.title;
        a.reply(msg);
        if (redraw) refresh(a);
        return msg;
    }

    // ---------------- agent activity ----------------

    private static void buildActivity(MainActivity a) {
        LinearLayout card = a.card("AGENT ACTIVITY");
        List<String[]> records = loadActivity(a);
        if (records.isEmpty()) {
            card.addView(a.text(L(a,
                    "Zatiaľ žiadna aktivita. Záznamy vznikajú pri "
                    + "úlohách, režimoch, bench/radar a údržbe — bez "
                    + "tajomstiev.",
                    "No activity yet. Records appear for tasks, modes, "
                    + "bench/radar and maintenance — no secrets."),
                    13, MainActivity.MUTED, false));
        } else {
            StringBuilder sb = new StringBuilder();
            int shown = Math.min(records.size(), 20);
            for (int i = 0; i < shown; i++) {
                String[] r = records.get(i);
                sb.append(r.length > 0 ? r[0] : "").append("  [")
                        .append(r.length > 3 ? r[3] : "").append("]  ")
                        .append(r.length > 1 ? r[1] : "");
                if (r.length > 2 && !r[2].isEmpty()) {
                    sb.append(" — ").append(r[2]);
                }
                sb.append('\n');
            }
            card.addView(a.text(sb.toString().trim(), 12,
                    MainActivity.TEXT, false));
            LinearLayout row = a.row();
            btn(a, row, L(a, "📋 Kopírovať", "📋 Copy"), false, v -> {
                Ext.copyText(a, "VISION activity", sb.toString());
                a.toast(L(a, "Skopírované.", "Copied."));
            });
            btn(a, row, L(a, "🗑 Vyčistiť", "🗑 Clear"), false, v ->
                    a.confirm(L(a, "Vyčistiť Agent Activity?",
                            "Clear Agent Activity?"), "", () -> {
                        a.store.put("batch_activity", "");
                        refresh(a);
                    }));
            card.addView(row);
        }
        a.content.addView(card);
    }

    // ---------------- shopping + named timers ----------------

    private static List<String> loadShopping(MainActivity a) {
        List<String> out = new ArrayList<>();
        JSONArray arr = a.store.jsonArray("shopping_list");
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static void saveShopping(MainActivity a, List<String> items) {
        JSONArray arr = new JSONArray();
        for (String s : items) arr.put(s);
        a.store.putJsonArray("shopping_list", arr);
    }

    private static String addShopping(MainActivity a, String item) {
        List<String> items = loadShopping(a);
        for (String s : items) {
            if (Commands.fold(s.replace("✓ ", ""))
                    .equals(Commands.fold(item))) {
                return L(a, "„" + item + "“ už na nákupnom zozname je.",
                        "„" + item + "“ is already on the shopping list.");
            }
        }
        items.add(item);
        saveShopping(a, items);
        logActivity(a, L(a, "Nákupný zoznam", "Shopping list"),
                "+ " + item, "hotové");
        return L(a, "🛒 Pridané na nákupný zoznam: " + item
                + " (spolu " + items.size() + ").",
                "🛒 Added to the shopping list: " + item
                + " (" + items.size() + " total).");
    }

    private static String shoppingText(MainActivity a) {
        List<String> items = loadShopping(a);
        if (items.isEmpty()) {
            return L(a, "🛒 Nákupný zoznam je prázdny. Povedz napr. "
                    + "„pridaj mlieko na nákupný zoznam“.",
                    "🛒 The shopping list is empty. Say e.g. "
                    + "„add milk to the shopping list“.");
        }
        StringBuilder sb = new StringBuilder(L(a,
                "🛒 Nákupný zoznam:\n", "🛒 Shopping list:\n"));
        for (String s : items) {
            sb.append(s.startsWith("✓ ") ? "☑ " : "☐ ")
                    .append(s.replace("✓ ", "")).append('\n');
        }
        return sb.toString().trim();
    }

    private static String createNamedTimer(MainActivity a, String name,
                                           long seconds) {
        if (seconds <= 0) {
            return L(a, "Timer potrebuje kladný čas.",
                    "A timer needs a positive duration.");
        }
        long at = System.currentTimeMillis() + seconds * 1000L;
        String label = "⏲ " + name;
        Store.Reminder r = a.store.addReminder(label, at, true);
        Alarms.scheduleReminder(a, r);
        logActivity(a, L(a, "Timer", "Timer"),
                name + " · " + seconds + " s", "hotové");
        String when = new SimpleDateFormat("HH:mm:ss",
                Locale.forLanguageTag("sk")).format(new Date(at));
        return L(a, "⏲ Timer „" + name + "“ beží, zazvoní o " + when
                + " (" + seconds + " s).",
                "⏲ Timer „" + name + "“ is running, rings at " + when
                + " (" + seconds + " s).");
    }

    private static void buildShoppingTimers(MainActivity a) {
        LinearLayout card = a.card(L(a, "NÁKUPNÝ ZOZNAM A TIMERY",
                "SHOPPING LIST AND TIMERS"));
        List<String> items = loadShopping(a);
        if (items.isEmpty()) {
            card.addView(a.text(L(a, "Zoznam je prázdny.",
                    "The list is empty."), 13, MainActivity.MUTED, false));
        }
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            String item = items.get(i);
            boolean done = item.startsWith("✓ ");
            LinearLayout line = a.row();
            TextView t = a.text((done ? "☑ " : "☐ ")
                    + item.replace("✓ ", ""), 14,
                    done ? MainActivity.MUTED : MainActivity.TEXT, false);
            t.setPadding(0, a.dp(5), 0, a.dp(5));
            t.setOnClickListener(v -> {
                List<String> list = loadShopping(a);
                if (idx < list.size()) {
                    String s = list.get(idx);
                    list.set(idx, s.startsWith("✓ ")
                            ? s.substring(2) : "✓ " + s);
                    saveShopping(a, list);
                }
                refresh(a);
            });
            line.addView(t, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button del = a.button("✕", false);
            del.setOnClickListener(v -> {
                List<String> list = loadShopping(a);
                if (idx < list.size()) list.remove(idx);
                saveShopping(a, list);
                refresh(a);
            });
            line.addView(del);
            card.addView(line);
        }
        EditText shopIn = a.input(L(a, "Pridať položku…", "Add item…"));
        card.addView(shopIn);
        LinearLayout row = a.row();
        btn(a, row, L(a, "➕ Pridať", "➕ Add"), true, v -> {
            String item = shopIn.getText().toString().trim();
            if (!item.isEmpty()) {
                a.toast(addShopping(a, item));
                refresh(a);
            }
        });
        btn(a, row, L(a, "🧹 Zmazať odškrtnuté", "🧹 Clear checked"),
                false, v -> {
                    List<String> list = loadShopping(a);
                    for (int i = list.size() - 1; i >= 0; i--) {
                        if (list.get(i).startsWith("✓ ")) list.remove(i);
                    }
                    saveShopping(a, list);
                    refresh(a);
                });
        card.addView(row);

        card.addView(a.text(L(a, "Pomenované timery",
                "Named timers"), 13, MainActivity.MUTED, true));
        long now = System.currentTimeMillis();
        SimpleDateFormat df = new SimpleDateFormat("HH:mm:ss",
                Locale.forLanguageTag("sk"));
        boolean anyTimer = false;
        for (Store.Reminder r : a.store.reminders()) {
            if (!r.timer || r.triggerAt <= now) continue;
            anyTimer = true;
            final long id = r.id;
            LinearLayout line = a.row();
            TextView t = a.text(r.text + " · "
                    + df.format(new Date(r.triggerAt)), 14,
                    MainActivity.TEXT, false);
            line.addView(t, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button del = a.button("✕", false);
            del.setOnClickListener(v -> {
                a.store.removeReminder(id);
                Alarms.cancelReminder(a, id);
                refresh(a);
            });
            line.addView(del);
            card.addView(line);
        }
        if (!anyTimer) {
            card.addView(a.text(L(a, "Žiadny bežiaci timer.",
                    "No running timer."), 13, MainActivity.MUTED, false));
        }
        EditText timerIn = a.input(L(a,
                "napr. timer pizza 10 minút", "e.g. timer pizza 10 minutes"));
        card.addView(timerIn);
        btn(a, card, L(a, "⏲ Spustiť timer", "⏲ Start timer"), false,
                v -> {
                    String[] parsed = Batch.parseNamedTimer(
                            timerIn.getText().toString());
                    if (parsed == null || parsed.length < 2) {
                        a.toast(L(a, "Nerozumiem — skús „timer pizza "
                                + "10 minút“.", "I don't understand — "
                                + "try „timer pizza 10 minutes“."));
                        return;
                    }
                    try {
                        a.reply(createNamedTimer(a, parsed[0],
                                Long.parseLong(parsed[1].trim())));
                        refresh(a);
                    } catch (Exception e) {
                        a.toast(L(a, "Timer sa nepodarilo spustiť.",
                                "Timer could not start."));
                    }
                });
        a.content.addView(card);
    }

    // ---------------- documents Q&A ----------------

    private static List<String> loadChunks(MainActivity a) {
        List<String> out = new ArrayList<>();
        JSONArray arr = a.store.jsonArray("doc_chunks");
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static String askDocs(MainActivity a, String question) {
        List<String> chunks = loadChunks(a);
        if (chunks.isEmpty()) {
            return L(a, "Zatiaľ nemám importovaný žiadny dokument. "
                    + "V obrazovke Batch → Dokumenty importuj TXT/MD "
                    + "súbor.", "No document imported yet. Import a "
                    + "TXT/MD file in Batch → Documents.");
        }
        String answer = Batch.docAnswer(question, chunks, en(a));
        return answer == null || answer.trim().isEmpty()
                ? L(a, "V dokumentoch som k tomu nič nenašiel.",
                        "I found nothing about that in the documents.")
                : answer;
    }

    private static void buildDocs(MainActivity a) {
        LinearLayout card = a.card(L(a, "DOKUMENTY · OTÁZKY A ODPOVEDE",
                "DOCUMENTS · Q&A"));
        List<String> chunks = loadChunks(a);
        String docName = a.store.get("doc_name", "");
        card.addView(a.text(chunks.isEmpty()
                ? L(a, "Importuj TXT/MD dokument (max ~200 KB textu, "
                        + "uloží sa len v telefóne) a pýtaj sa naň. "
                        + "PDF skúsim vytiahnuť len jednoducho — ak sa "
                        + "nepodarí, úprimne to poviem a platí TXT/MD.",
                        "Import a TXT/MD document (max ~200 KB of text, "
                        + "stored only on the phone) and ask about it. "
                        + "PDF gets only a simple extraction attempt — "
                        + "if it fails I will say so and TXT/MD applies.")
                : L(a, "Dokument: " + docName + " · " + chunks.size()
                        + " častí · " + a.store.getInt("doc_chars", 0)
                        + " znakov. Pýtaj sa, alebo povedz „v "
                        + "dokumentoch …“.",
                        "Document: " + docName + " · " + chunks.size()
                        + " chunks · " + a.store.getInt("doc_chars", 0)
                        + " chars. Ask below, or say „in the "
                        + "documents …“."),
                13, MainActivity.MUTED, false));
        LinearLayout row = a.row();
        btn(a, row, L(a, "📄 Importovať dokument",
                "📄 Import document"), true, v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "text/plain", "text/markdown", "text/x-markdown",
                    "application/pdf"});
            try {
                a.startActivityForResult(i, REQ_DOC_IMPORT);
            } catch (Exception e) {
                a.toast(L(a, "Výber súboru sa nepodarilo otvoriť.",
                        "Could not open the file picker."));
            }
        });
        if (!chunks.isEmpty()) {
            btn(a, row, L(a, "🗑 Zmazať dokument", "🗑 Delete document"),
                    false, v -> a.confirm(
                            L(a, "Zmazať importovaný dokument?",
                                    "Delete the imported document?"),
                            docName, () -> {
                                a.store.putJsonArray("doc_chunks",
                                        new JSONArray());
                                a.store.put("doc_name", "");
                                a.store.putInt("doc_chars", 0);
                                docAnswerText = "";
                                refresh(a);
                            }));
        }
        card.addView(row);
        EditText q = a.input(L(a, "Otázka na dokument…",
                "Question about the document…"));
        card.addView(q);
        btn(a, card, L(a, "🔎 Opýtať sa", "🔎 Ask"), false, v -> {
            String question = q.getText().toString().trim();
            if (question.isEmpty()) return;
            docAnswerText = askDocs(a, question);
            logActivity(a, L(a, "Dokument Q&A", "Document Q&A"),
                    question, "hotové");
            refresh(a);
        });
        if (!docAnswerText.isEmpty()) {
            card.addView(a.text(docAnswerText, 13,
                    MainActivity.TEXT, false));
        }
        a.content.addView(card);
    }

    /** SAF document import (requestCode 7101). Returns true when the
     *  request code belongs to this screen. */
    public static boolean onActivityResult(MainActivity a, int req,
                                           int res, Intent data) {
        if (req != REQ_DOC_IMPORT) return false;
        if (res != Activity.RESULT_OK || data == null
                || data.getData() == null) {
            return true;
        }
        Uri uri = data.getData();
        Ext.bg(() -> {
            String result;
            try {
                result = importDocument(a, uri);
            } catch (Exception e) {
                result = L(a, "Import dokumentu zlyhal (",
                        "Document import failed (")
                        + e.getClass().getSimpleName() + ").";
            }
            final String text = result;
            a.ui.post(() -> {
                a.reply(text);
                refresh(a);
            });
        });
        return true;
    }

    private static String importDocument(MainActivity a, Uri uri)
            throws Exception {
        String type = a.getContentResolver().getType(uri);
        String name = uri.getLastPathSegment();
        if (name == null) name = "dokument";
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        boolean pdf = "application/pdf".equals(type)
                || name.toLowerCase(Locale.ROOT).endsWith(".pdf");
        byte[] bytes;
        try (InputStream in = a.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("no stream");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 4_000_000) break;
            }
            bytes = bos.toByteArray();
        }
        String text;
        if (pdf) {
            text = extractPdfText(bytes);
            if (text.trim().length() < 200) {
                return L(a, "PDF „" + name + "“ sa mi jednoducho "
                        + "nepodarilo prečítať (pravdepodobne "
                        + "skenované alebo zložito kódované). Úprimne: "
                        + "zatiaľ importuj TXT/MD verziu.",
                        "I could not simply read PDF „" + name + "“ "
                        + "(probably scanned or complexly encoded). "
                        + "Honestly: import a TXT/MD version for now.");
            }
        } else {
            text = new String(bytes, StandardCharsets.UTF_8);
        }
        text = text.replace("\r\n", "\n").trim();
        if (text.length() > DOC_MAX_CHARS) {
            text = text.substring(0, DOC_MAX_CHARS);
        }
        if (text.isEmpty()) {
            return L(a, "Dokument „" + name + "“ je prázdny.",
                    "Document „" + name + "“ is empty.");
        }
        List<String> chunks = Batch.chunkText(text, 800);
        if (chunks == null || chunks.isEmpty()) {
            chunks = new ArrayList<>();
            chunks.add(text);
        }
        JSONArray arr = new JSONArray();
        int total = 0;
        for (String c : chunks) {
            if (total + c.length() > DOC_MAX_CHARS) break;
            arr.put(c);
            total += c.length();
        }
        a.store.putJsonArray("doc_chunks", arr);
        a.store.put("doc_name", name);
        a.store.putInt("doc_chars", total);
        docAnswerText = "";
        logActivity(a, L(a, "Dokument importovaný",
                "Document imported"), name + " · " + arr.length()
                + " chunks", "hotové");
        return L(a, "📄 Dokument „" + name + "“ importovaný: "
                + arr.length() + " častí, " + total + " znakov. "
                + "Pýtaj sa „v dokumentoch …“.",
                "📄 Document „" + name + "“ imported: " + arr.length()
                + " chunks, " + total + " chars. Ask „in the "
                + "documents …“.");
    }

    /** Minimal PDF text extraction: inflate FlateDecode streams and
     *  pull (… ) Tj / [ … ] TJ strings. No OCR, no complex encodings
     *  — the caller reports failure honestly when this yields little. */
    private static String extractPdfText(byte[] pdf) {
        StringBuilder out = new StringBuilder();
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);
        int idx = 0;
        while (true) {
            int s = raw.indexOf("stream", idx);
            if (s < 0) break;
            int start = s + 6;
            if (start < raw.length() && raw.charAt(start) == '\r') start++;
            if (start < raw.length() && raw.charAt(start) == '\n') start++;
            int e = raw.indexOf("endstream", start);
            if (e < 0) break;
            idx = e + 9;
            byte[] chunk = raw.substring(start, e)
                    .getBytes(StandardCharsets.ISO_8859_1);
            String content = inflate(chunk);
            if (content == null) {
                content = new String(chunk, StandardCharsets.ISO_8859_1);
            }
            extractPdfStrings(content, out);
            if (out.length() > DOC_MAX_CHARS) break;
        }
        return out.toString();
    }

    private static String inflate(byte[] data) {
        try {
            Inflater inf = new Inflater();
            inf.setInput(data);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) break;
                bos.write(buf, 0, n);
                if (bos.size() > 2_000_000) break;
            }
            inf.end();
            return bos.size() == 0 ? null
                    : new String(bos.toByteArray(),
                            StandardCharsets.ISO_8859_1);
        } catch (Exception e) {
            return null;
        }
    }

    private static void extractPdfStrings(String content,
                                          StringBuilder out) {
        int i = 0;
        while (i < content.length()) {
            char c = content.charAt(i);
            if (c == '(') {
                StringBuilder sb = new StringBuilder();
                i++;
                int depth = 1;
                while (i < content.length() && depth > 0) {
                    char ch = content.charAt(i);
                    if (ch == '\\' && i + 1 < content.length()) {
                        char next = content.charAt(i + 1);
                        if (next == 'n') sb.append('\n');
                        else if (next == 'r') sb.append('\r');
                        else if (next == 't') sb.append('\t');
                        else sb.append(next);
                        i += 2;
                        continue;
                    }
                    if (ch == '(') depth++;
                    if (ch == ')') {
                        depth--;
                        if (depth == 0) { i++; break; }
                    }
                    sb.append(ch);
                    i++;
                }
                String rest = content.substring(i,
                        Math.min(content.length(), i + 12));
                if (rest.contains("Tj") || rest.contains("TJ")
                        || rest.contains("'") || rest.contains("\"")) {
                    out.append(sb).append(' ');
                }
            } else if (content.startsWith("ET", i)) {
                out.append('\n');
                i += 2;
            } else {
                i++;
            }
        }
    }

    // ---------------- calendar conflicts ----------------

    private static String calendarConflictsText(MainActivity a) {
        if (a.checkSelfPermission(Manifest.permission.READ_CALENDAR)
                != PackageManager.PERMISSION_GRANTED) {
            return L(a, "Kalendár nemám povolený. Povoľ ho v "
                    + "obrazovke Batch → Kalendár (len čítanie, "
                    + "dnes + zajtra).", "Calendar permission is not "
                    + "granted. Allow it in Batch → Calendar (read "
                    + "only, today + tomorrow).");
        }
        List<String> titles = new ArrayList<>();
        List<Long> starts = new ArrayList<>();
        List<Long> ends = new ArrayList<>();
        try {
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long begin = cal.getTimeInMillis();
            long end = begin + 48L * 3600_000L;
            Uri uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                    .appendPath(String.valueOf(begin))
                    .appendPath(String.valueOf(end)).build();
            try (Cursor cur = a.getContentResolver().query(uri,
                    new String[]{CalendarContract.Instances.TITLE,
                            CalendarContract.Instances.BEGIN,
                            CalendarContract.Instances.END},
                    null, null,
                    CalendarContract.Instances.BEGIN + " ASC")) {
                if (cur != null) {
                    while (cur.moveToNext() && titles.size() < 100) {
                        String title = cur.getString(0);
                        titles.add(title == null
                                ? L(a, "(bez názvu)", "(untitled)")
                                : title);
                        starts.add(cur.getLong(1));
                        ends.add(cur.getLong(2));
                    }
                }
            }
        } catch (Exception e) {
            return L(a, "Kalendár sa nepodarilo prečítať (",
                    "Calendar could not be read (")
                    + e.getClass().getSimpleName() + ").";
        }
        if (titles.isEmpty()) {
            return L(a, "📅 Dnes a zajtra nemáš v kalendári žiadne "
                    + "udalosti — konflikty nehrozia.",
                    "📅 No events today or tomorrow — no conflicts.");
        }
        long[] s = new long[starts.size()];
        long[] e2 = new long[ends.size()];
        for (int i = 0; i < s.length; i++) {
            s[i] = starts.get(i);
            e2[i] = ends.get(i);
        }
        List<String> conflicts = Batch.calendarConflicts(
                titles.toArray(new String[0]), s, e2, en(a));
        StringBuilder sb = new StringBuilder(L(a,
                "📅 Udalostí dnes+zajtra: " + titles.size() + ". ",
                "📅 Events today+tomorrow: " + titles.size() + ". "));
        if (conflicts == null || conflicts.isEmpty()) {
            sb.append(L(a, "Žiadne časové konflikty. ✓",
                    "No time conflicts. ✓"));
        } else {
            sb.append(L(a, "Konflikty:\n", "Conflicts:\n"));
            for (String c : conflicts) sb.append("⚠ ").append(c)
                    .append('\n');
        }
        return sb.toString().trim();
    }

    private static void buildCalendar(MainActivity a) {
        LinearLayout card = a.card(L(a, "KALENDÁR · KONFLIKTY",
                "CALENDAR · CONFLICTS"));
        boolean granted = a.checkSelfPermission(
                Manifest.permission.READ_CALENDAR)
                == PackageManager.PERMISSION_GRANTED;
        card.addView(a.text(granted
                ? calendarConflictsText(a)
                : L(a, "Po povolení skontrolujem dnešné a zajtrajšie "
                        + "udalosti a upozorním na prekrývanie. Len "
                        + "čítanie, nič sa nemení.",
                        "With permission I check today + tomorrow "
                        + "events and flag overlaps. Read only, "
                        + "nothing changes."),
                13, MainActivity.TEXT, false));
        LinearLayout row = a.row();
        if (!granted) {
            btn(a, row, L(a, "📅 Povoliť kalendár",
                    "📅 Allow calendar"), true, v -> {
                a.requestPermissions(new String[]{
                        Manifest.permission.READ_CALENDAR}, REQ_CALENDAR);
                a.toast(L(a, "Po povolení otvor obrazovku znova.",
                        "After allowing, reopen this screen."));
            });
        } else {
            btn(a, row, L(a, "🔄 Skontrolovať znova", "🔄 Check again"),
                    false, v -> refresh(a));
        }
        card.addView(row);
        a.content.addView(card);
    }

    // ---------------- per-person memory ----------------

    private static String addPersonFact(MainActivity a, String person,
                                        String fact) {
        try {
            JSONObject all = a.store.jsonObject("person_facts");
            String key = Batch.personKey(person);
            if (key == null || key.isEmpty()) {
                key = Commands.fold(person).replace(" ", "_");
            }
            JSONObject entry = all.optJSONObject(key);
            if (entry == null) entry = new JSONObject();
            entry.put("name", person.trim());
            JSONArray facts = entry.optJSONArray("facts");
            if (facts == null) facts = new JSONArray();
            for (int i = 0; i < facts.length(); i++) {
                if (Commands.fold(facts.optString(i))
                        .equals(Commands.fold(fact))) {
                    return L(a, "To už o osobe " + person + " viem.",
                            "I already know that about " + person + ".");
                }
            }
            facts.put(fact.trim());
            entry.put("facts", facts);
            all.put(key, entry);
            a.store.putJsonObject("person_facts", all);
            logActivity(a, L(a, "Pamäť osoby", "Person memory"),
                    person, "hotové");
            return L(a, "🧠 Zapamätané o osobe " + person + ": " + fact,
                    "🧠 Remembered about " + person + ": " + fact);
        } catch (Exception e) {
            return L(a, "Uloženie faktu zlyhalo.",
                    "Saving the fact failed.");
        }
    }

    private static void buildPersons(MainActivity a) {
        LinearLayout card = a.card(L(a, "PAMÄŤ OSÔB", "PER-PERSON MEMORY"));
        JSONObject all = a.store.jsonObject("person_facts");
        if (all.length() == 0) {
            card.addView(a.text(L(a,
                    "Zatiaľ žiadne osoby. Pridaj fakt, alebo povedz "
                    + "napr. „zapamätaj si o Petrovi, že má rád kávu“.",
                    "No people yet. Add a fact, or say e.g. "
                    + "„remember about Peter that he likes coffee“."),
                    13, MainActivity.MUTED, false));
        }
        Iterator<String> keys = all.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject entry = all.optJSONObject(key);
            if (entry == null) continue;
            String name = entry.optString("name", key);
            JSONArray facts = entry.optJSONArray("facts");
            StringBuilder sb = new StringBuilder("👤 " + name);
            if (facts != null) {
                for (int i = 0; i < facts.length(); i++) {
                    sb.append("\n• ").append(facts.optString(i));
                }
            }
            LinearLayout line = a.row();
            TextView t = a.text(sb.toString(), 13,
                    MainActivity.TEXT, false);
            line.addView(t, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button del = a.button("✕", false);
            del.setOnClickListener(v -> a.confirm(
                    L(a, "Zmazať osobu?", "Delete person?"), name, () -> {
                        JSONObject obj = a.store.jsonObject("person_facts");
                        obj.remove(key);
                        a.store.putJsonObject("person_facts", obj);
                        refresh(a);
                    }));
            line.addView(del);
            card.addView(line);
        }
        EditText personIn = a.input(L(a, "Meno osoby…", "Person name…"));
        EditText factIn = a.input(L(a, "Fakt…", "Fact…"));
        card.addView(personIn);
        card.addView(factIn);
        btn(a, card, L(a, "➕ Pridať fakt", "➕ Add fact"), true, v -> {
            String person = personIn.getText().toString().trim();
            String fact = factIn.getText().toString().trim();
            if (person.isEmpty() || fact.isEmpty()) {
                a.toast(L(a, "Vyplň meno aj fakt.",
                        "Fill in name and fact."));
                return;
            }
            a.toast(addPersonFact(a, person, fact));
            refresh(a);
        });
        a.content.addView(card);
    }

    // ---------------- Wake-on-LAN ----------------

    private static void sendWol(MainActivity a) {
        String mac = a.store.get("wol_mac", "");
        String broadcast = a.store.get("wol_broadcast", "255.255.255.255");
        if (mac.trim().isEmpty()) {
            a.reply(L(a, "Wake-on-LAN: najprv zadaj MAC adresu v "
                    + "obrazovke Batch.", "Wake-on-LAN: enter the MAC "
                    + "address in the Batch screen first."));
            a.showScreen("batch");
            return;
        }
        Ext.bg(() -> {
            String out = BatchNet.wakeOnLan(mac, broadcast);
            logActivity(a, "Wake-on-LAN", mac, "hotové");
            a.ui.post(() -> a.reply(out));
        });
    }

    private static void buildWol(MainActivity a) {
        LinearLayout card = a.card("WAKE-ON-LAN");
        card.addView(a.text(L(a,
                "Prebudí počítač/TV magic packetom (UDP 9). Zariadenie "
                + "musí mať WoL povolené a byť spravidla na kábli.",
                "Wakes a PC/TV with a magic packet (UDP 9). The device "
                + "needs WoL enabled and usually a cable connection."),
                13, MainActivity.MUTED, false));
        EditText macIn = a.input("MAC  AA:BB:CC:DD:EE:FF",
                a.store.get("wol_mac", ""));
        EditText bcIn = a.input(L(a, "Broadcast IP",
                "Broadcast IP"), a.store.get("wol_broadcast",
                "255.255.255.255"));
        card.addView(macIn);
        card.addView(bcIn);
        LinearLayout row = a.row();
        btn(a, row, L(a, "💾 Uložiť", "💾 Save"), false, v -> {
            String mac = macIn.getText().toString().trim();
            if (!mac.isEmpty() && !Batch.validMac(mac)) {
                a.toast(L(a, "Neplatná MAC adresa.",
                        "Invalid MAC address."));
                return;
            }
            a.store.put("wol_mac", mac);
            a.store.put("wol_broadcast",
                    bcIn.getText().toString().trim());
            a.toast(L(a, "Uložené.", "Saved."));
        });
        btn(a, row, L(a, "⏰ Prebudiť", "⏰ Wake"), true, v -> {
            a.store.put("wol_mac", macIn.getText().toString().trim());
            a.store.put("wol_broadcast",
                    bcIn.getText().toString().trim());
            sendWol(a);
        });
        card.addView(row);
        a.content.addView(card);
    }

    // ---------------- TV ----------------

    private static void sendTvKey(MainActivity a, String key) {
        String host = a.store.get("tv_host", "");
        Ext.bg(() -> {
            String out = BatchNet.tvKey(host, key, en(a));
            logActivity(a, "TV", key + " → " + host,
                    out.contains("odoslané") || out.contains("sent via")
                            ? "hotové" : "neoverené");
            a.ui.post(() -> {
                tvResult = out;
                a.reply(out);
                refresh(a);
            });
        });
    }

    private static void buildTv(MainActivity a) {
        LinearLayout card = a.card(L(a, "TV OVLÁDANIE",
                "TV CONTROL"));
        card.addView(a.text(L(a,
                "Úprimne: Android TV normálne vyžaduje párovanie "
                + "ovládača. Toto je sieťový pokus cez ADB port 5555 — "
                + "funguje len ak má TV zapnuté ladenie siete a "
                + "nežiada RSA autorizáciu. Inak poviem, že sa "
                + "nepodarilo, nič nepredstieram.",
                "Honestly: Android TV normally requires remote "
                + "pairing. This is a network attempt via ADB port "
                + "5555 — it works only if the TV has network "
                + "debugging on and does not demand RSA "
                + "authorisation. Otherwise I say it failed; no "
                + "pretending."),
                13, MainActivity.MUTED, false));
        EditText hostIn = a.input(L(a, "IP adresa TV, napr. 192.168.1.50",
                "TV IP address, e.g. 192.168.1.50"),
                a.store.get("tv_host", ""));
        card.addView(hostIn);
        btn(a, card, L(a, "💾 Uložiť adresu TV", "💾 Save TV address"),
                false, v -> {
                    String host = hostIn.getText().toString().trim();
                    if (!host.isEmpty() && !Batch.validTvHost(host)) {
                        a.toast(L(a, "Neplatná adresa TV.",
                                "Invalid TV address."));
                        return;
                    }
                    a.store.put("tv_host", host);
                    a.toast(L(a, "Uložené.", "Saved."));
                });
        String[][] keys = {
                {"power", "⏻ Power"}, {"volume_down", "🔉 −"},
                {"volume_up", "🔊 +"}, {"mute", "🔇"},
                {"home", "⌂ Home"}, {"back", "↩ Back"},
                {"ok", "● OK"}, {"enter", "⏎ Enter"},
                {"up", "▲"}, {"down", "▼"},
                {"left", "◀"}, {"right", "▶"},
        };
        LinearLayout row = null;
        for (int i = 0; i < keys.length; i++) {
            if (i % 4 == 0) {
                row = a.row();
                card.addView(row);
            }
            final String key = keys[i][0];
            Button b = a.button(keys[i][1], "ok".equals(key));
            b.setOnClickListener(v -> {
                a.store.put("tv_host",
                        hostIn.getText().toString().trim());
                sendTvKey(a, key);
            });
            a.addDockBtn(row, b, 1f);
        }
        if (!tvResult.isEmpty()) {
            card.addView(a.text(tvResult, 12, MainActivity.MUTED, false));
        }
        a.content.addView(card);
    }

    // ---------------- Notion / Todoist ----------------

    private static EditText secretInput(MainActivity a, String hint) {
        EditText e = a.input(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private static void buildNotionTodoist(MainActivity a) {
        LinearLayout card = a.card("NOTION · TODOIST");
        card.addView(a.text(L(a,
                "Tokeny zadávaš len tu v appke, ukladajú sa šifrovane "
                + "v telefóne a nikdy sa nezobrazujú ani nelogujú.",
                "Tokens are entered only here in the app, stored "
                + "encrypted on the phone and never displayed or "
                + "logged."),
                13, MainActivity.MUTED, false));

        boolean notionOn = a.store.contains("notion_key_enc");
        card.addView(a.text("Notion: " + (notionOn
                ? L(a, "token uložený ✓", "token saved ✓")
                : L(a, "bez tokenu", "no token")), 13,
                MainActivity.TEXT, true));
        EditText notionIn = secretInput(a, L(a,
                "Notion integration token (secret_…)",
                "Notion integration token (secret_…)"));
        card.addView(notionIn);
        LinearLayout nr = a.row();
        btn(a, nr, L(a, "💾 Uložiť Notion token",
                "💾 Save Notion token"), false, v -> {
            String token = notionIn.getText().toString().trim();
            if (token.isEmpty()) return;
            boolean ok = Net.saveSecret(a, "notion_key_enc", token);
            notionIn.setText("");
            a.toast(ok ? L(a, "Notion token uložený šifrovane.",
                    "Notion token saved encrypted.")
                    : L(a, "Uloženie zlyhalo.", "Saving failed."));
            refresh(a);
        });
        btn(a, nr, L(a, "🔎 Test / stránky", "🔎 Test / pages"), true,
                v -> Ext.bg(() -> {
                    String out = BatchNet.notionSearch(
                            Net.loadSecret(a, "notion_key_enc"), en(a));
                    logActivity(a, "Notion",
                            L(a, "hľadanie stránok", "page search"),
                            "hotové");
                    a.ui.post(() -> {
                        notionResult = out;
                        a.reply(out);
                        refresh(a);
                    });
                }));
        if (notionOn) {
            btn(a, nr, L(a, "🗑 Token", "🗑 Token"), false, v -> {
                Net.clearSecret(a, "notion_key_enc");
                notionResult = "";
                refresh(a);
            });
        }
        card.addView(nr);
        if (!notionResult.isEmpty()) {
            card.addView(a.text(notionResult, 12,
                    MainActivity.MUTED, false));
        }

        boolean todoistOn = a.store.contains("todoist_key_enc");
        card.addView(a.text("Todoist: " + (todoistOn
                ? L(a, "token uložený ✓", "token saved ✓")
                : L(a, "bez tokenu", "no token")), 13,
                MainActivity.TEXT, true));
        EditText todoistIn = secretInput(a, L(a,
                "Todoist API token", "Todoist API token"));
        card.addView(todoistIn);
        LinearLayout tr = a.row();
        btn(a, tr, L(a, "💾 Uložiť Todoist token",
                "💾 Save Todoist token"), false, v -> {
            String token = todoistIn.getText().toString().trim();
            if (token.isEmpty()) return;
            boolean ok = Net.saveSecret(a, "todoist_key_enc", token);
            todoistIn.setText("");
            a.toast(ok ? L(a, "Todoist token uložený šifrovane.",
                    "Todoist token saved encrypted.")
                    : L(a, "Uloženie zlyhalo.", "Saving failed."));
            refresh(a);
        });
        btn(a, tr, L(a, "📋 Úlohy", "📋 Tasks"), true, v -> Ext.bg(() -> {
            String out = BatchNet.todoistTasks(
                    Net.loadSecret(a, "todoist_key_enc"), en(a));
            logActivity(a, "Todoist",
                    L(a, "zoznam úloh", "task list"), "hotové");
            a.ui.post(() -> {
                todoistResult = out;
                a.reply(out);
                refresh(a);
            });
        }));
        if (todoistOn) {
            btn(a, tr, L(a, "🗑 Token", "🗑 Token"), false, v -> {
                Net.clearSecret(a, "todoist_key_enc");
                todoistResult = "";
                refresh(a);
            });
        }
        card.addView(tr);
        EditText addIn = a.input(L(a, "Nová Todoist úloha…",
                "New Todoist task…"));
        card.addView(addIn);
        btn(a, card, L(a, "➕ Pridať do Todoist", "➕ Add to Todoist"),
                false, v -> {
                    String content = addIn.getText().toString().trim();
                    if (content.isEmpty()) return;
                    Ext.bg(() -> {
                        String out = BatchNet.todoistAdd(
                                Net.loadSecret(a, "todoist_key_enc"),
                                content, en(a));
                        logActivity(a, "Todoist",
                                L(a, "pridaná úloha", "task added"),
                                "hotové");
                        a.ui.post(() -> {
                            todoistResult = out;
                            a.reply(out);
                            refresh(a);
                        });
                    });
                });
        if (!todoistResult.isEmpty()) {
            card.addView(a.text(todoistResult, 12,
                    MainActivity.MUTED, false));
        }
        a.content.addView(card);
    }

    // ---------------- Deep-Vocal / Sentry / game / night ----------------

    private static void buildVoiceSafety(MainActivity a) {
        LinearLayout card = a.card(L(a,
                "HLAS · SENTRY FACE ID · REŽIMY",
                "VOICE · SENTRY FACE ID · MODES"));
        Switch deep = switchRow(a, card, L(a,
                "Deep-Vocal (hlbší hlas)", "Deep-Vocal (deeper voice)"),
                "deep_vocal", false);
        deep.setOnCheckedChangeListener((v, checked) -> {
            a.store.putBool("deep_vocal", checked);
            float[] p = Batch.deepVocalParams(checked);
            a.toast(L(a, "Deep-Vocal ", "Deep-Vocal ")
                    + (checked ? L(a, "zapnutý", "on")
                               : L(a, "vypnutý", "off"))
                    + " · pitch " + p[0] + " · rate " + p[1]);
        });
        btn(a, card, L(a, "🔊 Vyskúšať hlas", "🔊 Test voice"), false,
                v -> {
                    boolean on = a.store.getBool("deep_vocal", false);
                    float[] p = Batch.deepVocalParams(on);
                    if (a.tts != null && a.ttsReady) {
                        a.tts.setPitch(p[0]);
                        a.tts.setSpeechRate(p[1]);
                        a.tts.speak(L(a,
                                "Deep vocal test. Som VISION, tvoj "
                                + "asistent.",
                                "Deep vocal test. I am VISION, your "
                                + "assistant."),
                                android.speech.tts.TextToSpeech
                                        .QUEUE_FLUSH, null, "batch-deep");
                    } else {
                        a.toast(L(a, "Hlas ešte nie je pripravený.",
                                "Voice is not ready yet."));
                    }
                });
        switchRow(a, card, L(a,
                "Sentry Face ID (biometria / PIN / Voice ID)",
                "Sentry Face ID (biometrics / PIN / Voice ID)"),
                "sentry_face_lock", false);
        card.addView(a.text(L(a,
                "Sentry Face ID: citlivé potvrdenia a odomknutie "
                + "žiadajú odtlačok/tvár, ak ich telefón má; inak "
                + "platí PIN a Voice ID. Žiadne falošné potvrdenie — "
                + "keď overenie zlyhá, akcia sa nevykoná.",
                "Sentry Face ID: sensitive confirmations and unlock "
                + "ask for fingerprint/face when the phone has them; "
                + "otherwise PIN and Voice ID apply. No fake "
                + "confirmation — if verification fails, the action "
                + "does not run."),
                12, MainActivity.MUTED, false));
        switchRow(a, card, L(a,
                "Biometrické potvrdenie citlivých akcií",
                "Biometric confirmation for sensitive actions"),
                "biometric_confirm", false);
        switchRow(a, card, L(a,
                "Game mode (tlmí nedôležité upozornenia)",
                "Game mode (mutes unimportant notifications)"),
                "game_mode", false);
        switchRow(a, card, L(a,
                "Nočná údržba (upratovanie raz za noc)",
                "Night maintenance (cleanup once a night)"),
                "night_maint", false);
        long lastMaint = a.store.getLong("night_maint_last", 0);
        if (lastMaint > 0) {
            card.addView(a.text(L(a, "Posledná údržba: ",
                    "Last maintenance: ")
                    + new SimpleDateFormat("dd.MM. HH:mm",
                            Locale.forLanguageTag("sk"))
                            .format(new Date(lastMaint)),
                    12, MainActivity.MUTED, false));
        }
        String report = a.store.get("night_maint_report", "");
        if (!report.isEmpty()) {
            card.addView(a.text(report, 12, MainActivity.MUTED, false));
        }
        btn(a, card, L(a, "🧹 Spustiť údržbu teraz",
                "🧹 Run maintenance now"), true, v -> {
            String out = runNightMaintenance(a);
            a.reply(out);
            refresh(a);
        });
        a.content.addView(card);
    }

    /** Cleanup: duplicate facts, past reminders, old logs, checked
     *  shopping duplicates, ancient done tasks. Returns the report
     *  and stores it for Two messages (night_maint_report). */
    static String runNightMaintenance(MainActivity a) {
        int dupFacts = 0;
        Set<String> seen = new HashSet<>();
        for (Store.Fact f : a.store.facts()) {
            String key = Commands.fold(f.text);
            if (!seen.add(key)) {
                a.store.removeFact(f.id);
                dupFacts++;
            }
        }
        int remindersBefore = a.store.reminders().size();
        a.store.prunePastReminders();
        int prunedReminders = remindersBefore
                - a.store.reminders().size();
        int trimmedLog = 0;
        try {
            JSONArray log = a.store.jsonArray("log");
            if (log.length() > 50) {
                trimmedLog = log.length() - 50;
                JSONArray kept = new JSONArray();
                for (int i = 0; i < 50; i++) kept.put(log.get(i));
                a.store.putJsonArray("log", kept);
            }
        } catch (Exception ignored) {}
        List<String[]> activity = loadActivity(a);
        int trimmedActivity = 0;
        if (activity.size() > 100) {
            trimmedActivity = activity.size() - 100;
            while (activity.size() > 100) {
                activity.remove(activity.size() - 1);
            }
            a.store.put("batch_activity", Batch.encodeActivity(activity));
        }
        List<String> shopping = loadShopping(a);
        Set<String> seenShop = new HashSet<>();
        int dupShop = 0;
        for (int i = shopping.size() - 1; i >= 0; i--) {
            String key = Commands.fold(
                    shopping.get(i).replace("✓ ", ""));
            if (!seenShop.add(key)) {
                shopping.remove(i);
                dupShop++;
            }
        }
        if (dupShop > 0) saveShopping(a, shopping);
        List<Batch.Task> tasks = loadTasks(a);
        int oldTasks = 0;
        long cutoff = System.currentTimeMillis() - 30L * 24 * 3600_000L;
        for (int i = tasks.size() - 1; i >= 0; i--) {
            Batch.Task t = tasks.get(i);
            if (("done".equals(t.status) || "failed".equals(t.status))
                    && t.created < cutoff) {
                tasks.remove(i);
                oldTasks++;
            }
        }
        if (oldTasks > 0) saveTasks(a, tasks);

        float batt = a.batteryFraction();
        String upkeep = Batch.homeUpkeep(
                batt >= 0 && batt < 0.25f && !a.isCharging() ? 1 : 0,
                0, 0, en(a));
        StringBuilder sb = new StringBuilder(L(a,
                "🌙 Nočná údržba hotová: duplicitné fakty " + dupFacts
                + ", staré pripomienky " + prunedReminders
                + ", orezaný log " + trimmedLog
                + ", activity " + trimmedActivity
                + ", duplicity v nákupe " + dupShop
                + ", staré úlohy " + oldTasks + ".",
                "🌙 Night maintenance done: duplicate facts " + dupFacts
                + ", old reminders " + prunedReminders
                + ", trimmed log " + trimmedLog
                + ", activity " + trimmedActivity
                + ", shopping duplicates " + dupShop
                + ", old tasks " + oldTasks + "."));
        if (upkeep != null && !upkeep.trim().isEmpty()) {
            sb.append("\n• ").append(upkeep);
        }
        String report = sb.toString();
        a.store.put("night_maint_report", report);
        a.store.putLong("night_maint_last", System.currentTimeMillis());
        logActivity(a, L(a, "Nočná údržba", "Night maintenance"),
                report, "hotové");
        return report;
    }

    // ---------------- JarvisBench ----------------

    private static final String[][] BENCH_CASES = {
            {"aké je počasie", "weather"},
            {"what is the weather", "weather"},
            {"koľko je hodín", "time"},
            {"what time is it", "time"},
            {"stav batérie", "battery"},
            {"battery status", "battery"},
            {"najnovšie správy", "news"},
            {"latest news", "news"},
            {"briefing", "briefing"},
            {"čo ma dnes čaká", "briefing"},
            {"sentry kontrola", "sentry"},
            {"security check", "sentry"},
            {"čo si pamätáš o mne", "memory_search"},
            {"what do you remember", "memory_search"},
            {"pomoc", "HELP"},
            {"časovač 5 minút", "TIMER"},
            {"vtip", "JOKE"},
            {"ahoj", "GREETING"},
            {"kto si", "WHO_ARE_YOU"},
            {"ďakujem", "THANKS"},
    };

    static String runBench(MainActivity a) {
        boolean[] results = new boolean[BENCH_CASES.length];
        StringBuilder failures = new StringBuilder();
        for (int i = 0; i < BENCH_CASES.length; i++) {
            String sentence = BENCH_CASES[i][0];
            String expected = BENCH_CASES[i][1];
            String routed = Agent.routeIntent(sentence);
            String parsed = Commands.parse(sentence).type.name();
            results[i] = expected.equalsIgnoreCase(routed)
                    || expected.equalsIgnoreCase(parsed);
            if (!results[i]) {
                failures.append("\n✕ „").append(sentence)
                        .append("“ → ").append(routed.isEmpty()
                                ? parsed : routed)
                        .append(" (").append(L(a, "čakal som ",
                                "expected ")).append(expected)
                        .append(')');
            }
        }
        double fraction = Batch.benchScore(results);
        int score = (int) Math.round(fraction * 100);
        int prev = a.store.getInt("bench_last", -1);
        a.store.putInt("bench_prev", prev);
        a.store.putInt("bench_last", score);
        a.store.putLong("bench_last_at", System.currentTimeMillis());
        StringBuilder sb = new StringBuilder(L(a,
                "🧪 JarvisBench: " + score + " / 100 ("
                + BENCH_CASES.length + " SK/EN viet, smerovanie "
                + "nástrojov).",
                "🧪 JarvisBench: " + score + " / 100 ("
                + BENCH_CASES.length + " SK/EN sentences, tool "
                + "routing)."));
        if (prev >= 0) {
            sb.append('\n').append(Batch.benchVerdict(prev / 100.0,
                    fraction, en(a)));
            if (Batch.betterModel(prev / 100.0, fraction, 0.05)) {
                sb.append(L(a, " Nové smerovanie je merateľne lepšie.",
                        " The new routing is measurably better."));
            }
        } else {
            sb.append(L(a, " Prvé meranie uložené ako základ.",
                    " First measurement saved as the baseline."));
        }
        if (failures.length() > 0) sb.append(failures);
        String report = sb.toString();
        benchResult = report;
        logActivity(a, "JarvisBench", score + " / 100", "hotové");
        return report;
    }

    private static void buildBench(MainActivity a) {
        LinearLayout card = a.card("JARVISBENCH");
        int last = a.store.getInt("bench_last", -1);
        card.addView(a.text(L(a,
                "Meria smerovanie 20 SK/EN viet na správne nástroje "
                + "(Agent.routeIntent + Commands.parse). "
                + (last >= 0 ? "Posledné skóre: " + last + " / 100."
                             : "Zatiaľ nemerané."),
                "Measures routing of 20 SK/EN sentences to the right "
                + "tools (Agent.routeIntent + Commands.parse). "
                + (last >= 0 ? "Last score: " + last + " / 100."
                             : "Not measured yet.")),
                13, MainActivity.MUTED, false));
        btn(a, card, L(a, "🧪 Spustiť bench", "🧪 Run bench"), true,
                v -> {
                    a.reply(runBench(a));
                    refresh(a);
                });
        if (!benchResult.isEmpty()) {
            card.addView(a.text(benchResult, 12,
                    MainActivity.MUTED, false));
        }
        a.content.addView(card);
    }

    // ---------------- radar ----------------

    private static String[] watchedRepos(MainActivity a) {
        String raw = a.store.get("github_watch", "");
        if (raw.trim().isEmpty()) {
            raw = a.store.get("github_watch_repo", "");
        }
        List<String> out = new ArrayList<>();
        for (String part : raw.split("[,\\n;]+")) {
            String repo = part.trim();
            if (!repo.isEmpty()) out.add(repo);
        }
        return out.toArray(new String[0]);
    }

    private static void runRadar(MainActivity a, boolean redraw) {
        String[] repos = watchedRepos(a);
        Ext.bg(() -> {
            String out = BatchNet.radar(
                    Net.loadSecret(a, "github_key_enc"), repos, en(a));
            String full = L(a, "📡 Radar · tvoja verzia VISION "
                    + VERSION + ".\n", "📡 Radar · your VISION version "
                    + VERSION + ".\n") + out;
            logActivity(a, "Radar", repos.length
                    + L(a, " repozitárov", " repositories"), "hotové");
            a.ui.post(() -> {
                radarResult = full;
                a.reply(full);
                if (redraw) refresh(a);
            });
        });
    }

    private static void buildRadar(MainActivity a) {
        LinearLayout card = a.card(L(a, "RADAR · NOVÉ VERZIE",
                "RADAR · NEW VERSIONS"));
        card.addView(a.text(L(a,
                "Sleduje najnovšie GitHub vydania (alebo commity) "
                + "zadaných repozitárov a porovná VISION s tvojou "
                + "verziou " + VERSION + ". Úprimne: vie len to, čo "
                + "GitHub API verejne ukáže; súkromné repozitáre "
                + "potrebujú token z Centra prepojení.",
                "Watches the latest GitHub releases (or commits) of "
                + "the listed repositories and compares VISION with "
                + "your version " + VERSION + ". Honestly: it knows "
                + "only what the GitHub API shows publicly; private "
                + "repos need the token from the connections centre."),
                13, MainActivity.MUTED, false));
        EditText reposIn = a.input("owner/repo, owner/repo",
                a.store.get("github_watch",
                        a.store.get("github_watch_repo", "")));
        card.addView(reposIn);
        LinearLayout row = a.row();
        btn(a, row, L(a, "💾 Uložiť sledované", "💾 Save watched"),
                false, v -> {
                    a.store.put("github_watch",
                            reposIn.getText().toString().trim());
                    a.toast(L(a, "Uložené.", "Saved."));
                });
        btn(a, row, L(a, "📡 Skontrolovať radar", "📡 Check radar"),
                true, v -> {
                    a.store.put("github_watch",
                            reposIn.getText().toString().trim());
                    runRadar(a, true);
                });
        card.addView(row);
        if (!radarResult.isEmpty()) {
            card.addView(a.text(radarResult, 12,
                    MainActivity.MUTED, false));
        }
        a.content.addView(card);
    }

    // ---------------- sensor rules ----------------

    private static void buildSensors(MainActivity a) {
        LinearLayout card = a.card(L(a, "SENZOROVÉ PRAVIDLÁ",
                "SENSOR RULES"));
        float battF = a.batteryFraction();
        int batt = battF < 0 ? -1 : Math.round(battF * 100);
        int storagePct = -1;
        String storageText = a.storageText();
        try {
            StatFs fs = new StatFs(
                    Environment.getDataDirectory().getPath());
            long total = fs.getTotalBytes();
            if (total > 0) {
                storagePct = (int) Math.round(
                        100.0 * (total - fs.getAvailableBytes()) / total);
            }
        } catch (Exception ignored) {}
        int rainProb = -1;
        if (a.weatherCache != null && a.weatherCache.ok) {
            int code = a.weatherCache.code;
            rainProb = code >= 51 ? 80 : (code == 45 || code == 48
                    ? 30 : 10);
        }
        card.addView(a.text(L(a, "Batéria ", "Battery ")
                + (batt < 0 ? "?" : batt + " %")
                + (a.isCharging() ? L(a, " · nabíja sa", " · charging")
                                  : "")
                + " · " + storageText
                + (storagePct >= 0
                        ? " (" + storagePct + " % " + L(a, "plné",
                                "full") + ")" : "")
                + (rainProb >= 0
                        ? " · " + L(a, "odhad dažďa ", "rain estimate ")
                                + rainProb + " %"
                        : " · " + L(a, "dážď neznámy (počasie "
                                + "nenačítané)", "rain unknown "
                                + "(weather not loaded)")),
                13, MainActivity.TEXT, false));
        // deviceSilentHours: not tracked for other devices -> 0
        List<String> alerts = Batch.sensorAlerts(batt, a.isCharging(),
                storagePct, rainProb, 0, en(a));
        if (alerts == null || alerts.isEmpty()) {
            card.addView(a.text(L(a,
                    "✓ Žiadne senzorové upozornenia.",
                    "✓ No sensor alerts."), 13, a.accent(), false));
        } else {
            for (String alert : alerts) {
                card.addView(a.text("⚠ " + alert, 13,
                        MainActivity.TEXT, false));
            }
        }
        card.addView(a.text(
                "Game mode: " + (a.store.getBool("game_mode", false)
                        ? L(a, "zapnutý", "on") : L(a, "vypnutý", "off"))
                + " · " + L(a, "tiché hodiny: ", "quiet hours: ")
                + (a.store.inQuietHours()
                        ? L(a, "áno", "yes") : L(a, "nie", "no"))
                + ". " + L(a,
                        "Nedôležité upozornenia sa v game mode / tichých "
                        + "hodinách odložia, dôležité prejdú.",
                        "Unimportant alerts wait during game mode / "
                        + "quiet hours; important ones pass."),
                12, MainActivity.MUTED, false));
        btn(a, card, L(a, "🔄 Prepočítať", "🔄 Recalculate"), false,
                v -> refresh(a));
        a.content.addView(card);
    }

    // ================= commands =================

    private static String statusSummary(MainActivity a) {
        List<Batch.Task> tasks = loadTasks(a);
        int timers = 0;
        long now = System.currentTimeMillis();
        for (Store.Reminder r : a.store.reminders()) {
            if (r.timer && r.triggerAt > now) timers++;
        }
        int bench = a.store.getInt("bench_last", -1);
        return L(a, "📊 Stav VISION " + VERSION + "\n",
                "📊 VISION " + VERSION + " status\n")
                + L(a, "Režim oprávnení: ", "Permission mode: ")
                + a.store.get("perm_mode", Batch.MODE_MANUAL)
                + L(a, " · dôvera ", " · trust ")
                + a.store.getInt("trust_level", 1) + "/3\n"
                + Batch.taskSummary(tasks, en(a)) + "\n"
                + L(a, "Nákupný zoznam: ", "Shopping list: ")
                + loadShopping(a).size()
                + L(a, " položiek · timery: ", " items · timers: ")
                + timers + "\n"
                + "Game mode: " + onOff(a, "game_mode")
                + " · Deep-Vocal: " + onOff(a, "deep_vocal")
                + L(a, " · nočná údržba: ", " · night maintenance: ")
                + onOff(a, "night_maint") + "\n"
                + L(a, "Batéria: ", "Battery: ") + a.batteryText()
                + " · " + a.storageText() + "\n"
                + L(a, "Dokument: ", "Document: ")
                + (loadChunks(a).isEmpty()
                        ? L(a, "žiadny", "none")
                        : a.store.get("doc_name", "") + " ("
                                + loadChunks(a).size() + ")")
                + " · JarvisBench: "
                + (bench < 0 ? L(a, "nemerané", "not measured")
                             : bench + " / 100");
    }

    private static String onOff(MainActivity a, String key) {
        return a.store.getBool(key, false)
                ? L(a, "zap", "on") : L(a, "vyp", "off");
    }

    private static void stopEverything(MainActivity a) {
        a.stopSpeaking();
        boolean control = AppControlRunner.isRunning();
        if (control) AppControlRunner.stop(a, en(a));
        String phrase = null;
        try {
            phrase = Batch.cachedPhrase("stop", en(a),
                    a.store.userName());
        } catch (Exception ignored) {}
        if (phrase == null || phrase.trim().isEmpty()) {
            phrase = L(a, "Zastavené.", "Stopped.");
        }
        logActivity(a, "STOP",
                control ? L(a, "hlas + ovládanie appiek",
                        "voice + app control")
                        : L(a, "hlas", "voice"), "hotové");
        a.reply(phrase + (control
                ? L(a, " Ovládanie appiek zastavené.",
                        " App control stopped.") : ""));
    }

    /** Slash + voice/chat commands for the batch features.
     *  Returns true when handled; false lets the normal pipeline
     *  (Commands/AI) take the message. */
    public static boolean handleCommand(MainActivity a, String raw) {
        if (raw == null || raw.trim().isEmpty()) return false;
        String text = raw.trim();
        String f = Commands.fold(text);

        // immediate stop first — before anything else can run
        if (Batch.isStop(text) || f.equals("ultron stop")
                || f.startsWith("ultron stop ")) {
            stopEverything(a);
            return true;
        }

        // 3.6 "čo nám chýba" — checklist/downloads/connectors
        if (f.contains("co chyba") || f.contains("co nam chyba")
                || f.contains("what is missing")
                || f.contains("whats missing")
                || f.equals("chyba") || f.equals("missing")) {
            a.showScreen("chyba");
            return true;
        }

        // slash commands
        if (text.startsWith("/")) {
            String[] slash = Batch.parseSlash(text);
            if (slash == null || slash.length == 0) {
                if (text.length() > 1
                        && Character.isLetter(text.charAt(1))) {
                    a.reply(L(a, "Neznámy príkaz " + text + ".\n",
                            "Unknown command " + text + ".\n")
                            + Batch.slashHelp(en(a)));
                    return true;
                }
                return false;
            }
            String cmd = slash[0] == null ? ""
                    : slash[0].toLowerCase(Locale.ROOT).replace("/", "");
            String arg = slash.length > 1 && slash[1] != null
                    ? slash[1].trim() : "";
            switch (cmd) {
                case "status":
                    a.reply(statusSummary(a));
                    return true;
                case "undo":
                    if (!a.undoStack.isEmpty()) {
                        a.undoStack.pop().run();
                        if (!a.undoLabels.isEmpty()) a.undoLabels.pop();
                        if (a.undoStack.isEmpty()) a.hideUndo.run();
                        a.reply(L(a, "Vrátené. Zostáva krokov: ",
                                "Undone. Steps left: ")
                                + a.undoStack.size() + ".");
                    } else {
                        a.reply(L(a, "Nie je čo vrátiť — undo fronta "
                                + "je prázdna.", "Nothing to undo — "
                                + "the undo stack is empty."));
                    }
                    return true;
                case "checklist":
                    a.showScreen("batch");
                    a.reply(Batch.taskSummary(loadTasks(a), en(a)));
                    return true;
                case "tasks":
                    a.reply(Batch.taskSummary(loadTasks(a), en(a)));
                    a.showScreen("batch");
                    return true;
                case "routines":
                    a.showScreen("rutiny");
                    return true;
                case "security":
                    a.showScreen("sentry");
                    return true;
                case "bench":
                    a.reply(runBench(a));
                    return true;
                case "radar":
                    runRadar(a, false);
                    return true;
                case "docs":
                    if (!arg.isEmpty()) {
                        a.reply(askDocs(a, arg));
                    } else {
                        a.showScreen("batch");
                        a.reply(loadChunks(a).isEmpty()
                                ? L(a, "Dokumenty: zatiaľ žiadny "
                                        + "importovaný. Importuj TXT/MD "
                                        + "v karte Dokumenty.",
                                        "Documents: none imported yet. "
                                        + "Import TXT/MD in the "
                                        + "Documents card.")
                                : L(a, "Dokument: "
                                        + a.store.get("doc_name", "")
                                        + ". Pýtaj sa „v dokumentoch …“ "
                                        + "alebo /docs <otázka>.",
                                        "Document: "
                                        + a.store.get("doc_name", "")
                                        + ". Ask „in the documents …“ "
                                        + "or /docs <question>."));
                    }
                    return true;
                case "tv":
                    if (arg.isEmpty()) {
                        a.showScreen("batch");
                    } else {
                        sendTvKey(a, Commands.fold(arg)
                                .replace(" ", "_"));
                    }
                    return true;
                case "wol":
                    sendWol(a);
                    return true;
                case "missing":
                case "chyba":
                    a.showScreen("chyba");
                    return true;
                case "help":
                    a.reply(Batch.slashHelp(en(a)));
                    return true;
                default:
                    a.reply(L(a, "Neznámy príkaz /" + cmd + ".\n",
                            "Unknown command /" + cmd + ".\n")
                            + Batch.slashHelp(en(a)));
                    return true;
            }
        }

        // permission mode switching
        if (f.contains("rezim auto") || f.contains("auto rezim")
                || f.contains("mode auto") || f.contains("auto mode")
                || f.equals("prepni na auto")) {
            setMode(a, Batch.MODE_AUTO, false);
            a.reply(L(a, "🤖 Režim Auto: bežné akcie bez pýtania, "
                    + "citlivé stále potvrdíš.",
                    "🤖 Auto mode: routine actions without asking, "
                    + "sensitive ones still confirm."));
            return true;
        }
        if (f.contains("rezim manual") || f.contains("manual rezim")
                || f.contains("mode manual") || f.contains("manual mode")
                || f.equals("prepni na manual")) {
            setMode(a, Batch.MODE_MANUAL, false);
            a.reply(L(a, "✋ Režim Manual: pýtam sa častejšie.",
                    "✋ Manual mode: I ask more often."));
            return true;
        }
        if (f.contains("rezim plan") || f.contains("plan rezim")
                || f.contains("mode plan") || f.contains("plan mode")
                || f.equals("prepni na plan")) {
            setMode(a, Batch.MODE_PLAN, false);
            a.reply(L(a, "🗺 Režim Plan: len návrhy, nič sa nevykoná "
                    + "bez tvojho prepnutia.",
                    "🗺 Plan mode: proposals only, nothing executes "
                    + "until you switch."));
            return true;
        }

        // continue the queue after a restart / limit
        if (f.contains("pokracuj v ulohach")
                || f.contains("pokracuj v checklist")
                || f.contains("continue tasks")
                || f.contains("continue the checklist")) {
            startNextTask(a, false);
            return true;
        }

        // game mode / deep vocal toggles
        if (f.contains("game mode") || f.contains("herny rezim")) {
            Boolean on = toggleValue(f);
            if (on != null) {
                a.store.putBool("game_mode", on);
                logActivity(a, "Game mode", on ? "on" : "off", "hotové");
                a.reply(on ? L(a, "🎮 Game mode zapnutý — nedôležité "
                        + "upozornenia počkajú.",
                        "🎮 Game mode on — unimportant alerts wait.")
                        : L(a, "🎮 Game mode vypnutý.",
                                "🎮 Game mode off."));
                return true;
            }
        }
        if (f.contains("deep vocal") || f.contains("hlboky hlas")) {
            Boolean on = toggleValue(f);
            if (on != null) {
                a.store.putBool("deep_vocal", on);
                logActivity(a, "Deep-Vocal", on ? "on" : "off",
                        "hotové");
                a.reply(on ? L(a, "🎙 Deep-Vocal zapnutý.",
                        "🎙 Deep-Vocal on.")
                        : L(a, "🎙 Deep-Vocal vypnutý.",
                                "🎙 Deep-Vocal off."));
                return true;
            }
        }

        // who is calling (announcement test)
        if (f.contains("kto vola") || f.contains("kto mi vola")
                || f.contains("who is calling")
                || f.contains("who's calling")) {
            String caller = a.store.get("last_caller", "");
            String announce = Batch.callerAnnounce(caller, en(a));
            a.reply(announce == null || announce.trim().isEmpty()
                    ? L(a, "📞 Test oznámenia: žiadny zaznamenaný "
                            + "volajúci.", "📞 Announcement test: no "
                            + "recorded caller.")
                    : "📞 " + announce);
            return true;
        }

        // calendar conflicts question
        if ((f.contains("konflikt") && f.contains("kalendar"))
                || f.contains("prekryvaju sa udalosti")
                || f.contains("calendar conflict")) {
            a.reply(calendarConflictsText(a));
            return true;
        }

        // document question
        String docQ = stripPrefix(f, text,
                "v dokumentoch", "v dokumente", "podla dokumentov",
                "in the documents", "in the document",
                "according to the documents");
        if (docQ != null) {
            a.reply(askDocs(a, docQ));
            return true;
        }

        // shopping list show / add
        if ((f.contains("nakupny zoznam") || f.contains("shopping list"))
                && (f.contains("ukaz") || f.contains("zobraz")
                        || f.contains("co mam") || f.contains("show")
                        || f.contains("list") || f.equals("nakupny zoznam")
                        || f.equals("shopping list"))) {
            a.reply(shoppingText(a));
            return true;
        }
        List<String> shopItems = Batch.parseShoppingAdd(text);
        if (shopItems != null && !shopItems.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String item : shopItems) {
                if (item == null || item.trim().isEmpty()) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(addShopping(a, item.trim()));
            }
            if (sb.length() > 0) {
                a.reply(sb.toString());
                return true;
            }
        }

        // named timer
        String[] timer = Batch.parseNamedTimer(text);
        if (timer != null && timer.length >= 2) {
            try {
                a.reply(createNamedTimer(a, timer[0],
                        Long.parseLong(timer[1].trim())));
                return true;
            } catch (Exception ignored) {}
        }

        // per-person fact
        String[] personFact = Batch.parsePersonFact(text);
        if (personFact != null && personFact.length >= 2
                && !personFact[0].trim().isEmpty()
                && !personFact[1].trim().isEmpty()) {
            a.reply(addPersonFact(a, personFact[0].trim(),
                    personFact[1].trim()));
            return true;
        }

        if (f.equals("otvor checklist") || f.equals("open checklist")
                || f.equals("otvor batch") || f.equals("open batch")) {
            a.showScreen("batch");
            return true;
        }
        return false;
    }

    private static Boolean toggleValue(String folded) {
        if (folded.contains("zapni") || folded.contains("zapnut")
                || folded.contains(" on") || folded.endsWith(" on")
                || folded.contains("enable")) {
            return Boolean.TRUE;
        }
        if (folded.contains("vypni") || folded.contains("vypnut")
                || folded.contains(" off") || folded.endsWith(" off")
                || folded.contains("disable")) {
            return Boolean.FALSE;
        }
        return null;
    }

    /** If folded text starts with one of the prefixes, return the
     *  remainder of the original text as the question. */
    private static String stripPrefix(String folded, String original,
                                      String... prefixes) {
        for (String p : prefixes) {
            if (folded.startsWith(p)) {
                String rest = folded.substring(p.length()).trim();
                rest = rest.replaceFirst("^[,:\\-–—]\\s*", "");
                return rest.isEmpty() ? original : rest;
            }
        }
        return null;
    }

    // ================= sensitive confirmation =================

    /** Biometric confirmation when enabled and available; any error
     *  or cancellation falls back to a.confirm (PIN / Voice ID gate
     *  inside). onYes runs only after a real success — never faked. */
    public static void confirmSensitive(MainActivity a, String title,
                                        String message, Runnable onYes) {
        boolean wantBio = a.store.getBool("biometric_confirm", false)
                || a.store.getBool("sentry_face_lock", false);
        if (!wantBio || Build.VERSION.SDK_INT < 28) {
            a.confirmDirect(title, message, onYes);
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.hardware.biometrics.BiometricManager bm =
                        (android.hardware.biometrics.BiometricManager)
                                a.getSystemService(
                                        android.hardware.biometrics
                                                .BiometricManager.class);
                if (bm == null || bm.canAuthenticate()
                        != android.hardware.biometrics.BiometricManager
                                .BIOMETRIC_SUCCESS) {
                    a.confirmDirect(title, message, onYes);
                    return;
                }
            }
            final boolean[] done = {false};
            java.util.concurrent.Executor executor = a.getMainExecutor();
            android.hardware.biometrics.BiometricPrompt prompt =
                    new android.hardware.biometrics.BiometricPrompt
                            .Builder(a)
                            .setTitle(title)
                            .setDescription(message)
                            .setNegativeButton(
                                    L(a, "PIN / Voice ID", "PIN / Voice ID"),
                                    executor,
                                    (dialog, which) -> {
                                        if (!done[0]) {
                                            done[0] = true;
                                            a.confirmDirect(title, message,
                                                    onYes);
                                        }
                                    })
                            .build();
            prompt.authenticate(
                    new android.os.CancellationSignal(), executor,
                    new android.hardware.biometrics.BiometricPrompt
                            .AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(
                                android.hardware.biometrics
                                        .BiometricPrompt
                                        .AuthenticationResult result) {
                            if (!done[0]) {
                                done[0] = true;
                                logActivity(a, L(a,
                                        "Biometrické potvrdenie",
                                        "Biometric confirmation"),
                                        title, "hotové");
                                onYes.run();
                            }
                        }

                        @Override
                        public void onAuthenticationError(int errorCode,
                                                          CharSequence errString) {
                            if (!done[0]) {
                                done[0] = true;
                                // Honest fallback: PIN / Voice ID
                                // dialog. Never auto-yes.
                                a.confirmDirect(title, message, onYes);
                            }
                        }
                        // onAuthenticationFailed: a single bad read;
                        // the prompt stays open for another try.
                    });
        } catch (Exception e) {
            a.confirmDirect(title, message, onYes);
        }
    }

    // ================= app start =================

    /** Once per process from onCreate: resume the checklist after a
     *  restart/limit and run overdue night maintenance. */
    public static void onAppStart(MainActivity a) {
        if (appStartDone) return;
        appStartDone = true;
        try {
            List<Batch.Task> tasks = loadTasks(a);
            int resumed = 0;
            int waiting = 0;
            for (Batch.Task t : tasks) {
                if ("running".equals(t.status)) {
                    t.status = "waiting";
                    resumed++;
                }
                if ("waiting".equals(t.status)
                        || "pending".equals(t.status)) waiting++;
            }
            if (resumed > 0) saveTasks(a, tasks);
            if (waiting > 0) {
                Batch.Task next = Batch.nextPending(tasks, isNightNow());
                StringBuilder sb = new StringBuilder();
                if (resumed > 0) {
                    sb.append(L(a, "Po reštarte som vrátil " + resumed
                            + " bežiacich úloh do fronty. ",
                            "After the restart I returned " + resumed
                            + " running tasks to the queue. "));
                }
                sb.append(L(a, "V checkliste čaká " + waiting
                        + " úloh.", waiting + " tasks are waiting in "
                        + "the checklist."));
                if (next != null) {
                    sb.append(L(a, " Ďalšia: „" + next.title
                            + "“. Povedz „pokračuj v úlohách“ alebo "
                            + "otvor /checklist.",
                            " Next: „" + next.title + "“. Say "
                            + "„continue tasks“ or open /checklist."));
                }
                final String msg = sb.toString();
                a.ui.postDelayed(() -> a.reply(msg), 1200);
                logActivity(a, L(a, "Pokračovanie po štarte",
                        "Resume after start"), waiting
                        + L(a, " čakajúcich úloh", " waiting tasks"),
                        "hotové");
            }
            if (a.store.getBool("night_maint", false)) {
                long last = a.store.getLong("night_maint_last", 0);
                int hour = Calendar.getInstance()
                        .get(Calendar.HOUR_OF_DAY);
                boolean nightOrMorning = hour >= 22 || hour < 9;
                if (nightOrMorning
                        && System.currentTimeMillis() - last
                                > 20L * 3600_000L) {
                    Ext.bg(() -> {
                        // Report lands in night_maint_report for
                        // Two messages; no chat spam at night.
                        runNightMaintenance(a);
                    });
                }
            }
        } catch (Exception ignored) {}
    }

    // ================= rich chat view =================

    /** Table / bars / timeline view for a chat bubble, or null when
     *  the text is plain. */
    public static View richView(MainActivity a, String txt) {
        if (txt == null || txt.trim().isEmpty()) return null;
        try {
            String type = Batch.richType(txt);
            if (type == null || type.isEmpty()
                    || "none".equalsIgnoreCase(type)) {
                return null;
            }
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(a.panelBg(MainActivity.PANEL2,
                    Color.rgb(45, 65, 82)));
            box.setPadding(a.dp(10), a.dp(8), a.dp(10), a.dp(8));
            if ("table".equalsIgnoreCase(type)) {
                List<String[]> rows = Batch.parseTable(txt);
                if (rows == null || rows.isEmpty()) return null;
                for (int r = 0; r < rows.size() && r < 30; r++) {
                    LinearLayout line = a.row();
                    String[] cells = rows.get(r);
                    for (String cell : cells) {
                        TextView t = a.text(cell == null ? "" : cell,
                                13, r == 0 ? a.accent()
                                        : MainActivity.TEXT, r == 0);
                        t.setPadding(a.dp(4), a.dp(3), a.dp(4), a.dp(3));
                        line.addView(t, new LinearLayout.LayoutParams(0,
                                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    }
                    box.addView(line);
                }
                return box;
            }
            if ("bars".equalsIgnoreCase(type)
                    || "bar".equalsIgnoreCase(type)
                    || "chart".equalsIgnoreCase(type)) {
                List<Object[]> bars = Batch.parseBars(txt);
                if (bars == null || bars.isEmpty()) return null;
                for (int i = 0; i < bars.size() && i < 30; i++) {
                    Object[] bar = bars.get(i);
                    String labelText = bar.length > 0 && bar[0] != null
                            ? String.valueOf(bar[0]) : "";
                    double frac = bar.length > 1
                            && bar[1] instanceof Number
                            ? ((Number) bar[1]).doubleValue() : 0;
                    frac = Math.max(0, Math.min(1, frac));
                    LinearLayout line = a.row();
                    TextView label = a.text(labelText, 13,
                            MainActivity.TEXT, false);
                    line.addView(label, new LinearLayout.LayoutParams(
                            a.dp(110),
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    LinearLayout track = new LinearLayout(a);
                    track.setOrientation(LinearLayout.HORIZONTAL);
                    View fill = new View(a);
                    fill.setBackgroundColor(a.accent());
                    float f = (float) Math.max(0.02, frac);
                    track.addView(fill, new LinearLayout.LayoutParams(0,
                            a.dp(14), f));
                    View rest = new View(a);
                    track.addView(rest, new LinearLayout.LayoutParams(0,
                            a.dp(14), 1f - f));
                    line.addView(track, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView val = a.text(Math.round(frac * 100) + " %",
                            13, MainActivity.MUTED, true);
                    val.setPadding(a.dp(6), 0, 0, 0);
                    line.addView(val);
                    box.addView(line);
                }
                return box;
            }
            if ("timeline".equalsIgnoreCase(type)) {
                List<String[]> rows = Batch.parseTable(txt);
                List<String> lines = new ArrayList<>();
                if (rows != null && !rows.isEmpty()) {
                    for (String[] row : rows) {
                        StringBuilder sb = new StringBuilder();
                        for (String cell : row) {
                            if (sb.length() > 0) sb.append(" — ");
                            sb.append(cell == null ? "" : cell);
                        }
                        lines.add(sb.toString());
                    }
                } else {
                    for (String line : txt.split("\n")) {
                        if (!line.trim().isEmpty()) lines.add(line.trim());
                    }
                }
                if (lines.isEmpty()) return null;
                for (int i = 0; i < lines.size() && i < 30; i++) {
                    LinearLayout line = a.row();
                    line.setGravity(Gravity.TOP);
                    TextView dot = a.text(i == lines.size() - 1
                            ? "●" : "●\n│", 13, a.accent(), true);
                    dot.setGravity(Gravity.CENTER_HORIZONTAL);
                    line.addView(dot, new LinearLayout.LayoutParams(
                            a.dp(24),
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    TextView t = a.text(lines.get(i), 13,
                            MainActivity.TEXT, false);
                    t.setPadding(0, 0, 0, a.dp(6));
                    line.addView(t, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    box.addView(line);
                }
                return box;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

}
