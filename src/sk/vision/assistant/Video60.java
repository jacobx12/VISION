package sk.vision.assistant;

import java.util.Locale;

/** 6.0 Video batch (Blake/Hamza patterns): pure logic, no
 *  Android imports, unit-tested off-device.
 *
 *  Lead Finder (firms with a visible problem), sales pipeline
 *  with the user's approval gate, Incident/Záchrana triage,
 *  self-improvement loop (chyba -> pravidlo -> test ->
 *  meranie), crypto/finance guardian warnings with a reason,
 *  Warning/Threat mode and the Máme/Čiastočne/Chýba checklist
 *  for the video capabilities. Nothing here sends, publishes,
 *  trades or deletes anything: drafts wait for Používateľ. */
public final class Video60 {
    private Video60() {}

    // ---------- Lead Finder ----------
    /** Score 0..100 from visible problem signals. A firm with
     *  no website, no online ordering and weak reviews is a
     *  strong lead for a website/automation offer; a firm
     *  with everything working is not. */
    public static int leadScore(boolean noWebsite, boolean slowOrOldWeb,
            boolean noOnlineOrder, boolean weakReviews,
            boolean noSocial, boolean busyOffline) {
        int s = 0;
        if (noWebsite) s += 35;
        if (slowOrOldWeb) s += 20;
        if (noOnlineOrder) s += 20;
        if (weakReviews) s += 10;
        if (noSocial) s += 5;
        if (busyOffline) s += 10;
        return Math.min(100, s);
    }

    public static String leadVerdict(int score, boolean en) {
        if (score >= 60) return en ? "🔥 Strong lead"
                : "🔥 Silný lead";
        if (score >= 35) return en ? "◐ Worth checking"
                : "◐ Oplatí sa overiť";
        return en ? "○ Weak lead" : "○ Slabý lead";
    }

    /** Offer angle from the strongest signal, honest wording. */
    public static String leadAngle(boolean noWebsite,
            boolean noOnlineOrder, boolean slowOrOldWeb, boolean en) {
        if (noWebsite) return en
                ? "No website: offer a simple page with menu/services, "
                        + "contact and directions."
                : "Bez webu: ponúknuť jednoduchú stránku s ponukou, "
                        + "kontaktom a navigáciou.";
        if (noOnlineOrder) return en
                ? "No online ordering/booking: offer ordering or "
                        + "booking on the page."
                : "Bez online objednávok/rezervácií: ponúknuť "
                        + "objednávanie alebo rezervácie na stránke.";
        if (slowOrOldWeb) return en
                ? "Old/slow website: offer a faster modern redesign."
                : "Starý/pomalý web: ponúknuť rýchlejší moderný "
                        + "redizajn.";
        return en ? "Check the firm first, then pick the angle."
                : "Najprv firmu overiť, potom vybrať uhol ponuky.";
    }

    // ---------- sales pipeline ----------
    public static final String[] STAGES_SK = {
            "Nový", "Overený", "Návrh pripravený",
            "Čaká schválenie", "Schválené na oslovenie",
            "Odoslané používateľom", "Odpoveď"};
    public static final String[] STAGES_EN = {
            "New", "Verified", "Proposal ready",
            "Waiting approval", "Approved to contact",
            "Sent by Používateľ", "Reply"};
    public static final int STAGE_APPROVAL = 3;
    public static final int STAGE_APPROVED = 4;
    public static final int STAGE_SENT = 5;

    public static String stageLabel(int stage, boolean en) {
        int i = Math.max(0, Math.min(STAGES_SK.length - 1, stage));
        return en ? STAGES_EN[i] : STAGES_SK[i];
    }

    /** Moving into "approved to contact" is the approval gate:
     *  only the user's explicit confirmation may pass it. Moving
     *  to "sent" is never done by the app — Používateľ marks it
     *  after he sent the message himself. */
    public static boolean needsApproval(int from, int to) {
        return to == STAGE_APPROVED && from < STAGE_APPROVED;
    }

