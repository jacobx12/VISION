package sk.vision.assistant;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import static sk.vision.assistant.WebsiteProjectEngine.escape;

/** Fixed, offline component registry. A future editor can reorder these keys without injecting HTML. */
public final class StudioComponents {
    private StudioComponents() {}
    public enum Block { HERO, STRIP, INTRO, OFFERS, GALLERY, VISIT, CONTACT }

    public static final class Layout {
        public final List<Block> blocks;
        public Layout(Block... order) {
            if (order==null || order.length==0 || order[0]!=Block.HERO)
                throw new IllegalArgumentException("The first block must be HERO");
            List<Block> copy=new ArrayList<>();
            for(Block b:order) {
                if(b==null || copy.contains(b)) throw new IllegalArgumentException("Invalid or repeated block");
                copy.add(b);
            }
            blocks=Collections.unmodifiableList(copy);
        }
        String json() {
            StringBuilder out=new StringBuilder("[");
            for(Block b:blocks) {
                if(out.length()>1) out.append(',');
                out.append('"').append(key(b)).append('"');
            }
            return out.append(']').toString();
        }
    }

    private static String key(Block b) { return b.name().toLowerCase(Locale.ROOT); }
    static boolean food(String type) {
        String v=type==null?"":type.toLowerCase(Locale.ROOT);
        return StudioBrief.pizza(v) || v.contains("reštaur") || v.contains("restaurant")
            || v.contains("bistro") || v.contains("cafe") || v.contains("kavia") || v.contains("café");
    }
    static boolean lodging(String type) {
        String v=type.toLowerCase(Locale.ROOT);
        return v.contains("hotel") || v.contains("penzión") || v.contains("ubytovan") || v.contains("apartmán");
    }
    private static String offerName(String type) {
        return StudioBrief.pizza(type)?"Pizza menu":food(type)?"Menu":lodging(type)?"Pobyty":"Ponuka";
    }
    public static Layout suggest(WebsiteProjectEngine.Spec s) {
        List<Block> order=new ArrayList<>();
        order.add(Block.HERO);
        if (!s.itemsText.isEmpty()) order.add(Block.STRIP);
        if (lodging(s.type)) order.add(Block.GALLERY);
        if (food(s.type)) order.add(Block.OFFERS);
        if (!s.description.isEmpty()) order.add(Block.INTRO);
        if (!food(s.type)) order.add(Block.OFFERS);
        if (!lodging(s.type)) order.add(Block.GALLERY);
        if (!s.address.isEmpty() || !s.openingHours.isEmpty()) order.add(Block.VISIT);
        order.add(Block.CONTACT);
        return new Layout(order.toArray(new Block[0]));
    }

    static String header(String name,String type,String active) {
        String[] files={"index.html","menu.html","galeria.html","kontakt.html"};
        String[] labels={"Domov",offerName(type),"Galéria","Kontakt"};
        StringBuilder links=new StringBuilder();
        for(int i=0;i<files.length;i++) {
            links.append("<a href=\"").append(files[i]).append("\"");
            if(active.equals(files[i])) links.append(" class=\"active\" aria-current=\"page\"");
            links.append(">").append(labels[i]).append("</a>");
        }
        return "<header class=\"site-header\"><a class=\"brand\" href=\"index.html\"><span class=\"brand-mark\" aria-hidden=\"true\">"
            +escape(WebsiteProjectEngine.initials(name))+"</span><span>"+escape(name)+"<small>"+escape(type)+"</small></span></a>"
            +"<nav class=\"desktop-nav\" aria-label=\"Hlavná navigácia\">"+links+"</nav>"
            +"<a class=\"header-cta\" href=\"kontakt.html\">"+(StudioBrief.pizza(type)?"Kontakt":food(type)?"Rezervovať stôl":"Kontaktovať")+"</a>"
            +"<details class=\"mobile-menu\"><summary aria-label=\"Navigácia\">☰</summary>"
            +"<nav aria-label=\"Mobilná navigácia\" class=\"mobile-menu-panel\">"+links+"</nav></details></header>";
    }

