package sk.vision.assistant;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** Pure connector helpers: OAuth 2.0 PKCE, auth URLs, form encoding,
 *  redirect parsing. No Android imports — unit-testable off-device.
 *  Secrets never pass through logs here; callers keep them encrypted. */
public final class ConnectorCore {
    private ConnectorCore() {}

    public static final String GOOGLE_SCOPES =
            "openid email "
            + "https://www.googleapis.com/auth/gmail.readonly "
            + "https://www.googleapis.com/auth/gmail.send "
            + "https://www.googleapis.com/auth/gmail.compose "
            + "https://www.googleapis.com/auth/calendar.events "
            + "https://www.googleapis.com/auth/drive.readonly "
            + "https://www.googleapis.com/auth/drive.file "
            + "https://www.googleapis.com/auth/tasks";

    public static final String SPOTIFY_SCOPES =
            "user-read-playback-state user-modify-playback-state "
            + "user-read-currently-playing";

    public static final String SPOTIFY_REDIRECT =
            "sk.vision.assistant://spotify-callback";

    private static final SecureRandom RNG = new SecureRandom();

    public static String base64Url(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    public static byte[] base64UrlDecode(String s) {
        String t = s.replace('-', '+').replace('_', '/');
        while (t.length() % 4 != 0) t += "=";
        return Base64.getDecoder().decode(t);
    }

    /** RFC 7636 code verifier: 43 chars from 32 random bytes. */
    public static String pkceVerifier() {
        byte[] b = new byte[32];
        RNG.nextBytes(b);
        return base64Url(b);
    }

    /** RFC 7636 S256 code challenge. */
    public static String pkceChallenge(String verifier) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return base64Url(md.digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String randomState() {
        byte[] b = new byte[16];
        RNG.nextBytes(b);
        return base64Url(b);
    }

    public static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    public static String form(Map<String, String> fields) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        return sb.toString();
    }

    public static Map<String, String> fields(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    /** Google authorization URL (loopback redirect for a Desktop OAuth
     *  client the user created himself; PKCE S256, offline access). */
    public static String googleAuthUrl(String clientId, String redirectUri,
                                       String challenge, String state) {
        return "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + enc(clientId)
                + "&redirect_uri=" + enc(redirectUri)
                + "&response_type=code"
                + "&scope=" + enc(GOOGLE_SCOPES)
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256"
                + "&access_type=offline"
                + "&prompt=consent"
                + "&state=" + enc(state);
    }

    public static String spotifyAuthUrl(String clientId, String challenge,
                                        String state) {
        return "https://accounts.spotify.com/authorize"
                + "?client_id=" + enc(clientId)
                + "&response_type=code"
                + "&redirect_uri=" + enc(SPOTIFY_REDIRECT)
                + "&scope=" + enc(SPOTIFY_SCOPES)
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256"
                + "&state=" + enc(state);
    }

    /** Parses a redirect query string ("code=..&state=..") into a map. */
    public static Map<String, String> parseQuery(String query) {
        Map<String, String> out = new LinkedHashMap<>();
        if (query == null) return out;
        String q = query;
        int hash = q.indexOf('#');
        if (hash >= 0) q = q.substring(0, hash);
        for (String pair : q.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            try {
                out.put(java.net.URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** Extracts query params from a full redirect URL or HTTP request line. */
    public static Map<String, String> parseRedirect(String urlOrLine) {
        if (urlOrLine == null) return new LinkedHashMap<>();
        String s = urlOrLine.trim();
        // HTTP request line: GET /?code=..&state=.. HTTP/1.1
        if (s.startsWith("GET ")) {
            int sp = s.indexOf(' ', 4);
            if (sp > 4) s = s.substring(4, sp);
        }
        int q = s.indexOf('?');
        return parseQuery(q >= 0 ? s.substring(q + 1) : s);
    }

    /** RFC 822 message encoded base64url for Gmail send/draft. */
    public static String gmailRaw(String to, String subject, String body) {
        String msg = "To: " + to + "\r\n"
                + "Subject: =?UTF-8?B?"
                + Base64.getEncoder().encodeToString(
                        subject.getBytes(StandardCharsets.UTF_8)) + "?=\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                + body;
        return base64Url(msg.getBytes(StandardCharsets.UTF_8));
    }

    /** Sanitizes an error body so a secret can never leak into UI/logs. */
    public static String safeError(int code, String body) {
        String b = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        if (b.length() > 220) b = b.substring(0, 220) + "…";
        // strip anything that looks like a token/key
        b = b.replaceAll("(?i)(bearer\\s+)[A-Za-z0-9_.\\-]+", "$1[skryté]");
        b = b.replaceAll("[A-Za-z0-9_\\-]{4,}(\\.[A-Za-z0-9_\\-]{8,})+",
                "[skryté]");
        b = b.replaceAll("[A-Za-z0-9_\\-]{32,}", "[skryté]");
        return "HTTP " + code + (b.isEmpty() ? "" : ": " + b);
    }

    public static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
