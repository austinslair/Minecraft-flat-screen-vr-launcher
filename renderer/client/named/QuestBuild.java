package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.Gles;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/** Does the heavy part of taking a section in on the thread that built it. 26.1 and newer. */
public final class QuestBuild {
    // The next calls on this thread hand this section's shapes over. See QuestHeap.
    static final ThreadLocal<int[]> area=ThreadLocal.withInitial(()->new int[1]);
    public static void prepare(net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection section,ChunkSectionLayer layer,ByteBuffer vertices){
        var at=section.getRenderOrigin();
        area.get()[0]=1|(at.getX()>>7&0x7ff)<<1|(at.getZ()>>7&0x7ff)<<12|(at.getY()>>6&0xff)<<23;
        if(!PREPARE || vertices==null || !vertices.isDirect() || com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) return;
        String name=layer.label();
        Gles.prepareSection(vertices.slice(),28,name.contains("translucent")?1:name.contains("cutout")?3:0);
    }
    private static final boolean PREPARE=!Boolean.getBoolean("voxy.separateSections") && QuestBuild.class.getResource("/net/irisshaders/iris/Iris.class")==null;
    private QuestBuild(){}
}
