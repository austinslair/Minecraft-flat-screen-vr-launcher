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
 */
public final class QuestPanel {
    private static final int MOST=Integer.getInteger("voxy.panelRest",2);
    private static final double WORTH=3.0; // ms
    private static boolean held,pointed;
    private static int rest;
    private static double cost;
    private static long spent;
    private static Object screen;
    public static void extract(GameRenderer renderer,DeltaTracker time,boolean advance){
        var mc=Minecraft.getInstance();
        Object now=mc.gui.screen();
        boolean menu=pointed && VRState.VR_RUNNING && mc.level==null && now!=null && now==screen && mc.isGameLoadFinished() && mc.gui.overlay()==null;
        screen=now;
        held=menu && rest-->0;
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
