package sk.vision.assistant;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** v2.0 network services, all keyless public APIs where possible:
 *  forecast, Slovak RSS news, crypto, currency, Steam CS2 price,
 *  ping/DNS/IP, speed test, price-watch fetch, deep-research lite,
 *  OpenAI-compatible provider and Gemini model ladder.
 *  Blocking calls — run on background threads. */
public final class Net2 {
    private Net2() {}

    static String httpGet(String url, int timeoutMs) throws Exception {
        HttpURLConnection c = Net.trackHttp(
                (HttpURLConnection) new URL(url).openConnection());
        c.setConnectTimeout(timeoutMs);
        c.setReadTimeout(timeoutMs);
        c.setRequestProperty("User-Agent", "VISION/8.4.0 (Android)");
        c.setInstanceFollowRedirects(true);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 200 && code < 400
                    ? c.getInputStream() : c.getErrorStream();
            if (in == null) throw new Exception("HTTP " + code);
            return readAll(in);
        } finally {
            Net.untrackHttp(c);
            c.disconnect();
        }
    }

    static String readAll(InputStream in) throws Exception {
        BufferedReader br = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        br.close();
        return sb.toString();
    }

    private static double[] geocode(String city) throws Exception {
        String geo = httpGet("https://geocoding-api.open-meteo.com/v1/search?name="
                + URLEncoder.encode(city, "UTF-8") + "&count=1&language=sk&format=json", 8000);
        JSONObject g = new JSONObject(geo);
        JSONArray results = g.optJSONArray("results");
        if (results == null || results.length() == 0) return null;
        JSONObject place = results.getJSONObject(0);
        return new double[]{place.getDouble("latitude"), place.getDouble("longitude")};
    }

    public static String hourlyForecast(String city, boolean en) {
        try {
            double[] ll = geocode(city);
            if (ll == null) return en ? "City not found." : "Mesto sa nenašlo.";
            String fc = httpGet("https://api.open-meteo.com/v1/forecast?latitude=" + ll[0]
                    + "&longitude=" + ll[1]
                    + "&hourly=temperature_2m,weather_code,precipitation_probability"
                    + "&timezone=auto&forecast_days=2", 9000);
            JSONObject f = new JSONObject(fc);
            JSONObject hourly = f.getJSONObject("hourly");
            JSONArray times = hourly.getJSONArray("time");
            JSONArray temps = hourly.getJSONArray("temperature_2m");
            JSONArray codes = hourly.getJSONArray("weather_code");
            JSONArray rain = hourly.optJSONArray("precipitation_probability");
            String nowHour = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH",
                    Locale.ROOT).format(new java.util.Date());
            int start = 0;
            for (int i = 0; i < times.length(); i++) {
                if (times.optString(i).startsWith(nowHour)) { start = i; break; }
            }
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Hourly forecast for " : "Hodinová predpoveď pre ")
                    .append(city).append(":\n");
            for (int i = start; i < Math.min(start + 12, times.length()); i++) {
                String hh = times.optString(i).substring(11, 16);
                sb.append("• ").append(hh).append("  ")
                        .append(Math.round(temps.optDouble(i))).append(" °C, ")
                        .append(Net.codeText(codes.optInt(i)));
                if (rain != null && !rain.isNull(i)) {
                    sb.append(", ").append(en ? "rain " : "dážď ")
                            .append(rain.optInt(i)).append(" %");
                }
                sb.append('\n');
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "Hourly forecast failed (" : "Hodinová predpoveď zlyhala (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    public static String weekForecast(String city, boolean en) {
        return weekForecast(city,en,0);
    }
    static String weekForecast(String city,boolean en,int dayIndex){
        try {
            double[] ll = geocode(city);
            if (ll == null) return en ? "City not found." : "Mesto sa nenašlo.";
            String fc = httpGet("https://api.open-meteo.com/v1/forecast?latitude=" + ll[0]
                    + "&longitude=" + ll[1]
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,"
                    + "precipitation_probability_max&timezone=auto&forecast_days=7", 9000);
            JSONObject daily = new JSONObject(fc).getJSONObject("daily");
            JSONArray times = daily.getJSONArray("time");
            JSONArray codes = daily.getJSONArray("weather_code");
            JSONArray max = daily.getJSONArray("temperature_2m_max");
            JSONArray min = daily.getJSONArray("temperature_2m_min");
            JSONArray rain = daily.optJSONArray("precipitation_probability_max");
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat(
                    "yyyy-MM-dd", Locale.ROOT);
            java.text.SimpleDateFormat out = new java.text.SimpleDateFormat(
                    "EEEE d.M.", Locale.forLanguageTag(en ? "en" : "sk"));
            StringBuilder sb = new StringBuilder();
            if(dayIndex>=times.length())return "Predpoveď nie je dostupná.";
            sb.append(dayIndex>0?"":en ? "7-day forecast for " : "Predpoveď na 7 dní pre ")
                    .append(city).append(":\n");
            for (int i = dayIndex; i < times.length() && (dayIndex==0||i==dayIndex); i++) {
                String day = times.optString(i);
                try { day = out.format(in.parse(day)); } catch (Exception ignored) {}
                sb.append("• ").append(day).append(": ")
                        .append(Math.round(min.optDouble(i))).append(" až ")
                        .append(Math.round(max.optDouble(i))).append(" °C, ")
                        .append(Net.codeText(codes.optInt(i)));
                if (rain != null && !rain.isNull(i)) {
                    sb.append(", ").append(en ? "rain " : "dážď ")
                            .append(rain.optInt(i)).append(" %");
                }
                sb.append('\n');
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "Weekly forecast failed (" : "Týždenná predpoveď zlyhala (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    // ---------------- Slovak RSS news ----------------
    public static String slovakNews(boolean en) {
        String[] feeds = {
            "https://www.aktuality.sk/rss/",
            "https://dennikn.sk/feed/",
            "https://www.sme.sk/rss-title",
        };
        // 8.9: merge up to two responding feeds, each labelled with its
        // source host, so headlines are not single-source. Falls back to
        // one feed when the others do not respond.
        StringBuilder sb = new StringBuilder();
        int used = 0;
        for (String feed : feeds) {
            if (used >= 2) break;
            try {
                String xml = httpGet(feed, 4500);
                List<String[]> items = parseRss(xml, used == 0 ? 5 : 4);
                if (!items.isEmpty()) {
                    if (used == 0) sb.append(en ? "Latest Slovak headlines:\n"
                            : "Najnovšie slovenské správy:\n");
                    sb.append(new java.net.URL(feed).getHost()).append("\n");
                    for (String[] it : items) {
                        sb.append("• ").append(it[0]).append('\n');
                        if (!it[1].isEmpty()) sb.append("  ").append(it[1]).append('\n');
                    }
                    used++;
                }
            } catch (Exception ignored) {}
        }
        if (used > 0) return sb.toString().trim();
        return en ? "News feeds did not respond. Check your connection."
                : "Spravodajské zdroje neodpovedali. Skontroluj pripojenie.";
    }

    static List<String[]> parseRss(String xml, int limit) {
        List<String[]> out = new ArrayList<>();
        Matcher items = Pattern.compile("(?s)<item>(.*?)</item>").matcher(xml);
        while (items.find() && out.size() < limit) {
            String block = items.group(1);
            String title = xmlTag(block, "title");
            String link = xmlTag(block, "link");
            if (!title.isEmpty()) out.add(new String[]{title, link});
        }
        return out;
    }

    private static String xmlTag(String block, String tag) {
        Matcher m = Pattern.compile("(?s)<" + tag + ">(.*?)</" + tag + ">").matcher(block);
        if (!m.find()) return "";
        String v = m.group(1)
                .replaceAll("(?s)<!\\[CDATA\\[(.*?)]]>", "$1")
                .replaceAll("<[^>]+>", "")
                .replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .trim();
        return v;
    }

    // ---------------- crypto / currency / CS2 ----------------
    public static String cryptoPrices(String foldedQuery, boolean en) {
        try {
            String ids = "bitcoin,ethereum,solana,cardano,dogecoin,ripple";
            String json = httpGet("https://api.coingecko.com/api/v3/simple/price?ids="
                    + ids + "&vs_currencies=eur&include_24hr_change=true", 9000);
            JSONObject o = new JSONObject(json);
            String[][] names = {{"bitcoin", "BTC"}, {"ethereum", "ETH"},
                {"solana", "SOL"}, {"cardano", "ADA"}, {"dogecoin", "DOGE"},
                {"ripple", "XRP"}};
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Crypto prices (CoinGecko):\n" : "Ceny kryptomien (CoinGecko):\n");
            for (String[] n : names) {
                JSONObject c = o.optJSONObject(n[0]);
                if (c == null) continue;
                double eur = c.optDouble("eur");
                double ch = c.optDouble("eur_24h_change");
                sb.append("• ").append(n[1]).append(": ")
                        .append(Tools.num(eur)).append(" € (")
                        .append(ch >= 0 ? "+" : "").append(Tools.num(ch))
                        .append(" % / 24 h)\n");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "Crypto prices failed (" : "Ceny kryptomien zlyhali (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    public static String currencyRates(String foldedQuery, boolean en) {
        try {
            String json = httpGet(
                    "https://api.frankfurter.app/latest?from=EUR&to=USD,CZK,PLN,GBP,HUF,CHF",
                    9000);
            JSONObject o = new JSONObject(json);
            JSONObject rates = o.getJSONObject("rates");
            String date = o.optString("date");
            // amount conversion if asked: "100 eur na czk" / "100 usd to eur"
            Matcher m = Pattern.compile(
                    "(\\d+(?:[.,]\\d+)?)\\s*(eur|usd|czk|pln|gbp|huf|chf)\\s+(?:na|to|v)\\s+(eur|usd|czk|pln|gbp|huf|chf)")
                    .matcher(foldedQuery);
            if (m.find()) {
                double amount = Tools.parseNum(m.group(1));
                String from = m.group(2).toUpperCase(Locale.ROOT);
                String to = m.group(3).toUpperCase(Locale.ROOT);
                double fromRate = "EUR".equals(from) ? 1.0 : rates.optDouble(from, 0);
                double toRate = "EUR".equals(to) ? 1.0 : rates.optDouble(to, 0);
                if (fromRate > 0 && toRate > 0) {
                    double out = amount / fromRate * toRate;
                    return Tools.num(amount) + " " + from + " = "
                            + Tools.num(out) + " " + to
                            + (en ? " (ECB rate " : " (kurz ECB ") + date + ").";
                }
            }
            StringBuilder sb = new StringBuilder();
            sb.append(en ? "Euro exchange rates (ECB, " : "Kurz eura (ECB, ")
                    .append(date).append("):\n");
            String[] codes = {"USD", "CZK", "PLN", "GBP", "HUF", "CHF"};
            for (String code : codes) {
                sb.append("• 1 € = ").append(Tools.num(rates.optDouble(code)))
                        .append(' ').append(code).append('\n');
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "Currency rates failed (" : "Kurz mien zlyhal (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    public static String cs2Price(String itemName, boolean en) {
        try {
            String name = itemName == null ? "" : itemName.trim();
            name = name.replaceFirst("(?i)^(cena cs2|cs2 cena|steam cena|cena skinu|skin price)\\s*", "")
                    .trim();
            if (name.isEmpty()) {
                return en ? "Tell me the item name, e.g. „CS2 price AK-47 Redline“."
                        : "Povedz názov itemu, napríklad „cena CS2 AK-47 Redline“.";
            }
            String url = "https://steamcommunity.com/market/priceoverview/?appid=730"
                    + "&currency=3&market_hash_name="
                    + URLEncoder.encode(name, "UTF-8");
            String json = httpGet(url, 9000);
            JSONObject o = new JSONObject(json);
            if (!o.optBoolean("success")) {
                return (en ? "Steam Market did not find „" : "Steam Market nenašiel „")
                        + name + "“. " + (en
                        ? "Try the exact English market name."
                        : "Skús presný anglický názov z marketu.");
            }
            StringBuilder sb = new StringBuilder();
            sb.append(name).append(":\n");
            if (o.has("lowest_price")) sb.append(en ? "• Lowest: " : "• Najnižšia: ")
                    .append(o.optString("lowest_price")).append('\n');
            if (o.has("median_price")) sb.append(en ? "• Median: " : "• Medián: ")
                    .append(o.optString("median_price")).append('\n');
            if (o.has("volume")) sb.append(en ? "• Volume 24 h: " : "• Objem 24 h: ")
                    .append(o.optString("volume")).append('\n');
            sb.append(en ? "Source: Steam Community Market."
                    : "Zdroj: Steam Community Market.");
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "CS2 price failed (" : "Cena CS2 zlyhala (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    // ---------------- ping / DNS / IP ----------------
    public static String pingDns(String folded, boolean en) {
        String host = folded.replaceFirst("^(ping|dns|whois)\\s+", "")
                .replaceFirst("^ip info\\s*", "").trim();
        if (host.isEmpty() || host.contains(" ")) host = "1.1.1.1";
        host = host.replaceFirst("^https?://", "").split("/")[0];
        StringBuilder sb = new StringBuilder();
        try {
            long t0 = System.currentTimeMillis();
            InetAddress[] addrs = InetAddress.getAllByName(host);
            long dnsMs = System.currentTimeMillis() - t0;
            sb.append(en ? "DNS for " : "DNS pre ").append(host)
                    .append(" (").append(dnsMs).append(" ms):\n");
            for (InetAddress a : addrs) {
                sb.append("• ").append(a.getHostAddress()).append('\n');
            }
            long p0 = System.currentTimeMillis();
            boolean reachable = addrs.length > 0 && addrs[0].isReachable(3000);
            long pingMs = System.currentTimeMillis() - p0;
            sb.append(en ? "Reachability: " : "Dostupnosť: ")
                    .append(reachable
                            ? (en ? "responds in ~" + pingMs + " ms"
                                  : "odpovedá za ~" + pingMs + " ms")
                            : (en ? "no ICMP reply (may still work over HTTPS)"
                                  : "bez ICMP odpovede (cez HTTPS môže fungovať)"));
            return sb.toString().trim();
        } catch (Exception e) {
            return (en ? "Lookup failed for " : "Vyhľadávanie zlyhalo pre ")
                    + host + " (" + e.getClass().getSimpleName() + ").";
        }
    }

    public static String publicIp(boolean en) {
        try {
            String ip = httpGet("https://api.ipify.org", 7000).trim();
            return (en ? "Your public IP: " : "Tvoja verejná IP: ") + ip;
        } catch (Exception e) {
            return en ? "Public IP lookup failed." : "Verejnú IP sa nepodarilo zistiť.";
        }
    }

    // ---------------- speed test ----------------
    public static String speedTest(boolean en) {
        try {
            String url = "https://speed.cloudflare.com/__down?bytes=5000000";
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "VISION/8.4.0 (Android)");
            long t0 = System.currentTimeMillis();
            InputStream in = c.getInputStream();
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) total += n;
            in.close();
            c.disconnect();
            double sec = Math.max(0.05, (System.currentTimeMillis() - t0) / 1000.0);
            double mbps = total * 8.0 / sec / 1e6;
            return (en ? "Download speed: ~" : "Rýchlosť sťahovania: ~")
                    + Tools.num(mbps) + " Mbit/s ("
                    + Tools.num(total / 1e6) + " MB za " + Tools.num(sec) + " s).";
        } catch (Exception e) {
            return (en ? "Speed test failed (" : "Test rýchlosti zlyhal (")
                    + e.getClass().getSimpleName() + ").";
        }
    }

    // ---------------- URL safety heuristic ----------------
    public static String urlCheck(String raw, boolean en) {
        Matcher m = Pattern.compile("(https?://[^\\s]+|www\\.[^\\s]+|[a-z0-9-]+\\.[a-z]{2,}[^\\s]*)",
                Pattern.CASE_INSENSITIVE).matcher(raw == null ? "" : raw);
        if (!m.find()) {
            return en ? "Send me the link to check."
                    : "Pošli mi odkaz, ktorý mám skontrolovať.";
        }
        String url = m.group(1);
        String host = url.replaceFirst("(?i)^https?://", "").split("/")[0]
                .split("@")[url.contains("@") ? 1 : 0].toLowerCase(Locale.ROOT);
        List<String> flags = new ArrayList<>();
        if (!url.toLowerCase(Locale.ROOT).startsWith("https://")) {
            flags.add(en ? "not HTTPS" : "nie je HTTPS");
        }
        if (host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
            flags.add(en ? "raw IP address instead of a domain"
                    : "číselná IP namiesto domény");
        }
        if (host.contains("xn--")) flags.add(en ? "punycode domain (possible lookalike)"
                : "punycode doména (možná napodobenina)");
        String[] brands = {"google", "facebook", "instagram", "paypal", "apple",
            "microsoft", "amazon", "slsp", "tatrabanka", "vub", "csob", "posta",
            "packeta", "steam", "binance"};
        String root = host.replaceFirst("^www\\.", "");
        for (String brand : brands) {
            if (root.contains(brand) && !root.equals(brand + ".com")
                    && !root.endsWith("." + brand + ".com")
                    && !root.equals(brand + ".sk") && !root.endsWith("." + brand + ".sk")
                    && !root.equals(brand + ".eu")) {
                flags.add((en ? "contains brand name „" : "obsahuje názov značky „")
                        + brand + "“ " + (en ? "but is not its official domain"
                        : "ale nie je to jej oficiálna doména"));
            }
        }
        String[] riskyTld = {".zip", ".mov", ".top", ".xyz", ".click", ".loan", ".work"};
        for (String tld : riskyTld) {
            if (root.endsWith(tld)) flags.add((en ? "often-abused TLD " : "často zneužívaná koncovka ") + tld);
        }
        if (root.length() > 32) flags.add(en ? "unusually long domain"
                : "nezvyčajne dlhá doména");
        if ((root.length() - root.replace("-", "").length()) >= 3) {
            flags.add(en ? "many hyphens in domain" : "veľa pomlčiek v doméne");
        }
        String verdict;
        if (flags.isEmpty()) {
            verdict = en ? "No obvious warning signs found. This is an estimate, "
                    + "not a guarantee — still check who sent the link."
                    : "Nenašiel som zjavné varovné znaky. Je to odhad, nie záruka — "
                    + "aj tak si over, kto odkaz poslal.";
        } else {
            verdict = (en ? "Caution (estimate): " : "Pozor (odhad): ")
                    + String.join("; ", flags) + ". "
                    + (en ? "Do not enter passwords or card details there."
                          : "Nezadávaj tam heslá ani údaje z karty.");
        }
        return (en ? "Link check for " : "Kontrola odkazu pre ") + host + ":\n" + verdict;
    }

    // ---------------- price watch fetch ----------------
    /** Fetches a page and extracts the first plausible price. -1 if none. */
    public static double fetchPrice(String url) {
        try {
            String html = httpGet(url, 10000);
            String text = html.replaceAll("(?s)<script.*?</script>", " ")
                    .replaceAll("(?s)<style.*?</style>", " ")
                    .replaceAll("<[^>]+>", " ");
            Matcher m = Pattern.compile(
                    "(\\d{1,6}(?:[\\s.]\\d{3})*(?:,\\d{2})?)\\s*(?:€|EUR)")
                    .matcher(text);
            double best = -1;
            while (m.find()) {
                String num = m.group(1).replaceAll("[\\s.]", "").replace(',', '.');
                try {
                    double v = Double.parseDouble(num);
                    if (v > 0 && v < 1000000 && (best < 0 || v < best)) best = v;
                } catch (Exception ignored) {}
            }
            return best;
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------------- deep research lite ----------------
    public static final class Source {
        public String title = "", url = "", snippet = "";
    }

    public static List<Source> searchWeb(String query, int limit) {
        List<Source> out = new ArrayList<>();
        try {
            String html = httpGet("https://html.duckduckgo.com/html/?q="
                    + URLEncoder.encode(query, "UTF-8"), 12000);
            Matcher m = Pattern.compile(
                    "(?s)<a[^>]+class=\"result__a\"[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>"
                    + ".*?(?:<a[^>]+class=\"result__snippet\"[^>]*>(.*?)</a>)?")
                    .matcher(html);
            while (m.find() && out.size() < limit) {
                Source s = new Source();
                s.url = cleanDdgUrl(m.group(1));
                s.title = stripTags(m.group(2));
                s.snippet = m.group(3) == null ? "" : stripTags(m.group(3));
                if (!s.title.isEmpty() && s.url.startsWith("http")) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String cleanDdgUrl(String href) {
        String h = href.replace("&amp;", "&");
        int idx = h.indexOf("uddg=");
        if (idx >= 0) {
            try {
                String enc = h.substring(idx + 5).split("&")[0];
                return java.net.URLDecoder.decode(enc, "UTF-8");
            } catch (Exception ignored) {}
        }
        if (h.startsWith("//")) h = "https:" + h;
        return h;
    }

    static String stripTags(String html) {
        return html.replaceAll("<[^>]+>", "")
                .replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replaceAll("\\s+", " ").trim();
    }

    /** Fetches a page as plain text (truncated), marked untrusted. */
    public static String fetchPageText(String url, int maxChars) {
        try {
            String html = httpGet(url, 12000);
            String text = html.replaceAll("(?s)<script.*?</script>", " ")
                    .replaceAll("(?s)<style.*?</style>", " ")
                    .replaceAll("(?s)<!--.*?-->", " ");
            text = stripTags(text);
            if (text.length() > maxChars) text = text.substring(0, maxChars);
            return text;
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------- AI providers ----------------
    /** Gemini with model ladder: tries primary then fallbacks on failure. */
    public static Net.AiResult geminiLadder(String key, String primaryModel,
                                            String system, String user) {
        Net.AiResult last = null;
        for (String model : Brain.ladder(primaryModel)) {
            Net.AiResult r = Net.geminiChat(key, model, system, user);
            if (r.ok) return r;
            last = r;
            // 8.11 D5: one policy everywhere (FallbackPolicy) — the
            // ladder climbs on transient faults (429, 5xx, timeout,
            // network) and on 404, and fails fast on auth/quota.
            // The old condition stopped at the first non-404 failure
            // in chat, writing off the whole provider (diag. B8/V2).
            if (ModelTrace.strict() || ModelTrace.expired() || !FallbackPolicy.climb(r)) break;
        }
        return last == null ? new Net.AiResult() : last;
    }

    /**
     * Really tests candidate models with the user's key (a tiny
     * generateContent each) and returns the first that answers, or null.
     * ListModels is not enough: it also lists retired models that 404.
     * Blocking — background thread only. The key is never logged.
     */
    public static String findWorkingGeminiModel(String key) {
        try(ModelTrace.Scope scope=ModelTrace.group(ModelTrace.Kind.TEST)) {
        for (String model : Brain.MODEL_CANDIDATES) {
            Net.AiResult r = Net.geminiChat(key, model,
                    "Reply with exactly: OK", "ping");
            if (r.ok) return model;
            if (r.httpCode == 401 || r.httpCode == 403) return null;
        }
        return null;
        }
    }

    /** OpenAI-compatible chat completions endpoint (user's own server/key). */
    public static Net.AiResult openAiChat(String endpoint, String apiKey, String model,
                                          String system, String user) {
        return openAiChat(endpoint, apiKey, model, system, user, "");
    }

    /** 4.3 provider-aware variant: errors name the provider and
     *  never contain the key. */
    public static Net.AiResult openAiChat(String endpoint, String apiKey, String model,
                                          String system, String user,
                                          String providerId) {
        return ModelTrace.track(providerId==null || providerId.isEmpty() ? "api" : providerId, model, () -> openAiChatRaw(endpoint, apiKey, model, system, user, providerId));
    }

    private static Net.AiResult openAiChatRaw(String endpoint, String apiKey, String model,
                                          String system, String user,
                                          String providerId) {
        Net.AiResult r = new Net.AiResult();
        try {
            String url = endpoint.trim();
            if (!url.endsWith("/chat/completions")) {
                url = url.replaceAll("/+$", "") + "/chat/completions";
            }
            JSONObject body = new JSONObject();
            body.put("model", model);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", system));
            msgs.put(new JSONObject().put("role", "user").put("content", user));
            body.put("messages", msgs);
            HttpURLConnection c = Net.trackHttp(
                    (HttpURLConnection) new URL(url).openConnection());
            c.setConnectTimeout(ModelTrace.timeout(15000,3500));
            c.setReadTimeout(ModelTrace.timeout(45000,9000));
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            }
            if (AiProviders.OPENROUTER.equals(providerId)) {
                c.setRequestProperty("HTTP-Referer", "https://ultron.local");
                c.setRequestProperty("X-Title", "VISION");
            }
            OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            os.close();
            int code = c.getResponseCode();
            String resp = readAll(code >= 200 && code < 300
                    ? c.getInputStream() : c.getErrorStream());
            Net.untrackHttp(c);
            c.disconnect();
            r.httpCode = code;
            r.model = model;
            r.provider = providerId;
            if (code < 200 || code >= 300) {
                r.error = providerId == null || providerId.isEmpty()
                        ? (url.contains("nvidia.com")
                                ? Brain.nvidiaError(code, false)
                                : "HTTP " + code + " — skontroluj endpoint, model a kľúč.")
                        : AiProviders.errorText(providerId, code, false);
                return r;
            }
            JSONObject o = new JSONObject(resp);
            r.reportedModel = o.optString("model", "");
            JSONArray choices = o.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                r.error = "Provider nevrátil odpoveď.";
                return r;
            }
            r.text = choices.getJSONObject(0).getJSONObject("message")
                    .optString("content").trim();
            r.ok = !r.text.isEmpty();
            if (!r.ok) r.error = "Prázdna odpoveď providera.";
        } catch (Exception e) {
            r.fault=ModelTrace.Fault.from(e);
            r.error=r.fault.hint(false);
        }
        return r;
    }

    /** Nvidia NIM chat (4.1): OpenAI-compatible, the user's own key only. */
    public static Net.AiResult nvidiaChat(String apiKey, String model,
                                          String system, String user) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            Net.AiResult r = new Net.AiResult();
            r.error = "Chýba Nvidia API kľúč. Získaš ho na build.nvidia.com "
                    + "a vložíš len sem do appky.";
            return r;
        }
        // 4.4: retired stored model migrates, 404 climbs the ladder
        // of known-good models; auth errors stop immediately.
        Net.AiResult last = null;
        for (String m : Brain.nvidiaLadder(model)) {
            Net.AiResult r = openAiChat(Brain.NVIDIA_CHAT_ENDPOINT,
                    apiKey, m, system, user, AiProviders.NVIDIA);
            if (r.ok) return r;
            last = r;
            // 8.11 D5: same unified policy as geminiLadder — the old
            // pair of conditions let the ladder climb only on 404 in
            // every mode, so a single 429 killed the whole provider.
            if (ModelTrace.strict() || ModelTrace.expired() || !FallbackPolicy.climb(r)) break;
        }
        if (last != null && last.httpCode == 404) {
            last.error = Brain.nvidiaError(404, false)
                    + " Skúšané modely: " + Brain.nvidiaLadder(model);
        }
        return last == null ? new Net.AiResult() : last;
    }


    /** Claude Messages API (4.3, paid, only while switched on).
     *  the user's own key only, never logged. Blocking. */
    public static Net.AiResult claudeChat(String apiKey, String model,
                                          String system, String user) {
        return ModelTrace.track(AiProviders.CLAUDE, model, () -> claudeChatRaw(apiKey, model, system, user));
    }

    private static Net.AiResult claudeChatRaw(String apiKey, String model,
                                          String system, String user) {
        Net.AiResult r = new Net.AiResult();
        r.provider = AiProviders.CLAUDE;
        r.model = model == null || model.trim().isEmpty()
                ? "claude-sonnet-5-6" : model.trim();
        if (apiKey == null || apiKey.trim().isEmpty()) {
            r.error = "Chýba Claude API kľúč. Získaš ho na "
                    + "console.anthropic.com a vložíš len sem do appky.";
            return r;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("model", r.model);
            body.put("max_tokens", 1024);
            body.put("system", system);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "user")
                    .put("content", user));
            body.put("messages", msgs);
            HttpURLConnection c = Net.trackHttp((HttpURLConnection) new URL(
                    "https://api.anthropic.com/v1/messages").openConnection());
            c.setConnectTimeout(ModelTrace.timeout(15000,3500));
            c.setReadTimeout(ModelTrace.timeout(45000,9000));
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("x-api-key", apiKey.trim());
            c.setRequestProperty("anthropic-version", "2023-06-01");
            OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            os.close();
            int code = c.getResponseCode();
            String resp = readAll(code >= 200 && code < 300
                    ? c.getInputStream() : c.getErrorStream());
            Net.untrackHttp(c);
            c.disconnect();
            r.httpCode = code;
            if (code < 200 || code >= 300) {
                r.error = AiProviders.errorText(AiProviders.CLAUDE, code, false);
                return r;
            }
            JSONObject o = new JSONObject(resp);
            r.reportedModel = o.optString("model", "");
            JSONArray content = o.optJSONArray("content");
            StringBuilder sb = new StringBuilder();
            if (content != null) {
                for (int i = 0; i < content.length(); i++) {
                    JSONObject part = content.optJSONObject(i);
                    if (part != null && "text".equals(part.optString("type"))) {
                        sb.append(part.optString("text"));
                    }
                }
            }
            r.text = sb.toString().trim();
            r.ok = !r.text.isEmpty();
            if (!r.ok) r.error = "Claude nevrátil odpoveď.";
        } catch (Exception e) {
            r.fault=ModelTrace.Fault.from(e);
            r.error=r.fault.hint(false);
        }
        return r;
    }

    // ---------------- Gemini native function calling (2.5) ----------------
    /** Runs one tool the model asked for; returns the real result text. */
    public interface ToolRunner {
        String run(String tool, String arg);
    }

    /** Progress callback for the visible agent plan/steps. */
    public interface AgentProgress {
        void onStep(String text);
    }

    /** Function declarations for the base tools (Gemini tools API). */
    static JSONArray geminiToolDeclarations() throws Exception {
        String[][] defs = {
            {"weather", "Current weather. Use the requested city, or empty string for home.", "query"},
            {"time", "Current date and time", ""},
            {"battery", "Battery and network state", ""},
            {"memory_search", "Search the user's local memory", "query"},
            {"remember", "Save an explicit fact about the user", "fact"},
            {"reminder", "Create a reminder", "minutes|text"},
            {"open_app", "Open an installed app by name", "app"},
            {"sentry", "Security summary of the phone", ""},
            {"briefing", "Overview of today: time, battery, weather, "
                    + "reminders, connected services", ""},
            {"news", "Latest Slovak news headlines", ""}
        };
        JSONArray decls = new JSONArray();
        for (String[] d : defs) {
            JSONObject fn = new JSONObject();
            fn.put("name", d[0]);
            fn.put("description", d[1]);
            JSONObject params = new JSONObject();
            params.put("type", "OBJECT");
            JSONObject props = new JSONObject();
            JSONArray required = new JSONArray();
            if (!d[2].isEmpty()) {
                for (String field : d[2].split("\\|")) {
                    JSONObject prop = new JSONObject();
                    prop.put("type", "minutes".equals(field)
                            ? "INTEGER" : "STRING");
                    props.put(field, prop);
                    required.put(field);
                }
            }
            params.put("properties", props);
            if (required.length() > 0) params.put("required", required);
            fn.put("parameters", params);
            decls.put(fn);
        }
        JSONArray tools = new JSONArray();
        tools.put(new JSONObject().put("functionDeclarations", decls));
        return tools;
    }

    /** Converts functionCall args to the arg string executeTool expects. */
    static String argsToArg(String tool, JSONObject args) {
        if (args == null) return "";
        if ("reminder".equals(tool)) {
            return args.optInt("minutes", 30) + "|" + args.optString("text");
        }
        String[] fields = {"query", "fact", "app", "text", "arg"};
        for (String f : fields) {
            String v = args.optString(f, "");
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    /**
     * Gemini agent loop with native function calling: the model may call
     * base tools, real results go back as functionResponse parts, up to
     * the caller-supplied bounded tool budget, with model ladder on failure. Returns httpCode 400
     * (and no tools run) when the API rejects the tools payload, so the
     * caller can fall back to the structured TOOL protocol.
     * Blocking — background thread only. The key is never logged.
     */
    public static Net.AiResult geminiAgent(String key, String primaryModel,
            String system, String user, double temperature, int maxTokens,
            ToolRunner runner, AgentProgress progress) {
        return geminiAgent(key, primaryModel, system, user, temperature,
                maxTokens, 5, false, runner, progress);
    }

    /** Configurable, bounded tool budget and language for VISION Jarvis Core. */
    public static Net.AiResult geminiAgent(String key, String primaryModel,
            String system, String user, double temperature, int maxTokens,
            int maxToolRounds, boolean en, ToolRunner runner, AgentProgress progress) {
        int budget = Math.max(1, Math.min(12, maxToolRounds));
        Net.AiResult last = null;
        for (String model : Brain.ladder(primaryModel)) {
            Net.AiResult r = geminiAgentModel(key, model, system, user,
                    temperature, maxTokens, budget, en, runner, progress);
            if (r.ok) return r;
            last = r;
            // 8.11 D5: unified FallbackPolicy climb, as in the other
            // ladders; the tool guard below still applies first in
            // effect — a started tool is never replayed.
            if (ModelTrace.strict() || ModelTrace.expired() || !FallbackPolicy.climb(r)) break;
            if (r.toolStarted || r.httpCode == 400) break; // never replay an executed tool
        }
        return last == null ? new Net.AiResult() : last;
    }

    private static Net.AiResult geminiAgentModel(String key, String model,
            String system, String user, double temperature, int maxTokens,
            int maxToolRounds, boolean en, ToolRunner runner, AgentProgress progress) {
        return ModelTrace.track(AiProviders.GOOGLE, model, () -> geminiAgentModelRaw(key, model, system, user, temperature, maxTokens, maxToolRounds, en, runner, progress));
    }

    private static Net.AiResult geminiAgentModelRaw(String key, String model,
            String system, String user, double temperature, int maxTokens,
            int maxToolRounds, boolean en, ToolRunner runner, AgentProgress progress) {
        Net.AiResult r = new Net.AiResult();
        r.model = model;
        try {
            JSONArray contents = new JSONArray();
            contents.put(new JSONObject().put("role", "user").put("parts",
                    new JSONArray().put(new JSONObject().put("text", user))));
            StringBuilder planText = new StringBuilder();
            for (int round = 0; round < maxToolRounds; round++) {
                JSONObject body = new JSONObject();
                body.put("systemInstruction", new JSONObject().put("parts",
                        new JSONArray().put(new JSONObject()
                                .put("text", system))));
                body.put("contents", contents);
                body.put("tools", geminiToolDeclarations());
                JSONObject genCfg = new JSONObject();
                if (!Brain.HELIUM.equals(model)) genCfg.put("temperature", temperature);
                genCfg.put("maxOutputTokens", Brain.HELIUM.equals(model)?Math.max(2048,maxTokens):maxTokens);
                body.put("generationConfig", genCfg);

                String url = "https://generativelanguage.googleapis.com/"
                        + "v1beta/models/"
                        + URLEncoder.encode(model.trim(), "UTF-8")
                        + ":generateContent";
                HttpURLConnection c = Net.trackHttp((HttpURLConnection)
                        new URL(url).openConnection());
                c.setConnectTimeout(ModelTrace.timeout(15000,3500));
                c.setReadTimeout(ModelTrace.timeout(45000,9000));
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("x-goog-api-key", key);
                OutputStream os = c.getOutputStream();
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                os.close();
                int code = c.getResponseCode();
                String resp = readAll(code >= 200 && code < 300
                        ? c.getInputStream() : c.getErrorStream());
                Net.untrackHttp(c);
                c.disconnect();
                r.httpCode = code;
                if (code < 200 || code >= 300) {
                    r.error = Brain.httpErrorText(code, false);
                    return r;
                }
                JSONObject o = new JSONObject(resp);
                r.reportedModel = o.optString("modelVersion", "");
                JSONArray candidates = o.optJSONArray("candidates");
                if (candidates == null || candidates.length() == 0) {
                    r.error = "Model nevrátil odpoveď.";
                    return r;
                }
                JSONObject content = candidates.getJSONObject(0)
                        .getJSONObject("content");
                JSONArray parts = content.getJSONArray("parts");
                StringBuilder text = new StringBuilder();
                JSONObject functionCall = null;
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject part = parts.getJSONObject(i);
                    if (part.optBoolean("thought", false)) continue;
                    if (part.has("functionCall")) {
                        functionCall = part.getJSONObject("functionCall");
                    } else {
                        text.append(part.optString("text"));
                    }
                }
                if (functionCall == null || runner == null || round == maxToolRounds - 1) {
                    String out = text.toString().trim();
                    if (planText.length() > 0) {
                        out = planText + "\n" + out;
                    }
                    if (functionCall != null && round == maxToolRounds - 1) {
                        out = (out.isEmpty() ? "" : out + "\n")
                                + JarvisCore.limitReachedText(en);
                    }
                    r.text = out;
                    r.ok = !out.isEmpty();
                    if (!r.ok) {
                        String reason=candidates.getJSONObject(0).optString("finishReason","");
                        r.error="MAX_TOKENS".equals(reason)?"Model vyčerpal limit výstupu pred odpoveďou.":
                            "Model nevrátil text. Skús kratšiu otázku alebo režim So zálohami.";
                    }
                    return r;
                }
                String tool = functionCall.optString("name");
                String arg = argsToArg(tool,
                        functionCall.optJSONObject("args"));
                if (text.length() > 0) {
                    planText.append(text.toString().trim());
                }
                if (progress != null) {
                    progress.onStep(tool + (arg.isEmpty() ? "" : " | " + arg));
                }
                r.toolStarted=true;
                ModelTrace.step("Nástroj · "+tool);
                String result = runner.run(tool, arg);
                ModelTrace.step("Spracúvam výsledok · "+model);
                contents.put(content);
                JSONObject fr = new JSONObject();
                fr.put("name", tool);
                if (functionCall.has("id")) fr.put("id",functionCall.optString("id"));
                fr.put("response", new JSONObject().put("result", result));
                contents.put(new JSONObject().put("role", "user").put("parts",
                        new JSONArray().put(new JSONObject()
                                .put("functionResponse", fr))));
            }
            r.error = "Agent nedokončil úlohu v limite krokov.";
            return r;
        } catch (Exception e) {
            r.fault=ModelTrace.Fault.from(e);
            r.error=r.fault.hint(false);
            return r;
        }
    }
}
