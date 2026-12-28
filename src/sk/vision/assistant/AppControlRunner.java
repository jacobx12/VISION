package sk.vision.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Pilot+ task runner (v2.7): executes an approved plan visibly,
 *  step by step, in front of the user's eyes.
 *   - Visible cursor + status capsule over other apps when Používateľ
 *     granted overlay permission; otherwise an ongoing notification
 *     plus the floating accessibility STOP button. No hidden actions.
 *   - After every step the screen is re-read (tree, OCR eyes when a
 *     retry needs them) and the step gets an honest verdict
 *     done / unverified / failed.
 *   - A failed step is retried with a DIFFERENT approach (OCR click,
 *     scroll + OCR, focus field) at most twice; then Pilot asks
 *     Používateľ instead of guessing (ask_user). Anti-loop and
 *     anti-duplicate guards stop circling and double toggles.
 *   - Per-app learnings: screens/buttons/successful paths are
 *     remembered (PilotCore, Store key pilot_apps), used as planning
 *     hints and routine proposals.
 *  Safety gates unchanged: allowlist, bank/payment/password apps and
 *  password fields always refused, sensitive steps were flagged in
 *  the plan Používateľ approved, STOP by capsule/button/voice/face tap. */
public final class AppControlRunner {
    private AppControlRunner() {}

    private static volatile boolean running;
    private static volatile boolean stopRequested;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final int NOTIF_ID = 2707;

    public static boolean isRunning() { return running; }

    private static final class Task {
        MainActivity a;
        AppControl.Plan plan;
        boolean en;
        final StringBuilder report = new StringBuilder();
        final PilotCore.Guard guard = new PilotCore.Guard();
        final List<String> doneSteps = new ArrayList<>();
        String mainPkg = "";
        boolean overlayShown;
    }

    public static void stop(MainActivity a, boolean en) {
        if (!running) return;
        stopRequested = true;
        PilotOverlay.hide();
        AccessService svc = AccessService.get();
        if (svc != null) svc.hideStopButton();
        if (a != null) {
            cancelNotification(a);
            log(a, "neoverené",
                    en ? "Task stopped by user." : "Úloha zastavená používateľom.");
            a.reply(en ? "Stopped. I will not touch anything else."
                    : "Zastavené. Ničoho ďalšieho sa nedotknem.");
        }
    }

    /** Show the plan, run only after Používateľ confirms (multi-step and
     *  AI plans). Single explicit user steps may skip via requireConfirm=false. */
    public static void propose(MainActivity a, AppControl.Plan plan, boolean en,
                               boolean requireConfirm) {
        if (plan == null || plan.steps.isEmpty()) {
            a.reply(en ? "I have no steps to run." : "Nemám žiadne kroky na vykonanie.");
            return;
        }
        if (!AccessService.isEnabled(a) || AccessService.get() == null) {
            a.reply(en
                    ? "App control is off. Enable „VISION ovládanie appiek“ "
                      + "in phone Settings → Accessibility → Installed apps, "
                      + "then try again. The guide is in Connections → App control."
                    : "Ovládanie appiek je vypnuté. Zapni „VISION ovládanie "
                      + "appiek“ v nastaveniach telefónu → Prístupnosť → "
                      + "Nainštalované appky a skús znova. Návod je v "
                      + "Prepojenia → Ovládanie appiek.");
            a.store.log("neoverené", "Ovládanie appiek odmietnuté: služba vypnutá.");
            return;
        }
        if (running) {
            a.reply(en ? "Another app task is already running. Say „stop“ first."
                    : "Iná úloha v appke už beží. Najprv povedz „stop“.");
            return;
        }
        Runnable start = () -> start(a, plan, en);
        if (requireConfirm) {
            String hint = "";
            AccessService svc = AccessService.get();
            if (svc != null) {
                hint = PilotCore.knownPathHint(
                        a.store.get("pilot_apps", ""),
                        svc.currentPackage(), en);
            }
            String msg = plan.describe(en)
                    + (hint.isEmpty() ? "" : "\n" + hint)
                    + "\n\n" + (en
                    ? "Pilot will do exactly these steps in front of you, "
                      + "verify each one and show a cursor + status capsule "
                      + "(or a notification + STOP without overlay "
                      + "permission). Bank, payment and password screens "
                      + "are always refused."
                    : "Pilot urobí presne tieto kroky pred tvojimi očami, "
                      + "každý overí a ukáže kurzor + status kapsulu "
                      + "(bez overlay povolenia notifikáciu + STOP). "
                      + "Bankové, platobné a heslové obrazovky vždy "
                      + "odmietnem.");
            a.confirm(en ? "Run this plan?" : "Vykonať tento plán?", msg, start);
        } else {
            start.run();
        }
    }

