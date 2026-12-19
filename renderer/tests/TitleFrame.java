package dev.voxyquest.tests;

import dev.voxyquest.bridge.MeshBridge;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Properties;
import static org.lwjgl.opengl.GL30.*;

/** Desktop CI only. Read one presented frame for stereo panel validation. */
record TitleFrame(int width, int height, ByteBuffer rgba) {
    static TitleFrame capture(Object game, Properties names) throws Exception {
        var target = game.getClass().getMethod(names.getProperty("getMainRenderTarget")).invoke(game);
        var texture = target.getClass().getMethod(names.getProperty("getColorTexture")).invoke(target);
        int id = (int) texture.getClass().getMethod(names.getProperty("glId")).invoke(texture);
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D, id);
        int w, h;
        ByteBuffer pixels;
        try {
            w = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH);
            h = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
            if (w <= 0 || h <= 0) throw new AssertionError("Missing client color texture");
            pixels = ByteBuffer.allocateDirect(w * h * 4);
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        } finally {
            glBindTexture(GL_TEXTURE_2D, previous);
        }
        // Menu panels are opaque.
        for (int i = 3; i < pixels.capacity(); i += 4) pixels.put(i, (byte)255);
        return new TitleFrame(w, h, pixels);
    }

    void verify() {
        var vertices = ByteBuffer.allocateDirect(96).order(ByteOrder.nativeOrder());
        for (int corner : new int[]{0, 1, 3, 2}) {
            float u = corner & 1, v = corner >> 1;
            vertices.putFloat(2*u-1).putFloat(2*v-1).putFloat(0);
            vertices.putFloat(u).putFloat(v).putInt(-1);
        }
        MeshBridge.verifyPanel(vertices.flip(), rgba, width, height);
    }
}
