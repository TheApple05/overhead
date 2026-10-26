package dev.overhead.render;

import com.google.gson.GsonBuilder;
import dev.overhead.environment.EnvironmentMath;
import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.Observation;
import dev.overhead.scene.PreviewType;
import dev.overhead.scene.SceneManager;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Deterministic simulation soak, plus opt-in CPU measurements that never claim GPU timings. */
class SoakProfileTest {
    private static final int SOAK_TICKS = 30 * 60 * 20;
    private static volatile long blackHole;

    @Test void thirtySimulatedMinutesAtMaximumActivityStayBounded() throws Exception {
        boolean profile = "true".equalsIgnoreCase(System.getenv("OVERHEAD_PROFILE"));
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generatedAtUtc", Instant.now().toString());
        report.put("java", System.getProperty("java.runtime.version"));
        report.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        report.put("logicalProcessors", Runtime.getRuntime().availableProcessors());
        report.put("maxHeapMiB", Runtime.getRuntime().maxMemory() / (1024 * 1024));
        report.put("method", "30 simulated minutes per preset at 20 Hz; activity, density, and frequencies at 200%. In-process CPU wall time including pauses/GC; not a real-time game/GPU benchmark.");
        List<Map<String, Object>> presets = new ArrayList<>();
        for (SceneSettings.Performance quality : SceneSettings.Performance.values()) {
            SceneSettings settings = settings(quality);
            SceneManager manager = new SceneManager(0x51a7L + quality.ordinal());
            // Warm the simulation before collecting timings; measured run restarts deterministically.
            for (int tick = 0; tick < 4_000; tick++) manager.tick(observation(tick), settings);
            manager = new SceneManager(0x51a7L + quality.ordinal());
            long[] times = new long[SOAK_TICKS];
            int maxBirds = 0, maxTrails = 0, maxSegments = 0, maxMeteors = 0;
            Vec3d flutterPosition = new Vec3d(1.2, .6, 0), flutterVelocity = Vec3d.ZERO;
            for (int tick = 0; tick < SOAK_TICKS; tick++) {
                Observation observation = observation(tick);
                // Preview repeatedly tries to fill allocation slots without bypassing caps.
                if (tick % 80 == 0 && observation.openSky() && observation.overworld()) {
                    manager.preview(PreviewType.FLOCK, observation, settings);
                    manager.preview(PreviewType.GULLS, observation, settings);
                    manager.preview(PreviewType.RAPTOR, observation, settings);
                    manager.preview(PreviewType.CONTRAIL, observation, settings);
                }
                if (tick % 1_200 == 0) manager.preview(PreviewType.METEOR_SHOWER, observation, settings);
                long start = System.nanoTime();
                manager.tick(observation, settings);
                times[tick] = System.nanoTime() - start;
                SceneSnapshot snapshot = manager.snapshot();
                assertTrue(snapshot.birds().size() <= quality.maxBirds());
                assertTrue(snapshot.trails().size() <= quality.maxTrails());
                assertTrue(snapshot.meteors().size() <= 6);
                assertTrue(snapshot.rainbows().size() <= 1);
                assertTrue(snapshot.auroras().size() <= 1);
                for (SceneSnapshot.Trail trail : snapshot.trails()) {
                    assertTrue(trail.segments().size() <= quality.maxSegments());
                    maxSegments = Math.max(maxSegments, trail.segments().size());
                    for (SceneSnapshot.Segment segment : trail.segments()) assertTrue(segment.position().isFinite());
                }
                for (SceneSnapshot.Bird bird : snapshot.birds()) assertTrue(bird.position().isFinite());
                maxBirds = Math.max(maxBirds, snapshot.birds().size());
                maxTrails = Math.max(maxTrails, snapshot.trails().size());
                maxMeteors = Math.max(maxMeteors, snapshot.meteors().size());
                flutterVelocity = EnvironmentMath.flutterVelocity(flutterPosition, Vec3d.ZERO, flutterVelocity,
                        new Vec3d(Math.sin(tick * .73), Math.cos(tick * .41), Math.sin(tick * .13)));
                flutterPosition = flutterPosition.add(flutterVelocity);
                assertTrue(flutterPosition.isFinite());
                assertTrue(flutterVelocity.length() <= .065000001);
                if (!observation.overworld()) {
                    assertTrue(snapshot.birds().isEmpty());
                    assertTrue(snapshot.trails().isEmpty());
                    assertTrue(snapshot.meteors().isEmpty());
                }
            }
            assertTrue(maxBirds > 0 && maxTrails > 0 && maxSegments > 0);
            manager.clear();
            assertEquals(SceneSnapshot.empty(manager.snapshot().timeSeconds()), manager.snapshot());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("preset", quality.name());
            result.put("simulatedMinutes", 30);
            result.put("ticks", SOAK_TICKS);
            result.put("observedMaxBirds", maxBirds);
            result.put("observedMaxTrails", maxTrails);
            result.put("observedMaxSegmentsPerTrail", maxSegments);
            result.put("observedMaxMeteors", maxMeteors);
            result.put("simulationTick", timing(times));
            if (profile) result.put("cappedGeometryExtraction", profileGeometry(quality));
            presets.add(result);
        }
        report.put("presets", presets);
        report.put("limits", List.of(
                "Simulation timings exclude assertion cost, environment world sampling, particle-engine tick cost, and render thread submission.",
                "Geometry fixtures include each preset's bird/trail caps and 2,048 ambient quads with frustum culling disabled; they are synthetic upper-bound inputs.",
                "Geometry timing is CPU extraction/sorting/allocation only. No GPU driver, shader, upload, rasterization, cloud layering, or resolution was measured.",
                "Thirty simulated minutes run faster than real time and do not establish a thirty-minute in-game or long-term native-resource soak.",
                "Timings are diagnostic, machine-dependent, and deliberately not pass/fail performance assertions."));
        if (profile) {
            Path output = Path.of("build", "reports", "overhead-profile.json");
            Files.createDirectories(output.getParent());
            Files.writeString(output, new GsonBuilder().setPrettyPrinting().create().toJson(report) + "\n");
            System.out.println("Overhead CPU profile: " + output.toAbsolutePath());
        }
    }

