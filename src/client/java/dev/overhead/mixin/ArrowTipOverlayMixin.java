package dev.overhead.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.overhead.arrow.ArrowTipState;
import dev.overhead.arrow.ArrowVisuals;
import net.minecraft.client.model.object.projectile.ArrowModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ArrowRenderer;
import net.minecraft.client.renderer.entity.state.ArrowRenderState;
import net.minecraft.client.renderer.entity.state.TippableArrowRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adapted from tobinio/Real Arrow Tip (MIT), e2033a0, copyright (c) 2023.
 * See META-INF/licenses/real-arrow-tip.txt. Exactly one extra cutout model pass for a tipped arrow. */
@Mixin(ArrowRenderer.class)
public abstract class ArrowTipOverlayMixin<S extends ArrowRenderState> {
    @Shadow @Final private ArrowModel model;

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/ArrowRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V"))
    private void overhead$submitTip(S state, PoseStack poses, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (!ArrowVisuals.renderEntityTips() || !(state instanceof TippableArrowRenderState)) return;
        int color = ((ArrowTipState) state).overhead$arrowTipColor();
        if (color == -1) return;
        collector.submitModel(model, state, poses, RenderTypes.entityCutout(ArrowVisuals.HEAD_TEXTURE),
                state.lightCoords, OverlayTexture.NO_OVERLAY, ARGB.opaque(color), null, state.outlineColor);
    }
}
