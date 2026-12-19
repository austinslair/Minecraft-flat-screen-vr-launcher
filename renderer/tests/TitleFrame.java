package dev.voxyquest.tests;

import dev.voxyquest.bridge.MeshBridge;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.lwjgl.opengl.GL30.*;

/** Desktop CI only. Read one presented frame for stereo panel validation. */
record TitleFrame(int width, int height, ByteBuffer rgba) {
    static TitleFrame capture() {
        long window = org.lwjgl.glfw.GLFW.glfwGetCurrentContext();
        int[] w = new int[1], h = new int[1];
        org.lwjgl.glfw.GLFW.glfwGetFramebufferSize(window, w, h);
        if (w[0] <= 0 || h[0] <= 0) throw new AssertionError("Missing client framebuffer");
        var pixels = ByteBuffer.allocateDirect(w[0] * h[0] * 4);
        int previous = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
        int buffer = glGetInteger(GL_READ_BUFFER);
        try {
            glReadBuffer(GL_FRONT);
            glReadPixels(0, 0, w[0], h[0], GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        } finally {
            glReadBuffer(buffer);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, previous);
        }
        // Desktop window alpha is undefined. The menu panel is opaque.
        for (int i = 3; i < pixels.capacity(); i += 4) pixels.put(i, (byte)255);
        return new TitleFrame(w[0], h[0], pixels);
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
