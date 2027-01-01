package dev.voxyquest.runtime;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The game files that were downloaded for each version and loader. Worlds and mods are not among them. */
final class Storage {
    private Storage(){}
    static File folder(Context c,String target){return new File(c.getDataDir(),"app_"+ClientActivity.storage(target));}
    /** Which ones are on the headset, newest Minecraft first. A start only makes an empty folder for its neighbours. */
    static List<String> targets(Context c){
        List<String> found=new ArrayList<>();
        for(String v:Home.VERSIONS) for(String loader:Mods.LOADERS) if(Mods.loads(v,loader)){
            String target=Mods.target(v,loader);
            String[] inside=folder(c,target).list();
            if(inside!=null && inside.length>0) found.add(target);
        }
        return found;
    }
    /** What deleting it gives back. Folders share some files, and one that stays elsewhere counts for nothing. */
    static long size(Context c,String target){
        return size(folder(c,target),new HashSet<>());
    }
    private static long size(File file,Set<Long> seen){
        try{
            StructStat s=Os.lstat(file.getPath());
            if((s.st_mode&0170000)==0040000){
                long all=0;
                File[] inside=file.listFiles();
                if(inside!=null) for(File one:inside) all+=size(one,seen);
                return all;
            }
            return s.st_nlink>1 || !seen.add(s.st_ino)?0:s.st_blocks*512;
        }catch(ErrnoException gone){return 0;}
    }
    static String words(long bytes){
        return bytes>=1_000_000_000L?String.format(java.util.Locale.getDefault(),"%.1f GB",bytes/1e9):Math.max(1,bytes/1_000_000)+" MB";
    }
}
