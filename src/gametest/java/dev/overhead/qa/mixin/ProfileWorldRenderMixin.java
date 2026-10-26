package dev.overhead.qa.mixin;

import dev.overhead.qa.NativeFrameProfiler;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class ProfileWorldRenderMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void overheadqa$before(CallbackInfo ci) { NativeFrameProfiler.beforeWorldRender(); }
    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void overheadqa$after(CallbackInfo ci) { NativeFrameProfiler.afterWorldRender(); }
}
