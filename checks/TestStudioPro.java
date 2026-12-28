import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import sk.vision.assistant.*;
import sk.vision.assistant.CerebroToolRegistry.*;

/** JVM contract test with local adapters, independent of Android MainActivity JSON handling. */
public class TestStudioPro {
    private static int n;
    private static void verify(boolean ok,String label) {
        if (!ok) throw new AssertionError(label);
        n++;
    }
    public static void main(String[] args) throws Exception {
        File root=Files.createTempDirectory("studio-contract").toFile();
        String create="create_website_pro", test="test_website_pro";
        String json="{\"name\":\"Forno\",\"type\":\"Pizzeria\"}";
        ToolCall.Call request=ToolCall.parse("TOOL: "+create+" | "+json);
        verify(request!=null && request.tool.equals(create) && request.arg.equals(json),"parser");
        CerebroToolRegistry reg=new CerebroToolRegistry();
        reg.register(new Descriptor(create,"Create","Draft",Effect.LOCAL_SANDBOX,Cost.LOCAL_FREE,false),a->{
            if(!json.equals(a.get("arg")))throw new IllegalArgumentException("fixture");
            WebsiteProjectEngine.Result result=WebsiteProjectEngine.create(root,
                new WebsiteProjectEngine.Spec("Forno","Pizzeria","","Marinara 9 €","","","",""));
            if(!result.ok)throw new IllegalStateException(result.message);
            return result.projectId;
        });
        reg.register(new Descriptor(test,"Check","Local QA",Effect.READ_ONLY,Cost.LOCAL_FREE,false),a->{
            WebsiteProjectEngine.Result result=WebsiteProjectEngine.test(root,a.get("arg"));
            if(!result.ok)throw new IllegalStateException(result.message);
            return result.message;
        });
        reg.register(new Descriptor("paid_demo","Paid","Metered",Effect.READ_ONLY,Cost.METERED,true),a->"unexpected");
        verify(reg.agentToolIds(false).contains(create) && reg.agentToolIds(false).contains(test),"discovery");
        verify(!reg.agentToolIds(false).contains("paid_demo") && !reg.invoke("paid_demo",null,null,false).ok,"free first");
        for(boolean en:new boolean[]{true,false}) {
            String prompt=reg.agentPromptBlock(en,false);
            verify(prompt.contains(create)&&prompt.contains(test)&&prompt.contains("openingHours"),"prompt");
        }
        Result r=reg.invoke(request.tool,Collections.singletonMap("arg",request.arg),null,false);
        verify(r.ok && "forno".equals(r.text),"draft");
        File project=new File(root,"projects/"+r.text);
        for(String file:new String[]{"index.html","menu.html","galeria.html","kontakt.html"})
            verify(new File(project,file).isFile(),file);
        ToolCall.Call qa=ToolCall.parse("TOOL: "+test+" | "+r.text);
        verify(qa!=null && qa.tool.equals(test)&&qa.arg.equals(r.text),"QA parser");
        verify(reg.invoke(qa.tool,Collections.singletonMap("arg",qa.arg),null,false).ok,"QA");
        Files.move(new File(project,"assets/hero.svg").toPath(),new File(project,"missing.svg").toPath());
        verify(!reg.invoke(qa.tool,Collections.singletonMap("arg",qa.arg),null,false).ok,"missing asset");
        System.out.println("Pro JVM contract: "+n+" checks passed");
    }
}
