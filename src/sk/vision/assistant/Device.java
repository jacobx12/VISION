package sk.vision.assistant;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Device/system tools: LAN & BLE & Wi-Fi scanners, permission audit,
 *  storage analysis, telemetry, usage stats, file hashing.
 *  Blocking calls — run on background threads. */
public final class Device {
    private Device() {}

    // ---------------- LAN scan ----------------
    public static String lanScan(Context ctx, boolean en) {
        try {
            String localIp = localIp(ctx);
            if (localIp == null || !localIp.contains(".")) {
                return en ? "No local Wi-Fi address found. Connect to Wi-Fi first."
                        : "Lokálna Wi-Fi adresa sa nenašla. Najprv sa pripoj na Wi-Fi.";
            }
            String prefix = localIp.substring(0, localIp.lastIndexOf('.') + 1);
            List<String> found = Collections.synchronizedList(new ArrayList<>());
            ExecutorService pool = Executors.newFixedThreadPool(48);
            CountDownLatch latch = new CountDownLatch(254);
            for (int i = 1; i <= 254; i++) {
                final String ip = prefix + i;
                pool.execute(() -> {
                    try {
                        InetAddress addr = InetAddress.getByName(ip);
                        if (addr.isReachable(450)) {
                            String host = "";
                            try {
                                String hn = addr.getCanonicalHostName();
                                if (hn != null && !hn.equals(ip)) host = " (" + hn + ")";
                            } catch (Exception ignored) {}
                            found.add(ip + host + (ip.equals(localIp)
                                    ? (en ? " — this phone" : " — tento telefón") : ""));
                        }
                    } catch (Exception ignored) {
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await(25, TimeUnit.SECONDS);
            pool.shutdownNow();
            Collections.sort(found, (a, b) -> {
                try {
                    int ai = Integer.parseInt(a.split("[. ]")[3]);
                    int bi = Integer.parseInt(b.split("[. ]")[3]);
                    return Integer.compare(ai, bi);
                } catch (Exception e) { return a.compareTo(b); }
            });
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Devices on local network " : "Zariadenia v lokálnej sieti ")
                    .append(prefix).append("0/24: ").append(found.size()).append('\n');
            for (String f : found) sb.append("• ").append(f).append('\n');
            sb.append(en ? "Note: some devices ignore ping and stay hidden."
                    : "Poznámka: niektoré zariadenia ping ignorujú a zostanú skryté.");
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "LAN scan failed (" : "LAN sken zlyhal (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    public static String localIp(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return null;
            Network n = cm.getActiveNetwork();
            if (n == null) return null;
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) return null;
            for (android.net.LinkAddress la : lp.getLinkAddresses()) {
                InetAddress a = la.getAddress();
                if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                    return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    // ---------------- BLE scan ----------------
    public static String bleScan(Context ctx, boolean en) {
        try {
            BluetoothManager bm = (BluetoothManager)
                    ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
            if (adapter == null) {
                return en ? "Bluetooth is not available on this phone."
                        : "Bluetooth nie je na tomto telefóne dostupné.";
            }
            if (!adapter.isEnabled()) {
                return en ? "Bluetooth is off. Turn it on and try again."
                        : "Bluetooth je vypnuté. Zapni ho a skús znova.";
            }
            BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) {
                return en ? "BLE scanner is not available (permission?)."
                        : "BLE skener nie je dostupný (povolenie?).";
            }
            Map<String, Integer> devices = Collections.synchronizedMap(new HashMap<>());
            Map<String, String> names = Collections.synchronizedMap(new HashMap<>());
            CountDownLatch done = new CountDownLatch(1);
            ScanCallback cb = new ScanCallback() {
                @Override public void onScanResult(int type, android.bluetooth.le.ScanResult r) {
                    try {
                        String addr = r.getDevice().getAddress();
                        devices.put(addr, r.getRssi());
                        String name = null;
                        try { name = r.getDevice().getName(); } catch (Exception ignored) {}
                        if (name == null && r.getScanRecord() != null) {
                            name = r.getScanRecord().getDeviceName();
                        }
                        if (name != null) names.put(addr, name);
                    } catch (Exception ignored) {}
                }
                @Override public void onScanFailed(int error) { done.countDown(); }
            };
            scanner.startScan(cb);
            Thread.sleep(6000);
            try { scanner.stopScan(cb); } catch (Exception ignored) {}
            List<Map.Entry<String, Integer>> list = new ArrayList<>(devices.entrySet());
            list.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Bluetooth LE devices nearby: " : "Bluetooth LE zariadenia v okolí: ")
                    .append(list.size()).append('\n');
            for (int i = 0; i < Math.min(20, list.size()); i++) {
                Map.Entry<String, Integer> e = list.get(i);
                String name = names.get(e.getKey());
                sb.append("• ").append(name == null ? e.getKey() : name + " (" + e.getKey() + ")")
                        .append("  ").append(e.getValue()).append(" dBm\n");
            }
            if (list.isEmpty()) {
                sb.append(en ? "Nothing found in 6 seconds. Location/Bluetooth "
                        + "permission may be required by Android."
                        : "Za 6 sekúnd nič. Android môže vyžadovať povolenie polohy "
                        + "a Bluetooth zariadení v okolí.");
            }
            return sb.toString().trim();
        } catch (SecurityException e) {
            return en ? "Missing Bluetooth/location permission for BLE scan. "
                    + "Grant it in Settings → Permissions."
                    : "Chýba povolenie Bluetooth/polohy pre BLE sken. "
                    + "Povoľ ho v Nastavenia → Povolenia.";
        } catch (Exception e) {
            return (en ? "BLE scan failed (" : "BLE sken zlyhal (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    // ---------------- Wi-Fi analyzer ----------------
    public static String wifiScan(Context ctx, boolean en) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return en ? "Wi-Fi is not available." : "Wi-Fi nie je dostupné.";
            if (!wm.isWifiEnabled()) {
                return en ? "Wi-Fi is off." : "Wi-Fi je vypnuté.";
            }
            boolean started = false;
            try { started = wm.startScan(); } catch (Exception ignored) {}
            if (started) Thread.sleep(2500);
            List<android.net.wifi.ScanResult> results = wm.getScanResults();
            if (results == null || results.isEmpty()) {
                return en ? "No Wi-Fi networks returned. Android may require "
                        + "location permission and location services on."
                        : "Žiadne Wi-Fi siete sa nevrátili. Android môže vyžadovať "
                        + "povolenie polohy a zapnutú polohu.";
            }
            results.sort((a, b) -> Integer.compare(b.level, a.level));
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Wi-Fi networks around: " : "Wi-Fi siete v okolí: ")
                    .append(results.size()).append('\n');
            Map<Integer, Integer> channels = new HashMap<>();
            for (int i = 0; i < Math.min(20, results.size()); i++) {
                android.net.wifi.ScanResult r = results.get(i);
                int ch = channelOf(r.frequency);
                channels.put(ch, channels.getOrDefault(ch, 0) + 1);
                String ssid = r.SSID == null || r.SSID.isEmpty()
                        ? (en ? "(hidden)" : "(skrytá)") : r.SSID;
                sb.append("• ").append(ssid).append("  ").append(r.level)
                        .append(" dBm, ").append(en ? "channel " : "kanál ").append(ch)
                        .append(", ").append(r.frequency > 4900 ? "5 GHz" : "2.4 GHz")
                        .append('\n');
            }
            int bestCh = 1, bestCount = Integer.MAX_VALUE;
            for (int ch : new int[]{1, 6, 11}) {
                int c = channels.getOrDefault(ch, 0);
                if (c < bestCount) { bestCount = c; bestCh = ch; }
            }
            sb.append(en ? "Least crowded 2.4 GHz channel here: "
                    : "Najmenej obsadený 2.4 GHz kanál tu: ").append(bestCh).append('.');
            return sb.toString().trim();
        } catch (SecurityException e) {
            return en ? "Missing location permission for Wi-Fi scan."
                    : "Chýba povolenie polohy pre Wi-Fi sken.";
        } catch (Exception e) {
            return (en ? "Wi-Fi scan failed (" : "Wi-Fi sken zlyhal (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    static int channelOf(int freq) {
        if (freq >= 2412 && freq <= 2484) return (freq - 2407) / 5;
        if (freq >= 5000 && freq <= 5900) return (freq - 5000) / 5;
        return 0;
    }

    // ---------------- permission audit ----------------
    private static final String[][] PERM_EXPLAIN = {
        {"android.permission.READ_SMS", "číta SMS"},
        {"android.permission.SEND_SMS", "posiela SMS"},
        {"android.permission.RECORD_AUDIO", "mikrofón"},
        {"android.permission.CAMERA", "kamera"},
        {"android.permission.ACCESS_FINE_LOCATION", "presná poloha"},
        {"android.permission.READ_CONTACTS", "kontakty"},
        {"android.permission.READ_CALL_LOG", "história hovorov"},
        {"android.permission.CALL_PHONE", "volanie"},
        {"android.permission.READ_CALENDAR", "kalendár"},
        {"android.permission.SYSTEM_ALERT_WINDOW", "zobrazovanie nad inými appkami"},
        {"android.permission.REQUEST_INSTALL_PACKAGES", "inštalácia balíkov"},
        {"android.permission.BIND_ACCESSIBILITY_SERVICE", "služba dostupnosti (ovládanie obrazovky)"},
        {"android.permission.BIND_DEVICE_ADMIN", "správca zariadenia"},
        {"android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", "čítanie notifikácií"},
        {"android.permission.PACKAGE_USAGE_STATS", "štatistiky používania"},
        {"android.permission.BODY_SENSORS", "telesné senzory"},
        {"android.permission.READ_EXTERNAL_STORAGE", "súbory v úložisku"},
        {"android.permission.QUERY_ALL_PACKAGES", "zoznam všetkých appiek"},
    };

    public static String permissionAudit(Context ctx, boolean en) {
        try {
            PackageManager pm = ctx.getPackageManager();
            List<PackageInfo> pkgs = pm.getInstalledPackages(
                    PackageManager.GET_PERMISSIONS);
            Map<String, List<String>> byPerm = new HashMap<>();
            int userApps = 0;
            for (PackageInfo pi : pkgs) {
                if (pi.applicationInfo == null) continue;
                boolean system = (pi.applicationInfo.flags
                        & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (system) continue;
                userApps++;
                if (pi.requestedPermissions == null) continue;
                String label = String.valueOf(pi.applicationInfo.loadLabel(pm));
                for (String perm : pi.requestedPermissions) {
                    for (String[] row : PERM_EXPLAIN) {
                        if (row[0].equals(perm)) {
                            byPerm.computeIfAbsent(row[1], k -> new ArrayList<>())
                                    .add(label);
                        }
                    }
                }
            }
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Permission audit of " : "Audit povolení ")
                    .append(userApps).append(en ? " user apps:\n" : " používateľských appiek:\n");
            List<Map.Entry<String, List<String>>> entries =
                    new ArrayList<>(byPerm.entrySet());
            entries.sort((a, b) -> Integer.compare(b.getValue().size(), a.getValue().size()));
            for (Map.Entry<String, List<String>> e : entries) {
                List<String> apps = e.getValue();
                sb.append("• ").append(e.getKey()).append(": ").append(apps.size())
                        .append(" — ");
                for (int i = 0; i < Math.min(6, apps.size()); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(apps.get(i));
                }
                if (apps.size() > 6) sb.append(", …");
                sb.append('\n');
            }
            sb.append(en ? "This is an overview, not a verdict. Your own apps "
                    + "(sk.vision.*) are never flagged as dangerous."
                    : "Je to prehľad, nie verdikt. Tvoje appky (sk.vision.*) "
                    + "nikdy neoznačujem ako nebezpečné.");
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "Permission audit failed (" : "Audit povolení zlyhal (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    /** Snapshot of user apps and their requested permissions. */
    public static Map<String, String> appSnapshot(Context ctx) {
        Map<String, String> out = new HashMap<>();
        try {
            PackageManager pm = ctx.getPackageManager();
            for (PackageInfo pi : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
                if (pi.applicationInfo == null) continue;
                boolean system = (pi.applicationInfo.flags
                        & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (system) continue;
                StringBuilder perms = new StringBuilder();
                if (pi.requestedPermissions != null) {
                    List<String> list = new ArrayList<>();
                    Collections.addAll(list, pi.requestedPermissions);
                    Collections.sort(list);
                    for (String p : list) perms.append(p).append(',');
                }
                out.put(pi.packageName, perms.toString());
            }
        } catch (Exception ignored) {}
        return out;
    }

    // ---------------- storage / files ----------------
    public static String storageAnalysis(Context ctx, boolean en) {
        StringBuilder sb = new StringBuilder();
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            sb.append(en ? "Phone storage: " : "Úložisko telefónu: ")
                    .append(gb(fs.getAvailableBytes())).append(en ? " free of " : " voľné z ")
                    .append(gb(fs.getTotalBytes())).append('\n');
        } catch (Exception ignored) {}
        File files = ctx.getFilesDir();
        File cache = ctx.getCacheDir();
        sb.append(en ? "VISION data: " : "Dáta VISION: ")
                .append(mb(dirSize(files))).append('\n');
        sb.append("Cache: ").append(mb(dirSize(cache))).append('\n');
        List<File> all = new ArrayList<>();
        collectFiles(files, all);
        collectFiles(cache, all);
        all.sort((a, b) -> Long.compare(b.length(), a.length()));
        sb.append(en ? "Largest files in the app:\n" : "Najväčšie súbory v appke:\n");
        if (all.isEmpty()) sb.append(en ? "• (none)\n" : "• (žiadne)\n");
        for (int i = 0; i < Math.min(10, all.size()); i++) {
            sb.append("• ").append(all.get(i).getName()).append(" — ")
                    .append(mb(all.get(i).length())).append('\n');
        }
        return sb.toString().trim();
    }

    public static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long sum = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) sum += dirSize(k);
        return sum;
    }

    static void collectFiles(File f, List<File> out) {
        if (f == null || !f.exists()) return;
        if (f.isFile()) { out.add(f); return; }
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) collectFiles(k, out);
    }

    public static long clearCache(Context ctx) {
        long size = dirSize(ctx.getCacheDir());
        deleteRecursive(ctx.getCacheDir(), false);
        return size;
    }

    static void deleteRecursive(File f, boolean self) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k, true);
        }
        if (self) f.delete();
    }

    public static String gb(long bytes) {
        return String.format(Locale.forLanguageTag("sk"), "%.1f GB", bytes / 1e9);
    }

    public static String mb(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(
                Locale.forLanguageTag("sk"), "%.1f KB", bytes / 1024.0);
        return String.format(Locale.forLanguageTag("sk"), "%.2f MB", bytes / 1048576.0);
    }

    public static String sha256File(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------- battery / telemetry ----------------
    public static String batteryHealth(Context ctx, boolean en) {
        try {
            Intent i = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i == null) return en ? "Battery unknown." : "Batéria neznáma.";
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            int health = i.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
            int temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int voltage = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            int plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            String healthText;
            switch (health) {
                case BatteryManager.BATTERY_HEALTH_GOOD: healthText = en ? "good" : "dobré"; break;
                case BatteryManager.BATTERY_HEALTH_OVERHEAT: healthText = en ? "overheating" : "prehrievanie"; break;
                case BatteryManager.BATTERY_HEALTH_DEAD: healthText = en ? "dead" : "mŕtva"; break;
                case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: healthText = en ? "over voltage" : "prepätie"; break;
                case BatteryManager.BATTERY_HEALTH_COLD: healthText = en ? "cold" : "studená"; break;
                default: healthText = en ? "unknown" : "neznáme";
            }
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Battery: " : "Batéria: ")
                    .append(scale > 0 ? level * 100 / scale : level).append(" %\n");
            sb.append(en ? "Health: " : "Zdravie: ").append(healthText).append('\n');
            if (temp > 0) sb.append(en ? "Temperature: " : "Teplota: ")
                    .append(temp / 10f).append(" °C\n");
            if (voltage > 0) sb.append(en ? "Voltage: " : "Napätie: ")
                    .append(voltage / 1000f).append(" V\n");
            sb.append(en ? "Charging: " : "Nabíjanie: ")
                    .append(status == BatteryManager.BATTERY_STATUS_CHARGING
                            || status == BatteryManager.BATTERY_STATUS_FULL
                            ? (plugged == BatteryManager.BATTERY_PLUGGED_USB ? "USB"
                               : plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS
                               ? (en ? "wireless" : "bezdrôtové") : (en ? "yes" : "áno"))
                            : (en ? "no" : "nie"));
            return sb.toString().trim();
        } catch (Exception e) {
            return en ? "Battery health failed." : "Zdravie batérie zlyhalo.";
        }
    }

    public static String telemetry(Context ctx, boolean en) {
        StringBuilder sb = new StringBuilder();
        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            sb.append("RAM: ").append(gb(mi.totalMem - mi.availMem))
                    .append(en ? " used of " : " použité z ").append(gb(mi.totalMem))
                    .append(mi.lowMemory ? (en ? " (low!)" : " (málo!)") : "").append('\n');
        } catch (Exception ignored) {}
        sb.append(en ? "CPU cores: " : "Jadrá CPU: ")
                .append(Runtime.getRuntime().availableProcessors()).append('\n');
        double load = cpuLoad();
        if (load >= 0) sb.append(en ? "CPU load (1 min): " : "Záťaž CPU (1 min): ")
                .append(Tools.num(load)).append('\n');
        long up = SystemClock.elapsedRealtime() / 1000;
        sb.append(en ? "Uptime: " : "Zapnuté: ")
                .append(up / 86400).append(" d ").append((up % 86400) / 3600)
                .append(" h ").append((up % 3600) / 60).append(" min\n");
        sb.append("Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append("), ")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        try {
            Intent i = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                if (temp > 0) sb.append(en ? "Battery temperature: "
                        : "Teplota batérie: ").append(temp / 10f).append(" °C\n");
            }
        } catch (Exception ignored) {}
        KeyguardManager km = (KeyguardManager)
                ctx.getSystemService(Context.KEYGUARD_SERVICE);
        sb.append(en ? "Screen lock: " : "Zámok obrazovky: ")
                .append(km != null && km.isDeviceSecure()
                        ? (en ? "set" : "nastavený") : (en ? "NOT set" : "NIE je nastavený"));
        return sb.toString().trim();
    }

    private static double cpuLoad() {
        try {
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.FileReader("/proc/loadavg"));
            String line = br.readLine();
            br.close();
            if (line != null) return Double.parseDouble(line.split(" ")[0]);
        } catch (Exception ignored) {}
        return -1;
    }

    public static String topApps(Context ctx, boolean en) {
        try {
            UsageStatsManager usm = (UsageStatsManager)
                    ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return en ? "Usage stats unavailable."
                    : "Štatistiky používania nie sú dostupné.";
            Calendar cal = Calendar.getInstance();
            long end = cal.getTimeInMillis();
            cal.add(Calendar.DAY_OF_YEAR, -1);
            long begin = cal.getTimeInMillis();
            List<UsageStats> stats = usm.queryUsageStats(
                    UsageStatsManager.INTERVAL_DAILY, begin, end);
            if (stats == null || stats.isEmpty()) {
                return en ? "No usage data. Grant „Usage access“ for VISION in "
                        + "system settings, then try again."
                        : "Žiadne dáta o používaní. Povoľ pre VISION „Prístup "
                        + "k údajom o používaní“ v systémových nastaveniach a skús znova.";
            }
            Map<String, Long> byPkg = new HashMap<>();
            for (UsageStats s : stats) {
                if (s.getTotalTimeInForeground() > 0) {
                    byPkg.merge(s.getPackageName(), s.getTotalTimeInForeground(), Long::sum);
                }
            }
            List<Map.Entry<String, Long>> list = new ArrayList<>(byPkg.entrySet());
            list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            PackageManager pm = ctx.getPackageManager();
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Most used apps (last 24 h):\n"
                    : "Najpoužívanejšie appky (posledných 24 h):\n");
            int shown = 0;
            for (Map.Entry<String, Long> e : list) {
                if (shown >= 10) break;
                String label = e.getKey();
                try {
                    label = String.valueOf(pm.getApplicationLabel(
                            pm.getApplicationInfo(e.getKey(), 0)));
                } catch (Exception ignored) {}
                long mins = e.getValue() / 60000;
                sb.append("• ").append(label).append(": ")
                        .append(mins >= 60 ? (mins / 60) + " h " + (mins % 60) + " min"
                                : mins + " min")
                        .append('\n');
                shown++;
            }
            if (shown == 0) sb.append(en ? "• (nothing recorded)\n" : "• (nič zaznamenané)\n");
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "Top apps failed (" : "Najpoužívanejšie appky zlyhali (")
                    + e.getClass().getSimpleName() + ").";
        }
    }
}
