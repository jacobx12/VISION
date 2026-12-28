package sk.vision.assistant;
import java.nio.file.*;
import java.util.*;
import static sk.vision.assistant.WebsiteProjectEngine.*;
public class TestPizza{
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError(n+1);n++;}
 public static void main(String[] args)throws Exception{
    Path root=Files.createTempDirectory("pizza");
    VisionLocal v=new VisionLocal(root.toFile());
    for(String name:new String[]{"PIZZA ROMA","Pizzeriu Milano","pizzu","na pizzu","Pizzéria Luna","PizzaBox"}){
        ok(v.unclearBrief("Vytvor web pre "+name).isEmpty());
        ok(StudioBrief.type(name,"Biznis","","").equals("Pizzeria"));
    }
    ok(v.unclearBrief("Vytvor web pre Luna").equals("Luna"));
    ok(v.unclearBrief("Vytvor web pre hotel Lúna").isEmpty());
    ok(StudioBrief.type("Ateliér","Hotel","Vedľa pizzerie","").equals("Hotel"));
    ok(StudioBrief.type("Luna","","","Margherita;Diavola").equals("Pizzeria"));
    VisionLocal.Reply r=v.ask("Vytvor web pre Pizza Roma");
    ok(r.ok);
    Path dir=root.resolve("projects").resolve(r.projectId);
    String menu=Files.readString(dir.resolve("menu.html"));
    ok(menu.contains("Ukážkové menu")&&menu.contains("Margherita")&&menu.contains("Diavola"));
    ok(Files.readString(dir.resolve("index.html")).contains("Pizza menu"));
    ok(test(root.toFile(),r.projectId).ok);
    Files.writeString(dir.resolve("assets/hero.svg"),"<svg/>");
    ok(!test(root.toFile(),r.projectId).ok);
    Spec s=new Spec("Pizza Roma","","Rajčiny, mozzarella a bazalka. Alebo radšej pikantná saláma? Vyberte si pizzu podľa chuti.",
        "Margherita: paradajky, mozzarella, bazalka 8 €;Diavola: pikantná saláma, mozzarella, paradajky 10 €;Bianca: šampiňóny, rozmarín, mozzarella 9 €","pizza@example.org","","",""); 
    StudioFlow f=new StudioFlow(root.toFile());
    Result demo=f.build(new StudioEditor(s),StudioFlow.newKey());
    menu=Files.readString(root.resolve(demo.relativePath).resolveSibling("menu.html"));
    ok(!menu.contains("Ukážkové menu")&&menu.contains("10 €"));
    ok(f.preview(demo.projectId).contains("data:image/svg+xml;base64,"));
    if(args.length>0){
        Files.write(Paths.get(args[0]),f.archive(demo.projectId));
        Files.writeString(Paths.get(args[1]),f.preview(demo.projectId));
    }
    System.out.println("Pizza checks: "+n);
 }
}
