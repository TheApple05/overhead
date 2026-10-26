package dev.overhead.mixin;

import dev.overhead.render.LodCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional observer: no DH code or settings are replaced. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam", remap = false)
public abstract class DhRenderParamMixin {
    @Inject(method = "update", at = @At("RETURN"), require = 0, remap = false)
    private void overhead$captureProjection(CallbackInfo callback) {
        LodCompat.captureDhProjection(this);
    }
}
