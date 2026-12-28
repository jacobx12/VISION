package sk.vision.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure website-draft generator (4.1, premium redesign 6.1):
 *  name, type, texts, menu/services, colours and contact -> one
 *  self-contained HTML file. It is a draft saved in the phone,
 *  never a published site. No Android deps so it is unit-testable
 *  on desktop.
 *
 *  6.1 design: editorial dark hero with an inline-SVG visual,
 *  menu cards with parsed prices, gallery tiles, order steps and
 *  contact cards. Everything is CSS gradients + emoji + inline
 *  SVG written for this app — no external images, fonts, scripts
 *  or network, so the Výsledky preview (JavaScript off, network
 *  blocked, forms stripped by the sanitizer) renders it fully
 *  offline and the exported file works anywhere. The order
 *  section therefore uses call/e-mail links, not a form. */
public final class SiteBuilder {
    private SiteBuilder() {}

    public static final String[] TYPES = {
        "Pizzeria", "Reštaurácia", "Biznis", "Portfólio",
        "E-shop návrh", "Landing page"};

    /** Colour presets:
     *  {label, background, accent, card, accent2, cream}. */
    public static final String[][] COLORS = {
        {"Modrá", "#04101e", "#00e5ff", "#081a2e", "#f2b544", "#eaf6ff"},
        {"Červená", "#1a0505", "#ff5252", "#2a0a0a", "#f2b544", "#fff1e0"},
        {"Zelená", "#04140a", "#00e676", "#08240f", "#ffd166", "#ecfff2"},
        {"Zlatá", "#171106", "#ffc400", "#241a08", "#ff7a45", "#fff6e0"},
        {"Fialová", "#12041e", "#b388ff", "#1d0a30", "#ff8fab", "#f6efff"},
    };

    public static String[] color(String label) {
        for (String[] c : COLORS) if (c[0].equals(label)) return c;
        return COLORS[0];
    }

    public static boolean isFood(String type) {
        return type != null && (type.contains("Pizzeria")
                || type.contains("Reštaurácia") || type.contains("Restaurant"));
    }

    /** Default menu/services per type, used when Používateľ leaves it empty. */
    public static List<String> defaultItems(String type) {
        List<String> out = new ArrayList<>();
        if (type != null && type.contains("Pizzeria")) {
            out.add("Pizza Margherita — 7,90 €");
            out.add("Pizza Diavola — 9,90 €");
            out.add("Pizza Quattro Formaggi — 10,90 €");
            out.add("Pizza Funghi — 9,50 €");
            out.add("Pizza Prosciutto — 10,50 €");
            out.add("Rozvoz do 45 minút");
        } else if (isFood(type)) {
            out.add("Denné menu — 6,90 €");
            out.add("Hlavné jedlá");
            out.add("Dezerty");
            out.add("Rezervácie");
        } else if (type != null && type.contains("Portfólio")) {
            out.add("Projekty"); out.add("O mne"); out.add("Kontakt");
        } else if (type != null && type.contains("E-shop")) {
            out.add("Produkty"); out.add("Doprava a platba"); out.add("Kontakt");
        } else if (type != null && type.contains("Landing")) {
            out.add("Prínos"); out.add("Ako to funguje"); out.add("Kontakt");
        } else {
            out.add("Naše služby"); out.add("Prečo my"); out.add("Kontakt");
        }
        return out;
    }

    public static String defaultDescription(String name, String type) {
        if (type != null && type.contains("Pizzeria")) {
            return "Vitajte v " + name + ". Poctivá pizza z čerstvých surovín, "
                    + "chrumkavé cesto a rozvoz až k vám domov. "
                    + "Objednajte si ešte dnes.";
        }
        if (isFood(type)) {
            return "Vitajte v " + name + ". Čerstvé suroviny, poctivá kuchyňa "
                    + "a príjemná atmosféra. Rezervujte si stôl ešte dnes.";
        }
        if (type != null && type.contains("Portfólio")) {
            return "Som " + name + ". Pozrite si moje práce, skúsenosti "
                    + "a projekty. Spolupráca je možná na diaľku aj osobne.";
        }
        if (type != null && type.contains("E-shop")) {
            return name + " — kvalitné produkty za férové ceny, "
                    + "rýchle doručenie a jednoduché vrátenie tovaru.";
        }
        if (type != null && type.contains("Landing")) {
            return name + " — jedna ponuka, jasný prínos, žiadne zbytočnosti. "
                    + "Nechajte nám kontakt a ozveme sa.";
        }
        return "Vitajte na stránke " + name + ". Robíme svoju prácu poctivo, "
                + "rýchlo a s dôrazom na detail. Ozvite sa nám a pripravíme vám "
                + "riešenie na mieru.";
    }

    /** Split the user's items text (semicolon/newline; comma stays for prices) into clean items. */
    public static List<String> parseItems(String text, String type) {
        List<String> out = new ArrayList<>();
        if (text != null) {
            for (String part : text.split("[;\\n]")) {
                String p = part.trim();
                if (!p.isEmpty()) out.add(p);
            }
        }
        return out.isEmpty() ? defaultItems(type) : out;
    }

