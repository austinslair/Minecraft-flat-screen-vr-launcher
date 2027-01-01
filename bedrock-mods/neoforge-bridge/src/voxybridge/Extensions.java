package voxybridge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.stream.Stream;
import java.util.zip.*;

/**
 * Hands the extensions of Geyser in the mods folder to the Geyser inside ViaProxy. That one has its own copies of
 * some libraries under other names than the Geyser for Fabric, NeoForge or servers, so those names change too.
 */
final class Extensions {
    private static final String NEW = "org/geysermc/geyser/platform/viaproxy/shaded/", FABRIC = "org/geysermc/geyser/shaded/", NEOFORGE = "org/geysermc/geyser/platform/neoforge/shaded/";

    static void copy(Path mods, Path to) throws IOException {
        try (Stream<Path> old = Files.list(to)) { for (Path one : old.filter(file -> file.toString().endsWith(".jar")).toList()) Files.delete(one); }
        if (!Files.isDirectory(mods)) return;
        try (Stream<Path> jars = Files.list(mods)) {
            for (Path jar : jars.filter(file -> file.toString().endsWith(".jar")).toList()) try (var in = new ZipFile(jar.toFile())) {
                if (in.getEntry("extension.yml") == null) continue;
                try (var out = new ZipOutputStream(Files.newOutputStream(to.resolve(jar.getFileName().toString())))) {
                    for (var entries = in.entries(); entries.hasMoreElements();) {
                        ZipEntry entry = entries.nextElement();
                        if (entry.isDirectory()) continue;
                        byte[] data = in.getInputStream(entry).readAllBytes();
                        out.putNextEntry(new ZipEntry(entry.getName()));
                        out.write(entry.getName().endsWith(".class") ? names(data) : data);
                    }
                }
            } catch (ZipException broken) { } // Not for us.
        }
    }

    /** Only the texts of a class change. They are in one table at its start, whatever is behind stays as it is. */
    private static byte[] names(byte[] type) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(type));
        var bytes = new ByteArrayOutputStream(type.length + 512);
        var out = new DataOutputStream(bytes);
        out.writeLong(in.readLong());
        int count = in.readUnsignedShort();
        out.writeShort(count);
        for (int i = 1; i < count; i++) {
            int kind = in.readUnsignedByte();
            out.writeByte(kind);
            if (kind == 1) {
                byte[] text = new byte[in.readUnsignedShort()];
                in.readFully(text);
                String words = new String(text, StandardCharsets.ISO_8859_1); // Keeps every byte.
                for (String old : new String[] {FABRIC, NEOFORGE}) words = words.replace(old, NEW).replace(old.replace('/', '.'), NEW.replace('/', '.'));
                text = words.getBytes(StandardCharsets.ISO_8859_1);
                out.writeShort(text.length);
                out.write(text);
            } else {
                int size = switch (kind) { case 3, 4, 9, 10, 11, 12, 17, 18 -> 4; case 5, 6 -> 8; case 7, 8, 16, 19, 20 -> 2; case 15 -> 3; default -> throw new IOException("Unknown kind of class"); };
                out.write(in.readNBytes(size));
                if (size == 8) i++;
            }
        }
        in.transferTo(out);
        return bytes.toByteArray();
    }
}
