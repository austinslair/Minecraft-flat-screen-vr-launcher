package dev.voxyquest.runtime;

import java.util.AbstractList;
import java.util.List;

/**
 * One terrain layer as plain arrays. Minecraft makes seven objects for each chunk section
 * and eye. At 16 chunks that was most of the garbage of a frame. The renderer reads the
 * arrays, and anything else can still use this as the usual list of draws.
 */
public abstract class SectionDraws<T> extends AbstractList<T> {
    public Object[] vertices=new Object[256],indices=new Object[256],types=new Object[256];
    public int[] counts=new int[256];
    /** Block position and visibility of each section, four numbers each. */
    public int[] values=new int[1024];
    public int length;
    public boolean reversed;

    protected void add(Object vertex,Object index,Object type,int count,int x,int y,int z,int visibility){
        int n=length++;
        if(n==counts.length){
            int size=n*2;
            vertices=java.util.Arrays.copyOf(vertices,size);
            indices=java.util.Arrays.copyOf(indices,size);
            types=java.util.Arrays.copyOf(types,size);
            counts=java.util.Arrays.copyOf(counts,size);
            values=java.util.Arrays.copyOf(values,size*4);
        }
        vertices[n]=vertex;indices[n]=index;types[n]=type;counts[n]=count;
        n*=4;
        values[n]=x;values[n+1]=y;values[n+2]=z;values[n+3]=visibility;
    }
    /** Do not keep closed buffers alive through a reused list. */
    protected void reset(){
        java.util.Arrays.fill(vertices,0,length,null);
        java.util.Arrays.fill(indices,0,length,null);
        length=0;
        reversed=false;
    }
    protected abstract T draw(int i);
    @Override public T get(int i){
        java.util.Objects.checkIndex(i,length);
        return draw(reversed?length-1-i:i);
    }
    @Override public int size(){return length;}
    @Override public List<T> reversed(){reversed=!reversed;return this;}
}
