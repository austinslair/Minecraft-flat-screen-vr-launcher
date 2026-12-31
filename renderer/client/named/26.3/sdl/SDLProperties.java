package org.lwjgl.sdl;

import java.util.HashMap;
import java.util.Map;

/**
 * Lists of named values. Mods fill them for a file window. The one of the game's window would
 * hold its handle in Windows, macOS or X11, which there is none of here.
 */
public final class SDLProperties {
    private static final Map<Integer,Map<String,Object>> all=new HashMap<>();
    private static int last;
    public static synchronized int SDL_CreateProperties(){all.put(++last,new HashMap<>());return last;}
    public static synchronized void SDL_DestroyProperties(int of){all.remove(of);}
    private static synchronized boolean set(int of,CharSequence name,Object value){
        var list=all.get(of);
        if(list==null) return SDLError.fail("Unknown properties");
        list.put(name.toString(),value);
        return true;
    }
    static synchronized Object get(int of,String name){return all.getOrDefault(of,Map.of()).get(name);}
    public static boolean SDL_SetPointerProperty(int of,CharSequence name,long value){return set(of,name,value);}
    public static boolean SDL_SetNumberProperty(int of,CharSequence name,long value){return set(of,name,value);}
    public static boolean SDL_SetBooleanProperty(int of,CharSequence name,boolean value){return set(of,name,value);}
    public static boolean SDL_SetStringProperty(int of,CharSequence name,CharSequence value){return set(of,name,value==null?null:value.toString());}
    public static long SDL_GetPointerProperty(int of,CharSequence name,long otherwise){return get(of,name.toString()) instanceof Long value?value:otherwise;}
}
