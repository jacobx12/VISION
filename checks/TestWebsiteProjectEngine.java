import sk.vision.assistant.WebsiteAssetEngine;
import sk.vision.assistant.WebsiteProjectEngine;

import java.io.File;
import java.nio.file.Files;

/** Standalone regression test for VISION Creative Studio multi-page project generation. */
public final class TestWebsiteProjectEngine {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        File temp = Files.createTempDirectory("vision-website-project-test").toFile();
        WebsiteProjectEngine.Spec spec = new WebsiteProjectEngine.Spec(
                "Pizzeria Luna", "Pizzeria",
                "Autentická pizza pripravovaná z čerstvých surovín.",
                "Margherita: paradajky, mozzarella a bazalka;Diavola — pikantná saláma",
                "Kontakt bude doplnený pred spustením", "italian-editorial",
                "", "");
        WebsiteProjectEngine.Result created = WebsiteProjectEngine.create(temp, spec);
        check(created.ok, "Project creation: " + created.message);
        check("pizzeria-luna".equals(created.projectId), "Expected stable slug");
        File project = new File(new File(temp, "projects"), created.projectId);
        for (String page : new String[]{"index.html","menu.html","galeria.html","kontakt.html","styles.css","asset-manifest.json","vision-project.json","README-SK.md"}) {
            check(new File(project,page).isFile(), "Missing " + page);
        }
        WebsiteProjectEngine.Result tested = WebsiteProjectEngine.test(temp, created.projectId);
        check(tested.ok, WebsiteProjectEngine.report(tested));
        check(tested.passed >= 50, "Expected broad QA coverage, got " + tested.passed);
        String preview = WebsiteProjectEngine.previewHtml(temp, created.projectId);
        check(preview.contains("id=\"preview-menu\""), "Menu page must be included in the in-app preview");
        check(preview.contains("id=\"preview-gallery\""), "Gallery page must be included in the in-app preview");
        check(preview.contains("id=\"preview-contact\""), "Contact page must be included in the in-app preview");
        check(preview.contains("class=\"inner-page vision-preview-page\""), "Preview must preserve existing page classes without duplicate class attributes");
        check(preview.contains("data:image/svg+xml;base64,"), "Local visual assets must be inlined into the preview");
        check(!preview.contains("href=\"styles.css\""), "Preview CSS must be self-contained");
        check(!preview.contains("src=\"assets/"), "Preview must not depend on file access for images");
        check(preview.contains("LOKÁLNY NÁHĽAD"), "Preview must be labelled as unpublished");
        check(!WebsiteProjectEngine.previewHtml(temp, "../escape").contains("<script"), "Invalid preview id must return a safe error page");
        String home = new String(Files.readAllBytes(new File(project,"index.html").toPath()), "UTF-8");
        check(home.contains("Pizzeria Luna"), "Business name missing");
        check(!home.contains("<script"), "Executable script must not be generated");
        check(home.contains("assets/hero.svg"), "Local hero visual missing");
        check(home.contains("menu.html"), "Page navigation missing");
        String manifest = new String(Files.readAllBytes(new File(project,"asset-manifest.json").toPath()), "UTF-8");
        check(manifest.contains("needs_asset"), "Image request placeholders missing");
        check(WebsiteAssetEngine.isAllowedImageUrl("https://images.unsplash.com/photo-1"), "Unsplash CDN should be allowed");
        check(WebsiteAssetEngine.isAllowedImageUrl("https://images.pexels.com/photos/1/photo.jpeg"), "Pexels CDN should be allowed");
        check(!WebsiteAssetEngine.isAllowedImageUrl("http://images.unsplash.com/photo-1"), "HTTP asset must be rejected");
        check(!WebsiteAssetEngine.isAllowedImageUrl("https://evil.example/image.jpg"), "Unknown asset host must be rejected");
        WebsiteAssetEngine.AssetReference incomplete = new WebsiteAssetEngine.AssetReference(
                "hero", "https://images.unsplash.com/photo-1", "Unsplash", "", "", "", "Pizza");
        check(!WebsiteAssetEngine.isPublishable(incomplete), "Asset without attribution must not be publishable");

        WebsiteProjectEngine.Spec xss = new WebsiteProjectEngine.Spec(
                "<script>alert(1)</script>", "Pizzeria", "<img src=x onerror=alert(1)>",
                "<script>bad</script> — 10 €", "", "", "", "");
        WebsiteProjectEngine.Result safe = WebsiteProjectEngine.create(temp, xss);
        check(safe.ok, "Escaping test project should still be generated");
        File safeHome = new File(new File(new File(temp,"projects"),safe.projectId),"index.html");
        String safeHtml = new String(Files.readAllBytes(safeHome.toPath()), "UTF-8");
        check(!safeHtml.contains("<script>alert"), "Business name must be escaped");
        check(!safeHtml.contains("<img src=x onerror=alert"), "Description must be escaped");

        WebsiteProjectEngine.Result traversal = WebsiteProjectEngine.test(temp,"../pizzeria-luna");
        check(!traversal.ok, "Path traversal must be rejected");
        WebsiteProjectEngine.Result duplicate = WebsiteProjectEngine.create(temp,spec);
        check(duplicate.ok && !duplicate.projectId.equals(created.projectId), "Duplicate project should get a safe unique id");
        System.out.println("PASS: Website Project Engine " + tested.passed + "/" + tested.checks.size()
                + " structural checks; security, attribution, project isolation and duplication checks passed.");
    }
}
