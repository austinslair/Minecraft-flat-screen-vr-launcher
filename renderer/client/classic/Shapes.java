package dev.voxyquest.vivecraft;

import dev.voxyquest.runtime.Gles;

/** Notes and repeats draws where Minecraft calls OpenGL itself. See shapes.h. */
final class Shapes {
    static boolean begin(int part){return Gles.shapesBegin(part);}
    static boolean end(){return Gles.shapesEnd();}
    static boolean ready(int part){return Gles.shapesReady(part);}
    static boolean replay(int part){return Gles.shapesReplay(part);}
}
