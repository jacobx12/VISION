import sk.vision.assistant.*;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.atomic.*;
public class TestPlans {
    static int n;
    static VisionLocal m;
    static void ok(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
    static CerebroPlan.Result run(String request){
        CerebroPlan p=CerebroPlan.parse(m,request);
        if(p==null)throw new AssertionError("Not recognized: "+request);
        return p.run(()->false);
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("cerebro");
        Set<String> off=new HashSet<>();
        m=new VisionLocal(root.toFile(),id->!off.contains(id));
        StudioFlow flow=new StudioFlow(root.toFile());
        ok(CerebroPlan.parse(m,"Ahoj, ako sa máš?")==null);
        ok(CerebroPlan.parse(m,"Preveď 2,5 km na m")==null);
        ok(CerebroPlan.parse(m,"Nevytvor web Lúna a otvor náhľad")==null);
        ok(run("Vypočítaj 15 % zo 120 a potom výsledok vynásob 2.").text.endsWith("2. 36"));
        ok(run("Vypočítaj 1,5 × 2, výsledok zvýš o 0,25 a výsledok vydel 2").text.endsWith("3. 1,625"));
        ok(run("1-5; vysledok vynasob -2; vysledok zniz o 5").text.endsWith("3. 3"));
        ok(run("1/3; výsledok vynásob 2").ok);
        ok(run("2+1\n3*5\nPreveď 1 kg na g").text.endsWith("1000 g"));
        ok(!run("1+2;2+3;1+2;2+3;1+2;2+3;1+2").ok);
        ok(run("1+2;2+3;1+2;2+3;1+2;2+3").ok);
        ok(!run("Preveď 2 m na cm, výsledok vydel 4").ok);
        ok(!run("Vytvor web X; pošli mail").ok);
        ok(!run("Vytvor web X; otvor náhľad; 3+4").ok);
        ok(!run("1+1; otvor náhľad").ok);
        ok(!run("1+1; skontroluj ho").ok);
        ok(!run("Vytvor web X; @web").ok);
        ok(!run("Vytvor web X;").ok);
        off.add("studio_check");
        ok(!run("Vytvor web X, skontroluj ho").ok);
        off.clear();
        ok(!run("Skontroluj projekt Neznámy; vytvor web Hotel Y").ok);
        ok(!run("5+2; výsledok vydel 0; vytvor web X").ok);
        ok(flow.list(false).isEmpty()&&flow.list(true).isEmpty());
        CerebroPlan.Result r=run("Vytvor web pre Hotel Lúna, skontroluj ho a otvor náhľad.");
        ok(r.ok&&r.project.equals("hotel-luna")&&r.end==CerebroPlan.End.PREVIEW);
        ok(flow.preview(r.project).contains("Hotel Lúna"));
        r=run("Vytvor web pre Hotel Lúna a skontroluj ho a ulož ho ako ZIP.");
        ok(r.ok&&r.project.equals("hotel-luna-2")&&r.end==CerebroPlan.End.ZIP);
        ok(flow.archive(r.project).length>0);
        r=run("Skontroluj web Lúna a otvor náhľad");
        ok(!r.ok&&r.end==CerebroPlan.End.NONE&&r.text.contains("Spresni"));
        r=run("Skontroluj web hotel-luna, potom exportuj ZIP");
        ok(r.ok&&r.project.equals("hotel-luna")&&r.end==CerebroPlan.End.ZIP);
        CerebroPlan plan=CerebroPlan.parse(m,"Vytvor web Hotel Z; 1+1");
        off.add("studio_new");ok(!plan.run(()->false).ok);off.clear();
        AtomicInteger c=new AtomicInteger();
        r=CerebroPlan.parse(m,"1+1; Vytvor web Hotel Z").run(()->c.incrementAndGet()==2);
        ok(!r.ok&&r.text.contains("1. 2")&&r.text.contains("zastavený"));
        ok(flow.list(false).size()==2);
        r=run("Vytvor web Hotel Z; 1/0; vytvor web Hotel Y");
        ok(!r.ok&&r.project.equals("hotel-z")&&r.end==CerebroPlan.End.NONE);
        ok(flow.list(false).size()==3&&!flow.list(false).contains("hotel-y"));
        System.out.println("CEREBRO pipeline checks passed: "+n);
    }
}
