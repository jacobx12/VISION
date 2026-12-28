package sk.vision.assistant;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Batch update 3.3 logic: pure Java (no Android, no org.json), Java 8
 * compatible, unit-testable on a desktop JVM. Covers presence
 * (arrived/left home), browser reservation planning, Discord digest,
 * OBS websocket v5 payloads, MCP JSON-RPC payloads, full-duplex
 * barge-in with echo guard, TF-IDF memory search, cross-device memory
 * sync envelope validation, PC window listing, audio device picking,
 * session save/restore and SK/EN command routing for all of the above.
 *
 * All methods are null-tolerant: null inputs behave like empty ones
 * unless documented otherwise.
 */
public final class Batch33 {
    private Batch33() {}

    // --------------------------------------------------------- text utils

    /** Lowercase + strip diacritics. Null -&gt; "". */
    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) {
                continue;
            }
            c = Character.toLowerCase(c);
            // Letters NFD does not decompose.
            if (c == 'ł') b.append('l');
            else if (c == 'đ' || c == 'ð') b.append('d');
            else if (c == 'ø') b.append('o');
            else if (c == 'æ') b.append("ae");
            else if (c == 'œ') b.append("oe");
            else if (c == 'ß') b.append("ss");
            else b.append(c);
        }
        return b.toString();
    }

    /** Folded alphanumeric tokens of a text, in order, duplicates kept. */
    private static List<String> tokens(String s) {
        List<String> out = new ArrayList<String>();
        for (String w : fold(s).split("[^a-z0-9]+")) {
            if (!w.isEmpty()) out.add(w);
        }
        return out;
    }

    private static boolean hasToken(List<String> toks, String... words) {
        for (String w : words) if (toks.contains(w)) return true;
        return false;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------- presence

    /** Great-circle distance in metres (Earth radius 6371000 m).
     *  Invalid coordinates (NaN, infinite, out of range) -&gt; NaN. */
    public static double haversineMeters(double lat1, double lon1,
                                         double lat2, double lon2) {
        if (!validLatLon(lat1, lon1) || !validLatLon(lat2, lon2)) {
            return Double.NaN;
        }
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        a = Math.max(0.0, Math.min(1.0, a));
        return 6371000.0 * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static boolean validLatLon(double lat, double lon) {
        return !Double.isNaN(lat) && !Double.isInfinite(lat)
                && !Double.isNaN(lon) && !Double.isInfinite(lon)
                && lat >= -90.0 && lat <= 90.0
                && lon >= -180.0 && lon <= 180.0;
    }

    /**
     * Presence state machine. Returns "arrived", "left", "home", "away"
     * or "unknown".
     *
     * Current location: a known Wi-Fi SSID wins over distance. When ssid
     * is present (non-empty, not "&lt;unknown ssid&gt;") and homeSsidsCsv
     * lists at least one home SSID, being on a listed SSID means home
     * and being on any other SSID means away. Otherwise distance
     * decides: distMeters &lt;= radiusMeters means home (radius must be
     * &gt; 0, distMeters finite and &gt;= 0; pass NaN/-1 for "no fix").
     * With neither signal the result is "unknown".
     *
     * prev is the previous state ("home"/"away"; "arrived" counts as
     * home, "left" as away). A home-&gt;away change reports "left", an
     * away-&gt;home change "arrived"; without a known previous state the
     * plain current state ("home"/"away") is reported.
     */
    public static String presenceState(String prev, String ssid,
            String homeSsidsCsv, double distMeters, double radiusMeters) {
        Boolean home = null; // null = no signal
        String cur = cleanSsid(ssid);
        List<String> homeSsids = new ArrayList<String>();
        if (homeSsidsCsv != null) {
            for (String part : homeSsidsCsv.split(",")) {
                String p = cleanSsid(part);
                if (!p.isEmpty()) homeSsids.add(p);
            }
        }
        if (!cur.isEmpty() && !homeSsids.isEmpty()) {
            home = Boolean.FALSE;
            for (String h : homeSsids) {
                if (h.equalsIgnoreCase(cur)) { home = Boolean.TRUE; break; }
            }
        } else if (!Double.isNaN(distMeters)
                && !Double.isInfinite(distMeters)
                && distMeters >= 0 && radiusMeters > 0) {
            home = Boolean.valueOf(distMeters <= radiusMeters);
        }
        if (home == null) return "unknown";
        String p = fold(prev).trim();
        boolean prevHome = "home".equals(p) || "arrived".equals(p);
        boolean prevAway = "away".equals(p) || "left".equals(p);
        if (home.booleanValue()) {
            return prevAway ? "arrived" : "home";
        }
        return prevHome ? "left" : "away";
    }

    /** Trims an SSID and strips the quotes Android wraps it in. */
    private static String cleanSsid(String ssid) {
        if (ssid == null) return "";
        String s = ssid.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1).trim();
        }
        if ("<unknown ssid>".equalsIgnoreCase(s)
                || "unknown".equalsIgnoreCase(s)) {
            return "";
        }
        return s;
    }

    // ------------------------------------------------- browser / reservation

    private static final String[] BOOKING_HOSTS = {
        "booking.com", "airbnb.com", "airbnb.sk", "hotels.com",
        "expedia.com", "tripadvisor.com", "tripadvisor.sk",
        "opentable.com", "resy.com", "thefork.com", "thefork.sk",
        "eventbrite.com", "ticketmaster.com", "ticketmaster.sk",
        "ticketportal.sk", "predpredaj.sk", "inviton.eu", "goout.net",
        "goout.sk", "trivago.com", "trivago.sk", "agoda.com",
        "hostelworld.com", "foursquare.com", "bookatable.com",
        "quandoo.com", "quandoo.sk", "restu.cz", "restu.sk",
        "zlavomat.sk", "slevomat.cz", "bazos.sk"
    };

    private static final String[] BOOKING_WORDS = {
        "booking", "reservation", "reservations", "reserve",
        "rezervacia", "rezervacie", "rezervovat", "rezervuj",
        "ticket", "tickets", "vstupenky", "vstupenka", "listky",
        "objednavka", "checkout", "ubytovanie", "accommodation"
    };

    /**
     * Whether a URL looks like a booking/reservation page: a known
     * booking host, or a booking word as a host label or path segment
     * (so facebook.com, which merely contains "book", does not match).
     * Only http/https URLs count.
     */
    public static boolean isBookingUrl(String url) {
        String[] parts = splitUrl(url);
        if (parts == null) return false;
        String scheme = parts[0], host = parts[1], rest = parts[2];
        if (!"http".equals(scheme) && !"https".equals(scheme)) return false;
        for (String known : BOOKING_HOSTS) {
            if (host.equals(known) || host.endsWith("." + known)) {
                return true;
            }
        }
        Set<String> words = new HashSet<String>(Arrays.asList(BOOKING_WORDS));
        for (String label : host.split("\\.")) {
            if (words.contains(label)) return true;
        }
        for (String tok : tokens(rest)) {
            if (words.contains(tok)) return true;
        }
        return false;
    }

    /**
     * Plan for a browser reservation. The LAST step is always the
     * confirmation gate: nothing is booked/paid until the user
     * confirms. query may be empty (generic plan).
     */
    public static List<String> reservationSteps(String query, boolean en) {
        String q = query == null ? "" : query.trim();
        List<String> steps = new ArrayList<String>();
        if (en) {
            steps.add(q.isEmpty()
                    ? "Open the booking site and search."
                    : "Open the booking site and search for: " + q);
            steps.add("Pick the option, date, time and number of people.");
            steps.add("Fill in the required details (name, contact).");
            steps.add("Check the total price and cancellation terms.");
            steps.add("STOP and wait for my confirmation before booking"
                    + " or paying anything.");
        } else {
            steps.add(q.isEmpty()
                    ? "Otvor rezervačnú stránku a vyhľadaj."
                    : "Otvor rezervačnú stránku a vyhľadaj: " + q);
            steps.add("Vyber možnosť, dátum, čas a počet osôb.");
            steps.add("Vyplň potrebné údaje (meno, kontakt).");
            steps.add("Skontroluj celkovú cenu a podmienky zrušenia.");
            steps.add("ZASTAV sa a počkaj na moje potvrdenie, kým"
                    + " čokoľvek rezervuješ alebo zaplatíš.");
        }
        return steps;
    }

    // ------------------------------------------------------------- discord

    /**
     * Short digest of Discord messages. Each message is
     * {author, text, mentionsMe "0"/"1"}; short/null rows are tolerated.
     * Mentions are listed first, at most 10 messages are quoted.
     */
    public static String discordDigest(List<String[]> msgs, boolean en) {
        List<String[]> clean = new ArrayList<String[]>();
        if (msgs != null) {
            for (String[] m : msgs) {
                if (m == null || m.length == 0) continue;
                String author = m.length > 0 && m[0] != null
                        ? m[0].trim() : "";
                String text = m.length > 1 && m[1] != null
                        ? m[1].trim() : "";
                boolean mention = m.length > 2 && "1".equals(
                        m[2] == null ? "" : m[2].trim());
                if (author.isEmpty() && text.isEmpty()) continue;
                clean.add(new String[]{author.isEmpty() ? "?" : author,
                        text, mention ? "1" : "0"});
            }
        }
        if (clean.isEmpty()) {
            return en ? "No new Discord messages."
                      : "Žiadne nové Discord správy.";
        }
        Set<String> authors = new LinkedHashSet<String>();
        int mentions = 0;
        for (String[] m : clean) {
            authors.add(m[0]);
            if ("1".equals(m[2])) mentions++;
        }
        StringBuilder b = new StringBuilder();
        if (en) {
            b.append("Discord digest: ").append(clean.size())
             .append(clean.size() == 1 ? " message from " : " messages from ")
             .append(authors.size())
             .append(authors.size() == 1 ? " author, " : " authors, ")
             .append(mentions)
             .append(mentions == 1 ? " mention of you." : " mentions of you.");
        } else {
            b.append("Discord súhrn: ").append(clean.size())
             .append(" správ od ").append(authors.size())
             .append(" autorov, ").append(mentions)
             .append(" zmienok o tebe.");
        }
        // Mentions first, original order kept inside each group.
        List<String[]> ordered = new ArrayList<String[]>();
        for (String[] m : clean) if ("1".equals(m[2])) ordered.add(m);
        for (String[] m : clean) if (!"1".equals(m[2])) ordered.add(m);
        int shown = Math.min(ordered.size(), 10);
        for (int i = 0; i < shown; i++) {
            String[] m = ordered.get(i);
            String text = m[1].replaceAll("\\s+", " ");
            if (text.length() > 120) text = text.substring(0, 117) + "...";
            b.append("\n- ").append(m[0]).append(": ").append(text);
            if ("1".equals(m[2])) {
                b.append(en ? " (mentions you)" : " (zmienka o tebe)");
            }
        }
        if (ordered.size() > shown) {
            int more = ordered.size() - shown;
            b.append(en ? "\n...and " + more + " more."
                        : "\n...a ďalších " + more + ".");
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ OBS

    /**
     * obs-websocket v5 Identify message (op 1). When the Hello (op 0)
     * carried authentication {salt, challenge} and a password is set,
     * the authentication string is
     * base64(sha256(base64(sha256(password + salt)) + challenge)).
     * Without a password (or salt/challenge) no authentication field
     * is sent.
     */
    public static String obsIdentify(String password, String salt,
                                     String challenge) {
        StringBuilder b = new StringBuilder();
        b.append("{\"op\":1,\"d\":{\"rpcVersion\":1");
        if (password != null && !password.isEmpty()
                && salt != null && !salt.isEmpty()
                && challenge != null && !challenge.isEmpty()) {
            String secret = base64Sha256(password + salt);
            String auth = base64Sha256(secret + challenge);
            b.append(",\"authentication\":\"").append(auth).append('"');
        }
        b.append("}}");
        return b.toString();
    }

    private static String base64Sha256(String text) {
        return Base64.getEncoder().encodeToString(sha256(text));
    }

    /**
     * obs-websocket v5 Request message (op 6).
     * requestDataJsonOrNull is embedded raw when it looks like a JSON
     * object/array; null/empty/other values omit requestData.
     */
    public static String obsRequest(String requestType,
            String requestDataJsonOrNull, String id) {
        StringBuilder b = new StringBuilder();
        b.append("{\"op\":6,\"d\":{\"requestType\":\"")
         .append(jsonEscape(requestType == null ? "" : requestType.trim()))
         .append("\",\"requestId\":\"")
         .append(jsonEscape(id == null ? "" : id)).append('"');
        String data = requestDataJsonOrNull == null
                ? "" : requestDataJsonOrNull.trim();
        if (data.startsWith("{") || data.startsWith("[")) {
            b.append(",\"requestData\":").append(data);
        }
        b.append("}}");
        return b.toString();
    }

    /**
     * Whether an obs-websocket message is a successful RequestResponse
     * (op 7 with requestStatus.result == true). A message without an
     * op field is accepted on the result flag alone.
     */
    public static boolean obsResultOk(String json) {
        if (json == null) return false;
        String compact = json.replaceAll("\\s+", "");
        Matcher op = Pattern.compile("\"op\":(\\d+)").matcher(compact);
        if (op.find() && !"7".equals(op.group(1))) return false;
        return compact.contains("\"result\":true");
    }

    /** ws:// or wss:// URL with a valid host and optional port/path. */
    public static boolean validWsUrl(String url) {
        return validUrl(url, "ws", "wss");
    }

    // ------------------------------------------------------------------ MCP

    /** MCP initialize request (JSON-RPC 2.0, streamable HTTP / ws). */
    public static String mcpInitialize(String id) {
        return "{\"jsonrpc\":\"2.0\",\"id\":\""
                + jsonEscape(id == null ? "" : id)
                + "\",\"method\":\"initialize\",\"params\":{"
                + "\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"Ultron\",\"version\":\"3.3\"}}}";
    }

    /** MCP tools/list request. */
    public static String mcpListTools(String id) {
        return "{\"jsonrpc\":\"2.0\",\"id\":\""
                + jsonEscape(id == null ? "" : id)
                + "\",\"method\":\"tools/list\",\"params\":{}}";
    }

    /**
     * MCP tools/call request. argsJson is embedded raw when it looks
     * like a JSON object; anything else becomes empty arguments {}.
     */
    public static String mcpCallTool(String id, String name,
                                     String argsJson) {
        String args = argsJson == null ? "" : argsJson.trim();
        if (!args.startsWith("{")) args = "{}";
        return "{\"jsonrpc\":\"2.0\",\"id\":\""
                + jsonEscape(id == null ? "" : id)
                + "\",\"method\":\"tools/call\",\"params\":{\"name\":\""
                + jsonEscape(name == null ? "" : name.trim())
                + "\",\"arguments\":" + args + "}}";
    }

    /**
     * Tool names from an MCP tools/list response: the "name" field of
     * each object directly inside the "tools" array (nested schema
     * "name" fields are ignored). Empty list when there is no tools
     * array.
     */
    public static List<String> mcpToolNames(String json) {
        List<String> out = new ArrayList<String>();
        if (json == null) return out;
        int toolsAt = json.indexOf("\"tools\"");
        if (toolsAt < 0) return out;
        int arrAt = json.indexOf('[', toolsAt);
        if (arrAt < 0) return out;
        // Scan the array tracking string state and brace depth. A tool
        // object sits at brace depth 1 inside the array; only its own
        // "name" counts.
        int braceDepth = 0;
        int i = arrAt + 1;
        while (i < json.length()) {
            char c = json.charAt(i);
            if (c == '"') {
                int end = stringEnd(json, i);
                if (end < 0) break;
                String key = jsonUnescape(json.substring(i + 1, end));
                int j = skipWs(json, end + 1);
                if (braceDepth == 1 && "name".equals(key)
                        && j < json.length() && json.charAt(j) == ':') {
                    int v = skipWs(json, j + 1);
                    if (v < json.length() && json.charAt(v) == '"') {
                        int vend = stringEnd(json, v);
                        if (vend < 0) break;
                        String name = jsonUnescape(
                                json.substring(v + 1, vend));
                        if (!name.isEmpty()) out.add(name);
                        i = vend + 1;
                        continue;
                    }
                }
                i = end + 1;
                continue;
            }
            if (c == '{') braceDepth++;
            else if (c == '}') braceDepth--;
            else if (c == ']' && braceDepth == 0) break;
            i++;
        }
        return out;
    }

    /** MCP endpoint URL: http/https (streamable HTTP) or ws/wss. */
    public static boolean validMcpUrl(String url) {
        return validUrl(url, "http", "https", "ws", "wss");
    }

    // ------------------------------------------------- barge-in / echo guard

    /**
     * Whether what the microphone heard is (mostly) Ultron's own voice:
     * at least 60% of the heard content tokens appear in the spoken
     * text. Diacritics-insensitive, token based, so a heard fragment
     * of a longer spoken sentence still counts as echo.
     */
    public static boolean isEcho(String spoken, String heard) {
        List<String> heardToks = contentTokens(heard);
        if (heardToks.isEmpty()) return false;
        Set<String> spokenSet = new HashSet<String>(contentTokens(spoken));
        if (spokenSet.isEmpty()) return false;
        int hit = 0;
        for (String t : heardToks) if (spokenSet.contains(t)) hit++;
        return (double) hit / (double) heardToks.size() >= 0.6;
    }

    /** Unique folded tokens of length &gt;= 2 (single token kept as-is). */
    private static List<String> contentTokens(String s) {
        LinkedHashSet<String> set = new LinkedHashSet<String>();
        for (String t : tokens(s)) {
            if (t.length() >= 2) set.add(t);
        }
        if (set.isEmpty()) {
            List<String> all = tokens(s);
            if (!all.isEmpty()) set.add(all.get(0));
        }
        return new ArrayList<String>(set);
    }

    private static final Set<String> STOP_TOKENS = new HashSet<String>(
            Arrays.asList("stop", "zastav", "prestan", "ticho", "quiet",
                    "pauza", "pause", "halt"));
    private static final Set<String> WAKE_TOKENS = new HashSet<String>(
            Arrays.asList("ultron", "jarvis"));
    private static final Set<String> FILLER_TOKENS = new HashSet<String>(
            Arrays.asList("ehm", "hm", "hmm", "uh", "um", "ee", "no"));

    /**
     * Full-duplex barge-in decision. heard is what the microphone
     * picked up, spokenText is what Ultron is currently saying (for
     * the echo comparison; empty/null when it is not speaking).
     *
     * Stop and wake words always interrupt, even with the echo guard
     * on. Otherwise, with the echo guard on, Ultron's own voice
     * (isEcho) never interrupts; real user speech does. Fillers and
     * empty input never interrupt.
     */
    public static boolean shouldBargeIn(String heard, String spokenText,
                                        boolean echoGuardOn) {
        List<String> toks = tokens(heard);
        if (toks.isEmpty()) return false;
        if (hasToken(toks, STOP_TOKENS.toArray(new String[0]))) return true;
        if (hasToken(toks, WAKE_TOKENS.toArray(new String[0]))) return true;
        boolean onlyFiller = true;
        for (String t : toks) {
            if (!FILLER_TOKENS.contains(t) && t.length() >= 2) {
                onlyFiller = false;
                break;
            }
        }
        if (onlyFiller) return false;
        if (echoGuardOn && isEcho(spokenText, heard)) return false;
        return true;
    }

    // ------------------------------------------------------- TF-IDF memory

    private static final Set<String> STOPWORDS = new HashSet<String>(
            Arrays.asList(
                    // Slovak
                    "ako", "pre", "pri", "nad", "pod", "kedy", "kde",
                    "ktory", "ktora", "ktore", "toto", "tento", "tato",
                    "som", "sme", "ste", "nie", "ano", "ale", "aj",
                    "vsetko", "nieco", "prosim", "dakujem", "moj",
                    "moja", "moje", "tvoj", "jeho", "jej", "ich",
                    // English
                    "the", "and", "for", "with", "what", "when", "where",
                    "which", "this", "that", "from", "about", "have",
                    "has", "are", "was", "were", "you", "your", "please",
                    "thanks", "thank"));

    /**
     * TF-IDF cosine search over docs (memory facts / document chunks).
     * Diacritics folded, SK/EN stopwords dropped, light Slovak
     * stemming (trailing vowel stripped on longer words, so "kava"
     * matches "kavu"). Returns indices of docs with positive score,
     * best first (lower index wins ties), at most topN.
     */
    public static List<Integer> tfidfSearch(String query,
            List<String> docs, int topN) {
        List<Integer> out = new ArrayList<Integer>();
        if (query == null || docs == null || docs.isEmpty() || topN <= 0) {
            return out;
        }
        List<Map<String, Integer>> docTf =
                new ArrayList<Map<String, Integer>>();
        Map<String, Integer> df = new HashMap<String, Integer>();
        for (String doc : docs) {
            Map<String, Integer> tf = termFreq(doc);
            docTf.add(tf);
            for (String term : tf.keySet()) {
                Integer n = df.get(term);
                df.put(term, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
            }
        }
        Map<String, Integer> queryTf = termFreq(query);
        // Query terms absent from every doc cannot rank anything.
        queryTf.keySet().retainAll(df.keySet());
        if (queryTf.isEmpty()) return out;
        int n = docs.size();
        Map<String, Double> queryVec = new HashMap<String, Double>();
        double queryNorm = 0.0;
        for (Map.Entry<String, Integer> e : queryTf.entrySet()) {
            double w = tfWeight(e.getValue().intValue())
                    * idf(n, df.get(e.getKey()).intValue());
            queryVec.put(e.getKey(), Double.valueOf(w));
            queryNorm += w * w;
        }
        queryNorm = Math.sqrt(queryNorm);
        if (queryNorm == 0.0) return out;
        final Map<Integer, Double> scores = new HashMap<Integer, Double>();
        for (int i = 0; i < n; i++) {
            Map<String, Integer> tf = docTf.get(i);
            if (tf.isEmpty()) continue;
            double dot = 0.0, docNorm = 0.0;
            for (Map.Entry<String, Integer> e : tf.entrySet()) {
                double w = tfWeight(e.getValue().intValue())
                        * idf(n, df.get(e.getKey()).intValue());
                docNorm += w * w;
                Double qw = queryVec.get(e.getKey());
                if (qw != null) dot += qw.doubleValue() * w;
            }
            if (dot <= 0.0 || docNorm == 0.0) continue;
            double score = dot / (queryNorm * Math.sqrt(docNorm));
            if (score > 0.0) {
                scores.put(Integer.valueOf(i), Double.valueOf(score));
            }
        }
        List<Integer> idx = new ArrayList<Integer>(scores.keySet());
        Collections.sort(idx, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) {
                int c = Double.compare(scores.get(b).doubleValue(),
                        scores.get(a).doubleValue());
                return c != 0 ? c : Integer.compare(a.intValue(),
                        b.intValue());
            }
        });
        for (int i = 0; i < idx.size() && i < topN; i++) out.add(idx.get(i));
        return out;
    }

    private static Map<String, Integer> termFreq(String text) {
        Map<String, Integer> tf = new HashMap<String, Integer>();
        for (String tok : tokens(text)) {
            if (tok.length() < 2 || STOPWORDS.contains(tok)) continue;
            String term = stem(tok);
            Integer n = tf.get(term);
            tf.put(term, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
        }
        return tf;
    }

    /** Light stemming: strip one trailing vowel on words of 4+ chars
     *  ("kava"/"kavu" -&gt; "kav", "doma"/"domu" -&gt; "dom"). */
    private static String stem(String tok) {
        if (tok.length() >= 4) {
            char last = tok.charAt(tok.length() - 1);
            if ("aeiouy".indexOf(last) >= 0) {
                return tok.substring(0, tok.length() - 1);
            }
        }
        return tok;
    }

    private static double tfWeight(int count) {
        return 1.0 + Math.log(count);
    }

    private static double idf(int docCount, int docFreq) {
        return Math.log((docCount + 1.0) / (docFreq + 1.0)) + 1.0;
    }

    /** Cosine similarity, clamped to [-1, 1]. Null, mismatched lengths
     *  or a zero vector -&gt; 0. */
    public static double cosine(double[] a, double[] b) {
        if (a == null || b == null || a.length != b.length
                || a.length == 0) {
            return 0.0;
        }
        double dot = 0.0, na = 0.0, nb = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        if (na == 0.0 || nb == 0.0) return 0.0;
        double c = dot / (Math.sqrt(na) * Math.sqrt(nb));
        return Math.max(-1.0, Math.min(1.0, c));
    }

    // ----------------------------------------------------- sync / checksum

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(
                    (text == null ? "" : text)
                            .getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            // SHA-256 is guaranteed on every JVM/Android runtime.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Lowercase hex SHA-256 of the UTF-8 text. Null hashes as "". */
    public static String sha256Hex(String text) {
        byte[] digest = sha256(text);
        StringBuilder b = new StringBuilder(digest.length * 2);
        for (byte v : digest) {
            b.append(Character.forDigit((v >> 4) & 0xF, 16));
            b.append(Character.forDigit(v & 0xF, 16));
        }
        return b.toString();
    }

    /**
     * Merges memory facts, deduplicated diacritics/case-insensitively
     * (folded, whitespace collapsed, trailing punctuation ignored).
     * Existing order is kept, then new incoming facts in their order;
     * the first spelling of a fact wins. Null/blank facts are skipped.
     */
    public static List<String> mergeFacts(List<String> existing,
                                          List<String> incoming) {
        List<String> out = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        List<List<String>> both = Arrays.asList(existing, incoming);
        for (List<String> list : both) {
            if (list == null) continue;
            for (String fact : list) {
                if (fact == null) continue;
                String trimmed = fact.trim();
                if (trimmed.isEmpty()) continue;
                String key = fold(trimmed).replaceAll("\\s+", " ")
                        .replaceAll("[.!?]+$", "").trim();
                if (key.isEmpty() || !seen.add(key)) continue;
                out.add(trimmed);
            }
        }
        return out;
    }

    /**
     * Validates a cross-device memory-sync envelope:
     * {"app":"VISION","kind":"memory-sync","facts":[...],
     *  "checksum":"&lt;sha256 hex&gt;"}
     * The checksum is sha256Hex of the facts joined with "\n" (a
     * "payload"/"data" string field is hashed instead when there is
     * no facts array). An envelope with neither facts nor payload is
     * accepted on a well-formed 64-hex checksum alone. Anything else
     * (wrong app/kind, missing or mismatched checksum) is rejected.
     */
    public static boolean validSyncEnvelope(String json) {
        if (json == null || json.trim().isEmpty()) return false;
        String app = jsonStringField(json, "app");
        String kind = jsonStringField(json, "kind");
        String checksum = jsonStringField(json, "checksum");
        if (app == null || !"ultron".equals(fold(app).trim())) return false;
        if (kind == null || !"memory-sync".equals(norm(kind))) return false;
        if (checksum == null
                || !checksum.trim().matches("[0-9a-fA-F]{64}")) {
            return false;
        }
        String want = checksum.trim().toLowerCase(Locale.ROOT);
        List<String> facts = jsonStringArray(json, "facts");
        if (facts != null) {
            String joined = join(facts, "\n");
            return want.equals(sha256Hex(joined))
                    || want.equals(sha256Hex(join(facts, "")));
        }
        String payload = jsonStringField(json, "payload");
        if (payload == null) payload = jsonStringField(json, "data");
        if (payload != null) return want.equals(sha256Hex(payload));
        return true;
    }

    // ---------------------------------------------------------- PC windows

    private static final Pattern WIN_ID_TITLE = Pattern.compile(
            "(?i)^id\\s*[=:]\\s*(\\S+?)\\s*[,;]\\s*title\\s*[=:]\\s*(.+)$");
    private static final Pattern WIN_PIPE = Pattern.compile(
            "^\\[?([^\\s\\]|]{1,64})\\]?\\s*\\|\\s*(.+)$");
    private static final Pattern WIN_BRACKET = Pattern.compile(
            "^\\[(\\S+)\\]\\s+(.+)$");
    private static final Pattern WIN_SEP = Pattern.compile(
            "^(0[xX][0-9a-fA-F]+|\\d+)\\s*[:\\-\\t]\\s*(.+)$");
    private static final Pattern WIN_SPACES = Pattern.compile(
            "^(0[xX][0-9a-fA-F]+|\\d+)\\s{2,}(.+)$");

    /**
     * Parses a PC window list, one window per line, into {id, title}
     * pairs. Accepted line shapes:
     *   12345 | Title        0x1A2B | Title      [12345] Title
     *   12345: Title         12345 - Title       12345&lt;tab&gt;Title
     *   id=12345, title=Title                    12345  Title (2+ spaces)
     * Header/blank/unrecognised lines are skipped.
     */
    public static List<String[]> parsePcWindows(String text) {
        List<String[]> out = new ArrayList<String[]>();
        if (text == null) return out;
        Pattern[] pats = {WIN_ID_TITLE, WIN_PIPE, WIN_BRACKET, WIN_SEP,
                WIN_SPACES};
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            String low = fold(t);
            if (low.startsWith("id") && low.contains("title")
                    && !t.contains("=") && !t.contains(":")) {
                continue; // header row
            }
            for (Pattern p : pats) {
                Matcher m = p.matcher(t);
                if (m.matches()) {
                    String id = m.group(1).trim();
                    String title = m.group(2).trim();
                    if (!id.isEmpty() && !title.isEmpty()
                            && !"id".equalsIgnoreCase(id)) {
                        out.add(new String[]{id, title});
                    }
                    break;
                }
            }
        }
        return out;
    }

    private static final Set<String> WINDOW_ACTIONS = new HashSet<String>(
            Arrays.asList(
                    "focus", "zaostri", "activate", "aktivuj",
                    "close", "zavri", "zavriet",
                    "minimize", "minimalizuj", "minimalizovat",
                    "maximize", "maximalizuj", "maximalizovat",
                    "restore", "obnov", "obnovit",
                    "hide", "skry", "skryt", "show", "zobraz", "zobrazit",
                    "front", "bring_to_front", "dopredu",
                    "move", "presun", "presunut",
                    "resize", "fullscreen", "celu_obrazovku"));

    /** Whether a PC window action name is supported (SK/EN, folded,
     *  spaces/hyphens read as underscores). */
    public static boolean validWindowAction(String action) {
        if (action == null) return false;
        String a = fold(action).trim().replaceAll("[\\s\\-]+", "_");
        return WINDOW_ACTIONS.contains(a);
    }

    // --------------------------------------------------------- audio device

    /**
     * Picks an audio device by name: exact match first
     * (diacritics/case-insensitive), then a name containing the
     * preferred text (or vice versa), then generic kinds
     * (bluetooth / headset / sluchadla / speaker / reproduktor /
     * mikrofon). Falls back to the first device; "" when the list is
     * empty. A null/blank preference means "the default" = first.
     */
    public static String pickAudioDevice(List<String> names,
                                         String preferred) {
        List<String> clean = new ArrayList<String>();
        if (names != null) {
            for (String n : names) {
                if (n != null && !n.trim().isEmpty()) clean.add(n.trim());
            }
        }
        if (clean.isEmpty()) return "";
        String pref = fold(preferred).trim();
        if (pref.isEmpty()) return clean.get(0);
        for (String n : clean) {
            if (fold(n).trim().equals(pref)) return n;
        }
        for (String n : clean) {
            String f = fold(n);
            if (f.contains(pref) || pref.contains(f.trim())) return n;
        }
        String[] kindWords = kindWords(pref);
        if (kindWords != null) {
            for (String n : clean) {
                String f = fold(n);
                for (String w : kindWords) {
                    if (f.contains(w)) return n;
                }
            }
        }
        return clean.get(0);
    }

    private static String[] kindWords(String pref) {
        if (pref.contains("bluetooth") || pref.equals("bt")) {
            return new String[]{"bluetooth", " bt", "bt "};
        }
        if (pref.contains("sluchad") || pref.contains("headset")
                || pref.contains("headphone") || pref.contains("earbud")) {
            return new String[]{"sluchad", "headset", "headphone",
                    "earbud", "airpods", "buds"};
        }
        if (pref.contains("reproduktor") || pref.contains("speaker")) {
            return new String[]{"reproduktor", "speaker", "soundbar"};
        }
        if (pref.contains("mikrofon") || pref.contains("microphone")
                || pref.equals("mic")) {
            return new String[]{"mikrofon", "microphone", " mic"};
        }
        return null;
    }

    // -------------------------------------------------------------- session

    private static final char SEP = '\u001f';

    /** Escapes backslash, the unit separator and newlines (as Batch). */
    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') b.append("\\\\");
            else if (c == SEP) b.append("\\u001f");
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else b.append(c);
        }
        return b.toString();
    }

    private static String unesc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                if (n == '\\') { b.append('\\'); i++; continue; }
                if (n == 'n') { b.append('\n'); i++; continue; }
                if (n == 'r') { b.append('\r'); i++; continue; }
                if (n == 'u' && s.startsWith("u001f", i + 1)) {
                    b.append(SEP); i += 5; continue;
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    /**
     * Encodes session fields into one line, fields separated by the
     * unit separator, same escaping as Batch records. Null/empty
     * array -&gt; "". (A single empty field also encodes to "".)
     */
    public static String encodeSession(String[] fields) {
        if (fields == null || fields.length == 0) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) b.append(SEP);
            b.append(esc(fields[i]));
        }
        return b.toString();
    }

    /** Inverse of encodeSession. Null/empty -&gt; empty list. */
    public static List<String> decodeSession(String encoded) {
        List<String> out = new ArrayList<String>();
        if (encoded == null || encoded.isEmpty()) return out;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            if (c == SEP) {
                out.add(unesc(cur.toString()));
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(unesc(cur.toString()));
        return out;
    }

    /**
     * Whether a saved session should be restored: only after a crash
     * or with a pending task, and only while it is at most 24 hours
     * old. A negative age (clock skew) counts as fresh.
     */
    public static boolean shouldRestoreSession(long ageMs, boolean crashed,
                                               boolean hasPending) {
        if (!crashed && !hasPending) return false;
        long age = Math.max(0L, ageMs);
        return age <= 24L * 60L * 60L * 1000L;
    }

    // ------------------------------------------------------------- commands

    public static final String CMD_PRESENCE = "presence";
    public static final String CMD_DISCORD = "discord";
    public static final String CMD_OBS = "obs";
    public static final String CMD_MCP = "mcp";
    public static final String CMD_BROWSER = "browser";
    public static final String CMD_MEMORY_SEARCH = "memory_search";
    public static final String CMD_SYNC_EXPORT = "sync_export";
    public static final String CMD_SYNC_IMPORT = "sync_import";
    public static final String CMD_PC_WINDOWS = "pc_windows";
    public static final String CMD_AUDIO_DEVICES = "audio_devices";
    public static final String CMD_BARGE_IN = "barge_in";

    /**
     * Routes a SK/EN voice/text command to a Batch33 action:
     * "presence", "discord", "obs", "mcp", "browser",
     * "memory_search", "sync_export", "sync_import", "pc_windows",
     * "audio_devices" or "barge_in". Null when nothing matches.
     * More specific routes win (sync/memory/pc/audio before the
     * one-word discord/obs/mcp/browser/presence routes).
     */
    public static String parseCommand(String raw) {
        if (raw == null) return null;
        String s = fold(raw).trim();
        if (s.isEmpty()) return null;
        List<String> toks = tokens(s);
        if (toks.isEmpty()) return null;

        boolean syncWord = hasToken(toks, "sync", "synchronizacia",
                "synchronizuj", "synchronize", "synchronise")
                || s.contains("synchroniz");
        if (syncWord || hasToken(toks, "export", "exportuj", "import",
                "importuj")) {
            boolean memoryWord = hasToken(toks, "pamat", "pamati",
                    "pamate", "memory", "facts", "fakty");
            if (syncWord || memoryWord) {
                if (hasToken(toks, "export", "exportuj", "exportovat",
                        "zalohuj", "backup")) {
                    return CMD_SYNC_EXPORT;
                }
                if (hasToken(toks, "import", "importuj", "importovat",
                        "nacitaj", "restore")) {
                    return CMD_SYNC_IMPORT;
                }
                if (syncWord && memoryWord) return CMD_SYNC_EXPORT;
            }
        }

        if ((hasToken(toks, "pamat", "pamati", "pamatas", "pamatam",
                        "memory", "remember")
                && hasToken(toks, "hladaj", "hladat", "najdi", "search",
                        "find", "co", "what"))
                || s.contains("hladaj v pamati")
                || s.contains("search memory")
                || s.contains("memory search")
                || hasToken(toks, "rag")) {
            return CMD_MEMORY_SEARCH;
        }

        if ((hasToken(toks, "pc", "pocitac", "pocitaci", "computer")
                && hasToken(toks, "okna", "okien", "okno", "windows",
                        "window"))
                || s.contains("zoznam okien")
                || s.contains("list windows")) {
            return CMD_PC_WINDOWS;
        }

        if ((hasToken(toks, "audio", "zvuk", "zvukove", "zvukovy")
                && hasToken(toks, "zariadenia", "zariadeni",
                        "zariadenie", "devices", "device"))
                || s.contains("audio devices")
                || (hasToken(toks, "vyber", "prepni", "switch", "pick")
                        && hasToken(toks, "reproduktor", "sluchadla",
                                "mikrofon", "speaker", "headset"))) {
            return CMD_AUDIO_DEVICES;
        }

        if (hasToken(toks, "barge")
                || s.contains("full duplex") || s.contains("full-duplex")
                || (hasToken(toks, "prerusovanie", "prerusit",
                        "prerusuj", "interrupt", "interruption")
                        && hasToken(toks, "hovor", "hovoru", "hovoris",
                                "rozhovor", "rozhovoru", "rec",
                                "speaking", "speech", "zapni", "vypni",
                                "enable", "disable", "on", "off"))) {
            return CMD_BARGE_IN;
        }

        if (hasToken(toks, "discord", "discorde", "discordu")) {
            return CMD_DISCORD;
        }

        if (hasToken(toks, "obs", "stream", "streaming", "streamuj",
                "vysielanie", "vysielaj")) {
            return CMD_OBS;
        }

        if (hasToken(toks, "mcp")) return CMD_MCP;

        if (hasToken(toks, "browser", "prehliadac", "prehliadaci",
                "rezervacia", "rezervaciu", "rezervuj", "rezervovat",
                "reservation", "reserve")
                || (hasToken(toks, "book")
                        && hasToken(toks, "table", "hotel", "flight",
                                "ticket", "tickets", "room"))) {
            return CMD_BROWSER;
        }

        if (hasToken(toks, "presence", "prichod", "prichode", "odchod",
                "odchode")
                || s.contains("som doma") || s.contains("am i home")
                || s.contains("home status")
                || s.contains("prichod domov")
                || s.contains("odchod z domu")) {
            return CMD_PRESENCE;
        }

        return null;
    }

    // -------------------------------------------------------------- helpers

    private static String join(List<String> parts, String sep) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (b.length() > 0) b.append(sep);
            b.append(p == null ? "" : p);
        }
        return b.toString();
    }

    /** Escapes a string for embedding in a JSON string literal. */
    private static String jsonEscape(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                case '\b': b.append("\\b"); break;
                case '\f': b.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        b.append(String.format(Locale.ROOT,
                                "\\u%04x", Integer.valueOf(c)));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.toString();
    }

    /** Index of the closing quote of the JSON string starting at start
     *  (which must point at the opening quote), or -1. */
    private static int stringEnd(String json, int start) {
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '\\') { i++; continue; }
            if (c == '"') return i;
        }
        return -1;
    }

    private static int skipWs(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    /** Unescapes the inside of a JSON string literal. */
    private static String jsonUnescape(String s) {
        if (s == null || s.indexOf('\\') < 0) return s == null ? "" : s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                switch (n) {
                    case 'n': b.append('\n'); i++; continue;
                    case 'r': b.append('\r'); i++; continue;
                    case 't': b.append('\t'); i++; continue;
                    case 'b': b.append('\b'); i++; continue;
                    case 'f': b.append('\f'); i++; continue;
                    case '/': b.append('/'); i++; continue;
                    case '\\': b.append('\\'); i++; continue;
                    case '"': b.append('"'); i++; continue;
                    case 'u':
                        if (i + 5 < s.length()) {
                            try {
                                b.append((char) Integer.parseInt(
                                        s.substring(i + 2, i + 6), 16));
                                i += 5;
                                continue;
                            } catch (NumberFormatException ignored) {
                                // fall through, keep literally
                            }
                        }
                        break;
                    default:
                        break;
                }
            }
            b.append(c);
        }
        return b.toString();
    }

    /** First string value of "field" in a flat-ish JSON text, or null. */
    private static String jsonStringField(String json, String field) {
        Pattern p = Pattern.compile(
                "\"" + Pattern.quote(field) + "\"\\s*:\\s*\"");
        Matcher m = p.matcher(json);
        if (!m.find()) return null;
        int start = m.end() - 1;
        int end = stringEnd(json, start);
        if (end < 0) return null;
        return jsonUnescape(json.substring(start + 1, end));
    }

    /** String elements of "field":[...] or null when the field is not
     *  an array of strings. */
    private static List<String> jsonStringArray(String json, String field) {
        Pattern p = Pattern.compile(
                "\"" + Pattern.quote(field) + "\"\\s*:\\s*\\[");
        Matcher m = p.matcher(json);
        if (!m.find()) return null;
        List<String> out = new ArrayList<String>();
        int i = m.end();
        while (i < json.length()) {
            i = skipWs(json, i);
            if (i >= json.length()) return null;
            char c = json.charAt(i);
            if (c == ']') return out;
            if (c == ',') { i++; continue; }
            if (c != '"') return null; // non-string element
            int end = stringEnd(json, i);
            if (end < 0) return null;
            out.add(jsonUnescape(json.substring(i + 1, end)));
            i = end + 1;
        }
        return null;
    }

    /**
     * Splits a URL into {scheme, host, rest(path+query+fragment)} with
     * scheme/host lowercased, or null when it is not a well-formed
     * absolute URL with a valid host and optional valid port. Userinfo
     * and spaces are rejected.
     */
    private static String[] splitUrl(String url) {
        if (url == null) return null;
        String u = url.trim();
        if (u.isEmpty() || u.contains(" ") || u.contains("\t")) return null;
        int schemeEnd = u.indexOf("://");
        if (schemeEnd <= 0) return null;
        String scheme = u.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
        if (!scheme.matches("[a-z][a-z0-9+.-]*")) return null;
        String after = u.substring(schemeEnd + 3);
        if (after.isEmpty()) return null;
        int cut = after.length();
        for (int i = 0; i < after.length(); i++) {
            char c = after.charAt(i);
            if (c == '/' || c == '?' || c == '#') { cut = i; break; }
        }
        String authority = after.substring(0, cut);
        String rest = after.substring(cut);
        if (authority.isEmpty() || authority.contains("@")) return null;
        String host = authority;
        int colon = authority.lastIndexOf(':');
        if (colon >= 0) {
            host = authority.substring(0, colon);
            String port = authority.substring(colon + 1);
            if (!port.matches("\\d{1,5}")) return null;
            int p = Integer.parseInt(port);
            if (p < 1 || p > 65535) return null;
        }
        host = host.toLowerCase(Locale.ROOT);
        if (!validHost(host)) return null;
        return new String[]{scheme, host, rest};
    }

    private static boolean validUrl(String url, String... schemes) {
        String[] parts = splitUrl(url);
        if (parts == null) return false;
        for (String s : schemes) if (s.equals(parts[0])) return true;
        return false;
    }

    /** Hostname, localhost or IPv4 (no scheme/port/spaces/underscore). */
    private static boolean validHost(String host) {
        if (host == null || host.isEmpty() || host.length() > 253) {
            return false;
        }
        if ("localhost".equals(host)) return true;
        if (host.matches("[0-9.]+")) {
            String[] octets = host.split("\\.", -1);
            if (octets.length != 4) return false;
            for (String o : octets) {
                if (o.isEmpty() || o.length() > 3) return false;
                int v = Integer.parseInt(o);
                if (v < 0 || v > 255) return false;
            }
            return true;
        }
        for (String label : host.split("\\.", -1)) {
            if (label.isEmpty() || label.length() > 63) return false;
            if (!label.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?")) {
                return false;
            }
        }
        return true;
    }
}
