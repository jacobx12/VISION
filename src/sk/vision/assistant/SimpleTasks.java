package sk.vision.assistant;

import java.util.Locale;

/** 6.2 Jednoduché úlohy (video pattern: Používateľ asks one simple
 *  thing, agents split the work, Používateľ only approves).
 *  Pure logic: money sums from data Používateľ entered himself
 *  (no bank access, nothing invented), team task prompts
 *  with approval gates. */
public final class SimpleTasks {
    private SimpleTasks() {}

    /** Parse "12,50" / "12.50" / "12 €" -> 12.5, -1 on error. */
    public static double parseAmount(String raw) {
        if (raw == null) return -1;
        String s = raw.trim().replace("€", "").replace(" ", "")
                .replace(',', '.');
        if (s.isEmpty()) return -1;
        try {
            double v = Double.parseDouble(s);
            return v < 0 ? -1 : v;
        } catch (Exception e) {
            return -1;
        }
    }

    public static String eur(double v) {
        return String.format(Locale.GERMANY, "%.2f €", v);
    }

    /** amounts[i], monthly[i]=recurring subscription. */
    public static double total(double[] amounts) {
        double t = 0;
        if (amounts != null) for (double a : amounts) t += a;
        return t;
    }

    public static double monthlyTotal(double[] amounts,
            boolean[] monthly) {
        double t = 0;
        if (amounts == null || monthly == null) return 0;
        for (int i = 0; i < amounts.length && i < monthly.length; i++) {
            if (monthly[i]) t += amounts[i];
        }
        return t;
    }

    public static double yearlyFromMonthly(double monthly) {
        return monthly * 12.0;
    }

    /** Index of biggest amount, -1 when empty. */
    public static int biggest(double[] amounts) {
        if (amounts == null || amounts.length == 0) return -1;
        int b = 0;
        for (int i = 1; i < amounts.length; i++) {
            if (amounts[i] > amounts[b]) b = i;
        }
        return b;
    }

    /** Honest finance summary only from entered data. */
    public static String financeSummary(String[] names,
            double[] amounts, boolean[] monthly, boolean en) {
        if (names == null || names.length == 0) {
            return en
                ? "No expenses entered yet. Add what you pay "
                    + "and VISION counts it. VISION has no bank "
                    + "access and invents nothing."
                : "Zatiaľ žiadne výdavky. Pridaj, čo platíš, "
                    + "a VISION to spočíta. VISION nemá prístup "
                    + "do banky a nič si nevymýšľa.";
        }
        double tot = total(amounts);
        double mon = monthlyTotal(amounts, monthly);
        int b = biggest(amounts);
        StringBuilder sb = new StringBuilder();
        sb.append(en ? "Entered total: " : "Zadané spolu: ")
          .append(eur(tot)).append("\n");
        sb.append(en ? "Monthly subscriptions: "
                     : "Mesačné predplatné: ")
          .append(eur(mon)).append(en ? " = " : " = ")
          .append(eur(yearlyFromMonthly(mon)))
          .append(en ? " per year\n" : " ročne\n");
        if (b >= 0) {
            sb.append(en ? "Biggest item: " : "Najväčšia položka: ")
              .append(names[b]).append(" ")
              .append(eur(amounts[b]));
        }
        return sb.toString();
    }

