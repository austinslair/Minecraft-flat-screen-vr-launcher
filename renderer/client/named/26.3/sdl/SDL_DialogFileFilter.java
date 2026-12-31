package org.lwjgl.sdl;

import java.nio.ByteBuffer;
import org.lwjgl.system.*;

/** Which kinds of files to show, two addresses each. Android's window shows all of them. */
public final class SDL_DialogFileFilter extends Struct<SDL_DialogFileFilter> implements NativeResource {
    public static final int SIZEOF=16,ALIGNOF=8;
    private SDL_DialogFileFilter(long at,ByteBuffer keeper){super(at,keeper);}
    @Override protected SDL_DialogFileFilter create(long at,ByteBuffer keeper){return new SDL_DialogFileFilter(at,keeper);}
    @Override public int sizeof(){return SIZEOF;}
    public static SDL_DialogFileFilter create(long at){return new SDL_DialogFileFilter(at,null);}
    public static SDL_DialogFileFilter malloc(){return calloc();}
    public static SDL_DialogFileFilter calloc(){return create(MemoryUtil.nmemCallocChecked(1,SIZEOF));}
    public static SDL_DialogFileFilter malloc(MemoryStack stack){return calloc(stack);}
    public static SDL_DialogFileFilter calloc(MemoryStack stack){return create(stack.ncalloc(ALIGNOF,1,SIZEOF));}
    public static Buffer malloc(int count){return calloc(count);}
    public static Buffer calloc(int count){return new Buffer(MemoryUtil.nmemCallocChecked(count,SIZEOF),count);}
    public static Buffer malloc(int count,MemoryStack stack){return calloc(count,stack);}
    public static Buffer calloc(int count,MemoryStack stack){return new Buffer(stack.ncalloc(ALIGNOF,count,SIZEOF),count);}
    public static Buffer create(long at,int count){return new Buffer(at,count);}
    private static void put(long at,ByteBuffer text){MemoryUtil.memPutAddress(at,MemoryUtil.memAddressSafe(text));}
    private static ByteBuffer text(long at){return MemoryUtil.memByteBufferNT1Safe(MemoryUtil.memGetAddress(at));}
    public ByteBuffer name(){return text(address());}
    public ByteBuffer pattern(){return text(address()+8);}
    public String nameString(){return MemoryUtil.memUTF8Safe(MemoryUtil.memGetAddress(address()));}
    public String patternString(){return MemoryUtil.memUTF8Safe(MemoryUtil.memGetAddress(address()+8));}
    public SDL_DialogFileFilter name(ByteBuffer text){put(address(),text);return this;}
    public SDL_DialogFileFilter pattern(ByteBuffer text){put(address()+8,text);return this;}
    public SDL_DialogFileFilter set(ByteBuffer name,ByteBuffer pattern){return name(name).pattern(pattern);}
    public static final class Buffer extends StructBuffer<SDL_DialogFileFilter,Buffer> implements NativeResource {
        private static final SDL_DialogFileFilter MAKER=new SDL_DialogFileFilter(-1,null);
        private Buffer(long at,int count){super(at,null,-1,0,count,count);}
        @Override protected Buffer self(){return this;}
        @Override protected SDL_DialogFileFilter getElementFactory(){return MAKER;}
        public ByteBuffer name(){return text(address());}
        public ByteBuffer pattern(){return text(address()+8);}
        public Buffer name(ByteBuffer text){SDL_DialogFileFilter.put(address(),text);return this;}
        public Buffer pattern(ByteBuffer text){SDL_DialogFileFilter.put(address()+8,text);return this;}
    }
}
