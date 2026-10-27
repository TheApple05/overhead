package dev.overhead.mixin;

import dev.overhead.render.OverheadRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs before optional LOD render hooks; elapsed wall time cannot identify a rendered frame. */
@Mixin(GameRenderer.class)
abstract class RenderFrameMixin {
    @Inject(method = "extract", at = @At("HEAD"))
    private void overhead$beginFrame(CallbackInfo callback) { OverheadRenderer.beginRenderFrame(); }

    @Inject(method = {"resetData", "setLevel"}, at = @At("HEAD"))
    private void overhead$invalidateFrame(CallbackInfo callback) { OverheadRenderer.invalidateRenderState(); }
}
