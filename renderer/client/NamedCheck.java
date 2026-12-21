package dev.voxyquest.runtime;

import com.mojang.blaze3d.systems.GpuDevice;
import java.lang.reflect.Modifier;

/** Link the Mojang-named adapter and test the two graphics redirects without a GL context. */
public final class NamedCheck {
    public static void main(String[] args) throws Exception {
        var loader=NamedCheck.class.getClassLoader();
        var backend=Class.forName("VoxyDevice",false,loader).asSubclass(GpuDevice.class);
        backend.getConstructor(Object.class);
        for(var method:GpuDevice.class.getMethods()){
            if(!Modifier.isAbstract(method.getModifiers())) continue;
            var concrete=backend.getMethod(method.getName(),method.getParameterTypes());
            if(Modifier.isAbstract(concrete.getModifiers()) ||
               !method.getReturnType().isAssignableFrom(concrete.getReturnType()))
                throw new AssertionError("Missing device method "+method);
        }
        var platform=new ClientPlatform(args[0],args[1]);
        for(String name:new String[]{args[0],"com/mojang/blaze3d/systems/RenderSystem"}){
            try(var stream=loader.getResourceAsStream(name+".class")){
                if(stream==null || platform.transform(loader,name,null,null,stream.readAllBytes())==null)
                    throw new AssertionError("Missing named graphics hook "+name);
            }
        }
        System.out.println("Named GPU methods, window and RenderSystem verified");
    }
}
