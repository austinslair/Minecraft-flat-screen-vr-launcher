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
    private static final java.util.Map<Object,Object> EFFECTS=new java.util.IdentityHashMap<>();
    private static final Object ALWAYS=new Object(),NEVER=new Object();
    /**
     * Effects over the whole picture that it draws in each eye and frame, also while they are at rest and copy the
     * picture as it is. Two have a clock that says so, and one only copies so far.
     */
    public static boolean chain(Object effect){
        Object when=EFFECTS.computeIfAbsent(effect,Extras::when);
        if(!(when instanceof MethodHandle clock)) return when!=NEVER;
        try{return (float)clock.invokeExact()>0;}
        catch(Throwable error){throw new IllegalStateException(error);}
    }
    private static Object when(Object effect){
        try{
            var id=effect.getClass().getMethod("getId");
            id.setAccessible(true);
            String name=id.invoke(effect).toString();
            String clock=switch(name){
                case "thebrokenscript:shaders/post/ripple.json"->"rippleTicks";
                case "thebrokenscript:shaders/post/shockwave.json"->"shockwaveTicks";
                default->null;
            };
            if(clock!=null){
                var field=Class.forName("net.thebrokenscript.client.TBSRenderEvents",true,effect.getClass().getClassLoader()).getDeclaredField(clock);
                field.setAccessible(true);
                return MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(float.class));
            }
            if(name.equals("thebrokenscript:shaders/post/testing.json"))
                try(var in=effect.getClass().getClassLoader().getResourceAsStream("assets/thebrokenscript/shaders/program/testing.fsh")){
                    if(in!=null && new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).contains("shouldn't do anything")) return NEVER;
                }
        }catch(Exception | LinkageError changed){ // Another version of the mod. Then all of it is drawn.
            System.out.println("Effects of The Broken Script stay on: "+changed);
        }
        return ALWAYS;
    }
}
