package dev.overhead.cloud;

import dev.overhead.scene.Vec3d;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CloudCornerCacheTest {
    @Test void naturalBanksKeepEveryMeshAttributeAndTheExactCornerSharingPattern() {
        int nx = 32, ny = 12, nz = 32;
        Vec3d origin = new Vec3d(-64, 192, -64);
        float[] field = natural(nx, ny, nz, origin, 8);
        equivalent(field, nx, ny, nz, origin, 8, 65_536);
    }

    @Test void diagonalContactClosureKeepsEveryMeshAttributeAndSharedCorner() {
        int n = 4;
        float[] field = new float[n * n * n];
        for (int[] p : new int[][]{{0, 0, 0}, {1, 1, 0}, {2, 1, 1}, {2, 2, 2}, {3, 3, 2}})
            field[CloudDensity.index(p[0], p[1], p[2], n, n)] = 1;
        equivalent(field, n, n, n, new Vec3d(-2.25, 210.5, 3.75), 8, 4096);
    }

    @Test void checkerboardClosureKeepsFullMeshAttributesAtOddDimensions() {
        equivalent(checkerboard(9, 7, 9), 9, 7, 9, Vec3d.ZERO, 12, 65_536);
    }

    @Test void hardCapsRetainTheSameCompleteCoarsenedMesh() {
        float[] field = checkerboard(19, 11, 17);
        var fine = FrozenCloudCornerReference.shapedMesh(field, 19, 11, 17, Vec3d.ZERO, 8, 65_536);
        for (int cap : new int[]{6, 24, 64, 256}) {
            var mesh = equivalent(field, 19, 11, 17, Vec3d.ZERO, 8, cap);
            assertTrue(mesh.faces().size() <= cap);
            assertTrue(mesh.occupiedCells() < fine.occupiedCells(), "Fixture must exercise whole-field coarsening");
        }
    }

    @Test void farCoordinateAndFractionalLatticesKeepExactDoubleResults() {
        float[] field = checkerboard(11, 5, 9);
        for (Vec3d origin : List.of(new Vec3d(29_999_897.125, 192.5, -29_999_901.375),
                new Vec3d(-29_999_897.375, 274.125, 29_999_901.625))) {
            for (double size : new double[]{7.25, 12})
                equivalent(field, 11, 5, 9, origin, size, 65_536);
        }
    }

    @Test void laterGenerationsAndInputReuseCannotMutateRetainedMeshesOrPoints() {
        float[] field = checkerboard(11, 7, 9);
        var retained = equivalent(field, 11, 7, 9, Vec3d.ZERO, 8, 4096);
        var frozen = FrozenCloudCornerReference.shapedMesh(field, 11, 7, 9, Vec3d.ZERO, 8, 4096);
        List<Vec3d> originalPoints = points(retained);
        List<Integer> originalSharing = identityPattern(retained);
        var repeated = CloudDensity.shapedMesh(field, 11, 7, 9, Vec3d.ZERO, 8, 4096);
        assertEquals(retained, repeated);
        assertNotSame(originalPoints.getFirst(), points(repeated).getFirst(), "Corner cache must belong only to its generation");
        for (int generation = 0; generation < 8; generation++) {
            Arrays.fill(field, generation % 2 == 0 ? 0 : 1);
            CloudDensity.shapedMesh(field, 11, 7, 9, new Vec3d(generation * 8, 192, 0), 8, 64);
            assertEquals(frozen, retained);
            assertEquals(originalSharing, identityPattern(retained));
            List<Vec3d> currentPoints = points(retained);
            for (int i = 0; i < originalPoints.size(); i++) assertSame(originalPoints.get(i), currentPoints.get(i));
        }
        assertThrows(UnsupportedOperationException.class, () -> retained.faces().add(retained.faces().getFirst()));
    }

    private static CloudDensity.Mesh equivalent(float[] field, int nx, int ny, int nz, Vec3d origin,
                                                double size, int cap) {
        var expected = FrozenCloudCornerReference.shapedMesh(field, nx, ny, nz, origin, size, cap);
        var actual = CloudDensity.shapedMesh(field, nx, ny, nz, origin, size, cap);
        assertFalse(expected.faces().isEmpty(), "Fixture must exercise shaped corner data");
        // Record/list equality compares every ordered vertex, direction, coverage, lighting
        // component, occupied count and discarded count without any numeric tolerance.
        assertEquals(expected, actual);
        assertEquals(identityPattern(expected), identityPattern(actual), "Every repeated corner must retain its reference-sharing pattern");
        assertTrue(identityPattern(actual).stream().distinct().count() < actual.faces().size() * 4L,
                "Fixture must exercise cache hits and shared point objects");
        return actual;
    }

    private static List<Vec3d> points(CloudDensity.Mesh mesh) {
        List<Vec3d> points = new ArrayList<>(mesh.faces().size() * 4);
        for (var face : mesh.faces()) {
            points.add(face.a()); points.add(face.b()); points.add(face.c()); points.add(face.d());
        }
        return points;
    }

    private static List<Integer> identityPattern(CloudDensity.Mesh mesh) {
        var identities = new IdentityHashMap<Vec3d, Integer>();
        List<Integer> pattern = new ArrayList<>(mesh.faces().size() * 4);
        for (Vec3d point : points(mesh)) {
            Integer identity = identities.get(point);
            if (identity == null) { identity = identities.size(); identities.put(point, identity); }
            pattern.add(identity);
        }
        return pattern;
    }

    private static float[] checkerboard(int nx, int ny, int nz) {
        float[] field = new float[nx * ny * nz];
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++)
            if ((x + y + z) % 2 == 0) field[CloudDensity.index(x, y, z, nx, nz)] = .6f + .01f * y;
        return field;
    }

    private static float[] natural(int nx, int ny, int nz, Vec3d origin, double size) {
        float[] field = new float[nx * ny * nz];
        Vec3d[] offsets = {new Vec3d(.75, 0, -1.25), new Vec3d(-2.5, 0, 3.25), new Vec3d(1.5, 0, .625)};
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++)
            field[CloudDensity.index(x, y, z, nx, nz)] = (float) CloudDensity.sample(
                    origin.add((x + .5) * size, (y + .5) * size, (z + .5) * size), offsets, 3, .4);
        return field;
    }
}
