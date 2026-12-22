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
    private static HttpURLConnection open(String url) throws IOException {
        if(!url.startsWith("https://api.modrinth.com/") && !url.startsWith("https://cdn.modrinth.com/"))
            throw new IOException("Unexpected download address");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(12000);c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent","VoxyQuest launcher");
        if(c.getResponseCode()!=200){int code=c.getResponseCode();c.disconnect();throw new IOException("Modrinth answered "+code);}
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
    static List<Project> search(String query,String version) throws Exception {
        String facets="[[\"project_type:mod\"],[\"categories:fabric\"],[\"versions:"+version+"\"],[\"client_side:required\",\"client_side:optional\"]]";
        String url=API+"search?limit=30&index="+(query.isEmpty()?"downloads":"relevance")+
            "&query="+URLEncoder.encode(query,"UTF-8")+"&facets="+URLEncoder.encode(facets,"UTF-8");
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
    static int install(String project,String version,File folder) throws Exception {
        if(!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not create the mods folder");
        return install(project,null,version,folder,new HashSet<>(),0);
    }
    private static int install(String project,String exact,String version,File folder,Set<String> seen,int depth) throws Exception {
        if(!seen.add(project) || depth>6) return 0;
        JSONObject build=null;
        if(exact!=null) try{
            build=new JSONObject(new String(read(API+"version/"+exact,2_000_000),"UTF-8"));
        }catch(IOException useNewest){}
        if(build==null){
            String filter="?loaders="+URLEncoder.encode("[\"fabric\"]","UTF-8")+"&game_versions="+URLEncoder.encode("[\""+version+"\"]","UTF-8");
            JSONArray builds=new JSONArray(new String(read(API+"project/"+project+"/version"+filter,8_000_000),"UTF-8"));
            for(int i=0;i<builds.length() && (build==null || !"release".equals(build.optString("version_type")));i++){
                JSONObject b=builds.getJSONObject(i);
                if(build==null || "release".equals(b.optString("version_type"))) build=b;
            }
        }
        if(build==null) throw new IOException("No Fabric build for Minecraft "+version);
        int added=0;
        JSONArray needs=build.optJSONArray("dependencies");
        for(int i=0;needs!=null && i<needs.length();i++){
            JSONObject need=needs.getJSONObject(i);
            if(!"required".equals(need.optString("dependency_type")) || need.isNull("project_id")) continue;
            String slug=new JSONObject(new String(read(API+"project/"+need.getString("project_id"),2_000_000),"UTF-8")).optString("slug");
            if("Included".equals(blocked(slug,version))) continue;
            if(blocked(slug,version)!=null) throw new IOException("It needs "+slug+", which won't work with Voxy GLES");
            added+=install(need.getString("project_id"),need.isNull("version_id")?null:need.optString("version_id"),version,folder,seen,depth+1);
        }
        JSONArray files=build.getJSONArray("files");
        JSONObject file=files.getJSONObject(0);
        for(int i=0;i<files.length();i++) if(files.getJSONObject(i).optBoolean("primary")) file=files.getJSONObject(i);
        String name=file.getString("filename");
        if(!name.endsWith(".jar") || name.startsWith(".") || name.contains("/") || name.contains("\\") || name.contains(":"))
            throw new IOException("Unexpected file name");
        File part=new File(folder,"."+name+".part"),target=new File(folder,name);
        HttpURLConnection c=open(file.getString("url"));
        MessageDigest hash=MessageDigest.getInstance("SHA-512");
        try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(part)){
            byte[] buffer=new byte[65536];int n;long total=0;
            while((n=in.read(buffer))!=-1){
                if((total+=n)>200_000_000) throw new IOException("File is too large");
                hash.update(buffer,0,n);out.write(buffer,0,n);
            }
            StringBuilder hex=new StringBuilder();
            for(byte b:hash.digest()) hex.append(String.format(Locale.ROOT,"%02x",b));
            if(!hex.toString().equalsIgnoreCase(file.getJSONObject("hashes").getString("sha512"))) throw new IOException("Download was damaged. Try again");
        }catch(Exception e){part.delete();throw e;}
        finally{c.disconnect();}
        // Two copies of one mod stop Fabric from starting, so replace the older file.
        String id=describe(part).id;
        if(id!=null) for(Installed old:list(folder)) if(id.equals(old.id)) old.file.delete();
        Files.move(part.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);
        return added+1;
    }
    private static Installed describe(File file){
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
    static boolean toggle(Installed mod){
        String name=mod.file.getName();
        File other=new File(mod.file.getParentFile(),mod.enabled?name+".disabled":name.substring(0,name.length()-9));
        return !other.exists() && mod.file.renameTo(other);
    }
}
