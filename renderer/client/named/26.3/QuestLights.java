package dev.voxyquest.vivecraft;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.BitSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * The mod Colored Light keeps the colours of 160 by 384 by 160 blocks around the player. With every
 * 16 blocks walked it looked at all blocks that came into reach, and gave the GPU all 40 MB anew,
 * each within one frame. This does the same over many frames, and shows the old colours until then.
 * VivecraftHooks.Lights calls it from the mod's own code. All of this is on the render thread.
 */
public final class QuestLights {
    private static final String MOD="dev.coloredlight.client.";
    private static final long SCAN_NANOS=400_000;
    private static final int PIECE=512*1024,AT_ONCE=1024*1024,REST=16,TRIES=6;
    private static boolean broken;
    private static void fail(Throwable error){
        broken=true;
        System.err.println("VoxyClient leaves Colored Light as it is: "+error);
    }

    // Its step came in the same frame as the game's own, and made that one longer still.
    private static MethodHandle tick;
    private static boolean ticking;
    public static boolean later(Object game){
        if(broken || ticking) return false;
        try{if(tick==null) tick=handle("tick").asType(MethodType.methodType(void.class,Object.class));}
        catch(Throwable error){fail(error);return false;}
        return QuestTicks.later(()->{
            ticking=true;
            try{tick.invokeExact(game);}
            catch(RuntimeException | Error error){throw error;}
            catch(Throwable error){throw new IllegalStateException(error);}
            finally{ticking=false;}
        });
    }

    // Looking at blocks. The mod asked for each block on its own, and then what light it lets
    // through. A part of a chunk has few kinds of blocks, so ask once for each kind.
    private static final int KINDS=256;
    private static final int[] ids=new int[4096],filters=new int[KINDS];
    private static final BlockState[] kinds=new BlockState[KINDS];
    private static final boolean[] filtered=new boolean[KINDS];
    private static Palette<BlockState> palette;
    private static BlockState last;
    private static int current;
    private static MethodHandle data,storage,colors,filter,entry;
    /** The mod goes through a section from 0,0,0 on, one after the other. */
    public static BlockState state(LevelChunkSection section,int x,int y,int z){
        if(broken) return section.getBlockState(x,y,z);
        int at=y<<8|z<<4|x;
        if(at==0) try{
            open(section);
        }catch(Throwable error){fail(error);return section.getBlockState(x,y,z);}
        int id=current=ids[at];
        if(id>=KINDS) return last=palette.valueFor(id);
        var state=kinds[id];
        return last=state!=null?state:(kinds[id]=palette.valueFor(id));
    }
    @SuppressWarnings("unchecked") private static void open(LevelChunkSection section) throws Throwable {
        if(data==null){
            var lookup=MethodHandles.privateLookupIn(PalettedContainer.class,MethodHandles.lookup());
            var type=Class.forName(PalettedContainer.class.getName()+"$Data");
            storage=lookup.unreflect(open(type.getDeclaredMethod("storage"))).asType(MethodType.methodType(net.minecraft.util.BitStorage.class,Object.class));
            colors=lookup.unreflect(open(type.getDeclaredMethod("palette"))).asType(MethodType.methodType(Palette.class,Object.class));
            data=lookup.findGetter(PalettedContainer.class,"data",type).asType(MethodType.methodType(Object.class,PalettedContainer.class));
        }
        Object now=(Object)data.invokeExact((PalettedContainer)section.getStates());
        ((net.minecraft.util.BitStorage)storage.invokeExact(now)).unpack(ids);
        palette=(Palette<BlockState>)(Palette)colors.invokeExact(now);
        Arrays.fill(kinds,null);
        Arrays.fill(filtered,false);
    }
    private static java.lang.reflect.Method open(java.lang.reflect.Method method){method.setAccessible(true);return method;}
    /** What the mod says about the block that it just got from above. */
    public static int filter(BlockState state) throws Throwable {
        if(filter==null) filter=handle("filterOf");
        int id=current;
        if(broken || id>=KINDS || state!=last) return (int)filter.invokeExact(state);
        if(!filtered[id]){filters[id]=(int)filter.invokeExact(state);filtered[id]=true;}
        return filters[id];
    }
    private static MethodHandle handle(String name) throws ReflectiveOperationException {
        for(var method:Class.forName(MOD+"LightTracker").getDeclaredMethods()) if(method.getName().equals(name))
            return MethodHandles.lookup().unreflect(open(method));
        throw new NoSuchMethodException(name);
    }

