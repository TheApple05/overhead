package dev.overhead.qa.mixin;

import dev.overhead.qa.NativeFrameProfiler;
import dev.overhead.qa.RenderWorkProfiler;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class ProfileWorldRenderMixin {
    @Inject(method = "extract", at = @At("HEAD"))
    private void overheadqa$extractStart(CallbackInfo ci) { RenderWorkProfiler.extractionStarted(); }
    @Inject(method = "extract", at = @At("RETURN"))
    private void overheadqa$extractEnd(CallbackInfo ci) { RenderWorkProfiler.extractionFinished(); }
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void overheadqa$before(CallbackInfo ci) { RenderWorkProfiler.beforeWorld(); NativeFrameProfiler.beforeWorldRender(); }
    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void overheadqa$after(CallbackInfo ci) { NativeFrameProfiler.afterWorldRender(); }
    @Inject(method = "render", at = @At("RETURN"))
    private void overheadqa$presentationEnd(CallbackInfo ci) { RenderWorkProfiler.presentationFinished(); }
}
