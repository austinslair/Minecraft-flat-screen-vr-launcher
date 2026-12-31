import java.nio.file.*;
import java.util.Collections;
import java.util.zip.ZipFile;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

/**
 * Java 25 has no ASM of its own any more, and the loader's own one is in a module that this app
 * cannot see. So bring one, under the name that Java 21 had for it: there Java's own goes first.
 */
public final class MoveAsm {
    public static void main(String[] args) throws Exception {
        try(var jar=new ZipFile(args[0])){
            for(var file:Collections.list(jar.entries())){
                if(!file.getName().startsWith("org/objectweb/asm/") || !file.getName().endsWith(".class")) continue;
                var writer=new ClassWriter(0);
                new ClassReader(jar.getInputStream(file).readAllBytes()).accept(new ClassRemapper(writer,new Remapper(Opcodes.ASM9){
                    @Override public String map(String name){return name.startsWith("org/objectweb/asm/")?"jdk/internal/"+name:name;}
                }),0);
                Path out=Path.of(args[1],"jdk/internal/"+file.getName());
                Files.createDirectories(out.getParent());
                Files.write(out,writer.toByteArray());
            }
        }
    }
}
