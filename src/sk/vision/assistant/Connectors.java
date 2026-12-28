package sk.vision.assistant;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Connector registry (v2.2 Centrum prepojení). Pure metadata + status
 *  logic; Android-specific checks (secrets present, services enabled)
 *  are passed in by the caller so this stays unit-testable.
 *  Tools of connected+enabled connectors join the AI tool catalogue;
 *  disconnected connectors are never offered. */
public final class Connectors {
    private Connectors() {}

    public static final class Conn {
        public final String key, title, icon, desc, needs;
        public final String[] tools;      // AI tool names
        public final String toolHelp;     // one line for the AI prompt
        Conn(String key, String title, String icon, String desc,
             String needs, String[] tools, String toolHelp) {
            this.key = key; this.title = title; this.icon = icon;
            this.desc = desc; this.needs = needs; this.tools = tools;
            this.toolHelp = toolHelp;
        }
    }

    public static final Conn[] ALL = {
        new Conn("phone", "Telefón", "📱",
            "Kalendár a kontakty z telefónu, hovor/SMS návrh, schránka, "
            + "zdieľanie do VISION, otváranie tvojich appiek.",
            "Povolenia kalendár/kontakty (voliteľné), bez kľúča",
            new String[]{"phone_calendar", "phone_calendar_add",
                "phone_contact", "phone_call", "phone_sms", "phone_clipboard"},
            "phone_calendar (today events), phone_calendar_add | title | "
            + "minutes from now, phone_contact | name, phone_call | name "
            + "(needs user confirmation), phone_sms | name | text (needs "
            + "confirmation), phone_clipboard"),
        new Conn("google", "Google (Gmail, Kalendár, Drive, Úlohy)", "🔵",
            "Maily čítanie/hľadanie/návrh/odoslanie s potvrdením, Google "
            + "kalendár, Drive súbory, Google Tasks.",
            "Vlastné OAuth Client ID (návod v appke), free účet stačí",
            new String[]{"gmail_list", "gmail_search", "gmail_read",
                "gmail_draft", "gmail_send", "gcalendar_list",
                "gcalendar_add", "drive_list", "drive_search", "drive_read",
                "drive_upload", "gtasks_list", "gtasks_add", "gtasks_done"},
            "gmail_list, gmail_search | words, gmail_read | words, "
            + "gmail_draft | to | subject | text, gmail_send | to | subject "
            + "| text (needs confirmation), gcalendar_list, gcalendar_add "
            + "| title | minutes from now, drive_list, drive_search | words, "
            + "drive_read | name, drive_upload | name | text (needs "
            + "confirmation), gtasks_list, gtasks_add | title, "
            + "gtasks_done | title"),
        new Conn("youtube", "YouTube", "▶",
            "Vyhľadávanie videí a kanálov, detail a otvorenie.",
            "YouTube Data API kľúč v appke",
            new String[]{"youtube_search"},
            "youtube_search | words"),
        new Conn("github", "GitHub", "🐙",
            "Moje repozitáre, issues, posledné commity, sledovanie zmien "
            + "v Dvoch správach.",
            "Osobný GitHub token v appke",
            new String[]{"github_repos", "github_issues", "github_commits",
                "github_watch"},
            "github_repos, github_issues, github_commits | owner/repo, "
            + "github_watch | owner/repo"),
        new Conn("homeassistant", "Home Assistant", "🏠",
            "Entity a stavy doma, zap/vyp svetiel a spínačov s potvrdením.",
            "URL + long-lived token v appke",
            new String[]{"ha_entities", "ha_switch"},
            "ha_entities, ha_switch | entity_id | on/off (needs confirmation)"),
        new Conn("telegram", "Telegram bot", "✈",
            "Odoslanie správy sebe cez vlastného bota, s potvrdením.",
            "Bot token + chat ID v appke",
            new String[]{"telegram_send"},
            "telegram_send | text (needs confirmation)"),
        new Conn("spotify", "Spotify", "🎵",
            "Aktuálne hrané, play/pauza/next cez Web API.",
            "Vlastné Client ID (návod v appke); ovládanie môže "
            + "vyžadovať Premium",
            new String[]{"spotify_now", "spotify_control"},
            "spotify_now, spotify_control | play/pause/next/previous"),
        new Conn("web", "Web služby", "🌐",
            "Počasie, slovenské správy, krypto, CS2 ceny, Wikipedia.",
            "Bez kľúča, len internet",
            new String[]{"wikipedia"},
            "wikipedia | words"),
        new Conn("gemini", "Google (Gemini) mozog", "🤖",
            "Voľný rozhovor a AI volanie nástrojov cez Gemini.",
            "Gemini API kľúč v appke (free stačí)",
            new String[]{}, ""),
        new Conn("openai", "OpenAI mozog", "🧩",
            "Platený OpenAI, až posledná záloha po free a lokálnych modeloch.",
            "OpenAI API kľúč z platform.openai.com, len v appke",
            new String[]{}, ""),
        new Conn("nvidia", "Nvidia NIM mozog", "🟢",
            "Voľný rozhovor cez Nvidia NIM modely (OpenAI-kompatibilné).",
            "Nvidia API kľúč z build.nvidia.com, len v appke",
            new String[]{}, ""),
        new Conn("openrouter", "OpenRouter mozog", "🔀",
            "Free modely cez OpenRouter, striedajú sa pri busy/chybe.",
            "OpenRouter API kľúč z openrouter.ai, len v appke",
            new String[]{}, ""),
        new Conn("claude", "Claude mozog", "🟠",
            "Platený Claude, až posledná záloha po free a lokálnych modeloch.",
            "Claude API kľúč z console.anthropic.com, len v appke",
            new String[]{}, ""),
        new Conn("custom", "Another AI mozog", "🧩",
            "Ľubovoľná služba s OpenAI-style adresou, len keď ju zapneš.",
            "Adresa služby + API kľúč v appke",
            new String[]{}, ""),
        new Conn("offline", "Offline mozog", "🧠",
            "Stiahnutý LLM model priamo v telefóne, bez siete a kľúča.",
            "Stiahnutie modelu cez Wi-Fi",
            new String[]{}, ""),
        new Conn("notifications", "Notifikácie", "🔔",
            "Čítanie notifikácií a zhrnutie v Dvoch správach. Zapína sa "
            + "len v systémových nastaveniach.",
            "Prístup k notifikáciám v nastaveniach telefónu",
            new String[]{"notifications_list"},
            "notifications_list"),
        new Conn("appcontrol", "Ovládanie appiek", "🖐",
            "VISION ovláda iné appky pred tvojimi očami: číta obrazovku, "
            + "kliká, píše, scrolluje, viackrokové úlohy podľa plánu. "
            + "Len povolené appky, banky/heslá vždy odmietnuté, "
            + "plávajúce STOP. Predvolene vypnuté.",
            "Accessibility služba v nastaveniach telefónu (tvoj súhlas)",
            new String[]{"screen_read", "screen_click", "screen_long_click",
                "screen_type", "screen_scroll", "screen_back", "screen_plan"},
            "screen_read (what is on screen), screen_click | visible text "
            + "(needs confirmation), screen_long_click | visible text "
            + "(needs confirmation), screen_type | text (needs confirmation), "
            + "screen_scroll | down/up (needs confirmation), screen_back "
            + "(needs confirmation), screen_plan | steps separated by ; "
            + "like open:YouTube; click:Search; type:query (needs confirmation; "
            + "only allowed apps, never bank/payment/password screens)"),
        new Conn("wakeword", "Wake word na pozadí", "👂",
            "Povieš „VISION“ aj so zamknutou "
            + "obrazovkou a asistent sa zobudí a počúva príkaz. "
            + "Offline v telefóne (sherpa-onnx), audio nikam "
            + "neodchádza, nič sa nenahráva.",
            "Stiahnutie modelu ~5 MB + povolenie mikrofónu",
            new String[]{"wake_status"},
            "wake_status (is background wake word listening)"),
        new Conn("eyes", "Oči", "👁",
            "VISION vidí obrazovku (strom + OCR screenshotu, číslované "
            + "prvky) aj kamerou: OCR textu, QR/čiarové kódy, označky "
            + "objektov, preklad menu. Všetko on-device (ML Kit), "
            + "fotky a screenshoty sa neukladajú ani neposielajú bez "
            + "tvojho pokynu. Bankové/heslové obrazovky vždy odmietne.",
            "Kamera v appke; Accessibility pre videnie obrazovky",
            new String[]{"screen_vision", "camera_ocr", "qr_scan",
                "image_analyze", "screen_click_number"},
            "screen_vision (see screen: tree + OCR + numbered elements), "
            + "screen_click_number | N (click numbered element, needs "
            + "confirmation), camera_ocr (open camera eyes to read text), "
            + "qr_scan (open camera eyes to scan a code), image_analyze "
            + "(analyse last/shared image: OCR, codes, labels)"),
        new Conn("transcribe", "Prepis nahrávok", "🎙",
            "Offline prepis nahrávok a stretnutí (Whisper tiny/base "
            + "na stiahnutie, sherpa-onnx). Angličtina dobrá, "
            + "slovenčina experimentálna — base model je pre SK "
            + "lepší. Zvuk nikdy neopustí telefón.",
            "Stiahnutie modelu ~103 MB (tiny) alebo ~161 MB (base)",
            new String[]{"transcribe_open"},
            "transcribe_open (open offline transcription screen)"),
        new Conn("pc", "PC párovanie", "💻",
            "Ovládanie počítača v lokálnej sieti cez sprievodného "
            + "agenta: otvoriť web/appku, hlasitosť, médiá, schránka "
            + "obojsmerne, notifikácia, screenshot a zámok len na "
            + "pokyn s potvrdením. Bez agenta na PC to nevie.",
            "PC agent (Python) v rovnakej Wi-Fi + párovací kód",
            new String[]{"pc_status", "pc_open_url", "pc_open_app",
                "pc_volume", "pc_media", "pc_clipboard_get",
                "pc_clipboard_set", "pc_notify", "pc_screenshot",
                "pc_lock", "pc_windows", "pc_window_focus",
                "pc_window_minimize", "pc_window_maximize",
                "pc_window_close"},
            "pc_status, pc_open_url | url, pc_open_app | name, "
            + "pc_volume | up/down/mute/0-100, pc_media | "
            + "play/pause/next/previous, pc_clipboard_get, "
            + "pc_clipboard_set | text, pc_notify | text, "
            + "pc_screenshot (needs confirmation), pc_lock (needs "
            + "confirmation), pc_windows (list PC windows), "
            + "pc_window_focus | title, pc_window_minimize | title, "
            + "pc_window_maximize | title, pc_window_close | title "
            + "(needs confirmation)"),
        // ---- 3.2 batch connectors ----
        new Conn("notion", "Notion", "📓",
            "Hľadanie v tvojom Notion workspace (stránky a databázy, "
            + "na ktoré má integrácia prístup). Len čítanie.",
            "Notion internal integration token v appke + zdieľanie "
            + "stránok s integráciou v Notion",
            new String[]{"notion_search"},
            "notion_search (pages/databases shared with the integration)"),
        new Conn("todoist", "Todoist", "✅",
            "Aktívne úlohy z Todoistu a pridanie novej úlohy "
            + "s potvrdením.",
            "Todoist API token v appke (Settings → Integrations)",
            new String[]{"todoist_tasks", "todoist_add"},
            "todoist_tasks, todoist_add | title (needs confirmation)"),
        new Conn("tv", "TV (lokálna sieť)", "📺",
            "Ovládanie TV v lokálnej sieti: tlačidlá diaľkového "
            + "(power, hlasitosť, smerové, OK, späť, home) cez "
            + "sieťové API televízora, vždy s potvrdením. Závisí od "
            + "značky/modelu — úprimne, nemusí ísť každá TV.",
            "IP/host TV v rovnakej Wi-Fi (tv_host v appke)",
            new String[]{"tv_key"},
            "tv_key | power/volume_up/volume_down/up/down/left/right/"
            + "ok/back/home (needs confirmation)"),
        new Conn("wol", "Wake-on-LAN", "⏰",
            "Zobudenie PC v lokálnej sieti magic packetom. PC musí "
            + "mať WoL zapnuté v BIOSe/sietovej karte a byť káblom "
            + "alebo podporovať WoWLAN.",
            "MAC adresa PC v appke (wol_mac), rovnaká sieť",
            new String[]{"wol_wake"},
            "wol_wake (wake the paired PC on the LAN)"),
        // ---- 3.3 batch connectors (Jarvis pattern) ----
        new Conn("discord", "Discord", "💬",
            "Digest správ z tvojho Discord kanála: zhrnutie, "
            + "zmienky o tebe, posledné správy. Len čítanie.",
            "Bot token + ID kanála v appke (bot musí byť na serveri)",
            new String[]{"discord_digest"},
            "discord_digest (summary of recent Discord channel messages)"),
        new Conn("obs", "OBS / streaming", "🎥",
            "Ovládanie OBS Studio cez obs-websocket: stav streamu/"
            + "nahrávania, štart/stop, scény. Štart a stop vždy "
            + "s potvrdením.",
            "OBS WebSocket server (Tools → WebSocket Server Settings) "
            + "v rovnakej Wi-Fi, heslo v appke",
            new String[]{"obs_status", "obs_stream", "obs_record",
                "obs_scene"},
            "obs_status, obs_stream | start/stop (needs confirmation), "
            + "obs_record | start/stop (needs confirmation), "
            + "obs_scene | name (needs confirmation)"),
        new Conn("mcp", "MCP nástroje", "🧩",
            "Model Context Protocol klient: zoznam nástrojov z MCP "
            + "servera a volanie nástroja vždy s potvrdením.",
            "URL MCP servera (Streamable HTTP) + voliteľný token v appke",
            new String[]{"mcp_tools", "mcp_call"},
            "mcp_tools (list tools from the MCP server), "
            + "mcp_call | tool | json args (needs confirmation)"),
        // ---- 3.4 batch connectors (Jarvis pattern) ----
        new Conn("hacker", "Hacker Appka / Štít / CS2", "🦾",
            "Otvorenie modulov Hacker Appky a tvojich sk.vision.* "
            + "appiek cez intenty, stav Štítu z toho, čo Android "
            + "ukáže (nainštalovaný/VPN/notifikácie — Štít nemá "
            + "verejné API), CS2 ceny tu a pumpy otvorením modulu.",
            "Nainštalovaná Hacker Appka / tvoje appky, bez kľúča",
            new String[]{"hacker_status", "stit_status",
                "hacker_open"},
            "hacker_status, stit_status, hacker_open | module "
            + "(needs confirmation)"),
        new Conn("twilio", "Twilio platený hovor", "☎",
            "Reálny telefónny hovor cez vlastné platené Twilio "
            + "číslo: nastavenie, test pripojenia, hovor len "
            + "s potvrdením a varovaním o cene. Bez vlastného "
            + "Twilio účtu/tokenu/čísla úprimne nefunguje.",
            "Vlastný Twilio účet: Account SID + Auth token + "
            + "číslo len v appke šifrované",
            new String[]{"twilio_status", "twilio_call"},
            "twilio_status, twilio_call | number | message "
            + "(needs confirmation, paid per minute)"),
    };

