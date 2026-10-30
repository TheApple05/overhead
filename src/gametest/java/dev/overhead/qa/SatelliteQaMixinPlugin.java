package dev.overhead.qa;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import java.util.List;
import java.util.Set;

/** Inactive legacy launches neither apply hooks nor resolve satellite-only production classes. */
public final class SatelliteQaMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) { }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (!Boolean.getBoolean("overhead.qa.satellites")) return false;
        return switch (mixin) {
            case "dev.overhead.qa.mixin.SatelliteSceneFilterMixin" -> target.equals("dev.overhead.render.SceneGeometry");
            case "dev.overhead.qa.mixin.SatellitePackedMixin" -> target.equals("dev.overhead.render.SceneGeometry$Packed");
            case "dev.overhead.qa.mixin.SatelliteWorldFrameMixin" -> target.equals("net.minecraft.client.renderer.GameRenderer");
            default -> throw new IllegalStateException("Unknown SAT-only hook");
        };
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) { }
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) { }
}
