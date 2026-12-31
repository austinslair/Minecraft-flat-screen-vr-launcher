package dev.voxyquest.vivecraft;

import net.minecraft.class_2338;
import net.minecraft.class_2680;
import net.minecraft.class_5819;
import net.minecraft.class_6350;
import net.minecraft.class_6568;
import net.minecraft.class_6574;

/**
 * For every block of air in a new chunk the game looks for the three nearest of twelve points,
 * each with a water level of its own, and works out how the water of one keeps out the other's.
 * That was a sixth of the work of making a chunk, and more than half of it for the open sky.
 * High above the ground all twelve points have the level of the sea. Where that is so, and the
 * block is above the sea, the answer can only be air. Whether it is so only depends on the twelve,
 * which are the same for a group of 16 x 12 x 16 blocks.
 */
public final class OpenSky {
    private static final Object NO=new Object();
    private OpenSky(){}
    /** Null when the game has to look for itself. The arrays belong to the game, and hold what it would find. */
    public static class_2680 at(Object[] groups,long[] points,class_6574 random,class_6350.class_6565 fluids,class_6568 noise,
                                int minX,int minY,int minZ,int sizeX,int sizeZ,int x,int y,int z){
        var level=fluids.computeFluid(x,y,z);
        var block=level.method_38318(y);
        if(!block.method_26215()) return null;
        int gx=Math.floorDiv(x-5,16),gy=Math.floorDiv(y+1,12),gz=Math.floorDiv(z-5,16);
        int group=((gy-minY)*sizeZ+gz-minZ)*sizeX+gx-minX;
        Object known=groups[group];
        if(known==null) groups[group]=known=level(points,random,fluids,noise,minX,minY,minZ,sizeX,sizeZ,gx,gy,gz);
        return known==level?block:null;
    }
    private static Object level(long[] points,class_6574 random,class_6350.class_6565 fluids,class_6568 noise,
                                int minX,int minY,int minZ,int sizeX,int sizeZ,int gx,int gy,int gz){
        Object same=null;
        for(int y=gy-1;y<=gy+1;y++) for(int x=gx;x<=gx+1;x++) for(int z=gz;z<=gz+1;z++){ // The lowest first. They say no most often.
            int index=((y-minY)*sizeZ+z-minZ)*sizeX+x-minX;
            long point=points[index];
            if(point==Long.MAX_VALUE){
                class_5819 r=random.method_38418(x,y,z);
                points[index]=point=class_2338.method_10064(x*16+r.method_43048(10),y*12+r.method_43048(9),z*16+r.method_43048(10));
            }
            int px=class_2338.method_10061(point),py=class_2338.method_10071(point),pz=class_2338.method_10083(point);
            if(py-12<=noise.method_39900(px,pz)+8) return NO; // The ground is near. The game looks at more than this.
            Object level=fluids.computeFluid(px,py,pz);
            if(same==null) same=level;
            else if(same!=level) return NO;
        }
        return same;
    }
}
