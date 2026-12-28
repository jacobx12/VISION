package sk.vision.assistant;

final class NewsRequest {
    static String area(String text){
        String q=Commands.fold(text);
        if(q.matches(".*\\b(svet|svete|world|worldwide)\\b.*"))return "world";
        for(String[] pair:WeatherQuery.cities)
            if(java.util.regex.Pattern.compile("\\b(?:"+pair[1]+")\\b").matcher(q).find())return pair[0];
        return "";
    }
    static boolean headlines(String text){
        String q=Commands.fold(text);
        if(q.matches(".*\\b(moje|mojich|precitaj mi moje|sms|whatsapp|messenger|dve|odosli|posli|napis|gmail|email|notifikacie|sukromne)\\b.*"))return false;
        return q.matches(".*\\b(spravy|spravach|sprav|spravodajstvo|novinky|news)\\b.*")
                && (area(text).length()>0 || q.matches(".*\\b(najnovsie|najnovsich|aktualne|aktualnych|dnesne|latest|dnes|teraz)\\b.*"))
                && !q.matches(".*\\b(sprav mi|sprav web|sprav stranku|sprav projekt)\\b.*");
    }
}
