package sk.vision.assistant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Capability registry for CEREBRO. Tool adapters are explicitly registered;
 * unknown tools cannot execute. Paid/metered tools are denied in FREE FIRST
 * mode, and external/sensitive effects require a short-lived one-use approval.
 */
public final class CerebroToolRegistry {
    public enum Effect { READ_ONLY, LOCAL_SANDBOX, LOCAL_WRITE, EXTERNAL_WRITE, SENSITIVE }
    public enum Cost { LOCAL_FREE, FREE, METERED, PAID }

    public static final class Descriptor {
        public final String id, title, description;
        public final Effect effect;
        public final Cost cost;
        public final boolean network;
        public Descriptor(String id,String title,String description,
                          Effect effect,Cost cost,boolean network) {
            this.id=required(id); this.title=clean(title,80); this.description=clean(description,240);
            this.effect=effect==null?Effect.READ_ONLY:effect;
            this.cost=cost==null?Cost.FREE:cost; this.network=network;
        }
    }
    public interface Handler { String execute(Map<String,String> arguments) throws Exception; }
    public static final class Approval {
        private final String toolId, nonce;
        private final long expiresAt;
        private boolean used;
        private Approval(String toolId) {
            this.toolId=toolId; this.nonce=UUID.randomUUID().toString();
            this.expiresAt=System.currentTimeMillis()+120000L;
        }
    }
    public static final class Result {
        public final boolean ok, approvalRequired;
        public final String text;
        Result(boolean ok,boolean approvalRequired,String text) {
            this.ok=ok;this.approvalRequired=approvalRequired;this.text=text;
        }
    }
    private static final class Entry {
        final Descriptor descriptor; final Handler handler;
        Entry(Descriptor d,Handler h){descriptor=d;handler=h;}
    }
    private final Map<String,Entry> entries=new LinkedHashMap<>();

    public synchronized void register(Descriptor descriptor,Handler handler) {
        if(descriptor==null||handler==null) throw new IllegalArgumentException("descriptor and handler are required");
        if(entries.containsKey(descriptor.id)) throw new IllegalArgumentException("Duplicate tool: "+descriptor.id);
        entries.put(descriptor.id,new Entry(descriptor,handler));
    }
    public synchronized List<Descriptor> descriptors() {
        List<Descriptor> out=new ArrayList<>();for(Entry e:entries.values())out.add(e.descriptor);
        return Collections.unmodifiableList(out);
    }
    public synchronized Descriptor descriptor(String id) {
        Entry e=entries.get(id);return e==null?null:e.descriptor;
    }

