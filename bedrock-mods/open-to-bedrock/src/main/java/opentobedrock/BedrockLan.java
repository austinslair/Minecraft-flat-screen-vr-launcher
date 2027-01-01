package opentobedrock;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.FixedRecvByteBufAllocator;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.util.concurrent.DefaultThreadFactory;
import java.net.InetSocketAddress;
import java.util.concurrent.ThreadLocalRandom;
import opentobedrock.mixin.DiscoveryAccessor;
import opentobedrock.mixin.DiscoverySignalingAccessor;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.network.bedrock.GameProtocol;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.NetherNetChannelFactory;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetDiscovery;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetDiscoverySignaling;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.PongData;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.util.nethernet.TokenTrust;

/**
 * Answers Bedrock's search for worlds on the local network, and hands the players who join to Geyser.
 *
 * <p>Geyser only listens for players who type in an address, which consoles cannot do. Its network
 * library can also do what a Bedrock world does on a local network; Geyser just never starts it.
 */
final class BedrockLan {
    /** The UDP port Bedrock searches for worlds on. It cannot be changed on the Bedrock side. */
    private static final int DISCOVERY_PORT = 7551;

    private final EventLoopGroup group = new NioEventLoopGroup(0, new DefaultThreadFactory("Open to Bedrock", true));
    private Channel channel;
    private volatile LanWorld world;

    BedrockLan(LanWorld world) {
        this.world = world;
    }

    /** Throws if the port is taken, which is the case while Bedrock itself runs on this computer. */
    void start(GeyserImpl geyser) throws Exception {
        boolean checkLogin = geyser.config().advanced().bedrock().validateBedrockLogin();
        long networkId = ThreadLocalRandom.current().nextLong();
        NetherNetDiscoverySignaling signaling = new NetherNetDiscoverySignaling(networkId);
        // The login itself is still checked by Geyser. Here a clock that is wrong or a server of Microsoft
        // that does not answer would make the join fail without a word.
        signaling.setTokenTrust(TokenTrust.ANY);
        signaling.setMotdProvider((host, address, client) -> describe(world, !checkLogin));
        try {
            channel = new ServerBootstrap()
                .group(group)
                .channelFactory(NetherNetChannelFactory.server(signaling))
                .childHandler(new LanPlayers(geyser))
                .bind(new InetSocketAddress(DISCOVERY_PORT))
                .sync()
                .channel();
            NetherNetDiscovery discovery = ((DiscoverySignalingAccessor) signaling).openToBedrock$discovery();
            Channel search = ((DiscoveryAccessor) discovery).openToBedrock$channel();
            // By default only 2048 bytes of a message are read. The join of a console with its identity is
            // longer, and what was cut off could not be decrypted: the console said "connection failed".
            search.config().setRecvByteBufAllocator(new FixedRecvByteBufAllocator(65535));
            search.pipeline().addFirst(new ReliableMessages(networkId));
        } catch (Throwable e) {
            signaling.close();
            stop();
            throw e;
        }
    }

    void update(LanWorld world) {
        this.world = world;
    }

    void stop() {
        if (channel != null) {
            channel.close();
            channel = null;
        }
        group.shutdownGracefully();
    }

    private static PongData describe(LanWorld world, boolean selfSigned) {
        return new PongData.Builder()
            .setServerName(world.host())
            .setLevelName(world.name())
            .setProtocol(GameProtocol.DEFAULT_BEDROCK_PROTOCOL)
            .setVersion(GameProtocol.DEFAULT_BEDROCK_VERSION)
            .setPlayerCount(world.players())
            .setMaxPlayerCount(world.maxPlayers())
            .setIsHardcore(world.hardcore())
            .setSelfSignedAuth(selfSigned)
            .build();
    }
}
