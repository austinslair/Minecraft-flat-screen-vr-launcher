package org.lwjgl.sdl;

public final class SDL_LogOutputFunction implements SDL_LogOutputFunctionI {
    public static SDL_LogOutputFunction create(SDL_LogOutputFunctionI ignored){return new SDL_LogOutputFunction();}
    @Override public void invoke(long userdata,int category,int priority,long message){}
}
