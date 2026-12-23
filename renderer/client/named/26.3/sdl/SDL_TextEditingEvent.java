package org.lwjgl.sdl;

public final class SDL_TextEditingEvent {
    private final SDL_Event e;
    SDL_TextEditingEvent(SDL_Event e){this.e=e;}
    public String textString(){return e.text;}
    public int start(){return e.a;}
    public int length(){return e.b;}
}
