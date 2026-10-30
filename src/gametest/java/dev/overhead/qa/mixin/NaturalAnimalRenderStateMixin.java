package dev.overhead.qa.mixin;

import dev.overhead.qa.NaturalAnimalReceipt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="dev.overhead.render.OverheadRenderer",remap=false)
public abstract class NaturalAnimalRenderStateMixin {
    @Inject(method="invalidateRenderState()V",at=@At("HEAD"),require=1,remap=false)
    private static void overheadqa$invalidate(CallbackInfo ci){NaturalAnimalReceipt.invalidate();}
}
