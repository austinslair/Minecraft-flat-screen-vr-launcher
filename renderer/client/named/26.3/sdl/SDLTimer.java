package org.lwjgl.sdl;

public final class SDLTimer {
    private static final long start=System.nanoTime();
    public static long SDL_GetTicksNS(){return System.nanoTime()-start;}
    public static long SDL_GetPerformanceCounter(){return System.nanoTime();}
    public static long SDL_GetPerformanceFrequency(){return 1_000_000_000;}
}
