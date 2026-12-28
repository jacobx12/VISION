import java.io.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import sk.vision.assistant.*;
import sk.vision.assistant.WebsiteProjectEngine.*;
public class TestPhotos {
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError(n+1);n++;}
 static String read(File dir,String name)throws Exception{return new String(Files.readAllBytes(new File(dir,name).toPath()),"UTF-8");}
 public static void main(String[] args)throws Exception{
    File root=Files.createTempDirectory("vision-photos").toFile();
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(100,80,BufferedImage.TYPE_INT_RGB),"jpeg",out);
    byte[] data=args.length==0?out.toByteArray():Files.readAllBytes(Paths.get(args[0]));
    StudioPhotos p=new StudioPhotos();
    Spec s=new Spec("Forno","Pizzeria","Demo","A;B;C","","","","");
    Result original=p.save(root,s,null);
    ok(original.ok);
    StudioPhotos.Photo photo=new StudioPhotos.Photo(data,"A & B","Vlastný archív","Test","Káva \"$3\" <x>");
    data[0]=0;
    for(String id:new String[]{"hero","food-01","food-02","interior","gallery-01","gallery-02"})p.put(id,photo);
    ok(p.undo());ok(p.redo());ok(!p.redo());
    Result r=p.save(root,s,null);
    ok(r.ok && !r.projectId.equals(original.projectId));
    File dir=new File(root,"projects/"+r.projectId);
    ok(WebsiteProjectEngine.test(root,r.projectId).ok);
    String manifest=read(dir,"asset-manifest.json");
    ok(!manifest.contains("needs_asset") && manifest.split("local_photo").length==7 && manifest.contains("rights_verified\":false"));
    for(File f:new File(dir,"assets").listFiles())if(f.getName().endsWith(".jpg"))ok(ImageIO.read(f)!=null);
    String preview=WebsiteProjectEngine.previewHtml(root,r.projectId);
    ok(preview.contains("data:image/jpeg;base64,") && !preview.contains("data:image/svg+xml") && preview.contains("&quot;$3&quot; &lt;x&gt;"));
    ok(WebsiteProjectEngine.previewHtml(root,original.projectId).contains("data:image/svg+xml"));
    ok(p.undo());p.put("hero",null);ok(!p.redo());
    Result changed=p.save(root,s,null);
    String mixed=WebsiteProjectEngine.previewHtml(root,changed.projectId);
    ok(mixed.contains("data:image/jpeg")&&mixed.contains("data:image/svg+xml"));
    try{p.put("../invalid",photo);throw new AssertionError();}catch(IllegalArgumentException expected){n++;}
    try{new StudioPhotos.Photo(out.toByteArray(),"A","B","","D");throw new AssertionError();}catch(IllegalArgumentException expected){n++;}
    try{new StudioPhotos.Photo(new byte[25000],"A","B","C","D");throw new AssertionError();}catch(IllegalArgumentException expected){n++;}
    System.out.println("Photos: "+n+" checks passed");
 }
}
