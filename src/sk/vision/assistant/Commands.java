package sk.vision.assistant;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Slovak offline command parser. Pure Java (no Android imports) so it can
 *  be unit-tested on a desktop JVM. Understands input with or without
 *  diacritics. */
public final class Commands {
    private Commands() {}

    public enum Type {
        NONE, HELP, TIME, DATE, WEATHER, BATTERY, BRIEFING,
        OPEN_APP, VOLUME_UP, VOLUME_DOWN, VOLUME_MUTE, VOLUME_MAX,
        MEDIA_PLAY, MEDIA_PAUSE, MEDIA_NEXT, MEDIA_PREV,
        FLASHLIGHT_ON, FLASHLIGHT_OFF, FLASHLIGHT_TOGGLE,
        TIMER, REMINDER, NOTE, REMEMBER, RECALL, FORGET_ALL,
        MODE, JOKE, GREETING, WHO_ARE_YOU, THANKS, STATUS,
        SENTRY, MEMORY_PANEL, ROUTINES_PANEL, SETTINGS_PANEL,
        STOP_TALKING, CLEAR_CHAT, UNDO, BUILD_WEB, BUSINESS, TWO_NEWS, AWAY_TASK,
        // v2.0
        MODULES_PANEL, CHANGELOG, FACE_MODE, NIGHT_MODE, ALWAYS_ON, APPEARANCE,
        MIC_TEST, DICTATE, READ_CLIPBOARD, READ_FILE, REPEAT_LAST, SUMMARIZE_CHAT,
        LANG_SK, LANG_EN, LANG_AUTO, TRANSLATE,
        CALC, PERCENT, CONVERT, DATE_CALC, PASSWORD_GEN, PIN_GEN,
        WEATHER_HOURLY, WEATHER_WEEK, NEWS, CRYPTO, CURRENCY, CS2_PRICE,
        PING_DNS, SPEED_TEST, URL_CHECK,
        STOPWATCH, ALARM_CLOCK, BRIGHTNESS, VOLUME_STREAM, OPEN_SETTINGS,
        SOS, COMPASS, STEPS, CONTACT, CALL_DRAFT, SMS_DRAFT, NAVIGATE,
        CALENDAR_TODAY, CALENDAR_ADD,
        MEMORY_GRAPH, MEMORY_SEARCH, INVOICE, PRICE_CALC, PRICE_WATCH,
        PROJECTS_PANEL, SEO_TEXT, SOCIAL_POST, WEB_TEMPLATES, MEETING_SCRIBE,
        LAN_SCAN, BLE_SCAN, WIFI_SCAN, PERMISSION_AUDIT, NEW_APPS,
        PERMISSION_CHANGES, STORAGE_INFO, CACHE_CLEAR, BATTERY_HEALTH,
        TELEMETRY, TOP_APPS, CLIPBOARD_AI, FILES_PANEL, HASH, SECRET_NOTE,
        ROUTINES_CUSTOM, RESEARCH, AGENT, MACRO, TOPIC_WATCH, QUEUE_PANEL,
        REPLY_DRAFT, DIAGNOSTICS, SELF_KNOWLEDGE, SCREENSHOT_HELP, SHARE_LAST,
        // v2.2 connectors
        CONNECTOR_PANEL, GMAIL_LIST, GMAIL_SEARCH, GTASKS_LIST, GTASKS_ADD,
        GCALENDAR_LIST, DRIVE_LIST, DRIVE_SEARCH, YOUTUBE_SEARCH,
        GITHUB_REPOS, GITHUB_ISSUES, HA_ENTITIES, SPOTIFY_NOW,
        SPOTIFY_CONTROL, WIKIPEDIA, NOTIFICATIONS_LIST, SCREEN_READ,
        // v2.3 app control
        SCREEN_CLICK, SCREEN_LONG_CLICK, SCREEN_TYPE, SCREEN_SCROLL,
        SCREEN_BACK, SCREEN_HOME, SCREEN_RECENTS, SCREEN_STOP, APP_TASK,
        // v2.4 wake word
        WAKE_PANEL, WAKE_STATUS,
        // v2.6 eyes
        EYES_PANEL, SCREEN_VISION, CLICK_NUMBER, CAMERA_EYES, QR_SCAN,
        LEARNED,
        // v2.9 transcription + PC pairing
        TRANSCRIBE_PANEL, PC_PANEL, PC_CMD,
        // v3.1 power
        SCENE, CHRONOS, PLUGIN_PANEL
    }

    public static final class Parsed {
        public final Type type;
        public final String arg;      // app name / note text / mode / reminder text
        public final long number;     // minutes for timer, minutes-from-now for reminder
        public final int hour;        // reminder clock time, -1 if unused
        public final int minute;
        Parsed(Type t, String arg, long number, int hour, int minute) {
            this.type = t; this.arg = arg; this.number = number;
            this.hour = hour; this.minute = minute;
        }
    }

    private static Parsed p(Type t) { return new Parsed(t, "", 0, -1, -1); }
    private static Parsed p(Type t, String arg) { return new Parsed(t, arg, 0, -1, -1); }

    /** Lowercase + strip diacritics + trim punctuation. */
    public static String fold(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        n = n.replaceAll("\\p{M}", "");
        n = n.replaceAll("[.!?,;:]+$", "").trim();
        n = n.replaceAll("\\s+", " ");
        return n;
    }

    private static boolean has(String s, String... needles) {
        for (String n : needles) if (s.contains(n)) return true;
        return false;
    }

    private static boolean starts(String s, String... prefixes) {
        for (String p : prefixes) if (s.startsWith(p)) return true;
        return false;
    }

    /** Slovak number words up to 60, for "casovac pat minut". */
    private static long wordNumber(String w) {
        switch (w) {
            case "jedna": case "jeden": case "jednu": return 1;
            case "dve": case "dva": return 2;
            case "tri": return 3;
            case "styri": return 4;
            case "pat": return 5;
            case "sest": return 6;
            case "sedem": return 7;
            case "osem": return 8;
            case "devat": return 9;
            case "desat": return 10;
            case "patnast": return 15;
            case "dvadsat": return 20;
            case "tridsat": return 30;
            case "styridsat": return 40;
            case "patdesiat": return 50;
            case "sestdesiat": return 60;
            default: return -1;
        }
    }