    public static Conn byKey(String key) {
        for (Conn c : ALL) if (c.key.equals(key)) return c;
        return null;
    }

    /** Secret pref keys per connector (all contain "_enc" so exports
     *  never include them). */
    public static String[] secretKeys(String key) {
        switch (key) {
            case "google": return new String[]{"google_refresh_key_enc",
                    "google_access_key_enc", "google_secret_key_enc"};
            case "youtube": return new String[]{"youtube_key_enc"};
            case "github": return new String[]{"github_key_enc"};
            case "homeassistant": return new String[]{"ha_key_enc"};
            case "telegram": return new String[]{"telegram_key_enc"};
            case "spotify": return new String[]{"spotify_refresh_key_enc",
                    "spotify_access_key_enc"};
            case "gemini": return new String[]{"gemini_key_enc"};
            case "openai": return new String[]{"openai_key_enc"};
            case "nvidia": return new String[]{"nvidia_key_enc"};
            case "openrouter": return new String[]{"openrouter_key_enc"};
            case "claude": return new String[]{"claude_key_enc"};
            case "custom": return new String[]{"custom_key_enc"};
            case "pc": return new String[]{"pc_token_enc"};
            case "notion": return new String[]{"notion_key_enc"};
            case "todoist": return new String[]{"todoist_key_enc"};
            case "discord": return new String[]{"discord_key_enc"};
            case "obs": return new String[]{"obs_key_enc"};
            case "mcp": return new String[]{"mcp_key_enc"};
            case "twilio": return new String[]{"twilio_sid_enc",
                    "twilio_token_enc", "twilio_from_enc"};
            default: return new String[]{};
        }
    }

