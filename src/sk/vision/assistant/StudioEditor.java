package sk.vision.assistant;

import java.io.*;
import java.util.*;
import java.util.zip.CRC32;
import sk.vision.assistant.StudioComponents.Block;
import sk.vision.assistant.StudioComponents.Layout;
import sk.vision.assistant.StudioPhotos.Photo;
import sk.vision.assistant.WebsiteProjectEngine.Spec;

/** One instance per draft, used on a single worker thread. */
public final class StudioEditor {
    private static final int MAGIC=0x56534501;
    private static final class State {
        final Spec spec;
        final Layout layout;
        final Map<String,Photo> images;
        State(Spec s,Layout l,Map<String,Photo> p){
            if(s==null || s.name.isEmpty())throw new IllegalArgumentException("Empty brand");
            spec=s;layout=l;images=Collections.unmodifiableMap(new LinkedHashMap<>(p));
        }
    }
    private final List<State> revisions=new ArrayList<>();
    private int index;
    public StudioEditor(Spec s){
        revisions.add(new State(s,StudioComponents.suggest(s),Collections.<String,Photo>emptyMap()));
    }
    private State now(){return revisions.get(index);}
    public Spec spec(){return now().spec;}
    public List<Block> blocks(){return now().layout.blocks;}
    public Set<String> imageSlots(){return now().images.keySet();}
    private void commit(State next){
        revisions.subList(index+1,revisions.size()).clear();
        revisions.add(next);
        if(revisions.size()>31)revisions.remove(0);
        index=revisions.size()-1;
    }
    public boolean undo(){if(index==0)return false;index--;return true;}
    public boolean redo(){if(index+1>=revisions.size())return false;index++;return true;}
    public void edit(Spec s){commit(new State(s,now().layout,now().images));}
    public void suggest(){arrange(StudioComponents.suggest(spec()).blocks);}
    private void arrange(List<Block> list){
        if(!blocks().equals(list))commit(new State(spec(),new Layout(list.toArray(new Block[0])),now().images));
    }
    /** Insert or move a section at its final zero-based index. */
    public void place(Block b,int position){
        List<Block> list=new ArrayList<>(blocks());
        list.remove(b);
        list.add(position,b);
        arrange(list);
    }
    public void hide(Block b){
        List<Block> list=new ArrayList<>(blocks());
        list.remove(b);arrange(list);
    }
    public void image(String slot,Photo photo){
        StudioPhotos validation=new StudioPhotos();
        validation.put(slot,photo);
        Map<String,Photo> p=new LinkedHashMap<>(now().images);
        if(photo==null)p.remove(slot);else p.put(slot,photo);
        if(!p.equals(now().images))commit(new State(spec(),now().layout,p));
    }
    public WebsiteProjectEngine.Result export(File workspace){
        return WebsiteProjectEngine.generate(workspace,spec(),now().layout,now().images);
    }
    private static File target(File root,String id)throws IOException{
        if(id==null || !id.matches("[a-z0-9-]{1,60}"))throw new IllegalArgumentException("Invalid draft id");
        File f=new File(root.getCanonicalFile(),id+".vse");
        if(!f.equals(f.getCanonicalFile()))throw new IOException("Unexpected linked file");
        return f;
    }
    /** Save current state only. Use an app-private directory separate from public exports. */
    public void save(File root,String id)throws IOException{
        File dst=target(root,id);
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Draft folder unavailable");
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        DataOutputStream d=new DataOutputStream(buf);
        Spec s=spec();
        d.writeInt(MAGIC);
        for(String value:new String[]{s.name,s.type,s.description,s.itemsText,s.contact,s.styleId,s.address,s.openingHours})
            d.writeUTF(value);
        d.writeByte(blocks().size());
        for(Block b:blocks())d.writeUTF(b.name());
        d.writeByte(now().images.size());
        for(Map.Entry<String,Photo> entry:now().images.entrySet()){
            Photo p=entry.getValue();
            d.writeUTF(entry.getKey());
            d.writeUTF(p.creator);d.writeUTF(p.source);d.writeUTF(p.license);d.writeUTF(p.alt);
            byte[] data=p.copyBytes();d.writeInt(data.length);d.write(data);
        }
        if(s.prices||s.booking)d.writeByte((s.prices?1:0)|(s.booking?2:0));
        byte[] bytes=buf.toByteArray();
        CRC32 crc=new CRC32();crc.update(bytes);
        File tmp=File.createTempFile("vse-", ".tmp",root);
        try{
            try(FileOutputStream file=new FileOutputStream(tmp);DataOutputStream out=new DataOutputStream(file)){
                out.write(bytes);out.writeLong(crc.getValue());out.flush();file.getFD().sync();
            }
            if(!tmp.renameTo(dst))throw new IOException("Draft replacement failed");
        }finally{if(tmp.exists())tmp.delete();}
    }
    public static StudioEditor open(File root,String id)throws IOException{
        File f=target(root,id);
        long size=f.length();
        if(size<12 || size>262144)throw new IOException("Invalid draft size");
        byte[] data=new byte[(int)size-8];
        try(DataInputStream in=new DataInputStream(new FileInputStream(f))){
            in.readFully(data);CRC32 crc=new CRC32();crc.update(data);
            if(crc.getValue()!=in.readLong() || in.read()!=-1)throw new IOException("Damaged draft");
        }
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
            if(in.readInt()!=MAGIC)throw new IOException("Unsupported draft format");
            Spec s=new Spec(in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),
                in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF());
            Block[] order=new Block[in.readUnsignedByte()];
            for(int i=0;i<order.length;i++)order[i]=Block.valueOf(in.readUTF());
            StudioEditor editor=new StudioEditor(s);
            editor.arrange(Arrays.asList(order));
            int count=in.readUnsignedByte();
            if(count>6)throw new IOException("Too many photos");
            for(int i=0;i<count;i++){
                String key=in.readUTF(),creator=in.readUTF(),source=in.readUTF(),license=in.readUTF(),alt=in.readUTF();
                int length=in.readInt();
                if(length<100||length>StudioPhotos.LIMIT||editor.imageSlots().contains(key))throw new IOException("Invalid photo");
                byte[] jpeg=new byte[length];in.readFully(jpeg);
                editor.image(key,new Photo(jpeg,creator,source,license,alt));
            }
            int flags=in.read();
            if(flags!=-1){
                if(flags<1||flags>3||in.read()!=-1)throw new IOException("Extra draft data");
                editor.edit(new Spec(s.name,s.type,s.description,s.itemsText,s.contact,s.styleId,
                    s.address,s.openingHours,(flags&1)!=0,(flags&2)!=0));
            }
            State result=editor.now();editor.revisions.clear();editor.revisions.add(result);editor.index=0;
            return editor;
        }catch(IllegalArgumentException ex){throw new IOException("Invalid draft content",ex);}
    }
}
