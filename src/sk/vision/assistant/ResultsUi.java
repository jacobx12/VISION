package sk.vision.assistant;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 5.9 Výsledky/Galéria screen.
 *
 *  the user's team created a page proposal in 5.8 but had nowhere
 *  to open and test it. From 5.9 every team / creative result
 *  (page proposal, HTML draft, text proposal, Dve správy
 *  report) is saved locally here with date + title: history
 *  list, detail, in-app page preview (WebView, JavaScript
 *  OFF, network blocked, local HTML only), HTML export via
 *  share / SAF, text sharing and delete with confirmation.
 *  Results from before 5.9 (last team result, saved page
 *  drafts) are imported once on first opening — lazily here,
 *  never on app startup. Nothing is published or sent
 *  anywhere without Používateľ tapping share/export himself. */
public final class ResultsUi {
    private ResultsUi() {}

    static final int REQ_EXPORT_HTML = 507;
    static String pendingExportHtml = "";
    static String pendingExportTitle = "";
    // 6.4 code export: any section (.html/.css/.js/.txt)
    static String pendingExportName = "";
    static String pendingExportType = "text/html";

    static boolean en(MainActivity a) { return "en".equals(a.uiLang()); }
    static String L(MainActivity a, String sk, String en) {
        return en(a) ? en : sk;
    }

    // ---------- storage (new keys only: results_gallery,
    //            results_seeded — migration adds, never removes)
    static JSONArray all(MainActivity a) {
        return a.store.jsonArray("results_gallery");
    }

