package sk.vision.assistant;
import java.util.*;
public class TestRotation{
 public static void main(String[] args){
 List<String> f=Arrays.asList("google/a","google/b","router/a","router/b"),p=Arrays.asList("paid");
 for(int i=0;i<100;i++){
 List<String> r=Rotation.order(f,p,i);
 if(!r.get(0).equals(f.get(i%4))||!r.get(4).equals("paid")||new HashSet<>(r).size()!=5)throw new AssertionError();}
 if(Rotation.allowed("OK",true)||Rotation.allowed("HTTP 429",false)||Rotation.allowed("",false)||!Rotation.allowed("OK",false)||!Rotation.order(Collections.emptyList(),p,2).equals(p)) throw new AssertionError();
 System.out.println("Rotation OK");
 }}