    /** Is the connector connected, given which secret keys exist and
     *  service states? Phone/web need no key. */
    public static boolean connected(String key, Set<String> presentSecrets,
                                    boolean notifEnabled,
                                    boolean accessEnabled,
                                    boolean offlineReady) {
        return connected(key, presentSecrets, notifEnabled,
                accessEnabled, offlineReady, false);
    }

    public static boolean connected(String key, Set<String> presentSecrets,
                                    boolean notifEnabled,
                                    boolean accessEnabled,
                                    boolean offlineReady,
                                    boolean wakeReady) {
        switch (key) {
            case "phone": case "web": case "eyes": return true;
            case "notifications": return notifEnabled;
            case "appcontrol": return accessEnabled;
            case "offline": return offlineReady;
            case "wakeword": return wakeReady;
            case "google":
                return presentSecrets.contains("google_refresh_key_enc")
                        || presentSecrets.contains("google_access_key_enc");
            case "spotify":
                return presentSecrets.contains("spotify_refresh_key_enc");
            case "youtube":
                return presentSecrets.contains("youtube_key_enc");
            case "github":
                return presentSecrets.contains("github_key_enc");
            case "homeassistant":
                return presentSecrets.contains("ha_key_enc")
                        && presentSecrets.contains("ha_url");
            case "telegram":
                return presentSecrets.contains("telegram_key_enc")
                        && presentSecrets.contains("telegram_chat_id");
            case "gemini":
                return presentSecrets.contains("gemini_key_enc");
            case "openai":
                return presentSecrets.contains("openai_key_enc");
            case "nvidia":
                return presentSecrets.contains("nvidia_key_enc");
            case "openrouter":
                return presentSecrets.contains("openrouter_key_enc");
            case "claude":
                return presentSecrets.contains("claude_key_enc");
            case "custom":
                return presentSecrets.contains("custom_key_enc");
            case "pc":
                return presentSecrets.contains("pc_token_enc")
                        && presentSecrets.contains("pc_host");
            case "transcribe":
                return presentSecrets.contains("transcribe_ready");
            case "notion":
                return presentSecrets.contains("notion_key_enc");
            case "todoist":
                return presentSecrets.contains("todoist_key_enc");
            case "tv":
                return presentSecrets.contains("tv_host");
            case "wol":
                return presentSecrets.contains("wol_mac");
            case "discord":
                return presentSecrets.contains("discord_key_enc")
                        && presentSecrets.contains("discord_channel_id");
            case "obs":
                return presentSecrets.contains("obs_host");
            case "mcp":
                return presentSecrets.contains("mcp_url");
            case "hacker":
                return true;
            case "twilio":
                return presentSecrets.contains("twilio_sid_enc")
                        && presentSecrets.contains("twilio_token_enc")
                        && presentSecrets.contains("twilio_from_enc");
            default: return false;
        }
    }

