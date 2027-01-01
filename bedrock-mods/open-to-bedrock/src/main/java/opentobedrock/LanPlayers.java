package opentobedrock;

import io.netty.channel.Channel;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.network.bedrock.nethernet.NetherNetChannelInitialiser;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.NetherNetChannel;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.util.nethernet.IdentityKeyVerifier;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.util.nethernet.TransportIdentityBinding;

/**
 * Hands players to Geyser like its own listener does, with one difference.
 *
 * <p>Geyser wants the connection itself to carry the player's identity, so that a copied login cannot be used
 * by someone else. Bedrock may leave that out on a local network, and would then always be refused. Such a
 * player is let through to the login here, but only from a local address. Geyser still checks there that
 * Microsoft signed the login. A player who does send an identity is held to it.
 */
final class LanPlayers extends NetherNetChannelInitialiser {
    LanPlayers(GeyserImpl geyser) {
        super(geyser);
    }

    @Override
    protected void preInitChannel(Channel channel) {
        super.preInitChannel(channel);
        if (channel instanceof NetherNetChannel player
            && isLocal(player.signaledAddress().address())) {
            TransportIdentityBinding.install(channel, new NoIdentity());
            org.slf4j.LoggerFactory.getLogger("Open to Bedrock").info("A Bedrock player is connecting");
            channel.closeFuture().addListener(closed -> org.slf4j.LoggerFactory.getLogger("Open to Bedrock").info("The connection of a Bedrock player ended"));
        }
    }

    static boolean isLocal(InetSocketAddress socketAddress) {
        InetAddress address = socketAddress == null ? null : socketAddress.getAddress();
        return address != null
            && (address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                // Unique local addresses (fc00::/7), the IPv6 kind of 192.168.x.x, which Java has no method for.
                || address instanceof Inet6Address && (address.getAddress()[0] & 0xFE) == 0xFC);
    }

    private static final class NoIdentity extends IdentityKeyVerifier {
        @Override
        protected boolean matches(byte[] loginKey) {
            return true;
        }

        @Override
        protected void release() {
        }
    }
}
