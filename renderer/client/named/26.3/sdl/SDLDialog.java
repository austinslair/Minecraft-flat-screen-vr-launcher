package org.lwjgl.sdl;

import dev.voxyquest.runtime.FilePicker;
import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;

/** SDL's windows for files, which only mods ask for. Android's opens instead. See FilePicker. */
public final class SDLDialog {
    /** SDL returns at once as well, and gives the answer to the callback, on any thread. */
    private static void show(String kind,SDL_DialogFileCallbackI then,long userdata,CharSequence start){
        var thread=new Thread(()->{
            String[] paths=FilePicker.ask(kind,"",start==null?null:start.toString(),java.util.List.of());
            int count=paths==null?0:paths.length;
            // A list of texts that ends with an empty place, only for as long as the call takes.
            long list=MemoryUtil.nmemAlloc((count+1L)*8);
            var texts=new ByteBuffer[count];
            for(int i=0;i<count;i++) MemoryUtil.memPutAddress(list+i*8L,MemoryUtil.memAddress(texts[i]=MemoryUtil.memUTF8(paths[i])));
            MemoryUtil.memPutAddress(list+count*8L,0);
            try{then.invoke(userdata,list,-1);}
            finally{
                for(var text:texts) MemoryUtil.memFree((java.nio.Buffer)text);
                MemoryUtil.nmemFree(list);
            }
        },"File picker");
        thread.setDaemon(true);
        thread.start();
    }
    private static CharSequence text(ByteBuffer from){return from==null?null:MemoryUtil.memUTF8Safe(MemoryUtil.memAddressSafe(from));}
    public static void SDL_ShowOpenFileDialog(SDL_DialogFileCallbackI then,long userdata,long window,SDL_DialogFileFilter.Buffer filters,CharSequence start,boolean many){show(many?"many":"open",then,userdata,start);}
    public static void SDL_ShowOpenFileDialog(SDL_DialogFileCallbackI then,long userdata,long window,SDL_DialogFileFilter.Buffer filters,ByteBuffer start,boolean many){show(many?"many":"open",then,userdata,text(start));}
    public static void SDL_ShowSaveFileDialog(SDL_DialogFileCallbackI then,long userdata,long window,SDL_DialogFileFilter.Buffer filters,CharSequence start){show("save",then,userdata,start);}
    public static void SDL_ShowSaveFileDialog(SDL_DialogFileCallbackI then,long userdata,long window,SDL_DialogFileFilter.Buffer filters,ByteBuffer start){show("save",then,userdata,text(start));}
    public static void SDL_ShowOpenFolderDialog(SDL_DialogFileCallbackI then,long userdata,long window,CharSequence start,boolean many){show("folder",then,userdata,start);}
    public static void SDL_ShowOpenFolderDialog(SDL_DialogFileCallbackI then,long userdata,long window,ByteBuffer start,boolean many){show("folder",then,userdata,text(start));}
    /** The kinds are to open, to save, and a folder. */
    public static void SDL_ShowFileDialogWithProperties(int kind,SDL_DialogFileCallbackI then,long userdata,int with){
        var start=(CharSequence)SDLProperties.get(with,"SDL.filedialog.location");
        boolean many=Boolean.TRUE.equals(SDLProperties.get(with,"SDL.filedialog.many"));
        show(kind==1?"save":kind==2?"folder":many?"many":"open",then,userdata,start);
    }
}
