package dev.overhead.qa.mixin;

import dev.overhead.qa.SatelliteEvidence;
import dev.overhead.scene.SceneSnapshot;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;

@Mixin(targets = "dev.overhead.render.SceneGeometry", remap = false)
public abstract class SatelliteSceneFilterMixin {
    @ModifyVariable(method = "extract", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 1, remap = false)
    private static SceneSnapshot overheadsat$filter(SceneSnapshot scene) { return SatelliteEvidence.filter(scene); }
    @Inject(method = "extract", at = @At("RETURN"), require = 1, remap = false)
    private static void overheadsat$extracted(SceneSnapshot scene, List<?> ambient, CameraRenderState camera,
                                              float partial, float stars, CallbackInfoReturnable<Object> cir) {
        SatelliteEvidence.extracted(scene, ambient, camera, partial, stars);
    }
}
