package dev.voxyquest.vivecraft;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import dev.voxyquest.runtime.ClientEntry;

public final class QuestStartup implements PreLaunchEntrypoint {
    public void onPreLaunch(){
        if(Boolean.getBoolean("voxy.checkOnly")) return;
        try{
            ClientEntry.stage("Vivecraft 1.3.19 loaded by Fabric");
            ClientEntry.initializePlatform();
        }catch(Exception e){throw new IllegalStateException("Voxy GLES platform startup",e);}
    }
}
