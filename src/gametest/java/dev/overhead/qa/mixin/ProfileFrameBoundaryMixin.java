package dev.overhead.qa.mixin;

import dev.overhead.qa.RenderWorkProfiler;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** MixinExtras applies its outer wrapper after ordinary injectors, keeping all original HEADs inside. */
@Mixin(value = GameRenderer.class, remap = false)
public abstract class ProfileFrameBoundaryMixin {
    @WrapMethod(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", require = 1, remap = false)
    private void overheadqa$frame(DeltaTracker tracker, boolean advanceGameTime, Operation<Void> original) {
        RenderWorkProfiler.beforeExtractionCall();
        original.call(tracker, advanceGameTime);
    }
}
