package dev.voxyquest.bridge;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

final class WorldImport {
    private static final long LIMIT = 8L << 30;

    private static long copy(InputStream in, File target, long remaining) throws IOException {
        byte[] block = new byte[65536];
        long untilCheck = 0;
        try (OutputStream out = Files.newOutputStream(target.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW)) {
            for (int n; (n = in.read(block)) != -1;) {
                remaining -= n;
                if (remaining < 0) throw new IOException("World exceeds the 8 GiB import limit.");
                if (untilCheck <= 0) {
                    if (target.getParentFile().getUsableSpace() < (128L << 20))
                        throw new IOException("Free up storage and try again.");
                    untilCheck = 16 << 20;
                }
                out.write(block, 0, n);
                untilCheck -= n;
            }
        }
        return remaining;
    }

    // Caller owns the document stream. Only the new staging directory is disposable.
    static synchronized String install(InputStream input, File instance, String title) throws IOException {
        File stage = Files.createTempDirectory(instance.toPath(), ".import-").toFile();
        try {
            File archive = new File(stage, "source.zip");
            copy(input, archive, LIMIT);
            File world = new File(stage, "world");
            Files.createDirectory(world.toPath());
            try (ZipFile zip = new ZipFile(archive)) {
                if (zip.size() > 50000) throw new IOException("Too many files in this ZIP.");
                String prefix = null;
                for (ZipEntry e : Collections.list(zip.entries())) {
                    String path = e.getName();
                    if (path.startsWith("/") || path.contains("\\") || path.contains(":") ||
                            path.contains("//") || path.length() > 1024 || path.split("/").length > 48 ||
                            Arrays.asList(path.split("/")).contains("..") || Arrays.asList(path.split("/")).contains("."))
                        throw new IOException("Unsafe ZIP path.");
                    if (path.startsWith("__MACOSX/")) continue;
                    if (path.equals("level.dat") || path.endsWith("/level.dat")) {
                        if (prefix != null) throw new IOException("Choose a ZIP with just one world.");
                        prefix = path.substring(0, path.length() - 9);
                    }
                }
                if (prefix == null) throw new IOException("Choose a Java world ZIP containing level.dat.");
                if (!prefix.isEmpty()) title = new File(prefix).getName();
                long remaining = LIMIT;
                for (ZipEntry e : Collections.list(zip.entries())) {
                    if (e.isDirectory() || !e.getName().startsWith(prefix)) continue;
                    String part = e.getName().substring(prefix.length());
                    if (part.equals("session.lock") || part.startsWith("__MACOSX/")) continue;
                    File target = new File(world, part);
                    if (!target.getCanonicalPath().startsWith(world.getCanonicalPath() + File.separator))
                        throw new IOException("Unsafe ZIP path.");
                    Files.createDirectories(target.getParentFile().toPath());
                    try (InputStream entry = zip.getInputStream(e)) {
                        remaining = copy(entry, target, remaining);
                    }
                }
            }
            try (InputStream raw = new FileInputStream(new File(world, "level.dat"));
                 InputStream nbt = new GZIPInputStream(raw)) {
                if (nbt.read() != 10) throw new IOException("Invalid Java world header.");
                byte[] buffer = new byte[8192];
                int total = 0;
                for (int n; (n = nbt.read(buffer)) != -1;)
                    if ((total += n) > (64 << 20)) throw new IOException("Oversized world metadata.");
            }
            File saves = new File(instance, "saves");
            if (!saves.equals(saves.getCanonicalFile())) throw new IOException("Invalid saves folder.");
            Files.createDirectories(saves.toPath());
            String base = title.replaceAll("[^\\p{L}\\p{N} _()-]", "_").trim();
            if (base.isEmpty()) base = "Imported world";
            base = base.substring(0, Math.min(60, base.length()));
            File dest = new File(saves, base);
            for (int i = 2; dest.exists(); i++) dest = new File(saves, base + " (" + i + ")");
            Files.move(world.toPath(), dest.toPath());
            return dest.getName();
        } finally {
            remove(stage);
        }
    }

    private static void remove(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) remove(child);
        file.delete();
    }
}
