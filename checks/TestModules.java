import java.nio.file.*;
import java.util.*;
import sk.vision.assistant.*;
public class TestModules{
 static int n;
 static void check(boolean ok){if(!ok)throw new AssertionError("case "+(n+1));n++;}
 public static void main(String[] args)throws Exception{
    Path root=Files.createTempDirectory("modules");
    Set<String> off=new HashSet<>();
    VisionLocal v=new VisionLocal(root.toFile(),id->!off.contains(id));
    check(v.catalog().size()==7);
    for(CerebroToolRegistry.Descriptor d:v.catalog()){
        String command=VisionLocal.example(d.id);
        check(v.accepts(command));
        off.add(d.id);
        VisionLocal.Reply r=v.ask(command);
        check(!r.ok&&r.handled&&r.text.contains("vypnutý"));
        check(!v.ask("Moduly").text.contains(d.title+" •"));
    }
    check(!Files.exists(root.resolve("projects")));
    off.clear();
    check(v.accepts("Čo vieš?")&&v.ask("čo vieš").text.contains("Prevod jednotiek"));
    check(v.ask("Koľko je 15 percent zo 120?").text.equals("18"));
    check(v.ask("12,5 % z 20").text.equals("2,5"));
    check(v.ask("Preveď 2,5 km na m").text.equals("2500 m"));
    check(v.ask("KOĽKO JE 250 ml v l?").text.equals("0,25 l"));
    check(v.ask("0 °C na °F").text.equals("32 °F"));
    check(v.ask("-40 °F na °C").text.equals("-40 °C"));
    check(v.ask("2 dni na h").text.equals("48 h"));
    check(v.ask("1 kg na mg").text.equals("1000000 mg"));
    check(!v.ask("6 kg na m").ok);
    // 8.9 Module Manager report: counts and per-module state lines.
    String report=Modules.reportText(m->!m.key.equals("siet"));
    check(report.contains(Modules.ALL.length+" registrovaných"));
    check(report.contains("Sieť a internet — VYPNUTÝ"));
    check(report.contains("Hlas — ZAPNUTÝ"));
    check(!v.accepts("Nevytvor mi web pre Hotel"));
    check(v.ask("Vytvor mi web pre Hotel Lúna").ok);
    Path p=root.resolve("projects/hotel-luna");
    check(v.ask("Nájdi v projektoch luna").text.contains("hotel-luna"));
    Files.writeString(p.resolve("menu.html"),"<head>neviditelne</head><script>neviditelne</script><p>Čerstvé <b>raňajky</b></p>");
    check(v.ask("Hľadaj v projektoch cerstve ranajky").text.contains("Čerstvé raňajky"));
    check(!v.ask("Nájdi v projektoch neviditelne").text.contains("menu.html"));
    Path outside=root.resolve("outside");Files.writeString(outside,"tajomstvo");
    Files.delete(p.resolve("menu.html"));Files.createSymbolicLink(p.resolve("menu.html"),outside);
    check(!v.ask("Vyhľadaj vo weboch tajomstvo").text.contains("tajomstvo"));
    System.out.println("Local module checks passed: "+n);
 }
}
