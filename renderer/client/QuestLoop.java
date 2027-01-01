package dev.voxyquest.runtime;
import java.lang.reflect.*;
import org.vivecraft.client_vr.VRState;
import dev.voxyquest.vivecraft.*;
import static dev.voxyquest.vivecraft.QuestProvider.FRAME;

/** Wrap the outer game tick only. Vivecraft owns camera, tracking, GUI and both render passes. */
public final class QuestLoop {
    private static boolean inLoadingTick,enteredWorld;
    private static Object client;
    private static Method tick;
    private static boolean advance,loaded;
    // Minecraft draws hundreds of frames while it still loads textures. Vivecraft
    // needs finished atlases, so VR waits until the loading screen is gone.
    private static boolean loaded(Object mc) throws java.io.IOException {
        if(!loaded && ((net.minecraft.class_310)mc).method_18506()==null){
            loaded=true;
            ClientEntry.time("Minecraft menu ready");
            java.nio.file.Files.writeString(java.nio.file.Path.of("client-ready"),"");
            System.setProperty("voxy.menu","true"); // See Preload.
            java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("shenandoah-trial")); // See host.cpp.
            java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("java-trial")); // See RuntimeService.
        }
        return loaded;
    }
    // Render thread only. Both eyes share one allowance. Direct drains from
    // shutdown and level teardown bypass it and the render queue is untouched.
    private static boolean budgeting;
    private static final boolean SPREAD=!Boolean.getBoolean("voxy.flatAtOnce"); // In a window too.
    private static int uploaded;
    private static long uploadStart;
    // Keep the first nearby edit responsive. Route bursts of synchronous
    // mesh builds to Minecraft's existing workers, without adding threads.
    private static boolean rebuilt;
    public static void rebuild(net.minecraft.class_846 builder,net.minecraft.class_846.class_851 chunk,
                               net.minecraft.class_6850 region){
        if(client!=null && (SPREAD || FRAME.valid())){
            if(rebuilt){
                chunk.method_22777(region);
                return;
            }
            rebuilt=true;
        }
        builder.method_3627(chunk,region);
    }
    public static void upload(net.minecraft.class_846 chunks){
        budgeting=client!=null && (SPREAD || FRAME.valid());
        try{chunks.method_22761();}
        finally{budgeting=false;}
    }
    public static Object nextUpload(java.util.Queue<?> queue){
        if(!budgeting) return queue.poll();
        if(uploaded>=(frameTime>25_000_000L?512:64) || (uploaded>0 && System.nanoTime()-uploadStart>=uploadTime())) return null;
        Object task=queue.poll();
        if(task!=null && uploaded++==0) uploadStart=System.nanoTime();
        return task;
    }
    // Twenty frames a second hold a whole step of the game. What can wait does little in those.
    private static int tickFrame=-1;
    public static void ticked(){tickFrame=frames;}
    /** Raised when a chunk section gets another mesh, on any thread, after it is there. */
    private static final java.util.concurrent.atomic.AtomicInteger MESHES=new java.util.concurrent.atomic.AtomicInteger();
    private static java.lang.invoke.VarHandle stamp;
    private static boolean plain; // Since 1.21.2 sections have no count of their own.
    public static void meshed(Object section){
        // Theirs first, see QuestSections.holds. VivecraftHooks adds the field. Several threads build.
        if(stamp==null && !plain) try{
            stamp=java.lang.invoke.MethodHandles.publicLookup().findVarHandle(section.getClass(),"voxyStamp",int.class);
        }catch(ReflectiveOperationException without){plain=true;}
        var own=stamp;
        if(own!=null){int before=(int)own.getAndAdd(section,1);}
        MESHES.incrementAndGet();
    }
    public static int meshes(){return MESHES.get();}
    /** The game made a step in this frame. */
    public static boolean stepped(){return tickFrame==frames;}
    // A tenth of a frame, however long that is. While light spreads a chunk is built again and again.
    // With less than that at a low frame rate none of its versions was ever shown.
    private static long uploadTime(){return (tickFrame==frames && frameTime<25_000_000L?300_000L:900_000L)*Math.max(8_333_333L,frameTime)/8_333_333L;}
    /** For versions that hand everything over in one call. See named/QuestHeap.java. */
    public static boolean mayUpload(){
        if(!budgeting) return true;
        if(uploaded>=(frameTime>25_000_000L?512:64) || uploaded>0 && System.nanoTime()-uploadStart>=uploadTime()) return false;
        if(uploaded++==0) uploadStart=System.nanoTime();
        return true;
    }
    // Twice a minute in the exported log, to see on a headset what limits the frame rate.
    private static long told;
    private static void tell(net.minecraft.class_310 mc){
        long now=System.nanoTime();
        if(mc.field_1687==null || now-told<30_000_000_000L) return;
        told=now;
        var text=new StringBuilder("Render distance ").append(mc.field_1690.method_38521()).append(", ").append(Gles.drawPath());
        for(var gc:java.lang.management.ManagementFactory.getGarbageCollectorMXBeans())
            text.append(", ").append(gc.getName()).append(' ').append(gc.getCollectionCount()).append("x ").append(gc.getCollectionTime()).append(" ms");
        text.append(", compiled for ").append(java.lang.management.ManagementFactory.getCompilationMXBean().getTotalCompilationTime()).append(" ms");
        var vm=Runtime.getRuntime();
        text.append(", heap ").append((vm.totalMemory()-vm.freeMemory())>>20).append(" of ").append(vm.maxMemory()>>20).append(" MB");
        text.append(costs());
        boolean vr=FRAME.valid();
        java.util.concurrent.CompletableFuture.runAsync(()->{
            try{
                ClientEntry.time(text.toString());
                // The next start in a window clears that file. This one keeps the last VR session.
                if(vr) java.nio.file.Files.writeString(java.nio.file.Path.of("openxr.log"),text+"\n",
                    java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
            }catch(java.io.IOException ignored){}
        });
    }
    // What the frames cost since the last time, by what else they had to do. Uneven ones are what
    // makes the frame rate go up and down.
    private static final long[] costSum=new long[3],costWorst=new long[3];
    private static final int[] costCount=new int[3],costLate=new int[3],costLater=new int[3];
    private static final java.lang.management.ThreadMXBean OWN_TIME=java.lang.management.ManagementFactory.getThreadMXBean();
    private static void sort(long time){
        if(!smoothing) return;
        int kind=tickFrame==frames?1:uploaded>0?2:0;
        costCount[kind]++;costSum[kind]+=time;costWorst[kind]=Math.max(costWorst[kind],time);
        if(time>8_333_333L) costLate[kind]++;
        if(time>11_111_111L) costLater[kind]++;
    }
    private static String costs(){
        var text=new StringBuilder();
        String[] names={"plain frames","frames with a step","frames with new chunks"};
        for(int i=0;i<3;i++){
            if(costCount[i]>0) text.append(String.format(java.util.Locale.ROOT,", %d %s %.1f ms, worst %.0f, too long for 120 Hz %d%%, for 90 Hz %d%%",
                costCount[i],names[i],costSum[i]/1e6/costCount[i],costWorst[i]/1e6,costLate[i]*100/costCount[i],costLater[i]*100/costCount[i]));
            costCount[i]=costLate[i]=costLater[i]=0;costSum[i]=costWorst[i]=0;
        }
        return text.toString();
    }
    // A headset is much slower than the machines that test this, and in other places. So once in a
    // session, look 25 times a second for 40 seconds at what the game's thread is doing.
    private static boolean watched;
    private static void watch(){
        if(watched || !smoothing || System.nanoTime()-joined<Integer.getInteger("voxy.watchAfter",35)*1_000_000_000L) return;
        watched=true;
        Thread seen=renderer;
        var log=java.nio.file.Path.of(FRAME.valid()?"openxr.log":"window.log"); // Both are in the exported log.
        var thread=new Thread(()->{
            // The second time only while frames come late, once Java knows the code. That is what is left to do.
            for(boolean late:new boolean[]{false,true}) try{
                var own=new java.util.HashMap<String,Integer>();
                var all=new java.util.HashMap<String,Integer>();
                int looks=0,idle=0;
                for(int i=0;late?looks<600 && i<40000:i<800 || looks<200 && i<4000;i++){
                    Thread.sleep(33+i%15);
                    if(late && !smoothing && looks>=150) break; // The player may be about to quit.
                    if(!smoothing || late && (frameTime<9_500_000 || System.nanoTime()-joined<90_000_000_000L)) continue;
                    var stack=seen.getStackTrace();
                    if(stack.length==0) continue;
                    if(stack[0].getMethodName().matches("xrFrame|present|park|sleep.*")){idle++;continue;} // Waiting for the next frame, or handing one over.
                    looks++;
                    own.merge(name(stack[0]),1,Integer::sum);
                    var once=new java.util.HashSet<String>();
                    for(var at:stack) if(!at.getClassName().startsWith("java.") && !at.getClassName().startsWith("jdk.") && once.add(name(at))) all.merge(name(at),1,Integer::sum);
                }
                if(looks<50) return;
                var text=new StringBuilder("Looks at the game's thread"+(late?" while frames came late":"")+": "+looks+" at work, "+idle+" between frames\nIn the method itself:\n");
                list(text,own,looks,30);
                text.append("With all it calls:\n");
                list(text,all,looks,90);
                java.nio.file.Files.writeString(log,text,
                    java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
            }catch(Throwable stop){System.err.println("VoxyClient watch: "+stop);
                try{java.nio.file.Files.writeString(log,"The look at the game's thread ended with "+stop+"\n",
                    java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);}catch(java.io.IOException ignored){}
            }
        },"Watch");
        thread.setDaemon(true);
        thread.start();
    }
    // A single frame that takes far too long is over before anybody can look. So note what the
    // game's thread was doing just then, for the first few of a session.
    private static boolean guarded;
    private static void guard(){
        if(guarded || !smoothing) return;
        guarded=true;
        Thread seen=renderer;
        var log=java.nio.file.Path.of(FRAME.valid()?"openxr.log":"window.log"); // Both are in the exported log.
        var thread=new Thread(()->{
            long last=0;
            int notes=0,looks=0;
            try{
                while(notes<30){
                    Thread.sleep(15);
                    long began=frameStart,late=(System.nanoTime()-began)/1_000_000;
                    if(!smoothing || late<70 || began==last && late<70+looks*100L) continue;
                    var stack=seen.getStackTrace();
                    if(frameStart!=began) continue;
                    if(began!=last){last=began;looks=0;}
                    if(++looks>4) continue;
                    notes++;
                    var text=new StringBuilder("A frame took over "+late+" ms, "+(began-joined)/1_000_000_000L+" s after joining:");
                    int n=0;
                    for(var at:stack){
                        if(n++==22) break;
                        text.append(n==1?" ":" < ").append(name(at));
                    }
                    java.nio.file.Files.writeString(log,text+"\n",
                        java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
                }
            }catch(InterruptedException | java.io.IOException | RuntimeException stop){}
        },"Guard");
        thread.setDaemon(true);
        thread.start();
    }
    private static String name(StackTraceElement at){return at.getClassName().substring(at.getClassName().lastIndexOf('.')+1)+"."+at.getMethodName();}
    private static void list(StringBuilder out,java.util.Map<String,Integer> counts,int looks,int most){
        counts.entrySet().stream().filter(e->e.getValue()<looks*.98).sorted((a,b)->b.getValue()-a.getValue()).limit(most)
            .forEach(e->out.append(e.getValue()*1000/looks/10.).append("% ").append(e.getKey()).append('\n'));
    }
    // A new chunk brings light for its 24 sections. Minecraft applied ten or more chunks in
    // one frame, and copied its whole light map after every frame that had any.
    private static int frames;
    private static long lit,frameTime,joined;
    private static volatile long frameStart;
    private static java.lang.ref.WeakReference<Object> world=new java.lang.ref.WeakReference<>(null);
    private static volatile boolean smoothing;
    /**
     * A budget for a frame at 120 Hz. Slower frames get more, so the same work is done per
     * second. But not without end: then one slow frame would make the next even slower.
     */
    // Each kind of postponed work has its budget. When everything happens at once they still have
    // to fit into one frame together. The rest waits.
    private static long spent;
    private static int spentIn;
    private static long room(long budget){
        if(spentIn!=frames){spentIn=frames;spent=0;}
        return Math.max(300_000L,Math.min(share(budget),share(3_500_000L)-spent));
    }
    private static void spend(long time){spent+=time;}
    private static long share(long budget){return (long)(budget*Math.max(1,Math.min(2,frameTime/8_333_333.)));}
    private static long lightStart;
    private static int lightFrame=-1,lightsDone,lightsDue;
    public static Object nextLight(java.util.Deque<?> queue){
        // Never fall far behind, and do not hold up a loading screen.
        if(!smoothing || queue.size()>=400) return queue.poll();
        long now=System.nanoTime();
        if(lightFrame!=frames){
            lightFrame=frames;lightStart=now;lightsDone=0;
            // Chunks stay invisible until their light is there, so empty the queue within 0.4 s.
            lightsDue=1+(int)(queue.size()*frameTime/400_000_000L);
        }
        if(lightsDone>=lightsDue && now-lightStart>=share(500_000L)) return null;
        lightsDone++;
        return queue.poll();
    }
    public static int light(net.minecraft.class_3568 engine){
        // At most 33 ms late, or 53 when the game made a step.
        long now=System.nanoTime();
        // But after a big change every frame does its part, or a hole stays dark for a minute.
        boolean behind=false;
        for(var w:waitingLight.values()) behind|=w.size>0;
        if(smoothing && !behind && now-lit<(tickFrame==frames?45_000_000L:25_000_000L)) return 0;
        lit=now;
        lighting=smoothing;
        try{return engine.method_15516();}finally{lighting=false;}
    }
    // Until 1.19.4 the engine takes a number of steps itself and goes on from there next time.
    private static int steps=2048;
    private static boolean unlit;
    public static int light(net.minecraft.class_3568 engine,int most,boolean sky,boolean edges){
        long now=System.nanoTime();
        if(smoothing && !unlit && now-lit<25_000_000L) return most;
        lit=now;
        if(!smoothing){unlit=false;return OLD_LIGHT.run(engine,most,sky,edges);}
        long room=room(1_500_000L);
        int left=OLD_LIGHT.run(engine,steps,sky,edges);
        long time=Math.max(1000,System.nanoTime()-now);
        spend(time);
        unlit=left<=0;
        if(unlit || time>room) steps=(int)Math.max(256,Math.min(65536,Math.min(steps*1.3,(double)steps*room/time)));
        return unlit?0:most;
    }
    private interface OldLight{int run(net.minecraft.class_3568 engine,int most,boolean sky,boolean edges);}
    private static final OldLight OLD_LIGHT=(engine,most,sky,edges)->0; // classic.py puts the call here.
    // A big hole changes the light of a hundred thousand blocks at once. That was one frame of
    // half a second. Work through them in portions, each of which leaves the light complete.
    private static boolean lighting;
    private static int taken;
    private static long portionStart,portionRoom;
    // What is still to do, for the blocks' light and the sky's. Taking a part out of the set
    // itself leaves it lopsided, and adding to it then takes ages.
    private static final class Waiting {
        // One column of chunks after the other. In any other order every portion touched every
        // chunk, and all of them were built again each time.
        final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<it.unimi.dsi.fastutil.longs.LongArrayList> columns=new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
        int size;
        void add(long block){
            long column=(block>>42)<<32|(block<<26>>42)&0xffffffffL; // x and z of 16 blocks, from their packed place.
            var list=columns.get(column);
            if(list==null) columns.put(column,list=new it.unimi.dsi.fastutil.longs.LongArrayList());
            list.add(block);size++;
        }
        /** What the player stands in front of comes first. */
        long nearest(){
            var player=((net.minecraft.class_310)client).field_1724;
            long best=columns.firstLongKey();
            if(player==null) return best;
            int px=(int)Math.floor(player.method_23317())>>4,pz=(int)Math.floor(player.method_23321())>>4;
            long least=Long.MAX_VALUE;
            for(var i=columns.keySet().iterator();i.hasNext();){
                long column=i.nextLong(),x=(column>>32)-px,z=(int)column-pz,far=x*x+z*z;
                if(far<least){least=far;best=column;}
            }
            return best;
        }
        long[] take(int count){
            var out=new long[count];
            for(int at=0;at<count;){
                long column=nearest();
                var list=columns.get(column);
                int n=Math.min(count-at,list.size()),from=list.size()-n;
                list.getElements(from,out,at,n);
                list.size(from);
                if(from==0) columns.remove(column);
                at+=n;
            }
            size-=count;
            return out;
        }
        int portion=256; // The sky's light takes several times as long.
    }
    private static final java.util.Map<Object,Waiting> waitingLight=new java.util.IdentityHashMap<>();
    private static Waiting measured;
    private static Object lightWorld;
    public static it.unimi.dsi.fastutil.longs.LongIterator changed(it.unimi.dsi.fastutil.longs.LongOpenHashSet blocks){
        if(Thread.currentThread()!=renderer) return blocks.iterator();
        taken=0;measured=null;
        if(client==null) return blocks.iterator();
        Object world=((net.minecraft.class_310)client).field_1687;
        if(world!=lightWorld){lightWorld=world;waitingLight.clear();}
        measured=waitingLight.computeIfAbsent(blocks,k->new Waiting());
        var waiting=measured;
        if(waiting.size==0 && (!lighting || blocks.size()<=measured.portion)){portionRoom=room(1_500_000L);portionStart=System.nanoTime();taken=blocks.size();return blocks.iterator();}
        for(var i=blocks.iterator();i.hasNext();) waiting.add(i.nextLong());
        portionRoom=room(1_500_000L);
        portionStart=System.nanoTime();
        taken=lighting?Math.min(measured.portion,waiting.size):waiting.size;
        return it.unimi.dsi.fastutil.longs.LongIterators.wrap(waiting.take(taken));
    }
    /** The portion is done. The next one is as large as the time allows. */
    public static void lightDone(){
        if(!lighting || Thread.currentThread()!=renderer || measured==null) return;
        long time=Math.max(1000,System.nanoTime()-portionStart);
        spend(time);
        if(taken<64) return;
        measured.portion=(int)Math.max(64,Math.min(4096,Math.min(measured.portion*1.3,(double)taken*portionRoom/time)));
    }
    /** Set by QuestTicks, which older versions do not have. */
    public static java.util.function.LongConsumer postponed;
    public static int frame(){return frames;}
    public static boolean smooth(){return smoothing;}
    // The server sends chunks in batches. Reading a whole batch took longer than a frame.
    // The order stays, and a queue that does not empty gets more time.
    private static Thread renderer;
    private static int packetFrame=-1;
    private static long packetStart,packetsEmpty,packetRoom;
    public static boolean packetsDone(java.util.Queue<?> queue){
        if(changes!=null && !smoothing) while(change()); // A screen opened in between.
        boolean done=queue.isEmpty();
        if(!smoothing || Thread.currentThread()!=renderer) return done;
        long now=System.nanoTime();
        if(done && changes==null){packetsEmpty=now;return true;}
        if(packetFrame!=frames){packetFrame=frames;packetStart=now;packetRoom=now-packetsEmpty<300_000_000L?room(1_200_000L):room(3_000_000L);}
        // Nothing may overtake a section that is only half changed.
        if(changes!=null && change()){spend(System.nanoTime()-packetStart);return true;}
        if(queue.isEmpty()) return true;
        if(now==packetStart) return false;
        if(now-packetStart<=packetRoom || !chunkNext(queue)) return false;
        spend(now-packetStart);
        return true;
    }
    // Only ever stop in front of a chunk. A teleport and the floor placed under it in the
    // same server tick must arrive together, or the player falls through.
    private static java.lang.reflect.Method packet;
    // Until 1.21.8 packets are ordinary tasks of the game, and each holds its packet.
    private static final boolean PACKETS=net.minecraft.class_310.class.getClassLoader().getResource("net/minecraft/class_11980.class")!=null;
    private static java.lang.reflect.Field tasks;
    private static final ClassValue<java.util.Optional<java.lang.reflect.Field>> CARRIES=new ClassValue<>(){
        @Override protected java.util.Optional<java.lang.reflect.Field> computeValue(Class<?> type){
            try{
                for(var field:type.getDeclaredFields()) if(net.minecraft.class_2596.class.isAssignableFrom(field.getType())){
                    field.setAccessible(true);
                    return java.util.Optional.of(field);
                }
            }catch(RuntimeException closed){}
            return java.util.Optional.empty();
        }
    };
    public static void tasks(net.minecraft.class_1255<?> game){
        if(!PACKETS) try{
            if(tasks==null){
                var field=net.minecraft.class_1255.class.getDeclaredField("field_5750");
                field.setAccessible(true);
                tasks=field;
            }
            var queue=(java.util.Queue<?>)tasks.get(game);
            pumping=true;
            while(!packetsDone(queue) && game.method_16075());
            return;
        }catch(ReflectiveOperationException e){}
        finally{pumping=PACKETS;}
        while(game.method_16075());
    }
    private static boolean pumping=PACKETS;
    private static boolean chunkNext(java.util.Queue<?> queue){
        Object next=queue.peek();
        if(next==null) return false;
        try{
            if(!PACKETS){
                var held=CARRIES.get(next.getClass());
                if(held.isEmpty()) return false;
                Object what=held.get().get(next);
                return what instanceof net.minecraft.class_2672 || what instanceof net.minecraft.class_2637 changes && away(changes);
            }
            if(packet==null){
                var method=next.getClass().getDeclaredMethod("comp_4822");
                method.setAccessible(true);
                packet=method;
            }
            Object what=packet.invoke(next);
            return what instanceof net.minecraft.class_2672 || what instanceof net.minecraft.class_2637 changes && away(changes);
        }catch(ReflectiveOperationException | RuntimeException unknown){return false;}
    }
    // Thousands of blocks in one section take 10 ms. Away from the player they come in portions.
    private static net.minecraft.class_2637 changes;
    private static java.util.function.BiConsumer<net.minecraft.class_2338,net.minecraft.class_2680> changeOne;
    private static Object changesWorld;
    private static int changeNext;
    private static java.lang.reflect.Field changedCells,changedStates;
    /** In place of changing all blocks of a section. */
    public static void change(net.minecraft.class_2637 all,java.util.function.BiConsumer<net.minecraft.class_2338,net.minecraft.class_2680> one){
        try{
            if(changedCells==null){
                var states=net.minecraft.class_2637.class.getDeclaredField("field_26347");
                var cells=net.minecraft.class_2637.class.getDeclaredField("field_26346");
                states.setAccessible(true);cells.setAccessible(true);
                changedStates=states;changedCells=cells;
            }
            if(smoothing && changes==null && Thread.currentThread()==renderer){
                boolean later=pumping && away(all);
                changes=all;changeOne=one;changeNext=0;changesWorld=((net.minecraft.class_310)client).field_1687;
                do change(); while(!later && changes!=null);
                return;
            }
        }catch(ReflectiveOperationException e){changes=null;}
        all.method_30621(one);
    }
    /** One portion. True when more is left and the time is up. */
    private static boolean change(){
        if(((net.minecraft.class_310)client).field_1687!=changesWorld){changes=null;return false;}
        long end=Math.max(System.nanoTime()+200_000L,packetStart+packetRoom);
        boolean complete=false;
        try{
            var cells=(short[])changedCells.get(changes);
            var states=(net.minecraft.class_2680[])changedStates.get(changes);
            var at=(net.minecraft.class_4076)changedAt.get(changes);
            var pos=new net.minecraft.class_2338.class_2339();
            burst=at;seen=0;
            while(changeNext<cells.length){
                short cell=cells[changeNext];
                changeOne.accept(pos.method_10103(at.method_30554(cell),at.method_30555(cell),at.method_30556(cell)),states[changeNext]);
                if((++changeNext&63)==0 && changeNext<cells.length && System.nanoTime()>end) return complete=true;
            }
            return false;
        }catch(IllegalAccessException e){throw new IllegalStateException(e);
        }finally{burst=null;if(!complete) changes=null;}
    }
    // Every changed block marks the sections it touches for a rebuild, twice over 27 blocks.
    // Within one packet it is always the same few sections.
    private static net.minecraft.class_4076 burst;
    private static long seen;
    private static boolean inBurst(net.minecraft.class_2338 p){
        return burst!=null && p.method_10263()>>4==burst.method_18674() && p.method_10264()>>4==burst.method_18683() && p.method_10260()>>4==burst.method_18687();
    }
    private static int side(int v){v&=15;return v==0?0:v==15?2:1;}
    public static void blockChanged(net.minecraft.class_761 view,net.minecraft.class_1922 level,net.minecraft.class_2338 p,net.minecraft.class_2680 was,net.minecraft.class_2680 is,int flags){
        if(inBurst(p)){
            long bit=1L<<side(p.method_10263())+3*side(p.method_10264())+9*side(p.method_10260())+((flags&8)!=0?27:0);
            if((seen&bit)!=0) return;
            seen|=bit;
        }
        view.method_8570(level,p,was,is,flags);
    }
    /** The same sections as above, which always follows. */
    public static void blockLooks(net.minecraft.class_761 view,net.minecraft.class_2338 p,net.minecraft.class_2680 was,net.minecraft.class_2680 is){
        if(!inBurst(p)) view.method_21596(p,was,is);
    }
    // Many blocks changed at once, in a section that the player does not touch.
    private static java.lang.reflect.Field changedAt;
    private static boolean away(net.minecraft.class_2637 changes) throws ReflectiveOperationException {
        if(changedAt==null){
            var field=net.minecraft.class_2637.class.getDeclaredField("field_26345");
            field.setAccessible(true);
            changedAt=field;
        }
        var at=(net.minecraft.class_4076)changedAt.get(changes);
        var player=((net.minecraft.class_310)client).field_1724;
        if(player==null) return false;
        double x=player.method_23317()-(at.method_18674()<<4),y=player.method_23318()-(at.method_18683()<<4),z=player.method_23321()-(at.method_18687()<<4);
        return x<-3 || x>19 || y<-4 || y>21 || z<-3 || z>19;
    }
    // Copying the blocks for a builder thread takes time too. The list starts nearby, and
    // what does not fit stays marked for the next frame. Player edits always go through.
    private static int scheduled,scheduleFrame=-1;
    public static boolean unbuilt; // Something still has to be built. See Visible.
    public static boolean wanted(net.minecraft.class_846.class_851 section){
        if(!section.method_3672()) return false;
        unbuilt=true;
        if(!smoothing || section.method_3661()) return true;
        if(scheduleFrame!=frames){scheduleFrame=frames;scheduled=0;}
        return scheduled++<share(6);
    }
    /** Nothing more will be wanted in this frame, other than what the player touched. */
    public static boolean enough(){return smoothing && scheduleFrame==frames && scheduled>=share(6);}
    // Only a user change requests the Android activity. A remembered setting
    // must never force an immersive launch while Minecraft is still starting.
    public static void requestFromSettings(boolean enabled){
        if(!FRAME.valid()) Gles.requestVr(enabled);
        else if(!enabled) Gles.exitVr();
    }
    public static void step(Object mc,boolean delta) throws Throwable {
        Gles.loop=QuestLoop.class;Gles.frame++;
        if(tick==null){
            tick=mc.getClass().getDeclaredMethod("method_1523",boolean.class);
            tick.setAccessible(true);
        }
        // The integrated server pumps nested ticks while the outer Play World
        // tick is still on the stack. Present each completed loading pair once.
        if(client!=null){
            if(!inLoadingTick && FRAME.valid() && VRState.VR_INITIALIZED){
                boolean old=advance;
                inLoadingTick=true;
                advance=delta;
                try{
                    if(frame(true)) return;
                }finally{advance=old;inLoadingTick=false;}
            }
            try{tick.invoke(mc,delta);}
            catch(InvocationTargetException e){throw e.getCause();}
            return;
        }
        client=mc;advance=delta;frames++;renderer=Thread.currentThread();
        long now=System.nanoTime();
        // Smooth, because one hitch must not cause the next.
        frameTime+=(Math.min(now-frameStart,200_000_000L)-frameTime)/10;
        // Just after joining a world chunks should simply arrive quickly.
        var game=(net.minecraft.class_310)mc;
        if(world.get()!=game.field_1687){world=new java.lang.ref.WeakReference<>(game.field_1687);joined=now;}
        smoothing=game.field_1687!=null && game.field_1755==null && now-joined>8_000_000_000L;
        frameStart=now;
        dev.voxyquest.runtime.Workers.loading(game.field_1687==null || now-joined<8_000_000_000L);
        // Drawing the map of a world that is being made took a tenth of all CPU time.
        if(game.field_1755 instanceof net.minecraft.class_3928 && !FRAME.valid()) java.util.concurrent.locks.LockSupport.parkNanos(25_000_000L);
        describe(game,now);
        tell((net.minecraft.class_310)mc);
        watch();
        guard();
        inventory(game,now);
        if(loaded || pictures(game)) loaded(mc);
        long started=System.nanoTime();
        // One of these a frame. There are at least two before the game's next step at 60 frames a second.
        if(!paintMoving()){
            if(postponed!=null) postponed.accept(share(1_800_000L));
            paintRest();
        }
        room(0);spend(System.nanoTime()-started);
        try{
            if(!frame(false)){
                if(FRAME.valid()){
                    QuestProvider.clearControls();
                    FRAME.invalidate();
                }
                VRState.VR_ENABLED=false;
                boolean playing=loaded; // Loading also restores the saved setting.
                // In a window what can wait is spread over the frames as well.
                uploaded=0;rebuilt=false;
                // Without the time that it waits for the display or for the game's frame limit.
                long begin=OWN_TIME.getCurrentThreadCpuTime();
                invoke();
                sort(OWN_TIME.getCurrentThreadCpuTime()-begin);
                // The title screen button and the hotkey write this field directly.
                if(VRState.VR_ENABLED){
                    VRState.VR_ENABLED=false;
                    if(playing) Gles.requestVr(true);
                }
            }
        }finally{client=null;}
    }
    // When a mod's files do not load, the game leaves them out and starts loading again. In between
    // there is no loading screen and no texture either, and Vivecraft's pointer needs one.
    private static long asked;
    private static boolean pictures(net.minecraft.class_310 mc){
        long now=System.nanoTime();
        if(asked==0) asked=now;
        if(now-asked>180_000_000_000L) return true; // Never wait forever.
        try{
            for(var field:net.minecraft.class_1059.class.getDeclaredFields())
                if(field.getType()==net.minecraft.class_1058.class && !java.lang.reflect.Modifier.isStatic(field.getModifiers())){
                    field.setAccessible(true); // The picture for anything unknown. It comes with the others.
                    return field.get(mc.method_1531().method_4619(net.minecraft.class_1059.field_5275))!=null;
                }
        }catch(ReflectiveOperationException | RuntimeException other){}
        return true;
    }
    // The game lists every item there is when the creative inventory opens for the first time in a
    // world. That stood still for a third of a second. Do it while the world still loads.
    private static Object listedFor;
    private static void inventory(net.minecraft.class_310 game,long now){
        Object level=game.field_1687;
        if(level==null || listedFor==level || smoothing || now-joined>8_000_000_000L || game.field_1724==null || !game.field_1724.method_31549().field_7477) return;
        listedFor=level;
        try{
            for(var build:Class.forName("net.minecraft.class_7706").getDeclaredMethods()){
                var kinds=build.getParameterTypes();
                if(!java.lang.reflect.Modifier.isStatic(build.getModifiers()) || build.getReturnType()!=boolean.class || kinds.length!=3 || kinds[1]!=boolean.class) continue;
                Object[] with={null,false,null}; // What this world allows, and what it is made of.
                for(var own:level.getClass().getMethods()) if(own.getParameterCount()==0)
                    for(int i=0;i<3;i+=2) if(with[i]==null && kinds[i].isAssignableFrom(own.getReturnType())) with[i]=own.invoke(level);
                if(with[0]==null || with[2]==null) return;
                build.setAccessible(true);
                if(!(boolean)build.invoke(null,with)) return;
                try{index(game,build.getDeclaringClass(),kinds[2],with[2]);}
                catch(ReflectiveOperationException | RuntimeException other){
                    // Forget the lists, so that the inventory makes both itself.
                    for(var known:build.getDeclaringClass().getDeclaredFields())
                        if(java.lang.reflect.Modifier.isStatic(known.getModifiers()) && !java.lang.reflect.Modifier.isFinal(known.getModifiers()) && !known.getType().isPrimitive()){
                            known.setAccessible(true);
                            known.set(null,null);
                        }
                    System.err.println("VoxyClient inventory: "+other);
                }
                return;
            }
        }catch(ReflectiveOperationException | RuntimeException older){} // Then it happens when the inventory opens.
    }
    // Since 1.20.5 the inventory makes the index for its search field only when it also made the lists.
    // Without this every search found nothing. Older versions do it together with the lists.
    private static void index(net.minecraft.class_310 game,Class<?> tabs,Class<?> made,Object of) throws ReflectiveOperationException {
        Object connection=game.method_1562();
        for(var own:connection.getClass().getMethods()) if(own.getParameterCount()==0){
            Method names=null,tags=null;
            for(var m:own.getReturnType().getMethods()) if(m.getReturnType()==void.class){
                var takes=m.getParameterTypes();
                if(takes.length==2 && takes[0]==made && takes[1]==java.util.List.class) names=m;
                if(takes.length==1 && takes[0]==java.util.List.class) tags=m;
            }
            if(names==null || tags==null) continue;
            java.util.Collection<?> all=java.util.List.of(); // The tab with the search field has the most.
            for(var tab:tabs.getMethods()) if(tab.getParameterCount()==0 && tab.getReturnType()==net.minecraft.class_1761.class)
                for(var list:net.minecraft.class_1761.class.getMethods()) if(list.getParameterCount()==0 && list.getReturnType()==java.util.Collection.class){
                    var found=(java.util.Collection<?>)list.invoke(tab.invoke(null));
                    if(found.size()>all.size()) all=found;
                }
            if(all.isEmpty()) throw new IllegalStateException("No items to search");
            Object trees=own.invoke(connection);
            names.invoke(trees,of,java.util.List.copyOf(all));
            tags.invoke(trees,java.util.List.copyOf(all));
            return;
        }
    }
    // Reading a world's data takes seconds, and the game's own thread only waited for it. In the
    // headset the picture stood still. Go on drawing meanwhile, as the game does while the server starts.
    private static boolean holding;
    public static void hold(net.minecraft.class_1255<?> game,java.util.function.BooleanSupplier done){
        if(holding || HOLD_STILL || Thread.currentThread()!=renderer || client!=game || !FRAME.valid() || !VRState.VR_INITIALIZED){
            game.method_18857(done);
            return;
        }
        holding=true;
        try{
            game.method_18857(()->{
                if(done.getAsBoolean()) return true;
                try{step(game,false);}
                catch(RuntimeException | Error e){throw e;}
                catch(Throwable e){throw new IllegalStateException(e);}
                return done.getAsBoolean();
            });
        }finally{holding=false;}
    }
    /** A loading screen, drawn while the outer tick still runs. Without this nobody saw it in the headset. */
    public static void picture(Object mc,boolean delta) throws Throwable {
        if(picture==null){
            picture=mc.getClass().getDeclaredMethod("renderFrame",boolean.class);
            picture.setAccessible(true);
        }
        if(client==null || tick==null || HOLD_STILL){
            try{picture.invoke(mc,delta);}
            catch(InvocationTargetException e){throw e.getCause();}
            return;
        }
        Method whole=tick;
        tick=picture;
        try{step(mc,delta);}finally{tick=whole;}
    }
    private static Method picture;
    private static final boolean HOLD_STILL=Boolean.getBoolean("voxy.holdStill");
    // Twenty times a second the game does its work and also paints the next picture of water,
    // lava and all else that moves on the atlas. The frame after can do the second part.
    private static Object moving;
    private static java.lang.invoke.MethodHandle paint; // Its name is not the same in all versions.
    public static void textures(Object all,String method) throws Throwable {
        if(paint==null) paint=java.lang.invoke.MethodHandles.lookup().unreflect(all.getClass().getMethod(method)).asType(java.lang.invoke.MethodType.methodType(void.class,Object.class));
        paintMoving(); // Two of them in one frame.
        if(smoothing && (SPREAD || FRAME.valid())) moving=all;
        else paint.invokeExact(all);
    }
    private static boolean paintMoving() throws Throwable {
        Object all=moving;
        moving=null;
        if(all==null) return false;
        painting=!ALL_AT_ONCE && smoothing;
        paintUntil=System.nanoTime()+share(1_000_000L);
        try{paint.invokeExact(all);}finally{painting=false;}
        return true;
    }
    // Until 1.21.10 the CPU mixes and uploads each of these pictures. With mods that took three
    // milliseconds of one frame. A part of them is enough, and the next frames do the others.
    private static final boolean ALL_AT_ONCE=Boolean.getBoolean("voxy.paintAllAtOnce");
    private static boolean painting,resting;
    private static long paintUntil;
    private record Left(java.util.List<?> all,java.util.Iterator<?> next,Method go){}
    private static final java.util.LinkedHashMap<Object,Left> left=new java.util.LinkedHashMap<>();
    /** What an atlas goes through, in place of its whole list. See VivecraftHooks. */
    @SuppressWarnings("unchecked") public static java.util.Iterator<?> sprites(java.util.List<?> all,Object atlas,String method){
        var old=left.remove(atlas);
        if(old!=null && old.all!=all) old=null; // It has other pictures since then.
        if(!painting) return resting?java.util.Collections.emptyIterator():old==null?all.iterator():both((java.util.Iterator<Object>)old.next,(java.util.Iterator<Object>)all.iterator());
        var late=resting || old==null?null:old.next; // Its last step first, however long that takes.
        var next=resting?old==null?java.util.Collections.emptyIterator():old.next:all.iterator();
        return new java.util.Iterator<Object>(){
            private boolean some;
            public boolean hasNext(){
                if(late!=null && late.hasNext()) return true;
                if(!next.hasNext()) return false;
                if(!some || System.nanoTime()<paintUntil) return true;
                try{left.put(atlas,new Left(all,next,atlas.getClass().getMethod(method)));}
                catch(NoSuchMethodException unknown){return true;}
                return false;
            }
            public Object next(){
                if(late!=null && late.hasNext()) return late.next();
                some=true;
                return next.next();
            }
        };
    }
    private static java.util.Iterator<Object> both(java.util.Iterator<Object> a,java.util.Iterator<Object> b){
        return new java.util.Iterator<>(){
            public boolean hasNext(){return a.hasNext() || b.hasNext();}
            public Object next(){return a.hasNext()?a.next():b.next();}
        };
    }
    private static void paintRest() throws Throwable {
        if(left.isEmpty()) return;
        painting=resting=true;
        paintUntil=System.nanoTime()+share(800_000L);
        try{
            for(var one:new java.util.ArrayList<>(left.entrySet())){
                if(System.nanoTime()>=paintUntil) break;
                try{one.getValue().go.invoke(one.getKey());}
                catch(InvocationTargetException e){throw e.getCause();}
                // It may have lost its picture and not have asked.
                if(left.get(one.getKey())==one.getValue()) left.remove(one.getKey());
            }
        }finally{painting=resting=false;}
    }
    // Java cleans up beside the game and aims for this size. A near view keeps the headset's memory
    // free. But what the game holds on to can be more than that. Then Java cleaned up without a pause,
    // on a core that the game and its chunks needed. So look at what is left after it did, and leave
    // it half as much again, as long as the headset has it.
    private static final long NEAR=1536L<<20,LEFT=850L<<20;
    private static final long[] held=new long[15]; // One for each second.
    private static long allowed=NEAR;
    private static int looks;
    private static void memory(int distance,long now){
        var vm=Runtime.getRuntime();
        long most=vm.maxMemory(),want=NEAR,less=192L<<20;
        if(most<=NEAR) return;
        held[looks++%held.length]=vm.totalMemory()-vm.freeMemory();
        if(distance>16) want=most;
        else{
            boolean arriving=((net.minecraft.class_310)client).field_1687!=null && now-joined<90_000_000_000L;
            if(looks>=held.length || arriving){
                long least=Long.MAX_VALUE;
                for(int i=0;i<Math.min(looks,held.length);i++) least=Math.min(least,held[i]);
                long room=(ClientEntry.free()<<20)+vm.totalMemory()-LEFT;
                long good=arriving?most:least*3/2;
                want=Math.max(NEAR,Math.min(most,Math.min(room,good)))>>25<<25;
                if(room<good) less=64L<<20; // The headset needs it back.
            }
        }
        if(want>allowed?want-allowed<96L<<20 && want<most:allowed-want<less && want>NEAR || want==allowed) return;
        allowed=want;
        try{
            java.lang.management.ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class)
                .setVMOption("SoftMaxHeapSize",Long.toString(want));
        }catch(RuntimeException fixed){System.err.println("VoxyClient memory: "+fixed);}
    }
    // What was on screen, and how long Java compiled meanwhile, for the exported log.
    private static long described,compiled;
    private static void describe(net.minecraft.class_310 game,long now){
        if(now-described<1_000_000_000L) return;
        described=now;
        memory(game.field_1690.method_38521(),now);
        var screen=game.field_1755;
        long total=java.lang.management.ManagementFactory.getCompilationMXBean().getTotalCompilationTime();
        Gles.scene((screen!=null?screen.getClass().getName():game.field_1687!=null?"playing":"loading")+", compiling "+(total-compiled)+" ms/s");
        compiled=total;
    }
    // The headset copy must not disturb the OpenGL state that older versions remember.
    private static final boolean CLASSIC=Boolean.getBoolean("voxy.classic");
    private static void keepState(boolean save){if(CLASSIC) Gles.keepState(save);}
    private static boolean frame(boolean loading){
        keepState(true);
        try{return loading?Gles.loadingFrame():Gles.xrFrame();}
        finally{keepState(false);}
    }
    private static void invoke() throws Throwable {
        try{tick.invoke(client,advance);}
        catch(InvocationTargetException e){throw e.getCause();}
    }
    // First nested tick uses the already located outer poses.
    public static long[] loadingPair() throws Throwable {
        keepState(false);
        try{return loadingPairs();}finally{keepState(true);}
    }
    private static long[] loadingPairs() throws Throwable {
        QuestRenderer.ready=null;
        invoke();
        return takePair();
    }
    public static long[] render(int width,int height,float[] poses,float[] controls) throws Throwable {
        keepState(false);
        long begin=System.nanoTime();
        try{return renderPair(width,height,poses,controls);}finally{keepState(true);sort(System.nanoTime()-begin);}
    }
    private static long[] renderPair(int width,int height,float[] poses,float[] controls) throws Throwable {
        if(!VRState.VR_INITIALIZED && !(loaded || pictures((net.minecraft.class_310)client) && loaded(client))){
            VRState.VR_ENABLED=false;
            invoke();
            return null;
        }
        uploaded=0;rebuilt=false;
        FRAME.locate(width,height,poses);
        QuestRenderer.ready=null;
        VRState.VR_ENABLED=true;
        QuestProvider.controls(controls);
        // Once per join, after the loading screen or demo prompt is dismissed.
        // Opening inventory or returning from pause never renews the request.
        var mc=(net.minecraft.class_310)client;
        if(mc.field_1724==null){
            if(enteredWorld) Gles.worldBoost(false);
            enteredWorld=false;
        }else if(!enteredWorld && mc.field_1755==null){
            enteredWorld=true;
            Gles.worldBoost(true);
        }
        if(!VRState.VR_INITIALIZED){
            // Avoid building a second menu world while the integrated server starts.
            // Restore the preference immediately after Vivecraft initializes.
            var settings=org.vivecraft.client_vr.ClientDataHolderVR.getInstance().vrSettings;
            var previous=settings.menuWorldSelection;
            try{
                settings.menuWorldSelection=org.vivecraft.client_vr.settings.VRSettings.MenuWorld.NONE;
                invoke();
            }finally{settings.menuWorldSelection=previous;}
        }else{
            invoke();
            // The player switched VR off in a menu. Go back to the window.
            if(!VRState.VR_ENABLED && VRState.VR_INITIALIZED){
                Gles.exitVr();
                return null;
            }
        }
        // Vivecraft deliberately delays initialization for one connecting frame.
        if(!VRState.VR_INITIALIZED && VRState.VR_ENABLED) return null;
        if(!VRState.VR_INITIALIZED){
            // Vivecraft already shows its own error screen. Return to the desktop
            // window, where the player can read it, and keep it for Export log.
            java.nio.file.Files.writeString(java.nio.file.Path.of("openxr.log"),"\nVivecraft did not start: "+failure(mc.field_1755)+"\n",
                java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
            QuestProvider.clearControls();
            FRAME.invalidate();
            Gles.exitVr();
            return null;
        }
        return takePair();
    }
    private static String failure(Object screen){
        try{
            var field=screen.getClass().getDeclaredField("error");
            field.setAccessible(true);
            String text=((net.minecraft.class_2561)field.get(screen)).getString();
            return text.substring(0,Math.min(1500,text.length()));
        }catch(ReflectiveOperationException | RuntimeException e){return "see latest.log";}
    }
    private static long[] takePair(){
        var renderer=QuestRenderer.ready;
        if(renderer==null) return null;
        QuestRenderer.ready=null;
        return renderer.textures();
    }
}
