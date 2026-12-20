package dev.voxyquest.runtime;
import java.lang.reflect.*;
import org.vivecraft.client_vr.VRState;
import dev.voxyquest.vivecraft.*;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

/** Wrap the outer game tick only. Vivecraft owns camera, tracking, GUI and both render passes. */
public final class QuestLoop {
    private static Object client;
    private static Method tick;
    private static boolean advance;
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
        // Loading screens may pump runTick inside the current frame. Reuse
        // the current poses and do not recurse into xrWaitFrame/xrBeginFrame.
        if(client!=null){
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
    public static long[] render(int width,int height,float[] poses,float[] controls) throws Throwable {
        FRAME.locate(width,height,poses);
        QuestRenderer.ready=null;
        VRState.VR_ENABLED=true;
        QuestProvider.controls(controls);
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
        var renderer=QuestRenderer.ready;
        if(renderer==null) return null;
        QuestRenderer.ready=null;
        return renderer.textures();
    }
}