    public static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static final Pattern PRICE = Pattern.compile(
            "^(.*?)[\\s\\u2014\\u2013-]+(\\d+[.,]\\d{2}\\s*\\u20ac|\\d+\\s*\\u20ac)\\s*$");
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile(
            "\\+?\\d[\\d\\s]{7,}\\d");

    /** One menu/service line -> {name, description, price}.
     *  Accepts "Názov — 7,90 €", "Názov: popis — 7,90 €" and a
     *  bare name (description then comes from the templates). */
    public static String[] parseItem(String item) {
        String s = item == null ? "" : item.trim();
        String price = "";
        Matcher m = PRICE.matcher(s);
        if (m.matches()) {
            s = m.group(1).trim();
            price = m.group(2).replaceAll("\\s+", " ").trim();
        }
        String name = s;
        String desc = "";
        int colon = s.indexOf(": ");
        if (colon > 0) {
            name = s.substring(0, colon).trim();
            desc = s.substring(colon + 2).trim();
        } else {
            String[] parts = s.split("\\s+[\\u2014\\u2013-]\\s+", 2);
            if (parts.length == 2 && !parts[1].trim().isEmpty()) {
                name = parts[0].trim();
                desc = parts[1].trim();
            }
        }
        if (name.isEmpty()) name = s;
        return new String[]{name, desc, price};
    }

    static String emojiFor(String name, boolean food) {
        String f = name.toLowerCase(Locale.ROOT);
        if (has(f, "pizza", "margherita", "diavola", "formaggi", "funghi",
                "prosciutto", "capricciosa", "hawaii", "vegetari")) return "🍕";
        if (has(f, "burger")) return "🍔";
        if (has(f, "šalát", "salat")) return "🥗";
        if (has(f, "cestovin", "pasta", "špaget", "spaget")) return "🍝";
        if (has(f, "polievk")) return "🍲";
        if (has(f, "dezert", "tiramisu", "koláč", "kolac", "zmrzlin")) return "🍰";
        if (has(f, "káva", "kava", "espresso", "cappuccino")) return "☕";
        if (has(f, "nápoj", "napoj", "limonád", "limonad", "džús")) return "🥤";
        if (has(f, "rozvoz", "doruč", "doruc", "doprava")) return "🛵";
        if (has(f, "rezerv")) return "📅";
        if (has(f, "kontakt", "telefón", "telefon")) return "📞";
        if (has(f, "produkt", "tovar", "obchod")) return "🛍️";
        if (has(f, "projekt", "práca", "praca", "portfólio", "portfolio")) return "💼";
        if (has(f, "menu", "jedl", "kuchyň", "kuchyn")) return "🍽️";
        return food ? "🍽️" : "✨";
    }

    private static boolean has(String f, String... keys) {
        for (String k : keys) if (f.contains(k)) return true;
        return false;
    }

    static String describeItem(String name, boolean food, int index) {
        String f = name.toLowerCase(Locale.ROOT);
        if (f.contains("margherita"))
            return "Paradajková omáčka, mozzarella a čerstvá bazalka na chrumkavom ceste.";
        if (f.contains("diavola"))
            return "Pikantná saláma, chilli a mozzarella pre tých, čo majú radi oheň.";
        if (has(f, "formaggi", "syrov"))
            return "Štyri syry, ktoré sa ťahajú pri každom kúsku. Pre skutočných milovníkov syra.";
        if (has(f, "funghi", "hubov"))
            return "Čerstvé šampiňóny, mozzarella a voňavé bylinky.";
        if (has(f, "prosciutto", "šunk", "sunk"))
            return "Jemná šunka, mozzarella a paradajkový základ, ktorý nikdy nesklame.";
        if (f.contains("hawaii"))
            return "Šunka a ananás — sladko-slaná klasika, ktorá rozdeľuje aj spája.";
        if (has(f, "vegetari", "zelenin"))
            return "Farebná zelenina, mozzarella a bylinky. Ľahké a plné chuti.";
        if (has(f, "rozvoz", "doruč", "doruc"))
            return "Horúce až k vašim dverám. Zavolajte a my sa postaráme o zvyšok.";
        if (f.contains("burger"))
            return "Šťavnaté mäso, čerstvá žemľa a omáčka podľa nášho receptu.";
        if (has(f, "šalát", "salat"))
            return "Čerstvá zelenina a ľahký dresing. Svieže v každom ročnom období.";
        if (f.contains("tiramisu"))
            return "Jemný mascarpone krém a kakao. Sladká bodka na záver.";
        if (food) {
            String[] pool = {
                "Čerstvé suroviny a poctivá príprava v každom kúsku.",
                "Chuť, ku ktorej sa budete radi vracať — znova a znova.",
                "Pripravené na objednávku, podávané horúce a s úsmevom."};
            return pool[Math.abs(index) % pool.length];
        }
        String[] pool = {
            "Poctivo, načas a s dôrazom na detail, ktorý je vidieť.",
            "Riešenie na mieru — bez zbytočností, s jasným výsledkom.",
            "Osobný prístup od prvého kontaktu až po odovzdanie."};
        return pool[Math.abs(index) % pool.length];
    }

