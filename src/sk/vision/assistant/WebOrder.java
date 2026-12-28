package sk.vision.assistant;

import java.util.*;
import java.util.regex.*;
import sk.vision.assistant.WebsiteProjectEngine.Spec;

/** One website request. Replies are typed data, never new commands. */
public final class WebOrder {
    private static final Pattern FEATURE=Pattern.compile("(?iu) +(?:a +(?:pridaj|doplň|dopln|zahrň|zahrn)|s|so|vrátane|vratane|bez) +(?=(?:cenn[ií]k|rezerv|gal[eé]ri|online|menu|pizz|možnosť|moznost))");
    private static final Pattern PHONE=Pattern.compile("\\+?[0-9][0-9 ()-]{6,}[0-9]");
    private static final Pattern MAIL=Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,}");
    public final String name;
    public String type,items="",contact="";
    boolean prices,booking,gallery,hideGallery;
    private WebOrder(String n){name=n;type=StudioBrief.type(n,"","","");}
    private String context="";
    void industryClause(String extra){
        context+="; "+extra;
        type=StudioBrief.type(name,"",context,"");
    }
    static boolean isRequest(String raw){
        return StudioBrief.key(raw).matches("(?:vytvor|urob|sprav)(?: mi)? (?:web|stranku|webovu stranku) .+");
    }
    static WebOrder from(String cmd){
        String name=StudioBrief.chatName(cmd);
        Matcher matcher=FEATURE.matcher(name);
        if(!matcher.find())return new WebOrder(name);
        String clause=name.substring(matcher.end());
        String prefix=StudioBrief.key(matcher.group());
        WebOrder order=new WebOrder(name.substring(0,matcher.start()).trim());
        if(prefix.equals("bez")&&StudioBrief.pizza(clause)){
            if(order.type.equals("Pizzeria"))throw new IllegalArgumentException("Názov naznačuje pizzu, ale zadanie ju vylučuje. Uveď iný názov a typ prevádzky.");
            throw new IllegalArgumentException("Spresni typ prevádzky bez vylúčeného odvetvia.");
        }
        order.features((prefix.equals("bez")?"bez ":"")+clause);
        return order;
    }
    void features(String input){
        String text=StudioBrief.key(input).replace("moznostou rezervacie","rezervacie").replace("moznost rezervacie","rezervacie").replaceFirst("[?!.]+$","").replaceFirst("^(?:pridaj|dopln|zahrn|chcem|s|so|vratane) +","");
        if(!text.matches("(?:bez +)?(?:cennik|rezerv|galeri|online|menu).*"))
            throw new IllegalArgumentException("Túto požiadavku zatiaľ neviem splniť. Skús cenník, galériu alebo rezervácie cez kontakt.");
        for(String part:text.split(" +a +")){
            if(part.matches("cennik(?:om|a)?|menu s cenami"))prices=true;
            else if(part.matches("rezervaci(?:e|i|u|ami|a)"))booking=true;
            else if(part.matches("galeri(?:a|u|ou|e)"))gallery=true;
            else if(part.equals("bez galerie"))hideGallery=true;
            else throw new IllegalArgumentException("Podporujem cenník, galériu a žiadosti o rezerváciu cez kontakt. Online kalendár zatiaľ nie je pripojený.");
        }
        if(gallery&&hideGallery)throw new IllegalArgumentException("Zadanie galériu súčasne žiada aj vylučuje.");
    }
    public boolean needsType(){return type.isEmpty();}
    public boolean needsPrices(){return prices&&items.isEmpty();}
    public boolean needsBooking(){return booking&&contact.isEmpty();}
    public boolean incomplete(){return needsType()||needsPrices()||needsBooking();}
    static String validate(String entries,String channel,boolean prices,boolean booking){
        if(prices){
            if(entries.trim().isEmpty())return "Doplň názvy položiek a ich ceny v eurách.";
            String[] lines=entries.trim().split("[;\\n]+");
            if(lines.length==0||lines.length>24||entries.length()>8000)return "Zadaj najviac 24 položiek.";
            for(String line:lines){
                String[] parsed=SiteBuilder.parseItem(line);
                if(line.length()>180||parsed[0].isEmpty()||parsed[2].isEmpty()||parsed[0].matches(".*-\\s*$"))
                    return "Pri každej položke uveď názov a cenu v eurách, napríklad Strih 18 €. Oddeľ ich bodkočiarkou.";
            }
        }
        if(booking&&((!MAIL.matcher(channel).matches()&&
              !(PHONE.matcher(channel).matches()&&channel.replaceAll("[^0-9]","").matches("[0-9]{8,15}")))||channel.length()>254))
            return "Pre žiadosti o rezerváciu uveď jeden telefón alebo e-mail.";
        return "";
    }
    public String answer(String sector,String lines,String address){
        String chosen=sector.trim();
        if(chosen.isEmpty()||chosen.length()>60||chosen.matches(".*[;<>\\n].*"))return "Uveď typ podnikania, napríklad kaderníctvo.";
        String label=StudioBrief.type(name,chosen,"","");
        if(label.isEmpty())return "Upresni jedno odvetvie.";
        String issue=validate(lines,address.trim(),prices,booking);
        if(!issue.isEmpty())return issue;
        type=label;items=lines.trim();contact=address.trim();return "";
    }
    Spec spec(){
        if(incomplete())throw new IllegalStateException("Zadanie ešte nie je úplné.");
        return new Spec(name,type,"",items,contact,"","","",prices,booking);
    }
}
