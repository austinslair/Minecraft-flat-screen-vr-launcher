package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.QuestLoop;
import net.minecraft.*;
import org.joml.Matrix4f;
import org.vivecraft.client_vr.ClientDataHolderVR;
import org.vivecraft.client_vr.VRState;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

/**
 * What QuestEcho does for newer versions, until 1.21.8: decides when the second eye can repeat
 * the mobs, chests and particles of the first, and when the next frame can. Render thread only.
 */
public final class QuestShapes {
    private static final int OFF=0,LEFT=1,RIGHT=2;
    private static boolean usable=!Boolean.getBoolean("voxy.separateEyes") && !Boolean.getBoolean("voxy.separateSections")
        && QuestShapes.class.getResource("/net/irisshaders/iris/Iris.class")==null && QuestShapes.class.getResource("/net/coderbot/iris/Iris.class")==null;
    private static int stage,parts,frame=-1,seenFrame=-1;
    private static Object seenPass;
    private static boolean open,particles,broken;
    private static class_4604 wide;
    private static final double[] left=new double[3],noted=new double[3];
    static final double[] here=new double[3]; // This eye.
    // See QuestEcho.
    private static boolean again,crowded,complete;
    private static int recorded;
    private static double cost;
    private static long start;
    private static Object world;
    private static final Matrix4f found=new Matrix4f();

    private static double far(double[] a,double[] b){return Math.abs(a[0]-b[0])+Math.abs(a[1]-b[1])+Math.abs(a[2]-b[2]);}
    private static boolean repeatable(class_4604 both){
        var game=class_310.method_1551();
        return crowded && complete && !QuestTicks.self && recorded==QuestLoop.frame()-1 && world==game.field_1687
            && QuestLoop.smooth() && game.field_1724!=null && !game.field_1724.method_5765()
            && far(noted,here)<1 && QuestCull.holds(found,both) && Shapes.ready(0);
    }
    // Once for each eye, before its first mob or chest.
    private static void decide(class_4604 own){
        Object pass=ClientDataHolderVR.getInstance().currentPass;
        int now=QuestLoop.frame();
        if(pass==seenPass && now==seenFrame) return;
        seenPass=pass;seenFrame=now;
        int last=stage;
        stage=OFF;wide=null;open=particles=false;
        if(!usable || own==null || !VRState.VR_ENABLED || !FRAME.valid()){again=false;return;}
        String name=String.valueOf(pass);
        if(name.equals("LEFT")){
            again=false;
            var both=QuestCull.both(own);
            if(both==null || !QuestCull.place(own,here)) return;
            again=repeatable(both);
            broken=false;parts=0;frame=now;
            System.arraycopy(here,0,left,0,3);
            stage=LEFT;
            if(again) return;
            QuestTicks.self=complete=false;
            System.arraycopy(here,0,noted,0,3);
            if(crowded) wide=QuestCull.roomy(both,found);
            else{found.zero();wide=both;}
        }else if(name.equals("RIGHT") && last==LEFT && parts==3 && !broken && frame==now && QuestCull.place(own,here) && far(left,here)<.5) stage=RIGHT;
        else again=false;
    }
    private static boolean repeats(){return stage==RIGHT || again;}
    public static boolean visible(class_898 all,class_1297 mob,class_4604 own,double x,double y,double z){
        decide(own);
        if(repeats()) return false;
        boolean shown=all.method_3950(mob,wide!=null?wide:own,x,y,z);
        // The outline of a glowing mob goes to a picture of its own.
        if(shown && stage==LEFT && class_310.method_1551().method_27022(mob)) broken=true;
        return shown;
    }
    private static void flush(){
        var buffers=class_310.method_1551().method_22940();
        buffers.method_23000().method_22993();
        buffers.method_23001().method_22993(); // Cracks in a chest being broken.
    }
    private static void open(){
        if(stage!=LEFT || again || open || broken) return;
        flush(); // Nothing from before.
        open=Shapes.begin(0);
        broken=!open;
        start=System.nanoTime();
    }
    /** Before a mob or an item is drawn. True leaves it out. */
    public static boolean skip(){
        if(repeats()) return true;
        open();
        return false;
    }
    public static void chest(class_824 all,class_2586 chest,float part,class_4587 pose,class_4597 buffers){
        if(!skip()) all.method_3555(chest,part,pose,buffers);
    }
    /** After all mobs and chests. */
    public static void done(class_4618 outlines){
        if(repeats()){
            if(!Shapes.replay(0)) broken=true;
            else parts|=1;
        }else if(stage==LEFT && !broken){
            open();
            if(open){
                flush();
                open=false;
                if(Shapes.end()) parts|=1;else broken=true;
                cost+=(System.nanoTime()-start-cost)/8;
                crowded=cost>(crowded?800_000:1_400_000);
                complete=!broken;recorded=QuestLoop.frame();world=class_310.method_1551().field_1687;
            }
        }
        outlines.method_23285();
    }
    /** Before the particles. True leaves them out. */
    public static boolean particles(){
        if(stage==RIGHT){
            Shapes.replay(1);
            return true;
        }
        if(stage==LEFT && parts==1 && !broken) particles=Shapes.begin(1);
        return false;
    }
    public static void particlesDone(){
        if(!particles) return;
        particles=false;
        if(Shapes.end()) parts|=2;
    }
}
