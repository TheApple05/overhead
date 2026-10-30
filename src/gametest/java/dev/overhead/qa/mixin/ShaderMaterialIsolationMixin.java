package dev.overhead.qa.mixin;

import dev.overhead.qa.ShaderMaterialDiagnosticEvidence;
import dev.overhead.qa.BodyLightDiagnosticEvidence;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applied only to the standalone diagnostic; no saved preference is changed to isolate its scene. */
@Mixin(targets = "dev.overhead.render.OverheadRenderer", remap = false)
public abstract class ShaderMaterialIsolationMixin {
    @Inject(method = "submit(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderContext;)V", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void overheadqa$isolate(LevelRenderContext context, CallbackInfo ci) {
        if (ShaderMaterialDiagnosticEvidence.isolatesProductionRenderer()||BodyLightDiagnosticEvidence.isolatesProductionRenderer()) ci.cancel();
    }
}