    private static void start(MainActivity a, AppControl.Plan plan, boolean en) {
        running = true;
        stopRequested = false;
        Task t = new Task();
        t.a = a; t.plan = plan; t.en = en;
        AccessService svc = AccessService.get();
        t.overlayShown = PilotOverlay.show(a, () -> stop(a, en));
        if (!t.overlayShown && svc != null) {
            svc.showStopButton(() -> stop(a, en));
            showNotification(a, plan.title, en
                    ? "Pilot running — say stop or tap STOP."
                    : "Pilot beží — povedz stop alebo ťukni STOP.");
        }
        PilotOverlay.update((en ? "Pilot: " : "Pilot: ") + plan.title);
        log(a, "neoverené", (en ? "Plan started: " : "Plán spustený: ")
                + plan.title);
        a.reply(en ? "Pilot running: " + plan.title
                        + ". Watch the cursor, STOP stops me."
                : "Pilot vykonáva: " + plan.title
                        + ". Sleduj kurzor, STOP ma zastaví.");
        UI.postDelayed(() -> step(t, 0, 0), 600);
    }

    private static void step(Task t, int idx, int attempt) {
        MainActivity a = t.a;
        boolean en = t.en;
        if (stopRequested || idx >= t.plan.steps.size()) {
            finish(t, stopRequested, idx >= t.plan.steps.size());
            return;
        }
        AppControl.Step s = t.plan.steps.get(idx);
        AccessService svc = AccessService.get();
        if (svc == null) {
            t.report.append("\n✗ ").append(en ? "Service stopped."
                    : "Služba sa zastavila.");
            log(a, "zlyhalo", "Accessibility služba počas úlohy zmizla.");
            finish(t, false, false);
            return;
        }
        String pkg = svc.currentPackage();
        AppControl.Node before = svc.snapshot();
        String beforeFp = PilotCore.fingerprint(pkg, before);
        int visits = t.guard.visit(beforeFp);
        if (attempt == 0 && t.guard.looping(beforeFp)) {
            t.report.append("\n? ").append(en
                    ? "I keep seeing the same screen (" + visits
                      + "×) — stopping instead of looping. Tell me how "
                      + "to continue."
                    : "Stále vidím tú istú obrazovku (" + visits
                      + "×) — zastavujem namiesto zacyklenia. Povedz mi, "
                      + "ako pokračovať.");
            log(a, "neoverené", "Anti-loop guard: " + t.plan.title);
            finish(t, false, false);
            return;
        }
        if (attempt == 0 && t.guard.isDuplicate(s, beforeFp)) {
            t.report.append("\n? ").append(en
                    ? "This exact step on this exact screen already ran — "
                      + "I will not repeat it (anti-duplicate). Ask me "
                      + "differently if you really want it again."
                    : "Tento presný krok na tejto presnej obrazovke už "
                      + "bežal — nezopakujem ho (anti-duplicate). Ak ho "
                      + "naozaj chceš znova, povedz mi to inak.");
            log(a, "neoverené", "Anti-duplicate guard: " + s.describe(false));
            finish(t, false, false);
            return;
        }
        // Gate: current app allowlist.
        boolean needsAllowedApp = s.type == AppControl.StepType.CLICK
                || s.type == AppControl.StepType.LONG_CLICK
                || s.type == AppControl.StepType.TYPE
                || s.type == AppControl.StepType.SCROLL;
        if (needsAllowedApp && pkg != null && !pkg.isEmpty()
                && !pkg.equals(a.getPackageName())) {
            if (AppControl.isForbiddenPackage(pkg)) {
                refuse(t, en
                        ? "Refused: bank/payment/password app (" + pkg
                          + "). Task stopped."
                        : "Odmietnuté: banková/platobná/heslová appka ("
                          + pkg + "). Úloha zastavená.",
                        "Zakázaná appka odmietnutá: " + pkg);
                return;
            }
            if (!AppControl.isAllowed(pkg, a.store.get("access_allowlist", ""))) {
                refuse(t, en
                        ? "App is not on your allowed list (" + pkg
                          + "). Add it in Connections → App control. "
                          + "Task stopped."
                        : "Appka nie je na tvojom zozname povolených ("
                          + pkg + "). Pridaj ju v Prepojenia → Ovládanie "
                          + "appiek. Úloha zastavená.",
                        "Appka mimo allowlistu: " + pkg);
                return;
            }
            markSeen(a, pkg);
            if (t.mainPkg.isEmpty()) t.mainPkg = pkg;
            a.store.put("pilot_apps", PilotCore.recordScreen(
                    a.store.get("pilot_apps", ""), pkg, before));
        }
        // Gate: password field on screen -> no typing, no clicking.
        if ((s.type == AppControl.StepType.TYPE
                || s.type == AppControl.StepType.CLICK)
                && AppControl.hasPasswordField(before)) {
            refuse(t, en
                    ? "Password field on screen — I stop here, you continue."
                    : "Na obrazovke je heslové pole — tu zastavujem, "
                      + "pokračuj ty.",
                    "Heslové pole na obrazovke, úloha zastavená.");
            return;
        }

        String status = (en ? "Step " : "Krok ") + (idx + 1) + "/"
                + t.plan.steps.size() + ": " + s.describe(en)
                + (attempt > 0 ? (en ? " (retry " + attempt + ")"
                                     : " (pokus " + (attempt + 1) + ")") : "");
        PilotOverlay.update(status);
        if (!t.overlayShown) showNotification(a, t.plan.title, status);

        // Visible cursor moves to the target BEFORE the click.
        int[] center = svc.targetCenter(s);
        Runnable execute = () -> execute(t, idx, attempt, beforeFp, pkg);
        if (center != null && t.overlayShown) {
            PilotOverlay.moveCursorTo(center[0], center[1], execute);
        } else {
            execute.run();
        }
    }

