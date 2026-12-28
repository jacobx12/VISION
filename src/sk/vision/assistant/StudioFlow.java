package sk.vision.assistant;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.file.Files;

public final class StudioFlow {
    final File root,drafts,projects;
    public StudioFlow(File root){
        this.root=root;drafts=new File(root,"drafts");projects=new File(root,"projects");
    }
    public List<String> list(boolean draft){
        File[] entries=(draft?drafts:projects).listFiles();
        List<String> result=new ArrayList<>();
        if(entries==null)return result;
        Arrays.sort(entries,(x,y)->Long.compare(y.lastModified(),x.lastModified()));
        for(File f:entries){
            String name=f.getName();
            if(Files.isSymbolicLink(f.toPath()))continue;
            if(draft && f.isFile() && name.matches("[a-z0-9-]{1,60}[.]vse"))
                result.add(name.substring(0,name.length()-4));
            if(!draft && f.isDirectory() && name.matches("[a-z0-9-]{1,66}"))result.add(name);
        }
        return result;
    }
    public static String newKey(){return "web-"+UUID.randomUUID().toString();}
    public StudioEditor open(String key)throws IOException{return StudioEditor.open(drafts,key);}
    public void save(StudioEditor editor,String key)throws IOException{editor.save(drafts,key);}
    public WebsiteProjectEngine.Result build(StudioEditor editor,String key)throws IOException{
        save(editor,key);
        WebsiteProjectEngine.Result r=editor.export(root);
        if(!r.ok)throw new IOException("Koncept je uložený. Web sa nepodarilo vytvoriť. "+r.message);
        return check(r.projectId);
    }
    private List<File> files(String id)throws IOException{
        if(id==null||!id.matches("[a-z0-9-]{1,66}"))throw new IOException("Neplatný projekt.");
        File dir=new File(projects,id);
        if(!dir.isDirectory()||Files.isSymbolicLink(projects.toPath())||Files.isSymbolicLink(dir.toPath()))
            throw new IOException("Projekt je nedostupný.");
        List<File> files=new ArrayList<>();
        collect(dir,files,false);
        long total=0;
        for(File f:files){
            total+=f.length();
            if(total>WebsiteProjectEngine.MAX_PROJECT_BYTES)throw new IOException("Projekt je príliš veľký.");
        }
        return files;
    }
    private void collect(File dir,List<File> out,boolean asset)throws IOException{
        File[] items=dir.listFiles();
        if(items==null)throw new IOException("Priečinok sa nedá načítať.");
        for(File f:items){
            String n=f.getName();
            if(Files.isSymbolicLink(f.toPath()))throw new IOException("Nepovolený odkaz v projekte.");
            if(!asset&&n.equals("assets")&&f.isDirectory()){collect(f,out,true);continue;}
            if(!f.isFile())throw new IOException("Neočakávaný obsah projektu.");
            boolean allowed=asset?n.matches("README-OBRAZKY[.]md|(?:hero|interior|gallery-0[12]|food-0[12])[.](?:svg|jpg)"):
                n.matches("(?:index|menu|galeria|kontakt)[.]html|styles[.]css|(?:vision-project|asset-manifest)[.]json|README-SK[.]md");
            if(allowed)out.add(f);
        }
    }
    public WebsiteProjectEngine.Result check(String id)throws IOException{
        files(id);
        WebsiteProjectEngine.Result r=WebsiteProjectEngine.test(root,id);
        if(!r.ok){
            String reason=r.message;
            for(String s:r.checks)if(s.startsWith("FAIL")){reason=s;break;}
            throw new IOException("Kontrola projektu "+id+" zlyhala. "+reason);
        }
        return r;
    }
    public String preview(String id)throws IOException{
        check(id);
        String html=WebsiteProjectEngine.previewHtml(root,id);
        if(!html.contains("vision-preview-banner"))throw new IOException("Náhľad sa nepodarilo pripraviť.");
        return html;
    }
    public byte[] archive(String id)throws IOException{
        check(id);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(bytes)){
            for(File f:files(id)){
                String name=(f.getParentFile().getName().equals("assets")&&!f.getParentFile().equals(new File(projects,id))?"assets/":"")+f.getName();
                zip.putNextEntry(new ZipEntry(name));
                Files.copy(f.toPath(),zip);zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
