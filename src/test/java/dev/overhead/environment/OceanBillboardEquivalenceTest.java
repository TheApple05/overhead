package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

class OceanBillboardEquivalenceTest {
    @Test void finalCornersKeepLegacyBitsAcrossPolesLargeOriginsAndDegenerateInputs() {
        var centers = List.of(Vec3d.ZERO, new Vec3d(-0.0, 0.0, -0.0), new Vec3d(.5, 62.5, .5),
                new Vec3d(29_999_999.5, -64, -29_999_999.5), new Vec3d(-29_999_999.5, 320, 29_999_999.5));
        var offsets = List.of(Vec3d.ZERO, new Vec3d(1, 0, 0), new Vec3d(-1, 0, 0),
                new Vec3d(0, 1, 0), new Vec3d(0, -1, 0), new Vec3d(0, 0, 1), new Vec3d(0, 0, -1),
                new Vec3d(1e-11, -1e-11, 0), new Vec3d(1e-9, 0, 1e-9), new Vec3d(3, 7, -5));
        double[] radii = {0, -0.0, .003, .33, -1, Double.MIN_VALUE, Double.MAX_VALUE, Double.NaN};
        for (Vec3d center : centers) for (Vec3d offset : offsets) for (double radius : radii)
            equivalent(center, center.add(offset), radius);
        var random = new SplittableRandom(0x0cea90L);
        for (int i = 0; i < 2_000; i++) {
            Vec3d center = new Vec3d(random.nextDouble(-30_000_000, 30_000_000), random.nextDouble(-64, 320),
                    random.nextDouble(-30_000_000, 30_000_000));
            equivalent(center, center.add(random.nextDouble(-144, 144), random.nextDouble(-144, 144),
                    random.nextDouble(-144, 144)), random.nextDouble(.01, .7));
        }
        for (double value : new double[]{Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            equivalent(new Vec3d(value, 0, 0), new Vec3d(1, 2, 3), .33);
            equivalent(Vec3d.ZERO, new Vec3d(0, value, 0), .33);
        }
    }

    private static void equivalent(Vec3d center, Vec3d camera, double radius) {
        AmbientQuad expected = legacy(center, camera, radius);
        AmbientQuad actual = BioluminescentSwarm.billboard(center, camera, radius, 0x8f58ffda, AmbientQuad.Material.PLANKTON);
        var before = List.of(expected.a(), expected.b(), expected.c(), expected.d());
        var after = List.of(actual.a(), actual.b(), actual.c(), actual.d());
        for (int corner = 0; corner < 4; corner++) {
            Vec3d a = before.get(corner), b = after.get(corner);
            sameCoordinate(a.x(), b.x());
            sameCoordinate(a.y(), b.y());
            sameCoordinate(a.z(), b.z());
        }
        assertEquals(expected, actual);
        assertNull(actual.previous());
    }

    private static void sameCoordinate(double expected, double actual) {
        // Invalid-input arithmetic can produce either NaN sign after JIT compilation.
        // Every non-NaN value, including signed zero and infinities, still needs exact bits.
        if (Double.isNaN(expected)) assertTrue(Double.isNaN(actual));
        else assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
    }

    /** Frozen a07d992 vector construction, including its normalization/fallback rounding. */
    private static AmbientQuad legacy(Vec3d center, Vec3d camera, double radius) {
        Vec3d normal = camera.subtract(center).normalized();
        if (normal.lengthSquared() < 1e-10) normal = new Vec3d(0, 0, 1);
        Vec3d right = new Vec3d(normal.z(), 0, -normal.x()).normalized();
        if (right.lengthSquared() < 1e-10) right = new Vec3d(1, 0, 0);
        Vec3d up = new Vec3d(normal.y() * right.z(), normal.z() * right.x() - normal.x() * right.z(),
                -normal.y() * right.x()).normalized();
        right = right.multiply(radius); up = up.multiply(radius);
        return new AmbientQuad(center.subtract(right).subtract(up), center.add(right).subtract(up),
                center.add(right).add(up), center.subtract(right).add(up), 0x8f58ffda, true, false, AmbientQuad.Material.PLANKTON);
    }
}