    public static boolean appMayMarkSent() { return false; }

    /** Outreach draft. A draft only — the app never sends it. */
    public static String outreachDraft(String firm, String angle,
            boolean en) {
        String f = firm == null || firm.trim().isEmpty()
                ? (en ? "your business" : "vaša firma") : firm.trim();
        if (en) {
            return "Hello, I noticed " + f + " could gain customers "
                    + "online. " + angle + "\n\nI prepared a short "
                    + "draft so you can see how it could look — "
                    + "no obligation. May I send it to you?\n\n"
                    + "— Používateľ\n(Draft only: VISION sends nothing; "
                    + "Používateľ approves and sends it himself.)";
        }
        return "Dobrý deň, všimol som si, že " + f + " by mohla "
                + "získať zákazníkov aj online. " + angle + "\n\n"
                + "Pripravil som krátky návrh, aby ste videli, ako "
                + "by to mohlo vyzerať — bez záväzku. Môžem vám ho "
                + "poslať?\n\n— Používateľ\n(Návrh: VISION nič neposiela; "
                + "Používateľ schváli a pošle sám.)";
    }

    // ---------- Incident / Záchrana ----------
    public static final int SEV_LOW = 0, SEV_MED = 1, SEV_HIGH = 2;

    /** Severity from folded text keywords. */
    public static int incidentSeverity(String folded) {
        if (folded == null) return SEV_LOW;
        String t = " " + folded + " ";
        String[] high = {"hack", "ukrad", "kradez", "vydier",
                "ransom", "heslo unik", "unikli", "banka",
                "peniaze prec", "zmizli peniaze", "podvod",
                "scam", "stolen", "breach"};
        for (String w : high) if (t.contains(w)) return SEV_HIGH;
        String[] med = {"nefunguje", "padla", "padol", "chyba",
                "error", "zablokovan", "zamknut", "nedostupn",
                "broken", "down", "locked"};
        for (String w : med) if (t.contains(w)) return SEV_MED;
        return SEV_LOW;
    }

    public static String severityLabel(int sev, boolean en) {
        if (sev == SEV_HIGH) return en ? "🔴 High — act now"
                : "🔴 Vysoká — konať hneď";
        if (sev == SEV_MED) return en ? "🟠 Medium"
                : "🟠 Stredná";
        return en ? "🟢 Low" : "🟢 Nízka";
    }

    public static String incidentSteps(int sev, boolean en) {
        if (en) {
            return "1) Stop and do not click/send anything else.\n"
                    + "2) Screenshot the exact error/state.\n"
                    + (sev == SEV_HIGH
                        ? "3) Change the affected password from a "
                                + "safe device and turn on 2FA.\n"
                                + "4) Check bank/account activity; "
                                + "call the bank if money moved.\n"
                        : "3) Note what changed last (update, "
                                + "install, settings).\n")
                    + "5) Let the team propose a fix; approve "
                    + "before anything sensitive runs.";
        }
        return "1) Zastav sa a nič ďalšie neklikaj/neposielaj.\n"
                + "2) Odfot presnú chybu/stav (screenshot).\n"
                + (sev == SEV_HIGH
                    ? "3) Zmeň dotknuté heslo z bezpečného "
                            + "zariadenia a zapni 2FA.\n"
                            + "4) Skontroluj banku/účet; ak odišli "
                            + "peniaze, volaj banku.\n"
                    : "3) Poznač, čo sa naposledy zmenilo "
                            + "(update, inštalácia, nastavenia).\n")
                + "5) Nechaj tím navrhnúť opravu; citlivé veci "
                + "len po tvojom schválení.";
    }

