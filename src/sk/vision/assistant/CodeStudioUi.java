package sk.vision.assistant;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** VISION 7.3 Code Studio screen: PC projects, staged edits and approved test profiles. */
public final class CodeStudioUi {
    private CodeStudioUi() {}
    private static volatile CodeStudioApiClient activeClient;
    private static volatile String currentProject = "";
    private static volatile String currentPath = "";
    private static volatile String currentHash = "";
    private static volatile EditText editor;
    private static volatile TextView statusView;
    private static volatile TextView outputView;
    private static volatile String activeExecution = "";

    public static void close() {
        CodeStudioApiClient client = activeClient;
        activeClient = null;
        if (client != null) client.close();
        editor = null; statusView = null; outputView = null;
        activeExecution = "";
    }

    private static CodeStudioApiClient client(MainActivity a) {
        CodeStudioApiClient found = activeClient;
        if (found != null) return found;
        synchronized (CodeStudioUi.class) {
            found = activeClient;
            if (found == null) {
                found = VisionPcConnection.client(a, a.store);
                activeClient = found;
            }
        }
        return found;
    }

    private static boolean visible(MainActivity a) {
        return a != null && !a.isFinishing() && "code".equals(a.currentScreen);
    }

    private static void setStatus(MainActivity a, String message) {
        if (!visible(a)) return;
        a.ui.post(() -> { if (visible(a) && statusView != null) statusView.setText(message); });
    }

    private static void setOutput(MainActivity a, String message) {
        if (!visible(a)) return;
        a.ui.post(() -> { if (visible(a) && outputView != null) outputView.setText(message); });
    }

    private static void postError(MainActivity a, String message) {
        setStatus(a, "Chyba: " + (message == null ? "neznáma chyba" : message));
    }

    public static void build(MainActivity a) {
        close();
        LinearLayout head = a.card("VISION CODE STUDIO");
        head.addView(a.text("Tvorba projektov na PC · súbory · schvaľované zmeny · testy a build kontroly",
                12, MainActivity.MUTED, false));
        a.content.addView(head);

        if (!VisionPcConnection.paired(a, a.store)) {
            buildPairing(a);
            return;
        }
        LinearLayout connection = a.card("PC PRACOVNÉ PROSTREDIE");
        String pcName = VisionPcConnection.name(a.store);
        connection.addView(a.text("Pripojené: " + (pcName.isEmpty() ? "VISION PC" : pcName)
                + " · " + VisionPcConnection.host(a.store), 13, MainActivity.TEXT, true));
        connection.addView(a.text("PC vykonáva buildy a testy. Telefón slúži na zadávanie úloh, úpravu súborov a schvaľovanie.",
                12, MainActivity.MUTED, false));
        LinearLayout connectionRow = a.row();
        Button refresh = a.button("Obnoviť projekty", true);
        refresh.setOnClickListener(v -> loadProjects(a));
        connectionRow.addView(refresh);
        Button unpair = a.button("Odpojiť PC", false);
        unpair.setOnClickListener(v -> new AlertDialog.Builder(a)
                .setTitle("Odpojiť VISION PC?")
                .setMessage("Odstráni sa uložený token z telefónu. PC súbory zostanú nedotknuté.")
                .setPositiveButton("Odpojiť", (d, w) -> {
                    VisionPcConnection.unpair(a, a.store);
                    close(); build(a);
                }).setNegativeButton("Zrušiť", null).show());
        connectionRow.addView(unpair);
        connection.addView(connectionRow);
        a.content.addView(connection);

        LinearLayout create = a.card("NOVÝ PROJEKT");
        EditText name = a.input("Názov projektu", "");
        create.addView(name);
        LinearLayout createRow = a.row();
        Button python = a.button("Python projekt", true);
        python.setOnClickListener(v -> createProject(a, name.getText().toString(), "python"));
        createRow.addView(python);
        Button web = a.button("Web projekt", false);
        web.setOnClickListener(v -> createProject(a, name.getText().toString(), "web"));
        createRow.addView(web);
        create.addView(createRow);
        a.content.addView(create);

        LinearLayout projects = a.card("MOJE PROJEKTY");
        projects.addView(a.text("Načítavam projekty z PC…", 12, MainActivity.MUTED, false));
        a.content.addView(projects);
        loadProjects(a);

        String saved = a.store.get("vision_code_project", "");
        if (!saved.isEmpty()) selectProject(a, saved);
    }

