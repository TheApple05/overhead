package dev.overhead.qa.mixin;

import dev.overhead.qa.SimulationStageProfiler;
import dev.overhead.qa.BenchmarkObservationCamera;
import dev.overhead.qa.OceanDetailProbe;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exact-descriptor QA spans; profiler remains inactive outside its isolated diagnostic. */
@Mixin(targets = "dev.overhead.OverheadClient", remap = false)
public abstract class StageClientMixin {
    @Inject(method = "tick(Lnet/minecraft/client/Minecraft;)V", at = @At("HEAD"), remap = false)
    private void overheadqa$beforeCLIENT_TICK(Minecraft client, CallbackInfo ci) {
        BenchmarkObservationCamera.beforeSimulation(client);
        OceanDetailProbe.beforeSimulation(client);
        SimulationStageProfiler.enter(SimulationStageProfiler.Stage.CLIENT_TICK);
    }
    @Inject(method = "tick(Lnet/minecraft/client/Minecraft;)V", at = @At("RETURN"), remap = false)
    private void overheadqa$afterCLIENT_TICK(Minecraft client, CallbackInfo ci) {
        SimulationStageProfiler.exit(SimulationStageProfiler.Stage.CLIENT_TICK);
        OceanDetailProbe.afterSimulation(client);
        BenchmarkObservationCamera.afterSimulation(client);
    }
    @Inject(method = "publishScenery()V", at = @At("HEAD"), remap = false)
    private void overheadqa$beforePUBLISH_SCENERY(CallbackInfo ci) {
        SimulationStageProfiler.enter(SimulationStageProfiler.Stage.PUBLISH_SCENERY);
    }
    @Inject(method = "publishScenery()V", at = @At("RETURN"), remap = false)
    private void overheadqa$afterPUBLISH_SCENERY(CallbackInfo ci) {
        SimulationStageProfiler.exit(SimulationStageProfiler.Stage.PUBLISH_SCENERY);
    }
}
