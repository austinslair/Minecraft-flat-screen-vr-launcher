package voxylan;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.util.concurrent.DefaultThreadFactory;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.util.concurrent.ThreadLocalRandom;
import org.geysermc.event.subscribe.Subscribe;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.api.event.lifecycle.GeyserPostInitializeEvent;
import org.geysermc.geyser.api.extension.Extension;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.NetherNetChannelFactory;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetDiscoverySignaling;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.PongData;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.util.nethernet.TokenTrust;

/** Shows the world in the worlds list of Bedrock players on the network, as the mod Open to Bedrock does on Fabric. */
public final class Lan implements Extension {
    @Subscribe
    public void ready(GeyserPostInitializeEvent event) {
        GeyserImpl geyser = GeyserImpl.getInstance();
        boolean check = geyser.config().advanced().bedrock().validateBedrockLogin();
        long id = ThreadLocalRandom.current().nextLong();
        var signaling = new NetherNetDiscoverySignaling(id);
        // The login itself is still checked by Geyser.
        signaling.setTokenTrust(TokenTrust.ANY);
        signaling.setMotdProvider((host, address, client) -> {
            // From the game, see Opener.
            String[] world = System.getProperty("voxybridge.world", "Minecraft\nWorld\n1\n8").split("\n");
            return new PongData.Builder().setServerName(world[0]).setLevelName(world[1]).setProtocol(GameProtocol.DEFAULT_BEDROCK_PROTOCOL)
                .setVersion(GameProtocol.DEFAULT_BEDROCK_VERSION).setPlayerCount(Integer.parseInt(world[2])).setMaxPlayerCount(Integer.parseInt(world[3]))
                .setSelfSignedAuth(!check).build();
        });
        var group = new NioEventLoopGroup(0, new DefaultThreadFactory("Open to Bedrock", true));
        try {
            new ServerBootstrap().group(group).channelFactory(NetherNetChannelFactory.server(signaling)).childHandler(new LanPlayers(geyser))
                .bind(new InetSocketAddress(7551)).sync();
            var search = (Channel) read(read(signaling, "discovery"), "channel");
            // By default only 2048 bytes of a message are read, and the join of a console is longer.
            search.config().setRecvByteBufAllocator(new io.netty.channel.FixedRecvByteBufAllocator(65535));
            search.pipeline().addFirst(new ReliableMessages(id));
            System.setProperty("voxybridge.state", "ready");
        } catch (Throwable error) {
            logger().error("Could not show this world to Bedrock players", error);
            System.setProperty("voxybridge.state", "failed " + error);
            signaling.close();
            group.shutdownGracefully();
        }
    }

    private static java.util.List<?> looks() {
        return System.getProperties().get("voxybridge.looks") instanceof java.util.List<?> looks ? looks : java.util.List.of();
    }

    @Subscribe
    public void creatures(org.geysermc.geyser.api.event.lifecycle.GeyserDefineEntitiesEvent event) {
        for (Object id : looks()) event.register(org.geysermc.geyser.api.entity.custom.CustomEntityDefinition.of((String) id));
    }

    @Subscribe
    public void pack(org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent event) {
        if (!looks().isEmpty()) event.register(org.geysermc.geyser.api.pack.ResourcePack.create(org.geysermc.geyser.api.pack.PackCodec.path(java.nio.file.Path.of(System.getProperty("voxybridge.pack")))));
    }

    /** Blocks of mods that travel as rare states of Minecraft's blocks, see Cubes in the mod. */
    @Subscribe
    public void blocks(org.geysermc.geyser.api.event.lifecycle.GeyserDefineCustomBlocksEvent event) {
        if (!(System.getProperties().get("voxybridge.blocks") instanceof java.util.List<?> blocks)) return;
        String[] faces = {"up", "down", "north", "south", "east", "west"};
        for (Object each : blocks) {
            var block = (String[]) each;
            boolean cube = block[2].equals("cube");
            var parts = org.geysermc.geyser.api.block.custom.component.CustomBlockComponents.builder()
                .geometry(org.geysermc.geyser.api.block.custom.component.GeometryComponent.builder().identifier(cube ? "minecraft:geometry.full_block" : "minecraft:geometry.cross").build())
                .lightEmission(Integer.parseInt(block[15]));
            if (block[0].startsWith("minecraft:tripwire")) parts.collisionBoxes(org.geysermc.geyser.api.block.custom.component.BoxComponent.emptyBox());
            for (int face = 0; face < (cube ? 6 : 1); face++) {
                boolean holes = block[4 + face * 2].equals("1");
                var look = org.geysermc.geyser.api.block.custom.component.MaterialInstance.builder().texture(block[3 + face * 2]).renderMethod(holes ? "alpha_test" : "opaque").faceDimming(cube).build();
                parts.materialInstance(cube ? faces[face] : "*", look);
                if (face == 0 && cube) parts.materialInstance("*", look);
            }
            try {
                var data = org.geysermc.geyser.api.block.custom.CustomBlockData.builder().name(block[1]).includedInCreativeInventory(false).components(parts.build()).build();
                event.register(data);
                event.registerOverride(block[0], data.defaultBlockState());
            } catch (RuntimeException refused) {
                logger().warning("No block " + block[1] + ", " + refused);
            }
        }
    }

    /** The translator only knows the similar creature of Minecraft. The mod in the game tells what it really is. */
    @Subscribe
    public void spawn(org.geysermc.geyser.api.event.java.ServerSpawnEntityEvent event) {
        if (System.getProperties().get("voxybridge.real") instanceof java.util.Map<?, ?> real && real.get(event.entityId()) instanceof String id && looks().contains(id))
            event.definition(org.geysermc.geyser.api.entity.custom.CustomEntityDefinition.of(id));
    }

    private static Object read(Object from, String name) throws ReflectiveOperationException {
        Field field = from.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(from);
    }
}
