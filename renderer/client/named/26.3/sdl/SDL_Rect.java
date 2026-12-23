package org.lwjgl.sdl;

import org.lwjgl.system.MemoryStack;

public final class SDL_Rect {
    int x,y,w,h;
    public static SDL_Rect malloc(MemoryStack ignored){return new SDL_Rect();}
    public static Buffer malloc(int count,MemoryStack ignored){return new Buffer();}
    public int x(){return x;}
    public int y(){return y;}
    public int w(){return w;}
    public int h(){return h;}
    /** Where text is written. Android puts its keyboard where it wants. */
    public static final class Buffer {
        public Buffer x(int ignored){return this;}
        public Buffer y(int ignored){return this;}
        public Buffer w(int ignored){return this;}
        public Buffer h(int ignored){return this;}
    }
}
