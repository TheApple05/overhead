package dev.overhead.qa.mixin;

import dev.overhead.qa.NaturalAnimalReceipt;
import dev.overhead.render.AmbientSceneSnapshot;
import dev.overhead.render.RenderRangePolicy;
import dev.overhead.scene.SceneSnapshot;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets="dev.overhead.render.SceneGeometry",remap=false)
public abstract class NaturalAnimalGeometryMixin {
    @Inject(method="extractSnapshotWithShaderRolesWithinRange(Ldev/overhead/scene/SceneSnapshot;Ldev/overhead/render/AmbientSceneSnapshot;Ljava/lang/Object;Lnet/minecraft/client/renderer/state/level/CameraRenderState;FFLdev/overhead/render/RenderRangePolicy;)Ldev/overhead/render/SceneGeometry$SnapshotExtraction;",at=@At("HEAD"),require=1,remap=false)
    private static void overheadqa$begin(SceneSnapshot scene,AmbientSceneSnapshot ambient,Object world,CameraRenderState camera,
            float partial,float stars,RenderRangePolicy range,CallbackInfoReturnable<Object> ci){NaturalAnimalReceipt.extractionBegin(ambient,world,camera,partial);}
    @Inject(method="extractSnapshotWithShaderRolesWithinRange(Ldev/overhead/scene/SceneSnapshot;Ldev/overhead/render/AmbientSceneSnapshot;Ljava/lang/Object;Lnet/minecraft/client/renderer/state/level/CameraRenderState;FFLdev/overhead/render/RenderRangePolicy;)Ldev/overhead/render/SceneGeometry$SnapshotExtraction;",at=@At("RETURN"),require=1,remap=false)
    private static void overheadqa$returned(SceneSnapshot scene,AmbientSceneSnapshot ambient,Object world,CameraRenderState camera,
            float partial,float stars,RenderRangePolicy range,CallbackInfoReturnable<Object> ci){NaturalAnimalReceipt.extractionReturned(ci.getReturnValue());}
}
