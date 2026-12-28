package sk.vision.assistant;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pure-Java tools: calculator, conversions, dates, passwords, offline
 *  SK<->EN phrase dictionary, TF-IDF memory search, extractive summary,
 *  hashing, invoice/price math, SEO/social/reply templates.
 *  No Android imports so everything is unit-testable on a desktop JVM. */
public final class Tools {
    private Tools() {}

    public static String fold(String s) { return Commands.fold(s); }

    public static String num(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "—";
        if (Math.abs(v - Math.round(v)) < 1e-9 && Math.abs(v) < 1e15) {
            return String.valueOf(Math.round(v));
        }
        String s = String.format(Locale.forLanguageTag("sk"), "%.4f", v);
        s = s.replaceAll("0+$", "").replaceAll(",$", "");
        return s;
    }

    // ---------------- calculator ----------------
    /** Evaluates + - * / ^ % parentheses, decimal comma or dot. */
    public static Double calc(String expr) {
        try {
            String e = fold(expr)
                    .replace("krat", "*").replace("delene", "/")
                    .replace("plus", "+").replace("minus", "-")
                    .replace("x", "*").replace(",", ".")
                    .replaceAll("[^0-9+\\-*/^%(). ]", " ")
                    .trim();
            if (e.isEmpty()) return null;
            int[] pos = {0};
            double v = parseExpr(e, pos);
            skipSpaces(e, pos);
            if (pos[0] < e.length()) return null;
            return v;
        } catch (Exception ex) {
            return null;
        }
    }

    private static void skipSpaces(String e, int[] pos) {
        while (pos[0] < e.length() && e.charAt(pos[0]) == ' ') pos[0]++;
    }

    private static double parseExpr(String e, int[] pos) {
        double v = parseTerm(e, pos);
        while (true) {
            skipSpaces(e, pos);
            if (pos[0] < e.length() && (e.charAt(pos[0]) == '+' || e.charAt(pos[0]) == '-')) {
                char op = e.charAt(pos[0]++);
                double rhs = parseTerm(e, pos);
                v = op == '+' ? v + rhs : v - rhs;
            } else return v;
        }
    }

    private static double parseTerm(String e, int[] pos) {
        double v = parseFactor(e, pos);
        while (true) {
            skipSpaces(e, pos);
            if (pos[0] < e.length() && (e.charAt(pos[0]) == '*' || e.charAt(pos[0]) == '/'
                    || e.charAt(pos[0]) == '%')) {
                char op = e.charAt(pos[0]++);
                double rhs = parseFactor(e, pos);
                if (op == '*') v *= rhs;
                else if (op == '/') v /= rhs;
                else v %= rhs;
            } else return v;
        }
    }

    private static double parseFactor(String e, int[] pos) {
        double base = parseUnary(e, pos);
        skipSpaces(e, pos);
        if (pos[0] < e.length() && e.charAt(pos[0]) == '^') {
            pos[0]++;
            double exp = parseFactor(e, pos);
            return Math.pow(base, exp);
        }
        return base;
    }

    private static double parseUnary(String e, int[] pos) {
        skipSpaces(e, pos);
        if (pos[0] < e.length() && e.charAt(pos[0]) == '-') { pos[0]++; return -parseUnary(e, pos); }
        if (pos[0] < e.length() && e.charAt(pos[0]) == '+') { pos[0]++; return parseUnary(e, pos); }
        if (pos[0] < e.length() && e.charAt(pos[0]) == '(') {
            pos[0]++;
            double v = parseExpr(e, pos);
            skipSpaces(e, pos);
            if (pos[0] < e.length() && e.charAt(pos[0]) == ')') pos[0]++;
            else throw new IllegalArgumentException("paren");
            return v;
        }
        int start = pos[0];
        while (pos[0] < e.length() && (Character.isDigit(e.charAt(pos[0]))
                || e.charAt(pos[0]) == '.')) pos[0]++;
        if (start == pos[0]) throw new IllegalArgumentException("num");
        return Double.parseDouble(e.substring(start, pos[0]));
    }