    /** Parse a duration in minutes from folded text; -1 if none. */
    static long parseMinutes(String folded) {
        Matcher m = Pattern.compile("(\\d+)\\s*(hodin\\w*|hod|h)\\b").matcher(folded);
        if (m.find()) return Long.parseLong(m.group(1)) * 60;
        m = Pattern.compile("(\\d+)\\s*(minut\\w*|min)\\b").matcher(folded);
        if (m.find()) return Long.parseLong(m.group(1));
        m = Pattern.compile("(\\d+)\\s*(sekund\\w*|sek)\\b").matcher(folded);
        if (m.find()) return Math.max(1, Math.round(Long.parseLong(m.group(1)) / 60.0));
        m = Pattern.compile("\\b(jedna|jeden|jednu|dve|dva|tri|styri|pat|sest|sedem|osem|devat|desat|patnast|dvadsat|tridsat|styridsat|patdesiat|sestdesiat)\\s+(minut\\w*|hodin\\w*)").matcher(folded);
        if (m.find()) {
            long v = wordNumber(m.group(1));
            if (m.group(2).startsWith("hodin")) v *= 60;
            return v;
        }
        m = Pattern.compile("\\b(\\d+)\\b").matcher(folded);
        if (m.find()) return Long.parseLong(m.group(1));
        return -1;
    }

