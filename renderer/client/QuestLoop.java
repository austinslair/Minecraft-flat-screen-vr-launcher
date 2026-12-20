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
    // Keep a per-option undo record. Only restore values still at our cap,
    // so settings changed by the player take precedence.
    private static <T extends Comparable<T>> void cap(java.util.Properties undo, boolean fast,
            String key,net.minecraft.class_7172<T> option,T limit,java.util.function.Function<String,T> parse){
        T value=option.method_41753();
        if(value.compareTo(limit)>0 && fast){
            undo.setProperty(key,value.toString());
            option.method_41748(limit);
        }else if(value.equals(limit) && !fast && undo.containsKey(key)){
            option.method_41748(parse.apply(undo.getProperty(key)));
        }else if(!value.equals(limit)) undo.remove(key);
    }
    private static void profile(net.minecraft.class_310 mc) throws Exception {
        var file=java.nio.file.Path.of("quest-graphics.properties");
        boolean fast=!java.nio.file.Files.exists(java.nio.file.Path.of("standard-mode"));
        var undo=new java.util.Properties();
        if(java.nio.file.Files.exists(file)){
            try(var in=java.nio.file.Files.newInputStream(file)){undo.load(in);}
        }else if(!fast) return;
        var opt=mc.field_1690;
        cap(undo,fast,"view",opt.method_42503(),4,Integer::valueOf);
        cap(undo,fast,"simulation",opt.method_42510(),5,Integer::valueOf);
        cap(undo,fast,"entities",opt.method_42517(),0.5,Double::valueOf);
        cap(undo,fast,"shadows",opt.method_42435(),false,Boolean::valueOf);
        cap(undo,fast,"blend",opt.method_41805(),0,Integer::valueOf);
        if(fast){
            var tmp=file.resolveSibling("quest-graphics.tmp");
            try(var out=java.nio.file.Files.newOutputStream(tmp)){undo.store(out,null);}
            java.nio.file.Files.move(tmp,file,java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }else{
            opt.method_1640();
            java.nio.file.Files.deleteIfExists(file);
        }
        ClientEntry.stage("Quest performance "+fast+" view "+opt.method_42503().method_41753()+
            " simulation "+opt.method_42510().method_41753()+" entities "+opt.method_42517().method_41753());
    }
    public static void step(Object mc,boolean delta) throws Throwable {
        if(tick==null){
            tick=mc.getClass().getDeclaredMethod("method_1523",boolean.class);
            tick.setAccessible(true);
            profile((net.minecraft.class_310)mc);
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
