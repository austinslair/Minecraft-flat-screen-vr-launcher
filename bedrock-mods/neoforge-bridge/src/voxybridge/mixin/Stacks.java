package voxybridge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.RegistryFriendlyByteBuf;import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;import voxybridge.Bridge;
@Mixin(targets="net.minecraft.world.item.ItemStack$1")
abstract class Stacks {
    @WrapMethod(method="encode(Lnet/minecraft/network/RegistryFriendlyByteBuf;Lnet/minecraft/world/item/ItemStack;)V")
    private void voxybridge$encode(RegistryFriendlyByteBuf out,ItemStack stack,Operation<Void> encode){encode.call(out,Bridge.any && Bridge.PLAIN.get()?Bridge.stack(stack):stack);}
}
