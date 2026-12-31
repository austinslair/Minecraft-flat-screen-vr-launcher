package org.lwjgl.sdl;

public final class SDL_DropEvent {
    private final SDL_Event e;
    SDL_DropEvent(SDL_Event e){this.e=e;}
    public String dataString(){return e.text;}
    public float x(){return SDLMouse.x;}
    public float y(){return SDLMouse.y;}
}
