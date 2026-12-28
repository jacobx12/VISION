import java.io.File;
import sk.vision.assistant.*;
public class TestArt {
 public static void main(String[] args) {
  for(String style:WebsiteDesignSystem.availableStyles()){
   for(String type:new String[]{"hotel","pizzeria","studio",null})
    if(!style.equals(WebsiteDesignSystem.forBusiness(type,style).id))throw new AssertionError(style);
   WebsiteProjectEngine.Result r=WebsiteProjectEngine.create(new File(args[0],style),
    new WebsiteProjectEngine.Spec("Luna Atelier","Hotel","Ubytovanie medzi vinicami pri Modre.","Izba pre dvoch;Raňajky na terase","Modra",style,"",""));
   if(!r.ok)throw new AssertionError(r.message);
  }
  if(!StudioArtDirector.css("</style>").isEmpty())throw new AssertionError();
  System.out.println("Art Director: 16 combinations, 4 builds, fallback passed");
 }
}
