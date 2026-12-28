package sk.vision.assistant;

import android.app.AlertDialog;
import android.content.*;
import android.widget.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class BugReportUi {
    static final AtomicBoolean running=new AtomicBoolean();
    static void open(MainActivity a){
        EditText description=new EditText(a);
        description.setHint("Čo si zadal a čo VISION urobil?");
        description.setMinLines(3);
        new AlertDialog.Builder(a).setTitle("Nahlásiť problém")
            .setView(description).setNegativeButton("Zrušiť",null)
            .setPositiveButton("Pripraviť report",(d,w)->{
                // 8.12 D11: real version (was hardcoded 8.7.7),
                // startup time and the last recorded crash.
                String crash=a.store.get("last_crash_report","");
                String report="VISION "+AppVersion.NAME+" · "+android.os.Build.MODEL+
                    " · Android "+android.os.Build.VERSION.RELEASE+
                    "\\nOpis: "+description.getText()+"\\nRežim: "+a.brainPref()+
                    "\\nModel v poradí: "+a.brainStatusText()+
                    "\\nŠtart appky: "+a.store.getLong("last_startup_ms",0)+" ms"+
                    (crash.isEmpty()?"":"\\nPosledný zaznamenaný pád:\\n"+crash)+
                    "\\nKomunikácia:\\n"+CommLog.text(a.store);
                EditText preview=new EditText(a);
                preview.setText(report);preview.setMinLines(6);
                new AlertDialog.Builder(a).setTitle("Skontroluj report")
                    .setView(preview).setNegativeButton("Zrušiť",null)
                    .setNeutralButton("Kopírovať",(x,y)->{
                        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
                        if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("VISION",preview.getText().toString()));
                    }).setPositiveButton("Zdieľať",(x,y)->{
                        Intent intent=new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT,preview.getText().toString());
                        a.startActivity(Intent.createChooser(intent,"Zdieľať report"));
                    }).show();
            }).show();
    }
    static void test(MainActivity a){
        new AlertDialog.Builder(a).setTitle("Test API")
            .setMessage("Pošle krátky test zapnutým cloudovým službám. Môže spotrebovať kredit.")
            .setNegativeButton("Zrušiť",null).setPositiveButton("Spustiť",(d,w)->{
                if(!running.compareAndSet(false,true)){a.toast("Test už beží.");return;}
                TextView output=new TextView(a);
                AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Test API")
                    .setView(output).setPositiveButton("OK",null).show();
                new Thread(()->{
                    StringBuilder report=new StringBuilder();
                    try{
                        for(AiProviders.Provider p:AiProviders.ALL){
                            if(!a.providerOn(p.id)||AiProviders.OFFLINE.equals(p.id))continue;
                            String model=a.providerModel(p.id);
                            a.ui.post(()->output.setText("Testujem "+p.title+"…"));
                            long t=android.os.SystemClock.elapsedRealtime();
                            Net.AiResult r=a.testProvider(p.id);
                            report.append(p.title).append(" / ").append(model).append("\\n")
                                .append(r.ok?"OK":"ZLYHAL").append(" · ")
                                .append(android.os.SystemClock.elapsedRealtime()-t).append(" ms");
                            if(!r.ok)report.append(" · ").append(r.error);
                            report.append("\\n\\n");
                        }
                    } catch(Exception e){report.append("Test prerušený.");}
                    finally{
                        running.set(false);
                        a.ui.post(()->output.setText(report.length()==0?"Žiadne zapnuté API.":report.toString()));
                    }
                }).start();
            }).show();
    }
}
