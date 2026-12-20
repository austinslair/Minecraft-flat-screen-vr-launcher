package dev.voxyquest.runtime;

import java.lang.reflect.*;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import com.mojang.blaze3d.textures.GpuTexture;
import static org.lwjgl.glfw.GLFW.*;

/** One game tick, two views. Render thread only. */
public final class LiveVr {
    private static Object renderer,delta;
    private static boolean tick,inside,latched;
    private static Method draw;
    private static float[] pose;
    private static float body;
    private static Vector3f origin;
    private static int held,oldWidth,oldHeight;
    private static float cursorX,cursorY;
    private static long cursorTime;
    private static final int[] buttons={GLFW_KEY_W,GLFW_KEY_S,GLFW_KEY_A,GLFW_KEY_D,GLFW_KEY_SPACE,
                                        GLFW_KEY_ESCAPE,GLFW_KEY_E,-1,-2};
    private static final class Binding {
        static final Object client;
        static final Method mainCamera,position,rotate,place,orientation,yaw,setYaw,setPitch,target,color;
        static final Field x,y,z,player,screen;
        static Field texture;
        static {
            try{
                Class<?> mc=Class.forName("gfj"),cam=Class.forName("ger"),vec=Class.forName("ftm"),entity=Class.forName("cgk");
                client=mc.getMethod("V").invoke(null);
                mainCamera=Class.forName("hob").getMethod("p");
                position=cam.getMethod("b");
                rotate=cam.getDeclaredMethod("a",float.class,float.class);
                place=cam.getDeclaredMethod("a",double.class,double.class,double.class);
                rotate.setAccessible(true);place.setAccessible(true);
                orientation=cam.getMethod("g");
                x=vec.getField("g");y=vec.getField("h");z=vec.getField("i");
                player=mc.getField("s");screen=mc.getField("x");
                yaw=entity.getMethod("ec");setYaw=entity.getMethod("v",float.class);setPitch=entity.getMethod("w",float.class);
                target=mc.getMethod("l");color=Class.forName("fxt").getMethod("c");
            }catch(ReflectiveOperationException e){throw new ExceptionInInitializerError(e);}
        }
    }
    private static void invoke() throws Throwable {
        try{draw.invoke(renderer,delta,tick);}
        catch(InvocationTargetException ex){throw ex.getCause();}
    }
    public static void render(Object gameRenderer,Object timer,boolean advance) throws Throwable {
        if(draw==null){
            draw=Class.forName("hob").getMethod("a",Class.forName("gez"),boolean.class);
            ClientEntry.stage("GLES stereo render hook ready");
        }
        renderer=gameRenderer;delta=timer;tick=advance;
        try{
            if(!Gles.xrFrame()){
                if(inside){
                    inside=false;
                    keys(0);
                    glfwSetWindowSize(ClientPlatform.window,oldWidth,oldHeight);
                    origin=null;latched=false;
                }
                invoke();
            }
        }finally{renderer=null;delta=null;pose=null;}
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
    private static float degrees(float radians){return (float)Math.toDegrees(radians);}
    private static Quaternionf orientation(){
        return new Quaternionf().rotationY((float)Math.PI-(float)Math.toRadians(body))
            .mul(new Quaternionf(pose[3],pose[4],pose[5],pose[6]));
    }
    private static Vector3f angles(){return orientation().getEulerAnglesYXZ(new Vector3f());}
    private static void controls(Object player,int width,int height) throws ReflectiveOperationException {
        if(Math.abs(pose[13])<.35f) latched=false;
        if(!latched && Math.abs(pose[13])>.75f){body+=Math.copySign(30f,pose[13]);latched=true;}
        int flags=(int)pose[15],bits=0;
        if(Binding.screen.get(Binding.client)==null){
            if(pose[12]>.35f) bits|=1;if(pose[12]<-.35f) bits|=2;
            if(pose[11]<-.35f) bits|=4;if(pose[11]>.35f) bits|=8;
            var a=angles();
            float desired=180f-degrees(a.y);
            float previous=(float)Binding.yaw.invoke(player);
            Binding.setYaw.invoke(player,previous+(float)Math.IEEEremainder(desired-previous,360));
            Binding.setPitch.invoke(player,-degrees(a.x));
            cursorTime=0;
        }else{
            long now=System.nanoTime();
            if(cursorTime==0){cursorX=width*.5f;cursorY=height*.5f;}
            float scale=width*Math.min(.05f,(now-cursorTime)*1e-9f);
            cursorTime=now;
            if(Math.abs(pose[11])>.15f) cursorX+=pose[11]*scale;
            if(Math.abs(pose[12])>.15f) cursorY-=pose[12]*scale;
            cursorX=Math.max(0,Math.min(width-1,cursorX));
            cursorY=Math.max(0,Math.min(height-1,cursorY));
            long win=ClientPlatform.window;
            var cursor=glfwSetCursorPosCallback(win,null);
            if(cursor!=null){
                glfwSetCursorPosCallback(win,cursor);
                cursor.invoke(win,cursorX,cursorY);
            }
        }
        keys(bits|((flags&4)<<2)|((flags&8)<<2)|((flags&16)<<2)|((flags&3)<<7));
    }
    public static void camera() throws ReflectiveOperationException {
        if(pose==null || origin==null) return;
        Object cam=Binding.mainCamera.invoke(renderer);
        var a=angles();
        Binding.rotate.invoke(cam,180f-degrees(a.y),-degrees(a.x));
        ((Quaternionf)Binding.orientation.invoke(cam)).set(orientation());
        var p=Binding.position.invoke(cam);
        var shift=new Vector3f(pose[0],pose[1],pose[2]).sub(origin)
                .rotateY((float)Math.PI-(float)Math.toRadians(body));
        Binding.place.invoke(cam,Binding.x.getDouble(p)+shift.x,Binding.y.getDouble(p)+shift.y,Binding.z.getDouble(p)+shift.z);
    }
    public static void projection(Matrix4f m){
        if(pose==null || m.m23()!=-1f) return;
        float l=(float)Math.tan(pose[7]),r=(float)Math.tan(pose[8]);
        float b=(float)Math.tan(pose[9]),t=(float)Math.tan(pose[10]);
        m.m00(2f/(r-l)).m11(2f/(t-b)).m20((r+l)/(r-l)).m21((t+b)/(t-b));
    }
    public static long eye(int index,int width,int height,float[] sample) throws Throwable {
        Object player=Binding.player.get(Binding.client);
        if(!inside){
            int[] w={0},h={0};glfwGetWindowSize(ClientPlatform.window,w,h);
            oldWidth=w[0];oldHeight=h[0];inside=true;
            glfwSetWindowSize(ClientPlatform.window,width,height);
        }
        pose=sample;
        try{
            if(player!=null && origin==null){
                origin=new Vector3f(sample[16],sample[17],sample[18]);
                body=(float)Binding.yaw.invoke(player);
            }
            if(index==0 && player!=null) controls(player,width,height);
            invoke();
            var texture=(GpuTexture)Binding.color.invoke(Binding.target.invoke(Binding.client));
            if(Binding.texture==null){
                Binding.texture=texture.getClass().getDeclaredField("id");
                Binding.texture.setAccessible(true);
            }
            return ((long)Binding.texture.getInt(texture)<<32)|((long)texture.getWidth(0)<<16)|texture.getHeight(0);
        }finally{pose=null;}
    }
}
