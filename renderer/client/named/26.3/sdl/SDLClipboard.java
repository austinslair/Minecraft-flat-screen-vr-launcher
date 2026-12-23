package org.lwjgl.sdl;

import dev.voxyquest.runtime.ClientPlatform;
import org.lwjgl.system.MemoryUtil;

public final class SDLClipboard {
    public static String SDL_GetClipboardText(){
        String text=ClientPlatform.glfwGetClipboardString(SDLVideo.window);
        return text==null?"":text;
    }
    public static boolean SDL_SetClipboardText(CharSequence text){
        var bytes=MemoryUtil.memUTF8(text);
        try{ClientPlatform.glfwSetClipboardString(SDLVideo.window,bytes);}
        finally{MemoryUtil.memFree(bytes);}
        return true;
    }
}
