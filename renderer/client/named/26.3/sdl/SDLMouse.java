package org.lwjgl.sdl;

import java.nio.FloatBuffer;
import static org.lwjgl.glfw.GLFW.*;

public final class SDLMouse {
    static float x,y;
    public static int SDL_GetMouseState(FloatBuffer outX,FloatBuffer outY){
        if(outX!=null) outX.put(outX.position(),x);
        if(outY!=null) outY.put(outY.position(),y);
        return SDLEvents.buttons;
    }
    public static int SDL_GetGlobalMouseState(FloatBuffer outX,FloatBuffer outY){return SDL_GetMouseState(outX,outY);}
    public static void SDL_WarpMouseInWindow(long window,float toX,float toY){x=toX;y=toY;}
    // ClientPlatform sees this mode and tells Android to lock the mouse.
    private static boolean locked;
    public static boolean SDL_GetWindowRelativeMouseMode(long window){return locked;}
    public static boolean SDL_HasMouse(){return true;}
    public static long SDL_GetMouseFocus(){return SDLVideo.window;}
    public static boolean SDL_SetWindowRelativeMouseMode(long window,boolean relative){
        locked=relative;
        glfwSetInputMode(window,GLFW_CURSOR,relative?GLFW_CURSOR_DISABLED:GLFW_CURSOR_NORMAL);
        return true;
    }
    // Since 26.4, for playing with the keys alone. Android shows its own pointer.
    public static boolean SDL_HideCursor(){return true;}
    public static boolean SDL_ShowCursor(){return true;}
    public static long SDL_GetDefaultCursor(){return 1;}
    public static long SDL_CreateSystemCursor(int shape){return shape+2;}
    public static void SDL_DestroyCursor(long cursor){}
    public static long SDL_GetCursor(){return 1;}
    public static boolean SDL_CursorVisible(){return !locked;}
    public static boolean SDL_SetCursor(long cursor){return true;}
    public static final int SDL_BUTTON_LMASK=1,SDL_BUTTON_MMASK=2,SDL_BUTTON_RMASK=4,SDL_BUTTON_X1MASK=8,SDL_BUTTON_X2MASK=16;
    public static boolean SDL_CaptureMouse(boolean on){return true;}
    public static long SDL_CreateColorCursor(SDL_Surface picture,int x,int y){return 1;}
}
