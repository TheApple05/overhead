package dev.overhead.cloud;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CloudUnitFacesTest {
    @Test void oneCellHasExplicitGoldenFaceOrderAndWinding() throws ReflectiveOperationException {
        Vec3d p000 = Vec3d.ZERO, p100 = new Vec3d(1, 0, 0), p010 = new Vec3d(0, 1, 0), p110 = new Vec3d(1, 1, 0);
        Vec3d p001 = new Vec3d(0, 0, 1), p101 = new Vec3d(1, 0, 1), p011 = new Vec3d(0, 1, 1), p111 = new Vec3d(1, 1, 1);
        var golden = List.of(new CloudDensity.Face(p000, p001, p011, p010, 0, .25),
                new CloudDensity.Face(p100, p110, p111, p101, 1, .25),
                new CloudDensity.Face(p000, p100, p101, p001, 2, .25),
                new CloudDensity.Face(p010, p011, p111, p110, 3, .25),
                new CloudDensity.Face(p000, p010, p110, p100, 4, .25),
                new CloudDensity.Face(p001, p101, p111, p011, 5, .25));
        assertEquals(golden, raw(new byte[]{1}, 1, 1, 1, Vec3d.ZERO, 1, 6, false));
    }

    @Test void rawFacesKeepFrozenAxisOrderWindingCoverageAndEveryCoordinateBit() throws ReflectiveOperationException {
        int nx = 5, ny = 3, nz = 4;
        byte[] cells = new byte[nx * ny * nz];
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++)
            cells[CloudDensity.index(x, y, z, nx, nz)] = (byte) ((x + y * 3 + z * 2) % 4);
        for (Vec3d origin : List.of(new Vec3d(-0.0, -0.0, -0.0), new Vec3d(-17.375, -219.125, -3.625),
                new Vec3d(29_999_897.125, 192.5, -29_999_901.375),
                new Vec3d(-29_999_897.375, 274.125, 29_999_901.625), new Vec3d(1e16, -1e16, .125))) {
            for (double size : new double[]{.125, 7.25, 12}) {
                var expected = raw(cells, nx, ny, nz, origin, size, Integer.MAX_VALUE, true);
                var actual = raw(cells, nx, ny, nz, origin, size, Integer.MAX_VALUE, false);
                assertEquals(expected, actual);
                for (int i = 0; i < expected.size(); i++) sameCornerBits(expected.get(i), actual.get(i));
                assertEquals(sharing(expected), sharing(actual));
            }
        }
        assertTrue(raw(new byte[cells.length], nx, ny, nz, Vec3d.ZERO, 8, 0, false).isEmpty());
    }

    @Test void budgetBoundaryReturnsExactlyTheSameOneExtraFaceBeforeCoarsening() throws ReflectiveOperationException {
        int nx = 19, ny = 11, nz = 17;
        byte[] cells = new byte[nx * ny * nz];
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++)
            if ((x + y + z) % 2 == 0) cells[CloudDensity.index(x, y, z, nx, nz)] = 1;
        var complete = raw(cells, nx, ny, nz, Vec3d.ZERO, 8, Integer.MAX_VALUE, true);
        assertTrue(complete.size() > 4096);
        for (int cap : new int[]{0, 1, 5, 6, 24, 64, 2048, 3072, 4096, Integer.MAX_VALUE}) {
            var expected = raw(cells, nx, ny, nz, Vec3d.ZERO, 8, cap, true);
            var actual = raw(cells, nx, ny, nz, Vec3d.ZERO, 8, cap, false);
            assertEquals(expected, actual);
            assertEquals(Math.min((long) complete.size(), (long) cap + 1), actual.size());
        }
        byte[] cube = {1};
        assertEquals(6, raw(cube, 1, 1, 1, Vec3d.ZERO, 8, 6, false).size());
        assertEquals(6, raw(cube, 1, 1, 1, Vec3d.ZERO, 8, 5, false).size());
    }

    @Test void naturalDenseAndDiagonalFieldsKeepCompleteFrozenMeshesColorsAndCornerSharing() {
        int nx = 24, ny = 12, nz = 24;
        Vec3d naturalOrigin = new Vec3d(-64, 192, -64);
        float[] natural = new float[nx * ny * nz];
        Vec3d[] offsets = {new Vec3d(.75, 0, -1.25), new Vec3d(-2.5, 0, 3.25), new Vec3d(1.5, 0, .625)};
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++)
            natural[CloudDensity.index(x, y, z, nx, nz)] = (float) CloudDensity.sample(
                    naturalOrigin.add((x + .5) * 8, (y + .5) * 8, (z + .5) * 8), offsets, 3, .7);
        assertFalse(equivalent(natural, nx, ny, nz, naturalOrigin, 8, 4096).faces().isEmpty());
        float[] dense = new float[9 * 5 * 7]; Arrays.fill(dense, 1);
        float[] diagonal = new float[9 * 5 * 7];
        for (int y = 0; y < 5; y++) for (int z = 0; z < 7; z++) for (int x = 0; x < 9; x++)
            if ((x + y + z) % 2 == 0) diagonal[CloudDensity.index(x, y, z, 9, 7)] = .6f + .01f * y;
        diagonal[0] = Float.NaN; diagonal[1] = Float.POSITIVE_INFINITY; diagonal[2] = Float.NEGATIVE_INFINITY;
        for (Vec3d origin : List.of(new Vec3d(-512.125, -17.375, -319.625),
                new Vec3d(29_999_897.125, 192.5, -29_999_901.375),
                new Vec3d(-29_999_897.375, 274.125, 29_999_901.625))) {
            for (double size : new double[]{7.25, 12}) {
                equivalent(dense, 9, 5, 7, origin, size, 4096);
                equivalent(diagonal, 9, 5, 7, origin, size, 4096);
            }
        }
    }

    @Test void qualityCapsAndTinyCapsCoarsenTheSameWholeClosedField() {
        int nx = 40, ny = 19, nz = 40;
        float[] field = new float[nx * ny * nz];
        for (int y = 0; y < ny; y += 3) for (int z = 0; z < nz; z += 3) for (int x = 0; x < nx; x += 3)
            field[CloudDensity.index(x, y, z, nx, nz)] = .7f;
        var full = FrozenCloudCornerReference.shapedMesh(field, nx, ny, nz, Vec3d.ZERO, 8, Integer.MAX_VALUE);
        assertTrue(full.faces().size() > 4096);
        for (int cap : new int[]{6, 24, 64, 2048, 3072, 4096}) {
            var actual = equivalent(field, nx, ny, nz, Vec3d.ZERO, 8, cap);
            assertTrue(actual.faces().size() <= cap);
            assertTrue(actual.occupiedCells() < full.occupiedCells(), "Fixture must exercise whole-field coarsening");
        }
    }

    @Test void publicGenericMeshingStillMergesRectanglesAndKeepsCoverageBands() throws ReflectiveOperationException {
        int nx = 7, ny = 4, nz = 9;
        float[] density = new float[nx * ny * nz];
        byte[] cells = new byte[density.length];
        for (int i = 0; i < density.length; i++) {
            density[i] = .5f + (i % 4) * .1f;
            cells[i] = (byte) (1 + Math.min(3, (int) ((density[i] - CloudDensity.THRESHOLD) * 9)));
        }
        Method old = FrozenCloudCornerReference.class.getDeclaredMethod("greedy", byte[].class, int.class, int.class,
                int.class, Vec3d.class, double.class, int.class, int.class);
        old.setAccessible(true);
        var expected = old.invoke(null, cells, nx, ny, nz, new Vec3d(-13.125, 192.25, 7.375), 7.25, 64, Integer.MAX_VALUE);
        var actual = CloudDensity.mesh(density, nx, ny, nz, new Vec3d(-13.125, 192.25, 7.375), 7.25, 64);
        assertEquals(expected, actual.faces());
        assertEquals(6, actual.faces().size());
        assertEquals(density.length, actual.occupiedCells());
        assertEquals(0, actual.discardedCells());
    }

    @Test void frozenRefreshDoesNotAdvancePartialGenerationsOrChangePublicationTimeColors() {
        Vec3d camera = new Vec3d(-46, 80, 38);
        var initial = observation(camera, .25, 0);
        var publication = observation(camera, .75, .7f);
        for (var quality : SceneSettings.Performance.values()) {
            var settings = settings(quality); var clouds = new CloudLayers(); clouds.preview(initial, settings);
            int width = width(quality), voxel = voxel(quality), ticks = ticks(quality);
            Vec3d anchor = camera.add(0, 128, -120);
            double bottom = Math.floor((anchor.y() - 28) / voxel) * voxel;
            int height = (int) Math.ceil((anchor.y() + 72 - bottom) / voxel);
            Vec3d origin = new Vec3d((Math.floor(anchor.x() / voxel) - width / 2) * voxel, bottom,
                    (Math.floor(anchor.z() / voxel) - width / 2) * voxel);
            for (int tick = 1; tick <= ticks; tick++) {
                if (tick == ticks - 1) for (int frozen = 0; frozen < 5; frozen++) {
                    clouds.refreshFrozen(publication, settings, true);
                    assertTrue(clouds.snapshot().isEmpty()); assertEquals(0, clouds.sampledCells());
                }
                clouds.tick(tick == ticks ? publication : initial, settings, true, new Vec3d(.375, 0, -.8125));
                assertEquals(Math.min(3, width - (tick - 1) * 3) * height * width, clouds.sampledCells());
                if (tick < ticks) { assertTrue(clouds.snapshot().isEmpty()); assertFalse(clouds.replacingVanilla()); }
            }
            float[] field = new float[width * height * width];
            for (int y = 0; y < height; y++) for (int z = 0; z < width; z++) for (int x = 0; x < width; x++)
                field[CloudDensity.index(x, y, z, width, width)] = (float) CloudDensity.preview(
                        origin.add((x + .5) * voxel, (y + .5) * voxel, (z + .5) * voxel), anchor);
            var frozen = FrozenCloudCornerReference.shapedMesh(field, width, height, width, origin, voxel, cap(quality));
            assertEquals(lit(frozen, publication), clouds.snapshot());
            assertFalse(clouds.snapshot().isEmpty());
            var retained = clouds.snapshot();
            for (int i = 0; i < 5; i++) {
                clouds.refreshFrozen(initial, settings, true);
                assertSame(retained, clouds.snapshot()); assertEquals(0, clouds.sampledCells());
            }
            clouds.clear(); assertFalse(clouds.replacingVanilla());
            assertEquals(lit(frozen, publication), retained);
        }
    }

    @Test void naturalPublicationMatchesTheFrozenMeshWithInitialShapeAndFinalLightingInputs() {
        Vec3d camera = new Vec3d(29_999_990, 80, -29_999_990), wind = new Vec3d(.375, 0, -.8125);
        var initial = observation(camera, .25, .7f); var publication = observation(camera, .75, .2f);
        for (var quality : SceneSettings.Performance.values()) {
            var clouds = new CloudLayers(); var settings = settings(quality);
            int width = width(quality), voxel = voxel(quality), layers = quality == SceneSettings.Performance.LOW ? 2 : 3;
            double bottom = Math.floor(200.0 / voxel) * voxel;
            int height = (int) Math.ceil(((layers == 2 ? 312 : 348) - bottom) / voxel);
            Vec3d origin = new Vec3d((Math.floor(camera.x() / voxel) - width / 2) * voxel, bottom,
                    (Math.floor(camera.z() / voxel) - width / 2) * voxel);
            Vec3d[] offsets = new Vec3d[3];
            for (int i = 0; i < offsets.length; i++) offsets[i] = Vec3d.ZERO.add(
                    CloudDensity.velocity(CloudDensity.layers().get(i), wind).multiply(.05));
            float[] field = new float[width * height * width];
            for (int y = 0; y < height; y++) for (int z = 0; z < width; z++) for (int x = 0; x < width; x++) {
                double density = CloudDensity.sample(origin.add((x + .5) * voxel, (y + .5) * voxel, (z + .5) * voxel),
                        offsets, layers, initial.rain());
                double edge = Math.min(Math.min(x + .5, width - x - .5), Math.min(z + .5, width - z - .5));
                double t = Math.clamp(edge / 3, 0, 1);
                density *= t * t * (3 - 2 * t);
                field[CloudDensity.index(x, y, z, width, width)] = (float) density;
            }
            for (int tick = 1; tick <= ticks(quality); tick++) {
                clouds.tick(tick == 1 ? initial : publication, settings, true, wind);
                if (tick < ticks(quality)) assertTrue(clouds.snapshot().isEmpty());
            }
            var expected = FrozenCloudCornerReference.shapedMesh(field, width, height, width, origin, voxel, cap(quality));
            assertFalse(expected.faces().isEmpty());
            assertEquals(lit(expected, publication), clouds.snapshot());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<CloudDensity.Face> raw(byte[] cells, int nx, int ny, int nz, Vec3d origin, double size,
                                                int cap, boolean reference) throws ReflectiveOperationException {
        Method method = reference ? FrozenCloudCornerReference.class.getDeclaredMethod("greedy", byte[].class,
                int.class, int.class, int.class, Vec3d.class, double.class, int.class, int.class)
                : CloudDensity.class.getDeclaredMethod("unitFaces", byte[].class, int.class, int.class, int.class,
                Vec3d.class, double.class, int.class);
        method.setAccessible(true);
        return (List<CloudDensity.Face>) (reference ? method.invoke(null, cells, nx, ny, nz, origin, size, cap, 1)
                : method.invoke(null, cells, nx, ny, nz, origin, size, cap));
    }
    private static CloudDensity.Mesh equivalent(float[] field, int nx, int ny, int nz, Vec3d origin, double size, int cap) {
        var expected = FrozenCloudCornerReference.shapedMesh(field, nx, ny, nz, origin, size, cap);
        var actual = CloudDensity.shapedMesh(field, nx, ny, nz, origin, size, cap);
        assertEquals(expected, actual);
        assertEquals(sharing(expected.faces()), sharing(actual.faces()));
        for (int i = 0; i < expected.faces().size(); i++) sameCornerBits(expected.faces().get(i), actual.faces().get(i));
        for (double day : new double[]{0, .25, .5, .75}) for (float rain : new float[]{0, .7f})
            assertEquals(lit(expected, observation(origin, day, rain)), lit(actual, observation(origin, day, rain)));
        return actual;
    }
    private static List<AmbientQuad> lit(CloudDensity.Mesh mesh, Observation observation) {
        var quads = new ArrayList<AmbientQuad>(mesh.faces().size());
        for (var face : mesh.faces()) {
            Vec3d center = face.a().add(face.b()).add(face.c()).add(face.d()).multiply(.25);
            int color = CloudDensity.color(face.direction(), face.coverage(), observation.dayFraction(), observation.rain(), center);
            var light = face.lighting();
            quads.add(new AmbientQuad(face.a(), face.b(), face.c(), face.d(), color, true)
                    .withMaterial(AmbientQuad.Material.CLOUD).withVertexColors(
                            CloudDensity.shadeByThickness(color, light.a()), CloudDensity.shadeByThickness(color, light.b()),
                            CloudDensity.shadeByThickness(color, light.c()), CloudDensity.shadeByThickness(color, light.d())));
        }
        return quads;
    }
    private static List<Integer> sharing(List<CloudDensity.Face> faces) {
        var identities = new IdentityHashMap<Vec3d, Integer>(); var pattern = new ArrayList<Integer>(faces.size() * 4);
        for (var face : faces) for (var point : List.of(face.a(), face.b(), face.c(), face.d())) {
            Integer index = identities.get(point);
            if (index == null) { index = identities.size(); identities.put(point, index); }
            pattern.add(index);
        }
        return pattern;
    }
    private static void sameCornerBits(CloudDensity.Face expected, CloudDensity.Face actual) {
        List<Vec3d> a = List.of(expected.a(), expected.b(), expected.c(), expected.d());
        List<Vec3d> b = List.of(actual.a(), actual.b(), actual.c(), actual.d());
        for (int i = 0; i < 4; i++) {
            assertEquals(Double.doubleToRawLongBits(a.get(i).x()), Double.doubleToRawLongBits(b.get(i).x()));
            assertEquals(Double.doubleToRawLongBits(a.get(i).y()), Double.doubleToRawLongBits(b.get(i).y()));
            assertEquals(Double.doubleToRawLongBits(a.get(i).z()), Double.doubleToRawLongBits(b.get(i).z()));
        }
    }
    private static Observation observation(Vec3d camera, double day, float rain) {
        return new Observation(camera, BiomeKind.PLAINS, day, rain, 0, true, true, 64, 256);
    }
    private static SceneSettings settings(SceneSettings.Performance quality) {
        return new SceneSettings(true, true, true, true, 1, 1, 1, 1, .12, quality);
    }
    private static int ticks(SceneSettings.Performance quality) { return switch (quality) { case LOW -> 11; case BALANCED -> 12; case HIGH -> 14; }; }
    private static int width(SceneSettings.Performance quality) { return switch (quality) { case LOW -> 32; case BALANCED -> 36; case HIGH -> 40; }; }
    private static int voxel(SceneSettings.Performance quality) { return switch (quality) { case LOW -> 16; case BALANCED -> 12; case HIGH -> 8; }; }
    private static int cap(SceneSettings.Performance quality) { return switch (quality) { case LOW -> 2048; case BALANCED -> 3072; case HIGH -> 4096; }; }
}
