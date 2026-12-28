package sk.vision.assistant;
import java.util.*;
final class Rotation {
 static boolean allowed(String status,boolean off){return "OK".equals(status)&&!off;}
 static <T> List<T> order(List<T> free,List<T> paid,int cursor){
    List<T> out=new ArrayList<>(free);
    if(!out.isEmpty())Collections.rotate(out,-(cursor%out.size()));
    List<T> tail=new ArrayList<>(paid);
    if(!tail.isEmpty())Collections.rotate(tail,-(cursor%tail.size()));
    out.addAll(tail);
    return out;
 }
 /** 8.11 D5: FREE FIRST stays (free group before paid group), but
  *  inside each group models are ordered by their measured health
  *  score (ModelHealth), best first. The rotation cursor still
  *  spreads load, but only across the leading run of entries tied
  *  at the best score — with no health data at all every score is
  *  the neutral 0.5, the whole group is one tie, and the behaviour
  *  is exactly the old plain rotation. */
 static <T> List<T> orderByScore(List<T> free,List<T> paid,
       java.util.function.ToDoubleFunction<T> score,int cursor){
    List<T> out=sortDesc(free,score);
    rotateTopTies(out,score,cursor);
    List<T> tail=sortDesc(paid,score);
    rotateTopTies(tail,score,cursor);
    out.addAll(tail);
    return out;
 }
 private static <T> List<T> sortDesc(List<T> in,
       java.util.function.ToDoubleFunction<T> score){
    List<T> out=new ArrayList<>(in);
    out.sort((x,y)->Double.compare(score.applyAsDouble(y),
          score.applyAsDouble(x)));
    return out;
 }
 private static <T> void rotateTopTies(List<T> list,
       java.util.function.ToDoubleFunction<T> score,int cursor){
    if(list.size()<2)return;
    double top=score.applyAsDouble(list.get(0));
    int n=1;
    while(n<list.size()
          &&Math.abs(score.applyAsDouble(list.get(n))-top)<1e-9)n++;
    if(n>1)Collections.rotate(list.subList(0,n),-(cursor%n));
 }
}
