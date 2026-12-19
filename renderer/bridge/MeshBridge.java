package dev.voxyquest.bridge;

import java.nio.ByteBuffer;

/** Synchronous render-thread upload. Java retains ownership of the source buffers. */
public final class MeshBridge {
    private MeshBridge() {}

    public static void upload(ByteBuffer vertices, ByteBuffer rgba, int width, int height, int stride) {
        if (!vertices.isDirect() || !rgba.isDirect() || vertices.remaining()==0 ||
            (stride!=24 && stride!=32) || vertices.remaining()%(4*stride)!=0 || width<=0 || height<=0 ||
            (long)width*height != rgba.remaining()/4 || rgba.remaining()%4!=0)
            throw new IllegalArgumentException("Expected complete textured or block quads and RGBA8 data");
        uploadDirect(vertices.slice(),rgba.slice(),width,height,stride);
    }
    private static native void uploadDirect(ByteBuffer vertices,ByteBuffer rgba,int width,int height,int stride);

    public static void verify(ByteBuffer vertices,ByteBuffer rgba,String vs,String fs) {
        beginTest(vs,fs);
        try {
            upload(vertices,rgba,2,2,24);
            verifyPixels();
        } finally {
            endTest();
        }
    }
    public static void verifySection(ByteBuffer vertices,ByteBuffer rgba) {
        beginTest(null,null);
        try {
            upload(vertices,rgba,256,16,32);
            verifySectionPixels();
        } finally {
            endTest();
        }
    }
    public static void verifyPanel(ByteBuffer vertices, ByteBuffer rgba, int width, int height) {
        beginTest("position_tex_color.vsh", "position_tex_color.fsh");
        try {
            upload(vertices, rgba, width, height, 24);
            verifyPanelPixels();
        } finally {
            endTest();
        }
    }
    private static native void verifyPanelPixels();
    private static native void verifySectionPixels();
    private static native void beginTest(String vs,String fs);
    private static native void verifyPixels();
    private static native void endTest();
}
