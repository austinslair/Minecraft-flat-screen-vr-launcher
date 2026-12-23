package org.lwjgl.sdl;

public final class SDL_TextInputEvent {
    private final SDL_Event e;
    SDL_TextInputEvent(SDL_Event e){this.e=e;}
    public String textString(){return e.text;}
}
