package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.Classic;
import net.minecraft.class_276;

/** Vivecraft draws the eyes into these OpenGL textures by itself. */
final class QuestEyes {
    static void create(int[] ids,int width,int height){
        for(int i=0;i<2;i++) ids[i]=Classic.eye(width,height);
    }
    static long pack(class_276 target){
        return ((long)target.method_30277()<<32)|((long)target.field_1482<<16)|target.field_1481;
    }
}
