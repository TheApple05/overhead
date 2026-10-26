package dev.overhead.cloud;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class CloudDensityTest {
    @Test void batchedColorConstantsKeepTheOriginalExactPaletteAcrossWeatherAndWorldCoordinates() {
        Vec3d[] positions = {Vec3d.ZERO, new Vec3d(-71.25, 224.125, 13.75),
                new Vec3d(29_999_800.125, 326.25, -29_999_800.375)};
        for (double day : new double[]{-1.75, 0, .01, .125, .25, .49, .5, .65, .75, .9, 1, 2.125,
                Double.NaN, Double.POSITIVE_INFINITY}) for (double rain : new double[]{-.1, 0, .35, 1, 2, Double.NaN}) {
            var context = CloudDensity.colorContext(day, rain);
            for (Vec3d position : positions) for (int direction = -1; direction <= 6; direction++)
                for (double coverage : new double[]{0, .25, 1}) {
                    int expected = originalColor(direction, day, rain, position);
                    assertEquals(expected, CloudDensity.color(direction, coverage, context, position));
                    assertEquals(expected, CloudDensity.color(direction, coverage, day, rain, position),
                            "The existing single-face API must preserve its palette too");
                }
        }
    }

    /** Frozen pre-batching palette, retained as an exact appearance reference rather than a new implementation. */
    private static int originalColor(int direction, double day, double rain, Vec3d point) {
        double solar = Math.sin(day * Math.PI * 2);
        double daylight = originalSmooth(-.18, .38, solar);
        double horizon = 1 - originalSmooth(.04, .30, Math.abs(solar));
        double warmth = horizon * (solar > -.18 ? 1 : 0);
        double face = switch (direction) { case 3 -> 1; case 2 -> .80; case 0, 5 -> .94; default -> .88; };
        double texture = .965 + CloudDensity.noise(point.x() / 23, point.y() / 11, point.z() / 23, 0xC104DL) * .035;
        double storm = 1 - Math.clamp(rain, 0, 1) * .18;
        double light = face * texture * storm;
        double r = (.24 + (.99 - .24) * daylight) * light + warmth * .12;
        double g = (.31 + (.985 - .31) * daylight) * light - warmth * .09;
        double b = (.45 + (1 - .45) * daylight) * light - warmth * .24;
        return 255 << 24 | originalChannel(r) << 16 | originalChannel(g) << 8 | originalChannel(b);
    }
    private static double originalSmooth(double lo, double hi, double value) {
        double t = Math.clamp((value - lo) / (hi - lo), 0, 1);
        return t * t * (3 - 2 * t);
    }
    private static int originalChannel(double value) { return (int) Math.round(Math.clamp(value, 0, 1) * 255); }

    @Test void smoothUnionIsCommutativeBoundedAndLeavesEmptySkyEmpty() {
        for (double a = 0; a <= 1; a += .05) for (double b = 0; b <= 1; b += .05) {
            double union = CloudDensity.union(a, b);
            assertEquals(union, CloudDensity.union(b, a), 1e-12);
            assertTrue(union >= Math.max(a, b));
            assertTrue(union <= 1);
        }
        assertEquals(0, CloudDensity.union(0, 0));
        assertTrue(CloudDensity.union(.36, .36) > CloudDensity.THRESHOLD,
                "Two touching soft edges should join before thresholding");
    }

    @Test void joinedVoxelsHaveOneExteriorAndNoInternalFaceEvenWithDifferentDensities() {
        CloudDensity.Mesh pair = CloudDensity.mesh(new float[]{1, 1}, 2, 1, 1, Vec3d.ZERO, 8, 1536);
        assertEquals(2, pair.occupiedCells());
        assertEquals(6, pair.faces().size(), "Greedy rectangles turn the joined cells into one cuboid");
        assertEquals(0, pair.discardedCells());
        for (CloudDensity.Face face : pair.faces())
            assertFalse(face.a().x() == 8 && face.b().x() == 8 && face.c().x() == 8 && face.d().x() == 8);
        CloudDensity.Mesh varied = CloudDensity.mesh(new float[]{.42f, 1}, 2, 1, 1, Vec3d.ZERO, 8, 1536);
        for (CloudDensity.Face face : varied.faces())
            assertFalse(face.a().x() == 8 && face.b().x() == 8 && face.c().x() == 8 && face.d().x() == 8,
                    "Different edge-opacity bands must not expose interior faces");
    }

    @Test void separatedVoxelsRemainSeparateAndAllNormalsPointOutward() {
        CloudDensity.Mesh mesh = CloudDensity.mesh(new float[]{1, 0, 1}, 3, 1, 1, Vec3d.ZERO, 1, 1536);
        assertEquals(12, mesh.faces().size());
        for (CloudDensity.Face f : mesh.faces()) {
            Vec3d u = f.b().subtract(f.a()), v = f.c().subtract(f.a());
            Vec3d normal = new Vec3d(u.y() * v.z() - u.z() * v.y(), u.z() * v.x() - u.x() * v.z(), u.x() * v.y() - u.y() * v.x());
            double component = switch (f.direction() / 2) { case 0 -> normal.x(); case 1 -> normal.y(); default -> normal.z(); };
            assertTrue(f.direction() % 2 == 0 ? component < 0 : component > 0);
        }
    }

    @Test void meshBoundsHoldUnderPathologicalCheckerboardWithoutTruncatedCells() {
        int n = 20;
        float[] checkerboard = new float[n * n * n];
        for (int y = 0; y < n; y++) for (int z = 0; z < n; z++) for (int x = 0; x < n; x++)
            if ((x + y + z) % 2 == 0) checkerboard[CloudDensity.index(x, y, z, n, n)] = 1;
        for (int cap : new int[]{512, 1024, 1536}) {
            CloudDensity.Mesh result = CloudDensity.mesh(checkerboard, n, n, n, Vec3d.ZERO, 8, cap);
            assertTrue(result.faces().size() <= cap);
            assertTrue(result.discardedCells() > 0);
            assertTrue(result.occupiedCells() > 0);
            assertEquals(result.occupiedCells() * 6, result.faces().size(), "Each retained isolated cell has all six faces");
            assertThrows(UnsupportedOperationException.class, () -> result.faces().clear());
        }
    }

    @Test void layerMotionIsIndependentAndUsesStableWorldCoordinates() {
        Vec3d wind = new Vec3d(.4, 0, -.2);
        var first = CloudDensity.layers().get(0);
        var second = CloudDensity.layers().get(1);
        Vec3d velocity = CloudDensity.velocity(first, wind);
        assertNotEquals(velocity, CloudDensity.velocity(second, wind));
        Vec3d point = new Vec3d(87, first.height(), -153), offset = velocity.multiply(40);
        double anchored = CloudDensity.sampleLayer(point, first, Vec3d.ZERO, .2);
        assertEquals(anchored, CloudDensity.sampleLayer(point.add(offset), first, offset, .2), 1e-12,
                "Advecting observer point and cloud field equally preserves density");
        double sum = 0;
        for (int x = -12; x <= 12; x++) {
            Vec3d p = new Vec3d(x * 15, first.height(), 20);
            sum += Math.abs(CloudDensity.sampleLayer(p, first, offset, 0) - CloudDensity.sampleLayer(p, first, Vec3d.ZERO, 0));
        }
        assertTrue(sum > .02, "Wind must actually move the cloud distribution");
    }

    @Test void distantCoordinatesKeepSubBlockMotionFiniteAndSmooth() {
        double x = 29_999_980.125 / 112, z = -29_999_980.125 / 112;
        double value = CloudDensity.noise(x, .31, z, 54);
        double moved = CloudDensity.noise(x + .01 / 112, .31, z, 54);
        assertTrue(Double.isFinite(value));
        assertNotEquals(value, moved, "Double-coordinate noise retains centimeter-scale drift at world bounds");
        assertTrue(Math.abs(value - moved) < .001);
    }

    @Test void mergedPreviewIsRepeatableAndHasFiniteBoundedGeometry() {
        int n = 20, h = 14;
        float[] density = new float[n * h * n];
        Vec3d origin = new Vec3d(-80, 120, -80), anchor = new Vec3d(0, 160, 0);
        for (int y = 0; y < h; y++) for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) {
            Vec3d p = origin.add((x + .5) * 8, (y + .5) * 8, (z + .5) * 8);
            double sample = CloudDensity.preview(p, anchor);
            assertEquals(sample, CloudDensity.preview(p, anchor));
            density[CloudDensity.index(x, y, z, n, n)] = (float) sample;
        }
        CloudDensity.Mesh mesh = CloudDensity.mesh(density, n, h, n, origin, 8, 1536);
        assertTrue(mesh.occupiedCells() > 100);
        assertTrue(mesh.faces().size() > 0 && mesh.faces().size() <= 1536);
        assertEquals(0, mesh.discardedCells(), "The standard fixture should fit without budget fallback");
        for (var face : mesh.faces()) assertTrue(face.a().isFinite() && face.b().isFinite() && face.c().isFinite() && face.d().isFinite());
    }

    @Test void solidVolumeGreedilyMergesIntoSixFaces() {
        float[] full = new float[8 * 5 * 6]; Arrays.fill(full, 1);
        var mesh = CloudDensity.mesh(full, 8, 5, 6, new Vec3d(29_999_800, 160, -29_999_800), 12, 1536);
        assertEquals(6, mesh.faces().size());
        assertEquals(full.length, mesh.occupiedCells());
    }

    @Test void naturalCloudBanksStayAboveLowlandRoofsAndHaveShallowProportions() {
        for (CloudDensity.Layer layer : CloudDensity.layers()) {
            assertTrue(layer.height() - layer.halfHeight() - 4 >= 200,
                    "The ordinary cloud field must not hang at the former 122-block floor");
            assertTrue(layer.halfHeight() / layer.scale() < .20,
                    "Cloud banks should read as broad billows, not giant vertical slabs");
            for (int x = -8; x <= 8; x++)
                assertEquals(0, CloudDensity.sampleLayer(new Vec3d(x * 32, 180, 0), layer, Vec3d.ZERO, 1));
        }
    }

    @Test void naturalPuffClustersLeaveBlueSkyGapsAtOrdinaryAndDistantCoordinates() {
        for (double base : new double[]{0, 4096, 29_999_000}) for (CloudDensity.Layer layer : CloudDensity.layers()) {
            int occupied = 0, longestRun = 0;
            for (int z = -16; z < 16; z++) {
                int run = 0;
                for (int x = -16; x < 16; x++) {
                    double density = CloudDensity.sampleLayer(new Vec3d(base + x * 16, layer.height(), base + z * 16),
                            layer, Vec3d.ZERO, 0);
                    if (density > CloudDensity.THRESHOLD) { occupied++; longestRun = Math.max(longestRun, ++run); }
                    else run = 0;
                }
            }
            assertTrue(occupied > 50, "The sampled sky must contain several visible puff banks");
            assertTrue(occupied < 310, "Separate banks must not join into a near-solid ceiling");
            assertTrue(longestRun < 20, "No sampled bank may span most of the 512-block sky row");
        }
    }

    @Test void prelitCloudColorsStaySilverByDayBlueByNightAndWarmAtTheHorizon() {
        Vec3d p = new Vec3d(0, 224, 0);
        int day = CloudDensity.color(2, .8, .25, 0, p);
        int night = CloudDensity.color(2, .8, .75, 0, p);
        int sunrise = CloudDensity.color(3, .8, 0, 0, p);
        assertTrue((day >> 16 & 255) >= 190, "The day underside remains silver rather than double-dim gray");
        assertTrue((night >> 16 & 255) >= 45, "Moonlit clouds retain a readable color instead of black boxes");
        assertTrue((night & 255) > (night >> 16 & 255), "Night colors reflect the cool sky");
        assertTrue((sunrise >> 16 & 255) > (sunrise & 255), "Sunrise adds a warm rim color");
        assertEquals(255, day >>> 24, "Opaque exterior faces hide the far side instead of nested transparent boxes");
        assertTrue((night >> 16 & 255) < (day >> 16 & 255));
    }

    @Test void busySkyBudgetCoarsensWholeBanksInsteadOfKeepingScatteredDenseCells() {
        int n = 20;
        float[] checkerboard = new float[n * n * n];
        for (int y = 0; y < n; y++) for (int z = 0; z < n; z++) for (int x = 0; x < n; x++)
            if ((x + y + z) % 2 == 0) checkerboard[CloudDensity.index(x, y, z, n, n)] = 1;
        var mesh = CloudDensity.shapedMesh(checkerboard, n, n, n, Vec3d.ZERO, 8, 512);
        assertTrue(mesh.faces().size() <= 512);
        assertEquals(0, mesh.discardedCells(), "A complete coarser volume replaces fragments at the cap");
        assertTrue(mesh.occupiedCells() > 100, "The visible cloud bank retains broad coverage");
    }

    @Test void roundedJoinedPuffExteriorHasExactlyTwoFacesAtEverySharedEdge() {
        int n = 24, h = 18;
        float[] density = new float[n * h * n];
        Vec3d origin = new Vec3d(-96, 120, -96), anchor = new Vec3d(0, 160, 0);
        for (int y = 0; y < h; y++) for (int z = 0; z < n; z++) for (int x = 0; x < n; x++)
            density[CloudDensity.index(x, y, z, n, n)] = (float) CloudDensity.preview(
                    origin.add((x + .5) * 8, (y + .5) * 8, (z + .5) * 8), anchor);
        CloudDensity.Mesh mesh = CloudDensity.shapedMesh(density, n, h, n, origin, 8, 4096);
        java.util.Map<Edge, Integer> incidence = new java.util.HashMap<>();
        for (var face : mesh.faces()) {
            Vec3d[] vertices = {face.a(), face.b(), face.c(), face.d()};
            for (int i = 0; i < 4; i++) incidence.merge(edge(vertices[i], vertices[(i + 1) % 4]), 1, Integer::sum);
        }
        assertTrue(mesh.faces().size() > 500, "The positive control needs a detailed joined cloud exterior");
        assertFalse(incidence.isEmpty());
        for (var entry : incidence.entrySet()) assertEquals(2, entry.getValue().intValue(),
                "An exterior edge must have two matching faces, without relaxed greedy T-junction cracks or diagonal contacts: " + entry.getKey());
    }
    private record Edge(Vec3d a, Vec3d b) { }
    private static Edge edge(Vec3d a, Vec3d b) {
        int order = Double.compare(a.x(), b.x());
        if (order == 0) order = Double.compare(a.y(), b.y());
        if (order == 0) order = Double.compare(a.z(), b.z());
        return order < 0 ? new Edge(a, b) : new Edge(b, a);
    }

    @Test void sharedCornerShapingPreservesFiniteBoundedExteriorGeometry() {
        float[] full = new float[8 * 5 * 6]; Arrays.fill(full, 1);
        Vec3d origin = new Vec3d(29_999_800, 224, -29_999_800);
        var mesh = CloudDensity.shapedMesh(full, 8, 5, 6, origin, 8, 1536);
        assertEquals(full.length, mesh.occupiedCells());
        assertEquals(0, mesh.discardedCells());
        assertTrue(mesh.faces().size() > 6, "Subdivided exterior planes provide corner shaping detail");
        assertTrue(mesh.faces().size() <= 1536);
        java.util.Set<Vec3d> all = new java.util.HashSet<>();
        for (var face : mesh.faces()) for (Vec3d v : new Vec3d[]{face.a(), face.b(), face.c(), face.d()}) {
            assertTrue(v.isFinite());
            assertTrue(v.x() >= origin.x() && v.x() <= origin.x() + 64);
            assertTrue(v.y() >= origin.y() && v.y() <= origin.y() + 40);
            assertTrue(v.z() >= origin.z() && v.z() <= origin.z() + 48);
            all.add(v);
        }
        assertTrue(all.contains(origin.add(1.84, 1.84, 1.84)), "A corner is softened inward on the shared world grid");
    }

    @Test void commonGridAnchoringIsIndependentOfExtractionWindow() {
        Vec3d[] offsets = {new Vec3d(8, 0, 1), new Vec3d(-2, 0, 4), new Vec3d(3, 0, -5)};
        Vec3d worldPoint = new Vec3d(29_999_808, 168, -29_999_796);
        Vec3d oldOrigin = new Vec3d(29_999_700, 120, -29_999_880);
        Vec3d newOrigin = oldOrigin.add(24, 0, 12);
        double first = CloudDensity.sample(oldOrigin.add(worldPoint.subtract(oldOrigin)), offsets, 3, .4);
        double shifted = CloudDensity.sample(newOrigin.add(worldPoint.subtract(newOrigin)), offsets, 3, .4);
        assertEquals(first, shifted, 0, "Moving the extraction window cannot translate the density field");
        assertTrue(CloudDensity.sample(worldPoint, offsets, 3, .4) >= CloudDensity.sample(worldPoint, offsets, 2, .4));
    }
}
