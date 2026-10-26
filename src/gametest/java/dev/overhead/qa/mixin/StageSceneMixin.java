package dev.overhead.qa.mixin;

import dev.overhead.qa.SimulationStageProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exact-descriptor QA spans; profiler remains inactive outside its isolated diagnostic. */
@Mixin(targets = "dev.overhead.scene.SceneManager", remap = false)
public abstract class StageSceneMixin {
    @Inject(method = "tick(Ldev/overhead/scene/Observation;Ldev/overhead/scene/SceneSettings;)V", at = @At("HEAD"), remap = false)
    private void overheadqa$beforeSCENE_TICK(CallbackInfo ci) {
        SimulationStageProfiler.enter(SimulationStageProfiler.Stage.SCENE_TICK);
    }
    @Inject(method = "tick(Ldev/overhead/scene/Observation;Ldev/overhead/scene/SceneSettings;)V", at = @At("RETURN"), remap = false)
    private void overheadqa$afterSCENE_TICK(CallbackInfo ci) {
        SimulationStageProfiler.exit(SimulationStageProfiler.Stage.SCENE_TICK);
    }
}
