package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.voxyquest.runtime.SectionDraws;
import java.util.*;
import net.minecraft.*;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Lists the visible chunk sections for 1.21.11 without an object per section. Render thread only. */
public final class QuestTerrain {
    private static final class_11515[] LAYERS=class_11515.values();
    private static final class Frame {
        class_11282.class_12294[] shared={null};
        GpuBufferSlice[] all;
        Matrix4f view;
        int width,height;
    }
    private static final class Layer extends SectionDraws<RenderPass.class_10884<GpuBufferSlice[]>> {
        private Frame frame;
        private GpuBufferSlice[] slices;
        void clear(Frame next){reset();frame=next;slices=null;}
        void add(class_10896 mesh,int x,int y,int z,int visibility){
            boolean shared=mesh.method_68544()==null;
            add(mesh.method_68540(),shared?null:mesh.method_68544(),shared?null:mesh.method_68547(),mesh.method_68546(),x,y,z,visibility);
        }
        // Only for a pass that cannot take the arrays, for example a resource pack's shader.
        @Override protected RenderPass.class_10884<GpuBufferSlice[]> draw(int i){
            if(slices==null){
                var data=new class_11282.class_12294[length];
                for(int n=0;n<length;n++) data[n]=new class_11282.class_12294(frame.view,values[n*4],values[n*4+1],values[n*4+2],
                    Float.intBitsToFloat(values[n*4+3]),frame.width,frame.height);
                slices=RenderSystem.getDynamicUniforms().method_76294(data);
            }
            var slice=slices[i];
            return new RenderPass.class_10884<>(0,(com.mojang.blaze3d.buffers.GpuBuffer)vertices[i],(com.mojang.blaze3d.buffers.GpuBuffer)indices[i],
                (VertexFormat.class_5595)types[i],0,counts[i],(ignored,out)->out.upload("ChunkSection",slice));
        }
    }
    // An eye is drawn before the next one is listed, but keep a spare set in case one is not.
    private static final Layer[][] sets=new Layer[3][LAYERS.length];
    static{for(var set:sets) for(int i=0;i<set.length;i++) set[i]=new Layer();}
    private static int turn;

    public static class_11532 list(List<class_846.class_851> sections,Matrix4fc view){
        var set=sets[turn=(turn+1)%sets.length];
        var frame=new Frame();
        for(var layer:set) layer.clear(frame);
        var atlas=class_310.method_1551().method_1531().method_4619(class_1059.field_5275).method_71659();
        frame.view=new Matrix4f(view);
        frame.width=atlas.getWidth(0);frame.height=atlas.getHeight(0);
        long now=class_156.method_658();
        int most=0;
        for(int i=0,n=sections.size();i<n;i++){
            var section=sections.get(i);
            var meshes=section.method_72052();
            if(!meshes.method_72027()) continue;
            var at=section.method_3670();
            int x=at.method_10263(),y=at.method_10264(),z=at.method_10260();
            // Fading in fine steps would only rewrite the table more often.
            int visibility=Float.floatToRawIntBits(Math.round(section.method_76298(now)*32)/32f);
            for(int l=0;l<LAYERS.length;l++){
                var mesh=meshes.method_72034(LAYERS[l]);
                if(mesh==null) continue;
                set[l].add(mesh,x,y,z,visibility);
                if(mesh.method_68544()==null) most=Math.max(most,mesh.method_68546());
            }
        }
        var layers=new EnumMap<class_11515,List<RenderPass.class_10884<GpuBufferSlice[]>>>(class_11515.class);
        for(int l=0;l<LAYERS.length;l++) layers.put(LAYERS[l],set[l]);
        // The matrix and atlas size, which all sections share.
        frame.shared[0]=new class_11282.class_12294(frame.view,0,0,0,1,frame.width,frame.height);
        return new class_11532(atlas,layers,most,RenderSystem.getDynamicUniforms().method_76294(frame.shared));
    }
}
