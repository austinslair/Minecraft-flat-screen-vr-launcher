package dev.voxyquest.runtime;

import android.app.*;
import android.content.Context;
import android.os.Build;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * How the last games ended, from Android's own notes and from Java's. When memory runs out Android
 * can close every part of the app at once, and then nothing of ours is left to write it down.
 * Holds no file paths, command lines or values from memory.
 */
final class ExitReport {
    private ExitReport(){}
    private static final int MOST=6;
    private static String reason(int reason){
        String[] names={"unknown","ended itself","signal","low memory","crash in Java","crash in native code","not responding","could not start",
            "permission changed","too much use","closed by the user","user stopped","something it needs ended","other","frozen"};
        return reason>=0 && reason<names.length?names[reason]:"number "+reason;
    }
    static void write(Context app,File root,Writer out) throws IOException {
        if(Build.VERSION.SDK_INT>=30) notes(app,out);
        if(root!=null){
            // Written by crash.h.
            File place=new File(root,"native-crash.log");
            if(!place.isFile()) place=new File(root,"native-crash-last.log");
            if(place.isFile()) try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(place),"UTF-8"))){
                out.write("\nWhere it crashed, "+time(place.lastModified())+"\n");
                String line;
                for(int i=0;i<40 && (line=in.readLine())!=null;i++) out.write(line.replaceAll("[^ -~]","?")+"\n");
            }
            File crash=new File(root,"hotspot.log");
            if(!crash.isFile()) crash=new File(root,"hotspot-last.log"); // The game was started again since.
            if(crash.isFile()) try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(crash),"UTF-8"))){
                List<String> lines=java(in);
                if(!lines.isEmpty()) out.write("\nJava's crash file, "+time(crash.lastModified())+"\n");
                for(String line:lines) out.write(line+"\n");
            }
        }
    }
    private static String time(long at){return new SimpleDateFormat("MMM d HH:mm:ss",Locale.US).format(new Date(at));}
    @android.annotation.TargetApi(30) private static void notes(Context app,Writer out) throws IOException {
        List<ApplicationExitInfo> all;
        try{all=app.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null,0,16);}catch(RuntimeException refused){return;}
        int count=0;
        for(ApplicationExitInfo info:all){
            String name=info.getProcessName();
            boolean game=name!=null && name.endsWith(":openjdk");
            if(count==0) out.write("\nHow the app ended, newest first\n");
            if(++count>MOST) break;
            out.write(time(info.getTimestamp())+" "+(game?"game":"launcher")+": "+reason(info.getReason())+", status "+info.getStatus()
                +", importance "+info.getImportance()+", memory "+info.getPss()/1024+"/"+info.getRss()/1024+" MB"
                +(info.getDescription()==null?"":", "+clean(info.getDescription()))+"\n");
            if(info.getReason()!=ApplicationExitInfo.REASON_CRASH_NATIVE || Build.VERSION.SDK_INT<31) continue;
            try(InputStream trace=info.getTraceInputStream()){
                if(trace!=null) for(String line:frames(trace)) out.write("    "+line+"\n");
            }catch(IOException | RuntimeException unreadable){}
        }
    }
    static String clean(String text){
        text=text.replaceAll("/[^ )]*/","").replaceAll("[\\r\\n]+"," ");
        return text.substring(0,Math.min(160,text.length()));
    }
    /** Android's note of a native crash is binary. The names of the signal, libraries and functions in it are plain. */
    static List<String> frames(InputStream in) throws IOException {
        List<String> found=new ArrayList<>();
        StringBuilder word=new StringBuilder();
        byte[] part=new byte[8192];
        String library="";
        for(int n,read=0;(n=in.read(part))>0 && read<400_000 && found.size()<40;read+=n) for(int i=0;i<n;i++){
            char c=(char)(part[i]&255);
            if(c>=32 && c<127){if(word.length()<300) word.append(c);continue;}
            String text=word.toString();
            word.setLength(0);
            if(text.length()<4) continue;
            boolean signal=text.matches("SIG[A-Z]{2,6}|SEGV_[A-Z]+|BUS_[A-Z]+|SI_[A-Z]+"),own=text.matches(".*/[\\w.+@-]+\\.so.?") || text.matches("lib[\\w.+-]+\\.so.?");
            if(own){library=text.replaceAll(".*/","").replaceAll("(\\.so).*","$1");if(!found.contains(library) && found.size()<40) found.add(library);}
            else if(signal || text.matches("_Z\\w{6,}|[a-zA-Z_][\\w:~<>]{5,}\\([\\w:<>*&,. ]*\\)(?: const)?|(?:Abort|FORTIFY|abort|terminating|CHECK).*")) if(found.size()<40) found.add(clean(text));
        }
        return found;
    }
    /** Only the kind of crash and where: Java's file also has paths, the start command and memory. */
    static List<String> java(BufferedReader in) throws IOException {
        List<String> found=new ArrayList<>();
        int frames=0;
        boolean stack=false;
        for(String line;(line=in.readLine())!=null && found.size()<60;){
            if(line.startsWith("Native frames:") || line.startsWith("Java frames:")){stack=true;frames=0;found.add(line.replaceAll("\\(.*",""));continue;}
            if(line.isEmpty()) stack=false;
            if(stack){if(frames++<16) found.add("  "+clean(line));}
            else if(line.matches("#\\s+(?:SIG|EXCEPTION|Out of|There is|Native memory|guarantee|assert|Error|fatal|Internal|\\[|[CVJjv]\\s+\\[).*")
                || line.matches("Current thread .*") || line.startsWith("siginfo:"))
                found.add(clean(line.replaceAll("0x[0-9a-f]{6,}","<at>")));
        }
        return found;
    }
}