    // ---------------- percent ----------------
    public static String percentText(String folded) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?:zlava|discount)\\s*(\\d+(?:[.,]\\d+)?)\\s*(?:%|percent\\w*)?\\s+(?:z|zo|of)\\s+(\\d+(?:[.,]\\d+)?)")
                .matcher(folded);
        if (m.find()) {
            double p = parseNum(m.group(1)), price = parseNum(m.group(2));
            return "Cena " + num(price) + " € po zľave " + num(p) + " % je "
                    + num(price * (1 - p / 100.0)) + " € (ušetríš "
                    + num(price * p / 100.0) + " €).";
        }
        m = java.util.regex.Pattern.compile(
                "(\\d+(?:[.,]\\d+)?)\\s*(?:%|percent\\w*)\\s+(?:z|zo|of)\\s+(\\d+(?:[.,]\\d+)?)")
                .matcher(folded);
        if (m.find()) {
            double p = parseNum(m.group(1)), base = parseNum(m.group(2));
            return num(p) + " % z " + num(base) + " je " + num(base * p / 100.0) + ".";
        }
        return null;
    }

    public static double parseNum(String s) {
        try { return Double.parseDouble(s.replace(',', '.')); }
        catch (Exception e) { return 0; }
    }

    // ---------------- unit conversion ----------------
    private static final Object[][] UNITS = {
        // {from aliases, to aliases, factor or special}
        {"km", "mile", 0.621371}, {"mile", "km", 1.60934},
        {"m", "feet", 3.28084}, {"feet", "m", 0.3048},
        {"cm", "inch", 0.393701}, {"inch", "cm", 2.54},
        {"kg", "lb", 2.20462}, {"lb", "kg", 0.453592},
        {"g", "oz", 0.035274}, {"oz", "g", 28.3495},
        {"l", "galon", 0.264172}, {"galon", "l", 3.78541},
        {"mb", "gb", 0.001}, {"gb", "mb", 1000.0},
        {"gb", "tb", 0.001}, {"tb", "gb", 1000.0},
        {"hodina", "minuta", 60.0}, {"minuta", "sekunda", 60.0},
        {"den", "hodina", 24.0}, {"tyzden", "den", 7.0},
        {"kw", "hp", 1.35962}, {"hp", "kw", 0.735499},
        {"kmh", "mph", 0.621371}, {"mph", "kmh", 1.60934},
    };

    private static String canonUnit(String u) {
        String f = fold(u).trim();
        if (f.startsWith("kilometr")) return "km";
        if (f.startsWith("mil")) return "mile";
        if (f.equals("metrov") || f.equals("metre") || f.equals("meter")
                || f.equals("meters") || f.equals("metres")) return "m";
        if (f.startsWith("stop") || f.startsWith("feet") || f.startsWith("foot")) return "feet";
        if (f.startsWith("centimetr")) return "cm";
        if (f.startsWith("palc") || f.startsWith("inch")) return "inch";
        if (f.startsWith("kilogram")) return "kg";
        if (f.startsWith("libr") || f.startsWith("pound")) return "lb";
        if (f.equals("gramov") || f.equals("gramy") || f.equals("grams")) return "g";
        if (f.startsWith("unc") || f.startsWith("ounce")) return "oz";
        if (f.startsWith("litr") || f.equals("liters") || f.equals("litres")) return "l";
        if (f.startsWith("galon") || f.startsWith("gallon")) return "galon";
        if (f.startsWith("hodin") || f.startsWith("hour")) return "hodina";
        if (f.startsWith("minut") || f.startsWith("minute")) return "minuta";
        if (f.startsWith("sekund") || f.startsWith("second")) return "sekunda";
        if (f.startsWith("dni") || f.equals("den") || f.startsWith("day")) return "den";
        if (f.startsWith("tyzd") || f.startsWith("week")) return "tyzden";
        if (f.contains("km/h") || f.equals("kmh")) return "kmh";
        return f;
    }

    public static String convertText(String raw) {
        String s = fold(raw);
        // temperature special
        java.util.regex.Matcher tm = java.util.regex.Pattern.compile(
                "(-?\\d+(?:[.,]\\d+)?)\\s*(?:stupnov\\s*)?(celsius|fahrenheit|°c|°f|c|f)\\b.*?(?:na|to|v)\\s*(celsius|fahrenheit|°c|°f|c|f)\\b")
                .matcher(s);
        if (tm.find()) {
            double v = parseNum(tm.group(1));
            boolean fromC = tm.group(2).contains("c");
            boolean toC = tm.group(3).contains("c");
            if (fromC && !toC) return num(v) + " °C je " + num(v * 9 / 5 + 32) + " °F.";
            if (!fromC && toC) return num(v) + " °F je " + num((v - 32) * 5 / 9) + " °C.";
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(\\d+(?:[.,]\\d+)?)\\s*([a-z/]+)\\s+(?:na|to|v)\\s+([a-z/]+)")
                .matcher(s);
        if (!m.find()) return null;
        double v = parseNum(m.group(1));
        String from = canonUnit(m.group(2));
        String to = canonUnit(m.group(3));
        for (Object[] row : UNITS) {
            if (row[0].equals(from) && row[1].equals(to)) {
                double out = v * (Double) row[2];
                return num(v) + " " + from + " je " + num(out) + " " + to + ".";
            }
        }
        return "Tento prevod offline nepoznám (" + from + " → " + to
                + "). Skús km/míle, kg/libry, °C/°F, litre/galóny, MB/GB, kW/kone.";
    }

    // ---------------- dates ----------------
    public static String dateCalcText(String raw, boolean english) {
        String s = fold(raw);
        Calendar now = Calendar.getInstance();
        if (s.contains("vianoc") || s.contains("christmas")) {
            Calendar x = Calendar.getInstance();
            x.set(Calendar.MONTH, Calendar.DECEMBER);
            x.set(Calendar.DAY_OF_MONTH, 24);
            x.set(Calendar.HOUR_OF_DAY, 0); x.set(Calendar.MINUTE, 0);
            if (x.before(now)) x.add(Calendar.YEAR, 1);
            long days = (x.getTimeInMillis() - now.getTimeInMillis()) / 86400000L;
            return english ? days + " days until Christmas Eve."
                    : "Do Štedrého dňa zostáva " + days + " dní.";
        }
        if (s.contains("novy rok") || s.contains("new year")) {
            Calendar x = Calendar.getInstance();
            x.set(Calendar.MONTH, Calendar.JANUARY);
            x.set(Calendar.DAY_OF_MONTH, 1);
            x.add(Calendar.YEAR, 1);
            x.set(Calendar.HOUR_OF_DAY, 0); x.set(Calendar.MINUTE, 0);
            long days = (x.getTimeInMillis() - now.getTimeInMillis()) / 86400000L;
            return english ? days + " days until New Year."
                    : "Do Nového roka zostáva " + days + " dní.";
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?:o|in)\\s+(\\d+)\\s+(dni|dnov|days|tyzdnov|tyzdne|weeks|mesiacov|months)")
                .matcher(s);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            String unit = m.group(2);
            Calendar x = (Calendar) now.clone();
            if (unit.startsWith("tyzd") || unit.startsWith("week")) x.add(Calendar.WEEK_OF_YEAR, n);
            else if (unit.startsWith("mesiac") || unit.startsWith("month")) x.add(Calendar.MONTH, n);
            else x.add(Calendar.DAY_OF_YEAR, n);
            java.text.SimpleDateFormat df = new java.text.SimpleDateFormat(
                    "EEEE d. MMMM yyyy", Locale.forLanguageTag(english ? "en" : "sk"));
            return (english ? "That will be " : "To bude ") + df.format(x.getTime()) + ".";
        }
        if (s.contains("tyzden") || s.contains("week of year") || s.contains("ktory tyzden")) {
            int week = now.get(Calendar.WEEK_OF_YEAR);
            return english ? "It is week " + week + " of the year."
                    : "Je " + week + ". týždeň roka.";
        }
        return null;
    }

    // ---------------- passwords ----------------
    public static String password(int length, boolean symbols) {
        String chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789"
                + (symbols ? "!@#$%&*+-=?" : "");
        SecureRandom rnd = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.max(6, Math.min(64, length)); i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        return sb.toString();
    }

    public static int randomInt(int lo, int hi) {
        if (hi <= lo) return lo;
        return lo + new SecureRandom().nextInt(hi - lo + 1);
    }

    // ---------------- hashing ----------------
    public static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------- offline SK<->EN phrases ----------------
    private static final String[][] PHRASES = {
        {"dobry den", "good day / hello"}, {"dobre rano", "good morning"},
        {"dobry vecer", "good evening"}, {"dobru noc", "good night"},
        {"dakujem", "thank you"}, {"prosim", "please / you're welcome"},
        {"prepacte", "excuse me / sorry"}, {"ano", "yes"}, {"nie", "no"},
        {"ako sa mas", "how are you"}, {"mam sa dobre", "I am fine"},
        {"ako sa volas", "what is your name"}, {"volam sa", "my name is"},
        {"kolko to stoji", "how much does it cost"},
        {"kde je", "where is"}, {"kedy", "when"}, {"preco", "why"},
        {"pomoc", "help"}, {"potrebujem pomoc", "I need help"},
        {"zavolaj sanitku", "call an ambulance"},
        {"zavolaj policiu", "call the police"},
        {"som zo slovenska", "I am from Slovakia"},
        {"nerozumiem", "I don't understand"},
        {"hovorite po anglicky", "do you speak English"},
        {"ucet prosim", "the bill, please"},
        {"jedno pivo prosim", "one beer, please"},
        {"kavu prosim", "coffee, please"},
        {"voda", "water"}, {"jedlo", "food"}, {"auto", "car"},
        {"dom", "house"}, {"praca", "work"}, {"peniaze", "money"},
        {"cas", "time"}, {"dnes", "today"}, {"zajtra", "tomorrow"},
        {"vcera", "yesterday"}, {"rano", "morning"}, {"vecer", "evening"},
        {"laska", "love"}, {"priatel", "friend"}, {"rodina", "family"},
        {"stastny", "happy"}, {"unaveny", "tired"}, {"hladny", "hungry"},
        {"smadny", "thirsty"}, {"chory", "sick"}, {"zdravy", "healthy"},
        {"velky", "big"}, {"maly", "small"}, {"dobry", "good"},
        {"zly", "bad"}, {"novy", "new"}, {"stary", "old"},
        {"rychly", "fast"}, {"pomaly", "slow"}, {"lacny", "cheap"},
        {"drahy", "expensive"}, {"blizko", "near"}, {"daleko", "far"},
        {"vlavo", "left"}, {"vpravo", "right"}, {"rovno", "straight"},
        {"letisko", "airport"}, {"stanica", "station"}, {"hotel", "hotel"},
        {"nemocnica", "hospital"}, {"lekaren", "pharmacy"},
        {"obchod", "shop"}, {"restauracia", "restaurant"},
        {"pocasie", "weather"}, {"dazd", "rain"}, {"sneh", "snow"},
        {"slnko", "sun"}, {"teplo", "warm"}, {"zima", "cold / winter"},
        {"dakujem pekne", "thank you very much"},
        {"uvidime sa", "see you"}, {"dovidenia", "goodbye"},
        {"ahoj", "hi / bye"}, {"cau", "hi / bye"},
        {"gratulujem", "congratulations"},
        {"vsetko najlepsie", "happy birthday / all the best"},
        {"stastne a vesele", "merry Christmas"},
        {"stastny novy rok", "happy New Year"},
        {"milujem ta", "I love you"},
        {"prepacte, kde je zachod", "excuse me, where is the toilet"},
        {"mozem platit kartou", "can I pay by card"},
        {"mate wifi", "do you have Wi-Fi"},
        {"aktualizacia", "update"}, {"heslo", "password"},
        {"pocitac", "computer"}, {"telefon", "phone"},
        {"internet", "internet"}, {"web stranka", "website"},
        {"zakaznik", "customer / client"}, {"faktura", "invoice"},
        {"cena", "price"}, {"zlava", "discount"}, {"termin", "deadline / appointment"},
        {"stretnutie", "meeting"}, {"uloha", "task"}, {"projekt", "project"},
    };

    /** Returns translation or null. Direction auto by matching side. */
    public static String translateOffline(String text) {
        String f = fold(text).trim();
        for (String[] p : PHRASES) {
            if (f.equals(p[0])) return p[1];
        }
        for (String[] p : PHRASES) {
            String en = fold(p[1].split("/")[0].trim());
            if (f.equals(en)) return p[0];
        }
        // partial: longest phrase contained
        String best = null; int bestLen = 0;
        for (String[] p : PHRASES) {
            if (f.contains(p[0]) && p[0].length() > bestLen) {
                best = p[1]; bestLen = p[0].length();
            }
        }
        return best;
    }

    // ---------------- TF-IDF semantic search ----------------
    public static List<Integer> tfidfSearch(List<String> docs, String query, int limit) {
        List<List<String>> tokenized = new ArrayList<>();
        Map<String, Integer> df = new HashMap<>();
        for (String d : docs) {
            List<String> toks = tokens(d);
            tokenized.add(toks);
            for (String t : new java.util.HashSet<>(toks)) {
                df.put(t, df.getOrDefault(t, 0) + 1);
            }
        }
        List<String> q = tokens(query);
        int n = Math.max(1, docs.size());
        List<double[]> scored = new ArrayList<>();
        for (int i = 0; i < docs.size(); i++) {
            Map<String, Integer> tf = new HashMap<>();
            for (String t : tokenized.get(i)) tf.put(t, tf.getOrDefault(t, 0) + 1);
            double score = 0;
            for (String qt : q) {
                // exact + prefix (stem-ish) match for Slovak morphology
                for (Map.Entry<String, Integer> e : tf.entrySet()) {
                    String dt = e.getKey();
                    double match = 0;
                    if (dt.equals(qt)) match = 1.0;
                    else if (qt.length() >= 3 && dt.startsWith(qt.substring(0, 3))) match = 0.55;
                    else if (dt.length() >= 3 && qt.startsWith(dt.substring(0, 3))) match = 0.45;
                    if (match > 0) {
                        double idf = Math.log(1.0 + (double) n / (1 + df.getOrDefault(dt, 0)));
                        score += match * (1 + Math.log(e.getValue())) * idf;
                    }
                }
            }
            if (score > 0) scored.add(new double[]{i, score});
        }
        scored.sort((a, b) -> Double.compare(b[1], a[1]));
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, scored.size()); i++) {
            out.add((int) scored.get(i)[0]);
        }
        return out;
    }

    public static List<String> tokens(String s) {
        List<String> out = new ArrayList<>();
        for (String t : fold(s).split("[^a-z0-9]+")) {
            if (t.length() >= 2) out.add(t);
        }
        return out;
    }

    // ---------------- extractive summary ----------------
    public static String summarize(String text, int maxSentences) {
        if (text == null || text.trim().isEmpty()) return "";
        String[] sentences = text.replace("\n", " ").split("(?<=[.!?])\\s+");
        if (sentences.length <= maxSentences) return text.trim();
        Map<String, Integer> freq = new HashMap<>();
        for (String t : tokens(text)) freq.put(t, freq.getOrDefault(t, 0) + 1);
        List<double[]> scored = new ArrayList<>();
        for (int i = 0; i < sentences.length; i++) {
            double sc = 0;
            List<String> toks = tokens(sentences[i]);
            for (String t : toks) sc += freq.getOrDefault(t, 0);
            if (!toks.isEmpty()) sc /= Math.sqrt(toks.size());
            if (i == 0) sc *= 1.3;
            scored.add(new double[]{i, sc});
        }
        scored.sort((a, b) -> Double.compare(b[1], a[1]));
        List<Integer> pick = new ArrayList<>();
        for (int i = 0; i < Math.min(maxSentences, scored.size()); i++) {
            pick.add((int) scored.get(i)[0]);
        }
        java.util.Collections.sort(pick);
        StringBuilder sb = new StringBuilder();
        for (int idx : pick) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(sentences[idx].trim());
        }
        return sb.toString();
    }

    // ---------------- business math ----------------
    public static String priceCalcText(double base, double vatPct, double discountPct,
                                       double marginPct) {
        double afterDiscount = base * (1 - discountPct / 100.0);
        double withMargin = afterDiscount * (1 + marginPct / 100.0);
        double withVat = withMargin * (1 + vatPct / 100.0);
        return "Základ: " + num(base) + " €\n"
                + "Po zľave " + num(discountPct) + " %: " + num(afterDiscount) + " €\n"
                + "S maržou " + num(marginPct) + " %: " + num(withMargin) + " € bez DPH\n"
                + "DPH " + num(vatPct) + " %: " + num(withVat - withMargin) + " €\n"
                + "Spolu s DPH: " + num(withVat) + " €";
    }

    public static String invoiceText(String seller, String client, String item,
                                     double amount, double vatPct, String dueDate) {
        double vat = amount * vatPct / 100.0;
        return "FAKTÚRA / CENOVÁ PONUKA (návrh)\n"
                + "Dodávateľ: " + seller + "\n"
                + "Odberateľ: " + (client.isEmpty() ? "—" : client) + "\n"
                + "Položka: " + (item.isEmpty() ? "Služby" : item) + "\n"
                + "Suma bez DPH: " + num(amount) + " €\n"
                + "DPH " + num(vatPct) + " %: " + num(vat) + " €\n"
                + "Spolu na úhradu: " + num(amount + vat) + " €\n"
                + "Splatnosť: " + (dueDate.isEmpty() ? "14 dní" : dueDate) + "\n"
                + "Ďakujeme za spoluprácu.";
    }

    // ---------------- templates ----------------
    public static String seoText(String name, String activity) {
        String act = activity.isEmpty() ? "kvalitné služby" : activity;
        return "SEO návrhy pre „" + name + "“:\n"
                + "• Titulok: " + name + " | " + capitalize(act) + " — rýchlo a spoľahlivo\n"
                + "• Titulok 2: " + capitalize(act) + " — " + name + " | Cenník a kontakt\n"
                + "• Popis: Hľadáte " + act + "? " + name + " ponúka férové ceny, "
                + "rýchle termíny a osobný prístup. Zavolajte a dohodneme si termín ešte dnes.\n"
                + "• Kľúčové slová: " + fold(name) + ", " + fold(act)
                + ", cenník, kontakt, objednávka online\n"
                + "• H1: " + name + " — " + act + "\n"
                + "• H2 sekcie: Služby · Cenník · Referencie · Kontakt";
    }

    public static String socialPosts(String topic) {
        String t = topic.isEmpty() ? "náš nový projekt" : topic;
        return "Návrhy príspevkov o téme „" + t + "“:\n\n"
                + "1) 🚀 " + capitalize(t) + " je tu! Pracovali sme na tom poctivo "
                + "a výsledok stojí za to. Napíšte nám správu a povieme vám viac. "
                + "#novinka #slovensko #podnikanie\n\n"
                + "2) Viete, čo je nové? " + capitalize(t) + ". "
                + "Žiadne sľuby, len reálne výsledky. Ozvite sa a dohodneme termín.\n\n"
                + "3) Ďakujeme všetkým, ktorí nás podporujú. " + capitalize(t)
                + " je ďalší krok vpred — a toto je len začiatok. 💪";
    }

    public static String replyDraft(String style, String userName, boolean formal) {
        String sign = (formal ? "S pozdravom " : "Pozdravuje ") + userName;
        switch (style) {
            case "Krátka":
                return "Dobrý deň, ďakujem za správu. Pozriem sa na to a ozvem sa s termínom. " + sign;
            case "Odmietavá":
                return "Dobrý deň, ďakujem za dopyt. Momentálne mám plnú kapacitu a túto prácu "
                        + "by som nevedel urobiť v kvalite, akú si zaslúžite. Ak to počká, "
                        + "rád sa ozvem, keď sa mi uvoľní termín. " + sign;
            case "Priateľská":
                return "Ahoj, vďaka za správu! Jasné, pozriem sa na to a dám ti vedieť, "
                        + "ako to vieme spraviť a dokedy. " + sign;
            case "Cenová":
                return "Dobrý deň, ďakujem za dopyt. Cenovú ponuku vám pripravím do 24 hodín "
                        + "vrátane termínu realizácie. Ak máte rozpočet alebo deadline, "
                        + "pokojne mi ich napíšte, prispôsobím návrh. " + sign;
            case "Termínová":
                return "Dobrý deň, ďakujem za správu. Najbližší voľný termín mám tento týždeň, "
                        + "práce viem začať hneď po odsúhlasení ponuky. Dajte mi vedieť, "
                        + "či vám to vyhovuje. " + sign;
            case "Formálna":
                return "Vážený pán / vážená pani, ďakujem za Vašu správu a prejavenú dôveru. "
                        + "Vašu požiadavku som si prešiel a v krátkom čase Vám zašlem návrh "
                        + "riešenia vrátane termínu a ceny. V prípade otázok som Vám k dispozícii. "
                        + sign;
            default: // Zdvorilá
                return "Dobrý deň, ďakujem za vašu správu aj dôveru. Prešiel som si ju "
                        + "a pripravím vám návrh riešenia vrátane termínu a ceny. "
                        + "Ak budete potrebovať niečo doplniť, pokojne mi napíšte. " + sign;
        }
    }

    public static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s == null ? "" : s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Detects Slovak vs English input. Returns "sk", "en" or null. */
    public static String detectLang(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        String raw = text.toLowerCase(Locale.ROOT);
        int sk = 0, en = 0;
        for (char c : raw.toCharArray()) {
            if ("áäčďéíĺľňóôŕšťúýž".indexOf(c) >= 0) sk += 3;
        }
        String f = fold(text);
        String[] skWords = {"otvor", "pocasie", "kolko", "prosim", "dakujem", "zapamataj",
            "pripomen", "casovac", "baterka", "hlasitost", "spravy", "dobru", "zlu",
            "ahoj", "co", "ako", "kde", "kedy", "preco", "moj", "moja", "chcem",
            "povedz", "ukaz", "nastavenia", "pamat", "rezim", "hovor", "slovensky",
            "navrhni", "jedlo", "obed", "veceru", "jest", "spat", "budeme",
            "mas", "mam", "si", "mi", "na", "dnes", "zajtra"};
        String[] enWords = {"open", "weather", "please", "thank", "remember", "remind",
            "timer", "flashlight", "volume", "news", "good", "bad", "hello", "what",
            "how", "where", "when", "why", "my", "want", "tell", "show", "settings",
            "memory", "mode", "speak", "english", "the", "is", "are", "you", "me"};
        java.util.Set<String> toks = new java.util.HashSet<>(tokens(f));
        for (String w : skWords) if (toks.contains(w)) sk += 2;
        for (String w : enWords) if (toks.contains(w)) en += 2;
        if (sk == 0 && en == 0) return null;
        return sk >= en ? "sk" : "en";
    }
}
