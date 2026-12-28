package sk.vision.assistant;

import android.app.*;
import android.content.*;
import android.media.*;
import android.widget.*;
import java.io.*;
import static sk.vision.assistant.VoiceCorpus.*;

final class VoiceLab {
    private final MainActivity a;
    private static final int EXPORT=8462;
    private MediaPlayer player;
    private Take take;
    private boolean exporting;
    private static class Take {volatile boolean stop,cancel;}
    VoiceLab(MainActivity a){this.a=a;}
    private File folder(int slot){return new File(a.getNoBackupFilesDir(),"voice-sk-"+slot);}
    void open(){
        if(exporting || take!=null){a.toast("Počkaj na dokončenie.");return;}
        String[] names=new String[3];
        for(int i=0;i<3;i++)names[i]="Hlas "+(i+1)+"     "+count(folder(i))+" / "+lines.length;
        new AlertDialog.Builder(a).setTitle("VISION • Nahrávky").setItems(names,(d,i)->list(i)).show();
    }
    private void list(int slot){
        File dir=folder(slot);
        String[] text=new String[lines.length];
        for(int i=0;i<text.length;i++)text[i]=(clip(dir,i).isFile()?"✓  ":"")+(i+1)+". "+lines[i];
        AlertDialog.Builder menu=new AlertDialog.Builder(a).setTitle("Hlas "+(slot+1)+"  •  "+count(dir)+"/"+lines.length)
            .setItems(text,(d,i)->edit(slot,i)).setNegativeButton("Späť",(d,w)->open());
        if(count(dir)>0)menu.setPositiveButton("Exportovať ZIP",(d,w)->{
            a.store.putInt("lab_export_slot",slot);
            try{a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"VISION-hlas-"+(slot+1)+".zip"),EXPORT);}
            catch(Exception e){a.toast("Výber súboru nie je dostupný.");}
        });
        menu.show();
    }
    boolean result(int code,int status,Intent data){
        if(code!=EXPORT)return false;
        int slot=a.store.getInt("lab_export_slot",-1);
        if(status!=Activity.RESULT_OK || data==null || data.getData()==null || slot<0 || slot>2)return true;
        exporting=true;
        new Thread(()->{
            boolean ok=false;
            try(OutputStream out=a.getContentResolver().openOutputStream(data.getData(),"wt")){
                export(folder(slot),out);ok=true;
            }catch(Exception e){ok=false;}
            final boolean done=ok;
            a.ui.post(()->{exporting=false;if(!a.isDestroyed())a.toast(done?"Hlas a prepisy sú uložené v ZIP.":"Export zlyhal.");});
        }).start();
        return true;
    }
    private void edit(int slot,int i){
        File f=clip(folder(slot),i);
        LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
        Button record=a.button(f.exists()?"Nahrať znova":"Nahrať vetu",true);
        Button listen=a.button("Prehrať",false),remove=a.button("Vymazať",false);
        box.addView(record);box.addView(listen);box.addView(remove);
        listen.setEnabled(f.exists());remove.setEnabled(f.exists());
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(lines[i])
            .setMessage("Nahraj svoj hlas alebo hlas so súhlasom hovoriaceho. Prečítaj presne túto vetu. Limit je 15 sekúnd. Nová platná nahrávka nahradí predošlú. Zvuk zostáva v aplikácii až do exportu.")
            .setView(box).setNegativeButton("Zoznam",(d,w)->list(slot)).create();
        dialog.setOnDismissListener(d->pause());
        remove.setOnClickListener(v->new AlertDialog.Builder(a).setMessage("Vymazať túto vetu?")
            .setPositiveButton("Vymazať",(d,w)->{pause();if(!f.delete())a.toast("Vymazanie zlyhalo.");dialog.dismiss();list(slot);})
            .setNegativeButton("Zrušiť",null).show());
        listen.setOnClickListener(v->{
            if(player!=null){stopPlayer();return;}
            if(a.listening){a.toast("Najprv ukonči počúvanie.");return;}
            a.stopSpeaking();WakeWord.pauseFor(a,17000);
            try{
                player=new MediaPlayer();player.setDataSource(f.getAbsolutePath());
                player.setOnCompletionListener(p->{if(player==p)stopPlayer();});
                player.setOnErrorListener((p,x,y)->{if(player==p)stopPlayer();return true;});
                player.prepare();player.start();
            }catch(Exception e){stopPlayer();a.toast("Prehratie zlyhalo.");}
        });
        record.setOnClickListener(v->{
            if(take!=null){take.stop=true;record.setEnabled(false);return;}
            if(a.listening){a.toast("Najprv ukonči počúvanie.");return;}
            if(a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=0){
                a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},8463);return;
            }
            stopPlayer();a.stopSpeaking();WakeWord.pauseFor(a,18000);
            Take t=new Take();take=t;
            record.setText("Pripravujem mikrofón…");listen.setEnabled(false);remove.setEnabled(false);
            new Thread(()->{
                String issue=capture(t,f,record);
                a.ui.post(()->{
                    take=null;WakeWord.resumeNow(a);
                    if(!dialog.isShowing() || a.isDestroyed())return;
                    listen.setEnabled(f.exists());remove.setEnabled(f.exists());
                    record.setEnabled(true);record.setText(f.exists()?"Nahrať znova":"Nahrať vetu");
                    if(!t.cancel)a.toast(issue==null?"Veta uložená. Vypočuj si ju.":issue);
                });
            }).start();
        });
        dialog.show();
    }
    private String capture(Take t,File f,Button button){
        AudioRecord mic=null;
        try{
            Thread.sleep(450);
            if(t.cancel||t.stop)return null;
            int channel=AudioFormat.CHANNEL_IN_MONO,format=AudioFormat.ENCODING_PCM_16BIT;
            int size=AudioRecord.getMinBufferSize(RATE,channel,format);
            if(size<=0)return "Mikrofón nepodporuje 24 kHz.";
            mic=new AudioRecord(MediaRecorder.AudioSource.MIC,RATE,channel,format,Math.max(size,9600));
            mic.startRecording();
            a.ui.post(()->{if(!t.cancel)button.setText("Nahrávam • zastaviť a uložiť");});
            short[] pcm=new short[15*RATE];int n=0;
            while(!t.cancel&&!t.stop&&n<pcm.length){
                int got=mic.read(pcm,n,Math.min(1200,pcm.length-n));
                if(got<=0)return "Mikrofón je nedostupný.";
                n+=got;
            }
            mic.stop();
            if(t.cancel)return null;
            if(n==pcm.length)return "Čas vypršal. Skús kratšiu nahrávku.";
            f.getParentFile().mkdirs();save(f,pcm,n);return null;
        }catch(IOException e){return e.getMessage();}
        catch(Exception e){return "Nahrávanie sa nepodarilo spustiť.";}
        finally{if(mic!=null)mic.release();}
    }
    private void stopPlayer(){
        if(player!=null){player.release();player=null;WakeWord.resumeNow(a);}
    }
    void pause(){if(take!=null)take.cancel=true;stopPlayer();}
}
