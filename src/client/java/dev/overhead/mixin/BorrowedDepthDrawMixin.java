package dev.overhead.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.overhead.render.LodCompat;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only Overhead's explicitly borrowed DH depth route needs this final lifetime check. */
@Mixin(PreparedRenderType.class)
abstract class BorrowedDepthDrawMixin {
    @Inject(method = "draw", at = @At("HEAD"), cancellable = true)
    private void overhead$validateBorrowedDepth(StagedVertexBuffer.ExecuteInfo info, RenderPass pass,
                                               RenderPipeline pipeline, CallbackInfo callback) {
        if (pipeline.getLocation().getNamespace().equals("overhead")
                && pipeline.getShaderDefines().flags().contains("DH_LOD_DEPTH")
                && !LodCompat.validatePreparedDepth((PreparedRenderType) (Object) this)) callback.cancel();
    }
}