    static String home(WebsiteProjectEngine.Spec s,String type,List<String> items,Layout layout) {
        StringBuilder out=new StringBuilder("<main>");
        boolean food=food(type), rooms=lodging(type);
        String label=offerName(type);
        for(Block block:layout.blocks) {
            String cls,content;
            switch(block) {
                case HERO:
                    cls="hero";
                    String primary=s.prices?"Pozrieť cenník":StudioBrief.pizza(type)?"Pizza menu":food?"Pozrieť menu":rooms?"Preskúmať pobyty":"Pozrieť ponuku";
                    String summary=s.description;
                    if(StudioBrief.pizza(type)&&summary.isEmpty())summary="Od klasickej Margherity po pikantnú Diavolu. Vyberte si svoju pizzu.";
                    if(StudioBrief.pizza(type)&&s.description.isEmpty()&&!s.itemsText.isEmpty())summary="Pozrite si ponuku pizze a vyberte si svoju obľúbenú kombináciu.";
                    if(layout.blocks.contains(Block.INTRO)) {
                        int cut=summary.indexOf(". ");
                        if(cut>0 && cut<160) summary=summary.substring(0,cut+1);
                        else if(summary.length()>160) summary=summary.substring(0,summary.offsetByCodePoints(0,Math.min(120,summary.codePointCount(0,summary.length()))))+"…";
                    }
                    content="<div class=\"hero-copy\"><p class=\"eyebrow\"><span></span>"+escape(type)+"</p><h1>"+escape(s.name)+"</h1>"
                        +(summary.isEmpty()?"":"<p class=\"hero-desc\">"+escape(summary)+"</p>")
                        +"<div class=\"hero-actions\"><a class=\"button button-primary\" href=\"menu.html\">"+primary+"</a>"
                        +"<a class=\"text-link\" href=\"kontakt.html\">"+(s.booking?"Požiadať o rezerváciu":food||rooms?"Naplánovať návštevu":"Napísať nám")+"</a></div></div>"
                        +"<div class=\"hero-media media-frame\">"+image("hero","Úvodný motív pre "+s.name,false)+"</div>";
                    break;
                case STRIP:
                    cls="ticker";
                    StringBuilder names=new StringBuilder();
                    for(int i=0;i<Math.min(4,items.size());i++) {
                        if(i>0) names.append("<b aria-hidden=\"true\">/</b>");
                        names.append("<span>").append(escape(SiteBuilder.parseItem(items.get(i))[0])).append("</span>");
                    }
                    content=names.length()==0?label:names.toString();
                    break;
                case INTRO:
                    cls="section intro-section";
                    content="<div class=\"section-label\">O nás</div><div class=\"intro-grid\"><h2>"+escape(s.name)+"</h2>"
                        +"<div><p>"+escape(s.description)+"</p><a class=\"underlined-link\" href=\"kontakt.html\">Kontakt</a></div></div>";
                    break;
                case OFFERS:
                    cls="section featured-section";
                    content="<div class=\"section-top\"><h2>"+(s.prices?"Cenník":food?"Výber z menu":label)+"</h2>"
                        +"<a class=\"underlined-link\" href=\"menu.html\">Zobraziť všetko</a></div>"
                        +(StudioBrief.pizza(type)&&s.itemsText.isEmpty()?StudioBrief.sampleNotice():"")+offers(items,3,food,false,StudioBrief.pizza(type));
                    break;
                case GALLERY:
                    cls="story-band";
                    content="<div class=\"story-image media-frame\">"+image("interior","Ilustrácia prostredia",true)+"</div>"
                        +"<div class=\"story-copy\"><div class=\"section-label\">Galéria</div><h2>"
                        +(food?"Pri našom stole":rooms?"Kde budete bývať":"Pohľad do zákulisia")
                        +"</h2><a class=\"button button-light\" href=\"galeria.html\">Otvoriť galériu</a></div>";
                    break;
                case VISIT:
                    cls="section visit";
                    content="<h2>Návšteva</h2><dl>"+field("Adresa",s.address)+field("Otváracie hodiny",s.openingHours)
                        +"</dl><a class=\"underlined-link\" href=\"kontakt.html\">Kontaktné údaje</a>";
                    break;
                case CONTACT:
                    cls="section final-cta";
                    content="<h2>"+(StudioBrief.pizza(type)?"Máte chuť na pizzu?":food?"Máte záujem o stôl?":rooms?"Kedy chcete prísť?":"Máte otázku?")+"</h2>"
                        +"<a class=\"button button-primary\" href=\"kontakt.html\">Spojte sa s nami</a>";
                    break;
                default: throw new AssertionError(block);
            }
            out.append("<section class=\"").append(cls).append("\" data-vision-block=\"")
                .append(key(block)).append("\">").append(content).append("</section>");
        }
        return out.append("</main>").toString();
    }

