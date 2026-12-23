package org.lwjgl.sdl;

public final class SDL_KeyboardEvent {
    private final SDL_Event e;
    SDL_KeyboardEvent(SDL_Event e){this.e=e;}
    public int type(){return e.type();}
    public int scancode(){return e.a;}
    public int key(){return e.b;}
    public short mod(){return (short)e.c;}
    public boolean repeat(){return e.repeat;}
}
