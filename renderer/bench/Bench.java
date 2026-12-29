package dev.voxyquest.bench;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.levelgen.WorldOptions;

/** Plays the same minute and a half in the same world every time. See run.sh. Minecraft 26.3. */
public final class Bench implements net.fabricmc.api.ClientModInitializer {
    private static final String WORLD="Bench",MODE=System.getProperty("bench.mode","run");
    private static final double SCALE=Double.parseDouble(System.getProperty("bench.seconds","10"));
    private final Minecraft mc=Minecraft.getInstance();
    @Override public void onInitializeClient(){
        var player=new Thread(()->{
            int code=0;
            try{play();}catch(Throwable e){e.printStackTrace();code=1;}
            // -XX:StartFlightRecording in BENCH_JAVA shows where the time went.
            try{for(var r:jdk.jfr.FlightRecorder.getFlightRecorder().getRecordings()) r.dump(Path.of("profile.jfr"));}catch(Exception e){e.printStackTrace();}
            if(Boolean.getBoolean("bench.quit")) return; // The game has to end by itself.
            Runtime.getRuntime().halt(code);
        },"Bench");
        player.setDaemon(true);
        player.start();
    }
    private static void sleep(double seconds) throws InterruptedException {Thread.sleep((long)(seconds*1000));}
    private static void until(String what,double most,BooleanSupplier done) throws InterruptedException {
        long start=System.nanoTime();
        while(!done.getAsBoolean()){
            if(System.nanoTime()-start>most*1e9){System.err.println("Bench: gave up waiting for "+what);return;}
            Thread.sleep(50);
        }
        System.err.printf("Bench: %s after %.1f s%n",what,(System.nanoTime()-start)/1e9);
    }
    private void say(String command){mc.execute(()->mc.player.connection.sendCommand(command));}
    private void phase(String name) throws java.io.IOException {
        Files.writeString(Path.of("phases.csv"),System.nanoTime()+","+name+"\n",java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
        System.err.println("Bench: "+name);
    }
    private void picture(String name) throws Exception {
        Files.writeString(Path.of("picture"),name+".ppm");
        until("picture "+name,20,()->!Files.exists(Path.of("picture")));
        if(System.getenv("BENCH_COMPARE")==null || name.endsWith("-single")) return;
        Files.writeString(Path.of("single"),"");
        sleep(1);
        picture(name+"-single");
        Files.delete(Path.of("single"));
    }
    private volatile boolean built;
    private boolean built(){
        mc.execute(()->built=mc.level!=null && mc.levelRenderer.hasRenderedAllSections());
        return built;
    }
    private void chunks(double most) throws InterruptedException {
        sleep(1);
        int[] last={0,0};
        until("chunks",most,()->{
            int now=mc.level.getChunkSource().getLoadedChunksCount();
            last[1]=now==last[0] && built()?last[1]+1:0;
            last[0]=now;
            return now>900 && last[1]>40;
        });
        System.err.println("Bench: "+last[0]+" chunks");
    }
    private static final int BUTTON=Integer.getInteger("bench.button",1);
    private static void hand(String name,Class<?>[] types,Object... values){
        try{Class.forName("org.vivecraft.client_vr.provider.InputSimulator").getMethod(name,types).invoke(null,values);}catch(ReflectiveOperationException e){e.printStackTrace();}
    }
    private static long resident(){
        try{return Long.parseLong(Files.readString(Path.of("/proc/self/statm")).split(" ")[1])*4/1024;}catch(java.io.IOException e){return -1;}
    }
    /** What Essential's wardrobe makes and throws away for each frame, again and again. Memory must stay. */
    private void wardrobe(int rounds) throws InterruptedException {
        var done=new java.util.concurrent.atomic.AtomicInteger();
        for(int round=0;round<=rounds;round++){
            if(round%(rounds/8)==0){
                System.gc();
                System.err.println("Bench: wardrobe "+round+" rounds, "+done+" answers, "+resident()+" MB, heap "+(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576+" MB");
            }
            var step=new java.util.concurrent.CountDownLatch(1);
            mc.execute(()->{
                var device=com.mojang.blaze3d.systems.RenderSystem.getDevice();
                var encoder=device.createCommandEncoder();
                for(int item=0;item<6;item++){
                    var color=device.createTexture(()->"wardrobe",15,com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,640,480,1,1);
                    var depth=device.createTexture(()->"wardrobe",15,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT,640,480,1,1);
                    encoder.clearColorAndDepthTextures(color,new org.joml.Vector4f(0,0,0,0),depth,.5);
                    var buffer=device.createBuffer(()->"wardrobe",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,4);
                    encoder.copyTextureToBuffer(depth,buffer,0,()->{
                        try(var view=buffer.map(true,false)){if(view.data().order(java.nio.ByteOrder.nativeOrder()).getFloat(0)==.5f) done.incrementAndGet();}
                        buffer.close();
                    },0,300,200,1,1);
                    color.close();depth.close();
                }
                step.countDown();
            });
            step.await();
            sleep(.012);
        }
    }
    /** Reads depths back, as Essential does to see what the pointer is on. */
    private void depth() throws InterruptedException {
        mc.execute(()->{
            var device=com.mojang.blaze3d.systems.RenderSystem.getDevice();
            var picture=device.createTexture(()->"depth test",15,com.mojang.renderpearl.api.GpuFormat.D32_FLOAT,16,8,1,1);
            var buffer=device.createBuffer(()->"depth test",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,4*3*2+4);
            var encoder=device.createCommandEncoder();
            encoder.clearDepthTexture(picture,.3125123);
            encoder.copyTextureToBuffer(picture,buffer,4,()->{
                try(var view=buffer.map(true,false)){
                    var got=view.data().order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
                    boolean right=true;
                    for(int i=1;i<7;i++) right&=got.get(i)==(float).3125123;
                    System.err.println("Bench: depth "+(right?"right ":"WRONG ")+got.get(1)+" "+got.get(6));
                }
                picture.close();buffer.close();
            },0,5,2,3,2);
        });
        sleep(2);
    }
    /** What the menu's panel shows, wherever it hangs. */
    private void panel(String name) throws Exception {
        mc.execute(()->{try{
            var target=(com.mojang.blaze3d.pipeline.RenderTarget)Class.forName("org.vivecraft.client_vr.gameplay.screenhandlers.GuiHandler").getField("GUI_FRAMEBUFFER").get(null);
            net.minecraft.client.Screenshot.takeScreenshot(target,image->{try(image){image.writeToFile(Path.of(name+".png"));}catch(java.io.IOException e){e.printStackTrace();}});
        }catch(ReflectiveOperationException e){e.printStackTrace();}});
        sleep(1);
    }
    /** Presses the button with these words, like a player. */
    private void press(String words){mc.execute(()->press(mc.gui.screen(),words));}
    private boolean press(net.minecraft.client.gui.components.events.ContainerEventHandler from,String words){
        for(var child:from.children()){
            if(child instanceof net.minecraft.client.gui.components.AbstractWidget w && w.active && w.getMessage().getString().equalsIgnoreCase(words)
                && !(w instanceof net.minecraft.client.gui.components.events.ContainerEventHandler)){
                var at=new net.minecraft.client.input.MouseButtonEvent(w.getX()+w.getWidth()/2.0,w.getY()+w.getHeight()/2.0,new net.minecraft.client.input.MouseButtonInfo(1,0));
                mc.gui.screen().mouseClicked(at,false);mc.gui.screen().mouseReleased(at);
                System.err.println("Bench: pressed "+words);
                return true;
            }
            if(child instanceof net.minecraft.client.gui.components.events.ContainerEventHandler more && press(more,words)) return true;
        }
        return false;
    }
    /** In place of Android's window for files. */
    private void answer(Path folder,String file,int after) throws Exception {
        for(int i=0;i<100;i++){
            sleep(.1);
            String ask=null;
            if(Files.isDirectory(folder)) try(var all=Files.list(folder)){ask=all.map(Path::toString).filter(n->n.endsWith(".ask")).findFirst().orElse(null);}
            if(ask==null) continue;
            Files.writeString(Path.of(ask.replace(".ask",".open")),"");
            sleep(after);
            Files.writeString(Path.of(ask.replace(".ask",".half")),"count=1\nfile0="+file+"\n");
            Files.move(Path.of(ask.replace(".ask",".half")),Path.of(ask.replace(".ask",".done")));
            return;
        }
        System.err.println("Bench: no mod asked for a file");
    }
    private static void send(String events) throws Exception {
        Path file=Path.of("events"),next=Path.of("events.next");
        Files.writeString(next,events);
        Files.move(next,file);
        for(int i=0;i<200 && Files.exists(file);i++) sleep(.02);
        sleep(.05);
    }
    private void clicks() throws Exception {
        // Points and clicks like a hand does: places on a screen of 1280 by 720, one after the other.
        // With a third number it scrolls there instead, like the stick does.
        // type:words types them, and file:path picks that file in the window that a mod has asked for.
        int shot=0;
        for(String at:System.getProperty("bench.clicks","").split(";")) if(!at.isEmpty()){
            if(at.startsWith("type:")){
                mc.execute(()->{for(char c:at.substring(5).toCharArray()) mc.gui.screen().charTyped(new net.minecraft.client.input.CharacterEvent(c));});
                sleep(.5);
                continue;
            }
            if(at.startsWith("file:")){
                answer(Path.of("file-requests").toAbsolutePath(),at.substring(5),1);
                sleep(2);panel("click"+shot++);
                continue;
            }
            String[] xy=at.split(",");
            boolean scroll=xy.length>2;
            double x=Integer.parseInt(xy[0])*854/1280.0,y=Integer.parseInt(xy[1])*480/720.0; // The size of the window, not of the menu.
            for(int step=0;step<3;step++){ // In one go, or the simulated hands move the pointer away.
                int now=step;
                mc.execute(()->{
                    hand("setMousePos",new Class<?>[]{double.class,double.class},x,y);
                    if(now==1 && scroll) hand("scrollMouse",new Class<?>[]{double.class,double.class},0.,Double.parseDouble(xy[2]));
                    else if(scroll) return;
                    else if(now==1) hand("pressMouse",new Class<?>[]{int.class},BUTTON);
                    if(now==2) hand("releaseMouse",new Class<?>[]{int.class},BUTTON);
                });
                sleep(.06);
            }
            mc.execute(()->System.err.println("Bench: "+(scroll?"scrolled":"clicked")+", now at "+mc.gui.screen().getClass().getName()+", pointer "+mc.mouseHandler.xpos()+","+mc.mouseHandler.ypos()+" of "+mc.getWindow().getScreenWidth()));
            sleep(2.5);
            panel("click"+shot++);
        }
    }
    private void play() throws Throwable {
        until("the menu",240,()->Files.exists(Path.of("client-ready")));
        phase("menu");
        sleep(2);
        if(Boolean.getBoolean("bench.menu")){ // For mods that change the menu.
            sleep(8);
            panel("menu");
            if(Boolean.getBoolean("bench.depth")) depth();
            if(Integer.getInteger("bench.wardrobe",0)>0) wardrobe(Integer.getInteger("bench.wardrobe"));
            // A mod that asks for a file on the game's own thread. The answer takes four seconds, and the picture has to go on.
            if(Boolean.getBoolean("bench.files")){
                Path folder=Path.of("file-requests").toAbsolutePath();
                mc.execute(()->{
                    long start=System.nanoTime();
                    String path=org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Pick","",null,null,false);
                    System.err.printf("Bench: picked %s after %.1f s. The frames are in frames.csv.%n",path,(System.nanoTime()-start)/1e9);
                });
                answer(folder,"/some/song.mp3",4);
                sleep(2);
                panel("files");
            }
            // Whether Essential can ask which keys are held, as it does whenever something scrolls.
            if(Boolean.getBoolean("bench.keys")) mc.execute(()->{
                try{
                    var keys=Class.forName("gg.essential.universal.UKeyboard");
                    StringBuilder said=new StringBuilder("Bench: keys");
                    for(String name:new String[]{"isShiftKeyDown","isCtrlKeyDown","isAltKeyDown"}) said.append(' ').append(keys.getMethod(name).invoke(null));
                    System.err.println(said);
                }catch(ReflectiveOperationException e){System.err.println("Bench: keys failed, "+(e.getCause()==null?e:e.getCause()));}
            });
            clicks();
            mc.execute(mc::stop);
            return;
        }
        if(Boolean.getBoolean("bench.friends")){ // Minecraft's own friends list, with a server that only pretends.
            press("Friends");sleep(1.5);
            panel("friends-ask");
            press("Turn on");sleep(3);
            press("Enter Profile Name");
            panel("friends");
            mc.execute(()->{for(char c:"NewFriend".toCharArray()) mc.gui.screen().charTyped(new net.minecraft.client.input.CharacterEvent(c));});
            sleep(1);
            panel("friends-typed");
            press("Send friend request");sleep(65);
            panel("friends-later");
            mc.execute(mc::stop);
            return;
        }
        phase("join");
        mc.execute(()->{
            if(MODE.equals("setup"))
                mc.createWorldOpenFlows().createFreshLevel(WORLD,new net.minecraft.world.level.LevelSettings(WORLD,net.minecraft.world.level.GameType.CREATIVE,
                    new net.minecraft.world.level.LevelSettings.DifficultySettings(net.minecraft.world.Difficulty.PEACEFUL,false,false),true,net.minecraft.world.level.WorldDataConfiguration.DEFAULT),
                    new WorldOptions(20241,true,false),net.minecraft.world.level.levelgen.presets.WorldPresets::createNormalWorldDimensions,mc.gui.screen());
            else mc.createWorldOpenFlows().openWorld(WORLD,()->{});
        });
        until("the world",200,()->mc.level!=null && mc.player!=null && mc.gui.screen()==null);
        if(System.getProperty("bench.window")!=null){ // The same view with other numbers of lines: 480,1200
            sleep(12);
            for(String lines:System.getProperty("bench.window").split(",")){
                int h=Integer.parseInt(lines);
                mc.execute(()->org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().handle(),(h*8+4)/5,h));
                sleep(5);
                picture("window"+h);
            }
            return;
        }
        phase("arrive");
        if(Boolean.getBoolean("bench.glass")){ // Nothing in sight but one see-through block, so no layer needs the shared indices.
            say("gamemode spectator");
            mc.execute(()->mc.options.renderDistance().set(2));
            say("tp @s 0.5 300 0.5");
            sleep(3);
            say("fill 8 300 -1 8 302 1 light_blue_stained_glass");
            sleep(4);
            picture("glass");
            sleep(1);
            System.err.println("Bench: only glass was drawn");
            return;
        }
        if(System.getProperty("bench.input")!=null){ // What a mouse and a keyboard on the headset send, in a window.
            say("gamemode creative");
            sleep(1);
            int shot=0;
            for(String at:System.getProperty("bench.input").split(";")){
                if(at.startsWith("type:")) for(char c:at.substring(5).toCharArray()){
                    int key=Character.toUpperCase(c);
                    send("3 "+key+" 0\n6 "+(c>>12)+" "+(c&4095)+"\n");
                    send("4 "+key+" 0\n");
                }else if(at.startsWith("key:")){send("3 "+at.substring(4)+" 0\n");send("4 "+at.substring(4)+" 0\n");}
                else send(at.replace(',',' ')+"\n"); // Action, x and y as they are.
                if(at.startsWith("type:") || at.startsWith("key:") || at.startsWith("8,") || at.startsWith("2,")){
                    sleep(.6);
                    picture("input"+shot);
                    int now=shot++;
                    mc.execute(()->{
                        var screen=mc.gui.screen();
                        System.err.println("Bench: input"+now+" after "+at+": "+(screen==null?null:screen.getClass().getSimpleName()+", focus "+screen.getFocused())+", pointer "+mc.mouseHandler.xpos()+","+mc.mouseHandler.ypos()
                            +(screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen s?", "+s.getMenu().items.size()+" blocks":""));
                    });
                }
            }
            sleep(1);
            return;
        }
        if(Boolean.getBoolean("bench.search")){ // Looking for a block in the creative inventory, with the keys Vivecraft's own keyboard sends.
            say("gamemode creative");
            sleep(2);
            mc.execute(()->mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(mc.player,mc.player.connection.enabledFeatures(),true)));
            sleep(2);
            panel("search0");
            clicks();
            Class<?> keyboard=Class.forName("org.vivecraft.client_vr.gameplay.screenhandlers.KeyboardHandler"),keys=Class.forName("org.vivecraft.client_vr.provider.InputSimulator");
            System.err.println("Bench: keyboard shown "+keyboard.getField("SHOWING").get(null));
            picture("searchroom");
            for(char c:"stone".toCharArray()){
                mc.execute(()->{try{keys.getMethod("typeChar",char.class).invoke(null,c);}catch(ReflectiveOperationException e){e.printStackTrace();}});
                sleep(.3);
            }
            sleep(1);
            panel("search1");
            mc.execute(()->{if(mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen s) System.err.println("Bench: "+s.getMenu().items.size()+" blocks found");});
            sleep(1);
            return;
        }
        if(Boolean.getBoolean("bench.radial")){ // Vivecraft's round menu: its own picture, and how it looks from the left eye.
            sleep(9);
            Class<?> menu=Class.forName("org.vivecraft.client_vr.gameplay.screenhandlers.RadialHandler"),side=Class.forName("org.vivecraft.client_vr.provider.ControllerType");
            Object holder=Class.forName("org.vivecraft.client_vr.ClientDataHolderVR").getMethod("getInstance").invoke(null),settings=holder.getClass().getField("vrSettings").get(holder);
            settings.getClass().getField("radialModeHold").set(settings,Boolean.getBoolean("bench.hold"));
            // The button is held, the hand turns to one of the entries, and the button comes up again.
            Path hands=Path.of("hands");
            int key=Integer.getInteger("bench.key",6);
            String aim=System.getProperty("bench.aim","16 -14 17 4");
            Files.writeString(hands,key+" 1");
            for(int i=0;i<3;i++){
                sleep(i==0?.15:1);
                if(i==1) Files.writeString(hands,key+" 1 "+aim);
                if(i==1) sleep(.5);
                System.err.println("Bench: round menu shown "+menu.getMethod("isShowing").invoke(null)+", at "+menu.getField("POS_ROOM").get(null)+", "+settings.getClass().getField("vrRadialButtons").get(settings)+" buttons");
                picture("radial"+i);
                int now=i;
                mc.execute(()->{try{
                    var target=(com.mojang.blaze3d.pipeline.RenderTarget)menu.getField("FRAMEBUFFER").get(null);
                    net.minecraft.client.Screenshot.takeScreenshot(target,image->{try(image){image.writeToFile(Path.of("radialpanel"+now+".png"));}catch(java.io.IOException e){e.printStackTrace();}});
                }catch(ReflectiveOperationException e){e.printStackTrace();}});
            }
            Files.writeString(hands,aim);
            for(int i=0;i<4;i++){
                sleep(.5);
                System.err.println("Bench: after the round menu it shows "+menu.getMethod("isShowing").invoke(null)+", turned "+settings.getClass().getField("worldRotation").get(settings)+", screen "+mc.gui.screen());
                picture("radialafter"+i);
            }
            Files.delete(hands);
            sleep(1);
            return;
        }
        if(Boolean.getBoolean("bench.pause")){ // For mods that change the pause menu.
            sleep(3);
            mc.execute(()->mc.pauseGame(false));
            sleep(2.5);
            panel("pause");
            clicks();
            mc.execute(mc::stop);
            return;
        }
        for(String rule:new String[]{"advance_time","advance_weather","spawn_mobs","send_command_feedback"}) say("gamerule "+rule+" false");
        say("time set noon");
        say("weather clear");
        say("gamemode creative");
        if(MODE.equals("setup")){
            // Everything the run will see, so that it never has to make new land.
            for(int x:new int[]{0,120,240}){
                say("tp @s "+x+" 110 0");
                chunks(400);
            }
            say("tp @s 0 110 0");
            sleep(3);
            say("save-all flush");
            sleep(5);
            mc.execute(mc::stop);
            sleep(30);
            return;
        }
        fly(0);
        say("tp @s 0 110 0 -90 10");
        chunks(120);
        sleep(8); // Leaves Java time to compile, and lets the start smoothing end.
        if(Boolean.getBoolean("bench.gaps")){ // Bright ground on black. A dark dot where it is flat is a gap between blocks.
            say("fill 0 130 -40 95 130 40 black_concrete");
            say("fill 0 131 -40 95 131 40 sand");
            sleep(8);
            String[] from={"-3 140 0.3 -90 25","-3 134 5.7 -75 10","-20 150 -30 -60 35","40 145 0 -90 60","10.4 137 -45.2 0 15"};
            for(int i=0;i<from.length;i++){say("tp @s "+from[i]);sleep(3);picture("flat"+i);}
            say("fill 24 132 -7 95 132 40 sand"); // A step whose side is seen almost from its edge.
            sleep(4);
            String[] along={"-3 145 -7.6 -90 25","-3 145 -8.5 -90 25","-3 145 -10 -80 25"};
            for(int i=0;i<along.length;i++){say("tp @s "+along[i]);sleep(3);picture("step"+i);}
            mc.execute(mc::stop);
            return;
        }
        if(Boolean.getBoolean("bench.herd")){ // Forty animals and monsters that walk about, for as long as it takes.
            say("fill 4 104 -20 44 104 20 grass_block");
            say("fill 4 105 -20 44 106 20 glass outline");
            String[] all={"cow","sheep","pig","zombie","villager"};
            for(int i=0;i<40;i++) say("summon "+all[i%5]+" "+(8+i%8*4)+" 105 "+(-12+i/8*5));
            sleep(5);
            phase("herd");
            sleep(Integer.getInteger("bench.seconds",20));
            picture("herd");
            phase("end");
            mc.execute(mc::stop);
            return;
        }
        if(Boolean.getBoolean("bench.hud")){ // The hotbar's own picture must not change or vanish while it rests.
            say("gamemode survival");
            say("give @s diamond_pickaxe");
            sleep(4);
            for(int i=0;i<5;i++){
                int slot=i;
                if(i>2) mc.execute(()->mc.player.getInventory().setSelectedSlot(slot));
                sleep(.3);
                panel("hud"+i);
            }
            mc.execute(mc::stop);
            return;
        }
        if(Boolean.getBoolean("bench.lights")){ // For mods that change the light: lamps in the dark.
            if(Boolean.getBoolean("bench.inventory")){ // How long it stands still when it opens.
                mc.execute(()->{
                    long start=System.nanoTime();
                    mc.setScreenAndShow(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(mc.player,mc.player.connection.enabledFeatures(),false));
                    System.err.printf("Bench: the inventory took %.0f ms%n",(System.nanoTime()-start)/1e6);
                });
                sleep(3);
                return;
            }
            if(Boolean.getBoolean("bench.textures")){ // Every texture of the game as it reached the GPU.
                mc.execute(()->{try{mc.getTextureManager().dumpAllSheets(Files.createDirectories(Path.of("textures")));}catch(Exception e){e.printStackTrace();}});
                sleep(12);
                return;
            }
            if(Boolean.getBoolean("bench.plants")){ // Everything with holes, near and far.
                say("fill 2 104 -20 60 104 20 grass_block");
                String[] plants={"cornflower","poppy","fern","short_grass","dandelion","azure_bluet","oak_sapling","allium"};
                for(int x=5;x<56;x+=3) for(int i=0;i<plants.length;i++) say("setblock "+x+" 105 "+((i-4)*(1+x/12)*2+1)+" "+plants[i]);
                sleep(8);
                picture("plants");
                say("tp @s 2 105 0 -90 20");
                sleep(3);
                picture("close");
                return;
            }
            say("time set midnight");
            say("fill 6 104 -14 40 104 14 smooth_stone");
            say("fill 30 105 -14 30 115 14 white_concrete");
            String[] lamps={"soul_lantern","redstone_torch","sea_lantern","shroomlight","crying_obsidian"};
            for(int i=0;i<lamps.length;i++) say("setblock 24 105 "+(-12+i*6)+" "+lamps[i]);
            say("summon cow 20 105 0 {NoAI:1b}");
            if(Boolean.getBoolean("bench.walk")){ // Lamps that change while the light around the player moves.
                sleep(4);
                for(int i=0;i<12;i++){
                    say("tp @s "+(i%2==0?40:0)+" 110 0 -90 10");
                    sleep(.25);
                    say("setblock 24 105 "+(-14+i)+" "+(i%3==0?"soul_lantern":"shroomlight"));
                    sleep(.25);
                    if(i>5) say("setblock 24 105 "+(-14+i-5)+" air");
                    sleep(.5);
                }
                sleep(6);
                picture("walk");
                return;
            }
            // How long until each part of the platform is drawn.
            long placed=System.nanoTime();
            var left=new java.util.concurrent.ConcurrentSkipListSet<String>();
            for(int x=0;x<3;x++) for(int z=-1;z<1;z++) left.add(x+","+z);
            for(int i=0;i<200 && !left.isEmpty();i++){
                mc.execute(()->{for(var r:mc.levelRenderer.visibleSections()){
                    long node=r.getSectionNode();
                    String name=net.minecraft.core.SectionPos.x(node)+","+net.minecraft.core.SectionPos.z(node);
                    if(net.minecraft.core.SectionPos.y(node)==6 && left.contains(name) && r.getSectionMesh().hasRenderableLayers() && left.remove(name))
                        System.err.printf("Bench: %s drawn after %.2f s%n",name,(System.nanoTime()-placed)/1e9);
                }});
                sleep(.05);
            }
            sleep(8);
            picture("lights");
            return;
        }
        var before=threads();
        phase("still");sleep(SCALE);
        picture("still");
        phase("-");
        phase("turn");
        Files.writeString(Path.of("turning"),"");
        sleep(SCALE);
        Files.delete(Path.of("turning"));
        phase("-");
        picture("turn");
        phase("fly");
        for(int i=0;i<SCALE*20;i++){fly(1);Thread.sleep(50);}
        fly(0);
        phase("-");
        if(System.getenv("BENCH_COMPARE")!=null) sleep(4); // Until the flight has ended.
        picture("fly");
        say("tp @s 0 110 0 -90 10");
        chunks(60);
        phase("build");
        // Ten houses of 4000 blocks, one every second.
        for(int i=0;i<10;i++){
            int x=20+(i%5)*18,z=-30+i/5*40;
            say("fill "+x+" 100 "+z+" "+(x+15)+" 115 "+(z+15)+" "+new String[]{"bricks","oak_planks","glass","stone_stairs","oak_leaves"}[i%5]);
            sleep(SCALE/10);
        }
        picture("build");
        phase("hole");
        for(int i=0;i<10;i++){
            int x=20+(i%5)*18,z=-30+i/5*40;
            say("fill "+x+" 40 "+z+" "+(x+15)+" 99 "+(z+15)+" air");
            sleep(SCALE/10);
        }
        phase("mobs");
        say("fill 6 104 -14 40 104 14 grass_block");
        String[] kinds={"cow","villager","sheep","pig","chicken"};
        for(int i=0;i<100;i++) say("summon "+kinds[i%5]+" "+(8+i%10*3)+" 105 "+(-13+i/10*3));
        sleep(SCALE);
        picture("mobs");
        phase("effects");
        for(int i=0;i<SCALE*4;i++){
            say("particle minecraft:campfire_cosy_smoke 14 107 0 4 2 4 0.02 60 force");
            say("particle minecraft:explosion 16 107 0 5 2 5 0 10 force");
            sleep(.25);
        }
        picture("effects");
        phase("leave");
        if(Boolean.getBoolean("bench.leave")){
            mc.execute(()->mc.disconnectFromWorld(net.minecraft.network.chat.Component.empty()));
            until("leaving",60,()->mc.level==null && mc.gui.screen()!=null);
            sleep(2);
        }
        phase("end");
        // What the other threads did meanwhile. They share the few cores with the one that draws.
        var after=threads();
        after.forEach((name,ticks)->{
            long used=(ticks-before.getOrDefault(name,0L))*10;
            if(used>300) System.err.println("Threads: "+name+" "+used+" ms");
        });
        sleep(.3);
    }
    private static java.util.Map<String,Long> threads() throws java.io.IOException {
        var sum=new java.util.TreeMap<String,Long>();
        try(var all=Files.list(Path.of("/proc/self/task"))){
            for(var task:all.toList()) try{
                String stat=Files.readString(task.resolve("stat"));
                int end=stat.lastIndexOf(')');
                var fields=stat.substring(end+2).split(" ");
                sum.merge(stat.substring(stat.indexOf('(')+1,end).replaceAll("[-# ]*[0-9]+$",""),Long.parseLong(fields[11])+Long.parseLong(fields[12]),Long::sum);
            }catch(java.io.IOException gone){}
        }
        return sum;
    }
    private void fly(double speed){
        mc.execute(()->{
            var me=mc.player;
            if(me==null) return;
            me.getAbilities().flying=true;
            me.setDeltaMovement(speed/2,0,0); // Ten blocks a second.
        });
    }
}
