package dev.voxyquest.runtime;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Mods in one game folder and the public Modrinth catalogue. Every call blocks, so use a worker. */
final class Mods {
    static final class Project {
        String id,slug,title,summary,icon;
        int downloads;
    }
    static final class Installed {
        File file;
        String id,name,version;
        final Set<String> needs=new HashSet<>();
        boolean enabled;
    }
    // These need desktop OpenGL 4 or an older Minecraft, or come with the launcher.
    private static final Set<String> BLOCKED=new HashSet<>(Arrays.asList("iris","vulkanmod","canvas-renderer",
        "embeddium","optifabric","nvidium","indium","voxy","distanthorizons"));
    static String blocked(String slug,String version){
        if(slug.equals("vivecraft") || slug.equals("fabric-loader")) return "Included";
        // Sodium has Indium's features built in from 1.21 on. Older ones need it for some mods.
        if(slug.equals("indium") && !version.startsWith("1.21")) return null;
        return BLOCKED.contains(slug)?"Won't work here":null;
    }
    private static final String API="https://api.modrinth.com/v2/";
    // The hosts a Modrinth pack may name. Every file from them is checked by hash.
    private static final String[] HOSTS={"api.modrinth.com","cdn.modrinth.com","github.com","raw.githubusercontent.com","gitlab.com"};
    private static HttpURLConnection open(String url) throws IOException {
        boolean known=false;
        for(String host:HOSTS) known|=url.startsWith("https://"+host+"/");
        if(!known) throw new IOException("Unexpected download address");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(12000);c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent","VoxyQuest launcher");
        if(c.getResponseCode()!=200){int code=c.getResponseCode();c.disconnect();throw new IOException("The server answered "+code);}
        return c;
    }
    private static byte[] read(String url,int limit) throws IOException {
        HttpURLConnection c=open(url);
        try(InputStream in=c.getInputStream()){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[16384];int n;
            while((n=in.read(buffer))!=-1){
                if(out.size()+n>limit) throw new IOException("Reply is too large");
                out.write(buffer,0,n);
            }
            return out.toByteArray();
        }finally{c.disconnect();}
    }
    static final String[] TYPES={"mod","modpack","resourcepack"};
    private static final String[][] TOPICS={
        {"optimization","adventure","decoration","equipment","food","game-mechanics","library","magic","mobs","social","storage","technology","transportation","utility","worldgen","minigame","cursed"},
        {"optimization","adventure","challenging","combat","kitchen-sink","lightweight","magic","multiplayer","quests","technology"},
        {"vanilla-like","realistic","simplistic","themed","combat","decoration","tweaks","utility","modded","cursed","8x-","16x","32x","48x","64x","128x","256x","512x+"}};
    static String[] topics(int type){return TOPICS[type];}
    static final String[] SORTS={"Best match","Most downloads","Most followed","Newest","Recently updated"};
    private static final String[] ORDER={"relevance","downloads","follows","newest","updated"};
    static final int PAGE=30;
    /** Null for the version means any that this launcher runs. A null topic means all. */
    static List<Project> search(int type,String query,String version,String topic,int sort,int from) throws Exception {
        JSONArray facets=new JSONArray().put(new JSONArray().put("project_type:"+TYPES[type]));
        if(type<2) facets.put(new JSONArray().put("categories:fabric"));
        if(type==0) facets.put(new JSONArray().put("client_side:required").put("client_side:optional"));
        if(topic!=null) facets.put(new JSONArray().put("categories:"+topic));
        JSONArray versions=new JSONArray();
        for(String v:version==null?Home.VERSIONS:new String[]{version}) versions.put("versions:"+v);
        facets.put(versions);
        String url=API+"search?limit="+PAGE+"&offset="+from+"&index="+(sort==0 && query.isEmpty()?"downloads":ORDER[sort])+
            "&query="+URLEncoder.encode(query,"UTF-8")+"&facets="+URLEncoder.encode(facets.toString(),"UTF-8");
        JSONArray hits=new JSONObject(new String(read(url,2_000_000),"UTF-8")).getJSONArray("hits");
        List<Project> found=new ArrayList<>();
        for(int i=0;i<hits.length();i++){
            JSONObject o=hits.getJSONObject(i);
            Project p=new Project();
            p.id=o.getString("project_id");p.slug=o.optString("slug");p.title=o.optString("title");
            p.summary=o.optString("description");p.icon=o.optString("icon_url");p.downloads=o.optInt("downloads");
            found.add(p);
        }
        return found;
    }
    static Bitmap icon(String url){
        try{
            byte[] data=read(url,1_500_000);
            BitmapFactory.Options o=new BitmapFactory.Options();
            o.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,o);
            o.inSampleSize=1;
            while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>220) o.inSampleSize*=2;
            o.inJustDecodeBounds=false;
            return BitmapFactory.decodeByteArray(data,0,data.length,o);
        }catch(IOException | RuntimeException missing){return null;}
    }
    /** Install the newest matching build with the mods it needs. Returns how many files were added. */
    static int install(int type,String project,String version,File folder) throws Exception {
        if(!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not create the folder");
        return install(type,project,null,version,folder,new HashSet<>(),0);
    }
    private static JSONObject build(int type,String project,String version) throws Exception {
        JSONArray versions=new JSONArray();
        for(String v:version==null?Home.VERSIONS:new String[]{version}) versions.put(v);
        String filter="?include_changelog=false&loaders="+URLEncoder.encode(type==2?"[\"minecraft\"]":"[\"fabric\"]","UTF-8")+
            "&game_versions="+URLEncoder.encode(versions.toString(),"UTF-8");
        JSONArray builds=new JSONArray(new String(read(API+"project/"+project+"/version"+filter,12_000_000),"UTF-8"));
        JSONObject build=null;
        for(int i=0;i<builds.length() && (build==null || !"release".equals(build.optString("version_type")));i++){
            JSONObject b=builds.getJSONObject(i);
            if(build==null || "release".equals(b.optString("version_type"))) build=b;
        }
        if(build==null) throw new IOException("No "+(type==2?"":"Fabric ")+"build for "+(version==null?"these versions":"Minecraft "+version));
        return build;
    }
    /** Fetch the newest build of a modpack. */
    static void pack(String project,String version,File target) throws Exception {
        JSONObject file=main(build(1,project,version));
        fetch(file.getString("url"),target,file.getJSONObject("hashes").getString("sha512"));
    }
    private static JSONObject main(JSONObject build) throws JSONException {
        JSONArray files=build.getJSONArray("files");
        JSONObject file=files.getJSONObject(0);
        for(int i=0;i<files.length();i++) if(files.getJSONObject(i).optBoolean("primary")) file=files.getJSONObject(i);
        return file;
    }
    /** Download one file. It is deleted again unless its SHA-512 matches. */
    static void fetch(String url,File target,String sha512) throws Exception {
        HttpURLConnection c=open(url);
        MessageDigest hash=MessageDigest.getInstance("SHA-512");
        try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(target)){
            byte[] buffer=new byte[65536];int n;long total=0;
            while((n=in.read(buffer))!=-1){
                if((total+=n)>1_000_000_000) throw new IOException("File is too large");
                if(Thread.currentThread().isInterrupted()) throw new IOException("Stopped");
                hash.update(buffer,0,n);out.write(buffer,0,n);
            }
            StringBuilder hex=new StringBuilder();
            for(byte b:hash.digest()) hex.append(String.format(Locale.ROOT,"%02x",b));
            if(!hex.toString().equalsIgnoreCase(sha512)) throw new IOException("Download was damaged. Try again");
        }catch(Exception e){target.delete();throw e;}
        finally{c.disconnect();}
    }
    private static int install(int type,String project,String exact,String version,File folder,Set<String> seen,int depth) throws Exception {
        if(!seen.add(project) || depth>6) return 0;
        JSONObject build=null;
        if(exact!=null) try{
            build=new JSONObject(new String(read(API+"version/"+exact,2_000_000),"UTF-8"));
        }catch(IOException useNewest){}
        if(build==null) build=build(type,project,version);
        int added=0;
        JSONArray needs=type==0?build.optJSONArray("dependencies"):null;
        for(int i=0;needs!=null && i<needs.length();i++){
            JSONObject need=needs.getJSONObject(i);
            if(!"required".equals(need.optString("dependency_type")) || need.isNull("project_id")) continue;
            String slug=new JSONObject(new String(read(API+"project/"+need.getString("project_id"),2_000_000),"UTF-8")).optString("slug");
            if("Included".equals(blocked(slug,version))) continue;
            if(blocked(slug,version)!=null) throw new IOException("It needs "+slug+", which won't work with Voxy GLES");
            added+=install(0,need.getString("project_id"),need.isNull("version_id")?null:need.optString("version_id"),version,folder,seen,depth+1);
        }
        JSONObject file=main(build);
        String name=file.getString("filename");
        if(!name.endsWith(type==0?".jar":".zip") || name.startsWith(".") || name.contains("/") || name.contains("\\") || name.contains(":"))
            throw new IOException("Unexpected file name");
        File part=new File(folder,"."+name+".part");
        fetch(file.getString("url"),part,file.getJSONObject("hashes").getString("sha512"));
        place(part,new File(folder,name),type==0);
        return added+1;
    }
    /** Two copies of one mod stop Fabric from starting, so this replaces the older file. */
    static void place(File part,File target,boolean mod) throws IOException {
        String id=mod?describe(part).id:null;
        if(id!=null) for(Installed old:list(target.getParentFile())) if(id.equals(old.id)) old.file.delete();
        Files.move(part.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);
    }
    /** Turn off the mods of an imported pack that cannot run here, and the mods that need those. Returns their names. */
    static List<String> settle(File folder,String version){
        List<String> off=new ArrayList<>();
        Set<String> gone=new HashSet<>();
        List<Installed> all=list(folder);
        for(boolean again=true;again;){
            again=false;
            for(Iterator<Installed> each=all.iterator();each.hasNext();){
                Installed m=each.next();
                String why=m.id==null?null:blocked(m.id,version);
                boolean included="Included".equals(why);
                if(!m.enabled || why==null && Collections.disjoint(m.needs,gone)) continue;
                each.remove();
                // The launcher's own Vivecraft takes this one's place, so mods may still need it.
                if(included){m.file.delete();continue;}
                if(m.id!=null) gone.add(m.id);
                if(toggle(m)) off.add(m.name);
                again=true;
            }
        }
        return off;
    }
    static Installed describe(File file){
        Installed m=new Installed();
        m.file=file;
        m.enabled=file.getName().endsWith(".jar");
        m.name=file.getName().replaceAll("\\.jar(\\.disabled)?$","");
        m.version="";
        try(ZipFile zip=new ZipFile(file)){
            ZipEntry entry=zip.getEntry("fabric.mod.json");
            if(entry!=null && entry.getSize()<500_000) try(InputStream in=zip.getInputStream(entry)){
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                byte[] buffer=new byte[8192];int n;
                while((n=in.read(buffer))!=-1) out.write(buffer,0,n);
                JSONObject info=new JSONObject(out.toString("UTF-8"));
                m.id=info.optString("id",null);
                m.name=info.optString("name",m.name);
                m.version=info.optString("version","");
                JSONObject depends=info.optJSONObject("depends");
                if(depends!=null) for(Iterator<String> k=depends.keys();k.hasNext();) m.needs.add(k.next());
            }
        }catch(IOException | JSONException | RuntimeException unreadable){}
        return m;
    }
    static List<Installed> list(File folder){
        List<Installed> out=new ArrayList<>();
        File[] files=folder.listFiles(f->f.isFile() && !f.getName().startsWith(".") && !f.getName().equalsIgnoreCase("Vivecraft.jar")
            && (f.getName().endsWith(".jar") || f.getName().endsWith(".jar.disabled")));
        if(files!=null) for(File f:files) out.add(describe(f));
        out.sort((a,b)->a.name.compareToIgnoreCase(b.name));
        return out;
    }
    // Voxy GLES draws the world itself only in these versions. In older ones Sodium is faster than Minecraft.
    private static final Set<String> OWN_WORLD=new HashSet<>(Arrays.asList("1.21.11","1.21.10","1.21.8"));
    // These only add to Sodium, so they rest with it.
    private static final Set<String> SODIUM=new HashSet<>(Arrays.asList("sodium","sodium-extra","reeses-sodium-options"));
    private static File sodiumMark(File game){return new File(game,"voxyquest-sodium");}
    static boolean sodiumDraws(File game){return sodiumMark(game).isFile();}
    static void sodiumDraws(File game,boolean on) throws IOException {
        if(on) new FileOutputStream(sodiumMark(game)).close();
        else Files.deleteIfExists(sodiumMark(game).toPath());
    }
    /** Sodium replaces the launcher's world renderer. These mods stay unloaded so that it can draw instead. */
    static Set<String> resting(File game,String version,List<Installed> mods){
        Set<String> rest=new TreeSet<>();
        if(!OWN_WORLD.contains(version) || sodiumDraws(game)) return rest;
        boolean api=false;
        for(Installed m:mods) if(m.enabled){
            if(SODIUM.contains(m.id)) rest.add(m.id);
            api|="fabric-api".equals(m.id);
        }
        if(!rest.contains("sodium")) return new TreeSet<>();
        for(Installed m:mods) if(m.enabled && !rest.contains(m.id)) for(String need:m.needs)
            // Sodium also carries Indium and parts of Fabric API, which another mod may rely on.
            if(rest.contains(need) || need.equals("indium") || !api && need.startsWith("fabric-") && !need.equals("fabric-loader") && !need.startsWith("fabric-language"))
                return new TreeSet<>();
        return rest;
    }
    /** ClientEntry reads this list when the game starts. */
    static void rest(File game,String version) throws IOException {
        Files.write(new File(game,"voxyquest-resting").toPath(),resting(game,version,list(new File(game,"mods"))));
    }
    static int files(File folder,String end){
        String[] names=folder.list((d,n)->n.endsWith(end) && !n.startsWith(".") && !n.equalsIgnoreCase("Vivecraft.jar"));
        return names==null?0:names.length;
    }
    static boolean toggle(Installed mod){
        String name=mod.file.getName();
        File other=new File(mod.file.getParentFile(),mod.enabled?name+".disabled":name.substring(0,name.length()-9));
        return !other.exists() && mod.file.renameTo(other);
    }
}