    private static void refuse(Task t, String reportLine, String logLine) {
        t.report.append("\n⛔ ").append(reportLine);
        log(t.a, "zlyhalo", logLine);
        finish(t, false, false);
    }

    private static void execute(Task t, int idx, int attempt,
                                String beforeFp, String beforePkg) {
        if (stopRequested) { finish(t, true, false); return; }
        MainActivity a = t.a;
        boolean en = t.en;
        AppControl.Step s = t.plan.steps.get(idx);
        AccessService svc = AccessService.get();
        if (svc == null) {
            t.report.append("\n✗ ").append(en ? "Service stopped."
                    : "Služba sa zastavila.");
            finish(t, false, false);
            return;
        }
        String strategy = attempt == 0 ? "normal"
                : PilotCore.retryStrategy(s, attempt);
        // OCR approaches block (screenshot + ML Kit) -> background.
        if ("ocr".equals(strategy) || "scroll-ocr".equals(strategy)
                || "ocr-field".equals(strategy)) {
            new Thread(() -> {
                String result;
                if ("scroll-ocr".equals(strategy)) {
                    svc.scroll("down", en);
                    try { Thread.sleep(700); } catch (Exception ignored) {}
                }
                if ("ocr-field".equals(strategy)) {
                    String hint = s.arg2.isEmpty() ? s.arg : s.arg2;
                    result = svc.clickByOcr(hint, en);
                    if (result.startsWith("done|")) {
                        try { Thread.sleep(500); } catch (Exception ignored) {}
                        result = svc.typeText(s.arg, s.arg2, en);
                    }
                } else {
                    result = svc.clickByOcr(s.arg, en);
                }
                final String r = result;
                UI.post(() -> afterStep(t, idx, attempt, beforeFp,
                        beforePkg, r, 1100));
            }).start();
            return;
        }

        String result;
        long delayAfter = 900;
        String expectedPkg = null;
        switch (s.type) {
            case OPEN_APP: {
                String target = resolvePackage(a, s.arg);
                expectedPkg = target;
                if (target == null) {
                    result = "failed|" + (en ? "App not found: "
                            : "Appka nenájdená: ") + s.arg;
                } else if (AppControl.isForbiddenPackage(target)) {
                    result = "failed|" + (en
                            ? "Refused: bank/payment/password app."
                            : "Odmietnuté: banková/platobná/heslová appka.");
                } else if (!AppControl.isAllowed(target,
                        a.store.get("access_allowlist", ""))) {
                    result = "failed|" + (en
                            ? "App is not on your allowed list (" + target
                              + "). Add it in Connections → App control first."
                            : "Appka nie je na zozname povolených (" + target
                              + "). Najprv ju pridaj v Prepojenia → "
                              + "Ovládanie appiek.");
                } else {
                    Intent i = a.getPackageManager()
                            .getLaunchIntentForPackage(target);
                    if (i == null) {
                        result = "failed|" + (en ? "App has no launcher: "
                                : "Appka nemá spúšťač: ") + s.arg;
                    } else {
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        a.startActivity(i);
                        markSeen(a, target);
                        if (t.mainPkg.isEmpty()) t.mainPkg = target;
                        result = "done|" + (en ? "Opened: " : "Otvorené: ")
                                + s.arg;
                        delayAfter = 1600;
                    }
                }
                break;
            }
            case CLICK: result = svc.clickByText(s.arg, false, en); break;
            case LONG_CLICK: result = svc.clickByText(s.arg, true, en); break;
            case TYPE: result = svc.typeText(s.arg, s.arg2, en); break;
            case SCROLL: result = svc.scroll(s.arg, en); break;
            case BACK: result = svc.globalAction("back", en); break;
            case HOME: result = svc.globalAction("home", en); break;
            case RECENTS: result = svc.globalAction("recents", en); break;
            case WAIT: {
                long secs = 2;
                try {
                    secs = Math.max(0, Math.min(10,
                            Long.parseLong(s.arg.trim())));
                } catch (Exception ignored) {}
                result = "done|" + (en ? "Waited " : "Počkal som ")
                        + secs + " s.";
                delayAfter = secs * 1000L;
                break;
            }
            case READ: {
                String screen = svc.readScreenText(en);
                result = "done|" + (en ? "Screen read."
                        : "Obrazovka prečítaná.");
                t.report.append("\n")
                        .append(AppControl.truncate(screen, 1200));
                break;
            }
            default: result = "failed|?"; break;
        }
        final String expected = expectedPkg;
        UI.postDelayed(() -> afterStep(t, idx, attempt, beforeFp,
                beforePkg, result, 0, expected), delayAfter);
    }

