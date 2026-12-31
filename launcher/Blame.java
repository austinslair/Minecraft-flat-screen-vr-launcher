package dev.voxyquest.runtime;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Finds the mod file behind a crash. The stack trace has class names, the mods folder has the files. */
final class Blame {
    private static final Pattern MIXIN=Pattern.compile("\\$[a-z]{3}\\d{3}\\$([a-z][a-z0-9_-]+)\\$");
    private static final String[] GAME={"java.","javax.","jdk.","sun.","com.sun.","net.minecraft.","com.mojang.","net.fabricmc.","net.minecraftforge.","net.neoforged.","cpw.mods.",
        "org.lwjgl.","org.spongepowered.","com.llamalad7.","dev.voxyquest.","it.unimi.","io.netty.","com.google.","org.apache.","org.slf4j."};
    private Blame(){}

    /** A mod's file name, or its id when only that is known, or an empty string. */
    static String mod(List<String> trace,File mods){
        // The last cause is closest to the fault. Inside a cause the first frame is.
        List<List<String>> causes=new ArrayList<>();
        causes.add(new ArrayList<>());
        String id="";
        for(String raw:trace){
            String line=raw.trim();
            if(line.startsWith("Caused by: ")) causes.add(new ArrayList<>());
            if(!line.startsWith("at ") || !line.contains("(")) continue;
            String frame=line.substring(3,line.indexOf('('));
            Matcher mixin=MIXIN.matcher(frame);
            if(id.isEmpty() && mixin.find()) id=mixin.group(1);
            frame=frame.substring(frame.lastIndexOf('/')+1);
            int dot=frame.lastIndexOf('.');
            if(dot<=0) continue;
            String type=frame.substring(0,dot);
            boolean game=false;
            for(String name:GAME) game|=type.startsWith(name);
            if(!game) causes.get(causes.size()-1).add(type.replace('.','/')+".class");
        }
        Collections.reverse(causes);
        Map<String,Integer> wanted=new LinkedHashMap<>();
        for(List<String> cause:causes) for(String type:cause) if(wanted.size()<12) wanted.putIfAbsent(type,wanted.size());
        String best=id;
        int rank=Integer.MAX_VALUE;
        File[] files=mods.listFiles((dir,name)->name.endsWith(".jar") && !name.startsWith("."));
        if(files==null || wanted.isEmpty()) return best;
        Arrays.sort(files);
        for(File file:files) try(ZipFile jar=new ZipFile(file)){
            for(Map.Entry<String,Integer> type:wanted.entrySet())
                if(type.getValue()<rank && jar.getEntry(type.getKey())!=null){rank=type.getValue();best=file.getName();}
            for(ZipEntry entry:Collections.list(jar.entries())){
                if(!entry.getName().startsWith("META-INF/jars/") && !entry.getName().startsWith("META-INF/jarjar/") || !entry.getName().endsWith(".jar")) continue;
                try(ZipInputStream inside=new ZipInputStream(new BufferedInputStream(jar.getInputStream(entry)))){
                    for(ZipEntry e;(e=inside.getNextEntry())!=null;){
                        Integer at=wanted.get(e.getName());
                        if(at!=null && at<rank){rank=at;best=file.getName();}
                    }
                }
            }
        }catch(IOException broken){}
        return best;
    }
}
