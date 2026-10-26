package dev.overhead.qa.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Isolated native QA must not compare phases under different desktop inactivity limits. */
@Mixin(FramerateLimitTracker.class)
public abstract class ProfileFramerateMixin {
    @Inject(method = "getThrottleReason", at = @At("HEAD"), cancellable = true)
    private void overheadqa$consistentFrameLimit(CallbackInfoReturnable<FramerateLimitTracker.FramerateThrottleReason> result) {
        if (Boolean.getBoolean("overhead.qa.livingOcean") && Minecraft.getInstance().level != null) {
            result.setReturnValue(FramerateLimitTracker.FramerateThrottleReason.NONE);
        }
    }
}
