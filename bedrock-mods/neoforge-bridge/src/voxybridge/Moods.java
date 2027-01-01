package voxybridge;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** The fog of the biomes of mods, and the pictures of the sky that mods change. */
final class Moods {
    /** Which fog each player without mods stands in, by name. voxylan/Lan.java shows it. */
    private static final Map<String, String> NOW = new ConcurrentHashMap<>();
    static { System.getProperties().put("voxybridge.fog", NOW); }

    static void make(Map<String, byte[]> files) {
        var game = Minecraft.getInstance();
        for (String picture : List.of("sun", "clouds", "end_sky", "moon_phases")) {
            var found = game.getResourceManager().getResource(ResourceLocation.withDefaultNamespace("textures/environment/" + picture + ".png"));
            if (found.isPresent() && !found.get().sourcePackId().equals("vanilla")) try (var in = found.get().open()) { files.put("textures/environment/" + picture + ".png", in.readAllBytes()); } catch (java.io.IOException usual) { }
        }
        for (var biome : game.level.registryAccess().registryOrThrow(Registries.BIOME).entrySet()) {
            var id = biome.getKey().location();
            if (!Bridge.modded(id)) continue;
            String color = String.format("#%06x", biome.getValue().getFogColor() & 0xffffff);
            for (boolean thick : new boolean[] {false, true}) {
                var air = Map.of("fog_start", thick ? 0.05 : 0.92, "fog_end", thick ? 0.5 : 1.0, "fog_color", color, "render_distance_type", "render");
                Looks.json(files, "fogs/" + name(id, thick).substring(5) + ".json", Map.of("format_version", "1.16.100", "minecraft:fog_settings",
                    Map.of("description", Map.of("identifier", name(id, thick)), "distance", Map.of("air", air, "weather", air))));
            }
        }
    }

    private static String name(ResourceLocation biome, boolean thick) { return "voxy:" + biome.getNamespace() + "_" + biome.getPath().replace('/', '_') + (thick ? "_thick" : ""); }

    static void tick(PlayerTickEvent.Post event) {
        if (!Bridge.any || event.getEntity().tickCount % 20 != 0 || !(event.getEntity() instanceof ServerPlayer player) || player.connection == null || !Bridge.plain(player.connection.getConnection())) return;
        var at = player.blockPosition();
        var biome = player.level().getBiome(at).unwrapKey().map(key -> key.location()).orElse(null);
        String who = player.getGameProfile().getName();
        if (!Bridge.modded(biome)) { NOW.remove(who); return; }
        boolean thick;
        try { thick = DimensionSpecialEffects.forType(player.level().dimensionType()).isFoggyAt(at.getX(), at.getZ()); } catch (RuntimeException needsPlayer) { thick = false; }
        NOW.put(who, name(biome, thick));
    }

    static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        NOW.remove(event.getEntity().getGameProfile().getName());
        if (event.getEntity() instanceof ServerPlayer player) Screens.left(player);
    }
}
