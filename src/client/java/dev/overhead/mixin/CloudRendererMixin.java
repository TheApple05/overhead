package dev.overhead.mixin;

import dev.overhead.cloud.CloudControl;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Both native transparency modes yield only while Overhead has a replacement mesh. */
@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin {
    @Shadow private int quadCount;
    @Shadow private boolean needsRebuild;

    /** Clear prepared native faces as well, so render wrappers cannot draw a second cloud layer. */
    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"), cancellable = true)
    private void overhead$replacePreparedClouds(CallbackInfo result) {
        if (CloudControl.replacingVanilla()) {
            quadCount = 0;
            // Returning ownership to vanilla must rebuild instead of reusing the suppressed empty frame.
            needsRebuild = true;
            result.cancel();
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", at = @At("HEAD"), cancellable = true)
    private void overhead$replaceClassic(CallbackInfo result) {
        if (CloudControl.replacingVanilla()) result.cancel();
    }
    @Inject(method = "renderOit", at = @At("HEAD"), cancellable = true)
    private void overhead$replaceOit(CallbackInfo result) {
        if (CloudControl.replacingVanilla()) result.cancel();
    }
}
