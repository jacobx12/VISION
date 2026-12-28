import sk.vision.assistant.*;
import java.io.*;
import java.nio.file.*;
public class TestLocal{
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError(n+1);n++;}
 public static void main(String[] args)throws Exception{
   File root=Files.createTempDirectory("visionlocal").toFile();
   VisionLocal v=new VisionLocal(root);
   ok(!v.ask("Neurob mi web Test").handled);
   ok(!v.ask("Vyhľadaj mi dnešné správy").handled);
   ok(v.ask("Koľko je 3,5 × 4?").text.equals("14"));
   ok(!v.ask("1/0").ok);
   ok(v.ask("Vytvor mi web pre Hotel Lúna").ok);
   ok(v.ask("Nájdi mi projekty Luna").text.contains("hotel-luna"));
   VisionLocal.Reply r=v.ask("Skontroluj web Lúna");
   ok(r.ok && r.text.contains("kontrol"));
   System.out.println(r.text);
   ok(v.ask("Urob web Hotel Lúna").ok);
   ok(v.ask("otestuj projekt luna").text.contains("Spresni"));
   ok(v.ask("moduly").text.contains("Kalkulačka"));
   v.add("echo","Test",CerebroToolRegistry.Effect.READ_ONLY,"opakuj (.+)",a->a.get("input"));
   ok(v.ask("Opakuj Čaj").text.equals("Čaj"));
   v.add("other","Test2",CerebroToolRegistry.Effect.READ_ONLY,"urob web (.+)",a->"x");
   ok(!v.ask("Urob web Test").ok);
   ok(new File(root,"projects").list().length==2);
   System.out.println(n+" checks passed");
 }
}
