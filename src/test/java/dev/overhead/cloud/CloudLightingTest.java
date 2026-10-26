package dev.overhead.cloud;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CloudLightingTest {
    @Test void thicknessLeavesAlphaAndClearEdgesUnchangedAndHasAGentlePhysicalCap() {
        int silver = 0xffe1edff;
        assertEquals(silver, CloudDensity.shadeByThickness(silver, 0));
        int dim = CloudDensity.shadeByThickness(silver, 32);
        assertEquals(255, dim >>> 24);
        assertTrue((dim >> 16 & 255) < (silver >> 16 & 255));
        assertTrue((dim >> 16 & 255) >= (silver >> 16 & 255) * .87);
        assertEquals(dim, CloudDensity.shadeByThickness(silver, 10_000));
        assertEquals(silver, CloudDensity.shadeByThickness(silver, Double.NaN));
    }

    @Test void equalWorldDepthMatchesAcrossVoxelQualities() {
        for (int voxel : new int[]{8, 12, 16}) {
            int height = 48 / voxel;
            float[] solid = new float[3 * height * 3];
            Arrays.fill(solid, 1);
            var mesh = CloudDensity.shapedMesh(solid, 3, height, 3, Vec3d.ZERO, voxel, 4096);
            for (var face : mesh.faces()) {
                if (face.direction() == 2)
                    assertEquals(new CloudDensity.VertexLighting(32, 32, 32, 32), face.lighting(),
                            "The capped physical underside depth cannot change with voxel size");
                if (face.direction() == 3)
                    assertEquals(CloudDensity.VertexLighting.CLEAR, face.lighting());
            }
        }
    }

    @Test void airyGapsReleaseColumnShadowInsteadOfDarkeningEveryLowerLayer() {
        float[] solid = {1, 1, 0, 0, 1, 1};
        var mesh = CloudDensity.shapedMesh(solid, 1, 6, 1, Vec3d.ZERO, 8, 4096);
        double lowerTopDepth = Double.NaN;
        for (var face : mesh.faces()) if (face.direction() == 3 && face.a().y() < 24)
            lowerTopDepth = face.lighting().a();
        assertEquals(0, lowerTopDepth, "Two empty cells let the lower separate bank regain its bright top");
    }

    @Test void sharedRoundedCornersHaveIdenticalDepthAndCompleteUnchangedExteriors() {
        int width = 24, height = 18;
        float[] field = new float[width * height * width];
        Vec3d origin = new Vec3d(-96, 120, -96), anchor = new Vec3d(0, 160, 0);
        for (int y = 0; y < height; y++) for (int z = 0; z < width; z++) for (int x = 0; x < width; x++)
            field[CloudDensity.index(x, y, z, width, width)] = (float) CloudDensity.preview(
                    origin.add((x + .5) * 8, (y + .5) * 8, (z + .5) * 8), anchor);
        var mesh = CloudDensity.shapedMesh(field, width, height, width, origin, 8, 4096);
        Map<Vec3d, Double> shared = new HashMap<>();
        double minimum = Double.POSITIVE_INFINITY, maximum = 0;
        for (var face : mesh.faces()) {
            var light = face.lighting();
            Vec3d[] points = {face.a(), face.b(), face.c(), face.d()};
            double[] depths = {light.a(), light.b(), light.c(), light.d()};
            for (int i = 0; i < points.length; i++) {
                var prior = shared.putIfAbsent(points[i], depths[i]);
                if (prior != null) assertEquals(prior, depths[i], 0,
                        "Neighboring faces must agree exactly at a rounded corner");
                assertTrue(Double.isFinite(depths[i]) && depths[i] >= 0 && depths[i] <= 32);
                minimum = Math.min(minimum, depths[i]); maximum = Math.max(maximum, depths[i]);
            }
        }
        assertEquals(0, minimum);
        assertTrue(maximum >= 24, "The joined cloud must include both clear rims and deeper body shading");
        assertEquals(0, mesh.discardedCells());
        assertTrue(mesh.faces().size() <= 4096);
    }
}
