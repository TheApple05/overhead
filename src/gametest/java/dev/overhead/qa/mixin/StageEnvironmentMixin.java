package dev.overhead.qa.mixin;

import dev.overhead.qa.SimulationStageProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exact-descriptor QA spans; profiler remains inactive outside its isolated diagnostic. */
@Mixin(targets = "dev.overhead.environment.EnvironmentEffects", remap = false)
public abstract class StageEnvironmentMixin {
    @Inject(method = "tick(Lnet/minecraft/client/Minecraft;Ldev/overhead/scene/Observation;Ldev/overhead/scene/SceneSettings;Ldev/overhead/config/ExpandedSettings;Ldev/overhead/scene/Vec3d;)V", at = @At("HEAD"), remap = false)
    private void overheadqa$beforeENVIRONMENT_TICK(CallbackInfo ci) {
        SimulationStageProfiler.enter(SimulationStageProfiler.Stage.ENVIRONMENT_TICK);
    }
    @Inject(method = "tick(Lnet/minecraft/client/Minecraft;Ldev/overhead/scene/Observation;Ldev/overhead/scene/SceneSettings;Ldev/overhead/config/ExpandedSettings;Ldev/overhead/scene/Vec3d;)V", at = @At("RETURN"), remap = false)
    private void overheadqa$afterENVIRONMENT_TICK(CallbackInfo ci) {
        SimulationStageProfiler.exit(SimulationStageProfiler.Stage.ENVIRONMENT_TICK);
    }
}
