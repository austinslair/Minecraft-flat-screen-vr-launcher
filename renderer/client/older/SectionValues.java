package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;
import net.minecraft.*;
import org.joml.*;

/**
 * What the shader wants to know about a chunk section until 1.21.10: how far it is from the
 * camera. That changes with every step. So the table keeps the place in the world as in newer
 * versions, and the camera comes in the texture matrix, which these shaders do not use.
 */
final class SectionValues {
    static final String NAME="DynamicTransforms";
    private static final Vector4f WHITE=new Vector4f(1,1,1,1);
    static float shown(class_846.class_851 section,long now){return 1;}
    static GpuBufferSlice[] each(int[] values,int count,Matrix4f view,double x,double y,double z,class_1044 texture){
        var data=new class_11282.class_11283[count];
        var none=new Matrix4f();
        for(int n=0;n<count;n++) data[n]=new class_11282.class_11283(view,WHITE,
            new Vector3f((float)(values[n*4]-x),(float)(values[n*4+1]-y),(float)(values[n*4+2]-z)),none,1);
        return RenderSystem.getDynamicUniforms().method_71107(data);
    }
    static class_11532 layers(EnumMap<class_11515,List<RenderPass.class_10884<GpuBufferSlice[]>>> layers,int most,Matrix4f view,double x,double y,double z,class_1044 texture){
        // A float holds 24 bits, so the block comes in two parts. Programs.java puts them together.
        var camera=new Matrix4f();
        double[] at={x,y,z};
        for(int i=0;i<3;i++){
            int block=(int)java.lang.Math.floor(at[i]);
            camera.setRowColumn(i,0,block>>12);
            camera.setRowColumn(i,1,block&4095);
            camera.setRowColumn(i,2,(float)(at[i]-block));
        }
        camera.m33(2);
        return new class_11532(layers,most,RenderSystem.getDynamicUniforms().method_71107(
            new class_11282.class_11283[]{new class_11282.class_11283(view,WHITE,new Vector3f(),camera,1)}));
    }
}