    /** Save a result; returns its id (existing id when the same
     *  content is already in the gallery). Safe from any
     *  thread; never throws into the caller. */
    public static synchronized long save(MainActivity a, String kind,
            String title, String text, String html, String source) {
        try {
            String body = Results.clip(text == null ? "" : text.trim(),
                    Results.MAX_TEXT);
            String doc = Results.clip(html == null ? "" : html.trim(),
                    Results.MAX_HTML);
            if (doc.isEmpty()) doc = Results.extractHtml(body);
            if (body.isEmpty() && doc.isEmpty()) return -1;
            if (body.isEmpty()) body = doc;
            String fp = Results.fingerprint(kind, body, doc);
            JSONArray arr = all(a);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && fp.equals(o.optString("fp"))) {
                    return o.optLong("id");
                }
            }
            long id = System.currentTimeMillis();
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("time", id);
            o.put("kind", kind == null ? Results.KIND_TEXT : kind);
            o.put("title", Results.titleFrom(title,
                    Results.kindLabel(kind, en(a))));
            o.put("text", body);
            o.put("html", doc);
            o.put("source", source == null ? "" : source);
            o.put("fp", fp);
            JSONArray kept = new JSONArray();
            kept.put(o);
            for (int i = 0; i < arr.length()
                    && kept.length() < Results.MAX_ENTRIES; i++) {
                kept.put(arr.get(i));
            }
            a.store.putJsonArray("results_gallery", kept);
            return id;
        } catch (Exception e) {
            return -1;
        }
    }

    static JSONObject byId(MainActivity a, long id) {
        JSONArray arr = all(a);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") == id) return o;
        }
        return null;
    }

    static synchronized void delete(MainActivity a, long id) {
        JSONArray arr = all(a);
        JSONArray kept = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optLong("id") != id) kept.put(o);
        }
        a.store.putJsonArray("results_gallery", kept);
    }

    /** One-time import of results created before 5.9: the last
     *  team result from 5.8 and page drafts already saved as
     *  files, so Používateľ can open the proposal he already made. */
    static void seedLegacy(MainActivity a) {
        if (a.store.getBool("results_seeded", false)) return;
        a.store.putBool("results_seeded", true);
        try {
            JSONObject st = a.store.jsonObject("team_state");
            String fin = st.optString("final", "");
            if (!fin.trim().isEmpty()) {
                String task = st.optString("task", "");
                save(a, Results.KIND_TEAM,
                        task.isEmpty() ? L(a, "Výsledok tímu (5.8)",
                                "Team result (5.8)") : task,
                        (task.isEmpty() ? "" : L(a, "Úloha: ",
                                "Task: ") + task + "\n\n") + fin,
                        "", "tim-5.8");
            }
        } catch (Exception ignored) {}
        try {
            File dir = new File(a.getFilesDir(), "webs");
            File[] files = dir.listFiles();
            if (files != null) {
                java.util.Arrays.sort(files, (x, y) ->
                        Long.compare(y.lastModified(), x.lastModified()));
                for (File f : files) {
                    if (!f.getName().toLowerCase(Locale.ROOT)
                            .endsWith(".html")) continue;
                    String html = a.readFile(f);
                    String name = f.getName().replaceAll(
                            "(?i)\\.html$", "").replace('-', ' ');
                    save(a, Results.KIND_PAGE, name,
                            L(a, "Návrh stránky uložený v telefóne "
                                    + "(import z pred 5.9).",
                                    "Page draft stored on the phone "
                                    + "(imported from before 5.9)."),
                            html, "webs-import");
                }
            }
        } catch (Exception ignored) {}
    }

    static String when(long time) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm",
                Locale.getDefault()).format(new Date(time));
    }

    // ---------- gallery list ----------
    public static void build(MainActivity a) {
        seedLegacy(a);
        boolean en = en(a);
        a.content.removeAllViews();
        JSONArray arr = all(a);

        LinearLayout head = a.card(L(a, "🖼 VÝSLEDKY · GALÉRIA",
                "🖼 RESULTS · GALLERY"));
        head.addView(a.text(L(a,
                "Tu nájdeš všetko, čo tím agentov a tvorba "
                        + "vytvorili: návrhy stránok, HTML drafty, "
                        + "textové návrhy aj reporty Dve správy. "
                        + "Ťukni na výsledok, pozri si stránku "
                        + "priamo v appke, zdieľaj alebo exportuj "
                        + "HTML. Nič sa nikam neposiela ani "
                        + "nepublikuje bez teba.",
                "Everything the agent team and creation made "
                        + "lives here: page proposals, HTML drafts, "
                        + "text proposals and Two messages reports. "
                        + "Tap a result, preview the page in the "
                        + "app, share or export the HTML. Nothing "
                        + "is sent or published without you."),
                13, MainActivity.MUTED, false));
        LinearLayout row = a.row();
        Button team = a.button(L(a, "🤖 Tím agentov",
                "🤖 Agent team"), true);
        team.setOnClickListener(v -> a.showScreen("tim"));
        row.addView(team);
        Button chat = a.button("🎙 Chat", false);
        chat.setOnClickListener(v -> a.showScreen("chat"));
        row.addView(chat);
        head.addView(row);
        a.content.addView(head);

        if (arr.length() == 0) {
            LinearLayout empty = a.card(L(a, "ZATIAĽ PRÁZDNE",
                    "EMPTY SO FAR"));
            empty.addView(a.text(L(a,
                    "Ešte tu nič nie je. Ako sem výsledok dostaneš:\n"
                            + "1. Otvor 🤖 Tím agentov a zadaj úlohu, "
                            + "napr. „navrhni stránku pre pizzeriu“.\n"
                            + "2. Alebo v chate napíš „postav web pre "
                            + "Kaviareň Luna“.\n"
                            + "3. Po dokončení sa výsledok sám uloží "
                            + "sem a ponúkne Otvoriť výsledok.",
                    "Nothing here yet. How a result gets here:\n"
                            + "1. Open 🤖 Agent team and give a task, "
                            + "e.g. “design a page for a pizzeria”.\n"
                            + "2. Or type in chat “build a web for "
                            + "Café Luna”.\n"
                            + "3. When done, the result saves itself "
                            + "here and offers Open result."),
                    14, MainActivity.TEXT, false));
            a.content.addView(empty);
            return;
        }

        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final long id = o.optLong("id");
            LinearLayout c = a.card(null);
            c.addView(a.text(o.optString("title"), 16,
                    MainActivity.TEXT, true));
            c.addView(a.text(Results.kindLabel(
                    o.optString("kind"), en) + " · "
                    + when(o.optLong("time"))
                    + (Results.hasRealHtml(o.optString("text"),
                            o.optString("html"))
                            ? " · HTML" : ""),
                    12, a.accent(), false));
            String preview = o.optString("text").replaceAll("\\s+", " ");
            if (preview.length() > 160) {
                preview = preview.substring(0, 157) + "…";
            }
            c.addView(a.text(preview, 13, MainActivity.MUTED, false));
            LinearLayout openRow = a.row();
            Button open = a.button(L(a, "Otvoriť výsledok",
                    "Open result"), true);
            open.setOnClickListener(v -> detail(a, id));
            openRow.addView(open);
            Button code = a.button(L(a, "</> Kód", "</> Code"),
                    false);
            code.setOnClickListener(v -> detail(a, id, true));
            openRow.addView(code);
            c.addView(openRow);
            c.setOnClickListener(v -> detail(a, id));
            a.content.addView(c);
        }
    }

    // ---------- detail + safe preview ----------
    public static void detail(MainActivity a, long id) {
        detail(a, id, false);
    }

    /** 6.4: codeMode shows the finished code (HTML/CSS/JS/
     *  text sections with line numbers, copy/share/export)
     *  instead of the page preview. */
    public static void detail(MainActivity a, long id,
                              boolean codeMode) {
        JSONObject o = byId(a, id);
        if (o == null) { a.showScreen("vysledky"); return; }
        boolean en = en(a);
        a.currentScreen = "vysledky";
        a.content.removeAllViews();
        final String title = o.optString("title");
        final String text = o.optString("text");
        final String html = o.optString("html");
        final String preview = Results.previewHtml(title, text, html, en);
        final boolean realHtml = Results.hasRealHtml(text, html);

        LinearLayout head = a.card(Results.kindLabel(
                o.optString("kind"), en).toUpperCase(Locale.ROOT));
        head.addView(a.text(title, 18, MainActivity.TEXT, true));
        head.addView(a.text(when(o.optLong("time"))
                + (realHtml ? " · HTML" : ""), 12,
                MainActivity.MUTED, false));
        head.addView(a.text(realHtml
                ? L(a, "Náhľad stránky beží lokálne v appke, bez "
                        + "JavaScriptu a bez siete. Je to návrh, "
                        + "nie publikovaný web.",
                        "The page preview runs locally in the app, "
                        + "no JavaScript, no network. It is a "
                        + "draft, not a published website.")
                : L(a, "Textový návrh — náhľad nižšie je jeho "
                        + "text v podobe stránky, uložený lokálne, "
                        + "nie publikovaný web.",
                        "Text proposal — the preview below is its "
                        + "text as a page, stored locally, not a "
                        + "published website."),
                12, MainActivity.MUTED, false));

        LinearLayout row1 = a.row();
        Button shareText = a.button(L(a, "Zdieľať text",
                "Share text"), true);
        shareText.setOnClickListener(v -> share(a, title, text,
                "text/plain"));
        row1.addView(shareText);
        Button shareHtml = a.button(L(a, "Zdieľať HTML",
                "Share HTML"), false);
        shareHtml.setOnClickListener(v -> share(a, title, preview,
                "text/html"));
        row1.addView(shareHtml);
        head.addView(row1);

        LinearLayout row2 = a.row();
        Button export = a.button(L(a, "Exportovať .html",
                "Export .html"), false);
        export.setOnClickListener(v -> {
            pendingExportHtml = preview;
            pendingExportTitle = title;
            pendingExportName = Results.slug(title) + ".html";
            pendingExportType = "text/html";
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/html");
            i.putExtra(Intent.EXTRA_TITLE,
                    Results.slug(title) + ".html");
            try { a.startActivityForResult(i, REQ_EXPORT_HTML); }
            catch (Exception e) {
                a.toast(L(a, "Export sa nepodarilo spustiť.",
                        "Export could not start."));
            }
        });
        row2.addView(export);
        Button back = a.button(L(a, "← Všetky výsledky",
                "← All results"), false);
        back.setOnClickListener(v -> a.showScreen("vysledky"));
        row2.addView(back);
        Button del = a.button(L(a, "🗑 Zmazať", "🗑 Delete"), false);
        del.setOnClickListener(v -> a.confirm(
                L(a, "Zmazať výsledok?", "Delete this result?"),
                L(a, "„" + title + "“ sa z Galérie vymaže. "
                        + "Kľúče, pamäť a ostatné výsledky "
                        + "zostanú.",
                        "“" + title + "” will be removed from "
                        + "the Gallery. Keys, memory and other "
                        + "results stay."),
                () -> {
                    delete(a, id);
                    a.store.log("hotové",
                            "Výsledok zmazaný z Galérie: " + title);
                    a.toast(L(a, "Zmazané.", "Deleted."));
                    a.showScreen("vysledky");
                }));
        row2.addView(del);
        head.addView(row2);

        // 6.4 preview / finished-code toggle + view via web
        LinearLayout row3 = a.row();
        Button prevBtn = a.button(L(a, "👁 Náhľad stránky",
                "👁 Page preview"), !codeMode);
        prevBtn.setOnClickListener(v -> detail(a, id, false));
        row3.addView(prevBtn);
        Button codeBtn = a.button(L(a, "</> Hotový kód",
                "</> Finished code"), codeMode);
        codeBtn.setOnClickListener(v -> detail(a, id, true));
        row3.addView(codeBtn);
        head.addView(row3);

        LinearLayout row4 = a.row();
        Button webBtn = a.button(CodeWeb.isRunning()
                ? L(a, "🌐 Web beží — zastaviť",
                        "🌐 Web running — stop")
                : L(a, "🌐 Pozrieť cez web (PC/mobil)",
                        "🌐 View via web (PC/phone)"), false);
        webBtn.setOnClickListener(v -> {
            if (CodeWeb.isRunning()) {
                CodeWeb.stop();
                a.store.log("hotové",
                        "Lokálny web pohľad na kód zastavený.");
                a.toast(L(a, "Web pohľad zastavený.",
                        "Web view stopped."));
            } else {
                String url = CodeWeb.start(title, text,
                        html, en);
                if (url.isEmpty()) {
                    a.toast(L(a, "Web pohľad sa nepodarilo "
                                    + "spustiť.",
                            "Web view could not start."));
                } else {
                    copyText(a, url);
                    a.store.log("hotové", "Lokálny web pohľad "
                            + "na kód spustený (rovnaká Wi-Fi, "
                            + "token v linku).");
                    a.toast(L(a, "Link skopírovaný: " + url
                                    + " — otvor ho v prehliadači "
                                    + "na rovnakej Wi-Fi. Zastavíš "
                                    + "ho týmto tlačidlom.",
                            "Link copied: " + url
                                    + " — open it in a browser on "
                                    + "the same Wi-Fi. Stop it with "
                                    + "this button."));
                }
            }
            detail(a, id, codeMode);
        });
        row4.addView(webBtn);
        if (CodeWeb.isRunning()) {
            Button openWeb = a.button(L(a, "Otvoriť v prehliadači",
                    "Open in browser"), false);
            openWeb.setOnClickListener(v -> {
                String ip = CodeWeb.wifiIp();
                if (ip.isEmpty()) ip = "127.0.0.1";
                String url = "http://" + ip + ":"
                        + CodeWeb.port() + "/?t="
                        + CodeWeb.token();
                try {
                    a.startActivity(new Intent(
                            Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    copyText(a, url);
                    a.toast(L(a, "Link skopírovaný: " + url,
                            "Link copied: " + url));
                }
            });
            row4.addView(openWeb);
        }
        head.addView(row4);
        head.addView(a.text(L(a,
                "Web pohľad beží len z tvojho telefónu na "
                        + "rovnakej Wi-Fi, s tokenom v linku. "
                        + "Nič sa nepublikuje na internet; po "
                        + "pozretí ho zastav.",
                "The web view runs only from your phone on "
                        + "the same Wi-Fi, with a token in the "
                        + "link. Nothing is published to the "
                        + "internet; stop it after viewing."),
                12, MainActivity.MUTED, false));
        a.content.addView(head);

        if (codeMode) {
            codeSections(a, id, title, text, html, en);
            return;
        }

        // page preview: local HTML only, JS off, no network,
        // no file/content access, navigation blocked
        WebView wv = new WebView(a);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(false);
        s.setDomStorageEnabled(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setBlockNetworkLoads(true);
        wv.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(
                    WebView view, WebResourceRequest req) {
                // Permit only the four same-document anchors used by the
                // self-contained Creative Studio preview. All real navigation
                // (including external URLs and other local files) stays blocked.
                Uri target = req == null ? null : req.getUrl();
                if (target != null) {
                    String fragment = target.getFragment();
                    String scheme = target.getScheme();
                    boolean localScheme = scheme == null || "about".equalsIgnoreCase(scheme)
                            || "data".equalsIgnoreCase(scheme);
                    if (localScheme && fragment != null && fragment.matches(
                            "preview-(home|menu|gallery|contact)")) return false;
                }
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest req) {
                String scheme = req.getUrl() == null ? ""
                        : req.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)
                        || "ws".equals(scheme) || "wss".equals(scheme)) {
                    return new WebResourceResponse("text/plain",
                            "utf-8", new ByteArrayInputStream(
                                    new byte[0]));
                }
                return null;
            }
        });
        wv.loadDataWithBaseURL(null, preview, "text/html", "utf-8",
                null);
        a.content.addView(wv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, a.dp(520)));

        LinearLayout body = a.card(L(a, "CELÝ TEXT VÝSLEDKU",
                "FULL RESULT TEXT"));
        android.widget.TextView tv = a.text(text, 14,
                MainActivity.TEXT, false);
        tv.setTextIsSelectable(true);
        body.addView(tv);
        a.content.addView(body);
    }


    static void copyText(MainActivity a, String body) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(
                        "Ultron", body == null ? "" : body));
            }
        } catch (Exception ignored) {}
    }

    /** 6.4 finished-code view: HTML/CSS/JS/text sections,
     *  line numbers, monospace, selectable; copy / share /
     *  export always use the clean original code. */
    static void codeSections(MainActivity a, long id,
            String title, String text, String html, boolean en) {
        int font = a.store.getInt("code_font", 12);
        if (font < 9) font = 9;
        if (font > 20) font = 20;
        LinearLayout tools = a.card(L(a, "</> HOTOVÝ KÓD",
                "</> FINISHED CODE"));
        tools.addView(a.text(L(a,
                "Presný kód výsledku, rozdelený na HTML, CSS, "
                        + "JS a text. Čísla riadkov sú len na "
                        + "čítanie — kopírovanie, zdieľanie a "
                        + "export berú čistý originál.",
                "The exact result code, split into HTML, CSS, "
                        + "JS and text. Line numbers are for "
                        + "reading only — copy, share and export "
                        + "take the clean original."),
                13, MainActivity.MUTED, false));
        LinearLayout fontRow = a.row();
        final int curFont = font;
        Button smaller = a.button("A−", false);
        smaller.setOnClickListener(v -> {
            a.store.putInt("code_font", Math.max(9, curFont - 1));
            detail(a, id, true);
        });
        fontRow.addView(smaller);
        Button bigger = a.button("A+", false);
        bigger.setOnClickListener(v -> {
            a.store.putInt("code_font", Math.min(20, curFont + 1));
            detail(a, id, true);
        });
        fontRow.addView(bigger);
        tools.addView(fontRow);
        a.content.addView(tools);

        for (CodeViewer.Section sec
                : CodeViewer.sections(text, html)) {
            LinearLayout c = a.card(CodeViewer.label(
                    sec.kind, en).toUpperCase(
                            java.util.Locale.ROOT));
            c.addView(a.text(CodeViewer.stats(sec, en), 12,
                    a.accent(), false));
            LinearLayout row = a.row();
            Button copy = a.button(L(a, "📋 Kopírovať",
                    "📋 Copy"), true);
            copy.setOnClickListener(v -> {
                copyText(a, sec.code);
                a.toast(L(a, "Kód skopírovaný (."
                                + sec.fileExt() + ").",
                        "Code copied (." + sec.fileExt() + ")."));
            });
            row.addView(copy);
            Button share = a.button(L(a, "Zdieľať",
                    "Share"), false);
            share.setOnClickListener(v -> share(a,
                    title + " ." + sec.fileExt(), sec.code,
                    sec.mime()));
            row.addView(share);
            Button export = a.button(L(a, "Exportovať .",
                    "Export .") + sec.fileExt(), false);
            export.setOnClickListener(v -> {
                pendingExportHtml = sec.code;
                pendingExportTitle = title;
                pendingExportName = Results.slug(title)
                        + "." + sec.fileExt();
                pendingExportType = sec.mime();
                Intent i = new Intent(
                        Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(sec.mime());
                i.putExtra(Intent.EXTRA_TITLE, pendingExportName);
                try {
                    a.startActivityForResult(i, REQ_EXPORT_HTML);
                } catch (Exception e) {
                    a.toast(L(a, "Export sa nepodarilo spustiť.",
                            "Export could not start."));
                }
            });
            row.addView(export);
            c.addView(row);

            android.widget.TextView tv = a.text(
                    sec.code.isEmpty()
                            ? L(a, "(prázdne)", "(empty)")
                            : CodeViewer.numbered(sec.code),
                    font, MainActivity.TEXT, false);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            android.widget.HorizontalScrollView hs =
                    new android.widget.HorizontalScrollView(a);
            hs.addView(tv);
            c.addView(hs);
            a.content.addView(c);
        }
    }

    static void share(MainActivity a, String title, String body,
                      String type) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(type);
        i.putExtra(Intent.EXTRA_SUBJECT, title);
        i.putExtra(Intent.EXTRA_TEXT, body);
        try {
            a.startActivity(Intent.createChooser(i,
                    L(a, "Zdieľať výsledok", "Share result")));
        } catch (Exception e) {
            a.toast(L(a, "Zdieľanie sa nepodarilo.",
                    "Sharing failed."));
        }
    }

    /** SAF export of the gallery HTML (request 507). */
    public static boolean onActivityResult(MainActivity a,
            int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_EXPORT_HTML) return false;
        if (resultCode != android.app.Activity.RESULT_OK
                || data == null || data.getData() == null) return true;
        Uri uri = data.getData();
        final String html = pendingExportHtml;
        final String title = pendingExportTitle;
        new Thread(() -> {
            boolean ok = false;
            try (OutputStream os = a.getContentResolver()
                    .openOutputStream(uri)) {
                if (os != null) {
                    os.write(html.getBytes(StandardCharsets.UTF_8));
                    ok = true;
                }
            } catch (Exception ignored) {}
            boolean done = ok;
            a.ui.post(() -> {
                a.toast(done
                        ? L(a, "HTML exportované.", "HTML exported.")
                        : L(a, "Export HTML zlyhal.",
                                "HTML export failed."));
                a.store.log(done ? "hotové" : "zlyhalo",
                        "Export výsledku z Galérie: " + title);
            });
        }).start();
        return true;
    }

    /** Chat/voice: "výsledky", "galéria", "results", "gallery". */
    public static boolean handleCommand(MainActivity a, String raw) {
        if (raw == null) return false;
        String f = Commands.fold(raw).trim();
        if (f.contains("kod vysledku") || f.contains("hotovy kod")
                || f.contains("pozriet kod")
                || f.contains("result code")
                || f.contains("finished code")) {
            seedLegacy(a);
            JSONArray arr = all(a);
            if (arr.length() == 0) {
                a.showScreen("vysledky");
                a.reply(L(a, "Zatiaľ nemáš žiadny výsledok, "
                                + "ktorého kód by som ukázal. "
                                + "Zadaj úlohu tímu agentov.",
                        "No result yet whose code I could show. "
                                + "Give the agent team a task."));
            } else {
                JSONObject o = arr.optJSONObject(0);
                detail(a, o == null ? -1 : o.optLong("id"), true);
                a.reply(L(a, "Otváram hotový kód najnovšieho "
                                + "výsledku — HTML, CSS, JS aj "
                                + "text, s kopírovaním a exportom. "
                                + "Cez web ho pozrieš tlačidlom "
                                + "Pozrieť cez web.",
                        "Opening the finished code of the "
                                + "newest result — HTML, CSS, JS "
                                + "and text, with copy and export. "
                                + "View it via web with the View "
                                + "via web button."));
            }
            return true;
        }
        if (f.equals("vysledky") || f.equals("galeria")
                || f.equals("results") || f.equals("gallery")
                || f.contains("otvor vysledky")
                || f.contains("ukaz vysledky")
                || f.contains("moje vysledky")) {
            seedLegacy(a);
            int n = all(a).length();
            a.showScreen("vysledky");
            a.reply(n == 0
                    ? L(a, "Galéria výsledkov je zatiaľ prázdna. "
                            + "Zadaj úlohu tímu agentov alebo "
                            + "„postav web pre …“ a výsledok sa "
                            + "sem sám uloží.",
                            "The results gallery is empty so far. "
                            + "Give the agent team a task or say "
                            + "“build a web for …” and the result "
                            + "will save itself here.")
                    : L(a, "Otváram Galériu výsledkov — máš tam "
                            + n + " výsledkov. Ťukni na jeden a "
                            + "pozri si stránku priamo v appke.",
                            "Opening the results gallery — "
                            + n + " results there. Tap one to "
                            + "preview the page in the app."));
            return true;
        }
        return false;
    }
}
