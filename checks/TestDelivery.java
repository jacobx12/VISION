import java.io.*;
import java.util.zip.*;
import java.nio.file.*;
import sk.vision.assistant.*;
public class TestDelivery{
 public static void main(String[] args)throws Exception{
    File root=Files.createTempDirectory("delivery").toFile();
    StudioFlow flow=new StudioFlow(root);
    StudioEditor editor=new StudioEditor(new WebsiteProjectEngine.Spec("Hotel Lúna","Hotel",
        "Ukážkový web VISION. Oddych na úpätí Tatier s výhľadom na horské štíty.",
        "Dvojlôžková izba;Rodinný apartmán;Raňajky na terase","recepcia@example.org","luxury-minimal","Vysoké Tatry","Recepcia denne 7.00 – 21.00"));
    String key=StudioFlow.newKey();
    String first=flow.build(editor,key).projectId;
    if(args.length>0)Files.write(Paths.get(args[0]),flow.archive(first));
    ByteArrayOutputStream buf=new ByteArrayOutputStream();
    javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(120,80,1),"jpeg",buf);
    String[] slots={"hero","interior","gallery-01","gallery-02","food-01","food-02"};
    for(String slot:slots)editor.image(slot,new StudioPhotos.Photo(buf.toByteArray(),"VISION","Test","Own","Test "+slot));
    flow.save(editor,key);
    String id=flow.build(flow.open(key),key).projectId;
    if(!flow.preview(id).contains("data:image/jpeg;base64,"))throw new AssertionError();
    int n=0;
    try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(flow.archive(id)))){
        ZipEntry entry;
        while((entry=zip.getNextEntry())!=null)if(entry.getName().endsWith(".jpg")){
            n++;
            if(!java.util.Arrays.equals(zip.readAllBytes(),buf.toByteArray()))throw new AssertionError();
        }
    }
    if(n!=slots.length)throw new AssertionError();
    System.out.println("Delivery: preview and all six JPEG files passed");
 }
}
