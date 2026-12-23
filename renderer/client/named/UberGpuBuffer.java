package com.mojang.blaze3d.vertex;

import com.mojang.blaze3d.GraphicsWorkarounds;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import dev.voxyquest.vivecraft.QuestHeap;
import java.nio.ByteBuffer;

/** Takes the place of Minecraft's class of this name. See QuestHeap and VivecraftHooks. */
public class UberGpuBuffer<T> implements AutoCloseable {
    public interface UploadCallback<T>{void bufferHasBeenUploaded(T key);}
    public final QuestHeap<T> heap;
    public UberGpuBuffer(String name,int usage,int size,int align,GpuDevice device,int staging,GraphicsWorkarounds workarounds){
        heap=new QuestHeap<>(name,(usage&GpuBuffer.USAGE_INDEX)!=0);
    }
    public boolean addAllocation(T key,UploadCallback<T> callback,ByteBuffer buffer){return heap.add(key,callback,buffer);}
    public boolean uploadStagedAllocations(GpuDevice device,CommandEncoder encoder){heap.upload();return false;}
    // The game only asks for these two when it lists what to draw. QuestTerrain does that.
    public TlsfAllocator.Allocation getAllocation(T key){return null;}
    public GpuBuffer getGpuBuffer(TlsfAllocator.Allocation allocation){return null;}
    public void removeAllocation(T key){heap.remove(key);}
    public void printStatistics(){}
    @Override public void close(){heap.close();}
}
