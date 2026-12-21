package pojlib.util;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.objectweb.asm.*;

/** Match the two calls in the legacy 1.21.5 provider as a pair. Keep its image
 * releases and projection buffer cleanup even when a loading screen renders twice. */
public final class VivecraftFrameFix {
    private static final String ROOT = "org/vivecraft/client_vr/provider/openxr/";
    private static final String HELPER = ROOT + "VoxyQuestXr";

    private VivecraftFrameFix() {}

    public static boolean apply(File gameDir, byte[] helper) throws IOException {
        File jar = new File(gameDir, "mods/Vivecraft.jar");
        if (!jar.isFile() || helper == null || !HELPER.equals(new ClassReader(helper).getClassName())) return false;
        Map<String, byte[]> changes = new LinkedHashMap<>();
        if (!redirect(jar, changes, "MCOpenXR", "updatePose", "Begin") ||
            !redirect(jar, changes, "OpenXRStereoRenderer", "endFrame", "End")) return false;
        changes.put(HELPER + ".class", helper);
        ModJarPatcher.rewriteFile(gameDir, jar, changes);
        return true;
    }

    private static boolean redirect(File jar, Map<String, byte[]> changes, String owner,
                                    String target, String action) throws IOException {
        String path = ROOT + owner + ".class";
        byte[] bytes = ModJarPatcher.readEntry(jar, path);
        if (bytes == null) return false;
        String signature = "(Lorg/lwjgl/openxr/XrSession;Lorg/lwjgl/openxr/XrFrame" +
                action + "Info;)I";
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, 0);
        int[] matches = {0};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc,
                                                       String generic, String[] exceptions) {
                MethodVisitor out = super.visitMethod(access, name, desc, generic, exceptions);
                if (!name.equals(target) || !desc.equals("()V")) return out;
                return new MethodVisitor(Opcodes.ASM9, out) {
                    @Override public void visitMethodInsn(int opcode, String type, String call,
                                                           String descriptor, boolean itf) {
                        if (opcode == Opcodes.INVOKESTATIC && type.equals("org/lwjgl/openxr/XR10")
                                && call.equals("xr" + action + "Frame") && descriptor.equals(signature)) {
                            matches[0]++;
                            type = HELPER;
                            call = action.equals("Begin") ? "beginFrame" : "endFrame";
                        }
                        super.visitMethodInsn(opcode, type, call, descriptor, itf);
                    }
                };
            }
        }, 0);
        if (matches[0] != 1) return false;
        changes.put(path, writer.toByteArray());
        return true;
    }
}
