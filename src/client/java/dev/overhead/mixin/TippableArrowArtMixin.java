package dev.overhead.mixin;

import dev.overhead.arrow.ArrowTipState;
import dev.overhead.arrow.ArrowVisuals;
import net.minecraft.client.renderer.entity.TippableArrowRenderer;
import net.minecraft.client.renderer.entity.state.TippableArrowRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adapted from tobinio/Real Arrow Tip (MIT), e2033a0, copyright (c) 2023.
 * See META-INF/licenses/real-arrow-tip.txt. Pack changes take effect after resource reload. */
@Mixin(TippableArrowRenderer.class)
public class TippableArrowArtMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/projectile/arrow/Arrow;Lnet/minecraft/client/renderer/entity/state/TippableArrowRenderState;F)V", at = @At("TAIL"))
    private void overhead$extractColor(Arrow entity, TippableArrowRenderState state, float partial, CallbackInfo ci) {
        ((ArrowTipState) state).overhead$setArrowTipColor(entity.getColor());
        if (ArrowVisuals.renderEntityTips()) state.isTipped = entity.getColor() != -1;
    }

    @Inject(method = "getTextureLocation(Lnet/minecraft/client/renderer/entity/state/TippableArrowRenderState;)Lnet/minecraft/resources/Identifier;", at = @At("RETURN"), cancellable = true)
    private void overhead$tippedBase(TippableArrowRenderState state, CallbackInfoReturnable<Identifier> cir) {
        if (ArrowVisuals.renderEntityTips() && state.isTipped) cir.setReturnValue(ArrowVisuals.BASE_TEXTURE);
    }
}
