package org.lwjgl.sdl;

import java.nio.IntBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

public final class SDLStdinc {
    public static void SDL_free(IntBuffer memory){MemoryUtil.memFree(memory);}
    public static void SDL_free(PointerBuffer memory){MemoryUtil.memFree(memory);}
}
