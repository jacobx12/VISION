package sk.vision.assistant;

public enum VisionVoice {
    CORE("VISION • Originál", .86f,.97f),
    DEPTH("Hĺbka", .68f,.90f),
    CLEAR("Jasný",1f,1f),
    CALM("Pokojný",.92f,.82f),
    SPARK("Energický",1.06f,1.08f);
    public final String title;
    private final float pitch,rate;
    VisionVoice(String t,float p,float r){title=t;pitch=p;rate=r;}
    public static VisionVoice from(String key){
        if("ultron".equals(key))return DEPTH;
        if("normal".equals(key))return CLEAR;
        if("sepok".equals(key))return CALM;
        for(VisionVoice v:values())if(v.name().equals(key))return v;
        return CORE;
    }
    private static int clamp(int x){return Math.min(100,Math.max(0,x));}
    public float pitch(int x){return pitch*(.75f+clamp(x)/200f);}
    public float rate(int x){return rate*(.80f+clamp(x)/250f);}
}
