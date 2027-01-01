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
    private final Map<Block, java.util.function.UnaryOperator<BlockState>> carriers = new IdentityHashMap<>();
    private final Map<String, Object> pictures = new TreeMap<>(), lent = new TreeMap<>();
    private final Set<String> clear = new HashSet<>();
    /** Each: carrier, name, shape, how much it glows, how it is turned in x and y, its box or "", then for every part its name, picture, and "1" for one with holes. */
    private final List<String[]> made = new ArrayList<>();

    private Cubes(Map<String, byte[]> files) { this.files = files; }

    static List<String[]> make(Map<String, byte[]> files) {
        var cubes = new Cubes(files);
        var solid = new ArrayDeque<BlockState>();
        for (BlockState state : Blocks.NOTE_BLOCK.getStateDefinition().getPossibleStates())
            if (!state.getValue(NoteBlock.INSTRUMENT).isTunable()) solid.add(state);
        var thin = new ArrayDeque<BlockState>();
        for (BlockState state : Blocks.TRIPWIRE.getStateDefinition().getPossibleStates())
            if (state.getValue(TripWireBlock.DISARMED)) thin.add(state);
        for (Block block : BuiltInRegistries.BLOCK) {
            var id = BuiltInRegistries.BLOCK.getKey(block);
            if (id.getNamespace().equals("minecraft") || block.defaultBlockState().isAir() || block instanceof LiquidBlock) continue;
            try { cubes.add(id, block, solid, thin); } catch (IOException | RuntimeException other) { } // It stays the most similar one.
        }
        if (!cubes.pictures.isEmpty()) files.put("textures/terrain_texture.json", new Gson().toJson(Map.of("resource_pack_name", "voxy", "texture_name", "atlas.terrain", "padding", 8, "num_mip_levels", 4, "texture_data", cubes.pictures)).getBytes());
        if (!cubes.lent.isEmpty()) { cubes.lent.put("format_version", "1.21.40"); Looks.json(files, "blocks.json", cubes.lent); }
        Bridge.carry(cubes.carriers);
        return cubes.made;
    }

    /** A model with everything it has from its parents. The kind is one of Minecraft's whole cubes, "cross", or null. */
    private record Model(String kind, Map<String, String> textures, JsonArray elements) { }

    private static Model model(String model) throws IOException {
        var textures = new HashMap<String, String>();
        JsonArray elements = null;
        String kind = null;
        for (int depth = 0; model != null && depth < 16; depth++) {
            var name = ResourceLocation.parse(model);
            if (kind == null && elements == null && name.getNamespace().equals("minecraft")) kind = switch (name.getPath()) {
                case "block/cube", "block/cube_all", "block/cube_column", "block/cube_column_horizontal", "block/cube_bottom_top", "block/cube_top", "block/orientable", "block/orientable_with_bottom" -> name.getPath().substring(6);
                case "block/cross", "block/tinted_cross" -> "cross";
                default -> null;
            };
            var json = read(name.withPath("models/" + name.getPath() + ".json"));
            if (json.has("textures")) for (var entry : json.getAsJsonObject("textures").entrySet()) if (entry.getValue().isJsonPrimitive()) textures.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
            if (elements == null && json.has("elements")) elements = json.getAsJsonArray("elements");
            model = json.has("parent") ? json.get("parent").getAsString() : null;
        }
        return new Model(kind, textures, elements);
    }

    private static String follow(Map<String, String> textures, String texture) {
        for (int depth = 0; texture != null && texture.startsWith("#") && depth < 8; depth++) texture = textures.get(texture.substring(1));
        return texture;
    }

    private void add(ResourceLocation id, Block block, Deque<BlockState> solid, Deque<BlockState> thin) throws IOException {
        var states = read(id.withPath("blockstates/" + id.getPath() + ".json"));
        if (kin(id, block, states)) return;
        var variants = states.getAsJsonObject("variants");
        if (variants == null || variants.isEmpty()) return;
        // Every way it is turned needs a carrier of its own.
        var looks = new HashMap<String, BlockState>();
        var carried = new IdentityHashMap<BlockState, BlockState>();
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            JsonObject variant = variant(variants, state);
            if (variant == null) continue;
            int x = variant.has("x") ? variant.get("x").getAsInt() : 0, y = variant.has("y") ? variant.get("y").getAsInt() : 0;
            String key = variant.get("model").getAsString() + " " + x + " " + y;
            if (!looks.containsKey(key)) {
                String name = id.getNamespace() + "_" + id.getPath().replace('/', '_') + (looks.isEmpty() ? "" : "_" + looks.size());
                looks.put(key, look(name, state, model(variant.get("model").getAsString()), x, y, solid, thin));
            }
            if (looks.get(key) != null) carried.put(state, looks.get(key));
        }
        if (!carried.isEmpty()) carriers.put(block, carried::get);
    }

    private static JsonObject variant(JsonObject variants, BlockState state) {
        for (var one : variants.entrySet()) {
            boolean fits = true;
            for (String part : one.getKey().split(",")) {
                int is = part.indexOf('=');
                if (is < 0) continue;
                var property = state.getBlock().getStateDefinition().getProperty(part.substring(0, is));
                fits &= property != null && value(state, property).equals(part.substring(is + 1));
            }
            if (fits) return first(one.getValue());
        }
        return null;
    }

    private static JsonObject first(JsonElement variant) { return (variant.isJsonArray() ? variant.getAsJsonArray().get(0) : variant).getAsJsonObject(); }

    private BlockState look(String name, BlockState state, Model model, int x, int y, Deque<BlockState> solid, Deque<BlockState> thin) throws IOException {
        var materials = new ArrayList<String>();
        String shape;
        if (model.kind() != null) {
            shape = model.kind().equals("cross") ? "cross" : "cube";
            for (String face : shape.equals("cross") ? new String[] {"*"} : FACES) {
                String texture = model.textures().get(shape.equals("cross") ? "cross" : face);
                if (texture == null) texture = model.textures().get(switch (model.kind()) {
                    case "cube_all" -> "all";
                    case "cube_column", "cube_column_horizontal" -> face.equals("up") || face.equals("down") ? "end" : "side";
                    case "cube_bottom_top", "cube_top" -> face.equals("up") ? "top" : face.equals("down") && model.kind().equals("cube_bottom_top") ? "bottom" : "side";
                    case "orientable", "orientable_with_bottom" -> face.equals("up") ? "top" : face.equals("down") ? model.textures().containsKey("bottom") ? "bottom" : "top" : face.equals("north") ? "front" : "side";
                    default -> "particle";
                });
                if (!material(materials, face, follow(model.textures(), texture))) return null;
            }
        } else if (model.elements() != null) {
            shape = "geometry.voxy." + name;
            if (!shape(name, model, materials)) return null;
        } else return null;
        // A block that one can walk through must not be one that stops Bedrock players, and the other way round.
        var bounds = state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO);
        BlockState carrier = (bounds.isEmpty() ? thin : solid).poll();
        if (carrier == null) return null;
        String box = "";
        if (!bounds.isEmpty() && shape.startsWith("geometry")) {
            var all = bounds.bounds();
            box = (8 - all.maxX * 16) + " " + all.minY * 16 + " " + (all.minZ * 16 - 8) + " " + all.getXsize() * 16 + " " + Math.min(16, all.getYsize() * 16) + " " + all.getZsize() * 16;
        }
        var line = new ArrayList<>(List.of(name(carrier), name, shape, Integer.toString(state.getLightEmission()), Integer.toString((360 - x) % 360), Integer.toString((360 - y) % 360), box));
        line.addAll(materials);
        made.add(line.toArray(String[]::new));
        return carrier;
    }

    private boolean material(List<String> materials, String part, String texture) throws IOException {
        if (texture == null) return false;
        String picture = picture(ResourceLocation.parse(texture));
        materials.addAll(List.of(part, picture, clear.contains(picture) ? "1" : "0"));
        return true;
    }

    /** Minecraft's own boxes as a shape of Bedrock, whose x grows the other way. */
    private boolean shape(String name, Model model, List<String> materials) throws IOException {
        var cubes = new ArrayList<Object>();
        var named = new HashMap<String, String>();
        for (JsonElement each : model.elements()) {
            var element = each.getAsJsonObject();
            double[] from = numbers(element, "from"), to = numbers(element, "to");
            var faces = new LinkedHashMap<String, Object>();
            for (var side : element.getAsJsonObject("faces").entrySet()) {
                var face = side.getValue().getAsJsonObject();
                String texture = follow(model.textures(), face.get("texture").getAsString());
                if (texture == null) return false;
                if (!named.containsKey(texture)) {
                    named.put(texture, named.isEmpty() ? "*" : "part" + named.size());
                    if (!material(materials, named.get(texture), texture)) return false;
                }
                double[] uv = face.has("uv") ? numbers(face, "uv") : switch (side.getKey()) {
                    case "north" -> new double[] {16 - to[0], 16 - to[1], 16 - from[0], 16 - from[1]};
                    case "south" -> new double[] {from[0], 16 - to[1], to[0], 16 - from[1]};
                    case "west" -> new double[] {from[2], 16 - to[1], to[2], 16 - from[1]};
                    case "east" -> new double[] {16 - to[2], 16 - to[1], 16 - from[2], 16 - from[1]};
                    case "up" -> new double[] {from[0], from[2], to[0], to[2]};
                    default -> new double[] {from[0], 16 - to[2], to[0], 16 - from[2]};
                };
                if (side.getKey().equals("up") || side.getKey().equals("down")) uv = new double[] {uv[2], uv[3], uv[0], uv[1]};
                var look = new LinkedHashMap<String, Object>(Map.of("uv", List.of(uv[0], uv[1]), "uv_size", List.of(uv[2] - uv[0], uv[3] - uv[1]), "material_instance", named.get(texture)));
                if (face.has("rotation")) look.put("uv_rotation", face.get("rotation"));
                faces.put(side.getKey(), look);
            }
            var cube = new LinkedHashMap<String, Object>(Map.of("origin", List.of(8 - to[0], from[1], from[2] - 8), "size", List.of(to[0] - from[0], to[1] - from[1], to[2] - from[2]), "uv", faces));
            if (element.has("rotation")) {
                var turn = element.getAsJsonObject("rotation");
                double[] about = numbers(turn, "origin");
                double angle = turn.get("angle").getAsDouble();
                String axis = turn.get("axis").getAsString();
                cube.put("pivot", List.of(8 - about[0], about[1], about[2] - 8));
                cube.put("rotation", List.of(axis.equals("x") ? -angle : 0, axis.equals("y") ? -angle : 0, axis.equals("z") ? angle : 0));
            }
            cubes.add(cube);
        }
        Looks.json(files, "models/blocks/" + name + ".geo.json", Map.of("format_version", "1.21.0", "minecraft:geometry", List.of(Map.of(
            "description", Map.of("identifier", "geometry.voxy." + name, "texture_width", 16, "texture_height", 16, "visible_bounds_width", 3, "visible_bounds_height", 3),
            "bones", List.of(Map.of("name", "block", "pivot", List.of(0, 0, 0), "cubes", cubes))))));
        return true;
    }

    private static double[] numbers(JsonObject from, String name) {
        var array = from.getAsJsonArray(name);
        var all = new double[array.size()];
        for (int at = 0; at < all.length; at++) all[at] = array.get(at).getAsDouble();
        return all;
    }

    /** Blocks of Minecraft that no world has by itself, or hardly. They give their shape, and the pack gives them the pictures of the mod's block. */
    private final Map<Class<?>, Deque<String>> spare = new LinkedHashMap<>(Map.of(
        StairBlock.class, new ArrayDeque<>(List.of("red_nether_brick_stairs", "end_stone_brick_stairs", "waxed_weathered_cut_copper_stairs", "waxed_exposed_cut_copper_stairs", "smooth_red_sandstone_stairs", "polished_granite_stairs", "granite_stairs")),
        SlabBlock.class, new ArrayDeque<>(List.of("red_nether_brick_slab", "end_stone_brick_slab", "waxed_weathered_cut_copper_slab", "waxed_exposed_cut_copper_slab", "smooth_red_sandstone_slab", "cut_red_sandstone_slab", "polished_granite_slab", "granite_slab")),
        DoorBlock.class, new ArrayDeque<>(List.of("waxed_weathered_copper_door", "waxed_exposed_copper_door", "weathered_copper_door", "exposed_copper_door", "waxed_oxidized_copper_door", "oxidized_copper_door", "warped_door")),
        TrapDoorBlock.class, new ArrayDeque<>(List.of("waxed_weathered_copper_trapdoor", "waxed_exposed_copper_trapdoor", "weathered_copper_trapdoor", "exposed_copper_trapdoor")),
        WallBlock.class, new ArrayDeque<>(List.of("red_nether_brick_wall", "end_stone_brick_wall", "red_sandstone_wall", "granite_wall")),
        FenceBlock.class, new ArrayDeque<>(List.of("warped_fence", "crimson_fence"))));

    private boolean kin(ResourceLocation id, Block block, JsonObject states) throws IOException {
        for (var kind : spare.entrySet()) {
            if (!kind.getKey().isInstance(block) || kind.getValue().isEmpty()) continue;
            JsonObject first = states.has("variants") ? first(states.getAsJsonObject("variants").entrySet().iterator().next().getValue()) : first(states.getAsJsonArray("multipart").get(0).getAsJsonObject().get("apply"));
            var textures = model(first.get("model").getAsString()).textures();
            boolean door = block instanceof DoorBlock;
            String top = follow(textures, textures.get(door ? "bottom" : "top")), side = follow(textures, textures.get(door ? "top" : "side")), bottom = follow(textures, textures.get("bottom"));
            if (side == null) top = side = bottom = follow(textures, textures.getOrDefault("texture", textures.getOrDefault("wall", textures.get("particle"))));
            if (side == null || side.startsWith("#") || top == null || bottom == null) return false;
            var faces = Map.of("up", picture(ResourceLocation.parse(top)), "side", picture(ResourceLocation.parse(side)), "down", picture(ResourceLocation.parse(bottom)));
            String name = kind.getValue().poll();
            var look = Map.of("sound", block.defaultBlockState().getSoundType() == SoundType.WOOD ? "wood" : "stone", "textures", faces);
            lent.put(name.equals("end_stone_brick_stairs") ? "end_brick_stairs" : name, look);
            if (block instanceof SlabBlock) lent.put(name.contains("cut_copper") ? name.replace("cut_copper", "double_cut_copper") : name.replace("_slab", "_double_slab"), look);
            Block carrier = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(name));
            carriers.put(block, state -> Bridge.as(carrier, state));
            return true;
        }
        return false;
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
