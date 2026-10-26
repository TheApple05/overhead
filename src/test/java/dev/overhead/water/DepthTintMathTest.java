package dev.overhead.water;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DepthTintMathTest {
    @Test void shallowWaterAndDisabledIntensityPreserveTheExactOriginal() {
        for (int original : new int[]{0x003F76E4, 0xFF3F76E4, 0x805A8C70, 0xFFFFFFFF, 0}) {
            assertEquals(original, DepthTintMath.tint(original, 1, .35));
            assertEquals(original, DepthTintMath.tint(original, 2, .35));
            assertEquals(original, DepthTintMath.tint(original, 12, 0));
        }
    }

    @Test void deeperWaterDarkensMonotonicallyWithoutChangingAlpha() {
        int original = 0x7F3F76E4;
        int previous = 256;
        for (int depth = 0; depth <= 32; depth++) {
            int result = DepthTintMath.tint(original, depth, .35);
            assertEquals(0x7F, result >>> 24);
            int blue = result & 255;
            assertTrue(blue <= previous); previous = blue;
            assertTrue(((result >>> 16) & 255) <= 0x3F);
            assertTrue(((result >>> 8) & 255) <= 0x76);
        }
        assertEquals(DepthTintMath.tint(original, 12, .35), DepthTintMath.tint(original, 500, .35));
    }

    @Test void tintScalesChannelsTogetherRatherThanReplacingBiomeHue() {
        int result = DepthTintMath.tint(0xFF6496C8, 12, .5);
        assertEquals(0xFF324B64, result);
        assertEquals(0xFF000000, DepthTintMath.tint(0xFF6496C8, 12, 1));
        assertEquals(0xFF000000, DepthTintMath.tint(0xFF000000, 12, .35));
    }

    @Test void malformedInputsCannotCreateInvalidColorOrUnexpectedBrightness() {
        assertEquals(.35, DepthTintMath.normalizeStrength(Double.NaN));
        assertEquals(.35, DepthTintMath.normalizeStrength(Double.POSITIVE_INFINITY));
        assertEquals(0, DepthTintMath.normalizeStrength(-1));
        assertEquals(1, DepthTintMath.normalizeStrength(5));
        assertEquals(0xFF3F76E4, DepthTintMath.tint(0xFF3F76E4, Double.NaN, 1));
        assertEquals(0xFF3F76E4, DepthTintMath.tint(0xFF3F76E4, -3, 1));
    }

    @Test void columnScanStopsAtTheFirstBottomAndNeverReadsFurther() {
        List<Integer> reads = new ArrayList<>();
        int depth = DepthTintMath.columnDepth(64, -64, offset -> { reads.add(offset); return offset < 4; });
        assertEquals(4, depth);
        assertEquals(List.of(0, 1, 2, 3, 4), reads);
    }

    @Test void deepColumnsHaveAnExplicitReadBound() {
        AtomicInteger reads = new AtomicInteger();
        int depth = DepthTintMath.columnDepth(64, -64, offset -> { reads.incrementAndGet(); assertTrue(offset < 12); return true; });
        assertEquals(12, depth); assertEquals(12, reads.get());
    }

    @Test void worldBottomAndExtremeCoordinatesNeverUnderflowTheScan() {
        assertEquals(1, DepthTintMath.columnDepth(-64, -64, offset -> { assertEquals(0, offset); return true; }));
        assertEquals(0, DepthTintMath.columnDepth(-65, -64, offset -> { fail("Must not read beneath world bottom"); return true; }));
        assertEquals(12, DepthTintMath.columnDepth(Integer.MAX_VALUE, Integer.MIN_VALUE, offset -> true));
        assertEquals(1, DepthTintMath.columnDepth(Integer.MIN_VALUE, Integer.MIN_VALUE, offset -> { assertEquals(0, offset); return true; }));
    }

    @Test void smallSmoothingStencilPreservesFlatDepthAndSoftensDropoffs() {
        assertEquals(7, DepthTintMath.smoothDepth(7, 7, 7, 7, 7));
        assertEquals(6.5, DepthTintMath.smoothDepth(12, 1, 1, 1, 1));
        assertEquals(6.5, DepthTintMath.smoothDepth(1, 12, 12, 12, 12));
        assertEquals(0, DepthTintMath.smoothDepth(-1, Double.NaN, -2, Double.NEGATIVE_INFINITY, 0));
        assertEquals(12, DepthTintMath.smoothDepth(100, 100, 100, 100, 100));
    }
}
