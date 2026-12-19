package dev.voxyquest.bridge;
import java.io.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class WorldImportTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private InputStream archive(String... names) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(data)) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                GZIPOutputStream gzip = new GZIPOutputStream(zip);
                gzip.write(new byte[]{10,0,0,0});
                gzip.finish();
                zip.closeEntry();
            }
        }
        return new ByteArrayInputStream(data.toByteArray());
    }
    @Test public void copiesWithoutReplacing() throws Exception {
        File root = temp.getRoot().getCanonicalFile();
        assertEquals("Lake", WorldImport.install(archive("saves/Lake/level.dat","saves/Lake/region/a.mca","saves/Lake/session.lock"), root,"backup"));
        assertTrue(new File(root,"saves/Lake/region/a.mca").isFile());
        assertFalse(new File(root,"saves/Lake/session.lock").exists());
        assertEquals("Lake (2)", WorldImport.install(archive("level.dat"), root,"Lake"));
    }
    @Test public void rejectsUnsafeOrAmbiguousArchives() throws Exception {
        File root = temp.getRoot().getCanonicalFile();
        for (InputStream in : new InputStream[]{archive("level.dat","../escape"),archive("a/level.dat","b/level.dat"),archive("foo")}) {
            assertThrows(IOException.class, () -> WorldImport.install(in,root,"test"));
            assertEquals(0,root.list().length);
        }
    }
}
