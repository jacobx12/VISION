import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import sk.vision.assistant.WebsiteToolEngine;

/** Regression tests for the real local website tool used by VISION/CEREBRO. */
public final class TestWebsiteToolEngine {
    private static int passed, failed;
    private static void check(String name, boolean ok) {
        if (ok) passed++;
        else { failed++; System.out.println("FAIL: " + name); }
    }
    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("vision-website-tool-").toFile();
        WebsiteToolEngine.Result created = WebsiteToolEngine.create(root,
                "VISION Intelligence", "Landing page",
                "AI platforma na plánovanie úloh a koordináciu agentov.",
                "CEREBRO CORE;Multi-agent tím;Project Studio",
                "Modrá", "Kontakt bude doplnený pred zverejnením");
        check("create succeeds", created.ok);
        check("safe filename", "vision-intelligence.html".equals(created.fileName));
        File htmlFile = new File(root, created.fileName);
        check("file stays in workspace", htmlFile.getCanonicalFile().getParentFile().equals(root.getCanonicalFile()));
        check("file exists", htmlFile.isFile() && htmlFile.length() > 0);
        String html = Files.readString(htmlFile.toPath(), StandardCharsets.UTF_8);
        check("title generated", html.contains("<title>VISION Intelligence</title>"));
        check("real page content", html.contains("CEREBRO CORE") && html.contains("Project Studio"));
        check("no invented contact address", !html.contains("info@example.sk") && !html.contains("+421 900 000 000"));

        WebsiteToolEngine.Result test = WebsiteToolEngine.test(root, "");
        check("test latest succeeds", test.ok);
        check("test checks all expected criteria", test.passed >= 12 && test.failed == 0);
        check("report contains PASS checks", WebsiteToolEngine.report(test).contains("PASS:"));

        WebsiteToolEngine.Result traversal = WebsiteToolEngine.test(root, "../../AndroidManifest.xml");
        check("path traversal rejected", !traversal.ok && traversal.message.contains("Invalid website filename"));

        WebsiteToolEngine.Result xss = WebsiteToolEngine.create(root,
                "<script>alert(1)</script>", "Landing page",
                "\"><img src=x onerror=alert(1)>", "safe item", "Modrá", "");
        check("escaped title creation succeeds", xss.ok);
        String xssHtml = Files.readString(new File(root, xss.fileName).toPath(), StandardCharsets.UTF_8);
        check("title injection escaped", !xssHtml.contains("<script>alert(1)</script>"));
        check("description injection escaped", !xssHtml.contains("<img src=x onerror=alert(1)>"));

        WebsiteToolEngine.Result missingName = WebsiteToolEngine.create(root,
                "", "Landing page", "x", "", "Modrá", "");
        check("missing name rejected", !missingName.ok);

        System.out.println("TestWebsiteToolEngine: " + passed + "/" + (passed + failed)
                + " passed; " + failed + " failed.");
        if (failed > 0) System.exit(1);
    }
}
