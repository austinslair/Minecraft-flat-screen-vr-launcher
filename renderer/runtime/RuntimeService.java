package dev.voxyquest.runtime;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.io.*;
import java.net.URL;
import java.nio.file.*;
import java.security.*;
import java.util.zip.*;
import java.util.concurrent.*;

public final class RuntimeService extends Service {
    private static native String startVM(String directory,String nativePath,String[] session);
    private boolean started;
    private volatile boolean displayReady,hasOpenXR;
    private static native boolean takeVrRequest();
    private static native void enqueuePointer(int action,int x,int y);
    private static native int detachPreview(int command);
    private static native boolean bindDisplay(android.view.Surface surface);
    private static volatile Messenger screen;
    private static void lockMouse(boolean locked){
        Messenger ui=screen;
        if(ui!=null) try{ui.send(Message.obtain(null,2,locked?1:0,0));}catch(RemoteException ignored){}
    }
    // Android shows the clipboard only to the app in front, so keep the last text seen.
    private static volatile String copied;
    private static android.content.Context app;
    static String clipboard(android.content.Context context){
        try{
            android.content.ClipData data=context.getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
            if(data==null || data.getItemCount()==0) return null;
            String text=String.valueOf(data.getItemAt(0).coerceToText(context));
            return text.length()>60000?text.substring(0,60000):text;
        }catch(RuntimeException unavailable){return null;}
    }
    static void remember(String text){if(text!=null) copied=text;}
    private static String clipboard(String copy){
        if(app==null) return null;
        if(copy!=null){
            copied=copy;
            app.getSystemService(android.content.ClipboardManager.class)
                .setPrimaryClip(android.content.ClipData.newPlainText("Minecraft",copy));
            return copy;
        }
        remember(clipboard(app));
        return copied;
    }
    private static String link(String address){
        Messenger ui=screen;
        if(ui==null || address==null || address.length()>8000) return null;
        boolean file=FilePick.asks(app,address);
        if(!file && !address.matches("(?i)https?://.+")) return null;
        // The launcher's window is asleep behind VR, and so is what it opens. From VR itself the headset
        // shows a new window in front, if it has a task of its own.
        android.app.Activity vr=ClientActivity.Immersive.shown;
        if(vr!=null) try{
            vr.startActivity(file?FilePick.apart(vr,address):new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            if(file) FilePick.note(address,"asked for in VR");
            return null;
        }catch(RuntimeException refused){if(file) FilePick.note(address,"VR may not open it, "+refused.getClass().getSimpleName());}
        else if(file) FilePick.note(address,"asked for in the window");
        Message message=Message.obtain(null,4);
        Bundle data=new Bundle();
        data.putString("link",address);
        message.setData(data);
        try{ui.send(message);}catch(RemoteException ignored){}
        return null;
    }
    @Override public void onCreate(){super.onCreate();app=getApplicationContext();}
    private static final String prefix="voxyclient/";
    private String profile="";
    private InputStream asset(String name) throws IOException {
        boolean shared=name.startsWith("native/") || name.startsWith("runtime");
        return getAssets().open(prefix+(shared?"":profile)+name);
    }
    // Invalidate the extracted JNI bundle whenever this launcher is updated.
    private Path installNative(Path root) throws Exception {
        Path dir=Files.createDirectories(root.resolve("native"));
        long revision=getPackageManager().getPackageInfo(getPackageName(),0).lastUpdateTime;
        Path marker=dir.resolve(".revision");
        String[] names=getAssets().list(prefix+"native");
        if(names==null || names.length==0) throw new IOException("Missing native bundle");
        boolean ready=Files.exists(marker) && Long.toString(revision).equals(new String(Files.readAllBytes(marker),"UTF-8"));
        for(String name:names){
            if(!name.matches("lib[a-zA-Z0-9_+-]+[.]so")) throw new IOException("Invalid client library");
            if(!Files.isRegularFile(dir.resolve(name))) ready=false;
        }
        if(ready) return dir;
        Files.deleteIfExists(marker);
        for(String name:names){
            try(InputStream input=asset("native/"+name)){
                Files.copy(input,dir.resolve(name),StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Files.write(marker,Long.toString(revision).getBytes("UTF-8"));
        return dir;
    }

    private static final java.util.regex.Pattern SPAWN_PROGRESS=
        java.util.regex.Pattern.compile("Preparing spawn area: (100|[0-9]{1,2})%");
    private volatile boolean monitoring;
    private void monitor(Path root,Messenger ui,long begin,long setupMs){
        monitoring=true;
        new Thread(() -> {
            String current="Starting Java",last="";
            long worldStart=0,logSize=0,firstFrame=0;
            String startup="";
            Path log=root.resolve("logs/latest.log");
            boolean menu=false,terrain=false;
            while(monitoring){
                if(takeVrRequest()) report(ui,0,"Vivecraft requested OpenXR");
                if(terrain){
                    try{Thread.sleep(200);}catch(InterruptedException stop){return;}
                    continue;
                }
                long now=SystemClock.elapsedRealtime();
                try(BufferedReader in=Files.newBufferedReader(root.resolve("client-stage"))){
                    String stage=in.readLine();
                    if(stage!=null){
                        if(stage.startsWith("GLES terrain draw") || stage.startsWith("GLES terrain passes")){
                            if(monitoring) report(ui,0,"Minecraft  ·  Terrain rendering started");
                            terrain=true;
                            continue;
                        }
                        if(firstFrame==0 && stage.startsWith("GLES presented")) firstFrame=now-begin;
                        if(!menu && Files.exists(root.resolve("client-ready"))){
                            menu=true;
                            startup="Setup "+setupMs/1000+" s   ·   First frame "+firstFrame/1000+
                                " s   ·   Menu "+(now-begin)/1000+" s";
                            android.util.Log.i("VoxySetup",startup);
                            // Now, because a world opened from the launcher starts to load at once.
                            if(monitoring) report(ui,0,startup);
                        }
                        else if(stage.startsWith("Installing ")) current=stage;
                        else if(stage.startsWith("GLES presented")) current="Loading Minecraft resources";
                        else if(stage.startsWith("GLES linked")) current="Preparing shaders";
                        else if(stage.startsWith("GLES ready")) current="Preparing graphics";
                        else if(stage.startsWith("Starting Minecraft")) current="Starting Minecraft";
                        else if(stage.startsWith("Minecraft event")) current="Preparing display";
                        else if(stage.startsWith("Minecraft texture")) current="Loading textures";
                    }
                }catch(IOException ignored){}
                // Only inspect a bounded tail of the running client's log. No
                // world name, player name or other log contents leave this thread.
                if(menu && Files.isRegularFile(log)){
                    try(RandomAccessFile input=new RandomAccessFile(log.toFile(),"r")){
                        long length=input.length();
                        if(length<logSize) logSize=0;
                        if(length>logSize){
                            input.seek(Math.max(logSize, length-16384));
                            byte[] tail=new byte[(int)(length-input.getFilePointer())];
                            input.readFully(tail);
                            for(String line:new String(tail,"UTF-8").split("\n")){
                                if(line.contains("Starting integrated minecraft server") ||
                                   line.contains("Preparing level") || line.contains("Preparing spawn") ||
                                   line.contains("Preparing start region")){
                                    if(worldStart==0) worldStart=now;
                                    java.util.regex.Matcher progress=SPAWN_PROGRESS.matcher(line);
                                    current=progress.find()?"Preparing spawn  "+progress.group(1)+"%":"Preparing world";
                                }else if(line.contains("joined the game")){
                                    if(worldStart==0) worldStart=now;
                                    current="Drawing terrain";
                                }else if(line.contains("Stopping server")) worldStart=0;
                            }
                            logSize=input.getFilePointer();
                        }
                    }catch(IOException ignored){}
                }
                String label=menu && worldStart==0?startup:
                    current+"  ·  "+((now-(worldStart==0?begin:worldStart))/1000)+" s";
                if(monitoring && !label.equals(last)) report(ui,0,label);
                last=label;
                try{Thread.sleep(menu?1000:250);}catch(InterruptedException stop){return;}
            }
        },"client-progress").start();
    }

    private final Messenger requests = new Messenger(new Handler(Looper.getMainLooper(), message -> {
        if(message.what>=10 && message.what<=15){
            if(displayReady) enqueuePointer(message.what-10,message.arg1,message.arg2);
            return true;
        }
        if(message.what>=30 && message.what<=36){
            if(displayReady) enqueuePointer(message.what-24,message.arg1,message.arg2);
            return true;
        }
        if(message.what==17){
            if(!displayReady || !hasOpenXR){
                report(message.replyTo,0,displayReady?"OpenXR unavailable in this build":"Could not switch to VR");
                return true;
            }
            Messenger reply=message.replyTo;
            remember(message.getData().getString("clipboard"));
            detachPreview(1);
            Handler handler=new Handler(Looper.getMainLooper());
            handler.post(new Runnable(){
                int attempts;
                public void run(){
                    int state=detachPreview(0);
                    if(state==2) report(reply,0,"Ready for OpenXR");
                    else if(state<0 || ++attempts>=200){
                        detachPreview(-1);
                        report(reply,0,"Could not switch to VR");
                    }else handler.postDelayed(this,25);
                }
            });
            return true;
        }
        if(message.what==18){
            if(displayReady) bindDisplay(null);
            return true;
        }
        if(message.what==16){
            android.view.Surface replacement=message.getData().getParcelable("output");
            if(replacement!=null){
                try{if(displayReady && replacement.isValid()) bindDisplay(replacement);}
                finally{replacement.release();}
            }
            return true;
        }
        Messenger ui = message.replyTo;
        if (!started) {
            if(message.what!=2){report(ui,1,"Unknown launch request");return true;}
            started = true;
            screen=ui;
            String version=message.getData().getString("voxyVersion");
            try{android.system.Os.setenv("VOXY_WINDOW",message.getData().getBoolean("window")?"1":"0",true);}
            catch(android.system.ErrnoException usual){}
            if(version!=null && !version.equals(Home.BASE) && Home.kind(Mods.minecraft(version))>=0) profile=version+"/";
            android.view.Surface surface=message.getData().getParcelable("output");
            String[] session=message.getData().getStringArray("instanceSession");
            new Thread(() -> check(ui,surface,session),"runtime-check").start();
        } else {
            report(ui,1,"A check is already running.");
        }
        return true;
    }));

    @Override public IBinder onBind(Intent intent) { return requests.getBinder(); }
    @Override public void onDestroy() {
        monitoring=false;
        super.onDestroy();
        // HotSpot does not support a second creation in this private process.
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    private static void report(Messenger ui,int code,String step) {
        Message event = Message.obtain();
        event.what = code;
        event.getData().putString("step",step);
        try { ui.send(event); } catch (RemoteException ignored) {}
    }

    /**
     * Consoles search for worlds with a message to everyone on the network. Android's Wi-Fi drops those
     * unless an app asks for them. It costs battery, so only games with Geyser do. This process lives
     * as long as its game, and Android takes the lock back with it.
     */
    private android.net.wifi.WifiManager.MulticastLock hearing;
    private void hear(Path mods){
        java.io.File[] jars=mods.toFile().listFiles((folder,name)->name.endsWith(".jar"));
        if(jars==null) return;
        for(java.io.File jar:jars) try(ZipFile zip=new ZipFile(jar)){
            if(zip.getEntry("org/geysermc/geyser/GeyserImpl.class")==null && zip.getEntry("voxybridge/Bridge.class")==null) continue;
            hearing=getApplicationContext().getSystemService(android.net.wifi.WifiManager.class).createMulticastLock("VoxyQuest Bedrock");
            hearing.acquire();
            android.util.Log.i("VoxySetup","Listening for Bedrock players on this network");
            return;
        }catch(IOException broken){ // The mod loader tells about it.
        }catch(RuntimeException refused){
            android.util.Log.w("VoxySetup","Bedrock players on this network cannot find the world",refused);
            return;
        }
    }

    private void check(Messenger ui,android.view.Surface surface,String[] session) {
        try {
            String folder=profile.isEmpty()?"voxyclient":"voxyclient-"+profile.substring(0,profile.length()-1);
            Path root = getDir(folder,MODE_PRIVATE).toPath();
            Files.deleteIfExists(root.resolve("stage"));
            Files.deleteIfExists(root.resolve("client-stage"));
            Files.deleteIfExists(root.resolve("client-history"));
            Files.deleteIfExists(root.resolve("client-ready"));
            Files.deleteIfExists(root.resolve("client-timing"));
            // Kept for the next export. See ExitReport.
            if (Files.exists(root.resolve("hotspot.log"))) Files.move(root.resolve("hotspot.log"), root.resolve("hotspot-last.log"), StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(root.resolve("sound.log"));
            if (Files.exists(root.resolve("native-crash.log"))) Files.move(root.resolve("native-crash.log"), root.resolve("native-crash-last.log"), StandardCopyOption.REPLACE_EXISTING);
            long begin=SystemClock.elapsedRealtime();
            // Each folder is complete by itself. What another loader has for the same Minecraft needs no second download.
            if(profile.contains("-")) beside=new Path[]{root,getDir("voxyclient-"+Mods.minecraft(profile),MODE_PRIVATE).toPath(),
                getDir("voxyclient-"+Mods.minecraft(profile)+(profile.contains("neoforge")?"-forge":"-neoforge"),MODE_PRIVATE).toPath()};
            prepare(root,ui);
            long ready=SystemClock.elapsedRealtime()-begin;
            android.util.Log.i("VoxySetup","Verified files and Java ready in "+ready+" ms");
            report(ui,0,"Starting Java");
            String natives=installNative(root).toString();
            // Packaged as a normal native library. libvoxygpu.so links to it by name.
            try{System.loadLibrary("openxr_loader");hasOpenXR=true;}
            catch(UnsatisfiedLinkError emulator){hasOpenXR=false;}
            System.load(natives+"/libvoxygpu.so");
            if(hasOpenXR) XrProbe.run(getApplicationContext(),root);
            if(surface==null || !surface.isValid() || !bindDisplay(surface)) throw new IOException("Display unavailable");
            surface.release();
            displayReady=true;
            System.load(natives+"/libvoxyhost.so");
            monitor(root,ui,begin,ready);
            Path game=session==null?root.resolve("demo"):java.nio.file.Paths.get(session[0]);
            new Thread(()->hear(game.resolve("mods")),"bedrock-search").start();
            String outcome=startVM(root.toString(),natives,session);
            monitoring=false;
            report(ui,1,outcome);
        } catch (Exception | LinkageError failure) {
            monitoring=false;
            report(ui,1,failure.toString());
        }
    }

    /**
     * A mod may not work with the newer Java. When the game has not reached its menu three times in a
     * row, it gets the older one, until the app is updated. The menu deletes the trial, see QuestLoop.
     */
    private boolean modern(Path root) throws IOException {
        Path trial=root.resolve("java-trial"),older=root.resolve("java-older");
        long revision=0;
        try{revision=getPackageManager().getPackageInfo(getPackageName(),0).lastUpdateTime;}
        catch(android.content.pm.PackageManager.NameNotFoundException never){}
        if(read(older)==revision) return false;
        long starts=Math.max(0,read(trial));
        Files.deleteIfExists(trial);
        if(starts>=3){
            Files.write(older,Long.toString(revision).getBytes("UTF-8"));
            return false;
        }
        Files.write(trial,Long.toString(starts+1).getBytes("UTF-8"));
        return true;
    }
    private static long read(Path file){
        try{return Long.parseLong(new String(Files.readAllBytes(file),"UTF-8").trim());}
        catch(IOException | NumberFormatException none){return -1;}
    }
    private static void clear(java.io.File file) throws IOException {
        if(!Files.exists(file.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        if(!Files.isSymbolicLink(file.toPath())){
            java.io.File[] inside=file.listFiles();
            if(inside!=null) for(java.io.File one:inside) clear(one);
        }
        Files.delete(file.toPath());
    }
    private void install(Path root) throws IOException {
        try (InputStream input = asset("bootstrap.jar")) {
            Files.copy(input,root.resolve("bootstrap.jar"),StandardCopyOption.REPLACE_EXISTING);
        }
        Path home = root.resolve("jre");
        // Minecraft 26 needs Java 25. With Forge and NeoForge it cleans up its memory with less work.
        // Fabric's older versions do not start with it. NeoForge 1.20.1 and Forge before that cannot read its classes.
        boolean newer = profile.startsWith("26.") || profile.contains("forge") && !profile.startsWith("1.20.1-neoforge") && !profile.startsWith("1.18.") && !profile.startsWith("1.19.") && modern(root);
        Path marker = home.resolve(newer?".ready-25-8b4ce446":".ready-21-51ad6fb6");
        if (Files.isRegularFile(marker)) return;
        clear(home.toFile()); // Never a mix of two.
        try (ZipInputStream zip = new ZipInputStream(newer?new org.tukaani.xz.XZInputStream(asset("runtime25.xz")):
                new BufferedInputStream(asset("runtime.zip")))) {
            ZipEntry file;
            while ((file=zip.getNextEntry())!=null) {
                Path output = home.resolve(file.getName()).normalize();
                if (!output.startsWith(home)) throw new IOException("Bad runtime path");
                Files.createDirectories(output.getParent());
                Files.copy(zip,output,StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (!Files.isRegularFile(home.resolve("lib/server/libjvm.so")) ||
            !Files.isRegularFile(home.resolve("lib/modules"))) throw new IOException("Incomplete runtime");
        Files.createFile(marker);
    }

    // One scratch array per short-lived setup worker, not one per file.
    private static final ThreadLocal<byte[]> verifyBuffer=ThreadLocal.withInitial(() -> new byte[65536]);
    private static String digest(Path path) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = verifyBuffer.get();
            int count;
            while ((count=input.read(buffer))!=-1) hash.update(buffer,0,count);
        }
        return hex(hash);
    }
    private static String hex(MessageDigest hash){
        StringBuilder result = new StringBuilder(64);
        for(byte b:hash.digest()){
            result.append(Character.forDigit((b>>>4)&15,16));
            result.append(Character.forDigit(b&15,16));
        }
        return result.toString();
    }

    private void client(Path root) throws Exception {
        URL url;
        String expected;
        try (BufferedReader input = new BufferedReader(new InputStreamReader(asset("client.txt")))) {
            url = new URL(input.readLine());
            expected = input.readLine();
        }
        download(root.resolve("client.jar"),url,expected);
    }

    // Share four workers across both manifests. Extraction uses the existing
    // setup thread and never writes into any of the downloaded file paths.
    private void prepare(Path root,Messenger ui) throws Exception {
        report(ui,0,"Preparing Java and verifying Minecraft");
        ExecutorService workers=Executors.newFixedThreadPool(4);
        CompletionService<Void> completed=new ExecutorCompletionService<>(workers);
        try {
            completed.submit(() -> { client(root); return null; });
            int total=1;
            completed.submit(() -> {
                Path indices=Files.createDirectories(root.resolve("assets/indexes"));
                try(BufferedReader index=new BufferedReader(new InputStreamReader(asset("index.txt")))){
                    Path file=indices.resolve(index.readLine()+".json");
                    download(file,new URL(index.readLine()),index.readLine());
                    soundRoot=root.resolve("assets/objects");
                    soundIndex=file;
                }
                return null;
            });
            total++;
            total+=queue(completed,root.resolve("libraries"),"libraries.txt");
            total+=queue(completed,root.resolve("assets/objects"),"objects.txt");
            total+=queue(completed,root,"fabric.txt");
            try(InputStream mod=asset("voxyxr.jar")){
                Files.copy(mod,root.resolve("voxyxr.jar"),StandardCopyOption.REPLACE_EXISTING);
            }
            Files.deleteIfExists(root.resolve("jvm.txt"));
            if(profile.contains("forge")) try(InputStream options=asset("jvm.txt")){Files.copy(options,root.resolve("jvm.txt"));}
            install(root);
            long lastUpdate=0;
            for(int count=0;count<total;){
                Future<Void> done=completed.poll(500,TimeUnit.MILLISECONDS);
                if(done!=null){
                    done.get();
                    count++;
                }
                long now=SystemClock.elapsedRealtime();
                if(count<total && now-lastUpdate>=500){
                    report(ui,0,"Verified "+count+" of "+total+" Minecraft files");
                    lastUpdate=now;
                }
            }
        } finally { workers.shutdownNow(); }
    }

    private int queue(CompletionService<Void> jobs,Path dir,String manifest) throws Exception {
        Files.createDirectories(dir);
        java.util.HashSet<Path> seen=new java.util.HashSet<>();
        try(BufferedReader input=new BufferedReader(new InputStreamReader(asset(manifest)))){
            String line;
            while((line=input.readLine())!=null){
                String[] fields=line.split(" ");
                Path path=dir.resolve(fields[0]).normalize();
                if(!path.startsWith(dir) || path.equals(dir) || !seen.add(path))
                    throw new IOException("Invalid or duplicate resource path");
                jobs.submit(() -> {
                    if(!path.getParent().equals(dir) && !Files.isDirectory(path.getParent())) Files.createDirectories(path.getParent());
                    download(path,new URL(fields[1]),fields[2]);
                    return null;
                });
            }
        }
        return seen.size();
    }

    private static Path soundRoot,soundIndex;
    private static volatile java.util.Map<String,Integer> soundSizes;
    private static final Object[] soundLocks=new Object[16];
    static { for(int i=0;i<soundLocks.length;i++) soundLocks[i]=new Object(); }
    private static synchronized void indexSounds() throws Exception {
        if(soundSizes!=null) return;
        java.util.HashMap<String,Integer> sizes=new java.util.HashMap<String,Integer>();
        org.json.JSONObject objects=new org.json.JSONObject(new String(Files.readAllBytes(soundIndex),"UTF-8")).getJSONObject("objects");
        for(java.util.Iterator<String> keys=objects.keys();keys.hasNext();){
            String key=keys.next();
            if(key.startsWith("minecraft/sounds/") && key.endsWith(".ogg")){
                org.json.JSONObject info=objects.getJSONObject(key);
                sizes.put(info.getString("hash"),info.getInt("size"));
            }
        }
        soundSizes=sizes;
    }
    // Called only on a cache miss. Use Android's HTTPS trust store and the
    // content address and length from the SHA-256-verified Mojang index.
    private static boolean fetchSound(String hash){
        String wrong=loadSound(hash);
        synchronized(soundLocks){
            if(wrong==null) soundsHere++;else{soundsMissing++;soundWrong=wrong;}
            int count=soundsHere+soundsMissing;
            if(count<=20 || count%50==0 || wrong!=null && soundsMissing<=20)
                try{Files.write(soundRoot.getParent().resolveSibling("sound.log"),("Loaded "+soundsHere+", failed "+soundsMissing+(soundWrong==null?"":", last with "+soundWrong)+"\n").getBytes("UTF-8"));}
                catch(IOException | RuntimeException unwritable){}
        }
        return wrong==null;
    }
    private static int soundsHere,soundsMissing;
    private static String soundWrong;
    /** Returns what went wrong, or null. */
    private static String loadSound(String hash){
        try{
            if(!hash.matches("[0-9a-f]{40}")) return "a wrong name";
            if(soundSizes==null) indexSounds();
            Integer size=soundSizes.get(hash);
            if(size==null || size<1) return "a file that is not in the index";
            String key=hash.substring(0,2)+"/"+hash;
            Path file=soundRoot.resolve(key);
            synchronized(soundLocks[Character.digit(hash.charAt(0),16)]){
                if(Files.isRegularFile(file) && Files.size(file)==size) return null;
                Files.createDirectories(file.getParent());
                Path tmp=file.resolveSibling(hash+".part");
                try{
                    java.net.URLConnection connection=new URL("https://resources.download.minecraft.net/"+key).openConnection();
                    connection.setConnectTimeout(5000);
                    connection.setReadTimeout(12000);
                    MessageDigest digest=MessageDigest.getInstance("SHA-1");
                    try(InputStream in=connection.getInputStream();OutputStream out=Files.newOutputStream(tmp)){
                        byte[] data=new byte[32768];
                        int n,remaining=size;
                        while((n=in.read(data))!=-1){
                            if(n>remaining) throw new IOException("Oversized audio");
                            digest.update(data,0,n);
                            out.write(data,0,n);
                            remaining-=n;
                        }
                        if(remaining!=0 || !hash.equals(hex(digest))) throw new IOException("Invalid audio");
                    }
                    Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    return null;
                }finally{Files.deleteIfExists(tmp);}
            }
        }catch(Exception e){
            android.util.Log.w("VoxyAudio","Sound download failed: "+e.getClass().getSimpleName());
            return e.getClass().getSimpleName();
        }
    }

    private static void fetch(Path partial,URL url,String expected) throws Exception {
        java.net.URLConnection connection = url.openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        try (InputStream input = new DigestInputStream(connection.getInputStream(),hash)) {
            Files.copy(input,partial,StandardCopyOption.REPLACE_EXISTING);
        }
        if(!expected.equals(hex(hash))) throw new IOException("Client verification failed");
    }
    private static Path[] beside={};
    private static void download(Path jar,URL url,String expected) throws Exception {
        Path partial = jar.resolveSibling(jar.getFileName()+".part");
        if (Files.isRegularFile(jar) && expected.equals(digest(jar))) return;
        for(int i=1;i<beside.length;i++){
            Path other=beside[i].resolve(beside[0].relativize(jar));
            if(!Files.isRegularFile(other) || !expected.equals(digest(other))) continue;
            Files.deleteIfExists(jar);
            try{Files.createLink(jar,other);}catch(IOException | UnsupportedOperationException single){Files.copy(other,jar);}
            return;
        }
        // First launch fetches hundreds of files. One dropped connection must not
        // discard the whole setup.
        for(int attempt=1;;attempt++){
            try{fetch(partial,url,expected);break;}
            catch(IOException failure){
                Files.deleteIfExists(partial);
                if(attempt==4 || Thread.currentThread().isInterrupted()) throw failure;
                Thread.sleep(500L<<attempt);
            }
        }
        Files.move(partial,jar,StandardCopyOption.REPLACE_EXISTING);
    }
}
