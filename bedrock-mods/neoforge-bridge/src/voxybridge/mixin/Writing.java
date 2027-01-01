package voxybridge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.netty.buffer.ByteBuf;import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.*;import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;import voxybridge.Bridge;
@Mixin(PacketEncoder.class)
abstract class Writing {
    @WrapMethod(method="encode(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;Lio/netty/buffer/ByteBuf;)V")
    private void voxybridge$encode(ChannelHandlerContext context,Packet<?> packet,ByteBuf out,Operation<Void> encode){
        boolean plain=context.pipeline().get("packet_handler") instanceof Connection connection && Bridge.plain(connection);
        if(!plain){encode.call(context,packet,out);return;}
        Bridge.any=true;Bridge.PLAIN.set(true);
        try{encode.call(context,packet,out);}finally{Bridge.PLAIN.set(false);}
    }
}