    private static void buildPairing(MainActivity a) {
        LinearLayout card = a.card("SPÁROVAŤ VISION PC");
        card.addView(a.text("Na počítači spusti VISION PC a opíš LAN adresu a jednorazový 6-miestny párovací kód z konzoly.",
                13, MainActivity.MUTED, false));
        EditText host = a.input("IP adresa PC, napr. 192.168.1.25:8766", a.store.get("vision_pc_last_host", ""));
        EditText code = a.input("Párovací kód", "");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        card.addView(host); card.addView(code);
        Button pair = a.button("🔗 Spárovať PC", true);
        pair.setOnClickListener(v -> {
            String hostValue = host.getText().toString().trim();
            String codeValue = code.getText().toString().trim();
            pair.setEnabled(false);
            setStatus(a, "Spájam sa s VISION PC…");
            new Thread(() -> {
                try {
                    JSONObject result = VisionPcConnection.pair(a, a.store, hostValue, codeValue);
                    a.ui.post(() -> {
                        if (!visible(a)) return;
                        a.store.put("vision_pc_last_host", hostValue);
                        a.toast("VISION PC spárované: " + result.optString("name", "PC"));
                        build(a);
                    });
                } catch (Exception ex) {
                    a.ui.post(() -> {
                        if (!visible(a)) return;
                        pair.setEnabled(true);
                        new AlertDialog.Builder(a).setTitle("Párovanie zlyhalo")
                                .setMessage(ex.getMessage() == null ? "Skontroluj IP, kód a Wi-Fi." : ex.getMessage())
                                .setPositiveButton("OK", null).show();
                    });
                }
            }, "vision-pc-pair").start();
        });
        card.addView(pair);
        card.addView(a.text("Bezpečnosť: páruj iba svoje PC v dôveryhodnej súkromnej Wi-Fi. Port 8766 nesmie byť presmerovaný do internetu.",
                11, MainActivity.MUTED, false));
        a.content.addView(card);
        statusView = a.text("PC zatiaľ nie je pripojené.", 12, MainActivity.MUTED, false);
        a.content.addView(statusView);
    }

    private static void createProject(MainActivity a, String name, String template) {
        if (name == null || name.trim().length() < 2) { a.toast("Zadaj názov projektu."); return; }
        setStatus(a, "Vytváram projekt na PC…");
        try {
            client(a).createProject(name.trim(), template, new CodeStudioApiClient.Callback() {
                public void onSuccess(String json) {
                    try {
                        JSONObject project = new JSONObject(json).getJSONObject("project");
                        String id = project.optString("id", "");
                        a.ui.post(() -> { if (visible(a)) { a.store.put("vision_code_project", id); a.toast("Projekt vytvorený."); build(a); } });
                    } catch (Exception ex) { postError(a, ex.getMessage()); }
                }
                public void onError(String error) { postError(a, error); }
            });
        } catch (Exception ex) { postError(a, ex.getMessage()); }
    }

    private static void loadProjects(MainActivity a) {
        try {
            client(a).getProjects(new CodeStudioApiClient.Callback() {
                public void onSuccess(String json) {
                    try {
                        JSONArray projects = new JSONObject(json).optJSONArray("projects");
                        a.ui.post(() -> {
                            if (!visible(a)) return;
                            LinearLayout list = a.card("MOJE PROJEKTY");
                            if (projects == null || projects.length() == 0) {
                                list.addView(a.text("Zatiaľ nemáš vytvorený projekt. Začni Python alebo Web projektom.", 12, MainActivity.MUTED, false));
                            } else {
                                for (int i = 0; i < projects.length(); i++) {
                                    JSONObject p = projects.optJSONObject(i);
                                    if (p == null) continue;
                                    final String id = p.optString("id", "");
                                    String label = p.optString("name", id) + " · " + p.optString("template", "")
                                            + " · " + p.optInt("file_count", 0) + " súborov";
                                    Button open = a.button("📁 " + label, false);
                                    open.setOnClickListener(v -> selectProject(a, id));
                                    list.addView(open);
                                }
                            }
                            a.content.addView(list);
                        });
                    } catch (Exception ex) { postError(a, ex.getMessage()); }
                }
                public void onError(String error) { postError(a, error); }
            });
        } catch (Exception ex) { postError(a, ex.getMessage()); }
    }

