package org.lwjgl.sdl;

public class SDL_DialogFileCallback implements SDL_DialogFileCallbackI {
    private final SDL_DialogFileCallbackI then;
    private SDL_DialogFileCallback(SDL_DialogFileCallbackI then){this.then=then;}
    public static SDL_DialogFileCallback create(SDL_DialogFileCallbackI then){return new SDL_DialogFileCallback(then);}
    @Override public void invoke(long userdata,long filelist,int filter){then.invoke(userdata,filelist,filter);}
    public void free(){}
    public void close(){}
}
