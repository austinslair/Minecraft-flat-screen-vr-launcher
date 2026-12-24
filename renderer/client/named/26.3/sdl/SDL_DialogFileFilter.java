package org.lwjgl.sdl;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryStack;

/** Which kinds of files to show. Android's window shows all of them. */
public final class SDL_DialogFileFilter {
    public static SDL_DialogFileFilter malloc(){return new SDL_DialogFileFilter();}
    public static SDL_DialogFileFilter calloc(){return new SDL_DialogFileFilter();}
    public static SDL_DialogFileFilter malloc(MemoryStack ignored){return new SDL_DialogFileFilter();}
    public static SDL_DialogFileFilter calloc(MemoryStack ignored){return new SDL_DialogFileFilter();}
    public static Buffer malloc(int count){return new Buffer(count);}
    public static Buffer calloc(int count){return new Buffer(count);}
    public static Buffer malloc(int count,MemoryStack ignored){return new Buffer(count);}
    public static Buffer calloc(int count,MemoryStack ignored){return new Buffer(count);}
    public SDL_DialogFileFilter name(ByteBuffer ignored){return this;}
    public SDL_DialogFileFilter pattern(ByteBuffer ignored){return this;}
    public SDL_DialogFileFilter set(ByteBuffer name,ByteBuffer pattern){return this;}
    public void free(){}
    public void close(){}
    public static final class Buffer {
        private final SDL_DialogFileFilter[] all;
        private Buffer(int count){all=new SDL_DialogFileFilter[count];java.util.Arrays.setAll(all,i->new SDL_DialogFileFilter());}
        public SDL_DialogFileFilter get(int at){return all[at];}
        public Buffer put(int at,SDL_DialogFileFilter one){return this;}
        public Buffer position(int ignored){return this;}
        public Buffer name(ByteBuffer ignored){return this;}
        public Buffer pattern(ByteBuffer ignored){return this;}
        public Buffer flip(){return this;}
        public int remaining(){return all.length;}
        public void free(){}
        public void close(){}
    }
}
