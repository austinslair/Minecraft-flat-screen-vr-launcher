package voxybridge;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * Lets players without the mods into a modded world, as Bedrock players are. What only the mods know
 * is sent to them as the most similar thing of Minecraft itself. Everyone else gets everything as it is.
 */
@net.neoforged.fml.common.Mod("voxybridge")
public final class Bridge {
    /** Whether this thread writes for a player without mods. */
    public static final ThreadLocal<Boolean> PLAIN = ThreadLocal.withInitial(() -> false);
    /** Whether there ever was one. The game asks for the number of a block all the time, which has to stay quick. */
    public static volatile boolean any;
    private static final Map<BlockState, BlockState> BLOCKS = new ConcurrentHashMap<>();
    /** What a creature really is, by its number in the world. voxylan/Lan.java reads it from the properties of Java, which both have. */
    private static final Map<Integer, String> REAL = new ConcurrentHashMap<>();
    static { System.getProperties().put("voxybridge.real", REAL); }

    public Bridge(net.neoforged.api.distmarker.Dist side) {
        if (side.isClient()) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(Opener::screen);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(Opener::tick);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(Moods::tick);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(Moods::left);
        }
    }

    /** The words of a mod, for players who do not have its languages. */
    public static String words(String key, String fallback) {
        if (fallback != null || !System.getProperties().containsKey("voxybridge.looks")) return fallback;
        for (String part : key.split("\\.", 4)) if (!part.equals("minecraft") && !part.equals("neoforge") && net.neoforged.fml.ModList.get().isLoaded(part)) {
            var language = net.minecraft.locale.Language.getInstance();
            return language.has(key) ? language.getOrDefault(key) : null;
        }
        return null;
    }

    public static boolean plain(Connection connection) {
        return connection != null && !connection.isMemoryConnection() && ChannelAttributes.getConnectionType(connection) == ConnectionType.OTHER;
    }

    static boolean modded(ResourceLocation id) {
        return id != null && !id.getNamespace().equals("minecraft");
    }

    /** Mods may add to Minecraft's ten kinds of sound, up to voices. */
    private static net.minecraft.sounds.SoundSource source(net.minecraft.sounds.SoundSource source) {
        return source.ordinal() > net.minecraft.sounds.SoundSource.VOICE.ordinal() ? net.minecraft.sounds.SoundSource.MASTER : source;
    }

    /** By its name, as its number means nothing without the mod. */
    private static Holder<net.minecraft.sounds.SoundEvent> named(Holder<net.minecraft.sounds.SoundEvent> sound) {
        return modded(sound.value().getLocation()) ? Holder.direct(sound.value()) : sound;
    }

    private static boolean modded(Entity entity) {
        return entity != null && modded(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
    }

    /** Extensions of Geyser may speak to a mod, as PoseLink does to Vivecraft. NeoForge only listens to players with the mod. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void received(net.minecraft.network.protocol.common.ServerCommonPacketListener listener, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        try {
            var field = net.neoforged.neoforge.network.registration.NetworkRegistry.class.getDeclaredField("PAYLOAD_REGISTRATIONS");
            field.setAccessible(true);
            var known = ((Map<?, Map<?, ?>>) field.get(null)).get(listener.protocol());
            if (known == null || !(known.get(payload.type().id()) instanceof net.neoforged.neoforge.network.registration.PayloadRegistration one)) return;
            one.handler().handle(payload, new net.neoforged.neoforge.network.handling.ServerPayloadContext(listener, payload.type().id()));
        } catch (ReflectiveOperationException | RuntimeException refused) {
            System.out.println("Bedrock Bridge: a message for " + payload.type().id() + " was not understood, " + refused);
        }
    }

    /** What a thing of a mod is sent as, or null to leave it. */
    public static Object like(Registry<?> registry, Object value) {
        if (!(BuiltInRegistries.REGISTRY.get(registry.key().location()) == registry)) return null; // The player gets these from the world.
        if (registry == BuiltInRegistries.BLOCK) return value instanceof Block block && modded(BuiltInRegistries.BLOCK.getKey(block)) ? state(block.defaultBlockState()).getBlock() : null;
        @SuppressWarnings("unchecked") ResourceLocation id = ((Registry<Object>) registry).getKey(value);
        if (!modded(id)) return null;
        if (value instanceof Item item) return item(item);
        if (value instanceof EntityType<?> type) return entity(type);
        String other = switch (registry.key().location().getPath()) {
            case "sound_event" -> "intentionally_empty";
            case "particle_type" -> "poof";
            case "block_entity_type" -> "daylight_detector";
            case "menu" -> "generic_9x3";
            case "mob_effect" -> "unluck";
            default -> null;
        };
        return other == null ? null : registry.get(ResourceLocation.withDefaultNamespace(other));
    }

    private static final Map<Item, Item> ITEMS = new ConcurrentHashMap<>();
    static Item item(Item item) {
        Item known = ITEMS.get(item);
        if (known == null) ITEMS.put(item, known = likely(item));
        return known;
    }

    private static Item likely(Item item) {
        if (item instanceof BlockItem block) return alike(block.getBlock().defaultBlockState()).getBlock().asItem() instanceof Item same && same != Items.AIR ? same : Items.STONE;
        if (item instanceof SwordItem) return Items.IRON_SWORD;
        if (item instanceof PickaxeItem) return Items.IRON_PICKAXE;
        if (item instanceof AxeItem) return Items.IRON_AXE;
        if (item instanceof ArmorItem armor) return switch (armor.getType()) {
            case HELMET -> Items.IRON_HELMET; case CHESTPLATE -> Items.IRON_CHESTPLATE; case LEGGINGS -> Items.IRON_LEGGINGS; default -> Items.IRON_BOOTS;
        };
        return item.components().has(net.minecraft.core.component.DataComponents.FOOD) ? Items.BREAD : Items.PAPER;
    }

    private static EntityType<?> entity(EntityType<?> type) {
        if (type.getHeight() > 2.3f) return type.getWidth() > 1.6f ? EntityType.IRON_GOLEM : EntityType.ENDERMAN;
        if (type.getHeight() < 1.2f) return EntityType.WOLF;
        return EntityType.ZOMBIE;
    }

    public static ItemStack stack(ItemStack stack) { return Icons.plain(stack); }

    public static BlockState state(BlockState state) {
        return modded(BuiltInRegistries.BLOCK.getKey(state.getBlock())) ? BLOCKS.computeIfAbsent(state, Bridge::similar) : state;
    }

    /** What each state of a block with its own look travels as. */
    private static volatile Map<Block, java.util.function.UnaryOperator<BlockState>> carriers = Map.of();

    static void carry(Map<Block, java.util.function.UnaryOperator<BlockState>> all) {
        carriers = all;
        BLOCKS.clear();
    }

    private static BlockState similar(BlockState state) {
        var carrier = carriers.get(state.getBlock());
        BlockState own = carrier == null ? null : carrier.apply(state);
        return own != null ? own : alike(state);
    }

    private static BlockState alike(BlockState state) {
        if (state.isAir()) return Blocks.AIR.defaultBlockState();
        if (!state.getFluidState().isEmpty() && state.getBlock() instanceof LiquidBlock) return Blocks.WATER.defaultBlockState();
        int color = color(state);
        boolean full = state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), passable = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
        // The same kind of block first, such as stairs, a door or leaves. Then any with the same way to stand on it.
        BlockState best = null;
        for (Class<?> kind = state.getBlock().getClass(); kind != Block.class && kind != null && best == null; kind = kind.getSuperclass()) best = nearest(kind, state, color, full, passable);
        if (best == null) best = passable ? Blocks.SHORT_GRASS.defaultBlockState() : nearest(Block.class, state, color, true, false);
        for (Property<?> property : state.getProperties()) best = copy(best, state, property);
        return best;
    }

    private static BlockState nearest(Class<?> kind, BlockState state, int color, boolean full, boolean passable) {
        BlockState best = null;
        int least = Integer.MAX_VALUE;
        for (Block block : BuiltInRegistries.BLOCK) {
            if (modded(BuiltInRegistries.BLOCK.getKey(block)) || block.getClass() != kind) continue;
            BlockState one = block.defaultBlockState();
            if (one.isAir() || one.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) != full || one.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty() != passable) continue;
            int away = 0;
            for (int shift = 0; shift < 24; shift += 8) away += Math.abs((color >> shift & 255) - (color(one) >> shift & 255));
            if (away < least) { least = away; best = one; }
        }
        return best;
    }

    private static int color(BlockState state) {
        try { return state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col; } catch (RuntimeException needsWorld) { return 0x707070; }
    }

    /** Another block in the same state, as far as it has the same properties. */
    static BlockState as(Block block, BlockState state) {
        BlockState like = block.defaultBlockState();
        for (Property<?> property : state.getProperties()) like = copy(like, state, property);
        return like;
    }

    private static <T extends Comparable<T>> BlockState copy(BlockState to, BlockState from, Property<T> property) {
        return to.hasProperty(property) ? to.setValue(property, from.getValue(property)) : to;
    }

    /** The packet as a player without mods can read it, or null for nothing. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Packet<?> packet(ServerCommonPacketListenerImpl listener, Packet<?> packet) {
        switch (packet) {
            case ClientboundBundlePacket bundle -> {
                List inside = new ArrayList();
                for (Packet<?> one : bundle.subPackets()) { Packet<?> clean = packet(listener, one); if (clean != null) inside.add(clean); }
                return new ClientboundBundlePacket(inside);
            }
            case ClientboundCustomPayloadPacket payload -> {
                if (!modded(payload.payload().type().id()) || listener.hasChannel(payload.payload().type())) return packet;
                if (listener instanceof ServerGamePacketListenerImpl game) Screens.told(game.player, payload.payload());
                return null;
            }
            case ClientboundAddEntityPacket add -> {
                var type = BuiltInRegistries.ENTITY_TYPE.getKey(add.getType());
                if (!modded(type)) { REAL.remove(add.getId()); return packet; }
                if (!DefaultLiving.is(add.getType())) return null;
                REAL.put(add.getId(), type.toString());
                return packet;
            }
            case ClientboundSetEntityDataPacket data when listener instanceof ServerGamePacketListenerImpl game -> {
                Entity entity = game.player.level().getEntity(data.id());
                // A player has 20 in Minecraft itself, and mods add to that.
                // It may have told of itself before it is in the world.
                boolean known = modded(entity) || entity == null && REAL.containsKey(data.id());
                int last = !known ? entity instanceof net.minecraft.world.entity.player.Player ? 20 : 255 : entity == null || entity instanceof LivingEntity ? 14 : 7;
                var kept = data.packedItems().stream().filter(value -> value.id() <= last && net.minecraft.network.syncher.EntityDataSerializers.getSerializedId(value.serializer()) < 31).toList();
                return kept.size() == data.packedItems().size() ? packet : new ClientboundSetEntityDataPacket(data.id(), kept);
            }
            case ClientboundUpdateRecipesPacket recipes -> {
                return new ClientboundUpdateRecipesPacket(recipes.getRecipes().stream().filter(one -> !modded(one.id()) && !modded(BuiltInRegistries.RECIPE_SERIALIZER.getKey(one.value().getSerializer()))).toList());
            }
            case ClientboundSoundPacket sound when modded(sound.getSound().value().getLocation()) || sound.getSource() != source(sound.getSource()) -> { return new ClientboundSoundPacket(named(sound.getSound()), source(sound.getSource()), sound.getX(), sound.getY(), sound.getZ(), sound.getVolume(), sound.getPitch(), sound.getSeed()); }
            case ClientboundSoundEntityPacket sound when (modded(sound.getSound().value().getLocation()) || sound.getSource() != source(sound.getSource())) && listener instanceof ServerGamePacketListenerImpl game && game.player.level().getEntity(sound.getId()) instanceof Entity from -> {
                return new ClientboundSoundEntityPacket(named(sound.getSound()), source(sound.getSource()), from, sound.getVolume(), sound.getPitch(), sound.getSeed());
            }
            case ClientboundStopSoundPacket stop when stop.getSource() != null && stop.getSource() != source(stop.getSource()) -> { return new ClientboundStopSoundPacket(stop.getName(), source(stop.getSource())); }
            case ClientboundLevelParticlesPacket particles -> { return modded(BuiltInRegistries.PARTICLE_TYPE.getKey(particles.getParticle().getType())) ? null : packet; }
            case ClientboundUpdateMobEffectPacket effect -> { return modded(effect.getEffect().unwrapKey().map(key -> key.location()).orElse(null)) ? null : packet; }
            case ClientboundRemoveMobEffectPacket effect -> { return modded(effect.effect().unwrapKey().map(key -> key.location()).orElse(null)) ? null : packet; }
            case ClientboundOpenScreenPacket screen -> { return modded(BuiltInRegistries.MENU.getKey(screen.getType())) ? null : packet; }
            case ClientboundBlockEntityDataPacket block -> { return modded(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(block.getType())) ? null : packet; }
            default -> { return packet; }
        }
    }

    private static final class DefaultLiving {
        static boolean is(EntityType<?> type) { return net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(type); }
    }
}
