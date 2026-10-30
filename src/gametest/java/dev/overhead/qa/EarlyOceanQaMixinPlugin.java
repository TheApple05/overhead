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
        if (mixinClassName.startsWith("dev.overhead.qa.mixin.OceanStage")) {
            if (!Boolean.getBoolean("overhead.qa.oceanStageProbe")) return false;
            OceanStageProbe.validateRequestedMode();
            String required = switch(mixinClassName) {
                case "dev.overhead.qa.mixin.OceanStageClientMixin" -> "dev.overhead.OverheadClient";
                case "dev.overhead.qa.mixin.OceanStageSwarmMixin" -> "dev.overhead.environment.BioluminescentSwarm";
                case "dev.overhead.qa.mixin.OceanStageCloudMixin" -> "dev.overhead.cloud.CloudLayers";
                default -> throw new IllegalStateException("Unknown optional ocean probe hook");
            };
            if (!targetClassName.equals(required)) throw new IllegalStateException("Unexpected optional ocean probe target");
            return true;
        }
        if (mixinClassName.equals("dev.overhead.qa.mixin.ShaderMaterialIsolationMixin")) {
            if (!ShaderMaterialDiagnosticEvidence.requested()) return false;
            ShaderMaterialDiagnosticEvidence.validateRequestedMode();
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
