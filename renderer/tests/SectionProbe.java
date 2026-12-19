package dev.voxyquest.tests;

import java.lang.instrument.ClassFileTransformer;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.ProtectionDomain;
import java.util.*;
import jdk.internal.org.objectweb.asm.*;
import static org.lwjgl.opengl.GL30.*;

/** CI only. Copy a solid section before vanilla consumes its temporary buffers. */
public final class SectionProbe implements ClassFileTransformer {
    private static final Properties names=new Properties();
    private static volatile ByteBuffer section;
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

    public static void capture(Object result){
        if(section!=null || failure!=null) return;
        try {
            var layers=(Map<?,?>) result.getClass().getField(key("renderedLayers")).get(result);
            var solid=Class.forName(key("layer")).getField(key("SOLID")).get(null);
            var mesh=layers.get(solid);
            if(mesh==null) return;
            var data=((ByteBuffer) mesh.getClass().getMethod(key("vertexBuffer")).invoke(mesh)).duplicate();
            if(data.remaining()<128*256 || data.remaining()>32*1024*1024) return;
            synchronized(SectionProbe.class){
                if(section==null) section=ByteBuffer.allocateDirect(data.remaining()).put(data).flip();
            }
        } catch(Throwable error){failure=error;}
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

    private static native void stereo(ByteBuffer data,ByteBuffer pixels,int width,int height);
    static void verify(Atlas atlas){
        if(failure!=null) throw new AssertionError(failure);
        if(section==null) throw new AssertionError("No solid section captured");
        stereo(section,atlas.pixels,atlas.width,atlas.height);
        System.out.println("Single-pass world section verified: "+section.capacity()/128+
                           " solid quads, block atlas "+atlas.width+"x"+atlas.height);
    }
}