    // ---------- self-improvement ----------
    /** chyba -> pravidlo: a concrete rule from an error text. */
    public static String ruleFromError(String error, boolean en) {
        String e = error == null ? "" : error.trim();
        if (e.isEmpty()) e = en ? "unknown error" : "neznáma chyba";
        return en
                ? "Rule: before repeating the step that caused \""
                        + clip(e, 90) + "\", check the cause first "
                        + "and use the verified path; if it fails "
                        + "again, stop and ask Používateľ with a "
                        + "screenshot/log."
                : "Pravidlo: pred zopakovaním kroku, ktorý spôsobil "
                        + "„" + clip(e, 90) + "“, najprv over príčinu "
                        + "a použi overenú cestu; ak zlyhá znova, "
                        + "zastav sa a opýtaj používateľa so "
                        + "screenshotom/logom.";
    }

    public static String testFromRule(boolean en) {
        return en
                ? "Test: repeat the original failing steps once in "
                        + "a safe way; pass = same steps finish "
                        + "without the error."
                : "Test: zopakuj pôvodné zlyhávajúce kroky raz "
                        + "bezpečne; prejde = tie isté kroky skončia "
                        + "bez chyby.";
    }

    /** Meranie: improvement verdict from before/after counts. */
    public static String measureVerdict(int before, int after,
            boolean en) {
        if (after < before) return en
                ? "✅ Improved: " + before + " -> " + after
                        + " failures."
                : "✅ Zlepšenie: " + before + " -> " + after
                        + " zlyhaní.";
        if (after == before) return en
                ? "◐ No change yet: " + before + " -> " + after
                        + ". Keep measuring."
                : "◐ Zatiaľ bez zmeny: " + before + " -> " + after
                        + ". Meraj ďalej.";
        return en
                ? "🔴 Worse: " + before + " -> " + after
                        + ". Roll back the rule."
                : "🔴 Horšie: " + before + " -> " + after
                        + ". Pravidlo vráť späť.";
    }

    // ---------- crypto / finance guardian ----------
    public static final int WARN_NONE = 0, WARN_WATCH = 1,
            WARN_ALERT = 2;

    /** Warning level from 24h change vs the user's threshold.
     *  Guardian only warns with a reason; it never trades. */
    public static int cryptoWarn(double change24hPct,
            double thresholdPct) {
        double t = thresholdPct <= 0 ? 5.0 : thresholdPct;
        double a = Math.abs(change24hPct);
        if (a >= t * 2) return WARN_ALERT;
        if (a >= t) return WARN_WATCH;
        return WARN_NONE;
    }

    public static String cryptoReason(String symbol,
            double change24hPct, double thresholdPct, boolean en) {
        int w = cryptoWarn(change24hPct, thresholdPct);
        String ch = String.format(Locale.ROOT, "%+.1f %%",
                change24hPct);
        if (w == WARN_NONE) {
            return en ? symbol + " " + ch + " / 24 h — within your "
                    + "threshold, no action."
                    : symbol + " " + ch + " / 24 h — v rámci tvojho "
                    + "prahu, bez akcie.";
        }
        String dir = change24hPct < 0
                ? (en ? "dropped" : "kleslo")
                : (en ? "jumped" : "vyskočilo");
        return (w == WARN_ALERT ? "🔴 " : "🟠 ") + symbol + " "
                + dir + " " + ch + " / 24 h"
                + (en ? ", beyond your threshold "
                        : ", nad tvojím prahom ")
                + String.format(Locale.ROOT, "%.1f %%",
                        thresholdPct <= 0 ? 5.0 : thresholdPct)
                + (en ? ". Reason to look: a move this size often "
                        + "means news or volatility — check before "
                        + "any decision. Guardian never trades."
                      : ". Dôvod pozrieť sa: takýto pohyb často "
                        + "znamená správy alebo volatilitu — "
                        + "skontroluj pred rozhodnutím. Strážca "
                        + "nikdy neobchoduje.");
    }

    // ---------- Warning / Threat mode ----------
    /** Threat mode turns the HUD red and is only a visual /
     *  attention mode; it grants no extra powers. */
    public static boolean threatFromSeverity(int sev) {
        return sev == SEV_HIGH;
    }

