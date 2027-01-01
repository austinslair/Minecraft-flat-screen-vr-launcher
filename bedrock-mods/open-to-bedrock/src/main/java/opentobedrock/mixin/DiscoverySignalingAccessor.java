package opentobedrock.mixin;

import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetDiscovery;
import org.geysermc.geyser.shaded.org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetDiscoverySignaling;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = NetherNetDiscoverySignaling.class, remap = false)
public interface DiscoverySignalingAccessor {
    @Accessor("discovery")
    NetherNetDiscovery openToBedrock$discovery();
}