    private static void afterStep(Task t, int idx, int attempt,
                                  String beforeFp, String beforePkg,
                                  String result, long extraDelay) {
        afterStep(t, idx, attempt, beforeFp, beforePkg, result,
                extraDelay, null);
    }

    /** Re-read the screen, verdict the step, retry differently or
     *  ask Používateľ. This is the plan -> execute -> verify -> fix loop. */
    private static void afterStep(Task t, int idx, int attempt,
                                  String beforeFp, String beforePkg,
                                  String result, long extraDelay,
                                  String expectedPkg) {
        Runnable verify = () -> {
            if (stopRequested) { finish(t, true, false); return; }
            MainActivity a = t.a;
            boolean en = t.en;
            AppControl.Step s = t.plan.steps.get(idx);
            boolean ok = result.startsWith("done|");
            String msg = result.substring(result.indexOf('|') + 1);
            AccessService svc = AccessService.get();
            String afterPkg = svc == null ? "" : svc.currentPackage();
            AppControl.Node after = svc == null ? null : svc.snapshot();
            String verdict = PilotCore.verify(s, ok, beforeFp, beforePkg,
                    after, afterPkg, expectedPkg);
            t.guard.record(s, beforeFp);
            Learning.record(a.store,
                    afterPkg == null || afterPkg.isEmpty()
                            ? "appcontrol" : afterPkg,
                    s.type.name(), PilotCore.DONE.equals(verdict), msg);
            if (afterPkg != null && !afterPkg.isEmpty()
                    && !afterPkg.equals(a.getPackageName())) {
                a.store.put("pilot_apps", PilotCore.recordScreen(
                        a.store.get("pilot_apps", ""), afterPkg, after));
                if (t.mainPkg.isEmpty()) t.mainPkg = afterPkg;
            }
            log(a, verdict, t.plan.title + " · " + s.describe(false)
                    + " → " + msg + " [" + verdict + "]");

            if (PilotCore.FAILED.equals(verdict)) {
                String next = PilotCore.retryStrategy(s, attempt + 1);
                if (!"ask".equals(next) && attempt < 2) {
                    t.report.append("\n↻ ").append(en
                            ? "Step failed (" + msg + ") — retrying "
                              + "differently (" + next + ")."
                            : "Krok zlyhal (" + msg + ") — skúšam inak ("
                              + next + ").");
                    PilotOverlay.update(en
                            ? "Retrying differently: " + s.describe(en)
                            : "Skúšam inak: " + s.describe(en));
                    UI.postDelayed(() -> step(t, idx, attempt + 1), 700);
                    return;
                }
                t.report.append("\n")
                        .append(PilotCore.verdictLine(verdict, s, msg, en));
                t.report.append("\n").append(en
                        ? "I tried " + (attempt + 1) + " approaches and "
                          + "will not guess further. Tell me how to do "
                          + "this step, or do it yourself and say "
                          + "„continue“."
                        : "Skúsil som " + (attempt + 1) + " postupy a "
                          + "ďalej nebudem hádať. Povedz mi, ako tento "
                          + "krok urobiť, alebo ho urob ty a povedz "
                          + "„pokračuj“.");
                String advice = Learning.failureAdvice(
                        a.store.get("learn_log", ""),
                        afterPkg == null || afterPkg.isEmpty()
                                ? "appcontrol" : afterPkg,
                        s.type.name(), en);
                if (!advice.isEmpty()) t.report.append("\n").append(advice);
                finish(t, false, false);
                return;
            }
            t.doneSteps.add(s.describe(false));
            t.report.append("\n")
                    .append(PilotCore.verdictLine(verdict, s, msg, en));
            UI.postDelayed(() -> step(t, idx + 1, 0), 350);
        };
        if (extraDelay > 0) UI.postDelayed(verify, extraDelay);
        else verify.run();
    }

