package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnvironmentMathTest {
    @Test void surfRequiresBothBroadFetchAndLateralWater() {
        assertEquals(1, EnvironmentMath.probeWaveBody((offshore, lateral) ->
                offshore < 48 && Math.abs(lateral) < 24 ? 1 : 0));
        assertEquals(0, EnvironmentMath.probeWaveBody((offshore, lateral) ->
                offshore < 9 && Math.abs(lateral) < 5 ? 1 : 0));
        assertEquals(0, EnvironmentMath.probeWaveBody((offshore, lateral) ->
                offshore < 48 && Math.abs(lateral) <= 1 ? 1 : 0));
        assertEquals(0, EnvironmentMath.probeWaveBody((offshore, lateral) ->
                offshore < 24 && Math.abs(lateral) < 48 ? 1 : 0));
    }
    @Test void surfProbeUsesClientUnknownAsUnknownAndHasFixedReadBound() {
        int[] calls = {0};
        assertEquals(1, EnvironmentMath.probeWaveBody((x, z) -> { calls[0]++; return 1; }));
        assertEquals(EnvironmentMath.WAVE_BODY_SAMPLES, calls[0]);
        assertEquals(-1, EnvironmentMath.probeWaveBody((x, z) -> x >= 22 ? -1 : 1));
    }
    @Test void changedWaterWitnessRejectsPreviouslyEligibleBody() {
        int[] blocked = {-1};
        assertEquals(1, EnvironmentMath.probeWaveBody((x, z) -> x == blocked[0] ? 0 : 1));
        blocked[0] = 16;
        assertEquals(0, EnvironmentMath.probeWaveBody((x, z) -> x == blocked[0] ? 0 : 1));
    }
    @Test void nearbyDamCannotBeSkippedBySpacedOpenWaterSamples() {
        assertEquals(0, EnvironmentMath.probeWaveBody((x, z) -> x == 2 ? 0 : 1));
        assertEquals(0, EnvironmentMath.probeWaveBody((x, z) -> x == 13 ? 0 : 1));
    }
    @Test void sharedWindBendsSurfWithoutReversingItsRoute() {
        Vec3d shore = new Vec3d(-1, 0, 0);
        Vec3d left = EnvironmentMath.waveDirection(shore, new Vec3d(0, 0, -100));
        Vec3d right = EnvironmentMath.waveDirection(shore, new Vec3d(0, 0, 100));
        assertTrue(left.z() < 0 && right.z() > 0);
        assertTrue(left.x() < -.98 && right.x() < -.98);
        assertEquals(1, left.length(), 1e-12);
        assertEquals(shore, EnvironmentMath.waveDirection(shore, Vec3d.ZERO));
    }
    @Test void stalledMothNeverProducesNan() {
        Vec3d result = EnvironmentMath.flutterVelocity(Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO);
        assertTrue(result.isFinite());
        assertTrue(result.length() >= .018 && result.length() <= .065);
    }
    @Test void flutterSteeringAttractsOutsideOrbitAndRepelsInside() {
        assertTrue(EnvironmentMath.flutterVelocity(new Vec3d(3, 0, 0), Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO).x() < 0);
        assertTrue(EnvironmentMath.flutterVelocity(new Vec3d(.2, 0, 0), Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO).x() > 0);
    }
    @Test void flutterVelocityStaysBoundedForLongRuns() {
        Vec3d position = new Vec3d(2, 1, 0), velocity = Vec3d.ZERO;
        for (int i = 0; i < 20_000; i++) {
            velocity = EnvironmentMath.flutterVelocity(position, Vec3d.ZERO, velocity, new Vec3d(Math.sin(i), Math.cos(i * .3), Math.sin(i * .7)));
            assertTrue(velocity.isFinite());
            assertTrue(velocity.length() <= .065000001);
            position = position.add(velocity);
        }
        assertTrue(position.length() < 4);
    }
    @Test void surfSlowsBouncesThenReturnsToWater() {
        double speed = .055;
        for (int age = 1; age <= 10; age++) speed = EnvironmentMath.washSpeed(speed, age);
        assertTrue(speed > 0 && speed < .02);
        assertTrue(EnvironmentMath.washSpeed(speed, 12) > speed);
        assertTrue(EnvironmentMath.washSpeed(speed, 32) < 0);
        assertEquals(-.018, EnvironmentMath.washSpeed(speed, 80), 1e-10);
    }
    @Test void transientEnvelopeIsBoundedAndExpires() {
        assertEquals(0, EnvironmentMath.envelope(-1, 100, 20));
        assertEquals(0, EnvironmentMath.envelope(100, 100, 20));
        assertEquals(1, EnvironmentMath.envelope(50, 100, 20));
        for (int age = 0; age < 100; age++) assertTrue(EnvironmentMath.envelope(age, 100, 20) > 0 && EnvironmentMath.envelope(age, 100, 20) <= 1);
    }
    @Test void fireflyWanderRemainsWorldAnchoredAndContinuous() {
        Vec3d anchor = new Vec3d(29_000_000, 67, -29_000_000);
        Vec3d previous = EnvironmentMath.glowPosition(anchor, .8, 0);
        for (int age = 1; age < 320; age++) {
            Vec3d next = EnvironmentMath.glowPosition(anchor, .8, age);
            assertTrue(next.isFinite());
            assertTrue(next.distanceTo(anchor) < 1.1);
            assertTrue(next.distanceTo(previous) < .03);
            previous = next;
        }
    }
}