    private static String field(String title,String value) {
        return value.isEmpty()?"":"<div><dt>"+title+"</dt><dd>"+escape(value)+"</dd></div>";
    }
    private static String image(String id,String alt,boolean lazy) {
        return "<img src=\"assets/"+id+".svg\" alt=\""+escape(alt)+"\" data-vision-asset-id=\""+id+"\""
            +(lazy?" loading=\"lazy\" decoding=\"async\"":"")+">";
    }
    static String offers(List<String> items,int limit,boolean food,boolean full,boolean pizza) {
        StringBuilder cards=new StringBuilder();
        for(int i=0;i<Math.min(items.size(),limit);i++) {
            String[] item=SiteBuilder.parseItem(items.get(i));
            String id=Arrays.asList("food-01","food-02",pizza?"gallery-01":"interior").get(i%3);
            String n=String.format(Locale.ROOT,"%02d",i+1);
            String heading=full?"h2":"h3";
            cards.append("<article class=\"menu-card\"><div class=\"menu-image\">")
                .append(image(id,"Ilustrácia k položke "+item[0],true)).append("<span class=\"menu-number\">").append(n)
                .append("</span></div><div class=\"menu-copy\"><").append(heading).append(">").append(escape(item[0]))
                .append("</").append(heading).append(">");
            if(!item[1].isEmpty()) cards.append("<p>").append(escape(item[1])).append("</p>");
            cards.append("<div class=\"menu-meta\"><strong>").append(item[2].isEmpty()?"Cena neuvedená":escape(item[2]))
                .append("</strong><a href=\"kontakt.html\" aria-label=\"Kontakt k položke ").append(escape(item[0]))
                .append("\">").append(food?"Kontakt":"Mám záujem").append("</a></div></div></article>");
        }
        if(cards.length()==0) cards.append("<p class=\"menu-card menu-copy\">Ponuku pripravujeme.</p>");
        return "<div class=\"menu-grid"+(full?" menu-grid-large":"")+"\">"+cards+"</div>";
    }

    static String css() {
        return ".brand{flex-shrink:1}.brand>*{min-width:0}.site-header,.desktop-nav,.brand,.hero-actions,.menu-meta,.site-footer,.eyebrow{gap:0}"
            +".brand-mark{margin-right:12px}.desktop-nav a+a{margin-left:18px}.eyebrow span{margin-right:10px}"
            +".hero-actions{margin-top:22px}.hero-actions a{margin:10px 20px 0 0}.mobile-menu summary{padding:6px 10px}"
            +".button-primary:after,.button-light:after{content:'';height:6px;width:6px;border:solid currentColor;border-width:2px 2px 0 0;transform:rotate(45deg);margin-left:14px;flex:none}"
            +".ticker{white-space:normal;line-height:2}.ticker span{display:inline-block;max-width:100%;vertical-align:middle}"
            +".visit{border-bottom:1px solid var(--line)}.visit dl{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(240px,100%),1fr));gap:22px;margin:32px 0}"
            +".visit dt{color:var(--muted);font-size:13px}.visit dd{margin:8px 0;white-space:pre-line;font-size:20px}"
            +".menu-copy h2{font:400 27px/1.1 var(--font-display);margin:13px 0}.menu-meta a{font-size:13px;text-decoration:underline;padding:10px 0 10px 8px}"
            +".story-copy .button,.final-cta .button{margin-top:30px}.site-footer>*{padding:6px 4px;overflow-wrap:anywhere}"
            +".hero-copy,.intro-grid>*,.contact-layout>*,.story-band>*{min-width:0}.contact-value{white-space:pre-line}"
            +"@media(min-width:761px) and (max-width:900px){body .hero{column-gap:4%;padding:48px 24px}body .hero h1{font-size:46px}}"
            +"@media(max-width:760px){.hero-media{height:clamp(230px,75vw,360px)}.hero-copy{padding:0}.hero{padding-top:32px}.section-top h2{margin-bottom:20px}}";
    }
}
