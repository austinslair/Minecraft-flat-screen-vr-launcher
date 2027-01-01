package voxybridge.mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.*;import org.spongepowered.asm.mixin.Mixin;import voxybridge.Bridge;
@Mixin(MappedRegistry.class)
abstract class Things {
    @WrapMethod(method="getId(Ljava/lang/Object;)I")
    private int voxybridge$id(Object value,Operation<Integer> id){
        if(value!=null && Bridge.any && Bridge.PLAIN.get()){Object like=Bridge.like((Registry<?>)(Object)this,value);if(like!=null) value=like;}
        return id.call(value);
    }
}
