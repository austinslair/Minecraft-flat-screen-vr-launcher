package org.lwjgl.sdl;

public final class SDL_Surface {
    private final int w,h;
    SDL_Surface(int w,int h){this.w=w;this.h=h;}
    public int w(){return w;}
    public int h(){return h;}
}
