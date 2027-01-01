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
import java.util.concurrent.ConcurrentHashMap;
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
        String id,name,version,icon; // The icon is a path inside the file.
        final Set<String> needs=new HashSet<>();
        final Set<String> loaders=new HashSet<>(); // What the file can be loaded with.
        boolean enabled;
        boolean old; // Has only the list of mods that NeoForge read up to 1.20.1.
        // One that is made for NeoForge 1.20.4 has the same list, and does not fit Forge.
        boolean fits(String target){
            return loaders.contains(loader(target)) && !(old && loader(target).equals("neoforge") && !target.startsWith(loaders.contains("forge")?"1.20.1-":"1.20.4-"));
        }
    }
    // ---- Mod loaders. A target is a Minecraft version, and which loader unless that is Fabric: 1.21.1-neoforge.
    static final String[] LOADERS={"fabric","forge","neoforge"},LOADER_NAMES={"Fabric","Forge","NeoForge"};
    // As in renderer/client/forge/versions.py. NeoForge began with 1.20.1.
    private static final Set<String> WITH_FORGE=new HashSet<>(Arrays.asList("1.18.2","1.19.2","1.19.4","1.20.1","1.20.4","1.20.6","1.21.1","1.21.3","1.21.4","1.21.5")),
        WITH_NEOFORGE=new HashSet<>(Arrays.asList("1.20.1","1.20.4","1.20.6","1.21.1","1.21.3","1.21.4","1.21.5"));
    static boolean loads(String version,String loader){return loader.equals("fabric") || (loader.equals("neoforge")?WITH_NEOFORGE:WITH_FORGE).contains(version);}
    static String target(String version,String loader){return loader.equals("fabric") || !loads(version,loader)?version:version+"-"+loader;}
    static String minecraft(String target){int end=target.indexOf('-');return end<0?target:target.substring(0,end);}
    static String loader(String target){int end=target.indexOf('-');return end<0?"fabric":target.substring(end+1);}
    static String loaderName(String target){return LOADER_NAMES[Arrays.asList(LOADERS).indexOf(loader(target))];}
    static String loaderNames(Set<String> loaders){
        List<String> names=new ArrayList<>();
        for(int i=0;i<LOADERS.length;i++) if(loaders.contains(LOADERS[i])) names.add(LOADER_NAMES[i]);
        return String.join(" and ",names);
    }
    private static File loaderMark(File game){return new File(game,"voxyquest-loader");}
    /** The loader of an instance. Its mods are in "mods", those for the other loaders wait beside it. */
    static String loaderOf(File game){
        String loader="fabric";
        try{
            String said=new String(Files.readAllBytes(loaderMark(game).toPath()),"UTF-8").trim();
            if(Arrays.asList(LOADERS).contains(said)) loader=said;
        }catch(IOException fabric){}
        // Stopped in the middle of a change.
        File mods=new File(game,"mods"),kept=new File(game,"mods-"+loader);
        if(!mods.exists() && kept.isDirectory()) kept.renameTo(mods);
        return loader;
    }
    static void mark(File game,String loader) throws IOException {
        File part=new File(game,"voxyquest-loader.part");
        Files.write(part.toPath(),loader.getBytes("UTF-8"));
        Files.move(part.toPath(),loaderMark(game).toPath(),StandardCopyOption.REPLACE_EXISTING);
    }
    static void loader(File game,String next) throws IOException {
        String now=loaderOf(game);
        if(now.equals(next)) return;
        if(!game.isDirectory() && !game.mkdirs()) throw new IOException("Could not create the game folder");
        File mods=new File(game,"mods"),old=new File(game,"mods-"+now),kept=new File(game,"mods-"+next);
        // One that is there can only be empty, or the mods would not be in "mods".
        if(mods.exists() && (old.exists() && !old.delete() || !mods.renameTo(old))) throw new IOException("Could not change the mods folder");
        mark(game,next);
        if(kept.isDirectory()?!kept.renameTo(mods):!mods.mkdir()) throw new IOException("Could not change the mods folder");
    }
    /** What the mods of a game folder that does not say are for. */
    static String guess(File mods,String version){
        String best="fabric";
        int most=0;
        for(String loader:LOADERS) if(loads(version,loader)){
            int fit=0;
            for(Installed m:list(mods)) if(m.loaders.contains(loader)) fit++;
            if(fit>most){most=fit;best=loader;}
        }
        return best;
    }
    // These need desktop OpenGL 4 or an older Minecraft, or come with the launcher.
    private static final Set<String> BLOCKED=new HashSet<>(Arrays.asList("iris","vulkanmod","canvas-renderer",
        "embeddium","rubidium","oculus","optifine","optifabric","nvidium","indium","voxy","distanthorizons"));
    // Vivecraft follows a new Minecraft some weeks later.
    private static final Set<String> WINDOW_ONLY=new HashSet<>(Arrays.asList("26.4.1"));
    /** Whether this Minecraft can be played in VR. */
    static boolean flies(String version){return !WINDOW_ONLY.contains(version);}
    static String blocked(String slug,String version){
        if(slug.equals("vivecraft") && !flies(version)) return "Not out yet";
        if(slug.equals("vivecraft") || slug.equals("fabric-loader") || slug.equals("forge") || slug.equals("neoforge")) return "Included";
        // Sodium has Indium's features built in from 1.21 on. Older ones need it for some mods.
        if(slug.equals("indium") && !version.startsWith("1.21")) return null;
        // What Sodium is for Forge 1.20.1.
        if(slug.equals("embeddium") && !loader(version).equals("fabric")) return null;
        // It works on the inside of Minecraft's own renderer, which these versions do not have here.
        if(slug.equals("physicsmod") && OWN_WORLD.contains(version)) return "Won't work here";
        return BLOCKED.contains(slug)?"Won't work here":null;
    }
    private static final String API="https://api.modrinth.com/v2/";
    // The hosts a Modrinth pack may name. Every file from them is checked by hash.
    private static final String[] HOSTS={"api.modrinth.com","cdn.modrinth.com","github.com","raw.githubusercontent.com","gitlab.com"};
    private static HttpURLConnection open(String url) throws IOException {return open(url,null);}
    private static HttpURLConnection open(String url,JSONObject ask) throws IOException {
        boolean known=false;
        for(String host:HOSTS) known|=url.startsWith("https://"+host+"/");
        if(!known) throw new IOException("Unexpected download address");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(12000);c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent","VoxyQuest launcher");
        if(ask!=null){
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json");
            try(OutputStream out=c.getOutputStream()){out.write(ask.toString().getBytes("UTF-8"));}
        }
        if(c.getResponseCode()!=200){int code=c.getResponseCode();c.disconnect();throw new IOException("The server answered "+code);}
        return c;
    }
    private static byte[] read(String url,int limit) throws IOException {return read(url,limit,null);}
    /** With a question it is a POST, without one a GET. */
    private static byte[] read(String url,int limit,JSONObject ask) throws IOException {
        HttpURLConnection c=open(url,ask);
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
    /** A mod has to be for the loader of its instance. A modpack brings an instance of its own.
     * NeoForge began as Forge 1.20.1 and still loads the same mods there. */
    private static JSONArray loaders(int type,String target,String before){
        JSONArray all=new JSONArray();
        for(String loader:LOADERS)
            if(target==null?loader.equals("fabric"):type==0?loader.equals(loader(target)) || loader.equals("forge") && target.equals("1.20.1-neoforge"):loads(minecraft(target),loader)) all.put(before+loader);
        return all;
    }
    /** Null for the version means any that this launcher runs. A null topic means all. */
    static List<Project> search(int type,String query,String version,String topic,int sort,int from) throws Exception {
        JSONArray facets=new JSONArray().put(new JSONArray().put("project_type:"+TYPES[type]));
        if(type<2) facets.put(loaders(type,version,"categories:"));
        if(type==0) facets.put(new JSONArray().put("client_side:required").put("client_side:optional"));
        if(topic!=null) facets.put(new JSONArray().put("categories:"+topic));
        JSONArray versions=new JSONArray();
        for(String v:version==null?Home.VERSIONS:new String[]{minecraft(version)}) versions.put("versions:"+v);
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
    static Bitmap icon(String url){return picture(url,220);}
    static Bitmap picture(String url,int most){
        try{return decode(read(url,3_000_000),most);}
        catch(IOException missing){return null;}
    }
    /** The picture a mod brings in its own file. */
    static Bitmap icon(Installed m){
        if(m.icon==null) return null;
        try(ZipFile zip=new ZipFile(m.file)){
            ZipEntry entry=zip.getEntry(m.icon);
            if(entry==null || entry.getSize()>3_000_000) return null;
            return decode(bytes(zip,entry),220);
        }catch(IOException unreadable){return null;}
    }
    static Bitmap picture(File file,int most) throws IOException {
        return file.length()>60_000_000?null:decode(Files.readAllBytes(file.toPath()),most);
    }
    static Bitmap icon(File pack){
        try(ZipFile zip=new ZipFile(pack)){
            ZipEntry entry=zip.getEntry("pack.png");
            return entry==null || entry.getSize()>5_000_000?null:decode(bytes(zip,entry),220);
        }catch(IOException unreadable){return null;}
    }
    private static byte[] bytes(ZipFile zip,ZipEntry entry) throws IOException {
        try(InputStream in=zip.getInputStream(entry)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[8192];int n;
            while((n=in.read(buffer))!=-1) out.write(buffer,0,n);
            return out.toByteArray();
        }
    }
    private static Bitmap decode(byte[] data,int most){
        try{
            BitmapFactory.Options o=new BitmapFactory.Options();
            o.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,o);
            o.inSampleSize=1;
            while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>most) o.inSampleSize*=2;
            o.inJustDecodeBounds=false;
            return BitmapFactory.decodeByteArray(data,0,data.length,o);
        }catch(RuntimeException missing){return null;}
    }

    // ---- One project
    static final class Details {
        String title,summary,icon,body,updated,license,slug;
        int followers,downloads;
        final List<String> topics=new ArrayList<>(),shots=new ArrayList<>();
    }
    static Details details(String project) throws Exception {
        JSONObject o=new JSONObject(new String(read(API+"project/"+project,4_000_000),"UTF-8"));
        Details d=new Details();
        d.title=o.optString("title");d.summary=o.optString("description");d.icon=o.isNull("icon_url")?"":o.optString("icon_url");d.downloads=o.optInt("downloads");
        d.body=o.optString("body");d.slug=o.optString("slug",project);d.followers=o.optInt("followers");
        d.updated=o.optString("updated");
        JSONObject license=o.optJSONObject("license");
        d.license=license==null?"":license.optString("id");
        JSONArray topics=o.optJSONArray("categories"),shots=o.optJSONArray("gallery");
        for(int i=0;topics!=null && i<topics.length();i++) if(!Arrays.asList(LOADERS).contains(topics.getString(i))) d.topics.add(topics.getString(i));
        for(int i=0;shots!=null && i<shots.length() && i<8;i++) d.shots.add(shots.getJSONObject(i).optString("url"));
        return d;
    }

    // ---- What Modrinth knows about the files on this headset
    static final class Build {
        String id,project,number,date,type;
        Build(JSONObject o){
            id=o.optString("id");project=o.optString("project_id");number=o.optString("version_number");
            date=o.optString("date_published");type=o.optString("version_type");
        }
    }
    private static final Build NONE=new Build(new JSONObject());
    // By file, so a changed file is simply asked about again.
    private static final Map<String,Build> KNOWN=new ConcurrentHashMap<>(),NEXT=new ConcurrentHashMap<>();
    /** The same for a mod that is on and off. */
    private static String key(File f){return f.getPath().replaceAll("[.]disabled$","")+"|"+f.length()+"|"+f.lastModified();}
    static boolean unknown(File f,String version){return !KNOWN.containsKey(key(f)) || version!=null && !NEXT.containsKey(key(f)+version);}
    static Build known(File f){Build b=KNOWN.get(key(f));return b==NONE?null:b;}
    /** The Modrinth project of a file, or null. */
    static String project(File f){Build b=KNOWN.get(key(f));return b==null || b==NONE?null:b.project;}
    /** A newer build of this file, or null. */
    static Build newer(File f,String version){Build b=NEXT.get(key(f)+version);return b==NONE?null:b;}
    private static String hash(File f) throws Exception {
        MessageDigest hash=MessageDigest.getInstance("SHA-512");
        try(InputStream in=new FileInputStream(f)){
            byte[] buffer=new byte[65536];int n;
            while((n=in.read(buffer))!=-1){
                if(Thread.currentThread().isInterrupted()) throw new IOException("Stopped");
                hash.update(buffer,0,n);
            }
        }
        return hex(hash);
    }
    private static String hex(MessageDigest hash){
        StringBuilder hex=new StringBuilder();
        for(byte b:hash.digest()) hex.append(String.format(Locale.ROOT,"%02x",b));
        return hex.toString();
    }
    private static JSONObject ask(String path,Collection<String> hashes,String version,String kind) throws Exception {
        JSONObject q=new JSONObject().put("hashes",new JSONArray(hashes)).put("algorithm","sha512");
        if(version!=null) q.put("loaders",loaders(0,version,"")).put("game_versions",new JSONArray().put(minecraft(version)));
        if(kind!=null) q.put("version_types",new JSONArray().put(kind));
        return new JSONObject(new String(read(API+path,20_000_000,q),"UTF-8"));
    }
    /** Find out what these files are and, for mods, whether there is something newer for this Minecraft. */
    static void ask(List<File> files,String version) throws Exception {
        Map<String,String> keys=new LinkedHashMap<>(); // Hash to file.
        List<String[]> all=new ArrayList<>();
        for(File f:files) if(unknown(f,version)){
            String key=key(f),hash=hash(f);
            keys.put(hash,key);all.add(new String[]{hash,key});
        }
        if(keys.isEmpty()) return;
        JSONObject now=ask("version_files",keys.keySet(),null,null);
        Set<String> early=new LinkedHashSet<>();
        for(String hash:keys.keySet()) if(now.has(hash) && !"release".equals(now.getJSONObject(hash).optString("version_type"))) early.add(hash);
        JSONObject next=version==null?null:ask("version_files/update",keys.keySet(),version,"release");
        // Someone on a beta also gets newer betas. Nobody is moved from a release to a beta.
        JSONObject beta=version==null || early.isEmpty()?null:ask("version_files/update",early,version,null);
        for(String[] f:all){
            JSONObject mine=now.optJSONObject(f[0]);
            KNOWN.put(f[1],mine==null?NONE:new Build(mine));
            if(version==null) continue;
            Build best=NONE;
            if(mine!=null) for(JSONObject from:new JSONObject[]{next,beta}){
                JSONObject o=from==null?null:from.optJSONObject(f[0]);
                if(o==null) continue;
                Build b=new Build(o);
                if(!b.id.equals(mine.optString("id")) && b.date.compareTo(best==NONE?mine.optString("date_published"):best.date)>0) best=b;
            }
            NEXT.put(f[1]+version,best);
        }
    }
    /** Replace a mod with its newer build. One that is off stays off. */
    static void update(Installed m,Build next,String version) throws Exception {
        File folder=m.file.getParentFile();
        if(m.enabled) install(0,next.project,next.id,version,folder,new HashSet<>(),0,have(folder));
        else{
            JSONObject file=main(new JSONObject(new String(read(API+"version/"+next.id,2_000_000),"UTF-8")));
            put(file,0,folder,".disabled");
        }
    }
    /** The newest date of every project whose mod is on. Empty when that is not known. */
    private static Map<String,String> have(File folder){
        Map<String,String> have=new HashMap<>();
        try{
            List<File> files=new ArrayList<>();
            for(Installed m:list(folder)) if(m.enabled) files.add(m.file);
            ask(files,null);
            for(File f:files){
                Build b=KNOWN.get(key(f));
                if(b!=null && b!=NONE) have.put(b.project,b.date);
            }
        }catch(Exception offline){}
        return have;
    }
    /** Install the newest matching build with the mods it needs. Returns how many files were added. */
    static int install(int type,String project,String version,File folder) throws Exception {
        if(!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not create the folder");
        return install(type,project,null,version,folder,new HashSet<>(),0,type==0?have(folder):new HashMap<>());
    }
    /** Every build for this Minecraft, newest first. */
    static List<Build> builds(int type,String project,String version) throws Exception {
        List<Build> all=new ArrayList<>();
        JSONArray found=found(type,project,version);
        for(int i=0;i<found.length() && i<30;i++) all.add(new Build(found.getJSONObject(i)));
        return all;
    }
    static int install(int type,Build build,String version,File folder) throws Exception {
        if(!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not create the folder");
        return install(type,build.project,build.id,version,folder,new HashSet<>(),0,type==0?have(folder):new HashMap<>());
    }
    private static JSONArray found(int type,String project,String version) throws Exception {
        JSONArray versions=new JSONArray();
        for(String v:version==null?Home.VERSIONS:new String[]{minecraft(version)}) versions.put(v);
        String filter="?include_changelog=false&loaders="+URLEncoder.encode(type==2?"[\"minecraft\"]":loaders(type,version,"").toString(),"UTF-8")+
            "&game_versions="+URLEncoder.encode(versions.toString(),"UTF-8");
        return new JSONArray(new String(read(API+"project/"+project+"/version"+filter,12_000_000),"UTF-8"));
    }
    private static JSONObject build(int type,String project,String version) throws Exception {
        JSONArray builds=found(type,project,version);
        JSONObject build=null;
        for(int i=0;i<builds.length() && (build==null || !"release".equals(build.optString("version_type")));i++){
            JSONObject b=builds.getJSONObject(i);
            if(build==null || "release".equals(b.optString("version_type"))) build=b;
        }
        if(build==null) throw new IOException("No "+(type==2?"":type==1 || version==null?"matching ":loaderName(version)+" ")+"build for "+(version==null?"these versions":"Minecraft "+minecraft(version)));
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
            if(!hex(hash).equalsIgnoreCase(sha512)) throw new IOException("Download was damaged. Try again");
        }catch(Exception e){target.delete();throw e;}
        finally{c.disconnect();}
    }
    private static int install(int type,String project,String exact,String version,File folder,Set<String> seen,int depth,Map<String,String> have) throws Exception {
        if(!seen.add(project) || depth>6) return 0;
        JSONObject build=null;
        if(exact!=null) try{
            build=new JSONObject(new String(read(API+"version/"+exact,2_000_000),"UTF-8"));
        }catch(IOException useNewest){}
        if(build==null) build=build(type,project,version);
        // Keep a needed mod that is already here and not older.
        if(depth>0 && have.containsKey(project) && have.get(project).compareTo(build.optString("date_published"))>=0) return 0;
        int added=0;
        JSONArray needs=type==0?build.optJSONArray("dependencies"):null;
        for(int i=0;needs!=null && i<needs.length();i++){
            JSONObject need=needs.getJSONObject(i);
            if(!"required".equals(need.optString("dependency_type")) || need.isNull("project_id")) continue;
            String slug=new JSONObject(new String(read(API+"project/"+need.getString("project_id"),2_000_000),"UTF-8")).optString("slug");
            if("Included".equals(blocked(slug,version))) continue;
            if(blocked(slug,version)!=null) throw new IOException("It needs "+slug+", which won't work with Voxy GLES");
            added+=install(0,need.getString("project_id"),need.isNull("version_id")?null:need.optString("version_id"),version,folder,seen,depth+1,have);
        }
        File made=put(main(build),type,folder,"");
        KNOWN.put(key(made),new Build(build));
        return added+1;
    }
    private static File put(JSONObject file,int type,File folder,String end) throws Exception {
        String name=file.getString("filename");
        if(!name.endsWith(type==0?".jar":".zip") || name.startsWith(".") || name.contains("/") || name.contains("\\") || name.contains(":"))
            throw new IOException("Unexpected file name");
        File part=new File(folder,"."+name+".part");
        fetch(file.getString("url"),part,file.getJSONObject("hashes").getString("sha512"));
        File target=new File(folder,name+end);
        place(part,target,type==0);
        return target;
    }
    /** Two copies of one mod stop the loader from starting, so this replaces the older file. */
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
                String why=m.id==null?null:!m.fits(version)?"For another loader":blocked(m.id,version);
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
    // Reading a hundred mod files takes a while, and every redraw of the page asks for them.
    private static final Map<String,Installed> READ=new ConcurrentHashMap<>();
    static Installed describe(File file){
        String key=file.getPath()+"|"+file.length()+"|"+file.lastModified();
        Installed m=READ.get(key);
        if(m==null){
            if(READ.size()>2000) READ.clear();
            READ.put(key,m=examine(file));
        }
        return m;
    }
    private static Installed examine(File file){
        Installed m=new Installed();
        m.file=file;
        m.enabled=file.getName().endsWith(".jar");
        m.name=file.getName().replaceAll("\\.jar(\\.disabled)?$","");
        m.version="";
        try(ZipFile zip=new ZipFile(file)){
            ZipEntry entry=zip.getEntry("fabric.mod.json");
            ZipEntry forge=zip.getEntry("META-INF/mods.toml"),neo=zip.getEntry("META-INF/neoforge.mods.toml"),manifest=zip.getEntry("META-INF/MANIFEST.MF");
            String jar=manifest==null || manifest.getSize()>500_000?"":new String(bytes(zip,manifest),"UTF-8");
            if(entry!=null) m.loaders.add("fabric");
            // A language or a library for others has no list of mods.
            boolean library=forge==null && neo==null && jar.contains("FMLModType:");
            if(forge!=null || library) m.loaders.add("forge");
            // NeoForge started to use a name of its own after 1.20.1.
            if(neo!=null || forge!=null || library) m.loaders.add("neoforge");
            m.old=neo==null && forge!=null;
            if(entry==null && (neo!=null || forge!=null) && (neo!=null?neo:forge).getSize()<500_000){
                String list=new String(bytes(zip,neo!=null?neo:forge),"UTF-8");
                toml(m,list,jar);
                if(m.old && java.util.regex.Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']neoforge[\"']").matcher(list).find()) m.loaders.remove("forge");
            }
            if(entry!=null && entry.getSize()<500_000){
                JSONObject info=new JSONObject(new String(bytes(zip,entry),"UTF-8"));
                m.id=info.optString("id",null);
                m.name=info.optString("name",m.name);
                m.version=info.optString("version","");
                // One path, or one for each size.
                Object icon=info.opt("icon");
                if(icon instanceof JSONObject){
                    JSONObject sizes=(JSONObject)icon;
                    int best=0;
                    for(Iterator<String> k=sizes.keys();k.hasNext();){
                        String size=k.next();
                        int n=size.matches("[0-9]{1,4}")?Integer.parseInt(size):1;
                        if(n>best){best=n;m.icon=sizes.optString(size);}
                    }
                }else if(icon instanceof String) m.icon=(String)icon;
                if(m.icon!=null) m.icon=m.icon.replaceAll("^[.]?/","");
                JSONObject depends=info.optJSONObject("depends");
                if(depends!=null) for(Iterator<String> k=depends.keys();k.hasNext();) m.needs.add(k.next());
            }
        }catch(IOException | JSONException | RuntimeException unreadable){}
        return m;
    }
    private static final java.util.regex.Pattern PAIR=java.util.regex.Pattern.compile("^\\s*\"?([A-Za-z]+)\"?\\s*=\\s*(\"[^\"]*\"|'[^']*'|true|false)");
    /** The first mod in a mods.toml, and what it needs. */
    private static void toml(Installed m,String text,String jar){
        // Descriptions have many lines, which may look like anything.
        text=text.replaceAll("(?s)\"\"\".*?\"\"\"|\'\'\'.*?\'\'\'","\"\"");
        String part="",need=null;
        boolean must=true;
        int mods=0;
        for(String line:(text+"\n[end]").split("\r?\n")){
            String s=line.trim();
            if(s.startsWith("[")){
                if(need!=null && must) m.needs.add(need);
                need=null;must=true;
                part=s.replaceAll("[\\[\\]\"\\s]|#.*","");
                if(part.equals("mods")) mods++;
                continue;
            }
            java.util.regex.Matcher pair=PAIR.matcher(line);
            if(!pair.find()) continue;
            String key=pair.group(1),value=pair.group(2).replaceAll("^[\"']|[\"']$","");
            if(part.isEmpty() || part.equals("mods") && mods==1) switch(key){
                case "modId": m.id=value;break;
                case "displayName": m.name=value;break;
                case "logoFile": if(!value.isEmpty()) m.icon=value.replaceAll("^[.]?/","");break;
                case "version": m.version=value;break;
            }
            else if(part.startsWith("dependencies")){
                if(key.equals("modId")) need=value;
                else if(key.equals("mandatory") && value.equals("false") || key.equals("type") && !value.equalsIgnoreCase("required")) must=false;
            }
        }
        if(m.version.contains("${")){
            java.util.regex.Matcher said=java.util.regex.Pattern.compile("(?m)^Implementation-Version: *(\\S+)").matcher(jar);
            m.version=said.find()?said.group(1):"";
        }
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
    private static final Set<String> OWN_WORLD=new HashSet<>(Arrays.asList("26.4.1","26.3","26.2","26.1.2","1.21.11","1.21.10","1.21.8"));
    // These only add to Sodium, so they rest with it.
    private static final Set<String> SODIUM=new HashSet<>(Arrays.asList("sodium","sodium-extra","reeses-sodium-options"));
    /** Sodium's own drawing does not work here with the GLES driver in these versions yet. */
    static boolean alwaysOwn(String version){return version.startsWith("26.");}
    private static File sodiumMark(File game){return new File(game,"voxyquest-sodium");}
    static boolean sodiumDraws(File game){return sodiumMark(game).isFile();}
    static void sodiumDraws(File game,boolean on) throws IOException {
        if(on) new FileOutputStream(sodiumMark(game)).close();
        else Files.deleteIfExists(sodiumMark(game).toPath());
    }
    /** Sodium replaces the launcher's world renderer. These mods stay unloaded so that it can draw instead. */
    static Set<String> resting(File game,String version,List<Installed> mods){
        Set<String> rest=new HashSet<>(); // Asked about files without an id too.
        if(alwaysOwn(version)){
            // Sodium can not draw here, so whatever needs it has to wait as well.
            for(boolean more=true;more;){
                more=false;
                for(Installed m:mods) if(m.enabled && m.id!=null && !rest.contains(m.id)){
                    boolean needs=SODIUM.contains(m.id);
                    for(String need:m.needs) needs|=need.equals("sodium") || need.equals("indium") || rest.contains(need);
                    if(needs) more|=rest.add(m.id);
                }
            }
            return rest;
        }
        if(!OWN_WORLD.contains(version) || sodiumDraws(game)) return rest;
        boolean api=false;
        for(Installed m:mods) if(m.enabled){
            if(SODIUM.contains(m.id)) rest.add(m.id);
            api|="fabric-api".equals(m.id);
        }
        if(!rest.contains("sodium")) return new HashSet<>();
        for(Installed m:mods) if(m.enabled && !rest.contains(m.id)) for(String need:m.needs)
            // Sodium also carries Indium and parts of Fabric API, which another mod may rely on.
            if(rest.contains(need) || need.equals("indium") || !api && need.startsWith("fabric-") && !need.equals("fabric-loader") && !need.startsWith("fabric-language"))
                return new HashSet<>();
        return rest;
    }
    /** ClientEntry reads this list when the game starts. */
    static void rest(File game,String version) throws IOException {
        Files.write(new File(game,"voxyquest-resting").toPath(),new TreeSet<>(resting(game,version,list(new File(game,"mods")))));
    }
    // ---- Resource packs that are on, as Minecraft writes them in its options
    private static List<String> packs(List<String> options,String key){
        List<String> out=new ArrayList<>();
        for(String line:options) if(line.startsWith(key+":")) try{
            JSONArray a=new JSONArray(line.substring(key.length()+1));
            for(int i=0;i<a.length();i++) out.add(a.getString(i));
        }catch(JSONException damaged){}
        return out;
    }
    private static File options(File game){return new File(game,"options.txt");}
    private static List<String> lines(File game) throws IOException {return Files.readAllLines(options(game).toPath());}
    static Set<String> packsOn(File game){
        try{return new HashSet<>(packs(lines(game),"resourcePacks"));}catch(IOException none){return new HashSet<>();}
    }
    static boolean started(File game){return options(game).isFile();}
    static void pack(File game,String name,boolean on) throws IOException {
        List<String> all=lines(game);
        // The game asks before it uses a pack for another version, unless the second list has it.
        for(String key:new String[]{"resourcePacks","incompatibleResourcePacks"}){
            List<String> now=packs(all,key);
            now.remove("file/"+name);
            if(on) now.add("file/"+name); // The last one is on top.
            String line=key+":"+new JSONArray(now).toString().replace("\\/","/");
            boolean put=false;
            for(int i=0;i<all.size();i++) if(all.get(i).startsWith(key+":")){all.set(i,line);put=true;}
            if(!put) all.add(line);
        }
        File part=new File(game,"options.txt.part");
        Files.write(part.toPath(),all);
        Files.move(part.toPath(),options(game).toPath(),StandardCopyOption.REPLACE_EXISTING);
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