    // The mod keeps what it found in each section. So look at them ahead of it, a few in each frame.
    private static ClientLevel level;
    private static int x,bottom,z,made,passMade,cursor,wide=-1,high;
    private static boolean ready,passing;
    /** Stands where the mod asks if it still computes the last colours. Then it waits a tick. */
    public static boolean busy(int x,int z,int bottom,Object level,int made,boolean computing){
        if(computing || broken) return computing;
        if(ready && made==QuestLights.made && here(x,z,bottom,level)) return false;
        if(!passing || !here(x,z,bottom,level)){
            QuestLights.x=x;QuestLights.z=z;QuestLights.bottom=bottom;QuestLights.level=(ClientLevel)level;
            passMade=made;cursor=0;passing=true;ready=false;
        }
        look(2*SCAN_NANOS);
        return !ready && !broken;
    }
    private static boolean here(int x,int z,int bottom,Object level){
        return x==QuestLights.x && z==QuestLights.z && bottom==QuestLights.bottom && level==QuestLights.level;
    }
    private static void look(long nanos){
        if(!passing) return;
        try{
            if(wide<0){
                entry=handle("entry").asType(MethodType.methodType(Object.class,ClientLevel.class,ChunkAccess.class,int.class,int.class,int.class));
                high=field("LightTracker","SECTIONS_V").getInt(null);
                wide=field("LightTracker","SECTIONS_H").getInt(null);
            }
            long until=System.nanoTime()+nanos;
            int low=level.getMinSectionY(),top=level.getMaxSectionY(),end=wide*wide;
            while(cursor<end){
                int cx=x-wide/2+cursor/wide,cz=z-wide/2+cursor%wide;
                var chunk=level.getChunk(cx,cz,ChunkStatus.FULL,false);
                if(chunk!=null) for(int y=Math.max(low,bottom);y<=top && y<bottom+high;y++){
                    Object found=(Object)entry.invokeExact(level,chunk,cx,y,cz);
                    if(System.nanoTime()>until && y<Math.min(top,bottom+high-1)) return; // What it found stays.
                }
                cursor++;
                if(System.nanoTime()>until && cursor<end) return;
            }
            passing=false;ready=true;made=passMade;
        }catch(Throwable error){passing=false;fail(error);}
    }
    private static Field field(String type,String name) throws ReflectiveOperationException {
        var field=Class.forName(MOD+type).getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    // Giving the colours to the GPU. A second buffer fills piece by piece, then the two trade places.
    private static Field uploaded,buffer;
    private static MethodHandle bytes,dirty,updates;
    private static Object filling;
    private static GpuBuffer next;
    private static int filled,tries;
    private static long calls,traded;
    private static boolean fresh=true;
    // Parts that changed after they had been written.
    private static final int PART=4096;
    private static final BitSet late=new BitSet();
    /** Which colours the mod shows now, given its newest. Both eyes ask in every frame. */
    public static Object shown(Object newest){
        if(broken) return newest;
        calls++;
        look(SCAN_NANOS/2);
        if(newest==null){filling=null;fresh=true;return null;}
        try{
            if(uploaded==null){
                var type=newest.getClass();
                var lookup=MethodHandles.lookup();
                bytes=lookup.unreflect(open(type.getDeclaredMethod("data"))).asType(MethodType.methodType(ByteBuffer.class,Object.class));
                dirty=lookup.unreflect(open(type.getDeclaredMethod("dirty"))).asType(MethodType.methodType(int[].class,Object.class));
                updates=lookup.unreflect(open(type.getDeclaredMethod("updates",type))).asType(MethodType.methodType(boolean.class,Object.class,Object.class));
                buffer=field("LightVolumeBuffer","buffer");
                uploaded=field("LightVolumeBuffer","uploaded");
            }
            Object old=uploaded.get(null);
            var shown=(GpuBuffer)buffer.get(null);
            if(shown==null || shown.isClosed()) old=null;
            if(newest==old || old!=null && (boolean)updates.invokeExact(newest,old) && size((int[])dirty.invokeExact(newest))<=AT_ONCE){
                filling=null;fresh=false;
                return newest;
            }
            if(newest!=filling){
                // A changed block changes the colours in place, see patched().
                boolean same=filling!=null && (ByteBuffer)bytes.invokeExact(newest)==(ByteBuffer)bytes.invokeExact(filling);
                if(same);
                else if(filling!=null && (boolean)updates.invokeExact(newest,filling)) again((int[])dirty.invokeExact(newest));
                else{
                    // At very few frames a second it may never finish. Then the mod does it at once.
                    if(filling!=null && filled>0 && ++tries>=TRIES){tries=0;filling=null;fresh=false;return newest;}
                    filled=0;late.clear();
                }
                filling=newest;
            }
            var from=(ByteBuffer)bytes.invokeExact(newest);
            int all=from.capacity();
            Object still=fresh?null:old;
            if(next!=null && !next.isClosed() && next.size()!=all){next.close();next=null;}
            if(next!=null && next.isClosed()) next=null;
            // Frames that the GPU has not finished may still read it.
            if(next!=null && calls-traded<REST) return still;
            var device=RenderSystem.getDevice();
            if(next==null) next=device.createBuffer(()->"ColoredLight volume",264,(long)all);
            int count=Math.min(PIECE,all-filled);
            if(count>0) write(from,filled,count);
            filled+=count;
            for(int part;count<PIECE && (part=late.nextSetBit(0))>=0;){
                int to=Math.min(late.nextClearBit(part),part+PIECE/PART),start=part*PART,size=Math.min(to*PART,all)-start;
                write(from,start,size);
                late.clear(part,to);
                count+=size;
            }
            if(filled<all || !late.isEmpty()) return still;
            buffer.set(null,next);
            uploaded.set(null,newest);
            next=shown;
            traded=calls;
            filling=null;fresh=false;filled=tries=0;
            return newest;
        }catch(Throwable error){fail(error);return newest;}
    }
    private static void write(ByteBuffer from,int start,int count){
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(next.slice(start,count),from.slice(start,count));
    }
    private static long size(int[] ranges){
        long all=0;
        for(int i=0;i+1<ranges.length;i+=2) all+=ranges[i+1]-ranges[i];
        return all;
    }
    private static void again(int[] ranges){
        for(int i=0;i+1<ranges.length;i+=2) if(ranges[i]<filled) late.set(ranges[i]/PART,(Math.min(ranges[i+1],filled)+PART-1)/PART);
    }
    /** The mod changed these parts of its newest colours. */
    public static int[] patched(int[] ranges){
        if(filling!=null) again(ranges);
        return ranges;
    }
}
