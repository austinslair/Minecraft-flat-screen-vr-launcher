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
import java.util.ArrayList;

public final class RuntimeService extends Service {
    private static native String startVM(String directory,String nativePath);
    private boolean started;
    private volatile boolean displayReady;
    private static native void enqueuePointer(int action,int x,int y);
    private static native boolean bindDisplay(android.view.Surface surface);
    private String prefix="";
    private InputStream asset(String name) throws IOException {return getAssets().open(prefix+name);}
    private Path installNative(Path root) throws IOException {
        Path dir=Files.createDirectories(root.resolve("native"));
        for(String name:getAssets().list(prefix+"native")){
            if(!name.matches("lib[a-zA-Z0-9_]+[.]so")) throw new IOException("Invalid client library");
            try(InputStream input=asset("native/"+name)){
                Files.copy(input,dir.resolve(name),StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return dir;
    }
    private final Messenger requests = new Messenger(new Handler(Looper.getMainLooper(), message -> {
        if(message.what>=10 && message.what<=12){
            if(displayReady) enqueuePointer(message.what-10,message.arg1,message.arg2);
            return true;
        }
        Messenger ui = message.replyTo;
        if (!started) {
            started = true;
            boolean demo=message.what==2;
            android.view.Surface surface=message.getData().getParcelable("output");
            new Thread(() -> check(ui,demo,surface),"runtime-check").start();
        } else {
            report(ui,1,"A check is already running.");
        }
        return true;
    }));

    @Override public IBinder onBind(Intent intent) { return requests.getBinder(); }
    @Override public void onDestroy() {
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

    private void check(Messenger ui,boolean demo,android.view.Surface surface) {
        try {
            if(demo) prefix="voxyclient/";
            Path root = demo?getDir("voxyclient",MODE_PRIVATE).toPath():getFilesDir().toPath();
            Files.deleteIfExists(root.resolve("stage"));
            if(demo){
                Files.deleteIfExists(root.resolve("client-stage"));
                Files.deleteIfExists(root.resolve("client-history"));
            }
            Files.deleteIfExists(root.resolve("hotspot.log"));
            report(ui,0,"1   Preparing Android OpenJDK");
            install(root);
            report(ui,0,"2   Verifying Minecraft 1.21.11");
            client(root);
            report(ui,0,"3   Installing verified Java libraries");
            libraries(root);
            if(demo){
                report(ui,0,"4   Preparing client assets");
                Path assets=root.resolve("assets");
                Path indices=Files.createDirectories(assets.resolve("indexes"));
                try(BufferedReader index=new BufferedReader(new InputStreamReader(asset("index.txt")))){
                    download(indices.resolve(index.readLine()+".json"),new URL(index.readLine()),index.readLine());
                }
                Path objects=Files.createDirectories(assets.resolve("objects"));
                try(BufferedReader input=new BufferedReader(new InputStreamReader(asset("objects.txt")))){
                    String line;
                    while((line=input.readLine())!=null){
                        String[] fields=line.split(" ");
                        Path object=objects.resolve(fields[0]).normalize();
                        if(!object.startsWith(objects)) throw new IOException("Invalid client asset");
                        Files.createDirectories(object.getParent());
                        download(object,new URL(fields[1]),fields[2]);
                    }
                }
                report(ui,0,"Minecraft 1.21.11   ·   Menu preview only");
            }else report(ui,0,"4   Generating 48 × 48 Overworld columns");
            String natives=null;
            if(demo){
                natives=installNative(root).toString();
                System.load(natives+"/libvoxygpu.so");
                if(surface==null || !surface.isValid() || !bindDisplay(surface)) throw new IOException("Display unavailable");
                surface.release();
                displayReady=true;
                System.load(natives+"/libvoxyhost.so");
            }else System.loadLibrary("voxyhost");
            report(ui,1,startVM(root.toString(),natives));
        } catch (Exception | LinkageError failure) {
            report(ui,1,failure.toString());
        }
    }

    private void install(Path root) throws IOException {
        try (InputStream input = asset("bootstrap.jar")) {
            Files.copy(input,root.resolve("bootstrap.jar"),StandardCopyOption.REPLACE_EXISTING);
        }
        Path home = root.resolve("jre");
        Path marker = home.resolve(".ready-21-51ad6fb6");
        if (Files.isRegularFile(marker)) return;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(asset("runtime.zip")))) {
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

    private static String digest(Path path) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count=input.read(buffer))!=-1) hash.update(buffer,0,count);
        }
        StringBuilder result = new StringBuilder();
        for (byte b: hash.digest()) result.append(String.format("%02x",b&255));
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

    private void libraries(Path root) throws Exception {
        Path dir = Files.createDirectories(root.resolve("libraries"));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        ArrayList<Future<Void>> jobs = new ArrayList<>();
        try (BufferedReader input = new BufferedReader(new InputStreamReader(asset("libraries.txt")))) {
            String line;
            while ((line=input.readLine())!=null) {
                String[] fields=line.split(" ");
                Path jar=dir.resolve(fields[0]).normalize();
                if (!jar.getParent().equals(dir)) throw new IOException("Invalid library path");
                jobs.add(pool.submit(() -> {
                    download(jar,new URL(fields[1]),fields[2]);
                    return null;
                }));
            }
            for (Future<Void> job:jobs) job.get();
        } finally {
            pool.shutdownNow();
        }
    }

    private static void download(Path jar,URL url,String expected) throws Exception {
        Path partial = jar.resolveSibling(jar.getFileName()+".part");
        if (Files.isRegularFile(jar) && expected.equals(digest(jar))) return;
        {
            java.net.URLConnection connection = url.openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            try (InputStream input = connection.getInputStream()) {
                Files.copy(input,partial,StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (!expected.equals(digest(partial))) throw new IOException("Client verification failed");
        Files.move(partial,jar,StandardCopyOption.REPLACE_EXISTING);
    }
}
