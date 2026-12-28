package sk.vision.assistant;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class WakeChoice {
    private WakeChoice(){}
    public static String normalize(String value){
        if(value==null||value.length()>48)return "";
        String ascii=Normalizer.normalize(value.trim(),Normalizer.Form.NFD).replaceAll("\\p{M}+","");
        if(!ascii.matches("[a-zA-Z]{4,12}"))return "";
        return ascii.toUpperCase(Locale.ROOT);
    }
    public static String stored(String value){
        String word=normalize(value);
        return word.isEmpty()||word.equals("ULTRON")||word.equals("JARVIS")||word.equals("BOTH")?"VISION":word;
    }
    private static String start(String word){
        return "(?iu)^(?:(?:hej|hey)[, ]+)?"+Pattern.quote(stored(word));
    }
    public static String strip(String text,String word){
        return text.trim().replaceFirst(start(word)+"[, ]+","").trim();
    }
    public static boolean matches(String text,String word){
        return text.trim().matches(start(word)+"[!?.]*");
    }
}
