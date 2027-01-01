package dev.voxyquest.runtime;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.zip.*;
import org.json.*;

/** Worlds, instances and modpacks from files. Every call blocks, so use a worker. */
final class Packs {
    static final class Pack {
        String name,version,loader="fabric";
        List<String> off=new ArrayList<>();
    }
    /** A plain game folder that does not say which Minecraft it is for. */
    static final class Unversioned extends IOException {
        Unversioned(){super("Pick the Minecraft version of this instance");}
    }
    private static final String[] UIDS={"net.fabricmc.fabric-loader","net.minecraftforge","net.neoforged"}; // As in Mods.LOADERS.
    /** The builds of the loaders that this launcher brings, as in renderer/client/forge/install.py. */
    private static String build(String target){
        switch(target){
            case "1.18.2-forge": return "40.3.12";
            case "1.19.2-forge": return "43.5.2";
            case "1.19.4-forge": return "45.4.5";
            case "1.20.1-forge": return "47.4.32";
            case "1.20.1-neoforge": return "47.1.106";
            case "1.20.4-forge": return "49.2.13";
            case "1.20.4-neoforge": return "20.4.253";
            case "1.20.6-forge": return "50.2.17";
            case "1.20.6-neoforge": return "20.6.144";
            case "1.21.1-forge": return "52.1.24";
            case "1.21.1-neoforge": return "21.1.269";
            case "1.21.3-forge": return "53.1.16";
            case "1.21.3-neoforge": return "21.3.100";
            case "1.21.4-forge": return "54.1.22";
            case "1.21.4-neoforge": return "21.4.161";
            case "1.21.5-forge": return "55.1.18";
            case "1.21.5-neoforge": return "21.5.101";
            default: return "0.20.1";
        }
    }
    private Packs(){}

