import java.io.*;
import java.util.*;
import sk.vision.assistant.VisionWakeLexicon;
public class TestWakeVision {
    static int n;
    static void check(boolean b){if(!b)throw new AssertionError(n+1);n++;}
    static String build(String tokens)throws Exception{
        StringBuilder text=new StringBuilder();int i=0;
        for(String t:tokens.split(" "))text.append(t+" "+i+++"\n");
        return new VisionWakeLexicon(new ByteArrayInputStream(text.toString().getBytes("UTF-8"))).build(2.5f,.10f);
    }
    public static void main(String[] args)throws Exception{
        Locale.setDefault(Locale.forLanguageTag("sk"));
        check(build("▁VISION").equals("▁VISION :2.5 #0.10 @VISION\n"));
        check(build("▁VI S ION").startsWith("▁VI S ION :"));
        check(build("▁ V I S O N").startsWith("▁ V I S I O N :"));
        check(build("▁HE Y ▁ V IS ION").contains("▁HE Y ▁ V IS ION :"));
        check(build("▁ VI S ION ▁V I SI ON").contains("▁ VI S ION :"));
        try{build("▁ V I S");throw new AssertionError();}catch(IOException ok){n++;}
        String vocab="▁ V I S O N ▁V ▁VI ▁VIS ▁VISI VI IS SI ION ON SION ▁HE Y";
        String output=build(vocab);
        check(output.equals(build(vocab)));
        check(!output.startsWith("▁ V I S I O N "));
        check(output.contains("▁ V I S I O N :"));
        Set<String> seen=new HashSet<>();
        for(String line:output.split("\n")){
            if(!seen.add(line)||!line.endsWith(" :2.5 #0.10 @VISION"))throw new AssertionError();
            String parts=line.split(" :")[0];
            if(!parts.replace(" ","").matches("(▁HEY)?▁VISION"))throw new AssertionError();
            for(String token:parts.split(" "))if(!Arrays.asList(vocab.split(" ")).contains(token))throw new AssertionError();
        }
        check(seen.size()<=16&&seen.size()>3);
        System.out.println("VISION wake vocabulary fixture checks passed: "+n+" ("+seen.size()+" keyword paths)");
    }
}
