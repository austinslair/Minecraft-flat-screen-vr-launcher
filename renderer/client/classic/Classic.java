package dev.voxyquest.runtime;

import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL11.*;

/**
 * Minecraft before 1.21.8 draws with its own desktop OpenGL calls. They all run through
 * glbridge.cpp here. Only the window, the finished picture and the headset are ours.
 */
public final class Classic {
    static final String ACTIVE="voxy.classic";
    private static Gles gl;
    private static int frames;
    private Classic(){}
    /** Minecraft makes its context current right after it creates the window. */
    public static void start() throws Exception {
        gl=new Gles();
        if(!gl.bridged) throw new IllegalStateException("OpenGL is unavailable");
    }
    /** Takes the place of drawing the finished frame to the desktop window. */
    public static void show(int texture,int width,int height) throws Exception {
        boolean shown;
        Gles.keepState(true);
        try{shown=Gles.present(texture,width,height);}
        finally{Gles.keepState(false);}
        if(!shown) throw new IllegalStateException("The window was lost");
        ClientPlatform.dispatchPointer();
        frames++;
        if(frames==1 || frames==60 || frames==300) ClientEntry.stage("GLES presented "+frames);
    }
    public static int eye(int width,int height){
        int old=glGetInteger(GL_TEXTURE_BINDING_2D),id=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,id);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,height,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glBindTexture(GL_TEXTURE_2D,old);
        return id;
    }
}