    /** Inline-SVG pizza drawn for this app (no external asset). */
    static String pizzaSvg() {
        return "<svg viewBox=\"0 0 420 420\" role=\"img\" "
                + "aria-label=\"Ilustrácia pizze\">"
                + "<defs><radialGradient id=\"crust\" cx=\"50%\" cy=\"42%\" r=\"65%\">"
                + "<stop offset=\"0%\" stop-color=\"#f7c873\"/>"
                + "<stop offset=\"78%\" stop-color=\"#e09a3e\"/>"
                + "<stop offset=\"100%\" stop-color=\"#b96f24\"/></radialGradient>"
                + "<radialGradient id=\"cheese\" cx=\"50%\" cy=\"45%\" r=\"62%\">"
                + "<stop offset=\"0%\" stop-color=\"#ffd97a\"/>"
                + "<stop offset=\"70%\" stop-color=\"#f5b942\"/>"
                + "<stop offset=\"100%\" stop-color=\"#e8942f\"/></radialGradient></defs>"
                + "<circle cx=\"210\" cy=\"218\" r=\"178\" fill=\"rgba(0,0,0,.35)\"/>"
                + "<circle cx=\"210\" cy=\"206\" r=\"178\" fill=\"#f3e7d3\"/>"
                + "<circle cx=\"210\" cy=\"206\" r=\"158\" fill=\"#e09a3e\"/>"
                + "<circle cx=\"210\" cy=\"206\" r=\"132\" fill=\"#c93b2a\"/>"
                + "<circle cx=\"210\" cy=\"206\" r=\"124\" fill=\"#f5b942\"/>"
                + "<g fill=\"#f7c873\" opacity=\".85\">"
                + "<ellipse cx=\"150\" cy=\"150\" rx=\"34\" ry=\"20\"/>"
                + "<ellipse cx=\"272\" cy=\"168\" rx=\"38\" ry=\"22\"/>"
                + "<ellipse cx=\"196\" cy=\"262\" rx=\"42\" ry=\"24\"/>"
                + "<ellipse cx=\"286\" cy=\"268\" rx=\"26\" ry=\"16\"/></g>"
                + "<g fill=\"#a52a1e\" stroke=\"#7c1d13\" stroke-width=\"4\">"
                + "<circle cx=\"156\" cy=\"162\" r=\"24\"/>"
                + "<circle cx=\"262\" cy=\"146\" r=\"24\"/>"
                + "<circle cx=\"214\" cy=\"222\" r=\"26\"/>"
                + "<circle cx=\"142\" cy=\"258\" r=\"22\"/>"
                + "<circle cx=\"292\" cy=\"246\" r=\"22\"/></g>"
                + "<g fill=\"#2e7d32\">"
                + "<ellipse cx=\"196\" cy=\"140\" rx=\"17\" ry=\"9\" transform=\"rotate(-28 196 140)\"/>"
                + "<ellipse cx=\"306\" cy=\"196\" rx=\"17\" ry=\"9\" transform=\"rotate(24 306 196)\"/>"
                + "<ellipse cx=\"168\" cy=\"306\" rx=\"17\" ry=\"9\" transform=\"rotate(18 168 306)\"/>"
                + "<ellipse cx=\"248\" cy=\"302\" rx=\"15\" ry=\"8\" transform=\"rotate(-20 248 302)\"/>"
                + "<ellipse cx=\"112\" cy=\"208\" rx=\"15\" ry=\"8\" transform=\"rotate(40 112 208)\"/></g>"
                + "<g fill=\"none\" stroke=\"rgba(255,241,224,.75)\" stroke-width=\"7\" "
                + "stroke-linecap=\"round\">"
                + "<path d=\"M160 58 q14 -22 0 -42\"/>"
                + "<path d=\"M214 50 q14 -22 0 -42\"/>"
                + "<path d=\"M268 58 q14 -22 0 -42\"/></g>"
                + "</svg>";
    }

    static String orbSvg(String emoji) {
        return "<svg viewBox=\"0 0 420 420\" role=\"img\" "
                + "aria-label=\"Ilustrácia\">"
                + "<g fill=\"none\" stroke=\"rgba(255,255,255,.16)\" stroke-width=\"2\">"
                + "<circle cx=\"210\" cy=\"210\" r=\"170\"/>"
                + "<circle cx=\"210\" cy=\"210\" r=\"128\"/>"
                + "<circle cx=\"210\" cy=\"210\" r=\"86\"/></g>"
                + "<circle cx=\"210\" cy=\"210\" r=\"64\" fill=\"rgba(255,255,255,.08)\"/>"
                + "<text x=\"210\" y=\"238\" font-size=\"76\" text-anchor=\"middle\">"
                + emoji + "</text></svg>";
    }

    static String typeEmoji(String type, boolean food) {
        if (type != null && type.contains("Pizzeria")) return "🍕";
        if (food) return "🍽️";
        if (type != null && type.contains("Portfólio")) return "🎨";
        if (type != null && type.contains("E-shop")) return "🛍️";
        if (type != null && type.contains("Landing")) return "🚀";
        return "💼";
    }