    private static Map<String, Object> profileGeometry(SceneSettings.Performance quality) {
        SceneSnapshot scene = cappedScene(quality);
        List<AmbientQuad> environment = new ArrayList<>();
        for (int i = 0; i < 2_048; i++) {
            double x = (i % 64) * .6 - 19, y = (i / 64) * .12 + 62, z = -12 - (i % 11) * .4;
            environment.add(new AmbientQuad(new Vec3d(x, y, z), new Vec3d(x + .35, y, z),
                    new Vec3d(x + .35, y, z + .35), new Vec3d(x, y, z + .35), 0x55C4D9D3, i % 9 == 0));
        }
        CameraRenderState camera = new CameraRenderState();
        camera.pos = new Vec3(0, 65, 0); camera.initialized = true; camera.depthFar = 1_000; camera.cullFrustum = null;
        for (int frame = 0; frame < 800; frame++) {
            SceneGeometry geometry = SceneGeometry.extract(scene, environment, camera, (frame % 3) / 3.0f, .1f);
            blackHole += geometry.solid().vertexCount() + geometry.translucent().vertexCount();
        }
        long[] times = new long[2_400];
        long gcBefore = gcCount();
        int maximumVertices = 0;
        for (int frame = 0; frame < times.length; frame++) {
            long start = System.nanoTime();
            SceneGeometry geometry = SceneGeometry.extract(scene, environment, camera, (frame % 3) / 3.0f, .1f);
            times[frame] = System.nanoTime() - start;
            int vertices = geometry.solid().vertexCount() + geometry.translucent().vertexCount();
            maximumVertices = Math.max(maximumVertices, vertices);
            blackHole += vertices;
            assertTrue(geometry.solid().vertexCount() <= 12_288);
            assertTrue(geometry.translucent().vertexCount() <= 65_520);
            assertEquals(0, geometry.translucent().vertexCount() % 6);
        }
        Map<String, Object> result = new LinkedHashMap<>(timing(times));
        result.put("warmupExtractions", 800);
        result.put("measuredExtractions", times.length);
        result.put("ambientQuads", environment.size());
        result.put("fixtureBirds", scene.birds().size());
        result.put("fixtureTrails", scene.trails().size());
        result.put("fixtureSegmentsPerTrail", quality.maxSegments());
        result.put("maxVertices", maximumVertices);
        result.put("gcCollectionsDuringMeasurements", gcCount() - gcBefore);
        return result;
    }

