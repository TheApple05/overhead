package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AmbientUvRectTest {
    @Test void originalAnimatedConstructorAndAllFaceCopiesPreserveTheirUvContract() throws Exception {
        assertNotNull(AmbientQuad.class.getConstructor(Vec3d.class, Vec3d.class, Vec3d.class, Vec3d.class,
                int.class, boolean.class, boolean.class, AmbientQuad.Material.class,
                AmbientQuad.Previous.class, AmbientQuad.VertexColors.class, int.class));
        var source = face(false, AmbientQuad.Material.WATER_SPLASH, 7);
        assertNull(source.uvRect(), "Already compiled callers retain the whole-tile mapping");
        var rect = new AmbientQuad.UvRect(.2f, .3f, .7f, .9f);
        var mapped = source.withUvRect(rect);
        for (var copy : List.of(mapped.withMaterial(AmbientQuad.Material.BLOOM), mapped.withFrame(2),
                mapped.withPrevious(source), mapped.withVertexColors(-1, -2, -3, -4)))
            assertSame(rect, copy.uvRect());
        assertSame(mapped, mapped.withPrevious(null));
        assertNull(mapped.withUvRect(null).uvRect());
        assertEquals(source, mapped.withUvRect(null));
    }

    @Test void historicalDefaultMappingRemainsBitIdenticalForEveryMaterialAndPhase() {
        int[][] corners = {{0, 0}, {1, 0}, {1, 1}, {0, 0}, {1, 1}, {0, 1}};
        for (var material : AmbientQuad.Material.values()) for (boolean surface : new boolean[]{false, true}) {
            var q = face(surface, material, material.frames() - 1);
            var packed = packed(q);
            for (var output : allPaths(packed)) for (int vertex = 0; vertex < 6; vertex++) {
                assertBits(MaterialAtlas.u(material, q.frame(), corners[vertex][0]), output.get(vertex)[0]);
                assertBits(MaterialAtlas.v(material, q.frame(), corners[vertex][1]), output.get(vertex)[1]);
            }
        }
    }

    @Test void subrectanglesReachEveryEmissionRouteWithoutCrossingTheBloomAtlasTile() {
        var rect = new AmbientQuad.UvRect(.2f, .4f, .4f, .6f);
        var q = face(true, AmbientQuad.Material.BLOOM, 0).withUvRect(rect);
        float[][] corners = {{.2f, .4f}, {.4f, .4f}, {.4f, .6f}, {.2f, .4f}, {.4f, .6f}, {.2f, .6f}};
        var paths = allPaths(packed(q));
        for (var output : paths) for (int vertex = 0; vertex < 6; vertex++) {
            var uv = output.get(vertex);
            assertBits(MaterialAtlas.u(q.material(), corners[vertex][0]), uv[0]);
            assertBits(MaterialAtlas.v(q.material(), corners[vertex][1]), uv[1]);
            assertTrue(uv[0] >= MaterialAtlas.u(q.material(), 0) && uv[0] <= MaterialAtlas.u(q.material(), 1));
            assertTrue(uv[1] >= MaterialAtlas.v(q.material(), 0) && uv[1] <= MaterialAtlas.v(q.material(), 1));
            assertEquals(q.material().firstTile(), (int) (uv[0] * MaterialAtlas.COLUMNS)
                    + (int) (uv[1] * MaterialAtlas.COLUMNS) * MaterialAtlas.COLUMNS);
        }
        for (int path = 1; path < paths.size(); path++) for (int vertex = 0; vertex < 6; vertex++)
            assertArrayEquals(paths.getFirst().get(vertex), paths.get(path).get(vertex));
    }

    @Test void packedAdjacentRegionsKeepSharedTextureCoordinatesAfterInterpolationAndSorting() {
        var left = face(true, AmbientQuad.Material.BLOOM, 0).withUvRect(new AmbientQuad.UvRect(0, 0, .2f, .2f));
        var right = new AmbientQuad(left.b(), left.b().add(1, 0, 0), left.c().add(1, 0, 0), left.c(),
                -1, true, true, AmbientQuad.Material.BLOOM)
                .withUvRect(new AmbientQuad.UvRect(.2f, 0, .4f, .2f));
        left = left.withPrevious(left); right = right.withPrevious(right);
        var geometry = SceneGeometry.extract(SceneSnapshot.empty(0), List.of(left, right), camera(), .5f, 1);
        var edgeUv = new java.util.HashMap<Vec3d, java.util.Set<String>>();
        final Vec3d[] point = {null};
        VertexConsumer output = (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("addVertex")) point[0] = new Vec3d((float) args[0], (float) args[1], (float) args[2]);
                    if (method.getName().equals("setUv") && point[0].x() == 1)
                        edgeUv.computeIfAbsent(point[0], ignored -> new java.util.HashSet<>())
                                .add(Float.floatToRawIntBits((float) args[0]) + ":" + Float.floatToRawIntBits((float) args[1]));
                    return proxy;
                });
        geometry.surface().emit(output);
        assertEquals(2, edgeUv.size());
        assertTrue(edgeUv.values().stream().allMatch(values -> values.size() == 1), "Shared corners cannot sample opposite sides of a repeated tile");
    }

    @Test void malformedSubrectanglesCannotSendNonfiniteOrForeignTileCoordinatesToRendering() {
        for (float[] invalid : new float[][]{{Float.NaN, 0, 1, 1}, {0, Float.POSITIVE_INFINITY, 1, 1},
                {0, 0, Float.NEGATIVE_INFINITY, 1}, {0, 0, 1, Float.NaN}, {-.01f, 0, 1, 1},
                {0, -.01f, 1, 1}, {0, 0, 1.01f, 1}, {0, 0, 1, 1.01f}, {.8f, 0, .2f, 1}, {0, .8f, 1, .2f}})
            assertThrows(IllegalArgumentException.class, () -> new AmbientQuad.UvRect(invalid[0], invalid[1], invalid[2], invalid[3]));
    }

    private static AmbientQuad face(boolean surface, AmbientQuad.Material material, int frame) {
        return new AmbientQuad(new Vec3d(0, 0, 8), new Vec3d(1, 0, 8), new Vec3d(1, 1, 8), new Vec3d(0, 1, 8),
                -1, true, surface, material, null, null, frame);
    }
    private static CameraRenderState camera() {
        var camera = new CameraRenderState(); camera.pos = Vec3.ZERO; camera.depthFar = 512; camera.cullFrustum = null;
        return camera;
    }
    private static SceneGeometry.Packed packed(AmbientQuad face) {
        var geometry = SceneGeometry.extract(SceneSnapshot.empty(0), List.of(face), camera(), .5f, 1);
        return face.afterTerrain() ? geometry.surface() : geometry.translucent();
    }
    private static List<List<float[]>> allPaths(SceneGeometry.Packed packed) {
        var paths = new ArrayList<List<float[]>>();
        for (int path = 0; path < 4; path++) {
            var uvs = new ArrayList<float[]>();
            VertexConsumer recorder = (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                    new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                        if (method.getName().equals("setUv")) uvs.add(new float[]{(float) args[0], (float) args[1]});
                        return proxy;
                    });
            switch (path) {
                case 0 -> packed.emit(recorder);
                case 1 -> packed.emitIrisParticle(recorder);
                case 2 -> packed.emitIrisEntity(recorder);
                case 3 -> packed.emitLod(recorder, new Matrix4f());
            }
            assertEquals(6, uvs.size()); paths.add(uvs);
        }
        return paths;
    }
    private static void assertBits(float expected, float actual) {
        assertEquals(Float.floatToRawIntBits(expected), Float.floatToRawIntBits(actual));
    }
}
