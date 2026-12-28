package sk.vision.assistant;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Sentry lite: honest overview of installed apps and risky permissions.
 *  Nothing is labelled "virus" — findings are "na kontrolu" with reasons.
 *  the user's own sk.vision.* apps are never flagged as dangerous. */
public final class Sentry {
    private Sentry() {}

    public static final class Finding {
        public String label;
        public String pkg;
        public List<String> reasons = new ArrayList<>();
        public boolean ownApp;
        public boolean systemApp;
        public long installedAt;
    }

    public static final class Report {
        public List<Finding> flagged = new ArrayList<>();
        public List<Finding> newApps = new ArrayList<>();
        public int totalApps;
        public boolean lockSecure;
        public String summary = "";
    }

    private static final String[][] RISKY = {
        {"android.permission.SEND_SMS", "môže posielať SMS"},
        {"android.permission.READ_SMS", "číta SMS"},
        {"android.permission.RECEIVE_SMS", "prijíma SMS"},
        {"android.permission.SYSTEM_ALERT_WINDOW", "zobrazuje sa nad inými appkami"},
        {"android.permission.REQUEST_INSTALL_PACKAGES", "môže inštalovať balíky"},
        {"android.permission.BIND_ACCESSIBILITY_SERVICE", "služba prístupnosti"},
        {"android.permission.BIND_DEVICE_ADMIN", "správca zariadenia"},
        {"android.permission.READ_CALL_LOG", "číta záznam hovorov"},
        {"android.permission.PROCESS_OUTGOING_CALLS", "sleduje odchádzajúce hovory"},
        {"android.permission.RECORD_AUDIO", "mikrofón"},
        {"android.permission.CAMERA", "kamera"},
        {"android.permission.ACCESS_FINE_LOCATION", "presná poloha"},
        {"android.permission.READ_CONTACTS", "kontakty"},
    };

    /** Only these count as "worth checking" on their own; camera/mic/location
     *  are common and listed in detail but do not flag an app alone. */
    private static final Set<String> STRONG = new HashSet<>();
    static {
        STRONG.add("android.permission.SEND_SMS");
        STRONG.add("android.permission.READ_SMS");
        STRONG.add("android.permission.SYSTEM_ALERT_WINDOW");
        STRONG.add("android.permission.REQUEST_INSTALL_PACKAGES");
        STRONG.add("android.permission.BIND_ACCESSIBILITY_SERVICE");
        STRONG.add("android.permission.BIND_DEVICE_ADMIN");
        STRONG.add("android.permission.READ_CALL_LOG");
    }

    public static Report scan(Context ctx) {
        Report rep = new Report();
        try {
            KeyguardManager km = (KeyguardManager)
                    ctx.getSystemService(Context.KEYGUARD_SERVICE);
            rep.lockSecure = km != null && km.isDeviceSecure();
        } catch (Exception ignored) {}

        Set<String> accessibilityPkgs = new HashSet<>();
        try {
            String enabled = Settings.Secure.getString(ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled != null) {
                for (String part : enabled.split(":")) {
                    ComponentName cn = ComponentName.unflattenFromString(part);
                    if (cn != null) accessibilityPkgs.add(cn.getPackageName());
                }
            }
        } catch (Exception ignored) {}

        long weekAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        try {
            PackageManager pm = ctx.getPackageManager();
            List<PackageInfo> pkgs = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
            rep.totalApps = pkgs.size();
            for (PackageInfo pi : pkgs) {
                if (pi.applicationInfo == null) continue;
                boolean system = (pi.applicationInfo.flags
                        & ApplicationInfo.FLAG_SYSTEM) != 0;
                Finding f = new Finding();
                f.pkg = pi.packageName;
                f.label = String.valueOf(pm.getApplicationLabel(pi.applicationInfo));
                f.ownApp = f.pkg.startsWith("sk.vision.");
                f.systemApp = system;
                f.installedAt = pi.firstInstallTime;

                Set<String> perms = new HashSet<>();
                if (pi.requestedPermissions != null) {
                    for (String p : pi.requestedPermissions) perms.add(p);
                }
                boolean strong = false;
                for (String[] pair : RISKY) {
                    if (perms.contains(pair[0])) {
                        f.reasons.add(pair[1]);
                        if (STRONG.contains(pair[0])) strong = true;
                    }
                }
                if (accessibilityPkgs.contains(f.pkg)) {
                    f.reasons.add(0, "aktívna služba prístupnosti");
                    strong = true;
                }
                if (!system && !f.ownApp && strong) rep.flagged.add(f);
                if (!system && pi.firstInstallTime > weekAgo) rep.newApps.add(f);
            }
        } catch (Exception e) {
            rep.summary = "Prehľad sa nepodarilo dokončiť (" + e.getClass().getSimpleName() + ").";
            return rep;
        }

        java.util.Collections.sort(rep.flagged,
                (a, b) -> Integer.compare(b.reasons.size(), a.reasons.size()));
        java.util.Collections.sort(rep.newApps,
                (a, b) -> Long.compare(b.installedAt, a.installedAt));

        StringBuilder sb = new StringBuilder();
        sb.append("Skontroloval som ").append(rep.totalApps).append(" balíkov. ");
        sb.append(rep.lockSecure
                ? "Zámok obrazovky je zapnutý. "
                : "Pozor: zámok obrazovky nie je nastavený. ");
        if (rep.flagged.isEmpty()) {
            sb.append("Žiadna cudzia appka nemá silné rizikové povolenia. ");
        } else {
            sb.append(rep.flagged.size())
              .append(rep.flagged.size() == 1
                      ? " appka je na kontrolu pre silné povolenia. "
                      : " appiek je na kontrolu pre silné povolenia. ");
        }
        if (!rep.newApps.isEmpty()) {
            sb.append("Za posledných 7 dní pribudlo ").append(rep.newApps.size())
              .append(rep.newApps.size() == 1 ? " appka." : " appiek.");
        }
        rep.summary = sb.toString();
        return rep;
    }
}
