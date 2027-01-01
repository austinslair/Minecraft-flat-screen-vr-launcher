package voxybridge.mixin;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.Connection;import net.minecraft.network.protocol.login.ServerboundHelloPacket;import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.*;import org.spongepowered.asm.mixin.injection.At;
/** Bedrock players have no Java account. Their own login was checked by Geyser, which runs on this device. */
@Mixin(ServerLoginPacketListenerImpl.class)
abstract class Login {
    @Shadow @Final Connection connection;
    @Unique private boolean voxybridge$here(){return !connection.isMemoryConnection() && connection.getRemoteAddress() instanceof java.net.InetSocketAddress from && from.getAddress().isLoopbackAddress();}
    @ModifyExpressionValue(method="handleHello",at=@At(value="INVOKE",target="Lnet/minecraft/server/MinecraftServer;usesAuthentication()Z"))
    private boolean voxybridge$account(boolean needed){return needed && !voxybridge$here();}
    // The dot keeps them apart from Java players with the same name.
    @WrapMethod(method="handleHello")
    private void voxybridge$name(ServerboundHelloPacket hello,Operation<Void> handle){
        handle.call(!voxybridge$here()?hello:new ServerboundHelloPacket("."+hello.name().substring(0,Math.min(15,hello.name().length())),hello.profileId()));
    }
}
