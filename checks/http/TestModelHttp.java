package sk.vision.assistant;

import java.net.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static sk.vision.assistant.ModelTrace.*;

public class TestModelHttp {
    static final Queue<Integer> codes=new ArrayDeque<>();
    static final Queue<String> replies=new ArrayDeque<>();
    static final List<Fake> requests=new ArrayList<>();
    static class Fake extends HttpURLConnection {
        final ByteArrayOutputStream body=new ByteArrayOutputStream();
        final String response;
        Fake(URL url){super(url);responseCode=codes.remove();response=replies.remove();requests.add(this);}
        public void disconnect(){}
        public void connect(){}
        public boolean usingProxy(){return false;}
        public int getResponseCode() throws IOException{if(responseCode<0)throw new SocketTimeoutException();return responseCode;}
        public OutputStream getOutputStream(){return body;}
        public InputStream getInputStream(){return new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8));}
        public InputStream getErrorStream(){return getInputStream();}
        String sent(){return body.toString(StandardCharsets.UTF_8);}
    }
    static void offer(int code,String reply){codes.add(code);replies.add(reply);}
    static int checks;
    static void check(boolean b){if(!b)throw new AssertionError("case "+(checks+1));checks++;}
    public static void main(String[] args) {
        URL.setURLStreamHandlerFactory(protocol->new URLStreamHandler(){
            protected URLConnection openConnection(URL u){return new Fake(u);}
        });
        String text="{\"modelVersion\":\"gemini-helium-001\",\"candidates\":[{\"content\":{\"parts\":[{\"thought\":true,\"text\":\"hidden\"},{\"text\":\"OK\"}]}}]}";
        String tool="{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"functionCall\":{\"id\":\"fc1\",\"name\":\"time\",\"args\":{}}}]}}]}";
        String alias="{\"model\":\"real/model\",\"choices\":[{\"message\":{\"content\":\"OK\"}}]}";
        offer(200,text);
        Net.AiResult r=Net.geminiChat("fake",Brain.HELIUM,"sys","hi");
        check(r.ok && r.text.equals("OK") && r.reportedModel.equals("gemini-helium-001"));
        check(requests.get(0).getURL().getPath().endsWith("/gemini-helium:generateContent"));
        check(!requests.get(0).sent().contains("temperature"));
        offer(403,"{}");
        r=Net2.geminiLadder("fake",Brain.HELIUM,"sys","hi");
        check(!r.ok && r.httpCode==403 && requests.size()==2);
        offer(429,"{}");offer(200,text.replace("helium","flash"));
        try(Scope route=group(Kind.AI)){
            r=Net2.geminiLadder("fake",Brain.HELIUM,"sys","hi");
        }
        check(r.ok && completed(false).end().fallback && completed(false).attempts.size()==2);
        check(completed(false).end().name().equals("gemini-flash-001"));
        offer(200,alias);
        r=Net2.openAiChat("https://mock.invalid","fake","openrouter/free","sys","hi","openrouter");
        check(r.ok && "real/model".equals(completed(false).end().name()));
        offer(200,tool);offer(200,text);
        r=Net2.geminiAgent("fake",Brain.HELIUM,"sys","hi",0.7,1024,3,false,(name,arg)->"test",null);
        check(r.ok && r.text.equals("OK") && r.toolStarted && r.reportedModel.equals("gemini-helium-001"));
        check(requests.get(5).sent().contains("functionDeclarations") && !requests.get(5).sent().contains("temperature"));
        check(requests.get(6).sent().contains("functionResponse") && requests.get(6).sent().split("fc1").length==3);
        offer(200,tool);offer(503,"{}");
        r=Net2.geminiAgent("fake",Brain.HELIUM,"sys","hi",0.7,1024,3,false,(name,arg)->"test",null);
        check(!r.ok && r.toolStarted && requests.size()==9 && codes.isEmpty());
        offer(404,"{}");
        try(Scope route=group(Kind.TEST)){
            r=Net.geminiChat("fake",Brain.HELIUM,"sys","hi");
        }
        check(!r.ok && requests.size()==10 && completed(true).attempts.size()==1 && running(false).isEmpty());
        // 8.11 D5: a timeout is transient — the ladder now climbs
        // through every ladder model instead of stopping at the
        // first fault, so all five offers are consumed.
        for(int i=0;i<5;i++)offer(-1,"");
        r=Net2.geminiLadder("fake",Brain.HELIUM,"sys","hi");
        check(requests.size()==15 && !r.ok && r.fault==Fault.TIMEOUT);
        check(completed(false).end().state(false).contains("vypršal"));
        List<String> stages=new ArrayList<>();
        try(Scope route=group(Kind.CHAT)){
            route.route.progress=stages::add;
            offer(429,"{}");offer(200,text.replace("helium","flash"));
            r=Net2.geminiLadder("fake",Brain.HELIUM,"sys","hi");
            // 8.11 D5: in chat a 429 climbs the ladder to the next
            // model of the same provider instead of writing the
            // whole provider off after its first model.
            check(r.ok && requests.size()==17);
            offer(200,alias);
            r=Net2.openAiChat("https://mock.invalid","fake","test","sys","hi","openrouter");
            check(r.ok && stages.size()==3 && stages.get(1).contains("429") && stages.get(1).contains("Záloha"));
            check(requests.get(17).getReadTimeout()==9000 && requests.get(17).getConnectTimeout()==3500);
        }
        try(Scope route=group(Kind.CHAT)){
            route.route.strict=true;
            offer(404,"{}");
            r=Net2.geminiLadder("fake",Brain.HELIUM,"sys","hi");
            check(!r.ok && requests.size()==19 && r.httpCode==404);
        }
        check(timeout(45000,9000)==45000 && running(false).isEmpty());
        offer(200,"{\"results\":[{\"name\":\"Rimavská Sobota\",\"latitude\":48.38,\"longitude\":20.02}]}");
        offer(200,"{\"current\":{\"temperature_2m\":9,\"weather_code\":0,\"wind_speed_10m\":4},\"daily\":{\"temperature_2m_max\":[12],\"temperature_2m_min\":[2]}}");
        Net.Weather weather=Net.fetchWeather(WeatherQuery.city("Nájdi mi počasie Rimavskej Sobote Aké bude","Bratislava","Bratislava"));
        check(requests.get(19).getURL().toString().contains("Rimavsk%C3%A1+Sobota"));
        check(requests.get(20).getURL().toString().contains("latitude=48.38&longitude=20.02"));
        check(weather.ok && weather.describe().startsWith("Rimavská Sobota: 9"));
        offer(503,"");
        offer(200,"<rss><channel><item><title>Test titulok</title><link>https://example.org/test</link></item></channel></rss>");
        String report=Net2.slovakNews(false);
        check(report.contains("Test titulok") && report.contains("https://example.org/test") && report.contains("dennikn.sk"));
        System.out.println("Simulated HTTP integration PASS "+checks+" (23 requests, no network)");
    }
}