    private static void selectProject(MainActivity a, String projectId) {
        if (projectId == null || projectId.isEmpty()) return;
        currentProject = projectId;
        a.store.put("vision_code_project", projectId);
        setStatus(a, "Načítavam súbory projektu…");
        try {
            client(a).getTree(projectId, new CodeStudioApiClient.Callback() {
                public void onSuccess(String json) {
                    try {
                        JSONArray tree = new JSONObject(json).optJSONArray("tree");
                        a.ui.post(() -> {
                            if (!visible(a)) return;
                            LinearLayout card = a.card("SÚBORY · " + projectId);
                            if (tree == null || tree.length() == 0) card.addView(a.text("Projekt je prázdny.", 12, MainActivity.MUTED, false));
                            else for (int i = 0; i < tree.length(); i++) {
                                JSONObject item = tree.optJSONObject(i);
                                if (item == null || !"file".equals(item.optString("type"))) continue;
                                final String path = item.optString("path", "");
                                Button file = a.button("▤ " + path + " · " + item.optLong("size") + " B", false);
                                file.setOnClickListener(v -> openFile(a, projectId, path));
                                card.addView(file);
                            }
                            Button back = a.button("← Projekty", false);
                            back.setOnClickListener(v -> build(a));
                            card.addView(back);
                            a.content.addView(card);
                            if (statusView != null) statusView.setText("Projekt načítaný: " + projectId);
                        });
                    } catch (Exception ex) { postError(a, ex.getMessage()); }
                }
                public void onError(String error) { postError(a, error); }
            });
        } catch (Exception ex) { postError(a, ex.getMessage()); }
    }

    private static void openFile(MainActivity a, String projectId, String path) {
        setStatus(a, "Načítavam " + path + "…");
        try {
            client(a).readFile(projectId, path, new CodeStudioApiClient.Callback() {
                public void onSuccess(String json) {
                    try {
                        JSONObject file = new JSONObject(json).getJSONObject("file");
                        String content = file.optString("content", "");
                        String hash = file.optString("sha256", "");
                        a.ui.post(() -> { if (visible(a)) showEditor(a, projectId, path, content, hash); });
                    } catch (Exception ex) { postError(a, ex.getMessage()); }
                }
                public void onError(String error) { postError(a, error); }
            });
        } catch (Exception ex) { postError(a, ex.getMessage()); }
    }

