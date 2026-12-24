import java.nio.file.*;

/** Asks for a file like mods do, when the emulator's script says so. */
public final class FileTest implements net.fabricmc.api.ClientModInitializer {
    @Override public void onInitializeClient(){
        var thread=new Thread(()->{
            Path order=Path.of(System.getProperty("user.dir"),"file-test");
            while(true) try{
                Thread.sleep(500);
                if(!Files.exists(order)) continue;
                String way=Files.readString(order).trim(),path=null;
                if(way.isEmpty()) continue;
                Files.delete(order);
                try{
                    if(way.equals("swing")){
                        var window=new javax.swing.JFileChooser();
                        window.setDialogTitle("Pick a song");
                        if(window.showOpenDialog(null)==javax.swing.JFileChooser.APPROVE_OPTION) path=window.getSelectedFile().getPath();
                    }else path=(String)Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs")
                        .getMethod("tinyfd_openFileDialog",CharSequence.class,CharSequence.class,Class.forName("org.lwjgl.PointerBuffer"),CharSequence.class,boolean.class)
                        .invoke(null,"Pick a song","",null,null,false);
                    say("File test "+way+": "+(path==null?"nothing":Path.of(path).getFileName()+", "+Files.size(Path.of(path))+" bytes, names in "+System.getProperty("sun.jnu.encoding")));
                }catch(Throwable error){
                    var trace=new java.io.StringWriter();
                    error.printStackTrace(new java.io.PrintWriter(trace));
                    say("File test "+way+" failed: "+trace);
                }
            }catch(InterruptedException | java.io.IOException stop){return;}
        },"File test");
        thread.setDaemon(true);
        thread.start();
    }
    private static void say(String words){org.slf4j.LoggerFactory.getLogger("File test").error(words);}
}
