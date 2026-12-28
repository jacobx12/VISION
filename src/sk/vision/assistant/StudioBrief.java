package sk.vision.assistant;

import java.util.*;
import java.util.regex.Pattern;
import java.text.Normalizer;
final class StudioBrief {
    static String key(String x){
        return Normalizer.normalize(x==null?"":x,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT).trim();
    }
    private static final String[][] SECTORS={
        {"Pizzeria","pizz[a-z]*|piceri[a-z]*|pica|picu|pice"},
        {"Hotel","hotel[a-z]*|penzion[a-z]*|ubytovan[a-z]*|apartman[a-z]*"},
        {"Kaviareň","kaviar[a-z]*|cafe|espresso"},
        {"Bistro","bistr[a-z]*|burger[a-z]*|restaurac[a-z]*|restaurant|jedalen"},
        {"Kaderníctvo","kaderni[a-z]*|kadernick[a-z]*|vlasov[a-z]* salon[a-z]*"},
        {"Barber","barber[a-z]*|holicstv[a-z]*"},
        {"Autoservis","autoservis[a-z]*|pneuservis[a-z]*|autodieln[a-z]*|servis aut"},
        {"Fitness","fitness|fitnes|posilnovn[a-z]*|fitko|gym"},
        {"Pekáreň","pekar[eina][a-z]*|pekarn[a-z]*"},
        {"Fotograf","fotograf|fotografka|fotostudio"}
    };
    private static final Pattern[] patterns=new Pattern[SECTORS.length];
    static {
        for(int i=0;i<SECTORS.length;i++)
            patterns[i]=Pattern.compile("(?<![a-z])(?:"+SECTORS[i][1]+")(?![a-z])");
    }
    private static final Pattern NEG=Pattern.compile("(?:^|\\b)(?:nie(?: sme| som| je| su| ako)?|nie je to|nechcem|bez|ziadn[a-z]*|namiesto|vedla|oproti|pri|neponukame|nerobime|nepredavame)(?: (?:uz|to|vlastne|len|ziadn[a-z]*|dalsi[a-z]*|typick[a-z]*|taliansk[a-z]*)){0,3} *$");
    private static boolean negative(String text,int pos){
        return NEG.matcher(text.substring(Math.max(0,pos-80),pos)).find();
    }
    static boolean pizza(String x){
        String text=key(x);java.util.regex.Matcher m=patterns[0].matcher(text);
        while(m.find())if(!negative(text,m.start()))return true;
        return false;
    }
    static String type(String name,String typed,String desc,String items){
        String t=key(typed);
        boolean generic=t.isEmpty()||t.matches("biznis|business|firma|web|stranka|sluzby|food|gastro|restaurant|restauracia|jedlo|auto|ine");
        String context=key(name)+" ; "+key(desc);
        Set<String> matches=new LinkedHashSet<>(),excluded=new HashSet<>();
        for(int i=0;i<patterns.length;i++){
            java.util.regex.Matcher m=patterns[i].matcher(context);
            while(m.find()){
                String kind=SECTORS[i][0];
                if(negative(context,m.start()))excluded.add(kind);
                else matches.add(kind);
            }
        }
        if(!generic){
            if(NEG.matcher(t+" ").find())return "";
            for(int i=0;i<patterns.length;i++){
                java.util.regex.Matcher m=patterns[i].matcher(t);
                if(!m.find())continue;
                if(negative(t,m.start()))return type("", "",typed+"; "+desc,items);
                if(excluded.contains(SECTORS[i][0]))return "";
                return i==0?"Pizzeria":typed.trim();
            }
            return typed.trim();
        }
        matches.removeAll(excluded);
        if(matches.size()>1)return "";
        if(matches.size()==1)return matches.iterator().next();
        if(!excluded.contains("Pizzeria")&&(pizza(items)||key(items).matches("(?s).*(margherita|diavola|quattro formaggi).*")))return "Pizzeria";
        return typed==null?"":typed.trim();
    }
    static String chatName(String text){
        return text.trim().replaceFirst("(?iu)^(?:vytvor|urob|sprav)(?: mi)? (?:web|stránku|stranku|webovú stránku|webovu stranku)(?: pre)? +","").replaceFirst("[?!.]+$","").trim();
    }
    static String pizzaCss(boolean automatic){
        String base="/* vision-pizza */ .hero-media img,.menu-image img{object-fit:cover}.hero-media{aspect-ratio:1/1;height:auto}.hero h1{overflow-wrap:anywhere}.pizza-sample{font-size:14px;font-weight:bold;margin:16px 0}.menu-copy{min-width:0}";
        if(!automatic)return base;
        return base+"body{--bg:#fff5df;--text:#312116;--surface:#fffaf0;--surface-2:#eedfc2;--muted:#664435;--line:#d6b898;--accent:#af2c17;--accent-2:#245740;background:#fff5df;color:#312116}"
            +"body .hero{min-height:0;padding-top:48px;padding-bottom:52px;gap:4%}body .hero h1{color:#aa2717;font-weight:900;font-size:clamp(54px,7vw,100px);line-height:.98;letter-spacing:-.055em}"
            +"body .hero-media{border-radius:50% 50% 14px 14px;box-shadow:8px 8px 0 #e7cda2;overflow:hidden}body .hero-media:after{display:none}"
            +"body .brand-mark,body .button-primary,body .header-cta,body .menu-number{color:#fff7e2;background:#a62716}body .ticker{background:#1b5137;color:#fff4d8;border:none}body .ticker b{color:#ffbf75}"
            +"body .menu-card{border:1px solid #d6b898;border-radius:20px;overflow:hidden}body .menu-meta strong,body .section h2{color:#a62716}body .section{padding-top:58px;padding-bottom:58px}body .story-copy{background:#194b36;color:#fff4d8}body .story-copy .section-label{color:#fff4d8}"
            +"@media(max-width:760px){body .hero{padding:24px 20px 40px;gap:24px}body .hero h1{font-size:clamp(43px,13vw,68px)}body .hero-media{width:100%;height:auto;aspect-ratio:1.28;border-radius:22px}body .hero-copy{padding:0}body .hero-actions{margin-top:12px}}";
    }
    static String sampleNotice(){return "<p class=\"pizza-sample\">Ukážkové menu • doplňte vlastnú ponuku a ceny</p>";}
}