    private static SceneSnapshot cappedScene(SceneSettings.Performance quality) {
        List<SceneSnapshot.Bird> birds = new ArrayList<>();
        for (int i = 0; i < quality.maxBirds(); i++) {
            Vec3d position = new Vec3d((i % 12) * 4 - 20, 95 + i / 12, -60 - (i % 7) * 5);
            birds.add(new SceneSnapshot.Bird(i, BirdType.values()[i % BirdType.values().length], position.add(-.1, 0, 0), position,
                    .2f, .02f, .06f, (float) Math.sin(i), .8f, .8f));
        }
        List<SceneSnapshot.Trail> trails = new ArrayList<>();
        for (int trail = 0; trail < quality.maxTrails(); trail++) {
            List<SceneSnapshot.Segment> segments = new ArrayList<>();
            for (int i = 0; i < quality.maxSegments(); i++) {
                Vec3d position = new Vec3d(i * 2 - 160, 160 + trail * 15, -220 - trail * 20);
                segments.add(new SceneSnapshot.Segment(position.add(-.01, 0, 0), position, 1.2f, .4f, .2f));
            }
            trails.add(new SceneSnapshot.Trail(trail, segments));
        }
        Vec3d aircraft = new Vec3d(180, 160, -220);
        return new SceneSnapshot(90, birds, trails,
                List.of(new SceneSnapshot.Aircraft(90, aircraft.add(-.2, 0, 0), aircraft, 0, .8f)), List.of(), List.of(),
                List.of(new SceneSnapshot.Rainbow(new Vec3d(0, 50, -230), 120, 0, .3f)),
                List.of(new SceneSnapshot.Aurora(new Vec3d(0, 170, -350), 150, 0, .35f, 1)));
    }

    private static SceneSettings settings(SceneSettings.Performance quality) {
        return new SceneSettings(true, true, true, true, 2, 2, 2, 2, .12, quality);
    }

    private static Observation observation(int tick) {
        int interval = tick % 6_000;
        boolean storm = interval >= 4_600 && interval < 4_800;
        boolean covered = interval >= 5_000 && interval < 5_100;
        boolean overworld = !(interval >= 5_400 && interval < 5_440);
        double far = tick >= 18_000 ? 29_990_000 : 0;
        Vec3d camera = new Vec3d(far + Math.sin(tick * .0007) * 25, 70, far + Math.cos(tick * .0007) * 25);
        return new Observation(camera, BiomeKind.values()[(tick / 1_200) % BiomeKind.values().length],
                (tick % 12_000) / 12_000.0, storm ? .8f : 0, storm ? .7f : 0, overworld, !covered, 64, 512);
    }

    private static Map<String, Object> timing(long[] nanos) {
        long[] sorted = nanos.clone(); Arrays.sort(sorted);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("meanMs", Arrays.stream(nanos).average().orElse(0) / 1_000_000.0);
        result.put("p50Ms", sorted[sorted.length / 2] / 1_000_000.0);
        result.put("p95Ms", sorted[(int) (sorted.length * .95)] / 1_000_000.0);
        result.put("p99Ms", sorted[(int) (sorted.length * .99)] / 1_000_000.0);
        result.put("maxMs", sorted[sorted.length - 1] / 1_000_000.0);
        return result;
    }

    private static long gcCount() { return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(bean -> Math.max(0, bean.getCollectionCount())).sum(); }
}
