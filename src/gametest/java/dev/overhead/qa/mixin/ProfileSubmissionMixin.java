package dev.overhead.qa.mixin;

import dev.overhead.qa.RenderWorkProfiler;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "dev.overhead.render.OverheadRenderer", remap = false)
public abstract class ProfileSubmissionMixin {
    @Dynamic("Absent only in pinned0.2.1; RenderWorkProfiler verifies exact class fingerprint and actual per-frame hits")
    @Inject(method = "beginRenderFrame()V", at = @At("HEAD"), require = 0, remap = false)
    private static void overheadqa$setupBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.FRAME_SETUP); }
    @Dynamic("Absent only in pinned0.2.1; verified before every timing window")
    @Inject(method = "beginRenderFrame()V", at = @At("RETURN"), require = 0, remap = false)
    private static void overheadqa$setupAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.FRAME_SETUP); }

    @Inject(method = "lambda$register$0(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelExtractionContext;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$extractBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EXTRACTION); }
    @Inject(method = "lambda$register$0(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelExtractionContext;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$extractAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EXTRACTION); }

    @Inject(method = "submit(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderContext;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$submitBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.SUBMISSION); }
    @Inject(method = "submit(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderContext;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$submitAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.SUBMISSION); }

    @Inject(method = {"lambda$submit$0", "lambda$submit$1", "lambda$submit$2"}, at = @At("HEAD"), require = 3, remap = false)
    private static void overheadqa$emitBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMISSION); }
    @Inject(method = {"lambda$submit$0", "lambda$submit$1", "lambda$submit$2"}, at = @At("RETURN"), require = 3, remap = false)
    private static void overheadqa$emitAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMISSION); }
}
