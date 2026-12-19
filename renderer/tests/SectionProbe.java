package dev.voxyquest.tests;

import java.lang.instrument.ClassFileTransformer;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.ProtectionDomain;
import java.util.*;
import jdk.internal.org.objectweb.asm.*;
import static org.lwjgl.opengl.GL30.*;

/** CI only. Forward solid and cutout sections before vanilla consumes its temporary buffers. */
public final class SectionProbe implements ClassFileTransformer {
    private static final Properties names=new Properties();
    private static final java.util.concurrent.atomic.AtomicLong sequence=new java.util.concurrent.atomic.AtomicLong();
    private static volatile boolean active;
    private static volatile Throwable failure;
    private static String key(String id){return names.getProperty(id);}

    SectionProbe() throws Exception {
        try(var input=Files.newInputStream(Path.of("client.properties"))){names.load(input);}
    }

    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,
                                      ProtectionDomain domain,byte[] bytes){
        if(!key("compiler").equals(name)) return null;
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String name,String desc,String sig,String[] errors){
                var method=super.visitMethod(flags,name,desc,sig,errors);
                if(!name.equals(key("compile")) || !desc.endsWith(")L"+key("result")+";")) return method;
                return new MethodVisitor(Opcodes.ASM9,method){
                    @Override public void visitCode(){
                        super.visitCode();
                        super.visitVarInsn(Opcodes.ALOAD,(flags&Opcodes.ACC_STATIC)==0?1:0);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/tests/SectionProbe",
                                              "begin","(Ljava/lang/Object;)V",false);
                    }
                    @Override public void visitInsn(int op){
                        if(op==Opcodes.ARETURN){
                            super.visitInsn(Opcodes.DUP);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/voxyquest/tests/SectionProbe",
                                                  "capture","(Ljava/lang/Object;)V",false);
                        }
                        super.visitInsn(op);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }

    // The optimized client drops argument locals before ARETURN.
    private record Work(int x,int y,int z,long revision){}
    private static final ThreadLocal<Work> compiling=new ThreadLocal<>();
    public static void begin(Object position){
        compiling.remove();
        if(!active || failure!=null) return;
        long revision=sequence.incrementAndGet();
        try {
            var type=position.getClass();
            int x=(int)type.getMethod(key("x")).invoke(position);
            int y=(int)type.getMethod(key("y")).invoke(position);
            int z=(int)type.getMethod(key("z")).invoke(position);
            compiling.set(new Work(x,y,z,revision));
        } catch(Throwable error){failure=error;}
    }
    public static void capture(Object result){
        var work=compiling.get();
        compiling.remove();
        if(work==null || !active || failure!=null) return;
        try {
            var layers=(Map<?,?>)result.getClass().getField(key("renderedLayers")).get(result);
            offer(work.x,work.y,work.z,work.revision,vertices(layers,"SOLID"),vertices(layers,"CUTOUT"));
        } catch(Throwable error){failure=error;}
    }

    private static ByteBuffer vertices(Map<?,?> layers,String layer) throws Exception {
        var id=Class.forName(key("layer")).getField(key(layer)).get(null);
        var mesh=layers.get(id);
        return mesh==null?null:((ByteBuffer)mesh.getClass().getMethod(key("vertexBuffer")).invoke(mesh)).slice();
    }

    record Atlas(ByteBuffer pixels,int width,int height){}
    // One test-only transfer between isolated desktop GL and GLES contexts.
    static Atlas atlas(Object game) throws Exception {
        var manager=game.getClass().getMethod(key("getTextureManager")).invoke(game);
        var id=Class.forName(key("atlas")).getField(key("LOCATION_BLOCKS")).get(null);
        var blocks=manager.getClass().getMethod(key("lookup"),id.getClass()).invoke(manager,id);
        if(!Class.forName(key("atlas")).isInstance(blocks)) throw new AssertionError("Block atlas missing");
        var texture=blocks.getClass().getMethod(key("getTexture")).invoke(blocks);
        int handle=(int) texture.getClass().getMethod(key("glId")).invoke(texture);
        int previous=glGetInteger(GL_TEXTURE_BINDING_2D), pack=glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
        int[] params={GL_PACK_ROW_LENGTH,GL_PACK_SKIP_ROWS,GL_PACK_SKIP_PIXELS,GL_PACK_ALIGNMENT};
        int[] saved=new int[params.length];
        for(int i=0;i<params.length;i++) saved[i]=glGetInteger(params[i]);
        try{
            glBindBuffer(GL_PIXEL_PACK_BUFFER,0);
            for(int param:params) glPixelStorei(param,param==GL_PACK_ALIGNMENT?1:0);
            glBindTexture(GL_TEXTURE_2D,handle);
            int w=glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_WIDTH);
            int h=glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_HEIGHT);
            if(w<=0 || h<=0 || w*h>16777216) throw new AssertionError("Invalid block atlas");
            var pixels=ByteBuffer.allocateDirect(w*h*4);
            glGetTexImage(GL_TEXTURE_2D,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            return new Atlas(pixels,w,h);
        } finally {
            glBindTexture(GL_TEXTURE_2D,previous);
            glBindBuffer(GL_PIXEL_PACK_BUFFER,pack);
            for(int i=0;i<params.length;i++) glPixelStorei(params[i],saved[i]);
        }
    }

    private static native void offer(int x,int y,int z,long revision,ByteBuffer data,ByteBuffer cutout);
    private static native void open(ByteBuffer pixels,int width,int height);
    private static native int sample(double x,double y,double z,ByteBuffer pair);
    private static native void close();
    static void start(Atlas atlas){
        open(atlas.pixels,atlas.width,atlas.height);
        active=true;
    }
    static void stop(){
        active=false;
        close();
    }
    static int draw(double[] p,String label) throws Exception {
        if(failure!=null) throw new AssertionError(failure);
        int size=384;
        var pair=label==null?null:ByteBuffer.allocateDirect(2*size*size*4);
        int count=sample(p[0],p[2],p[1],pair);
        if(pair==null) return 0;
        var image=new java.awt.image.BufferedImage(size*2,size,java.awt.image.BufferedImage.TYPE_INT_RGB);
        int hash=1, differences=0;
        int[] visible={0,0};
        for(int eye=0;eye<2;eye++) for(int y=size-1;y>=0;y--) for(int x=0;x<size;x++){
            int rgb=((pair.get()&255)<<16)|((pair.get()&255)<<8)|(pair.get()&255);
            if(pair.get()!=0) visible[eye]++;
            if(eye==1 && (image.getRGB(x,y)&0xffffff)!=rgb) differences++;
            image.setRGB(x+eye*size,y,rgb);
            hash=31*hash+rgb;
        }
        javax.imageio.ImageIO.write(image,"png",Path.of("stereo-"+label+".png").toFile());
        System.out.println("Multiview "+label+" resident sections "+count+" distinct pixels "+differences+
                           " visible "+Arrays.toString(visible)+" position "+Arrays.toString(p));
        if(count<2 || differences<100 || Math.min(visible[0],visible[1])<1000)
            throw new AssertionError("Insufficient stereo terrain");
        return hash;
    }
}
