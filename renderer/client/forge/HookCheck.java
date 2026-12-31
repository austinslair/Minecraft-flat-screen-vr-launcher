package dev.voxyquest.runtime;

import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import jdk.internal.org.objectweb.asm.*;

/** Lists every call into this app that the hooks add to the game and to Vivecraft. Each loader has to get the same ones. */
public final class HookCheck {
    public static void main(String[] args) throws Exception {
        System.setProperty("voxy.classic","true");
        var window=args[0];
        if(args[1].equals("forge")) ClientPlatform.FORGE=true;
        var hooks=List.of(new VivecraftHooks(),new ClientPlatform(window,"none"));
        var seen=new HashSet<String>();
        var out=new TreeMap<String,Integer>();
        for(String jar:Arrays.asList(args).subList(2,args.length)) try(var zip=new ZipFile(jar)){
            for(var e:Collections.list(zip.entries())){
                if(!e.getName().endsWith(".class") || !seen.add(e.getName())) continue;
                String name=e.getName().substring(0,e.getName().length()-6);
                if(!name.startsWith("net/") && !name.startsWith("com/mojang/") && !name.startsWith("org/vivecraft/")) continue;
                byte[] bytes=zip.getInputStream(e).readAllBytes(),before=bytes;
                for(var hook:hooks){
                    try{
                        byte[] made=hook.transform(HookCheck.class.getClassLoader(),name,null,null,bytes);
                        if(made!=null) bytes=made;
                    }catch(RuntimeException refused){out.merge(name+" refused",1,Integer::sum);} // Java then takes the class as it is.
                }
                if(bytes==before) continue;
                out.merge(name+" changed",1,Integer::sum);
                new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9){
                    @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                        return new MethodVisitor(Opcodes.ASM9){
                            @Override public void visitMethodInsn(int op,String owner,String call,String descriptor,boolean iface){
                                if(owner.startsWith("dev/voxyquest/")) out.merge(name+"."+(method.startsWith("lambda") || method.contains("$")?"lambda":method)+" "+owner.substring(owner.lastIndexOf('/')+1)+"."+call,1,Integer::sum);
                            }
                        };
                    }
                },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
            }
        }
        out.forEach((what,count)->System.out.println(what+" "+count));
    }
}
