package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OceanFlowFieldTest {
    @Test void currentsAreFiniteHorizontalAndSmoothAcrossHabitatBoundaries() {
        Vec3d wind = new Vec3d(.7, 0, .25);
        for (double coordinate : new double[]{-29_000_000.5, -16.001, -.001, 0, 15.999, 29_000_000.5}) {
            Vec3d at = new Vec3d(coordinate, 62, -coordinate * .3);
            for (int tick = 0; tick < 36_000; tick += 107) {
                var flow = OceanFlowField.sample(at, tick, wind);
                assertTrue(flow.direction().isFinite());
                assertEquals(1, flow.direction().length(), 1e-12);
                assertEquals(0, flow.direction().y());
                assertTrue(flow.speed() >= .022 && flow.speed() <= .040);
                assertTrue(flow.direction().distanceTo(OceanFlowField.sample(at.add(.002, 0, 0), tick, wind).direction()) < .0001,
                        "Crossing a 16-block habitat edge must not snap the common current");
                assertTrue(flow.direction().distanceTo(OceanFlowField.sample(at, tick + 1, wind).direction()) < .002);
            }
        }
    }

    @Test void schoolCentroidsWanderWithoutLeavingOneBlockOrJumpingAtTargetChanges() {
        Vec3d home = new Vec3d(29_000_000.5, 62.5, -29_000_000.5);
        Vec3d wind = new Vec3d(.7, 0, .25);
        for (long id : new long[]{0, 1, -1, 0x7fffffff, Long.MIN_VALUE}) {
            Vec3d previous = OceanFlowField.schoolOffset(home, id, 0, 700, wind);
            assertEquals(Vec3d.ZERO, previous, "A new school fades into motion from its validated initial pose");
            double travelled = 0;
            for (int tick = 1; tick <= 36_000; tick++) {
                Vec3d offset = OceanFlowField.schoolOffset(home, id, tick, tick + 700, wind);
                assertTrue(offset.isFinite());
                assertEquals(0, offset.y());
                assertTrue(offset.length() <= .951, "A school centroid must remain inside its bounded home region");
                double step = offset.distanceTo(previous);
                assertTrue(step < .03, "Changing a wandering target must not teleport the school");
                travelled += step;
                previous = offset;
            }
            assertTrue(travelled > 30, "A bounded centroid should wander rather than settle at one fixed offset");
        }
    }

    @Test void flowAndSchoolTargetsAreDeterministicAndDoNotDependOnCameraState() {
        Vec3d home = new Vec3d(-81.5, 62.5, 120.5), wind = new Vec3d(.2, 0, -.4);
        for (int tick = 0; tick < 36_000; tick += 73) {
            assertEquals(OceanFlowField.sample(home, tick, wind), OceanFlowField.sample(home, tick, wind));
            assertEquals(OceanFlowField.schoolOffset(home, 813, tick, tick + 900, wind),
                    OceanFlowField.schoolOffset(home, 813, tick, tick + 900, wind));
        }
        assertNotEquals(OceanFlowField.schoolOffset(home, 813, 250, 1150, wind),
                OceanFlowField.schoolOffset(home, 814, 250, 1150, wind));
        assertNotEquals(OceanFlowField.sample(home, 600, wind), OceanFlowField.sample(home.add(80, 0, 80), 600, wind));
    }

    @Test void malformedOptionalInputsCannotProduceInvalidGeometry() {
        for (double time : new double[]{Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            var flow = OceanFlowField.sample(null, time, new Vec3d(Double.NaN, 0, 0));
            assertTrue(flow.direction().isFinite());
            assertEquals(1, flow.direction().length(), 1e-12);
            assertEquals(Vec3d.ZERO, OceanFlowField.schoolOffset(null, 0, time, time, null));
        }
    }
}
