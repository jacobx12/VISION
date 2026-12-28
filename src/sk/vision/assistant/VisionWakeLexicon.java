package sk.vision.assistant;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Build a bounded set of full-word segmentations from the installed KWS vocabulary. */
public final class VisionWakeLexicon {
    private final Map<String,Integer> ids=new HashMap<>();
    public VisionWakeLexicon(InputStream input)throws IOException{
        try(BufferedReader br=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            String line;
            while((line=br.readLine())!=null){
                String[] pair=line.trim().split("\\s+");
                if(pair.length==2&&pair[1].matches("[0-9]{1,6}"))
                    ids.put(pair[0],Integer.parseInt(pair[1]));
            }
        }
    }
    private static class Path {
        final String text;
        final int count,rank;
        Path(String t,int c,int r){text=t;count=c;rank=r;}
    }
    private void split(String remaining,String prior,int count,int rank,List<Path> found){
        if(remaining.isEmpty()){found.add(new Path(prior,count,rank));return;}
        for(int i=remaining.length();i>0;i--){
            String part=remaining.substring(0,i);
            Integer id=ids.get(part);
            if(id!=null)split(remaining.substring(i),prior.isEmpty()?part:prior+" "+part,count+1,rank+id,found);
        }
    }
    private List<String> options(String word,int limit){
        List<Path> paths=new ArrayList<>();
        split("▁"+word,"",0,0,paths);
        paths.sort(Comparator.comparingInt((Path p)->p.count).thenComparingInt(p->p.rank));
        List<String> out=new ArrayList<>();
        for(Path p:paths){if(out.size()>=limit)break;out.add(p.text);}
        return out;
    }
    public String build(float score,float threshold)throws IOException{
        return build("VISION",score,threshold);
    }
    public String build(String name,float score,float threshold)throws IOException{
        String word=WakeChoice.normalize(name);
        if(word.isEmpty())throw new IOException("Neplatné aktivačné slovo.");
        Set<String> forms=new LinkedHashSet<>(options(word,12));
        if(forms.isEmpty())throw new IOException("Slovník modelu neobsahuje diely pre "+word+".");
        List<String> hey=options("HEY",1);
        if(!hey.isEmpty())for(String form:options(word,3))forms.add(hey.get(0)+" "+form);
        String literal="▁";
        for(char c:word.toCharArray())literal+=" "+c;
        if(ids.keySet().containsAll(Arrays.asList(literal.split(" "))))forms.add(literal);
        StringBuilder text=new StringBuilder();
        String suffix=String.format(Locale.ROOT," :%.1f #%.2f @%s\n",score,threshold,word);
        for(String form:forms)text.append(form).append(suffix);
        return text.toString();
    }
}
