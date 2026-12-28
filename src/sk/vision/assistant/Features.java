package sk.vision.assistant;

/** Single source of truth for the v2.0 improvement list (shown in the
 *  app under Settings and mirrored in README.md). Every item is a real,
 *  usable function — no cosmetic filler. */
public final class Features {
    private Features() {}

    public static final Object[][] CATEGORIES = {
        {"Tvár a HUD", new String[]{
            "Reálna procedurálna tvár s 3D efektom (vlastná geometria bodov, čiar a plôch: hlava, oči, obočie, nos, ústa)",
            "Lip-sync úst podľa hovoreného textu a samohlások",
            "Žmurkanie, jemné dýchanie a prirodzený pohyb hlavy",
            "Pohľad očí sleduje dotyk na obrazovke",
            "Výrazy tváre podľa stavu: počúva, premýšľa, hovorí, Sentry alarm, Gaming, Chill, spánok, chyba",
            "Prepínač stredu HUD: Tvár / Arc Core / Reactor",
            "Appearance panel: pozadie grid, hex, hviezdy alebo čisté",
            "Appearance panel: pohyb plný/pokojný/žiadny, glow a scanlines",
            "HUD panely grafov a business karty sa dajú zapínať a vypínať v nastavení vzhľadu",
            "Dock rýchlych akcií na HUD (Dve správy, moduly, nástroje, stop hlasu)",
            "Jeden popup naraz — nové potvrdenie zatvorí predchádzajúce",
            "Štartovacia animácia tváre a jadra pri otvorení appky",
            "Always-on režim obrazovky (obrazovka nezhasne, kým je appka otvorená)",
            "Nočný režim HUD (tlmené farby a jas len v appke)",
            "Widget na plochu telefónu (čas, batéria, pripomienky, ťuknutie = hlas)",
            "Živá stavová notifikácia (režim, batéria, najbližšia pripomienka)",
        }},
        {"Hlas a konverzácia", new String[]{
            "Push-to-talk: podržanie mikrofónu spustí počúvanie",
            "Wake fráza v appke: „VISION“ pred príkazom aj samostatne spustí počúvanie",
            "Echo guard: nepočúva vlastný hlas a ignoruje ozvenu svojich odpovedí",
            "Instant acknowledgment: okamžité krátke potvrdenie pri dlhších úlohách",
            "Prerušenie hovorenia ťuknutím na tvár alebo príkazom „stop“",
            "Opakovanie poslednej odpovede príkazom „zopakuj“",
            "Výber konkrétneho TTS hlasu zo zoznamu hlasov v telefóne",
            "Test mikrofónu so živým meračom hlasitosti",
            "Diktovanie dlhej poznámky hlasom s uložením do pamäte",
            "Offline preklad základných fráz SK ↔ EN",
            "Čítanie obsahu schránky nahlas",
            "Čítanie textového súboru nahlas (výber cez systémový výber súborov)",
            "Sumarizácia konverzácie do krátkeho zhrnutia",
            "AI mozog dostáva kontext posledných správ konverzácie",
            "Hlasové prepínanie tváre, jadra a vzhľadu („ukáž tvár“, „nočný režim“)",
            "Šepotací hlasový profil (tichý výstup) pre večer",
            "Dvojjazyčná konverzácia SK + EN: prepínač Slovenčina / English / Auto a automatická detekcia jazyka vstupu",
            "Odpoveď v jazyku, ktorým hovoríš, vrátane prepnutia uprostred konverzácie („speak English“ / „hovor po slovensky“)",
            "Anglické offline príkazy (open app, weather, timer, reminder, remember, briefing, modes, flashlight…)",
            "Dve správy aj po anglicky („Which would you like to hear first?“)",
            "Samostatný TTS hlas pre slovenčinu aj angličtinu s výberom zo zoznamu a testovacou vetou v oboch jazykoch",
            "Rozpoznávanie reči sk-SK aj en-US podľa zvoleného alebo detekovaného jazyka",
            "Preklad SK ↔ EN hlasom aj textom (offline slovník fráz, s AI kľúčom plný preklad)",
        }},
        {"Príkazy a nástroje", new String[]{
            "Kalkulačka hlasom aj textom (základné operácie, zátvorky, mocniny)",
            "Percentá a zľavy („koľko je 20 % z 150“, „cena po zľave 30 %“)",
            "Prevod jednotiek (km/míle, kg/libry, °C/°F, litre/galóny, MB/GB a ďalšie)",
            "Prevod mien podľa aktuálneho kurzu (EUR, USD, CZK, PLN, GBP, HUF)",
            "Dátumové výpočty („koľko dní do Vianoc“, „aký deň bude o 30 dní“)",
            "Hodinová predpoveď počasia na najbližšie hodiny",
            "Predpoveď počasia na 7 dní",
            "Slovenské správy z RSS (nadpisy s odkazmi)",
            "Ceny kryptomien (BTC, ETH, SOL a ďalšie) v eurách",
            "Kurz eura voči hlavným menám",
            "Cena CS2 itemu zo Steam Marketu podľa názvu",
            "Generátor silného hesla s voliteľnou dĺžkou",
            "Generátor PIN a náhodného čísla v rozsahu",
            "Stopky so štartom, kolom a zastavením",
            "Budík cez systémovú appku hodín",
            "Jas obrazovky v appke a skratka do systémového nastavenia jasu",
            "Hlasitosť osobitne pre médiá, zvonenie, budík a notifikácie",
            "Otvorenie nastavení Wi-Fi, Bluetooth, mobilných dát a režimu lietadlo",
            "Baterka SOS režim (bliká morzeovku SOS)",
            "Kompas podľa senzorov telefónu",
            "Krokomer, ak ho telefón podporuje",
            "Vyhľadanie kontaktu podľa mena (s povolením)",
            "Návrh hovoru na kontakt — vždy len s potvrdením, nikdy sám",
            "Návrh SMS správy — otvorí editor, odoslanie je na tebe",
            "Navigácia a mapy: „naviguj do …“, „kde je …“",
            "Pridanie udalosti do kalendára cez systémový editor",
            "Kontrola bezpečnosti URL (heuristika s označením odhad, nikdy falošný verdikt)",
            "Ping, DNS lookup a informácie o IP adrese",
            "Test rýchlosti sťahovania siete",
            "Screenshot návod a rýchle zdieľanie poslednej odpovede",
        }},
        {"Pamäť, business a web", new String[]{
            "Cerebro graf vzťahov medzi záznamami pamäte (vizuálny)",
            "Sémantické hľadanie v pamäti (lokálne TF-IDF, nájde aj bez presného slova)",
            "Automatické fakty len z výslovných tvrdení („volám sa…“, „bývam v…“, „pracujem ako…“)",
            "Panel pamäte s dátumami, druhmi záznamov a sémantickým hľadaním",
            "Export a import všetkého (pamäť, projekty, rutiny, moduly, vzhľad) bez API kľúčov",
            "Projekty s termínmi (deadline ku každému projektu)",
            "Projekty s prioritami (nízka až kritická)",
            "Návrh faktúry alebo cenovej ponuky ako text na skopírovanie",
            "Cenová kalkulácia s DPH, zľavou a maržou",
            "Sledovanie ceny na URL (cieľová cena, kontrola, upozornenie)",
            "Tvorca webu: šablóny biznis, portfólio, reštaurácia a e-shop návrh",
            "SEO titulky a popisy pre web zo zadaného názvu a činnosti",
            "Návrhy príspevkov na sociálne siete (viac variantov)",
            "Návrhy odpovedí klientom vo viacerých tónoch (formálna, priateľská, cenová, termínová)",
            "Meeting scribe: nahrávanie zvuku a poznámky s časovými značkami",
            "Extraktívne zhrnutie poznámok a dlhých textov offline",
        }},
        {"Sentry a systém", new String[]{
            "Skenovanie zariadení v lokálnej Wi-Fi sieti (LAN)",
            "Bluetooth LE skener okolia (zariadenia a sila signálu)",
            "Wi-Fi analyzér (okolité siete, kanály, sila signálu)",
            "Audit povolení appiek s vysvetlením, čo povolenie znamená",
            "Upozornenie na novonainštalované appky od poslednej kontroly",
            "Sledovanie zmien povolení appiek medzi kontrolami",
            "Kontrola zámku obrazovky v Sentry a telemetrii",
            "Analýza úložiska: čo zaberá miesto v dátach appky",
            "Zoznam najväčších súborov v úložisku appky",
            "Vyčistenie cache vlastnej appky",
            "Zdravie a teplota batérie, napätie a stav nabíjania",
            "Telemetria: CPU záťaž, RAM, teplota a uptime",
            "Najpoužívanejšie appky podľa štatistiky používania (s povolením)",
            "Clipboard intelligence: preložiť, zhrnúť, vysvetliť alebo opraviť text zo schránky",
            "Súborový prehliadač úložiska appky a čítačka txt/md/json/csv/log",
            "SHA-256 hash súboru alebo textu",
            "Šifrovaná poznámka chránená PINom (AES-GCM)",
        }},
        {"Rutiny, fronta a agenti", new String[]{
            "Vlastné rutiny: týždenné, mesačné a každých N minút",
            "Večerný briefing popri rannom",
            "Background úlohy s checkpointmi a pokračovaním po reštarte appky",
            "Agenti ako profily (Výskumník, Biznis, Sentry, Kód) s vlastnými nástrojmi a štýlom",
            "Deep research lite: vyhľadanie a čítanie zdrojov, správa s citáciami URL",
            "Sledovanie tém: denná kontrola správ k zvolenej téme",
            "Check-in po 6 hodinách ticha (jemná notifikácia, dá sa vypnúť)",
            "Dve správy 2.0 s históriou predchádzajúcich briefingov",
            "Undo stack na viac krokov (vrátenie viacerých akcií po sebe)",
            "Macro protokoly: vlastné reťaze príkazov pod jedným názvom",
            "Zrušenie čakajúcej úlohy z fronty práce",
            "Kopírovanie a zdieľanie odpovedí, logu a návrhov jedným ťuknutím",
        }},
        {"AI mozog, moduly a nastavenia", new String[]{
            "Register modulov: každý modul má kartu, stav, popis, povolenia a zap/vyp prepínač",
            "Vypnutý modul sa neponúka v príkazoch, HUD ani pomoci",
            "Pomoc generovaná z registra modulov a nástrojov",
            "Model ladder: pri chybe alebo kvóte skúsi záložné Gemini modely",
            "Výber AI providera: Gemini alebo vlastný OpenAI-compatible endpoint",
            "Tool budget: limit veľkosti kontextu pre AI podľa nastavenia",
            "Označenie cudzieho obsahu ako nedôveryhodných dát pre AI (untrusted boundary)",
            "Runtime self-knowledge: asistent vie, čo vie, čo nevie a čo je vypnuté",
            "Zámok appky PINom",
            "Potvrdenie citlivých akcií PINom",
            "Diagnostika systému a export logu do súboru",
            "Import aktualizácie APK s overením balíka a podpisu pred inštaláciou",
        }},
    };

    public static int total() {
        int n = 0;
        for (Object[] cat : CATEGORIES) n += ((String[]) cat[1]).length;
        return n;
    }

    public static String fullText() {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Object[] cat : CATEGORIES) {
            sb.append("\n").append(cat[0]).append("\n");
            String[] items = (String[]) cat[1];
            for (int i = 0; i < items.length; i++) {
                n++;
                sb.append(n).append(". ").append(items[i]).append("\n");
            }
        }
        return sb.toString().trim();
    }
}
