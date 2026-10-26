package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OceanWildlifeGeometryTest {
    @Test void bothLodsStayInsideTheirDeclaredWaterVolumesDuringLongAnimation() {
        Vec3d center = new Vec3d(29_000_000.5, 62.5, -29_000_000.5);
        for (boolean jelly : new boolean[]{false, true}) for (boolean detailed : new boolean[]{false, true}) {
            for (int tick = 0; tick < 36_000; tick += 101) {
                var mesh = OceanWildlifeGeometry.mesh(center, tick * .07, 1.4, tick * .15, jelly, 0x58d8ff, 190, detailed);
                assertEquals(OceanWildlifeGeometry.maxQuads(jelly, detailed), mesh.size());
                var bounds = OceanWildlifeGeometry.bounds(mesh);
                assertNotNull(bounds);
                for (var quad : mesh) {
                    assertTrue(quad.emissive());
                    assertFalse(quad.afterTerrain(), "Submerged animals remain occluded by terrain and water");
                    assertTrue((quad.argb() >>> 24) <= 190);
                    for (Vec3d p : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
                        assertTrue(p.isFinite());
                        assertTrue(p.distanceTo(center) <= OceanWildlifeGeometry.radius(jelly, 1.4));
                        assertTrue(bounds.contains(p));
                    }
                }
            }
        }
    }

    @Test void detailedFishBodyAndBellEncloseVolumesWithoutHoles() {
        for (boolean jelly : new boolean[]{false, true}) for (double phase : new double[]{0, .7, 2.6, 18}) {
            var body = OceanWildlifeGeometry.mesh(Vec3d.ZERO, .6, 1, phase, jelly, 0x58d8ff, 230).stream()
                    // Bell is the first 22 quads; later JELLY material belongs to its open tentacle ribbons.
                    .limit(jelly ? 22 : 14).toList();
            var edges = new HashMap<Set<Vec3d>, Integer>();
            double volume = 0;
            for (var quad : body) for (Vec3d[] triangle : new Vec3d[][]{
                    {quad.a(), quad.b(), quad.c()}, {quad.a(), quad.c(), quad.d()}}) {
                assertEquals(3, Set.of(triangle).size(), "Solid faces contain no degenerate triangles");
                for (int edge = 0; edge < 3; edge++) edges.merge(Set.of(triangle[edge], triangle[(edge + 1) % 3]), 1, Integer::sum);
                Vec3d cross = EnvironmentMath.cross(triangle[1], triangle[2]);
                volume += (triangle[0].x() * cross.x() + triangle[0].y() * cross.y() + triangle[0].z() * cross.z()) / 6;
            }
            assertTrue(edges.values().stream().allMatch(count -> count == 2), "Every body edge has two incident faces");
            assertTrue(volume > .0008, "Outward-wound solid body encloses a measurable volume");
        }
    }

    @Test void animationDeformsTheBodyAndMultipleStrandsInsteadOfTranslatingTheMesh() {
        for (boolean jelly : new boolean[]{false, true}) {
            var a = OceanWildlifeGeometry.mesh(Vec3d.ZERO, 0, 1, 0, jelly, 0x58d8ff, 230);
            var b = OceanWildlifeGeometry.mesh(Vec3d.ZERO, 0, 1, 4, jelly, 0x58d8ff, 230);
            long deformed = java.util.stream.IntStream.range(0, a.size())
                    .filter(i -> !a.get(i).a().equals(b.get(i).a()) || !a.get(i).c().equals(b.get(i).c())).count();
            assertTrue(deformed >= (jelly ? 35 : 15), "Body, fins or separate tentacle segments animate independently");
            assertTrue(a.stream().anyMatch(q -> q.material() == (jelly ? AmbientQuad.Material.JELLY : AmbientQuad.Material.FISH)));
            assertTrue(a.stream().filter(q -> q.material() == AmbientQuad.Material.GLOW).map(AmbientQuad::argb).distinct().count() >= 2,
                    "Bright photophores and low-alpha soft lobes form separate glow layers");
        }
    }

    @Test void worldTranslationPreservesSubBlockDetailAndOutputsAreImmutable() {
        Vec3d distant = new Vec3d(29_000_000.5, 62.5, -29_000_000.5);
        for (boolean jelly : new boolean[]{false, true}) {
            var local = OceanWildlifeGeometry.mesh(Vec3d.ZERO, .7, 1.15, 2, jelly, 0x58d8ff, 230);
            var far = OceanWildlifeGeometry.mesh(distant, .7, 1.15, 2, jelly, 0x58d8ff, 230);
            assertThrows(UnsupportedOperationException.class, local::clear);
            for (int i = 0; i < local.size(); i++) {
                Vec3d a = local.get(i).c(), b = far.get(i).c().subtract(distant);
                assertEquals(a.x(), b.x(), 1e-8); assertEquals(a.y(), b.y(), 1e-8); assertEquals(a.z(), b.z(), 1e-8);
            }
        }
    }

    @Test void malformedGeometryInputsFailClosed() {
        assertTrue(OceanWildlifeGeometry.mesh(Vec3d.ZERO, Double.NaN, 1, 0, false, 0xffffff, 230).isEmpty());
        assertTrue(OceanWildlifeGeometry.mesh(Vec3d.ZERO, 0, Double.POSITIVE_INFINITY, 0, true, 0xffffff, 230).isEmpty());
        assertTrue(OceanWildlifeGeometry.mesh(Vec3d.ZERO, 0, 0, 0, true, 0xffffff, 230).isEmpty());
        assertNull(OceanWildlifeGeometry.bounds(List.of()));
    }
}