    // ---------- checklist Máme/Čiastočne/Chýba ----------
    /** Video capability checklist lines: state 2=Máme,
     *  1=Čiastočne, 0=Chýba. Honest states, updated 6.5:
     *  self-improvement rules are not injected into prompts
     *  yet and the crypto guardian is manual-only, so both
     *  are Čiastočne, not Máme. */
    public static String[][] checklist(boolean en) {
        if (en) return new String[][]{
            {"2", "Team of free agents splits work, shared board, "
                    + "results in Results gallery"},
            {"2", "Lead Finder: score firms with a visible problem"},
            {"2", "Sales pipeline with approval gate; drafts only, "
                    + "app sends nothing"},
            {"2", "Incident/Rescue triage with steps and team fix "
                    + "proposal"},
            {"1", "Self-improvement: error -> rule -> test -> "
                    + "measurement (rules not in agent prompts yet)"},
            {"1", "Crypto guardian: manual check, warning with "
                    + "reason, no trading, no periodic watch yet"},
            {"2", "Build a website: HTML preview in Results "
                    + "plus the team text proposal"},
            {"2", "Stop (voice/text/button) stops the team; "
                    + "board cleared between tasks"},
            {"2", "Warning/Threat red HUD mode"},
            {"1", "Automatic firm search on the web (team proposes "
                    + "candidates to verify; no invented contacts)"},
            {"1", "Background work while away (depends on Xiaomi "
                    + "autostart/battery)"},
            {"0", "Sending outreach automatically (by design: Používateľ "
                    + "approves and sends himself)"},
            {"0", "Trading/investing automatically (by design: "
                    + "guardian only warns)"},
        };
        return new String[][]{
            {"2", "Tím free agentov si delí prácu, spoločná "
                    + "nástenka, výsledky vo Výsledkoch"},
            {"2", "Lead Finder: skóre firiem s viditeľným "
                    + "problémom"},
            {"2", "Predajná pipeline so schvaľovacou bránou; len "
                    + "návrhy, appka nič neposiela"},
            {"2", "Záchrana/Incident: triedenie, kroky a návrh "
                    + "opravy od tímu"},
            {"1", "Sebazlepšovanie: chyba -> pravidlo -> test -> "
                    + "meranie (pravidlá zatiaľ nie v promptoch)"},
            {"1", "Krypto strážca: ručná kontrola, varovanie "
                    + "s dôvodom, bez obchodovania, zatiaľ bez "
                    + "periodického stráženia"},
            {"2", "Vytvor stránku: HTML náhľad vo Výsledkoch "
                    + "plus textový návrh tímu"},
            {"2", "Stop (hlas/text/tlačidlo) zastaví tím; "
                    + "nástenka sa maže medzi úlohami"},
            {"2", "Warning/Threat červený HUD režim"},
            {"1", "Automatické hľadanie firiem na webe (tím navrhne "
                    + "kandidátov na overenie; žiadne vymyslené "
                    + "kontakty)"},
            {"1", "Práca na pozadí kým si preč (závisí od Xiaomi "
                    + "autostartu/batérie)"},
            {"0", "Automatické posielanie ponúk (zámerne: Používateľ "
                    + "schváli a pošle sám)"},
            {"0", "Automatické obchodovanie (zámerne: strážca len "
                    + "varuje)"},
        };
    }

    public static String checklistText(boolean en) {
        StringBuilder sb = new StringBuilder();
        for (String[] row : checklist(en)) {
            sb.append("2".equals(row[0]) ? "✅ Máme: "
                    : "1".equals(row[0]) ? "◐ Čiastočne: "
                    : "○ Chýba: ").append(row[1]).append("\n");
        }
        return sb.toString().trim();
    }

    public static String clip(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t
                : t.substring(0, Math.max(0, max - 1)).trim() + "…";
    }
}
