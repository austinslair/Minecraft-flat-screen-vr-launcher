package dev.voxyquest.vivecraft;
import org.joml.Matrix4f;
public class PoseTest {
    public static void main(String[] args){
        QuestFrame frame=new QuestFrame();
        float[] d=new float[45];
        d[0]=2;d[1]=1.7f;d[6]=1;
        for(int i=0;i<2;i++){
            int o=7+i*11;
            d[o]=2+(i==0?-.032f:.032f);d[o+1]=1.7f;d[o+6]=1;
            d[o+7]=i==0?-.9f:-.7f;d[o+8]=i==0?.7f:.9f;d[o+9]=-.8f;d[o+10]=.8f;
        }
        d[29]=1;d[30]=2.3f;d[36]=1;
        frame.locate(1600,1700,d);
        Matrix4f a=new Matrix4f(),b=new Matrix4f(),c=new Matrix4f();
        Matrix4f[] hands={new Matrix4f(),new Matrix4f()};
        boolean[] tracked={false,true};
        frame.copy(a,b,c,hands,tracked);
        assert tracked[0] && !tracked[1] && hands[0].m30()==2.3f;
        assert Math.abs(frame.ipd()-.064f)<1e-5 && b.m30()<0 && c.m30()>0 && b.m31()==0;
        assert frame.projection(0,.01f,100).m20()<0 && frame.projection(1,.01f,100).m20()>0;
        d[7]=Float.NaN;
        try{frame.locate(1,1,d);throw new AssertionError();}catch(IllegalArgumentException expected){}
        assert !frame.valid();
        System.out.println("OpenXR view, controller and projection checks passed");
    }
}
