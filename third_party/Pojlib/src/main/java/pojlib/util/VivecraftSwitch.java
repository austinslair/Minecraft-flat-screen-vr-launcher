package pojlib.util;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.objectweb.asm.*;
import static org.objectweb.asm.Opcodes.*;

/** Connect the panel to Vivecraft's normal render-thread toggle, never to its renderer directly. */
public final class VivecraftSwitch {
    static final String MIXIN = "org/vivecraft/mixin/client_vr/MinecraftVRMixin";
    static final String LOADER = "org/vivecraft/util/VLoader";
    static final String STATE = "org/vivecraft/client_vr/VRState";
    static final String NETWORK = "org/vivecraft/client/network/ClientNetworking";
    static final String METHOD = "voxyquestEnableVr";
    private VivecraftSwitch() {}

    public static boolean prepare(File gameDir) throws IOException {
        File jar = new File(gameDir, "mods/Vivecraft.jar");
        if (!jar.isFile()) return false;
        byte[] mixin = ModJarPatcher.readEntry(jar, MIXIN + ".class");
        byte[] loader = ModJarPatcher.readEntry(jar, LOADER + ".class");
        if (mixin == null || loader == null) return false;
        Map<String, byte[]> edits = changes(mixin, loader);
        if (edits == null) return false;
        if (!edits.isEmpty()) ModJarPatcher.rewriteFile(gameDir, jar, edits);
        return true;
    }

    static Map<String, byte[]> changes(byte[] mixin, byte[] loader) {
        ClassReader reader = new ClassReader(mixin);
        ClassReader nativeClass = new ClassReader(loader);
        if (!MIXIN.equals(reader.getClassName()) || !LOADER.equals(nativeClass.getClassName())) return null;
        boolean[] known = new boolean[5];
        reader.accept(new ClassVisitor(ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if (!"vivecraft$toggleVRState".equals(name) || !desc.endsWith(")V")) return null;
                return new MethodVisitor(ASM9) {
                    @Override public void visitFieldInsn(int op, String owner, String field, String type) {
                        if (op != GETSTATIC || !"Z".equals(type)) return;
                        if (STATE.equals(owner) && "VR_ENABLED".equals(field)) known[0] = true;
                        if (NETWORK.equals(owner) && "SERVER_ALLOWS_VR_SWITCHING".equals(field)) known[1] = true;
                    }
                    @Override public void visitMethodInsn(int op, String owner, String method, String type, boolean itf) {
                        if (LOADER.equals(owner) && METHOD.equals(method)) known[2] = true;
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        nativeClass.accept(new ClassVisitor(ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if ("getDalvikActivity".equals(name) && "()J".equals(desc)) known[3] = true;
                if (METHOD.equals(name) && "(ZZ)Z".equals(desc)) known[4] = true;
                return null;
            }
        }, ClassReader.SKIP_CODE);
        if (!known[0] || !known[1] || !known[3] || known[2] != known[4]) return null;
        Map<String, byte[]> edits = new HashMap<>();
        if (known[2]) return edits;
        ClassWriter target = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(ASM9, target) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                MethodVisitor original = super.visitMethod(access, name, desc, sig, ex);
                if (!"vivecraft$toggleVRState".equals(name) || !desc.endsWith(")V")) return original;
                return new MethodVisitor(ASM9, original) {
                    @Override public void visitCode() {
                        super.visitCode();
                        // Run before Vivecraft's own safety checks and initialization delay.
                        super.visitFieldInsn(GETSTATIC, STATE, "VR_ENABLED", "Z");
                        super.visitFieldInsn(GETSTATIC, NETWORK, "SERVER_ALLOWS_VR_SWITCHING", "Z");
                        super.visitMethodInsn(INVOKESTATIC, LOADER, METHOD, "(ZZ)Z", false);
                        super.visitFieldInsn(PUTSTATIC, STATE, "VR_ENABLED", "Z");
                    }
                };
            }
        }, 0);
        ClassWriter bridge = new ClassWriter(nativeClass, 0);
        nativeClass.accept(new ClassVisitor(ASM9, bridge) {
            @Override public void visitEnd() {
                super.visitMethod(ACC_PUBLIC | ACC_STATIC | ACC_NATIVE, METHOD, "(ZZ)Z", null, null).visitEnd();
                super.visitEnd();
            }
        }, 0);
        edits.put(MIXIN + ".class", target.toByteArray());
        edits.put(LOADER + ".class", bridge.toByteArray());
        return edits;
    }
}
