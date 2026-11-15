package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.overhead.qa.PhotonPresentationEvidence;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.joml.Matrix4f;

@Mixin(targets = "dev.overhead.render.OverheadRenderer", remap = false)
public abstract class PhotonSubmissionContextMixin {
    @WrapMethod(method = "submitSelected(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderContext;Ldev/overhead/render/OverheadRenderer$PreparedFrame;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/rendertype/RenderType;ZZLorg/joml/Matrix4f;)V")
    private static void overheadqa$prepared(LevelRenderContext context, @Coerce Object prepared, RenderType birds,
            RenderType atmosphere, boolean shaders, boolean particles, Matrix4f depth, Operation<Void> original) {
        boolean observe = PhotonPresentationEvidence.active();
        if (observe) PhotonPresentationEvidence.preparedBegin(prepared);
        try { original.call(context, prepared, birds, atmosphere, shaders, particles, depth); }
        finally { if (observe) PhotonPresentationEvidence.preparedEnd(); }
    }
    @WrapMethod(method = "submitSelectedDraw(Lnet/fabricmc/fabric/api/client/rendering/v1/level/LevelRenderContext;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer;Z)V")
    private static void overheadqa$selectedType(LevelRenderContext context, RenderType type,
            SubmitNodeCollector.CustomGeometryRenderer draw, boolean afterTerrain, Operation<Void> original) {
        original.call(context, type, PhotonPresentationEvidence.wrapSubmission(type, draw, afterTerrain), afterTerrain);
    }
    @WrapOperation(method = "submit", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitCustomGeometry(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/SubmitNodeCollector$CustomGeometryRenderer;)V"), require = 3, remap = false)
    private void overheadqa$legacyType(SubmitNodeCollector collector, PoseStack pose, RenderType type,
            SubmitNodeCollector.CustomGeometryRenderer draw, Operation<Void> original) {
        original.call(collector, pose, type, PhotonPresentationEvidence.wrapSubmission(type, draw, false));
    }
    @WrapOperation(method = "submit", at = @At(value = "NEW", target = "net/minecraft/client/renderer/feature/CustomFeatureRenderer$Submit"), require = 1, remap = false)
    private CustomFeatureRenderer.Submit overheadqa$legacySurface(PoseStack.Pose pose, RenderType type,
            SubmitNodeCollector.CustomGeometryRenderer draw, Operation<CustomFeatureRenderer.Submit> original) {
        return original.call(pose, type, PhotonPresentationEvidence.wrapSubmission(type, draw, true));
    }
}
