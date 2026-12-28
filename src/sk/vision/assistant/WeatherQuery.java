package sk.vision.assistant;

import java.util.regex.*;

final class WeatherQuery {
    static final String[][] cities={
        {"Rimavská Sobota","rimavsk(?:a|ej|u|ou) sobot(?:a|e|u|ou)"},
        {"Bratislava","bratislav[aeuy]"},{"Košice","kosic(?:e|iach)"},
        {"Banská Bystrica","bansk(?:a|ej|u) bystric[aeu]"},
        {"Žilina","zilin[aeuy]"},{"Nitra","nitr[aeuy]"},{"Poprad","poprad(?:e|u)?"},
        {"Trnava","trnav[aeuy]"},{"Prešov","presov(?:e|a)?"},
        {"Trenčín","trencin(?:e|a)?"},{"Lučenec","lucen(?:ec|ci|ca)"},
        {"Zvolen","zvolen(?:e|a)?"},{"Martin","martin(?:e|a)?"},
        {"Rožňava","roznav[aeuy]"},{"Revúca","revuc(?:a|ej|u)"},
        {"Veľký Krtíš","velk(?:y|om) krtis(?:i)?"},{"Nové Zámky","nov(?:e|ych) zamk(?:y|och)"},
        {"Liptovský Mikuláš","liptovsk(?:y|om) mikulas(?:i)?"},{"Praha","pra(?:ha|he|hu)"},
        {"Viedeň","vied(?:en|ni)"},{"Londýn","londyn(?:e)?"}
    };
    static String city(String raw,String home,String recent){
        String q=Commands.fold(raw).replaceAll("[^a-z ]"," ").replaceAll(" +"," ").trim();
        if(q.matches(".*\\b(doma|u mna|mojom meste|home)\\b.*"))return home;
        int pos=-1;String found="";
        for(String[] pair:cities){
            Matcher m=Pattern.compile("\\b(?:"+pair[1]+")\\b").matcher(q);
            while(m.find())if(m.start()>pos){pos=m.start();found=pair[0];}
        }
        if(pos>=0)return found;
        String cleaned=q.replaceAll("\\b(ake bude|ake je|aky bude|po hodinach|na tyzden|na dni|zajtra|pozajtra|dnes|teraz|prosim|vecer|rano|tomorrow|today|this week)\\b"," ").replaceAll(" +"," ").trim();
        Matcher m=Pattern.compile("(?:^| )(?:v|vo|pre|in|for) ([a-z ]+)$").matcher(cleaned);
        if(m.find())return m.group(1).trim();
        String tail=cleaned.replaceFirst("^.*\\b(?:pocasie|weather|predpoved|forecast)\\b *","").trim();
        if(!tail.isEmpty()&&!tail.equals(cleaned)&&!tail.matches("vonku|tam|tu|bude|je|po hodinach"))return tail;
        if(q.matches(".*\\b(tam|there|zajtra|pozajtra|tomorrow)\\b.*"))return recent;
        if(q.matches(".*\\b(v|vo|pre|in|for)\\b.*"))return "";
        return home;
    }
    static int day(String raw){
        String q=Commands.fold(raw);
        return q.contains("pozajtra")?2:q.contains("zajtra")||q.contains("tomorrow")?1:0;
    }
    static boolean follow(String raw){
        return Commands.fold(raw).matches("(?:a |a co |co )?(?:zajtra|pozajtra|tam zajtra|tomorrow|(?:v|vo) [a-z]+(?: [a-z]+)?)");
    }
}
