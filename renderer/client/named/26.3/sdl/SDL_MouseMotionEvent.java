package org.lwjgl.sdl;

public final class SDL_MouseMotionEvent {
    private final SDL_Event e;
    SDL_MouseMotionEvent(SDL_Event e){this.e=e;}
    public float x(){return e.x;}
    public float y(){return e.y;}
    public float xrel(){return e.dx;}
    public float yrel(){return e.dy;}
}
