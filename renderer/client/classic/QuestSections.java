package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.Gles;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterators;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;
import net.minecraft.*;

/**
 * Draws a whole layer of chunk sections at once where Minecraft, until 1.21.4, has a buffer
 * and several OpenGL calls for each of them. classic.h keeps the data.
 */
public final class QuestSections {
    // VivecraftHooks adds these to a vertex buffer: what it holds, and where that is.
    private static final VarHandle KIND=field("voxyKind"),MESH=field("voxyMesh"),INDEX=field("voxyIndex"),AREA=field("voxyArea");
    private static final float PIXELS=Float.parseFloat(System.getProperty("voxy.leafPixels","11"))*(Boolean.getBoolean("voxy.allDetail")?-1:1);
    private static boolean on=KIND!=null && !Boolean.getBoolean("voxy.separateSections") && class_290.field_1590.method_1362()==32
        && QuestSections.class.getResource("/net/irisshaders/iris/Iris.class")==null && QuestSections.class.getResource("/net/coderbot/iris/Iris.class")==null;
    private static final class_1921[] LAYERS=class_1921.method_22720().toArray(new class_1921[0]);
    private static final int HOLES=4;
    private static final int[] KINDS=new int[LAYERS.length];
    private static final boolean[] PLANTS=new boolean[LAYERS.length];
    static{
        for(int i=0;i<LAYERS.length;i++){
            String name=LAYERS[i].toString();
            PLANTS[i]=Gles.plants(name);
            KINDS[i]=LAYERS[i]==class_1921.method_23583()?2:name.contains("cutout")?HOLES:1;
        }
    }
    private static final boolean LATE=IS_LATE;
    private static int changes,ids;
    private static boolean atlas=true;
    private QuestSections(){}
    private static VarHandle field(String name){
        try{return MethodHandles.publicLookup().findVarHandle(class_291.class,name,int.class);}
        catch(ReflectiveOperationException e){return null;}
    }
    // Which layers a finished section has, plus one. The game looks each up in a set, for every
    // section in view and every layer, whenever something changes.
    private static final VarHandle HAS=has();
    private static VarHandle has(){
        try{return MethodHandles.publicLookup().findVarHandle(class_846.class_849.class,"voxyLayers",int.class);}
        catch(ReflectiveOperationException e){return null;}
    }
    private static int layers(class_846.class_849 built){
        int known=HAS==null?0:(int)HAS.get(built);
        if(known!=0) return known-1;
        for(int l=0;l<LAYERS.length;l++) if(!built.method_3641(LAYERS[l])) known|=1<<l;
        if(HAS!=null) HAS.set(built,known+1);
        return known;
    }
    // And all that is asked of a section in each frame, kept in the section itself: there are thousands,
    // and each way to its mesh and on goes through other places in the memory. Its count of meshes
    // says whether that still holds.
    private static final VarHandle STAMP=COUNTED?own("voxyStamp"):null,STOOD=COUNTED?own("voxyStood"):null,HOLDS=COUNTED?own("voxyHolds"):null;
    private static VarHandle own(String name){
        try{return MethodHandles.publicLookup().findVarHandle(class_846.class_851.class,name,int.class);}
        catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
    private static final int FURNISHED=1<<30;
    /** The layers with something in them, and whether there are chests and the like. */
    static int holds(class_846.class_851 section){
        int stamp=0;
        if(STAMP!=null){
            stamp=(int)STAMP.getVolatile(section)+1; // Before the mesh. One that comes meanwhile counts next time.
            if((int)STOOD.get(section)==stamp) return (int)HOLDS.get(section);
        }
        var built=(class_846.class_849)(Object)section.method_3677();
        int holds=layers(built)|(built.method_3642().isEmpty()?0:FURNISHED);
        if(STAMP!=null){HOLDS.set(section,holds);STOOD.set(section,stamp);}
        return holds;
    }
    static boolean furnished(Object entry){return (holds(section(entry))&FURNISHED)!=0;}
    private static int[] holds=new int[0],stamps=new int[0];
    private static int layer(Object type){
        for(int i=0;i<LAYERS.length;i++) if(LAYERS[i]==type) return i;
        return -1;
    }
    /** A section hands out the buffer of one of its layers. */
    public static void note(class_291 buffer,class_846.class_851 section,class_1921 type){
        int layer=layer(type);
        if(!on || buffer==null || layer<0) return;
        KIND.set(buffer,KINDS[layer]);
        AREA.set(buffer,area(section,layer));
    }
    private static int area(class_846.class_851 section,int layer){
        var at=section.method_3670();
        return Gles.area(at.method_10263(),at.method_10264(),at.method_10260(),PLANTS[layer]);
    }
    private static class_291 filling;
    public static void begin(class_291 buffer){
        filling=buffer;
        if(!on) return;
        start((int)KIND.get(buffer),(int)AREA.get(buffer));
    }
    /** 1.21.5 knows the layer when it uploads. */
    static void start(class_846.class_851 section,class_1921 type){
        int layer=layer(type);
        if(on && layer>=0) start(KINDS[layer],area(section,layer));
        else if(!on) Gles.sectionUpload(1); // Its buffers may have to grow. See Classic::begin.
    }
    private static void start(int kind,int area){
        if(kind==0) return;
        if(kind==HOLES && atlas){
            atlas=false;
            int id=class_310.method_1551().method_1531().method_4619(class_1059.field_5275).method_4624();
            Gles.blockAtlas(id);
        }
        Gles.sectionArea(area); // Neighbours share a buffer, and then draw together.
        Gles.sectionUpload(kind);
    }
    public static void end(){
        var buffer=filling;
        filling=null;
        if(buffer!=null) end(buffer);
    }
    static void end(class_291 buffer){
        if(LATE && buffer==null) return;
        if(!LATE && (!on || (int)KIND.get(buffer)==0)) return;
        long made=Gles.sectionUpload(0);
        Gles.sectionArea(0);
        int mesh=(int)made,index=(int)(made>>>32);
        if(mesh==-1 || index==-1) MESH.set(buffer,0); // No room. Then all go back to their own buffers.
        else if(mesh!=0) MESH.set(buffer,mesh);
        // New vertices without their own order use the common one again.
        if(mesh!=0 || index!=0) INDEX.set(buffer,index);
        changes++;
    }
    public static void closed(class_291 buffer){
        if(!on || (int)MESH.get(buffer)==0) return;
        MESH.set(buffer,0);INDEX.set(buffer,0);
        changes++;
    }
    /** 1.21.2 to 1.21.4 also grow the indices that all shapes share while a section uploads. */
    public static void shared(boolean begin){Gles.sectionUpload(begin?-1:-2);}
    /** Resource packs were read again, and with them the block textures. */
    public static void reload(){atlas=true;}
    /** The same for 1.21.5. */
    public static void prepare(class_1921 type,BUILT data){
        int layer=layer(type);
        if(on && layer>=0) prepare(data,KINDS[layer]);
    }
    /** On a thread that builds sections: the part of an upload that needs no GPU. */
    public static void prepare(BUILT data,class_291 buffer){
        if(!on) return;
        prepare(data,(int)KIND.get(buffer));
    }
    private static void prepare(BUILT data,int kind){
        if(kind==0) return;
        var bytes=VERTICES;
        if(bytes!=null && bytes.isDirect() && bytes.remaining()>0) Gles.prepareSection(bytes.slice(),32,kind-1);
    }

    private static final int[][] lists=new int[LAYERS.length][];
    private static final int[] sizes=new int[LAYERS.length],names=new int[LAYERS.length];
    private static Object[] seen=new Object[0];
    private static int[] full=new int[0]; // Which of them have something to draw.
    private static int size,listed=-1;
    private static boolean complete;
    private static Object from;
    private static int checked=-1,version;
    private static double atX,atY,atZ;
    // Until 1.20.1 the list holds something private around each section.
    private static final java.lang.invoke.MethodHandle INSIDE=inside();
    private static java.lang.invoke.MethodHandle inside(){
        try{
            var type=Class.forName("net.minecraft.class_761$class_762",false,QuestSections.class.getClassLoader());
            for(var f:type.getDeclaredFields()) if(f.getType()==class_846.class_851.class)
                return MethodHandles.privateLookupIn(type,MethodHandles.lookup()).unreflectGetter(f)
                    .asType(java.lang.invoke.MethodType.methodType(class_846.class_851.class,Object.class));
        }catch(ReflectiveOperationException none){} // Newer. The section is in the list itself.
        return null;
    }
    static class_846.class_851 section(Object entry){
        if(INSIDE==null) return (class_846.class_851)entry;
        try{return (class_846.class_851)INSIDE.invokeExact(entry);}
        catch(Throwable e){throw new IllegalStateException(e);}
    }
    private static int meshes,filled; // See QuestLoop.meshed, and the list that it was.
    private static boolean same(List<?> sections){
        if(sections.size()!=size || listed!=changes) return false;
        // Asking each of them took longer than drawing them.
        int now=dev.voxyquest.runtime.QuestLoop.meshes();
        if(COUNTED && now!=0 && from==sections && meshes==now && filled==VERSION) return true;
        var before=seen;
        for(int i=0,n=size;i<n;i++){
            var section=section(sections.get(i));
            if(section!=before[i*2] || (STAMP!=null?(int)STAMP.getVolatile(section)!=stamps[i]:section.method_3677()!=before[i*2+1])) return false;
        }
        meshes=now;filled=VERSION;
        return true;
    }
    private static void fill(List<?> sections){
        meshes=dev.voxyquest.runtime.QuestLoop.meshes();filled=VERSION;
        if(seen.length<sections.size()*2) seen=new Object[sections.size()*5/2];
        else if(sections.size()<size) java.util.Arrays.fill(seen,sections.size()*2,size*2,null);
        size=sections.size();
        listed=changes;
        complete=true;
        if(full.length<size){full=new int[size*5/4];holds=new int[size*5/4];stamps=new int[size*5/4];}
        int some=0;
        for(int i=0;i<size;i++){
            var section=section(sections.get(i));
            seen[i*2]=section;
            if(STAMP!=null) stamps[i]=(int)STAMP.getVolatile(section);
            else seen[i*2+1]=section.method_3677();
            int has=holds(section)&~FURNISHED;
            if(has!=0){full[some++]=i;holds[i]=has;} // Most hold only air, or nothing but stone.
        }
        for(int l=0;l<LAYERS.length;l++){
            boolean back=KINDS[l]==2;
            int[] out=lists[l];
            if(out==null || out.length<some*9) out=lists[l]=new int[Math.max(some*9,2304)*5/4];
            int n=0;
            var type=LAYERS[l];
            for(int k=0;k<some;k++){
                int i=full[back?some-1-k:k];
                if((holds[i]&1<<l)==0) continue;
                var section=(class_846.class_851)seen[i*2];
                var buffer=section.method_3656(type);
                if(LATE && buffer==null) continue; // Not there yet.
                int mesh=(int)MESH.get(buffer);
                if(mesh==0){complete=false;continue;}
                var place=section.method_3670();
                out[n]=mesh-1;out[n+1]=(int)INDEX.get(buffer);
                out[n+5]=place.method_10263();out[n+6]=place.method_10264();out[n+7]=place.method_10260();out[n+8]=0;
                n+=9;
            }
            sizes[l]=n;
            names[l]=++ids;
        }
    }
    private static boolean ready(List<?> sections,double x,double y,double z){
        // Both eyes of a frame draw the same list.
        int now=dev.voxyquest.runtime.QuestLoop.frame();
        if(now==checked && from==sections && listed==changes && VERSION==version) return complete;
        checked=now;version=VERSION;
        if(from!=sections || atX!=x || atY!=y || atZ!=z || listed!=changes){
            if(!same(sections)) fill(sections);
            from=sections;atX=x;atY=y;atZ=z;
        }
        return complete;
    }
    /** Whether any section in view has this layer. Without an answer, yes. */
    static boolean shown(String name){
        if(!on || !complete) return true;
        for(int l=0;l<LAYERS.length;l++) if(sizes[l]!=0 && LAYERS[l].toString().contains(name)) return true;
        return false;
    }
    private static boolean draw(List<?> sections,int layer,double x,double y,double z){
        return ready(sections,x,y,z) && draw(layer,x,y,z);
    }
    private static boolean draw(int layer,double x,double y,double z){
        return sizes[layer]==0 || Gles.classicSections(lists[layer],sizes[layer],names[layer],KINDS[layer]==2,x,y,z,PIXELS);
    }
    /** In the place of the sections' own iterator. The first question comes when the shader is ready. */
    @SuppressWarnings({"unchecked","rawtypes"})
    public static ObjectListIterator iterator(ObjectArrayList list,int start,class_1921 type,double x,double y,double z){
        var each=list.listIterator(start);
        int layer=on?layer(type):-1;
        if(LATE && layer>=0){
            if(!ready(list,x,y,z)) stop();
            else{late(layer,x,y,z);return ObjectIterators.EMPTY_ITERATOR;}
            return each;
        }
        return layer<0?each:new Layer(each,list,layer,x,y,z);
    }
    private static void late(int layer,double x,double y,double z){LATE_CALL;}
    static void drawn(int layer,double x,double y,double z){if(!draw(layer,x,y,z)) stop();}
    /** Another shader, from a resource pack or a mod. Each section by itself then. */
    private static void stop(){on=false;Gles.sectionsOff();}
    private static final class Layer implements ObjectListIterator<Object> {
        private final ObjectListIterator<Object> each;
        private final List<?> list;
        private final int layer;
        private final double x,y,z;
        private boolean asked,done;
        Layer(ObjectListIterator<Object> each,List<?> list,int layer,double x,double y,double z){
            this.each=each;this.list=list;this.layer=layer;this.x=x;this.y=y;this.z=z;
        }
        private boolean finished(){
            if(!asked){
                asked=true;
                done=QuestSections.draw(list,layer,x,y,z);
                if(!done) stop();
            }
            return done;
        }
        @Override public boolean hasNext(){return !finished() && each.hasNext();}
        @Override public boolean hasPrevious(){return !finished() && each.hasPrevious();}
        @Override public Object next(){return each.next();}
        @Override public Object previous(){return each.previous();}
        @Override public int nextIndex(){return each.nextIndex();}
        @Override public int previousIndex(){return each.previousIndex();}
    }
}
