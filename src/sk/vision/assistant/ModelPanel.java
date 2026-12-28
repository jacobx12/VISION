package sk.vision.assistant;

import android.app.AlertDialog;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.Set;
import static sk.vision.assistant.AiProvidersUi.L;
import static sk.vision.assistant.AiProvidersUi.en;

/** Blue live panel and routing preview. Refreshes labels without losing edits. */
final class ModelPanel {
    static final int SKY=0xff70ceff, MINT=0xff65e3cf, AMBER=0xffffc680,
            INK=0xffeff7ff, SOFT=0xffaec5df;
    static TextView line(MainActivity a, LinearLayout box,String text,int size,int color,boolean bold) {
        TextView t=a.text(text,size,color,bold);
        t.setPadding(0,a.dp(4),0,a.dp(4));
        box.addView(t);
        return t;
    }

    static String history(MainActivity a,ModelTrace.Route r) {
        boolean english=en(a);
        StringBuilder text=new StringBuilder();
        if(r.dropped>0) text.append("… +").append(r.dropped).append("\n");
        int i=r.dropped;
        for(ModelTrace.Try t:r.attempts) {
            text.append(++i).append("   ");
            if(t.fallback) text.append("Fallback · ");
            if(t.retry) text.append(english?"Retry · ":"Opakovanie · ");
            text.append(t.provider).append(" / ").append(t.model)
                    .append("\n     ").append(t.state(english)).append("   ·   ").append(t.ms).append(" ms");
            if(!t.advice(english).isEmpty()) text.append("\n     ").append(t.advice(english));
            if(!t.actual.isEmpty()) text.append("\n     API  →  ").append(t.actual);
            text.append("\n\n");
        }
        return text.toString().trim();
    }
    static void status(MainActivity a, TextView t, ModelTrace.Route route) {
        boolean testing=route!=null && route.kind==ModelTrace.Kind.TEST;
        if(route==null) {
            t.setText(L(a,"Zatiaľ bez požiadavky","No request yet"));
            t.setTextColor(SOFT);
            t.setClickable(false);
            return;
        }
        ModelTrace.Try end=route.end();
        boolean fallback=false;
        for(ModelTrace.Try s:route.attempts) if(s.fallback) fallback=true;
        String time=android.text.format.DateFormat.format("HH:mm:ss",route.ended).toString();
        String title=route.kind+"   ·   "+time+(fallback?"   ·   Fallback":"");
        String state=end.ok?(testing?"OK":L(a,"Odpovedal","Answered")):end.state(en(a));
        String source=end.blocked?L(a,"Výber","Selection"):"offline".equals(end.provider)?L(a,"V telefóne","On device"):
                end.actual.isEmpty()?L(a,"Žiadaný model","Requested model"):L(a,"Model podľa API","API model");
        if(end.blocked) state+=" · "+end.advice(en(a));
        t.setText(title+"\n"+state+"   ·   "+end.provider+"   ·   "+end.ms+" ms\n"
                +source+"  /  "+end.name()+"\n"+L(a,"Zobraziť pokusy","View attempts")+"  ("+
                (route.dropped+route.attempts.size())+")    ›");
        t.setTextColor(end.ok?INK:AMBER);
        t.setOnClickListener(v->new AlertDialog.Builder(a).setTitle(title)
                .setMessage(history(a,route)).setPositiveButton("OK",null)
                .setNeutralButton(L(a,"Kopírovať priebeh","Copy details"),(dialog,which)->{
                    android.content.ClipboardManager cm=a.getSystemService(android.content.ClipboardManager.class);
                    if(cm!=null) cm.setPrimaryClip(android.content.ClipData.newPlainText("VISION",
                            "VISION 8.7.3 · "+title+"\n"+history(a,route)));
                }).show());
    }
    static void attach(MainActivity a) {
        LinearLayout live=a.card(null);
        live.setBackground(a.panelBg(0xff092344,0xff27649d));
        TextView title=line(a,live,L(a,"VISION   /   MODELY","VISION   /   MODELS"),12,SKY,true);
        title.setLetterSpacing(0.13f);
        TextView now=line(a,live,"",20,MINT,true);
        line(a,live,L(a,"POSLEDNÁ POŽIADAVKA","LAST REQUEST"),11,SKY,true);
        TextView result=line(a,live,"",14,INK,false);
        TextView test=line(a,live,"",13,SOFT,false);
        line(a,live,L(a,"História od spustenia aplikácie","History since app launch"),11,SOFT,false);
        a.content.addView(live);
        LinearLayout plan=a.card(null);
        plan.setBackground(a.panelBg(0xff0c1c33,0xff234c76));
        line(a,plan,L(a,"PORADIE PRE CHAT","CHAT ROUTE"),12,SKY,true);
        String pref=a.brainPref();
        String mode=pref.endsWith("_first")?pref.substring(0,pref.length()-6)+L(a," + zálohy"," + backups"):
                "auto".equals(pref)?"Auto":"offline".equals(pref)?L(a,"Len offline","Offline only"):
                AiProviders.label(pref,en(a));
        Button choose=a.button(mode+"   ▾",false);
        choose.setOnClickListener(v->modes(a));
        Button helium=a.button("Gemini Helium",true);
        helium.setOnClickListener(v->helium(a));
        LinearLayout bar=a.row();
        a.addDockBtn(bar,choose,1.08f); a.addDockBtn(bar,helium,1);
        plan.addView(bar);
        TextView count=line(a,plan,"",12,SOFT,true);
        TextView order=line(a,plan,"",14,INK,false);
        TextView inner=line(a,plan,"",12,SKY,true);
        line(a,plan,L(a,"Auto uprednostňuje služby s free plánom. Limity a ceny určuje tvoj účet. Pri výpadku siete má prednosť lokálny model v automatických režimoch.",
                "Auto prioritizes free-tier services. Charges depend on your account. Automatic modes prefer local when offline."),12,SOFT,false);
        Set<String> ready=a.providersAvailable(), on=a.providersOn();
        // 8.10 F: the "Tip katalógu" line was removed. ModelCatalog
        // .recommend scored models with hard-coded TEXT/UNTESTED
        // inputs and the result decided nothing — it only looked
        // like intelligent selection. The catalog code stays for
        // the day routing really consumes it (diagnostics D5);
        // until then the UI does not promise what it does not do.
        a.content.addView(plan);
        Runnable poll=new Runnable(){
            long version=-1;
            Boolean network;
            int update=-1; public void run(){
                long next=ModelTrace.revision();
                if(next!=version) {
                    version=next;
                    String running=ModelTrace.running(en(a));
                    now.setText(running.isEmpty()?L(a,"○  Nečinné","○  Idle"):
                            L(a,"●  Práve beží\n","●  Running now\n")+running);
                    now.setTextColor(running.isEmpty()?INK:MINT);
                    status(a,result,ModelTrace.completed(false));
                    ModelTrace.Route tr=ModelTrace.completed(true);
                    test.setVisibility(tr==null?View.GONE:View.VISIBLE);
                    if(tr!=null) status(a,test,tr);
                }
                boolean online=a.hasNetwork();
                if(network==null || network!=online||update!=Pools.revision) {
                    update=Pools.revision;
                    network=online;
                    List<String> chain=AiProviders.routeOrder(pref,ready,on,online);
                    count.setText(L(a,"Zapnuté ","Enabled ")+on.size()+" / "+AiProviders.ALL.length+
                            L(a,"    ·    V poradí ","    ·    In route ")+chain.size()+
                            (online?"    ·    Online":"    ·    Offline"));
                    StringBuilder sequence=new StringBuilder(), extra=new StringBuilder();
                    for(String id:chain) {
                        String m="offline".equals(id)?a.offlineSpec().title:a.providerModel(id);
                        sequence.append(sequence.length()==0?L(a,"Prvý","First"):L(a,"Záloha ","Backup ")+chain.indexOf(id))
                                .append("   ·   ").append(AiProviders.byId(id).title)
                                .append("\n").append(m).append("\n");
                        if("google".equals(id)) {
                            if(!m.equals(a.googleChatModel("smart"))) extra.append(L(a,"Smart môže začať cez Gemini 3.8 Flash.\n","Smart may start with Gemini 3.8 Flash.\n"));
                            extra.append("Google  ·  ").append(android.text.TextUtils.join(" → ",Brain.ladder(m))).append("\n");
                        }
                        if("nvidia".equals(id)) extra.append("NVIDIA  ·  HTTP 404  ·  ").append(android.text.TextUtils.join(" → ",Brain.nvidiaLadder(m))).append("\n");
                    }
                    order.setText(chain.isEmpty()?L(a,"Bez dostupného modelu. Skontroluj prepínače a kľúče.","No model available. Check switches and keys."):sequence.toString().trim());
                    inner.setVisibility(extra.length()==0?View.GONE:View.VISIBLE);
                    inner.setText(L(a,"Zálohy v rámci služby  ›","In-provider backups  ›"));
                    inner.setMinHeight(a.dp(40));
                    inner.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Fallback")
                            .setMessage(extra.toString().trim()+L(a,"\n\nPri chybe prístupu sa ďalšie modely služby preskočia.","\n\nAccess errors skip remaining models in that service."))
                            .setPositiveButton("OK",null).show());
                    if(Pools.active(a)){
                        choose.setText("Auto · overené ▾");
                        List<Pools.Entry> seq=Pools.plan(a,false);
                        count.setText("Zapnuté a overené · "+seq.size());
                        order.setText(seq.isEmpty()?"Over modely v karte služby.":"Ďalší · "+seq.get(0));
                        inner.setVisibility(View.VISIBLE);
                        inner.setText("Celé poradie ›");
                        inner.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Auto").setMessage(android.text.TextUtils.join("\n",seq)).setPositiveButton("OK",null).show());
                    }
                }
                if(live.isAttachedToWindow()) live.postDelayed(this,500);
            }
        };
        poll.run();
        live.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){ v.removeCallbacks(poll); v.post(poll); }
            public void onViewDetachedFromWindow(View v){ v.removeCallbacks(poll); }
        });
    }
    static void modes(MainActivity a) {
        String[] names={"Auto",L(a,"Google + zálohy","Google + backups"),L(a,"Len offline","Offline only")};
        String[] ids={"auto","google_first","offline"};
        new AlertDialog.Builder(a).setTitle(L(a,"Režim chatu","Chat mode")).setItems(names,(d,i)->{
            a.store.put("brain_pref",ids[i]);a.showScreen("ai");
        }).show();
    }
    static void helium(MainActivity a) {
        boolean ready=a.providerConfigured("google");
        boolean on=a.providerOn("google");
        String msg=L(a,"Nastaviť Helium ako prvý model online? Pri chybe sa môžu použiť ďalšie modely Google a zapnuté zálohy. Cena závisí od tvojho Google API projektu.",
                "Use Helium first online? Failures may use other Google models and enabled backups. Charges depend on your Google API project.");
        if(!ready || !on) msg+=L(a,"\n\nV karte Google ešte skontroluj kľúč a prepínač. Dovtedy môže odpovedať záloha.",
                "\n\nCheck the key and switch in the Google card. A backup may answer until then.");
        a.confirm("Gemini Helium",msg,()->{
            a.store.putSync("gemini_model",Brain.HELIUM);
            a.store.putSync("brain_pref","google_first");
            a.showScreen("ai");
        });
    }
}
