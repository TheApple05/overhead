package dev.overhead.qa;

import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneManager;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Random;
import java.nio.file.Path;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.ZipFile;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;

/** Explicit CPU-only regression; creates no Minecraft client, native context, or forced actors. */
public final class BenchmarkSceneResetRegression {
    private static final class UnexpectedFinal { private final String unhandledCache = "guard"; }
    private static final class WrongFinalType { private final String random = "guard"; }
    private static final class WrongSatelliteFinal { private final String satelliteRandom = "guard"; }
    private BenchmarkSceneResetRegression() { }

    public static void main(String[] args) throws Exception {
        SceneManager existing = new SceneManager(773);
        for (int tick = 0; tick < 10_000; tick++) existing.tick(observe(tick), SceneSettings.defaults());
        Object originalIdentity = existing;
        Map<Field, Object> finals = new LinkedHashMap<>();
        for (Field field : BenchmarkSceneReset.validateSceneFields(SceneManager.class.getDeclaredFields()))
            if (!Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers())) finals.put(field, field.get(existing));
        SceneManager fresh = null;
        for (int replay = 0; replay < 2; replay++) {
            BenchmarkSceneReset.resetScene(existing, BenchmarkSceneReset.SCENE_SEED);
            require(existing == originalIdentity, "Renderer-bound scene identity changed");
            for (var entry : finals.entrySet()) require(entry.getKey().get(existing) == entry.getValue(), "Final state binding changed");
            fresh = new SceneManager(BenchmarkSceneReset.SCENE_SEED);
            for (Field field : BenchmarkSceneReset.validateSceneFields(SceneManager.class.getDeclaredFields())) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType() == Random.class) continue;
                require(java.util.Objects.equals(field.get(existing), field.get(fresh)), "Reset differs from constructor state: " + field.getName());
            }
            replay(existing, fresh, 0, 6_000);
        }
        Field[] current = SceneManager.class.getDeclaredFields();
        Field[] unknown = Arrays.copyOf(current, current.length + 1);
        unknown[current.length] = UnexpectedFinal.class.getDeclaredField("unhandledCache");
        Object unchangedSnapshot = existing.snapshot();
        try {
            BenchmarkSceneReset.resetScene(existing, 999, unknown);
            throw new AssertionError("Unknown final state was accepted");
        } catch (IllegalStateException expected) { /* inventory must fail before clear/reseed/copy */ }
        require(existing.snapshot() == unchangedSnapshot, "Rejected reset mutated its scene");
        replay(existing, fresh, 6_000, 2_000); // Also detects accidental RNG advancement/reseeding after rejection.
        Field[] changed = current.clone();
        for (int i = 0; i < changed.length; i++) if (changed[i].getName().equals("random"))
            changed[i] = WrongFinalType.class.getDeclaredField("random");
        try {
            BenchmarkSceneReset.resetScene(existing, 999, changed);
            throw new AssertionError("Changed final type was accepted");
        } catch (IllegalStateException expected) { }
        replay(existing, fresh, 8_000, 1_000);
        verifySatelliteReset(existing);
        boolean actualLegacy = args.length == 1;
        if (actualLegacy) verifyActualLegacy(Path.of(args[0]));
        else require(args.length == 0, "Expected at most one explicitly selected frozen preview21 JAR");
        verifyLiveBoundaries();
        System.out.println("Benchmark scene regression passed: legacy and salted-satellite6000-tick fresh replay, final RNG/list identities, atomic pair/unknown guards, exact140+640 live boundaries; variant="
                + BenchmarkSceneReset.sceneVariant(SceneManager.class.getDeclaredFields()) + "; actualFrozenP21=" + (actualLegacy ? "verified" : "not_requested"));
    }

    private static void verifySatelliteReset(SceneManager existing) throws Exception {
        Field[] current = SceneManager.class.getDeclaredFields();
        require(BenchmarkSceneReset.sceneVariant(current).equals(BenchmarkSceneReset.SATELLITE_VARIANT), "Modern exact pair not recognized");
        Field[] legacyShape = Arrays.stream(current).filter(f -> !f.getName().equals("satelliteRandom") && !f.getName().equals("satellitePasses")).toArray(Field[]::new);
        require(BenchmarkSceneReset.sceneVariant(legacyShape).equals(BenchmarkSceneReset.LEGACY_VARIANT), "Legacy eight-final shape not recognized");
        for (long seed : new long[]{BenchmarkSceneReset.SCENE_SEED, 777_991}) {
            BenchmarkSceneReset.resetScene(existing, seed);
            require(BenchmarkSceneReset.satelliteCounts(existing).equals(Map.of("available", true, "passes", 0,
                    "lights", 0, "trainPasses", 0, "singlePasses", 0)), "Modern reset count availability is not explicit");
            SceneManager fresh = new SceneManager(seed);
            var bindings = new LinkedHashMap<Field, Object>();
            for (Field field : BenchmarkSceneReset.validateSceneFields(current))
                if (!Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers())) bindings.put(field, field.get(existing));
            existing.setSatellites(true, true); fresh.setSatellites(true, true);
            boolean train = false, single = false;
            for (int tick = 0; tick < 6_000; tick++) {
                var ordinary = observe(tick);
                var night = new Observation(ordinary.camera(), ordinary.biome(), .75, 0, 0, true, true, 63, 192);
                existing.tick(night, SceneSettings.defaults()); fresh.tick(night, SceneSettings.defaults());
                require(existing.snapshot().equals(fresh.snapshot()) && existing.sharedWind().equals(fresh.sharedWind()), "Salted modern replay differs at tick " + tick);
                verifySatelliteCounts(existing);
                train |= existing.snapshot().satellites().stream().anyMatch(p -> p.train());
                single |= existing.snapshot().satellites().stream().anyMatch(p -> !p.train());
                if (tick == 600) {
                    for (String missing : new String[]{"satelliteRandom", "satellitePasses"}) rejectAtomic(existing,
                            Arrays.stream(current).filter(f -> !f.getName().equals(missing)).toArray(Field[]::new));
                    rejectAtomic(existing, legacyShape); // Both omitted is not a complete inventory of a modern target.
                    Field[] wrong = current.clone();
                    for (int i = 0; i < wrong.length; i++) if (wrong[i].getName().equals("satelliteRandom")) wrong[i] = WrongSatelliteFinal.class.getDeclaredField("satelliteRandom");
                    rejectAtomic(existing, wrong);
                    Field[] extra = Arrays.copyOf(current, current.length + 1); extra[current.length] = UnexpectedFinal.class.getDeclaredField("unhandledCache");
                    rejectAtomic(existing, extra);
                }
            }
            require(train && single, "Modern replay did not exercise both naturally scheduled satellite types");
            BenchmarkSceneReset.resetScene(existing, seed);
            for (var entry : bindings.entrySet()) require(entry.getKey().get(existing) == entry.getValue(), "Modern reset replaced final RNG/list/map identity");
            require(existing.snapshot().satellites().isEmpty(), "Modern reset retained satellite passes");
        }
        require(BenchmarkSceneReset.Session.class.getDeclaredMethod("satelliteCounts").getReturnType() == Map.class,
                "Missing benchmark Session satellite count ABI");
    }

    private static void verifySatelliteCounts(SceneManager scene) {
        var before = scene.snapshot(); var counts = BenchmarkSceneReset.satelliteCounts(scene);
        int lights = before.satellites().stream().mapToInt(pass -> pass.lights().size()).sum();
        int trains = (int) before.satellites().stream().filter(pass -> pass.train()).count();
        require(counts.equals(Map.of("available", true, "passes", before.satellites().size(), "lights", lights,
                "trainPasses", trains, "singlePasses", before.satellites().size() - trains)), "Reflective satellite counts differ from actual snapshot");
        require(scene.snapshot() == before, "Satellite count observation changed production snapshot");
        require(lights <= 14 && trains <= 1 && before.satellites().size() - trains <= 2, "Satellite count bounds failed");
        try { counts.put("lights", -1); throw new AssertionError("Mutable satellite count observation"); }
        catch (UnsupportedOperationException expected) { }
    }

    private static byte[] randomState(Random random) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) { out.writeObject(random); }
        return bytes.toByteArray();
    }
    private static void rejectAtomic(SceneManager target, Field[] inventory) throws Exception {
        Object snapshot = target.snapshot();
        var identity = new LinkedHashMap<Field, Object>(); var values = new LinkedHashMap<Field, Object>();
        for (Field field : BenchmarkSceneReset.validateSceneFields(SceneManager.class.getDeclaredFields())) {
            if (Modifier.isStatic(field.getModifiers()) || !Modifier.isFinal(field.getModifiers())) continue;
            Object value = field.get(target); identity.put(field, value);
            values.put(field, value instanceof Random random ? randomState(random)
                    : value instanceof Collection<?> list ? new ArrayList<>(list) : new LinkedHashMap<>((Map<?, ?>) value));
        }
        try { BenchmarkSceneReset.resetScene(target, 19, inventory); throw new AssertionError("Incomplete/unknown reset inventory accepted"); }
        catch (IllegalStateException expected) { }
        require(target.snapshot() == snapshot, "Rejected reset replaced its snapshot");
        for (var entry : identity.entrySet()) {
            Object after = entry.getKey().get(target), before = values.get(entry.getKey());
            require(after == entry.getValue(), "Rejected reset replaced final binding");
            if (after instanceof Random random) require(Arrays.equals((byte[]) before, randomState(random)), "Rejected reset advanced/reseeded an RNG");
            else require(before.equals(after), "Rejected reset changed a final collection/map");
        }
    }

    private static void verifyActualLegacy(Path selected) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(selected)));
        require(hash.equals("e21610b3163e471f12467ec894e78bbfd907ad41d02ffe29cf182ccd182c2664"), "Wrong actual preview21 archive");
        try (var archive = new ZipFile(selected.toFile())) {
            ClassLoader loader = new ClassLoader(BenchmarkSceneResetRegression.class.getClassLoader()) {
                @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> known = findLoadedClass(name); if (known != null) return known;
                        try {
                            byte[] bytes;
                            if (name.equals("dev.overhead.qa.BenchmarkSceneReset") || name.startsWith("dev.overhead.qa.BenchmarkSceneReset$")) {
                                try (var input = BenchmarkSceneResetRegression.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) { bytes = input.readAllBytes(); }
                            } else if (name.startsWith("dev.overhead.scene.")) {
                                var entry = archive.getEntry(name.replace('.', '/') + ".class"); if (entry == null) throw new ClassNotFoundException(name);
                                try (var input = archive.getInputStream(entry)) { bytes = input.readAllBytes(); }
                            } else return super.loadClass(name, resolve);
                            Class<?> result = defineClass(name, bytes, 0, bytes.length); if (resolve) resolveClass(result); return result;
                        } catch (ClassNotFoundException error) { throw error; }
                        catch (Exception error) { throw new ClassNotFoundException(name, error); }
                    }
                }
            };
            Class<?> manager = Class.forName("dev.overhead.scene.SceneManager", true, loader);
            Class<?> helper = Class.forName("dev.overhead.qa.BenchmarkSceneReset", true, loader);
            var variant = helper.getDeclaredMethod("sceneVariant", Field[].class); variant.setAccessible(true);
            require(variant.invoke(null, (Object) manager.getDeclaredFields()).equals(BenchmarkSceneReset.LEGACY_VARIANT), "Actual old archive shape rejected");
            require(Class.forName("dev.overhead.scene.SceneSnapshot", true, loader).getRecordComponents().length == 8, "Legacy loader selected new snapshot");
            Object old = manager.getConstructor(long.class).newInstance(743L), fresh = manager.getConstructor(long.class).newInstance(BenchmarkSceneReset.SCENE_SEED);
            Class<?> vector = Class.forName("dev.overhead.scene.Vec3d", true, loader), biome = Class.forName("dev.overhead.scene.BiomeKind", true, loader);
            Object plains = Arrays.stream(biome.getEnumConstants()).filter(v -> v.toString().equals("PLAINS")).findFirst().orElseThrow();
            Class<?> observation = Class.forName("dev.overhead.scene.Observation", true, loader), settings = Class.forName("dev.overhead.scene.SceneSettings", true, loader);
            Object view = observation.getConstructor(vector, biome, double.class, float.class, float.class, boolean.class, boolean.class, double.class, double.class)
                    .newInstance(vector.getConstructor(double.class, double.class, double.class).newInstance(0.0, 104.0, 0.0), plains, .75, 0f, 0f, true, true, 63.0, 192.0);
            Object defaults = settings.getMethod("defaults").invoke(null); var tick = manager.getMethod("tick", observation, settings); var snapshot = manager.getMethod("snapshot");
            var bindings = new LinkedHashMap<Field, Object>();
            for (Field field : manager.getDeclaredFields()) if (!Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers())) { field.setAccessible(true); bindings.put(field, field.get(old)); }
            for (int i = 0; i < 700; i++) tick.invoke(old, view, defaults);
            var reset = helper.getDeclaredMethod("resetScene", manager, long.class); reset.setAccessible(true); reset.invoke(null, old, BenchmarkSceneReset.SCENE_SEED);
            var satelliteCounts = helper.getDeclaredMethod("satelliteCounts", manager); satelliteCounts.setAccessible(true);
            var unavailable = Map.of("available", false, "reason", "selected-production-has-no-satellite-scene-fields");
            require(satelliteCounts.invoke(null, old).equals(unavailable), "Actual preview21 satellite counts claimed zero instead of unavailable");
            for (String name : new String[]{"SATELLITES", "SATELLITE_TRAIN", "SATELLITE_LIGHTS"}) {
                Field method = helper.getDeclaredField(name); method.setAccessible(true);
                require(method.get(null) == null, "Actual legacy shape resolved optional satellite ABI");
            }
            for (var entry : bindings.entrySet()) require(entry.getKey().get(old) == entry.getValue(), "Actual old reset replaced final binding");
            for (int i = 0; i < 2_400; i++) {
                tick.invoke(old, view, defaults); tick.invoke(fresh, view, defaults);
                require(snapshot.invoke(old).equals(snapshot.invoke(fresh)), "Actual preview21 fresh replay differs at tick " + i);
                require(satelliteCounts.invoke(null, old).equals(unavailable), "Actual legacy satellite availability drifted during replay");
            }
            Class<?> boundaryType = Class.forName("dev.overhead.qa.BenchmarkSceneReset$TickBoundary", true, loader);
            var constructor = boundaryType.getDeclaredConstructor(); constructor.setAccessible(true); Object boundary = constructor.newInstance();
            var live = boundaryType.getDeclaredMethod("liveTick"); live.setAccessible(true);
            for (int i = 0; i < 781; i++) live.invoke(boundary);
            var finish = boundaryType.getDeclaredMethod("finish"); finish.setAccessible(true); finish.invoke(boundary);
            var identity = boundaryType.getDeclaredMethod("identity"); identity.setAccessible(true);
            var metadata = (Map<?, ?>) identity.invoke(boundary);
            require(metadata.get("sceneResetMode").equals(BenchmarkSceneReset.MODE)
                    && metadata.get("sceneResetVariant").equals(BenchmarkSceneReset.LEGACY_VARIANT), "Actual old-shape v4 identity is not explicit");
        }
    }

    private static void replay(SceneManager target, SceneManager reference, int start, int length) {
        int maximumPopulation = 0;
        for (int tick = start; tick < start + length; tick++) {
            if (tick % 557 == 0) { boolean frozen = tick % 1114 == 0; target.setFrozen(frozen); reference.setFrozen(frozen); }
            Observation observation = observe(tick);
            target.tick(observation, SceneSettings.defaults()); reference.tick(observation, SceneSettings.defaults());
            require(target.snapshot().equals(reference.snapshot()), "Natural scene replay differs at tick " + tick);
            require(target.sharedWind().equals(reference.sharedWind()), "Shared wind replay differs at tick " + tick);
            var sky = target.snapshot();
            maximumPopulation = Math.max(maximumPopulation, sky.birds().size() + sky.trails().size() + sky.meteors().size() + sky.auroras().size());
        }
        if (length >= 6_000) require(maximumPopulation > 0, "Replay did not exercise natural scheduled populations");
    }

    private static Observation observe(int tick) {
        BiomeKind[] kinds = BiomeKind.values();
        return new Observation(new Vec3d(Math.sin(tick * .001) * 70, 104, Math.cos(tick * .001) * 70),
                kinds[(tick / 900) % kinds.length], tick % 2400 < 1200 ? .25 : .75,
                tick % 1700 > 1400 ? .4f : 0, 0, true, tick % 1600 < 1500, 63, 192);
    }

    private static void verifyLiveBoundaries() {
        var boundary = new BenchmarkSceneReset.TickBoundary();
        require(boundary.liveTick() == BenchmarkSceneReset.TickBoundary.Step.RESET, "First callback did not isolate reset");
        for (int i = 1; i < 140; i++) require(boundary.liveTick() == BenchmarkSceneReset.TickBoundary.Step.WARMUP, "Early benchmark start");
        try { boundary.finish(); throw new AssertionError("Early phase stop accepted"); } catch (IllegalStateException expected) { }
        require(boundary.liveTick() == BenchmarkSceneReset.TickBoundary.Step.START, "Benchmark did not start at140 warmup ticks");
        for (int i = 0; i < 640; i++) require(boundary.liveTick() == BenchmarkSceneReset.TickBoundary.Step.ROUTE, "Missing live route tick");
        boundary.finish();
        for (int i = 0; i < 20; i++) require(boundary.liveTick() == BenchmarkSceneReset.TickBoundary.Step.DONE, "Post-finish sampling accepted");
        require(boundary.identity().get("warmupTicks").equals(140) && boundary.identity().get("routeTicks").equals(640), "Incorrect boundary metadata");
        require(boundary.identity().get("sceneResetMode").equals(BenchmarkSceneReset.MODE)
                && boundary.identity().get("sceneResetVariant").equals(BenchmarkSceneReset.SATELLITE_VARIANT), "Modern v4 reset identity is not explicit");
        try { boundary.finish(); throw new AssertionError("Duplicate phase stop accepted"); } catch (IllegalStateException expected) { }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
