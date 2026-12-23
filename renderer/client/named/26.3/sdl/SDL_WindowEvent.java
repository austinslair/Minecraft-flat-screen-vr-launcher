package org.lwjgl.sdl;

public final class SDL_WindowEvent {
    private final SDL_Event e;
    SDL_WindowEvent(SDL_Event e){this.e=e;}
    public int data1(){return e.a;}
    public int data2(){return e.b;}
}
