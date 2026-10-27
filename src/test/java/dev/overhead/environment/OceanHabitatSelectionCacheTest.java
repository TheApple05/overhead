package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class OceanHabitatSelectionCacheTest {
    @Test void randomizedRadiiAndLimitsKeepTheExactFrozenSelectionOrder() {
        Random random = new Random(0x4f7665724f636561L);
        int[] limits = {1, 2, 3, 4, 7, 8, 16, 31, 32, 48, 128, 600, Integer.MAX_VALUE};
        for (int i = 0; i < 128; i++) {
            Vec3d camera = new Vec3d(random.nextDouble() * 8192 - 4096, random.nextDouble() * 200 - 100,
                    random.nextDouble() * 8192 - 4096);
            double radius = switch (i % 5) { case 0 -> .01 + random.nextDouble() * 8; case 1 -> 16;
                case 2 -> 112; case 3 -> 144; default -> 80 + random.nextDouble() * 320; };
            equivalent(camera, radius, limits[random.nextInt(limits.length)]);
        }
    }

    @Test void signedZeroNegativeCellsAndFarCoordinatesKeepTheSameColumnsAndOrder() {
        for (Vec3d camera : List.of(new Vec3d(0, 0, 0), new Vec3d(-0.0, -0.0, -0.0),
                new Vec3d(-.0001, 64, -.0001), new Vec3d(-16, -128, 16),
                new Vec3d(-517.375, 319, -899.625), new Vec3d(29_999_990.125, 63, -29_999_990.375),
                new Vec3d(-29_999_990.375, 63, 29_999_990.625))) {
            for (double radius : new double[]{.001, 16, 112, 160, 100_000})
                for (int limit : new int[]{1, 4, 32, 128, Integer.MAX_VALUE}) equivalent(camera, radius, limit);
        }
        assertEquals(OceanHabitatLayout.around(new Vec3d(-17.5, -512, 31.25), 112, 32),
                OceanHabitatLayout.around(new Vec3d(-17.5, 1024, 31.25), 112, 32));
    }

    @Test void hypotInclusionKeepsExactRadiusBoundaryAndItsAdjacentDoubles() {
        Vec3d camera = new Vec3d(-13.125, 64, 7.375);
        for (var cell : List.of(new FrozenOceanHabitatReference.Cell(-1, 0),
                new FrozenOceanHabitatReference.Cell(0, 0), new FrozenOceanHabitatReference.Cell(2, -3))) {
            Vec3d p = cell.column();
            double radius = Math.hypot(p.x() - camera.x(), p.z() - camera.z());
            assertTrue(radius > 0 && radius < 160);
            var expected = new OceanHabitatLayout.Cell(cell.x(), cell.z());
            assertFalse(equivalent(camera, Math.nextDown(radius), Integer.MAX_VALUE).contains(expected));
            assertTrue(equivalent(camera, radius, Integer.MAX_VALUE).contains(expected));
            assertTrue(equivalent(camera, Math.nextUp(radius), Integer.MAX_VALUE).contains(expected));
        }
    }

    @Test void exactDistanceTiesKeepTheSignedLongIdOrderAcrossNegativeAndPositiveCells() {
        boolean exercised = false;
        for (int z = -128; z <= 128; z++) {
            var negative = new FrozenOceanHabitatReference.Cell(-1, z);
            var positive = new FrozenOceanHabitatReference.Cell(0, z);
            Vec3d a = negative.column(), b = positive.column();
            Vec3d camera = new Vec3d((a.x() + b.x()) * .5, 64, (a.z() + b.z()) * .5);
            if (Double.compare(distanceSquared(a, camera), distanceSquared(b, camera)) != 0) continue;
            assertTrue(negative.id() < 0 && positive.id() >= 0);
            for (int limit : new int[]{1, 2, 4, 8, 32, Integer.MAX_VALUE}) equivalent(camera, 112, limit);
            var all = equivalent(camera, 112, Integer.MAX_VALUE);
            int ia = all.indexOf(new OceanHabitatLayout.Cell(negative.x(), negative.z()));
            int ib = all.indexOf(new OceanHabitatLayout.Cell(positive.x(), positive.z()));
            assertTrue(ia >= 0 && ib > ia, "Equal distances must retain signed-long ID ordering");
            exercised = true; break;
        }
        assertTrue(exercised, "Fixture must exercise a real equal-distance tie with opposite-sign IDs");
    }

    @Test void hashedQuadrantStrataRetainBothHashSignsAtSmallAndDefaultLimits() {
        for (Vec3d camera : List.of(new Vec3d(0, 64, 0), new Vec3d(-513.125, 64, 771.375))) {
            var all = equivalent(camera, 160, Integer.MAX_VALUE);
            assertTrue(all.stream().anyMatch(c -> c.hash() < 0));
            assertTrue(all.stream().anyMatch(c -> c.hash() >= 0));
            for (int limit = 1; limit <= 48; limit++) equivalent(camera, 160, limit);
        }
    }

    @Test void invalidRequestsMatchTheFrozenGuardAndNeverExposeMutableResults() {
        for (Vec3d camera : new Vec3d[]{null, new Vec3d(Double.NaN, 64, 0), new Vec3d(0, Double.NaN, 0),
                new Vec3d(0, 64, Double.POSITIVE_INFINITY)}) equivalent(camera, 112, 32);
        for (double radius : new double[]{Double.NaN, Double.POSITIVE_INFINITY, 0, -1, Double.MIN_VALUE})
            equivalent(Vec3d.ZERO, radius, 32);
        equivalent(Vec3d.ZERO, 112, 0); equivalent(Vec3d.ZERO, 112, -1);
        var retained = equivalent(new Vec3d(-16.125, 64, 32.5), 112, 32);
        var expected = new ArrayList<>(retained);
        assertThrows(UnsupportedOperationException.class, retained::clear);
        assertThrows(UnsupportedOperationException.class, () -> retained.add(new OceanHabitatLayout.Cell(0, 0)));
        for (int i = 0; i < 16; i++) equivalent(new Vec3d(i * 512.125, 64, -i * 79.625), 144, i + 1);
        assertEquals(expected, retained);
        assertEquals(expected, equivalent(new Vec3d(-16.125, 64, 32.5), 112, 32));
    }

    private static List<OceanHabitatLayout.Cell> equivalent(Vec3d camera, double radius, int limit) {
        var frozen = FrozenOceanHabitatReference.around(camera, radius, limit);
        var expected = frozen.stream().map(c -> new OceanHabitatLayout.Cell(c.x(), c.z())).toList();
        var actual = OceanHabitatLayout.around(camera, radius, limit);
        assertEquals(expected, actual, "Selected cells and their complete order must match a07d992");
        for (int i = 0; i < actual.size(); i++) {
            var a = frozen.get(i); var b = actual.get(i);
            assertEquals(a.id(), b.id()); assertEquals(a.hash(), b.hash());
            Vec3d p = a.column(), q = b.column();
            assertEquals(Double.doubleToRawLongBits(p.x()), Double.doubleToRawLongBits(q.x()));
            assertEquals(Double.doubleToRawLongBits(p.y()), Double.doubleToRawLongBits(q.y()));
            assertEquals(Double.doubleToRawLongBits(p.z()), Double.doubleToRawLongBits(q.z()));
        }
        return actual;
    }
    private static double distanceSquared(Vec3d p, Vec3d camera) {
        return (p.x() - camera.x()) * (p.x() - camera.x()) + (p.z() - camera.z()) * (p.z() - camera.z());
    }
}
