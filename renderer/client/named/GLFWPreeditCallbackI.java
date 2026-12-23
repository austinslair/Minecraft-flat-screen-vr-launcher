package org.lwjgl.glfw;

/** Text that is not final yet. Android has its own keyboard for that, so nothing ever calls this. */
@FunctionalInterface public interface GLFWPreeditCallbackI {
    void invoke(long window,int count,long text,int blocks,long sizes,int focused,int caret);
}
