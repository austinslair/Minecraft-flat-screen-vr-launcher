package org.lwjgl.sdl;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;

public final class SDLKeyboard {
    // GLFW numbers the keys by what is printed on them, SDL by where they are.
    private static final int[] codes=new int[349];
    private static final String LETTERS="ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890",SIGNS="-=[]\\\0;'`,./";
    private static final String[] names=new String[512];
    static{
        for(int i=0;i<36;i++) codes[LETTERS.charAt(i)]=4+i;
        for(int i=0;i<SIGNS.length();i++) codes[SIGNS.charAt(i)]=45+i;
        int[][] others={{32,44},{161,100},{162,50},{256,41},{257,40},{258,43},{259,42},{260,73},{261,76},{262,79},{263,80},{264,81},{265,82},
            {266,75},{267,78},{268,74},{269,77},{280,57},{281,71},{282,83},{283,70},{284,72},{320,98},{330,99},{331,84},{332,85},{333,86},
            {334,87},{335,88},{336,103},{340,225},{341,224},{342,226},{343,227},{344,229},{345,228},{346,230},{347,231},{348,101}};
        codes[0]=0;
        for(var one:others) codes[one[0]]=one[1];
        for(int i=0;i<12;i++){codes[290+i]=58+i;codes[302+i]=104+i;names[58+i]="F"+(i+1);names[104+i]="F"+(i+13);}
        for(int i=1;i<10;i++) codes[320+i]=88+i;
        String[] words={"40Return","41Escape","42Backspace","43Tab","44Space","57CapsLock","70PrintScreen","71ScrollLock","72Pause","73Insert","74Home","75PageUp",
            "76Delete","77End","78PageDown","79Right","80Left","81Down","82Up"};
        for(var word:words) names[Integer.parseInt(word.substring(0,2))]=word.substring(2);
        String[] held={"Left Ctrl","Left Shift","Left Alt","Left GUI","Right Ctrl","Right Shift","Right Alt","Right GUI"};
        System.arraycopy(held,0,names,224,8);
        for(int scan=4;scan<57;scan++) if(names[scan]==null && sign(scan)!=0) names[scan]=String.valueOf((char)sign(scan));
    }
    static int scancode(int key){return key>=0 && key<codes.length?codes[key]:0;}
    /** What the key writes without Shift, letters as capitals. 0 for the others. */
    private static int sign(int scan){
        if(scan>=4 && scan<40) return LETTERS.charAt(scan-4);
        if(scan==50) return '\\';
        return scan>=45 && scan<57?SIGNS.charAt(scan-45):0;
    }
    static int keycode(int scan){
        int sign=sign(scan);
        if(sign!=0) return Character.toLowerCase(sign);
        return switch(scan){
            case 40 -> 13;
            case 41 -> 27;
            case 42 -> 8;
            case 43 -> 9;
            case 44 -> 32;
            case 76 -> 127;
            default -> scan<=0?0:scan|1<<30;
        };
    }
    static boolean typing;
    private static final ByteBuffer state=ByteBuffer.allocateDirect(512);
    static void press(int scan,boolean down){state.put(scan,(byte)(down?1:0));}
    public static ByteBuffer SDL_GetKeyboardState(){return state;}
    public static short SDL_GetModState(){
        int held=0;
        if(state.get(225)!=0) held|=1;
        if(state.get(229)!=0) held|=2;
        if(state.get(224)!=0) held|=64;
        if(state.get(228)!=0) held|=128;
        if(state.get(226)!=0) held|=256;
        if(state.get(230)!=0) held|=512;
        if(state.get(227)!=0) held|=1024;
        if(state.get(231)!=0) held|=2048;
        return (short)held;
    }
    public static int SDL_GetKeyFromScancode(int scan,short held,boolean event){return keycode(scan);}
    /** The way back, which only mods ask for. Like SDL, capitals are found too, with Shift. */
    public static int SDL_GetScancodeFromKey(int key,ShortBuffer held){
        boolean capital=key>='A' && key<='Z';
        int wanted=capital?key+32:key;
        if(held!=null && held.hasRemaining()) held.put(held.position(),(short)(capital?1:0));
        if(wanted!=0) for(int scan=4;scan<state.capacity();scan++) if(keycode(scan)==wanted) return scan;
        return 0;
    }
    public static int SDL_GetScancodeFromName(CharSequence name){
        for(int scan=1;scan<names.length;scan++) if(names[scan]!=null && names[scan].equalsIgnoreCase(name.toString())) return scan;
        return 0;
    }
    public static int SDL_GetKeyFromName(CharSequence name){
        if(name.length()==1) return Character.toLowerCase(name.charAt(0));
        return keycode(SDL_GetScancodeFromName(name));
    }
    public static boolean SDL_HasKeyboard(){return true;}
    public static long SDL_GetKeyboardFocus(){return SDLVideo.window;}
    public static boolean SDL_TextInputActive(long window){return typing;}
    /** For the list of controls. The game has names of its own for keys that write nothing. */
    public static String SDL_GetKeyName(int key){return key>32 && key<127?String.valueOf((char)Character.toUpperCase(key)):null;}
    public static String SDL_GetScancodeName(int scan){return scan>=0 && scan<names.length?names[scan]:null;}
    public static boolean SDL_StartTextInput(long window){typing=true;return true;}
    public static boolean SDL_StopTextInput(long window){typing=false;return true;}
    public static boolean SDL_ClearComposition(long window){return true;}
    public static boolean SDL_SetTextInputArea(long window,SDL_Rect.Buffer area,int cursor){return true;}
    public static boolean SDL_ResetKeyboard(){for(int scan=0;scan<state.capacity();scan++) state.put(scan,(byte)0);return true;}
    public static int nSDL_GetScancodeFromKey(int key,long held){
        return SDL_GetScancodeFromKey(key,held==0?null:org.lwjgl.system.MemoryUtil.memShortBuffer(held,1));
    }
}
