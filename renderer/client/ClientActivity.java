package dev.voxyquest.runtime;

/** Standalone development entry point. Never binds to an existing launcher account. */
public final class ClientActivity extends RuntimeSetup {
    @Override protected boolean client(){return true;}
    @Override protected String title(){return "VoxyQuest   /   Client startup";}
    @Override protected String description(){return "Starts the official Java 1.21.11 demo in a private folder. Checks native textures and offscreen GUI drawing. No game display or controls yet.";}
    @Override protected void preview(){throw new IllegalStateException("Unexpected terrain result");}
}