    private static void finish(Task t, boolean stopped, boolean completed) {
        running = false;
        PilotOverlay.hide();
        AccessService svc = AccessService.get();
        if (svc != null) svc.hideStopButton();
        cancelNotification(t.a);
        String head = stopped
                ? (t.en ? "Task stopped: " : "Úloha zastavená: ") + t.plan.title
                : completed
                        ? (t.en ? "Task finished: " : "Úloha hotová: ")
                                + t.plan.title
                        : (t.en ? "Task ended early: " : "Úloha skončila skôr: ")
                                + t.plan.title;
        log(t.a, stopped ? "neoverené" : completed ? "hotové" : "zlyhalo",
                head);
        // Per-app learnings: remember the path (or the failure).
        if (!t.mainPkg.isEmpty()) {
            t.a.store.put("pilot_apps", PilotCore.recordPath(
                    t.a.store.get("pilot_apps", ""), t.mainPkg,
                    t.plan.title, t.doneSteps, completed && !stopped));
            if (completed && !stopped) {
                List<String> routines = PilotCore.routineProposals(
                        t.a.store.get("pilot_apps", ""), t.en);
                for (String r : routines) {
                    if (r.contains(t.plan.title)) {
                        t.report.append("\n💡 ").append(r);
                    }
                }
            }
        }
        final String text = head + t.report.toString();
        t.a.ui.post(() -> {
            t.a.reply(text);
            t.a.setHudState(FaceView.IDLE);
        });
    }

    // ---------------- fallback notification (no overlay) ----------------
    private static void showNotification(MainActivity a, String title,
                                         String text) {
        try {
            NotificationManager nm = (NotificationManager)
                    a.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        "pilot", "VISION Pilot",
                        NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(a, "pilot")
                    : new Notification.Builder(a);
            b.setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Pilot: " + title)
                    .setContentText(text)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true);
            nm.notify(NOTIF_ID, b.build());
        } catch (Exception ignored) {}
    }

    private static void cancelNotification(MainActivity a) {
        try {
            NotificationManager nm = (NotificationManager)
                    a.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Exception ignored) {}
    }

    // ---------------- allowlist helpers ----------------
    static boolean isSeen(MainActivity a, String pkg) {
        String seen = a.store.get("access_seen_apps", "");
        for (String e : seen.split(",")) if (e.trim().equals(pkg)) return true;
        return false;
    }

    private static void markSeen(MainActivity a, String pkg) {
        if (pkg == null || isSeen(a, pkg)) return;
        String seen = a.store.get("access_seen_apps", "");
        a.store.put("access_seen_apps",
                seen.isEmpty() ? pkg : seen + "," + pkg);
    }

    /** App name -> package via aliases, then launcher label search. */
    static String resolvePackage(MainActivity a, String name) {
        String folded = Commands.fold(name);
        for (String[] alias : MainActivity.ALIASES) {
            if (alias[0].equals(folded)) return alias[1];
        }
        try {
            PackageManager pm = a.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
            String best = null;
            int bestScore = 0;
            for (ResolveInfo ri : apps) {
                String label = Commands.fold(String.valueOf(ri.loadLabel(pm)));
                int score = label.equals(folded) ? 100
                        : label.startsWith(folded) ? 80
                        : label.contains(folded) ? 60 : 0;
                if (score > bestScore) {
                    bestScore = score;
                    best = ri.activityInfo.packageName;
                }
            }
            if (bestScore >= 60) return best;
        } catch (Exception ignored) {}
        return null;
    }

    /** Timestamped action log, copyable from the connector card. */
    static void log(MainActivity a, String status, String text) {
        a.store.log(status, "Ovládanie appiek: " + text);
        String time = new SimpleDateFormat("dd.MM. HH:mm:ss", Locale.ROOT)
                .format(new Date());
        String old = a.store.get("access_log", "");
        String entry = time + " [" + status + "] " + text;
        String merged = old.isEmpty() ? entry : old + "\n" + entry;
        if (merged.length() > 12000) {
            merged = merged.substring(merged.length() - 12000);
        }
        a.store.put("access_log", merged);
    }
}