    private static void showEditor(MainActivity a, String projectId, String path, String content, String hash) {
        currentProject = projectId; currentPath = path; currentHash = hash;
        LinearLayout card = a.card("EDITOR · " + path);
        card.addView(a.text("Úpravy sa najprv odložia ako návrh. Do projektu sa zapíšu až po tvojom schválení.",
                11, MainActivity.MUTED, false));
        EditText edit = a.input("Obsah súboru", content);
        edit.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setMinLines(12);
        edit.setHorizontallyScrolling(false);
        editor = edit;
        card.addView(edit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.dp(280)));
        Button stage = a.button("Navrhnúť uloženie", true);
        stage.setOnClickListener(v -> stageWrite(a, projectId, path, edit.getText().toString(), hash));
        card.addView(stage);
        LinearLayout checks = a.row();
        Button validate = a.button("Statická kontrola", false);
        validate.setOnClickListener(v -> runProfile(a, projectId, path.endsWith(".html") ? "web_validate" : "python_compile", false));
        checks.addView(validate);
        Button tests = a.button("Spustiť testy", false);
        tests.setOnClickListener(v -> runProfile(a, projectId, "python_unittest", true));
        checks.addView(tests);
        card.addView(checks);
        Button run = a.button("Spustiť main.py", false);
        run.setOnClickListener(v -> runProfile(a, projectId, "python_main", true));
        card.addView(run);
        Button back = a.button("← Súbory projektu", false);
        back.setOnClickListener(v -> selectProject(a, projectId));
        card.addView(back);
        a.content.addView(card);
        statusView = a.text("Načítané · SHA-256 " + hash, 11, MainActivity.MUTED, false);
        a.content.addView(statusView);
        outputView = a.text("Výstup testov sa zobrazí tu.", 11, MainActivity.TEXT, false);
        a.content.addView(outputView);
    }

    private static void stageWrite(MainActivity a, String project, String path, String content, String hash) {
        setStatus(a, "Vytváram návrh zmeny…");
        try {
            client(a).stageWrite(project, path, content, hash, new CodeStudioApiClient.Callback() {
                public void onSuccess(String json) {
                    try {
                        JSONObject change = new JSONObject(json).getJSONObject("change");
                        String id = change.optString("id", "");
                        a.ui.post(() -> {
                            if (!visible(a)) return;
                            new AlertDialog.Builder(a).setTitle("Návrh zmeny pripravený")
                                    .setMessage(path + "\n\nVeľkosť: " + change.optInt("size") + " B\nSHA-256: " + change.optString("new_hash")
                                            + "\n\nSchváliť zápis súboru do PC projektu?")
                                    .setPositiveButton("Schváliť zápis", (d, w) -> approveChange(a, id, project, path))
                                    .setNegativeButton("Zamietnuť", (d, w) -> rejectChange(a, id)).show();
                        });
                    } catch (Exception ex) { postError(a, ex.getMessage()); }
                }
                public void onError(String error) { postError(a, error); }
            });
        } catch (Exception ex) { postError(a, ex.getMessage()); }
    }

    private static void approveChange(MainActivity a, String id, String project, String path) {
        try { client(a).approveChange(id, new CodeStudioApiClient.Callback() {
            public void onSuccess(String json) { setStatus(a, "Zmena schválená a zapísaná. Znovu načítavam súbor…"); openFile(a, project, path); }
            public void onError(String error) { postError(a, error); }
        }); } catch (Exception ex) { postError(a, ex.getMessage()); }
    }
    private static void rejectChange(MainActivity a, String id) {
        try { client(a).rejectChange(id, new CodeStudioApiClient.Callback() {
            public void onSuccess(String json) { setStatus(a, "Návrh zmeny bol zamietnutý. Projekt zostal nezmenený."); }
            public void onError(String error) { postError(a, error); }
        }); } catch (Exception ex) { postError(a, ex.getMessage()); }
    }

    private static void runProfile(MainActivity a, String project, String profile, boolean executesCode) {
        String label = "web_validate".equals(profile) ? "HTML kontrola" : "python_compile".equals(profile) ? "Kontrola syntaxe" : "python_unittest".equals(profile) ? "Python unit testy" : "Spustenie main.py";
        try {
            client(a).planExecution(project, profile, 90, new CodeStudioApiClient.Callback() {
                public void onSuccess(String json) {
                    try {
                        JSONObject plan = new JSONObject(json).getJSONObject("execution");
                        String id = plan.optString("id", "");
                        String warning = plan.optString("warning", "");
                        a.ui.post(() -> {
                            if (!visible(a)) return;
                            AlertDialog.Builder dialog = new AlertDialog.Builder(a)
                                    .setTitle("Schváliť: " + label)
                                    .setMessage(warning + "\n\nPokračovať?")
                                    .setPositiveButton("Schváliť", (d, w) -> approveExecution(a, id, executesCode))
                                    .setNegativeButton("Zamietnuť", (d, w) -> rejectExecution(a, id));
                            dialog.show();
                        });
                    } catch (Exception ex) { postError(a, ex.getMessage()); }
                }
                public void onError(String error) { postError(a, error); }
            });
        } catch (Exception ex) { postError(a, ex.getMessage()); }
    }

    private static void approveExecution(MainActivity a, String id, boolean confirmsCode) {
        activeExecution = id;
        setStatus(a, "Schválené. Spúšťam vykonávanie na PC…");
        try { client(a).approveExecution(id, confirmsCode, new CodeStudioApiClient.Callback() {
            public void onSuccess(String json) { pollExecution(a, id, 0); }
            public void onError(String error) { postError(a, error); }
        }); } catch (Exception ex) { postError(a, ex.getMessage()); }
    }
    private static void rejectExecution(MainActivity a, String id) {
        try { client(a).rejectExecution(id, new CodeStudioApiClient.Callback() {
            public void onSuccess(String json) { setStatus(a, "Vykonanie zamietnuté."); }
            public void onError(String error) { postError(a, error); }
        }); } catch (Exception ex) { postError(a, ex.getMessage()); }
    }
    private static void pollExecution(MainActivity a, String id, int attempt) {
        if (!visible(a) || !id.equals(activeExecution)) return;
        if (attempt > 120) { setStatus(a, "Sledovanie vypršalo. Výsledok zostáva v histórii PC."); return; }
        try { client(a).getExecutions(new CodeStudioApiClient.Callback() {
            public void onSuccess(String json) {
                try {
                    JSONArray items = new JSONObject(json).optJSONArray("executions");
                    JSONObject found = null;
                    if (items != null) for (int i = 0; i < items.length(); i++) {
                        JSONObject item = items.optJSONObject(i);
                        if (item != null && id.equals(item.optString("id"))) { found = item; break; }
                    }
                    final JSONObject result = found;
                    a.ui.post(() -> {
                        if (!visible(a) || !id.equals(activeExecution) || result == null) return;
                        String status = result.optString("status", "running");
                        if (status.equals("passed") || status.equals("failed") || status.equals("cancelled") || status.equals("timed_out")) {
                            activeExecution = "";
                            if (outputView != null) outputView.setText(result.optString("output", result.optString("error", "Bez výstupu.")));
                            if (statusView != null) statusView.setText("Výsledok: " + status + " · návratový kód " + result.optInt("return_code", -1));
                        } else {
                            if (statusView != null) statusView.setText("PC vykonáva: " + status + " · " + result.optString("label", ""));
                            a.ui.postDelayed(() -> pollExecution(a, id, attempt + 1), 900);
                        }
                    });
                } catch (Exception ex) { postError(a, ex.getMessage()); }
            }
            public void onError(String error) { postError(a, error); }
        }); } catch (Exception ex) { postError(a, ex.getMessage()); }
    }
}
