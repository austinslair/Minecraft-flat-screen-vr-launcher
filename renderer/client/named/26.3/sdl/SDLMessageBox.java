package org.lwjgl.sdl;

/** The launcher shows the end of the log after the game stopped. */
public final class SDLMessageBox {
    public static boolean SDL_ShowSimpleMessageBox(int flags,CharSequence title,CharSequence message,long window){
        System.err.println(title+": "+message);
        return true;
    }
}
