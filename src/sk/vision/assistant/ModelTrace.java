package sk.vision.assistant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** In-process diagnostics. No keys, URLs, prompts, outputs or exception strings. */
final class ModelTrace {
    private ModelTrace() {}
    enum Kind { CHAT, TEAM, AI, TEST }
    enum Fault {
        KEY, ACCOUNT, ENDPOINT, LOCAL, TIMEOUT, NETWORK, TLS, DATA;
        static Fault from(Exception e) {
            if(e instanceof java.net.SocketTimeoutException) return TIMEOUT;
            if(e instanceof javax.net.ssl.SSLException) return TLS;
            if(e instanceof java.net.MalformedURLException) return ENDPOINT;
            if(e instanceof java.io.IOException) return NETWORK;
            return DATA;
        }
        String hint(boolean en) {
            switch(this) {
                case KEY: return en?"Add the API key.":"Doplň API kľúč.";
                case ACCOUNT: return en?"Check the Cloudflare Account ID.":"Skontroluj Cloudflare Account ID.";
                case ENDPOINT: return en?"Check service address and model.":"Skontroluj adresu služby a názov modelu.";
                case LOCAL: return en?"Check the local module and model download.":"Skontroluj zapnutie modulu a stiahnutie modelu.";
                case TIMEOUT: return en?"Timed out. Try again later.":"Čas vypršal. Skús to neskôr.";
                case NETWORK: return en?"Connection failed. Check your internet.":"Spojenie zlyhalo. Skontroluj internet.";
                case TLS: return en?"Secure connection failed. Check device time.":"Zlyhalo zabezpečené spojenie. Skontroluj čas v telefóne.";
                default: return en?"Request or response processing failed.":"Chyba spracovania požiadavky alebo odpovede.";
            }
        }
    }
    static synchronized Net.AiResult blocked(String provider,String model,Fault fault) {
        Route r=new Route(Kind.TEST);
        Try t=new Try(provider,model);
        t.fault=fault;
        t.blocked=true;
        r.attempts.add(t);
        r.ended=System.currentTimeMillis();
        test=r;
        revision++;
        Net.AiResult out=new Net.AiResult();
        out.provider=provider;out.model=model;out.fault=fault;out.error=fault.hint(false);
        return out;
    }
    private static final ThreadLocal<Route> current = new ThreadLocal<>();
    private static final Map<Try,Route> live = new LinkedHashMap<>();
    private static Route last, test;
    private static long revision;
    private static final int LIMIT = 32;

    static String safe(String id) {
        if(id==null || id.length()>128 || !id.matches("[A-Za-z0-9._:/@+~-]+")
                || id.contains("://") || id.matches("(?i)(AIza|sk-|nvapi-|gsk_|Bearer).*")) return "";
        return id;
    }
    static final class Try {
        final String provider, model;
        final long start=System.nanoTime();
        String actual="";
        boolean ok, fallback, retry, blocked;
        Fault fault;
        int code;
        long ms;
        Try(String p, String m) { provider=safe(p); model=safe(m); }
        String name() { return actual.isEmpty() ? model : actual; }
        String state(boolean en) {
            if(ok) return "OK";
            if(blocked) return en?"Test not sent":"Test neodoslaný";
            if(fault!=null) return fault.hint(en);
            if(code==429) return "429 · limit";
            if(code==401 || code==403) return code+(en?" · access":" · prístup");
            if(code==404) return en?"404 · unavailable":"404 · nedostupné";
            if(code>=400) return "HTTP "+code;
            return en?"No usable reply":"Bez odpovede";
        }
        String advice(boolean en) {
            if(ok) return "";
            if(blocked) return fault.hint(en);
            if(fault!=null) return "";
            if(code==429) return en?"Check quota and retry later.":"Skontroluj kvótu a skús to neskôr.";
            if(code==401 || code==403) return en?"Check key and project permissions.":"Skontroluj kľúč a prístup projektu k modelu.";
            if(code==404) return en?"Check model ID and endpoint.":"Over názov modelu a adresu služby.";
            if(code==400) return en?"Check model and tool support.":"Over podporu modelu a nástrojov.";
            if(code>=500) return en?"Service error. Try later.":"Chyba služby. Skús to neskôr.";
            return "";
        }
    }
    static final class Route {
        final Kind kind;
        boolean strict;
        long deadline;
        java.util.function.Consumer<String> progress;
        final List<Try> attempts=new ArrayList<>();
        long ended;
        int dropped;
        Route(Kind k) { kind=k; }
        Try end() { return attempts.get(attempts.size()-1); }
    }
    static final class Scope implements AutoCloseable {
        final Route previous, route;
        Scope(Kind kind) {
            previous=current.get();
            route=new Route(kind);
            current.set(route);
        }
        public void close() {
            if(previous==null) current.remove(); else current.set(previous);
            synchronized(ModelTrace.class) {
                if(route.attempts.isEmpty()) return;
                route.ended=System.currentTimeMillis();
                if(route.kind==Kind.TEST) test=route; else last=route;
                revision++;
            }
        }
    }
    static Scope group(Kind k) { return new Scope(k); }
    static boolean chat(){Route r=current.get();return r!=null && r.kind==Kind.CHAT;}
    static boolean strict(){return chat() && current.get().strict;}
    static int timeout(int normal,int fast){return chat()?fast:normal;}
    static boolean expired(){return chat() && current.get().deadline>0 && System.nanoTime()>current.get().deadline;}
    static void step(String value){if(chat() && current.get().progress!=null)current.get().progress.accept(value);}
    /** 8.11 D5: optional sink for every finished attempt, set once
     *  by MainActivity to persist per-model health (ModelHealth).
     *  Null in off-device tests, where track() must stay pure. */
    static volatile java.util.function.Consumer<Try> attemptListener;

