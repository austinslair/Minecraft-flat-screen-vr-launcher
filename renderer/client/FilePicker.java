package dev.voxyquest.runtime;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import jdk.internal.org.objectweb.asm.*;
import static jdk.internal.org.objectweb.asm.Opcodes.*;

/**
 * Mods ask for a file with a window of a desktop computer, in one of four ways. None of them is
 * there on Android. They end up here instead, and here asks for Android's own window, in FilePick.
 * What the player picks is copied to the instance, because a mod can only read files with a path.
 *
 * Everything is called by name through the system's class loader, for some of the changed classes
 * belong to Java itself, and some mods bring their own copy of LWJGL.
 */
public final class FilePicker implements java.lang.instrument.ClassFileTransformer {
    private static final String TINY="org/lwjgl/util/tinyfd/TinyFileDialogs",SWING="javax/swing/JFileChooser",AWT="java/awt/FileDialog",OWN="dev/voxy/FileDialog";
    FilePicker(){}

    private static final Object turn=new Object();
    private static boolean busy;
    /**
     * Waits for the player, and returns the paths, or null when nothing was picked.
     * @param kind open, many, folder, save, or into to put files in the folder that start names
     */
    public static String[] ask(String kind,String title,String start,List<String> types){
        synchronized(turn){
            if(busy) return null; // Android shows one at a time.
            busy=true;
        }
        Path ask=null,answer=null;
        try{
            Path instance=Path.of(System.getProperty("voxy.game",System.getProperty("user.dir"))).toAbsolutePath();
            Path folder=Files.createDirectories(Path.of(System.getProperty("user.dir"),"file-requests").toAbsolutePath());
            try(var old=Files.newDirectoryStream(folder)){for(Path file:old) if(System.currentTimeMillis()-Files.getLastModifiedTime(file).toMillis()>3_600_000) Files.deleteIfExists(file);}
            log("a mod wants "+kind);
            String id=Long.toHexString(System.nanoTime());
            ask=folder.resolve(id+".ask");answer=folder.resolve(id+".done");
            Path seen=folder.resolve(id+".open"),result=answer;
            var words=new Properties();
            words.setProperty("kind",kind);
            words.setProperty("title",title==null?"":title);
            words.setProperty("name",name(start));
            words.setProperty("types",types==null?"":String.join(",",types));
            words.setProperty("to",(kind.equals("into")?Path.of(start):instance.resolve("picked-files")).toString());
            // Whether Java can name a file with letters from all over the world.
            words.setProperty("plain",String.valueOf(!"UTF-8".equalsIgnoreCase(System.getProperty("sun.jnu.encoding"))));
            Path half=folder.resolve(id+".new");
            try(var out=Files.newBufferedWriter(half)){words.store(out,null);}
            Files.move(half,ask,StandardCopyOption.ATOMIC_MOVE);
            browse("voxyquest-files:"+ask);
            long begin=System.nanoTime();
            // The player can take as long as they like. Without the window there is nothing to wait for.
            pause(()->Files.exists(result) || System.nanoTime()-begin>15_000_000_000L && !Files.exists(seen));
            Path note=folder.resolve(id+".note");
            String how=Files.exists(note)?Files.readString(note).trim().replace('\n',';'):"nobody answered";
            boolean open=Files.exists(seen);
            log(how+(open?", opened":", did NOT open")+", "+(System.nanoTime()-begin)/1_000_000_000L+" s");
            Files.deleteIfExists(note);
            if(!Files.exists(answer)) return null;
            var said=new Properties();
            try(var in=Files.newBufferedReader(answer)){said.load(in);}
            int count=Integer.parseInt(said.getProperty("count","0"));
            var paths=new String[count];
            for(int i=0;i<count;i++) paths[i]=said.getProperty("file"+i);
            log(count==0?"nothing picked":count+" picked");
            return count==0?null:paths;
        }catch(java.io.IOException | RuntimeException failed){
            log("failed, "+failed);
            return null;
        }finally{
            try{if(ask!=null) Files.deleteIfExists(ask);if(answer!=null) Files.deleteIfExists(answer);}catch(java.io.IOException later){}
            synchronized(turn){busy=false;}
        }
    }
    /** No names of files. This is in the exported log. */
    private static void log(String words){
        System.err.println("VoxyClient files: "+words);
        try{ClientEntry.time("File window: "+words.replaceAll("/\\S+","…"));}catch(java.io.IOException full){}
    }
    private static String name(String start){
        if(start==null || start.isEmpty() || start.endsWith("/")) return "";
        return start.substring(start.lastIndexOf('/')+1);
    }
    // Fabric loads the game with a loader of its own, which has its own copy of the app's classes as
    // well. Only that one can reach Android. Changed classes of Java call the copy that came first.
    private static volatile ClassLoader game;
    private static void browse(String link){
        if(game==null){Gles.browse(link);return;}
        try{
            var browse=Class.forName("dev.voxyquest.runtime.Gles",true,game).getDeclaredMethod("browse",String.class);
            browse.setAccessible(true);
            browse.invoke(null,link);
        }catch(ReflectiveOperationException failed){throw new IllegalStateException(failed);}
    }
    /** In the headset the game's own thread goes on drawing meanwhile, see QuestLoop.hold. */
    private static void pause(BooleanSupplier done){
        try{
            var loop=Class.forName("dev.voxyquest.runtime.QuestLoop",false,game!=null?game:FilePicker.class.getClassLoader());
            var client=loop.getDeclaredField("client");
            client.setAccessible(true);
            Object running=client.get(null);
            if(running!=null && Thread.currentThread().getName().equals("Render thread")) for(Method method:loop.getMethods()) if(method.getName().equals("hold")){
                method.invoke(null,running,done);
                break;
            }
        }catch(ReflectiveOperationException | LinkageError | RuntimeException still){}
        while(!done.getAsBoolean()) try{Thread.sleep(100);}catch(InterruptedException stop){Thread.currentThread().interrupt();return;}
    }
    /** For a button that opens a folder. The player cannot look into it, so the files come to it. */
    public static boolean into(File folder){
        Path path=folder.toPath().toAbsolutePath().normalize(),instance=Path.of(System.getProperty("voxy.game",".")).toAbsolutePath().normalize();
        if(!path.startsWith(instance) || !Files.isDirectory(path) || !path.getFileName().toString().matches("resourcepacks|datapacks|shaderpacks")) return false;
        var thread=new Thread(()->ask("into","",path.toString(),List.of()),"File picker");
        thread.setDaemon(true);
        thread.start();
        return true;
    }

