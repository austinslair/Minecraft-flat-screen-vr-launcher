package org.lwjgl.sdl;

import java.util.ArrayDeque;
import org.lwjgl.glfw.*;
import static org.lwjgl.glfw.GLFW.*;

/** Turns what arrives at the GLFW window into SDL's events. ClientPlatform delivers it. Game thread only. */
public final class SDLEvents {
    private static final int QUIT=528,RESIZED=518,PIXELS=519,MINIMIZED=521,RESTORED=523,FOCUS=526,NO_FOCUS=527,
        KEY_DOWN=768,KEY_UP=769,TEXT=771,MOVED=1024,PRESSED=1025,RELEASED=1026,WHEEL=1027;
    private static final ArrayDeque<SDL_Event> waiting=new ArrayDeque<>();
    static int buttons;
    private static boolean polled;
    static void listen(long window){
        glfwSetKeyCallback(window,(w,key,code,action,held)->{
            int scan=SDLKeyboard.scancode(key);
            if(scan==0) return;
            SDLKeyboard.press(scan,action!=GLFW_RELEASE);
            var e=new SDL_Event(action==GLFW_RELEASE?KEY_UP:KEY_DOWN);
            e.a=scan;e.b=SDLKeyboard.keycode(scan);e.c=SDLKeyboard.SDL_GetModState();
            e.repeat=action==GLFW_REPEAT;
            waiting.add(e);
        });
        glfwSetCharCallback(window,(w,codepoint)->{
            if(!SDLKeyboard.typing) return; // The key that opens the chat is not part of the text.
            var e=new SDL_Event(TEXT);
            e.text=Character.toString(codepoint);
            waiting.add(e);
        });
        glfwSetCursorPosCallback(window,(w,x,y)->{
            var e=new SDL_Event(MOVED);
            e.x=(float)x;e.y=(float)y;
            e.dx=e.x-SDLMouse.x;e.dy=e.y-SDLMouse.y;
            SDLMouse.x=e.x;SDLMouse.y=e.y;
            waiting.add(e);
        });
        glfwSetMouseButtonCallback(window,(w,button,action,held)->{
            var e=new SDL_Event(action==GLFW_RELEASE?RELEASED:PRESSED);
            e.a=button==GLFW_MOUSE_BUTTON_RIGHT?3:button==GLFW_MOUSE_BUTTON_MIDDLE?2:button+1;
            e.x=SDLMouse.x;e.y=SDLMouse.y; // Where it was then. It may have moved on before the game asks.
            if(action==GLFW_RELEASE) buttons&=~(1<<e.a-1);else buttons|=1<<e.a-1;
            waiting.add(e);
        });
        glfwSetScrollCallback(window,(w,x,y)->{
            var e=new SDL_Event(WHEEL);
            e.x=(float)x;e.y=(float)y;
            waiting.add(e);
        });
        glfwSetWindowSizeCallback(window,(w,width,height)->size(RESIZED,width,height));
        glfwSetFramebufferSizeCallback(window,(w,width,height)->size(PIXELS,width,height));
        glfwSetWindowFocusCallback(window,(w,on)->waiting.add(new SDL_Event(on?FOCUS:NO_FOCUS)));
        glfwSetWindowIconifyCallback(window,(w,on)->waiting.add(new SDL_Event(on?MINIMIZED:RESTORED)));
        glfwSetWindowCloseCallback(window,w->waiting.add(new SDL_Event(QUIT)));
    }
    private static void size(int type,int width,int height){
        var e=new SDL_Event(type);
        e.a=width;e.b=height;
        waiting.add(e);
    }
    public static void SDL_PumpEvents(){glfwPollEvents();}
    public static boolean SDL_PollEvent(SDL_Event out){
        if(!polled){polled=true;glfwPollEvents();}
        var next=waiting.poll();
        if(next==null){polled=false;return false;}
        out.set(next);
        return true;
    }
    public static void SDL_FlushEvents(int first,int last){waiting.removeIf(e->e.type>=first && e.type<=last);}
    public static long SDL_GetWindowFromEvent(SDL_Event e){return SDLVideo.window;}
}
