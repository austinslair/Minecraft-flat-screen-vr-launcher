package dev.voxyquest.vivecraft;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import net.minecraft.class_4604;
import org.joml.Matrix4f;
import org.vivecraft.client_vr.ClientDataHolderVR;
import org.vivecraft.client_vr.VRState;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

/**
 * Finds the visible chunks once for both eyes. The eyes are six centimetres apart and look
 * the same way, but Minecraft and Sodium walked through every chunk again for the second.
 * The first eye looks for what either can see. Render thread only.
 */
public final class QuestCull {
    // Shader mods run the same search for shadows, from the sun.
    private static boolean usable=!Boolean.getBoolean("voxy.separateEyes") && !Boolean.getBoolean("voxy.separateSections")
        && QuestCull.class.getResource("/net/irisshaders/iris/Iris.class")==null;
    private static boolean found;
    private static Field matrix;
    private static final Field[] position=new Field[3];
    private static final Matrix4f widen=new Matrix4f(),identity=new Matrix4f();
    private static void fields() throws ReflectiveOperationException {
        int n=0;
        for(var field:class_4604.class.getDeclaredFields()){
            if(Modifier.isStatic(field.getModifiers())) continue;
            if(field.getType()==Matrix4f.class){
                if(matrix!=null) throw new NoSuchFieldException("Two matrices");
                matrix=field;
            }else if(field.getType()==double.class){
                if(n==3) throw new NoSuchFieldException("Four positions");
                position[n++]=field;
            }else continue;
            field.setAccessible(true);
        }
        if(matrix==null || n!=3) throw new NoSuchFieldException("Frustum");
    }
    /** What to look through, or null when the other eye has found the chunks already. */
    public static class_4604 share(class_4604 own){
        if(!usable || own==null || own.getClass()!=class_4604.class) return own;
        if(!VRState.VR_ENABLED || !FRAME.valid()){found=false;return own;}
        String pass=String.valueOf(ClientDataHolderVR.getInstance().currentPass);
        if(pass.equals("RIGHT") && found){found=false;return null;}
        found=false;
        if(!pass.equals("LEFT") || !FRAME.widen(widen)) return own;
        try{
            if(matrix==null) fields();
            var both=new class_4604(widen.mul((Matrix4f)matrix.get(own),new Matrix4f()),identity);
            both.method_23088(position[0].getDouble(own),position[1].getDouble(own),position[2].getDouble(own));
            found=true;
            return both;
        }catch(ReflectiveOperationException e){
            usable=false;
            return own;
        }
    }
}
