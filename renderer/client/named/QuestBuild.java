package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.Gles;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/** Does the heavy part of taking a section in on the thread that built it. 26.1 and newer. */
public final class QuestBuild {
    public static void prepare(ChunkSectionLayer layer,ByteBuffer vertices){
        if(!PREPARE || vertices==null || !vertices.isDirect() || com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) return;
        String name=layer.label();
        Gles.prepareSection(vertices.slice(),28,name.contains("translucent")?1:name.contains("cutout")?3:0);
    }
    private static final boolean PREPARE=!Boolean.getBoolean("voxy.separateSections") && QuestBuild.class.getResource("/net/irisshaders/iris/Iris.class")==null;
    private QuestBuild(){}
}
