package dev.voxyquest.runtime;

import java.io.*;
import java.nio.file.*;
import java.util.Properties;
import java.lang.reflect.Method;

/** Minecraft Java 1.21.11 Overworld base columns before decorations or structures. */
final class Overworld {
    private final Properties names;
    private final Object generator, heights, random;
    private final Method column, block, air, type;
    private static final int SIZE = 48;
    private static final long SEED = 12345L;

    private Class<?> cls(String name) throws Exception {
        return Class.forName(names.getProperty(name));
    }

    Overworld(Properties names) throws Exception {
        this.names = names;
        Object lookup = cls("VanillaRegistries").getMethod("a").invoke(null);
        Object dimensions = cls("WorldPresets").getMethod("a",cls("HolderLookup$Provider")).invoke(null,lookup);
        generator = cls("WorldDimensions").getMethod("a").invoke(dimensions);
        Class<?> level = cls("LevelHeightAccessor"), state = cls("RandomState");
        heights = level.getMethod("e",int.class,int.class).invoke(null,-64,384);
        Object settings = cls("NoiseGeneratorSettings").getField("c").get(null);
        random = state.getMethod("a",cls("HolderGetter$Provider"),cls("ResourceKey"),long.class)
                .invoke(null,lookup,settings,SEED);
        column = cls("ChunkGenerator").getMethod("a",int.class,int.class,level,state);
        block = cls("NoiseColumn").getMethod("a",int.class);
        air = cls("BlockBehaviour$BlockStateBase").getMethod("l");
        type = cls("BlockBehaviour$BlockStateBase").getMethod("b");
    }

    private int surface(int x,int z) throws Exception {
        Object cells = column.invoke(generator,x,z,heights,random);
        for(int y=319;y>=-64;y--) {
            Object state = block.invoke(cells,y);
            if(!(boolean)air.invoke(state)) {
                String material=type.invoke(state).toString();
                return ((y+64)<<1) | (material.contains("minecraft:water") ? 1 : 0);
            }
        }
        throw new IOException("Empty column at "+x+","+z);
    }

    void generate() throws Exception {
        // Choose a varied region using sparse samples from this same seed.
        int originX=0,originZ=0,best=-1;
        for(int z=-192;z<=192;z+=96) for(int x=-192;x<=192;x+=96) {
            int lo=320,hi=-64,water=0;
            for(int j=0;j<=40;j+=20) for(int i=0;i<=40;i+=20) {
                int sample=surface(x+i,z+j);
                int y=(sample>>1)-64;
                lo=Math.min(lo,y);
                hi=Math.max(hi,y);
                water+=sample&1;
            }
            int score=Math.min(hi-lo,24)+(water>0 && water<6 ? 25 : 0);
            if(score>best) {best=score;originX=x;originZ=z;}
        }
        int lo=320,hi=-64,water=0;
        try(var out=new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(Path.of("terrain.bin"))))) {
            out.writeInt(SIZE);
            out.writeLong(SEED);
            out.writeInt(originX);
            out.writeInt(originZ);
            for(int z=0;z<SIZE;z++) for(int x=0;x<SIZE;x++) {
                int sample=surface(originX+x,originZ+z);
                int y=(sample>>1)-64;
                lo=Math.min(lo,y);
                hi=Math.max(hi,y);
                water+=sample&1;
                out.writeShort(sample);
            }
        }
        if(hi<=lo) throw new IOException("No terrain variation");
        System.out.printf("Overworld x=%d z=%d y=%d..%d water=%d%n",originX,originZ,lo,hi,water);
    }
}
