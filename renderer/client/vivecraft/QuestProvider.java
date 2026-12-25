package dev.voxyquest.vivecraft;

import java.util.List;
import net.minecraft.class_310;
import net.minecraft.class_304;
import org.joml.*;
import org.vivecraft.client.VivecraftVRMod;
import org.vivecraft.client_vr.ClientDataHolderVR;
import org.vivecraft.client_vr.provider.*;
import org.vivecraft.client_vr.provider.nullvr.NullVRHapticScheduler;
import org.vivecraft.client_vr.provider.openvr_lwjgl.VRInputAction;

/** Fabric intermediary names, targeting official Vivecraft 1.21.11-1.3.19. */
public final class QuestProvider extends MCVR {
    public static final QuestFrame FRAME=new QuestFrame();
    private static final float[] idle=new float[16];
    private static float[] sample=idle;
    private TouchInput touch;
    private ModKeys modKeys;
    public static QuestProvider current(){return MCVR.get() instanceof QuestProvider p?p:null;}
    public static void controls(float[] values){sample=values;}
    public static void clearControls(){
        sample=idle;
        QuestProvider p=current();
        if(p!=null && p.touch!=null) p.touch.release();
    }
    public QuestProvider(class_310 client,ClientDataHolderVR holder){
        super(client,holder,VivecraftVRMod.INSTANCE);
        hapticScheduler=new NullVRHapticScheduler();
    }
    @Override public boolean init(){
        if(!FRAME.valid()) return false;
        if(!initialized){
            populateInputActions();
            touch=new TouchInput(getInputActions());
            modKeys=new ModKeys(this,mc);
        }
        initialized=initSuccess=true;
        readPose();
        return true;
    }
    private void readPose(){
        FRAME.copy(hmdPose,hmdPoseLeftEye,hmdPoseRightEye,controllerPose,controllerTracking);
        if(dh.vrSettings.reverseHands) FRAME.copyHands(controllerPose,controllerTracking,true);
        headIsTracking=true;
        // Vivecraft tilts held items by the angle between the pointer and the handle.
        // Its own provider measures it once. Keep the last one while a hand is lost.
        int hand=dh.vrSettings.reverseHands?1:0;
        if(FRAME.handle(hand)>0) gunAngle=FRAME.handle(hand);
        gunStyle=gunAngle>10;
    }
    @Override public void poll(long index){
        if(!initialized || !FRAME.valid()){headIsTracking=false;return;}
        readPose();
        updateAim();
        processInputs();
        hmdSampling();
    }
    @Override public void destroy(){clearControls();super.destroy();initialized=false;headIsTracking=false;}
    @Override public String getName(){return "Voxy GLES OpenXR";}
    @Override public String getRuntimeName(){return "Quest OpenXR";}
    @Override public boolean isActive(){return FRAME.valid();}
    @Override public float getIPD(){return FRAME.ipd();}
    @Override public VRRenderer createVRRenderer(){return new QuestRenderer(this);}
    @Override public void processInputs(){
        var screen=mc.field_1755;
        if(touch!=null) touch.poll(sample,screen!=null,dh,ignorePressesNextFrame);
        ignorePressesNextFrame=false;
        if(modKeys!=null) modKeys.poll(mc,screen);
    }
    public ControllerType getOriginControllerType(long id){
        return TouchInput.hand((int)id,dh.vrSettings.reverseHands);
    }
    @Override protected ControllerType findActiveBindingControllerType(class_304 key){
        var action=getInputAction(key);
        return action==null?null:getOriginControllerType(action.getLastOrigin());
    }
    @Override public Vector2fc getPlayAreaSize(){return new Vector2f();}
    @Override public void refreshControllerTransforms(){}
    @Override public Matrix4fc getControllerComponentTransform(int i,String name){
        return i>=0 && i<2 && "tip".equals(name)?FRAME.tip(dh.vrSettings.reverseHands?1-i:i):new Matrix4f();
    }
    @Override public List<Long> getOrigins(VRInputAction action){return touch==null?List.of():touch.origins(action);}
    @Override public String getOriginName(long origin){return TouchInput.label((int)origin);}
}