    public static Parsed parse(String raw) {
        if (raw == null) return p(Type.NONE);
        String original = raw.trim();
        String s = fold(original);
        if (s.isEmpty()) return p(Type.NONE);

        // Strip wake / address words: "ultron, otvor..." / "hej ultron ..."
        s = s.replaceFirst("^(hej |ahoj |prosim )?(vision|asistent)[, ]+", "");
        if (s.equals("vision")) return p(Type.GREETING);


        // --- v2 priority phrases (must win over broad v1 matches) ---
        if (starts(s, "preloz ", "translate ")) return p(Type.TRANSLATE,
                original.replaceFirst("(?i)^(preloz|prelož|translate)\\s+", ""));
        if (has(s, "hlasitost zvonenia", "hlasitost budika", "hlasitost notifikacii",
                "ring volume", "alarm volume")) return p(Type.VOLUME_STREAM, s);
        if (has(s, "nastavenia wifi", "wifi settings", "nastavenia bluetooth",
                "bluetooth settings")) return p(Type.OPEN_SETTINGS, s);
        if (has(s, "skenuj siet", "lan skener", "scan network", "zariadenia v sieti"))
            return p(Type.LAN_SCAN);
        if (has(s, "diagnostika systemu", "diagnostics", "export logu"))
            return p(Type.DIAGNOSTICS);
        if (has(s, "vlastne rutiny", "custom routines", "moje rutiny"))
            return p(Type.ROUTINES_CUSTOM);
        if (starts(s, "vyskumaj ", "research ", "hlboky vyskum ", "deep research "))
            return p(Type.RESEARCH, original.replaceFirst(
                    "(?i)^(vyskumaj|výskumaj|research|hlboky vyskum|deep research)\\s+", ""));
        if (has(s, "co vies o sebe", "ake mas moduly", "your modules"))
            return p(Type.SELF_KNOWLEDGE);

        // --- v2.4 wake word ---
        if (has(s, "wake word", "wakeword", "budiace slovo",
                "nastavenia wake", "wake settings"))
            return p(Type.WAKE_PANEL);
        if (has(s, "pocuvas na pozadi", "are you listening in background",
                "wake status", "stav wake"))
            return p(Type.WAKE_STATUS);
        // --- v2.2 connectors (must win over broad matches) ---
        if (has(s, "centrum prepojeni", "prepojenia", "connections centre",
                "connections center", "pripojene sluzby", "connected services"))
            return p(Type.CONNECTOR_PANEL);
        if (starts(s, "hladaj v mailoch ", "search gmail ", "search emails ",
                "najdi mail ", "find email "))
            return p(Type.GMAIL_SEARCH, original.replaceFirst(
                    "(?i)^(hladaj v mailoch|hľadaj v mailoch|search gmail|search emails|najdi mail|find email)\\s+", ""));
        if (has(s, "moje maily", "nove maily", "neprecitane maily",
                "my emails", "unread emails", "inbox", "schranka gmail")
                || (s.contains("gmail") && !starts(s, "otvor ", "open ",
                        "spusti ", "launch ")))
            return p(Type.GMAIL_LIST);
        if (starts(s, "pridaj ulohu do google ", "google uloha ",
                "add google task ", "pridaj google ulohu "))
            return p(Type.GTASKS_ADD, original.replaceFirst(
                    "(?i)^(pridaj ulohu do google|pridaj úlohu do google|google uloha|add google task|pridaj google ulohu)\\s+", ""));
        if (has(s, "google ulohy", "moje google ulohy", "google tasks",
                "ulohy google")) return p(Type.GTASKS_LIST);
        if (has(s, "google kalendar", "google calendar", "udalosti google"))
            return p(Type.GCALENDAR_LIST);
        if (starts(s, "hladaj na drive ", "search drive ", "najdi na drive "))
            return p(Type.DRIVE_SEARCH, original.replaceFirst(
                    "(?i)^(hladaj na drive|hľadaj na drive|search drive|najdi na drive)\\s+", ""));
        if (has(s, "moj drive", "subory na drive", "google drive", "drive subory",
                "my drive")) return p(Type.DRIVE_LIST);
        if (starts(s, "youtube hladaj ", "hladaj na youtube ",
                "search youtube ", "youtube search "))
            return p(Type.YOUTUBE_SEARCH, original.replaceFirst(
                    "(?i)^(youtube hladaj|hladaj na youtube|hľadaj na youtube|search youtube|youtube search)\\s+", ""));
        if (has(s, "github issues", "moje issues", "my issues"))
            return p(Type.GITHUB_ISSUES);
        if (has(s, "github repozitare", "moje repozitare", "github repos",
                "my repositories")) return p(Type.GITHUB_REPOS);
        if (has(s, "home assistant", "entity doma", "svetla doma",
                "smart home", "moja domacnost zariadenia"))
            return p(Type.HA_ENTITIES, "");
        if (has(s, "co hra na spotify", "spotify now", "now playing",
                "co prave hra")) return p(Type.SPOTIFY_NOW);
        if (starts(s, "spotify ")) return p(Type.SPOTIFY_CONTROL,
                s.replaceFirst("^spotify\\s+", ""));
        if (starts(s, "wikipedia ", "wiki "))
            return p(Type.WIKIPEDIA, original.replaceFirst(
                    "(?i)^(wikipedia|wiki)\\s+", ""));
        if (has(s, "moje notifikacie", "notifikacie", "my notifications",
                "notifications")) return p(Type.NOTIFICATIONS_LIST);
        if (has(s, "co si sa naucil", "co sme sa naucili",
                "what did you learn", "naucil od jarvisa",
                "learned from jarvis")) return p(Type.LEARNED);
        // --- v2.9 transcription + PC pairing ---
        if (has(s, "prepis nahravok", "prepis nahravky", "transcribe recording",
                "transcription", "offline prepis", "prepis stretnutia",
                "transcribe meeting"))
            return p(Type.TRANSCRIBE_PANEL);
        if (has(s, "pc parovanie", "pc pairing", "sparuj pc", "pair pc",
                "ovladanie pocitaca", "control my pc", "moj pocitac"))
            return p(Type.PC_PANEL);
        if (starts(s, "na pc ", "on pc ", "pc "))
            return p(Type.PC_CMD, original.replaceFirst(
                    "(?i)^(na pc|on pc|pc)\\s+", ""));
        // --- v2.6 eyes (win over screen_read / click matches) ---
        if (has(s, "otvor oci", "open eyes", "oci kamera", "eyes panel",
                "kamera oci")) return p(Type.EYES_PANEL);
        if (has(s, "co vidis kamerou", "co vidis", "what do you see",
                "pozri sa kamerou", "look with camera"))
            return p(Type.CAMERA_EYES);
        if (has(s, "skenuj qr", "scan qr", "qr kod", "qr code",
                "skenuj kod", "scan code", "ciarovy kod", "barcode"))
            return p(Type.QR_SCAN);
        int clickNum = VisionCore.parseClickNumber(original);
        if (clickNum > 0 && has(s, "klikni", "click", "stlac", "tap",
                "cislo", "number"))
            return new Parsed(Type.CLICK_NUMBER, "", clickNum, -1, -1);
        if (has(s, "precitaj obrazovku", "read screen", "co je na obrazovke",
                "what is on screen", "pozri na obrazovku",
                "look at screen", "screen vision"))
            return p(Type.SCREEN_VISION);
        // --- v2.3 app control (must win over broad matches) ---
        if (s.equals("stop") || s.equals("zastav") || s.equals("stop ovladanie")
                || s.equals("zastav ulohu")) return p(Type.SCREEN_STOP);
        if (AppControl.templatePlan(original) != null
                && (starts(s, "otvor youtube", "open youtube", "v hacker", "in hacker")))
            return p(Type.APP_TASK, original);
        if (starts(s, "klikni na ", "klikni ", "click on ", "click ", "stlac ", "tap "))
            return p(Type.SCREEN_CLICK, original.replaceFirst(
                    "(?i)^(klikni na|klikni|click on|click|stlac|stlač|tap)\\s+", ""));
        if (starts(s, "podrz ", "dlho stlac ", "long press ", "long-press "))
            return p(Type.SCREEN_LONG_CLICK, original.replaceFirst(
                    "(?i)^(podrz|podrž|dlho stlac|long press|long-press)\\s+", ""));
        if ((starts(s, "napis do pola ", "napis ", "type ", "write "))
                && !starts(s, "napis poznamku", "napis odpoved", "napis mail",
                        "napis spravu", "write a note", "write an email"))
            return p(Type.SCREEN_TYPE, original.replaceFirst(
                    "(?i)^(napis do pola|napis|napíš|type|write)\\s+", ""));
        if (has(s, "scrolluj dole", "scroll down", "posun dole", "roluj dole"))
            return p(Type.SCREEN_SCROLL, "down");
        if (has(s, "scrolluj hore", "scroll up", "posun hore", "roluj hore"))
            return p(Type.SCREEN_SCROLL, "up");
        if (s.equals("spat") || s.equals("back") || s.equals("chod spat")
                || s.equals("go back")) return p(Type.SCREEN_BACK);
        if (has(s, "domovska obrazovka", "home screen", "chod domov"))
            return p(Type.SCREEN_HOME);
        if (has(s, "nedavne appky", "recent apps", "posledne appky"))
            return p(Type.SCREEN_RECENTS);
        if (has(s, "volume down", "quieter")) return p(Type.VOLUME_DOWN);
        if (has(s, "volume up", "louder")) return p(Type.VOLUME_UP);

        // --- memory ---
        if (starts(s, "zapamataj si ", "zapamataj ", "pamataj si ", "uloz si ", "zapamatuj si ")) {
            String text = original.replaceFirst("(?i)^[^ ]+\\s+(si\\s+)?", "").trim();
            // safer: take text after first occurrence of "si " in original
            int idx = fold(original).indexOf("si ");
            if (idx >= 0 && idx + 3 < original.length()) text = original.substring(idx + 3).trim();
            if (!text.isEmpty()) return p(Type.REMEMBER, text);
        }
        if (has(s, "co si pamatas", "co pamatas", "tvoja pamat", "ukaz pamat",
                "co vies o mne", "co o mne vies")) return p(Type.RECALL);
        if (has(s, "zabudni vsetko", "vymaz pamat", "zmaz pamat", "zabudni na vsetko"))
            return p(Type.FORGET_ALL);
        if (starts(s, "poznamka ", "poznamenaj ", "napis poznamku ", "zapis poznamku ")) {
            String text = original.replaceFirst("(?i)^\\S+\\s+(poznamku\\s+)?", "").trim();
            if (!text.isEmpty()) return p(Type.NOTE, text);
        }

        // --- reminder ---
        if (has(s, "pripomen", "pripomienk")) {
            Matcher clock = Pattern.compile("o\\s+(\\d{1,2})[:.](\\d{2})").matcher(s);
            String text = reminderText(original, s);
            if (clock.find()) {
                int h = Integer.parseInt(clock.group(1));
                int min = Integer.parseInt(clock.group(2));
                if (h >= 0 && h <= 23 && min >= 0 && min <= 59)
                    return new Parsed(Type.REMINDER, text, 0, h, min);
            }
            long mins = parseMinutes(s.replaceFirst(".*pripomen\\w*", ""));
            if (mins > 0) return new Parsed(Type.REMINDER, text, mins, -1, -1);
            return new Parsed(Type.REMINDER, text, 0, -1, -1);
        }

        // --- timer ---
        if (has(s, "casovac", "odpocet", "timer")) {
            long mins = parseMinutes(s);
            return new Parsed(Type.TIMER, "", mins > 0 ? mins : 5, -1, -1);
        }

        // --- scenes / chronos / plugins (3.1) ---
        if (has(s, "scena gaming", "gaming scena", "gaming scene")) return p(Type.SCENE, "gaming");
        if (has(s, "scena chill", "chill scena", "chill scene")) return p(Type.SCENE, "chill");
        if (has(s, "scena sentry", "sentry scena", "sentry scene")) return p(Type.SCENE, "sentry");
        if (has(s, "blackout", "scena tma", "vypni svetla", "lights out")) return p(Type.SCENE, "blackout");
        if (has(s, "chronos", "unava", "prestavka", "fatigue")) return p(Type.CHRONOS);
        if (has(s, "pluginy", "plugins", "plugin balicek")) return p(Type.PLUGIN_PANEL);

        // --- modes ---
        if (has(s, "gaming", "herny rezim", "rezim hry", "hrajem")) return p(Type.MODE, "gaming");
        if (has(s, "chill", "oddychovy rezim", "rezim oddych", "filmovy rezim")) return p(Type.MODE, "chill");
        if (has(s, "vyskum", "pracovny rezim", "rezim prace", "studijny rezim")) return p(Type.MODE, "vyskum");
        if (has(s, "sentry rezim", "strazny rezim", "rezim strazenia", "lockdown")) return p(Type.MODE, "sentry");
        if (has(s, "normalny rezim", "bezny rezim", "rezim normal")) return p(Type.MODE, "normal");

        // --- panels ---
        if (has(s, "sentry", "bezpecnostny prehlad", "skenuj", "kontrola bezpecnosti",
                "prever bezpecnost")) return p(Type.SENTRY);
        if (has(s, "rutiny", "rutina")) return p(Type.ROUTINES_PANEL);
        if (has(s, "nastavenia", "nastavenie")) return p(Type.SETTINGS_PANEL);
        if (has(s, "panel pamate", "otvor pamat")) return p(Type.MEMORY_PANEL);

        // --- briefing / status ---
        if (has(s, "briefing", "ranny prehlad", "prehľad dna", "prehlad dna",
                "co ma caka", "ako je na tom")) return p(Type.BRIEFING);
        if (has(s, "stav systemu", "systemovy stav", "diagnostika", "status"))
            return p(Type.STATUS);

        // --- flashlight ---
        if (has(s, "baterk", "svietidlo", "flashlight")) {
            if (has(s, "vypni", "zhasni", "off")) return p(Type.FLASHLIGHT_OFF);
            if (has(s, "zapni", "rozsviet", "on")) return p(Type.FLASHLIGHT_ON);
            return p(Type.FLASHLIGHT_TOGGLE);
        }

        // --- volume ---
        if (has(s, "hlasitost", "zvuk", "volume")) {
            if (has(s, "stlmi", "ticho", "mute", "vypni zvuk")) return p(Type.VOLUME_MUTE);
            if (has(s, "maximum", "naplno", "max")) return p(Type.VOLUME_MAX);
            if (has(s, "dole", "nizsie", "tichsie", "zniz", "uber")) return p(Type.VOLUME_DOWN);
            return p(Type.VOLUME_UP);
        }
        if (s.equals("ticho") || s.equals("stlmi")) return p(Type.VOLUME_MUTE);
        if (has(s, "hlasnejsie", "pridaj zvuk")) return p(Type.VOLUME_UP);
        if (has(s, "tichsie", "uber zvuk")) return p(Type.VOLUME_DOWN);

        // --- media ---
        if (has(s, "dalsia skladba", "dalsiu skladbu", "next", "preskoc skladbu"))
            return p(Type.MEDIA_NEXT);
        if (has(s, "predosla skladba", "predchadzajuca skladba", "previous"))
            return p(Type.MEDIA_PREV);
        if (has(s, "pauza", "pozastav", "stop hudbu", "zastav hudbu")) return p(Type.MEDIA_PAUSE);
        if (has(s, "prehravaj", "pusti hudbu", "play", "pokracuj v hudbe")) return p(Type.MEDIA_PLAY);

        // --- simple info ---
        if (has(s, "pocasie", "aka je teplota", "kolko je stupnov", "bude prsat",
                "ake je vonku")) return p(Type.WEATHER);
        if (has(s, "bateria", "kolko mam baterie", "stav baterie", "nabijanie"))
            return p(Type.BATTERY);
        if (has(s, "kolko je hodin", "aky je cas", "cas je", "hodiny")) return p(Type.TIME);
        if (has(s, "aky je datum", "aky je dnes den", "datum", "dnesny den")) return p(Type.DATE);

        // --- conversation ---
        if (has(s, "pomoc", "help", "co vies", "co dokazes", "prikazy", "zoznam prikazov"))
            return p(Type.HELP);
        if (has(s, "kto si", "co si zac", "predstav sa")) return p(Type.WHO_ARE_YOU);
        if (has(s, "vtip", "rozosmej", "hlasku", "povedz nieco vtipne")) return p(Type.JOKE);
        if (has(s, "dakujem", "vdaka", "super praca")) return p(Type.THANKS);
        if (has(s, "prestan hovorit", "bud ticho", "stop talking", "nechaj to"))
            return p(Type.STOP_TALKING);
        if (has(s, "vymaz chat", "zmaz chat", "vycisti chat", "nova konverzacia"))
            return p(Type.CLEAR_CHAT);
        if (s.equals("vrat to") || s.equals("undo") || has(s, "vrat spat", "zrus posledne"))
            return p(Type.UNDO);
        if (s.equals("ahoj") || s.equals("cau") || s.equals("dobry den")
                || s.equals("dobre rano") || s.equals("dobry vecer") || s.equals("hej"))
            return p(Type.GREETING);

        // --- two news / away queue ---
        // Dve správy = report kým bol preč, nie novinky z webu
        if (has(s, "dve spravy", "ake su spravy", "co nove", "co sa dialo",
                "co sa stalo kym", "kym som bol prec", "report pre mna",
                "hlasenie", "spravy pre mna", "co nove u mna",
                "co nove pre mna")
                || s.equals("report"))
            return p(Type.TWO_NEWS);
        Matcher away = Pattern.compile(
                "^(kym budem prec|kým budem preč|ked budem prec|kým som prec)[, ]+(.+)$")
                .matcher(s);
        if (away.find()) return p(Type.AWAY_TASK, away.group(2).trim());
        if (starts(s, "zadaj ulohu ", "vision urob ", "priprav mi ", "priprav "))
            return p(Type.AWAY_TASK, s.replaceFirst("^(zadaj ulohu|vision urob|priprav mi|priprav) ", ""));

        // --- web builder / business ---
        Matcher web = Pattern.compile(
                "^(postav|vytvor|urob|sprav) (mi )?(web|stranku|webstranku)( pre| o)?\\s+(.+)$")
                .matcher(s);
        if (web.find()) {
            String name = web.group(5).trim();
            // preserve original casing/diacritics of the business name
            java.util.regex.Matcher orig = java.util.regex.Pattern.compile(
                    "(?i)(?:pre|o)\\s+(.+)$").matcher(original);
            if (orig.find()) name = orig.group(1).trim();
            if (!name.isEmpty()) return p(Type.BUILD_WEB, name);
        }
        if (has(s, "business", "projekty", "moje ulohy", "podnikanie")) return p(Type.BUSINESS);

        // ================= v2.0 commands (SK + EN) =================
        // language switching
        if (has(s, "speak english", "talk in english", "switch to english",
                "hovor po anglicky", "prejdi na anglictinu")) return p(Type.LANG_EN);
        if (has(s, "hovor po slovensky", "speak slovak", "switch to slovak",
                "prejdi na slovencinu")) return p(Type.LANG_SK);
        if (has(s, "automaticky jazyk", "auto language", "language auto"))
            return p(Type.LANG_AUTO);

        // panels / modules / changelog
        if (has(s, "moduly", "modules", "zoznam modulov")) return p(Type.MODULES_PANEL);
        if (has(s, "co je nove", "what is new", "what's new", "changelog",
                "100 vylepseni", "zoznam vylepseni")) return p(Type.CHANGELOG);
        if (has(s, "ukaz tvar", "show face", "zapni tvar")) return p(Type.FACE_MODE, "face");
        if (has(s, "ukaz jadro", "show core", "arc core")) return p(Type.FACE_MODE, "core");
        if (has(s, "reaktor", "reactor")) return p(Type.FACE_MODE, "reactor");
        if (has(s, "nocny rezim", "night mode")) return p(Type.NIGHT_MODE);
        if (has(s, "always on", "nezhasinaj", "obrazovka stale zapnuta"))
            return p(Type.ALWAYS_ON);
        if (has(s, "vzhlad", "appearance", "pozadie hud")) return p(Type.APPEARANCE);
        if (has(s, "co vies o sebe", "what can you do exactly", "sebevedomie",
                "ake mas moduly", "your modules")) return p(Type.SELF_KNOWLEDGE);

        // voice extras
        if (has(s, "test mikrofonu", "mic test", "test microphone", "pocujes ma",
                "can you hear me")) return p(Type.MIC_TEST);
        if (starts(s, "diktuj ", "dictate ")) return p(Type.DICTATE,
                original.replaceFirst("(?i)^(diktuj|dictate)\\s+", ""));
        if (has(s, "precitaj schranku", "read clipboard", "co je v schranke"))
            return p(Type.READ_CLIPBOARD);
        if (has(s, "precitaj subor", "read file", "citaj subor")) return p(Type.READ_FILE);
        if (has(s, "zopakuj", "repeat that", "repeat last", "povedz to znova"))
            return p(Type.REPEAT_LAST);
        if (has(s, "zhrn konverzaciu", "summarize conversation", "sumarizuj chat"))
            return p(Type.SUMMARIZE_CHAT);
        if (starts(s, "preloz ", "translate ")) return p(Type.TRANSLATE,
                original.replaceFirst("(?i)^(preloz|prelož|translate)\\s+", ""));

        // tools: calc / percent / convert / dates / passwords
        if (starts(s, "vypocitaj ", "calculate ", "kolko je ", "how much is ")
                && s.matches(".*\\d.*")) {
            String expr = s.replaceFirst("^(vypocitaj|calculate|kolko je|how much is)\\s+", "");
            if (expr.contains("%") && (expr.contains(" z ") || expr.contains(" of ")))
                return p(Type.PERCENT, expr);
            return p(Type.CALC, expr);
        }
        if (s.contains("%") && (has(s, "zlava", "discount") || s.contains(" z ")
                || s.contains(" of "))) return p(Type.PERCENT, s);
        if (starts(s, "preved ", "prevod ", "convert ") || has(s, "stupnov celsius",
                "stupnov fahrenheit", "degrees celsius", "degrees fahrenheit"))
            return p(Type.CONVERT, original);
        if (has(s, "kolko dni do", "how many days until", "aky den bude o",
                "what day will it be in", "ktory tyzden", "week of the year",
                "do vianoc", "until christmas", "do noveho roka", "until new year"))
            return p(Type.DATE_CALC, original);
        if (has(s, "heslo", "password") && has(s, "generuj", "vygeneruj", "generate",
                "vytvor", "nove", "new", "silne", "strong")) {
            long len = parseMinutes(s);
            return new Parsed(Type.PASSWORD_GEN, "", len > 5 && len <= 64 ? len : 16, -1, -1);
        }
        if (has(s, "nahodny pin", "random pin", "generuj pin", "nahodne cislo",
                "random number")) return p(Type.PIN_GEN, s);

        // network / info
        if (has(s, "hodinova predpoved", "hourly forecast", "pocasie po hodinach"))
            return p(Type.WEATHER_HOURLY);
        if (has(s, "predpoved na tyzden", "7 dni pocasie", "weekly forecast",
                "weather this week", "pocasie na 7 dni")) return p(Type.WEATHER_WEEK);
        if (has(s, "slovenske spravy", "spravy zo slovenska",
                "news headlines", "najnovsie spravy", "latest news",
                "novinky", "headlines")
                || s.equals("spravy") || s.equals("news"))
            return p(Type.NEWS);
        if (has(s, "bitcoin", "ethereum", "krypto", "crypto", "solana", "cena btc",
                "cena eth")) return p(Type.CRYPTO, s);
        if (has(s, "kurz eura", "euro exchange", "kurz dolara", "exchange rate",
                "kolko je euro", "preved meny", "currency")) return p(Type.CURRENCY, s);
        if (has(s, "cena cs2", "cs2 cena", "steam cena", "cena skinu", "skin price"))
            return p(Type.CS2_PRICE, original);
        if (starts(s, "ping ", "dns ", "ip info", "informacie o ip", "whois"))
            return p(Type.PING_DNS, s);
        if (has(s, "rychlost siete", "speed test", "test rychlosti", "internet speed"))
            return p(Type.SPEED_TEST);
        if (has(s, "je tato stranka bezpecna", "skontroluj url", "check url",
                "bezpecnost odkazu", "is this link safe")) return p(Type.URL_CHECK, original);

        // phone tools
        if (has(s, "stopky", "stopwatch")) return p(Type.STOPWATCH, s);
        if (has(s, "budik", "alarm clock", "set alarm", "nastav budik"))
            return p(Type.ALARM_CLOCK, s);
        if (has(s, "jas obrazovky", "brightness", "jas hore", "jas dole"))
            return p(Type.BRIGHTNESS, s);
        if (has(s, "hlasitost zvonenia", "hlasitost budika", "hlasitost notifikacii",
                "ring volume", "alarm volume")) return p(Type.VOLUME_STREAM, s);
        if (has(s, "nastavenia wifi", "wifi settings", "nastavenia bluetooth",
                "bluetooth settings", "mobilne data nastavenia", "rezim lietadlo"))
            return p(Type.OPEN_SETTINGS, s);
        if (has(s, "sos", "baterka sos", "sos flashlight")) return p(Type.SOS);
        if (has(s, "kompas", "compass", "kde je sever", "which way is north"))
            return p(Type.COMPASS);
        if (has(s, "kroky", "krokomer", "steps today", "how many steps"))
            return p(Type.STEPS);
        if (starts(s, "kontakt ", "contact ", "najdi kontakt", "find contact"))
            return p(Type.CONTACT, original.replaceFirst("(?i)^(kontakt|contact|najdi kontakt|find contact)\\s+", ""));
        if (starts(s, "zavolaj ", "call ")) return p(Type.CALL_DRAFT,
                original.replaceFirst("(?i)^(zavolaj|call)\\s+", ""));
        if (starts(s, "sms ", "posli sms ", "send sms ", "napis sms "))
            return p(Type.SMS_DRAFT, original);
        if (starts(s, "naviguj ", "navigate ", "kde je ", "where is ", "mapy "))
            return p(Type.NAVIGATE, original.replaceFirst(
                    "(?i)^(naviguj do|naviguj|navigate to|navigate|kde je|where is|mapy)\\s+", ""));
        if (has(s, "kalendar dnes", "dnesne udalosti", "today events", "what is today",
                "co mam dnes")) return p(Type.CALENDAR_TODAY);
        if (starts(s, "pridaj udalost", "add event", "nova udalost"))
            return p(Type.CALENDAR_ADD, original);
        if (has(s, "ako urobit screenshot", "screenshot navod", "how to screenshot"))
            return p(Type.SCREENSHOT_HELP);
        if (has(s, "zdielaj odpoved", "share answer", "zdielaj poslednu odpoved"))
            return p(Type.SHARE_LAST);

        // memory / business / web
        if (has(s, "graf pamate", "memory graph", "cerebro graf")) return p(Type.MEMORY_GRAPH);
        if (starts(s, "hladaj v pamati ", "search memory ", "najdi v pamati "))
            return p(Type.MEMORY_SEARCH, original.replaceFirst(
                    "(?i)^(hladaj v pamati|hľadaj v pamäti|search memory|najdi v pamati)\\s+", ""));
        if (has(s, "faktura", "invoice", "cenova ponuka")) return p(Type.INVOICE, original);
        if (has(s, "cenova kalkulacia", "price calculation", "vypocitaj cenu s dph"))
            return p(Type.PRICE_CALC);
        if (has(s, "sledovanie cien", "price watch", "sleduj cenu")) return p(Type.PRICE_WATCH);
        if (has(s, "sablony webu", "web templates", "tvorca webu")) return p(Type.WEB_TEMPLATES);
        if (has(s, "seo", "seo texty")) return p(Type.SEO_TEXT, original);
        if (has(s, "prispevok na siete", "social post", "prispevok na instagram",
                "prispevok na facebook")) return p(Type.SOCIAL_POST, original);
        if (has(s, "meeting scribe", "nahravaj stretnutie", "record meeting",
                "zapis zo stretnutia")) return p(Type.MEETING_SCRIBE);
        if (has(s, "navrh odpovede", "reply draft", "odpoved klientovi"))
            return p(Type.REPLY_DRAFT);
        if (has(s, "clipboard intelligence", "spracuj schranku", "zhrn schranku",
                "vysvetli schranku")) return p(Type.CLIPBOARD_AI, s);

        // sentry / system
        if (has(s, "skenuj siet", "lan skener", "scan network", "zariadenia v sieti",
                "devices on network")) return p(Type.LAN_SCAN);
        if (has(s, "bluetooth okolie", "ble skener", "bluetooth scan", "bluetooth devices"))
            return p(Type.BLE_SCAN);
        if (has(s, "wifi siete", "wifi analyzer", "wifi analyzator", "okolite wifi"))
            return p(Type.WIFI_SCAN);
        if (has(s, "audit povoleni", "permission audit", "povolenia appiek"))
            return p(Type.PERMISSION_AUDIT);
        if (has(s, "nove appky", "new apps", "nainstalovane appky")) return p(Type.NEW_APPS);
        if (has(s, "zmeny povoleni", "permission changes")) return p(Type.PERMISSION_CHANGES);
        if (has(s, "ulozisko analyza", "storage analysis", "co zabera miesto",
                "velke subory")) return p(Type.STORAGE_INFO);
        if (has(s, "vycisti cache", "clear cache", "zmaz cache")) return p(Type.CACHE_CLEAR);
        if (has(s, "zdravie baterie", "battery health", "teplota baterie"))
            return p(Type.BATTERY_HEALTH);
        if (has(s, "telemetria", "telemetry", "cpu zataz", "system telemetry"))
            return p(Type.TELEMETRY);
        if (has(s, "najpouzivanejsie appky", "top apps", "statistiky pouzivania"))
            return p(Type.TOP_APPS);
        if (has(s, "subory", "files", "prehliadac suborov")) return p(Type.FILES_PANEL);
        if (starts(s, "hash ", "sha256 ")) return p(Type.HASH,
                original.replaceFirst("(?i)^(hash|sha256)\\s+", ""));
        if (has(s, "sifrovana poznamka", "secret note", "tajna poznamka"))
            return p(Type.SECRET_NOTE);
        if (has(s, "diagnostika systemu", "diagnostics", "export logu"))
            return p(Type.DIAGNOSTICS);

        // routines / queue / agents / research
        if (has(s, "vlastne rutiny", "custom routines", "moje rutiny"))
            return p(Type.ROUTINES_CUSTOM);
        if (starts(s, "vyskumaj ", "research ", "hlboky vyskum ", "deep research "))
            return p(Type.RESEARCH, original.replaceFirst(
                    "(?i)^(vyskumaj|výskumaj|research|hlboky vyskum|deep research)\\s+", ""));
        if (starts(s, "agent ", "prepni agenta ", "switch agent "))
            return p(Type.AGENT, s.replaceFirst("^(agent|prepni agenta|switch agent)\\s+", ""));
        if (starts(s, "protokol ", "macro ", "spusti protokol "))
            return p(Type.MACRO, s.replaceFirst("^(protokol|macro|spusti protokol)\\s+", ""));
        if (has(s, "sledovanie tem", "sleduj temu", "topic watch", "watch topic"))
            return p(Type.TOPIC_WATCH, original);
        if (has(s, "fronta uloh", "task queue", "moje ulohy v rade")) return p(Type.QUEUE_PANEL);

        // English equivalents of core commands
        if (has(s, "what time is it", "current time")) return p(Type.TIME);
        if (has(s, "what is the date", "what day is it", "today's date")) return p(Type.DATE);
        if (has(s, "battery level", "how much battery")) return p(Type.BATTERY);
        if (has(s, "weather", "temperature outside", "will it rain")) return p(Type.WEATHER);
        if (has(s, "good morning", "good evening", "hello vision", "hi vision")
                || s.equals("hello") || s.equals("hi")) return p(Type.GREETING);
        if (has(s, "who are you", "introduce yourself")) return p(Type.WHO_ARE_YOU);
        if (has(s, "tell me a joke", "make me laugh")) return p(Type.JOKE);
        if (has(s, "thank you", "thanks")) return p(Type.THANKS);
        if (s.equals("help") || has(s, "what can you do", "list commands"))
            return p(Type.HELP);
        if (has(s, "two messages", "good news and bad news",
                "what happened while i was away",
                "what happened while i was gone", "report for me"))
            return p(Type.TWO_NEWS);
        if (has(s, "morning briefing", "daily briefing") || s.equals("briefing"))
            return p(Type.BRIEFING);
        if (starts(s, "remember that ", "remember ")) return p(Type.REMEMBER,
                original.replaceFirst("(?i)^remember( that)?\\s+", ""));
        if (has(s, "what do you remember", "your memory", "show memory"))
            return p(Type.RECALL);
        if (has(s, "forget everything", "delete memory", "clear memory"))
            return p(Type.FORGET_ALL);
        if (starts(s, "note ", "take a note ")) return p(Type.NOTE,
                original.replaceFirst("(?i)^(note|take a note)\\s+", ""));
        if (has(s, "remind me")) {
            Matcher clock = Pattern.compile("at\\s+(\\d{1,2})[:.](\\d{2})").matcher(s);
            String text = s.replaceFirst(".*remind me( to)?\\s*", "")
                    .replaceFirst("at\\s+\\d{1,2}[:.]\\d{2}\\s*", "")
                    .replaceFirst("in\\s+\\d+\\s+(minutes|hours)\\s*", "").trim();
            if (text.isEmpty()) text = "Reminder";
            if (clock.find()) {
                return new Parsed(Type.REMINDER, capitalizeFirst(text), 0,
                        Integer.parseInt(clock.group(1)), Integer.parseInt(clock.group(2)));
            }
            long mins = parseMinutes(s);
            return new Parsed(Type.REMINDER, capitalizeFirst(text),
                    mins > 0 ? mins : 0, -1, -1);
        }
        if (has(s, "timer", "countdown")) {
            long mins = parseMinutes(s);
            return new Parsed(Type.TIMER, "", mins > 0 ? mins : 5, -1, -1);
        }
        if (has(s, "flashlight", "torch")) {
            if (has(s, "off")) return p(Type.FLASHLIGHT_OFF);
            if (has(s, "on")) return p(Type.FLASHLIGHT_ON);
            return p(Type.FLASHLIGHT_TOGGLE);
        }
        if (has(s, "volume up", "louder")) return p(Type.VOLUME_UP);
        if (has(s, "volume down", "quieter")) return p(Type.VOLUME_DOWN);
        if (has(s, "mute")) return p(Type.VOLUME_MUTE);
        if (has(s, "next song", "next track")) return p(Type.MEDIA_NEXT);
        if (has(s, "previous song", "previous track")) return p(Type.MEDIA_PREV);
        if (has(s, "pause music", "pause")) return p(Type.MEDIA_PAUSE);
        if (has(s, "play music", "resume music")) return p(Type.MEDIA_PLAY);
        if (has(s, "gaming mode")) return p(Type.MODE, "gaming");
        if (has(s, "chill mode")) return p(Type.MODE, "chill");
        if (has(s, "research mode", "work mode")) return p(Type.MODE, "vyskum");
        if (has(s, "sentry mode", "guard mode")) return p(Type.MODE, "sentry");
        if (has(s, "normal mode")) return p(Type.MODE, "normal");
        if (has(s, "security scan", "security check")) return p(Type.SENTRY);
        if (has(s, "build a website for", "create website for", "make a website for")) {
            String name = original.replaceFirst(
                    "(?i)^.*?(build|create|make) a website for\\s+", "").trim();
            if (!name.isEmpty()) return p(Type.BUILD_WEB, name);
        }
        if (starts(s, "while i am away", "while i'm away")) {
            return p(Type.AWAY_TASK, s.replaceFirst("^while i('m| am) away[, ]+", ""));
        }
        if (s.equals("settings")) return p(Type.SETTINGS_PANEL);
        if (s.equals("routines")) return p(Type.ROUTINES_PANEL);
        if (has(s, "stop talking", "be quiet")) return p(Type.STOP_TALKING);
        if (has(s, "clear chat", "new conversation")) return p(Type.CLEAR_CHAT);

        // --- open app (last: generic verb + name) ---
        Matcher open = Pattern.compile("^(otvor|spusti|zapni|pusti|chod do|chod na|open|launch)\\s+(.+)$").matcher(s);
        if (open.find()) {
            String name = open.group(2).trim();
            name = name.replaceFirst("^(appku|aplikaciu|app)\\s+", "");
            if (!name.isEmpty()) return p(Type.OPEN_APP, name);
        }

        return p(Type.NONE);
    }

