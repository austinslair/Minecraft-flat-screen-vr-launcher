package dev.voxyquest.runtime;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** The server list Minecraft itself uses, and what a server says about itself. */
final class Servers {
    static final class Status {
        String online,about="",icon; // No online text means no answer.
        long delay,at=System.currentTimeMillis();
    }
    private static final Pattern ADDRESS=Pattern.compile("([A-Za-z0-9][A-Za-z0-9._-]{0,250})(?::([0-9]{1,5}))?");
    private Servers(){}
    static boolean valid(String address){
        Matcher m=ADDRESS.matcher(address);
        return m.matches() && (m.group(2)==null || Integer.parseInt(m.group(2))>0 && Integer.parseInt(m.group(2))<65536);
    }
    private static File file(File game){return new File(game,"servers.dat");}
    private static Nbt.Group all(File game) throws IOException {return file(game).isFile()?Nbt.read(file(game)):new Nbt.Group();}
    /** Name, address and icon of every server the player sees in the game. */
    static List<String[]> list(File game){
        List<String[]> out=new ArrayList<>();
        try{
            Object list=all(game).get("servers");
            if(list instanceof Nbt.Items) for(Object o:(Nbt.Items)list) if(o instanceof Nbt.Group && ((Nbt.Group)o).number("hidden",0)==0){
                Nbt.Group s=(Nbt.Group)o;
                out.add(new String[]{s.text("name"),s.text("ip"),s.text("icon")});
            }
        }catch(IOException | RuntimeException damaged){}
        return out;
    }
    /** Add a server, change the one at the old address or, without a new address, remove it. */
    static void put(File game,String old,String name,String address) throws IOException {
        Nbt.Group root=all(game);
        Object have=root.get("servers");
        Nbt.Items list=have instanceof Nbt.Items && ((Nbt.Items)have).type==10?(Nbt.Items)have:new Nbt.Items(10);
        root.put("servers",list);
        Nbt.Group mine=null;
        for(Object o:list) if(mine==null && old!=null && old.equals(((Nbt.Group)o).text("ip")) && ((Nbt.Group)o).number("hidden",0)==0) mine=(Nbt.Group)o;
        if(address==null){
            for(int i=0;i<list.size();i++) if(list.get(i)==mine){list.remove(i);break;}
        }else{
            if(mine==null){mine=new Nbt.Group();mine.put("hidden",(byte)0);list.add(mine);}
            if(!address.equals(mine.text("ip"))) mine.remove("icon");
            mine.put("name",name);mine.put("ip",address);
        }
        if(!game.isDirectory() && !game.mkdirs()) throw new IOException("Could not create the folder");
        Nbt.write(root,file(game));
    }

    // ---- The question every server answers, as Minecraft's own list asks it
    private static void number(OutputStream out,int n) throws IOException {
        while((n&~127)!=0){out.write(n&127|128);n>>>=7;}
        out.write(n);
    }
    private static int number(InputStream in) throws IOException {
        int n=0;
        for(int i=0;i<5;i++){
            int b=in.read();
            if(b<0) throw new EOFException();
            n|=(b&127)<<7*i;
            if((b&128)==0) return n;
        }
        throw new IOException("Unexpected answer");
    }
    static Status ask(String address){
        Status s=new Status();
        Matcher m=ADDRESS.matcher(address);
        if(!m.matches()) return s;
        int port=m.group(2)==null?25565:Integer.parseInt(m.group(2));
        try(Socket socket=new Socket()){
            socket.setSoTimeout(5000);
            socket.connect(new InetSocketAddress(m.group(1),port),5000);
            long start=System.nanoTime();
            byte[] host=m.group(1).getBytes("UTF-8");
            ByteArrayOutputStream hello=new ByteArrayOutputStream();
            hello.write(0);number(hello,-1);number(hello,host.length);hello.write(host);hello.write(port>>8);hello.write(port);hello.write(1);
            ByteArrayOutputStream all=new ByteArrayOutputStream();
            number(all,hello.size());hello.writeTo(all);all.write(1);all.write(0);
            socket.getOutputStream().write(all.toByteArray());
            DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            number(in);
            if(number(in)!=0) return s;
            int size=number(in);
            s.delay=(System.nanoTime()-start)/1000000;
            if(size<0 || size>1_000_000) return s;
            byte[] text=new byte[size];
            in.readFully(text);
            JSONObject o=new JSONObject(new String(text,"UTF-8"));
            StringBuilder about=new StringBuilder();
            plain(o.opt("description"),about,0);
            s.about=about.toString().replaceAll("\u00a7.","").replaceAll("\\s+"," ").trim();
            s.icon=o.optString("favicon",null);
            JSONObject players=o.optJSONObject("players");
            s.online=players==null?"Online":players.optInt("online")+" of "+players.optInt("max")+" players";
        }catch(IOException | JSONException | RuntimeException silent){}
        return s;
    }
    /** Minecraft text can be a string, a list or an object with more inside. */
    private static void plain(Object o,StringBuilder out,int depth){
        if(depth>12 || out.length()>400) return;
        if(o instanceof String) out.append(o);
        else if(o instanceof JSONArray) for(int i=0;i<((JSONArray)o).length();i++) plain(((JSONArray)o).opt(i),out,depth+1);
        else if(o instanceof JSONObject){out.append(((JSONObject)o).optString("text"));plain(((JSONObject)o).opt("extra"),out,depth+1);}
    }
}
