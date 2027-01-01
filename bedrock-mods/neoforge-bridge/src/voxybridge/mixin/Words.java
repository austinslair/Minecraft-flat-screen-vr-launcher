package voxybridge.mixin;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;import org.spongepowered.asm.mixin.injection.*;
@Mixin(TranslatableContents.class)
abstract class Words {
    @ModifyVariable(method="<init>",at=@At(value="INVOKE",target="Ljava/lang/Object;<init>()V",shift=At.Shift.AFTER),ordinal=1,argsOnly=true)
    private String voxybridge$words(String fallback,String key){return voxybridge.Bridge.words(key,fallback);}
}
