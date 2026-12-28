import sk.vision.assistant.*;
import java.util.*;
import java.io.*;
public class TestWakeChoice {
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError(n+1);n++;}
 public static void main(String[] args)throws Exception{
    StringBuilder tokens=new StringBuilder("▁ 1\n▁HE 2\n");
    for(int i=0;i<26;i++)tokens.append((char)('A'+i)).append(" ").append(i+3).append("\n");
    VisionWakeLexicon lex=new VisionWakeLexicon(new ByteArrayInputStream(tokens.toString().getBytes("UTF-8")));
    for(String name:new String[]{"VISION","NOVA","ATLAS","ORION","ECHO","LUNA","ABCDEFGHJKLM"}){
        String lower=name.toLowerCase(Locale.ROOT);
        check(WakeChoice.stored(lower).equals(name));
        check(WakeChoice.matches("Hej "+lower+"!",name));
        check(!WakeChoice.matches(name+"s",name));
        check(WakeChoice.strip("Hey, "+lower+", Ukáž projekty",name).equals("Ukáž projekty"));
        check(WakeChoice.strip(name+"s, test",name).equals(name+"s, test"));
        String output=lex.build(name,2.5f,.10f);
        check(output.split("\n").length==2);
        for(String line:output.split("\n")){
            check(line.endsWith("@"+name));
            check(line.split(" :")[0].replace(" ","").matches("(▁HEY)?▁"+name));
        }
    }
    check(lex.build(2.5f,.1f).equals(lex.build("VISION",2.5f,.1f)));
    check(WakeChoice.stored(" Lúňa ").equals("LUNA"));
    for(String bad:new String[]{"ultron","jarvis","both","","abc","a b c","kot@#","abc123","abcdefghijklm",null})
       check(WakeChoice.stored(bad).equals("VISION"));
    check(!WakeChoice.matches("Vision","ATLAS"));
    check(!lex.build("ATLAS",1.8f,.18f).contains("VISION"));
    try{new VisionWakeLexicon(new ByteArrayInputStream("▁ 1\nA 2".getBytes("UTF-8"))).build("NOVA",1,.2f);throw new AssertionError();}catch(IOException ok){n++;}
    System.out.println("Wake word selection checks passed: "+n);
 }
}
