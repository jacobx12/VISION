package sk.vision.assistant;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.*;

/** Bounded, local-only pipelines. A UI handoff is allowed only as the last step. */
public final class CerebroPlan {
    private static final Pattern SEP=Pattern.compile("(?iu)\\s*(?:;|\\n+|,(?![0-9])|\\s+(?:a\\s+)?(?:potom|následne|nasledne)\\s+|\\s+a\\s+(?=(?:pridaj|dopln|doplň|skontroluj|otestuj|otvor|ukáž|ukaz|zobraz|exportuj|ulož|uloz|vypočítaj|vypocitaj|výsledok|vysledok|vytvor|nájdi|najdi)(?=\\s|$)))\\s*");
    private static final Pattern MATH=Pattern.compile("vysledok (vynasob|vydel|zvys o|zniz o) (?:cislom )?(-?[0-9]{1,16}(?:[.,][0-9]{1,8})?)");
    public enum End { NONE, PREVIEW, ZIP }
    public static final class Result {
        public final String text,project;
        public final End end;
        public final boolean ok;
        Result(String t,String p,End e,boolean success){text=t;project=p;end=e;ok=success;}
    }
    private final VisionLocal modules;
    private final List<String> steps=new ArrayList<>();
    private final Map<Integer,WebOrder> orders=new LinkedHashMap<>();
    public WebOrder pending(){
        if(error!=null)return null;
        for(WebOrder o:orders.values())if(o.incomplete())return o;
        return null;
    }
    public String summary(){
        List<String> labels=new ArrayList<>();
        for(int i=0;i<steps.size();i++){
            WebOrder order=orders.get(i);
            String step=steps.get(i);
            if(order!=null)step="Vytvoriť web "+order.name+(order.prices?" s cenníkom":"")+(order.booking?" • žiadosti o rezerváciu":"")+(order.gallery?" • galéria":order.hideGallery?" • bez galérie":"");
            if(step.equals("@web"))step="Skontrolovať web";
            if(step.startsWith("@num"))step="Výsledok "+step.substring(4);
            labels.add(step);
        }
        return String.join(" → ",labels)+(end==End.ZIP?" → uložiť ZIP":end==End.PREVIEW?" → náhľad":"");
    }
    private End end=End.NONE;
    private String error;
    private CerebroPlan(VisionLocal m){modules=m;}
    public static CerebroPlan parse(VisionLocal m,String raw){
        if(raw==null)return null;
        if(raw.length()>4096)return null;
        raw=raw.trim().replaceFirst("(?iu)^(?:potrebujem|chcem|priprav mi|vytvor mi|urob mi|sprav mi) +(?:vytvoriť |vytvorit |urobiť |urobit )?(?:web|stránku|stranku|webovú stránku|webovu stranku) +(?:pre +)?","Vytvor web pre ");
        String[] parts=SEP.split(raw.trim().replaceAll("[ \\t]+"," "),-1);
        if(!m.accepts(parts[0].trim())&&!WebOrder.isRequest(parts[0]))return null;
        if(parts.length<2&&!StudioBrief.key(parts[0]).matches("(?:vytvor|urob|sprav) .*"))return null;
        CerebroPlan p=new CerebroPlan(m);
        if(parts.length>6||raw.length()>1024){p.error="Plán môže mať najviac 6 krokov a 1 024 znakov.";return p;}
        boolean hasWeb=false,number=false;
        for(int i=0;i<parts.length;i++){
            String cmd=parts[i].trim().replaceFirst("(?iu)^(?:a +)?(?:potom |následne |nasledne |a )?","").trim();
            String key=VisionLocal.fold(cmd).replaceFirst("[?!.]+$","").trim();
            String why="Krok "+(i+1)+" • ";
            if(key.matches("(?:nie sme|sme|ide o|je to|nie je to|ale sme) .+")){
                WebOrder current=p.orders.get(p.steps.size()-1);
                if(current==null){p.error=why+"Chýba zadanie webu.";break;}
                current.industryClause(cmd);continue;
            }
            if(key.matches("(?:pridaj|dopln|zahrn|cennik|rezervaci|galeri|bez galerie|online rezervaci|moznost rezervaci).*")){
                WebOrder order=p.orders.get(p.steps.size()-1);
                if(order==null){p.error=why+"Najprv zadaj, aký web chceš vytvoriť.";break;}
                try{order.features(cmd);}catch(IllegalArgumentException ex){p.error=why+ex.getMessage();break;}
                continue;
            }
            if(key.matches("(?:otvor|ukaz|zobraz)(?: mi)? (?:jeho )?nahlad")||
               key.matches("(?:exportuj|uloz)(?: ho| web)? (?:ako |do )?zip")){
                if(!hasWeb||i!=parts.length-1){p.error=why+"Náhľad alebo ZIP patrí na koniec po vytvorení či kontrole webu.";break;}
                p.end=key.endsWith("zip")?End.ZIP:End.PREVIEW;
                break;
            }
            if(key.matches("(?:skontroluj|otestuj) (?:ho|tento web|tento projekt)")){
                if(!hasWeb){p.error=why+"Chýba web z predchádzajúceho kroku.";break;}
                cmd="@web";
            }else{
                Matcher math=MATH.matcher(key);
                if(math.matches()){
                    if(!number){p.error=why+"Potrebujem číselný výsledok z predchádzajúceho kroku.";break;}
                    String op=math.group(1);
                    cmd="@num"+(op.equals("vynasob")?"*":op.equals("vydel")?"/":op.equals("zvys o")?"+":"-")+math.group(2);
                }else if(cmd.startsWith("@")){p.error=why+"Neznámy príkaz.";break;}
            }
            WebOrder order=null;
            if(WebOrder.isRequest(cmd)){
                try{
                    order=WebOrder.from(cmd);
                    if(order.name.isEmpty()||order.name.length()>80)throw new IllegalArgumentException("Názov webu musí mať 1 až 80 znakov.");
                    cmd="Vytvor web pre "+order.name;
                }catch(IllegalArgumentException ex){p.error=why+ex.getMessage();break;}
            }
            VisionLocal.Reply r=m.inspect(sample(cmd));
            if(!r.ok||!r.handled){p.error=why+(r.handled?r.text:"Neznámy lokálny príkaz. Skús „Moduly“.");break;}
            if(order!=null&&r.module.equals("studio_new"))p.orders.put(p.steps.size(),order);
            if(r.module.equals("studio_new")||r.module.equals("studio_check"))hasWeb=true;
            number=r.module.equals("compute")||r.module.equals("percent");
            p.steps.add(cmd);
        }
        return p;
    }
    private static String sample(String cmd){
        return cmd.equals("@web")?"Skontroluj web vzor":cmd.startsWith("@num")?"1"+cmd.substring(4):cmd;
    }
    public Result run(BooleanSupplier stop){
        if(error!=null)return new Result(error+" Nič som nespustil.","",End.NONE,false);
        if(pending()!=null)return new Result("Doplň zadanie pre "+pending().name+". Nič som nespustil.","",End.NONE,false);
        for(String step:steps){
            VisionLocal.Reply now=modules.inspect(sample(step));
            if(!now.ok)return new Result(now.text+" Nič som nespustil.","",End.NONE,false);
        }
        String project="",last="";
        StringBuilder log=new StringBuilder();
        for(int i=0;i<steps.size();i++){
            if(stop.getAsBoolean())return halted(log,project);
            String cmd=steps.get(i);
            log.append(i+1).append(". ");
            // 8.12 D7: a step that fails at execution gets exactly
            // one retry before the plan stops with a truthful error.
            Exception failure=null;
            for(int attempt=1;attempt<=2;attempt++){
                if(attempt>1&&stop.getAsBoolean())return halted(log,project);
                try{
                    VisionLocal.Reply r;
                    if(orders.containsKey(i))r=modules.create(orders.get(i));
                    else if(cmd.startsWith("@num")){
                        r=modules.inspect(sample(cmd));
                        if(r.ok)r=new VisionLocal.Reply("Kalkulačka",VisionLocal.calculate(last+cmd.substring(4)),true,true);
                    }else r=modules.ask(cmd.equals("@web")?"Skontroluj web "+project:cmd);
                    if(!r.ok||!r.handled)throw new IllegalArgumentException(r.text);
                    if(!r.projectId.isEmpty())project=r.projectId;
                    last=r.text;
                    log.append(r.text);
                    if(attempt>1)log.append(" (po opakovanom pokuse)");
                    log.append('\n');
                    failure=null;
                    break;
                }catch(Exception e){
                    failure=e;
                }
            }
            if(failure!=null){
                return new Result(log+"Chyba • "+failure.getMessage()+" Ďalšie kroky som zastavil.",project,End.NONE,false);
            }
        }
        if(stop.getAsBoolean())return halted(log,project);
        if(end!=End.NONE)log.append(end==End.ZIP?"Vyber miesto na uloženie ZIP.":"Otváram náhľad webu.");
        return new Result(log.toString().trim(),project,end,true);
    }
    private Result halted(StringBuilder log,String project){
        return new Result(log+"Plán zastavený.",project,End.NONE,false);
    }
}
