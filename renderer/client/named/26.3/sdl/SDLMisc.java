package org.lwjgl.sdl;

import dev.voxyquest.runtime.Gles;

public final class SDLMisc {
    public static boolean SDL_OpenURL(CharSequence url){
        if(!url.toString().matches("(?i)https?://.+")) return SDLError.fail("Only web pages can be opened");
        Gles.browse(url.toString());
        return true;
    }
}
