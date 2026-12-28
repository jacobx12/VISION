package sk.vision.assistant;

import android.app.AlertDialog;
import android.widget.Button;
import java.util.*;

final class ChatPicker {
    static void label(MainActivity a, Button b) {
        if(Pools.active(a)){b.setText("Auto · overené ("+Pools.plan(a,false).size()+")  ▾");return;}
        String id=a.activeBrain();
        String m="offline".equals(id)?a.offlineSpec().title:a.providerModel(id);
        b.setText(("auto".equals(a.brainPref())?"Auto  ·  ":"")+("none".equals(id)?"Vybrať model":id+" / "+m)+"  ▾");
    }
    static void show(MainActivity a,Button b){
        List<String> rows=new ArrayList<>();
        rows.add(a.store.getBool("multi_enabled",false)?"Auto · striedať overené":"Auto · dostupné zálohy");
        for(AiProviders.Provider p:AiProviders.ALL)
            rows.add(p.title+"   ·   "+(!a.providerOn(p.id)?"vypnuté":!a.providerConfigured(p.id)?"nastaviť":a.providerModel(p.id)));
        new AlertDialog.Builder(a).setTitle("Model pre ďalšie správy")
            .setItems(rows.toArray(new String[0]),(dialog,i)->{
                if(i==0){a.store.put("brain_pref","auto");label(a,b);return;}
                AiProviders.Provider p=AiProviders.ALL[i-1];
                boolean local="offline".equals(p.id);
                if(!a.providerOn(p.id)||(!local&&!a.providerConfigured(p.id))){
                    a.toast("Skontroluj prepínač a nastavenia služby.");a.showScreen("ai");return;
                }
                Set<String> ids=new LinkedHashSet<>();
                ids.addAll(Pools.ids(a,p));
                Collections.addAll(ids,p.models);
                if("nvidia".equals(p.id))ids.addAll(a.nvidiaVerifiedModels());
                ids.remove("");
                String[] models=ids.toArray(new String[0]),names=models.clone();
                if(local)for(int j=0;j<names.length;j++)names[j]=OfflineBrain.spec(models[j]).title;
                new AlertDialog.Builder(a).setTitle(p.title+" · výber modelu")
                  .setItems(names,(d,j)->{
                    String model=models[j];
                    if(local && (!Modules.enabled(a.store,"offlinebrain")||!OfflineBrain.isReady(a,OfflineBrain.spec(model)))){
                        a.toast("Najprv zapni modul a stiahni model.");a.showScreen("nastavenia");return;
                    }
                    Runnable save=()->{
                        a.store.put(p.modelPref,model);
                        if(local) OfflineBrain.closeEngine();
                        if("google".equals(p.id))a.store.putBool("google_model_pinned",true);
                        a.store.put("brain_pref",p.id);
                        label(a,b);
                    };
                    if(local){save.run();return;}
                    AlertDialog.Builder choice=new AlertDialog.Builder(a).setTitle(names[j])
                      .setMessage("Voľba sa uloží aj pre ďalšie správy. Cena závisí od účtu. Auto obnoví predvolené poradie služieb.")
                      .setPositiveButton("Len tento model",(x,y)->save.run()).setNegativeButton("Zrušiť",null);
                    if(p.free())choice.setNeutralButton("So zálohami",(x,y)->{
                        save.run();a.store.put("brain_pref",p.id+"_first");label(a,b);
                    });
                    choice.show();
                  }).setNegativeButton("Späť",(d,j)->show(a,b)).show();
            }).setNeutralButton("AI a kľúče",(d,i)->a.showScreen("ai")).show();
    }
}
