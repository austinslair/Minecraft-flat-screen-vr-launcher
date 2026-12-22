package dev.voxyquest.vivecraft;
import org.joml.Matrix4f;
public class PoseTest {
    public static void main(String[] args){
        QuestFrame frame=new QuestFrame();
        float[] d=new float[61];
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
        // One search for both eyes covers the outer edge of each and nothing beyond.
        assert frame.widen(a);
        var edge=new org.joml.Vector4f();
        for(int i=0;i<2;i++) for(int side=-1;side<2;side+=2){
            float tan=(float)Math.tan(d[7+i*11+(side<0?7:8)]);
            a.mul(frame.projection(0,.01f,100),new Matrix4f()).transform(edge.set(tan*3,0,-3,1));
            boolean outer=(i==0)==(side<0);
            assert outer?Math.abs(edge.x/edge.w-side)<1e-4:Math.abs(edge.x/edge.w)<.999f;
        }
        // Turn 90 degrees, with the runtime reporting eye offsets in world Z.
        d[4]=d[6]=d[11]=d[13]=d[22]=d[24]=(float)Math.sqrt(.5);
        d[7]=d[18]=2; d[9]=.032f; d[20]=-.032f;
        d[45]=1; d[46]=2.25f; d[49]=d[52]=(float)Math.sqrt(.5);
        frame.locate(1440,1440,d);
        frame.copy(a,b,c,hands,tracked);
        assert Math.abs(b.m30()+.032f)<1e-5 && Math.abs(c.m30()-.032f)<1e-5;
        assert Math.abs(a.mul(b,new Matrix4f()).m32()-.032f)<1e-5;
        assert hands[0].m30()==2.25f && Math.abs(hands[0].m11())<1e-5;
        assert Math.abs(hands[0].mul(frame.tip(0),new Matrix4f()).m11()-1)<1e-5;
        assert Math.abs(frame.handle(0)-90)<1e-3;
        assert Math.abs(hands[0].mul(frame.tip(0),new Matrix4f()).transformPosition(new org.joml.Vector3f(0,0,QuestFrame.FIST)).x-2.25f)<1e-5;
        // The held pixel is in the fist and the stick points along the handle.
        for(int angle=0;angle<90;angle+=15) for(boolean torch:new boolean[]{false,true}){
            float px=torch?8:4,py=torch?3:4;
            var turn=QuestItems.turn(torch,angle);
            var at=QuestItems.offset(px,py,turn);
            var held=turn.transform(QuestItems.sprite(px,py).mul(.7f)).add(at);
            assert held.distance(QuestItems.FIST)<1e-5;
            var end=turn.transform(QuestItems.sprite(torch?8:12,torch?10:12).mul(.7f)).add(at).sub(held).normalize();
            assert Math.abs(end.x)<1e-5 && Math.abs(Math.toDegrees(Math.atan2(end.y,-end.z))-angle)<1e-2:angle+" "+end;
        }
        d[7]=Float.NaN;
        try{frame.locate(1,1,d);throw new AssertionError();}catch(IllegalArgumentException expected){}
        assert !frame.valid();
        System.out.println("OpenXR view, controller and projection checks passed");
    }
}
