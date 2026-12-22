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
    private static boolean advance,loaded;
    // Minecraft draws hundreds of frames while it still loads textures. Vivecraft
    // needs finished atlases, so VR waits until the loading screen is gone.
    private static boolean loaded(Object mc) throws java.io.IOException {
        if(!loaded && ((net.minecraft.class_310)mc).method_18506()==null){
            loaded=true;
            ClientEntry.time("Minecraft menu ready");
            java.nio.file.Files.writeString(java.nio.file.Path.of("client-ready"),"");
            System.setProperty("voxy.menu","true"); // See Preload.
            java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("shenandoah-trial")); // See host.cpp.
        }
        return loaded;
    }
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
        if(uploaded>=64 || (uploaded>0 && System.nanoTime()-uploadStart>=share(900_000L))) return null;
        Object task=queue.poll();
        if(task!=null && uploaded++==0) uploadStart=System.nanoTime();
        return task;
    }
    // Twice a minute in the exported log, to see on a headset what limits the frame rate.
    private static long told;
    private static void tell(net.minecraft.class_310 mc){
        long now=System.nanoTime();
        if(mc.field_1687==null || now-told<30_000_000_000L) return;
        told=now;
        var text=new StringBuilder("Render distance ").append(mc.field_1690.method_38521()).append(", ").append(Gles.drawPath());
        for(var gc:java.lang.management.ManagementFactory.getGarbageCollectorMXBeans())
            text.append(", ").append(gc.getName()).append(' ').append(gc.getCollectionCount()).append("x ").append(gc.getCollectionTime()).append(" ms");
        var vm=Runtime.getRuntime();
        text.append(", heap ").append((vm.totalMemory()-vm.freeMemory())>>20).append(" of ").append(vm.maxMemory()>>20).append(" MB");
        boolean vr=FRAME.valid();
        java.util.concurrent.CompletableFuture.runAsync(()->{
            try{
                ClientEntry.time(text.toString());
                // The next start in a window clears that file. This one keeps the last VR session.
                if(vr) java.nio.file.Files.writeString(java.nio.file.Path.of("openxr.log"),text+"\n",
                    java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
            }catch(java.io.IOException ignored){}
        });
    }
    // A new chunk brings light for its 24 sections. Minecraft applied ten or more chunks in
    // one frame, and copied its whole light map after every frame that had any.
    private static int frames;
    private static long lit,frameStart,frameTime,joined;
    private static java.lang.ref.WeakReference<Object> world=new java.lang.ref.WeakReference<>(null);
    private static volatile boolean smoothing;
    /** A budget for a frame at 120 Hz. Slower frames get more, so the same work is done per second. */
    private static long share(long budget){return Math.max(budget,(long)(budget*(frameTime/8_333_333.)));}
    private static long lightStart;
    private static int lightFrame=-1,lightsDone,lightsDue;
    public static Object nextLight(java.util.Deque<?> queue){
        // Never fall far behind, and do not hold up a loading screen.
        if(!smoothing || queue.size()>=400) return queue.poll();
        long now=System.nanoTime();
        if(lightFrame!=frames){
            lightFrame=frames;lightStart=now;lightsDone=0;
            // Chunks stay invisible until their light is there, so empty the queue within 0.4 s.
            lightsDue=1+(int)(queue.size()*frameTime/400_000_000L);
        }
        if(lightsDone>=lightsDue && now-lightStart>=share(500_000L)) return null;
        lightsDone++;
        return queue.poll();
    }
    public static int light(net.minecraft.class_3568 engine){
        // At most 33 ms late.
        long now=System.nanoTime();
        if(smoothing && now-lit<25_000_000L) return 0;
        lit=now;
        return engine.method_15516();
    }
    // The server sends chunks in batches. Reading a whole batch took longer than a frame.
    // The order stays, and a queue that does not empty gets more time.
    private static Thread renderer;
    private static int packetFrame=-1;
    private static long packetStart,packetsEmpty;
    public static boolean packetsDone(java.util.Queue<?> queue){
        boolean done=queue.isEmpty();
        if(!smoothing || Thread.currentThread()!=renderer) return done;
        long now=System.nanoTime();
        if(done){packetsEmpty=now;return true;}
        if(packetFrame!=frames){packetFrame=frames;packetStart=now;return false;}
        return now-packetStart>(now-packetsEmpty<300_000_000L?share(1_200_000L):share(4_000_000L)) && chunkNext(queue);
    }
    // Only ever stop in front of a chunk. A teleport and the floor placed under it in the
    // same server tick must arrive together, or the player falls through.
    private static java.lang.reflect.Method packet;
    private static boolean chunkNext(java.util.Queue<?> queue){
        Object next=queue.peek();
        if(next==null) return false;
        try{
            if(packet==null){
                var method=next.getClass().getDeclaredMethod("comp_4822");
                method.setAccessible(true);
                packet=method;
            }
            return packet.invoke(next) instanceof net.minecraft.class_2672;
        }catch(ReflectiveOperationException | RuntimeException unknown){return false;}
    }
    // Copying the blocks for a builder thread takes time too. The list starts nearby, and
    // what does not fit stays marked for the next frame. Player edits always go through.
    private static int scheduled,scheduleFrame=-1;
    public static boolean wanted(net.minecraft.class_846.class_851 section){
        if(!section.method_3672()) return false;
        if(!smoothing || section.method_3661()) return true;
        if(scheduleFrame!=frames){scheduleFrame=frames;scheduled=0;}
        return scheduled++<share(6);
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
                    if(frame(true)) return;
                }finally{advance=old;inLoadingTick=false;}
            }
            try{tick.invoke(mc,delta);}
            catch(InvocationTargetException e){throw e.getCause();}
            return;
        }
        client=mc;advance=delta;frames++;renderer=Thread.currentThread();
        long now=System.nanoTime();
        // Smooth, because one hitch must not cause the next.
        frameTime+=(Math.min(now-frameStart,200_000_000L)-frameTime)/10;
        // Just after joining a world, or below 40 fps, chunks should simply arrive quickly.
        var game=(net.minecraft.class_310)mc;
        if(world.get()!=game.field_1687){world=new java.lang.ref.WeakReference<>(game.field_1687);joined=now;}
        smoothing=game.field_1687!=null && game.field_1755==null && frameTime<25_000_000L && now-joined>8_000_000_000L;
        frameStart=now;
        dev.voxyquest.runtime.Workers.loading(game.field_1687==null || now-joined<8_000_000_000L);
        // Drawing the map of a world that is being made took a tenth of all CPU time.
        if(game.field_1755 instanceof net.minecraft.class_3928 && !FRAME.valid()) java.util.concurrent.locks.LockSupport.parkNanos(25_000_000L);
        describe(game,now);
        tell((net.minecraft.class_310)mc);
        loaded(mc);
        try{
            if(!frame(false)){
                if(FRAME.valid()){
                    QuestProvider.clearControls();
                    FRAME.invalidate();
                }
                VRState.VR_ENABLED=false;
                boolean playing=loaded; // Loading also restores the saved setting.
                invoke();
                // The title screen button and the hotkey write this field directly.
                if(VRState.VR_ENABLED){
                    VRState.VR_ENABLED=false;
                    if(playing) Gles.requestVr(true);
                }
            }
        }finally{client=null;}
    }
    // Java may use more memory for a far view. A near one keeps the headset's memory free.
    private static boolean far;
    private static void memory(int distance){
        long most=Runtime.getRuntime().maxMemory();
        if(distance>16==far || most<=1536L<<20) return;
        far=distance>16;
        try{
            java.lang.management.ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class)
                .setVMOption("SoftMaxHeapSize",Long.toString(far?most:1536L<<20));
        }catch(RuntimeException fixed){System.err.println("VoxyClient memory: "+fixed);}
    }
    // What was on screen, and how long Java compiled meanwhile, for the exported log.
    private static long described,compiled;
    private static void describe(net.minecraft.class_310 game,long now){
        if(now-described<1_000_000_000L) return;
        described=now;
        memory(game.field_1690.method_38521());
        var screen=game.field_1755;
        long total=java.lang.management.ManagementFactory.getCompilationMXBean().getTotalCompilationTime();
        Gles.scene((screen!=null?screen.getClass().getName():game.field_1687!=null?"playing":"loading")+", compiling "+(total-compiled)+" ms/s");
        compiled=total;
    }
    // The headset copy must not disturb the OpenGL state that older versions remember.
    private static final boolean CLASSIC=Boolean.getBoolean("voxy.classic");
    private static void keepState(boolean save){if(CLASSIC) Gles.keepState(save);}
    private static boolean frame(boolean loading){
        keepState(true);
        try{return loading?Gles.loadingFrame():Gles.xrFrame();}
        finally{keepState(false);}
    }
    private static void invoke() throws Throwable {
        try{tick.invoke(client,advance);}
        catch(InvocationTargetException e){throw e.getCause();}
    }
    // First nested tick uses the already located outer poses.
    public static long[] loadingPair() throws Throwable {
        keepState(false);
        try{return loadingPairs();}finally{keepState(true);}
    }
    private static long[] loadingPairs() throws Throwable {
        QuestRenderer.ready=null;
        invoke();
        return takePair();
    }
    public static long[] render(int width,int height,float[] poses,float[] controls) throws Throwable {
        keepState(false);
        try{return renderPair(width,height,poses,controls);}finally{keepState(true);}
    }
    private static long[] renderPair(int width,int height,float[] poses,float[] controls) throws Throwable {
        if(!VRState.VR_INITIALIZED && !loaded(client)){
            VRState.VR_ENABLED=false;
            invoke();
            return null;
        }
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
        }else{
            invoke();
            // The player switched VR off in a menu. Go back to the window.
            if(!VRState.VR_ENABLED && VRState.VR_INITIALIZED){
                Gles.exitVr();
                return null;
            }
        }
        // Vivecraft deliberately delays initialization for one connecting frame.
        if(!VRState.VR_INITIALIZED && VRState.VR_ENABLED) return null;
        if(!VRState.VR_INITIALIZED){
            // Vivecraft already shows its own error screen. Return to the desktop
            // window, where the player can read it, and keep it for Export log.
            java.nio.file.Files.writeString(java.nio.file.Path.of("openxr.log"),"\nVivecraft did not start: "+failure(mc.field_1755)+"\n",
                java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
            QuestProvider.clearControls();
            FRAME.invalidate();
            Gles.exitVr();
            return null;
        }
        return takePair();
    }
    private static String failure(Object screen){
        try{
            var field=screen.getClass().getDeclaredField("error");
            field.setAccessible(true);
            String text=((net.minecraft.class_2561)field.get(screen)).getString();
            return text.substring(0,Math.min(1500,text.length()));
        }catch(ReflectiveOperationException | RuntimeException e){return "see latest.log";}
    }
    private static long[] takePair(){
        var renderer=QuestRenderer.ready;
        if(renderer==null) return null;
        QuestRenderer.ready=null;
        return renderer.textures();
    }
}
