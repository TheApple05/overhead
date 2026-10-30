package dev.overhead.scene;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SatelliteSceneTest {
    private static final SceneSettings SKY = new SceneSettings(false, false, false, false,
            1, 1, 1, 1, 0, SceneSettings.Performance.BALANCED);
    private static final Observation NIGHT = observation(Vec3d.ZERO, .75, 0, true);

    private static Observation observation(Vec3d camera, double day, float rain, boolean sky) {
        return new Observation(camera, BiomeKind.PLAINS, day, rain, 0, true, sky, camera.y(), 320);
    }
    private static void ticks(SceneManager scene, int count, Observation observation) {
        for (int i = 0; i < count; i++) scene.tick(observation, SKY);
    }
    private static SceneManager enabled(long seed) {
        SceneManager result = new SceneManager(seed); result.setSatellites(true, true); return result;
    }
    private static SceneSnapshot legacy(SceneSnapshot snapshot) {
        return new SceneSnapshot(snapshot.timeSeconds(), snapshot.birds(), snapshot.trails(), snapshot.aircraft(),
                snapshot.meteors(), snapshot.sounds(), snapshot.rainbows(), snapshot.auroras());
    }

    @Test void legacyConstructorsKeepTheOriginalSkyAndSnapshotShape() {
        SceneManager old = new SceneManager(73);
        ticks(old, 2_000, NIGHT);
        assertTrue(old.snapshot().satellites().isEmpty());
        assertTrue(new SceneSnapshot(1, List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of()).satellites().isEmpty());
    }

    @Test void dedicatedRngIdsAndSchedulerDoNotChangeAnyExistingTraffic() {
        SceneManager old = new SceneManager(19), modern = enabled(19);
        boolean sawSatellite = false;
        for (int i = 0; i < 4_800; i++) {
            Observation view = observation(new Vec3d(i * .001, 70, 0), i < 2_400 ? .75 : .1, 0, true);
            old.tick(view, SceneSettings.defaults()); modern.tick(view, SceneSettings.defaults());
            assertEquals(old.snapshot(), legacy(modern.snapshot()), "Original traffic diverged at tick " + i);
            sawSatellite |= !modern.snapshot().satellites().isEmpty();
        }
        assertTrue(sawSatellite);
    }

    @Test void naturalTrafficKeepsWholeTrainsRegularSpacingAndAllFadesWithinCaps() {
        SceneManager scene = enabled(23);
        boolean trainSeen = false, singleSeen = false;
        var completed = new HashSet<Long>(); var previous = new HashSet<Long>();
        for (int tick = 0; tick < 6_000; tick++) {
            scene.tick(NIGHT, SKY);
            var passes = scene.snapshot().satellites();
            assertTrue(passes.stream().filter(SceneSnapshot.Satellite::train).count() <= 1);
            assertTrue(passes.stream().filter(p -> !p.train()).count() <= 2);
            assertTrue(passes.stream().mapToInt(p -> p.lights().size()).sum() <= 14);
            var current = new HashSet<Long>();
            for (var pass : passes) {
                assertTrue(current.add(pass.id())); assertFalse(completed.contains(pass.id()));
                assertTrue(pass.id() < 0);
                trainSeen |= pass.train(); singleSeen |= !pass.train();
                assertTrue(pass.train() ? pass.lights().size() >= 8 && pass.lights().size() <= 12 : pass.lights().size() == 1);
                for (var light : pass.lights()) {
                    assertTrue(light.position().isFinite());
                    assertTrue(light.alpha() >= 0 && light.alpha() <= .86f);
                    assertEquals(pass.lights().getFirst().alpha(), light.alpha());
                    assertTrue(light.position().distanceTo(NIGHT.camera()) < NIGHT.renderDistance() * .75);
                }
                if (pass.train()) {
                    Vec3d step = pass.lights().get(1).position().subtract(pass.lights().getFirst().position());
                    assertTrue(step.length() >= 1.8 - 1e-12 && step.length() < 2.2 + 1e-12);
                    for (int i = 2; i < pass.lights().size(); i++)
                        assertTrue(step.subtract(pass.lights().get(i).position().subtract(pass.lights().get(i - 1).position())).length() < 1e-11);
                }
            }
            for (long id : previous) if (!current.contains(id)) completed.add(id);
            previous = current;
        }
        assertTrue(trainSeen); assertTrue(singleSeen); assertFalse(completed.isEmpty());
    }

    @Test void ineligibleTimePausesCooldownWithoutAnyBacklogBurst() {
        for (Observation blocked : List.of(observation(Vec3d.ZERO, .25, 0, true),
                observation(Vec3d.ZERO, .75, 0, false), observation(Vec3d.ZERO, .75, .2f, true))) {
            SceneManager scene = new SceneManager(31); scene.setSatellites(true, false);
            ticks(scene, 100, NIGHT); ticks(scene, 2_000, blocked);
            assertTrue(scene.snapshot().satellites().isEmpty());
            ticks(scene, 98, NIGHT); assertTrue(scene.snapshot().satellites().isEmpty());
            ticks(scene, 4, NIGHT); assertEquals(1, scene.snapshot().satellites().size());
        }
    }

    @Test void twilightWindowsWorkAndIndependentTogglesClearTheirOwnPasses() {
        for (double day : new double[]{.495, .75, .005}) {
            SceneManager scene = enabled(37); ticks(scene, 600, observation(Vec3d.ZERO, day, 0, true));
            assertTrue(scene.snapshot().satellites().stream().anyMatch(SceneSnapshot.Satellite::train));
            assertTrue(scene.snapshot().satellites().stream().anyMatch(p -> !p.train()));
            scene.setSatellites(false, true); scene.tick(observation(Vec3d.ZERO, day, 0, true), SKY);
            assertTrue(scene.snapshot().satellites().stream().allMatch(SceneSnapshot.Satellite::train));
            scene.setSatellites(true, false); scene.tick(observation(Vec3d.ZERO, day, 0, true), SKY);
            assertTrue(scene.snapshot().satellites().isEmpty());
        }
    }

    @Test void passesKeepTheirWorldRouteWhenTheCameraMoves() {
        SceneManager stationary = enabled(41), moving = enabled(41);
        ticks(stationary, 300, NIGHT); ticks(moving, 300, NIGHT);
        long id = moving.snapshot().satellites().getFirst().id();
        Observation shifted = observation(new Vec3d(24, 4, -18), .75, 0, true);
        for (int tick = 0; tick < 60; tick++) {
            stationary.tick(NIGHT, SKY); moving.tick(shifted, SKY);
            assertEquals(stationary.snapshot().satellites().stream().filter(p -> p.id() == id).findFirst(),
                    moving.snapshot().satellites().stream().filter(p -> p.id() == id).findFirst());
        }
    }

    @Test void frozenPositionsAndBrightnessRemainStillAtEverySnapshotRead() {
        SceneManager scene = enabled(43); ticks(scene, 700, NIGHT);
        var retained = scene.snapshot(); var lights = retained.satellites().getFirst().lights();
        scene.setFrozen(true); scene.tick(NIGHT, SKY);
        var frozen = scene.snapshot();
        for (var pass : frozen.satellites()) for (var light : pass.lights()) assertEquals(light.position(), light.previous());
        assertEquals(retained.satellites().getFirst().lights().getFirst().alpha(), frozen.satellites().getFirst().lights().getFirst().alpha());
        ticks(scene, 200, NIGHT); assertEquals(frozen, scene.snapshot());
        assertThrows(UnsupportedOperationException.class, () -> retained.satellites().clear());
        assertThrows(UnsupportedOperationException.class, lights::clear);
        scene.setFrozen(false); ticks(scene, 100, NIGHT); assertEquals(lights, retained.satellites().getFirst().lights());
    }

    @Test void snapshotsCopyBothLevelsAndDoNotRetainMutableInputs() {
        var lights = new ArrayList<>(List.of(new SceneSnapshot.SatelliteLight(Vec3d.ZERO, Vec3d.ZERO, .5f)));
        var passes = new ArrayList<>(List.of(new SceneSnapshot.Satellite(-1, false, lights)));
        var snapshot = new SceneSnapshot(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), passes);
        lights.clear(); passes.clear();
        assertEquals(1, snapshot.satellites().size()); assertEquals(1, snapshot.satellites().getFirst().lights().size());
    }

    @Test void clearDimensionTeleportAndDisabledActivityRemovePasses() {
        for (int action = 0; action < 4; action++) {
            SceneManager scene = enabled(47); ticks(scene, 600, NIGHT); assertFalse(scene.snapshot().satellites().isEmpty());
            switch (action) {
                case 0 -> scene.clear();
                case 1 -> scene.tick(new Observation(Vec3d.ZERO, BiomeKind.PLAINS, .75, 0, 0, false, true, 0, 320), SKY);
                case 2 -> scene.tick(observation(new Vec3d(257, 0, 0), .75, 0, true), SKY);
                case 3 -> scene.tick(NIGHT, new SceneSettings(false, false, false, false, 0, 1, 1, 1, 0, SceneSettings.Performance.BALANCED));
            }
            assertTrue(scene.snapshot().satellites().isEmpty());
        }
    }

    @Test void largeWorldCoordinatesKeepFiniteDoublePrecisionRoutes() {
        Vec3d origin = new Vec3d(29_999_000, 200, -29_999_000);
        SceneManager scene = enabled(53); ticks(scene, 700, observation(origin, .75, 0, true));
        assertFalse(scene.snapshot().satellites().isEmpty());
        for (var pass : scene.snapshot().satellites()) for (var light : pass.lights()) {
            assertTrue(light.position().isFinite());
            assertTrue(light.position().distanceTo(origin) < 180);
            assertTrue(light.position().subtract(light.previous()).length() > 0);
            assertTrue(light.position().subtract(light.previous()).length() < .1);
        }
    }
}
