package pojlib.util;

import java.io.File;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class VivecraftSwitchTest {
    @Test public void canInstallOnlyOnceOnQuestBuild() throws Exception {
        String path = System.getenv("VOXYQUEST_VIVECRAFT_TEST_JAR");
        org.junit.Assume.assumeNotNull(path);
        File jar = new File(path);
        String hook = VivecraftSwitch.MIXIN + ".class";
        String bridge = VivecraftSwitch.LOADER + ".class";
        byte[] mixin = ModJarPatcher.readEntry(jar, hook);
        byte[] loader = ModJarPatcher.readEntry(jar, bridge);
        assertNotNull(hook, mixin);
        assertNotNull(bridge, loader);
        Map<String, byte[]> edits = VivecraftSwitch.changes(mixin, loader);
        assertNotNull("Vivecraft toggle and server flag must be recognized", edits);
        assertEquals(2, edits.size());
        assertTrue(VivecraftSwitch.changes(edits.get(hook), edits.get(bridge)).isEmpty());
        assertNull(VivecraftSwitch.changes(edits.get(hook), loader));
        assertNull(VivecraftSwitch.changes(loader, mixin));
    }
}