    static String listText(String[] names, double[] amounts,
            boolean[] monthly) {
        StringBuilder sb = new StringBuilder();
        if (names != null) {
            for (int i = 0; i < names.length; i++) {
                sb.append("- ").append(names[i]).append(": ")
                  .append(eur(amounts[i]));
                if (monthly != null && i < monthly.length
                        && monthly[i]) sb.append(" / mesiac");
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    /** Team task: find wasteful subscriptions, draft only. */
    public static String wasteTask(String[] names,
            double[] amounts, boolean[] monthly, boolean en) {
        if (en) {
            return "Review the user's entered expenses and find "
                + "wasteful subscriptions:\n"
                + listText(names, amounts, monthly)
                + "Split the work: one agent sums and ranks, "
                + "one proposes what to cancel and how much "
                + "per year it saves, the reviewer checks "
                + "nothing is invented. Result: a simple "
                + "cancel list with savings. Cancel nothing, "
                + "send nothing - Používateľ approves each item.";
        }
        return "Skontroluj používateľove zadané výdavky a nájdi "
            + "zbytočné predplatné:\n"
            + listText(names, amounts, monthly)
            + "Rozdeľte si prácu: jeden agent spočíta a "
            + "zoradí, druhý navrhne čo zrušiť a koľko ročne "
            + "ušetrí, kontrolór overí, že nič nie je "
            + "vymyslené. Výsledok: jednoduchý zoznam na "
            + "zrušenie s úsporou. Nič nerušte, nič "
            + "neposielajte - každú položku schvaľuje Používateľ.";
    }

    /** Team task: premium food/business page draft. */
    public static String pageTask(String firm, String kind,
            boolean en) {
        String f = firm == null || firm.trim().isEmpty()
                ? (en ? "the business" : "podnik") : firm.trim();
        String k = kind == null || kind.trim().isEmpty()
                ? (en ? "pizzeria / food" : "pizzeria / jedlo")
                : kind.trim();
        if (en) {
            return "Build a premium website draft for " + f
                + " (" + k + ") like in the VISION videos: "
                + "big hero with an emotional headline, little "
                + "text, menu cards with prices, gallery, "
                + "order/table section, contact, mobile first. "
                + "Split the work between agents, reviewer "
                + "checks design and text. Mark missing data "
                + "as 'to fill in', invent no contacts. "
                + "Publish nothing - Používateľ approves.";
        }
        return "Postav prémiový návrh stránky pre " + f
            + " (" + k + ") ako vo videách VISION: veľký "
            + "hero s emočným nadpisom, málo textu, menu "
            + "karty s cenami, galéria, objednávka/stôl, "
            + "kontakt, najprv mobil. Rozdeľte si prácu medzi "
            + "agentov, kontrolór overí dizajn aj text. "
            + "Chýbajúce údaje označ 'doplniť', nevymýšľaj "
            + "kontakty. Nič nepublikuj - schvaľuje Používateľ.";
    }

    /** 6.5: map the free-text kind from Vytvor stránku to a
     *  SiteBuilder template, so the button also produces a real
     *  HTML preview in Results (not only a team text proposal). */
    public static String siteTypeFor(String kind) {
        String k = kind == null ? "" : kind.toLowerCase(Locale.ROOT);
        if (k.contains("pizza") || k.contains("pizzer")) {
            return "Pizzeria";
        }
        if (k.contains("reštaur") || k.contains("restaur")
                || k.contains("jedlo") || k.contains("food")
                || k.contains("kaviar") || k.contains("cafe")
                || k.contains("bistro")) {
            return "Reštaurácia";
        }
        if (k.contains("portf") || k.contains("portfolio")) {
            return "Portfólio";
        }
        if (k.contains("e-shop") || k.contains("eshop")
                || k.contains("obchod") || k.contains("shop")) {
            return "E-shop návrh";
        }
        if (k.contains("landing")) return "Landing page";
        return "Biznis";
    }

    /** Team task: find customers with a visible problem. */
    public static String customersTask(String city,
            String kind, boolean en) {
        String c = city == null || city.trim().isEmpty()
                ? (en ? "the user's area" : "používateľovo okolie")
                : city.trim();
        String k = kind == null || kind.trim().isEmpty()
                ? (en ? "pizzerias and restaurants"
                      : "pizzerie a reštaurácie")
                : kind.trim();
        if (en) {
            return "Find customer candidates: " + k + " in "
                + c + " with a visible problem (no website, "
                + "old website, no online ordering). Split "
                + "the work: scout lists candidates to verify, "
                + "builder drafts the offer angle, reviewer "
                + "removes anything invented. No invented "
                + "contacts, send nothing - Používateľ approves "
                + "who to approach.";
        }
        return "Nájdi kandidátov na zákazníkov: " + k
            + " v okolí " + c + " s viditeľným problémom "
            + "(bez webu, starý web, bez online objednávok). "
            + "Rozdeľte si prácu: scout spíše kandidátov na "
            + "overenie, builder navrhne uhol ponuky, "
            + "kontrolór vyhodí všetko vymyslené. Žiadne "
            + "vymyslené kontakty, nič neposielajte - koho "
            + "osloviť schvaľuje Používateľ.";
    }

    /** Team task: rescue plan for a problem Používateľ describes. */
    public static String rescueTask(String problem, boolean en) {
        String p = problem == null ? "" : problem.trim();
        if (en) {
            return "Používateľ has a problem: " + p + "\nSplit the "
                + "work: one agent finds the cause and first "
                + "safe step, one drafts the fix plan, the "
                + "reviewer checks risks. Result: simple steps "
                + "in order, what not to do, and what needs "
                + "the user's approval. Do nothing irreversible.";
        }
        return "Používateľ má problém: " + p + "\nRozdeľte si "
            + "prácu: jeden agent nájde príčinu a prvý "
            + "bezpečný krok, druhý navrhne plán opravy, "
            + "kontrolór overí riziká. Výsledok: jednoduché "
            + "kroky v poradí, čo nerobiť a čo musí schváliť "
            + "Používateľ. Nič nevratné nerobte.";
    }

    /** Night queue task: work while Používateľ sleeps, report. */
    public static String nightTask(String task, boolean en) {
        String t = task == null ? "" : task.trim();
        if (en) {
            return "Night work while Používateľ sleeps: " + t
                + "\nSplit it between agents, finish a draft "
                + "result for the morning report (two "
                + "messages: what came in, what you finished, "
                + "decisions waiting). Send and publish "
                + "nothing without the user's approval.";
        }
        return "Nočná práca, kým Používateľ spí: " + t
            + "\nRozdeľte si to medzi agentov, dokončite "
            + "návrh výsledku do ranného reportu (dve "
            + "správy: čo prišlo, čo ste dokončili, "
            + "rozhodnutia na schválenie). Nič neposielajte "
            + "ani nepublikujte bez používateľovho schválenia.";
    }
}
