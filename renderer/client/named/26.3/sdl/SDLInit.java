package org.lwjgl.sdl;

import static org.lwjgl.glfw.GLFW.*;

/** ClientEntry already chose the event-only window system. */
public final class SDLInit {
    public static boolean SDL_Init(int flags){return glfwInit() || SDLError.fail("GLFW event initialization failed");}
    public static void SDL_Quit(){glfwTerminate();}
    public static boolean SDL_SetAppMetadataProperty(CharSequence name,CharSequence value){return true;}
}
