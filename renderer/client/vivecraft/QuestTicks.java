package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.QuestLoop;
import java.util.List;
import net.minecraft.*;

/**
 * Shortcuts for a crowd of dropped items and particles. Minecraft asks every one of them for
 * the shapes around it, 20 times a second, although nearly all fly through air. The answers
 * stay exactly the same.
 */
public final class QuestTicks {
    private static final boolean OFF=Boolean.getBoolean("voxy.fullTicks");
    // The blocks a shape can reach into another from: fences and the like.
    private static boolean solid(class_2680 state,class_1922 level,class_2338 at,int edges,class_238 way,boolean simple){
        if(state.method_26215()) return false;
        if(edges==1 && !state.method_26209()) return false;
        if(edges==2 && !state.method_27852(class_2246.field_10008)) return false;
        if(state.method_26204().method_9543()) return true;
        if(!simple && !state.method_26227().method_15769()) return true; // A strider walks on lava.
        var shape=state.method_26220(level,at);
        int x=at.method_10263(),y=at.method_10264(),z=at.method_10260();
        return shape==class_259.method_1077()?way.method_1003(x,y,z,x+1.,y+1.,z+1.):!shape.method_1110();
    }
    private static int low(double v){return class_3532.method_15357(v-1.0E-7)-1;}
    private static int high(double v){return class_3532.method_15357(v+1.0E-7)+1;}
    /** True when nothing in the way can stop this box. The cells are those Minecraft looks at. */
    public static boolean free(class_1297 entity,class_243 by,class_238 box,class_1937 level,List<class_265> others){
        if(!others.isEmpty() || !ours(level)) return false;
        var swept=box.method_18804(by);
        int x0=low(swept.field_1323),x1=high(swept.field_1320),y0=low(swept.field_1322),y1=high(swept.field_1325),z0=low(swept.field_1321),z1=high(swept.field_1324);
        if((long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>200) return false;
        if(entity!=null && level.method_8621().method_39459(entity,swept)) return false;
        var at=new class_2338.class_2339();
        boolean simple=entity==null || entity.getClass()==class_1542.class;
        for(int cx=x0>>4;cx<=x1>>4;cx++) for(int cz=z0>>4;cz<=z1>>4;cz++){
            var view=level.method_22338(cx,cz);
            if(view==null) continue;
            if(!(view instanceof class_2791 chunk)) return false;
            var sections=chunk.method_12006();
            for(int cy=y0>>4;cy<=y1>>4;cy++){
                int index=level.method_31602(cy<<4);
                if(index<0 || index>=sections.length) continue;
                var section=sections[index];
                if(section==null || section.method_38292()) continue;
                for(int y=Math.max(y0,cy<<4),yn=Math.min(y1,(cy<<4)+15);y<=yn;y++)
                    for(int z=Math.max(z0,cz<<4),zn=Math.min(z1,(cz<<4)+15);z<=zn;z++)
                        for(int x=Math.max(x0,cx<<4),xn=Math.min(x1,(cx<<4)+15);x<=xn;x++){
                            int edges=(x==x0 || x==x1?1:0)+(y==y0 || y==y1?1:0)+(z==z0 || z==z1?1:0);
                            if(edges!=3 && solid(section.method_12254(x&15,y&15,z&15),level,at.method_10103(x,y,z),edges,swept,simple)) return false;
                        }
            }
        }
        return true;
    }

    // The player's own world on its thread, or that of the server on the same chip on its.
    private static boolean ours(class_1937 level){
        if(OFF) return false;
        if(level.method_8608()) return class_310.method_1551().method_18854();
        var server=level.method_8503();
        return server!=null && server.method_18854();
    }
    /** True when the box holds only air, or with fluids only things without water or lava. */
    private static boolean nothing(class_1937 level,double ax,double ay,double az,double bx,double by,double bz,boolean fluids){
        int x0=class_3532.method_15357(ax),x1=class_3532.method_15357(bx),y0=class_3532.method_15357(ay),y1=class_3532.method_15357(by),z0=class_3532.method_15357(az),z1=class_3532.method_15357(bz);
        if((long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>100) return false;
        for(int cx=x0>>4;cx<=x1>>4;cx++) for(int cz=z0>>4;cz<=z1>>4;cz++){
            if(!(level.method_22338(cx,cz) instanceof class_2791 chunk)) return false;
            var sections=chunk.method_12006();
            for(int cy=y0>>4;cy<=y1>>4;cy++){
                int index=level.method_31602(cy<<4);
                if(index<0 || index>=sections.length) continue;
                var section=sections[index];
                if(section==null || section.method_38292()) continue;
                for(int y=Math.max(y0,cy<<4),yn=Math.min(y1,(cy<<4)+15);y<=yn;y++)
                    for(int z=Math.max(z0,cz<<4),zn=Math.min(z1,(cz<<4)+15);z<=zn;z++)
                        for(int x=Math.max(x0,cx<<4),xn=Math.min(x1,(cx<<4)+15);x<=xn;x++){
                            var state=section.method_12254(x&15,y&15,z&15);
                            if(fluids?!state.method_26227().method_15769():!state.method_26215()) return false;
                        }
            }
        }
        return true;
    }
    /** Not in water or lava. */
    public static boolean dry(class_1297 entity){
        if(!ours(entity.method_73183())) return false;
        var b=entity.method_5829();
        return nothing(entity.method_73183(),b.field_1323,b.field_1322,b.field_1321,b.field_1320,b.field_1325,b.field_1324,true);
    }
    // A step of a move, with its two ends. The class is not public.
    private static java.lang.invoke.MethodHandle from,to;
    /** Went through no block that could do something to it, like fire or cobweb. */
    public static boolean untouched(class_1297 entity,List<?> moves){
        if(!ours(entity.method_73183())) return false;
        if(from==null) try{
            var type=Class.forName("net.minecraft.class_1297$class_10365",false,class_1297.class.getClassLoader());
            var as=java.lang.invoke.MethodType.methodType(class_243.class,Object.class);
            var a=type.getDeclaredMethod("comp_3321");var z=type.getDeclaredMethod("comp_3322");
            a.setAccessible(true);z.setAccessible(true);
            to=java.lang.invoke.MethodHandles.lookup().unreflect(z).asType(as);
            from=java.lang.invoke.MethodHandles.lookup().unreflect(a).asType(as);
        }catch(ReflectiveOperationException e){return false;}
        var b=entity.method_5829();
        var at=entity.method_73189();
        double ax=0,ay=0,az=0,bx=0,by=0,bz=0;
        for(var move:moves) for(int i=0;i<2;i++){
            class_243 p;
            try{p=(class_243)(i==0?from:to).invokeExact((Object)move);}catch(Throwable e){return false;}
            double x=p.field_1352-at.field_1352,y=p.field_1351-at.field_1351,z=p.field_1350-at.field_1350;
            ax=Math.min(ax,x);bx=Math.max(bx,x);ay=Math.min(ay,y);by=Math.max(by,y);az=Math.min(az,z);bz=Math.max(bz,z);
        }
        return nothing(entity.method_73183(),b.field_1323+ax,b.field_1322+ay,b.field_1321+az,b.field_1320+bx,b.field_1325+by,b.field_1324+bz,false);
    }

    // Twenty times a second one frame had to move everything there is. A crowd of dropped items
    // and the particles are moved in the frames that follow instead. Until its turn a thing is
    // drawn a little further along the way it was going.
    private static final java.util.ArrayDeque<class_1297> waiting=new java.util.ArrayDeque<>();
    private static final java.util.Set<class_1297> late=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static final int CROWD=64;
    private static class_638 waitingIn;
    private static class_702 particlesDue;
    private static boolean itemsDrawn,particlesDrawn,catchingUp;
    private static int items,lastItems,mobs,lastMobs;
    private static final int HERD=6;
    private static final boolean ALL_MOBS=Boolean.getBoolean("voxy.mobsAtOnce");
    private static int turns,lastTurns=1; // Frames between two steps that had time for this.
    private static boolean herd; // Some of those that wait are mobs.
    private static long herdTime,herdSpent; // What all of them took the last time, and so far.
    private static long particleTime;
    /** True when this entity gets its tick in a later frame. */
    public static boolean later(class_638 level,class_1297 entity){
        if(OFF || catchingUp) return false;
        // Animals and monsters as well. Each does much more in its step than an item.
        boolean mob=entity instanceof class_1308;
        if(!mob && entity.getClass()!=class_1542.class && entity.getClass()!=class_1303.class) return false;
        if(mob){
            mobs++;
            if(ALL_MOBS || !itemsDrawn || lastMobs<HERD || !QuestLoop.smooth() || entity.method_5765() || !entity.method_5685().isEmpty()) return false;
            waitingIn=level;waiting.add(entity);late.add(entity);herd=true;
            return true;
        }
        items++;
        if(!itemsDrawn || lastItems<CROWD || !QuestLoop.smooth() || !entity.method_5685().isEmpty()) return false;
        waitingIn=level;waiting.add(entity);late.add(entity);
        return true;
    }
    public static void particles(class_702 engine){
        if(!OFF && particlesDrawn && particleTime>700_000L && QuestLoop.smooth()) particlesDue=engine;
        else move(engine);
    }
    // Bubbles, falling leaves and the like: 1,300 blocks around the player are asked for them.
    private static class_638 surroundingsOf;
    private static int sx,sy,sz;
    public static void surroundings(class_638 level,int x,int y,int z){
        if(OFF || !QuestLoop.smooth()){level.method_2941(x,y,z);return;}
        surroundingsOf=level;sx=x;sy=y;sz=z;
    }
    private static void surroundings(){
        var level=surroundingsOf;
        surroundingsOf=null;
        if(level!=null && class_310.method_1551().field_1687==level) level.method_2941(sx,sy,sz);
    }
    private static void move(class_702 engine){
        particlesDue=null;
        long start=System.nanoTime();
        engine.method_3057();
        particleTime=System.nanoTime()-start;
    }
    /** The player was among the things drawn. */
    static boolean self;
    /** How far along its way to draw something. */
    public static float part(class_1297 entity,float partial){
        itemsDrawn=true;
        if(entity instanceof class_746) self=true;
        return !late.isEmpty() && late.contains(entity)?partial+1:partial;
    }
    public static float particlePart(float partial){
        particlesDrawn=true;
        return particlesDue!=null?partial+1:partial;
    }
    // The step of a mod that does not have to happen in the same frame. It gets one of its own.
    private static Runnable step;
    public static boolean later(Runnable own){
        if(OFF || !QuestLoop.smooth()) return false;
        step=own;
        return true;
    }
    private static boolean step(){
        var own=step;
        step=null;
        if(own!=null) own.run();
        return own!=null;
    }
    /** Before the next tick everything has to be done. */
    public static void tick(){
        step();
        surroundings();
        catchUp(Long.MAX_VALUE);
        QuestLoop.ticked();
        lastItems=items;items=0;
        lastMobs=mobs;mobs=0;
        if(herdSpent>0) herdTime=herdSpent;
        herdSpent=0;
        // The last turn was in the frame of this step, which has enough to do. Its share goes to the others.
        lastTurns=Math.max(1,turns-1);turns=0;
    }
    public static void catchUp(long budget){
        if(budget!=Long.MAX_VALUE && step()) return;
        if(budget!=Long.MAX_VALUE) turns++;
        // In a frame of its own when something else waits as well.
        if(surroundingsOf!=null && budget!=Long.MAX_VALUE && particlesDue==null && waiting.isEmpty()){surroundings();return;}
        if(particlesDue!=null) move(particlesDue);
        if(waiting.isEmpty()) return;
        long start=System.nanoTime();
        // The same share for each frame until the one with the next step, so that all of them take about
        // as long. A little more, as nothing may be left by then.
        if(herd && budget!=Long.MAX_VALUE) budget=Math.min(budget,Math.max(300_000L,herdTime*5/4/Math.min(5,lastTurns)));
        int check=herd?1:15;
        if(class_310.method_1551().field_1687!=waitingIn) waiting.clear();
        catchingUp=true;
        try{
            for(class_1297 next;(next=waiting.poll())!=null;){
                late.remove(next);
                if(!next.method_31481() && !next.method_5765()) waitingIn.method_18472(waitingIn::method_18646,next);
                if((waiting.size()&check)==0 && System.nanoTime()-start>budget) return;
            }
            late.clear();waitingIn=null;herd=false;
        }finally{
            catchingUp=false;
            if(herd || check==1) herdSpent+=System.nanoTime()-start;
        }
    }

    // Only boats, shulkers and a few others stop anything. Mostly there are none, and still
    // every item looked through all its neighbours for one.
    private static final ClassValue<Boolean> STOPS=new ClassValue<>(){
        @Override protected Boolean computeValue(Class<?> type){return own(type,"method_30948");}
    },CHOOSY=new ClassValue<>(){
        @Override protected Boolean computeValue(Class<?> type){return own(type,"method_30949");}
    };
    private static boolean own(Class<?> type,String method){
        for(Class<?> c=type;c!=null && c!=class_1297.class;c=c.getSuperclass())
            try{c.getDeclaredMethod(method,class_1297.class);return true;}catch(NoSuchMethodException inherited){}
        return false;
    }
    private static long counted=-1;
    private static Object world;
    private static boolean any;
    public static List<class_265> others(class_1937 level,class_1297 entity,class_238 box){
        if(OFF || !(level instanceof class_638 client) || !class_310.method_1551().method_18854() || CHOOSY.get(entity.getClass()))
            return level.method_20743(entity,box);
        long now=level.method_75260();
        if(counted!=now || world!=level){
            counted=now;world=level;any=false;
            for(var e:client.method_18112()) if(STOPS.get(e.getClass())){any=true;break;}
        }
        return any?level.method_20743(entity,box):List.of();
    }
    static{QuestLoop.postponed=QuestTicks::catchUp;}
}
