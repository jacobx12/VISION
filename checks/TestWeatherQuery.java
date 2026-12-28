package sk.vision.assistant;
public class TestWeatherQuery {
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 public static void main(String[] args){
    String home="Bratislava",rs="Rimavská Sobota";
    for(String q:new String[]{"ale Nepovedal si mi správne ja som sa pýtal na počasie v Rimavskej Sobote","Nájdi mi počasie Rimavskej Sobote Aké bude","počasie v Rimavskej Sobote","počasie Rimavská Sobota","pocasie pre rimavsku sobotu"}){
        ok(WeatherQuery.city(q,home,home).equals(rs));
        ok(Commands.parse(q).type==Commands.Type.WEATHER);
    }
    ok(WeatherQuery.city("A zajtra?",home,rs).equals(rs));
    ok(WeatherQuery.day("a pozajtra")==2);
    ok(WeatherQuery.city("počasie doma",home,rs).equals(home));
    ok(WeatherQuery.city("počasie v Košiciach",home,rs).equals("Košice"));
    ok(WeatherQuery.city("počasie v Berlíne",home,rs).equals("berline"));
    ok(WeatherQuery.follow("A zajtra?"));
    ok(NewsRequest.headlines("Nájdi na internete Čo je teraz s najnovšie správach"));
    ok(!NewsRequest.headlines("prečítaj moje najnovšie správy"));
    ok(!NewsRequest.headlines("dve správy dnes"));
    ok(!NewsRequest.headlines("sprav mi dnes web"));
    System.out.println("Weather and news routing PASS "+n);
 }
}
