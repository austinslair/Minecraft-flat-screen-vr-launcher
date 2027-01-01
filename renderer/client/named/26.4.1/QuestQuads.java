package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import java.nio.ByteBuffer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.lwjgl.system.MemoryUtil;

/**
 * Since 26.4 a chunk section lists its sides, and the shader looks up their corners in a buffer.
 * A mobile GPU is faster with plain corners, and all that Voxy GLES does with sections needs them.
 * ClientPlatform puts these in place of what SectionBufferBuilder and MeshData do.
 */
public final class QuestQuads {
    public static final int CORNER=28;
    /** Brightness has one byte and light has two for each corner, the first corner lowest. */
    public static void add(ByteBufferBuilder buffer,BakedQuad quad,float x,float y,float z,int color,int brightness,long light){
        long to=buffer.reserve(CORNER*4);
        int r=color>>16&255,g=color>>8&255,b=color&255;
        for(int i=0;i<4;i++,to+=CORNER){
            var at=quad.position(i);
            MemoryUtil.memPutFloat(to,x+at.x());
            MemoryUtil.memPutFloat(to+4,y+at.y());
            MemoryUtil.memPutFloat(to+8,z+at.z());
            int shade=brightness>>>i*8&255,l=(int)(light>>>i*16);
            MemoryUtil.memPutInt(to+12,0xff000000|scaled(b,shade)<<16|scaled(g,shade)<<8|scaled(r,shade));
            MemoryUtil.memPutLong(to+16,quad.packedUV(i));
            MemoryUtil.memPutInt(to+24,l&255|(l&0xff00)<<8);
        }
    }
    /** For one side of a block that a mod made. ClientPlatform writes its corners one by one. */
    public static long room(ByteBufferBuilder buffer){return buffer.reserve(CORNER*4);}
    /** Here each corner has a colour of its own as well, and may be see-through. */
    public static void corner(long to,int i,float x,float y,float z,float u,float v,int own,int color,int brightness,long light){
        to+=i*CORNER;
        MemoryUtil.memPutFloat(to,x);MemoryUtil.memPutFloat(to+4,y);MemoryUtil.memPutFloat(to+8,z);
        int shade=brightness>>>i*8&255,l=(int)(light>>>i*16);
        int r=scaled(color>>16&255,own>>16&255),g=scaled(color>>8&255,own>>8&255),b=scaled(color&255,own&255),a=scaled(color>>>24,own>>>24);
        MemoryUtil.memPutInt(to+12,a<<24|scaled(b,shade)<<16|scaled(g,shade)<<8|scaled(r,shade));
        MemoryUtil.memPutFloat(to+16,u);MemoryUtil.memPutFloat(to+20,v);
        MemoryUtil.memPutInt(to+24,l&255|(l&0xff00)<<8);
    }
    private static int scaled(int a,int b){return (a*b+127)/255;}
    /** The middle of every side, for sorting what is see-through. */
    public static void middles(ByteBuffer vertices,int count,CompactVectorArray out,int first){
        long from=MemoryUtil.memAddress(vertices);
        for(int i=0;i<count/4;i++,from+=CORNER*4){
            long other=from+CORNER*2;
            out.set(first+i,(MemoryUtil.memGetFloat(from)+MemoryUtil.memGetFloat(other))/2,
                (MemoryUtil.memGetFloat(from+4)+MemoryUtil.memGetFloat(other+4))/2,(MemoryUtil.memGetFloat(from+8)+MemoryUtil.memGetFloat(other+8))/2);
        }
    }
    private QuestQuads(){}
}
