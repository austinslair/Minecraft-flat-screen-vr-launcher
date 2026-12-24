package dev.voxyquest.vivecraft;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.GameRenderer;
import org.vivecraft.client_vr.VRState;
import org.vivecraft.client_vr.render.helpers.GuiRenderHelper;
import org.vivecraft.client_vr.render.helpers.RenderHelper;

/**
 * The menu hangs in the room as a panel, and the game made all of it anew for each frame. A mod
 * with an interface of its own can need longer for that than a frame lasts, above all in the
 * first half minute. While there is no world the panel then stays for a frame or two, and only
 * the room around it follows the head. VivecraftHooks calls this in place of the game.
 *
 * While playing the panel has the hotbar, the hearts and the chat. On a headset a tenth of each
 * frame went into those, though they hardly change. So they are made 30 to 40 times a second, at
 * once when the player picks another slot, and not in a frame that also holds a step of the game.
 */
public final class QuestPanel {
    private static final int MOST=Integer.getInteger("voxy.panelRest",2);
    private static final double WORTH=3.0; // ms
    private static boolean held,pointed;
    private static int rest;
    private static double cost;
    private static long spent;
    private static Object screen,world;
    private static final long CALM=Integer.getInteger("voxy.hudRest",24)*1_000_000L; // 0 makes it for every frame.
    private static long made,step;
    private static int slot;
    /** Whether the hotbar and the rest of it can stay as they are for this frame. */
    private static boolean calm(Minecraft mc,Object now){
        if(CALM==0 || !VRState.VR_RUNNING || mc.level==null || mc.player==null || now!=null || mc.gui.overlay()!=null){world=null;return false;}
        long time=System.nanoTime(),age=time-made,tick=mc.level.getGameTime();
        int chosen=mc.player.getInventory().getSelectedSlot();
        boolean same=world==mc.level && slot==chosen,stepped=tick!=step;
        world=mc.level;slot=chosen;step=tick;
        if(same && age<(stepped?CALM*2:CALM)) return true;
        made=time;
        return false;
    }
    public static void extract(GameRenderer renderer,DeltaTracker time,boolean advance){
        var mc=Minecraft.getInstance();
        Object now=mc.gui.screen();
        boolean menu=pointed && VRState.VR_RUNNING && mc.level==null && now!=null && now==screen && mc.isGameLoadFinished() && mc.gui.overlay()==null;
        screen=now;
        held=calm(mc,now) || menu && rest-->0;
        if(held) return;
        if(!menu) cost=0;
        long start=System.nanoTime();
        renderer.extract(time,advance);
        spent=System.nanoTime()-start;
    }
    public static void render(GameRenderer renderer){
        if(held) return;
        long start=System.nanoTime();
        renderer.render();
        cost+=((spent+System.nanoTime()-start)/1e6-cost)*.2;
        rest=(int)Math.min(MOST,cost/WORTH);
    }
    /** The pointer is part of the panel. Without a new panel it would leave a trail. */
    public static void pointer(GuiGraphicsExtractor graphics,int x,int y){
        pointed=true;
        if(!held) RenderHelper.drawMouseMenuQuad(graphics,x,y);
    }
    public static void finish(){if(!held) GuiRenderHelper.finish();}
}
