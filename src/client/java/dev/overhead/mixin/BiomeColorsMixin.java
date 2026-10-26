package dev.overhead.mixin;

import dev.overhead.water.DepthWaterTint;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeColors.class)
public abstract class BiomeColorsMixin {
    @Inject(method = "getAverageWaterColor", at = @At("RETURN"), cancellable = true)
    private static void overhead$depthWaterColor(BlockAndTintGetter snapshot, BlockPos position,
                                                CallbackInfoReturnable<Integer> result) {
        result.setReturnValue(DepthWaterTint.apply(snapshot, position, result.getReturnValueI()));
    }
}