    // From here on, what the changed classes call.
    private static String text(Object words){
        if(words==null) return null;
        if(!(words instanceof java.nio.ByteBuffer from)) return words.toString();
        var copy=from.duplicate();
        var bytes=new byte[copy.remaining()];
        copy.get(bytes);
        int end=0;
        while(end<bytes.length && bytes[end]!=0) end++;
        return new String(bytes,0,end,StandardCharsets.UTF_8);
    }
    public static Object open(Object[] with){
        var paths=ask((Boolean)with[4]?"many":"open",text(with[0]),text(with[1]),List.of());
        return paths==null?null:String.join("|",paths);
    }
    public static Object save(Object[] with){
        var paths=ask("save",text(with[0]),text(with[1]),List.of());
        return paths==null?null:paths[0];
    }
    public static Object folder(Object[] with){
        var paths=ask("folder",text(with[0]),text(with[1]),List.of());
        return paths==null?null:paths[0];
    }
    public static Object swing(Object[] with){
        var chooser=(javax.swing.JFileChooser)with[0];
        boolean save=chooser.getDialogType()==javax.swing.JFileChooser.SAVE_DIALOG,many=chooser.isMultiSelectionEnabled();
        String kind=save?"save":chooser.getFileSelectionMode()==javax.swing.JFileChooser.DIRECTORIES_ONLY?"folder":many?"many":"open";
        var start=chooser.getSelectedFile();
        var paths=ask(kind,chooser.getDialogTitle(),start==null?null:start.getName(),
            chooser.getFileFilter() instanceof javax.swing.filechooser.FileNameExtensionFilter filter?List.of(filter.getExtensions()):List.of());
        if(paths==null) return javax.swing.JFileChooser.CANCEL_OPTION;
        if(many) chooser.setSelectedFiles(Arrays.stream(paths).map(File::new).toArray(File[]::new));
        else chooser.setSelectedFile(new File(paths[0]));
        return javax.swing.JFileChooser.APPROVE_OPTION;
    }

