package sk.vision.assistant;

import android.app.AlertDialog;
import android.widget.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class CloudModelsUi {
    static final AtomicBoolean busy=new AtomicBoolean();
    static void open(MainActivity a) {
        new AlertDialog.Builder(a).setTitle("Cloudové modely")
            .setMessage("Načíta bezplatné chatové modely OpenRoutera. Test odošle krátku požiadavku každému modelu a môže spotrebovať kvótu.")
            .setNegativeButton("Zrušiť",null)
            .setPositiveButton("Načítať a overiť",(d,w)->{
                if(!busy.compareAndSet(false,true)){a.toast("Overovanie už beží.");return;}
                String key=a.providerKey(AiProviders.OPENROUTER);
                if(!a.providerOn("openrouter")||key.isEmpty()){busy.set(false);a.toast("Najprv zapni službu a pridaj OpenRouter kľúč.");return;}
                TextView progress=new TextView(a);
                progress.setPadding(a.dp(16),a.dp(12),a.dp(16),a.dp(12));
                new AlertDialog.Builder(a).setTitle("Overovanie OpenRouter")
                    .setView(progress).setPositiveButton("OK",null).show();
                new Thread(()->{
                    List<String> good=new ArrayList<>(), bad=new ArrayList<>();
                    try{
                        ProviderModelDiscovery.Result catalog=ProviderModelDiscovery.fetch(AiProviders.OPENROUTER,key);
                        if(!catalog.ok()){
                            a.ui.post(()->progress.setText("Katalóg nedostupný · HTTP "+catalog.httpCode));
                            return;
                        }
                        int n=0;
                        for(ProviderModelDiscovery.ModelOption m:catalog.models){
                            if(!m.free||!m.chatCandidate)continue;
                            if(!a.providerOn("openrouter")||a.isDestroyed()||!key.equals(a.providerKey("openrouter")))break;
                            final int index=++n;
                            a.ui.post(()->progress.setText(index+" · "+m.id+"\nFunkčné "+good.size()+" · zlyhalo "+bad.size()));
                            Net.AiResult r=a.testProviderModel(AiProviders.OPENROUTER,m.id);
                            if(r!=null && r.ok)good.add(m.id);
                            else bad.add(m.id+" · "+(r==null?"chyba":r.httpCode>0?"HTTP "+r.httpCode:"bez odpovede"));
                            if(r!=null && (r.httpCode==401||r.httpCode==403||r.httpCode==429))break;
                        }
                        a.store.put("openrouter_verified",android.text.TextUtils.join("\n",good));
                        a.ui.post(()->{
                            if(a.isFinishing()||a.isDestroyed())return;
                            if(good.isEmpty()){progress.setText("Žiadny model neprešiel. "+android.text.TextUtils.join("\n",bad));return;}
                            Pools.enable(a);
                            progress.setText("Auto · overené "+good.size()+" · zlyhalo "+bad.size()+"\n"+android.text.TextUtils.join("\n",good));
                            if("ai".equals(a.currentScreen))a.showScreen("ai");
                        });
                    } catch(Exception e){a.ui.post(()->progress.setText("Overovanie zlyhalo · "+e.getClass().getSimpleName()));}
                    finally{busy.set(false);}
                }).start();
            }).show();
    }
}