    /** Tools that change the outside world / send something. The AI can
     *  propose them, but execution always waits for the user's tap. */
    public static boolean isSensitive(String tool) {
        return Arrays.asList("gmail_send", "drive_upload", "ha_switch",
                "telegram_send", "phone_call", "phone_sms",
                "screen_click", "screen_long_click", "screen_type",
                "screen_scroll", "screen_back", "screen_plan", "pc_lock", "pc_screenshot",
                "screen_click_number", "todoist_add", "tv_key",
                "obs_stream", "obs_record", "obs_scene", "mcp_call",
                "pc_window_close", "hacker_open", "twilio_call")
                .contains(tool);
    }

    public static String connectorOfTool(String tool) {
        for (Conn c : ALL) {
            for (String t : c.tools) if (t.equals(tool)) return c.key;
        }
        return null;
    }

    /** AI tools available right now: base tools + tools of connected
     *  and enabled connectors. */
    public static Set<String> availableTools(Set<String> presentSecrets,
                                             Set<String> disabled,
                                             boolean notifEnabled,
                                             boolean accessEnabled,
                                             boolean offlineReady) {
        return availableTools(presentSecrets, disabled, notifEnabled,
                accessEnabled, offlineReady, false);
    }

    public static Set<String> availableTools(Set<String> presentSecrets,
                                             Set<String> disabled,
                                             boolean notifEnabled,
                                             boolean accessEnabled,
                                             boolean offlineReady,
                                             boolean wakeReady) {
        Set<String> out = new LinkedHashSet<>(Arrays.asList(ToolCall.TOOLS));
        for (Conn c : ALL) {
            if (disabled.contains(c.key)) continue;
            if (!connected(c.key, presentSecrets, notifEnabled,
                    accessEnabled, offlineReady, wakeReady)) continue;
            out.addAll(Arrays.asList(c.tools));
        }
        return out;
    }

