package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.voxyquest.runtime.Echo;
import dev.voxyquest.runtime.QuestLoop;
import java.lang.reflect.Field;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import net.minecraft.*;
import org.joml.Matrix4f;
import org.vivecraft.client_vr.ClientDataHolderVR;
import org.vivecraft.client_vr.VRState;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

/** Decides when the second eye can repeat what the first one drew. 1.21.11, render thread only. */
public final class QuestEcho {
    private static final int OFF=0,LEFT=1,RIGHT=2;
    private static boolean usable=!Boolean.getBoolean("voxy.separateEyes")
        && QuestEcho.class.getResource("/net/irisshaders/iris/Iris.class")==null;
    private static int stage,parts,frame;
    private static final Matrix4f move=new Matrix4f(),found=new Matrix4f();
    private static final Matrix4f[] view={new Matrix4f(),new Matrix4f()};
    private static final double[][] eye={new double[3],new double[3]};
    private static final double[] here=new double[3];
    private static Field state;

    // With a crowd or a hall full of chests in view, building their shapes is most of a frame.
    // Then the next frame repeats them as well, seen from where the head is by then. Everything
    // else, and always the player's own hands, is new in every frame.
    private static boolean again,crowded,complete;
    private static int recorded;
    private static double cost;
    private static Object world;
    static boolean self;
    private static boolean repeatable(class_4604 both){
        var game=class_310.method_1551();
        return crowded && complete && !Echo.broken && !self && recorded==QuestLoop.frame()-1 && world==game.field_1687
            && QuestLoop.smooth() && game.field_1724!=null && !game.field_1724.method_5765()
            && far(eye[0],here)<1 && QuestCull.holds(found,both)
            && RenderSystem.getDevice().createCommandEncoder() instanceof Echo.Keeper notes && notes.ready(0);
    }
    private static double far(double[] a,double[] b){return Math.abs(a[0]-b[0])+Math.abs(a[1]-b[1])+Math.abs(a[2]-b[2]);}

    /** The frustum for an eye. The first one has to find what either can see. */
    public static class_4604 begin(class_4604 own){
        int last=stage;
        stage=OFF;
        if(!usable || !VRState.VR_ENABLED || !FRAME.valid()){again=false;return own;}
        String pass=String.valueOf(ClientDataHolderVR.getInstance().currentPass);
        if(pass.equals("LEFT")){
            again=false;
            var both=QuestCull.both(own);
            if(both==null || !QuestCull.place(own,here)) return own;
            again=repeatable(both);
            Echo.turn[1]++;Echo.broken=false;parts=0;frame=QuestLoop.frame();
            eye[1]=here.clone();
            stage=LEFT;
            if(again) return both;
            Echo.turn[0]++;self=complete=false;
            eye[0]=here.clone();
            if(crowded) return QuestCull.roomy(both,found);
            found.zero();
            return both;
        }
        if(pass.equals("RIGHT") && last==LEFT && parts==Echo.PARTS && !Echo.broken && frame==QuestLoop.frame() && QuestCull.place(own,here)
                && far(eye[1],here)<.5) stage=RIGHT;
        else again=false;
        return own;
    }
    /** True when this eye needs no list of mobs and chests. */
    public static boolean skip(){return stage==RIGHT || again;}
    public static void particles(class_702 engine,class_11943 out,class_4604 frustum,class_4184 camera,float partial){
        if(stage!=RIGHT) engine.method_74283(out,frustum,camera,QuestTicks.particlePart(partial));
    }
    // The outline of a glowing mob goes to a picture of its own.
    private static boolean glowing(){
        try{
            if(state==null){
                state=class_761.class.getDeclaredField("field_61737");
                state.setAccessible(true);
            }
            return ((class_11658)state.get(class_310.method_1551().field_1769)).field_61736;
        }catch(ReflectiveOperationException e){usable=false;return true;}
    }
    /** In place of drawing the collected shapes. Part 0 is the world's, part 1 are the particles. */
    public static void draw(class_11684 features,int part){
        if(stage==RIGHT || again && part==0){
            // What a mod added for this eye is among the noted draws as well.
            features.method_73003().method_72953();
            var target=class_310.method_1551().method_1522();
            var from=eye[part];
            move.set(RenderSystem.getModelViewMatrix()).translate((float)(from[0]-here[0]),(float)(from[1]-here[1]),(float)(from[2]-here[2])).mul(view[part]);
            try(RenderPass pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Second eye",
                    target.method_71639(),OptionalInt.empty(),target.method_71640(),OptionalDouble.empty())){
                ((Echo.Player)pass).replay(part,move.get(new float[16]));
            }
            if(stage==LEFT) parts++;
            return;
        }
        if(stage!=LEFT || Echo.broken){features.method_73002();return;}
        long start=System.nanoTime();
        var buffers=class_310.method_1551().method_22940();
        if(part==0){
            if(glowing()) Echo.broken=true;
            buffers.method_23000().method_22993(); // Nothing from before.
        }
        Echo.part=part;
        try{
            features.method_73002();
            if(part==0){
                buffers.method_23000().method_22993();
                buffers.method_23001().method_22993(); // Cracks in a chest being broken.
            }
        }finally{Echo.part=-1;}
        RenderSystem.getModelViewMatrix().invert(view[part]);
        parts++;
        if(part!=0) return;
        cost+=(System.nanoTime()-start-cost)/8;
        crowded=cost>(crowded?800_000:1_400_000);
        complete=!Echo.broken;recorded=QuestLoop.frame();world=class_310.method_1551().field_1687;
    }
}
