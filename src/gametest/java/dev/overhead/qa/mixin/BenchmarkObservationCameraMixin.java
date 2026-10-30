package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.overhead.qa.BenchmarkObservationCamera;
import dev.overhead.scene.Observation;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The production observe method still calculates every world attribute from the substituted tick eye. */
@Mixin(targets = "dev.overhead.OverheadClient", remap = false)
public abstract class BenchmarkObservationCameraMixin {
    @ModifyExpressionValue(method = "observe(Lnet/minecraft/client/Minecraft;)Ldev/overhead/scene/Observation;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;position()Lnet/minecraft/world/phys/Vec3;"),
            require = 1, remap = false)
    private static Vec3 overheadqa$tickEye(Vec3 original, Minecraft client) {
        return BenchmarkObservationCamera.position(original, client);
    }

    @Inject(method = "observe(Lnet/minecraft/client/Minecraft;)Ldev/overhead/scene/Observation;",
            at = @At("RETURN"), require = 1, remap = false)
    private static void overheadqa$observation(Minecraft client, CallbackInfoReturnable<Observation> result) {
        BenchmarkObservationCamera.observed(client, result.getReturnValue());
    }
}
