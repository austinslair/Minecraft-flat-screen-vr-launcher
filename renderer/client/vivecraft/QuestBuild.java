package dev.voxyquest.vivecraft;

/** What a thread that builds a chunk section can do ahead for the renderer. Since 1.21.8. */
public final class QuestBuild {
    /** On the thread that built these: the part of an upload that needs no GPU. */
    public static void prepare(java.util.Map<net.minecraft.class_11515,net.minecraft.class_9801> layers){
        if(!PREPARE || com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) return;
        for(var layer:layers.entrySet()){
            String name=layer.getKey().method_72022();
            var data=layer.getValue().method_60818().slice();
            if(data.isDirect()) dev.voxyquest.runtime.Gles.prepareSection(data,32,name.contains("translucent")?1:name.contains("cutout")?3:0);
        }
    }
    private static final boolean PREPARE=!Boolean.getBoolean("voxy.separateSections") && QuestBuild.class.getResource("/net/irisshaders/iris/Iris.class")==null;
}
