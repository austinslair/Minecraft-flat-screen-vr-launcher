package org.lwjgl.sdl;

import static org.lwjgl.glfw.GLFW.*;

/** ClientEntry already chose the event-only window system. */
public final class SDLInit {
    public static boolean SDL_Init(int flags){return glfwInit() || SDLError.fail("GLFW event initialization failed");}
    public static void SDL_Quit(){glfwTerminate();}
    public static boolean SDL_SetAppMetadataProperty(CharSequence name,CharSequence value){return true;}
    // Mods ask for single parts. There are no game controllers, vibration, camera or sound of SDL's here.
    public static boolean SDL_InitSubSystem(int flags){return (flags&~(0x20|0x4000))==0 || SDLError.fail("Not on this device");}
    public static void SDL_QuitSubSystem(int flags){}
}
