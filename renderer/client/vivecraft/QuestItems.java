package dev.voxyquest.vivecraft;

import net.minecraft.class_1744;
import net.minecraft.class_1799;
import net.minecraft.class_4587;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.vivecraft.client_vr.ClientDataHolderVR;
import org.vivecraft.client_vr.render.VivecraftItemRendering.VivecraftItemTransformType;

/**
 * Holds swords, tools and torches by their handle. Vivecraft places them with fixed
 * offsets, so the hand misses the handle on most controllers. Here the held part of
 * the sprite sits in the middle of the fist and the stick runs along the controller.
 */
public final class QuestItems {
    // Hand space has the pointing direction along -Z. The drawn fist spans 0 to 0.1.
    static final Vector3f FIST=new Vector3f(0,0,.05f);
    private static final float SCALE=.7f;
    // Minecraft's own first person transform of a flat item, applied after this one.
    private static final float SPRITE=.68f;
    private static final Quaternionf TILT=new Quaternionf().rotationXYZ(0,(float)Math.toRadians(-90),(float)Math.toRadians(25));

    /** Where the pixel (px,py) of a 16x16 sprite lands, from its lower left corner. */
    static Vector3f sprite(float px,float py){
        return TILT.transform(new Vector3f(px/16-.5f,py/16-.5f,0).mul(SPRITE)).add(1.13f/16,3.2f/16,1.13f/16);
    }
    /** The stick points this many degrees above the pointing direction. */
    static Quaternionf turn(boolean upright,float angle){
        // Diagonal sprites already lean 110 degrees after Minecraft's transform, upright ones 65.
        return new Quaternionf().rotationX((float)Math.toRadians(angle-(upright?65:110)));
    }
    static Vector3f offset(float px,float py,Quaternionf turn){
        return turn.transform(sprite(px,py).mul(SCALE)).negate().add(FIST);
    }
    /** Returns false to leave the item to Vivecraft. VivecraftHooks calls this first. */
    public static boolean apply(class_4587 pose,VivecraftItemTransformType type,class_1799 stack){
        float px,py;
        boolean upright=false;
        switch(type){
            case SWORD -> px=py=3;
            case TOOL -> {
                if(stack.method_7909() instanceof class_1744) return false; // Arrows point forward.
                px=py=4;
            }
            case BLOCK_STICK -> {px=8;py=3;upright=true;}
            default -> {return false;}
        }
        var turn=turn(upright,ClientDataHolderVR.getInstance().vr.getGunAngle());
        var at=offset(px,py,turn);
        pose.method_46416(at.x,at.y,at.z);
        pose.method_22907(turn);
        pose.method_22905(SCALE,SCALE,SCALE);
        return true;
    }
}
