package dev.voxyquest.runtime;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Minecraft's data files. What is not understood is kept as it was. */
final class Nbt {
    /** A list knows the type of its entries, even when it is empty. */
    static final class Items extends ArrayList<Object> {
        byte type;
        Items(int type){this.type=(byte)type;}
    }
    static final class Group extends LinkedHashMap<String,Object> {
        Group group(String key){Object o=get(key);return o instanceof Group?(Group)o:new Group();}
        String text(String key){Object o=get(key);return o instanceof String?(String)o:"";}
        int number(String key,int none){Object o=get(key);return o instanceof Number?((Number)o).intValue():none;}
    }
    private Nbt(){}
    static Group read(File file) throws IOException {
        try(PushbackInputStream in=new PushbackInputStream(new BufferedInputStream(new FileInputStream(file)),2)){
            int a=in.read(),b=in.read();
            if(a<0 || b<0) throw new IOException("Empty file");
            in.unread(b);in.unread(a);
            DataInputStream data=new DataInputStream(new BufferedInputStream(a==0x1f && b==0x8b?new GZIPInputStream(in):in));
            if(data.readByte()!=10) throw new IOException("Not a Minecraft data file");
            data.readUTF();
            return (Group)value(data,10,0);
        }
    }
    private static int length(DataInputStream in) throws IOException {
        int n=in.readInt();
        if(n<0 || n>20_000_000) throw new IOException("Damaged data file");
        return n;
    }
    private static Object value(DataInputStream in,int type,int depth) throws IOException {
        if(depth>64) throw new IOException("Damaged data file");
        switch(type){
            case 1:return in.readByte();
            case 2:return in.readShort();
            case 3:return in.readInt();
            case 4:return in.readLong();
            case 5:return in.readFloat();
            case 6:return in.readDouble();
            case 7:{byte[] a=new byte[length(in)];in.readFully(a);return a;}
            case 8:return in.readUTF();
            case 9:{
                Items list=new Items(in.readByte());
                int n=length(in);
                if(n>0 && list.type==0) throw new IOException("Damaged data file");
                for(int i=0;i<n;i++) list.add(value(in,list.type,depth+1));
                return list;
            }
            case 10:{
                Group group=new Group();
                for(byte next;(next=in.readByte())!=0;){
                    String name=in.readUTF();
                    group.put(name,value(in,next,depth+1));
                }
                return group;
            }
            case 11:{int[] a=new int[length(in)];for(int i=0;i<a.length;i++) a[i]=in.readInt();return a;}
            case 12:{long[] a=new long[length(in)];for(int i=0;i<a.length;i++) a[i]=in.readLong();return a;}
            default:throw new IOException("Damaged data file");
        }
    }
    static void write(Group root,File file) throws IOException {
        File part=new File(file.getPath()+".part");
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(part)))){
            out.writeByte(10);out.writeUTF("");
            value(out,root);
        }catch(IOException e){part.delete();throw e;}
        if(!part.renameTo(file)){part.delete();throw new IOException("Could not save "+file.getName());}
    }
    private static int type(Object o){
        return o instanceof Byte?1:o instanceof Short?2:o instanceof Integer?3:o instanceof Long?4:o instanceof Float?5:o instanceof Double?6:
            o instanceof byte[]?7:o instanceof String?8:o instanceof Items?9:o instanceof Group?10:o instanceof int[]?11:12;
    }
    private static void value(DataOutputStream out,Object o) throws IOException {
        switch(type(o)){
            case 1:out.writeByte((Byte)o);break;
            case 2:out.writeShort((Short)o);break;
            case 3:out.writeInt((Integer)o);break;
            case 4:out.writeLong((Long)o);break;
            case 5:out.writeFloat((Float)o);break;
            case 6:out.writeDouble((Double)o);break;
            case 7:out.writeInt(((byte[])o).length);out.write((byte[])o);break;
            case 8:out.writeUTF((String)o);break;
            case 9:{
                Items list=(Items)o;
                out.writeByte(list.type);out.writeInt(list.size());
                for(Object item:list) value(out,item);
                break;
            }
            case 10:
                for(Map.Entry<String,Object> e:((Group)o).entrySet()){
                    out.writeByte(type(e.getValue()));out.writeUTF(e.getKey());
                    value(out,e.getValue());
                }
                out.writeByte(0);
                break;
            case 11:out.writeInt(((int[])o).length);for(int n:(int[])o) out.writeInt(n);break;
            default:out.writeInt(((long[])o).length);for(long n:(long[])o) out.writeLong(n);
        }
    }
}
