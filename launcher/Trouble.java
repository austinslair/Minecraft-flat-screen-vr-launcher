package dev.voxyquest.runtime;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.ZipFile;

/** Why the last game stopped, in words a player can use. */
final class Trouble {
    String title,text,report;
    String missing;       // The id of a mod that would solve it.
    Mods.Installed mod;   // The mod that most likely did it.
    long at;
    private static String read(File file,int most) throws IOException {
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            byte[] data=new byte[(int)Math.min(most,in.length())];
            in.readFully(data);
            return new String(data,"UTF-8");
        }
    }
    /** Look for a crash report or a refusal of Fabric Loader since the given time. Null when there is none. */
    static Trouble find(File game,File log,long since){
        try{
            File[] reports=new File(game,"crash-reports").listFiles(f->f.getName().endsWith(".txt") && f.lastModified()>=since);
            File last=null;
            if(reports!=null) for(File f:reports) if(last==null || f.lastModified()>last.lastModified()) last=f;
            if(last!=null) return crash(read(last,400_000),last.lastModified(),Mods.list(new File(game,"mods")));
            if(log.isFile() && log.lastModified()>=since){
                String text=read(log,400_000);
                if(text.contains("Some of your mods are incompatible")) return refused(text,log.lastModified());
            }
        }catch(IOException | RuntimeException unreadable){}
        return null;
    }
    static Trouble refused(String log,long at){
        Trouble t=new Trouble();
        t.at=at;t.report=log.substring(log.indexOf("Some of your mods are incompatible"));
        t.title="Some mods don't fit together";
        int end=t.report.indexOf("\n\tat ");
        if(end>0) t.report=t.report.substring(0,end);
        StringBuilder text=new StringBuilder();
        boolean more=false;
        int lines=0;
        for(String line:t.report.split("\n")){
            String s=line.trim();
            more|=s.startsWith("More details");
            if(!s.startsWith("- ")) continue;
            s=s.substring(2);
            Matcher add=Pattern.compile("Install ([a-z][a-z0-9_-]{1,63}), .*").matcher(s);
            if(!more && t.missing==null && add.matches()) t.missing=add.group(1);
            // Without details the solutions are all there is.
            if(more || !t.report.contains("More details")) if(lines++<3) text.append(text.length()==0?"":"\n").append(s);
        }
        t.text=text.toString();
        return t;
    }
    private static final Pattern FRAME=Pattern.compile("\\s+at (?:[^\\s(]*/)?([A-Za-z_][\\w.$]*)\\.([^.(]+)\\(.*"),
        MIXIN=Pattern.compile("[a-zA-Z]+\\$[a-z0-9]{6}\\$([a-z][a-z0-9_-]*)\\$.*"),GIVEN=Pattern.compile("provided by '([a-z][a-z0-9_-]*)'");
    private static final String[] OURS={"java.","jdk.","sun.","com.sun.","net.minecraft.","com.mojang.","net.fabricmc.","net.minecraftforge.","net.neoforged.","cpw.mods.","org.spongepowered.","com.llamalad7.",
        "org.vivecraft.","dev.voxyquest.","org.lwjgl.","it.unimi.","io.netty.","com.google.","org.joml.","Main."};
    static Trouble crash(String report,long at,List<Mods.Installed> mods){
        Trouble t=new Trouble();
        t.at=at;t.report=report;t.title="Minecraft crashed";
        int end=report.indexOf("A detailed walkthrough");
        String[] lines=(end<0?report:report.substring(0,end)).split("\n");
        String cause="",about="";
        List<String> frames=new ArrayList<>(),here=new ArrayList<>();
        Set<String> named=new LinkedHashSet<>();
        for(String line:lines){
            if(line.startsWith("Description: ")){about=line.substring(13).trim();continue;}
            Matcher given=GIVEN.matcher(line);
            if(given.find()) named.add(given.group(1));
            Matcher frame=FRAME.matcher(line);
            if(frame.matches()){
                Matcher mixin=MIXIN.matcher(frame.group(2));
                if(mixin.matches()) named.add(mixin.group(1));
                boolean ours=false;
                for(String s:OURS) ours|=(frame.group(1)+".").startsWith(s);
                if(!ours) here.add(frame.group(1));
            }else if(line.startsWith("Caused by: ") || line.matches("[a-zA-Z][\\w.$]*(Error|Exception)(:.*)?")){
                // The innermost cause is the last one, and closest to the culprit.
                frames.addAll(0,here);here.clear();
                cause=line.replace("Caused by: ","").trim();
            }
        }
        frames.addAll(0,here);
        for(Mods.Installed m:mods) if(t.mod==null && m.enabled && named.contains(m.id)) t.mod=m;
        for(String frame:frames.subList(0,Math.min(12,frames.size()))){
            if(t.mod!=null) break;
            String path=frame.replaceAll("\\$.*","").replace('.','/')+".class";
            for(Mods.Installed m:mods) if(t.mod==null && m.enabled) try(ZipFile zip=new ZipFile(m.file)){
                if(zip.getEntry(path)!=null) t.mod=m;
            }catch(IOException unreadable){}
        }
        if(report.contains("java.lang.OutOfMemoryError")){
            t.mod=null;
            t.text="It ran out of memory. A lower render distance or fewer mods help.";
        }else{
            cause=cause.replaceAll("^([a-z][\\w]*\\.)+","");
            if(cause.length()>180) cause=cause.substring(0,180)+"…";
            t.text=(t.mod!=null?"Most likely because of "+t.mod.name+". ":"")+(about.isEmpty()?"":about+": ")+cause;
        }
        return t;
    }
}
