package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.overhead.qa.OceanStageProbe;
import dev.overhead.scene.Observation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Optional cloud publication marker shares the exact measured client tick. */
@Mixin(targets="dev.overhead.cloud.CloudLayers",remap=false)
public abstract class OceanStageCloudMixin {
    @WrapMethod(method="publish(Ldev/overhead/cloud/CloudLayers$Build;Ldev/overhead/scene/Observation;)V",require=1,remap=false)
    private void overheadqa$cloud(@Coerce Object build,Observation observation,Operation<Void> original) {
        boolean measured=OceanStageProbe.recording();if(measured)OceanStageProbe.enter(OceanStageProbe.Stage.CLOUD_PUBLICATION);
        try { original.call(build,observation); }
        finally { if(measured)OceanStageProbe.exit(OceanStageProbe.Stage.CLOUD_PUBLICATION); }
    }
}
