package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.textures.GpuTexture;
import org.vivecraft.client_vr.render.helpers.graphics.GraphicsHelper;

public final class QuestGraphics implements GraphicsHelper {

    // In 1.21.8 and 1.21.10 this is a texture property rather than a separate sampler.
    public void enableAnisotropicFiltering(GpuTexture texture){
        ((dev.voxyquest.runtime.Gles.Resource)texture).enableAnisotropy();
    }
    @Override public long getTextureHandle(GpuTexture texture){
        int id=((dev.voxyquest.runtime.Gles.Resource)texture).voxyTexture();
        if(id==0) throw new IllegalStateException("Closed GLES texture");
        return Integer.toUnsignedLong(id);
    }
    @Override public void genMipmaps(GpuTexture texture){mipmap((int)getTextureHandle(texture));}
    @Override public String checkError(String section){
        int code=error();
        if(code==0) return "";
        String message=section+" GLES error 0x"+Integer.toHexString(code);
        System.err.println(message);
        return message;
    }
    @Override public native boolean isStencil();
    @Override public native void setStencil(boolean state);
    @Override public native void flush();
    private static native void mipmap(int texture);
    private static native int error();
}
