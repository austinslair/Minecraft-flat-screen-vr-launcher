package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.UberGpuBuffer;
import java.nio.ByteBuffer;
import java.util.*;
import org.lwjgl.system.MemoryUtil;

/**
 * Where the shapes of chunk sections are kept, since Minecraft 26.1. The game set half a
 * gigabyte aside for them and copied everything twice. Here each shape is a buffer of its own
 * to the game, and the renderer packs them into a few shared ones that grow as needed.
 * All calls hold the lock of the game's section dispatcher.
 */
public final class QuestHeap<T> {
    private record Waiting<T>(int area,ByteBuffer data,UberGpuBuffer.UploadCallback<T> done){}
    // Mostly in the order they were built. A map, because a newer shape replaces one that still waits.
    private final LinkedHashMap<T,Waiting<T>> waiting=new LinkedHashMap<>();
    private final Map<T,GpuBuffer> placed=new IdentityHashMap<>();
    private final String label;
    private final int usage;
    private long bytes;
    public QuestHeap(String layer,boolean indices){
        label="Section "+(indices?"index":"vertex")+" buffer - "+layer;
        usage=(indices?GpuBuffer.USAGE_INDEX:GpuBuffer.USAGE_VERTEX)|GpuBuffer.USAGE_COPY_DST;
    }
    public boolean add(T key,UberGpuBuffer.UploadCallback<T> done,ByteBuffer data){
        // Builders wait while this is full. The renderer empties it in the next frames.
        if(bytes>96L<<20) return false;
        var copy=MemoryUtil.memAlloc(data.remaining());
        copy.put(0,data,data.position(),data.remaining());
        forget(key);
        waiting.put(key,new Waiting<>(QuestBuild.area.get()[0],copy,done));
        bytes+=copy.remaining();
        return true;
    }
    private void forget(T key){
        var old=waiting.remove(key);
        if(old!=null) release(old);
    }
    private void release(Waiting<T> old){
        bytes-=old.data.capacity();
        MemoryUtil.memFree(old.data);
    }
    /** As many as fit into this frame. */
    public void upload(){
        clean();
        while(!waiting.isEmpty() && dev.voxyquest.runtime.QuestLoop.mayUpload()){
            var first=waiting.entrySet().iterator().next();
            T key=first.getKey();
            var next=first.getValue();
            waiting.remove(key);
            try{
                close(placed.remove(key));
                dev.voxyquest.runtime.Gles.sectionArea(next.area); // Neighbours share a buffer, and then draw together.
                placed.put(key,RenderSystem.getDevice().createBuffer(()->label,usage,next.data));
            }finally{dev.voxyquest.runtime.Gles.sectionArea(0);release(next);}
            if(next.done!=null) next.done.bufferHasBeenUploaded(key); // May remove others.
        }
    }
    // The builders give shapes back as well, but only the renderer's thread has the GPU.
    private final ArrayList<GpuBuffer> old=new ArrayList<>();
    private void close(GpuBuffer buffer){
        if(buffer==null) return;
        if(RenderSystem.isOnRenderThread()) buffer.close();
        else old.add(buffer);
    }
    private void clean(){
        for(var buffer:old) buffer.close();
        old.clear();
    }
    public GpuBuffer get(T key){return placed.get(key);}
    public void remove(T key){
        forget(key);
        close(placed.remove(key));
    }
    public void close(){
        for(var w:waiting.values()) release(w);
        waiting.clear();
        clean();
        for(var buffer:placed.values()) buffer.close();
        placed.clear();
    }
}