    /** Full draft HTML. Empty description/items/contact get honest defaults. */
    public static String buildHtml(String name, String type, String description,
                                   String itemsText, String colorLabel,
                                   String contact) {
        String n = name == null || name.trim().isEmpty() ? "Môj projekt" : name.trim();
        String t = type == null || type.trim().isEmpty() ? "Biznis" : type.trim();
        String desc = description == null || description.trim().isEmpty()
                ? defaultDescription(n, t) : description.trim();
        boolean food = isFood(t);
        // Food drafts default to the warm red preset when Používateľ
        // did not pick a colour himself.
        String[] col = (colorLabel == null || colorLabel.trim().isEmpty()) && food
                ? color("Červená") : color(colorLabel);
        List<String> items = parseItems(itemsText, t);
        String contactText = contact == null || contact.trim().isEmpty()
                ? "E-mail: info@example.sk\nTelefón: +421 900 000 000"
                : contact.trim();
        String sectionTitle = food ? "Menu" : "Čo ponúkame";
        String metaDesc = desc.length() > 150 ? desc.substring(0, 147) + "…" : desc;

        String email = "";
        Matcher em = EMAIL.matcher(contactText);
        if (em.find()) email = em.group();
        String phone = "";
        Matcher pm = PHONE.matcher(contactText);
        if (pm.find()) phone = pm.group().trim();
        String phoneHref = phone.replaceAll("[^0-9+]", "");

        // Hero headline: last word in italic accent, like a logo.
        String headline = escape(n);
        int sp = n.lastIndexOf(' ');
        if (sp > 0) {
            headline = escape(n.substring(0, sp)) + " <em>"
                    + escape(n.substring(sp + 1)) + "</em>";
        }
        String initial = escape(n.substring(0, 1).toUpperCase(Locale.ROOT));

        StringBuilder cards = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            String[] p = parseItem(items.get(i));
            String itemDesc = p[1].isEmpty()
                    ? describeItem(p[0], food, i) : p[1];
            boolean spicy = p[0].toLowerCase(Locale.ROOT).contains("diavola")
                    || p[0].toLowerCase(Locale.ROOT).contains("pikant");
            cards.append("<article class=\"card\">\n<div class=\"card-top g")
                    .append(i % 4).append("\"><span class=\"card-emoji\">")
                    .append(emojiFor(p[0], food)).append("</span>");
            if (i == 0 && items.size() > 2) {
                cards.append("<span class=\"badge\">⭐ Najobľúbenejšie</span>");
            } else if (spicy) {
                cards.append("<span class=\"badge\">🌶️ Pikantné</span>");
            }
            if (!p[2].isEmpty()) {
                cards.append("<span class=\"price\">").append(escape(p[2]))
                        .append("</span>");
            }
            cards.append("</div>\n<div class=\"card-body\"><h3>")
                    .append(escape(p[0])).append("</h3><p>")
                    .append(escape(itemDesc)).append("</p>")
                    .append("<a class=\"card-link\" href=\"#objednavka\">")
                    .append(food ? "Objednať →" : "Mám záujem →")
                    .append("</a></div>\n</article>\n");
        }

        String[][] gallery = food
                ? new String[][]{{"🔥", "Z horúcej pece"},
                        {"🌿", "Čerstvé suroviny"},
                        {"🧀", "Poctivý syr a cesto"},
                        {"🛵", "Rozvoz až domov"}}
                : new String[][]{{"✨", "Naša práca"},
                        {"🤝", "Osobný prístup"},
                        {"⚡", "Rýchla odpoveď"},
                        {"⭐", "Dôraz na kvalitu"}};
        StringBuilder tiles = new StringBuilder();
        for (int i = 0; i < gallery.length; i++) {
            tiles.append("<div class=\"tile g").append(i)
                    .append("\"><span class=\"tile-emoji\">")
                    .append(gallery[i][0])
                    .append("</span><span class=\"tile-cap\">")
                    .append(gallery[i][1]).append("</span></div>\n");
        }

        String[][] perks = food
                ? new String[][]{{"🌿", "Čerstvé suroviny"},
                        {"🔥", "Pečené do chrumkava"},
                        {"🛵", "Rozvoz až domov"}}
                : new String[][]{{"⭐", "Poctivá práca"},
                        {"⚡", "Rýchla odpoveď"},
                        {"🤝", "Osobný prístup"}};
        StringBuilder perkHtml = new StringBuilder();
        for (String[] perk : perks) {
            perkHtml.append("<span class=\"perk\">").append(perk[0])
                    .append(" ").append(perk[1]).append("</span>");
        }

