package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.QuestLoop;
import net.minecraft.class_243;
import net.minecraft.class_276;
import net.minecraft.class_310;
import net.minecraft.class_6491;
import org.vivecraft.client_vr.VRState;
import org.vivecraft.client_xr.render_pass.RenderPassManager;
import org.vivecraft.client_xr.render_pass.RenderPassType;

/** What looks the same in the next frame, and was made again for each. Render thread only. */
public final class Steady {
    private static final boolean OFF=Boolean.getBoolean("voxy.eachFrame");
    private static class_276 picture; // Hotbar, hearts and chat, as Vivecraft shows them in front of the player.
    private static int wide,high,age;
    private static boolean kept;
    private Steady(){}
    /**
     * In VR all of that is drawn into a picture first, icon by icon. What it shows changes with a
     * step of the game, 20 times a second. So every second frame shows the last picture again, and
     * the frame with the step, which has the most to do, may do so as well.
     * True when this picture stays. Anything that opens is drawn at once.
     */
    public static boolean stays(class_276 target){
        kept=false;
        if(RenderPassManager.RENDER_PASS_TYPE!=RenderPassType.GUI_ONLY) return false;
        var game=class_310.method_1551();
        if(target!=game.method_1522()) return false;
        if(!OFF && VRState.VR_RUNNING && QuestLoop.smooth() && game.method_18506()==null && target==picture
                && target.field_1482==wide && target.field_1481==high && age<(QuestLoop.stepped()?2:1)){
            age++;
            return kept=true;
        }
        // The one that is drawn now may be shown again, unless there is a screen in it.
        picture=QuestLoop.smooth() && game.method_18506()==null?target:null;
        wide=target.field_1482;high=target.field_1481;age=0;
        return false;
    }
    /** True once for a picture that stays, when the game would draw into it. */
    public static boolean drawn(){
        boolean was=kept;
        kept=false;
        return was;
    }

    // The colours of the sky and the fog are mixed from the 216 places around, for each eye of each
    // frame. They are 4 blocks apart.
    private static final class Mix {
        class_243 at,colour;
        long time;
        Object world;
        class_243 ask(class_243 at,class_6491.class_4859 asks){
            if(OFF || !QuestLoop.smooth()) return class_6491.method_24895(at,asks);
            var world=class_310.method_1551().field_1687;
            // A sixteenth here is a quarter of a block.
            if(colour==null || this.world!=world || time!=world.method_8510() || at.method_1025(this.at)>1/256.){
                colour=class_6491.method_24895(at,asks);
                this.at=at;this.world=world;time=world.method_8510();
            }
            return colour;
        }
    }
    private static final Mix sky=new Mix(),fog=new Mix();
    public static class_243 sky(class_243 at,class_6491.class_4859 asks){return sky.ask(at,asks);}
    public static class_243 fog(class_243 at,class_6491.class_4859 asks){return fog.ask(at,asks);}
}
