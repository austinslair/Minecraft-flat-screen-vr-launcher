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
    public QuestProvider(class_310 client,ClientDataHolderVR holder){
        super(client,holder,VivecraftVRMod.INSTANCE);
        hapticScheduler=new NullVRHapticScheduler();
    }
    @Override public boolean init(){
        if(!FRAME.valid()) return false;
        if(!initialized) populateInputActions();
        initialized=initSuccess=true;
        readPose();
        return true;
    }
    private void readPose(){
        FRAME.copy(hmdPose,hmdPoseLeftEye,hmdPoseRightEye,controllerPose,controllerTracking);
        headIsTracking=true;
    }
    @Override public void poll(long index){
        if(!initialized || !FRAME.valid()){headIsTracking=false;return;}
        readPose();
        updateAim();
        processInputs();
        hmdSampling();
    }
    @Override public void destroy(){super.destroy();initialized=false;headIsTracking=false;}
    @Override public String getName(){return "Voxy GLES OpenXR";}
    @Override public String getRuntimeName(){return "Quest OpenXR";}
    @Override public boolean isActive(){return FRAME.valid();}
    @Override public float getIPD(){return FRAME.ipd();}
    @Override public VRRenderer createVRRenderer(){return new QuestRenderer(this);}
    @Override public void processInputs(){ignorePressesNextFrame=false;}
    @Override protected ControllerType findActiveBindingControllerType(class_304 key){return null;}
    @Override public Vector2fc getPlayAreaSize(){return new Vector2f();}
    @Override public void refreshControllerTransforms(){}
    @Override public Matrix4fc getControllerComponentTransform(int i,String name){
        return i>=0 && i<2 && "tip".equals(name)?FRAME.tip(i):new Matrix4f();
    }
    @Override public List<Long> getOrigins(VRInputAction action){return List.of();}
    @Override public String getOriginName(long origin){return "";}
}
