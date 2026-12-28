package sk.vision.assistant;

import java.io.File;
import java.math.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import sk.vision.assistant.CerebroToolRegistry.*;

/** Trusted built-in adapters only. Call on the private workspace worker. */
public final class VisionLocal {
    private final CerebroToolRegistry tools=new CerebroToolRegistry();
    private final Map<String,Pattern> routes=new LinkedHashMap<>();
    private final File root;
    public interface Settings { boolean enabled(String id); }
    private final Settings settings;
    public VisionLocal(File workspace){this(workspace,id->true);}
    public VisionLocal(File workspace,Settings settings){
        this.settings=settings;
        root=Objects.requireNonNull(workspace);
        add("projects_find","Projekty",Effect.READ_ONLY,
            "(?:najdi|vyhladaj|ukaz|zobraz|vypis)(?: mi)? (?:vsetky )?(?:ulozene )?(?:projekty?|weby?)(?: (.+))?",a->{
                String query=fold(a.get("input"));
                List<String> hits=find(query);
                if(hits.isEmpty())return "V uložených weboch som nič nenašiel.";
                return "Nájdené weby ("+hits.size()+"): "+hits.subList(0,Math.min(20,hits.size()));
            });
        add("studio_new","Creative Studio",Effect.LOCAL_SANDBOX,
            "(?:vytvor|urob|sprav)(?: mi)? (?:web|stranku|webovu stranku)(?: pre)? (.{1,80})",a->{
                WebOrder o=WebOrder.from("Vytvor web pre "+a.get("input"));
                WebsiteProjectEngine.Result qa=build(o);
                return qa.projectId+"|"+qa.passed;
            });
        add("studio_check","Kontrola webu",Effect.READ_ONLY,
            "(?:skontroluj|otestuj)(?: mi)? (?:web|projekt) (.+)",a->{
                String query=fold(a.get("input"));
                List<String> hits=find(query);
                if(hits.contains(query))hits=Collections.singletonList(query);
                if(hits.size()!=1)throw new IllegalArgumentException(hits.isEmpty()?"Projekt sa nenašiel.":"Spresni ID projektu: "+hits.subList(0,Math.min(10,hits.size())));
                WebsiteProjectEngine.Result r=new StudioFlow(root).check(hits.get(0));
                if(!r.ok)throw new IllegalStateException(r.message);
                return hits.get(0)+"|"+r.passed;
            });
        add("percent","Percentá",Effect.READ_ONLY,VisionUtilities.PERCENT,
            a->VisionUtilities.percent(fold(a.get("input"))));
        add("units","Prevod jednotiek",Effect.READ_ONLY,VisionUtilities.CONVERT,
            a->VisionUtilities.convert(fold(a.get("input"))));
        add("studio_search","Obsah webov",Effect.READ_ONLY,
            "(?:najdi|hladaj|vyhladaj)(?: mi)? (?:v projektoch|vo weboch|na weboch) (.{1,80})",
            a->search(fold(a.get("input"))));
        add("compute","Kalkulačka",Effect.READ_ONLY,
            "(?:(?:vypocitaj|kolko je)(?: mi)? )?(-?[0-9]{1,16}(?:[.,][0-9]{1,8})? *[+*/×÷x-] *-?[0-9]{1,16}(?:[.,][0-9]{1,8})?)",
            a->calculate(a.get("input")));
    }
    public synchronized void add(String id,String title,Effect effect,String expression,Handler action){
        if(effect!=Effect.READ_ONLY && effect!=Effect.LOCAL_SANDBOX)throw new IllegalArgumentException("Only local work");
        Pattern p=Pattern.compile(expression);
        if(p.matcher("").groupCount()!=1)throw new IllegalArgumentException("One argument group required");
        tools.register(new Descriptor(id,title,title,effect,Cost.LOCAL_FREE,false),action);
        routes.put(id,p);
    }
    public static final class Reply {
        public final String module,text,projectId;
        public final boolean handled,ok;
        Reply(String m,String t,boolean h,boolean o){this(m,t,h,o,"");}
        Reply(String m,String t,boolean h,boolean o,String project){projectId=project;module=m;text=t;handled=h;ok=o;}
    }
    public List<Descriptor> catalog(){return tools.descriptors();}
    public static String example(String id){
        switch(id){
            case "projects_find":return "Ukáž mi projekty";
            case "studio_new":return "Vytvor mi web pre Hotel Lúna";
            case "studio_check":return "Skontroluj web Lúna";
            case "studio_search":return "Nájdi v projektoch raňajky";
            case "percent":return "Koľko je 15 percent zo 120?";
            case "units":return "Preveď 2,5 km na m";
            case "compute":return "Vypočítaj 35 × 4";
            default:return "";
        }
    }
    public synchronized boolean accepts(String raw){
        if(raw==null||raw.length()>512)return false;
        String key=fold(Normalizer.normalize(raw,Normalizer.Form.NFC).trim().replaceAll("\\s+"," ").replaceFirst("[?!.]+$","").trim());
        if(key.equals("moduly")||key.equals("co vies")||key.equals("ukaz moduly"))return true;
        for(Pattern p:routes.values())if(p.matcher(key).matches())return true;
        return false;
    }
    private WebsiteProjectEngine.Result build(WebOrder order)throws Exception{
        if(!settings.enabled("studio_new"))throw new IllegalStateException("Creative Studio je vypnuté.");
        StudioEditor editor=new StudioEditor(order.spec());
        if(order.hideGallery)editor.hide(StudioComponents.Block.GALLERY);
        if(order.gallery&&!editor.blocks().contains(StudioComponents.Block.GALLERY))
            editor.place(StudioComponents.Block.GALLERY,1);
        return new StudioFlow(root).build(editor,StudioFlow.newKey());
    }
    Reply create(WebOrder order)throws Exception{
        WebsiteProjectEngine.Result qa=build(order);
        String msg="Vytvoril som "+qa.projectId+" • "+order.type+" • 4 stránky • "+qa.passed+" kontrol.";
        if(order.prices)msg+=" Cenník je v ponuke.";
        if(order.booking)msg+=" Žiadosti o rezerváciu prijíma prevádzka cez kontakt.";
        if(StudioBrief.pizza(order.type)&&order.items.isEmpty())msg+=" Menu je ukážkové.";
        return new Reply("Creative Studio",msg+" Web je uložený lokálne v Studiu.",true,true,qa.projectId);
    }
    String unclearBrief(String raw){
        Reply check=inspect(raw);
        if(!check.ok||!check.module.equals("studio_new"))return "";
        String name=StudioBrief.chatName(raw);
        return StudioBrief.type(name,"","","").isEmpty()?name:"";
    }
    public Reply ask(String raw){return resolve(raw,false);}
    Reply inspect(String raw){return resolve(raw,true);}
    private Reply resolve(String raw,boolean dry){
        if(raw==null||raw.length()>512)return new Reply("","Skús kratšiu otázku.",false,false);
        String s=Normalizer.normalize(raw,Normalizer.Form.NFC).trim().replaceAll("\\s+"," ").replaceFirst("[?!.]+$","").trim();
        String key=fold(s);
        if(key.length()!=s.length())return new Reply("","Nerozpoznaný vstup.",false,false);
        if(key.equals("co vies")||key.equals("moduly")||key.equals("ukaz moduly")){
            List<String> labels=new ArrayList<>();
            for(Descriptor d:catalog())if(settings.enabled(d.id))labels.add(d.title+" • "+example(d.id));
            return new Reply("CEREBRO",labels.isEmpty()?"Lokálne moduly sú vypnuté.":"Aktívne moduly\n"+String.join("\n",labels),true,true);
        }
        String id=null,arg="";
        synchronized(this){for(Map.Entry<String,Pattern> route:routes.entrySet()){
            Matcher m=route.getValue().matcher(key);
            if(!m.matches())continue;
            if(id!=null)return new Reply("","Zadanie má viac významov. Spresni ho.",true,false);
            id=route.getKey();
            if(m.start(1)>=0)arg=s.substring(m.start(1),m.end(1));
        }
        }
        if(id==null)return new Reply("","Lokálny modul sa nenašiel.",false,false);
        if(!settings.enabled(id))return new Reply("CEREBRO",tools.descriptor(id).title+
            " • modul je vypnutý. Zapni ho v Nastaveniach v časti Lokálne moduly.",true,false);
        if(tools.descriptor(id).effect==Effect.LOCAL_SANDBOX &&
            (arg.isEmpty()||fold(arg).matches(".*(?: a |;|https?://|/|\\\\).*")))
            return new Reply("CEREBRO","Zadaj samostatne názov webu.",true,false);
        if(dry)return new Reply(id,tools.descriptor(id).title,true,true);
        Result r=tools.invoke(id,Collections.singletonMap("input",arg),null,false);
        if(r.ok&&(id.equals("studio_new")||id.equals("studio_check"))){
            int at=r.text.indexOf('|');
            String project=r.text.substring(0,at);
            if(id.equals("studio_check"))return new Reply("Kontrola webu",project+" • "+r.text.substring(at+1)+" kontrol prešlo.",true,true,project);
            return new Reply("Creative Studio","Vytvorený lokálny návrh "+project+" • 4 stránky • "+
                r.text.substring(at+1)+" kontrol. Koncept je v štúdiu. Pre náhľad alebo ZIP povedz „Otvor posledný web“. Web nie je zverejnený.",true,true,project);
        }
        return new Reply(tools.descriptor(id).title,r.text.replaceFirst("^Tool failed: ",""),true,r.ok);
    }
    static String fold(String s){
        return Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT);
    }
    private List<String> find(String q)throws Exception{
        File dir=new File(root.getCanonicalFile(),"projects");
        if(!dir.equals(dir.getCanonicalFile()))throw new IllegalStateException("Neplatný priečinok");
        List<String> hits=new ArrayList<>();
        File[] files=dir.listFiles();
        if(files!=null)for(File f:files){
            String id=f.getName();
            if(id.matches("[a-z0-9-]{1,66}") && id.contains(q.replace(' ','-')) && f.equals(f.getCanonicalFile())
                && new File(f,"vision-project.json").isFile())hits.add(id);
        }
        Collections.sort(hits);return hits;
    }
    private String search(String q)throws Exception{
        List<String> hits=new ArrayList<>();
        File base=new File(root.getCanonicalFile(),"projects");
        int budget=16*1024*1024;
        boolean incomplete=false;
        outer:for(String id:find("")){
            for(String page:new String[]{"index.html","menu.html","galeria.html","kontakt.html"}){
                File file=new File(new File(base,id),page);
                if(!file.isFile())continue;
                if(!file.equals(file.getCanonicalFile())||file.length()>524288){incomplete=true;continue;}
                if(file.length()>budget){incomplete=true;break outer;}
                byte[] bytes=java.nio.file.Files.readAllBytes(file.toPath());
                budget-=bytes.length;
                String body=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
                String plain=body.replaceAll("(?is)<(script|style|head)\\b[^>]*>.*?</\\1>"," ")
                    .replaceAll("<[^>]*>"," ").replace("&amp;","&").replace("&nbsp;"," ").replaceAll("\\s+"," ").trim();
                String key=fold(plain);
                int pos=key.indexOf(q);
                if(pos<0)continue;
                String part=key.length()==plain.length()?plain:key;
                hits.add(id+" / "+page+" • "+part.substring(Math.max(0,pos-32),Math.min(part.length(),pos+q.length()+42)));
                if(hits.size()>=10){incomplete=true;break outer;}
            }
        }
        return (hits.isEmpty()?"V obsahu webov som nič nenašiel.":String.join("  |  ",hits))
            +(incomplete?" (Obmedzené výsledky.)":"");
    }
    static String calculate(String s){
        s=s.replace(" ","").replace(',','.').replace('×','*').replace('x','*').replace('÷','/');
        int i=1;while("+-*/".indexOf(s.charAt(i))<0)i++;
        BigDecimal a=new BigDecimal(s.substring(0,i)),b=new BigDecimal(s.substring(i+1)),r;
        switch(s.charAt(i)){
            case '+':r=a.add(b);break;
            case '-':r=a.subtract(b);break;
            case '*':r=a.multiply(b);break;
            default:if(b.signum()==0)throw new IllegalArgumentException("Nulou sa nedá deliť.");
                r=a.divide(b,MathContext.DECIMAL128);
        }
        return r.stripTrailingZeros().toPlainString().replace('.',',');
    }
}
