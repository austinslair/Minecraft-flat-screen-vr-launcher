package org.lwjgl.sdl;

import dev.voxyquest.runtime.ClientPlatform;
import java.nio.IntBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;
import static org.lwjgl.glfw.GLFW.*;

/**
 * Minecraft 26.3 asks SDL for its window. This and the other classes in this directory answer
 * the few calls that it makes, with the event-only GLFW window of the older versions.
 */
public final class SDLVideo {
    static final int DISPLAY=1;
    static long window;
    static int size(boolean width){
        if(window==0) return width?1920:1080;
        int[] w={0},h={0};
        glfwGetWindowSize(window,w,h);
        return width?w[0]:h[0];
    }
    public static long SDL_CreateWindow(CharSequence title,int width,int height,long flags){
        try{window=ClientPlatform.create(width,height,title,0,0);}
        catch(Exception e){SDLError.fail(String.valueOf(e.getMessage()));return 0;}
        SDLEvents.listen(window);
        return window;
    }
    public static boolean SDL_GL_SetAttribute(int name,int value){return true;}
    public static void SDL_DestroyWindow(long handle){
        if(handle==0 || handle!=window) return;
        window=0;
        glfwDestroyWindow(handle);
    }
    public static String SDL_GetCurrentVideoDriver(){return "VoxyQuest";}
    public static IntBuffer SDL_GetDisplays(){
        var list=MemoryUtil.memAllocInt(1);
        list.put(0,DISPLAY);
        return list;
    }
    public static int SDL_GetPrimaryDisplay(){return DISPLAY;}
    public static int SDL_GetDisplayForWindow(long handle){return DISPLAY;}
    public static String SDL_GetDisplayName(int display){return "Quest";}
    public static boolean SDL_GetDisplayBounds(int display,SDL_Rect out){
        out.x=out.y=0;
        out.w=size(true);out.h=size(false);
        return true;
    }
    public static PointerBuffer SDL_GetFullscreenDisplayModes(int display){
        var list=MemoryUtil.memAllocPointer(1);
        list.put(0,DISPLAY);
        return list;
    }
    public static SDL_DisplayMode SDL_GetDesktopDisplayMode(int display){return SDL_DisplayMode.create(0);}
    public static SDL_DisplayMode SDL_GetCurrentDisplayMode(int display){return SDL_DisplayMode.create(0);}
    public static boolean SDL_GetClosestFullscreenDisplayMode(int display,int width,int height,float rate,boolean dense,SDL_DisplayMode out){return true;}
    public static SDL_DisplayMode SDL_GetWindowFullscreenMode(long handle){return null;}
    public static boolean SDL_SetWindowFullscreenMode(long handle,SDL_DisplayMode mode){return true;}
    // The window always fills its panel. The player changes the size of that.
    public static boolean SDL_SetWindowFullscreen(long handle,boolean full){return !full || SDLError.fail("The window already fills its panel");}
    public static boolean SDL_ShowWindow(long handle){return true;}
    public static long SDL_GetWindowFlags(long handle){return 0;}
    public static float SDL_GetWindowPixelDensity(long handle){return 1;}
    public static boolean SDL_GetWindowPosition(long handle,IntBuffer x,IntBuffer y){
        x.put(x.position(),0);y.put(y.position(),0);
        return true;
    }
    public static boolean SDL_SetWindowPosition(long handle,int x,int y){return true;}
    public static boolean SDL_GetWindowSizeInPixels(long handle,IntBuffer w,IntBuffer h){
        glfwGetFramebufferSize(handle,w,h);
        return true;
    }
    public static boolean SDL_SetWindowSize(long handle,int width,int height){glfwSetWindowSize(handle,width,height);return true;}
    public static boolean SDL_SetWindowMinimumSize(long handle,int width,int height){return true;}
    public static boolean SDL_SetWindowMaximumSize(long handle,int width,int height){return true;}
    public static boolean SDL_SetWindowBordered(long handle,boolean bordered){return true;}
    public static boolean SDL_SetWindowIcon(long handle,SDL_Surface icon){return true;}
    public static boolean SDL_SetWindowMouseGrab(long handle,boolean grab){return true;}
    public static boolean SDL_SetWindowTitle(long handle,CharSequence title){return true;}
    public static boolean SDL_RestoreWindow(long handle){return true;}
    public static boolean SDL_SyncWindow(long handle){return true;}
    // Only mods ask for the rest.
    public static boolean SDL_GetWindowSize(long handle,IntBuffer w,IntBuffer h){
        if(w!=null) w.put(w.position(),size(true));
        if(h!=null) h.put(h.position(),size(false));
        return true;
    }
    public static float SDL_GetWindowDisplayScale(long handle){return 1;}
    public static int SDL_GetWindowProperties(long handle){return 0;} // See SDLProperties.
    public static boolean SDL_SetWindowResizable(long handle,boolean on){return true;}
    public static boolean SDL_MaximizeWindow(long handle){return true;}
    public static boolean SDL_GL_SetSwapInterval(int frames){dev.voxyquest.runtime.Gles.swapInterval(frames==0?0:1);return true;}
    public static long SDL_GL_GetCurrentWindow(){return window;}
    public static long SDL_GL_GetCurrentContext(){return 1;} // There is always just the one.
}
