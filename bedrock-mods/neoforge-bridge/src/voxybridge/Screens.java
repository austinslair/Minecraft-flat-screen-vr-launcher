package voxybridge;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.BossEvent;

/**
 * Pictures over the whole screen, as The Broken Script shows them. The pack has each one in the HUD of Bedrock, where
 * it is seen for as long as the title is its code. A code is made of colors only, so the title itself stays empty.
 */
final class Screens {
    private static final int MOST = 512;
    /** The codes of each picture. One that moves has several. */
    private static volatile Map<ResourceLocation, List<String>> codes = Map.of();
    private static final Map<UUID, Integer> SHOWN = new ConcurrentHashMap<>();
    private static final Map<String, ServerBossEvent> BARS = new ConcurrentHashMap<>();
    private final Map<String, byte[]> files;
    private final Map<ResourceLocation, List<String>> found = new HashMap<>();
    private final List<Object> controls = new ArrayList<>();

    private Screens(Map<String, byte[]> files) { this.files = files; }

    static void make(Map<String, byte[]> files) {
        var screens = new Screens(files);
        var manager = Minecraft.getInstance().getResourceManager();
        for (var one : new TreeMap<>(manager.listResources("textures/screens", name -> Bridge.modded(name) && name.getPath().endsWith(".png"))).entrySet()) try (var in = one.getValue().open(); var image = NativeImage.read(in)) {
            var moving = manager.getResource(one.getKey().withSuffix(".anim.json"));
            if (moving.isEmpty()) { screens.add(one.getKey(), image, 0, 0, image.getWidth(), image.getHeight()); continue; }
            JsonObject about;
            try (Reader words = moving.get().openAsReader()) { about = JsonParser.parseReader(words).getAsJsonObject(); }
            int frames = about.get("frames").getAsInt(), across = about.has("cols") ? about.get("cols").getAsInt() : 1, down = (frames + across - 1) / across;
            int wide = image.getWidth() / across, high = image.getHeight() / down, steps = Math.min(frames, 6);
            for (int step = 0; step < steps; step++) {
                int frame = step * frames / steps;
                screens.add(one.getKey(), image, frame % across * wide, frame / across * high, wide, high);
            }
        } catch (IOException | RuntimeException unreadable) {
            System.out.println("Bedrock Bridge: no picture " + one.getKey() + ", " + unreadable);
        }
        if (!screens.controls.isEmpty()) Looks.json(files, "ui/hud_screen.json", Map.of("namespace", "hud",
            "root_panel", Map.of("modifications", List.of(Map.of("array_name", "controls", "operation", "insert_back", "value", screens.controls)))));
        codes = screens.found;
    }

    private void add(ResourceLocation id, NativeImage image, int left, int top, int wide, int high) throws IOException {
        int number = controls.size();
        int less = Math.max(1, (Math.max(wide, high) + MOST - 1) / MOST);
        String file = "textures/voxy/screens/" + number;
        try (var small = new NativeImage(Math.max(1, wide / less), Math.max(1, high / less), false)) {
            for (int y = 0; y < small.getHeight(); y++) for (int x = 0; x < small.getWidth(); x++) small.setPixelRGBA(x, y, mean(image, left + x * less, top + y * less, less));
            files.put(file + ".png", small.asByteArray());
        }
        String hex = String.format("%03x", number);
        String code = "§0§" + hex.charAt(0) + "§" + hex.charAt(1) + "§" + hex.charAt(2);
        found.computeIfAbsent(id, one -> new ArrayList<>()).add(code);
        controls.add(Map.of("voxy_picture_" + number, Map.of("type", "image", "size", List.of("100%", "100%"), "layer", 200, "texture", file, "keep_ratio", false, "visible", false,
            "bindings", List.of(Map.of("binding_name", "#hud_title_text_string"),
                Map.of("binding_type", "view", "source_property_name", "(#hud_title_text_string = '" + sent(code) + "')", "target_property_name", "#visible")))));
    }

    /** Geyser ends all formats before it begins another. */
    private static String sent(String code) { return code.replaceAll("§(.)", "§r§$1"); }

