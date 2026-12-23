package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;
import net.minecraft.*;
import org.joml.Matrix4f;

/** What the shader wants to know about a chunk section, as 1.21.11 has it. */
final class SectionValues {
    static final String NAME="ChunkSection";
    static float shown(class_846.class_851 section,long now){return section.method_76298(now);}
    /** One for each section, for a pass that cannot take the arrays. */
    static GpuBufferSlice[] each(int[] values,int count,Matrix4f view,double x,double y,double z,class_1044 texture){
        var atlas=texture.method_71659();
        var data=new class_11282.class_12294[count];
        for(int n=0;n<count;n++) data[n]=new class_11282.class_12294(view,values[n*4],values[n*4+1],values[n*4+2],
            Float.intBitsToFloat(values[n*4+3]),atlas.getWidth(0),atlas.getHeight(0));
        return RenderSystem.getDynamicUniforms().method_76294(data);
    }
    /** The matrix and atlas size, which all sections share. */
    static class_11532 layers(EnumMap<class_11515,List<RenderPass.class_10884<GpuBufferSlice[]>>> layers,int most,Matrix4f view,double x,double y,double z,class_1044 texture){
        var atlas=texture.method_71659();
        return new class_11532(atlas,layers,most,RenderSystem.getDynamicUniforms().method_76294(
            new class_11282.class_12294[]{new class_11282.class_12294(view,0,0,0,1,atlas.getWidth(0),atlas.getHeight(0))}));
    }
}
