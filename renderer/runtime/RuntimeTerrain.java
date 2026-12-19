package dev.voxyquest.runtime;

import android.content.Context;
import android.graphics.*;
import android.opengl.*;
import android.opengl.Matrix;
import android.view.MotionEvent;
import java.io.*;
import java.nio.*;
import java.util.zip.ZipFile;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import static android.opengl.GLES20.*;

/** Read-only surface of the columns generated in the OpenJDK process. */
final class RuntimeTerrain extends GLSurfaceView implements GLSurfaceView.Renderer {
    private static final int N=48;
    private final int[][] cells=new int[N][N];
    private final Bitmap atlas;
    private final float[] projection=new float[16], view=new float[16], mvp=new float[16];
    private FloatBuffer mesh;
    private int program, count, width, height, bottom=320, top=-64;
    private float lastX,lastY;
    private volatile float yaw=38,pitch=34,zoom=1;
    final long seed;
    final int x0,z0;

    RuntimeTerrain(Context context) throws IOException {
        super(context);
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(context.openFileInput("terrain.bin")))){
            if(in.readInt()!=N) throw new IOException("Unexpected terrain dimensions");
            seed=in.readLong(); x0=in.readInt(); z0=in.readInt();
            for(int z=0;z<N;z++) for(int x=0;x<N;x++) {
                cells[z][x]=in.readUnsignedShort();
                int y=level(x,z);
                if(y< -64 || y>319) throw new IOException("Invalid column");
                bottom=Math.min(bottom,y);
                top=Math.max(top,y);
            }
        }
        bottom-=5;
        // Resolve materials in memory from the verified game installation.
        // Surface colors are for preview only, before Minecraft's biome pass.
        atlas=Bitmap.createBitmap(80,16,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(atlas);
        String[] blocks={"grass_block_top","dirt","stone","sand","water_still"};
        try(ZipFile client=new ZipFile(new File(context.getFilesDir(),"client.jar"))) {
            for(int i=0;i<blocks.length;i++) {
                {
                    java.util.zip.ZipEntry file=client.getEntry("assets/minecraft/textures/block/"+blocks[i]+".png");
                    if(file==null) throw new IOException("Missing terrain material "+blocks[i]);
                    try(InputStream stream=client.getInputStream(file)) {
                        Bitmap image=BitmapFactory.decodeStream(stream);
                        if(image==null) throw new IOException("Cannot read "+blocks[i]);
                        canvas.drawBitmap(image,new Rect(0,0,image.getWidth(),image.getWidth()),new Rect(i*16,0,i*16+16,16),null);
                        image.recycle();
                    }
                }
            }
        }
        build();
        setEGLContextClientVersion(2);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    private int level(int x,int z) {
        if(x<0||z<0||x>=N||z>=N) return bottom;
        return (cells[z][x]>>1)-64;
    }

    private void point(float x,float y,float z,float u,float v,int material,float light) {
        mesh.put(x-N*.5f).put(y-(bottom+top)*.5f).put(z-N*.5f);
        mesh.put(u).put(v).put(material).put(light);
    }
    private void face(int x,int z,int y,int dx,int dz,int down,int material,float light) {
        int depth=down==0?1:down;
        point(x,y,z,0,0,material,light);
        point(x+dx,y,z+dz,1,0,material,light);
        point(x+dx,y-down,z+dz+(down==0?1:0),1,depth,material,light);
        point(x,y,z,0,0,material,light);
        point(x+dx,y-down,z+dz+(down==0?1:0),1,depth,material,light);
        point(x,y-down,z+(down==0?1:0),0,depth,material,light);
    }
    private void side(int x,int z,int y,int dx,int dz,int drop,int material,float light) {
        if(drop<=0) return;
        int cap=Math.min(drop,3);
        face(x,z,y,dx,dz,cap,material,light);
        if(drop>cap) face(x,z,y-cap,dx,dz,drop-cap,2,light);
    }
    private void build() {
        mesh=ByteBuffer.allocateDirect(N*N*9*6*7*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for(int z=0;z<N;z++) for(int x=0;x<N;x++) {
            int y=level(x,z);
            boolean water=(cells[z][x]&1)!=0;
            int tile=water?4:y<=64?3:0, soil=tile==0?1:tile;
            float light=level(x-1,z)>y||level(x,z-1)>y?.82f:1f;
            face(x,z,y,1,0,0,tile,light);
            side(x,z,y,0,1,y-level(x-1,z),soil,.86f);
            side(x+1,z,y,0,1,y-level(x+1,z),soil,.64f);
            side(x,z,y,1,0,y-level(x,z-1),soil,.8f);
            side(x,z+1,y,1,0,y-level(x,z+1),soil,.72f);
        }
        count=mesh.position()/7;
        mesh.flip();
    }

    private int shader(int kind,String source) {
        int id=glCreateShader(kind);
        glShaderSource(id,source);
        glCompileShader(id);
        int[] ok=new int[1];
        glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        if(ok[0]==0) throw new IllegalStateException(glGetShaderInfoLog(id));
        return id;
    }

    public void onSurfaceCreated(GL10 ignored,EGLConfig config) {
        program=glCreateProgram();
        glAttachShader(program,shader(GL_VERTEX_SHADER,
            "uniform mat4 mvp; attribute vec3 pos; attribute vec4 data; varying highp vec4 v;"+
            "void main(){v=data;gl_Position=mvp*vec4(pos,1.0);}"));
        glAttachShader(program,shader(GL_FRAGMENT_SHADER,
            "precision highp float; varying highp vec4 v; uniform sampler2D tiles;"+
            "void main(){vec2 uv=fract(v.xy);uv.x=(uv.x+floor(v.z+.5))*.2;"+
            "vec3 c=texture2D(tiles,uv).rgb;"+
            "if(v.z<.5)c*=vec3(.54,.89,.29);if(v.z>3.5)c=vec3(.04,.28,.55)+c*.32;"+
            "gl_FragColor=vec4(c*v.w,1.0);}"));
        glLinkProgram(program);
        glUseProgram(program);
        int[] name=new int[1];
        glGenTextures(1,name,0);
        glBindTexture(GL_TEXTURE_2D,name[0]);
        GLUtils.texImage2D(GL_TEXTURE_2D,0,atlas,0);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glEnable(GL_DEPTH_TEST);
        glClearColor(.55f,.79f,.95f,1);
    }

    public void onSurfaceChanged(GL10 ignored,int w,int h) {
        glViewport(0,0,w,h); width=w; height=h;
    }

    public void onDrawFrame(GL10 ignored) {
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        float aspect=(float)width/height;
        float span=Math.max(36,(top-bottom)*.55f+25)/Math.min(1,aspect)/zoom;
        Matrix.orthoM(projection,0,-span*aspect,span*aspect,-span,span,-256,256);
        Matrix.setRotateM(view,0,pitch,1,0,0);
        Matrix.rotateM(view,0,yaw,0,1,0);
        Matrix.multiplyMM(mvp,0,projection,0,view,0);
        glUniformMatrix4fv(glGetUniformLocation(program,"mvp"),1,false,mvp,0);
        int pos=glGetAttribLocation(program,"pos"),data=glGetAttribLocation(program,"data");
        glEnableVertexAttribArray(pos);
        glEnableVertexAttribArray(data);
        mesh.position(0);
        glVertexAttribPointer(pos,3,GL_FLOAT,false,28,mesh);
        mesh.position(3);
        glVertexAttribPointer(data,4,GL_FLOAT,false,28,mesh);
        glDrawArrays(GL_TRIANGLES,0,count);
    }

    void zoom(float factor) {zoom=Math.max(.7f,Math.min(4,zoom*factor)); requestRender();}
    @Override public boolean onTouchEvent(MotionEvent event) {
        float x=event.getX(),y=event.getY();
        if(event.getActionMasked()==MotionEvent.ACTION_MOVE) {
            yaw+=(x-lastX)*180/Math.max(1,getWidth());
            pitch=Math.max(6,Math.min(88,pitch+(y-lastY)*120/Math.max(1,getHeight())));
            requestRender();
        }
        lastX=x; lastY=y;
        return true;
    }
}
