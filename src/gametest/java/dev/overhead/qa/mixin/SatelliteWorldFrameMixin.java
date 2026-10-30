package dev.overhead.qa.mixin;

import dev.overhead.qa.SatelliteEvidence;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class SatelliteWorldFrameMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"), require = 1)
    private void overheadsat$begin(CallbackInfo ci) { SatelliteEvidence.worldStarted(); }
    @Inject(method = "renderLevel", at = @At("RETURN"), require = 1)
    private void overheadsat$end(CallbackInfo ci) { SatelliteEvidence.worldReturned(); }
}
