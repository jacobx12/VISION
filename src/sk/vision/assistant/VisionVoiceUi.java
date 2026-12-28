package sk.vision.assistant;

import android.app.AlertDialog;
import android.widget.*;
import org.json.JSONObject;

final class VisionVoiceUi {
    static void add(MainActivity a, LinearLayout voice){
        Store s=a.store;
        VisionVoice profile=VisionVoice.from(s.get("voice_profile","CORE"));
        voice.addView(a.text("Profily upravujú výšku a tempo hlasu Androidu. Základný hlas vyber nižšie pre každý jazyk.",13,MainActivity.MUTED,false));
        Button pick=a.button("Profil • "+profile.title,true);
        pick.setOnClickListener(v->{
            VisionVoice[] all=VisionVoice.values();
            String[] labels=new String[all.length];
            for(int i=0;i<all.length;i++)labels[i]=all[i].title;
            new AlertDialog.Builder(a).setTitle("Vyber a vypočuj si profil")
              .setItems(labels,(d,i)->{
                s.put("voice_profile",all[i].name());
                a.applyVoiceSettings();a.speakSampleLang(a.lang());a.showScreen("nastavenia");
              }).show();
        });
        voice.addView(pick);
        Button presets=a.button("Moje hlasy • uložiť alebo použiť",false);
        presets.setOnClickListener(v->{
            String[] labels=new String[3];
            for(int i=0;i<3;i++)labels[i]=(i+1)+"   "+s.jsonObject("vision_preset_"+i).optString("name","Voľné miesto");
            new AlertDialog.Builder(a).setTitle("Moje hlasy").setItems(labels,(dialog,index)->{
                String key="vision_preset_"+index;
                JSONObject saved=s.jsonObject(key);
                EditText title=a.input("Názov hlasu",saved.optString("name",profile.title));
                AlertDialog.Builder box=new AlertDialog.Builder(a).setTitle("Hlas "+(index+1)).setView(title)
                    .setNegativeButton("Zrušiť",null)
                    .setNeutralButton(saved.has("name")?"Prepísať":"Uložiť",(b,k)->{
                        String name=title.getText().toString().trim();
                        try{
                            JSONObject data=new JSONObject().put("name",name.isEmpty()?profile.title:name)
                               .put("profile",profile.name()).put("pitch",s.getInt("voice_pitch",50))
                               .put("rate",s.getInt("voice_rate",50)).put("deep",s.getBool("deep_vocal",false))
                               .put("sk",s.get("tts_voice_sk","")).put("en",s.get("tts_voice_en",""));
                            s.put(key,data.toString());a.toast("Hlas uložený");
                        }catch(Exception e){a.toast("Hlas sa nepodarilo uložiť");}
                    });
                if(saved.has("name"))box.setPositiveButton("Použiť",(b,k)->{
                    s.put("voice_profile",VisionVoice.from(saved.optString("profile")).name());
                    s.putInt("voice_pitch",saved.optInt("pitch",50));s.putInt("voice_rate",saved.optInt("rate",50));
                    s.putBool("deep_vocal",saved.optBoolean("deep",false));
                    for(String lang:new String[]{"sk","en"})s.put("tts_voice_"+lang,saved.optString(lang));
                    a.speakSampleLang(a.lang());a.showScreen("nastavenia");
                });
                box.show();
            }).show();
        });
        voice.addView(presets);
    }
}
