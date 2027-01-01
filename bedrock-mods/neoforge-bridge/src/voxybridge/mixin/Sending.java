package voxybridge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.*;import net.minecraft.network.protocol.Packet;import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.*;import voxybridge.Bridge;
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class Sending {
    @Shadow @Final protected Connection connection;
    @WrapMethod(method="send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V")
    private void voxybridge$send(Packet<?> packet,PacketSendListener listener,Operation<Void> send){
        if(Bridge.plain(connection)){packet=Bridge.packet((ServerCommonPacketListenerImpl)(Object)this,packet);if(packet==null) return;}
        send.call(packet,listener);
    }
}
