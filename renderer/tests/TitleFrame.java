package dev.voxyquest.tests;

import java.util.Properties;
import static org.lwjgl.opengl.GL30.*;

/** Called on the Minecraft render thread while the client owns the texture. */
final class TitleFrame {
    static native void present();
    static native void close();
    private static native int check(int texture, int width, int height);

    static int verify(Object game, Properties names) throws Exception {
        var target = game.getClass().getMethod(names.getProperty("getMainRenderTarget")).invoke(game);
        var texture = target.getClass().getMethod(names.getProperty("getColorTexture")).invoke(target);
        int id = (int) texture.getClass().getMethod(names.getProperty("glId")).invoke(texture);
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D, id);
        int w, h;
        try {
            w = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH);
            h = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
            if (w <= 0 || h <= 0) throw new AssertionError("Missing client color texture");
        } finally {
            glBindTexture(GL_TEXTURE_2D, previous);
        }
        int row=glGetInteger(GL_PACK_ROW_LENGTH), skip=glGetInteger(GL_PACK_SKIP_ROWS);
        int buffer=glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
        int result=check(id,w,h);
        if (row!=glGetInteger(GL_PACK_ROW_LENGTH) || skip!=glGetInteger(GL_PACK_SKIP_ROWS)
                || buffer!=glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING))
            throw new AssertionError("Client pack state changed");
        return result;
    }
}
