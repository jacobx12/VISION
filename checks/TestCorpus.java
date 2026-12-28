import static sk.vision.assistant.VoiceCorpus.*;
import java.util.zip.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.sound.sampled.*;
public class TestCorpus {
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError(n+1);n++;}
 public static void main(String[] args)throws Exception{
    File dir=Files.createTempDirectory("voice").toFile();
    short[] pcm=new short[RATE];
    check(lines.length==24&&new HashSet<>(Arrays.asList(lines)).size()==24);
    check(problem(pcm,pcm.length)!=null);
    Arrays.fill(pcm,Short.MIN_VALUE);check(problem(pcm,pcm.length)!=null);
    for(int i=0;i<RATE;i++)pcm[i]=(short)(5000*Math.sin(i*.05));
    check(problem(pcm,100)!=null);
    File f=clip(dir,0);save(f,pcm,RATE);
    try(AudioInputStream a=AudioSystem.getAudioInputStream(f)){
      check(a.getFrameLength()==RATE);check(a.getFormat().getSampleRate()==RATE);
      check(a.getFormat().getChannels()==1);check(a.getFormat().getSampleSizeInBits()==16);
    }
    byte[] before=Files.readAllBytes(f.toPath());
    try{save(f,pcm,100);throw new AssertionError();}catch(IOException ok){}
    check(Arrays.equals(before,Files.readAllBytes(f.toPath())));
    save(clip(dir,23),pcm,RATE);check(count(dir)==2);
    File zip=new File(dir,"test.zip");export(dir,new FileOutputStream(zip));
    try(ZipFile z=new ZipFile(zip)){
      check(z.size()==3);check(z.getEntry("wavs/sk_24.wav")!=null);
      check(Arrays.equals(before,z.getInputStream(z.getEntry("wavs/sk_1.wav")).readAllBytes()));
      String meta=new String(z.getInputStream(z.getEntry("metadata.csv")).readAllBytes(),"UTF-8");
      check(meta.equals("sk_1|"+lines[0]+"|"+lines[0]+"\nsk_24|"+lines[23]+"|"+lines[23]+"\n"));
    }
    check(count(new File(dir,"other"))==0);
    System.out.println("Voice corpus checks passed: "+n);
 }
}
