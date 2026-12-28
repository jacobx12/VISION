package sk.vision.assistant;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local storage: settings, Cerebro memory facts, chat history,
 *  reminders, routines and the outcome log. Everything stays on device. */
public final class Store {
    private static final String PREF = "ultron_store";
    private final SharedPreferences sp;

    public Store(Context c) {
        sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    // ---------- settings ----------
    public String get(String k, String def) { return sp.getString(k, def); }
    public boolean getBool(String k, boolean def) { return sp.getBoolean(k, def); }
    public int getInt(String k, int def) { return sp.getInt(k, def); }
    public void put(String k, String v) { sp.edit().putString(k, v).apply(); }
    public void putBool(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    public void putInt(String k, int v) { sp.edit().putInt(k, v).apply(); }
    public long getLong(String k, long def) { return sp.getLong(k, def); }
    public void putLong(String k, long v) { sp.edit().putLong(k, v).apply(); }
    public void remove(String k) { sp.edit().remove(k).apply(); }
    /** Synchronous variants for OAuth pending state that must survive
     *  a process kill while Používateľ is in the browser (v3.5). */
    public void putSync(String k, String v) { sp.edit().putString(k, v).commit(); }
    public void putLongSync(String k, long v) { sp.edit().putLong(k, v).commit(); }
    public void removeSync(String k) { sp.edit().remove(k).commit(); }
    public boolean contains(String k) { return sp.contains(k); }

    /** Generic JSON array storage for v2.0 features. */
    public org.json.JSONArray jsonArray(String key) {
        try { return new org.json.JSONArray(sp.getString(key, "[]")); }
        catch (Exception e) { return new org.json.JSONArray(); }
    }
    public void putJsonArray(String key, org.json.JSONArray a) {
        sp.edit().putString(key, a.toString()).apply();
    }
    public org.json.JSONObject jsonObject(String key) {
        try { return new org.json.JSONObject(sp.getString(key, "{}")); }
        catch (Exception e) { return new org.json.JSONObject(); }
    }
    public void putJsonObject(String key, org.json.JSONObject o) {
        sp.edit().putString(key, o.toString()).apply();
    }

    /** UI/conversation language: "sk", "en" or "auto". */
    public String language() { return get("language", "auto"); }
    public String lastLang() { return get("last_lang", "sk"); }

    public String assistantName() { return "VISION"; }
    public String userName() { return get("user_name", "Používateľ"); }
    public String city() { return get("city", "Bratislava"); }
    public String mode() { return get("mode", "normal"); }
    public boolean accentCyan() { return getBool("accent_cyan", true); }
    public boolean voiceOn() { return getBool("voice_on", true); }
    public boolean hasGeminiKey() { return sp.contains("gemini_key_enc"); }

    public boolean inQuietHours() {
        int from = getInt("quiet_from", 22);
        int to = getInt("quiet_to", 7);
        int h = new Date().getHours();
        if (from == to) return false;
        if (from < to) return h >= from && h < to;
        return h >= from || h < to;
    }

    // ---------- Cerebro memory facts ----------
    public static final class Fact {
        public long id; public String text; public long time; public String kind;
        Fact(long id, String text, long time, String kind) {
            this.id = id; this.text = text; this.time = time; this.kind = kind;
        }
    }

    public List<Fact> facts() {
        List<Fact> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("facts", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Fact(o.optLong("id"), o.optString("text"),
                        o.optLong("time"), o.optString("kind", "fakt")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void saveFacts(List<Fact> list) {
        try {
            JSONArray a = new JSONArray();
            for (Fact f : list) {
                JSONObject o = new JSONObject();
                o.put("id", f.id); o.put("text", f.text);
                o.put("time", f.time); o.put("kind", f.kind);
                a.put(o);
            }
            sp.edit().putString("facts", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    public Fact addFact(String text, String kind) {
        List<Fact> list = facts();
        Fact f = new Fact(System.currentTimeMillis(), text.trim(),
                System.currentTimeMillis(), kind);
        list.add(0, f);
        saveFacts(list);
        return f;
    }

    public Fact removeFact(long id) {
        List<Fact> list = facts();
        Fact removed = null;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id == id) { removed = list.remove(i); break; }
        }
        if (removed != null) saveFacts(list);
        return removed;
    }

    /** 8.12 D6: replace the text of the first fact whose folded
     *  text equals the folded old text (the Cerebro-panel correction
     *  must apply to the chat's fact list too — one fact set). */
    public boolean correctFactText(String oldText, String newText) {
        if (oldText == null || newText == null || newText.trim().isEmpty()) return false;
        String folded = Commands.fold(oldText);
        List<Fact> list = facts();
        for (Fact f : list) {
            if (Commands.fold(f.text).equals(folded)) {
                f.text = newText.trim();
                saveFacts(list);
                return true;
            }
        }
        return false;
    }

    /** 8.12 D6: remove the first fact whose folded text matches. */
    public Fact removeFactByText(String text) {
        if (text == null) return null;
        String folded = Commands.fold(text);
        List<Fact> list = facts();
        for (int i = 0; i < list.size(); i++) {
            if (Commands.fold(list.get(i).text).equals(folded)) {
                Fact removed = list.remove(i);
                saveFacts(list);
                return removed;
            }
        }
        return null;
    }

    public void restoreFact(Fact f) {
        if (f == null) return;
        List<Fact> list = facts();
        list.add(0, f);
        saveFacts(list);
    }

    public void clearFacts() { sp.edit().remove("facts").apply(); }

    public String factsForAi(int max) {
        List<Fact> list = facts();
        StringBuilder sb = new StringBuilder();
        int n = Math.min(max, list.size());
        for (int i = 0; i < n; i++) sb.append("- ").append(list.get(i).text).append('\n');
        return sb.toString();
    }

    // ---------- chat history ----------
    public static final class Msg {
        public boolean mine; public String text; public long time;
        Msg(boolean mine, String text, long time) {
            this.mine = mine; this.text = text; this.time = time;
        }
    }

    public List<Msg> history() {
        List<Msg> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("history", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Msg(o.optBoolean("mine"), o.optString("text"), o.optLong("time")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void addHistory(boolean mine, String text) {
        List<Msg> list = history();
        list.add(new Msg(mine, text, System.currentTimeMillis()));
        while (list.size() > 200) list.remove(0);
        try {
            JSONArray a = new JSONArray();
            for (Msg m : list) {
                JSONObject o = new JSONObject();
                o.put("mine", m.mine); o.put("text", m.text); o.put("time", m.time);
                a.put(o);
            }
            sp.edit().putString("history", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    public void clearHistory() { sp.edit().remove("history").apply(); }

    // ---------- reminders ----------
    public static final class Reminder {
        public long id; public String text; public long triggerAt; public boolean timer;
        Reminder(long id, String text, long triggerAt, boolean timer) {
            this.id = id; this.text = text; this.triggerAt = triggerAt; this.timer = timer;
        }
    }

    public List<Reminder> reminders() {
        List<Reminder> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("reminders", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Reminder(o.optLong("id"), o.optString("text"),
                        o.optLong("at"), o.optBoolean("timer")));
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, (x, y) -> Long.compare(x.triggerAt, y.triggerAt));
        return out;
    }

    private void saveReminders(List<Reminder> list) {
        try {
            JSONArray a = new JSONArray();
            for (Reminder r : list) {
                JSONObject o = new JSONObject();
                o.put("id", r.id); o.put("text", r.text);
                o.put("at", r.triggerAt); o.put("timer", r.timer);
                a.put(o);
            }
            sp.edit().putString("reminders", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    public Reminder addReminder(String text, long triggerAt, boolean timer) {
        List<Reminder> list = reminders();
        Reminder r = new Reminder(System.currentTimeMillis(), text, triggerAt, timer);
        list.add(r);
        saveReminders(list);
        return r;
    }

    public Reminder removeReminder(long id) {
        List<Reminder> list = reminders();
        Reminder removed = null;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id == id) { removed = list.remove(i); break; }
        }
        if (removed != null) saveReminders(list);
        return removed;
    }

    public void restoreReminder(Reminder r) {
        if (r == null) return;
        List<Reminder> list = reminders();
        list.add(r);
        saveReminders(list);
    }

    public void prunePastReminders() {
        long now = System.currentTimeMillis();
        List<Reminder> list = reminders();
        boolean changed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).triggerAt < now - 60000) { list.remove(i); changed = true; }
        }
        if (changed) saveReminders(list);
    }

    // ---------- outcome log ----------
    public void log(String status, String text) {
        try {
            JSONArray a = new JSONArray(sp.getString("log", "[]"));
            JSONObject o = new JSONObject();
            o.put("time", System.currentTimeMillis());
            o.put("status", status);
            o.put("text", text);
            JSONArray b = new JSONArray();
            b.put(o);
            for (int i = 0; i < a.length() && i < 99; i++) b.put(a.get(i));
            sp.edit().putString("log", b.toString()).apply();
        } catch (Exception ignored) {}
    }

    public String logText() {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat df = new SimpleDateFormat("dd.MM. HH:mm", Locale.forLanguageTag("sk"));
        try {
            JSONArray a = new JSONArray(sp.getString("log", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                sb.append(df.format(new Date(o.optLong("time"))))
                  .append("  [").append(o.optString("status")).append("]  ")
                  .append(o.optString("text")).append('\n');
            }
        } catch (Exception ignored) {}
        return sb.length() == 0 ? "Zatiaľ žiadne záznamy." : sb.toString();
    }

    // ---------- business projects ----------
    public static final class Project {
        public long id; public String title; public boolean done; public long created;
        Project(long id, String title, boolean done, long created) {
            this.id = id; this.title = title; this.done = done; this.created = created;
        }
    }

    public List<Project> projects() {
        List<Project> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("projects", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Project(o.optLong("id"), o.optString("title"),
                        o.optBoolean("done"), o.optLong("created")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void saveProjects(List<Project> list) {
        try {
            JSONArray a = new JSONArray();
            for (Project pr : list) {
                JSONObject o = new JSONObject();
                o.put("id", pr.id); o.put("title", pr.title);
                o.put("done", pr.done); o.put("created", pr.created);
                a.put(o);
            }
            sp.edit().putString("projects", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    public Project addProject(String title) {
        List<Project> list = projects();
        Project pr = new Project(System.currentTimeMillis(), title.trim(), false,
                System.currentTimeMillis());
        list.add(0, pr);
        saveProjects(list);
        return pr;
    }

    public void toggleProject(long id) {
        List<Project> list = projects();
        for (Project pr : list) if (pr.id == id) pr.done = !pr.done;
        saveProjects(list);
    }

    public Project removeProject(long id) {
        List<Project> list = projects();
        Project removed = null;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id == id) { removed = list.remove(i); break; }
        }
        if (removed != null) saveProjects(list);
        return removed;
    }

    public void restoreProject(Project pr) {
        if (pr == null) return;
        List<Project> list = projects();
        list.add(0, pr);
        saveProjects(list);
    }

    public String businessGoal() { return get("business_goal", ""); }
    public boolean formal() { return getBool("formal", true); }

    // ---------- away task queue ----------
    public static final class AwayTask {
        public long id; public String text; public String status; public String result;
        public long created;
        AwayTask(long id, String text, String status, String result, long created) {
            this.id = id; this.text = text; this.status = status;
            this.result = result; this.created = created;
        }
    }

    public List<AwayTask> awayTasks() {
        List<AwayTask> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("away_tasks", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new AwayTask(o.optLong("id"), o.optString("text"),
                        o.optString("status", "čaká"), o.optString("result"),
                        o.optLong("created")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void saveAwayTasks(List<AwayTask> list) {
        try {
            JSONArray a = new JSONArray();
            for (AwayTask t : list) {
                JSONObject o = new JSONObject();
                o.put("id", t.id); o.put("text", t.text); o.put("status", t.status);
                o.put("result", t.result); o.put("created", t.created);
                a.put(o);
            }
            sp.edit().putString("away_tasks", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    public AwayTask addAwayTask(String text) {
        List<AwayTask> list = awayTasks();
        AwayTask t = new AwayTask(System.currentTimeMillis(), text.trim(), "čaká", "",
                System.currentTimeMillis());
        list.add(0, t);
        while (list.size() > 30) list.remove(list.size() - 1);
        saveAwayTasks(list);
        return t;
    }

    public void updateAwayTask(long id, String status, String result) {
        List<AwayTask> list = awayTasks();
        for (AwayTask t : list) {
            if (t.id == id) { t.status = status; t.result = result; }
        }
        saveAwayTasks(list);
    }

    public void removeAwayTask(long id) {
        List<AwayTask> list = awayTasks();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id == id) list.remove(i);
        }
        saveAwayTasks(list);
    }

    // ---------- export / import (bez API kľúča) ----------
    // 6.5: ALLOWLIST (BackupPolicy). Only named settings and
    // user-content arrays leave the phone; gallery, team board,
    // connector caches, location, e-mail, OAuth verifier/state,
    // pin material, secret notes and logs never do. Import
    // accepts exactly the same set.
    public String exportJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("app", "Ultron");
            o.put("version", 1);
            o.put("assistant_name", assistantName());
            o.put("user_name", userName());
            o.put("city", city());
            o.put("mode", mode());
            o.put("accent_cyan", accentCyan());
            o.put("voice_on", voiceOn());
            o.put("facts", new JSONArray(sp.getString("facts", "[]")));
            o.put("reminders", new JSONArray(sp.getString("reminders", "[]")));
            o.put("routine_on", getBool("routine_on", false));
            o.put("routine_hour", getInt("routine_hour", 7));
            o.put("routine_min", getInt("routine_min", 30));
            o.put("quiet_from", getInt("quiet_from", 22));
            o.put("quiet_to", getInt("quiet_to", 7));
            o.put("projects", new JSONArray(sp.getString("projects", "[]")));
            o.put("business_goal", businessGoal());
            o.put("formal", formal());
            o.put("version", 3);
            o.put("app_version", AppVersion.NAME);
            o.put("language", language());
            for (String k : BackupPolicy.CONTENT_KEYS) {
                try { o.put(k, new JSONArray(sp.getString(k, "[]"))); }
                catch (Exception ignored) {}
            }
            // settings snapshot: allowlisted preferences only
            JSONObject settings = new JSONObject();
            for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                String k = e.getKey();
                if (!BackupPolicy.settingAllowed(k)) continue;
                Object v = e.getValue();
                if (v instanceof String || v instanceof Boolean
                        || v instanceof Integer || v instanceof Long) {
                    settings.put(k, v);
                }
            }
            o.put("settings", settings);
            return o.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public boolean importJson(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!"Ultron".equals(o.optString("app"))) return false;
            SharedPreferences.Editor e = sp.edit();
            e.putString("assistant_name", o.optString("assistant_name", "Ultron"));
            e.putString("user_name", o.optString("user_name", "Používateľ"));
            e.putString("city", o.optString("city", "Bratislava"));
            e.putString("mode", o.optString("mode", "normal"));
            e.putBoolean("accent_cyan", o.optBoolean("accent_cyan", false));
            e.putBoolean("voice_on", o.optBoolean("voice_on", true));
            if (o.has("facts")) e.putString("facts", o.getJSONArray("facts").toString());
            if (o.has("reminders")) e.putString("reminders", o.getJSONArray("reminders").toString());
            e.putBoolean("routine_on", o.optBoolean("routine_on", false));
            e.putInt("routine_hour", o.optInt("routine_hour", 7));
            e.putInt("routine_min", o.optInt("routine_min", 30));
            e.putInt("quiet_from", o.optInt("quiet_from", 22));
            e.putInt("quiet_to", o.optInt("quiet_to", 7));
            if (o.has("projects")) e.putString("projects", o.getJSONArray("projects").toString());
            e.putString("business_goal", o.optString("business_goal", ""));
            e.putBoolean("formal", o.optBoolean("formal", true));
            if (o.has("language")) e.putString("language", o.optString("language", "auto"));
            for (String k : BackupPolicy.CONTENT_KEYS) {
                if (o.has(k)) {
                    try { e.putString(k, o.getJSONArray(k).toString()); }
                    catch (Exception ignored) {}
                }
            }
            JSONObject settings = o.optJSONObject("settings");
            if (settings != null) {
                java.util.Iterator<String> it = settings.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (!BackupPolicy.settingAllowed(k)) continue;
                    Object v = settings.opt(k);
                    if (v instanceof String) e.putString(k, (String) v);
                    else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                    else if (v instanceof Integer) e.putInt(k, (Integer) v);
                    else if (v instanceof Long) e.putLong(k, (Long) v);
                }
            }
            e.apply();
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