        String[][] why = food
                ? new String[][]{
                        {"🌿", "Čerstvé každý deň",
                         "Suroviny vyberáme tak, ako by sme varili pre vlastnú rodinu."},
                        {"🔥", "Horúca pec, chrumkavé cesto",
                         "Každý kúsok pečieme na objednávku, nikdy nie dopredu."},
                        {"❤️", "Rodinná atmosféra",
                         "U nás nie ste číslo objednávky. Ste hosť, na ktorého sa tešíme."}}
                : new String[][]{
                        {"⭐", "Kvalita bez skratiek",
                         "Robíme veci poriadne, aj keď to nikto nevidí."},
                        {"⚡", "Rýchlo a načas",
                         "Termíny berieme vážne a ozývame sa bez čakania."},
                        {"🤝", "Férový prístup",
                         "Jasná cena a jasná dohoda ešte pred začiatkom."}};
        StringBuilder whyHtml = new StringBuilder();
        for (String[] w : why) {
            whyHtml.append("<article class=\"why\"><span class=\"why-emoji\">")
                    .append(w[0]).append("</span><h3>").append(w[1])
                    .append("</h3><p>").append(w[2]).append("</p></article>\n");
        }

        String[][] steps = food
                ? new String[][]{
                        {"Vyberte si z menu", "Prezrite si ponuku vyššie a vyberte, na čo máte chuť."},
                        {"Zavolajte alebo napíšte", "Objednávku prijmeme telefonicky aj e-mailom."},
                        {"Doručíme horúce", "Rozvoz až k vašim dverám, alebo si vyzdvihnite osobne."}}
                : new String[][]{
                        {"Ozvite sa nám", "Zavolajte alebo napíšte, čo potrebujete."},
                        {"Dohodneme detaily", "Cenu a termín si potvrdíme vopred, bez prekvapení."},
                        {"Hotovo načas", "Výsledok odovzdáme tak, ako sme sa dohodli."}};
        StringBuilder stepHtml = new StringBuilder();
        for (int i = 0; i < steps.length; i++) {
            stepHtml.append("<div class=\"step\"><span class=\"step-num\">")
                    .append(i + 1).append("</span><h3>").append(steps[i][0])
                    .append("</h3><p>").append(steps[i][1])
                    .append("</p></div>\n");
        }

