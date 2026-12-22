package dev.voxyquest.vivecraft;

import org.joml.*;
import org.vivecraft.client_vr.provider.VRRenderer;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

public final class QuestRenderer extends VRRenderer {
    public QuestRenderer(QuestProvider provider){super(provider);}
    @Override public Vector2ic getRenderTextureSizes(){return new Vector2i(FRAME.width(),FRAME.height());}
    @Override protected Matrix4f getProjectionMatrix(int eye,float near,float far){
        return FRAME.projection(eye,near,far);
    }
    @Override public Matrix4f getCachedProjectionMatrix(int eye,float near,float far){
        return getProjectionMatrix(eye,near,far);
    }
    @Override public boolean providesStencilMask(){return false;}
    @Override public String getName(){return "Voxy GLES";}
    @Override public void createRenderTexture(int width,int height){
        QuestEyes.create(eyeTextureId,width,height);
    }
    @Override public void endFrame(){
        FRAME.requireFrame();
        if(framebufferEye[0]==null || framebufferEye[1]==null)
            throw new IllegalStateException("Missing Vivecraft eye targets");
        ready=this;
    }
    public long[] textures(){
        long[] packed=new long[3];
        for(int i=0;i<2;i++) packed[i]=QuestEyes.pack(framebufferEye[i]);
        packed[2]=QuestEyes.pack(framebufferVrRender); // For foveation.
        return packed;
    }
    public static QuestRenderer ready;
}
