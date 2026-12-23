package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.voxyquest.runtime.Echo;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import net.minecraft.class_310;
import org.joml.Matrix4f;

/** Notes and repeats draws with our own renderer. 1.21.8, where mobs are still drawn at once. */
final class Shapes {
    private static final Matrix4f move=new Matrix4f();
    private static final Matrix4f[] view={new Matrix4f(),new Matrix4f()};
    private static final double[][] eye=new double[Echo.PARTS][3];
    static boolean begin(int part){
        Echo.turn[part]++;
        Echo.broken=false;
        Echo.part=part;
        System.arraycopy(QuestShapes.here,0,eye[part],0,3);
        return true;
    }
    static boolean end(){
        int part=Echo.part;
        Echo.part=-1;
        if(part<0) return false;
        RenderSystem.getModelViewMatrix().invert(view[part]);
        return !Echo.broken;
    }
    static boolean ready(int part){
        return RenderSystem.getDevice().createCommandEncoder() instanceof Echo.Keeper notes && notes.ready(part);
    }
    static boolean replay(int part){
        var target=class_310.method_1551().method_1522();
        var from=eye[part];
        var here=QuestShapes.here;
        move.set(RenderSystem.getModelViewMatrix()).translate((float)(from[0]-here[0]),(float)(from[1]-here[1]),(float)(from[2]-here[2])).mul(view[part]);
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Second eye",
                target.method_71639(),OptionalInt.empty(),target.method_71640(),OptionalDouble.empty())){
            ((Echo.Player)pass).replay(part,move.get(new float[16]));
        }
        return true;
    }
}
