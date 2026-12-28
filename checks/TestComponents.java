import java.nio.file.*;
import java.util.*;
import java.io.File;
import sk.vision.assistant.*;
import sk.vision.assistant.WebsiteProjectEngine.*;
import static sk.vision.assistant.StudioComponents.Block.*;

public final class TestComponents {
    static int checks;
    static void check(boolean ok,String msg) {
        if(!ok) throw new AssertionError(msg);
        checks++;
    }
    static String read(File dir,String name)throws Exception {
        return new String(Files.readAllBytes(new File(dir,name).toPath()),"UTF-8");
    }
    static void sample(File base,String style,String name,String type,String desc,String items,String where,String hours)throws Exception {
        File root=new File(base,style);
        Spec s=new Spec(name,type,desc,items,"info@example.org",style,where,hours);
        Result r=WebsiteProjectEngine.create(root,s);
        check(r.ok,r.message);
        Result qa=WebsiteProjectEngine.test(root,r.projectId);
        check(qa.ok,qa.message);
        File project=new File(root,"projects/"+r.projectId);
        String home=read(project,"index.html");
        check(home.contains("data-vision-block=\"visit\"")==(!hours.isEmpty()||!where.isEmpty()),"visit");
        check(home.contains("data-vision-block=\"strip\""),"strip");
        check(home.contains("data-vision-block=\"gallery\""),"gallery");
        check(home.indexOf("block=\"offers\"")<home.indexOf("block=\"gallery\"")==!type.equals("Hotel"),"order");
        check(read(project,"vision-project.json").contains("\"home_blocks\":[\"hero\""),"metadata");
        String preview=WebsiteProjectEngine.previewHtml(root,r.projectId);
        check(preview.contains("id=\"preview-contact\"") && !preview.contains("src=\"assets/") && !preview.contains("<script"),"inline preview");
        Files.write(new File(root,"preview.html").toPath(),preview.getBytes("UTF-8"));
    }
    public static void main(String[] args)throws Exception {
        File root=new File(args[0]);
        sample(root,"italian-editorial","Forno","Pizzeria","Neapolská pizza z pece na drevo. Cesto nechávame zrieť dva dni.","Marinara: paradajky a cesnak 8 €;Bianca: ricotta a citrón 10 €;Orto: cuketa a bazalka 11 €","Medová 8, Modra","Ut – Ne   12.00 – 21.00");
        sample(root,"modern-bistro","Lístok","Bistro","Sezónne obedy a výberová káva. Každý týždeň varíme z inej úrody.","Krém z hrášku: mäta 5 €;Risotto: zelená špargľa 12 €;Tartaletka: jahody 4 €","Lúčna 2","Po – Pi   8.00 – 16.00");
        sample(root,"studio-bold","Raster","Dizajnérske štúdio","Vizuálne identity pre kultúru. Navrhujeme značky, plagáty a publikácie.","Identita: logo a manuál;Plagát: séria pre festival;Kniha: sadzba a obálka","","");
        sample(root,"luxury-minimal","Vinica","Hotel","Pobyt uprostred viníc. V každej izbe je terasa s výhľadom na Malé Karpaty.","Izba pre dvoch: s raňajkami 95 €;Apartmán: s terasou 120 €","Vinohradnícka 12","");
        File t=Files.createTempDirectory("vision-layout").toFile();
        Spec s=new Spec("X & Y","Hotel","<script>bad</script>","Názov: <b>text</b> 7 €","Recepcia","modern-bistro","<x>","8–16");
        StudioComponents.Block[] keys={HERO,CONTACT,OFFERS,VISIT,INTRO};
        StudioComponents.Layout layout=new StudioComponents.Layout(keys);
        keys[1]=GALLERY;
        Result r=WebsiteProjectEngine.create(t,s,layout);
        check(r.ok,r.message);
        File dir=new File(t,"projects/"+r.projectId);
        String home=read(dir,"index.html");
        check(home.contains("block=\"contact\"") && home.indexOf("block=\"contact\"")<home.indexOf("block=\"offers\""),"custom");
        check(!home.contains("block=\"gallery\""),"hidden");
        check(!home.contains("<script>") && home.contains("&lt;x&gt;") && home.contains("&lt;b&gt;"),"escape");
        check(read(dir,"kontakt.html").contains("Recepcia"),"plain text contact");
        check(read(dir,"vision-project.json").contains("[\"hero\",\"contact\",\"offers\",\"visit\",\"intro\"]"),"persist");
        for(StudioComponents.Block[] invalid:new StudioComponents.Block[][]{{HERO,HERO},{CONTACT},{HERO,null},{}}) {
            try { new StudioComponents.Layout(invalid); throw new AssertionError("invalid accepted"); }
            catch(IllegalArgumentException expected) { checks++; }
        }
        Spec minimal=new Spec("A","","","","","","","");
        check(StudioComponents.suggest(minimal).blocks.equals(Arrays.asList(HERO,OFFERS,GALLERY,CONTACT)),"empty");
        check(WebsiteProjectEngine.test(t,WebsiteProjectEngine.create(t,minimal).projectId).ok,"minimal project");
        System.out.println("Components: "+checks+" checks passed");
    }
}
