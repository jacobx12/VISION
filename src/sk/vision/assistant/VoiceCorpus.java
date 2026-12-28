package sk.vision.assistant;

import java.io.*;
import java.nio.*;
import java.util.zip.*;

public final class VoiceCorpus {
    public static final int RATE=24000;
    public static final String[] lines={
        "Ahoj, tu je VISION. Počúvam.",
        "Čo dnes spolu vytvoríme?",
        "Projekt je pripravený na kontrolu.",
        "Chceš pokračovať tam, kde sme skončili?",
        "Dobré ráno. Dnes nás čaká veľa práce.",
        "Pripomienku som uložil na zajtra.",
        "Tento súbor už existuje. Mám ho prepísať?",
        "Bez pripojenia môžem použiť miestne nástroje.",
        "Výsledky nájdeš v priečinku s obrázkami.",
        "Skús mi to, prosím, povedať ešte raz.",
        "Na námestí v Košiciach sa rozsvietili svetlá.",
        "Vlak do Žiliny odchádza o štvrť na päť.",
        "Včera pršalo, no ráno už bolo jasno.",
        "Môj obľúbený čaj vonia po mäte a citróne.",
        "Ľahký vánok rozhojdal konáre vŕby.",
        "Za žltým domom rastie vysoký dub.",
        "V hĺbke lesa bolo počuť ďatľa.",
        "Kôň prešiel cez úzky drevený most.",
        "Na chodníku ležalo deväť gaštanov.",
        "Džbán so studenou vodou stojí pri okne.",
        "Zrátaj tri, šesť a dvadsaťštyri.",
        "Koľko času zostáva do odchodu?",
        "Výborne, všetky zmeny sú uložené!",
        "Dobrú noc. Ozvi sa, keď ma budeš potrebovať."
    };
    public static String problem(short[] pcm,int n){
        if(n<RATE*0.7)return "Nahrávka je príliš krátka.";
        int clipped=0, active=0;
        for(int i=0;i<n;i++){
            int v=Math.abs((int)pcm[i]);
            if(v>=32700)clipped++;
            if(v>500)active++;
        }
        if(clipped>n/500)return "Zvuk je skreslený. Skús väčší odstup.";
        if(active<RATE/20)return "Príliš tichý zvuk. Skontroluj mikrofón.";
        return null;
    }
    public static void save(File f, short[] samples,int n)throws IOException{
        String issue=problem(samples,n);
        if(issue!=null)throw new IOException(issue);
        ByteBuffer b=ByteBuffer.allocate(44+n*2).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(36+n*2).putInt(0x45564157).putInt(0x20746d66)
         .putInt(16).putShort((short)1).putShort((short)1).putInt(RATE).putInt(RATE*2)
         .putShort((short)2).putShort((short)16).putInt(0x61746164).putInt(n*2);
        b.asShortBuffer().put(samples,0,n);
        File tmp=File.createTempFile("take",".tmp",f.getParentFile());
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(b.array());}
            if(!tmp.renameTo(f))throw new IOException("Uloženie zlyhalo.");
        }finally{tmp.delete();}
    }
    public static File clip(File dir,int i){return new File(dir,"sk_"+(i+1)+".wav");}
    public static int count(File dir){
        int n=0;
        for(int i=0;i<lines.length;i++)if(clip(dir,i).isFile())n++;
        return n;
    }
    public static void export(File dir,OutputStream output)throws IOException{
        try(ZipOutputStream z=new ZipOutputStream(output)){
            StringBuilder meta=new StringBuilder();
            byte[] buf=new byte[16384];
            for(int i=0;i<lines.length;i++){
                File f=clip(dir,i);
                if(!f.isFile())continue;
                z.putNextEntry(new ZipEntry("wavs/"+f.getName()));
                try(InputStream in=new FileInputStream(f)){
                    int n;while((n=in.read(buf))!=-1)z.write(buf,0,n);
                }
                z.closeEntry();
                meta.append("sk_").append(i+1).append('|').append(lines[i]).append('|').append(lines[i]).append('\n');
            }
            if(meta.length()==0)throw new IOException("Žiadne nahrávky");
            z.putNextEntry(new ZipEntry("metadata.csv"));
            z.write(meta.toString().getBytes("UTF-8"));z.closeEntry();
        }
    }
}
