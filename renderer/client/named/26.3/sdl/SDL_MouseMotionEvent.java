package org.lwjgl.sdl;

public final class SDL_MouseMotionEvent {
    private final SDL_Event e;
    SDL_MouseMotionEvent(SDL_Event e){this.e=e;}
    public float x(){return e.x;}
    public float y(){return e.y;}
    public float xrel(){return e.dx;}
    public float yrel(){return e.dy;}
    public int which(){return 1;}
    public SDL_MouseMotionEvent x(float to){e.x=to;return this;}
    public SDL_MouseMotionEvent y(float to){e.y=to;return this;}
}