    // ---- Files
    static String name(ContentResolver from,Uri uri){
        try(Cursor c=from.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null && c.moveToFirst() && c.getString(0)!=null) return c.getString(0);
        }catch(RuntimeException unnamed){}
        return "Imported";
    }
    static void copy(ContentResolver from,Uri uri,File to) throws IOException {
        try(InputStream in=from.openInputStream(uri)){
            if(in==null) throw new IOException("Could not read this file");
            Files.copy(in,to.toPath(),StandardCopyOption.REPLACE_EXISTING);
        }
    }
    static void delete(File folder){
        if(!folder.exists()) return;
        try{
            Files.walkFileTree(folder.toPath(),new SimpleFileVisitor<Path>(){
                @Override public FileVisitResult visitFile(Path f,BasicFileAttributes a) throws IOException {Files.delete(f);return FileVisitResult.CONTINUE;}
                @Override public FileVisitResult postVisitDirectory(Path d,IOException e) throws IOException {Files.delete(d);return FileVisitResult.CONTINUE;}
            });
        }catch(IOException leftover){}
    }
    static long size(File folder) throws IOException {
        long[] total={0};
        Files.walkFileTree(folder.toPath(),new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult visitFile(Path f,BasicFileAttributes a){total[0]+=a.size();return FileVisitResult.CONTINUE;}
        });
        return total[0];
    }
    /** Copy a whole game folder, except what the launcher or the game makes again. */
    static void copy(File from,File to,Consumer<String> progress) throws IOException {
        long all=Math.max(1,size(from)),done[]={0,-1};
        if(all+200_000_000L>from.getUsableSpace()) throw new IOException("Not enough free space");
        Path root=from.toPath();
        Files.createDirectories(to.toPath());
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult preVisitDirectory(Path d,BasicFileAttributes a) throws IOException {
                if(!d.equals(root) && !wanted(root.relativize(d).toString())) return FileVisitResult.SKIP_SUBTREE;
                Files.createDirectories(to.toPath().resolve(root.relativize(d)));
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path f,BasicFileAttributes a) throws IOException {
                if(Thread.currentThread().isInterrupted()) throw new IOException("Stopped");
                if(a.isRegularFile() && !f.endsWith("session.lock")) Files.copy(f,to.toPath().resolve(root.relativize(f)),StandardCopyOption.REPLACE_EXISTING);
                step(all,done,a.size(),progress);
                return FileVisitResult.CONTINUE;
            }
        });
    }
    private static void step(long all,long[] done,long more,Consumer<String> progress){
        done[0]+=more;
        long part=Math.min(100,done[0]*100/all);
        if(part!=done[1]){done[1]=part;progress.accept(part+"%");}
    }
    /** Put a folder into a zip, under the given name. */
    private static void zip(ZipOutputStream out,File from,String under,boolean game,Consumer<String> progress) throws IOException {
        long all=Math.max(1,size(from)),done[]={0,-1};
        Path root=from.toPath();
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            @Override public FileVisitResult preVisitDirectory(Path d,BasicFileAttributes a){
                return game && !d.equals(root) && !wanted(root.relativize(d).toString())?FileVisitResult.SKIP_SUBTREE:FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path f,BasicFileAttributes a) throws IOException {
                if(Thread.currentThread().isInterrupted()) throw new IOException("Stopped");
                String name=root.relativize(f).toString();
                if(a.isRegularFile() && !f.endsWith("session.lock") && !(game && name.startsWith("voxyquest-"))){
                    out.putNextEntry(new ZipEntry(under+name));
                    Files.copy(f,out);
                    out.closeEntry();
                }
                step(all,done,a.size(),progress);
                return FileVisitResult.CONTINUE;
            }
        });
    }
    static void saveWorld(File world,OutputStream to,Consumer<String> progress) throws IOException {
        try(ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(to,65536))){
            out.setLevel(1);
            zip(out,world,world.getName()+"/",false,progress);
        }
    }
    /** The layout Prism and MultiMC use, so it opens there and here. */
    static void saveInstance(File game,String name,String version,OutputStream to,Consumer<String> progress) throws Exception {
        JSONArray parts=new JSONArray();
        parts.put(new JSONObject().put("uid","net.minecraft").put("version",Mods.minecraft(version)).put("important",true));
        parts.put(new JSONObject().put("uid",UIDS[Arrays.asList(Mods.LOADERS).indexOf(Mods.loader(version))]).put("version",build(version)));
        try(ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(to,65536))){
            out.setLevel(1);
            out.putNextEntry(new ZipEntry("mmc-pack.json"));
            out.write(new JSONObject().put("components",parts).put("formatVersion",1).toString(2).getBytes("UTF-8"));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("instance.cfg"));
            out.write(("InstanceType=OneSix\nname="+name.replaceAll("[\r\n]"," ")+"\n").getBytes("UTF-8"));
            out.closeEntry();
            zip(out,game,".minecraft/",true,progress);
        }
    }
    /** Where a name from an archive goes. It can never leave the folder. */
    static File inside(File folder,String name) throws IOException {
        Path root=folder.toPath().toAbsolutePath().normalize();
        Path to;
        try{to=root.resolve(name.replace('\\','/')).normalize();}
        catch(InvalidPathException bad){throw new IOException("Unexpected file name");}
        if(!to.startsWith(root) || to.equals(root) || name.startsWith("/")) throw new IOException("Unexpected file name");
        return to.toFile();
    }
    private static String path(ZipEntry e){return e.getName().replace('\\','/');}
    private static List<ZipEntry> entries(ZipFile zip){
        List<ZipEntry> all=new ArrayList<>(Collections.list(zip.entries()));
        all.removeIf(e->path(e).startsWith("__MACOSX/"));
        return all;
    }
    private static void extract(ZipFile zip,String prefix,File target,Predicate<String> want) throws IOException {
        List<ZipEntry> chosen=new ArrayList<>();
        long need=0;
        for(ZipEntry e:entries(zip)){
            String p=path(e);
            if(!p.startsWith(prefix) || p.endsWith("/") || p.length()==prefix.length() || !want.test(p.substring(prefix.length()))) continue;
            chosen.add(e);need+=Math.max(0,e.getSize());
        }
        if(!target.isDirectory() && !target.mkdirs()) throw new IOException("Could not create the folder");
        if(need+200_000_000L>target.getUsableSpace()) throw new IOException("Not enough free space");
        for(ZipEntry e:chosen){
            if(Thread.currentThread().isInterrupted()) throw new IOException("Stopped");
            File to=inside(target,path(e).substring(prefix.length()));
            Files.createDirectories(to.getParentFile().toPath());
            try(InputStream in=zip.getInputStream(e)){Files.copy(in,to.toPath(),StandardCopyOption.REPLACE_EXISTING);}
        }
    }
    private static String text(ZipFile zip,String name) throws IOException {
        ZipEntry e=null;
        for(ZipEntry x:entries(zip)) if(path(x).equals(name)) e=x;
        if(e==null) return null;
        try(InputStream in=zip.getInputStream(e)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[16384];int n;
            while((n=in.read(buffer))!=-1){
                if(out.size()>20_000_000) throw new IOException("The pack's list is too large");
                out.write(buffer,0,n);
            }
            return out.toString("UTF-8");
        }
    }
    /** The shortest folder that holds the named file, "" for the top, or null. */
    private static String holder(ZipFile zip,String file){
        String best=null;
        for(ZipEntry e:entries(zip)){
            String p=path(e);
            if(!p.equals(file) && !p.endsWith("/"+file)) continue;
            String dir=p.substring(0,p.length()-file.length());
            if(best==null || dir.length()<best.length()) best=dir;
        }
        return best;
    }
    static String clean(String name){
        String safe=name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]"," ").replaceAll("\\s+"," ").trim().replaceAll("^\\.+|\\.+$","");
        if(safe.length()>60) safe=safe.substring(0,60).trim();
        return safe.isEmpty()?"Imported":safe;
    }
    private static String stem(String file){return file.replaceAll("(?i)\\.(zip|mrpack)$","");}

    // ---- Worlds
    private static File free(File saves,String name){
        File to=new File(saves,name);
        for(int i=2;to.exists();i++) to=new File(saves,name+" ("+i+")");
        return to;
    }
    private static final String BEDROCK="This is a Bedrock world. VoxyQuest runs Java Edition worlds";
    /** Unpack every world in a zip into the saves folder. Returns their names. */
    static List<String> worlds(File archive,String title,File saves) throws IOException {
        List<String> added=new ArrayList<>();
        try(ZipFile zip=new ZipFile(archive)){
            Set<String> names=new HashSet<>();
            for(ZipEntry e:entries(zip)) names.add(path(e));
            Set<String> found=new TreeSet<>();
            for(String p:names) if(p.equals("level.dat") || p.endsWith("/level.dat")) found.add(p.substring(0,p.length()-9));
            // A backup folder inside a world is part of that world.
            for(String dir:new ArrayList<>(found)) found.removeIf(other->!other.equals(dir) && other.startsWith(dir));
            if(found.isEmpty()) throw new IOException("No world in this file. It needs a level.dat");
            for(String dir:found){
                if(names.contains(dir+"levelname.txt") || names.contains(dir+"db/CURRENT")) throw new IOException(BEDROCK);
                String[] parts=dir.split("/");
                String name=clean(dir.isEmpty()?stem(title):parts[parts.length-1]);
                if(!saves.isDirectory() && !saves.mkdirs()) throw new IOException("Could not create the saves folder");
                File part=new File(saves,".import");
                delete(part);
                try{
                    extract(zip,dir,part,p->!p.equals("session.lock"));
                    File to=free(saves,name);
                    if(!part.renameTo(to)) throw new IOException("Could not save the world");
                    added.add(to.getName());
                }finally{delete(part);}
            }
        }catch(ZipException damaged){throw new IOException("This is not a zip file, or it is damaged");}
        return added;
    }
    private static void tree(ContentResolver from,Uri root,String id,File to,int depth) throws IOException {
        if(depth>12) return;
        Files.createDirectories(to.toPath());
        List<String[]> children=new ArrayList<>();
        try(Cursor c=from.query(DocumentsContract.buildChildDocumentsUriUsingTree(root,id),new String[]{
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
            while(c!=null && c.moveToNext()) children.add(new String[]{c.getString(0),c.getString(1),c.getString(2)});
        }catch(RuntimeException unreadable){throw new IOException("Could not read this folder");}
        // Do not copy a whole Downloads folder that has no world in it.
        if(depth==0 && children.stream().noneMatch(x->"level.dat".equals(x[1]))) throw new IOException("No world here. Pick the folder with level.dat in it");
        for(String[] x:children){
            if(Thread.currentThread().isInterrupted()) throw new IOException("Stopped");
            if(x[1]==null || x[1].equals("session.lock")) continue;
            File next=inside(to,x[1]);
            if(DocumentsContract.Document.MIME_TYPE_DIR.equals(x[2])) tree(from,root,x[0],next,depth+1);
            else copy(from,DocumentsContract.buildDocumentUriUsingTree(root,x[0]),next);
        }
    }
    static List<String> folder(ContentResolver from,Uri root,File saves) throws IOException {
        String id=DocumentsContract.getTreeDocumentId(root);
        String name=clean(name(from,DocumentsContract.buildDocumentUriUsingTree(root,id)));
        if(!saves.isDirectory() && !saves.mkdirs()) throw new IOException("Could not create the saves folder");
        File part=new File(saves,".import");
        delete(part);
        try{
            tree(from,root,id,part,0);
            if(new File(part,"levelname.txt").isFile()) throw new IOException(BEDROCK);
            File to=free(saves,name);
            if(!part.renameTo(to)) throw new IOException("Could not save the world");
            return Collections.singletonList(to.getName());
        }finally{delete(part);}
    }

    // ---- Instances
    // Files the launcher has its own copy of, and files nobody needs again.
    private static final Set<String> SKIP=new HashSet<>(Arrays.asList("assets","libraries","versions","logs","crash-reports",".fabric","natives","webcache2","bin","runtime"));
    private static boolean wanted(String path){return !SKIP.contains(path.split("/",2)[0]);}
    private static void supported(String version) throws IOException {
        if(Home.kind(version)<0) throw new IOException("It needs Minecraft "+version+", which VoxyQuest doesn't have");
    }
    private static String foreign(String version){
        return "This is not for "+(Mods.loads(version,"forge")?"Fabric, Forge or NeoForge":"Fabric. VoxyQuest has Forge for Minecraft 1.18.2 to 1.21.5");
    }
    /** Unpack a .mrpack, a Prism or MultiMC export or a zipped game folder into an empty folder. */
    static Pack open(File archive,String title,File target,String version,Consumer<String> progress) throws Exception {
        Pack pack=new Pack();
        pack.name=stem(title);
        try(ZipFile zip=new ZipFile(archive)){
            String index=text(zip,"modrinth.index.json"),prism=holder(zip,"mmc-pack.json");
            if(index!=null) modrinth(zip,new JSONObject(index),pack,target,progress);
            else if(prism!=null) prism(zip,prism,pack,target);
            else{
                String curse=text(zip,"manifest.json");
                if(curse!=null && curse.contains("minecraftModpack"))
                    throw new IOException("CurseForge packs only list their mods, and CurseForge does not let other launchers fetch them freely. Use the pack's .mrpack from Modrinth or a Prism export");
                plain(zip,pack,target,version);
            }
        }catch(ZipException damaged){throw new IOException("This is not a zip file, or it is damaged");}
        progress.accept("Checking mods");
        if(pack.loader==null) pack.loader=Mods.guess(new File(target,"mods"),pack.version);
        Mods.mark(target,pack.loader);
        pack.off=Mods.settle(new File(target,"mods"),Mods.target(pack.version,pack.loader));
        return pack;
    }
    private static void modrinth(ZipFile zip,JSONObject index,Pack pack,File target,Consumer<String> progress) throws Exception {
        JSONObject needs=index.getJSONObject("dependencies");
        pack.version=needs.getString("minecraft");
        pack.name=index.optString("name",pack.name);
        supported(pack.version);
        String[] names={"fabric-loader","forge","neoforge"};
        String fit=null;
        for(int i=0;i<names.length;i++) if(fit==null && needs.has(names[i]) && Mods.loads(pack.version,Mods.LOADERS[i])) fit=Mods.LOADERS[i];
        if(fit==null && needs.length()>1) throw new IOException(foreign(pack.version));
        if(fit!=null) pack.loader=fit;
        List<Callable<Void>> jobs=new ArrayList<>();
        JSONArray files=index.getJSONArray("files");
        final int[] done={0};
        Files.createDirectories(target.toPath());
        for(int i=0;i<files.length();i++){
            JSONObject f=files.getJSONObject(i);
            JSONObject env=f.optJSONObject("env");
            if(env!=null && "unsupported".equals(env.optString("client"))) continue;
            File to=inside(target,f.getString("path"));
            JSONArray from=f.getJSONArray("downloads");
            String hash=f.getJSONObject("hashes").getString("sha512");
            Files.createDirectories(to.getParentFile().toPath());
            jobs.add(()->{
                for(int attempt=0;;attempt++){
                    try{Mods.fetch(from.getString(attempt%from.length()),to,hash);break;}
                    catch(IOException e){
                        if(attempt>=Math.max(2,from.length()) || Thread.currentThread().isInterrupted()) throw new IOException(to.getName()+": "+e.getMessage());
                        Thread.sleep(700L<<attempt);
                    }
                }
                synchronized(done){progress.accept("Downloading "+(++done[0])+" of "+jobs.size());}
                return null;
            });
        }
        progress.accept("Downloading "+jobs.size()+" files");
        ExecutorService pool=Executors.newFixedThreadPool(4);
        try{
            CompletionService<Void> all=new ExecutorCompletionService<>(pool);
            for(Callable<Void> job:jobs) all.submit(job);
            for(int i=0;i<jobs.size();i++) try{all.take().get();}
                catch(ExecutionException e){throw e.getCause() instanceof Exception?(Exception)e.getCause():e;}
        }finally{pool.shutdownNow();}
        progress.accept("Unpacking");
        extract(zip,"overrides/",target,Packs::wanted);
        extract(zip,"client-overrides/",target,Packs::wanted);
    }
    private static void prism(ZipFile zip,String at,Pack pack,File target) throws Exception {
        JSONArray parts=new JSONObject(text(zip,at+"mmc-pack.json")).getJSONArray("components");
        Set<String> named=new HashSet<>();
        for(int i=0;i<parts.length();i++){
            String uid=parts.getJSONObject(i).optString("uid");
            if(uid.equals("net.minecraft")) pack.version=parts.getJSONObject(i).getString("version");
            if(uid.equals("org.quiltmc.quilt-loader") || Arrays.asList(UIDS).contains(uid)) named.add(uid);
        }
        if(pack.version==null) throw new IOException("This export names no Minecraft version");
        supported(pack.version);
        String fit=null;
        for(int i=0;i<UIDS.length;i++) if(fit==null && named.contains(UIDS[i]) && Mods.loads(pack.version,Mods.LOADERS[i])) fit=Mods.LOADERS[i];
        if(fit==null && !named.isEmpty()) throw new IOException(foreign(pack.version));
        if(fit!=null) pack.loader=fit;
        String about=text(zip,at+"instance.cfg");
        if(about!=null) for(String line:about.split("\r?\n")) if(line.startsWith("name=") && line.length()>5) pack.name=line.substring(5);
        String game=null;
        for(ZipEntry e:entries(zip)) for(String dir:new String[]{".minecraft/","minecraft/"})
            if(game==null && path(e).startsWith(at+dir)) game=at+dir;
        Files.createDirectories(target.toPath());
        if(game!=null) extract(zip,game,target,Packs::wanted);
    }
    private static void plain(ZipFile zip,Pack pack,File target,String version) throws IOException {
        String best=null;
        for(ZipEntry e:entries(zip)){
            String p="/"+path(e);
            for(String mark:new String[]{"/mods/","/saves/","/resourcepacks/","/options.txt"}){
                int i=p.indexOf(mark);
                if(i<0 || mark.endsWith("txt") && !p.endsWith(mark)) continue;
                String dir=p.substring(1,i+1);
                if(best==null || dir.length()<best.length()) best=dir;
            }
        }
        if(best==null) throw new IOException(holder(zip,"level.dat")!=null?"This is a world, not an instance. Use Import world":
            "No instance in this file. Use a .mrpack, a Prism export or a zipped .minecraft folder");
        if(version==null) throw new Unversioned();
        supported(version);
        pack.version=version;pack.loader=null;
        extract(zip,best,target,Packs::wanted);
    }
}
