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
        // VRRenderer tests for -1. A zero here signals allocation through the
        // patched builder's normal GpuDevice path, never a native texture ID.
        eyeTextureId[0]=eyeTextureId[1]=0;
    }
    @Override public void endFrame(){
        FRAME.requireFrame();
        if(framebufferEye[0]==null || framebufferEye[1]==null)
            throw new IllegalStateException("Missing Vivecraft eye targets");
        ready=this;
    }
    public long[] textures(){
        long[] packed=new long[2];
        for(int i=0;i<2;i++){
            var texture=framebufferEye[i].method_30277();
            long id=((dev.voxyquest.runtime.Gles.Resource)texture).voxyTexture();
            packed[i]=(id<<32)|((long)texture.getWidth(0)<<16)|texture.getHeight(0);
        }
        return packed;
    }
    public static QuestRenderer ready;
}