    interface Call { Net.AiResult run(); }
    static Net.AiResult track(String provider,String model,Call call) {
        Route route=current.get();
        if(route==null) {
            try(Scope s=group(Kind.AI)) { return track(provider,model,call); }
        }
        Try t=new Try(provider,model);
        synchronized(ModelTrace.class) {
            if(!route.attempts.isEmpty()) {
                Try prev=route.end();
                if(!prev.ok) {
                    t.retry=prev.model.equals(t.model) && prev.provider.equals(t.provider);
                    t.fallback=!t.retry;
                }
            }
            live.put(t,route);
            revision++;
        }
        Net.AiResult result=null;
        try {
            String why=(t.fallback||t.retry)?route.end().state(false)+" → ":"";
            step(why+(t.fallback?"Záloha · ":"Čakám · ")+t.provider+" / "+t.model);
            result=call.run();
            if(result!=null) {
                if(result.provider==null || result.provider.isEmpty()) result.provider=t.provider;
                if(result.model==null || result.model.isEmpty()) result.model=t.model;
            }
            return result;
        } finally {
            synchronized(ModelTrace.class) {
                t.ms=(System.nanoTime()-t.start)/1000000;
                if(result!=null) {
                    t.ok=result.ok;
                    t.code=result.httpCode;
                    t.fault=result.fault;
                    if(t.ok) t.actual=safe(result.reportedModel);
                }
                live.remove(t);
                if(route.attempts.size()==LIMIT) {route.attempts.remove(0);route.dropped++;}
                route.attempts.add(t);
                revision++;
            }
            java.util.function.Consumer<Try> listener=attemptListener;
            if(listener!=null) {
                try { listener.accept(t); } catch(Throwable ignored) {}
            }
        }
    }
    static synchronized long revision() {return revision;}
    static synchronized Route completed(boolean testing) {return testing?test:last;}
    static synchronized String running(boolean en) {
        StringBuilder out=new StringBuilder();
        for(Map.Entry<Try,Route> entry:live.entrySet()) {
            Try t=entry.getKey();
            if(out.length()>0) out.append("\n");
            out.append(entry.getValue().kind).append("  ·  ");
            if(t.fallback) out.append("Fallback  ·  ");
            if(t.retry) out.append(en?"Retry  ·  ":"Opakovanie  ·  ");
            out.append(t.provider).append(" / ").append(t.model);
        }
        return out.toString();
    }
    static String resultName(Net.AiResult r,boolean en) {
        if(r==null) return en?"No reply":"Bez odpovede";
        String actual=safe(r.reportedModel);
        String model=actual.isEmpty()?safe(r.model):actual;
        return safe(r.provider)+" / "+model+(actual.isEmpty() && !"offline".equals(r.provider)
                ? (en?" (requested)":" (žiadaný)"):"");
    }
}
