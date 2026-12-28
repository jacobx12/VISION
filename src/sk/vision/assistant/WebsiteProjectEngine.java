package sk.vision.assistant;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * VISION Website Project Engine (Creative Studio foundation).
 * Creates a multi-page, offline-first website project with a design system,
 * local visual placeholders and an asset request manifest. It never publishes
 * a website, executes page JavaScript or runs shell commands.
 */
public final class WebsiteProjectEngine {
    public static final int MAX_PROJECT_BYTES = 2 * 1024 * 1024;
    private static final String[] PAGE_FILES = {
            "index.html", "menu.html", "galeria.html", "kontakt.html", "styles.css",
            "asset-manifest.json", "vision-project.json", "README-SK.md"
    };
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d\\s()-]{6,}\\d");

    private WebsiteProjectEngine() {}

    public static final class Spec {
        public final String name, type, description, itemsText, contact, styleId,
                address, openingHours;
        public final boolean prices,booking;
        public Spec(String name, String type, String description, String itemsText,
                    String contact, String styleId, String address, String openingHours) {
            this(name,type,description,itemsText,contact,styleId,address,openingHours,false,false);
        }
        public Spec(String name, String type, String description, String itemsText,
                    String contact, String styleId, String address, String openingHours,boolean prices,boolean booking) {
            this.prices=prices;this.booking=booking;
            this.name=clip(name,80).trim();
            this.type=StudioBrief.type(this.name,clip(type,60).trim(),clip(description,3000),clip(itemsText,8000));
            this.description=clip(description,3000).trim();
            this.itemsText=clip(itemsText,8000).trim();
            this.contact=clip(contact,1200).trim();
            this.styleId=clip(styleId,64).trim();
            this.address=clip(address,240).trim();
            this.openingHours=clip(openingHours,500).trim();
        }
    }

    public static final class Result {
        public final boolean ok;
        public final String projectId, relativePath, message;
        public final long bytes;
        public final int passed, failed;
        public final List<String> checks;
        private Result(boolean ok, String id, String path, long bytes,
                       List<String> checks, int passed, int failed, String message) {
            this.ok=ok; this.projectId=id==null?"":id; this.relativePath=path==null?"":path;
            this.bytes=bytes; this.checks=Collections.unmodifiableList(new ArrayList<>(checks));
            this.passed=passed; this.failed=failed; this.message=message==null?"":message;
        }
    }

    public static Result create(File workspace, Spec spec) {
        return create(workspace,spec,null);
    }

    public static Result create(File workspace, Spec spec, StudioComponents.Layout custom) {
        return generate(workspace,spec,custom,Collections.<String,StudioPhotos.Photo>emptyMap());
    }
    static Result generate(File workspace,Spec spec,StudioComponents.Layout custom,Map<String,StudioPhotos.Photo> photos) {
        File pending=null;
        if (workspace == null) return failure("Website workspace is missing.");
        if (spec == null || spec.name.isEmpty()) return failure("Business or project name is required.");
        String issue=WebOrder.validate(spec.itemsText,spec.contact,spec.prices,spec.booking);
        if(!issue.isEmpty())return failure(issue);
        String type = spec.type.isEmpty()?"Biznis":spec.type;
        String slug = slug(spec.name);
        try {
            File root = workspace.getCanonicalFile();
            if (!root.exists() && !root.mkdirs()) return failure("Cannot create project workspace.");
            if (!root.isDirectory()) return failure("Project workspace is not a directory.");
            File projects = new File(root,"projects").getCanonicalFile();
            ensureChild(root,projects);
            if (!projects.exists() && !projects.mkdirs()) return failure("Cannot create projects directory.");
            String projectId = uniqueProjectId(projects,slug);
            File project = new File(projects,projectId).getCanonicalFile();
            ensureChild(projects,project);
            if (!project.mkdirs()) return failure("Cannot create a new project folder.");
            pending=project;
            File assets = new File(project,"assets").getCanonicalFile();
            ensureChild(project,assets);
            if (!assets.mkdir()) return failure("Cannot create project assets folder.");

            WebsiteDesignSystem.Theme theme = WebsiteDesignSystem.forBusiness(type,spec.styleId);
            List<String> items = parseItems(spec.itemsText);
            boolean pizza=StudioBrief.pizza(type);
            boolean sample=pizza&&items.isEmpty();
            if(sample)Collections.addAll(items,"Margherita: paradajky, mozzarella, bazalka","Diavola: pikantná saláma, mozzarella, paradajky","Bianca: šampiňóny, rozmarín, mozzarella");
            String description = spec.description.isEmpty()
                    ? "Predstavujeme " + spec.name + ". Doplňte vlastný príbeh, ponuku a informácie o prevádzke."
                    : spec.description;
            String contact = spec.contact.isEmpty()?"Kontakt bude doplnený pred zverejnením.":spec.contact;
            StudioComponents.Layout layout = custom==null ? StudioComponents.suggest(spec) : custom;
            String css = buildCss(theme)+StudioComponents.css()+(pizza?StudioBrief.pizzaCss(spec.styleId.isEmpty()):"");
            write(project,"styles.css",css);
            write(project,"index.html",pageStart(spec.name+" — "+type,description,theme)
                    +StudioComponents.header(spec.name,type,"index.html")
                    +StudioComponents.home(spec,type,items,layout)+footer(spec.name)+pageEnd());
            write(project,"menu.html",menuPage(spec.name,type,theme,items,sample,spec.prices));
            write(project,"galeria.html",galleryPage(spec.name,type,theme));
            write(project,"kontakt.html",contactPage(spec.name,type,theme,contact,spec.address,spec.openingHours,spec.booking));
            write(project,"asset-manifest.json",WebsiteAssetEngine.manifestJson(spec.name,type,null));
            String manifest=projectManifest(projectId,spec.name,type,theme.id,layout);
            if(pizza)manifest=manifest.substring(0,manifest.length()-1)+",\"brief_profile\":\"pizza\",\"sample_menu\":"+sample+",\"default_art\":\"AI illustration\"}";
            if(spec.prices||spec.booking){
                List<String> amounts=new ArrayList<>();
                if(spec.prices)for(String line:items)amounts.add(SiteBuilder.parseItem(line)[2].replace(" ",""));
                manifest=manifest.substring(0,manifest.length()-1)+",\"price_count\":"+amounts.size()
                    +",\"amounts_eur\":\""+String.join("|",amounts)+"\",\"booking_request\":"+spec.booking+"}";
            }
            write(project,"vision-project.json",manifest);
            write(project,"README-SK.md",readme(spec.name,projectId));
            write(assets,"README-OBRAZKY.md",assetReadme());
            write(assets,"hero.svg",pizza?PizzaArt.render("hero"):StudioMotif.render("hero","Hlavná fotografia",theme));
            write(assets,"food-01.svg",pizza?PizzaArt.render("food-01"):StudioMotif.render("food-01",StudioComponents.food(type)?"Špecialita podniku":"Ponuka",theme));
            write(assets,"food-02.svg",pizza?PizzaArt.render("food-02"):StudioMotif.render("food-02",StudioComponents.food(type)?"Detail surovín":"Detail",theme));
            write(assets,"interior.svg",pizza?PizzaArt.render("interior"):StudioMotif.render("interior","Interiér podniku",theme));
            write(assets,"gallery-01.svg",pizza?PizzaArt.render("gallery-01"):StudioMotif.render("gallery-01","Galéria 1",theme));
            write(assets,"gallery-02.svg",pizza?PizzaArt.render("gallery-02"):StudioMotif.render("gallery-02","Galéria 2",theme));
            if(!photos.isEmpty())StudioPhotos.apply(project,spec.name,type,photos);
            long bytes = folderBytes(project);
            if (bytes <= 0 || bytes > MAX_PROJECT_BYTES) {
                deleteTree(project);
                return failure("Generated project exceeds the allowed size.");
            }
            String relative = "projects/"+projectId+"/index.html";
            return new Result(true,projectId,relative,bytes,Collections.<String>emptyList(),0,0,
                    "Multi-page website project created in the private VISION workspace.");
        } catch (Exception e) {
            if(pending!=null)deleteTree(pending);
            return failure("Website project creation failed: " + safeError(e));
        }
    }

    public static Result test(File workspace, String projectId) {
        if (workspace == null) return failure("Website workspace is missing.");
        String id = projectId==null?"":projectId.trim();
        if (!id.matches("^[a-z0-9][a-z0-9-]{0,60}(?:-[2-9][0-9]*)?$"))
            return failure("Invalid project id.");
        try {
            File root = workspace.getCanonicalFile();
            File projects = new File(root,"projects").getCanonicalFile();
            ensureChild(root,projects);
            File project = new File(projects,id).getCanonicalFile();
            ensureChild(projects,project);
            if (!project.isDirectory()) return failure("Website project not found.");
            List<String> checks = new ArrayList<>();
            for (String file : PAGE_FILES) {
                File target = new File(project,file).getCanonicalFile();
                ensureChild(project,target);
                add(checks,"Project file exists: "+file,target.isFile() && target.length()>0);
            }
            File assets = new File(project,"assets").getCanonicalFile();
            ensureChild(project,assets);
            add(checks,"Assets folder exists",assets.isDirectory());
            for (String asset : new String[]{"hero.svg","food-01.svg","food-02.svg","interior.svg","gallery-01.svg","gallery-02.svg"}) {
                File target = new File(assets,asset).getCanonicalFile();
                ensureChild(assets,target);
                add(checks,"Local visual placeholder: "+asset,target.isFile() && target.length()>0);
            }
            String css=read(new File(project,"styles.css"));
            add(checks,"Responsive CSS breakpoints",css.contains("@media"));
            add(checks,"Reduced motion support",css.contains("prefers-reduced-motion"));
            add(checks,"Mobile navigation layout",css.contains(".mobile-menu"));
            for (String file : new String[]{"index.html","menu.html","galeria.html","kontakt.html"}) {
                String html=read(new File(project,file));
                String lower=html.toLowerCase(Locale.ROOT);
                add(checks,file+" has HTML5 doctype",lower.startsWith("<!doctype html>"));
                add(checks,file+" has viewport",lower.contains("name=\"viewport\""));
                add(checks,file+" has page title",hasTag(lower,"title"));
                add(checks,file+" has main heading",Pattern.compile("(?is)<h1\\b[^>]*>.+?</h1>").matcher(html).find());
                add(checks,file+" has navigation",lower.contains("menu.html") && lower.contains("kontakt.html"));
                add(checks,file+" images have descriptive alt text",imagesHaveAlt(html));
                add(checks,file+" has no executable script",!containsAny(lower,"<script","<iframe","<object","<embed","javascript:"));
                add(checks,file+" has no form pretending to submit",!lower.contains("<form"));
                addLocalReferenceChecks(project, file, html, checks);
            }
            String manifest=read(new File(project,"asset-manifest.json"));
            add(checks,"Asset queries are present",manifest.contains("\"query\":") &&
                (manifest.contains("needs_asset") || manifest.contains("\"status\":\"local_photo\"")));
            add(checks,"Project manifest identifies VISION",read(new File(project,"vision-project.json")).contains("VISION_WEBSITE_PROJECT"));
            String brief=read(new File(project,"vision-project.json"));
            Matcher count=Pattern.compile("\"price_count\":([0-9]+)").matcher(brief);
            if(count.find()&&Integer.parseInt(count.group(1))>0){
                String menu=read(new File(project,"menu.html"));
                int expected=Integer.parseInt(count.group(1));
                List<String> amounts=new ArrayList<>();
                Matcher rows=Pattern.compile("<div class=\"menu-meta\"><strong>([^<]+)</strong>").matcher(menu);
                while(rows.find())amounts.add(rows.group(1).replace(" ",""));
                add(checks,"Cenník • položky s cenami",menu.contains("class=\"price-list\"")&&amounts.size()==expected);
                add(checks,"Cenník • sumy v poradí zo zadania",brief.contains("\"amounts_eur\":\""+String.join("|",amounts)+"\""));
            }
            if(brief.contains("\"booking_request\":true")){
                String page=read(new File(project,"kontakt.html"));
                Matcher booking=Pattern.compile("(?s)<section class=\"contact-card booking-request\">(.*?)</section>").matcher(page);
                String section=booking.find()?booking.group(1):"";
                Matcher link=Pattern.compile("href=\"((?:mailto:|tel:)[^\"?]+)(?:[?]subject=Rezervacia)?\"").matcher(section);
                boolean linked=link.find()&&page.substring(page.indexOf("</section>",booking.start())).contains("href=\""+link.group(1)+"\"");
                add(checks,"Žiadosť o rezerváciu • zhodný kontakt a potvrdenie",linked&&section.contains("až po potvrdení"));
            }
            if(brief.contains("\"brief_profile\":\"pizza\"")){
                String home=read(new File(project,"index.html")), menu=read(new File(project,"menu.html"));
                add(checks,"Pizzeria • pizza navigation and heading",home.contains("Pizza menu")&&home.contains("Pizzeria"));
                add(checks,"Pizzeria • industry styling",css.contains("/* vision-pizza */"));
                add(checks,"Pizzeria • menu entries",menu.contains("class=\"menu-card\"")&&!menu.contains("Ponuku pripravujeme."));
                add(checks,"Pizzeria • sample label",!brief.contains("\"sample_menu\":true")||menu.contains(StudioBrief.sampleNotice()));
                for(String slot:new String[]{"hero","food-01","food-02","interior","gallery-01","gallery-02"}){
                    String art=read(new File(assets,slot+".svg"));
                    add(checks,"Pizzeria • "+slot,(art.contains("Pizza •")&&art.contains("data:image/jpeg;base64,")&&art.length()>1024)
                        ||new File(assets,slot+".jpg").isFile());
                }
            }
            long bytes=folderBytes(project);
            add(checks,"Project size within limit",bytes>0 && bytes<=MAX_PROJECT_BYTES);
            int passed=0; for(String check:checks) if(check.startsWith("PASS")) passed++;
            int failed=checks.size()-passed;
            return new Result(failed==0,id,"projects/"+id+"/index.html",bytes,checks,passed,failed,
                    (failed==0?"Website project checks passed.":"Website project checks found issues.")
                            +" "+passed+"/"+checks.size()+" passed.");
        } catch (Exception e) {
            return failure("Website project test failed: "+safeError(e));
        }
    }

    /**
     * Build a self-contained, no-network preview that can safely be shown in
     * the Results WebView (which intentionally has file access and JavaScript
     * disabled). The preview combines all four local pages into one document
     * with anchor navigation and inlines local styles/assets as data URIs.
     */
    public static String previewHtml(File workspace, String projectId) {
        try {
            String id = projectId == null ? "" : projectId.trim();
            if (!id.matches("^[a-z0-9][a-z0-9-]{0,60}(?:-[2-9][0-9]*)?$"))
                return previewError("Neplatné ID webového projektu.");
            File root = workspace.getCanonicalFile();
            File projects = new File(root, "projects").getCanonicalFile();
            ensureChild(root, projects);
            File project = new File(projects, id).getCanonicalFile();
            ensureChild(projects, project);
            if (!project.isDirectory()) return previewError("Webový projekt sa nenašiel.");

            String home = read(new File(project, "index.html"));
            String menu = read(new File(project, "menu.html"));
            String gallery = read(new File(project, "galeria.html"));
            String contact = read(new File(project, "kontakt.html"));
            String css = read(new File(project, "styles.css"));
            String header = extractTag(home, "header");
            String footer = extractTag(home, "footer");
            String homeMain = addMainId(extractTag(home, "main"), "preview-home");
            String menuMain = addMainId(extractTag(menu, "main"), "preview-menu");
            String galleryMain = addMainId(extractTag(gallery, "main"), "preview-gallery");
            String contactMain = addMainId(extractTag(contact, "main"), "preview-contact");
            if (header.isEmpty() || homeMain.isEmpty() || menuMain.isEmpty()
                    || galleryMain.isEmpty() || contactMain.isEmpty())
                return previewError("Projekt nemá kompletnú štruktúru stránok.");

            StringBuilder html = new StringBuilder(24000);
            html.append("<!doctype html><html lang=\"sk\"><head><meta charset=\"utf-8\">")
                    .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                    .append("<meta name=\"robots\" content=\"noindex,nofollow\">")
                    .append("<title>VISION Preview</title><style>").append(css).append("</style>")
                    .append("<style>.vision-preview-banner{position:sticky;top:0;z-index:1000;text-align:center;padding:7px 12px;background:#102733;color:#c5f6ff;font:700 10px Arial,sans-serif;letter-spacing:.14em;text-transform:uppercase;border-bottom:1px solid rgba(80,210,240,.3)}.vision-preview-page{scroll-margin-top:24px}</style>")
                    .append("</head><body><div class=\"vision-preview-banner\">LOKÁLNY NÁHĽAD · NIE JE ZVEREJNENÉ</div>")
                    .append(rewritePreviewLinks(header))
                    .append(rewritePreviewLinks(homeMain)).append(rewritePreviewLinks(menuMain))
                    .append(rewritePreviewLinks(galleryMain)).append(rewritePreviewLinks(contactMain))
                    .append(rewritePreviewLinks(footer)).append("</body></html>");
            String result = inlineLocalAssets(project, html.toString());
            if (result.length() > 1572864)
                return previewError("Náhľad je príliš veľký. Zmenši obrázky projektu a skús to znova.");
            return result;
        } catch (Exception e) {
            return previewError("Náhľad sa nepodarilo pripraviť: " + safeError(e));
        }
    }

    private static String extractTag(String html, String tag) {
        Matcher matcher = Pattern.compile("(?is)<" + tag + "\\b[^>]*>.*?</" + tag + "\\s*>").matcher(html == null ? "" : html);
        return matcher.find() ? matcher.group() : "";
    }

    private static String addMainId(String main, String id) {
        if (main == null || main.isEmpty()) return "";
        int end = main.indexOf('>');
        if (end < 0) return main;
        String opening = main.substring(0, end);
        if (Pattern.compile("(?i)\\bclass=\"").matcher(opening).find()) {
            opening = opening.replaceFirst("(?i)\\bclass=\"([^\"]*)\"",
                    "class=\"$1 vision-preview-page\"");
        } else {
            opening += " class=\"vision-preview-page\"";
        }
        if (!Pattern.compile("(?i)\\bid=\"").matcher(opening).find())
            opening += " id=\"" + id + "\"";
        return opening + main.substring(end);
    }

    private static String rewritePreviewLinks(String html) {
        return html.replace("href=\"index.html\"", "href=\"#preview-home\"")
                .replace("href=\"menu.html\"", "href=\"#preview-menu\"")
                .replace("href=\"galeria.html\"", "href=\"#preview-gallery\"")
                .replace("href=\"kontakt.html\"", "href=\"#preview-contact\"");
    }

    private static String inlineLocalAssets(File project, String html) throws Exception {
        Matcher matcher = Pattern.compile("(?i)src=\"assets/([a-z0-9._-]+)\"").matcher(html);
        StringBuffer out = new StringBuffer();
        Map<String, String> cache = new LinkedHashMap<>();
        int budget = 0;
        File assets = new File(project, "assets").getCanonicalFile();
        ensureChild(project, assets);
        while (matcher.find()) {
            String name = matcher.group(1);
            String uri = cache.get(name);
            if (uri == null) {
                File asset = new File(assets, name).getCanonicalFile();
                ensureChild(assets, asset);
                if (!asset.isFile()) {
                    String replacement = "src=\"#\"";
                    matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
                    continue;
                }
                long size = asset.length();
                if (size > 65536 || budget + size > 160000) {
                    String stem = name.replaceFirst("(?i)\\.[a-z0-9]+$", "");
                    File placeholder = new File(assets, stem + ".svg").getCanonicalFile();
                    ensureChild(assets, placeholder);
                    if (placeholder.isFile() && placeholder.length() <= 65536) asset = placeholder;
                }
                byte[] bytes = readBytes(asset, 65536);
                String ext = extension(asset.getName());
                String mime = "svg".equals(ext) ? "image/svg+xml"
                        : "webp".equals(ext) ? "image/webp"
                        : "png".equals(ext) ? "image/png"
                        : ("jpg".equals(ext) || "jpeg".equals(ext)) ? "image/jpeg" : "";
                if (mime.isEmpty()) uri = "#";
                else {
                    budget += bytes.length;
                    uri = "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes);
                }
                cache.put(name, uri);
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement("src=\"" + uri + "\""));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static byte[] readBytes(File file, int maxBytes) throws Exception {
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() + n > maxBytes) throw new IllegalStateException("Preview asset too large.");
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String previewError(String message) {
        return "<!doctype html><html lang=\"sk\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>VISION Preview</title></head><body style=\"font:16px Arial;background:#101820;color:#eef;padding:24px\"><h1>VISION Preview</h1><p>" + escape(message) + "</p></body></html>";
    }

    public static String report(Result result) {
        if (result==null) return "No website project result.";
        StringBuilder out=new StringBuilder(result.message);
        if (!result.projectId.isEmpty()) out.append("\nProject: ").append(result.projectId);
        if (!result.relativePath.isEmpty()) out.append("\nEntry: ").append(result.relativePath);
        if (result.bytes>0) out.append("\nSize: ").append(result.bytes).append(" bytes");
        for(String check:result.checks) out.append("\n").append(check);
        return out.toString();
    }

    private static String menuPage(String name,String type,WebsiteDesignSystem.Theme theme,List<String> items,boolean sample,boolean prices) {
        boolean food=StudioComponents.food(type);
        String label=food?"Menu":StudioComponents.lodging(type)?"Pobyty":"Ponuka";
        return pageStart(label+" | "+name,label+" — "+name,theme)+StudioComponents.header(name,type,"menu.html")
                +"<main class=\"inner-page\"><div class=\"section-label\">01 / "+escape(name)+"</div><h1>"+label+"</h1>"
                +(prices?"<h2 class=\"price-list\">Cenník</h2>":"")+(sample?StudioBrief.sampleNotice():"")+StudioComponents.offers(items,items.size(),food,true,StudioBrief.pizza(type))
                +"<p class=\"honesty-note\">"+(food?"Ceny, alergény a dostupnosť si overte u obsluhy.":"Ceny a dostupnosť si overte pri kontakte.")+"</p></main>"+footer(name)+pageEnd();
    }

    private static String galleryPage(String name,String type,WebsiteDesignSystem.Theme theme) {
        String[] ids={"food-01","food-02","interior","gallery-01","gallery-02","hero"};
        String[] captions=StudioBrief.pizza(type)?new String[]{"Margherita","Diavola","Pizza v peci","Bianca","Detail pizze","Pizza s bazalkou"}:StudioComponents.food(type)?new String[]{"Podpisová špecialita","Čerstvé detaily","Atmosféra miesta","Zákulisie","Moment, na ktorom záleží","Náš príbeh"}:new String[]{"Ponuka","Detail","Priestor","Zákulisie","Inšpirácia","Náš príbeh"};
        StringBuilder tiles=new StringBuilder();
        for(int i=0;i<ids.length;i++) tiles.append("<figure class=\"gallery-item\"><img src=\"assets/").append(ids[i]).append(".svg\" alt=\"").append(escape(captions[i]+" — ilustračný vizuál, nahraďte autentickou fotografiou.")).append("\" data-vision-asset-id=\"").append(ids[i]).append("\" loading=\"lazy\" decoding=\"async\"><figcaption><span>0").append(i+1).append(" / 06</span>").append(captions[i]).append("</figcaption></figure>");
        return pageStart("Galéria | "+name,"Galéria a fotografie — "+name,theme)
                +StudioComponents.header(name,type,"galeria.html")+"<main class=\"inner-page\"><div class=\"section-label\">02 / GALÉRIA</div><h1>Malé detaily.<br><i>Veľký dojem.</i></h1><p class=\"page-lead\">Vizuály sú dočasné lokálne ilustrácie. Nahraďte ich vlastnými alebo riadne licencovanými fotografiami.</p><div class=\"gallery-grid\">"+tiles+"</div></main>"+footer(name)+pageEnd();
    }

    private static String contactPage(String name,String type,WebsiteDesignSystem.Theme theme,
                                      String contact,String address,String hours,boolean booking) {
        String email="",phone=""; Matcher em=EMAIL.matcher(contact); if(em.find()) email=em.group();
        Matcher pm=PHONE.matcher(contact); if(pm.find()) phone=pm.group().trim();
        StringBuilder detail=new StringBuilder();
        if(booking){
            String href=contact.contains("@")?"mailto:"+contact+"?subject=Rezervacia":"tel:"+contact.replaceAll("[^0-9+]","");
            detail.append("<section class=\"contact-card booking-request\"><h2>Žiadosť o rezerváciu</h2>"
                +"<p>Uveďte požadovaný termín. Rezervácia platí až po potvrdení prevádzkou.</p>"
                +"<a class=\"button button-primary\" href=\""+escape(href)+"\">"+(contact.contains("@")?"Napísať e-mail":"Zavolať")+"</a></section>");
        }
        if(!phone.isEmpty()) detail.append(contactCard("TELEFÓN",escape(phone),"tel:"+escape(phone.replaceAll("[^0-9+]",""))));
        if(!email.isEmpty()) detail.append(contactCard("E-MAIL",escape(email),"mailto:"+escape(email)));
        if(!address.trim().isEmpty()) detail.append(contactCard("ADRESA",escape(address),""));
        if(!hours.trim().isEmpty()) detail.append(contactCard("OTVÁRACIE HODINY",escape(hours),""));
        if(email.isEmpty() && phone.isEmpty()) detail.append(contactCard("KONTAKT",escape(contact),""));
        return pageStart("Kontakt | "+name,"Kontaktné informácie — "+name,theme)
                +StudioComponents.header(name,type,"kontakt.html")+"<main class=\"inner-page contact-page\"><div class=\"section-label\">03 / KONTAKT</div><h1>Budeme radi,<br><i>keď sa ozvete.</i></h1><p class=\"page-lead\">"+escape(name)+" — všetky kontaktné údaje musia byť potvrdené prevádzkou.</p><div class=\"contact-layout\"><div class=\"contact-details\">"+detail+"</div><div class=\"contact-aside\"><span class=\"aside-mark\">✳</span><h2>Tešíme sa<br><i>na vás.</i></h2><p>Dostupnosť a termín si potvrďte priamo s prevádzkou.</p></div></div></main>"+footer(name)+pageEnd();
    }

    private static String pageStart(String title,String description,WebsiteDesignSystem.Theme theme) {
        return "<!doctype html><html lang=\"sk\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><meta name=\"description\" content=\""+escape(description)+"\"><meta name=\"theme-color\" content=\""+theme.background+"\"><title>"+escape(title)+"</title><link rel=\"stylesheet\" href=\"styles.css\"></head><body>";
    }
    private static String pageEnd(){return "</body></html>";}
    private static String footer(String name) {
        return "<footer class=\"site-footer\"><span>© "+escape(name)+"</span><span>VIZUÁLNY NÁVRH · PRED ZVEREJNENÍM DOPLŇTE REÁLNE ÚDAJE</span><a href=\"index.html\">SPÄŤ NA DOMOV ↑</a></footer>";
    }
    private static String contactCard(String title,String value,String href) {
        String body=href.isEmpty()?"<span class=\"contact-value\">"+value+"</span>":"<a class=\"contact-value\" href=\""+href+"\">"+value+"</a>";
        return "<article class=\"contact-card\"><span class=\"kicker\">"+title+"</span>"+body+"</article>";
    }

    private static String buildCss(WebsiteDesignSystem.Theme theme) {
        return "@charset \"UTF-8\";\n"+theme.cssVariables()
                +"*{box-sizing:border-box}html{scroll-behavior:smooth}body{margin:0;background:var(--bg);color:var(--text);font-family:var(--font-body);line-height:1.6}a{color:inherit;text-decoration:none}img{display:block;width:100%;height:100%;object-fit:cover}.site-header{height:92px;max-width:var(--max-width);margin:auto;padding:0 34px;display:flex;align-items:center;gap:20px;border-bottom:1px solid var(--line)}.brand{display:flex;align-items:center;gap:12px;font-weight:800;letter-spacing:-.03em;font-size:17px;white-space:nowrap;flex-shrink:0}.brand small{display:block;color:var(--muted);font-size:9px;letter-spacing:.18em;text-transform:uppercase;font-weight:600;margin-top:1px}.brand-mark{width:42px;height:42px;display:grid;place-items:center;background:var(--accent);color:#17130d;border-radius:50%;font-family:var(--font-display);font-size:17px}.desktop-nav{margin-left:auto;display:flex;gap:22px;font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:var(--muted);white-space:nowrap}.desktop-nav a{padding:9px 0}.desktop-nav a.active,.desktop-nav a:hover{color:var(--text)}a:focus-visible,summary:focus-visible{outline:2px solid var(--accent);outline-offset:4px;border-radius:4px}.header-cta{font-size:10px;letter-spacing:.08em;text-transform:uppercase;border:1px solid var(--line);padding:13px 15px;border-radius:99px;flex-shrink:0;white-space:nowrap;margin-left:18px}.header-cta span{color:var(--accent);margin-left:8px}.mobile-menu{display:none;position:relative;margin-left:auto}.mobile-menu summary{list-style:none;cursor:pointer;font-size:25px}.mobile-menu summary::-webkit-details-marker{display:none}.mobile-menu-panel{position:absolute;right:0;top:45px;min-width:190px;background:var(--surface);border:1px solid var(--line);border-radius:12px;padding:12px;display:grid;gap:12px;z-index:20;box-shadow:0 18px 45px rgba(0,0,0,.35)}.mobile-menu-panel a{font-size:12px;letter-spacing:.1em;text-transform:uppercase;padding:7px 10px}.hero{max-width:var(--max-width);margin:auto;padding:82px 34px 92px;display:grid;grid-template-columns:1.04fr .96fr;gap:7%;align-items:center;min-height:660px}.hero-copy{padding:20px 0}.eyebrow,.section-label,.kicker{font-size:10px;font-weight:700;letter-spacing:.19em;text-transform:uppercase;color:var(--muted)}.eyebrow{display:flex;align-items:center;gap:11px}.eyebrow span,.note-dot{width:7px;height:7px;background:var(--accent);border-radius:50%;display:inline-block}.hero h1,.inner-page h1{font-family:var(--font-display);font-weight:400;font-size:clamp(54px,7vw,100px);line-height:.98;letter-spacing:-.055em;margin:28px 0}.hero h1 i,.inner-page h1 i,.section h2 i,.story-copy h2 i,.final-cta h2 i,.contact-aside h2 i{color:var(--accent);font-weight:400}.hero-desc,.page-lead{max-width:510px;color:var(--muted);font-size:16px;line-height:1.9}.hero-actions{display:flex;align-items:center;gap:27px;margin-top:32px;flex-wrap:wrap}.button{display:inline-flex;align-items:center;gap:28px;border-radius:99px;padding:17px 23px;font-size:11px;font-weight:800;letter-spacing:.1em;text-transform:uppercase}.button-primary{background:var(--accent);color:#1a1711}.button span{font-size:16px}.text-link,.underlined-link{font-size:12px;border-bottom:1px solid var(--line);padding-bottom:7px}.text-link span,.underlined-link span{color:var(--accent);margin-left:10px}.hero-note{margin-top:52px;color:var(--muted);font-size:9px;letter-spacing:.15em}.hero-note span{margin:0 10px}.media-frame{position:relative;overflow:hidden;background:var(--surface-2)}.hero-media{height:510px;border-radius:var(--radius);box-shadow:0 32px 80px rgba(0,0,0,.25)}.hero-media img{transition:transform .8s ease}.hero-media:hover img{transform:scale(1.035)}.media-index,.media-caption{position:absolute;background:rgba(12,13,12,.72);color:#fff;font-size:9px;letter-spacing:.16em;padding:10px 13px}.media-index{top:18px;left:18px}.media-caption{bottom:18px;right:18px}.ticker{overflow:hidden;border-top:1px solid var(--line);border-bottom:1px solid var(--line);white-space:nowrap;padding:18px;text-align:center;color:var(--muted);letter-spacing:.15em;font-size:10px}.ticker b{color:var(--accent);margin:0 20px}.section{max-width:var(--max-width);margin:auto;padding:112px 34px}.intro-grid{display:grid;grid-template-columns:1fr .75fr;gap:10%;align-items:end;margin-top:30px}.section h2,.story-copy h2,.final-cta h2,.contact-aside h2{font-family:var(--font-display);font-weight:400;font-size:clamp(42px,5vw,68px);line-height:1.02;letter-spacing:-.04em;margin:0}.intro-grid p{color:var(--muted);font-size:16px;line-height:1.9;margin:0 0 24px}.section-top{display:flex;justify-content:space-between;align-items:end;margin-bottom:42px}.section-top h2{margin-top:20px}.menu-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:22px}.menu-card{border:1px solid var(--line);background:var(--surface);overflow:hidden;border-radius:var(--radius)}.menu-image{height:218px;position:relative;background:var(--surface-2)}.menu-number{position:absolute;bottom:15px;left:15px;background:var(--bg);color:var(--text);padding:7px 10px;font-size:9px;letter-spacing:.1em}.menu-copy{padding:25px}.menu-copy h3{font-family:var(--font-display);font-size:27px;font-weight:400;line-height:1.1;margin:13px 0}.menu-copy p{color:var(--muted);font-size:13px;min-height:42px;line-height:1.7}.menu-meta{display:flex;justify-content:space-between;align-items:center;border-top:1px solid var(--line);padding-top:17px;margin-top:19px}.menu-meta strong{font-size:12px;color:var(--accent);letter-spacing:.05em}.menu-meta span{font-size:9px;letter-spacing:.13em;color:var(--muted)}.story-band{display:grid;grid-template-columns:1fr 1fr;background:var(--surface);min-height:470px}.story-image{min-height:470px}.story-copy{padding:80px clamp(35px,8vw,110px);align-self:center}.story-copy h2{margin:24px 0}.story-copy p{color:var(--muted);line-height:1.85;font-size:14px;margin-bottom:26px}.button-light{background:var(--text);color:var(--bg)}.final-cta{text-align:center}.final-cta h2{margin:25px 0}.final-cta p{max-width:520px;margin:0 auto 30px;color:var(--muted);line-height:1.8}.site-footer{max-width:var(--max-width);margin:auto;padding:28px 34px 36px;border-top:1px solid var(--line);display:flex;justify-content:space-between;gap:20px;align-items:center;color:var(--muted);font-size:9px;letter-spacing:.12em}.site-footer a{color:var(--accent)}.inner-page{max-width:var(--max-width);margin:auto;padding:90px 34px 120px}.inner-page h1{margin-top:25px}.inner-page .page-lead{margin-bottom:52px}.menu-grid-large{margin-top:50px}.menu-grid-large .menu-image{height:250px}.honesty-note{color:var(--muted);font-size:11px;margin-top:30px}.gallery-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:25px}.gallery-item{margin:0}.gallery-item img{height:340px;background:var(--surface-2);border-radius:var(--radius)}.gallery-item figcaption{display:flex;justify-content:space-between;gap:10px;padding:14px 2px;color:var(--text);font-family:var(--font-display);font-size:21px}.gallery-item figcaption span{color:var(--muted);font:10px var(--font-body);letter-spacing:.1em}.contact-layout{display:grid;grid-template-columns:1fr .8fr;gap:8%;margin-top:55px}.contact-details{display:grid;gap:13px}.contact-card{padding:24px;border:1px solid var(--line);background:var(--surface);border-radius:var(--radius)}.contact-value{display:block;margin-top:9px;font-family:var(--font-display);font-size:22px}.contact-aside{background:var(--surface);padding:48px;border-radius:var(--radius);align-self:start}.aside-mark{color:var(--accent);font-size:33px}.contact-aside h2{font-size:40px;margin:22px 0}.contact-aside p{color:var(--muted);font-size:13px;line-height:1.9}.media-frame img{object-fit:cover}.media-frame img[src$='.svg']{object-fit:cover}@media(max-width:900px){.hero{grid-template-columns:1fr;gap:45px;padding-top:55px;min-height:auto}.hero-media{height:420px}.hero-copy{max-width:700px}.intro-grid{grid-template-columns:1fr;gap:25px}.menu-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.story-band{grid-template-columns:1fr}.story-image{min-height:360px}.story-copy{padding:60px 34px}.contact-layout{grid-template-columns:1fr}.site-header{gap:14px;padding:0 24px}.desktop-nav{gap:14px;font-size:10px}.header-cta{font-size:9px;padding:10px 11px}}\n"
                +"@media(max-width:760px){.desktop-nav,.header-cta{display:none}.mobile-menu{display:block}.site-header{height:76px;padding:0 18px;gap:10px}.brand{font-size:15px}.hero{padding:43px 20px 60px;gap:28px}.hero h1,.inner-page h1{font-size:clamp(47px,13vw,68px);margin:23px 0}.hero-desc,.page-lead{font-size:14px}.hero-media{height:330px}.hero-note{margin-top:32px}.section{padding:75px 20px}.section-top{align-items:start;gap:25px;flex-direction:column}.section h2,.story-copy h2,.final-cta h2{font-size:44px}.menu-grid{grid-template-columns:1fr}.menu-image,.menu-grid-large .menu-image{height:240px}.story-image{min-height:280px}.story-copy{padding:52px 22px}.final-cta{padding-top:75px;padding-bottom:80px}.site-footer{padding:24px 20px;flex-direction:column;align-items:flex-start}.inner-page{padding:62px 20px 85px}.gallery-grid{grid-template-columns:1fr;gap:28px}.gallery-item img{height:280px}.gallery-item figcaption{font-size:19px}.contact-aside{padding:32px 24px}.contact-aside h2{font-size:34px}.hero-actions{gap:18px}}\n"
                +"@media(prefers-reduced-motion:reduce){html{scroll-behavior:auto}.hero-media img{transition:none}.hero-media:hover img{transform:none}}\n";
    }

    private static String projectManifest(String id,String name,String type,String style,StudioComponents.Layout layout) {
        return "{\"kind\":\"VISION_WEBSITE_PROJECT\",\"schema\":1,\"project_id\":\""+json(id)+"\",\"name\":\""+json(name)+"\",\"type\":\""+json(type)+"\",\"design_system\":\""+json(style)+"\",\"home_blocks\":"+layout.json()+",\"pages\":[\"index.html\",\"menu.html\",\"galeria.html\",\"kontakt.html\"],\"publish_state\":\"draft\",\"generated_by\":\"VISION CREATIVE STUDIO\"}";
    }
    private static String readme(String name,String id) {
        return "# "+name+" — VISION Website Project\n\n"
                +"Projekt: `"+id+"`\n\n"
                +"## Stránky\n- `index.html` – úvodná stránka\n- `menu.html` – ponuka\n- `galeria.html` – galéria\n- `kontakt.html` – kontakty\n- `styles.css` – spoločný dizajnový systém\n- `asset-manifest.json` – požiadavky na fotografie a ich licenčné metadáta\n\n"
                +"## Pred publikovaním\n1. Nahraďte súbory v `assets/` skutočnými fotografiami podniku.\n"
                +"2. Doplňte potvrdené ceny, kontakty, adresu a otváracie hodiny.\n"
                +"3. Rezervácie a objednávky pripojte k skutočnému backendu.\n"
                +"4. Skontrolujte licencie a atribúciu každej fotografie.\n"
                +"5. Spustite VISION Website QA a vizuálny test v prehliadači.\n\n"
                +"Tento projekt je lokálny koncept a nie je automaticky publikovaný.\n";
    }
    private static String assetReadme() {
        return "# VISION Asset Folder\n\n"
                +"SVG súbory v tomto priečinku sú vlastné dočasné vizuálne placeholdery, nie fotografie.\n"
                +"Nahraďte ich autentickými fotografiami alebo fotografiami získanými v súlade s licenciou.\n"
                +"Po výmene zachovajte názvy súborov alebo aktualizujte `asset-manifest.json`.\n";
    }

    private static List<String> parseItems(String text) {
        List<String> out=new ArrayList<>();
        if(text!=null) for(String part:text.split("[;\\n]")) {
            String value=part.trim(); if(!value.isEmpty()) out.add(value.length()>180?value.substring(0,180):value);
            if(out.size()>=24) break;
        }
        return out;
    }
    static String initials(String name) {
        String[] parts=name.trim().split("\\s+"); StringBuilder s=new StringBuilder();
        for(int i=0;i<parts.length&&i<2;i++) if(!parts[i].isEmpty()) s.append(parts[i].substring(0,parts[i].offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT));
        return s.length()==0?"V":s.toString();
    }
    static String escape(String s) {
        if(s==null)return "";
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
                .replace("\"","&quot;").replace("'","&#39;");
    }
    private static String json(String s) {
        if(s==null)return "";
        return s.replaceAll("[\\p{Cntrl}&&[^\\r\\n]]"," ").replace("\\","\\\\").replace("\"","\\\"").replace("\r","\\r").replace("\n","\\n");
    }
    private static String slug(String s) {
        String v=Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT);
        v=v.replaceAll("[^a-z0-9]+","-").replaceAll("^-+|-+$","");
        if(v.isEmpty())v="vision-project"; return v.length()>60?v.substring(0,60):v;
    }
    private static String uniqueProjectId(File parent,String base) {
        String id=base; int suffix=2;
        while(new File(parent,id).exists() && suffix<10000) id=base+"-"+(suffix++);
        return id;
    }
    static void write(File root,String name,String content) throws Exception {
        File output=new File(root,name).getCanonicalFile(); ensureChild(root.getCanonicalFile(),output);
        File temp=new File(root,name+".tmp").getCanonicalFile(); ensureChild(root.getCanonicalFile(),temp);
        byte[] bytes=content.getBytes(StandardCharsets.UTF_8);
        try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);out.flush();out.getFD().sync();}
        if(!temp.renameTo(output)){temp.delete();throw new IllegalStateException("Cannot commit "+name);}
    }
    static String read(File file) throws Exception {
        try(FileInputStream in=new FileInputStream(file); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[4096]; int n; while((n=in.read(buffer))!=-1){out.write(buffer,0,n);if(out.size()>MAX_PROJECT_BYTES)throw new IllegalStateException("Project file too large");}
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    private static long folderBytes(File dir) {
        long total=0; File[] files=dir.listFiles(); if(files==null)return 0;
        for(File f:files) total+=f.isDirectory()?folderBytes(f):f.length(); return total;
    }
    private static void deleteTree(File file) {
        if(file==null||!file.exists())return;
        if(file.isDirectory()){File[] children=file.listFiles();if(children!=null)for(File c:children)deleteTree(c);}
        file.delete();
    }
    private static void ensureChild(File parent,File child) throws Exception {
        String p=parent.getCanonicalPath(), c=child.getCanonicalPath();
        if(!c.startsWith(p+File.separator))throw new SecurityException("Unsafe project path rejected.");
    }
    private static boolean imagesHaveAlt(String html) {
        Matcher images = Pattern.compile("(?is)<img\\b([^>]*)>").matcher(html);
        while (images.find()) {
            Matcher alt = Pattern.compile("(?is)\\balt\\s*=\\s*[\"']([^\"']*)[\"']").matcher(images.group(1));
            if (!alt.find() || alt.group(1).trim().isEmpty()) return false;
        }
        return true;
    }

    private static void addLocalReferenceChecks(File project, String page,
                                                String html, List<String> checks) throws Exception {
        Matcher refs = Pattern.compile("(?is)(?:href|src)\\s*=\\s*[\"']([^\"']+)[\"']").matcher(html);
        while (refs.find()) {
            String ref = refs.group(1).trim();
            if (ref.isEmpty() || ref.startsWith("#") || ref.startsWith("mailto:")
                    || ref.startsWith("tel:")) continue;
            if (ref.startsWith("//") || ref.startsWith("http:") || ref.startsWith("https:")
                    || ref.startsWith("javascript:")) {
                add(checks, page + " has no external embedded reference: " + ref, false);
                continue;
            }
            String path = ref.split("[?#]", 2)[0];
            File target = new File(project, path).getCanonicalFile();
            ensureChild(project, target);
            add(checks, page + " local reference exists: " + path, target.isFile());
        }
    }

    private static boolean hasTag(String html,String tag) {
        return Pattern.compile("(?is)<"+tag+"\\b[^>]*>\\s*.+?</"+tag+"\\s*>").matcher(html).find();
    }
    private static boolean containsAny(String text,String... values) {
        for(String value:values)if(text.contains(value))return true;return false;
    }
    private static void add(List<String> checks,String label,boolean pass){checks.add((pass?"PASS: ":"FAIL: ")+label);}
    private static Result failure(String message){return new Result(false,"","",0,Collections.<String>emptyList(),0,1,message);}
    private static String clip(String value,int max){if(value==null)return "";return value.length()>max?value.substring(0,max):value;}
    private static String safeError(Exception e) {
        String message=e==null||e.getMessage()==null?"":e.getMessage();
        message=message.replaceAll("[\\r\\n\\t]+"," ").trim();
        return (e==null?"Exception":e.getClass().getSimpleName())+(message.isEmpty()?"":": "+clip(message,160));
    }
}