    @Override public byte[] transform(ClassLoader loader,String name,Class<?> type,java.security.ProtectionDomain domain,byte[] bytes){
        if(name==null) return null;
        if(game==null && loader!=null && loader.getClass().getName().endsWith("KnotClassLoader")) game=loader;
        if(name.equals(TINY) || name.equals(SWING)) return dialogs(bytes);
        if(loader==null || !Boolean.getBoolean(ModHooks.ACTIVE)) return null; // No mods.
        // Java's older window cannot even be made without a screen. One of the same size of name replaces it.
        return name.startsWith("java/") || name.startsWith("sun/") || name.startsWith("javax/") || name.startsWith("jdk/") || name.startsWith("net/minecraft/")
            || name.startsWith("dev/voxyquest/") || name.equals(OWN)?null:renamed(bytes);
    }
    private static final byte[] FROM=AWT.getBytes(StandardCharsets.US_ASCII),TO=OWN.getBytes(StandardCharsets.US_ASCII);
    private static byte[] renamed(byte[] code){
        byte[] made=null;
        for(int i=code.length-FROM.length;i>=0;i--){
            if(code[i+9]!='F' || code[i+8]!='/' || code[i]!='j' || !Arrays.equals(code,i,i+FROM.length,FROM,0,FROM.length)) continue;
            if(made==null) made=code.clone();
            System.arraycopy(TO,0,made,i,TO.length);
        }
        return made;
    }
    private static byte[] dialogs(byte[] bytes){
        var reader=new ClassReader(bytes);
        var writer=new ClassWriter(reader,0);
        boolean tiny=reader.getClassName().equals(TINY);
        reader.accept(new ClassVisitor(ASM9,writer){
            @Override public MethodVisitor visitMethod(int flags,String method,String desc,String sig,String[] errors){
                boolean open=(flags&ACC_PUBLIC)!=0;
                String call=!tiny?method.equals("showDialog") && desc.equals("(Ljava/awt/Component;Ljava/lang/String;)I")?"swing":null
                    :!open?null:switch(method){
                        case "tinyfd_openFileDialog" -> "open";
                        case "tinyfd_saveFileDialog" -> "save";
                        case "tinyfd_selectFolderDialog" -> "folder";
                        default -> null;
                    };
                // Android has no library for the rest of it. There the class would not even start.
                boolean nothing=tiny && (method.equals("<clinit>") || open && (method.equals("tinyfd_messageBox") || method.equals("tinyfd_notifyPopup")
                    || method.equals("tinyfd_inputBox") || method.equals("tinyfd_colorChooser") || method.equals("tinyfd_beep")));
                var out=super.visitMethod(call==null && !nothing?flags:flags&~ACC_NATIVE,method,desc,sig,errors);
                if(call==null && !nothing) return out;
                var result=Type.getReturnType(desc);
                out.visitCode();
                if(nothing){
                    if(result.getSort()==Type.OBJECT) out.visitInsn(ACONST_NULL);
                    else if(result.getSort()!=Type.VOID) out.visitInsn(ICONST_1);
                }else{
                    out.visitMethodInsn(INVOKESTATIC,"java/lang/ClassLoader","getSystemClassLoader","()Ljava/lang/ClassLoader;",false);
                    out.visitLdcInsn("dev.voxyquest.runtime.FilePicker");
                    out.visitMethodInsn(INVOKEVIRTUAL,"java/lang/ClassLoader","loadClass","(Ljava/lang/String;)Ljava/lang/Class;",false);
                    out.visitLdcInsn(call);
                    out.visitInsn(ICONST_1);
                    out.visitTypeInsn(ANEWARRAY,"java/lang/Class");
                    out.visitInsn(DUP);
                    out.visitInsn(ICONST_0);
                    out.visitLdcInsn(Type.getType("[Ljava/lang/Object;"));
                    out.visitInsn(AASTORE);
                    out.visitMethodInsn(INVOKEVIRTUAL,"java/lang/Class","getMethod","(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",false);
                    out.visitInsn(ACONST_NULL);
                    out.visitInsn(ICONST_1);
                    out.visitTypeInsn(ANEWARRAY,"java/lang/Object");
                    out.visitInsn(DUP);
                    out.visitInsn(ICONST_0);
                    // invoke takes its arguments in an array, and the one argument is an array itself.
                    var given=Type.getArgumentTypes(desc);
                    int first=tiny?0:1;
                    out.visitIntInsn(BIPUSH,given.length+first);
                    out.visitTypeInsn(ANEWARRAY,"java/lang/Object");
                    if(!tiny){out.visitInsn(DUP);out.visitInsn(ICONST_0);out.visitVarInsn(ALOAD,0);out.visitInsn(AASTORE);}
                    for(int i=0;i<given.length;i++){
                        out.visitInsn(DUP);
                        out.visitIntInsn(BIPUSH,i+first);
                        out.visitVarInsn(given[i].getOpcode(ILOAD),i+first);
                        if(given[i].getSort()==Type.BOOLEAN) out.visitMethodInsn(INVOKESTATIC,"java/lang/Boolean","valueOf","(Z)Ljava/lang/Boolean;",false);
                        out.visitInsn(AASTORE);
                    }
                    out.visitInsn(AASTORE);
                    out.visitMethodInsn(INVOKEVIRTUAL,"java/lang/reflect/Method","invoke","(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;",false);
                    if(result.getSort()==Type.INT){
                        out.visitTypeInsn(CHECKCAST,"java/lang/Integer");
                        out.visitMethodInsn(INVOKEVIRTUAL,"java/lang/Integer","intValue","()I",false);
                    }else out.visitTypeInsn(CHECKCAST,result.getInternalName());
                }
                out.visitInsn(result.getOpcode(IRETURN));
                out.visitMaxs(12,Type.getArgumentsAndReturnSizes(desc)>>2);
                out.visitEnd();
                return null;
            }
        },0);
        return writer.toByteArray();
    }
}
