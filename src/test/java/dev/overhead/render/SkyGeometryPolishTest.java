package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SkyGeometryPolishTest {
    @Test void glidingSpeciesKeepDistinctSilhouettesInTheDistantLod() {
        var gull = record(bird(BirdType.GULL, new Vec3d(0, 0, 300)).solid());
        var raptor = record(bird(BirdType.RAPTOR, new Vec3d(0, 0, 300)).solid());
        var small = record(bird(BirdType.SMALL, new Vec3d(0, 0, 300)).solid());
        assertEquals(6, gull.vertices.size()); assertEquals(6, raptor.vertices.size()); assertEquals(6, small.vertices.size());
        assertTrue(minX(gull) < minX(small) - .3, "Gulls retain swept, pointed tips in the distant silhouette");
        assertTrue(span(raptor) > span(gull) && span(gull) > span(small), "Wing span remains species-specific at equal scale");
        assertTrue(gull.vertices.stream().allMatch(Vec3d::isFinite));
    }

    @Test void curvedContrailKnotsHaveMatchingEdgesAndOpacityOnBothSidesOfEveryJoin() {
        var geometry = trail(11, true);
        var capture = record(geometry.translucent());
        assertEquals(10 * 3 * 6, capture.vertices.size(), "Three soft edge bands per segment retain the original allocation");
        var colorsAtPosition = new HashMap<Vec3d, Set<Integer>>();
        var usesAtPosition = new HashMap<Vec3d, Integer>();
        for (int i = 0; i < capture.vertices.size(); i++) {
            Vec3d p = capture.vertices.get(i);
            colorsAtPosition.computeIfAbsent(p, ignored -> new HashSet<>()).add(capture.colors.get(i));
            usesAtPosition.merge(p, 1, Integer::sum);
        }
        assertTrue(colorsAtPosition.values().stream().allMatch(colors -> colors.size() == 1),
                "Shared knot vertices must not change alpha between adjacent segments");
        assertTrue(usesAtPosition.values().stream().anyMatch(count -> count >= 6),
                "Curved segment ends reuse the same joint edges instead of opening seams");
    }

    @Test void persistentContrailEndsDissolveAndEdgesVaryWithoutAddingQuads() {
        var capture = record(trail(11, false).translucent());
        float edgeWidth = 0, interiorWidth = 0;
        var leftRight = new HashMap<Integer, double[]>();
        for (int i = 0; i < capture.vertices.size(); i++) {
            Vec3d p = capture.vertices.get(i);
            int knot = (int)Math.round(p.z() / 5);
            if (knot == 0 || knot == 10) {
                assertEquals(0, capture.colors.get(i) >>> 24, "Both retained ends dissolve longitudinally");
                edgeWidth = Math.max(edgeWidth, (float)Math.abs(p.x()));
            } else interiorWidth = Math.max(interiorWidth, (float)Math.abs(p.x()));
            var bounds = leftRight.computeIfAbsent(knot, ignored -> new double[]{Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY});
            bounds[0] = Math.min(bounds[0], p.x()); bounds[1] = Math.max(bounds[1], p.x());
        }
        assertTrue(edgeWidth < interiorWidth * .3, "Soft end caps taper before disappearing");
        assertTrue(leftRight.values().stream().anyMatch(range -> Math.abs(range[0] + range[1]) > .05),
                "Independent edge variation avoids an unbroken symmetric rectangular strip");
        assertTrue(capture.vertices.stream().allMatch(Vec3d::isFinite));
    }

    @Test void newlyArrivingTwoKnotTrailIsAlreadyVisible() {
        var capture = record(trail(2, false).translucent());
        assertEquals(18, capture.vertices.size());
        assertTrue(capture.colors.stream().anyMatch(color -> (color >>> 24) > 0));
    }

    private static SceneGeometry bird(BirdType type, Vec3d position) {
        var snapshot = new SceneSnapshot(0, List.of(new SceneSnapshot.Bird(1, type, position, position, 0, 0, 0, 0, 1, 1)),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        return SceneGeometry.extract(snapshot, List.of(), camera(), 0, 0);
    }
    private static SceneGeometry trail(int count, boolean curve) {
        var knots = new ArrayList<SceneSnapshot.Segment>();
        for (int i = 0; i < count; i++) {
            Vec3d p = new Vec3d(curve ? Math.sin(i * .35) * 4 : 0, 100, i * 5);
            knots.add(new SceneSnapshot.Segment(p, p, 2, .8f, .2f));
        }
        var snapshot = new SceneSnapshot(0, List.of(), List.of(new SceneSnapshot.Trail(17, knots)), List.of(),
                List.of(), List.of(), List.of(), List.of());
        return SceneGeometry.extract(snapshot, List.of(), camera(), 0, 0);
    }
    private static double minX(Recorder capture) { return capture.vertices.stream().mapToDouble(Vec3d::x).min().orElseThrow(); }
    private static double span(Recorder capture) {
        return capture.vertices.stream().mapToDouble(Vec3d::z).max().orElseThrow()
                - capture.vertices.stream().mapToDouble(Vec3d::z).min().orElseThrow();
    }
    private static CameraRenderState camera() {
        var camera = new CameraRenderState(); camera.pos = Vec3.ZERO; camera.depthFar = 1000;
        camera.initialized = true; camera.cullFrustum = null; return camera;
    }
    private static Recorder record(SceneGeometry.Packed geometry) { var result = new Recorder(); geometry.emit(result); return result; }
    private static final class Recorder implements VertexConsumer {
        final List<Vec3d> vertices = new ArrayList<>(); final List<Integer> colors = new ArrayList<>();
        @Override public VertexConsumer addVertex(float x, float y, float z) { vertices.add(new Vec3d(x, y, z)); return this; }
        @Override public VertexConsumer setColor(int color) { colors.add(color); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setUv(float u, float v) { assertTrue(Float.isFinite(u) && Float.isFinite(v)); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { throw new AssertionError("Unexpected overlay"); }
        @Override public VertexConsumer setUv2(int u, int v) { throw new AssertionError("Unexpected lightmap"); }
        @Override public VertexConsumer setUv3(float u, float v) { throw new AssertionError("Unexpected UV3"); }
        @Override public VertexConsumer setNormal(float x, float y, float z) { throw new AssertionError("Unexpected normal"); }
        @Override public VertexConsumer setLineWidth(float width) { throw new AssertionError("Unexpected line width"); }
    }
}
