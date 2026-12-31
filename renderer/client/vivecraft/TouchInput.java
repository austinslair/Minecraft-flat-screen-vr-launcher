package dev.voxyquest.vivecraft;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.vivecraft.client_vr.ClientDataHolderVR;
import org.vivecraft.client_vr.gameplay.screenhandlers.KeyboardHandler;
import org.vivecraft.client_vr.gameplay.screenhandlers.RadialHandler;
import org.vivecraft.client_vr.provider.*;
import org.vivecraft.client_vr.provider.openvr_lwjgl.VRInputAction;

/** Translate physical OpenXR samples through the pinned Vivecraft Touch profiles.
 * Only bindings and action states live here. Vivecraft owns gameplay and GUI events. */
final class TouchInput {
    // Same wire order as LiveSession.pollControls. Slot zero signals input focus.
    private static final String[] names={"","right/trigger","left/trigger","right/grip","left/grip",
        "right/a","right/b","left/x","left/y","right/stickClick","left/stickClick",
        "right/joystick","","left/joystick","","left/menu"};
    static String label(int i){return i>0 && i<names.length?names[i]:"";}
    static ControllerType hand(int i,boolean reverse){
        if(label(i).isEmpty()) return null;
        return label(i).startsWith("left/")!=reverse?ControllerType.LEFT:ControllerType.RIGHT;
    }
    private static int source(String path,String event){
        String key=path.replace("/user/hand/","").replace("/input/","/");
        if(event.equals("click")) key=key.replace("/joystick","/stickClick");
        // The reversed profile calls the primary left face button A.
        if(key.equals("left/a")) key="left/x";
        for(int i=1;i<names.length;i++) if(key.equals(names[i])) return i;
        throw new IllegalArgumentException("Unknown Touch control "+path);
    }

