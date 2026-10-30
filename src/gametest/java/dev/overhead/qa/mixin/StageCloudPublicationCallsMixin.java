package dev.overhead.qa.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.overhead.cloud.CloudDensity;
import dev.overhead.qa.CloudPublicationProfiler;
import dev.overhead.scene.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;

/** Three exact outer callsites only. No density cell, contact, corner or face callbacks. */
@Mixin(targets = "dev.overhead.cloud.CloudDensity", remap = false)
public abstract class StageCloudPublicationCallsMixin {
    private static final String METHOD = "shapedMesh([FIIILdev/overhead/scene/Vec3d;DI)Ldev/overhead/cloud/CloudDensity$Mesh;";
    @WrapOperation(method = METHOD, at = @At(value = "INVOKE", target = "Ldev/overhead/cloud/CloudDensity;closeDiagonalContacts([BIII)V"), require = 1, remap = false)
    private static void overheadqa$close(byte[] cells, int nx, int ny, int nz, Operation<Void> original) {
        CloudPublicationProfiler.enter(CloudPublicationProfiler.Stage.CLOSE_CONTACTS);
        try { original.call(cells, nx, ny, nz); }
        catch (Throwable error) { CloudPublicationProfiler.failed(error); throw error; }
        finally { CloudPublicationProfiler.exit(CloudPublicationProfiler.Stage.CLOSE_CONTACTS); }
    }
    @WrapOperation(method = METHOD, at = @At(value = "INVOKE", target = "Ldev/overhead/cloud/CloudDensity;unitFaces([BIIILdev/overhead/scene/Vec3d;DI)Ljava/util/List;"), require = 1, remap = false)
    private static List<CloudDensity.Face> overheadqa$unit(byte[] cells, int nx, int ny, int nz, Vec3d origin,
                                                        double size, int budget, Operation<List<CloudDensity.Face>> original) {
        CloudPublicationProfiler.enter(CloudPublicationProfiler.Stage.UNIT_FACES);
        try { return original.call(cells, nx, ny, nz, origin, size, budget); }
        catch (Throwable error) { CloudPublicationProfiler.failed(error); throw error; }
        finally { CloudPublicationProfiler.exit(CloudPublicationProfiler.Stage.UNIT_FACES); }
    }
    @WrapOperation(method = METHOD, at = @At(value = "INVOKE", target = "Ldev/overhead/cloud/CloudDensity;columnDepth([BIIID)[F"), require = 1, remap = false)
    private static float[] overheadqa$depth(byte[] cells, int nx, int ny, int nz, double size, Operation<float[]> original) {
        CloudPublicationProfiler.enter(CloudPublicationProfiler.Stage.COLUMN_DEPTH);
        try { return original.call(cells, nx, ny, nz, size); }
        catch (Throwable error) { CloudPublicationProfiler.failed(error); throw error; }
        finally { CloudPublicationProfiler.exit(CloudPublicationProfiler.Stage.COLUMN_DEPTH); }
    }
}
