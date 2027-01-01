package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Collection;
import net.minecraft.class_1921;

/** 1.21.5 lists the sections of a layer first and draws them at the end, in its own kind of pass. */
public final class LateSections {
    private static int waiting=-1;
    private static double x,y,z;
    private LateSections(){}
    /** The layer can be drawn at once. Nothing has to be listed for it then. */
    static void wait(int layer,double atX,double atY,double atZ){waiting=layer;x=atX;y=atY;z=atZ;}
    public static void draw(RenderPass pass,Collection<RenderPass.class_10884> list,GpuBuffer index,VertexFormat.class_5595 type){
        pass.drawMultipleIndexed(list,index,type); // Without any sections it still sets up the shader.
        int layer=waiting;
        waiting=-1;
        if(layer>=0) QuestSections.drawn(layer,x,y,z);
    }
    /** The lambdas of a section that run when its new data goes to the GPU. */
    public static void begin(net.minecraft.class_846.class_851 section,class_1921 type){now=section;of=type;QuestSections.start(section,type);}
    // Forge's own code no longer has either of them at hand by then.
    private static net.minecraft.class_846.class_851 now;
    private static class_1921 of;
    public static void end(){
        var section=now;
        now=null;
        if(section!=null) QuestSections.end(section.method_3656(of));
    }
}