    /** Prompt block listing only tools that really work right now. */
    public static String promptBlock(boolean en, Set<String> presentSecrets,
                                     Set<String> disabled,
                                     boolean notifEnabled,
                                     boolean accessEnabled,
                                     boolean offlineReady) {
        return promptBlock(en, presentSecrets, disabled, notifEnabled,
                accessEnabled, offlineReady, false);
    }

    public static String promptBlock(boolean en, Set<String> presentSecrets,
                                     Set<String> disabled,
                                     boolean notifEnabled,
                                     boolean accessEnabled,
                                     boolean offlineReady,
                                     boolean wakeReady) {
        StringBuilder sb = new StringBuilder(ToolCall.promptBlock(en));
        List<String> lines = new ArrayList<>();
        for (Conn c : ALL) {
            if (c.toolHelp.isEmpty() || disabled.contains(c.key)) continue;
            if (!connected(c.key, presentSecrets, notifEnabled,
                    accessEnabled, offlineReady, wakeReady)) continue;
            lines.add(c.toolHelp);
        }
        if (!lines.isEmpty()) {
            sb.append(en ? "\nConnected services tools: "
                         : "\nNástroje pripojených služieb: ");
            for (int i = 0; i < lines.size(); i++) {
                if (i > 0) sb.append("; ");
                sb.append(lines.get(i));
            }
            sb.append(en
                ? ". Tools marked needs confirmation are proposed to the "
                  + "user and run only after his tap — never claim they ran."
                : ". Nástroje s potvrdením sa používateľovi len navrhnú "
                  + "a spustia sa až po jeho ťuknutí — nikdy netvrď, že "
                  + "už bežali.");
        }
        return sb.toString();
    }

