package dev.overhead.qa;

import dev.overhead.OverheadClient;
import dev.overhead.cloud.CloudLayers;
import dev.overhead.environment.EnchantedBookEffects;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.scene.SceneManager;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Arrays;
import java.util.HashSet;

/** Opt-in timing/allocation fixture state; never replaces the renderer-bound scene or reads a world seed. */
final class BenchmarkSceneReset {
    static final String MODE = "constructor-seeded-in-place-loaded-real-ticks-eye-camera-v4-satellite-aware";
    static final String LEGACY_VARIANT = "legacy-eight-finals-v1";
    static final String SATELLITE_VARIANT = "satellite-pair-salted-rng-v1";
    static final long SATELLITE_SEED_SALT = 0x536174656c6c6974L;
    static final long SCENE_SEED = 0x4f76657268656164L;
    static final long ENVIRONMENT_SEED = 0x4f76657268656164L;
    static final int WARMUP_TICKS = 140, ROUTE_TICKS = 640;
    private static final Map<String, Class<?>> FINALS = Map.of(
            "random", Random.class, "groups", List.class, "passes", List.class, "streaks", List.class,
            "arcs", List.class, "curtains", List.class, "weights", EnumMap.class, "transitionStart", EnumMap.class);
    // Resolve this optional ABI once, before any production measurement. No Satellite
    // class is linked when the selected production archive has the historical shape.
    private static final Method SATELLITES, SATELLITE_TRAIN, SATELLITE_LIGHTS;
    static {
        Method satellites = null, train = null, lights = null;
        if (currentSceneVariant().equals(SATELLITE_VARIANT)) {
            try {
                Class<?> snapshot = SceneManager.class.getMethod("snapshot").getReturnType();
                satellites = snapshot.getMethod("satellites");
                Class<?> pass = Class.forName(snapshot.getName() + "$Satellite", false, snapshot.getClassLoader());
                train = pass.getMethod("train"); lights = pass.getMethod("lights");
                if (satellites.getReturnType() != List.class || train.getReturnType() != boolean.class
                        || lights.getReturnType() != List.class)
                    throw new IllegalStateException("Changed optional benchmark satellite count ABI");
            } catch (ReflectiveOperationException error) {
                throw new ExceptionInInitializerError(error);
            }
        }
        SATELLITES = satellites; SATELLITE_TRAIN = train; SATELLITE_LIGHTS = lights;
    }

    private BenchmarkSceneReset() { }

