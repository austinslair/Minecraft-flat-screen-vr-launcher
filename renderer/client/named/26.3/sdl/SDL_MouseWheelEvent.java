package org.lwjgl.sdl;

public final class SDL_MouseWheelEvent {
    private final SDL_Event e;
    SDL_MouseWheelEvent(SDL_Event e){this.e=e;}
    public float x(){return e.x;}
    public float y(){return e.y;}
    public int which(){return 1;}
}
