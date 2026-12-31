package org.lwjgl.sdl;

import java.nio.IntBuffer;

/** Mods look for game controllers. Android would have to pass them on, so there are none. */
public final class SDLGamepad {
    public static boolean SDL_HasGamepad(){return false;}
    public static IntBuffer SDL_GetGamepads(){return null;}
    public static long SDL_OpenGamepad(int id){SDLError.fail("No game controller");return 0;}
    public static void SDL_CloseGamepad(long pad){}
    public static String SDL_GetGamepadName(long pad){return null;}
    public static int SDL_GetGamepadTypeForID(int id){return 0;}
    public static int SDL_GetGamepadButtonLabel(long pad,int button){return 0;}
    public static boolean SDL_GetGamepadButton(long pad,int button){return false;}
    public static short SDL_GetGamepadAxis(long pad,int axis){return 0;}
}
