package dev.overhead.cloud;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CloudIntegralMeshTest {
    @Test void integralGridsKeepFrozenOrderedCornersLightingAndSharingAcrossAllWindingsAndCaps() {
        for (Vec3d origin : List.of(Vec3d.ZERO, new Vec3d(1, 193, -17),
                new Vec3d(32_999_800, 224, -32_999_900), new Vec3d(-33_000_000, 192, 33_000_000 - 9 * 12))) {
            for (double size : new double[]{8, 12, 16}) {
                float[] field = patterned(11, 7, 9);
                for (int cap : new int[]{6, 64, 511, 512, 2048, 4096})
                    sameFrozen(field, 11, 7, 9, origin, size, cap);
            }
        }
    }

    @Test void exactWholeSurfaceCapBoundaryAndRecursiveCoarseningRetainTheFrozenDecision() {
        int nx = 19, ny = 11, nz = 17;
        float[] solid = new float[nx * ny * nz]; Arrays.fill(solid, 1);
        int fullFaces = 2 * (nx * ny + ny * nz + nx * nz);
        for (int cap : new int[]{fullFaces - 1, fullFaces, fullFaces + 1}) {
            var mesh = sameFrozen(solid, nx, ny, nz, new Vec3d(1, 193, -17), 12, cap);
            assertEquals(cap < fullFaces, mesh.occupiedCells() < solid.length);
        }
        for (int cap : new int[]{6, 24, 64})
            sameFrozen(patterned(19, 11, 17), 19, 11, 17, new Vec3d(-216, 192, 144), 12, cap);
    }

    @Test void guardedBoundariesAndGenericFallbackKeepFrozenFloatingPointBehavior() {
        float[] field = patterned(11, 7, 9);
        for (Vec3d origin : List.of(new Vec3d(33_000_000 - 11 * 8, 192, 33_000_000 - 9 * 8),
                new Vec3d(33_000_001 - 11 * 8, 192, 0), new Vec3d(-33_000_001, 192, 0),
                new Vec3d(-.125, 192.5, .375), new Vec3d(29_999_897.125, 274.125, -29_999_901.375),
                new Vec3d(-0.0, 0, -0.0), new Vec3d(1e100, 224, -1e100))) {
            for (double size : new double[]{.5, 1.5, 7.25, 8, 12})
                sameFrozen(field, 11, 7, 9, origin, size, 64);
        }
        sameFrozen(patterned(65, 3, 3), 65, 3, 3, new Vec3d(0, 192, 0), 8, 4096);
        sameFrozen(new float[]{1}, 1, 1, 1, new Vec3d(-33_000_000, -33_000_000, -33_000_000), 66_000_000, 6);
    }

    @Test void integralEligibilityBoundsTemporaryMemoryAndRejectsInexactCoordinates() throws Exception {
        Method guard = CloudDensity.class.getDeclaredMethod("integralGrid", int.class, int.class, int.class, Vec3d.class, double.class);
        guard.setAccessible(true);
        assertTrue((boolean) guard.invoke(null, 40, 19, 40, new Vec3d(1, 200, -17), 8.0));
        assertTrue((boolean) guard.invoke(null, 1, 1, 1, new Vec3d(-33_000_000, -33_000_000, -33_000_000), 66_000_000.0));
        for (Object[] inputs : List.of(
                new Object[]{65, 3, 3, Vec3d.ZERO, 8.0},
                new Object[]{Integer.MAX_VALUE, Integer.MAX_VALUE, 1, Vec3d.ZERO, 8.0},
                new Object[]{0, 1, 1, Vec3d.ZERO, 8.0},
                new Object[]{11, 7, 9, new Vec3d(-0.0, 192, 0), 8.0},
                new Object[]{11, 7, 9, new Vec3d(.125, 192, 0), 8.0},
                new Object[]{11, 7, 9, new Vec3d(33_000_001 - 88, 192, 0), 8.0},
                new Object[]{11, 7, 9, new Vec3d(-33_000_001, 192, 0), 8.0},
                new Object[]{1, 1, 1, Vec3d.ZERO, 66_000_001.0},
                new Object[]{11, 7, 9, Vec3d.ZERO, .5},
                new Object[]{11, 7, 9, Vec3d.ZERO, -8.0},
                new Object[]{11, 7, 9, Vec3d.ZERO, Double.NaN}))
            assertFalse((boolean) guard.invoke(null, inputs), "Unsafe or nonintegral lattice must retain the generic path");
    }

    @Test void laterIntegralGenerationsAndInputReuseCannotMutateAnyPublishedPointOrList() {
        float[] field = patterned(13, 9, 11);
        Vec3d origin = new Vec3d(-48, 192, 24);
        var retained = sameFrozen(field, 13, 9, 11, origin, 12, 512);
        List<Vec3d> retainedPoints = points(retained);
        var expected = FrozenCloudCornerReference.shapedMesh(field, 13, 9, 11, origin, 12, 512);
        assertFalse(retained.faces().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> retained.faces().add(retained.faces().getFirst()));
        var repeated = CloudDensity.shapedMesh(field, 13, 9, 11, origin, 12, 512);
        assertNotSame(retained.faces().getFirst().a(), repeated.faces().getFirst().a());
        for (int generation = 0; generation < 6; generation++) {
            Arrays.fill(field, generation % 2 == 0 ? 0 : 1);
            CloudDensity.shapedMesh(field, 13, 9, 11, origin.add(generation * 12, 0, 0), 12, 64);
            assertSameMesh(expected, retained);
            List<Vec3d> current = points(retained);
            for (int point = 0; point < current.size(); point++) assertSame(retainedPoints.get(point), current.get(point));
        }
    }

    @Test void sparseMaximumGridKeepsPrimitiveTemporaryStorageProportionalToItsSixFaces() throws Exception {
        int n = 64;
        byte[] cells = new byte[n * n * n]; cells[CloudDensity.index(32, 32, 32, n, n)] = 1;
        Object descriptors = descriptors(cells, n, Integer.MAX_VALUE, 1);
        assertEquals(6, field(descriptors, "count"));
        assertEquals(6, ((int[]) field(descriptors, "faces")).length);
        Object cache = cornerCache(65 * 65 * 65, 6);
        assertNull(field(cache, "dense"), "One occupied cell must not allocate the entire grid's corner array");
        Object sparse = field(cache, "sparse"); assertNotNull(sparse);
        Field keys = sparse.getClass().getDeclaredField("key"); keys.setAccessible(true);
        assertTrue(((int[]) keys.get(sparse)).length <= 64, "Primitive sparse cache must reserve for at most24 corners, not the entire grid");
        float[] density = new float[cells.length]; density[CloudDensity.index(32, 32, 32, n, n)] = 1;
        sameFrozen(density, n, n, n, Vec3d.ZERO, 8, Integer.MAX_VALUE);
    }

    @Test void solidMaximumGridGrowsDescriptorsForItsExteriorRatherThanTheFullVolumeBudget() throws Exception {
        int n = 64;
        byte[] cells = new byte[n * n * n]; Arrays.fill(cells, (byte) 1);
        Object descriptors = descriptors(cells, n, Integer.MAX_VALUE, cells.length);
        int count = (int) field(descriptors, "count"), capacity = ((int[]) field(descriptors, "faces")).length;
        assertEquals(6 * n * n, count);
        assertTrue(capacity >= count && capacity < 2L * count);
        assertTrue(capacity < 6L * cells.length / 16, "A large face budget must not eagerly reserve six entries per solid cell");
        Object cache = cornerCache(65 * 65 * 65, count);
        assertEquals(65 * 65 * 65, ((Object[]) field(cache, "dense")).length);
        assertNull(field(cache, "sparse"));
        float[] density = new float[cells.length]; Arrays.fill(density, 1);
        sameFrozen(density, n, n, n, Vec3d.ZERO, 8, Integer.MAX_VALUE);
    }

    @Test void descriptorGrowthNeverExceedsItsFixedLimitOrOverflowsCapPlusOne() throws Exception {
        Method growth = CloudDensity.class.getDeclaredMethod("descriptorCapacity", int.class, int.class);
        growth.setAccessible(true);
        assertEquals(2048, growth.invoke(null, 1024, 3073));
        assertEquals(3073, growth.invoke(null, 2048, 3073));
        assertEquals(Integer.MAX_VALUE, growth.invoke(null, 1_073_741_824, Integer.MAX_VALUE));
        byte[] cells = new byte[5 * 5 * 5]; Arrays.fill(cells, (byte) 1);
        Method unit = CloudDensity.class.getDeclaredMethod("unitDescriptors", byte[].class, int.class, int.class, int.class, int.class, int.class);
        unit.setAccessible(true);
        for (int cap : new int[]{6, 24, 64}) {
            Object descriptors = unit.invoke(null, cells, 5, 5, 5, cap, cells.length);
            assertEquals(cap + 1, field(descriptors, "count"));
            assertTrue(((int[]) field(descriptors, "faces")).length <= (long) cap + 1);
        }
    }

    @Test void scalarIntegralCornersMatchTheGenericReferenceForEmptyAndOccupiedNeighbors() throws Exception {
        Class<?> cacheType = Class.forName("dev.overhead.cloud.CloudDensity$CornerCache");
        Method scalar = CloudDensity.class.getDeclaredMethod("integralCorner", int.class, float[].class, byte[].class,
                int.class, int.class, int.class, Vec3d.class, double.class, cacheType);
        Method generic = CloudDensity.class.getDeclaredMethod("cornerData", Vec3d.class, float[].class, byte[].class,
                int.class, int.class, int.class, Vec3d.class, double.class, Map.class);
        scalar.setAccessible(true); generic.setAccessible(true);
        int n = 3;
        for (Vec3d origin : List.of(new Vec3d(-12, -12, -12), new Vec3d(29_999_500, 192, -29_999_900)))
            for (int occupancy = 0; occupancy < 3; occupancy++) for (int faces : new int[]{1, 6}) {
                byte[] cells = new byte[n * n * n];
                if (occupancy == 1) Arrays.fill(cells, (byte) 1);
                if (occupancy == 2) cells[0] = 1;
                float[] depth = new float[cells.length];
                for (int cell = 0; cell < depth.length; cell++) depth[cell] = cell * .25f;
                Object cache = cornerCache(64, faces);
                Map<Vec3d, Object> referenceCache = new HashMap<>();
                for (int coordinate : new int[]{0, 1, n}) {
                    int key = (coordinate * (n + 1) + coordinate) * (n + 1) + coordinate;
                    Vec3d point = origin.add(coordinate * 12.0, coordinate * 12.0, coordinate * 12.0);
                    Object expected = generic.invoke(null, point, depth, cells, n, n, n, origin, 12.0, referenceCache);
                    Object actual = scalar.invoke(null, key, depth, cells, n, n, n, origin, 12.0, cache);
                    assertEquals(expected, actual);
                    Vec3d p = (Vec3d) field(expected, "position"), q = (Vec3d) field(actual, "position");
                    assertEquals(Double.doubleToRawLongBits(p.x()), Double.doubleToRawLongBits(q.x()));
                    assertEquals(Double.doubleToRawLongBits(p.y()), Double.doubleToRawLongBits(q.y()));
                    assertEquals(Double.doubleToRawLongBits(p.z()), Double.doubleToRawLongBits(q.z()));
                    assertSame(actual, scalar.invoke(null, key, depth, cells, n, n, n, origin, 12.0, cache),
                            "Repeated corners must retain their generation-local shared position");
                    if (occupancy == 0) {
                        assertEquals(point, q, "The count==0 path must preserve the undeformed scalar coordinates");
                        assertEquals(0.0, field(actual, "depth"));
                    }
                }
            }
    }

    private static Object descriptors(byte[] cells, int n, int budget, int occupied) throws Exception {
        Method method = CloudDensity.class.getDeclaredMethod("unitDescriptors", byte[].class, int.class, int.class, int.class, int.class, int.class);
        method.setAccessible(true);
        return method.invoke(null, cells, n, n, n, budget, occupied);
    }

    private static Object cornerCache(int corners, int faces) throws Exception {
        Class<?> type = Class.forName("dev.overhead.cloud.CloudDensity$CornerCache");
        var constructor = type.getDeclaredConstructor(int.class, int.class); constructor.setAccessible(true);
        return constructor.newInstance(corners, faces);
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }

    private static float[] patterned(int nx, int ny, int nz) {
        float[] density = new float[nx * ny * nz];
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            int key = CloudDensity.index(x, y, z, nx, nz);
            density[key] = (x * 17 + y * 11 + z * 7) % 13 < 5 ? .6f + .01f * y : 0;
            if (key % 127 == 0) density[key] = Float.NaN;
            if (key % 131 == 0) density[key] = Float.POSITIVE_INFINITY;
            if (key % 137 == 0) density[key] = -.0f;
        }
        return density;
    }

    private static CloudDensity.Mesh sameFrozen(float[] field, int nx, int ny, int nz, Vec3d origin, double size, int cap) {
        var expected = FrozenCloudCornerReference.shapedMesh(field, nx, ny, nz, origin, size, cap);
        var actual = CloudDensity.shapedMesh(field, nx, ny, nz, origin, size, cap);
        assertSameMesh(expected, actual);
        return actual;
    }

    private static void assertSameMesh(CloudDensity.Mesh expected, CloudDensity.Mesh actual) {
        assertEquals(expected, actual);
        assertEquals(sharing(expected), sharing(actual));
        for (int face = 0; face < expected.faces().size(); face++) {
            var a = expected.faces().get(face); var b = actual.faces().get(face);
            for (int corner = 0; corner < 4; corner++) {
                Vec3d p = switch (corner) { case 0 -> a.a(); case 1 -> a.b(); case 2 -> a.c(); default -> a.d(); };
                Vec3d q = switch (corner) { case 0 -> b.a(); case 1 -> b.b(); case 2 -> b.c(); default -> b.d(); };
                assertEquals(Double.doubleToRawLongBits(p.x()), Double.doubleToRawLongBits(q.x()));
                assertEquals(Double.doubleToRawLongBits(p.y()), Double.doubleToRawLongBits(q.y()));
                assertEquals(Double.doubleToRawLongBits(p.z()), Double.doubleToRawLongBits(q.z()));
            }
        }
    }

    private static List<Vec3d> points(CloudDensity.Mesh mesh) {
        var result = new ArrayList<Vec3d>(mesh.faces().size() * 4);
        for (var face : mesh.faces()) { result.add(face.a()); result.add(face.b()); result.add(face.c()); result.add(face.d()); }
        return result;
    }

    private static List<Integer> sharing(CloudDensity.Mesh mesh) {
        var identities = new IdentityHashMap<Vec3d, Integer>(); var result = new ArrayList<Integer>();
        for (var point : points(mesh)) {
            Integer identity = identities.get(point);
            if (identity == null) { identity = identities.size(); identities.put(point, identity); }
            result.add(identity);
        }
        return result;
    }
}
