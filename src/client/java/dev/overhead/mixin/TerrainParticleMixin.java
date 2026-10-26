package dev.overhead.mixin;

import dev.overhead.render.KappaParticleCompat;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.TerrainParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TerrainParticle.class)
public abstract class TerrainParticleMixin {
    @Inject(method = "getLayer", at = @At("RETURN"), cancellable = true)
    private void overhead$correctKappaDebrisPass(CallbackInfoReturnable<SingleQuadParticle.Layer> result) {
        result.setReturnValue(KappaParticleCompat.select(result.getReturnValue()));
    }
}
