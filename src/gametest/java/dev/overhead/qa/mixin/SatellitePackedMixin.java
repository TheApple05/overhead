package dev.overhead.qa.mixin;

import dev.overhead.qa.SatelliteEvidence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "dev.overhead.render.SceneGeometry$Packed", remap = false)
public abstract class SatellitePackedMixin {
    @Shadow abstract int vertexCount();
    @Inject(method = "emit(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadsat$native(CallbackInfo ci) { SatelliteEvidence.emitted(0, vertexCount()); }
    @Inject(method = {"emitIrisEntity", "emitIrisParticle", "emitLod"}, at = @At("RETURN"), require = 3, remap = false)
    private void overheadsat$other(CallbackInfo ci) { SatelliteEvidence.emitted(1, vertexCount()); }
}
