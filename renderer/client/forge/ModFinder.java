package dev.voxyquest.runtime;

import java.nio.file.Path;
import net.minecraftforge.fml.loading.moddiscovery.ModsFolderLocator;

/** Newer Forge takes mods only from its own folder. This is a second folder, with those that come with the app. */
public final class ModFinder extends ModsFolderLocator {
    public ModFinder() throws ReflectiveOperationException {
        for(String name:new String[]{"modFolder","customName"}){
            var field=ModsFolderLocator.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(this,name.equals("modFolder")?Path.of(System.getProperty("voxy.managed")):"VoxyQuest");
        }
    }
}
