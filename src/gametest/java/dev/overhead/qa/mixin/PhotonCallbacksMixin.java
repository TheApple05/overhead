package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.overhead.qa.PhotonPresentationEvidence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "dev.overhead.render.OverheadRenderer", remap = false)
public abstract class PhotonCallbacksMixin {
    @Inject(method = {"lambda$submit$0", "lambda$submit$1", "lambda$submit$2"}, at = @At("HEAD"), require = 3, remap = false)
    private static void overheadqa$legacyBegin(CallbackInfo ci) { PhotonPresentationEvidence.callbackBegin(false); }
    @Inject(method = {"lambda$submit$0", "lambda$submit$1", "lambda$submit$2"}, at = @At("RETURN"), require = 3, remap = false)
    private static void overheadqa$legacyEnd(CallbackInfo ci) { PhotonPresentationEvidence.callbackReturned(false); }
    @Inject(method = "lambda$selectedDraw$0(Ldev/overhead/render/OverheadRenderer$FrameState;ZZLdev/overhead/render/SceneGeometry$Packed;ILorg/joml/Matrix4f;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("HEAD"), require = 1, remap = false)
    private static void overheadqa$selectedBegin(CallbackInfo ci) { PhotonPresentationEvidence.callbackBegin(true); }
    @Inject(method = "lambda$selectedDraw$0(Ldev/overhead/render/OverheadRenderer$FrameState;ZZLdev/overhead/render/SceneGeometry$Packed;ILorg/joml/Matrix4f;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At("RETURN"), require = 1, remap = false)
    private static void overheadqa$selectedEnd(CallbackInfo ci) { PhotonPresentationEvidence.callbackReturned(true); }
    @WrapMethod(method = "stillUsable(Ldev/overhead/render/OverheadRenderer$FrameState;)Z")
    private static boolean overheadqa$actualUsable(@Coerce Object state, Operation<Boolean> original) {
        boolean result = original.call(state);
        if (PhotonPresentationEvidence.hasCallbackContext()) PhotonPresentationEvidence.usableReturned(result);
        return result;
    }
}
