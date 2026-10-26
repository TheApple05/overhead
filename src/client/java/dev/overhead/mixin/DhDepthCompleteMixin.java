package dev.overhead.mixin;

import dev.overhead.render.LodCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe only the full terrain path after its normal cleanup, never a parameter-only update. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.LodRenderer", remap = false)
abstract class DhDepthCompleteMixin {
    @Inject(method = "renderTerrain(Lcom/seibel/distanthorizons/core/render/RenderParams;Lcom/seibel/distanthorizons/core/wrapperInterfaces/minecraft/IProfilerWrapper;Z)V",
            at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/core/wrapperInterfaces/render/renderPass/IDhMetaRenderer;runRenderPassCleanup(Lcom/seibel/distanthorizons/core/render/RenderParams;)V",
                    shift = At.Shift.AFTER), require = 0, remap = false)
    private void overhead$depthComplete(@Coerce Object params, @Coerce Object profiler, boolean deferred, CallbackInfo callback) {
        LodCompat.depthCompleted(params, deferred);
    }
}
