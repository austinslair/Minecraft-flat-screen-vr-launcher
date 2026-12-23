package org.lwjgl.sdl;

import org.lwjgl.system.MemoryStack;

/** There is one: the size of the window. */
public final class SDL_DisplayMode {
    private SDL_DisplayMode(){}
    public static SDL_DisplayMode create(long ignored){return new SDL_DisplayMode();}
    public static SDL_DisplayMode malloc(MemoryStack ignored){return new SDL_DisplayMode();}
    public int format(){return 0;}
    public int w(){return SDLVideo.size(true);}
    public int h(){return SDLVideo.size(false);}
    public float refresh_rate(){return 60;}
}
