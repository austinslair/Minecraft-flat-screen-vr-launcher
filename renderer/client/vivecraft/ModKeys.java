package dev.voxyquest.vivecraft;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.class_1074;
import net.minecraft.class_304;
import net.minecraft.class_310;
import net.minecraft.class_339;
import net.minecraft.class_364;
import net.minecraft.class_4185;
import net.minecraft.class_433;
import net.minecraft.class_437;
import org.vivecraft.client_vr.ClientDataHolderVR;
import org.vivecraft.client_vr.gui.GuiRadial;
import org.vivecraft.client_vr.provider.openvr_lwjgl.VRInputAction;

/**
 * Many mods open their screen with a key, like F8 for a music player, and a headset has no keyboard.
 * The pause menu gets a button that lists the keys of all mods, to press them with the hand.
 */
final class ModKeys {
    private static final int ROWS=7,ROW=24;
    private final QuestProvider vr;
    private final Set<class_304> own=Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<class_339> hidden=new ArrayList<>(),list=new ArrayList<>();
    private class_437 shown;
    private class_4185 opener;
    private int page;
    private VRInputAction next;
    private boolean broken;
    private Method add;
    ModKeys(QuestProvider vr,class_310 game){
        this.vr=vr;
        // The game's own keys are fields of its options.
        for(Field field:game.field_1690.getClass().getDeclaredFields()) try{
            boolean many=field.getType()==class_304[].class;
            if(!many && field.getType()!=class_304.class || Modifier.isStatic(field.getModifiers())) continue;
            // Mods add theirs to the list of all keys. That one is not a key of the game.
            if(many && field.getName().equals("field_1839")) continue;
            field.setAccessible(true);
            Object value=field.get(game.field_1690);
            if(value instanceof class_304 key) own.add(key);
            else if(value instanceof class_304[] keys) Collections.addAll(own,keys);
        }catch(ReflectiveOperationException | RuntimeException closed){broken=true;}
    }
    private List<VRInputAction> keys(class_310 game){
        var found=new ArrayList<VRInputAction>();
        for(var key:game.field_1690.field_1839){
            if(own.contains(key) || key.method_1431().startsWith("vivecraft.")) continue;
            var action=vr.getInputAction(key);
            if(action!=null) found.add(action);
        }
        found.sort(Comparator.comparing(a->a.keyBinding.method_1431()));
        return found;
    }
    /** Once for every frame, on the game's own thread. */
    void poll(class_310 game,class_437 screen){
        if(broken) return;
        if(next!=null && screen==null){
            // Mods look at their keys once in every step of the game.
            next.pressBinding();
            next.unpressBinding(2);
            next=null;
        }
        if(!(screen instanceof class_433)){shown=null;opener=null;return;}
        var there=screen.method_25396();
        if(there.isEmpty() || screen==shown && there.contains(opener)) return;
        try{
            shown=screen;page=0;
            hidden.clear();list.clear();
            if(keys(game).isEmpty()){broken=true;return;}
            opener=button("Mod keys",64,screen.field_22790-11,b->open(game,screen));
            put(screen,opener);
        }catch(ReflectiveOperationException | LinkageError | RuntimeException failed){
            broken=true;
            System.err.println("VoxyClient has no list of mod keys: "+failed);
        }
    }
    private void put(class_437 screen,class_4185 button) throws ReflectiveOperationException {
        if(add==null){
            add=class_437.class.getDeclaredMethod("method_37063",class_364.class);
            add.setAccessible(true);
        }
        add.invoke(screen,button);
    }
    /** Vivecraft's own way to make a button, the same in every version of the game. It counts from the middle of its circle. */
    private static class_4185 button(String words,int x,int y,class_4185.class_4241 press){
        int parts=ClientDataHolderVR.getInstance().vrSettings.vrRadialButtons;
        return GuiRadial.createButton(words,press,0,x,y+(int)(parts*(parts<14?5.5f:5f)));
    }
    private void open(class_310 game,class_437 screen){
        for(var old:list) show(old,false);
        list.clear();
        if(hidden.isEmpty()) for(var child:screen.method_25396()) if(child instanceof class_339 widget && shown(widget)){
            show(widget,false);
            hidden.add(widget);
        }
        var keys=keys(game);
        int size=ROWS*2,pages=(keys.size()+size-1)/size;
        try{
            for(int i=0;i<size && page*size+i<keys.size();i++){
                var action=keys.get(page*size+i);
                line(screen,button(class_1074.method_4662(action.keyBinding.method_1431()),screen.field_22789*(i%2*2+1)/4,44+i/2*ROW,b->{
                    next=action;
                    screen.method_25419();
                }));
            }
            int y=44+ROWS*ROW;
            line(screen,button(class_1074.method_4662("gui.back"),screen.field_22789/(pages>1?4:2),y,b->close()));
            if(pages>1) line(screen,button("More",screen.field_22789*3/4,y,b->{page=(page+1)%pages;open(game,screen);}));
        }catch(ReflectiveOperationException | RuntimeException failed){close();}
    }
    private void line(class_437 screen,class_4185 button) throws ReflectiveOperationException {
        put(screen,button);
        list.add(button);
    }
    private void close(){
        for(var line:list) show(line,false);
        for(var widget:hidden) show(widget,true);
        list.clear();hidden.clear();
        page=0;
    }
    private static boolean shown(class_339 widget){return widget.field_22764;}
    private static void show(class_339 widget,boolean on){widget.field_22764=on;}
}
