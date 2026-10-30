package dev.overhead.qa.mixin;

import dev.overhead.qa.RenderWorkProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every pinned Packed route is individually required; outer queued callbacks retain their own prefixes. */
@Mixin(targets = "dev.overhead.render.SceneGeometry$Packed", remap = false)
public abstract class ProfilePackedEmissionMixin {
    @Inject(method = "emit(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$nativeBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_NATIVE); }
    @Inject(method = "emit(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$nativeAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_NATIVE); }
    @Inject(method = "emitLod(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Matrix4fc;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$lodBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_LOD); }
    @Inject(method = "emitLod(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Matrix4fc;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$lodAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_LOD); }
    @Inject(method = "emitIrisEntity(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$irisEntityBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_IRIS_ENTITY); }
    @Inject(method = "emitIrisEntity(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$irisEntityAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_IRIS_ENTITY); }
    @Inject(method = "emitIrisParticle(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$irisParticleBefore(CallbackInfo ci) { RenderWorkProfiler.enter(RenderWorkProfiler.Stage.EMIT_IRIS_PARTICLE); }
    @Inject(method = "emitIrisParticle(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$irisParticleAfter(CallbackInfo ci) { RenderWorkProfiler.exit(RenderWorkProfiler.Stage.EMIT_IRIS_PARTICLE); }
}
