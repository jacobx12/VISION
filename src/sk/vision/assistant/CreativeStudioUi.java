package sk.vision.assistant;

import android.app.*;
import android.content.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import sk.vision.assistant.WebsiteProjectEngine.Spec;
import sk.vision.assistant.StudioComponents.Block;

final class CreativeStudioUi {
    private final MainActivity a;
    private final StudioFlow flow;
    private static final int EXPORT=8464;
    private static final String[] STYLES={"Automaticky","Taliansky magazín","Luxusný minimalizmus","Moderné bistro","Výrazné štúdio"};
    private static final String[] SECTIONS={"Úvodný banner","Pás informácií","Predstavenie","Ponuka","Galéria","Návšteva","Kontakt"};
    private boolean busy;
    CreativeStudioUi(MainActivity activity){
        a=activity;flow=new StudioFlow(new File(a.getFilesDir(),"vision_workspace/website-studio"));
    }
    private interface Job<T>{T run()throws Exception;}
    private <T> void work(Job<T> job,java.util.function.Consumer<T> done){
        if(busy){a.toast("Počkaj na dokončenie rozpracovanej úlohy.");return;}
        busy=true;
        MainActivity.localQueue.execute(()->{
            try{
                T result=job.run();
                a.ui.post(()->{busy=false;if(alive())done.accept(result);});
            }catch(Exception e){
                a.ui.post(()->{busy=false;if(alive())new AlertDialog.Builder(a).setTitle("Creative Studio")
                    .setMessage(e.getMessage()==null?"Operácia zlyhala.":e.getMessage()).setPositiveButton("Zavrieť",null).show();});
            }
        });
    }
    private boolean alive(){return !a.isFinishing()&&!a.isDestroyed();}
    private Button action(LinearLayout box,String title,boolean primary,Runnable task){
        Button b=a.button(title,primary);b.setOnClickListener(v->task.run());box.addView(b);return b;
    }
    void completeOrder(CerebroPlan plan, Runnable resume){
        WebOrder order=plan.pending();
        if(order==null)return;
        ScrollView scroll=new ScrollView(a);
        LinearLayout form=new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(a.dp(20),a.dp(6),a.dp(20),0);
        scroll.addView(form);
        form.addView(a.text(plan.summary(),14,MainActivity.TEXT,true));
        form.addView(a.text("Projekt • "+order.name,15,MainActivity.TEXT,true));
        EditText type=a.input("Napríklad kaderníctvo",order.type);
        type.setSingleLine(true);
        form.addView(a.text("Čomu sa podnik venuje?",14,MainActivity.MUTED,false));
        form.addView(type);
        EditText prices=a.input("Strih 18 €; Brada 10 €",order.items);
        if(order.prices){
            form.addView(a.text("Cenník • každú položku s cenou v eurách daj na samostatný riadok alebo oddeľ bodkočiarkou.",14,MainActivity.TEXT,false));
            prices.setMinLines(2);form.addView(prices);
        }
        EditText channel=a.input("Telefón alebo e-mail",order.contact);
        if(order.booking){
            form.addView(a.text("Verejný kontakt pre žiadosti o rezerváciu. Termín potvrdí prevádzka. Web nemá živý kalendár.",14,MainActivity.TEXT,false));
            channel.setSingleLine(true);form.addView(channel);
        }
        TextView message=a.text("",14,MainActivity.TEXT,true);form.addView(message);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Doplň zadanie")
            .setView(scroll).setPositiveButton("Pokračovať",null)
            .setNegativeButton("Zrušiť",(d,w)->a.toast("Plán zrušený. Nič sa nevytvorilo.")).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String issue=order.answer(type.getText().toString(),prices.getText().toString(),channel.getText().toString());
            if(!issue.isEmpty()){
                message.setText(issue);
                scroll.post(()->scroll.fullScroll(android.view.View.FOCUS_DOWN));return;
            }
            dialog.getButton(-1).setEnabled(false);
            dialog.dismiss();
            a.ui.post(resume);
        });
    }
    void show(){
        LinearLayout box=a.card("VISION   /   CREATIVE STUDIO");
        box.addView(a.text("Webové projekty",23,MainActivity.TEXT,true));
        box.addView(a.text("Priprav štyri stránky, uprav ich obsah a po kontrole ulož web ako ZIP. Všetko zostane lokálne.",14,MainActivity.MUTED,false));
        action(box,"＋  Nový web",true,()->edit(StudioFlow.newKey(),new StudioEditor(new Spec("","","","","","","","")),true));
        action(box,"Pokračovať v koncepte",false,()->choose(true));
        action(box,"Hotové verzie • náhľad a ZIP",false,()->choose(false));
        a.content.addView(box);
        LinearLayout info=a.card("CEZ CHAT");
        info.addView(a.text("„Vision, vytvor mi web pre Hotel Lúna.“\n\nNový koncept nájdeš tu. Každé zostavenie vytvorí samostatnú verziu.",14,MainActivity.TEXT,false));
        action(info,"Otvoriť chat",false,()->a.showScreen("chat"));a.content.addView(info);
    }
    private void choose(boolean draft){
        work(()->{
            List<String> ids=flow.list(draft);
            String[] labels=new String[ids.size()];
            for(int i=0;i<ids.size();i++){
                String key=ids.get(i);labels[i]=key;
                if(draft)try{
                    Spec spec=flow.open(key).spec();
                    labels[i]=spec.name+" • "+spec.type+"\n"+android.text.format.DateFormat.format("dd.MM.yyyy HH:mm",new File(flow.drafts,key+".vse").lastModified());
                }catch(Exception e){labels[i]="Nečitateľný koncept • "+key;}
            }
            return new String[][]{ids.toArray(new String[0]),labels};
        },data->{
            if(data[0].length==0){a.toast(draft?"Zatiaľ nemáš koncepty.":"Najprv vytvor web.");return;}
            new AlertDialog.Builder(a).setTitle(draft?"Koncepty":"Verzie webov").setItems(data[1],(d,i)->{
                String id=data[0][i];
                if(draft)work(()->flow.open(id),e->edit(id,e,false));
                else project(id);
            }).show();
        });
    }
    private void edit(String key,StudioEditor editor,boolean fresh){
        Spec s=editor.spec();
        ScrollView scroll=new ScrollView(a);LinearLayout form=new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);form.setPadding(a.dp(18),0,a.dp(18),0);scroll.addView(form);
        String[] hints={"Názov značky *","Typ podnikania","Krátky opis","Ponuka oddelená bodkočiarkami","Telefón alebo e-mail","Adresa","Otváracie hodiny"};
        String[] values={s.name,s.type,s.description,s.itemsText,s.contact,s.address,s.openingHours};
        int[] limits={80,60,3000,8000,1200,240,500};
        EditText[] fields=new EditText[hints.length];
        for(int i=0;i<hints.length;i++){
            form.addView(a.text(hints[i],13,MainActivity.MUTED,true));
            fields[i]=a.input(hints[i],values[i]);fields[i].setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(limits[i])});
            form.addView(fields[i]);
        }
        CheckBox prices=new CheckBox(a),booking=new CheckBox(a);
        prices.setText("Cenník s cenami v eurách");prices.setChecked(s.prices);
        booking.setText("Žiadosti o rezerváciu cez kontakt");booking.setChecked(s.booking);
        for(CheckBox option:new CheckBox[]{prices,booking}){option.setTextColor(MainActivity.TEXT);form.addView(option);}
        form.addView(a.text("Pri rezerváciách zadaj jeden verejný telefón alebo e-mail. Termín potvrdzuje prevádzka.",13,MainActivity.MUTED,false));
        String[] styles=WebsiteDesignSystem.availableStyles();
        int[] style={Arrays.asList(styles).indexOf(s.styleId)+1};
        Button pick=a.button(STYLES[style[0]],false);form.addView(pick);
        pick.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Vizuálny štýl").setItems(STYLES,(d,i)->{
            style[0]=i;pick.setText(STYLES[i]);}).show());
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Zadanie webu").setView(scroll)
            .setNegativeButton("Zrušiť",null).setPositiveButton("Uložiť a pokračovať",null).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            if(busy)return;
            String[] t=new String[fields.length];for(int i=0;i<t.length;i++)t[i]=fields[i].getText().toString().trim();
            if(t[0].isEmpty()){fields[0].setError("Doplň názov.");fields[0].requestFocus();return;}
            String error=WebOrder.validate(t[3],t[4],prices.isChecked(),booking.isChecked());
            if(!error.isEmpty()){
                EditText invalid=fields[WebOrder.validate(t[3],"",prices.isChecked(),false).isEmpty()?4:3];
                invalid.setError(error);invalid.requestFocus();return;
            }
            Spec next=new Spec(t[0],t[1],t[2],t[3],t[4],style[0]==0?"":styles[style[0]-1],t[5],t[6],prices.isChecked(),booking.isChecked());
            if(next.type.isEmpty()){
                fields[1].requestFocus();fields[1].setError("Čomu sa podnik venuje? Napríklad pizzeria, hotel alebo autoservis.");return;
            }
            StudioEditor active=fresh?new StudioEditor(next):editor;
            if(!fresh)active.edit(next);
            work(()->{flow.save(active,key);return key;},id->{dialog.dismiss();layout(id,active);});
        });
    }
    private void layout(String key,StudioEditor e){
        ArrayList<String> labels=new ArrayList<>(Arrays.asList("Vytvoriť verziu a skontrolovať","Upraviť zadanie a štýl","Navrhnúť poradie","Späť o krok","Zopakovať krok","Vlastné fotografie"));
        List<Block> blocks=new ArrayList<>(e.blocks());
        for(Block b:Block.values())if(!blocks.contains(b))blocks.add(b);
        for(Block b:blocks)labels.add((e.blocks().contains(b)?"✓  ":"＋  ")+SECTIONS[b.ordinal()]);
        new AlertDialog.Builder(a).setTitle(e.spec().name+" • Úvodná stránka")
            .setItems(labels.toArray(new String[0]),(d,i)->{
                if(i==0){
                    work(()->flow.build(e,key),r->{
                        a.store.put("vision_last_website_project",r.projectId);
                        a.toast("Prešlo "+r.passed+" kontrol.");project(r.projectId);
                    });return;
                }
                if(i==1){edit(key,e,false);return;}
                if(i==2)e.suggest();
                if(i==3&&!e.undo())a.toast("Žiadny starší krok.");
                if(i==4&&!e.redo())a.toast("Žiadny ďalší krok.");
                if(i==5){photos(key,e);return;}
                if(i>=6){
                    Block b=blocks.get(i-6);int pos=e.blocks().indexOf(b);
                    if(pos==0){a.toast("Úvodný banner je vždy prvý.");layout(key,e);return;}
                    if(pos<0)e.place(b,e.blocks().size());
                    else{
                        new AlertDialog.Builder(a).setTitle(SECTIONS[b.ordinal()])
                            .setItems(new String[]{"Vyššie","Nižšie","Skryť"},(x,j)->{
                                if(j==2)e.hide(b);
                                else e.place(b,Math.max(1,Math.min(e.blocks().size()-1,pos+(j==0?-1:1))));
                                persist(key,e);
                            }).setOnCancelListener(x->layout(key,e)).show();return;
                    }
                }
                persist(key,e);
            }).setNegativeButton("Zavrieť",null).show();
    }
    private void persist(String key,StudioEditor e){work(()->{flow.save(e,key);return key;},k->layout(k,e));}
    void project(String id){
        new AlertDialog.Builder(a).setTitle(id).setItems(new String[]{"Otvoriť náhľad","Skontrolovať web","Uložiť ZIP"},(d,i)->{
            if(i==0)work(()->flow.preview(id),html->preview(id,html));
            if(i==1)work(()->flow.check(id),r->new AlertDialog.Builder(a).setTitle("Prešlo "+r.passed+" kontrol")
                .setMessage(WebsiteProjectEngine.report(r)).setPositiveButton("Späť",(x,y)->project(id)).show());
            if(i==2)saveAs(id);
        }).show();
    }
    private void preview(String id,String html){
        WebView web=new WebView(a);
        WebSettings settings=web.getSettings();
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setJavaScriptEnabled(false);
        settings.setBlockNetworkLoads(true);settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                return !("https://vision.invalid/".equals(r.getUrl().buildUpon().fragment(null).build().toString()));
            }
        });
        AlertDialog dialog=new AlertDialog.Builder(a).setView(web).setNegativeButton("Späť",(x,y)->project(id))
            .setPositiveButton("Uložiť ZIP",(x,y)->saveAs(id)).create();
        dialog.setOnDismissListener(x->{web.stopLoading();web.destroy();});
        dialog.show();dialog.getWindow().setLayout(-1,-1);
        web.loadDataWithBaseURL("https://vision.invalid/",html,"text/html","UTF-8",null);
    }
    void finishPlan(String id,CerebroPlan.End end,java.util.function.BooleanSupplier stopped){
        if(end==CerebroPlan.End.PREVIEW){
            work(()->flow.preview(id),html->{if(!stopped.getAsBoolean()&&a.hasWindowFocus())preview(id,html);});
        }else if(end==CerebroPlan.End.ZIP)saveAs(id,stopped);
    }
    private void saveAs(String id){saveAs(id,()->false);}
    private void saveAs(String id,java.util.function.BooleanSupplier stopped){
        work(()->flow.check(id),r->{
            if(stopped.getAsBoolean()||!a.hasWindowFocus())return;
            a.store.put("vision_zip_id",id);
            try{a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip").putExtra(Intent.EXTRA_TITLE,id+".zip"),EXPORT);}
            catch(Exception e){a.toast("Výber súboru je nedostupný.");}
        });
    }
    boolean result(int code,int status,Intent data){
        if(code==8465){photoResult(status,data);return true;}
        if(code!=EXPORT)return false;
        String id=a.store.get("vision_zip_id","");a.store.put("vision_zip_id","");
        if(status!=Activity.RESULT_OK||data==null||data.getData()==null||id.isEmpty())return true;
        work(()->{
            byte[] zip=flow.archive(id);
            try(OutputStream out=a.getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new IOException("Zápis zlyhal.");out.write(zip);
            }
            return id;
        },name->a.toast("Web uložený ako ZIP • "+name));return true;
    }
    private static final String[] SLOTS={"hero","food-01","food-02","interior","gallery-01","gallery-02"};
    private static final String[] LABELS={"Úvod","Ponuka 1","Ponuka 2","Interiér","Galéria 1","Galéria 2"};
    private StudioEditor picking;
    private void photos(String key,StudioEditor e){
        String[] list=LABELS.clone();
        for(int i=0;i<list.length;i++)if(e.imageSlots().contains(SLOTS[i]))list[i]="✓ "+list[i];
        new AlertDialog.Builder(a).setTitle("Vlastné fotografie").setItems(list,(d,i)->{
            AlertDialog.Builder question=new AlertDialog.Builder(a).setTitle(LABELS[i])
                .setMessage("Vyber obrázok, ktorý môžeš používať. Do webu sa vloží zmenšená kópia do 24 KiB.")
                .setPositiveButton("Vybrať obrázok",(x,y)->{
                    a.store.put("studio_photo_key",key);a.store.putInt("studio_photo_slot",i);
                    picking=e;
                    try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),8465);}
                    catch(Exception ex){picking=null;a.toast("Výber obrázkov zlyhal.");layout(key,e);}
                }).setNegativeButton("Späť",(x,y)->photos(key,e));
            if(e.imageSlots().contains(SLOTS[i]))question.setNeutralButton("Obnoviť ilustráciu",(x,y)->{
                e.image(SLOTS[i],null);persist(key,e);
            });
            question.show();
        }).setNegativeButton("Späť",(x,y)->layout(key,e)).show();
    }
    private byte[] compress(android.net.Uri uri)throws IOException{
        android.graphics.Bitmap image;
        if(android.os.Build.VERSION.SDK_INT>=28){
            android.graphics.ImageDecoder.Source src=android.graphics.ImageDecoder.createSource(a.getContentResolver(),uri);
            image=android.graphics.ImageDecoder.decodeBitmap(src,(decoder,info,source)->{
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                double scale=Math.min(1,1200.0/Math.max(w,h));
                decoder.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
                decoder.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }else{
            android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();
            opts.inJustDecodeBounds=true;
            try(InputStream in=a.getContentResolver().openInputStream(uri)){android.graphics.BitmapFactory.decodeStream(in,null,opts);}
            opts.inSampleSize=1;opts.inJustDecodeBounds=false;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>1200)opts.inSampleSize*=2;
            try(InputStream in=a.getContentResolver().openInputStream(uri)){image=android.graphics.BitmapFactory.decodeStream(in,null,opts);}
        }
        if(image==null)throw new IOException("Obrázok sa nedá načítať.");
        try{
            for(int step=0;step<7;step++){
                for(int quality:new int[]{86,73,60}){
                    ByteArrayOutputStream buf=new ByteArrayOutputStream();
                    if(image.compress(android.graphics.Bitmap.CompressFormat.JPEG,quality,buf)&&buf.size()<=StudioPhotos.LIMIT)
                        return buf.toByteArray();
                }
                android.graphics.Bitmap small=android.graphics.Bitmap.createScaledBitmap(image,
                    Math.max(1,image.getWidth()*3/4),Math.max(1,image.getHeight()*3/4),true);
                if(small!=image)image.recycle();image=small;
            }
            throw new IOException("Obrázok je príliš veľký.");
        }finally{image.recycle();}
    }
    private void photoResult(int status,Intent data){
        String key=a.store.get("studio_photo_key","");
        int i=a.store.getInt("studio_photo_slot",-1);
        StudioEditor previous=picking;picking=null;
        if(key.isEmpty()||i<0||i>=SLOTS.length)return;
        if(status!=Activity.RESULT_OK||data==null||data.getData()==null){
            if(previous!=null)layout(key,previous);return;
        }
        work(()->compress(data.getData()),bytes->{
            LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
            ImageView image=new ImageView(a);image.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length));
            panel.addView(image,new LinearLayout.LayoutParams(-1,a.dp(140)));
            EditText author=a.input("Autor"),source=a.input("Zdroj"),license=a.input("Práva na použitie"),alt=a.input("Opis fotografie");
            for(EditText v:new EditText[]{author,source,license,alt})panel.addView(v);
            ScrollView scroll=new ScrollView(a);scroll.addView(panel);
            AlertDialog box=new AlertDialog.Builder(a).setTitle(LABELS[i]).setView(scroll)
                .setNegativeButton("Zrušiť",(x,y)->{if(previous!=null)layout(key,previous);})
                .setPositiveButton("Vložiť",null).create();
            box.show();
            box.getButton(-1).setOnClickListener(v->{
                StudioPhotos.Photo photo;
                try{photo=new StudioPhotos.Photo(bytes,author.getText().toString(),source.getText().toString(),
                    license.getText().toString(),alt.getText().toString());}
                catch(Exception ex){a.toast("Vyplň všetky údaje, každý do 300 znakov na jednom riadku.");return;}
                if(busy)return;
                box.dismiss();
                work(()->{
                    StudioEditor editor=previous==null?flow.open(key):previous;
                    editor.image(SLOTS[i],photo);flow.save(editor,key);return editor;
                },editor->layout(key,editor));
            });
        });
    }
}
