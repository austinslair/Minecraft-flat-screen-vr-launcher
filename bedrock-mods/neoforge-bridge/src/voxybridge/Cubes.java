package voxybridge;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;

/**
 * Blocks of mods that are a whole cube or a plant get their real pictures. They travel as states of Minecraft's own
 * blocks that worlds hardly have: note blocks that sound like a monster's head, and tripwires cut with shears.
 * Geyser shows each of those as a block of its own, see voxylan/Lan.java.
 */
final class Cubes {
    private static final String[] FACES = {"up", "down", "north", "south", "east", "west"};
    private final Map<String, byte[]> files;
    private final Map<Block, BlockState> carriers = new IdentityHashMap<>();
    private final Map<String, Object> pictures = new TreeMap<>();
    private final Set<String> clear = new HashSet<>();
    /** Each: carrier, name, kind, then a picture and "1" for one with holes for every face, and how much it glows. */
    private final List<String[]> made = new ArrayList<>();

    private Cubes(Map<String, byte[]> files) { this.files = files; }

    static List<String[]> make(Map<String, byte[]> files) {
        var cubes = new Cubes(files);
        var solid = new ArrayDeque<BlockState>();
        for (BlockState state : Blocks.NOTE_BLOCK.getStateDefinition().getPossibleStates())
            if (!state.getValue(NoteBlock.INSTRUMENT).isTunable()) solid.add(state);
        var thin = new ArrayDeque<BlockState>();
        for (BlockState state : Blocks.TRIPWIRE.getStateDefinition().getPossibleStates())
            if (state.getValue(TripWireBlock.DISARMED) && state.getValue(TripWireBlock.POWERED)) thin.add(state);
        for (Block block : BuiltInRegistries.BLOCK) {
            var id = BuiltInRegistries.BLOCK.getKey(block);
            if (id.getNamespace().equals("minecraft") || block.defaultBlockState().isAir() || block instanceof LiquidBlock) continue;
            try { cubes.add(id, block, solid, thin); } catch (IOException | RuntimeException other) { } // It stays the most similar one.
        }
        if (!cubes.pictures.isEmpty()) files.put("textures/terrain_texture.json", new Gson().toJson(Map.of("resource_pack_name", "voxy", "texture_name", "atlas.terrain", "padding", 8, "num_mip_levels", 4, "texture_data", cubes.pictures)).getBytes());
        Bridge.carry(cubes.carriers);
        return cubes.made;
    }

    private void add(ResourceLocation id, Block block, Deque<BlockState> solid, Deque<BlockState> thin) throws IOException {
        var variants = read(id.withPath("blockstates/" + id.getPath() + ".json")).getAsJsonObject("variants");
        if (variants == null || variants.isEmpty()) return;
        JsonElement first = variants.entrySet().iterator().next().getValue();
        if (first.isJsonArray()) first = first.getAsJsonArray().get(0);
        var textures = new HashMap<String, String>();
        String model = first.getAsJsonObject().get("model").getAsString(), kind = null;
        while (kind == null) {
            var name = ResourceLocation.parse(model);
            kind = name.getNamespace().equals("minecraft") ? switch (name.getPath()) {
                case "block/cube", "block/cube_all", "block/cube_column", "block/cube_bottom_top", "block/cube_top", "block/orientable", "block/orientable_with_bottom" -> name.getPath().substring(6);
                case "block/cross", "block/tinted_cross" -> "cross";
                default -> null;
            } : null;
            var json = read(name.withPath("models/" + name.getPath() + ".json"));
            if (json.has("textures")) for (var entry : json.getAsJsonObject("textures").entrySet()) if (entry.getValue().isJsonPrimitive()) textures.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
            if (kind != null) break;
            if (json.has("elements") || !json.has("parent")) return;
            model = json.get("parent").getAsString();
        }
        var line = new ArrayList<String>();
        for (String face : FACES) {
            String texture = textures.get(kind.equals("cross") ? "cross" : face);
            if (texture == null) texture = textures.get(switch (kind) {
                case "cube_all" -> "all";
                case "cube_column" -> face.equals("up") || face.equals("down") ? "end" : "side";
                case "cube_bottom_top", "cube_top" -> face.equals("up") ? "top" : face.equals("down") && kind.equals("cube_bottom_top") ? "bottom" : "side";
                case "orientable", "orientable_with_bottom" -> face.equals("up") ? "top" : face.equals("down") ? textures.containsKey("bottom") ? "bottom" : "top" : face.equals("north") ? "front" : "side";
                default -> "particle";
            });
            for (int depth = 0; texture != null && texture.startsWith("#") && depth < 8; depth++) texture = textures.get(texture.substring(1));
            if (texture == null) return;
            String picture = picture(ResourceLocation.parse(texture));
            line.add(picture);
            line.add(clear.contains(picture) ? "1" : "0");
        }
        boolean plant = kind.equals("cross");
        // A cube that one can walk through would stop Bedrock players, and the other way round.
        boolean open = block.defaultBlockState().getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO).isEmpty();
        BlockState carrier = (open ? thin : solid).poll();
        if (carrier == null) return;
        carriers.put(block, carrier);
        line.addAll(0, List.of(name(carrier), id.getNamespace() + "_" + id.getPath().replace('/', '_'), plant ? "cross" : "cube"));
        line.add(Integer.toString(block.defaultBlockState().getLightEmission()));
        made.add(line.toArray(String[]::new));
    }

    private static String name(BlockState state) {
        var words = new StringJoiner(",", BuiltInRegistries.BLOCK.getKey(state.getBlock()) + "[", "]");
        state.getProperties().stream().sorted(Comparator.comparing(Property::getName)).forEach(property -> words.add(property.getName() + "=" + value(state, property)));
        return words.toString();
    }

    private static <T extends Comparable<T>> String value(BlockState state, Property<T> property) { return property.getName(state.getValue(property)); }

    private String picture(ResourceLocation texture) throws IOException {
        String name = "voxy_" + texture.getNamespace() + "_" + texture.getPath().replace('/', '_');
        if (pictures.containsKey(name)) return name;
        try (var in = Minecraft.getInstance().getResourceManager().open(texture.withPath("textures/" + texture.getPath() + ".png")); var image = NativeImage.read(in)) {
            // Moving pictures have their frames below each other. The first one stands for all.
            int size = image.getWidth(), high = Math.min(size, image.getHeight());
            try (var one = new NativeImage(size, high, false)) {
                for (int y = 0; y < high; y++) for (int x = 0; x < size; x++) {
                    int color = image.getPixelRGBA(x, y);
                    if (color >>> 24 < 128) clear.add(name);
                    one.setPixelRGBA(x, y, color);
                }
                files.put("textures/voxy/blocks/" + name + ".png", one.asByteArray());
            }
        }
        pictures.put(name, Map.of("textures", "textures/voxy/blocks/" + name));
        return name;
    }

    private static JsonObject read(ResourceLocation file) throws IOException {
        try (Reader in = Minecraft.getInstance().getResourceManager().openAsReader(file)) { return JsonParser.parseReader(in).getAsJsonObject(); }
    }
}
