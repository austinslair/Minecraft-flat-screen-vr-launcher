package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.Gles;
import net.minecraft.class_276;

final class QuestEyes {
    static void create(int[] ids,int width,int height){
        // VRRenderer tests for -1. A zero here signals allocation through the
        // patched builder's normal GpuDevice path, never a native texture ID.
        ids[0]=ids[1]=0;
    }
    static long pack(class_276 target){
        var texture=target.method_30277();
        return ((long)((Gles.Resource)texture).voxyTexture()<<32)|((long)texture.getWidth(0)<<16)|texture.getHeight(0);
    }
}