    public static String statusLine(boolean en, Set<String> presentSecrets,
                                    Set<String> disabled,
                                    boolean notifEnabled,
                                    boolean accessEnabled,
                                    boolean offlineReady) {
        return statusLine(en, presentSecrets, disabled, notifEnabled,
                accessEnabled, offlineReady, false);
    }

    public static String statusLine(boolean en, Set<String> presentSecrets,
                                    Set<String> disabled,
                                    boolean notifEnabled,
                                    boolean accessEnabled,
                                    boolean offlineReady,
                                    boolean wakeReady) {
        StringBuilder on = new StringBuilder();
        StringBuilder off = new StringBuilder();
        for (Conn c : ALL) {
            boolean conn = connected(c.key, presentSecrets, notifEnabled,
                    accessEnabled, offlineReady, wakeReady)
                    && !disabled.contains(c.key);
            StringBuilder t = conn ? on : off;
            if (t.length() > 0) t.append(", ");
            t.append(c.title);
        }
        return (en ? "Connected services: " : "Pripojené služby: ")
                + (on.length() == 0 ? "—" : on) + ".\n"
                + (en ? "Not connected (do not offer their tools): "
                      : "Nepripojené (ich nástroje neponúkaj): ")
                + (off.length() == 0 ? "—" : off) + ".";
    }
}
