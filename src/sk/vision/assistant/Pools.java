package sk.vision.assistant;
import android.widget.*;
import android.app.AlertDialog;
import java.util.*;
final class Pools {
 static volatile int revision;
 static boolean active(MainActivity a){return "auto".equals(a.brainPref())&&a.store.getBool("multi_enabled",false);}
 static Set<String> ids(MainActivity a,AiProviders.Provider p){
    Set<String> ids=new LinkedHashSet<>();
    Collections.addAll(ids,p.models);
    ids.add(a.providerModel(p.id));
    Collections.addAll(ids,a.store.get("pool_ids_"+p.id,"").split("\n"));
    ids.remove("");ids.remove(null);
    return ids;
 }
 static synchronized void remember(MainActivity a,String id,String model){
    Set<String> list=new LinkedHashSet<>(Arrays.asList(a.store.get("pool_ids_"+id,"").split("\n")));
    list.remove("");
    if(list.add(model))a.store.put("pool_ids_"+id,android.text.TextUtils.join("\n",list));
 }
 static String key(MainActivity a,String id,String model){return "checked_"+id+"_"+a.store.getInt("generation_"+id,0)+"_"+model;}
 static String off(String id,String model){return "skip_"+id+"_"+model;}
 static void record(MainActivity a,String id,String model,String k,Net.AiResult r){
    remember(a,id,model);
    boolean ok=r!=null&&r.ok&&r.text!=null&&!r.text.trim().isEmpty();
    a.store.put(k,ok?"OK":r!=null&&r.httpCode>=400?"HTTP "+r.httpCode:"Bez odpovede");
    revision++;
 }
 static boolean allowed(MainActivity a,String id,String model){
    return Rotation.allowed(a.store.get(key(a,id,model),""),a.store.getBool(off(id,model),false));
 }
 static class Entry {
    String id,m;
    Entry(String i,String model){id=i;m=model;}
    public String toString(){return id+" / "+m;}
 }
 static List<Entry> plan(MainActivity a,boolean advance){
    List<Entry> free=new ArrayList<>(),paid=new ArrayList<>();
    for(String id:AiProviders.routeOrder("auto",a.providersAvailable(),a.providersOn(),a.hasNetwork())){
        AiProviders.Provider p=AiProviders.byId(id);
        if(p==null||"offline".equals(id))continue;
        for(String m:ids(a,p))if(allowed(a,id,m)){
            boolean priced="openrouter".equals(id)&&!m.endsWith(":free")&&!"openrouter/free".equals(m);
            (p.free()&&!priced?free:paid).add(new Entry(id,m));
        }
    }
    int cursor=a.store.getInt("pool_turn",0);
    if(advance){a.store.putInt("pool_turn",(cursor+1)&Integer.MAX_VALUE);revision++;}
    // 8.11 D5: circuit-broken models drop out while an alternative
    // remains, and each tier is ordered by measured health (FREE
    // FIRST grouping is kept — see Rotation.orderByScore).
    return Rotation.orderByScore(healthy(a,free),healthy(a,paid),
        e->ModelHealth.score(a.store.get(ModelHealth.key(e.id,e.m),"")),cursor);
 }
 private static List<Entry> healthy(MainActivity a,List<Entry> in){
    List<Entry> alive=new ArrayList<>();
    long now=System.currentTimeMillis();
    for(Entry e:in){
        if(!ModelHealth.isOpen(a.store.get(ModelHealth.key(e.id,e.m),""),now))alive.add(e);
    }
    return alive.isEmpty()?in:alive;
 }
 static Net.AiResult call(MainActivity a,List<Entry> list,String sys,String user,int ticket){
    Net.AiResult r=new Net.AiResult();r.error="Over modely v sekcii API.";
    // 8.11 D5: one same-model retry budget shared by the whole call.
    FallbackPolicy.Budget budget=FallbackPolicy.newBudget();
    while(!list.isEmpty()&&!ModelTrace.expired()&&a.chatTicket.get()==ticket){
        Entry e=list.get(0);
        // 8.11 D5: a circuit-broken model is skipped without a call
        // while any other candidate remains; as the last candidate
        // it is still tried (a desperation half-open attempt).
        if(list.size()>1&&ModelHealth.isOpen(a.store.get(ModelHealth.key(e.id,e.m),""),System.currentTimeMillis())){
            list.remove(0);continue;
        }
        if(a.providerOn(e.id)&&a.providerConfigured(e.id)&&allowed(a,e.id,e.m)){
            r=a.callProviderModel(e.id,e.m,sys,user);
            // 8.8 verification + 8.11 D8: an OK reply with empty
            // text, or a bare technical leftover ("weather"), is
            // not an answer — fall through to the next model.
            if(r!=null&&((r.ok&&Verify.usable(r.text))||r.toolStarted))return r;
            if(r==null)r=new Net.AiResult();
            // 8.11 D5: a transient failure earns the same model
            // another attempt after a backoff, budget permitting,
            // before the pool moves on to the next model.
            int retry=0;
            while(FallbackPolicy.retrySame(r)&&budget.consume()
                    &&!ModelTrace.expired()&&a.chatTicket.get()==ticket){
                try{Thread.sleep(FallbackPolicy.backoffMs(retry++));}
                catch(InterruptedException ie){Thread.currentThread().interrupt();break;}
                r=a.callProviderModel(e.id,e.m,sys,user);
                if(r!=null&&((r.ok&&Verify.usable(r.text))||r.toolStarted))return r;
                if(r==null)r=new Net.AiResult();
            }
        }
        list.remove(0);
    }
    return r;
 }
 static void render(MainActivity a,AiProviders.Provider p,LinearLayout box){
    box.removeAllViews();
    for(String m:ids(a,p)){
        String state=a.store.get(key(a,p.id,m),"Neoverené");
        boolean ok="OK".equals(state),on=allowed(a,p.id,m);
        Switch sw=new Switch(a);
        sw.setTextSize(14);sw.setTextColor(ok?ModelPanel.MINT:ModelPanel.SOFT);
        sw.setChecked(on);sw.setEnabled(ok);
        sw.setPadding(0,a.dp(9),0,a.dp(9));
        String status=ok?"Overené · "+(on?"zapnuté":"vypnuté")+(a.providerOn(p.id)?"":" · služba vypnutá"):state;
        sw.setText(m+"\n"+status);
        sw.setOnCheckedChangeListener((v,b)->{
            a.store.putBool(off(p.id,m),!b);revision++;
            sw.setText(m+"\nOverené · "+(b?"zapnuté":"vypnuté")+(a.providerOn(p.id)?"":" · služba vypnutá"));
        });
        box.addView(sw);
    }
 }
 static void attach(MainActivity a,AiProviders.Provider p,LinearLayout card){
    LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
    Button test=a.button("Overiť modely a zapnúť Auto",true);
    card.addView(test);
    TextView info=ModelPanel.line(a,card,"Auto strieda overené modely. Ručne vypnuté zostanú vypnuté.",13,ModelPanel.SOFT,false);
    card.addView(box);render(a,p,box);
    test.setOnClickListener(v->{
        if(!a.providerOn(p.id)||!a.providerConfigured(p.id)){a.toast("Najprv ulož kľúč a zapni službu.");return;}
        Set<String> models=ids(a,p);
        new AlertDialog.Builder(a).setTitle(p.title+" · "+models.size()+" modelov")
          .setMessage("Každému uvedenému modelu pošlem test s uloženým kľúčom. Môže spotrebovať kvótu alebo kredit. Po úspechu prepnem chat na Auto.")
          .setNegativeButton("Zrušiť",null).setPositiveButton("Overiť",(d,w)->{
            if(!CloudModelsUi.busy.compareAndSet(false,true)){a.toast("Test už beží.");return;}
            new Thread(()->{
                int i=0,ok=0;
                try{
                    for(String m:models){
                        if(!a.providerOn(p.id)||a.isDestroyed())break;
                        if("openrouter".equals(p.id)&&!m.endsWith(":free")&&!"openrouter/free".equals(m))continue;
                        String msg=(++i)+" / "+models.size()+" · "+m;
                        a.ui.post(()->info.setText(msg));
                        Net.AiResult r=a.testProviderModel(p.id,m);
                        if("OK".equals(a.store.get(key(a,p.id,m),"")))ok++;
                        a.ui.post(()->render(a,p,box));
                        // 8.11 bugfix: a 429 is per-model on free
                        // tiers — it must not abort verification of
                        // the remaining models. Only an auth failure
                        // (401/403) plausibly hits every model of
                        // this provider with the same key.
                        if(r!=null&&(r.httpCode==401||r.httpCode==403))break;
                    }
                }finally{
                    CloudModelsUi.busy.set(false);
                    if(ok>0)enable(a);
                    String msg="Overené "+ok+" z "+i+" testovaných · preskočené "+(models.size()-i);
                    a.ui.post(()->info.setText(msg));
                }
            }).start();
          }).show();
    });
 }
 static void enable(MainActivity a){a.store.putBool("multi_enabled",true);a.store.put("brain_pref","auto");revision++;}
}
