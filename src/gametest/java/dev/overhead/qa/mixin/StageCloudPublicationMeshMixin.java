package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.overhead.cloud.CloudDensity;
import dev.overhead.qa.CloudPublicationProfiler;
import dev.overhead.scene.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** One root mesh call per publish; recursive coarsening remains inside this span. */
@Mixin(targets = "dev.overhead.cloud.CloudLayers", remap = false)
public abstract class StageCloudPublicationMeshMixin {
    @WrapOperation(method = "publish(Ldev/overhead/cloud/CloudLayers$Build;Ldev/overhead/scene/Observation;)V",
            at = @At(value = "INVOKE", target = "Ldev/overhead/cloud/CloudDensity;shapedMesh([FIIILdev/overhead/scene/Vec3d;DI)Ldev/overhead/cloud/CloudDensity$Mesh;"),
            require = 1, remap = false)
    private CloudDensity.Mesh overheadqa$shapedMesh(float[] density, int nx, int ny, int nz, Vec3d origin,
                                                 double size, int maxQuads, Operation<CloudDensity.Mesh> original) {
        CloudPublicationProfiler.enter(CloudPublicationProfiler.Stage.SHAPED_MESH);
        try { return original.call(density, nx, ny, nz, origin, size, maxQuads); }
        catch (Throwable error) { CloudPublicationProfiler.failed(error); throw error; }
        finally { CloudPublicationProfiler.exit(CloudPublicationProfiler.Stage.SHAPED_MESH); }
    }
}
