package dev.overhead.mixin;

import dev.overhead.render.LodCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional DH 7 Blaze3D observer; clearing alone does not publish successful depth. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.render.blaze.BlazeDhMetaRenderer", remap = false)
abstract class DhDepthClearMixin {
    @Inject(method = "clearDhDepthAndColorTextures", at = @At("RETURN"), require = 0, remap = false)
    private void overhead$depthCleared(@Coerce Object params, CallbackInfo callback) { LodCompat.depthCleared(params); }
}
