package dev.overhead.qa.mixin;

import dev.overhead.qa.SimulationStageProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exact-descriptor QA spans; profiler remains inactive outside its isolated diagnostic. */
@Mixin(targets = "dev.overhead.environment.EnchantedBookEffects", remap = false)
public abstract class StageBookMixin {
    @Inject(method = "tick(Lnet/minecraft/client/Minecraft;Ldev/overhead/scene/SceneSettings;Ldev/overhead/config/ExpandedSettings;)V", at = @At("HEAD"), remap = false)
    private void overheadqa$beforeBOOK_TICK(CallbackInfo ci) {
        SimulationStageProfiler.enter(SimulationStageProfiler.Stage.BOOK_TICK);
    }
    @Inject(method = "tick(Lnet/minecraft/client/Minecraft;Ldev/overhead/scene/SceneSettings;Ldev/overhead/config/ExpandedSettings;)V", at = @At("RETURN"), remap = false)
    private void overheadqa$afterBOOK_TICK(CallbackInfo ci) {
        SimulationStageProfiler.exit(SimulationStageProfiler.Stage.BOOK_TICK);
    }
}
