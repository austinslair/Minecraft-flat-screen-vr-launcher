package voxybridge;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.io.IOException;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomModelData;
import org.joml.Matrix4f;

/**
 * Items of mods get their own pictures, as the game draws them in the inventory. They travel as a similar item of
 * Minecraft with their number in it, which Geyser turns into an item of its own, see voxylan/Lan.java.
 */
final class Icons {
    /** What the prototype of an item says is not sent, as the player is thought to know the item. */
    private static final List<DataComponentType<?>> OWN = List.of(DataComponents.MAX_STACK_SIZE, DataComponents.MAX_DAMAGE, DataComponents.DAMAGE,
        DataComponents.RARITY, DataComponents.LORE, DataComponents.FOOD, DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
    /** Not the number that the game has for an item: while it writes for a player without mods, that is the one of the similar item. */
    private static volatile Map<Item, Integer> numbers = Map.of();
    private static final int SIZE = 64, ACROSS = 32;

    /** Each: the item it travels as, its number, its name for Geyser, its picture, its words, and "1" for one held like a tool. Called on the game's thread. */
    static List<String[]> make(Map<String, byte[]> files) throws IOException {
        var items = new ArrayList<Item>();
        for (Item item : BuiltInRegistries.ITEM) if (Bridge.modded(BuiltInRegistries.ITEM.getKey(item)) && item != Items.AIR) items.add(item);
        var made = new ArrayList<String[]>();
        var counted = new IdentityHashMap<Item, Integer>();
        if (items.isEmpty()) return made;
        var game = Minecraft.getInstance();
        int wide = ACROSS * SIZE, high = (items.size() + ACROSS - 1) / ACROSS * SIZE;
        var target = new TextureTarget(wide, high, true, Minecraft.ON_OSX);
        var view = RenderSystem.getModelViewStack();
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var pictures = new TreeMap<String, Object>();
        try (var image = new NativeImage(wide, high, false)) {
            view.pushMatrix();
            try {
                target.setClearColor(0, 0, 0, 0);
                target.clear(Minecraft.ON_OSX);
                target.bindWrite(true);
                RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, wide, high, 0, 1000, 21000), VertexSorting.ORTHOGRAPHIC_Z);
                view.identity().translate(0, 0, -11000);
                RenderSystem.applyModelViewMatrix();
                RenderSystem.disableScissor();
                Lighting.setupFor3DItems();
                for (int at = 0; at < items.size(); at++) {
                    var graphics = new GuiGraphics(game, game.renderBuffers().bufferSource());
                    // One that is larger than its place must not reach into the next.
                    RenderSystem.enableScissor(at % ACROSS * SIZE, high - (at / ACROSS + 1) * SIZE, SIZE, SIZE);
                    graphics.pose().translate(at % ACROSS * SIZE, at / ACROSS * SIZE, 0);
                    graphics.pose().scale(SIZE / 16f, SIZE / 16f, SIZE / 16f);
                    try { graphics.renderFakeItem(new ItemStack(items.get(at)), 0, 0); } catch (RuntimeException | LinkageError unreadable) { } // It keeps the picture of the similar one.
                    try { graphics.flush(); } catch (RuntimeException broken) { }
                }
                RenderSystem.disableScissor();
                RenderSystem.bindTexture(target.getColorTextureId());
                image.downloadTexture(0, false);
                image.flipY();
            } finally {
                RenderSystem.disableScissor();
                view.popMatrix();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(projection, sorting);
                game.getMainRenderTarget().bindWrite(true);
            }
            for (int at = 0; at < items.size(); at++) {
                boolean seen = false;
                try (var one = new NativeImage(SIZE, SIZE, false)) {
                    for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                        int color = image.getPixelRGBA(at % ACROSS * SIZE + x, at / ACROSS * SIZE + y);
                        seen |= color >>> 24 > 8;
                        one.setPixelRGBA(x, y, color);
                    }
                    if (!seen) continue;
                    Item item = items.get(at);
                    var id = BuiltInRegistries.ITEM.getKey(item);
                    String name = id.getNamespace() + "_" + id.getPath().replace('/', '_');
                    files.put("textures/voxy/items/" + name + ".png", one.asByteArray());
                    pictures.put("voxy_" + name, Map.of("textures", "textures/voxy/items/" + name));
                    counted.put(item, counted.size() + 1);
                    made.add(new String[] {BuiltInRegistries.ITEM.getKey(Bridge.item(item)).toString(), Integer.toString(counted.size()), name, "voxy_" + name,
                        item.getDescription().getString(), item instanceof TieredItem ? "1" : "0"});
                }
            }
        } finally {
            target.destroyBuffers();
        }
        Looks.json(files, "textures/item_texture.json", Map.of("resource_pack_name", "voxy", "texture_name", "atlas.items", "texture_data", pictures));
        numbers = counted;
        return made;
    }

    /** The stack as a player without mods can read it. */
    static ItemStack plain(ItemStack stack) {
        if (stack.isEmpty()) return stack;
        boolean modded = Bridge.modded(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        var patch = stack.getComponentsPatch();
        boolean clean = patch.entrySet().stream().noneMatch(entry -> unknown(entry.getKey()));
        if (!modded && clean) return stack;
        var like = new ItemStack(modded ? Bridge.item(stack.getItem()) : stack.getItem(), stack.getCount());
        if (modded) {
            for (DataComponentType<?> type : OWN) copy(stack, like, type);
            like.set(DataComponents.ITEM_NAME, name(stack));
        }
        like.applyComponents(clean ? patch : patch.forget(Icons::unknown));
        Integer number = modded ? numbers.get(stack.getItem()) : null;
        if (number != null) like.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(number));
        return like;
    }

    private static Component name(ItemStack stack) {
        try { return stack.getItem().getName(stack); } catch (RuntimeException unready) { return stack.getItem().getDescription(); }
    }

    private static boolean unknown(DataComponentType<?> type) { return Bridge.modded(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type)); }

    private static <T> void copy(ItemStack from, ItemStack to, DataComponentType<T> type) {
        T value = from.get(type);
        if (value == null) to.remove(type); else to.set(type, value);
    }
}
