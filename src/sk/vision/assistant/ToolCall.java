package sk.vision.assistant;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI tool calling, our own structured protocol (works with Gemini,
 * OpenAI-compatible and the small offline model alike — no provider
 * function-calling API needed). The model may answer with a single line:
 *
 *   TOOL: weather
 *   TOOL: reminder | 30 | zavolať mame
 *   TOOL: remember | Používateľ má rád kávu
 *
 * The app executes the tool, feeds the real result back to the model,
 * and the model composes the final answer from it. Pure parsing here,
 * no Android imports, so it is unit-testable off-device.
 */
public final class ToolCall {
    private ToolCall() {}

    public static final String[] TOOLS = {
        "weather", "time", "battery", "memory_search", "remember",
        "reminder", "open_app", "sentry", "briefing", "news",
        "create_website", "test_website", "create_website_pro", "test_website_pro"
    };

    /** Tools that change state. They run only with an undo entry, and
     *  the model can never confirm its own action — Používateľ can undo. */
    public static boolean isAction(String tool) {
        return "remember".equals(tool) || "reminder".equals(tool)
                || "open_app".equals(tool) || Connectors.isSensitive(tool)
                || "gmail_draft".equals(tool) || "gtasks_add".equals(tool)
                || "gtasks_done".equals(tool)
                || "gcalendar_add".equals(tool)
                || "phone_calendar_add".equals(tool);
    }

    public static final class Call {
        public final String tool;
        public final String arg;
        Call(String tool, String arg) { this.tool = tool; this.arg = arg; }
    }

    private static final Pattern LINE = Pattern.compile(
            "(?im)^\\s*TOOL:\\s*([a-z_]+)\\s*(?:\\|\\s*(.*))?$");

    /** First valid tool call in the model output, or null. */
    public static Call parse(String modelText) {
        return parse(modelText, new java.util.LinkedHashSet<>(
                java.util.Arrays.asList(TOOLS)));
    }

    /** Parse against the tools available right now (base + connected
     *  connectors). A tool of a disconnected connector is ignored. */
    public static Call parse(String modelText,
                             java.util.Set<String> allowed) {
        if (modelText == null || allowed == null) return null;
        Matcher m = LINE.matcher(modelText);
        while (m.find()) {
            String tool = m.group(1).toLowerCase(java.util.Locale.ROOT);
            if (allowed.contains(tool)) {
                String arg = m.group(2) == null ? "" : m.group(2).trim();
                return new Call(tool, arg);
            }
        }
        return null;
    }

    /** All valid tool calls in the model output, in order (8.12 D7:
     *  the structured plan binds declared steps to these calls). */
    public static java.util.List<Call> parseAll(String modelText,
                             java.util.Set<String> allowed) {
        java.util.List<Call> out = new java.util.ArrayList<>();
        if (modelText == null || allowed == null) return out;
        Matcher m = LINE.matcher(modelText);
        while (m.find()) {
            String tool = m.group(1).toLowerCase(java.util.Locale.ROOT);
            if (allowed.contains(tool)) {
                String arg = m.group(2) == null ? "" : m.group(2).trim();
                out.add(new Call(tool, arg));
            }
        }
        return out;
    }

    /** Model text with TOOL lines removed (what Používateľ should see/hear). */
    public static String strip(String modelText) {
        if (modelText == null) return "";
        return LINE.matcher(modelText).replaceAll("").trim();
    }

    /** Tool catalogue injected into the system prompt (SK/EN). */
    public static String promptBlock(boolean en) {
        if (en) {
            return "\nTOOLS: if you need real data or an action, answer with ONE "
                    + "line exactly like: TOOL: name | argument\n"
                    + "Tools: weather, time, battery, memory_search | words, "
                    + "remember | fact, reminder | minutes | text, open_app | app name, "
                    + "sentry, briefing, news, create_website | single-line JSON object with "
                    + "name/type/description/items/color/contact (creates a private local "
                    + "HTML draft), test_website | optional HTML filename (verifies the "
                    + "latest or named local draft), create_website_pro | JSON object with name/type/description/items/contact/style/address/openingHours (creates a multi-page professional local website project), test_website_pro | project id (checks the local website project). Never publish a generated page. "
                    + "I will run the tool and give you the real result; then answer from it. "
                    + "Never invent tool results. For normal chat, do not emit a TOOL line.";
        }
        return "\nNÁSTROJE: ak potrebuješ reálne dáta alebo akciu, odpovedz "
                + "JEDNÝM riadkom presne takto: TOOL: názov | argument\n"
                + "Nástroje: weather, time, battery, memory_search | slová, "
                + "remember | fakt, reminder | minúty | text, open_app | názov appky, "
                + "sentry, briefing, news, create_website | jednoriadkový JSON objekt s name/type/description/"
                + "items/color/contact (vytvorí súkromný lokálny HTML návrh), "
                + "test_website | voliteľný názov HTML súboru (otestuje posledný alebo "
                + "pomenovaný lokálny návrh), create_website_pro | JSON s name/type/description/items/contact/style/address/openingHours (vytvorí profesionálny viacstránkový lokálny web), "
                + "test_website_pro | ID projektu (otestuje jeho stránky, CSS a lokálne vizuálne podklady). Vygenerovaný web nikdy automaticky nezverejňuj. "
                + "Nástroj spustím a výsledok ti vrátim; odpovedz podľa neho. "
                + "Výsledky si nevymýšľaj. Pri bežnom rozhovore odpovedz bez TOOL riadku.";
    }
}
