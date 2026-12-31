package dev.voxyquest.vivecraft;

import java.util.AbstractList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import net.minecraft.class_156;
import net.minecraft.class_1923;

/**
 * Each time a world opens, the game looks for the places of its 128 strongholds. It knows roughly
 * where each one is, and then tries thousands of places around that for the right biome. That kept
 * all the threads that make chunks busy, and no new chunk could begin before the last was found.
 * A chunk only needs to know about those near it. The result is the same: each search has random
 * numbers of its own, from before.
 */
public final class Strongholds {
    /** The search goes 112 blocks far, from the middle of the chunk. */
    private static final int NEAR=9;
    private static final long LATER=120_000;
    private Strongholds(){}

    private static final class Place extends CompletableFuture<Object> {
        final Supplier<?> search;
        final Executor threads;
        final int x,z;
        private boolean begun;
        Place(Supplier<?> search,Executor threads,int x,int z){this.search=search;this.threads=threads;this.x=x;this.z=z;}
        /** Whoever comes first does it, and the others wait. */
        void find(){
            synchronized(this){
                if(begun) return;
                begun=true;
            }
            try{complete(search.get());}catch(Throwable e){completeExceptionally(e);}
        }
        Object found(){find();return join();}
    }
    public static CompletableFuture<?> one(Supplier<?> search,Executor threads,int x,int z){return new Place(search,threads,x,z);}

    @SuppressWarnings({"unchecked","rawtypes"}) public static CompletableFuture<?> all(List places){
        for(Object place:places) if(!(place instanceof Place)) return class_156.method_33791(places); // A mod has changed something.
        return CompletableFuture.completedFuture(new Rings((List<Place>)places));
    }
    private static final class Rings extends AbstractList<Object> {
        private final List<Place> places;
        private boolean everything;
        Rings(List<Place> places){
            this.places=List.copyOf(places);
            // The first eye of ender asks for all of them. Find them later, one after the other.
            var world=new java.lang.ref.WeakReference<>(this);
            var thread=new Thread(()->{
                try{
                    Thread.sleep(LATER);
                    for(int i=0;;i++){
                        var rings=world.get();
                        if(rings==null || i==rings.places.size()) return;
                        rings.places.get(i).find();
                        rings=null;
                        Thread.sleep(200);
                    }
                }catch(InterruptedException stop){}
            },"Strongholds"); // Behind everything else, see threads.h.
            thread.setDaemon(true);
            thread.start();
        }
        @Override public int size(){return places.size();}
        @Override public boolean contains(Object wanted){
            if(!(wanted instanceof class_1923 chunk)) return false;
            for(var place:places)
                if(Math.abs(place.x-chunk.field_9181)<=NEAR && Math.abs(place.z-chunk.field_9180)<=NEAR && chunk.equals(place.found())) return true;
            return false;
        }
        /** Somebody goes through them, for an eye of ender or /locate. Then all threads help. */
        @Override public Object get(int index){
            boolean first;
            synchronized(this){first=!everything;everything=true;}
            if(first) for(var place:places) place.threads.execute(place::find);
            return places.get(index).found();
        }
    }
}
