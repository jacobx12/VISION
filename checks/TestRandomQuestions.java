package sk.vision.assistant;
public class TestRandomQuestions {
 public static void main(String[] args){
  int n=0;
  String[][] weather={{"Aké bude počasie v Rimavskej Sobote?","Rimavská Sobota"},{"Počasie v Košiciach","Košice"},{"Aké bude počasie v Poprade zajtra?","Poprad"},{"Počasie v Žiline","Žilina"}};
  for(String[] q:weather){String actual=WeatherQuery.city(q[0],"Bratislava","Bratislava"); if(!actual.equals(q[1]))throw new AssertionError(q[0]+actual);n++;}
  for(String q:new String[]{"Nájdi na internete ceny bicyklov","Vyhľadaj na webe históriu Nitry","Nájdi online informácie o Marse"}){if(!SearchIntent.search(q))throw new AssertionError(q);n++;}
  for(String q:new String[]{"Otvor nastavenia","Vytvor web pre hotel","Koľko je hodín"}){if(SearchIntent.search(q))throw new AssertionError(q);n++;}
  for(String q:new String[]{"Nájdi najnovšie správy","Čo je dnes v správach"}){if(!NewsRequest.headlines(q))throw new AssertionError(q);n++;}
  System.out.println("Random question routing PASS "+n);
 }
}
