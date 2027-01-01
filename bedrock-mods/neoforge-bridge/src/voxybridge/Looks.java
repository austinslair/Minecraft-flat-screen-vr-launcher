package voxybridge;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.*;

/** Makes a pack for Bedrock players with the shapes, pictures and animations of the creatures of mods, as this game draws them. */
final class Looks {
    private static final Gson GSON = new Gson();
    private final Map<String, byte[]> files = new TreeMap<>();
    /** Sounds are many and large, so they go from file to file. */
    private final Map<String, ResourceLocation> large = new TreeMap<>();
    private final List<String> made = new ArrayList<>();

    /** Away from the game's own thread, which only gives the creatures, one at a time. Returns those that the pack has. */
    static List<String> make(Path pack) throws IOException {
        var looks = new Looks();
        var game = Minecraft.getInstance();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            var id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (id.getNamespace().equals("minecraft") || !net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(type)) continue;
            game.submit(() -> {
                try {
                    Entity entity = type.create(game.level);
                    if (entity != null && looks.add(id, entity, game.getEntityRenderDispatcher().getRenderer(entity))) looks.made.add(id.toString());
                } catch (Throwable error) { // One that cannot be read stays a creature of Minecraft.
                    System.out.println("Bedrock Bridge: no look for " + id + ", " + error);
                }
            }).join();
        }
        looks.sounds();
        System.getProperties().put("voxybridge.blocks", Cubes.make(looks.files));
        Screens.make(looks.files);
        Moods.make(looks.files);
        System.getProperties().put("voxybridge.items", game.submit(() -> {
            try { return Icons.make(looks.files); } catch (Throwable error) { // Items stay the similar ones.
                System.out.println("Bedrock Bridge: no pictures of items, " + error);
                return List.of();
            }
        }).join());
        if (looks.files.isEmpty()) return List.of();
        var random = UUID.nameUUIDFromBytes((Arrays.hashCode(looks.files.values().stream().mapToInt(Arrays::hashCode).toArray()) + " " + looks.large.keySet().hashCode()).getBytes()).toString();
        looks.json("manifest.json", Map.of("format_version", 2,
            "header", Map.of("name", "Creatures of the mods", "description", "Made by Bedrock Bridge", "uuid", random, "version", List.of(1, 0, 0), "min_engine_version", List.of(1, 21, 0)),
            "modules", List.of(Map.of("type", "resources", "uuid", UUID.nameUUIDFromBytes(random.getBytes()).toString(), "version", List.of(1, 0, 0)))));
        Files.deleteIfExists(pack);
        try (var out = new ZipOutputStream(Files.newOutputStream(pack))) {
            for (var file : looks.files.entrySet()) {
                out.putNextEntry(new ZipEntry(file.getKey()));
                out.write(file.getValue());
            }
            out.setLevel(Deflater.NO_COMPRESSION);
            for (var file : looks.large.entrySet()) try (InputStream in = game.getResourceManager().open(file.getValue())) {
                out.putNextEntry(new ZipEntry(file.getKey()));
                byte[] sound = in.readAllBytes();
                out.write(sound, 0, whole(sound));
            }
        }
        return looks.made;
    }

    /** Players get all of the pack before they join. Music of several megabytes therefore ends early, after one of the pages that Ogg files are made of. */
    private static int whole(byte[] sound) {
        int end = 0;
        while (end + 27 <= sound.length && sound[end] == 'O' && sound[end + 1] == 'g' && sound[end + 2] == 'g' && sound[end + 3] == 'S') {
            int parts = sound[end + 26] & 255, next = end + 27 + parts;
            for (int part = 0; part < parts && end + 27 + part < sound.length; part++) next += sound[end + 27 + part] & 255;
            if (next > sound.length || next > LONGEST && end > 0) break;
            end = next;
        }
        return end == 0 ? sound.length : end;
    }
    private static final int LONGEST = 1 << 20;

    /** Under the names that the game asks for, see Bridge.packet. */
    private void sounds() {
        var all = new JsonObject();
        var manager = Minecraft.getInstance().getResourceManager();
        for (String mod : manager.getNamespaces()) {
            if (mod.equals("minecraft")) continue;
            for (var resource : manager.getResourceStack(ResourceLocation.fromNamespaceAndPath(mod, "sounds.json"))) try (Reader in = resource.openAsReader()) {
                for (var event : JsonParser.parseReader(in).getAsJsonObject().entrySet()) {
                    var kept = new JsonArray();
                    for (var one : event.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                        JsonObject sound = one.isJsonObject() ? one.getAsJsonObject() : new JsonObject();
                        if (sound.has("type") && sound.get("type").getAsString().equals("event")) continue;
                        var name = ResourceLocation.parse(one.isJsonObject() ? sound.get("name").getAsString() : one.getAsString());
                        String path = "sounds/voxy/" + name.getNamespace() + "/" + name.getPath();
                        if (!name.getNamespace().equals("minecraft")) try {
                            var file = name.withPath("sounds/" + name.getPath() + ".ogg");
                            if (!large.containsKey(path + ".ogg")) { manager.getResourceOrThrow(file); large.put(path + ".ogg", file); }
                            var entry = new JsonObject();
                            entry.addProperty("name", path);
                            entry.addProperty("stream", sound.has("stream") && sound.get("stream").getAsBoolean());
                            if (sound.has("volume") && sound.get("volume").isJsonPrimitive()) entry.add("volume", sound.get("volume"));
                            if (sound.has("pitch") && sound.get("pitch").isJsonPrimitive()) entry.add("pitch", sound.get("pitch"));
                            kept.add(entry);
                        } catch (IOException missing) { }
                    }
                    if (kept.isEmpty()) continue;
                    var definition = new JsonObject();
                    definition.addProperty("category", "neutral");
                    definition.add("sounds", kept);
                    all.add(mod + ":" + event.getKey(), definition);
                }
            } catch (IOException | RuntimeException unreadable) {
                System.out.println("Bedrock Bridge: no sounds of " + mod + ", " + unreadable);
            }
        }
        if (all.size() > 0) json("sounds/sound_definitions.json", Map.of("format_version", "1.14.0", "sound_definitions", all));
    }

    private boolean add(ResourceLocation id, Entity entity, EntityRenderer<?> renderer) throws IOException {
        String name = id.getNamespace() + "." + id.getPath().replace('/', '_');
        JsonObject geometry;
        ResourceLocation texture;
        var clips = new JsonObject();
        if (gecko(renderer)) {
            var look = Gecko.read(renderer, entity);
            geometry = read(look.geometry()).getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            texture = look.texture();
            try { clips = read(look.animations()).getAsJsonObject("animations"); } catch (IOException | RuntimeException none) { clips = new JsonObject(); }
        } else if (renderer instanceof LivingEntityRenderer<?, ?> living) {
            geometry = shape(living);
            texture = texture(renderer, entity);
        } else return false;
        if (geometry == null) return false;
        byte[] picture = bytes(texture);
        geometry.getAsJsonObject("description").addProperty("identifier", "geometry." + name);
        var whole = new JsonObject();
        whole.addProperty("format_version", "1.12.0");
        var one = new JsonArray();
        one.add(geometry);
        whole.add("minecraft:geometry", one);
        json("models/entity/" + name + ".geo.json", whole);
        files.put("textures/voxy/" + name + ".png", picture);

        var description = new LinkedHashMap<String, Object>();
        description.put("identifier", id.toString());
        description.put("materials", Map.of("default", "entity_alphatest"));
        description.put("textures", Map.of("default", "textures/voxy/" + name));
        description.put("geometry", Map.of("default", "geometry." + name));
        description.put("render_controllers", List.of("controller.render.voxy"));
        String still = clip(clips, "idle", "stand"), walking = clip(clips, "walk", "run", "chase", "move");
        if (still == null && walking == null && clips.size() == 1) still = clips.keySet().iterator().next();
        if (still != null || walking != null) {
            var kept = new JsonObject();
            var names = new LinkedHashMap<String, String>();
            var play = new ArrayList<Object>();
            if (still != null) { kept.add("animation." + name + ".still", endless(clips.get(still))); names.put("still", "animation." + name + ".still"); play.add(walking == null ? "still" : Map.of("still", "query.modified_move_speed <= 0.05")); }
            if (walking != null) { kept.add("animation." + name + ".walk", endless(clips.get(walking))); names.put("walk", "animation." + name + ".walk"); play.add(Map.of("walk", "query.modified_move_speed > 0.05")); }
            json("animations/" + name + ".animation.json", Map.of("format_version", "1.8.0", "animations", kept));
            description.put("animations", names);
            description.put("scripts", Map.of("animate", play));
        }
        json("entity/" + name + ".entity.json", Map.of("format_version", "1.10.0", "minecraft:client_entity", Map.of("description", description)));
        json("render_controllers/voxy.render_controllers.json", Map.of("format_version", "1.8.0", "render_controllers", Map.of("controller.render.voxy",
            Map.of("geometry", "Geometry.default", "materials", List.of(Map.of("*", "Material.default")), "textures", List.of("Texture.default")))));
        return true;
    }

    private static String clip(JsonObject clips, String... words) {
        for (String word : words) for (String name : clips.keySet()) if (name.toLowerCase(Locale.ROOT).contains(word)) return name;
        return null;
    }

    private static JsonElement endless(JsonElement clip) {
        JsonObject plain = plain(clip).getAsJsonObject();
        plain.addProperty("loop", true);
        plain.remove("sound_effects");
        plain.remove("particle_effects");
        plain.remove("timeline");
        return plain;
    }

    /** GeckoLib writes {"vector": [..], "easing": ".."} where Bedrock only knows the vector. */
    private static JsonElement plain(JsonElement from) {
        if (from instanceof JsonObject object) {
            if (object.has("vector")) return object.get("vector").deepCopy();
            var to = new JsonObject();
            object.entrySet().forEach(entry -> { if (!entry.getKey().startsWith("easing")) to.add(entry.getKey(), plain(entry.getValue())); });
            return to;
        }
        return from.deepCopy();
    }

    private void json(String path, Object content) { json(files, path, content); }

    static void json(Map<String, byte[]> files, String path, Object content) {
        files.put(path, GSON.toJson(content).getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] bytes(ResourceLocation file) throws IOException {
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(file)) { return in.readAllBytes(); }
    }

    private static JsonObject read(ResourceLocation file) throws IOException {
        return JsonParser.parseString(new String(bytes(file), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ResourceLocation texture(EntityRenderer renderer, Entity entity) { return renderer.getTextureLocation(entity); }

    private static boolean gecko(EntityRenderer<?> renderer) {
        for (Class<?> type = renderer.getClass(); type != null; type = type.getSuperclass()) if (type.getName().equals("software.bernie.geckolib.renderer.GeoEntityRenderer")) return true;
        return false;
    }

    /** Apart, as GeckoLib may not be there. */
    private static final class Gecko {
        record Look(ResourceLocation geometry, ResourceLocation texture, ResourceLocation animations) { }

        @SuppressWarnings({"unchecked", "rawtypes", "deprecation", "removal"})
        static Look read(EntityRenderer<?> renderer, Entity entity) {
            var model = ((software.bernie.geckolib.renderer.GeoEntityRenderer) renderer).getGeoModel();
            var animated = (software.bernie.geckolib.animatable.GeoAnimatable) entity;
            return new Look(model.getModelResource(animated), model.getTextureResource(animated), model.getAnimationResource(animated));
        }
    }

    // What follows turns a model made of Minecraft's own parts into one for Bedrock. Its y grows downwards from 24, the ground.

    private static JsonObject shape(LivingEntityRenderer<?, ?> renderer) {
        var roots = new ArrayList<ModelPart>();
        Object model = renderer.getModel();
        if (model instanceof net.minecraft.client.model.HierarchicalModel<?> tree) roots.add(tree.root());
        else for (Class<?> type = model.getClass(); type != null; type = type.getSuperclass()) for (var field : type.getDeclaredFields()) {
            if (field.getType() != ModelPart.class) continue;
            try { field.setAccessible(true); if (field.get(model) instanceof ModelPart part && !roots.contains(part)) roots.add(part); } catch (ReflectiveOperationException | RuntimeException hidden) { }
        }
        // A part may be a field of its own and a child of another.
        var inside = new HashSet<ModelPart>();
        for (var part : roots) part.getAllParts().filter(one -> one != part).forEach(inside::add);
        roots.removeAll(inside);
        int[] size = {0, 0};
        roots.forEach(part -> part.getAllParts().forEach(one -> measure(one, size)));
        if (size[0] == 0 || size[1] == 0) return null;
        var bones = new JsonArray();
        int number = 0;
        for (var part : roots) bone(bones, "part" + number++, null, part, 0, 0, 0, size);
        var description = new JsonObject();
        description.addProperty("texture_width", size[0]);
        description.addProperty("texture_height", size[1]);
        description.addProperty("visible_bounds_width", 6);
        description.addProperty("visible_bounds_height", 6);
        var geometry = new JsonObject();
        geometry.add("description", description);
        geometry.add("bones", bones);
        return geometry;
    }

    private static void bone(JsonArray bones, String name, String parent, ModelPart part, float x, float y, float z, int[] size) {
        part.resetPose();
        x += part.x; y += part.y; z += part.z;
        var bone = new JsonObject();
        bone.addProperty("name", name);
        if (parent != null) bone.addProperty("parent", parent);
        bone.add("pivot", numbers(x, 24 - y, z));
        bone.add("rotation", numbers(Math.toDegrees(part.xRot), Math.toDegrees(part.yRot), Math.toDegrees(part.zRot)));
        var cubes = new JsonArray();
        if (part.visible && !part.skipDraw) for (Object each : (List<?>) get(part, "cubes")) {
            var cube = (ModelPart.Cube) each;
            float[] all = sides(cube, null), left = sides(cube, all);
            float width = cube.maxX - cube.minX, height = cube.maxY - cube.minY, depth = cube.maxZ - cube.minZ;
            var one = new JsonObject();
            one.add("origin", numbers(x + cube.minX, 24 - (y + cube.maxY), z + cube.minZ));
            one.add("size", numbers(width, height, depth));
            one.add("uv", numbers(Math.round(all[0] * size[0]), Math.round(all[1] * size[1])));
            one.addProperty("inflate", cube.minX - all[4]);
            one.addProperty("mirror", depth > 0 && left[0] - all[0] > 0.0001f);
            cubes.add(one);
        }
        bone.add("cubes", cubes);
        bones.add(bone);
        int number = 0;
        for (var child : ((Map<?, ?>) get(part, "children")).values()) bone(bones, name + "_" + number++, name, (ModelPart) child, x, y, z, size);
    }

    // A cube's picture covers 2 * (width + depth) by depth + height pixels, which tells how big the whole picture is.
    private static void measure(ModelPart part, int[] size) {
        for (Object each : (List<?>) get(part, "cubes")) {
            var cube = (ModelPart.Cube) each;
            float[] uv = sides(cube, null);
            float across = 2 * (cube.maxX - cube.minX + cube.maxZ - cube.minZ), down = cube.maxZ - cube.minZ + cube.maxY - cube.minY;
            if (across > 0 && down > 0 && uv[2] > uv[0] && uv[3] > uv[1]) {
                size[0] = Math.max(size[0], Math.round(across / (uv[2] - uv[0])));
                size[1] = Math.max(size[1], Math.round(down / (uv[3] - uv[1])));
            }
        }
    }

    /** Least u and v, most u and v, and least x. With {@code all}, only of the side at the least x. */
    private static float[] sides(ModelPart.Cube cube, float[] all) {
        float[] found = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE};
        for (Object polygon : (Object[]) get(cube, "polygons")) {
            Object[] vertices = (Object[]) get(polygon, "vertices");
            float[] side = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE};
            boolean least = true;
            for (Object vertex : vertices) {
                float u = (float) get(vertex, "u"), v = (float) get(vertex, "v"), x = ((org.joml.Vector3f) get(vertex, "pos")).x();
                side[0] = Math.min(side[0], u); side[1] = Math.min(side[1], v); side[2] = Math.max(side[2], u); side[3] = Math.max(side[3], v); side[4] = Math.min(side[4], x);
                if (all != null && Math.abs(x - all[4]) > 0.001f) least = false;
            }
            if (!least) continue;
            found[0] = Math.min(found[0], side[0]); found[1] = Math.min(found[1], side[1]); found[2] = Math.max(found[2], side[2]); found[3] = Math.max(found[3], side[3]); found[4] = Math.min(found[4], side[4]);
        }
        return found;
    }

    private static Object get(Object from, String name) {
        try {
            var field = from.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(from);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static JsonArray numbers(double... values) {
        var array = new JsonArray();
        for (double value : values) array.add(Math.round(value * 10000) / 10000d);
        return array;
    }
}
