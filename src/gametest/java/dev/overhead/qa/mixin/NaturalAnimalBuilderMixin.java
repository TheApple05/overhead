package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.overhead.qa.NaturalAnimalReceipt;
import dev.overhead.render.AmbientQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One complete quad observer; no vertex/triangle wrappers or replay. */
@Mixin(targets="dev.overhead.render.SceneGeometry$Builder",remap=false)
public abstract class NaturalAnimalBuilderMixin {
    @WrapMethod(method="quad(Ldev/overhead/render/AmbientQuad;DLdev/overhead/render/SceneGeometry$Context;B)V")
    private void overheadqa$quad(AmbientQuad quad,double distance,@Coerce Object context,byte role,Operation<Void> original){
        int before=NaturalAnimalReceipt.quadBegin(this);
        original.call(quad,distance,context,role);
        NaturalAnimalReceipt.quadReturned(this,quad,role,before);
    }
    @Inject(method="finish()Ldev/overhead/render/SceneGeometry$Packed;",at=@At("RETURN"),require=1,remap=false)
    private void overheadqa$finished(CallbackInfoReturnable<Object> ci){NaturalAnimalReceipt.builderFinished(this,ci.getReturnValue());}
}
