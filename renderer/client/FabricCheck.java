package dev.voxyquest.runtime;

import java.nio.file.Path;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.launch.knot.Knot;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricCheck {
    public static void main(String[] args) throws Exception {
        String version=args.length>2?args[2]:"1.21.11";
        boolean vr=!args[0].isEmpty();
        System.setProperty("fabric.addMods",vr?args[0]+java.io.File.pathSeparator+args[1]:args[1]);
        ClassLoader knot=new Knot(EnvType.CLIENT).init(new String[]{"--gameDir",Path.of(".").toAbsolutePath().toString(),"--version",version,"--demo"});
        if(vr){
        var mod=FabricLoader.getInstance().getModContainer("vivecraft").orElseThrow();
        if(!mod.getMetadata().getVersion().getFriendlyString().equals(version+"-1.3.19")) throw new AssertionError();
        }
        for(String name:!vr?new String[]{"dev.voxyquest.vivecraft.QuestTerrain","dev.voxyquest.runtime.QuestLoop","VoxyDevice","net.minecraft.client.Minecraft"}:Boolean.getBoolean("voxy.classic")?new String[]{"org.vivecraft.client_vr.VRState",
                "dev.voxyquest.vivecraft.QuestRenderer","dev.voxyquest.runtime.Classic","net.minecraft.class_310"}:new String[]{"org.vivecraft.client_vr.VRState","org.vivecraft.client_vr.provider.VRRenderer",
                "dev.voxyquest.vivecraft.QuestProvider","dev.voxyquest.vivecraft.QuestRenderer",
                "dev.voxyquest.vivecraft.QuestGraphics","VoxyDevice","net.minecraft.class_310"}){
            var type=Class.forName(name,false,knot);
            type.getDeclaredMethods();
            if(type.getClassLoader()!=knot) throw new AssertionError("Unexpected class loader "+name);
        }
        System.out.println("Fabric linked "+(vr?"official Vivecraft, ":"")+"Minecraft and Voxy GLES");
    }
}
