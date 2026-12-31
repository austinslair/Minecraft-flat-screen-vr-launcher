package org.lwjgl.sdl;

public final class SDL_MouseButtonEvent {
    private final SDL_Event e;
    SDL_MouseButtonEvent(SDL_Event e){this.e=e;}
    public byte button(){return (byte)e.a;}
    public int which(){return 1;}
    public float x(){return SDLMouse.x;}
    public float y(){return SDLMouse.y;}
}
