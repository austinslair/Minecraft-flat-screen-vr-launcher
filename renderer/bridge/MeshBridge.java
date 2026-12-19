package dev.voxyquest.bridge;

import java.nio.ByteBuffer;

/** Synchronous render-thread upload. Java retains ownership of the source buffers. */
public final class MeshBridge {
    private MeshBridge() {}

    public static void upload(ByteBuffer vertices, ByteBuffer rgba, int width, int height) {
        if (!vertices.isDirect() || !rgba.isDirect() || vertices.remaining()==0 ||
            vertices.remaining()%96!=0 || width<=0 || height<=0 ||
            (long)width*height != rgba.remaining()/4 || rgba.remaining()%4!=0)
            throw new IllegalArgumentException("Expected complete POSITION_TEX_COLOR quads and RGBA8 data");
        uploadDirect(vertices.slice(),rgba.slice(),width,height);
    }
    private static native void uploadDirect(ByteBuffer vertices,ByteBuffer rgba,int width,int height);

    public static void verify(ByteBuffer vertices,ByteBuffer rgba,String vs,String fs) {
        beginTest(vs,fs);
        try {
            upload(vertices,rgba,2,2);
            verifyPixels();
        } finally {
            endTest();
        }
    }
    private static native void beginTest(String vs,String fs);
    private static native void verifyPixels();
    private static native void endTest();
}
