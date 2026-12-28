package org.json;
import com.google.gson.*;
// Minimal JVM adapter for the Android JSON operations used by these HTTP tests.
public class JSONObject {
    final JsonObject data;
    public JSONObject(){data=new JsonObject();}
    public JSONObject(String raw){this(JsonParser.parseString(raw).getAsJsonObject());}
    JSONObject(JsonObject j){data=j;}
    static JsonElement wrap(Object v){
        if(v instanceof JSONObject)return ((JSONObject)v).data;
        if(v instanceof JSONArray)return ((JSONArray)v).data;
        return new Gson().toJsonTree(v);
    }
    public JSONObject put(String k,Object v){data.add(k,wrap(v));return this;}
    public JSONObject put(String k,int v){return put(k,(Object)v);}
    public JSONObject put(String k,double v){return put(k,(Object)v);}
    public boolean has(String k){return data.has(k);}
    public String optString(String k,String d){return has(k)?data.get(k).getAsString():d;}
    public String optString(String k){return optString(k,"");}
    public double getDouble(String k){return data.get(k).getAsDouble();}
    public double optDouble(String k){return getDouble(k);}
    public int optInt(String k){return optInt(k,0);}
    public int optInt(String k,int d){return has(k)?data.get(k).getAsInt():d;}
    public boolean optBoolean(String k,boolean d){return has(k)?data.get(k).getAsBoolean():d;}
    public JSONObject getJSONObject(String k){return new JSONObject(data.getAsJsonObject(k));}
    public JSONObject optJSONObject(String k){return has(k)?getJSONObject(k):null;}
    public JSONArray getJSONArray(String k){return new JSONArray(data.getAsJsonArray(k));}
    public JSONArray optJSONArray(String k){return has(k)?getJSONArray(k):null;}
    public String toString(){return data.toString();}
}
