package dev.overhead.cloud;

import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import it.unimi.dsi.fastutil.HashCommon;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CloudSamplingContextTest {
    private static final Vec3d[] OFFSETS = {new Vec3d(.125, 0, -.375), new Vec3d(-2.625, 0, 3.8125), new Vec3d(1.0625, 0, -.8125)};

    @Test void completeGenerationGridsKeepAllDensityBitsMeshFacesAndLighting() {
        record Case(SceneSettings.Performance quality, Vec3d origin, double rain, double day) { }
        for (Case scene : List.of(
                new Case(SceneSettings.Performance.LOW, new Vec3d(-256, 192, -256), 0, .25),
                new Case(SceneSettings.Performance.BALANCED, new Vec3d(-216, 192, -216), .7, .25),
                new Case(SceneSettings.Performance.HIGH, new Vec3d(-160, 200, -160), 1, .75),
                new Case(SceneSettings.Performance.BALANCED, new Vec3d(29_999_500, 192, -29_999_900), .37, .75),
                new Case(SceneSettings.Performance.HIGH, new Vec3d(-29_999_900, 200, 29_999_500), .6, .25))) {
            int width = width(scene.quality), voxel = voxel(scene.quality), layers = layers(scene.quality);
            int height = (int) Math.ceil(((layers == 2 ? 312 : 348) - scene.origin.y()) / voxel);
            float[] original = grid(scene.origin, width, height, voxel, OFFSETS, layers, scene.rain, null);
            var cached = CloudDensity.samplingContext(OFFSETS, layers, scene.rain);
            float[] actual = grid(scene.origin, width, height, voxel, OFFSETS, layers, scene.rain, cached);
            for (int i = 0; i < original.length; i++)
                assertEquals(Float.floatToRawIntBits(original[i]), Float.floatToRawIntBits(actual[i]));
            var expectedMesh = CloudDensity.shapedMesh(original, width, height, width, scene.origin, voxel, cap(scene.quality));
            var actualMesh = CloudDensity.shapedMesh(actual, width, height, width, scene.origin, voxel, cap(scene.quality));
            assertTrue(expectedMesh.occupiedCells() > 0, "The full-grid fixture must contain natural cloud banks");
            assertEquals(expectedMesh, actualMesh, "Every ordered corner, direction, coverage, thickness and count must match");
            var lighting = CloudDensity.colorContext(scene.day, scene.rain);
            for (int i = 0; i < expectedMesh.faces().size(); i++)
                assertEquals(CloudLayers.litFace(expectedMesh.faces().get(i), lighting), CloudLayers.litFace(actualMesh.faces().get(i), lighting));
            for (int i = 0; i < layers; i++) assertTrue(cached.cachedBanks(i) <= CloudDensity.MAX_CACHED_BANKS_PER_LAYER);
            assertEquals(0, cached.fallbackProbes(), "Ordinary complete build grids should fit the bounded cache");
        }
    }

    @Test void integratedPublicationsKeepLegacySamplingThroughWindWeatherAndFrozenTicks() {
        for (var camera : List.of(new Vec3d(0, 80, 0), new Vec3d(29_999_500, 80, -29_999_900)))
        for (var quality : SceneSettings.Performance.values()) {
            CloudLayers clouds = new CloudLayers();
            var settings = new SceneSettings(true, true, true, true, 1, 1, 1, 1, .12, quality);
            int ticks = switch (quality) { case LOW -> 11; case BALANCED -> 12; case HIGH -> 14; };
            int width = width(quality), voxel = voxel(quality), count = layers(quality);
            double bottom = Math.floor(200.0 / voxel) * voxel;
            int height = (int) Math.ceil(((count == 2 ? 312 : 348) - bottom) / voxel);
            Vec3d[] offsets = {Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO};
            for (int generation = 0; generation < 2; generation++) {
                var retained = clouds.snapshot();
                Vec3d origin = null;
                Vec3d[] sampledOffsets = null;
                float sampledRain = 0;
                Observation observation = null;
                for (int planeTick = 1; planeTick <= ticks; planeTick++) {
                    int tick = generation * ticks + planeTick;
                    observation = new Observation(camera.add(tick * 1.125, 0, tick * -.875), BiomeKind.PLAINS,
                            tick * .03125, (tick * 7 % 11) / 10f, 0, true, true, 64, 256);
                    if (planeTick == 5) {
                        clouds.refreshFrozen(observation, settings, true);
                        assertSame(retained, clouds.snapshot(), "Frozen refresh must not advance or publish a generation");
                        assertEquals(0, clouds.sampledCells());
                    }
                    Vec3d wind = new Vec3d(tick * .03125, 0, tick * -.0625);
                    for (int i = 0; i < offsets.length; i++) offsets[i] = offsets[i].add(
                            CloudDensity.velocity(CloudDensity.layers().get(i), wind).multiply(.05));
                    if (planeTick == 1) {
                        origin = new Vec3d((Math.floor(observation.camera().x() / voxel) - width / 2) * voxel,
                                bottom, (Math.floor(observation.camera().z() / voxel) - width / 2) * voxel);
                        sampledOffsets = offsets.clone();
                        sampledRain = observation.rain();
                    }
                    clouds.tick(observation, settings, true, wind);
                    assertEquals(Math.min(3, width - (planeTick - 1) * 3) * height * width, clouds.sampledCells());
                    if (planeTick < ticks) assertSame(retained, clouds.snapshot(), "Partial density must retain the prior publication");
                }
                // This remains the uncached, Vec3d-based pre-scalar density oracle. Generation
                // inputs are frozen at its first tick; lighting uses the publication observation.
                float[] reference = grid(origin, width, height, voxel, sampledOffsets, count, sampledRain, null);
                var mesh = CloudDensity.shapedMesh(reference, width, height, width, origin, voxel, cap(quality));
                var colors = CloudDensity.colorContext(observation.dayFraction(), observation.rain());
                var expected = new ArrayList<>();
                for (var face : mesh.faces()) expected.add(CloudLayers.litFace(face, colors));
                assertFalse(expected.isEmpty(), "Replay must contain a complete natural cloud exterior");
                assertEquals(expected, clouds.snapshot(), "Every ordered corner, material and lighting value must match");
                assertEquals(mesh.occupiedCells(), clouds.activeCells());
                assertEquals(mesh.discardedCells(), clouds.discardedCells());
                assertTrue(clouds.replacingVanilla());
            }
        }
    }

    @Test void scalarSamplingKeepsLegacyDensityBitsAndVectorCacheHistoryIncludingFallbacks() {
        for (double rain : new double[]{0, .6, Double.NaN, Double.POSITIVE_INFINITY}) {
            var scalar = CloudDensity.samplingContext(OFFSETS, 3, rain);
            var vector = CloudDensity.samplingContext(OFFSETS, 3, rain);
            List<Vec3d> probes = new ArrayList<>();
            for (int cell = 0; cell < 200; cell++) for (var layer : CloudDensity.layers())
                probes.add(new Vec3d((cell + .5) * 128, layer.height(), .5 * 128));
            probes.addAll(List.of(new Vec3d(.5 * 128, 224, .5 * 128),
                    new Vec3d((double) Integer.MAX_VALUE * 128, 224, 0),
                    new Vec3d((double) Integer.MIN_VALUE * 128, 224, 0),
                    new Vec3d(1e100, 224, -1e100), new Vec3d(Double.MAX_VALUE, 224, -Double.MAX_VALUE),
                    new Vec3d(Double.POSITIVE_INFINITY, 224, 0), new Vec3d(Double.NaN, 224, 0),
                    new Vec3d(0, Double.NaN, 0), new Vec3d(0, Double.POSITIVE_INFINITY, 0)));
            for (Vec3d point : probes) {
                double expected = CloudDensity.sample(point, OFFSETS, 3, rain);
                sameBits(expected, scalar.sample(point.x(), point.y(), point.z()));
                sameBits(expected, vector.sample(point));
                for (int layer = 0; layer < 3; layer++) assertEquals(vector.cachedBanks(layer), scalar.cachedBanks(layer));
                assertEquals(vector.fallbackProbes(), scalar.fallbackProbes());
            }
            assertTrue(scalar.fallbackProbes() > 0, "Replay must exercise both full-cache and unrepresentable-position fallbacks");
            for (int layer = 0; layer < 3; layer++) assertEquals(CloudDensity.MAX_CACHED_BANKS_PER_LAYER, scalar.cachedBanks(layer));
        }
    }

    @Test void signedPrimitiveKeysAndCellBoundariesKeepExactLegacyResults() {
        long[] keys = {CloudDensity.bankKey(0, 0), CloudDensity.bankKey(-1, 0), CloudDensity.bankKey(0, -1),
                CloudDensity.bankKey(-1, -1), CloudDensity.bankKey(Integer.MIN_VALUE, Integer.MAX_VALUE),
                CloudDensity.bankKey(Integer.MAX_VALUE, Integer.MIN_VALUE)};
        for (int i = 0; i < keys.length; i++) for (int j = i + 1; j < keys.length; j++) assertNotEquals(keys[i], keys[j]);
        double scale = CloudDensity.layers().getFirst().scale();
        Vec3d[] offsets = {new Vec3d(.125, Double.NaN, -.375)};
        for (int cell : new int[]{Integer.MIN_VALUE + 1, -2, -1, 0, 1, 2, Integer.MAX_VALUE - 1}) {
            var context = CloudDensity.samplingContext(offsets, 1, .4);
            for (double epsilon : new double[]{-Math.ulp(cell * scale), 0, Math.ulp(cell * scale), .125}) {
                Vec3d p = new Vec3d(cell * scale + offsets[0].x() + epsilon, 224, -cell * scale + offsets[0].z() - epsilon);
                sameBits(CloudDensity.sample(p, offsets, 1, .4), context.sample(p));
                sameBits(CloudDensity.sample(p, offsets, 1, .4), context.sample(p.x(), p.y(), p.z()));
            }
        }
    }

    @Test void collidingPrimitiveHashBucketsDoNotAliasDifferentWorldBanks() {
        double scale = CloudDensity.layers().getFirst().scale();
        Vec3d[] offsets = {Vec3d.ZERO};
        long zero = CloudDensity.bankKey(0, 0);
        int collision = 0;
        for (int x = 2; x < 10_000; x++) {
            long key = CloudDensity.bankKey(x, 0);
            if ((HashCommon.mix(key) & 127) == (HashCommon.mix(zero) & 127)
                    && CloudDensity.sample(new Vec3d((x + .5) * scale, 224, .5 * scale), offsets, 1, 0) > 0) {
                collision = x; break;
            }
        }
        assertNotEquals(0, collision, "Fixture needs distinct keys in the same initial fastutil hash bucket");
        assertNotEquals(zero, CloudDensity.bankKey(collision, 0));
        var context = CloudDensity.samplingContext(offsets, 1, 0);
        for (int repeat = 0; repeat < 3; repeat++) for (int cell : new int[]{0, collision})
            for (double fraction : new double[]{.25, .5, .72}) {
                Vec3d p = new Vec3d((cell + fraction) * scale, 224, .5 * scale);
                sameBits(CloudDensity.sample(p, offsets, 1, 0), context.sample(p));
            }
        assertTrue(context.cachedBanks(0) >= 9);
    }

    @Test void equalProceduralHashesAtOppositeCellsStillHaveDistinctCachedCenters() {
        var layer = CloudDensity.layers().getFirst();
        // For odd coordinate multipliers, h(1,y,1) == h(-1,y,-1).
        // Caching by the procedural hash instead of both coordinates would move a bank.
        for (int y = 0; y < 4; y++) sameBits(CloudDensity.noise(1, y, 1, layer.salt()),
                CloudDensity.noise(-1, y, -1, layer.salt()));
        assertNotEquals(CloudDensity.bankKey(1, 1), CloudDensity.bankKey(-1, -1));
        Vec3d[] offsets = {Vec3d.ZERO};
        var context = CloudDensity.samplingContext(offsets, 1, Double.NaN);
        for (int repeat = 0; repeat < 3; repeat++) for (int cell : new int[]{1, -1}) {
            Vec3d point = new Vec3d((cell + .5 + CloudDensity.noise(cell, 1, cell, layer.salt()) * .16) * layer.scale(),
                    layer.height() + CloudDensity.noise(cell, 3, cell, layer.salt()) * 4,
                    (cell + .5 + CloudDensity.noise(cell, 2, cell, layer.salt()) * .16) * layer.scale());
            double expected = CloudDensity.sample(point, offsets, 1, Double.NaN);
            assertTrue(expected > 0, "Both colliding banks must actually contribute density");
            sameBits(expected, context.sample(point));
        }
    }

    @Test void fullCacheFallsBackWithoutGrowthAndKeepsCachedNeighborhoods() {
        Vec3d[] offsets = {Vec3d.ZERO};
        var context = CloudDensity.samplingContext(offsets, 1, .6);
        for (int cell = 0; cell < 200; cell++) {
            Vec3d point = new Vec3d((cell + .5) * 128, 224, .5 * 128);
            sameBits(CloudDensity.sample(point, offsets, 1, .6), context.sample(point));
            assertTrue(context.cachedBanks(0) <= CloudDensity.MAX_CACHED_BANKS_PER_LAYER);
        }
        assertEquals(CloudDensity.MAX_CACHED_BANKS_PER_LAYER, context.cachedBanks(0));
        assertTrue(context.fallbackProbes() > 0);
        long fallbacks = context.fallbackProbes();
        Vec3d first = new Vec3d(.5 * 128, 224, .5 * 128);
        sameBits(CloudDensity.sample(first, offsets, 1, .6), context.sample(first));
        assertEquals(fallbacks, context.fallbackProbes(), "Retained cached neighborhoods remain reusable after the cap");
    }

    @Test void unrepresentableNeighborhoodsAndNonfiniteOptionalInputsUseLegacySemantics() {
        Vec3d[] offsets = {Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO};
        List<Vec3d> probes = List.of(new Vec3d((double) Integer.MAX_VALUE * 128, 224, 0),
                new Vec3d((double) Integer.MIN_VALUE * 128, 224, 0), new Vec3d(1e100, 224, -1e100),
                new Vec3d(Double.MAX_VALUE, 224, -Double.MAX_VALUE), new Vec3d(Double.POSITIVE_INFINITY, 224, 0),
                new Vec3d(Double.NaN, 224, 0), new Vec3d(0, Double.NaN, 0), new Vec3d(0, Double.POSITIVE_INFINITY, 0));
        for (double rain : new double[]{0, .7, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            var context = CloudDensity.samplingContext(offsets, 3, rain);
            for (Vec3d point : probes) sameBits(CloudDensity.sample(point, offsets, 3, rain), context.sample(point));
            assertTrue(context.fallbackProbes() > 0);
        }
        for (Vec3d offset : List.of(new Vec3d(Double.NaN, 0, 0), new Vec3d(0, Double.NaN, 0),
                new Vec3d(0, 0, Double.NaN), new Vec3d(Double.POSITIVE_INFINITY, 0, 0))) {
            Vec3d[] one = {offset};
            var context = CloudDensity.samplingContext(one, 1, Double.NaN);
            Vec3d point = new Vec3d(64, 224, 64);
            sameBits(CloudDensity.sample(point, one, 1, Double.NaN), context.sample(point));
            sameBits(CloudDensity.sample(point, one, 1, Double.NaN), context.sample(point.x(), point.y(), point.z()));
        }
    }

    @Test void retainedContextsCloneOffsetsAndDoNotShareGenerationCaches() {
        Vec3d[] mutable = OFFSETS.clone(), original = mutable.clone();
        var retained = CloudDensity.samplingContext(mutable, 3, .37);
        Vec3d point = new Vec3d(64, 224, 64);
        double before = retained.sample(point);
        for (int i = 0; i < mutable.length; i++) mutable[i] = new Vec3d(Double.NaN, 0, i);
        var next = CloudDensity.samplingContext(mutable, 3, .9);
        for (int i = 0; i < 3; i++) assertEquals(0, next.cachedBanks(i));
        sameBits(CloudDensity.sample(point, original, 3, .37), before);
        sameBits(before, retained.sample(point));
        sameBits(CloudDensity.sample(point, mutable, 3, .9), next.sample(point));
        sameBits(before, retained.sample(point));
    }

    @Test void ignoredLayerInputsKeepTheLegacyZeroAndExceptionBehavior() {
        for (int count : new int[]{Integer.MIN_VALUE, -1, 0}) {
            sameBits(CloudDensity.sample(null, null, count, Double.NaN),
                    CloudDensity.samplingContext(null, count, Double.NaN).sample(null));
            sameBits(0, CloudDensity.samplingContext(null, count, Double.NaN)
                    .sample(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY));
        }
        var absentOffsets = CloudDensity.samplingContext(null, 1, 0);
        assertThrows(NullPointerException.class, () -> absentOffsets.sample(Vec3d.ZERO));
        assertThrows(NullPointerException.class, () -> absentOffsets.sample(0, 0, 0));
        var shortOffsets = CloudDensity.samplingContext(new Vec3d[0], 1, 0);
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> shortOffsets.sample(Vec3d.ZERO));
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> shortOffsets.sample(0, 0, 0));
        var emptyLayer = CloudDensity.samplingContext(new Vec3d[]{null}, 1, 0);
        sameBits(CloudDensity.sample(new Vec3d(0, 1e6, 0), new Vec3d[]{null}, 1, 0), emptyLayer.sample(new Vec3d(0, 1e6, 0)));
        sameBits(CloudDensity.sample(new Vec3d(0, 1e6, 0), new Vec3d[]{null}, 1, 0), emptyLayer.sample(0, 1e6, 0));
        var largeCount = CloudDensity.samplingContext(OFFSETS, Integer.MAX_VALUE, 0);
        sameBits(CloudDensity.sample(new Vec3d(64, 224, 64), OFFSETS, Integer.MAX_VALUE, 0), largeCount.sample(new Vec3d(64, 224, 64)));
    }

    private static float[] grid(Vec3d origin, int width, int height, int voxel, Vec3d[] offsets,
                                int layers, double rain, CloudDensity.SamplingContext context) {
        float[] result = new float[width * height * width];
        for (int x = 0; x < width; x++) for (int y = 0; y < height; y++) for (int z = 0; z < width; z++) {
            Vec3d point = origin.add((x + .5) * voxel, (y + .5) * voxel, (z + .5) * voxel);
            double original = CloudDensity.sample(point, offsets, layers, rain);
            double value = context == null ? original : context.sample(origin.x() + (x + .5) * voxel,
                    origin.y() + (y + .5) * voxel, origin.z() + (z + .5) * voxel);
            sameBits(original, value);
            double edge = Math.min(Math.min(x + .5, width - x - .5), Math.min(z + .5, width - z - .5));
            double t = Math.clamp(edge / 3, 0, 1);
            value *= t * t * (3 - 2 * t);
            result[CloudDensity.index(x, y, z, width, width)] = (float) value;
        }
        return result;
    }
    private static int width(SceneSettings.Performance quality) { return switch (quality) { case LOW -> 32; case BALANCED -> 36; case HIGH -> 40; }; }
    private static int voxel(SceneSettings.Performance quality) { return switch (quality) { case LOW -> 16; case BALANCED -> 12; case HIGH -> 8; }; }
    private static int layers(SceneSettings.Performance quality) { return quality == SceneSettings.Performance.LOW ? 2 : 3; }
    private static int cap(SceneSettings.Performance quality) { return switch (quality) { case LOW -> 2048; case BALANCED -> 3072; case HIGH -> 4096; }; }
    private static void sameBits(double expected, double actual) {
        assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual), "Cached sampling changed density bits");
    }
}
