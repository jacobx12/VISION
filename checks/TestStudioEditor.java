import java.io.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import sk.vision.assistant.*;
import sk.vision.assistant.WebsiteProjectEngine.Spec;
import static sk.vision.assistant.StudioComponents.Block.*;

public class TestStudioEditor {
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError(n+1);n++;}
 public static void main(String[] args)throws Exception{
    File root=new File(args[0]);
    if(args[1].equals("write")){
        StudioEditor e=new StudioEditor(new Spec("Start","Hotel","","","","","",""));
        e.save(root,"demo");
        e.edit(new Spec("Žltá lúka","Hotel","Výhľad & pokoj","Izba 80 €","Recepcia","modern-bistro","Modra","9 – 19"));
        e.place(VISIT,1);e.hide(GALLERY);
        check(!e.blocks().contains(GALLERY));
        check(e.undo() && e.blocks().contains(GALLERY));
        check(e.redo() && !e.blocks().contains(GALLERY));
        check(e.undo());e.hide(GALLERY);check(!e.redo());
        try{e.hide(HERO);throw new AssertionError();}catch(IllegalArgumentException ex){check(e.blocks().get(0)==HERO);}
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(80,60,BufferedImage.TYPE_INT_RGB),"jpeg",out);
        e.image("hero",new StudioPhotos.Photo(out.toByteArray(),"Autor","Foto","Test","Krajina"));
        check(e.undo() && e.imageSlots().isEmpty());check(e.redo());
        e.save(root,"demo");
        try{e.save(root,"../bad");throw new AssertionError();}catch(IllegalArgumentException expected){n++;}
    }else{
        StudioEditor e=StudioEditor.open(root,"demo");
        check(!e.undo());check(e.spec().name.equals("Žltá lúka"));
        check(e.blocks().get(1)==VISIT && !e.blocks().contains(GALLERY));
        check(e.imageSlots().contains("hero"));
        WebsiteProjectEngine.Result r=e.export(root);
        check(r.ok && WebsiteProjectEngine.test(root,r.projectId).ok);
        String preview=WebsiteProjectEngine.previewHtml(root,r.projectId);
        check(preview.contains("Výhľad &amp; pokoj")&&preview.contains("data:image/jpeg;base64,"));
        check(preview.contains("Krajina")&&preview.contains("Žltá lúka"));
        for(int i=0;i<36;i++)e.place(CONTACT,i%2+1);
        int steps=0;while(e.undo())steps++;check(steps==30);
        File f=new File(root,"demo.vse");
        byte[] bytes=Files.readAllBytes(f.toPath());bytes[6]^=1;Files.write(f.toPath(),bytes);
        try{StudioEditor.open(root,"demo");throw new AssertionError();}catch(IOException expected){n++;}
        check(WebsiteProjectEngine.test(root,r.projectId).ok);
    }
    System.out.println("Editor "+args[1]+": "+n+" checks passed");
 }
}
