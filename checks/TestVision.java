import sk.vision.assistant.*;
public class TestVision{
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError(n+1);n++;}
 public static void main(String[] args){
  check(VisionVoice.values().length==5);
  for(VisionVoice v:VisionVoice.values()){
   check(VisionVoice.from(v.name())==v);
   check(v.pitch(50)>0&&v.rate(50)>0);
   check(v.pitch(-1)==v.pitch(0)&&v.rate(999)==v.rate(100));
  }
  check(VisionVoice.from("jarvis")==VisionVoice.CORE);
  for(String p:new String[]{"vision","jarvis","ultron"})for(boolean en:new boolean[]{false,true}){
    String s=Agent.personaPrompt(p,false,true,"normal",en);
    check(s.contains("VISION")&&!s.contains("Jarvis")&&!s.contains("Ultron"));
  }
  VisionLocal v=new VisionLocal(new java.io.File("."));
  check(v.accepts("Koľko je 3,5 × 4?"));check(!v.accepts("Povedz mi vtip."));
  check(v.ask("Koľko je 3,5 × 4?").text.equals("14"));
  System.out.println("Vision voice, personality and routing checks: "+n);
 }
}
