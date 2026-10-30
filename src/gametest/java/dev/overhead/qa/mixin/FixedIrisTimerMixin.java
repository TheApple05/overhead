package dev.overhead.qa.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.overhead.qa.ShaderCompatibilityEvidence;

/** Legacy fixed-time captures remain the default; dedicated gameplay QA can observe the live Iris clock. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.uniforms.SystemTimeUniforms$Timer", remap = false)
public abstract class FixedIrisTimerMixin {
    @Shadow private float frameTimeCounter;
    @Shadow private float lastFrameTime;

    @Inject(method = "beginFrame", at = @At("HEAD"), cancellable = true, remap = false)
    private void overhead$fixedTime(long now, CallbackInfo ci) {
        if (!ShaderCompatibilityEvidence.shouldFreezeShaderTime(System.getProperty("overhead.qa.shaderPack", ""),
                Boolean.getBoolean("overhead.qa.lighting"), Boolean.getBoolean(ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY))) return;
        frameTimeCounter = 20;
        lastFrameTime = .05f;
        ci.cancel();
    }
}
