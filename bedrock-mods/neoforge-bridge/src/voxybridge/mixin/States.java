package voxybridge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.IdMapper;import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;import voxybridge.Bridge;
@Mixin(IdMapper.class)
abstract class States {
    @WrapMethod(method="getId(Ljava/lang/Object;)I")
    private int voxybridge$id(Object value,Operation<Integer> id){return id.call(value instanceof BlockState state && Bridge.any && Bridge.PLAIN.get()?Bridge.state(state):value);}
}
