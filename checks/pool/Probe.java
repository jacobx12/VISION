package sk.vision.assistant;
import java.util.*;
class MainActivity extends android.content.Context {
 Store store=new Store();
 java.util.concurrent.atomic.AtomicInteger chatTicket=new java.util.concurrent.atomic.AtomicInteger();
 boolean providerOn(String id){return true;}
 boolean providerConfigured(String id){return true;}
 List<String> calls=new ArrayList<>();
 Net.AiResult callProviderModel(String id,String m,String s,String u){
 calls.add(m); Net.AiResult r=new Net.AiResult();r.ok=m.equals("second")||m.equals("empty")||m.equals("weather")||m.equals("broken");r.httpCode=r.ok?200:429;if(m.equals("second")||m.equals("broken"))r.text="Odpoveď";if(m.equals("weather"))r.text="weather";return r;
 }
}
class Store{
 Map<String,String> data=new HashMap<>();
 int getInt(String k,int d){return d;}
 String get(String k,String d){return data.getOrDefault(k,d);}
 boolean getBool(String k,boolean d){return Boolean.parseBoolean(get(k,""+d));}
}
public class Probe{
 public static void main(String[] args){
 MainActivity a=new MainActivity();List<Pools.Entry> list=new ArrayList<>();
 for(String m:new String[]{"off","failed","empty","first","second"}){
 list.add(new Pools.Entry("google",m));a.store.data.put(Pools.key(a,"google",m),m.equals("failed")?"HTTP 403":"OK");}
 a.store.data.put(Pools.off("google","off"),"true");
 // 8.8: "empty" answers OK with blank text and must be skipped like a failure.
 // 8.11 D5: "first" fails with a transient 429, so the shared retry
 // budget buys it two more attempts (with backoff) before the pool
 // moves on to "second".
 if(!Pools.call(a,list,"","",0).ok||!Pools.call(a,list,"","",0).ok||!a.calls.equals(Arrays.asList("empty","first","first","first","second","second")))throw new AssertionError("pool sequence: "+a.calls);
 // 8.11 D8: a bare "weather" leftover is not an answer — the pool
 // must fall through to the next model.
 a.store.data.put(Pools.key(a,"google","weather"),"OK");
 a.store.data.put(Pools.key(a,"google","broken"),"OK");
 a.calls.clear();
 List<Pools.Entry> leftovers=new ArrayList<>(Arrays.asList(new Pools.Entry("google","weather"),new Pools.Entry("google","second")));
 if(!Pools.call(a,leftovers,"","",0).ok||!a.calls.equals(Arrays.asList("weather","second")))throw new AssertionError("leftover sequence: "+a.calls);
 // 8.11 D5: a circuit-broken model is skipped without a call while
 // an alternative remains...
 String brokenState="";
 long now=System.currentTimeMillis();
 for(int i=0;i<3;i++)brokenState=ModelHealth.record(brokenState,false,0,429,null,now);
 a.store.data.put(ModelHealth.key("google","broken"),brokenState);
 a.calls.clear();
 List<Pools.Entry> withBroken=new ArrayList<>(Arrays.asList(new Pools.Entry("google","broken"),new Pools.Entry("google","second")));
 if(!Pools.call(a,withBroken,"","",0).ok||!a.calls.equals(Collections.singletonList("second")))throw new AssertionError("breaker skip: "+a.calls);
 // ...but as the only candidate it is still tried (desperation).
 a.calls.clear();
 List<Pools.Entry> onlyBroken=new ArrayList<>(Collections.singletonList(new Pools.Entry("google","broken")));
 if(!Pools.call(a,onlyBroken,"","",0).ok||!a.calls.equals(Collections.singletonList("broken")))throw new AssertionError("breaker desperation: "+a.calls);
 System.out.println("Pool fallback, exclusions, retry, leftover and breaker PASS");
 }}
