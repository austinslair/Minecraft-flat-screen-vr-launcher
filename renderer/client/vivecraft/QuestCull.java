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
    // Minecraft before 1.19.3 has its own matrices, see classic.py.
    private static final Class<?> MATRIX=Matrix4f.class;
    private static Matrix4f read(class_4604 from) throws ReflectiveOperationException {return (Matrix4f)matrix.get(from);}
    private static class_4604 make(Matrix4f from){return new class_4604(from,identity);}
    private static void fields() throws ReflectiveOperationException {
        int n=0;
        for(var field:class_4604.class.getDeclaredFields()){
            if(Modifier.isStatic(field.getModifiers())) continue;
            if(field.getType()==MATRIX){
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
    /** The camera's place in the world. */
    static boolean place(class_4604 own,double[] out){
        try{
            if(matrix==null) fields();
            for(int i=0;i<3;i++) out[i]=position[i].getDouble(own);
            return true;
        }catch(ReflectiveOperationException e){return false;}
    }
    /** What a frustum shows, and from where. */
    static boolean view(class_4604 own,org.joml.FrustumIntersection out,double[] eye){
        if(own.getClass()!=class_4604.class || !place(own,eye)) return false;
        try{out.set(read(own));return true;}
        catch(ReflectiveOperationException e){return false;}
    }
    /** The view with some room around it. Only for the headset, where the head never quite rests. */
    static boolean wide(class_4604 own,Matrix4f out){
        if(!VRState.VR_ENABLED || !FRAME.valid()) return false;
        try{read(own).scaleLocal(.82f,.82f,1,out);return true;}
        catch(ReflectiveOperationException e){return false;}
    }
    private static class_4604 last,exact;
    /** Whether something found through one frustum holds all that another one shows. */
    static boolean holds(Matrix4f found,class_4604 shown){
        try{read(shown).invert(corners);}catch(ReflectiveOperationException e){return false;}
        for(int i=0;i<4;i++){
            corner.set((i&1)*2-1,(i&2)-1,1,1).mul(corners).mul(found);
            if(!(corner.w>0) || Math.abs(corner.x)>corner.w || Math.abs(corner.y)>corner.w) return false;
        }
        return true;
    }
    private static final Matrix4f corners=new Matrix4f();
    private static final org.joml.Vector4f corner=new org.joml.Vector4f();
    /** The same with some room around it, for a head that turns. The chunks are not looked for in there. */
    static class_4604 roomy(class_4604 both,Matrix4f out){
        try{
            read(both).scaleLocal(.82f,.82f,1,out);
            last=make(out);
            last.method_23088(position[0].getDouble(both),position[1].getDouble(both),position[2].getDouble(both));
            return last;
        }catch(ReflectiveOperationException e){return both;}
    }
    /** What either eye can see, from the left one's own. Null when that is not possible. */
    static class_4604 both(class_4604 own){
        last=exact=null;
        if(own.getClass()!=class_4604.class || !FRAME.widen(widen)) return null;
        try{
            if(matrix==null) fields();
            last=make(widen.mul(read(own),new Matrix4f()));
            last.method_23088(position[0].getDouble(own),position[1].getDouble(own),position[2].getDouble(own));
            return exact=last;
        }catch(ReflectiveOperationException e){return null;}
    }
    // Which chunks could be seen at all is a long search through every section, on a thread of
    // its own. Minecraft starts it when the camera reaches another place, and hears about new
    // chunks by itself. Vivecraft started it for every eye of every frame, so one core never
    // rested. The eyes are always a little apart, but the same place for this.
    private static final double[] at=new double[3],searched=new double[3];
    private static boolean placed;
    private static long when;
    private static java.lang.invoke.MethodHandle start;
    private static boolean moved(){
        if(!placed || SEARCH_ALWAYS) return true;
        double x=at[0]-searched[0],y=at[1]-searched[1],z=at[2]-searched[2];
        long now=System.nanoTime();
        if(x*x+y*y+z*z<1 && now-when<1_000_000_000L) return false;
        System.arraycopy(at,0,searched,0,3);
        when=now;
        return true;
    }
    private static final boolean SEARCH_ALWAYS=Boolean.getBoolean("voxy.searchAlways");
    private static void remember(class_4604 own){placed=own!=null && own.getClass()==class_4604.class && place(own,at);}
    /** The same for versions that have a mark instead of a call. */
    public static boolean again(boolean already){return moved() || already;}
    /** In place of the call that makes Minecraft search again. */
    public static void search(Object graph,String method) throws Throwable {
        if(!moved()) return;
        if(start==null){
            var own=graph.getClass().getDeclaredMethod(method);
            own.setAccessible(true);
            start=java.lang.invoke.MethodHandles.lookup().unreflect(own).asType(java.lang.invoke.MethodType.methodType(void.class,Object.class));
        }
        start.invokeExact(graph);
    }
    private static boolean second(){return usable && VRState.VR_ENABLED && FRAME.valid() && String.valueOf(ClientDataHolderVR.getInstance().currentPass).equals("RIGHT");}
    // Since 26.2 the game looks at every visible chunk, for each eye, whether it has to be built
    // again. What changed since the first eye did so can wait for the next frame.
    private static int checked=-1;
    public static it.unimi.dsi.fastutil.objects.ObjectArrayList<?> unchecked(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> sections){
        int now=dev.voxyquest.runtime.QuestLoop.frame();
        if(checked==now && dev.voxyquest.runtime.QuestLoop.smooth() && second()) return new it.unimi.dsi.fastutil.objects.ObjectArrayList<>();
        checked=now;
        return sections;
    }
    // It also works out how the player looks, clothes and all. Both eyes show the same moment.
    private static java.lang.invoke.MethodHandle look;
    private static Object looks,looker;
    private static int lookFrame=-1;
    private static float lookPart;
    public static Object player(Object extractor,Object player,float part) throws Throwable {
        int now=dev.voxyquest.runtime.QuestLoop.frame();
        if(lookFrame==now && looker==player && lookPart==part && looks!=null && second()) return looks;
        if(look==null) for(var method:extractor.getClass().getDeclaredMethods()) if(method.getName().equals("extractEntity") && method.getParameterCount()==2){
            method.setAccessible(true);
            look=java.lang.invoke.MethodHandles.lookup().unreflect(method).asType(java.lang.invoke.MethodType.methodType(Object.class,Object.class,Object.class,float.class));
        }
        looks=(Object)look.invokeExact(extractor,player,part);
        looker=player;lookPart=part;lookFrame=now;
        return looks;
    }
    /** What to look through, or null when the other eye has found the chunks already. */
    public static class_4604 share(class_4604 own){
        remember(own);
        if(!usable || own==null || own.getClass()!=class_4604.class) return own;
        if(!VRState.VR_ENABLED || !FRAME.valid()){found=false;return own;}
        String pass=String.valueOf(ClientDataHolderVR.getInstance().currentPass);
        if(pass.equals("RIGHT") && found){found=false;return null;}
        found=false;
        if(!pass.equals("LEFT")) return own;
        var both=own==last?exact:both(own); // See QuestEcho.
        if(both==null) return own;
        found=true;
        return both;
    }
}
