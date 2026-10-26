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
                    assertNull(quad.previous());
                    assertNull(quad.vertexColors());
                    assertEquals(0, quad.frame());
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

    @Test void cachedYawTransformIsBitwiseIdenticalToTheOriginalPerVertexArithmetic() throws ReflectiveOperationException {
        var type = Class.forName("dev.overhead.environment.OceanWildlifeGeometry$Frame");
        var constructor = type.getDeclaredConstructor(Vec3d.class,double.class,double.class,double.class);
        var point = type.getDeclaredMethod("point",double.class,double.class,double.class);
        constructor.setAccessible(true); point.setAccessible(true);
        for (Vec3d center : List.of(Vec3d.ZERO,new Vec3d(29_000_000.5,62.5,-29_000_000.5)))
            for (double yaw : new double[]{0,-0.0,.7,-2.8,Math.PI,1e12,Double.NaN,Double.POSITIVE_INFINITY})
                for (double size : new double[]{.5,1.4,-0.0}) {
                    Object frame = constructor.newInstance(center,yaw,size,2.6);
                    for (Vec3d local : List.of(new Vec3d(.245,.022,0),new Vec3d(-.345,-.108,.037),
                            new Vec3d(-0.0,0,-.066),new Vec3d(.164,-.014,.142))) {
                        Vec3d expected = center.add((Math.cos(yaw)*local.x()-Math.sin(yaw)*local.z())*size,
                                local.y()*size,(Math.sin(yaw)*local.x()+Math.cos(yaw)*local.z())*size);
                        assertPointBits(expected,(Vec3d)point.invoke(frame,local.x(),local.y(),local.z()));
                    }
                }
    }

    @Test void allocationFreeBoundsKeepTheOriginalOrderingAndMalformedInputBehavior() {
        for (boolean jelly : new boolean[]{false,true}) for (boolean detailed : new boolean[]{false,true}) {
            var mesh = OceanWildlifeGeometry.mesh(new Vec3d(29_000_000.5,62.5,-29_000_000.5),
                    .6,1.4,2.6,jelly,0x58d8ff,230,detailed);
            assertBoundsBits(legacyBounds(mesh),OceanWildlifeGeometry.bounds(mesh));
        }
        double payload = Double.longBitsToDouble(0x7ff8000000000042L);
        var malformed = List.of(new AmbientQuad(new Vec3d(-0.0,Double.NEGATIVE_INFINITY,payload),
                new Vec3d(0,Double.POSITIVE_INFINITY,Double.NaN),Vec3d.ZERO,new Vec3d(-1,2,3),0,true));
        assertBoundsBits(legacyBounds(malformed),OceanWildlifeGeometry.bounds(malformed));
        assertNull(OceanWildlifeGeometry.bounds(List.of()));
        assertThrows(NullPointerException.class,()->OceanWildlifeGeometry.bounds(null));
        assertThrows(NullPointerException.class,()->OceanWildlifeGeometry.bounds(java.util.Arrays.asList((AmbientQuad)null)));
        assertThrows(NullPointerException.class,()->OceanWildlifeGeometry.bounds(List.of(
                new AmbientQuad(Vec3d.ZERO,null,Vec3d.ZERO,Vec3d.ZERO,0,true))));
    }

    private static OceanWildlifeGeometry.Bounds legacyBounds(List<AmbientQuad> mesh) {
        double minX=Double.POSITIVE_INFINITY,minY=minX,minZ=minX;
        double maxX=Double.NEGATIVE_INFINITY,maxY=maxX,maxZ=maxX;
        for (var quad : mesh) for (Vec3d p : List.of(quad.a(),quad.b(),quad.c(),quad.d())) {
            minX=Math.min(minX,p.x()); minY=Math.min(minY,p.y()); minZ=Math.min(minZ,p.z());
            maxX=Math.max(maxX,p.x()); maxY=Math.max(maxY,p.y()); maxZ=Math.max(maxZ,p.z());
        }
        return new OceanWildlifeGeometry.Bounds(new Vec3d(minX,minY,minZ),new Vec3d(maxX,maxY,maxZ));
    }

    private static void assertBoundsBits(OceanWildlifeGeometry.Bounds expected,OceanWildlifeGeometry.Bounds actual) {
        assertPointBits(expected.min(),actual.min()); assertPointBits(expected.max(),actual.max());
    }

    private static void assertPointBits(Vec3d expected,Vec3d actual) {
        assertEquals(Double.doubleToRawLongBits(expected.x()),Double.doubleToRawLongBits(actual.x()));
        assertEquals(Double.doubleToRawLongBits(expected.y()),Double.doubleToRawLongBits(actual.y()));
        assertEquals(Double.doubleToRawLongBits(expected.z()),Double.doubleToRawLongBits(actual.z()));
    }

    @Test void bothFishLodsAndBothBellLodsEncloseVolumesWithoutHoles() {
        for (boolean jelly : new boolean[]{false, true}) for (boolean detailed : new boolean[]{false, true})
                for (double phase : new double[]{0, .7, 2.6, 18}) {
            var body = OceanWildlifeGeometry.mesh(Vec3d.ZERO, .6, 1, phase, jelly, 0x58d8ff, 230, detailed).stream()
                    // Later JELLY material belongs to open tentacle ribbons, outside the closed bell.
                    .limit(jelly ? (detailed ? 22 : 6) : (detailed ? 14 : 4)).toList();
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

    @Test void reducedFishRetainAForkedTailAndDorsalSilhouetteInsideTheExistingRadius() {
        for (double phase : new double[]{0, .7, 2.6, 18}) {
            var mesh = OceanWildlifeGeometry.mesh(Vec3d.ZERO, 0, 1, phase, false, 0x58d8ff, 230, false);
            assertEquals(12, mesh.size());
            var fins = mesh.stream().filter(q -> q.material() == AmbientQuad.Material.FIN).toList();
            assertEquals(5, fins.size());
            for (int sign : new int[]{-1, 1}) assertTrue(fins.stream().anyMatch(q ->
                    q.b().x() < -.34 && Math.abs(q.b().y() - sign * .108) < 1e-12
                            && sign * q.c().y() > 0 && sign * q.d().y() > 0),
                    "Separate tail lobes keep an open fork instead of a single flat tail sheet");
            assertTrue(fins.stream().flatMap(q -> List.of(q.a(),q.b(),q.c(),q.d()).stream())
                    .anyMatch(p -> p.y() >= .14 && p.x() > -.1), "The dorsal fin must rise above the body shoulder");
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
