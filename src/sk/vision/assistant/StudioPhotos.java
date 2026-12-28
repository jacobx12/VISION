package sk.vision.assistant;

import java.io.*;
import java.util.*;
import java.util.regex.*;

/** Session for local images. Input must come from a trusted image decoder/encoder. */
public final class StudioPhotos {
    public static final int LIMIT=24576;
    private static final Set<String> SLOTS=new HashSet<>(Arrays.asList(
        "hero","food-01","food-02","interior","gallery-01","gallery-02"));
    private final List<Map<String,Photo>> history=new ArrayList<>();
    private int cursor;
    public StudioPhotos(){history.add(Collections.<String,Photo>emptyMap());}

    public static final class Photo {
        final String creator,source,license,alt;
        private final byte[] jpeg;
        byte[] copyBytes(){return jpeg.clone();}
        public Photo(byte[] encoded,String creator,String source,String license,String alt){
            if(encoded==null || encoded.length<100 || encoded.length>LIMIT ||
               encoded[0]!=-1 || encoded[1]!=-40 || encoded[encoded.length-2]!=-1 || encoded[encoded.length-1]!=-39)
                throw new IllegalArgumentException("Expected compressed JPEG up to 24 KiB");
            jpeg=encoded.clone();
            this.creator=required(creator);this.source=required(source);
            this.license=required(license);this.alt=required(alt);
        }
        private static String required(String s){
            if(s==null || s.trim().isEmpty() || s.length()>300 || s.matches("(?s).*\\p{Cntrl}.*"))
                throw new IllegalArgumentException("Missing or invalid photo metadata");
            return s.trim();
        }
    }
    public void put(String id,Photo photo){
        if(!SLOTS.contains(id))throw new IllegalArgumentException("Unknown image slot");
        Map<String,Photo> next=new LinkedHashMap<>(history.get(cursor));
        if(next.get(id)==photo)return;
        if(photo==null)next.remove(id);else next.put(id,photo);
        history.subList(cursor+1,history.size()).clear();
        history.add(Collections.unmodifiableMap(next));
        if(history.size()>31)history.remove(0);
        cursor=history.size()-1;
    }
    public boolean undo(){if(cursor==0)return false;cursor--;return true;}
    public boolean redo(){if(cursor+1>=history.size())return false;cursor++;return true;}
    public WebsiteProjectEngine.Result save(File root,WebsiteProjectEngine.Spec spec,StudioComponents.Layout layout){
        return WebsiteProjectEngine.generate(root,spec,layout,history.get(cursor));
    }
    static void apply(File dir,String name,String type,Map<String,Photo> photos)throws Exception {
        File assets=new File(dir,"assets");
        for(Map.Entry<String,Photo> entry:photos.entrySet()){
            String id=entry.getKey();
            if(!SLOTS.contains(id)) throw new IllegalArgumentException("Unknown slot");
            try(FileOutputStream file=new FileOutputStream(new File(assets,id+".jpg"))){
                file.write(entry.getValue().jpeg);
            }
        }
        for(String page:new String[]{"index.html","galeria.html","menu.html","kontakt.html"}){
            String html=WebsiteProjectEngine.read(new File(dir,page));
            for(Map.Entry<String,Photo> entry:photos.entrySet()){
                String id=entry.getKey();
                String prefix="src=\"assets/"+id+".svg\" alt=\"";
                String replaced="src=\"assets/"+id+".jpg\" alt=\""+WebsiteProjectEngine.escape(entry.getValue().alt)+"\"";
                html=html.replaceAll(Pattern.quote(prefix)+"[^\"]*\"",Matcher.quoteReplacement(replaced));
            }
            if(!photos.isEmpty())html=html.replace("Vizuály sú dočasné lokálne ilustrácie. Nahraďte ich vlastnými alebo riadne licencovanými fotografiami.",
                "Pred publikovaním overte pôvod fotografií a podmienky ich použitia.");
            WebsiteProjectEngine.write(dir,page,html);
        }
        WebsiteProjectEngine.write(dir,"asset-manifest.json",WebsiteAssetEngine.manifest(name,type,null,photos));
    }
}
