package dev.voxyquest.vivecraft;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import net.minecraft.class_4604;
import net.minecraft.class_846;
import org.joml.FrustumIntersection;

/**
 * Each time the head turns by two degrees, the game asks of every chunk section around the player
 * whether it is in view. That is up to 26000 at 16 chunks, all over the memory. Since 1.21.2 it
 * asks for whole groups first. This does the same for the versions before: groups of 4 x 4 x 4
 * sections, and only those at the edge of the view section by section. The result is the same
 * list in the same order. Render thread only.
 *
 * Vivecraft makes the game ask again in every frame. The first answer here has some room around
 * the view, and stays until the view leaves that room. classic.h leaves out what is not in view.
 */
public final class Visible {
    private static final boolean EACH=Boolean.getBoolean("voxy.eachSection");
    private static final int OUTSIDE=0,EDGE=1,INSIDE=2;
    /** What is known of the sections that one search found. */
    private static final class Found {
        LinkedHashSet<?> all; // The game makes a new one for each search, and may add to it.
        int size,groups;
        Object[] entries=new Object[0];
        int[] at=new int[0],group=new int[0],corners=new int[0]; // x, y and z of each section, and of each group.
        final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap numbers=new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        void forget(LinkedHashSet<?> all){
            java.util.Arrays.fill(entries,0,size,null);
            this.all=all;size=groups=0;
            numbers.clear();
        }
        /** What came since the last time is at the end. */
        void learn(LinkedHashSet<?> all) throws Throwable {
            int total=all.size(),more=total-size;
            if(entries.length<total){
                int room=Math.max(4096,total*3/2);
                entries=java.util.Arrays.copyOf(entries,room);
                at=java.util.Arrays.copyOf(at,room*3);
                group=java.util.Arrays.copyOf(group,room);
            }
            if(size==0) for(Object one:all) add(one,size++);
            else{
                var last=all.reversed().iterator();
                for(int i=total-1;i>=total-more;i--) add(last.next(),i);
                size=total;
            }
        }
        void add(Object entry,int i) throws Throwable {
            var kind=sort;
            if(kind==null || kind.type!=entry.getClass()) sort=kind=new Kind(entry.getClass());
            var place=((class_846.class_851)kind.section.invokeExact(entry)).method_3670();
            int x=place.method_10263(),y=place.method_10264(),z=place.method_10260();
            entries[i]=entry;
            at[i*3]=x;at[i*3+1]=y;at[i*3+2]=z;
            long key=(long)(x>>6)&0x3fffffL|((long)(z>>6)&0x3fffffL)<<22|((long)(y>>6)&0xfffffL)<<44;
            int number=numbers.getOrDefault(key,-1);
            if(number<0){
                numbers.put(key,number=groups++);
                if(corners.length<groups*3) corners=java.util.Arrays.copyOf(corners,Math.max(1536,groups*6));
                corners[number*3]=x>>6<<6;corners[number*3+1]=y>>6<<6;corners[number*3+2]=z>>6<<6;
            }
            group[i]=number;
        }
    }
    private static final class Kind {
        final Class<?> type;
        final MethodHandle section;
        Kind(Class<?> type) throws Throwable {
            this.type=type;
            MethodHandle found=null;
            for(var field:type.getDeclaredFields()) if(field.getType()==class_846.class_851.class)
                found=MethodHandles.privateLookupIn(type,MethodHandles.lookup()).unreflectGetter(field).asType(MethodType.methodType(class_846.class_851.class,Object.class));
            section=found;
        }
    }
    private static volatile Kind sort;
    private static Found now=new Found();
    private static final java.util.concurrent.atomic.AtomicReference<Found> coming=new java.util.concurrent.atomic.AtomicReference<>(),spare=new java.util.concurrent.atomic.AtomicReference<>();
    private static byte[] state=new byte[0];
    /**
     * After a search, on the thread that did it and before the game gets the result. Going through
     * all of these took the game's own thread a millisecond or more, several times a second.
     */
    public static void searched(LinkedHashSet<?> all){
        if(EACH || net.minecraft.class_310.method_1551().method_18854()) return;
        var one=spare.getAndSet(null);
        if(one==null) one=new Found();
        try{one.forget(all);one.learn(all);}catch(Throwable unknown){return;}
        coming.set(one);
    }
    private static final FrustumIntersection view=new FrustumIntersection();
    private static final double[] eye=new double[3];
    private Visible(){}

