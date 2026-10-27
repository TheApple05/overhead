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

/** Explicit CPU-only regression; creates no Minecraft client, native context, or forced actors. */
public final class BenchmarkSceneResetRegression {
    private static final class UnexpectedFinal { private final String unhandledCache = "guard"; }
    private static final class WrongFinalType { private final String random = "guard"; }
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
                if (Modifier.isStatic(field.getModifiers()) || field.getName().equals("random")) continue;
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
        verifyLiveBoundaries();
        System.out.println("Benchmark scene regression passed: repeated6000-tick reset/fresh replay, stable object/final identities, pre-mutation guards, exact140+640 live boundaries.");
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
        try { boundary.finish(); throw new AssertionError("Duplicate phase stop accepted"); } catch (IllegalStateException expected) { }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
