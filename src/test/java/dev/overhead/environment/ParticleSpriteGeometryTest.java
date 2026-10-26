package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ParticleSpriteGeometryTest {
    @Test void billboardsRemainFiniteAndNondegenerateAtVerticalAndCoincidentCameras() {
        Vec3d center = new Vec3d(29_999_900, 200, -29_999_900);
        for (Vec3d camera : List.of(center, center.add(0, 8, 0), center.add(0, -8, 0), center.add(5, 3, -7))) {
            AmbientQuad quad = ParticleSpriteGeometry.billboard(center, camera, .3, .6, -1,
                    AmbientQuad.Material.WATER_SPLASH, 4);
            assertTrue(List.of(quad.a(), quad.b(), quad.c(), quad.d()).stream().allMatch(Vec3d::isFinite));
            assertEquals(.6, quad.a().distanceTo(quad.b()), 1e-7);
            assertEquals(1.2, quad.b().distanceTo(quad.c()), 1e-7);
            assertEquals(0, dot(quad.b().subtract(quad.a()), quad.d().subtract(quad.a())), 1e-7);
            assertEquals(center.x(), (quad.a().x() + quad.c().x()) * .5, 1e-7);
            assertEquals(4, quad.frame());
            assertFalse(quad.afterTerrain());
        }
    }

    @Test void tumblingLeavesPreserveTheirFootprintAndVariantAcrossAFullLifetime() {
        Vec3d center = new Vec3d(13.2, 85.1, -4.5);
        AmbientQuad first = ParticleSpriteGeometry.leaf(center, .2, .7, 0, -1, AmbientQuad.Material.BIRCH_LEAF, 3);
        boolean rotated = false;
        for (int age = 0; age <= 400; age++) {
            AmbientQuad leaf = ParticleSpriteGeometry.leaf(center, .2, .7, age, -1, AmbientQuad.Material.BIRCH_LEAF, 3);
            assertEquals(3, leaf.frame());
            assertEquals(.4, leaf.a().distanceTo(leaf.b()), 1e-10);
            assertEquals(.4, leaf.b().distanceTo(leaf.c()), 1e-10);
            for (Vec3d vertex : List.of(leaf.a(), leaf.b(), leaf.c(), leaf.d()))
                assertEquals(Math.sqrt(2) * .2, vertex.distanceTo(center), 1e-10);
            rotated |= first.a().distanceTo(leaf.a()) > .1;
        }
        assertTrue(rotated);
    }

    @Test void horizontalRipplesUseTheWholeFiniteSpriteAndSurfacePass() {
        Vec3d center = new Vec3d(.5, 80.005, .5);
        AmbientQuad quad = ParticleSpriteGeometry.horizontal(center, .4, 0, -1, AmbientQuad.Material.WATER_RIPPLE, 6);
        assertTrue(quad.afterTerrain());
        assertEquals(6, quad.frame());
        for (Vec3d vertex : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
            assertEquals(center.y(), vertex.y());
            assertTrue(vertex.x() > 0 && vertex.x() < 1 && vertex.z() > 0 && vertex.z() < 1);
        }
    }

    private static double dot(Vec3d a, Vec3d b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }
}
