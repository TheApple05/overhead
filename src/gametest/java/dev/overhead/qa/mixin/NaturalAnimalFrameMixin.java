package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.overhead.qa.NaturalAnimalReceipt;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=GameRenderer.class,remap=false)
public abstract class NaturalAnimalFrameMixin {
    @WrapMethod(method="extract(Lnet/minecraft/client/DeltaTracker;Z)V",require=1,remap=false)
    private void overheadqa$frame(DeltaTracker tracker,boolean advance,Operation<Void> original){
        NaturalAnimalReceipt.frameBegin();boolean returned=false;
        try{original.call(tracker,advance);returned=true;}finally{NaturalAnimalReceipt.extractionFinally(returned);}
    }
    @Inject(method="renderLevel",at=@At("RETURN"),require=1,remap=false)
    private void overheadqa$completed(CallbackInfo ci){NaturalAnimalReceipt.worldReturned();}
    @Inject(method={"resetData","setLevel"},at=@At("HEAD"),require=2,remap=false)
    private void overheadqa$invalidate(CallbackInfo ci){NaturalAnimalReceipt.invalidate();}
}