    private static final class Slot {
        final VRInputAction action;
        final ControllerType hand;
        final String event;
        final List<Long> sources=new ArrayList<>(2);
        boolean down,blocked,toggled,sent,longSent;
        long since,nextScroll;
        Slot(VRInputAction action,ControllerType hand,String event){
            this.action=action;this.hand=hand;this.event=event;
        }
        void select(){action.setCurrentHand(hand);}
        void reset(){
            select();
            action.unpressBindingImmediately(hand);
            down=blocked=toggled=sent=longSent=false;
            since=nextScroll=0;
            write(false,0,0,0);
        }
        void write(boolean active,int origin,float x,float y){
            int i=action.isHanded()?hand.ordinal():0;
            var d=action.digitalData[i];
            var a=action.analogData[i];
            d.isActive=a.isActive=active;
            d.activeOrigin=a.activeOrigin=origin;
            d.isChanged=d.state!=(x>.5f);
            d.state=x>.5f;
            a.deltaX=x-a.x;a.deltaY=y-a.y;
            a.x=x;a.y=y;
            a.isChanged=a.deltaX!=0 || a.deltaY!=0;
        }
        void sample(float[] raw,boolean active,long now){
            select();
            int origin=sources.get(0).intValue();
            float x=raw[origin],y=0;
            for(int i=1;i<sources.size();i++){
                int id=sources.get(i).intValue();
                if(raw[id]>x){origin=id;x=raw[id];}
            }
            if(event.equals("chord")) x=Math.min(raw[3],raw[4]);
            if(event.equals("position") || event.equals("scroll")){
                y=raw[origin+1];
                if(x*x+y*y<.0225f) x=y=0;
            }
            boolean pressed=x>(down?.4f:.55f);
            if(!active){
                blocked=pressed;
                toggled=false;since=nextScroll=0;longSent=false;
                x=y=0;
            }else if(event.equals("toggle")){
                if(pressed && !down) toggled=!toggled;
                x=toggled?1:0;
            }else if(event.equals("short") || event.equals("long")){
                if(pressed && !down){since=now;longSent=false;}
                boolean hold=since!=0 && now-since>=500_000_000L;
                boolean fire=event.equals("short")?(!pressed && down && since!=0 && !hold):
                    (pressed && hold && !longSent);
                if(fire) longSent=true;
                if(!pressed) since=0;
                x=fire?1:0;
            }else if(event.equals("click") || event.equals("chord")){
                if(!pressed) blocked=false;
                x=pressed && !blocked?1:0;
            }
            down=pressed;
            write(active,origin,x,y);
        }
        /** The round menu is open for as long as its button is down. On a trigger or a grip it lost
         * that button to the menu's own controls at once, and so shut in the moment it opened. */
        boolean kept(){return sent && action.name.endsWith("/vivecraft.key.radialMenu") && RadialHandler.isShowing();}
        void dispatch(boolean ignore,long now){
            select();
            boolean enabled=action.isActive() && (action.isButtonPressed() || event.equals("scroll")) && (action.isEnabled() || kept());
            if(event.equals("scroll")){
                float y=action.getAxis2D(false).y();
                if(!enabled || Math.abs(y)<.5f) nextScroll=0;
                else if(now>=nextScroll){
                    InputSimulator.scrollMouse(0,Math.signum(y));
                    nextScroll=now+(nextScroll==0?350_000_000L:110_000_000L);
                }
                return;
            }
            if(!enabled || !action.isButtonPressed()){
                if(sent) action.unpressBinding();
                sent=false;
            }else if(action.isButtonChanged() && !ignore){
                action.pressBinding();sent=true;
            }
        }
    }
    private final Map<String,VRInputAction> actions=new HashMap<>();
    private final Map<VRInputAction,List<Long>> origins=new IdentityHashMap<>();
    private final List<Slot> slots=new ArrayList<>();
    private boolean reverse,swap,focused;
    TouchInput(Collection<VRInputAction> all){
        for(var a:all) actions.put(a.name.toLowerCase(Locale.ROOT),a);
        readControls();
        load();
    }
    List<Long> origins(VRInputAction a){return origins.getOrDefault(a,List.of());}
    private void bind(String output,String event,int id){
        var action=actions.get(output.toLowerCase(Locale.ROOT));
        if(action==null) throw new IllegalStateException("Missing Vivecraft action "+output);
        var hand=hand(id,reverse);
        origins.computeIfAbsent(action,k->new ArrayList<>()).add((long)id);
        for(var slot:slots) if(slot.action==action && (!action.isHanded() || slot.hand==hand)){
            slot.sources.add((long)id);
            return;
        }
        Slot slot=new Slot(action,hand,event);
        slot.sources.add((long)id);
        slots.add(slot);
    }
    private static final String[] keys={
        "vivecraft.key.ingameMenuButton",
        "key.jump",
        "key.inventory",
        "vivecraft.key.radialMenu",
        "key.attack",
        "key.use",
        "key.sneak",
        "key.sprint",
        "vivecraft.key.teleport",
        "vivecraft.key.hotbarPrev",
        "vivecraft.key.hotbarNext"};
    private static final int[] defaults={15,5,8,6,1,2,9,10,7,4,3};
    private boolean original;
    private final Properties config=new Properties();
    private void readControls(){
        try(var input=java.nio.file.Files.newInputStream(java.nio.file.Path.of(System.getProperty("user.dir"),"touch.properties"))){
            config.load(input);
        }catch(IOException | IllegalArgumentException ignored){config.clear();}
        original=Boolean.parseBoolean(config.getProperty("original"));
    }
    private void questBindings(){
        int[] buttons=defaults.clone();
        boolean[] used=new boolean[names.length];
        try{
            for(int i=0;i<keys.length;i++){
                int id=Integer.parseInt(config.getProperty(keys[i],String.valueOf(defaults[i])));
                if(label(id).isEmpty() || id==11 || id==13 || used[id]) throw new IllegalArgumentException();
                buttons[i]=id;
                used[id]=true;
            }
        }catch(IllegalArgumentException invalid){buttons=defaults;}
        for(int i=0;i<keys.length;i++){
            String key=keys[i];
            String group=key.equals("key.inventory") || key.equals("vivecraft.key.ingameMenuButton")?"global":"ingame";
            bind("/actions/"+group+"/in/"+key,key.equals("key.sneak")?"toggle":"click",buttons[i]);
        }
        boolean sticks=Boolean.parseBoolean(config.getProperty("swapSticks"));
        bind("/actions/ingame/in/vivecraft.key.freeMoveStrafe","position",sticks?11:13);
        bind("/actions/ingame/in/vivecraft.key.rotateAxis","position",sticks?13:11);
    }
    private void load(){
        slots.clear();origins.clear();
        if(!original) questBindings();
        String file="/assets/vivecraft/input/oculus_defaults"+(swap?"_reversed":"")+".json";
        try(var reader=new InputStreamReader(Objects.requireNonNull(org.vivecraft.client_vr.VRState.class.getResourceAsStream(file),file),StandardCharsets.UTF_8)){
            var bindings=JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("bindings");
            for(var entry:bindings.entrySet()){
                // Keep upstream UI, keyboard, climbing and contextual interaction sets.
                if(!original && (entry.getKey().equals("/actions/ingame") || entry.getKey().equals("/actions/global"))) continue;
                var set=entry.getValue().getAsJsonObject();
                if(set.has("sources")) for(var item:set.getAsJsonArray("sources")){
                    var src=item.getAsJsonObject();
                    var inputs=src.getAsJsonObject("inputs");
                    for(var input:inputs.entrySet()){
                        String event=input.getKey();
                        int id=source(src.get("path").getAsString(),event);
                        if(src.get("mode").getAsString().equals("toggle_button")) event="toggle";
                        else if(event.equals("click") && inputs.has("long")) event="short";
                        bind(input.getValue().getAsJsonObject().get("output").getAsString(),event,id);
                    }
                }
                if(set.has("chords")) for(var chord:set.getAsJsonArray("chords")){
                    var spec=chord.getAsJsonObject();
                    for(var part:spec.getAsJsonArray("inputs"))
                        bind(spec.get("output").getAsString(),"chord",source(part.getAsJsonArray().get(0).getAsString(),"click"));
                }
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    void release(){
        for(var slot:slots) slot.reset();
        focused=false;
    }
    void poll(float[] raw,boolean gui,ClientDataHolderVR dh,boolean ignore){
        var settings=dh.vrSettings;
        boolean swapped=settings.reverseHands && settings.swapControls;
        if(reverse!=settings.reverseHands || swap!=swapped){
            release();reverse=settings.reverseHands;swap=swapped;load();
        }
        if(raw.length!=16 || raw[0]==0 || settings.seated || dh.viewOnly){
            if(focused) release();
            return;
        }
        focused=true;
        long now=System.nanoTime();
        boolean overlay=KeyboardHandler.SHOWING || RadialHandler.isShowing();
        for(int i=0;i<slots.size();i++){
            var slot=slots.get(i);
            boolean active=switch(slot.action.actionSet){
                case INGAME -> !gui || (original && settings.ingameBindingsInGui && !slot.action.name.endsWith("/key.attack"));
                case CONTEXTUAL -> !gui;
                case GUI -> gui;
                case KEYBOARD -> overlay;
                default -> true;
            };
            slot.sample(raw,active,now);
        }
        // Resolve priority only after both hands and all action sets are current.
        for(int i=0;i<slots.size();i++) slots.get(i).dispatch(ignore,now);
    }
}
