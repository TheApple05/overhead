package dev.overhead.cloud;

import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import dev.overhead.render.AmbientQuad;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudLayersTest {
    private static final Observation OBSERVATION = new Observation(new Vec3d(0, 80, 0), BiomeKind.PLAINS,
            .25, 0, 0, true, true, 64, 256);
    private static final SceneSettings HIGH = settings(SceneSettings.Performance.HIGH);

    @Test void finalFaceConstructionMatchesTheOriginalForEveryShapedFaceAndCornerColor() {
        int n = 18, h = 14;
        for (Vec3d origin : new Vec3d[]{new Vec3d(-72, 160, -72), new Vec3d(29_999_700, 160, -29_999_800)}) {
            float[] density = new float[n * h * n];
            Vec3d anchor = origin.add(72, 44, 72);
            for (int y = 0; y < h; y++) for (int z = 0; z < n; z++) for (int x = 0; x < n; x++)
                density[CloudDensity.index(x, y, z, n, n)] = (float) CloudDensity.preview(
                        origin.add((x + .5) * 8, (y + .5) * 8, (z + .5) * 8), anchor);
            var mesh = CloudDensity.shapedMesh(density, n, h, n, origin, 8, 3072);
            assertTrue(mesh.faces().size() > 100, "The reference needs a complete shaped cloud exterior");
            for (double day : new double[]{0, .25, .5, .75}) for (double rain : new double[]{0, .7}) {
                var context = CloudDensity.colorContext(day, rain);
                for (var face : mesh.faces()) {
                    Vec3d oldCenter = face.a().add(face.b()).add(face.c()).add(face.d()).multiply(.25);
                    assertSameBits(oldCenter, CloudLayers.faceCenter(face));
                    int color = CloudDensity.color(face.direction(), face.coverage(), day, rain, oldCenter);
                    var light = face.lighting();
                    AmbientQuad expected = new AmbientQuad(face.a(), face.b(), face.c(), face.d(), color, true)
                            .withMaterial(AmbientQuad.Material.CLOUD)
                            .withVertexColors(CloudDensity.shadeByThickness(color, light.a()),
                                    CloudDensity.shadeByThickness(color, light.b()), CloudDensity.shadeByThickness(color, light.c()),
                                    CloudDensity.shadeByThickness(color, light.d()));
                    AmbientQuad actual = CloudLayers.litFace(face, context);
                    assertEquals(expected, actual, "Position, winding, material, stage and all color bits must stay unchanged");
                    assertSame(face.a(), actual.a()); assertSame(face.b(), actual.b());
                    assertSame(face.c(), actual.c()); assertSame(face.d(), actual.d());
                }
            }
        }
    }

    @Test void centerKeepsOriginalLeftAssociativeRoundingEvenWithUnequalCoordinates() {
        var face = new CloudDensity.Face(new Vec3d(1e16, -1e16, 29_999_999.125),
                new Vec3d(-1e16, 1e16, -29_999_999.125), new Vec3d(1, -1, .125), new Vec3d(1, -1, .375), 0, .25);
        assertSameBits(face.a().add(face.b()).add(face.c()).add(face.d()).multiply(.25), CloudLayers.faceCenter(face));
    }

    @Test void laterPublicationAndClearCannotChangeRetainedCloudSnapshots() {
        CloudLayers clouds = populated();
        var retained = clouds.snapshot();
        var expected = new java.util.ArrayList<>(retained);
        var night = new Observation(OBSERVATION.camera(), BiomeKind.PLAINS, .75, .7f, 0, true, true, 64, 256);
        for (int i = 0; i < 14; i++) clouds.tick(night, HIGH, true, new Vec3d(-.4, 0, .8));
        assertNotSame(retained, clouds.snapshot());
        assertNotEquals(expected, clouds.snapshot(), "The next generation must exercise a different lighting publication");
        assertEquals(expected, retained);
        clouds.clear();
        assertEquals(expected, retained);
        assertThrows(UnsupportedOperationException.class, retained::clear);
    }

    @Test void publicationStillWaitsForTheSameCompleteDensityGenerationAtEveryQuality() {
        for (var quality : SceneSettings.Performance.values()) {
            var requested = settings(quality);
            CloudLayers clouds = new CloudLayers(); clouds.preview(OBSERVATION, requested);
            int ticks = switch (quality) { case LOW -> 11; case BALANCED -> 12; case HIGH -> 14; };
            for (int tick = 1; tick < ticks; tick++) {
                clouds.tick(OBSERVATION, requested, true, Vec3d.ZERO);
                assertTrue(clouds.snapshot().isEmpty(), "Partial density generations must not be published");
            }
            clouds.tick(OBSERVATION, requested, true, Vec3d.ZERO);
            assertFalse(clouds.snapshot().isEmpty());
            assertTrue(clouds.replacingVanilla());
            assertTrue(clouds.quadCount() <= switch (quality) { case LOW -> 2048; case BALANCED -> 3072; case HIGH -> 4096; });
        }
    }

    private static void assertSameBits(Vec3d expected, Vec3d actual) {
        assertEquals(Double.doubleToRawLongBits(expected.x()), Double.doubleToRawLongBits(actual.x()));
        assertEquals(Double.doubleToRawLongBits(expected.y()), Double.doubleToRawLongBits(actual.y()));
        assertEquals(Double.doubleToRawLongBits(expected.z()), Double.doubleToRawLongBits(actual.z()));
    }

    @Test void frozenRefreshPreservesCompleteMeshAndDoesNoNoiseWork() {
        CloudLayers clouds = populated();
        var original = clouds.snapshot();
        int cells = clouds.activeCells();
        for (int i = 0; i < 100; i++) {
            clouds.refreshFrozen(OBSERVATION, HIGH, true);
            assertEquals(original, clouds.snapshot());
            assertEquals(cells, clouds.activeCells());
            assertEquals(0, clouds.sampledCells());
        }
    }

    @Test void frozenDisableAndMissingObservationClearReplacementGeometry() {
        CloudLayers clouds = populated();
        clouds.refreshFrozen(OBSERVATION, HIGH, false);
        assertEmpty(clouds);
        clouds = populated();
        clouds.refreshFrozen(null, HIGH, true);
        assertEmpty(clouds);
    }

    @Test void frozenDimensionTeleportAndQualityChangesCannotRetainStaleMesh() {
        CloudLayers clouds = populated();
        clouds.refreshFrozen(new Observation(OBSERVATION.camera(), BiomeKind.OTHER, .25, 0, 0,
                false, true, 64, 256), HIGH, true);
        assertEmpty(clouds);
        clouds = populated();
        clouds.refreshFrozen(new Observation(new Vec3d(1024, 80, 0), BiomeKind.PLAINS, .25, 0, 0,
                true, true, 64, 256), HIGH, true);
        assertEmpty(clouds);
        clouds = populated();
        clouds.refreshFrozen(OBSERVATION, settings(SceneSettings.Performance.LOW), true);
        assertEmpty(clouds);
    }

    @Test void replacementOwnershipIsStableAfterExtractionAndCloudColorsArePrelit() {
        CloudLayers clouds = populated();
        assertTrue(clouds.replacingVanilla());
        assertTrue(clouds.snapshot().stream().allMatch(q -> q.emissive()),
                "Cloud lighting must be applied once, including at night");
        assertTrue(clouds.snapshot().stream().allMatch(q -> q.material() == dev.overhead.render.AmbientQuad.Material.CLOUD));
        clouds.refreshFrozen(OBSERVATION, HIGH, true);
        assertTrue(clouds.replacingVanilla());
        clouds.clear();
        assertFalse(clouds.replacingVanilla());
    }

    private static CloudLayers populated() {
        CloudLayers clouds = new CloudLayers();
        clouds.preview(OBSERVATION, HIGH);
        for (int i = 0; i < 14; i++) clouds.tick(OBSERVATION, HIGH, true, new Vec3d(.7, 0, .25));
        assertFalse(clouds.snapshot().isEmpty(), "Positive control must contain a complete cloud mesh");
        return clouds;
    }

    private static SceneSettings settings(SceneSettings.Performance performance) {
        return new SceneSettings(false, false, false, false, 1, 0, 0, 0, 0, performance);
    }

    private static void assertEmpty(CloudLayers clouds) {
        assertTrue(clouds.snapshot().isEmpty());
        assertEquals(0, clouds.activeCells());
        assertEquals(0, clouds.discardedCells());
        assertEquals(0, clouds.sampledCells());
        assertEquals(0, clouds.meshBuildNanos());
        assertFalse(clouds.replacingVanilla());
    }
}
