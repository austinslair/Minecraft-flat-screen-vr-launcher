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
        signaling.setTokenTrust(check ? TokenTrust.MINECRAFT_AUTH : TokenTrust.ANY);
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
            ((Channel) read(read(signaling, "discovery"), "channel")).pipeline().addFirst(new ReliableMessages(id));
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
