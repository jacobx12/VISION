package sk.vision.assistant;

import java.math.*;
import java.util.*;
import java.util.regex.*;

final class VisionUtilities {
    private static final String NUM="-?[0-9]{1,14}(?:[.,][0-9]{1,8})?";
    private static final String UNIT="(?:mm|cm|m|km|mg|g|kg|t|ml|dl|l|s|min|h|dni|den|°?c|°?f)";
    static final String CONVERT="(?:(?:preved|prepocitaj|kolko je)(?: mi)? )?("+NUM+" *"+UNIT+" (?:na|v) "+UNIT+")";
    static final String PERCENT="(?:(?:vypocitaj|kolko je)(?: mi)? )?("+NUM+" *(?:%|percent|percenta|percento) (?:z|zo) "+NUM+")";
    private static final Pattern PARTS=Pattern.compile("("+NUM+") *("+UNIT+") (?:na|v) ("+UNIT+")");
    private static final Map<String,Long> units=new HashMap<>();
    private static final Map<String,String> groups=new HashMap<>();
    static {
        group("mm cm m km",1,10,1000,1000000);
        group("mg g kg t",1,1000,1000000,1000000000);
        group("ml dl l",1,100,1000);
        group("s min h den dni",1,60,3600,86400,86400);
        group("c f",1,1);
    }
    private static void group(String names,long... factors){
        int i=0;
        for(String name:names.split(" ")){units.put(name,factors[i++]);groups.put(name,names);}
    }
    private static String show(BigDecimal x){
        return x.round(new MathContext(16,RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString().replace('.',',');
    }
    static String percent(String s){
        Matcher m=Pattern.compile(NUM).matcher(s.replace(',','.'));
        m.find();BigDecimal x=new BigDecimal(m.group());
        m.find();return show(x.multiply(new BigDecimal(m.group())).movePointLeft(2));
    }
    static String convert(String s){
        Matcher m=PARTS.matcher(s.replace(',','.').replace("°",""));
        if(!m.matches())throw new IllegalArgumentException("Skontroluj jednotky.");
        BigDecimal x=new BigDecimal(m.group(1));
        String a=m.group(2), b=m.group(3);
        if(!groups.get(a).equals(groups.get(b)))throw new IllegalArgumentException("Tieto jednotky sa nedajú navzájom previesť.");
        if(!a.equals(b)){
            if(a.equals("c"))x=x.multiply(new BigDecimal("1.8")).add(BigDecimal.valueOf(32));
            else if(a.equals("f"))x=x.subtract(BigDecimal.valueOf(32)).divide(new BigDecimal("1.8"),MathContext.DECIMAL128);
            else x=x.multiply(BigDecimal.valueOf(units.get(a))).divide(BigDecimal.valueOf(units.get(b)),MathContext.DECIMAL128);
        }
        return show(x)+" "+(b.matches("[cf]")?"°"+b.toUpperCase(Locale.ROOT):b);
    }
}
