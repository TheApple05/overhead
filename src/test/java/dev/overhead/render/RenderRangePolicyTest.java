package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RenderRangePolicyTest {
    private static final Object WORLD = new Object();
    private static final RenderRangePolicy NEAR = RenderRangePolicy.resolve(true, false, 6);
    private static final LodCompat.Status NONE = new LodCompat.Status(false, "none", "native-terrain", 0, false, true, true, "");

    @Test void installedIdentityRestrictsDisabledAndRetryingAdaptersEvenWhenProviderIsNone() {
        for (var status : List.of(NONE, new LodCompat.Status(false, "distanthorizons", "native-terrain", 0,
                false, true, true, "Renderer disabled."))) {
            var caps = RenderCapabilities.from(1, "OpenGL", IrisCompat.INACTIVE, status, false, true, 6);
            assertTrue(caps.lodInstalled());
            assertTrue(caps.rangePolicy().nearbyOnly());
            assertEquals(64, caps.rangePolicy().horizontalRadius());
            assertFalse(caps.fallbackReason().isBlank());
        }
        var ordinary = RenderCapabilities.from(1, "OpenGL", IrisCompat.INACTIVE, NONE, false, false, 6);
        assertSame(RenderRangePolicy.UNRESTRICTED, ordinary.rangePolicy());
    }

    @Test void combinedAndShaderLodStayNearbyWhileVerifiedNativeRoutesKeepTheirRange() {
        var dh = new LodCompat.Status(true, "distanthorizons", "dh-blaze-depth", 4096, true, true, true, "");
        var voxy = new LodCompat.Status(true, "voxy", "voxy-main-depth", 4096, true, true, true, "");
        for (var status : List.of(dh, voxy)) {
            assertSame(RenderRangePolicy.UNRESTRICTED,
                    RenderCapabilities.from(1, "OpenGL", IrisCompat.INACTIVE, status, true, true, 6).rangePolicy());
            var shader = RenderCapabilities.from(1, "OpenGL", new IrisCompat.State(true, false, true, true),
                    status, true, true, 6);
            assertFalse(shader.extendedDepth());
            assertTrue(shader.rangePolicy().nearbyOnly());
        }
        var combined = LodCompat.select(voxy, NONE, true, true);
        var caps = RenderCapabilities.from(1, "OpenGL", IrisCompat.INACTIVE, combined, true, true, 6);
        assertEquals(RenderCapabilities.LodProvider.COMBINED, caps.lodProvider());
        assertTrue(caps.rangePolicy().nearbyOnly());
    }

    @Test void minimumDistanceIsUsableAndBoundaryUsesTheWholeHorizontalBox() {
        for (int chunks : new int[]{Integer.MIN_VALUE, 0, 1, 2, 3}) {
            var policy = RenderRangePolicy.resolve(true, false, chunks);
            assertEquals(16, policy.horizontalRadius());
            assertTrue(policy.allows(new AABB(-1, -1000, -1, 1, 1000, 1), Vec3d.ZERO));
            assertFalse(policy.allows(new AABB(15, 0, 0, 17, 1, 1), Vec3d.ZERO));
        }
        assertTrue(NEAR.allows(new AABB(63, -1000, 0, 64, 1000, 0), Vec3d.ZERO));
        assertFalse(NEAR.allows(new AABB(63, 0, 0, 64.001, 1, 0), Vec3d.ZERO));
        assertFalse(NEAR.allows(new AABB(45, 0, 45, 46, 1, 46), Vec3d.ZERO));
        assertFalse(NEAR.allows(null, Vec3d.ZERO));
        assertFalse(NEAR.allowsSpan(Vec3d.ZERO, new Vec3d(Double.NaN, 0, 0), 1, Vec3d.ZERO));
    }

    @Test void sweptRangeRejectsAnEntireAnimalBeforeInterpolationAndKeepsNearbyPeers() {
        AmbientQuad nearby = quad(new Vec3d(0, 0, -10), AmbientQuad.Material.FISH);
        AmbientQuad far = quad(new Vec3d(0, 0, -80), AmbientQuad.Material.FIN);
        var publication = snapshot(List.of(nearby, far, nearby), List.of(
                new AmbientSceneSnapshot.Range(0, 2, true), new AmbientSceneSnapshot.Range(2, 1, true)));
        var extracted = grouped(publication, Vec3d.ZERO, .5f, NEAR);
        assertEquals(6, vertices(extracted.geometry()));
        assertEquals(2, extracted.counters().groupsTested());
        assertEquals(1, extracted.counters().groupsRejected());
        assertEquals(2, extracted.counters().facesRejectedByGroups());
        assertEquals(1, extracted.counters().facesDeliveredToInterpolation());
        var swept = snapshot(List.of(nearby.withPrevious(far)), List.of(new AmbientSceneSnapshot.Range(0, 1, true)));
        for (float partial : new float[]{0, .5f, 1}) {
            var result = grouped(swept, Vec3d.ZERO, partial, NEAR);
            assertEquals(0, vertices(result.geometry()));
            assertEquals(0, result.counters().interpolatedVertices());
        }
    }

    @Test void rawFacesAndBothAmbientPhasesAreBoundedWithoutCloudSkyRangeBypass() {
        var near = quad(new Vec3d(0, 0, -10), AmbientQuad.Material.FISH);
        var far = quad(new Vec3d(0, 0, -80), AmbientQuad.Material.GLOW);
        var farSurface = new AmbientQuad(far.a(), far.b(), far.c(), far.d(), -1, true, true, AmbientQuad.Material.WATER_SPLASH);
        var highNearCloud = quad(new Vec3d(0, 100, -8), AmbientQuad.Material.CLOUD);
        var farCloud = quad(new Vec3d(0, 100, -100), AmbientQuad.Material.CLOUD);
        var camera = camera(Vec3d.ZERO); camera.depthFar = 64;
        var geometry = SceneGeometry.extractWithinRange(SceneSnapshot.empty(0),
                List.of(near, far, farSurface, highNearCloud, farCloud), camera, 0, 0, NEAR);
        assertEquals(12, geometry.translucent().vertexCount());
        assertEquals(0, geometry.surface().vertexCount());
        var ordinary = SceneGeometry.extract(SceneSnapshot.empty(0), List.of(farCloud), camera, 0, 0);
        assertEquals(6, ordinary.translucent().vertexCount(), "Historical no-LOD cloud sky range remains unchanged");
    }

    @Test void largeOriginsAndCancellationCannotMoveAnAdmittedSweptAnimalOutsideTheRadius() {
        Vec3d camera = new Vec3d(29_999_990, 64, -29_999_990);
        AmbientQuad inside = quad(camera.add(0, 0, -12), AmbientQuad.Material.JELLY)
                .withPrevious(quad(camera.add(-1, 1, -11), AmbientQuad.Material.JELLY));
        assertEquals(6, vertices(grouped(snapshot(List.of(inside), List.of(new AmbientSceneSnapshot.Range(0, 1, true))),
                camera, .5f, NEAR).geometry()));
        AmbientQuad cancellation = quad(camera.add(0, 0, -12), AmbientQuad.Material.JELLY)
                .withPrevious(quad(new Vec3d(-29_999_990, 64, 29_999_990), AmbientQuad.Material.JELLY));
        var publication = snapshot(List.of(cancellation), List.of(new AmbientSceneSnapshot.Range(0, 1, true)));
        for (float partial : new float[]{0, .5f, 1}) assertEquals(0, vertices(grouped(publication, camera, partial, NEAR).geometry()));
        var box = AmbientSceneSnapshot.Batch.boundedPrefix(List.of(cancellation), 1,
                List.of(new AmbientSceneSnapshot.Range(0, 1, true))).groups().getFirst().sweptBounds();
        assertFalse(NEAR.allows(box, camera));
    }

    @Test void birdsAircraftTrailsAndMeteorsUseWholeSweptSpans() {
        SceneSnapshot near = scene(-10, -11), crosses = scene(-10, -80);
        assertTrue(vertices(SceneGeometry.extractWithinRange(near, List.of(), camera(Vec3d.ZERO), .5f, 0, NEAR)) > 0);
        assertEquals(0, vertices(SceneGeometry.extractWithinRange(crosses, List.of(), camera(Vec3d.ZERO), .5f, 0, NEAR)));
        assertTrue(vertices(SceneGeometry.extract(crosses, List.of(), camera(Vec3d.ZERO), .5f, 0)) > 0);
    }

    @Test void unrestrictedEntriesPreservePackedAttributesAndKeepOneProfilerTarget() {
        Vec3d origin = new Vec3d(29_999_990, 64, -29_999_990);
        var current = quad(origin.add(0, 0, -12), AmbientQuad.Material.JELLY)
                .withPrevious(quad(origin.add(-1, 1, -11), AmbientQuad.Material.JELLY));
        var publication = snapshot(List.of(current), List.of(new AmbientSceneSnapshot.Range(0, 1, true)));
        for (float partial : new float[]{0, .5f, 1}) {
            var expected = SceneGeometry.extract(SceneSnapshot.empty(0), publication.rawFaces(), camera(origin), partial, 0);
            equivalent(expected, grouped(publication, origin, partial, RenderRangePolicy.UNRESTRICTED).geometry());
            equivalent(expected, SceneGeometry.extractWithinRange(SceneSnapshot.empty(0), publication.rawFaces(), camera(origin),
                    partial, 0, RenderRangePolicy.UNRESTRICTED));
        }
        assertEquals(1, Arrays.stream(SceneGeometry.class.getDeclaredMethods()).filter(m -> m.getName().equals("extract")).count());
    }

    @Test void unavailableIrisAdvancesEpochButCannotPromoteRecoveryIntoTheFrozenFrame() {
        var unavailable = new IrisCompat.State(true, true, true, false, false, "API retry pending.");
        var recovered = new IrisCompat.State(true, false, true, false, true, "");
        assertTrue(RenderRangePolicy.beginsMainEpoch(unavailable.shadowPass(), unavailable.available()));
        assertFalse(RenderRangePolicy.mainPassAllowed(unavailable.shadowPass(), unavailable.available()));
        assertTrue(RenderRangePolicy.beginsMainEpoch(recovered.shadowPass(), recovered.available()));
        assertTrue(RenderRangePolicy.mainPassAllowed(recovered.shadowPass(), recovered.available()));
        for (int shadowExtraction = 0; shadowExtraction < 3; shadowExtraction++)
            assertFalse(RenderRangePolicy.beginsMainEpoch(true, true), "Actual shadows preserve the captured main epoch");
        assertTrue(RenderRangePolicy.beginsMainEpoch(false, true));
    }

    @Test void queuedDistantGeometryCannotFallBackAfterDepthOrFrameInvalidationAndShadowsNeverSubmit() {
        assertTrue(RenderRangePolicy.maySubmit(true, true, true));
        assertFalse(RenderRangePolicy.maySubmit(true, true, false));
        assertFalse(RenderRangePolicy.maySubmit(false, true, true));
        assertFalse(RenderRangePolicy.maySubmit(false, false, true));
        assertTrue(RenderRangePolicy.maySubmit(true, false, false), "Already-bounded geometry needs only native depth");
        assertTrue(RenderRangePolicy.mainPassAllowed(false, true));
        assertFalse(RenderRangePolicy.mainPassAllowed(true, true));
        assertFalse(RenderRangePolicy.mainPassAllowed(false, false));
        Object world = new Object(), gpu = new Object(), target = new Object(), view = new Object();
        var stamp = new RenderFrameStamp(1, 1, world, gpu, target, view, 1920, 1080);
        var depth = new DepthHandle<>(stamp, new Matrix4f(), new Object(), new Object(), new Object());
        for (var changed : List.of(new RenderFrameStamp(2, 1, world, gpu, target, view, 1920, 1080),
                new RenderFrameStamp(1, 2, world, gpu, target, view, 1920, 1080),
                new RenderFrameStamp(1, 1, new Object(), gpu, target, view, 1920, 1080),
                new RenderFrameStamp(1, 1, world, gpu, target, view, 1440, 810))) {
            boolean usable = depth.valid(changed, ignored -> true, ignored -> true);
            assertFalse(RenderRangePolicy.maySubmit(stamp.matches(changed), true, usable));
        }
    }

    private static SceneSnapshot scene(double currentZ, double previousZ) {
        Vec3d current = new Vec3d(0, 0, currentZ), previous = new Vec3d(0, 0, previousZ);
        return new SceneSnapshot(0, List.of(new SceneSnapshot.Bird(1, BirdType.GULL, previous, current, 0, 0, 0, .4f, 1, 1)),
                List.of(new SceneSnapshot.Trail(2, List.of(new SceneSnapshot.Segment(previous, current, 1, 1, 0),
                        new SceneSnapshot.Segment(previous.add(1, 1, -1), current.add(1, 1, -1), 1, 1, 0)))),
                List.of(new SceneSnapshot.Aircraft(3, previous, current, 0, 1)),
                List.of(new SceneSnapshot.Meteor(4, previous, current, previous.add(3, 2, 0), 1)), List.of(), List.of(), List.of());
    }
    private static AmbientSceneSnapshot snapshot(List<AmbientQuad> faces, List<AmbientSceneSnapshot.Range> ranges) {
        return AmbientSceneSnapshot.compose(1, WORLD, List.of(AmbientSceneSnapshot.Batch.boundedPrefix(faces, faces.size(), ranges)),
                AmbientSceneSnapshot.PublicationWork.NONE);
    }
    private static SceneGeometry.SnapshotExtraction grouped(AmbientSceneSnapshot snapshot, Vec3d origin, float partial, RenderRangePolicy range) {
        return SceneGeometry.extractSnapshotWithinRange(SceneSnapshot.empty(0), snapshot, WORLD, camera(origin), partial, 0, range);
    }
    private static CameraRenderState camera(Vec3d origin) {
        var camera = new CameraRenderState(); camera.initialized = true; camera.pos = new Vec3(origin.x(), origin.y(), origin.z());
        camera.depthFar = 1000; camera.cullFrustum = null; return camera;
    }
    private static AmbientQuad quad(Vec3d p, AmbientQuad.Material material) {
        return new AmbientQuad(p.add(-.25, -.25, 0), p.add(.25, -.25, 0), p.add(.25, .25, 0), p.add(-.25, .25, 0), -1, true, false, material);
    }
    private static int vertices(SceneGeometry geometry) {
        return geometry.solid().vertexCount() + geometry.translucent().vertexCount() + geometry.surface().vertexCount();
    }
    private static void equivalent(SceneGeometry expected, SceneGeometry actual) {
        for (int phase = 0; phase < 3; phase++) for (int route = 0; route < 4; route++) {
            var a = List.of(expected.solid(), expected.translucent(), expected.surface()).get(phase);
            var b = List.of(actual.solid(), actual.translucent(), actual.surface()).get(phase);
            assertEquals(attributes(a, route), attributes(b, route));
        }
    }
    private static List<String> attributes(SceneGeometry.Packed packed, int route) {
        var recorder = new Recorder();
        switch (route) { case 0 -> packed.emit(recorder); case 1 -> packed.emitLod(recorder, new Matrix4f());
            case 2 -> packed.emitIrisParticle(recorder); default -> packed.emitIrisEntity(recorder); }
        return recorder.values;
    }
    private static final class Recorder implements VertexConsumer {
        final List<String> values = new ArrayList<>();
        private VertexConsumer value(String name, float... components) {
            var s = new StringBuilder(name); for (float component : components) s.append(':').append(Float.floatToRawIntBits(component));
            values.add(s.toString()); return this;
        }
        public VertexConsumer addVertex(float x, float y, float z) { return value("v", x, y, z); }
        public VertexConsumer setColor(int color) { values.add("c:" + color); return this; }
        public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        public VertexConsumer setUv(float u, float v) { return value("uv", u, v); }
        public VertexConsumer setUv1(int u, int v) { values.add("uv1:" + u + ':' + v); return this; }
        public VertexConsumer setUv2(int u, int v) { values.add("uv2:" + u + ':' + v); return this; }
        public VertexConsumer setUv3(float u, float v) { return value("uv3", u, v); }
        public VertexConsumer setNormal(float x, float y, float z) { return value("n", x, y, z); }
        public VertexConsumer setLineWidth(float width) { return value("w", width); }
    }
}