    private static int mean(NativeImage image, int left, int top, int size) {
        long a = 0, b = 0, g = 0, r = 0;
        int count = 0;
        for (int y = top; y < Math.min(top + size, image.getHeight()); y++) for (int x = left; x < Math.min(left + size, image.getWidth()); x++, count++) {
            int color = image.getPixelRGBA(x, y), alpha = color >>> 24;
            a += alpha; b += (color >> 16 & 255) * alpha; g += (color >> 8 & 255) * alpha; r += (color & 255) * alpha;
        }
        return a == 0 ? 0 : (int) (a / count) << 24 | (int) (b / a) << 16 | (int) (g / a) << 8 | (int) (r / a);
    }

    /** What a mod tells its own half in the other game to draw. Its classes are only known by name here. */
    static void told(ServerPlayer player, Object payload) {
        String kind = payload.getClass().getSimpleName();
        try {
            switch (kind) {
                case "ShowOverlayPacket" -> start(player, List.of(read(payload, "data")));
                case "OverlayQueuePacket" -> start(player, (List<?>) read(payload, "data"));
                case "ClearOverlaysPacket" -> { if (SHOWN.containsKey(player.getUUID())) { SHOWN.merge(player.getUUID(), 1, Integer::sum); clear(player); } }
                default -> {
                    if (!kind.contains("BossBar")) return;
                    Object bar = read(payload, "data");
                    bar(player, bar.getClass().getSimpleName().replaceAll("BossBar.*", ""), (float) read(bar, "value"), (boolean) read(bar, "show"));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException other) { } // Another mod with the same name.
    }

    private static void start(ServerPlayer player, List<?> pictures) throws ReflectiveOperationException {
        int turn = SHOWN.merge(player.getUUID(), 1, Integer::sum);
        long ticks = 0;
        boolean any = false;
        for (Object one : pictures) {
            var steps = codes.get((ResourceLocation) read(one, "texture"));
            long stay = Math.max(1, Math.min(1200, (long) read(one, "duration")));
            try { ticks += (long) read(one, "delay"); } catch (NoSuchFieldException atOnce) { }
            if (steps != null) {
                any = true;
                for (int step = 0; step < steps.size(); step++) {
                    String code = steps.get(step);
                    later(player, turn, ticks + stay * step / steps.size(), () -> {
                        player.connection.send(new ClientboundSetTitlesAnimationPacket(0, (int) stay + 20, 0));
                        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(code)));
                    });
                }
            }
            ticks += stay;
        }
        if (any) later(player, turn, ticks, () -> clear(player));
    }

    /** An empty title first, as the HUD keeps the last one. */
    private static void clear(ServerPlayer player) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(0, 1, 0));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("§0")));
        player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 70, 20));
    }

    private static void later(ServerPlayer player, int turn, long ticks, Runnable work) {
        CompletableFuture.delayedExecutor(ticks * 50, TimeUnit.MILLISECONDS, player.server).execute(() -> { if (SHOWN.getOrDefault(player.getUUID(), 0) == turn && !player.hasDisconnected()) work.run(); });
    }

    private static void bar(ServerPlayer player, String name, float value, boolean show) {
        String key = player.getUUID() + name;
        var bar = BARS.get(key);
        if (!show) { if (bar != null) { bar.removeAllPlayers(); BARS.remove(key); } return; }
        if (bar == null) {
            BARS.put(key, bar = new ServerBossEvent(Component.literal(name.equals("Integ") ? "Integrity" : name), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS));
            bar.addPlayer(player);
        }
        bar.setProgress(Math.max(0, Math.min(1, value)));
    }

    static void left(ServerPlayer player) {
        SHOWN.remove(player.getUUID());
        BARS.entrySet().removeIf(one -> { if (!one.getKey().startsWith(player.getUUID().toString())) return false; one.getValue().removeAllPlayers(); return true; });
    }

    private static Object read(Object from, String name) throws ReflectiveOperationException {
        for (Class<?> type = from.getClass(); type != null; type = type.getSuperclass()) try {
            var field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(from);
        } catch (NoSuchFieldException above) { }
        throw new NoSuchFieldException(name);
    }
}
