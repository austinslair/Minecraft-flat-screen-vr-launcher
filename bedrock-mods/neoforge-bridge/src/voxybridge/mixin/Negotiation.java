package voxybridge.mixin;
import org.spongepowered.asm.mixin.Mixin;import org.spongepowered.asm.mixin.injection.*;
import net.neoforged.neoforge.network.negotiation.NegotiationResult;
@Mixin(net.neoforged.neoforge.network.registration.NetworkRegistry.class)
abstract class Negotiation {
    @Redirect(method="initializeOtherConnection(Lnet/minecraft/network/protocol/configuration/ServerConfigurationPacketListener;)Z",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/network/negotiation/NegotiationResult;success()Z"))
    private static boolean voxybridge$enter(NegotiationResult result){return true;}
    // Geyser tells about channels of its own, which NeoForge would disconnect it for.
    @Inject(method="handleModdedPayload(Lnet/minecraft/network/protocol/common/ServerCommonPacketListener;Lnet/minecraft/network/protocol/common/ServerboundCustomPayloadPacket;)V",at=@At("HEAD"),cancellable=true)
    private static void voxybridge$ignore(net.minecraft.network.protocol.common.ServerCommonPacketListener listener,net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket packet,org.spongepowered.asm.mixin.injection.callback.CallbackInfo info){
        if(voxybridge.Bridge.plain(listener.getConnection())){info.cancel();voxybridge.Bridge.received(listener,packet.payload());}
    }
    // For them NeoForge negotiates once more when the world is entered.
    @Redirect(method="initializeNeoForgeConnection(Lnet/minecraft/network/protocol/configuration/ServerConfigurationPacketListener;Ljava/util/Map;)V",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/network/negotiation/NegotiationResult;success()Z"))
    private static boolean voxybridge$again(NegotiationResult result,net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener listener,java.util.Map<?,?> channels){
        return result.success() || voxybridge.Bridge.plain(listener.getConnection());
    }
}
