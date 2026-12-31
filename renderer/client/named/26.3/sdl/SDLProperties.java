package org.lwjgl.sdl;

/** Mods ask it for the window's handle in Windows, macOS or X11, which there is none of here. */
public final class SDLProperties {
    public static long SDL_GetPointerProperty(int of,CharSequence name,long otherwise){return otherwise;}
}
