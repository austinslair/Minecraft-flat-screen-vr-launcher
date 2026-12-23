package org.lwjgl.sdl;

public final class SDLError {
    static String last="";
    static boolean fail(String why){last=why;return false;}
    public static String SDL_GetError(){return last;}
}
