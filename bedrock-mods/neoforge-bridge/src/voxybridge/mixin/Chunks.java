package voxybridge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;import net.minecraft.server.network.*;import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;import voxybridge.Bridge;
@Mixin(PlayerChunkSender.class)
abstract class Chunks {
    @WrapMethod(method="sendChunk")
    private static void voxybridge$chunk(ServerGamePacketListenerImpl player,ServerLevel level,LevelChunk chunk,Operation<Void> send){
        if(!Bridge.plain(player.getConnection())){send.call(player,level,chunk);return;}
        Bridge.any=true;Bridge.PLAIN.set(true);
        try{send.call(player,level,chunk);}finally{Bridge.PLAIN.set(false);}
    }
}
