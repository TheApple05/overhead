package dev.overhead.water;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NightOceanFogMathTest {
    private static final NightOceanFogMath.Color BLUE = new NightOceanFogMath.Color(.075, .075, 1);

    @Test void daylightAndDisabledDepthStrengthKeepTheOriginalColorAndDistance() {
        for (double time : new double[]{0, .1, .25, .5, 1}) {
            assertEquals(BLUE, NightOceanFogMath.color(BLUE, time, 8, .35, 0, 0));
            assertEquals(32, NightOceanFogMath.distanceEnd(32, time, .35));
        }
        assertEquals(BLUE, NightOceanFogMath.color(BLUE, .75, 8, 0, 0, 0));
        assertEquals(32, NightOceanFogMath.distanceEnd(32, .75, 0));
    }

    @Test void adaptedNightWaterBecomesReadableTealWithDarkerDepthAndWeather() {
        var shallow = NightOceanFogMath.color(BLUE, .75, 2, .35, 0, 0);
        var deep = NightOceanFogMath.color(BLUE, .75, 32, .35, 0, 0);
        var storm = NightOceanFogMath.color(BLUE, .75, 32, .35, 1, 1);
        assertTrue(shallow.blue() < .23 && shallow.green() > .12, "Default strength removes the saturated blue backdrop");
        assertTrue(deep.green() < shallow.green() && deep.blue() < shallow.blue());
        assertTrue(storm.green() < deep.green() && storm.blue() < deep.blue());
        for (var color : new NightOceanFogMath.Color[]{shallow, deep, storm}) {
            assertTrue(color.red() > 0 && color.green() > color.red() * 3);
            assertTrue(color.green() > .05 && color.blue() > .08, "Night water retains visible color rather than clipping to black");
        }
    }

    @Test void dawnDuskAndWeatherChangesAreContinuous() {
        for (double time = .48; time < 1.01; time += .0005) {
            var a = NightOceanFogMath.color(BLUE, time, 8, .35, .2, .1);
            var b = NightOceanFogMath.color(BLUE, time + .0005, 8, .35, .2, .1);
            assertTrue(Math.abs(a.blue() - b.blue()) < .012);
        }
        assertEquals(NightOceanFogMath.nightWeight(.75), NightOceanFogMath.nightWeight(-.25));
    }

    @Test void shortRangesRetainAdaptationAndLongOrCustomRangesAreNeverReduced() {
        assertEquals(43.2, NightOceanFogMath.distanceEnd(32, .75, .35), 1e-9);
        assertEquals(64, NightOceanFogMath.distanceEnd(60, .75, .35), 1e-9);
        assertEquals(96, NightOceanFogMath.distanceEnd(96, .75, .35));
        assertEquals(1024, NightOceanFogMath.distanceEnd(1024, .75, .35));
        assertTrue(NightOceanFogMath.distanceEnd(24, .75, .35) < NightOceanFogMath.distanceEnd(48, .75, .35));
        assertEquals(0, NightOceanFogMath.distanceEnd(0, .75, .35));
    }

    @Test void nonFiniteParametersFailClosed() {
        assertEquals(BLUE, NightOceanFogMath.color(BLUE, Double.NaN, 8, .35, 0, 0));
        assertEquals(BLUE, NightOceanFogMath.color(BLUE, .75, 8, Double.NaN, 0, 0));
        assertTrue(Double.isNaN(NightOceanFogMath.distanceEnd(Double.NaN, .75, .35)));
    }
}
