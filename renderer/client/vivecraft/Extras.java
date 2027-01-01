package dev.voxyquest.vivecraft;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** What ClientPlatform asks before a mod does work that nobody would see. */
public final class Extras {
    private Extras(){}
    private static MethodHandle box;
    private static boolean known;
    /**
     * The Broken Script puts a box over some letters, and asks for the buffer of boxes at every letter to
     * find out. That ends the text before it, so each letter was uploaded and drawn alone.
     */
    public static boolean boxed(Object glyph){
        if(!known){
            known=true;
            for(Class<?> type=glyph.getClass();type!=null;type=type.getSuperclass()) try{
                var field=type.getDeclaredField("tbs$hasBox");
                field.setAccessible(true);
                box=MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(boolean.class,Object.class));
                break;
            }catch(ReflectiveOperationException | RuntimeException above){}
        }
        try{return box==null || (boolean)box.invokeExact(glyph);}
        catch(Throwable error){throw new IllegalStateException(error);}
    }
    /** It also moves 200 cubes in each eye that are only seen through its glass border blocks. */
    public static boolean windows(){return QuestSections.shown("window_shader");}
}
