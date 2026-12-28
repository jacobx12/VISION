package sk.vision.assistant;

import java.util.HashMap;
import java.util.Map;

/** Full EN localization (v2.9). UI language is independent from the
 *  conversation language: store key "ui_language" (auto/sk/en); auto
 *  follows the conversation language. Static UI labels rendered
 *  through MainActivity.text/button/card/input are translated via
 *  this dictionary; screens that already branch on en get the UI
 *  language through Ext.en(). Replies keep the conversation
 *  language. Coverage is unit-tested (TestI18n). */
public final class I18n {
    private I18n() {}

    public static String uiLang(Store store, String conversationLang) {
        String pref = store.get("ui_language", "auto");
        if ("sk".equals(pref) || "en".equals(pref)) return pref;
        return "en".equals(conversationLang) ? "en" : "sk";
    }

    private static final Map<String, String> EN = new HashMap<>();
    private static void p(String sk, String en) { EN.put(sk, en); }

    static {
        // navigation / HUD
        p("SYSTÉM", "SYSTEM"); p("Čas", "Time"); p("Batéria", "Battery");
        p("Sieť", "Network"); p("Úložisko", "Storage");
        p("Pamäť RAM", "RAM memory"); p("Režim", "Mode");
        p("AI mozog", "AI brain"); p("REŽIMY MATRIX", "MATRIX MODES");
        p("NAJBLIŽŠIE PRIPOMIENKY", "UPCOMING REMINDERS");
        p("Zatiaľ ticho. Skús „pomoc“ alebo stlač mikrofón.",
          "Quiet so far. Try “help” or press the microphone.");
        p("Vrátiť", "Undo"); p("Zrušiť", "Cancel"); p("Uložiť", "Save");
        p("Zavrieť", "Close"); p("Kopírovať", "Copy");
        p("Skopírované.", "Copied."); p("Normál", "Normal");
        p("Moduly", "Modules"); p("Dve správy", "Two messages");
        p("Prepojenia", "Connections"); p("Proaktivita", "Proactive");
        p("Oči", "Eyes"); p("Stop hlas", "Stop voice");
        p("🎙  Hovoriť", "🎙  Talk");
        p("Načítavam počasie…", "Loading weather…");
        p("POČASIE · ", "WEATHER · ");
        // memory
        p("CEREBRO PAMÄŤ", "CEREBRO MEMORY");
        p("Nový fakt alebo poznámka…", "New fact or note…");
        p("Uložiť do pamäte", "Save to memory");
        p("Najprv niečo napíš.", "Write something first.");
        p("Vymazať všetko", "Delete all"); p("Vymazať", "Delete");
        p("CEREBRO GRAF VZŤAHOV", "CEREBRO RELATIONSHIP GRAPH");
        p("Automatické fakty len z výslovných tvrdení",
          "Automatic facts only from explicit statements");
        p("Hľadať v pamäti (sémanticky)…", "Search memory (semantic)…");
        p("Záznam vymazaný.", "Record deleted.");
        p("Uložené do pamäte.", "Saved to memory.");
        // routines
        p("RANNÝ BRIEFING", "MORNING BRIEFING");
        p("Zapnutý", "Enabled"); p("Minúta", "Minute");
        p("Uložiť rutinu", "Save routine");
        p("TICHÉ HODINY", "QUIET HOURS");
        p("Uložiť tiché hodiny", "Save quiet hours");
        p("Tiché hodiny uložené.", "Quiet hours saved.");
        p("PRIPOMIENKY A ČASOVAČE", "REMINDERS AND TIMERS");
        p("FRONTA PRÁCE · KÝM SOM PREČ", "WORK QUEUE · WHILE I'M AWAY");
        p("Pripomienka zrušená.", "Reminder cancelled.");
        // sentry
        p("SENTRY · BEZPEČNOSTNÝ PREHĽAD", "SENTRY · SECURITY OVERVIEW");
        p("Skenujem nainštalované appky a povolenia…",
          "Scanning installed apps and permissions…");
        p("Zámok obrazovky", "Screen lock");
        p("Balíkov spolu", "Packages total");
        p("Otvoriť appku", "Open app");
        p("Appka sa nedá otvoriť.", "The app cannot be opened.");
        p("Nastavenia sa nepodarilo otvoriť.", "Could not open settings.");
        p("Presné alarmy", "Exact alarms");
        // settings
        p("ASISTENT", "ASSISTANT");
        p("Meno asistenta", "Assistant name");
        p("Ako ťa mám oslovovať", "What should I call you");
        p("Mesto počasia", "Weather city");
        p("Uložené. Reštartuj appku pre nové meno v hlavičke.",
          "Saved. Restart the app for the new header name.");
        p("Zdvorilé oslovenie (vykanie)", "Formal address");
        p("TÉMA HUD", "HUD THEME");
        p("🔵 VISION modrá", "🔵 VISION blue");
        p("🔴 VISION červená", "🔴 VISION red");
        p("HLAS", "VOICE");
        p("Čítať odpovede nahlas", "Read answers aloud");
        p("Hlasový profil:", "Voice profile:");
        p("Normálny", "Normal"); p("Šepot", "Whisper");
        p("Výška hlasu", "Voice pitch"); p("Rýchlosť hlasu", "Voice rate");
        p("▶ Vyskúšať hlas", "▶ Try the voice");
        p("Nastavenia hlasu v telefóne", "Phone voice settings");
        p("Test mikrofónu", "Microphone test");
        p("Chýba slovenský hlas — pozri Nastavenia → Hlas.",
          "Slovak voice missing — see Settings → Voice.");
        p("Najprv povoľ mikrofón, potom skús znova.",
          "Allow the microphone first, then retry.");
        p("AI MOZOG (GEMINI, VOLITEĽNÉ)", "AI BRAIN (GEMINI, OPTIONAL)");
        p("Názov modelu", "Model name");
        p("Uložiť kľúč a model", "Save key and model");
        p("Kľúč uložený šifrovane.", "Key saved encrypted.");
        p("Kľúč sa nepodarilo uložiť.", "Could not save the key.");
        p("Model uložený.", "Model saved.");
        p("Nájsť funkčný model", "Find a working model");
        p("Odstrániť kľúč", "Remove key");
        p("API kľúč providera (prázdne = ponechať)",
          "Provider API key (empty = keep)");
        p("Uložiť providera", "Save provider");
        p("Provider uložený.", "Provider saved.");
        p("Uložiť budget", "Save budget");
        p("Budget uložený.", "Budget saved.");
        p("Mikrofón + notifikácie", "Microphone + notifications");
        p("Batéria bez obmedzení", "Unrestricted battery");
        p("ZÁLOHA PAMÄTE A NASTAVENÍ", "MEMORY AND SETTINGS BACKUP");
        p("Export neobsahuje žiadne kľúče ani tokeny prepojení.",
          "Export contains no keys or connection tokens.");
        p("Exportovať JSON", "Export JSON");
        p("Importovať JSON", "Import JSON");
        p("Import sa nepodarilo spustiť.", "Could not start import.");
        p("Export sa nepodarilo spustiť.", "Could not start export.");
        p("Aktualizácia z APK súboru", "Update from APK file");
        p("Výber APK sa nepodarilo spustiť.", "Could not start APK picker.");
        p("LOG VÝSLEDKOV", "RESULT LOG");
        p("Kopírovať log", "Copy log");
        p("Log skopírovaný.", "Log copied.");
        p("Kontinuálny rozhovor (po odpovedi počúvať ďalej)",
          "Continuous conversation (keep listening after reply)");
        p("Hlasový výstup ešte nie je pripravený.",
          "Voice output is not ready yet.");
        p("Najprv ulož API kľúč.", "Save the API key first.");
        p("Prečítaný súbor", "File read aloud");
        p("Súbor sa nepodarilo prečítať.", "Could not read the file.");
        p("Záloha importovaná.", "Backup imported.");
        p("Súbor nie je platná VISION záloha.",
          "The file is not a valid VISION backup.");
        // business / extras
        p("DVE SPRÁVY", "TWO MESSAGES");
        p("Zbieram reálne dáta z telefónu…", "Collecting real phone data…");
        p("AKTIVITA JADRA A ŠTATISTIKY", "CORE ACTIVITY AND STATISTICS");
        p("Cieľ alebo príjem (napr. 5000 € / mesiac)",
          "Goal or income (e.g. 5000 € / month)");
        p("Nový projekt alebo úloha…", "New project or task…");
        p("Pridať projekt", "Add project");
        p("Napíš názov projektu/webu do poľa vyššie.",
          "Write the project/website name in the field above.");
        p("Termín/priorita", "Deadline/priority");
        p("Termín (napr. 31.12.2026)", "Deadline (e.g. 31.12.2026)");
        p("PRÁCA KÝM SOM PREČ", "WORK WHILE I'M AWAY");
        p("Napr. priprav návrh webu pre Kaviareň Luna",
          "E.g. prepare a website draft for Café Luna");
        p("Zadať VISION", "Assign to VISION");
        p("Napíš úlohu.", "Write the task.");
        p("NÁVRH ODPOVEDE MOJÍM TÓNOM", "REPLY DRAFT IN MY TONE");
        p("Text správy, na ktorú treba odpovedať…",
          "Message text to reply to…");
        p("Kopírovať návrh", "Copy draft");
        p("Najprv vytvor návrh.", "Create a draft first.");
        p("Návrh skopírovaný.", "Draft copied.");
        p("Najprv vlož text správy.", "Paste the message text first.");
        p("Pripravujem AI návrh…", "Preparing AI draft…");
        p("Zdieľať HTML", "Share HTML");
        p("Zdieľanie sa nepodarilo.", "Sharing failed.");
        p("Exportovať .html", "Export .html");
        p("Späť na HUD", "Back to HUD");
        p("Výber súboru sa nepodarilo spustiť.",
          "Could not start the file picker.");
        // connectors / modules titles
        p("Telefón", "Phone"); p("Web služby", "Web services");
        p("Gemini mozog", "Gemini brain");
        p("OpenAI-compatible mozog", "OpenAI-compatible brain");
        p("Offline mozog", "Offline brain");
        p("Notifikácie", "Notifications");
        p("Ovládanie appiek", "App control");
        p("Wake word na pozadí", "Background wake word");
        p("Centrum prepojení", "Connections centre");
        p("Tvár a HUD", "Face and HUD");
        p("Cerebro pamäť", "Cerebro memory");
        p("Sentry a skenery", "Sentry and scanners");
        p("Rutiny a briefing", "Routines and briefing");
        p("Sieť a internet", "Network and internet");
        p("Súbory", "Files"); p("Médiá a telefón", "Media and phone");
        p("Kalendár", "Calendar"); p("Fronta úloh", "Task queue");
        p("Systém", "System"); p("Nástroje", "Tools");
        p("Mikrofón", "Microphone");
        // common actions / states
        p("Stiahnuť model", "Download model");
        p("Zmazať model", "Delete model");
        p("Sťahujem…", "Downloading…");
        p("Pozastaviť", "Pause"); p("Pokračovať", "Resume");
        p("Skontrolovať teraz", "Check now");
        p("Prečítať nahlas", "Read aloud");
        p("Zhrnúť", "Summarize");
        p("Nízka", "Low"); p("Stredná", "Medium"); p("Vysoká", "High");
        p("Krátka", "Short"); p("Formálna", "Formal");
        p("Priateľská", "Friendly"); p("Cenová", "Price");
        p("Termínová", "Deadline"); p("Odmietavá", "Declining");
        p("Názov", "Name"); p("Portfólio", "Portfolio");
        p("Reštaurácia", "Restaurant");
        p("Späť", "Back"); p("Nedávne appky", "Recent apps");
        p("○ Vypnuté", "○ Off"); p("● Zapnuté", "● On");
        p("Povolené appky", "Allowed apps");
        p("Prečítať obrazovku", "Read screen");
        p("Návod na Client ID", "Client ID guide");
        p("Systémové nastavenie", "System setting");
        p("Uložiť a prihlásiť", "Save and sign in");
        p("Najprv vlož Client ID.", "Enter the Client ID first.");
        p("Prehliadač sa nepodarilo otvoriť.", "Could not open the browser.");
        p("Google pripojený", "Google connected");
        p("Spotify pripojený.", "Spotify connected.");
        p("Uloženie zlyhalo.", "Saving failed.");
        p("Preložiť text", "Translate text");
        p("Nesprávny PIN.", "Wrong PIN.");
        p("Sťahovanie už beží.", "A download is already running.");
        p("Povoľ mikrofón a skús znova.",
          "Allow the microphone and retry.");
        p("Obrazovku teraz neviem prečítať.",
          "I cannot read the screen right now.");
        p("Log skopírovaný", "Log copied");
        p("hotové", "done"); p("neoverené", "unverified");
        p("zlyhalo", "failed"); p("čaká", "waiting");
        // 2.9 screens
        p("Prepis nahrávok", "Recording transcription");
        p("PC párovanie", "PC pairing");
        p("Jazyk rozhrania", "Interface language");
    }

    /** Translate a static UI label; unknown strings pass through. */
    public static String tr(String uiLang, String s) {
        if (s == null || !"en".equals(uiLang)) return s;
        String v = EN.get(s);
        if (v != null) return v;
        // dynamic prefixes
        if (s.startsWith("POČASIE · ")) return "WEATHER · " + s.substring(10);
        if (s.startsWith("NOVÉ APPKY ZA 7 DNÍ ("))
            return "NEW APPS IN 7 DAYS (" + s.substring(20);
        if (s.startsWith("NÁVRH WEBU · "))
            return "WEBSITE DRAFT · " + s.substring(13);
        if (s.startsWith("Aktívne projekty/úlohy: "))
            return "Active projects/tasks: " + s.substring(24);
        if (s.startsWith("Inštalované: ")) return "Installed: " + s.substring(13);
        if (s.startsWith("Hlas SK: ")) return "Voice SK: " + s.substring(9);
        return s;
    }

    public static int dictionarySize() { return EN.size(); }
    public static boolean has(String sk) { return EN.containsKey(sk); }
}
