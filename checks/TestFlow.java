import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.io.*;
import sk.vision.assistant.*;
import sk.vision.assistant.WebsiteProjectEngine.Spec;
import static sk.vision.assistant.StudioComponents.Block.*;

public class TestFlow {
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError(n+1);n++;}
    static void refuse(StudioFlow f,String id)throws Exception{
        try{f.archive(id);throw new AssertionError("Export accepted "+id);}catch(IOException ok){n++;}
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("vision-flow");
        StudioFlow f=new StudioFlow(root.toFile());
        check(f.list(true).isEmpty()&&f.list(false).isEmpty());
        VisionLocal.Reply r=new VisionLocal(root.toFile()).ask("Vytvor mi web pre Hotel Lúna");
        check(r.ok&&r.projectId.equals("hotel-luna"));
        check(f.list(true).size()==1&&f.list(false).contains(r.projectId));
        String key=f.list(true).get(0);
        StudioEditor e=f.open(key);
        check(e.spec().name.equals("Hotel Lúna"));
        String before=f.preview(r.projectId);
        e.edit(new Spec("Hotel Lúna","Hotel","Výhľad na Tatry","Raňajky;Apartmán","hotel@example.org","studio-bold","Modra","8 až 18"));
        e.place(VISIT,1);e.hide(GALLERY);
        check(e.undo()&&e.redo());f.save(e,key);
        e=new StudioFlow(root.toFile()).open(key);
        check(e.blocks().get(1)==VISIT&&!e.blocks().contains(GALLERY));
        WebsiteProjectEngine.Result built=f.build(e,key);
        check(built.ok&&built.passed>0&&built.projectId.equals("hotel-luna-2"));
        check(f.preview(r.projectId).equals(before));
        check(f.preview(built.projectId).contains("Výhľad na Tatry"));
        check(f.list(true).size()==1&&f.list(false).size()==2);
        Path dir=root.resolve("projects").resolve(built.projectId);
        Files.writeString(dir.resolve("private.txt"),"secret");
        byte[] zip=f.archive(built.projectId);
        Set<String> names=new HashSet<>();
        try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(zip))){
            ZipEntry z;
            while((z=in.getNextEntry())!=null){
                String file=z.getName();
                check(names.add(file)&&!file.contains("..")&&!file.startsWith("/")&&!file.contains("private")&&!file.endsWith(".vse"));
                check(Arrays.equals(in.readAllBytes(),Files.readAllBytes(dir.resolve(file))));
            }
        }
        check(names.size()==15&&names.containsAll(Arrays.asList("index.html","galeria.html","kontakt.html","menu.html","styles.css","assets/hero.svg")));
        refuse(f,"../projects/hotel-luna");refuse(f,"missing");
        Path link=dir.resolve("assets/other");Files.createSymbolicLink(link,root);
        refuse(f,built.projectId);Files.delete(link);
        Files.delete(dir.resolve("index.html"));refuse(f,built.projectId);
        check(f.build(f.open(key),key).ok);
        check(f.archive(r.projectId).length>0);
        System.out.println("Studio flow checks passed: "+n);
    }
}