    static Field[] validateSceneFields(Field[] fields) throws ReflectiveOperationException {
        var remaining = new HashMap<>(FINALS);
        var seen = new HashSet<String>();
        boolean satelliteRandom = false, satellitePasses = false;
        for (Field field : fields) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            if ((field.getName().equals("satelliteRandom") || field.getName().equals("satellitePasses"))
                    && !Modifier.isFinal(field.getModifiers()))
                throw new IllegalStateException("Changed satellite benchmark final modifier: " + field.getName());
            if (Modifier.isFinal(field.getModifiers())) {
                if (!seen.add(field.getName())) throw new IllegalStateException("Duplicate final benchmark scene field: " + field.getName());
                Class<?> expected;
                if (field.getName().equals("satelliteRandom")) { expected = Random.class; satelliteRandom = true; }
                else if (field.getName().equals("satellitePasses")) { expected = List.class; satellitePasses = true; }
                else expected = remaining.remove(field.getName());
                if (expected == null || field.getType() != expected)
                    throw new IllegalStateException("Unknown or changed final benchmark scene field: " + field.getName());
            }
            field.setAccessible(true);
        }
        if (satelliteRandom != satellitePasses) throw new IllegalStateException("Incomplete satellite benchmark final pair");
        if (!remaining.isEmpty()) throw new IllegalStateException("Missing final benchmark scene fields: " + remaining.keySet());
        return fields;
    }

    static String sceneVariant(Field[] fields) throws ReflectiveOperationException {
        validateSceneFields(fields);
        return Arrays.stream(fields).anyMatch(field -> !Modifier.isStatic(field.getModifiers())
                && field.getName().equals("satelliteRandom")) ? SATELLITE_VARIANT : LEGACY_VARIANT;
    }
    private static String currentSceneVariant() {
        try { return sceneVariant(SceneManager.class.getDeclaredFields()); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot inventory benchmark scene", error); }
    }

    /** QA observation only, outside the measured production SIM section. */
    static Map<String, Object> satelliteCounts(SceneManager scene) {
        if (SATELLITES == null) return Map.of("available", false,
                "reason", "selected-production-has-no-satellite-scene-fields");
        try {
            var passes = (List<?>) SATELLITES.invoke(scene.snapshot());
            int lights = 0, trains = 0, singles = 0;
            for (Object pass : passes) {
                boolean train = (boolean) SATELLITE_TRAIN.invoke(pass);
                int count = ((List<?>) SATELLITE_LIGHTS.invoke(pass)).size();
                if (train) { trains++; if (count < 8 || count > 12) throw new IllegalStateException("Invalid benchmark satellite train size"); }
                else { singles++; if (count != 1) throw new IllegalStateException("Invalid benchmark single satellite size"); }
                lights += count;
            }
            if (trains > 1 || singles > 2 || passes.size() > 3 || lights > 14)
                throw new IllegalStateException("Benchmark satellite counts exceed production caps");
            return Map.of("available", true, "passes", passes.size(), "lights", lights,
                    "trainPasses", trains, "singlePasses", singles);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Cannot observe benchmark satellite counts", error);
        }
    }

    static void resetScene(SceneManager target, long seed) throws ReflectiveOperationException {
        resetScene(target, seed, SceneManager.class.getDeclaredFields());
    }

    /** The explicit inventory argument also permits a regression proving rejection happens before mutation. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    static void resetScene(SceneManager target, long seed, Field[] inventory) throws ReflectiveOperationException {
        Field[] fields = validateSceneFields(inventory); // Entire inventory validated before changing any state.
        // A legacy-shaped inventory may describe an actual older class, never a partial
        // inventory of a modern object whose satellite RNG/list would otherwise survive.
        var actual = Arrays.stream(SceneManager.class.getDeclaredFields()).filter(field -> !Modifier.isStatic(field.getModifiers())).toList();
        var supplied = Arrays.stream(fields).filter(field -> !Modifier.isStatic(field.getModifiers())).toList();
        if (supplied.size() != actual.size() || !new HashSet<>(supplied).equals(new HashSet<>(actual)))
            throw new IllegalStateException("Incomplete or foreign benchmark scene inventory");
        SceneManager fresh = new SceneManager(seed);
        for (Field field : fields) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            Object current = field.get(target), initial = field.get(fresh);
            if (Modifier.isFinal(field.getModifiers()) && (current == null || initial == null
                    || current.getClass() != initial.getClass()
                    || !(current instanceof Random || current instanceof Collection || current instanceof Map)))
                throw new IllegalStateException("Changed benchmark final field value: " + field.getName());
        }
        for (Field field : fields) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            Object current = field.get(target), initial = field.get(fresh);
            if (!Modifier.isFinal(field.getModifiers())) field.set(target, initial);
            else if (current instanceof Random random)
                random.setSeed(field.getName().equals("satelliteRandom") ? seed ^ SATELLITE_SEED_SALT : seed);
            else if (current instanceof Collection collection) { collection.clear(); collection.addAll((Collection) initial); }
            else if (current instanceof Map map) { map.clear(); map.putAll((Map) initial); }
            else throw new IllegalStateException("Validated benchmark final field has an unexpected value: " + field.getName());
        }
    }

    static Session resetClient() throws ReflectiveOperationException {
        Field instanceField = field(OverheadClient.class, "instance", OverheadClient.class);
        Object client = instanceField.get(null);
        if (client == null) throw new IllegalStateException("Benchmark requires an initialized client scene");
        SceneManager scene = (SceneManager) field(OverheadClient.class, "scene", SceneManager.class).get(client);
        EnvironmentEffects environment = (EnvironmentEffects) field(OverheadClient.class, "environment", EnvironmentEffects.class).get(client);
        CloudLayers clouds = (CloudLayers) field(OverheadClient.class, "clouds", CloudLayers.class).get(client);
        EnchantedBookEffects books = (EnchantedBookEffects) field(OverheadClient.class, "books", EnchantedBookEffects.class).get(client);
        // Resolve and validate every reflective write before invoking lifecycle clear or changing RNG state.
        Field[] sceneFields = validateSceneFields(SceneManager.class.getDeclaredFields());
        Field random = field(EnvironmentEffects.class, "random", Random.class);
        Field ticks = field(EnvironmentEffects.class, "ticks", long.class);
        Field leftFoot = field(EnvironmentEffects.class, "leftFoot", boolean.class);
        if (!(random.get(environment) instanceof Random)) throw new IllegalStateException("Missing benchmark environment RNG");
        var clear = OverheadClient.class.getDeclaredMethod("clearScenery"); clear.setAccessible(true);
        clear.invoke(client);
        resetScene(scene, SCENE_SEED, sceneFields);
        ((Random) random.get(environment)).setSeed(ENVIRONMENT_SEED);
        ticks.setLong(environment, 0); leftFoot.setBoolean(environment, false);
        // clearScenery already clears swarm, clouds/books, publication caches and owned particles.
        return new Session(scene, environment, clouds, books, ticks);
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type) throw new IllegalStateException("Changed benchmark state field: " + name);
        field.setAccessible(true); return field;
    }

    static final class Session {
        private final SceneManager scene;
        private final EnvironmentEffects environment;
        private final CloudLayers clouds;
        private final EnchantedBookEffects books;
        private final Field environmentTicks;
        final Map<String, Object> reset;

        Session(SceneManager scene, EnvironmentEffects environment, CloudLayers clouds, EnchantedBookEffects books,
                Field environmentTicks) throws IllegalAccessException {
            this.scene = scene; this.environment = environment; this.clouds = clouds; this.books = books;
            this.environmentTicks = environmentTicks;
            reset = checkpoint(0);
        }

        Map<String, Object> checkpoint(int expectedAgeTicks) throws IllegalAccessException {
            double time = scene.snapshot().timeSeconds();
            long ticks = environmentTicks.getLong(environment);
            if (Math.abs(time - expectedAgeTicks * SceneManager.TICK_SECONDS) > 1e-8 || ticks != expectedAgeTicks)
                throw new IllegalStateException("Benchmark live scene age differs from its fixed tick boundary");
            var result = new LinkedHashMap<String, Object>();
            result.put("ageTicks", expectedAgeTicks); result.put("sceneTimeSeconds", time);
            result.put("environmentTicks", ticks); result.put("recordedUtc", Instant.now().toString());
            result.put("recordedMonotonicNanos", System.nanoTime()); result.put("counts", counts());
            result.put("satelliteCounts", satelliteCounts());
            result.put("sceneResetVariant", currentSceneVariant());
            result.put("sceneResetMode", MODE);
            return result;
        }

        Map<String, Integer> counts() {
            var sky = scene.snapshot(); var ocean = environment.ocean();
            return Map.ofEntries(Map.entry("birds", sky.birds().size()), Map.entry("trails", sky.trails().size()),
                    Map.entry("aircraft", sky.aircraft().size()), Map.entry("meteors", sky.meteors().size()),
                    Map.entry("rainbows", sky.rainbows().size()), Map.entry("auroras", sky.auroras().size()),
                    Map.entry("cloudCells", clouds.activeCells()), Map.entry("cloudQuads", clouds.quadCount()),
                    Map.entry("environmentQuads", environment.snapshot().size()), Map.entry("oceanQuads", ocean.snapshot().size()),
                    Map.entry("oceanAnimals", ocean.activeAnimals()), Map.entry("bookQuads", books.snapshot().size()));
        }

        Map<String, Object> satelliteCounts() { return BenchmarkSceneReset.satelliteCounts(scene); }
    }

    /** Used by Driver at END_CLIENT_TICK, independent of test-thread scheduling. */
    static final class TickBoundary {
        enum Step { RESET, WARMUP, START, ROUTE, DONE }
        private boolean reset, finished;
        private int warmup, route, starts, stops;
        private final int routeTarget;
        TickBoundary() { this(ROUTE_TICKS); }
        TickBoundary(int routeTarget) {
            if (routeTarget != ROUTE_TICKS && routeTarget != OceanDetailProbe.ROUTE_TICKS)
                throw new IllegalArgumentException("Unsupported full benchmark or short diagnostic route bound");
            this.routeTarget = routeTarget;
        }
        Step liveTick() {
            if (finished) return Step.DONE;
            if (!reset) { reset = true; return Step.RESET; }
            if (warmup < WARMUP_TICKS) {
                if (++warmup == WARMUP_TICKS) { starts++; return Step.START; }
                return Step.WARMUP;
            }
            if (++route > routeTarget) throw new IllegalStateException("Benchmark route overran its live tick boundary");
            return Step.ROUTE;
        }
        void finish() {
            if (finished || warmup != WARMUP_TICKS || route != routeTarget || starts != 1 || stops != 0)
                throw new IllegalStateException("Unbalanced benchmark phase callbacks");
            stops++; finished = true;
        }
        Map<String, Object> identity() {
            if (!finished || starts != 1 || stops != 1) throw new IllegalStateException("Incomplete benchmark phase callbacks");
            var identity = new LinkedHashMap<String, Object>(Map.of("mode", routeTarget == ROUTE_TICKS ? MODE : OceanDetailProbe.MODE, "simulationCameraPolicy", BenchmarkObservationCamera.POLICY,
                    "terrainReadinessPolicy", BenchmarkLoadedReadiness.POLICY,
                    "sceneSeed", SCENE_SEED, "environmentSeed", ENVIRONMENT_SEED,
                    "warmupTicks", warmup, "routeTicks", route, "startCallbacks", starts, "stopCallbacks", stops,
                    "sceneResetVariant", currentSceneVariant()));
            identity.put("sceneResetMode", MODE); return identity;
        }
    }
}
