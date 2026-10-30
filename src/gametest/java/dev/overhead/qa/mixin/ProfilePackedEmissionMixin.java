package dev.overhead.qa.mixin;

import dev.overhead.qa.RenderWorkProfiler;
import dev.overhead.qa.ShaderCompatibilityEvidence;
import dev.overhead.qa.PhotonPresentationEvidence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every pinned Packed route is individually required; outer queued callbacks retain their own prefixes. */
@Mixin(targets = "dev.overhead.render.SceneGeometry$Packed", remap = false)
public abstract class ProfilePackedEmissionMixin {
    @Shadow abstract int vertexCount();
    @Inject(method = "emit(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$nativeBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_NATIVE); ShaderCompatibilityEvidence.emissionBegin(0, this); PhotonPresentationEvidence.emissionBegin(0, false, this, 15); }
    @Inject(method = "emit(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$nativeAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_NATIVE); if (ShaderCompatibilityEvidence.observesEmissionReturns()) ShaderCompatibilityEvidence.emissionReturned(0, this, vertexCount()); if (PhotonPresentationEvidence.active()) PhotonPresentationEvidence.emissionReturned(0, false, vertexCount()); }
    @Inject(method = "emitLod(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Matrix4fc;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$lodBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_LOD); ShaderCompatibilityEvidence.emissionBegin(1, this); PhotonPresentationEvidence.emissionBegin(1, false, this, 15); }
    @Inject(method = "emitLod(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Matrix4fc;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$lodAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_LOD); if (ShaderCompatibilityEvidence.observesEmissionReturns()) ShaderCompatibilityEvidence.emissionReturned(1, this, vertexCount()); if (PhotonPresentationEvidence.active()) PhotonPresentationEvidence.emissionReturned(1, false, vertexCount()); }
    @Inject(method = "emitIrisEntity(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$irisEntityBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_IRIS_ENTITY); ShaderCompatibilityEvidence.emissionBegin(2, this); PhotonPresentationEvidence.emissionBegin(2, false, this, 15); }
    @Inject(method = "emitIrisEntity(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$irisEntityAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_IRIS_ENTITY); if (ShaderCompatibilityEvidence.observesEmissionReturns()) ShaderCompatibilityEvidence.emissionReturned(2, this, vertexCount()); if (PhotonPresentationEvidence.active()) PhotonPresentationEvidence.emissionReturned(2, false, vertexCount()); }
    @Inject(method = "emitIrisParticle(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$irisParticleBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_IRIS_PARTICLE); ShaderCompatibilityEvidence.emissionBegin(3, this); PhotonPresentationEvidence.emissionBegin(3, false, this, 15); }
    @Inject(method = "emitIrisParticle(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$irisParticleAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_IRIS_PARTICLE); if (ShaderCompatibilityEvidence.observesEmissionReturns()) ShaderCompatibilityEvidence.emissionReturned(3, this, vertexCount()); if (PhotonPresentationEvidence.active()) PhotonPresentationEvidence.emissionReturned(3, false, vertexCount()); }
}
