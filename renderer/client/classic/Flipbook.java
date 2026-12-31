package dev.voxyquest.vivecraft;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.WeakHashMap;
import dev.voxyquest.runtime.Gles;
import net.minecraft.class_1011;
import static org.lwjgl.opengl.GL11.*;

/**
 * Water, lava, fire and everything else that moves on an atlas. Until 1.21.4 the CPU mixes each of
 * these pictures and uploads it in every size, twenty times a second, which took a tenth of the
 * render thread. The frames never change. So each goes to the GPU once, and the GPU copies and
 * mixes them there, with one draw for each size of the atlas.
 */
public final class Flipbook {
    private static final int WORDS=9,SIDE=1024,MOST=4096;
    private static boolean off=Boolean.getBoolean("voxy.mixOnCpu");
    /** Where the frames of one picture are. */
    private record Strip(Page page,int[] at,java.util.BitSet there){}
    private static final class Page {
        final int id,side,levels;
        final java.util.HashMap<Integer,int[]> rows=new java.util.HashMap<>(); // By height: x and y of the next one.
        int bottom;
        Page(int id,int side,int levels){this.id=id;this.side=side;this.levels=levels;}
        int[] places(int count,int w,int h){
            int[] at=new int[count],row=rows.getOrDefault(h,new int[]{side,0});
            int x=row[0],y=row[1],end=bottom;
            for(int i=0;i<count;i++){
                if(x+w>side){
                    if(w>side || end+h>side) return null;
                    x=0;y=end;end+=h;
                }
                at[i]=x|y<<16;
                x+=w;
            }
            bottom=end;
            rows.put(h,new int[]{x,y});
            return at;
        }
    }
    private static final class Book {
        final Object list;
        final IdentityHashMap<Object,Strip> strips=new IdentityHashMap<>();
        final ArrayList<Page> pages=new ArrayList<>();
        Book(Object list){this.list=list;}
    }
    private static final WeakHashMap<Object,Book> books=new WeakHashMap<>();
    private static Book book;
    private static Page page;
    private static int atlas,count;
    private static int[] data=new int[64*WORDS];
    private Flipbook(){}

    /** The atlas starts to paint. Its list is a new one after the resource packs have changed. */
    public static void begin(java.util.List<?> list,Object of,int texture){
        if(off) return;
        book=books.get(of);
        if(book==null || book.list!=list){
            if(book!=null) for(var old:book.pages) glDeleteTextures(old.id);
            books.put(of,book=new Book(list));
        }
        atlas=texture;
    }
    public static void end(){
        flush();
        book=null;
    }
    /** One frame of a picture. False leaves it to the game. */
    public static boolean frame(Object of,class_1011[] own,int w,int h,int x,int y,int fromX,int fromY,class_1011[] images){
        if(book==null || images!=own || w<=0 || h<=0) return false;
        int columns=own[0].method_4307()/w,index=fromY/h*columns+fromX/w;
        return put(of,own,w,h,columns,x,y,index,index,1);
    }
    /** A picture between two of its frames. */
    public static boolean mix(Object of,class_1011[] own,int w,int h,int columns,int x,int y,int a,int b,int age,int time){
        if(book==null || w<=0 || h<=0) return false;
        return a==b || put(of,own,w,h,columns,x,y,a,b,1-(float)age/time);
    }
    private static boolean put(Object of,class_1011[] own,int w,int h,int columns,int x,int y,int a,int b,float mix){
        var strip=book.strips.get(of);
        if(strip==null) book.strips.put(of,strip=strip(own,w,h));
        if(strip.page==null || a>=strip.at.length || b>=strip.at.length) return false;
        store(strip,own,w,h,columns,a);
        if(b!=a) store(strip,own,w,h,columns,b);
        if(page!=strip.page) flush();
        page=strip.page;
        if((count+1)*WORDS>data.length) data=java.util.Arrays.copyOf(data,data.length*2);
        int i=count++*WORDS;
        data[i++]=x;data[i++]=y;data[i++]=w;data[i++]=h;
        data[i++]=strip.at[a]&0xffff;data[i++]=strip.at[a]>>>16;
        data[i++]=strip.at[b]&0xffff;data[i++]=strip.at[b]>>>16;
        data[i]=Float.floatToRawIntBits(mix);
        return true;
    }
    private static Strip strip(class_1011[] own,int w,int h){
        int frames=(own[0].method_4307()/w)*(own[0].method_4323()/h),levels=own.length;
        // Every size of a frame has to begin on a whole pixel.
        if(frames>0 && (w&(1<<levels-1)-1)==0 && (h&(1<<levels-1)-1)==0){
            for(var known:book.pages) if(known.levels==levels){
                var at=known.places(frames,w,h);
                if(at!=null) return new Strip(known,at,new java.util.BitSet());
            }
            int side=SIDE;
            while(side<MOST && (side/w)*(side/h)<frames) side*=2;
            if((side/w)*(side/h)>=frames){
                int id=Gles.flipbookPage(side,levels);
                if(id!=0){
                    var fresh=new Page(id,side,levels);
                    book.pages.add(fresh);
                    return new Strip(fresh,fresh.places(frames,w,h),new java.util.BitSet());
                }
            }
        }
        return new Strip(null,null,null);
    }
    private static void store(Strip strip,class_1011[] own,int w,int h,int columns,int index){
        if(strip.there.get(index)) return;
        strip.there.set(index);
        int old=glGetInteger(GL_TEXTURE_BINDING_2D),x=strip.at[index]&0xffff,y=strip.at[index]>>>16;
        glBindTexture(GL_TEXTURE_2D,strip.page.id);
        for(int i=0;i<own.length;i++)
            own[i].method_4312(i,x>>i,y>>i,index%columns*w>>i,index/columns*h>>i,w>>i,h>>i,own.length>1,false);
        glBindTexture(GL_TEXTURE_2D,old);
    }
    private static void flush(){
        if(count>0 && !Gles.flipbook(atlas,page.id,page.levels,data,count)){
            off=true; // The next frame of each picture comes from the CPU again.
            System.err.println("VoxyClient textures: the GPU cannot paint this atlas");
        }
        count=0;
        page=null;
    }
}
