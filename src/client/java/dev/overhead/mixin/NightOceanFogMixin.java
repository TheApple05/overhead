package dev.overhead.mixin;

import dev.overhead.OverheadClient;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.water.DepthWaterTint;
import dev.overhead.water.NightOceanFogMath;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Night ocean art direction; all special status fog, other fluids and Bathymetry retain ownership. */
@Mixin(FogRenderer.class)
public abstract class NightOceanFogMixin {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void overhead$nightOceanFog(Camera camera, int renderDistanceInChunks, DeltaTracker deltaTracker,
                                        float darkenWorldAmount, ClientLevel level, CallbackInfoReturnable<FogData> result) {
        var config = OverheadClient.config();
        if (config == null || config.get().activity() <= 0 || DepthWaterTint.externalBathymetryPresent()
                || level == null || !level.dimension().equals(Level.OVERWORLD)) return;
        var options = config.expanded();
        if (!options.bioluminescence() || !options.depthWaterTint() || options.depthWaterStrength() <= 0
                || options.atmosphereOwner().usesExternalAtmosphere(OverheadRenderer.shaderPackInUse())) return;
        if (camera.getFluidInCamera() != FogType.WATER || !level.hasChunkAt(camera.blockPosition())
                || !level.getBiome(camera.blockPosition()).is(BiomeTags.IS_OCEAN)) return;
        if (camera.entity() instanceof LivingEntity entity && (entity.hasEffect(MobEffects.BLINDNESS)
                || entity.hasEffect(MobEffects.DARKNESS) || entity.hasEffect(MobEffects.NIGHT_VISION))) return;
        float partial = deltaTracker.getGameTimeDeltaPartialTick(false);
        double day = (Math.floorMod(level.getOverworldClockTime(), 24000) + partial) / 24000.0;
        if (NightOceanFogMath.nightWeight(day) <= 0) return;
        FogData fog = result.getReturnValue();
        double depth = Math.max(0, level.getSeaLevel() - camera.position().y);
        var changed = NightOceanFogMath.color(new NightOceanFogMath.Color(fog.color.x(), fog.color.y(), fog.color.z()),
                day, depth, options.depthWaterStrength(), level.getRainLevel(partial), level.getThunderLevel(partial));
        fog.color.set((float)changed.red(), (float)changed.green(), (float)changed.blue(), fog.color.w());
        float oldEnd = fog.environmentalEnd;
        float newEnd = (float)NightOceanFogMath.distanceEnd(oldEnd, day, options.depthWaterStrength());
        if (newEnd > oldEnd && oldEnd > 0) {
            // Vanilla has already applied water adaptation; maintain that relative range and
            // sky/cloud ratios. Chunk render fog and the actual loaded area are untouched.
            float scale = newEnd / oldEnd;
            fog.environmentalEnd = newEnd; fog.skyEnd *= scale; fog.cloudEnd *= scale;
        }
    }
}
