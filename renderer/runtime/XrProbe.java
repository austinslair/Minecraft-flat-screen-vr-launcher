package dev.voxyquest.runtime;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/**
 * Starts the OpenXR loader once from a plain Android thread, before OpenJDK loads its own
 * libraries into this process, and records what the headset answered. Settings, Export log
 * includes the record. It holds system component names and result codes, no game text.
 */
final class XrProbe {
    private static final String[] BROKERS={
        "org.khronos.openxr.runtime_broker","org.khronos.openxr.system_runtime_broker"};
    static native String startLoader(Context context);
    private static native String openLibrary(String path);
    private static volatile Path record;

    static void run(Context context,Path root){
        record=root.resolve("openxr.log");
        StringBuilder out=new StringBuilder("Android ").append(Build.VERSION.SDK_INT).append(' ')
            .append(Build.MODEL).append(' ').append(Build.VERSION.INCREMENTAL).append('\n');
        try{android.system.Os.setenv("XR_LOADER_DEBUG","all",true);}catch(Exception ignored){}
        // Keep the runtime library open. Leaving VR unloads it otherwise, and loading
        // it again after OpenJDK has started is what failed with result -51.
        out.append(pin()).append('\n').append(startLoader(context)).append('\n');
        for(String name:new String[]{"OPENXR","OPENXR_SYSTEM"})
            out.append(name).append(" permission ").append(context.checkSelfPermission(
                "org.khronos.openxr.permission."+name)==0?"granted":"denied").append('\n');
        boolean opened=false;
        for(String broker:BROKERS) try{
            android.content.pm.ProviderInfo provider=context.getPackageManager().resolveContentProvider(broker,0);
            out.append(broker).append(": ").append(provider==null?"not visible":provider.packageName).append('\n');
            Uri uri=Uri.parse("content://"+broker+"/openxr/1/abi/"+Build.SUPPORTED_ABIS[0]+"/runtimes/active");
            try(Cursor rows=context.getContentResolver().query(uri,null,null,null,null)){
                if(rows==null){out.append("  no answer\n");continue;}
                if(rows.getCount()==0) out.append("  no runtime\n");
                while(rows.moveToNext()){
                    for(int i=0;i<rows.getColumnCount();i++)
                        out.append("  ").append(rows.getColumnName(i)).append('=').append(rows.getString(i)).append('\n');
                    int dir=rows.getColumnIndex("native_lib_dir"),file=rows.getColumnIndex("so_filename");
                    if(opened || dir<0 || file<0) continue;
                    // The loader tries the same file. Leaving it open also keeps the
                    // runtime in memory when the player leaves VR and enters it again.
                    opened=true;
                    out.append("  ").append(openLibrary(rows.getString(dir)+"/"+rows.getString(file))).append('\n');
                }
            }
        }catch(RuntimeException e){out.append("  ").append(e).append('\n');}
        write(out.toString(),false);
        capture("Loader messages at startup");
    }

    private static String pin(){
        for(String root:new String[]{"/product","/odm","/oem","/vendor","/system"}){
            File file=new File(root+"/etc/openxr/1/active_runtime.aarch64.json");
            if(!file.canRead()) continue;
            try{
                String library=new org.json.JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8))
                    .getJSONObject("runtime").getString("library_path");
                if(library.contains("/") && !library.startsWith("/")) library=new File(file.getParentFile(),library).getCanonicalPath();
                return file+" "+library+": "+openLibrary(library);
            }catch(Exception e){return file+" "+e;}
        }
        return "No runtime file";
    }

    /** The OpenXR and linker lines this process wrote to the device log. */
    static void capture(String title){
        if(record==null) return;
        java.util.ArrayDeque<String> lines=new java.util.ArrayDeque<>();
        try{
            Process log=new ProcessBuilder("logcat","-d","-v","tag","-t","3000",
                "--pid="+android.os.Process.myPid()).redirectErrorStream(true).start();
            try(BufferedReader in=new BufferedReader(new InputStreamReader(log.getInputStream(),StandardCharsets.UTF_8))){
                for(String line;(line=in.readLine())!=null;){
                    if(!line.matches("(?i)./[^:]*(openxr|linker|vrapi|xrruntime|voxystereo).*")) continue;
                    lines.add(line.substring(0,Math.min(300,line.length())));
                    if(lines.size()>80) lines.remove();
                }
            }
        }catch(IOException e){lines.add(e.toString());}
        write("\n"+title+"\n"+String.join("\n",lines)+"\n",true);
    }
    private static synchronized void write(String text,boolean append){
        try{
            Files.write(record,text.getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE,StandardOpenOption.WRITE,
                append?StandardOpenOption.APPEND:StandardOpenOption.TRUNCATE_EXISTING);
        }catch(IOException ignored){}
    }
}
