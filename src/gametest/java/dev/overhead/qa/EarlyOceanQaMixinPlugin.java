package dev.overhead.qa;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import java.util.List;
import java.util.Set;

/** Default QA never applies or resolves optional preview15-only cloud callsites. */
public final class EarlyOceanQaMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) { CloudPublicationProfiler.validateRequestedMode(); }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.startsWith("dev.overhead.qa.mixin.NaturalAnimal")) {
            if (!Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) return false;
            NaturalAnimalReceipt.validateRequestedMode();
            String expected = mixinClassName.endsWith("PublicationMixin") ? "dev.overhead.OverheadClient"
                    : mixinClassName.endsWith("GeometryMixin") ? "dev.overhead.render.SceneGeometry"
                    : mixinClassName.endsWith("BuilderMixin") ? "dev.overhead.render.SceneGeometry$Builder"
                    : mixinClassName.endsWith("FrameMixin") ? "net.minecraft.client.renderer.GameRenderer"
                    : "dev.overhead.render.OverheadRenderer";
            if (!targetClassName.equals(expected)) throw new IllegalStateException("Unexpected natural receipt target");
            return true;
        }
        if (mixinClassName.equals("dev.overhead.qa.mixin.PhotonBodyMinimumCallbacksMixin")
                || mixinClassName.equals("dev.overhead.qa.mixin.PhotonBodyMinimumPackedMixin")) {
            if (!Boolean.getBoolean(PhotonBodyMinimumEvidence.PROPERTY) && !Boolean.getBoolean(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY)
                    && !Boolean.getBoolean(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY)) return false;
            PhotonBodyMinimumEvidence.validateRequestedMode();
            String expected = mixinClassName.endsWith("PackedMixin") ? "dev.overhead.render.SceneGeometry$Packed" : "dev.overhead.render.OverheadRenderer";
            if (!targetClassName.equals(expected)) throw new IllegalStateException("Unexpected P26 body witness target");
            return true;
        }
        if (mixinClassName.startsWith("dev.overhead.qa.mixin.Photon")) {
            if (!PhotonPresentationEvidence.requested()) return false;
            PhotonPresentationEvidence.validateRequestedMode();
            String expected = mixinClassName.endsWith("ProgramAssignmentMixin") ? "dev.overhead.render.IrisCompat"
                    : mixinClassName.endsWith("SelectedPackedMixin") ? "dev.overhead.render.SceneGeometry$Packed"
                    : "dev.overhead.render.OverheadRenderer";
            if (!targetClassName.equals(expected)) throw new IllegalStateException("Unexpected P23 Photon target");
            return true;
        }
        if (mixinClassName.equals("dev.overhead.qa.mixin.ShaderMaterialIsolationMixin")) {
            if (!ShaderMaterialDiagnosticEvidence.requested()&&!BodyLightDiagnosticEvidence.requested()) return false;
            if(BodyLightDiagnosticEvidence.requested())BodyLightDiagnosticEvidence.validateRequestedMode();
            else ShaderMaterialDiagnosticEvidence.validateRequestedMode();
            if (!targetClassName.equals("dev.overhead.render.OverheadRenderer")) throw new IllegalStateException("Unexpected material isolation target");
            return true;
        }
        if (!mixinClassName.equals("dev.overhead.qa.mixin.StageCloudPublicationMeshMixin")
                && !mixinClassName.equals("dev.overhead.qa.mixin.StageCloudPublicationCallsMixin")) return true;
        if (!CloudPublicationProfiler.requested()) return false;
        String required = mixinClassName.endsWith("MeshMixin") ? "dev.overhead.cloud.CloudLayers" : "dev.overhead.cloud.CloudDensity";
        if (!targetClassName.equals(required)) throw new IllegalStateException("Unexpected optional cloud stage mixin target");
        CloudPublicationProfiler.validateOptionalMixin();
        return true;
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
