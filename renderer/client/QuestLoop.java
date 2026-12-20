package dev.voxyquest.runtime;
import java.lang.reflect.*;
import org.vivecraft.client_vr.VRState;
import dev.voxyquest.vivecraft.*;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

/** Wrap the outer game tick only. Vivecraft owns camera, tracking, GUI and both render passes. */
public final class QuestLoop {
    private static boolean inLoadingTick,enteredWorld;
    private static Object client;
    private static Method tick;
    private static boolean advance;
    // Render thread only. Both eyes share one allowance. Direct drains from
    // shutdown and level teardown bypass it and the render queue is untouched.
    private static boolean budgeting;
    private static int uploaded;
    private static long uploadStart;
    // Keep the first nearby edit responsive. Route bursts of synchronous
    // mesh builds to Minecraft's existing workers, without adding threads.
    private static boolean rebuilt;
    public static void rebuild(net.minecraft.class_846 builder,net.minecraft.class_846.class_851 chunk,
                               net.minecraft.class_6850 region){
        if(client!=null && FRAME.valid()){
            if(rebuilt){
                chunk.method_22777(region);
                return;
            }
            rebuilt=true;
        }
        builder.method_3627(chunk,region);
    }
    public static void upload(net.minecraft.class_846 chunks){
        budgeting=client!=null && FRAME.valid();
        try{chunks.method_22761();}
        finally{budgeting=false;}
    }
    public static Object nextUpload(java.util.Queue<?> queue){
        if(!budgeting) return queue.poll();
        if(uploaded>=8 || (uploaded>0 && System.nanoTime()-uploadStart>=900_000L)) return null;
        Object task=queue.poll();
        if(task!=null && uploaded++==0) uploadStart=System.nanoTime();
        return task;
    }
    // Only a user change requests the Android activity. A remembered setting
    // must never force an immersive launch while Minecraft is still starting.
    public static void requestFromSettings(boolean enabled){
        if(!FRAME.valid()) Gles.requestVr(enabled);
        else if(!enabled) Gles.exitVr();
    }
    public static void step(Object mc,boolean delta) throws Throwable {
        if(tick==null){
            tick=mc.getClass().getDeclaredMethod("method_1523",boolean.class);
            tick.setAccessible(true);
        }
        // The integrated server pumps nested ticks while the outer Play World
        // tick is still on the stack. Present each completed loading pair once.
        if(client!=null){
            if(!inLoadingTick && FRAME.valid() && VRState.VR_INITIALIZED){
                boolean old=advance;
                inLoadingTick=true;
                advance=delta;
                try{
                    if(Gles.loadingFrame()) return;
                }finally{advance=old;inLoadingTick=false;}
            }
            try{tick.invoke(mc,delta);}
            catch(InvocationTargetException e){throw e.getCause();}
            return;
        }
        client=mc;advance=delta;
        try{
            if(!Gles.xrFrame()){
                if(FRAME.valid()){
                    QuestProvider.clearControls();
                    FRAME.invalidate();
                }
                VRState.VR_ENABLED=false;
                invoke();
            }
        }finally{client=null;}
    }
    private static void invoke() throws Throwable {
        try{tick.invoke(client,advance);}
        catch(InvocationTargetException e){throw e.getCause();}
    }
    // First nested tick uses the already located outer poses.
    public static long[] loadingPair() throws Throwable {
        QuestRenderer.ready=null;
        invoke();
        return takePair();
    }
    public static long[] render(int width,int height,float[] poses,float[] controls) throws Throwable {
        uploaded=0;rebuilt=false;
        FRAME.locate(width,height,poses);
        QuestRenderer.ready=null;
        VRState.VR_ENABLED=true;
        QuestProvider.controls(controls);
        // Once per join, after the loading screen or demo prompt is dismissed.
        // Opening inventory or returning from pause never renews the request.
        var mc=(net.minecraft.class_310)client;
        if(mc.field_1724==null){
            if(enteredWorld) Gles.worldBoost(false);
            enteredWorld=false;
        }else if(!enteredWorld && mc.field_1755==null){
            enteredWorld=true;
            Gles.worldBoost(true);
        }
        if(!VRState.VR_INITIALIZED){
            // Avoid building a second menu world while the integrated server starts.
            // Restore the preference immediately after Vivecraft initializes.
            var settings=org.vivecraft.client_vr.ClientDataHolderVR.getInstance().vrSettings;
            var previous=settings.menuWorldSelection;
            try{
                settings.menuWorldSelection=org.vivecraft.client_vr.settings.VRSettings.MenuWorld.NONE;
                invoke();
            }finally{settings.menuWorldSelection=previous;}
        }else invoke();
        // Vivecraft deliberately delays initialization for one connecting frame.
        if(!VRState.VR_INITIALIZED && VRState.VR_ENABLED) return null;
        if(!VRState.VR_INITIALIZED) throw new IllegalStateException("Vivecraft initialization failed. See latest.log");
        return takePair();
    }
    private static long[] takePair(){
        var renderer=QuestRenderer.ready;
        if(renderer==null) return null;
        QuestRenderer.ready=null;
        return renderer.textures();
    }
}
