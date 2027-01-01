package voxylan;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.socket.DatagramPacket;
import java.util.LinkedHashMap;
import java.util.Map;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.NetherNetConstants;

/**
 * Lets Bedrock 26.70 and later join. Since that version, Bedrock wraps each join message (id 2) in a
 * reliable message (id 3), and repeats it until it gets an acknowledgement (id 4). Geyser's network library
 * only knows ids 0 to 2, so this acknowledges the wrapper and passes on what is inside.
 *
 * <p>Everything is little-endian. A wrapper holds: id (2 bytes), sender (8), version (8), recipient (8),
 * nonce (8), sequence (8), the inner length including itself (2), and the inner message. The library removes
 * the length in front of the id, and puts it back when it encrypts.
 *
 * @see <a href="https://github.com/CloudburstMC/Network/issues/117">CloudburstMC/Network#117</a>
 */
final class ReliableMessages extends ChannelInboundHandlerAdapter {
    private static final int MESSAGE = 2;
    private static final int RELIABLE_MESSAGE = 3;
    private static final int ACKNOWLEDGEMENT = 4;
    private static final long VERSION = 1;
    /** Id, sender, version and recipient, which the inner message starts with too. */
    private static final int MESSAGE_HEADER = 2 + 8 + 8 + 8;
    private static final int RELIABLE_HEADER = MESSAGE_HEADER + 8 + 8 + 2;
    private static final int REMEMBERED = 1024;
    private static final long REMEMBER_NANOS = 15_000_000_000L;

    private record Key(long sender, long nonce, long sequence) {
    }

    private final long networkId;
    private final Map<Key, Long> handled = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Long> eldest) {
            return size() > REMEMBERED;
        }
    };

    ReliableMessages(long networkId) {
        this.networkId = networkId;
    }

    @Override
    public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
        if (message instanceof DatagramPacket packet) {
            ByteBuf data = decrypt(packet);
            heard(packet, data);
            if (data != null) {
                try {
                    // No world is open, so there is none to show. One that cannot be joined stayed in the list otherwise.
                    if (data.readableBytes() >= 2 && data.getUnsignedShortLE(data.readerIndex()) == 0 && System.getProperty("voxybridge.world") == null) {
                        packet.release();
                        return;
                    }
                    if (data.readableBytes() >= 2 && data.getUnsignedShortLE(data.readerIndex()) == RELIABLE_MESSAGE) {
                        try {
                            unwrap(context, packet, data);
                        } finally {
                            packet.release();
                        }
                        return;
                    }
                } finally {
                    data.release();
                }
            }
        }
        super.channelRead(context, message);
    }

    private final Map<String, Integer> told = new java.util.HashMap<>();

    /** For the log: what came from whom, a few times each. Searches come every second. */
    private void heard(DatagramPacket packet, ByteBuf data) {
        int kind = data == null || data.readableBytes() < 2 ? -1 : data.getUnsignedShortLE(data.readerIndex());
        String words = kind == 0 ? "search" : kind < 0 ? "message that cannot be read" : "message of kind " + kind;
        int times = told.merge(packet.sender().getAddress().getHostAddress() + words, 1, Integer::sum);
        if (times <= (kind == 0 ? 1 : 12) && told.size() < 200) {
            org.slf4j.LoggerFactory.getLogger("Open to Bedrock").info("Bedrock {} of {} bytes from {}", words, packet.content().readableBytes(), packet.sender().getAddress().getHostAddress());
        }
    }

    /** Leaves the packet itself unread, for the library to read if it is not a reliable message. */
    private static ByteBuf decrypt(DatagramPacket packet) {
        try {
            return NetherNetConstants.decryptDiscoveryPacket(packet.content().duplicate());
        } catch (Exception e) {
            // Anyone on the network can send anything to this port.
            return null;
        }
    }

    private void unwrap(ChannelHandlerContext context, DatagramPacket packet, ByteBuf data) throws Exception {
        if (data.readableBytes() < RELIABLE_HEADER + MESSAGE_HEADER) {
            return;
        }
        data.skipBytes(2);
        long sender = data.readLongLE();
        long version = data.readLongLE();
        long recipient = data.readLongLE();
        long nonce = data.readLongLE();
        long sequence = data.readLongLE();
        data.skipBytes(2);
        int inner = data.readerIndex();
        if (version != VERSION || recipient != networkId || sender == networkId
            || data.getUnsignedShortLE(inner) != MESSAGE || data.getLongLE(inner + 2) != sender) {
            return;
        }

        // Repeats are acknowledged too: the first acknowledgement may have been lost.
        context.writeAndFlush(encrypt(packet, acknowledgement(sender, nonce, sequence)));
        long now = System.nanoTime();
        handled.values().removeIf(time -> now - time > REMEMBER_NANOS);
        if (handled.putIfAbsent(new Key(sender, nonce, sequence), now) == null) {
            byte[] encrypted = NetherNetConstants.encryptDiscoveryPacket(data);
            context.fireChannelRead(new DatagramPacket(Unpooled.wrappedBuffer(encrypted), packet.recipient(), packet.sender()));
        }
    }

    private ByteBuf acknowledgement(long recipient, long nonce, long sequence) {
        return Unpooled.buffer()
            .writeShortLE(ACKNOWLEDGEMENT)
            .writeLongLE(networkId)
            .writeLongLE(VERSION)
            .writeLongLE(recipient)
            .writeLongLE(nonce)
            .writeLongLE(sequence);
    }

    private static DatagramPacket encrypt(DatagramPacket answered, ByteBuf data) throws Exception {
        try {
            return new DatagramPacket(Unpooled.wrappedBuffer(NetherNetConstants.encryptDiscoveryPacket(data)), answered.sender());
        } finally {
            data.release();
        }
    }
}
