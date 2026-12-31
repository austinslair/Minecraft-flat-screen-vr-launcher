import java.io.*;
import java.nio.*;
import java.util.concurrent.*;

/**
 * What mods do that Minecraft itself never does, in the emulator: they wrap an OpenGL texture of
 * their own in the game's class and hand it to the renderer, and they open "config/..." without
 * saying where, as if the game had started inside of its own folder.
 */
public final class ModTest implements net.fabricmc.api.ClientModInitializer {
    private static void say(String words){org.slf4j.LoggerFactory.getLogger("Mod test").error(words);}
    @Override public void onInitializeClient(){
        try(var out=new FileWriter("config/voxytest.txt")){out.write("from a mod");}
        catch(IOException error){say("Mod test failed: "+error);}
        var thread=new Thread(()->{
            try{
                var minecraft=Class.forName("net.minecraft.class_310");
                Executor game=null;
                // The device comes with the window, and a texture needs the thread that draws.
                for(int i=0;i<300 && (game==null || minecraft.getField("field_1755").get(game)==null);i++){
                    Thread.sleep(500);
                    game=(Executor)minecraft.getMethod("method_1551").invoke(null);
                }
                game.execute(()->{
                    try{
                        // The second one mostly gets the number of the first, which is gone by then.
                        int first=texture(),second=texture();
                        say("Mod test passed: the renderer took a mod's own textures "+first+" and "+second);
                    }
                    catch(Throwable error){
                        var trace=new StringWriter();
                        error.printStackTrace(new PrintWriter(trace));
                        say("Mod test failed: "+trace);
                    }
                });
            }catch(Exception error){say("Mod test failed: "+error);}
        },"Mod test");
        thread.setDaemon(true);
        thread.start();
    }
    private static int texture() throws Exception {
        String ours="gg.essential.universal.render.";
        Object rgba=null,usage=Class.forName(ours+"UGpuTexture$Usage").getConstructor(int.class).newInstance(15);
        var formats=Class.forName(ours+"UGpuFormat").getField("Companion").get(null);
        rgba=formats.getClass().getMethod("getDEFAULT_RGBA").invoke(formats);
        var device=Class.forName(ours+"UGpuDeviceImpl");
        Object made=null;
        for(var method:device.getDeclaredMethods()) if(method.getName().equals("createGlTexture")){
            method.setAccessible(true);
            made=method.invoke(device.getField("INSTANCE").get(null),"voxytest",usage,rgba,4,4,1);
        }
        Object texture=made.getClass().getMethod("getMc").invoke(made);
        int id=(int)made.getClass().getMethod("getGlId").invoke(made);
        if(!texture.getClass().getSuperclass().getName().equals("net.minecraft.class_10868") || id<=0)
            throw new IllegalStateException("Not a texture of its own: "+texture.getClass()+" "+id);
        // From here on it is the renderer's turn.
        String blaze="com.mojang.blaze3d.";
        var kind=Class.forName(blaze+"textures.GpuTexture");
        Object gpu=Class.forName(blaze+"systems.RenderSystem").getMethod("getDevice").invoke(null);
        Object encoder=Class.forName(blaze+"systems.GpuDevice").getMethod("createCommandEncoder").invoke(gpu);
        Class.forName(blaze+"systems.CommandEncoder").getMethod("clearColorTexture",kind,int.class).invoke(encoder,texture,0xff336699);
        var gl=Class.forName("org.lwjgl.opengl.GL30C");
        int reader=(int)gl.getMethod("glGenFramebuffers").invoke(null);
        gl.getMethod("glBindFramebuffer",int.class,int.class).invoke(null,0x8ca8,reader);
        gl.getMethod("glFramebufferTexture2D",int.class,int.class,int.class,int.class,int.class).invoke(null,0x8ca8,0x8ce0,0x0de1,id,0);
        var pixels=ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder());
        gl.getMethod("glReadPixels",int.class,int.class,int.class,int.class,int.class,int.class,ByteBuffer.class).invoke(null,0,0,4,4,0x1908,0x1401,pixels);
        gl.getMethod("glDeleteFramebuffers",int.class).invoke(null,reader);
        String color=String.format("%02x%02x%02x",pixels.get(0),pixels.get(1),pixels.get(2));
        made.getClass().getMethod("close").invoke(made);
        if(!color.equals("336699")) throw new IllegalStateException("The texture "+id+" holds "+color);
        return id;
    }
}
