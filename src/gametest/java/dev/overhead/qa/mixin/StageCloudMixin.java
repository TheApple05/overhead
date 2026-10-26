package dev.overhead.qa.mixin;

import dev.overhead.qa.SimulationStageProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exact-descriptor QA spans; profiler remains inactive outside its isolated diagnostic. */
@Mixin(targets = "dev.overhead.cloud.CloudLayers", remap = false)
public abstract class StageCloudMixin {
    @Inject(method = "tick(Ldev/overhead/scene/Observation;Ldev/overhead/scene/SceneSettings;ZLdev/overhead/scene/Vec3d;)V", at = @At("HEAD"), remap = false)
    private void overheadqa$beforeCLOUD_TICK(CallbackInfo ci) {
        SimulationStageProfiler.enter(SimulationStageProfiler.Stage.CLOUD_TICK);
    }
    @Inject(method = "tick(Ldev/overhead/scene/Observation;Ldev/overhead/scene/SceneSettings;ZLdev/overhead/scene/Vec3d;)V", at = @At("RETURN"), remap = false)
    private void overheadqa$afterCLOUD_TICK(CallbackInfo ci) {
        SimulationStageProfiler.exit(SimulationStageProfiler.Stage.CLOUD_TICK);
    }
    @Inject(method = "publish(Ldev/overhead/cloud/CloudLayers$Build;Ldev/overhead/scene/Observation;)V", at = @At("HEAD"), remap = false)
    private void overheadqa$beforeCLOUD_PUBLISH(CallbackInfo ci) {
        SimulationStageProfiler.enter(SimulationStageProfiler.Stage.CLOUD_PUBLISH);
    }
    @Inject(method = "publish(Ldev/overhead/cloud/CloudLayers$Build;Ldev/overhead/scene/Observation;)V", at = @At("RETURN"), remap = false)
    private void overheadqa$afterCLOUD_PUBLISH(CallbackInfo ci) {
        SimulationStageProfiler.exit(SimulationStageProfiler.Stage.CLOUD_PUBLISH);
    }
}
