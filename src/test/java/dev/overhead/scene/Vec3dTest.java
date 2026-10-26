package dev.overhead.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Vec3dTest {
    @Test void interpolationRetainsOriginalArithmeticAtWorldBoundariesAndExceptionalValues() {
        double[] values = {0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, .125, -.875,
                29_999_999.99, -29_999_999.99, Double.MAX_VALUE, -Double.MAX_VALUE,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN};
        double[] fractions = {-1, 0, -0.0, .125, .5, .999999999999, 1, 2,
                Double.POSITIVE_INFINITY, Double.NaN};
        for (int i = 0; i < values.length; i++) for (int j = 0; j < values.length; j++) {
            Vec3d from = new Vec3d(values[i], values[(i + 3) % values.length], values[(i + 7) % values.length]);
            Vec3d to = new Vec3d(values[j], values[(j + 5) % values.length], values[(j + 11) % values.length]);
            for (double fraction : fractions) {
                Vec3d expected = from.add(to.subtract(from).multiply(fraction));
                Vec3d actual = from.lerp(to, fraction);
                assertBits(expected.x(), actual.x());
                assertBits(expected.y(), actual.y());
                assertBits(expected.z(), actual.z());
            }
        }
        assertThrows(NullPointerException.class, () -> Vec3d.ZERO.lerp(null, 0));
    }

    private static void assertBits(double expected, double actual) {
        assertEquals(Double.doubleToLongBits(expected), Double.doubleToLongBits(actual));
    }
}
