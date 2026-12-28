package sk.vision.assistant;

import java.util.*;
import java.util.concurrent.*;
import static sk.vision.assistant.ModelTrace.*;

public class TestModels {
    static int checks;
    static void check(boolean b){if(!b)throw new AssertionError("case "+(checks+1));checks++;}
    static Net.AiResult reply(int code,String actual) {
        Net.AiResult r=new Net.AiResult();
        r.ok=code==200;r.httpCode=code;r.reportedModel=actual;r.error="Do not record this";
        return r;
    }
    public static void main(String[] args) throws Exception {
        check(Arrays.asList(AiProviders.byId("google").models).contains(Brain.HELIUM));
        check(!Arrays.asList(Brain.ladder(Brain.DEFAULT_MODEL)).contains(Brain.HELIUM));
        check(Brain.HELIUM.equals(Brain.ladder(Brain.HELIUM)[0]));
        // 8.8: floating alias is never tried automatically and migrates away.
        check(!Arrays.asList(Brain.ladder(Brain.DEFAULT_MODEL)).contains("gemini-flash-latest"));
        check(Brain.DEFAULT_MODEL.equals(Brain.migratedModel("gemini-flash-latest")));
        check(Brain.HELIUM.equals(Agent.tierModel("smart",Brain.HELIUM)));
        check(Brain.HELIUM.equals(Agent.tierModel("fast",Brain.HELIUM)));
        Set<String> ready=new HashSet<>(Arrays.asList("openrouter","google","claude","offline","openai"));
        Set<String> on=new HashSet<>(Arrays.asList("openrouter","google","offline","openai","nvidia"));
        check(AiProviders.routeOrder("google_first",ready,on,true).equals(Arrays.asList("google","openrouter","offline","openai")));
        check(AiProviders.routeOrder("auto",ready,on,true).get(0).equals("openrouter"));
        check(AiProviders.routeOrder("google_first",ready,on,false).get(0).equals("offline"));
        check(AiProviders.routeOrder("offline",ready,on,true).equals(Collections.singletonList("offline")));
        on.remove("google");
        check(!AiProviders.routeOrder("google_first",ready,on,true).contains("google"));
        check(AiProviders.routeOrder("google",ready,on,true).isEmpty());
        check(completed(false)==null && running(false).isEmpty());
        try(Scope s=group(Kind.CHAT)){
            track("google",Brain.HELIUM,()->{
                check(running(false).contains("gemini-helium"));
                return reply(429,"");
            });
            track("google","flash",()->reply(503,""));
            track("openrouter","openrouter/free",()->reply(200,"vendor/model-v3"));
        }
        Route r=completed(false);
        check(r.attempts.size()==3 && r.attempts.get(0).code==429);
        check(!r.attempts.get(0).fallback && r.attempts.get(1).fallback);
        check(r.end().fallback && r.end().ok && r.end().name().equals("vendor/model-v3"));
        try(Scope s=group(Kind.TEST)){track("google",Brain.HELIUM,()->reply(403,""));}
        check(completed(true).end().code==403 && !completed(true).end().ok && completed(false)==r);
        check(safe("https://example.test?key=secret").isEmpty() && safe("AIza012345").isEmpty());
        check(safe("sk-mysecret").isEmpty() && safe("a\nb").isEmpty());
        try(Scope s=group(Kind.CHAT)){
            track("google",Brain.HELIUM,()->reply(400,""));
            track("google",Brain.HELIUM,()->reply(200,""));
        }
        check(completed(false).end().retry && !completed(false).end().fallback);
        check(completed(false).end().actual.isEmpty() && completed(false).end().name().equals(Brain.HELIUM));
        CountDownLatch started=new CountDownLatch(2),done=new CountDownLatch(1);
        Thread[] threads=new Thread[2];
        for(int i=0;i<2;i++){
            String id="p"+i;
            threads[i]=new Thread(()->track(id,"m",()->{
                started.countDown();
                try{done.await(5,TimeUnit.SECONDS);}catch(Exception e){throw new AssertionError(e);}
                return reply(200,id+"-v2");
            }));
            threads[i].start();
        }
        check(started.await(5,TimeUnit.SECONDS));
        check(running(false).contains("p0") && running(false).contains("p1"));
        done.countDown();
        for(Thread t:threads)t.join();
        check(running(true).isEmpty() && completed(false).attempts.size()==1);
        try{track("api","model",()->{throw new RuntimeException("hidden");});}catch(RuntimeException expected){}
        check(running(false).isEmpty() && !completed(false).end().ok);
        try(Scope s=group(Kind.TEAM)){
            for(int i=0;i<45;i++)track("api","m"+i,()->reply(503,""));
        }
        check(completed(false).dropped==13 && completed(false).attempts.size()==32);
        Route previous=completed(false);
        check(!blocked("google",Brain.HELIUM,Fault.KEY).ok);
        check(completed(true).end().blocked && completed(true).end().advice(false).contains("kľúč"));
        check(completed(false)==previous && running(false).isEmpty());
        check(Fault.from(new java.net.SocketTimeoutException())==Fault.TIMEOUT);
        check(Fault.from(new javax.net.ssl.SSLException("test"))==Fault.TLS);
        check(Fault.from(new java.net.UnknownHostException())==Fault.NETWORK);
        check(completed(false).end().advice(false).contains("služby"));
        ready.add("nvidia");on.add("google");
        check(AiProviders.routeOrder("auto",ready,on,true).get(0).equals("nvidia"));
        check(AiProviders.routeOrder("nvidia",ready,on,true).size()==1);
        check(AiProviders.routeOrder("openrouter_first",ready,on,true).get(0).equals("openrouter"));
        check(AiProviders.routeOrder("google_first",ready,on,true).get(0).equals("google"));
        on.remove("nvidia");
        check(!AiProviders.routeOrder("auto",ready,on,true).contains("nvidia"));
        check(AiProviders.routeOrder("nvidia",ready,on,true).isEmpty());
        System.out.println("Model routing, telemetry and concurrency PASS "+checks);
    }
}
