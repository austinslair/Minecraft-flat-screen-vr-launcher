package dev.voxyquest.runtime;

/**
 * Mobs, chests, signs, dropped items and particles are built for one eye and drawn again for
 * the other. Their shapes are the same, only the view is a few centimetres to the side.
 * The renderer notes the draws while this records, and repeats them. Render thread only.
 */
public final class Echo {
    /** The device's own encoder, where Minecraft wraps it. See named.py. */
    public static Keeper keeper;
    /** A pass that can repeat the draws of a part, with everything moved by a matrix. */
    public interface Player{void replay(int part,float[] move);}
    public static final int PARTS=2;
    /** The part being recorded, or below zero. */
    public static int part=-1;
    /** Something was drawn that cannot be repeated. The other eye then builds its own. */
    public static boolean broken;
    /** Goes up when the notes of a part are out of date. */
    public static final int[] turn=new int[PARTS];
    /** Knows whether everything the notes of a part need is still there. */
    public interface Keeper{boolean ready(int part);}
    private Echo(){}
}
