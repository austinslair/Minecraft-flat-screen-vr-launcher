package dev.voxyquest.runtime;
import java.lang.reflect.*;
import org.vivecraft.client_vr.VRState;
import dev.voxyquest.vivecraft.*;
import static org.lwjgl.glfw.GLFW.*;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

/** Wrap the outer game tick only. Vivecraft owns camera, tracking, GUI and both render passes. */
public final class QuestLoop {
    private static Object client;
    private static Method tick;
    private static boolean advance;
    private static int held;
    private static boolean turned;
    private static final int[] buttons={GLFW_KEY_W,GLFW_KEY_S,GLFW_KEY_A,GLFW_KEY_D,GLFW_KEY_SPACE,
                                        GLFW_KEY_ESCAPE,GLFW_KEY_E,-1,-2};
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
                    keys(0);turned=false;FRAME.invalidate();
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
        int flags=(int)controls[4];
        int bits=(controls[1]>.35f?1:controls[1]<-.35f?2:0)|(controls[0]<-.35f?4:controls[0]>.35f?8:0);
        keys(bits|((flags&28)<<2)|((flags&3)<<7));
        if(Math.abs(controls[2])<.35f) turned=false;
        if(!turned && Math.abs(controls[2])>.75f){
            var settings=org.vivecraft.client_vr.ClientDataHolderVR.getInstance().vrSettings;
            settings.worldRotation=(settings.worldRotation+360+Math.copySign(30f,controls[2]))%360;
            turned=true;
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
        var renderer=QuestRenderer.ready;
        if(renderer==null) return null;
        QuestRenderer.ready=null;
        return renderer.textures();
    }
    private static void keys(int bits){
        if(bits==held) return;
        long window=ClientPlatform.window;
        var k=glfwSetKeyCallback(window,null);
        var m=glfwSetMouseButtonCallback(window,null);
        if(k!=null) glfwSetKeyCallback(window,k);
        if(m!=null) glfwSetMouseButtonCallback(window,m);
        for(int i=0;i<buttons.length;i++){
            int bit=1<<i;
            if(((bits^held)&bit)==0) continue;
            int state=(bits&bit)!=0?GLFW_PRESS:GLFW_RELEASE;
            if(buttons[i]>=0 && k!=null) k.invoke(window,buttons[i],0,state,0);
            if(buttons[i]<0 && m!=null) m.invoke(window,-buttons[i]-1,state,0);
        }
        held=bits;
    }
}