        StringBuilder contactCards = new StringBuilder();
        for (String line : contactText.split("\\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            String icon = l.contains("@") ? "📧"
                    : (l.replaceAll("\\D", "").length() >= 7 ? "📞" : "📍");
            contactCards.append("<div class=\"contact-card\"><span>")
                    .append(icon).append("</span><p>").append(escape(l))
                    .append("</p></div>\n");
        }
        contactCards.append("<div class=\"contact-card\"><span>🕐</span>"
                + "<p>Otváracie hodiny: doplňte podľa prevádzky</p></div>\n");

        String orderCtas = "";
        if (!phoneHref.isEmpty()) {
            orderCtas += "<a class=\"btn\" href=\"tel:" + escape(phoneHref)
                    + "\">📞 Zavolať " + escape(phone) + "</a>";
        }
        if (!email.isEmpty()) {
            orderCtas += "<a class=\"btn ghost\" href=\"mailto:"
                    + escape(email) + "\">📧 Napísať e-mail</a>";
        }
        if (orderCtas.isEmpty()) {
            orderCtas = "<a class=\"btn\" href=\"#kontakt\">Kontaktovať nás</a>";
        }

        String marquee = food
                ? "ČERSTVÉ CESTO ✦ HORÚCA PEC ✦ POCTIVÉ SUROVINY ✦ ROZVOZ DOMOV ✦ "
                : "POCTIVÁ PRÁCA ✦ RÝCHLA ODPOVEĎ ✦ FÉROVÁ CENA ✦ OSOBNÝ PRÍSTUP ✦ ";

        return "<!DOCTYPE html>\n<html lang=\"sk\">\n<head>\n"
                + "<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<meta name=\"description\" content=\"" + escape(metaDesc) + "\">\n"
                + "<title>" + escape(n) + "</title>\n<style>\n"
                + ":root{--bg:" + col[1] + ";--accent:" + col[2]
                + ";--card:" + col[3] + ";--accent2:" + col[4]
                + ";--cream:" + col[5] + "}\n"
                + "*{box-sizing:border-box}\n"
                + "html{scroll-behavior:smooth}\n"
                + "body{margin:0;font-family:system-ui,-apple-system,'Segoe UI',sans-serif;"
                + "background:radial-gradient(900px 520px at 85% -5%,rgba(255,255,255,.09),transparent 60%),"
                + "radial-gradient(700px 480px at -10% 30%,rgba(255,255,255,.05),transparent 60%),var(--bg);"
                + "color:var(--cream);line-height:1.6}\n"
                + "h1,h2,h3{font-family:Georgia,'Times New Roman',serif;line-height:1.08;margin:0}\n"
                + ".wrap{max-width:1120px;margin:0 auto;padding:0 22px}\n"
                + ".topbar{position:sticky;top:0;z-index:10;background:var(--card);"
                + "border-bottom:1px solid rgba(255,255,255,.09)}\n"
                + ".topbar-in{display:flex;flex-wrap:wrap;align-items:center;gap:8px 14px;padding:13px 0}\n"
                + ".brand{display:flex;align-items:center;gap:11px;font-family:Georgia,serif;"
                + "font-size:21px;font-weight:700;color:var(--cream);text-decoration:none;white-space:nowrap}\n"
                + ".brand-mark{flex:none;width:40px;height:40px;border-radius:13px;display:flex;"
                + "align-items:center;justify-content:center;font-size:20px;color:#171006;"
                + "background:linear-gradient(135deg,var(--accent),var(--accent2))}\n"
                + ".nav{margin-left:auto;display:flex;gap:22px}\n"
                + ".nav a{color:var(--cream);opacity:.82;text-decoration:none;font-size:15px;font-weight:600}\n"
                + ".nav a:hover{opacity:1;color:var(--accent2)}\n"
                + ".hero{display:flex;flex-wrap:wrap;gap:44px;align-items:center;padding:70px 0 54px}\n"
                + ".hero-text{flex:1 1 330px;min-width:0}\n"
                + ".hero-visual{flex:1 1 300px;min-width:0}\n"
                + ".eyebrow{display:inline-block;padding:7px 15px;border-radius:999px;"
                + "border:1px solid rgba(255,255,255,.22);font-size:13px;font-weight:700;"
                + "letter-spacing:.14em;text-transform:uppercase;color:var(--accent2)}\n"
                + "h1{font-size:clamp(46px,8vw,86px);letter-spacing:-.02em;margin:20px 0 18px}\n"
                + "h1 em{color:var(--accent);font-style:italic}\n"
                + ".tagline{font-family:Georgia,serif;font-style:italic;font-size:clamp(24px,4vw,34px);color:var(--accent2);margin:0 0 14px}\n"
                + ".sub{font-size:18px;opacity:.86;max-width:520px;margin:0}\n"
                + ".cta-row{display:flex;flex-wrap:wrap;gap:14px;margin-top:30px}\n"
                + ".btn{display:inline-block;padding:15px 30px;border-radius:999px;"
                + "background:linear-gradient(135deg,var(--accent),var(--accent2));"
                + "color:#171006;font-weight:800;font-size:16px;text-decoration:none;"
                + "box-shadow:0 14px 32px rgba(0,0,0,.38)}\n"
                + ".btn.ghost{background:transparent;color:var(--cream);"
                + "border:1.5px solid rgba(255,255,255,.35);box-shadow:none}\n"
                + ".perks{display:flex;flex-wrap:wrap;gap:10px;margin-top:30px}\n"
                + ".perk{padding:8px 15px;border-radius:999px;background:rgba(255,255,255,.07);"
                + "border:1px solid rgba(255,255,255,.12);font-size:14px;font-weight:600}\n"
                + ".hero-visual{position:relative;border-radius:38px;padding:26px;"
                + "background:linear-gradient(150deg,var(--card),rgba(255,255,255,.04));"
                + "border:1px solid rgba(255,255,255,.12);"
                + "box-shadow:0 34px 70px rgba(0,0,0,.45)}\n"
                + ".hero-visual svg{width:100%;height:auto;display:block}\n"
                + ".float-chip{position:absolute;padding:9px 16px;border-radius:999px;"
                + "background:var(--cream);color:#241505;font-weight:800;font-size:14px;"
                + "box-shadow:0 12px 26px rgba(0,0,0,.35)}\n"
                + ".chip-a{top:20px;left:20px}.chip-b{bottom:22px;right:20px}\n"
                + ".marquee{overflow:hidden;border-top:1px solid rgba(255,255,255,.1);"
                + "border-bottom:1px solid rgba(255,255,255,.1);padding:14px 0;"
                + "font-family:Georgia,serif;letter-spacing:.22em;font-size:14px;"
                + "color:var(--accent2);white-space:nowrap}\n"
                + ".marquee-in{display:inline-block;animation:slide 26s linear infinite}\n"
                + "@keyframes slide{from{transform:translateX(0)}to{transform:translateX(-50%)}}\n"
                + "section{padding:64px 0 8px}\n"
                + ".sec-eyebrow{letter-spacing:.2em;text-transform:uppercase;font-size:13px;"
                + "font-weight:800;color:var(--accent2);margin:0 0 10px}\n"
                + "h2{font-size:clamp(34px,5.5vw,52px);margin-bottom:14px}\n"
                + ".sec-sub{opacity:.82;max-width:620px;margin:0 0 34px;font-size:17px}\n"
                + ".grid{display:flex;flex-wrap:wrap;gap:20px}\n"
                + ".grid .card{flex:1 1 240px}\n"
                + ".card{background:linear-gradient(165deg,var(--card),rgba(255,255,255,.03));"
                + "border:1px solid rgba(255,255,255,.1);border-radius:26px;overflow:hidden;"
                + "transition:transform .25s ease,box-shadow .25s ease}\n"
                + ".card:hover{transform:translateY(-5px);box-shadow:0 24px 44px rgba(0,0,0,.4)}\n"
                + ".card-top{position:relative;height:148px;display:flex;align-items:center;"
                + "justify-content:center}\n"
                + ".g0{background:linear-gradient(135deg,var(--accent),var(--accent2))}\n"
                + ".g1{background:linear-gradient(135deg,var(--accent2),var(--accent))}\n"
                + ".g2{background:linear-gradient(150deg,rgba(255,255,255,.2),var(--accent))}\n"
                + ".g3{background:linear-gradient(150deg,var(--accent),rgba(0,0,0,.45))}\n"
                + ".card-emoji{font-size:66px;filter:drop-shadow(0 12px 18px rgba(0,0,0,.35))}\n"
                + ".badge{position:absolute;top:14px;left:14px;padding:5px 12px;"
                + "border-radius:999px;background:rgba(0,0,0,.45);color:#fff;"
                + "font-size:12.5px;font-weight:800}\n"
                + ".price{position:absolute;bottom:14px;right:14px;padding:7px 15px;"
                + "border-radius:999px;background:var(--cream);color:#241505;"
                + "font-weight:900;font-size:16px;box-shadow:0 8px 18px rgba(0,0,0,.3)}\n"
                + ".card-body{padding:22px 24px 24px}\n"
                + ".card-body h3{font-size:23px;margin-bottom:8px}\n"
                + ".card-body p{margin:0 0 16px;opacity:.84;font-size:15.5px}\n"
                + ".card-link{color:var(--accent2);font-weight:800;text-decoration:none}\n"
                + ".tiles{display:flex;flex-wrap:wrap;gap:18px}\n"
                + ".tile{flex:1 1 210px}\n"
                + ".tile{position:relative;height:196px;border-radius:26px;display:flex;"
                + "align-items:center;justify-content:center;overflow:hidden;"
                + "border:1px solid rgba(255,255,255,.12)}\n"
                + ".tile-emoji{font-size:58px;filter:drop-shadow(0 12px 18px rgba(0,0,0,.35))}\n"
                + ".tile-cap{position:absolute;left:16px;bottom:14px;padding:6px 14px;"
                + "border-radius:999px;background:rgba(0,0,0,.5);color:#fff;"
                + "font-weight:800;font-size:14px}\n"
                + ".why-grid{display:flex;flex-wrap:wrap;gap:20px}\n"
                + ".why{flex:1 1 240px}\n"
                + ".why{background:rgba(255,255,255,.045);border:1px solid rgba(255,255,255,.1);"
                + "border-radius:26px;padding:28px}\n"
                + ".why-emoji{font-size:36px}.why h3{font-size:22px;margin:14px 0 8px}\n"
                + ".why p{margin:0;opacity:.84}\n"
                + ".order-panel{border-radius:34px;padding:42px 34px;"
                + "background:linear-gradient(140deg,var(--card),rgba(255,255,255,.05));"
                + "border:1px solid rgba(255,255,255,.13);"
                + "box-shadow:0 30px 60px rgba(0,0,0,.4)}\n"
                + ".steps{display:flex;flex-wrap:wrap;gap:22px;margin:28px 0 32px}\n"
                + ".step{flex:1 1 200px}\n"
                + ".step-num{width:44px;height:44px;border-radius:50%;display:flex;"
                + "align-items:center;justify-content:center;font-weight:900;font-size:19px;"
                + "color:#171006;background:linear-gradient(135deg,var(--accent),var(--accent2))}\n"
                + ".step h3{font-size:21px;margin:15px 0 7px}.step p{margin:0;opacity:.84}\n"
                + ".order-note{opacity:.72;font-size:14px;margin:20px 0 0}\n"
                + ".contact-grid{display:flex;flex-wrap:wrap;gap:18px}\n"
                + ".contact-card{flex:1 1 230px}\n"
                + ".contact-card{display:flex;gap:14px;align-items:flex-start;"
                + "background:rgba(255,255,255,.045);border:1px solid rgba(255,255,255,.1);"
                + "border-radius:22px;padding:22px}\n"
                + ".contact-card span{font-size:26px}.contact-card p{margin:2px 0 0;font-weight:600}\n"
                + ".map-tile{margin-top:18px;height:190px;border-radius:26px;position:relative;"
                + "display:flex;align-items:center;justify-content:center;font-size:54px;"
                + "background:radial-gradient(420px 200px at 50% 60%,rgba(255,255,255,.16),transparent 65%),"
                + "linear-gradient(140deg,var(--card),rgba(255,255,255,.04));"
                + "border:1px dashed rgba(255,255,255,.3)}\n"
                + ".map-cap{position:absolute;bottom:14px;left:0;right:0;text-align:center;"
                + "font-size:14px;font-weight:700;opacity:.85}\n"
                + "footer{text-align:center;padding:52px 22px 40px;opacity:.68;font-size:14px}\n"
                + "@media (max-width:760px){.hero{grid-template-columns:1fr;padding:46px 0 40px}"
                + ".nav{display:none}.steps{grid-template-columns:1fr}"
                + ".order-panel{padding:32px 24px}section{padding:48px 0 4px}}\n"
                + "@media (prefers-reduced-motion:reduce){.marquee-in{animation:none}"
                + "html{scroll-behavior:auto}.card{transition:none}}\n"
                + "</style>\n</head>\n<body>\n"
                + "<header class=\"topbar\"><div class=\"wrap topbar-in\">"
                + "<a class=\"brand\" href=\"#top\"><span class=\"brand-mark\">"
                + initial + "</span>" + escape(n) + "</a>"
                + "<nav class=\"nav\" aria-label=\"Hlavná navigácia\">"
                + "<a href=\"#menu\">" + sectionTitle + "</a>"
                + "<a href=\"#galeria\">Galéria</a>"
                + "<a href=\"#objednavka\">" + (food ? "Objednávka" : "Ako začať") + "</a>"
                + "<a href=\"#kontakt\">Kontakt</a></nav></div></header>\n"
                + "<main class=\"wrap\" id=\"top\">\n"
                + "<div class=\"hero\"><div class=\"hero-text\">"
                + "<span class=\"eyebrow\">" + typeEmoji(t, food) + " " + escape(t)
                + (food ? " · čerstvé · lokálne" : " · poctivo · na mieru") + "</span>"
                + "<h1>" + headline + "</h1>"
                + "<p class=\"tagline\">"
                + (t.contains("Pizzeria") ? "Horúca pizza, pokojný večer."
                        : food ? "Večer, na ktorý sa nezabúda."
                        : "Poctivá práca, jasný výsledok.")
                + "</p>"
                + "<p class=\"sub\">" + escape(desc) + "</p>"
                + "<div class=\"cta-row\">"
                + "<a class=\"btn\" href=\"#objednavka\">"
                + (food ? "🍕 Objednať teraz" : "Kontaktovať nás") + "</a>"
                + "<a class=\"btn ghost\" href=\"#menu\">"
                + (food ? "Pozrieť menu" : "Čo ponúkame") + "</a></div>"
                + "<div class=\"perks\">" + perkHtml + "</div>"
                + "</div><div class=\"hero-visual\">"
                + (t.contains("Pizzeria") ? pizzaSvg() : orbSvg(typeEmoji(t, food)))
                + "<span class=\"float-chip chip-a\">"
                + (food ? "🔥 Čerstvé z pece" : "⭐ Poctivá práca") + "</span>"
                + "<span class=\"float-chip chip-b\">"
                + (food ? "🛵 Rozvoz domov" : "⚡ Rýchla odpoveď") + "</span>"
                + "</div></div>\n"
                + "<div class=\"marquee\" aria-hidden=\"true\">"
                + "<span class=\"marquee-in\">" + marquee + marquee
                + "</span></div>\n"
                + "<section id=\"menu\"><p class=\"sec-eyebrow\">"
                + (food ? "Naša ponuka" : "Ponuka") + "</p><h2>" + sectionTitle
                + "</h2><p class=\"sec-sub\">"
                + (food ? "Vyberte si, na čo máte chuť. Ceny a položky si upravíte "
                        + "podľa svojej prevádzky."
                        : "Prezrite si, čo pre vás vieme urobiť. Položky si "
                        + "upravíte podľa svojej ponuky.")
                + "</p><div class=\"grid\">\n" + cards + "</div></section>\n"
                + "<section id=\"galeria\"><p class=\"sec-eyebrow\">Galéria</p>"
                + "<h2>Galéria</h2><p class=\"sec-sub\">"
                + "Ilustračné dlaždice návrhu — po publikovaní ich nahradíte "
                + "vlastnými fotografiami.</p><div class=\"tiles\">\n"
                + tiles + "</div></section>\n"
                + "<section id=\"onas\"><p class=\"sec-eyebrow\">Prečo my</p>"
                + "<h2>" + (food ? "Večer, pre ktorý si nájdete čas" : "Prečo " + escape(n) + "?") + "</h2>"
                + "<p class=\"sec-sub\">" + (food ? "Jednoduché veci, hlboká chuť." : "Tri dôvody, prečo sa zákazníci vracajú.") + "</p>"
                + "<div class=\"why-grid\">\n" + whyHtml + "</div></section>\n"
                + "<section id=\"objednavka\"><div class=\"order-panel\">"
                + "<p class=\"sec-eyebrow\">" + (food ? "Objednávka" : "Ako začať")
                + "</p><h2>" + (food ? "Váš stôl vás čaká" : "Začnime spolu")
                + "</h2><div class=\"steps\">\n" + stepHtml + "</div>"
                + "<div class=\"cta-row\">" + orderCtas + "</div>"
                + "<p class=\"order-note\">Online objednávkový formulár sa dá "
                + "doplniť po publikovaní stránky na hostingu.</p>"
                + "</div></section>\n"
                + "<section id=\"kontakt\"><p class=\"sec-eyebrow\">Kontakt</p>"
                + "<h2>" + (food ? "Prisadnite si k nám" : "Kontakt") + "</h2><p class=\"sec-sub\">" + escape(n)
                + (food ? " — rezervujte si stôl alebo si objednajte domov." : " — ozvite sa, radi vás uvidíme.") + "</p>"
                + "<div class=\"contact-grid\">\n" + contactCards + "</div>"
                + "<div class=\"map-tile\">📍<span class=\"map-cap\">"
                + "Mapa sa doplní po publikovaní stránky</span></div>"
                + "</section>\n</main>\n"
                + "<footer>© " + escape(n)
                + " · Návrh stránky vytvorený v appke VISION (draft, "
                + "nie publikovaná stránka)</footer>\n</body>\n</html>";
    }
}
