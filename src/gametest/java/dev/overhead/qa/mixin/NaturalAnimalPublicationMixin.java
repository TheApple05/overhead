package dev.overhead.qa.mixin;

import dev.overhead.qa.NaturalAnimalReceipt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="dev.overhead.OverheadClient",remap=false)
public abstract class NaturalAnimalPublicationMixin {
    @Inject(method="publishScenery()V",at=@At("RETURN"),require=1,remap=false)
    private void overheadqa$source(CallbackInfo ci){NaturalAnimalReceipt.published(this);}
    @Inject(method="clearScenery()V",at=@At("HEAD"),require=1,remap=false)
    private void overheadqa$clear(CallbackInfo ci){NaturalAnimalReceipt.invalidate();}
}
