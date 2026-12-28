import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import sk.vision.assistant.CerebroToolRegistry;
import sk.vision.assistant.ToolCall;
import sk.vision.assistant.WebsiteToolEngine;

/** Verifies that CEREBRO can discover and invoke the local web tools. */
public final class TestWebsiteToolIntegration {
    private static int passed, failed;
    private static void check(String name, boolean ok) {
        if (ok) passed++;
        else { failed++; System.out.println("FAIL: " + name); }
    }
    public static void main(String[] args) throws Exception {
        String json = "{\"name\":\"Vision Demo\",\"type\":\"Landing page\",\"description\":\"Demo\",\"items\":[\"CEREBRO\"],\"color\":\"Modrá\",\"contact\":\"Kontakt doplniť\"}";
        ToolCall.Call createCall = ToolCall.parse("TOOL: create_website | " + json);
        ToolCall.Call testCall = ToolCall.parse("TOOL: test_website");
        check("create website tool parses", createCall != null && "create_website".equals(createCall.tool));
        check("create JSON argument preserved", createCall != null && json.equals(createCall.arg));
        check("test website tool parses", testCall != null && "test_website".equals(testCall.tool));
        check("system prompt explains website tools", ToolCall.promptBlock(false).contains("create_website") && ToolCall.promptBlock(false).contains("test_website"));

        File root = Files.createTempDirectory("vision-cerebro-tools-").toFile();
        CerebroToolRegistry registry = new CerebroToolRegistry();
        registry.register(new CerebroToolRegistry.Descriptor("create_website", "Create website", "Local HTML draft", CerebroToolRegistry.Effect.LOCAL_SANDBOX, CerebroToolRegistry.Cost.LOCAL_FREE, false), argsMap -> {
            WebsiteToolEngine.Result r = WebsiteToolEngine.create(root,
                    argsMap.get("name"), "Landing page", "CEREBRO web demo", "CEREBRO;Agent Network", "Modrá", "Kontakt doplniť");
            return r.ok ? "CREATED:" + r.fileName : r.message;
        });
        registry.register(new CerebroToolRegistry.Descriptor("test_website", "Test website", "Read-only local HTML checks", CerebroToolRegistry.Effect.READ_ONLY, CerebroToolRegistry.Cost.LOCAL_FREE, false), argsMap -> {
            WebsiteToolEngine.Result r = WebsiteToolEngine.test(root, "");
            return WebsiteToolEngine.report(r);
        });
        registry.register(new CerebroToolRegistry.Descriptor("paid_demo", "Paid demo", "Metered test", CerebroToolRegistry.Effect.READ_ONLY, CerebroToolRegistry.Cost.METERED, true), argsMap -> "SHOULD_NOT_RUN");
        check("CEREBRO agents can discover local website tools", registry.agentToolIds(false).contains("create_website") && registry.agentToolIds(false).contains("test_website"));
        check("FREE FIRST hides metered tools", !registry.agentToolIds(false).contains("paid_demo"));

        Map<String,String> argsMap = new LinkedHashMap<>();
        argsMap.put("name", "Vision Demo");
        CerebroToolRegistry.Result created = registry.invoke("create_website", argsMap, null, false);
        check("CEREBRO executes local website draft tool", created.ok && created.text.contains("vision-demo.html"));
        CerebroToolRegistry.Result tested = registry.invoke("test_website", Collections.<String,String>emptyMap(), null, false);
        check("CEREBRO executes website validation tool", tested.ok && tested.text.contains("All website checks passed"));
        CerebroToolRegistry.Result paid = registry.invoke("paid_demo", Collections.<String,String>emptyMap(), null, false);
        check("metered tool stays blocked", !paid.ok && paid.text.contains("FREE FIRST"));

        System.out.println("TestWebsiteToolIntegration: " + passed + "/" + (passed + failed) + " passed; " + failed + " failed.");
        if (failed > 0) System.exit(1);
    }
}
