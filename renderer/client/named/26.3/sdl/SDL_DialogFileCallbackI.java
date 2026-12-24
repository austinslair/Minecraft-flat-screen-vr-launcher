package org.lwjgl.sdl;

@FunctionalInterface public interface SDL_DialogFileCallbackI {
    /** The list holds the addresses of the paths. It is 0 after an error, and empty when nothing was picked. */
    void invoke(long userdata,long filelist,int filter);
}
