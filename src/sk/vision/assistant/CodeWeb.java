package sk.vision.assistant;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Enumeration;

/** 6.4 Pozrieť hotový kód cez web: tiny local HTTP server,
 *  started ONLY when Používateľ taps it in a result detail, never
 *  on app startup. Serves that one result (preview + HTML/
 *  CSS/JS/text code with downloads) on the phone's Wi-Fi
 *  address, gated by a random token in the URL. Stopping is
 *  one tap; nothing is published to the internet and no
 *  other file or key is ever served. */
public final class CodeWeb {
    private CodeWeb() {}

    static final int PREFERRED_PORT = 8767;

    private static ServerSocket server;
    private static Thread thread;
    private static volatile boolean running;
    private static String token = "";
    private static String title = "";
    private static String text = "";
    private static String html = "";
    private static boolean en;

    public static synchronized boolean isRunning() {
        return running && server != null && !server.isClosed();
    }

    public static synchronized String token() { return token; }

    public static synchronized int port() {
        return server == null ? 0 : server.getLocalPort();
    }

    /** Start serving this result; returns the URL to open in
     *  a browser on the same Wi-Fi, or "" when it cannot
     *  start (no Wi-Fi address / port busy and fallback
     *  failed). Replaces any previously served result. */
    public static synchronized String start(String t, String body,
                                            String doc, boolean english) {
        stopLocked();
        title = t == null ? "" : t;
        text = body == null ? "" : body;
        html = doc == null ? "" : doc;
        en = english;
        token = newToken();
        try {
            try {
                server = new ServerSocket(PREFERRED_PORT);
            } catch (Exception busy) {
                server = new ServerSocket(0);
            }
        } catch (Exception e) {
            server = null;
            return "";
        }
        running = true;
        final ServerSocket srv = server;
        thread = new Thread(() -> serve(srv), "ultron-code-web");
        thread.setDaemon(true);
        thread.start();
        String ip = wifiIp();
        if (ip.isEmpty()) ip = "127.0.0.1";
        return "http://" + ip + ":" + srv.getLocalPort()
                + "/?t=" + token;
    }

    public static synchronized void stop() { stopLocked(); }

    private static void stopLocked() {
        running = false;
        if (server != null) {
            try { server.close(); } catch (Exception ignored) {}
            server = null;
        }
        thread = null;
        token = "";
    }

    static String newToken() {
        byte[] raw = new byte[12];
        new SecureRandom().nextBytes(raw);
        StringBuilder b = new StringBuilder();
        for (byte v : raw) {
            b.append(String.format("%02x", v & 0xff));
        }
        return b.toString();
    }

    /** Phone's LAN IPv4 (Wi-Fi first), "" when none. */
    static String wifiIp() {
        String fallback = "";
        try {
            Enumeration<NetworkInterface> ifs =
                    NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address)) continue;
                    String ip = addr.getHostAddress();
                    if (ip == null || ip.startsWith("169.254.")) {
                        continue;
                    }
                    String name = ni.getName() == null ? ""
                            : ni.getName().toLowerCase(
                                    java.util.Locale.ROOT);
                    if (name.startsWith("wlan")
                            || name.startsWith("wifi")) {
                        return ip;
                    }
                    if (fallback.isEmpty()) fallback = ip;
                }
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private static void serve(ServerSocket srv) {
        while (running && !srv.isClosed()) {
            Socket s = null;
            try {
                s = srv.accept();
                handle(s);
            } catch (Exception ignored) {
                // closed by stop() or one bad request: keep
                // serving until Používateľ stops it
            } finally {
                if (s != null) {
                    try { s.close(); } catch (Exception ignored) {}
                }
            }
        }
    }

    private static void handle(Socket s) throws Exception {
        s.setSoTimeout(5000);
        BufferedReader in = new BufferedReader(
                new InputStreamReader(s.getInputStream(),
                        StandardCharsets.UTF_8));
        String line = in.readLine();
        if (line == null) return;
        // drain headers (bounded)
        for (int i = 0; i < 40; i++) {
            String h = in.readLine();
            if (h == null || h.isEmpty()) break;
        }
        String[] parts = line.split(" ");
        String target = parts.length >= 2 ? parts[1] : "/";
        String route = CodeViewer.route(target);
        String given = CodeViewer.tokenFrom(target);
        OutputStream out = s.getOutputStream();
        if (!CodeViewer.tokenOk(token, given) || route.isEmpty()) {
            respond(out, 403, "text/plain; charset=utf-8",
                    en ? "Forbidden — open the exact link from "
                            + "VISION (it carries the token)."
                       : "Zakázané — otvor presný link z VISION "
                            + "(nesie token).");
            return;
        }
        if ("page".equals(route)) {
            respond(out, 200, "text/html; charset=utf-8",
                    CodeViewer.webPage(title, text, html, token, en));
            return;
        }
        if ("preview".equals(route)) {
            respond(out, 200, "text/html; charset=utf-8",
                    Results.previewHtml(title, text, html, en));
            return;
        }
        for (CodeViewer.Section sec
                : CodeViewer.sections(text, html)) {
            if (sec.kind.equals(route)) {
                respond(out, 200,
                        sec.mime() + "; charset=utf-8", sec.code);
                return;
            }
        }
        respond(out, 404, "text/plain; charset=utf-8",
                en ? "This result has no such code part."
                   : "Tento výsledok takú časť kódu nemá.");
    }

    private static void respond(OutputStream out, int status,
                                String type, String body)
            throws Exception {
        byte[] bytes = (body == null ? "" : body)
                .getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + " "
                + (status == 200 ? "OK" : status == 403
                        ? "Forbidden" : "Not Found")
                + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + bytes.length
                + "\r\nCache-Control: no-store"
                + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }
}
