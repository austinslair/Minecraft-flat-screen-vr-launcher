package dev.voxyquest.vivecraft;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One predicted OpenXR display time. All poses are in metres in the same space. */
public final class QuestFrame {
    private final Matrix4f[] eyes={new Matrix4f(),new Matrix4f()};
    private final Matrix4f[] hands={new Matrix4f(),new Matrix4f()};
    private final Matrix4f[] tips={new Matrix4f(),new Matrix4f()};
    private final float[] handles=new float[2];
    private final Matrix4f aimPose=new Matrix4f();
    private final boolean[] tracked=new boolean[2];
    private final float[][] planes=new float[2][4];
    private final Matrix4f head=new Matrix4f();
    private final Vector3f position=new Vector3f();
    private final Quaternionf orientation=new Quaternionf();
    private final Matrix4f inverse=new Matrix4f();
    private int width,height;
    private float ipd;
    private boolean valid;

    private void pose(Matrix4f out,float[] data,int i) {
        position.set(data[i],data[i+1],data[i+2]);
        orientation.set(data[i+3],data[i+4],data[i+5],data[i+6]);
        if(!position.isFinite() || !orientation.isFinite() || orientation.lengthSquared()<0.01f)
            throw new IllegalArgumentException("Invalid OpenXR pose");
        out.translationRotate(position,orientation.normalize());
    }

    // head (7), two views (pose and left/right/down/up angles), right/left aims and grips (valid + pose)
    public void locate(int w,int h,float[] data) {
        valid=false;
        if(w<=0 || h<=0 || data.length!=61) throw new IllegalArgumentException("Invalid OpenXR view data");
        pose(head,data,0);
        head.invertAffine(inverse);
        for(int i=0;i<2;i++) {
            int offset=7+i*11;
            pose(eyes[i],data,offset);
            inverse.mul(eyes[i],eyes[i]);
            float[] f=planes[i];
            for(int j=0;j<4;j++) {
                float angle=data[offset+7+j];
                if(!(Math.abs(angle)<Math.PI/2)) throw new IllegalArgumentException("Invalid OpenXR FOV");
                f[j]=(float)Math.tan(angle);
            }
            if(!(f[0]<f[1] && f[2]<f[3])) throw new IllegalArgumentException("Reversed OpenXR frustum");
            int aim=29+i*8;
            int grip=aim+16;
            boolean pointing=data[aim]==1,holding=data[grip]==1;
            tracked[i]=holding || pointing;
            tips[i].identity();
            if(holding){
                pose(hands[i],data,grip+1);
                if(pointing){
                    // Vivecraft uses one origin for both hand and pointer.
                    // Anchor at the grip and rotate only the pointing direction.
                    pose(aimPose,data,aim+1);
                    hands[i].invertAffine(tips[i]).mul(aimPose);
                    handles[i]=(float)Math.toDegrees(Math.acos(Math.min(1,Math.abs(tips[i].m22()))));
                    // Vivecraft draws the fist behind its origin. Move it into the real one.
                    tips[i].setTranslation(0,0,0).translate(0,0,-FIST);
                }
            }else if(pointing) pose(hands[i],data,aim+1);
            else hands[i].identity();
        }
        ipd=eyes[0].getTranslation(position).distance(eyes[1].m30(),eyes[1].m31(),eyes[1].m32());
        width=w;height=h;valid=true;
    }
    /** Turns what the left eye sees into what both see. False when the eyes point apart. */
    boolean widen(Matrix4f out){
        if(!valid || eyes[0].m20()*eyes[1].m20()+eyes[0].m21()*eyes[1].m21()+eyes[0].m22()*eyes[1].m22()<.9999f) return false;
        float[] a=planes[0],b=planes[1];
        float l=Math.min(a[0],b[0]),r=Math.max(a[1],b[1]),d=Math.min(a[2],b[2]),u=Math.max(a[3],b[3]);
        out.identity().m00((a[1]-a[0])/(r-l)).m30((a[0]+a[1]-l-r)/(r-l))
            .m11((a[3]-a[2])/(u-d)).m31((a[2]+a[3]-d-u)/(u-d));
        return true;
    }
    public void invalidate(){valid=false;}
    public boolean valid(){return valid;}
    void requireFrame(){if(!valid) throw new IllegalStateException("No current OpenXR views");}
    int width(){requireFrame();return width;}
    int height(){requireFrame();return height;}
    float ipd(){requireFrame();return ipd;}
    /** Half the drawn fist, in metres. */
    static final float FIST=.05f;
    /** Degrees between the pointer and the controller's handle. */
    float handle(int i){return handles[i];}
    org.joml.Matrix4fc tip(int i){return tips[i];}
    void copy(Matrix4f center,Matrix4f left,Matrix4f right,Matrix4f[] controllers,boolean[] tracking){
        requireFrame();
        center.set(head);left.set(eyes[0]);right.set(eyes[1]);
        copyHands(controllers,tracking,false);
    }
    void copyHands(Matrix4f[] controllers,boolean[] tracking,boolean reverse){
        for(int i=0;i<2;i++){
            int physical=reverse?1-i:i;
            tracking[i]=tracked[physical];controllers[i].set(hands[physical]);
        }
    }
    Matrix4f projection(int eye,float near,float far){
        requireFrame();
        float[] f=planes[eye];
        return new Matrix4f().setFrustum(f[0]*near,f[1]*near,f[2]*near,f[3]*near,near,far);
    }
}
