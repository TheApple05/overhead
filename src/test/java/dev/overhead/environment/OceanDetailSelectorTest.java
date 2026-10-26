package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OceanDetailSelectorTest {
    private static OceanDetailSelector.View view() {
        return OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(0, 0, 1), new Vec3d(0, 1, 0), 90, 1920, 1080);
    }

    @Test void nearbyAnimalsBehindTheCameraCannotConsumeTheSixVisibleDetailSlots() {
        var candidates = new ArrayList<OceanDetailSelector.Candidate>();
        for (int i = 0; i < 8; i++) candidates.add(candidate(new Vec3d(0, 0, -5), 1, true));
        for (int i = 0; i < 8; i++) candidates.add(candidate(new Vec3d(0, 0, 30), 1, false));
        var original = List.copyOf(candidates);
        var selected = OceanDetailSelector.select(view(), candidates);
        assertTrue(selected.known()); assertEquals(16, selected.size());
        for (int i = 0; i < 8; i++) { assertFalse(selected.preferred(i)); assertFalse(selected.selected(i)); }
        for (int i = 8; i < 16; i++) { assertTrue(selected.preferred(i)); assertEquals(i < 14, selected.selected(i)); }
        assertEquals(original, candidates, "View allocation must not reorder whole-organism admission");
    }

    @Test void pixelThresholdHasTwentyPercentHysteresisInsteadOfDistanceOnlySwitching() {
        assertFalse(OceanDetailSelector.wantsDetail(17.999, false));
        assertTrue(OceanDetailSelector.wantsDetail(18, false));
        assertTrue(OceanDetailSelector.wantsDetail(14.4, true));
        assertFalse(OceanDetailSelector.wantsDetail(14.399, true));
        for (double pixels : new double[]{14.4, 15, 16, 17.999}) {
            assertTrue(OceanDetailSelector.wantsDetail(pixels, true));
            assertFalse(OceanDetailSelector.wantsDetail(pixels, false));
        }
        assertFalse(OceanDetailSelector.wantsDetail(Double.NaN, true));
        assertFalse(OceanDetailSelector.wantsDetail(Double.POSITIVE_INFINITY, true));
        assertFalse(OceanDetailSelector.wantsDetail(-1, true));
    }

    @Test void largerProjectedBodiesGetPriorityAndTiesRetainExistingAdmissionOrder() {
        var candidates = new ArrayList<OceanDetailSelector.Candidate>();
        for (int i = 0; i < 6; i++) candidates.add(candidate(new Vec3d(0, 0, 40), 1, false));
        candidates.add(candidate(new Vec3d(0, 0, 20), 1, false));
        candidates.add(candidate(new Vec3d(0, 0, 30), 1, false));
        var selection = OceanDetailSelector.select(view(), candidates);
        for (int i = 0; i < candidates.size(); i++) assertEquals(i < 4 || i >= 6, selection.selected(i));
        assertEquals(6, selectedCount(selection));
    }

    @Test void nonEmittingOrMalformedAnimalsCannotReserveDetailedSlots() {
        var candidates = new ArrayList<OceanDetailSelector.Candidate>();
        for (int i = 0; i < 6; i++) candidates.add(new OceanDetailSelector.Candidate(new Vec3d(0, 0, 3), 1, true, false));
        candidates.add(null);
        candidates.add(candidate(null, 1, true));
        candidates.add(candidate(new Vec3d(Double.NaN, 0, 5), 1, true));
        candidates.add(candidate(new Vec3d(0, 0, 5), Double.POSITIVE_INFINITY, true));
        candidates.add(candidate(new Vec3d(0, 0, 30), 1, false));
        var selection = OceanDetailSelector.select(view(), candidates);
        assertEquals(1, selectedCount(selection)); assertTrue(selection.selected(10));
        for (int i = 0; i < 10; i++) assertFalse(selection.preferred(i));
    }

    @Test void conservativeViewIncludesBorderAndNearPlaneIntersectionsButRejectsRemoteOffscreenBodies() {
        var wide = view();
        assertTrue(wide.projectedDiameter(new Vec3d(38, 0, 20), 1) > 0,
                "A viewport margin must allow tick-to-render movement near the horizontal edge");
        assertTrue(wide.projectedDiameter(new Vec3d(0, 21, 20), 1) > 0);
        assertEquals(0, wide.projectedDiameter(new Vec3d(100, 0, 20), 1));
        assertEquals(0, wide.projectedDiameter(new Vec3d(0, 50, 20), 1));
        assertEquals(0, wide.projectedDiameter(new Vec3d(0, 0, -4), 1));
        assertTrue(wide.projectedDiameter(new Vec3d(0, 0, -.1), 1) > 18,
                "A large body crossing the camera plane must retain a conservative detail opportunity");
        var square = OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(0, 0, 1), new Vec3d(0, 1, 0), 90, 1080, 1080);
        assertTrue(wide.projectedDiameter(new Vec3d(30, 0, 20), .5) > 0);
        assertEquals(0, square.projectedDiameter(new Vec3d(30, 0, 20), .5));
    }

    @Test void projectionUsesFramebufferPixelsActualFovAndDoubleWorldRelativeCoordinates() {
        Vec3d position = new Vec3d(.125, .25, 24);
        double pixels = view().projectedDiameter(position, .7);
        assertEquals(1080 * .7 / 24, pixels, 1e-12);
        var halfResolution = OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(0, 0, 1), new Vec3d(0, 1, 0), 90, 960, 540);
        assertEquals(pixels * .5, halfResolution.projectedDiameter(position, .7), 1e-12);
        var narrowFov = OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(0, 0, 1), new Vec3d(0, 1, 0), 60, 1920, 1080);
        assertTrue(narrowFov.projectedDiameter(position, .7) > pixels);
        Vec3d border = new Vec3d(29_999_800, 62, -29_999_800);
        var far = OceanDetailSelector.view(border, new Vec3d(0, 0, 2), new Vec3d(0, 3, 1), 90, 1920, 1080);
        assertEquals(pixels, far.projectedDiameter(border.add(position), .7), 1e-12);
        var rotated = OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(1, 0, 0), new Vec3d(0, 1, 0), 90, 1920, 1080);
        assertEquals(pixels, rotated.projectedDiameter(new Vec3d(24, .25, .125), .7), 1e-12);
    }

    @Test void unavailableCameraStateIsExplicitSoCallersCanKeepTheirLegacySelector() {
        var candidates = List.of(candidate(new Vec3d(0, 0, 5), 1, true));
        for (var unknown : new OceanDetailSelector.View[]{null, OceanDetailSelector.unknownView(),
                OceanDetailSelector.view(null, new Vec3d(0, 0, 1), new Vec3d(0, 1, 0), 90, 1920, 1080),
                OceanDetailSelector.view(Vec3d.ZERO, Vec3d.ZERO, new Vec3d(0, 1, 0), 90, 1920, 1080),
                OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(0, 0, 1), new Vec3d(0, 0, 1), 90, 1920, 1080),
                OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(0, 0, 1), new Vec3d(0, 1, 0), Double.NaN, 1920, 1080),
                OceanDetailSelector.view(Vec3d.ZERO, new Vec3d(0, 0, 1), new Vec3d(0, 1, 0), 90, 0, 1080)}) {
            var selected = OceanDetailSelector.select(unknown, candidates);
            assertFalse(selected.known()); assertFalse(selected.selected(0));
        }
        assertTrue(Double.isNaN(OceanDetailSelector.unknownView().projectedDiameter(Vec3d.ZERO, 1)));
    }

    @Test void retainedResultsAndRepeatedFrozenInputsStayImmutableAndBounded() {
        var candidates = new ArrayList<OceanDetailSelector.Candidate>();
        for (int i = 0; i < 96; i++) candidates.add(candidate(new Vec3d(0, 0, 30), 1, false));
        var first = OceanDetailSelector.select(view(), candidates);
        var repeated = OceanDetailSelector.select(view(), candidates);
        assertEquals(6, selectedCount(first));
        for (int i = 0; i < 96; i++) {
            assertEquals(first.preferred(i), repeated.preferred(i)); assertEquals(first.selected(i), repeated.selected(i));
        }
        candidates.clear();
        assertEquals(96, first.size()); assertEquals(6, selectedCount(first));
        assertEquals(0, OceanDetailSelector.select(view(), candidates).size());
    }

    private static OceanDetailSelector.Candidate candidate(Vec3d center, double radius, boolean previous) {
        return new OceanDetailSelector.Candidate(center, radius, previous, true);
    }
    private static int selectedCount(OceanDetailSelector.Selection selection) {
        int count = 0;
        for (int i = 0; i < selection.size(); i++) if (selection.selected(i)) count++;
        return count;
    }
}
