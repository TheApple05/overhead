package dev.overhead.cloud;

import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudLayersTest {
    private static final Observation OBSERVATION = new Observation(new Vec3d(0, 80, 0), BiomeKind.PLAINS,
            .25, 0, 0, true, true, 64, 256);
    private static final SceneSettings HIGH = settings(SceneSettings.Performance.HIGH);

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
