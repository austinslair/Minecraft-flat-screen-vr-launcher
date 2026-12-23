package org.lwjgl.sdl;

public final class SDLTimer {
    private static final long start=System.nanoTime();
    public static long SDL_GetTicksNS(){return System.nanoTime()-start;}
}