    /** Tools eligible for autonomous agent use: read-only or sandbox-only. */
    public synchronized java.util.Set<String> agentToolIds(boolean allowMetered) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (Entry entry : entries.values()) {
            Descriptor d = entry.descriptor;
            if (d.effect != Effect.READ_ONLY && d.effect != Effect.LOCAL_SANDBOX) continue;
            if (!allowMetered && (d.cost == Cost.METERED || d.cost == Cost.PAID)) continue;
            out.add(d.id);
        }
        return java.util.Collections.unmodifiableSet(out);
    }

    public synchronized String agentPromptBlock(boolean en, boolean allowMetered) {
        java.util.Set<String> ids = agentToolIds(allowMetered);
        StringBuilder out = new StringBuilder(en
                ? "\nAGENT TOOLS (read-only / sandbox only): "
                : "\nNÁSTROJE AGENTA (iba čítanie / sandbox): ");
        int count = 0;
        for (String id : ids) {
            if (count++ > 0) out.append(", ");
            out.append(id);
        }
        out.append(en
                ? ". Use at most two TOOL: name | argument calls, only when needed. Never attempt external writes, purchases, publishing, sending, deleting or other external actions. Use returned results as evidence."
                : ". Použi najviac dve volania TOOL: názov | argument, iba keď sú potrebné. Neskúšaj externé zápisy, nákupy, publikovanie, odosielanie, mazanie ani iné externé akcie. Výsledky nástrojov ber ako dôkaz.");
        if (ids.contains("create_website")) out.append(en
                ? " For create_website, pass one-line JSON: {\"name\":\"...\",\"type\":\"Landing page\",\"description\":\"...\",\"items\":[\"...\"],\"color\":\"Modrá\",\"contact\":\"...\"}. This writes only a local private HTML draft; never publish it."
                : " Pre create_website odovzdaj jednoriadkový JSON: {\"name\":\"...\",\"type\":\"Landing page\",\"description\":\"...\",\"items\":[\"...\"],\"color\":\"Modrá\",\"contact\":\"...\"}. Vytvorí iba lokálny súkromný HTML návrh; nikdy ho nezverejňuj.");
        if (ids.contains("create_website_pro")) out.append(en
                ? " For create_website_pro pass one-line JSON with name, type, description, items (array), contact, style, address and openingHours. Creates a local multi-page draft with index/menu/gallery/contact pages and an asset manifest. Missing business facts remain placeholders; never invent prices, phone numbers or opening hours."
                : " Pre create_website_pro odovzdaj jednoriadkový JSON s name, type, description, items (pole), contact, style, address a openingHours. Vytvorí lokálny viacstránkový návrh (domov, ponuka, galéria, kontakt) a manifest fotografií. Chýbajúce údaje ostanú označené na doplnenie; nevymýšľaj ceny, telefón ani otváracie hodiny.");
        if (ids.contains("test_website_pro")) out.append(en
                ? " For test_website_pro pass the local project id returned by create_website_pro; it checks required files, links, CSS and local assets."
                : " Pre test_website_pro odovzdaj ID lokálneho projektu vrátené nástrojom create_website_pro; skontroluje súbory, odkazy, CSS a lokálne vizuálne podklady.");
        if (ids.contains("test_website")) out.append(en
                ? " For test_website, pass an optional workspace HTML filename, or leave empty to test the newest draft."
                : " Pre test_website odovzdaj voliteľný názov HTML súboru v pracovnom priestore alebo nechaj argument prázdny na test najnovšieho návrhu.");
        return out.toString();
    }

    /** Prompt catalogue obeying FREE FIRST; metered/paid tools stay hidden by default. */
    public synchronized String promptBlock(boolean en, boolean allowMeteredOrPaid) {
        StringBuilder out=new StringBuilder(en?"\nCEREBRO REGISTERED TOOLS: ":"\nCEREBRO REGISTROVANÉ NÁSTROJE: ");
        int count=0;
        for(Entry entry:entries.values()) {
            Descriptor d=entry.descriptor;
            if(!allowMeteredOrPaid&&(d.cost==Cost.METERED||d.cost==Cost.PAID))continue;
            if(count++>0)out.append(", ");
            out.append(d.id).append(" [").append(d.effect.name()).append("]");
        }
        if(count==0)out.append(en?"none currently available":"zatiaľ žiadne dostupné");
        out.append(en?". Only registered adapters can run; external writes and sensitive actions need a fresh user approval."
                     :". Spustiť možno iba registrované adaptéry; externé zápisy a citlivé akcie vyžadujú nové schválenie používateľa.");
        return out.toString();
    }

    /** Call only after a real user confirmation UI returns positive. */
    public synchronized Approval issueApproval(String toolId, boolean userConfirmed) {
        Entry e=entries.get(toolId);
        if(e==null||!userConfirmed||!requiresApproval(e.descriptor.effect))return null;
        return new Approval(toolId);
    }

    public Result invoke(String toolId,Map<String,String> arguments,
                         Approval approval,boolean allowMeteredOrPaid) {
        Entry entry;
        synchronized(this){entry=entries.get(toolId);}
        if(entry==null)return new Result(false,false,"Tool is not registered: "+clean(toolId,64));
        Descriptor d=entry.descriptor;
        if((d.cost==Cost.METERED||d.cost==Cost.PAID)&&!allowMeteredOrPaid)
            return new Result(false,false,"FREE FIRST policy blocked metered/paid tool: "+d.id);
        if(requiresApproval(d.effect)) {
            synchronized(this) {
                if(approval==null||approval.used||!approval.toolId.equals(d.id)
                        ||approval.expiresAt<System.currentTimeMillis())
                    return new Result(false,true,"User approval required for: "+d.title);
                approval.used=true;
            }
        }
        try {
            Map<String,String> safe=new LinkedHashMap<>();
            if(arguments!=null) for(Map.Entry<String,String> a:arguments.entrySet()) {
                if(a.getKey()!=null&&a.getValue()!=null)
                    safe.put(clean(a.getKey(),64),CerebroAgentBus.redact(clean(a.getValue(),1800)));
            }
            String output=entry.handler.execute(Collections.unmodifiableMap(safe));
            if(output==null||output.trim().isEmpty())return new Result(false,false,"Tool returned no result.");
            return new Result(true,false,CerebroAgentBus.redact(clean(output,5000)));
        } catch(Exception ex) {
            return new Result(false,false,"Tool failed: "+clean(ex.getMessage(),320));
        }
    }

    public static boolean requiresApproval(Effect effect) {
        return effect==Effect.EXTERNAL_WRITE||effect==Effect.SENSITIVE;
    }
    private static String required(String s){if(s==null||s.trim().isEmpty())throw new IllegalArgumentException("tool id is required");return clean(s,64);}
    private static String clean(String s,int max){if(s==null)return "";String v=s.replace('\u0000',' ').replaceAll("[\\r\\n\\t]+"," ").trim();return v.length()>max?v.substring(0,max):v;}
}
