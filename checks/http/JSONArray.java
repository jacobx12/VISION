package org.json;
import com.google.gson.JsonArray;
public class JSONArray {
    final JsonArray data;
    public JSONArray(){data=new JsonArray();}
    JSONArray(JsonArray v){data=v;}
    public JSONArray put(Object value){data.add(JSONObject.wrap(value));return this;}
    public JSONObject getJSONObject(int i){return new JSONObject(data.get(i).getAsJsonObject());}
    public JSONObject optJSONObject(int i){return getJSONObject(i);}
    public double optDouble(int i,double fallback){return data.get(i).getAsDouble();}
    public int length(){return data.size();}
    public String toString(){return data.toString();}
}
