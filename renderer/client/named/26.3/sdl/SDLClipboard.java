package org.lwjgl.sdl;

import dev.voxyquest.runtime.ClientPlatform;
import org.lwjgl.system.MemoryUtil;

public final class SDLClipboard {
    public static String SDL_GetClipboardText(){
        String text=ClientPlatform.glfwGetClipboardString(SDLVideo.window);
        return text==null?"":text;
    }
    public static boolean SDL_HasClipboardText(){return !SDL_GetClipboardText().isEmpty();}
    // Since 26.4. The bytes end with a zero, as for GLFW.
    public static boolean SDL_SetClipboardText(java.nio.ByteBuffer text){
        ClientPlatform.glfwSetClipboardString(SDLVideo.window,text);
        return true;
    }
    public static boolean SDL_SetClipboardText(CharSequence text){
        var bytes=MemoryUtil.memUTF8(text);
        try{ClientPlatform.glfwSetClipboardString(SDLVideo.window,bytes);}
        finally{MemoryUtil.memFree(bytes);}
        return true;
    }
}
