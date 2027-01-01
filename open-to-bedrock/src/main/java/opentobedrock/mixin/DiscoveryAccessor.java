package opentobedrock.mixin;

import io.netty.channel.Channel;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetDiscovery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = NetherNetDiscovery.class, remap = false)
public interface DiscoveryAccessor {
    @Accessor("channel")
    Channel openToBedrock$channel();
}
