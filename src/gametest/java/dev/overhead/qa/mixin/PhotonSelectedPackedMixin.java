package dev.overhead.qa.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.qa.PhotonPresentationEvidence;
import dev.overhead.qa.ShaderCompatibilityEvidence;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "dev.overhead.render.SceneGeometry$Packed", remap = false)
public abstract class PhotonSelectedPackedMixin {
    private void begin(int route, int mask) {
        PhotonPresentationEvidence.emissionBegin(route, true, this, mask);
        ShaderCompatibilityEvidence.emissionBegin(route, this);
    }
    private void returned(int route, int vertices) {
        PhotonPresentationEvidence.emissionReturned(route, true, vertices);
        ShaderCompatibilityEvidence.emissionReturned(route, this, vertices);
    }
    @Inject(method = "emitNativeSelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;I)I", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$nativeBegin(VertexConsumer out, int mask, CallbackInfoReturnable<Integer> ci) { begin(0, mask); }
    @Inject(method = "emitNativeSelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;I)I", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$nativeReturned(VertexConsumer out, int mask, CallbackInfoReturnable<Integer> ci) { returned(0, ci.getReturnValueI()); }
    @Inject(method = "emitLodSelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Matrix4fc;I)I", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$lodBegin(VertexConsumer out, Matrix4fc matrix, int mask, CallbackInfoReturnable<Integer> ci) { begin(1, mask); }
    @Inject(method = "emitLodSelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Matrix4fc;I)I", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$lodReturned(VertexConsumer out, Matrix4fc matrix, int mask, CallbackInfoReturnable<Integer> ci) { returned(1, ci.getReturnValueI()); }
    @Inject(method = "emitIrisEntitySelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;I)I", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$entityBegin(VertexConsumer out, int mask, CallbackInfoReturnable<Integer> ci) { begin(2, mask); }
    @Inject(method = "emitIrisEntitySelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;I)I", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$entityReturned(VertexConsumer out, int mask, CallbackInfoReturnable<Integer> ci) { returned(2, ci.getReturnValueI());
        PhotonPresentationEvidence.naturalEmissionReturned(this,mask,ci.getReturnValueI()); }
    @Inject(method = "emitIrisParticleSelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;I)I", at = @At("HEAD"), require = 1, remap = false)
    private void overheadqa$particleBegin(VertexConsumer out, int mask, CallbackInfoReturnable<Integer> ci) { begin(3, mask); }
    @Inject(method = "emitIrisParticleSelected(Lcom/mojang/blaze3d/vertex/VertexConsumer;I)I", at = @At("RETURN"), require = 1, remap = false)
    private void overheadqa$particleReturned(VertexConsumer out, int mask, CallbackInfoReturnable<Integer> ci) { returned(3, ci.getReturnValueI()); }
}