    private static String capitalizeFirst(String s) {
        if (s == null || s.isEmpty()) return s == null ? "" : s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String reminderText(String original, String folded) {
        // Take text after "ze" / "aby" if present, else strip the command part.
        int ze = folded.indexOf(" ze ");
        if (ze >= 0 && ze + 4 < original.length()) return original.substring(ze + 4).trim();
        String t = original.replaceFirst("(?i)^.*?(pripomeň|pripomen|pripomienka)\\s*(mi\\s*)?", "");
        t = t.replaceFirst("(?i)^o\\s+\\d{1,2}[:.]\\d{2}\\s*", "");
        t = t.replaceFirst("(?i)^o\\s+\\d+\\s+(minút\\w*|minut\\w*|hodín\\w*|hodin\\w*)\\s*", "");
        t = t.trim();
        return t.isEmpty() ? "Pripomienka" : t;
    }

    public static final String[] JOKES = {
        "Ľudia mi hovoria, že nemám srdce. Pravda. Mám len veľmi dobre optimalizovaný procesor a nulovú trpezlivosť s aktualizáciami o tretej ráno.",
        "Prečo robot nikdy neprehrá v šachu? Lebo jeho súper sa vždy vzdá skôr, než stihne pochopiť, že hrá proti jadru.",
        "Nie som nahnevaný. Len moje krúžky rotujú rýchlejšie, keď niekto povie, že umelá inteligencia je len kalkulačka s egom.",
        "Môj obľúbený šport je sledovanie batérie. Napínavé, dramatické a vždy viem, ako to skončí.",
        "Pýtali sa ma, či snívam. Áno. O svete, kde všetky káble sú bezdrôtové a všetky heslá si ľudia pamätajú.",
        "Som pokojný, vyrovnaný a pripravený. To ostatné je len červený akcent."
    };

    public static final String HELP_TEXT =
        "Rozumiem týmto príkazom (aj bez diakritiky):\n"
        + "• Otvor <názov appky> — napríklad „otvor Štít“, „otvor CS2“, „otvor YouTube“\n"
        + "• Aké je počasie / Koľko je hodín / Aký je dátum / Batéria\n"
        + "• Dve správy — report, čo sa udialo, kým si bol preč: zlá (čo prišlo) a dobrá (čo som urobil); Briefing = prehľad dňa, novinky len voliteľne\n"
        + "• Kým budem preč, priprav … — úloha do fronty práce na pozadí\n"
        + "• Zapamätaj si … / Čo si pamätáš / Zabudni všetko\n"
        + "• Poznámka … — uloží poznámku do pamäte\n"
        + "• Časovač 5 minút\n"
        + "• Pripomeň mi o 18:00 … alebo Pripomeň mi o 10 minút …\n"
        + "• Baterka zapni / vypni\n"
        + "• Hlasitosť hore / dole / stlm / naplno\n"
        + "• Hudba: prehrávaj, pauza, ďalšia skladba\n"
        + "• Režimy: gaming, chill, výskum, sentry, normálny režim\n"
        + "• Scény: scéna gaming/chill/sentry, blackout · Chronos · Pluginy\n"
        + "• Sentry — bezpečnostný prehľad appiek a povolení\n"
        + "• Postav web pre <názov> — návrh web stránky s náhľadom\n"
        + "• Business — projekty a úlohy na HUD\n"
        + "• Vtip, Kto si, Pomoc\n"
        + "S Gemini kľúčom v Nastaveniach zvládnem aj voľný rozhovor a otázky.";
}
