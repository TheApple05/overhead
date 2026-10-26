package dev.overhead.scene;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SceneManagerTest {
    private static final Observation DAY = observation(new Vec3d(0, 70, 0), BiomeKind.PLAINS, .1, 0, 0, true, true);
    private static final Observation NIGHT = observation(new Vec3d(0, 70, 0), BiomeKind.PLAINS, .75, 0, 0, true, true);
    private static final SceneSettings QUIET = new SceneSettings(true, true, true, true, 0, 1, 1, 1, .12, SceneSettings.Performance.BALANCED);

    private static Observation observation(Vec3d camera, BiomeKind biome, double day, float rain, float thunder,
                                           boolean overworld, boolean sky) {
        return new Observation(camera, biome, day, rain, thunder, overworld, sky, 64, 320);
    }
    private static void ticks(SceneManager scene, int count, Observation observation, SceneSettings settings) {
        for (int tick = 0; tick < count; tick++) scene.tick(observation, settings);
    }
    private static SceneSettings withPerformance(SceneSettings.Performance performance) {
        return new SceneSettings(true, true, true, true, 2, 2, 2, 2, .12, performance);
    }

    @Test void defaultsAndUntrustedConfigAreBounded() {
        assertEquals(SceneSettings.Performance.BALANCED, SceneSettings.defaults().performance());
        assertTrue(SceneSettings.defaults().aircraft());
        SceneSettings bad = new SceneSettings(true, false, false, true, Double.NaN, -1, 99,
                Double.POSITIVE_INFINITY, 4, null).sanitized();
        assertEquals(1, bad.activity()); assertEquals(0, bad.birdDensity()); assertEquals(2, bad.contrailFrequency());
        assertEquals(1, bad.rareFrequency()); assertEquals(1, bad.soundVolume());
        assertEquals(SceneSettings.Performance.BALANCED, bad.performance());
    }

    @Test void cameraMotionDoesNotMoveExistingPaths() {
        SceneManager stationary = new SceneManager(41), moving = new SceneManager(41);
        stationary.preview(PreviewType.FLOCK, DAY, QUIET); moving.preview(PreviewType.FLOCK, DAY, QUIET);
        Observation moved = observation(new Vec3d(45, 70, -32), BiomeKind.PLAINS, .1, 0, 0, true, true);
        ticks(stationary, 80, DAY, QUIET); ticks(moving, 80, moved, QUIET);
        for (int i = 0; i < stationary.snapshot().birds().size(); i++) {
            assertEquals(stationary.snapshot().birds().get(i).position(), moving.snapshot().birds().get(i).position());
        }
    }

    @Test void snapshotReadsDoNotAdvanceSimulationAtAnyFrameRate() {
        SceneManager sixty = new SceneManager(5), fast = new SceneManager(5);
        sixty.preview(PreviewType.FLOCK, DAY, QUIET); fast.preview(PreviewType.FLOCK, DAY, QUIET);
        for (int tick = 0; tick < 200; tick++) {
            sixty.tick(DAY, QUIET); fast.tick(DAY, QUIET);
            for (int frame = 0; frame < 3; frame++) sixty.snapshot();
            for (int frame = 0; frame < 24; frame++) fast.snapshot();
        }
        assertEquals(sixty.snapshot(), fast.snapshot());
        assertEquals(10, sixty.snapshot().timeSeconds(), 1e-9);
    }

    @Test void retainedSnapshotsAndNestedCollectionsAreImmutable() {
        SceneManager scene = new SceneManager(7);
        scene.preview(PreviewType.FLOCK, DAY, QUIET);
        scene.preview(PreviewType.CONTRAIL, DAY, QUIET);
        ticks(scene, 30, DAY, QUIET);
        SceneSnapshot retained = scene.snapshot();
        Vec3d position = retained.birds().getFirst().position();
        assertThrows(UnsupportedOperationException.class, () -> retained.birds().clear());
        assertThrows(UnsupportedOperationException.class, () -> retained.trails().getFirst().segments().clear());
        ticks(scene, 30, DAY, QUIET);
        assertEquals(position, retained.birds().getFirst().position());
        assertNotEquals(position, scene.snapshot().birds().getFirst().position());
        List<SceneSnapshot.Segment> mutable = new ArrayList<>(retained.trails().getFirst().segments());
        SceneSnapshot.Trail copied = new SceneSnapshot.Trail(99, mutable);
        mutable.clear(); assertFalse(copied.segments().isEmpty());
    }

    @Test void biomePreferencesCrossfadeOverThirtySeconds() {
        SceneManager scene = new SceneManager(1);
        scene.tick(DAY, QUIET);
        Observation coast = observation(DAY.camera(), BiomeKind.COAST, .1, 0, 0, true, true);
        ticks(scene, 300, coast, QUIET);
        assertEquals(.5, scene.biomeWeight(BiomeKind.COAST), 1e-9);
        assertEquals(.5, scene.biomeWeight(BiomeKind.PLAINS), 1e-9);
        ticks(scene, 300, coast, QUIET);
        assertEquals(1, scene.biomeWeight(BiomeKind.COAST), 1e-9);
        assertEquals(0, scene.biomeWeight(BiomeKind.PLAINS), 1e-9);
    }

    @Test void undergroundStormAndOtherDimensionsNeverScheduleScenery() {
        List<Observation> ineligible = List.of(
                observation(DAY.camera(), BiomeKind.PLAINS, .1, 0, 0, true, false),
                observation(DAY.camera(), BiomeKind.PLAINS, .1, 1, 1, true, true),
                observation(DAY.camera(), BiomeKind.PLAINS, .1, 0, 0, false, true));
        for (Observation condition : ineligible) {
            SceneManager scene = new SceneManager(3);
            for (int tick = 0; tick < 10_000; tick++) {
                scene.tick(condition, withPerformance(SceneSettings.Performance.HIGH));
                assertEmpty(scene.snapshot());
            }
        }
    }

    @Test void naturalBirdsPreferDayAndMeteorsRequireClearNight() {
        SceneManager day = new SceneManager(10), night = new SceneManager(10), rain = new SceneManager(10);
        Observation wetNight = observation(NIGHT.camera(), BiomeKind.PLAINS, .75, .8f, 0, true, true);
        boolean sawBirds = false, sawMeteors = false;
        for (int tick = 0; tick < 12_000; tick++) {
            day.tick(DAY, SceneSettings.defaults()); night.tick(NIGHT, SceneSettings.defaults()); rain.tick(wetNight, SceneSettings.defaults());
            sawBirds |= !day.snapshot().birds().isEmpty(); sawMeteors |= !night.snapshot().meteors().isEmpty();
            assertTrue(day.snapshot().meteors().isEmpty()); assertTrue(night.snapshot().birds().isEmpty());
            assertTrue(rain.snapshot().meteors().isEmpty()); assertTrue(rain.snapshot().trails().isEmpty());
        }
        assertTrue(sawBirds); assertTrue(sawMeteors);
    }

    @Test void everydayBecomesVisiblyBusyNaturallyWithoutNeedingPreviewCommands() {
        for (BiomeKind biome : BiomeKind.values()) for (int seed = 0; seed < 12; seed++) {
            SceneManager scene = new SceneManager(seed);
            Observation daylight = observation(DAY.camera(), biome, .1, 0, 0, true, true);
            int firstBird = 0, firstTrail = 0, visibleFrames = 0, severalGroups = 0;
            boolean migration = false;
            for (int tick = 1; tick <= 3_600; tick++) {
                scene.tick(daylight, SceneSettings.defaults());
                SceneSnapshot frame = scene.snapshot();
                long visibleGroups = frame.birds().stream().filter(bird -> bird.alpha() > .1)
                        .map(bird -> bird.id() / 64).distinct().count();
                if (firstBird == 0 && visibleGroups > 0) firstBird = tick;
                if (firstTrail == 0 && frame.trails().stream().flatMap(trail -> trail.segments().stream())
                        .anyMatch(segment -> segment.alpha() > .05)) firstTrail = tick;
                migration |= frame.birds().stream().anyMatch(bird -> bird.type() == BirdType.MIGRATING);
                if (tick > 400) {
                    if (visibleGroups > 0) visibleFrames++;
                    if (visibleGroups >= 2) severalGroups++;
                }
            }
            String condition = biome + " / seed " + seed;
            assertTrue(firstBird > 0 && firstBird <= 100, condition + ": visible birds within five seconds");
            assertTrue(firstTrail > 0 && firstTrail <= 400, condition + ": clear-day contrail within twenty seconds");
            assertTrue(visibleFrames > 3_200 * .9, condition + ": sustained visible daytime activity");
            assertTrue(severalGroups > 3_200 * .8, condition + ": several groups after the initial arrivals");
            assertTrue(migration, condition + ": regular flocks must not starve the migration slot");
        }
    }

    @Test void firstClearNightEventArrivesWithinTwentySecondsAcrossSeedsAndBiomes() {
        for (BiomeKind biome : BiomeKind.values()) for (int seed = 0; seed < 16; seed++) {
            SceneManager scene = new SceneManager(seed);
            Observation night = observation(NIGHT.camera(), biome, .75, 0, 0, true, true);
            boolean visible = false;
            for (int tick = 0; tick < 400; tick++) {
                scene.tick(night, SceneSettings.defaults());
                visible |= scene.snapshot().meteors().stream().anyMatch(meteor -> meteor.alpha() > .1)
                        || scene.snapshot().auroras().stream().anyMatch(aurora -> aurora.alpha() > .1);
            }
            assertTrue(visible, biome + " / seed " + seed);
        }
    }

    @Test void emergingFromCoverStartsStaggeredFreshArrivalsInsteadOfAnOldLongCooldown() {
        Observation covered = observation(DAY.camera(), BiomeKind.PLAINS, .1, 0, 0, true, false);
        for (int seed = 0; seed < 24; seed++) {
            SceneManager scene = new SceneManager(seed);
            ticks(scene, 2_000 + seed * 17, covered, SceneSettings.defaults());
            ticks(scene, 20, DAY, SceneSettings.defaults());
            assertTrue(scene.snapshot().birds().isEmpty(), "No overdue burst on leaving cover");
            ticks(scene, 80, DAY, SceneSettings.defaults());
            assertTrue(scene.snapshot().birds().stream().anyMatch(bird -> bird.alpha() > .1),
                    "A fresh visible flock within five seconds / seed " + seed);
            assertTrue(scene.snapshot().birds().stream().map(bird -> bird.id() / 64).distinct().count() <= 1);
        }
    }

    @Test void patchyTreeCanopyPreservesArrivalProgressWithoutSpawningUnderCover() {
        Observation covered = observation(DAY.camera(), BiomeKind.FOREST, .1, 0, 0, true, false);
        Observation clearing = observation(DAY.camera(), BiomeKind.FOREST, .1, 0, 0, true, true);
        for (int seed = 0; seed < 24; seed++) {
            SceneManager scene = new SceneManager(seed);
            boolean birdsSeen = false, trailSeen = false;
            Set<Long> previousBirds = Set.of(), previousTrails = Set.of();
            for (int tick = 0; tick < 1_200; tick++) {
                boolean open = tick % 40 < 20;
                scene.tick(open ? clearing : covered, SceneSettings.defaults());
                SceneSnapshot frame = scene.snapshot();
                Set<Long> birds = frame.birds().stream().map(SceneSnapshot.Bird::id)
                        .collect(java.util.stream.Collectors.toSet());
                Set<Long> trails = frame.trails().stream().map(SceneSnapshot.Trail::id)
                        .collect(java.util.stream.Collectors.toSet());
                if (!open) {
                    assertTrue(previousBirds.containsAll(birds), "New bird spawned beneath a canopy");
                    assertTrue(previousTrails.containsAll(trails), "New aircraft route spawned beneath a canopy");
                }
                birdsSeen |= frame.birds().stream().anyMatch(bird -> bird.alpha() > .1);
                trailSeen |= frame.trails().stream().flatMap(trail -> trail.segments().stream())
                        .anyMatch(segment -> segment.alpha() > .05);
                previousBirds = birds; previousTrails = trails;
            }
            assertTrue(birdsSeen, "Patchy canopy starved daytime birds / seed " + seed);
            assertTrue(trailSeen, "Patchy canopy starved clear-day contrails / seed " + seed);
        }
    }

    @Test void patchyNightCanopyAllowsMeteorsWithinFortySecondsWithoutCoveredSpawns() {
        Observation covered = observation(NIGHT.camera(), BiomeKind.FOREST, .75, 0, 0, true, false);
        Observation clearing = observation(NIGHT.camera(), BiomeKind.FOREST, .75, 0, 0, true, true);
        for (int seed = 0; seed < 24; seed++) {
            SceneManager scene = new SceneManager(seed);
            boolean seen = false;
            Set<Long> previousMeteors = Set.of();
            for (int tick = 0; tick < 800; tick++) {
                boolean open = tick % 40 < 20;
                scene.tick(open ? clearing : covered, SceneSettings.defaults());
                Set<Long> meteors = scene.snapshot().meteors().stream().map(SceneSnapshot.Meteor::id)
                        .collect(java.util.stream.Collectors.toSet());
                if (!open) assertTrue(previousMeteors.containsAll(meteors), "New meteor spawned beneath a canopy");
                seen |= scene.snapshot().meteors().stream().anyMatch(meteor -> meteor.alpha() > .1);
                previousMeteors = meteors;
            }
            assertTrue(seen, "Patchy canopy starved clear-night meteors / seed " + seed);
        }
    }

    @Test void nightfallAndEnablingActivityDoNotInheritAnInvisibleDaytimeWait() {
        SceneSettings celestialOnly = new SceneSettings(false, false, false, true, 1, 0, 0, 1, 0,
                SceneSettings.Performance.BALANCED);
        for (int seed = 0; seed < 16; seed++) {
            SceneManager dawn = new SceneManager(seed), enabled = new SceneManager(seed);
            ticks(dawn, 800 + seed * 11, DAY, celestialOnly);
            ticks(enabled, 800 + seed * 11, NIGHT, QUIET);
            boolean nightfallMeteor = false, enabledMeteor = false;
            for (int tick = 0; tick < 400; tick++) {
                dawn.tick(NIGHT, celestialOnly); enabled.tick(NIGHT, celestialOnly);
                nightfallMeteor |= dawn.snapshot().meteors().stream().anyMatch(meteor -> meteor.alpha() > .1);
                enabledMeteor |= enabled.snapshot().meteors().stream().anyMatch(meteor -> meteor.alpha() > .1);
            }
            assertTrue(nightfallMeteor, "Nightfall / seed " + seed);
            assertTrue(enabledMeteor, "Enabling activity / seed " + seed);
        }
    }

    @Test void noOverdueBurstWhenReturningToOpenSky() {
        SceneManager scene = new SceneManager(22);
        Observation covered = observation(DAY.camera(), BiomeKind.PLAINS, .1, 0, 0, true, false);
        ticks(scene, 30_000, covered, SceneSettings.defaults());
        ticks(scene, 20, DAY, SceneSettings.defaults());
        assertTrue(scene.snapshot().birds().stream().map(bird -> bird.id() / 64).distinct().count() <= 1);
    }

    @Test void allPresetsStayBoundedDuringLongMaximumActivitySession() {
        for (SceneSettings.Performance preset : SceneSettings.Performance.values()) {
            SceneManager scene = new SceneManager(123);
            SceneSettings settings = withPerformance(preset);
            for (int tick = 0; tick < 36_000; tick++) {
                scene.tick(tick % 12_000 < 8_000 ? DAY : NIGHT, settings);
                SceneSnapshot frame = scene.snapshot();
                assertTrue(frame.birds().size() <= preset.maxBirds());
                assertTrue(frame.birds().stream().map(bird -> bird.id() / 64).distinct().count() <= preset.maxGroups());
                assertTrue(frame.trails().size() <= preset.maxTrails());
                assertTrue(frame.trails().stream().allMatch(trail -> trail.segments().size() <= preset.maxSegments()));
                assertTrue(frame.meteors().size() <= 6);
            }
        }
    }

    @Test void loweringPresetImmediatelyReclaimsExcessObjects() {
        SceneManager scene = new SceneManager(9);
        for (int i = 0; i < 3; i++) scene.preview(PreviewType.FLOCK, DAY, withPerformance(SceneSettings.Performance.HIGH));
        assertTrue(scene.snapshot().birds().size() > 12);
        scene.tick(DAY, withPerformance(SceneSettings.Performance.LOW));
        assertTrue(scene.snapshot().birds().size() <= 12);
        assertTrue(scene.snapshot().birds().stream().map(bird -> bird.id() / 64).distinct().count() <= 1);
    }

    @Test void contrailsDriftWidenAndSurviveAircraftDepartureBeforeExpiring() {
        SceneManager scene = new SceneManager(2);
        scene.preview(PreviewType.CONTRAIL, DAY, QUIET);
        SceneSnapshot.Segment start = scene.snapshot().trails().getFirst().segments().getFirst();
        ticks(scene, 100, DAY, QUIET);
        SceneSnapshot.Segment aged = scene.snapshot().trails().getFirst().segments().getFirst();
        assertTrue(aged.width() > start.width()); assertNotEquals(start.position(), aged.position());
        assertNotEquals(aged.previous(), aged.position());
        ticks(scene, 900, DAY, QUIET);
        assertTrue(scene.snapshot().aircraft().isEmpty()); assertFalse(scene.snapshot().trails().isEmpty());
        ticks(scene, 3700, DAY, QUIET);
        assertTrue(scene.snapshot().trails().isEmpty());
    }

    @Test void lingeringTrailsKeepTheirAllocationSlot() {
        SceneManager scene = new SceneManager(2);
        SceneSettings lowQuiet = new SceneSettings(true, true, true, true, 0, 1, 1, 1, .12, SceneSettings.Performance.LOW);
        scene.preview(PreviewType.CONTRAIL, DAY, lowQuiet);
        long trailId = scene.snapshot().trails().getFirst().id();
        ticks(scene, 1000, DAY, lowQuiet);
        scene.preview(PreviewType.CONTRAIL, DAY, lowQuiet);
        assertEquals(1, scene.snapshot().trails().size()); assertEquals(trailId, scene.snapshot().trails().getFirst().id());
        assertTrue(scene.snapshot().aircraft().isEmpty());
    }

    @Test void hidingAircraftDoesNotAffectTrailGeneration() {
        SceneSettings hidden = new SceneSettings(true, true, false, true, 0, 1, 1, 1, .12, SceneSettings.Performance.BALANCED);
        SceneManager visible = new SceneManager(14), invisible = new SceneManager(14);
        visible.preview(PreviewType.CONTRAIL, DAY, QUIET); invisible.preview(PreviewType.CONTRAIL, DAY, hidden);
        ticks(visible, 200, DAY, QUIET); ticks(invisible, 200, DAY, hidden);
        assertEquals(visible.snapshot().trails(), invisible.snapshot().trails());
        assertFalse(visible.snapshot().aircraft().isEmpty()); assertTrue(invisible.snapshot().aircraft().isEmpty());
    }

    @Test void rareEventsCannotOverlap() {
        SceneManager scene = new SceneManager(15);
        scene.preview(PreviewType.MIGRATION, DAY, QUIET);
        scene.preview(PreviewType.CONTRAIL, DAY, QUIET);
        scene.preview(PreviewType.METEOR, NIGHT, QUIET);
        assertFalse(scene.snapshot().birds().isEmpty()); assertTrue(scene.snapshot().trails().isEmpty());
        assertTrue(scene.snapshot().meteors().isEmpty());
        scene.clear(); scene.preview(PreviewType.CONTRAIL, DAY, QUIET); scene.preview(PreviewType.METEOR_SHOWER, NIGHT, QUIET);
        assertTrue(scene.snapshot().meteors().isEmpty());
    }

    @Test void individualWingsAndAllFourBehaviorsAreDistinctAndFinite() {
        for (PreviewType type : List.of(PreviewType.FLOCK, PreviewType.GULLS, PreviewType.RAPTOR, PreviewType.MIGRATION)) {
            SceneManager scene = new SceneManager(44);
            scene.preview(type, DAY, QUIET); ticks(scene, 80, DAY, QUIET);
            assertFalse(scene.snapshot().birds().isEmpty());
            assertTrue(scene.snapshot().birds().stream().allMatch(bird -> bird.position().isFinite() && Float.isFinite(bird.yaw()) && bird.alpha() > 0));
            if (type != PreviewType.RAPTOR) assertTrue(scene.snapshot().birds().stream().map(SceneSnapshot.Bird::wingAngle).distinct().count() > 1);
        }
    }

    @Test void pauseAndResumeDoNotAccumulateTimeOrSound() {
        SceneManager scene = new SceneManager(8);
        scene.preview(PreviewType.FLOCK, DAY, QUIET); ticks(scene, 40, DAY, QUIET);
        SceneSnapshot before = scene.snapshot(); scene.setFrozen(true);
        scene.tick(DAY, QUIET);
        SceneSnapshot frozen = scene.snapshot();
        ticks(scene, 599, DAY, QUIET); assertEquals(frozen, scene.snapshot());
        assertEquals(before.timeSeconds(), frozen.timeSeconds());
        assertEquals(before.birds().getFirst().position(), frozen.birds().getFirst().position());
        assertTrue(frozen.sounds().isEmpty());
        scene.setFrozen(false); scene.tick(DAY, QUIET);
        assertEquals(before.timeSeconds() + .05, scene.snapshot().timeSeconds(), 1e-9);
        assertNotEquals(before.birds().getFirst().position(), scene.snapshot().birds().getFirst().position());
    }

    @Test void frozenSnapshotsCannotCycleThroughTheLastTickAtChangingFrameFractions() {
        SceneManager scene = new SceneManager(8);
        scene.preview(PreviewType.FLOCK, DAY, QUIET);
        scene.preview(PreviewType.CONTRAIL, DAY, QUIET);
        ticks(scene, 40, DAY, QUIET);
        scene.setFrozen(true); scene.tick(DAY, QUIET);
        for (var bird : scene.snapshot().birds()) assertEquals(bird.position(), bird.previous());
        for (var plane : scene.snapshot().aircraft()) assertEquals(plane.position(), plane.previous());
        for (var trail : scene.snapshot().trails()) for (var segment : trail.segments()) {
            assertEquals(segment.position(), segment.previous());
        }
        scene.clear(); scene.setFrozen(false);
        scene.preview(PreviewType.METEOR, NIGHT, QUIET); ticks(scene, 3, NIGHT, QUIET);
        scene.setFrozen(true); scene.tick(NIGHT, QUIET);
        assertFalse(scene.snapshot().meteors().isEmpty());
        for (var meteor : scene.snapshot().meteors()) assertEquals(meteor.position(), meteor.previous());
    }

    @Test void clearDimensionChangeAndTeleportDiscardAllScenery() {
        for (int cause = 0; cause < 3; cause++) {
            SceneManager scene = new SceneManager(1);
            scene.preview(PreviewType.FLOCK, DAY, QUIET); scene.preview(PreviewType.CONTRAIL, DAY, QUIET);
            scene.preview(PreviewType.RAINBOW, DAY, QUIET); scene.preview(PreviewType.AURORA, NIGHT, QUIET);
            if (cause == 0) scene.clear();
            if (cause == 1) scene.tick(observation(DAY.camera(), BiomeKind.OTHER, .1, 0, 0, false, true), QUIET);
            if (cause == 2) scene.tick(observation(new Vec3d(3000, 70, 0), BiomeKind.PLAINS, .1, 0, 0, true, true), QUIET);
            assertEmpty(scene.snapshot());
        }
    }

    @Test void distantWorldCoordinatesPreserveSubBlockMotion() {
        SceneManager scene = new SceneManager(11);
        Observation distant = observation(new Vec3d(29_000_000, 70, -29_000_000), BiomeKind.PLAINS, .1, 0, 0, true, true);
        scene.preview(PreviewType.FLOCK, distant, QUIET); scene.tick(distant, QUIET);
        SceneSnapshot.Bird bird = scene.snapshot().birds().getFirst();
        assertTrue(bird.position().distanceTo(bird.previous()) > .01);
        assertTrue(bird.position().distanceTo(bird.previous()) < 1);
        assertTrue(bird.position().isFinite());
    }

    @Test void meteorsAreSilentAndDistantMigrationDoesNotCall() {
        SceneManager scene = new SceneManager(4);
        scene.preview(PreviewType.MIGRATION, DAY, QUIET);
        for (int i = 0; i < 1600; i++) { scene.tick(DAY, QUIET); assertTrue(scene.snapshot().sounds().isEmpty()); }
        scene.preview(PreviewType.METEOR_SHOWER, NIGHT, QUIET);
        for (int i = 0; i < 400; i++) { scene.tick(NIGHT, QUIET); assertTrue(scene.snapshot().sounds().isEmpty()); }
    }

    @Test void meteorShowersProduceSpacedBoundedStreaksAndStop() {
        SceneManager scene = new SceneManager(98);
        scene.preview(PreviewType.METEOR_SHOWER, NIGHT, QUIET);
        // Preview is deterministic even when overall scheduling is disabled.
        SceneSettings enabled = new SceneSettings(false, false, false, true, 1, 0, 0, 0, 0, SceneSettings.Performance.BALANCED);
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < 450; i++) {
            scene.tick(NIGHT, enabled);
            assertTrue(scene.snapshot().meteors().size() <= 6);
            scene.snapshot().meteors().forEach(meteor -> seen.add(meteor.id()));
        }
        assertTrue(seen.size() > 10); assertTrue(scene.snapshot().meteors().isEmpty());
    }

    @Test void rainbowNeedsClearingRainAndDaylightAndStaysWorldAnchored() {
        SceneManager scene = new SceneManager(19);
        scene.tick(observation(DAY.camera(), BiomeKind.PLAINS, .1, .6f, 0, true, true), SceneSettings.defaults());
        scene.tick(DAY, SceneSettings.defaults()); assertEquals(1, scene.snapshot().rainbows().size());
        Vec3d center = scene.snapshot().rainbows().getFirst().center();
        ticks(scene, 160, observation(new Vec3d(20, 70, 20), BiomeKind.PLAINS, .1, 0, 0, true, true), QUIET);
        assertEquals(center, scene.snapshot().rainbows().getFirst().center()); assertTrue(scene.snapshot().rainbows().getFirst().alpha() > 0);
        SceneManager night = new SceneManager(19);
        night.tick(observation(NIGHT.camera(), BiomeKind.PLAINS, .75, .6f, 0, true, true), SceneSettings.defaults());
        night.tick(NIGHT, SceneSettings.defaults()); assertTrue(night.snapshot().rainbows().isEmpty());
        ticks(scene, 1800, DAY, QUIET); assertTrue(scene.snapshot().rainbows().isEmpty());
    }

    @Test void aurorasAnimateAtNightAndRespectAtmosphereToggle() {
        SceneManager scene = new SceneManager(21);
        scene.preview(PreviewType.AURORA, NIGHT, QUIET); ticks(scene, 260, NIGHT, QUIET);
        SceneSnapshot.Aurora before = scene.snapshot().auroras().getFirst(); assertTrue(before.alpha() > 0);
        ticks(scene, 40, NIGHT, QUIET);
        SceneSnapshot.Aurora after = scene.snapshot().auroras().getFirst();
        assertEquals(before.center(), after.center()); assertNotEquals(before.phase(), after.phase());
        scene.setAtmosphere(false, false, false); scene.tick(NIGHT, QUIET);
        assertTrue(scene.snapshot().auroras().isEmpty());
        scene.preview(PreviewType.AURORA, NIGHT, QUIET); scene.preview(PreviewType.RAINBOW, DAY, QUIET);
        scene.preview(PreviewType.METEOR_SHOWER, NIGHT, QUIET); assertEmpty(scene.snapshot());
    }

    @Test void naturalAurorasAreLimitedToClearColdNights() {
        SceneManager cold = new SceneManager(32), warm = new SceneManager(32);
        Observation polar = observation(NIGHT.camera(), BiomeKind.COLD, .75, 0, 0, true, true);
        SceneSettings settings = new SceneSettings(false, false, false, false, 2, 0, 0, 2, 0, SceneSettings.Performance.LOW);
        boolean seen = false;
        for (int i = 0; i < 36_000; i++) {
            cold.tick(polar, settings); warm.tick(NIGHT, settings);
            seen |= !cold.snapshot().auroras().isEmpty();
            assertTrue(warm.snapshot().auroras().isEmpty()); assertTrue(cold.snapshot().auroras().size() <= 1);
        }
        assertTrue(seen);
    }

    @Test void lowRenderDistanceDoesNotReserveInvisibleHighAltitudeEvents() {
        Observation shortView = new Observation(DAY.camera(), BiomeKind.PLAINS, .1, 0, 0, true, true, 64, 64);
        SceneManager scene = new SceneManager(6);
        scene.preview(PreviewType.CONTRAIL, shortView, QUIET);
        scene.preview(PreviewType.METEOR_SHOWER, shortView, QUIET);
        scene.preview(PreviewType.AURORA, shortView, QUIET);
        assertEmpty(scene.snapshot());
        // A rejected invisible event must not block the next event when the view distance improves.
        scene.preview(PreviewType.CONTRAIL, DAY, QUIET);
        assertEquals(1, scene.snapshot().trails().size());
        Observation mountain = new Observation(new Vec3d(0, 260, 0), BiomeKind.MOUNTAIN, .1, 0, 0, true, true, 256, 128);
        SceneManager mountainScene = new SceneManager(6);
        mountainScene.preview(PreviewType.CONTRAIL, mountain, QUIET); ticks(mountainScene, 80, mountain, QUIET);
        assertTrue(mountainScene.snapshot().trails().getFirst().segments().stream().anyMatch(segment -> segment.alpha() > .05));
    }

    @Test void highAltitudeCameraDoesNotCreateAnInvisibleGroundLevelRainbow() {
        SceneManager scene = new SceneManager(9);
        Observation flying = new Observation(new Vec3d(0, 500, 0), BiomeKind.PLAINS, .1, 0, 0, true, true, 64, 128);
        scene.preview(PreviewType.RAINBOW, flying, QUIET);
        assertTrue(scene.snapshot().rainbows().isEmpty());
        scene.preview(PreviewType.FLOCK, flying, QUIET); ticks(scene, 80, flying, QUIET);
        assertFalse(scene.snapshot().birds().isEmpty());
        assertTrue(scene.snapshot().birds().stream().allMatch(bird -> bird.position().y() > flying.camera().y()));
    }

    @Test void twilightVisibilityIsContinuousAndNightTrailsAreDim() {
        SceneManager scene = new SceneManager(16);
        scene.preview(PreviewType.CONTRAIL, DAY, QUIET); scene.preview(PreviewType.RAINBOW, DAY, QUIET);
        ticks(scene, 200, DAY, QUIET); scene.setFrozen(true);
        double daytimeTrail = scene.snapshot().trails().getFirst().segments().getFirst().alpha();
        scene.tick(NIGHT, QUIET);
        assertTrue(scene.snapshot().trails().getFirst().segments().getFirst().alpha() < daytimeTrail * .1);
        scene.tick(observation(DAY.camera(), BiomeKind.PLAINS, .4999, 0, 0, true, true), QUIET);
        float beforeSunset = scene.snapshot().rainbows().getFirst().alpha();
        scene.tick(observation(DAY.camera(), BiomeKind.PLAINS, .5001, 0, 0, true, true), QUIET);
        float afterSunset = scene.snapshot().rainbows().getFirst().alpha();
        assertTrue(beforeSunset > 0 && afterSunset > 0);
        assertEquals(beforeSunset, afterSunset, beforeSunset * .02,
                "The brighter bow must still cross sunset without a visibility step");
    }

    @Test void showerRadiantDoesNotFollowCameraAndStopsAtDawn() {
        SceneSettings enabled = new SceneSettings(false, false, false, true, 1, 0, 0, 0, 0, SceneSettings.Performance.BALANCED);
        SceneManager stationary = new SceneManager(31), moving = new SceneManager(31);
        stationary.preview(PreviewType.METEOR_SHOWER, NIGHT, enabled); moving.preview(PreviewType.METEOR_SHOWER, NIGHT, enabled);
        Observation moved = observation(new Vec3d(45, 70, -32), BiomeKind.PLAINS, .75, 0, 0, true, true);
        for (int tick = 0; tick < 200; tick++) {
            stationary.tick(NIGHT, enabled); moving.tick(moved, enabled);
            assertEquals(stationary.snapshot().meteors().stream().map(SceneSnapshot.Meteor::position).toList(),
                    moving.snapshot().meteors().stream().map(SceneSnapshot.Meteor::position).toList());
        }
        Set<Long> existing = new HashSet<>(); stationary.snapshot().meteors().forEach(meteor -> existing.add(meteor.id()));
        for (int tick = 0; tick < 60; tick++) {
            stationary.tick(DAY, enabled);
            assertTrue(stationary.snapshot().meteors().stream().allMatch(meteor -> existing.contains(meteor.id())));
        }
        assertTrue(stationary.snapshot().meteors().isEmpty());
    }

    @Test void stormsHideExistingCelestialEffectsWithoutMovingThem() {
        SceneManager scene = new SceneManager(40);
        scene.preview(PreviewType.AURORA, NIGHT, QUIET); ticks(scene, 300, NIGHT, QUIET); scene.setFrozen(true);
        Vec3d center = scene.snapshot().auroras().getFirst().center();
        Observation storm = observation(NIGHT.camera(), BiomeKind.COLD, .75, 1, 1, true, true);
        scene.tick(storm, QUIET);
        assertEquals(0, scene.snapshot().auroras().getFirst().alpha());
        assertEquals(center, scene.snapshot().auroras().getFirst().center());
    }

    private static void assertEmpty(SceneSnapshot snapshot) {
        assertTrue(snapshot.birds().isEmpty()); assertTrue(snapshot.trails().isEmpty());
        assertTrue(snapshot.aircraft().isEmpty()); assertTrue(snapshot.meteors().isEmpty());
        assertTrue(snapshot.sounds().isEmpty()); assertTrue(snapshot.rainbows().isEmpty());
        assertTrue(snapshot.auroras().isEmpty());
    }
}
