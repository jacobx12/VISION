package sk.vision.assistant;

import java.util.*;
import java.nio.file.*;
import java.io.*;

public class TestBrief {
    static int n;
    static VisionLocal m;
    static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
    static CerebroPlan plan(String s){
        CerebroPlan p=CerebroPlan.parse(m,s);
        if(p==null)throw new AssertionError(s);
        return p;
    }
    static String sector(String s){return StudioBrief.type("Luna","",s,"");}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("cerebro-brief");
        Set<String> off=new HashSet<>();
        m=new VisionLocal(root.toFile(),id->!off.contains(id));
        StudioFlow f=new StudioFlow(root.toFile());
        check(sector("Nie sme pizzeria, sme kaderníctvo.").equals("Kaderníctvo"));
        check(sector("Kaderníctvo vedľa pizzerie").equals("Kaderníctvo"));
        check(sector("Nechcem pizzeriu, chcem autoservis.").equals("Autoservis"));
        check(sector("Nie je to pizza").isEmpty());
        check(sector("Hotel a pizzeria").isEmpty());
        check(sector("Holičstvo").equals("Barber"));
        check(sector("fitnes").equals("Fitness"));
        check(sector("ponúkame ubytovanie").equals("Hotel"));
        check(sector("Pizzéria").equals("Pizzeria"));
        check(StudioBrief.type("Pizzeria","Hotel","Vedľa pizzerie","").equals("Hotel"));
        check(CerebroPlan.parse(m,"Nevytvor web pre Pizza Roma")==null);
        check(!m.ask("Vytvor web Luna").ok);
        for(String q:new String[]{"Vytvor web pre Luna","Potrebujem web pre Luna","Chcem vytvoriť stránku pre Luna a otvor náhľad","Vytvor web pre Luna, skontroluj ho a ulož ZIP"}){
            CerebroPlan p=plan(q);
            check(p.pending()!=null&&p.pending().name.equals("Luna"));
            check(!p.run(()->false).ok);
        }
        check(f.list(false).isEmpty()&&f.list(true).isEmpty());
        CerebroPlan p=plan("Vytvor web pre Luna a otvor náhľad");
        check(p.pending().answer("Kaderníctvo","","").isEmpty());
        check(p.pending()==null);
        CerebroPlan.Result r=p.run(()->false);
        check(r.ok&&r.end==CerebroPlan.End.PREVIEW&&r.project.equals("luna"));
        check(f.preview("luna").contains("Kaderníctvo"));
        p=plan("Vytvor mi stránku pre Pizza Roma, pridaj cenník a rezervácie a otvor náhľad");
        WebOrder o=p.pending();
        check(o!=null&&o.needsPrices()&&o.needsBooking()&&o.name.equals("Pizza Roma"));
        check(!o.answer("Pizzeria","Margherita","test@example.org").isEmpty());
        check(!o.answer("Pizzeria","Margherita 8 €","zlá adresa").isEmpty());
        check(!p.run(()->false).ok&&f.list(true).size()==1);
        String menu="Margherita: paradajky, mozzarella a bazalka 8 €;Diavola: pikantná saláma a mozzarella 10 €;Bianca: šampiňóny a rozmarín 9,50 €";
        check(o.answer("Pizzeria",menu,"rezervacie@example.org").isEmpty());
        check(p.pending()==null);
        off.add("studio_new");check(!p.run(()->false).ok&&f.list(true).size()==1);off.clear();
        r=p.run(()->false);
        if(!r.ok)throw new AssertionError(r.text);
        check(r.end==CerebroPlan.End.PREVIEW);
        String html=f.preview(r.project);
        check(html.contains("9,50 €")&&html.contains("až po potvrdení")&&html.contains("mailto:rezervacie@example.org?subject=Rezervacia"));
        check(html.contains("Cenník")&&!html.contains("Ukážkové menu")&&!html.contains("<form"));
        String key=f.list(true).stream().filter(k->{try{return f.open(k).spec().booking;}catch(Exception e){return false;}}).findFirst().get();
        StudioEditor editor=f.open(key);
        check(editor.spec().prices&&editor.spec().itemsText.equals(menu));
        check(f.preview(f.build(editor,key).projectId).contains("booking-request"));
        if(args.length>0){
            Files.write(Paths.get(args[0]),f.archive(r.project));
            Files.writeString(Paths.get(args[1]),html);
        }
        Path prices=root.resolve("projects").resolve(r.project).resolve("menu.html");
        String original=Files.readString(prices);
        Files.writeString(prices,original.replace("9,50 €","1,50 €"));
        try{f.archive(r.project);throw new AssertionError("incorrect price exported");}catch(IOException ok){n++;}
        Files.writeString(prices,original);
        Path page=root.resolve("projects").resolve(r.project).resolve("kontakt.html");
        String contactPage=Files.readString(page);
        Files.writeString(page,contactPage.replace("rezervacie@example.org?subject","other@example.org?subject"));
        try{f.archive(r.project);throw new AssertionError("wrong address exported");}catch(IOException ok){n++;}
        Files.writeString(page,contactPage.replace("booking-request","removed"));
        try{f.archive(r.project);throw new AssertionError("broken QA");}catch(IOException ok){n++;}
        p=plan("Vytvor web pre Autoservis Luna s cenníkom a rezerváciami, skontroluj ho a ulož ho ako ZIP");
        check(p.pending()!=null&&p.pending().type.equals("Autoservis"));
        check(p.pending().answer("Autoservis","Diagnostika 30 €","+421 900 000 000").isEmpty());
        r=p.run(()->false);
        check(r.ok&&r.end==CerebroPlan.End.ZIP&&f.preview(r.project).contains("tel:+421900000000"));
        int before=f.list(false).size();
        check(!plan("Vytvor web pre Pizza Roma, pridaj online rezervácie").run(()->false).ok);
        check(!plan("Vytvor web pre Pizza Roma bez pizze").run(()->false).ok);
        check(!plan("Vytvor web pre Pizza Roma, pridaj nákupný košík").run(()->false).ok);
        check(f.list(false).size()==before);
        p=plan("Vytvor web pre Pizza Roma a pridaj galériu");
        r=p.run(()->false);check(r.ok&&f.preview(r.project).contains("data-vision-block=\"gallery\""));
        p=plan("Vytvor web pre Pizza Roma bez galérie");
        r=p.run(()->false);check(r.ok&&!f.preview(r.project).contains("data-vision-block=\"gallery\""));
        p=plan("Vytvor web pre Milu, nie sme pizzeria, sme kaderníctvo, otvor náhľad");
        r=p.run(()->false);
        check(r.ok&&r.end==CerebroPlan.End.PREVIEW&&f.preview(r.project).contains("Kaderníctvo")&&!f.preview(r.project).contains("Pizza menu"));
        p=plan("Chcem web pre Hotel Les s cenníkom a možnosťou rezervácie");
        check(p.pending()!=null&&p.pending().needsPrices()&&p.pending().needsBooking());
        check(!p.pending().answer("Hotel",";;;","a@example.org").isEmpty());
        p=plan("Vytvor web pre Pizza Roma; vytvor web pre Luna; otvor náhľad");
        before=f.list(false).size();
        check(!p.run(()->false).ok&&f.list(false).size()==before);
        check(p.pending().answer("Autoservis","","").isEmpty());
        check(p.run(()->true).ok==false&&f.list(false).size()==before);
        r=p.run(()->false);
        check(r.ok&&r.project.startsWith("luna-")&&f.preview(r.project).contains("Autoservis"));
        System.out.println("Brief and continuation checks passed: "+n);
    }
}