    private static final boolean AGAIN=Boolean.getBoolean("voxy.searchEachFrame");
    private static final org.joml.Matrix4f kept=new org.joml.Matrix4f();
    private static final double[] from=new double[3];
    private static java.util.List<?> pending,list; // The one to fill now, and the last one that was filled here.
    private static int listed;
    private static float margin; // Blocks around each section.
    private static Boolean ready;
    /** Another list, or the same one with other sections in it. */
    static int version;
    /** In place of emptying the list, which may stay as it is. */
    public static void empty(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> sections){
        if(ready==null) ready=Boolean.getBoolean("voxy.visible") && !AGAIN; // Set where the list is filled.
        if(ready) pending=sections;
        else{sections.clear();version++;}
    }
    private static boolean stays(LinkedHashSet<?> all,class_4604 frustum){
        if(list!=pending || all!=now.all || all.size()!=now.size || pending.size()!=listed || margin==0) return false;
        for(int i=0;i<3;i++) if(Math.abs(eye[i]-from[i])>margin) return false;
        return QuestCull.holds(kept,frustum);
    }
    /** Set when the sections that come out need no further question. */
    private static boolean sure;
    public static Iterator<?> iterator(LinkedHashSet<?> all,class_4604 frustum){
        var sections=pending;
        sure=false;
        try{
            boolean usable=!EACH && !all.isEmpty() && QuestCull.view(frustum,view,eye);
            if(usable && sections!=null && stays(all,frustum)) return Collections.emptyIterator();
            if(sections!=null){sections.clear();version++;}
            list=null;margin=0;
            if(!usable) return all.iterator();
            if(all!=now.all){
                var next=coming.getAndSet(null);
                if(next!=null){
                    // One that is not the game's yet, or no longer, is of no use here.
                    if(next.all==all){var old=now;now=next;old.forget(null);spare.set(old);}
                    else if(!coming.compareAndSet(null,next)) spare.set(next);
                }
            }
            if(all!=now.all || all.size()<now.size) now.forget(all);
            if(all.size()!=now.size) now.learn(all);
            if(sections!=null && dev.voxyquest.runtime.QuestLoop.smooth() && QuestCull.wide(frustum,kept)){
                view.set(kept);
                System.arraycopy(eye,0,from,0,3);
                margin=1;
                list=sections;
            }
        }catch(Throwable unknown){
            if(sections!=null) sections.clear();
            now.forget(null);list=null;margin=0;
            return all.iterator();
        }finally{pending=null;}
        var of=now;
        int groups=of.groups,size=of.size;
        if(state.length<groups) state=new byte[groups*2];
        for(int g=0;g<groups;g++){
            float x=(float)(of.corners[g*3]-eye[0]),y=(float)(of.corners[g*3+1]-eye[1]),z=(float)(of.corners[g*3+2]-eye[2]);
            int found=view.intersectAab(x-margin,y-margin,z-margin,x+64+margin,y+64+margin,z+64+margin);
            state[g]=(byte)(found==FrustumIntersection.INSIDE?INSIDE:found==FrustumIntersection.INTERSECT?EDGE:OUTSIDE);
        }
        sure=true;
        return new Iterator<Object>(){
            private int next=find(of,0),count;
            public boolean hasNext(){
                if(next<size) return true;
                listed=count;
                return false;
            }
            public Object next(){
                if(next>=size) throw new java.util.NoSuchElementException();
                Object one=of.entries[next];
                next=find(of,next+1);
                count++;
                return one;
            }
        };
    }
    private static int find(Found of,int i){
        int size=of.size;
        int[] at=of.at,group=of.group;
        for(;i<size;i++){
            int s=state[group[i]];
            if(s==INSIDE) return i;
            if(s==OUTSIDE) continue;
            float x=(float)(at[i*3]-eye[0]),y=(float)(at[i*3+1]-eye[1]),z=(float)(at[i*3+2]-eye[2]);
            if(view.testAab(x-margin,y-margin,z-margin,(float)(at[i*3]+16-eye[0])+margin,(float)(at[i*3+1]+16-eye[1])+margin,(float)(at[i*3+2]+16-eye[2])+margin)) return i;
        }
        return i;
    }
    /** In place of the game's question about one section. */
    public static boolean test(class_4604 frustum,class_846.class_851 one){
        return sure || frustum.method_23093(one.method_40051());
    }
    // For each eye of each frame the game also asks all sections in view whether they have to be
    // built again. That is so once one of them was marked, or another one came into view.
    private static int marks,asked=-1,askedOf=-1;
    private static Object askedFrom;
    private static boolean touched; // By the player. That does not wait.
    public static void mark(boolean byPlayer){marks++;touched|=byPlayer;}
    /**
     * Only the sections that have to be built, until there is enough for this frame. The game went
     * through all of them, and noted the place of each, while new land came in.
     */
    private static final class Unbuilt implements it.unimi.dsi.fastutil.objects.ObjectListIterator<Object> {
        private final it.unimi.dsi.fastutil.objects.ObjectArrayList<?> sections;
        private int at;
        private Object next;
        Unbuilt(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> sections){this.sections=sections;}
        @Override public boolean hasNext(){
            if(next!=null) return true;
            for(int n=sections.size();at<n;){
                if(!touched && dev.voxyquest.runtime.QuestLoop.enough()){
                    dev.voxyquest.runtime.QuestLoop.unbuilt=true; // Go on in the next frame.
                    return false;
                }
                Object one=sections.get(at++);
                if(QuestSections.section(one).method_3672()){next=one;return true;}
            }
            touched=false;
            return false;
        }
        @Override public Object next(){
            if(!hasNext()) throw new java.util.NoSuchElementException();
            Object one=next;
            next=null;
            return one;
        }
        @Override public boolean hasPrevious(){return false;}
        @Override public Object previous(){throw new java.util.NoSuchElementException();}
        @Override public int nextIndex(){return at;}
        @Override public int previousIndex(){return at-1;}
    }
    public static it.unimi.dsi.fastutil.objects.ObjectListIterator<?> unbuilt(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> sections){
        if(ready!=null && ready && askedFrom==sections && asked==marks && askedOf==version && !dev.voxyquest.runtime.QuestLoop.unbuilt)
            return it.unimi.dsi.fastutil.objects.ObjectIterators.EMPTY_ITERATOR;
        askedFrom=sections;asked=marks;askedOf=version;
        dev.voxyquest.runtime.QuestLoop.unbuilt=false;
        return ready!=null && ready?new Unbuilt(sections):sections.iterator();
    }
    // And whether there are chests, signs and such in them. That stays until one gets another mesh.
    private static final it.unimi.dsi.fastutil.objects.ObjectArrayList<Object> furnished=new it.unimi.dsi.fastutil.objects.ObjectArrayList<>();
    private static int lookedAt=-1,lookedOf;
    private static Object lookedIn;
    @SuppressWarnings({"unchecked","rawtypes"})
    public static it.unimi.dsi.fastutil.objects.ObjectListIterator<?> furnished(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> sections){
        int now=dev.voxyquest.runtime.QuestLoop.meshes(); // Asked first. One that comes meanwhile counts next time.
        if(ready==null || !ready) return sections.iterator();
        if(now==0 || lookedAt!=now || lookedOf!=version || lookedIn!=sections){
            furnished.clear();
            for(int i=0,n=sections.size();i<n;i++){
                Object one=sections.get(i);
                if(!QuestSections.section(one).method_3677().method_3642().isEmpty()) furnished.add(one);
            }
            lookedAt=now;lookedOf=version;lookedIn=sections;
        }
        return furnished.iterator();
    }
}
