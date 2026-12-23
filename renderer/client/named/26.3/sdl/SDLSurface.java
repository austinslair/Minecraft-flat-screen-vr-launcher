package org.lwjgl.sdl;

import java.nio.ByteBuffer;

/** Only for the icon of the window, which nobody sees here. */
public final class SDLSurface {
    public static SDL_Surface SDL_CreateSurfaceFrom(int width,int height,int format,ByteBuffer pixels,int pitch){return new SDL_Surface(width,height);}
    public static boolean SDL_AddSurfaceAlternateImage(SDL_Surface surface,SDL_Surface image){return true;}
    public static void SDL_DestroySurface(SDL_Surface surface){}
}
