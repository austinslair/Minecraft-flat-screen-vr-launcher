import java.nio.file.*;
import java.util.zip.*;
import jdk.internal.org.objectweb.asm.*;

// Keep binary compatibility with QuestCraft mods that ask the old host to resume
// during shutdown. VoxyQuest owns no such session. Preserve the jar's other methods.
public final class StandaloneGlfw {
    public static void main(String[] args) throws Exception {
        String entry = "org/lwjgl/glfw/CallbackBridge.class";
        try (ZipFile jar = new ZipFile(args[0])) {
            ClassReader reader = new ClassReader(jar.getInputStream(jar.getEntry(entry)));
            ClassWriter writer = new ClassWriter(reader, 0);
            reader.accept(new ClassVisitor(Opcodes.ASM8, writer) {
                @Override public MethodVisitor visitMethod(int flags, String name, String desc,
                                                            String signature, String[] exceptions) {
                    if (!name.equals("restartUnitySession") || !desc.equals("()V") ||
                        (flags & Opcodes.ACC_NATIVE) == 0)
                        return super.visitMethod(flags, name, desc, signature, exceptions);
                    MethodVisitor mv = super.visitMethod(flags & ~Opcodes.ACC_NATIVE, name, desc, signature, exceptions);
                    mv.visitCode();
                    mv.visitInsn(Opcodes.RETURN);
                    mv.visitMaxs(0, (flags & Opcodes.ACC_STATIC) == 0 ? 1 : 0);
                    mv.visitEnd();
                    System.out.println("Removed obsolete native session restart from GLFW");
                    return null;
                }
            }, 0);
            Files.write(Paths.get(args[1], entry), writer.toByteArray());
        }
    }
}
