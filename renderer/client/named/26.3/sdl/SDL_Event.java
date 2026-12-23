package org.lwjgl.sdl;

/** One event of the game window. See SDLEvents. The parts only read from it. */
public final class SDL_Event implements AutoCloseable {
    int type,a,b,c;
    boolean repeat;
    float x,y,dx,dy;
    String text;
    SDL_Event(){}
    SDL_Event(int type){this.type=type;}
    void set(SDL_Event e){
        type=e.type;a=e.a;b=e.b;c=e.c;repeat=e.repeat;
        x=e.x;y=e.y;dx=e.dx;dy=e.dy;text=e.text;
    }
    public static SDL_Event malloc(){return new SDL_Event();}
    public int type(){return type;}
    public SDL_KeyboardEvent key(){return new SDL_KeyboardEvent(this);}
    public SDL_TextInputEvent text(){return new SDL_TextInputEvent(this);}
    public SDL_TextEditingEvent edit(){return new SDL_TextEditingEvent(this);}
    public SDL_MouseMotionEvent motion(){return new SDL_MouseMotionEvent(this);}
    public SDL_MouseButtonEvent button(){return new SDL_MouseButtonEvent(this);}
    public SDL_MouseWheelEvent wheel(){return new SDL_MouseWheelEvent(this);}
    public SDL_DropEvent drop(){return new SDL_DropEvent(this);}
    public SDL_WindowEvent window(){return new SDL_WindowEvent(this);}
    public SDL_DisplayEvent display(){return new SDL_DisplayEvent();}
    @Override public void close(){}
}
