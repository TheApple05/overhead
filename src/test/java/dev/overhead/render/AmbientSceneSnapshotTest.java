package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AmbientSceneSnapshotTest {
    private static final Object WORLD = new Object();

    @Test void visibleGroupsPreserveEveryNativeLodAndShaderAttributeInBothAmbientPhases() {
        Vec3d origin = new Vec3d(29_999_900, 62, -29_999_900);
        AmbientQuad body = quad(origin.add(0, 0, -20), AmbientQuad.Material.FISH, false, false)
                .withPrevious(quad(origin.add(-.25, .1, -20), AmbientQuad.Material.FISH, false, false));
        AmbientQuad halo = quad(origin.add(0, 0, -20), AmbientQuad.Material.GLOW, true, false);
        AmbientQuad water = quad(origin.add(1, 0, -12), AmbientQuad.Material.WATER_SPLASH, false, true)
                .withFrame(7).withVertexColors(0xee123456, 0xcc789abc, 0xaadef012, 0x88345678);
        var environment = AmbientSceneSnapshot.Batch.boundedPrefix(List.of(body, halo, water), 3,
                List.of(new AmbientSceneSnapshot.Range(0, 2, true), new AmbientSceneSnapshot.Range(2, 1, false)));
        var cache = new AmbientSceneSnapshot.CloudCache();
        var clouds = cache.get(List.of(quad(origin.add(0, 80, -40), AmbientQuad.Material.CLOUD, true, false)));
        var books = AmbientSceneSnapshot.Batch.raw(List.of(quad(origin.add(1, 0, -8), AmbientQuad.Material.BOOK_MENDING, true, false)));
        var publication = AmbientSceneSnapshot.compose(9, WORLD, List.of(environment, clouds, books),
                new AmbientSceneSnapshot.PublicationWork(environment.boundsEndpointVisits() + clouds.boundsEndpointVisits(), 1));
        var scene = birdScene(origin);
        for (float partial : new float[]{0, .125f, .5f, 1}) {
            var expected = SceneGeometry.extract(scene, publication.rawFaces(), camera(origin, false), partial, .8f);
            var actual = SceneGeometry.extractSnapshot(scene, publication, WORLD, camera(origin, false), partial, .8f);
            equivalent(expected, actual.geometry());
            assertEquals(5, actual.counters().facesDeliveredToInterpolation());
            assertEquals(4, actual.counters().interpolatedVertices());
        }
    }

    @Test void rejectedGroupsNeverReachInterpolationAndDoNotRefillTheSourcePrefix() {
        AmbientQuad behind = quad(new Vec3d(0, 0, 10), AmbientQuad.Material.FISH, false, false)
                .withPrevious(quad(new Vec3d(.1, 0, 11), AmbientQuad.Material.FISH, false, false));
        var batch = AmbientSceneSnapshot.Batch.boundedPrefix(Collections.nCopies(48, behind), 48,
                List.of(new AmbientSceneSnapshot.Range(0, 48, true)));
        var actual = extract(snapshot(batch), camera(Vec3d.ZERO, true), .5f);
        assertEquals(0, vertices(actual.geometry()));
        assertEquals(1, actual.counters().groupsRejected());
        assertEquals(48, actual.counters().facesRejectedByGroups());
        assertEquals(0, actual.counters().facesDeliveredToInterpolation());
        assertEquals(0, actual.counters().interpolatedVertices());

        List<AmbientQuad> many = new ArrayList<>(Collections.nCopies(8191, behind));
        many.addAll(Collections.nCopies(28, quad(new Vec3d(0, 0, -10), AmbientQuad.Material.FISH, false, false)));
        many.add(quad(new Vec3d(0, 0, -10), AmbientQuad.Material.GLOW, true, false));
        var prefix = AmbientSceneSnapshot.Batch.boundedPrefix(many, many.size(), List.of(
                new AmbientSceneSnapshot.Range(0, 8191, false), new AmbientSceneSnapshot.Range(8191, 28, true)));
        var capped = extract(snapshot(prefix), camera(Vec3d.ZERO, true), .5f);
        assertEquals(8192, capped.counters().sourcePrefixFaces());
        assertEquals(1, capped.counters().animalsRejectedBySourceCap());
        assertEquals(0, vertices(capped.geometry()));
        assertEquals(0, capped.counters().interpolatedVertices());
    }

    @Test void sweptBoundsKeepPreviousPosesAndFrustumEdgeCrossings() {
        AmbientQuad previous = quad(new Vec3d(-.3, 0, -10), AmbientQuad.Material.JELLY, false, false);
        AmbientQuad current = quad(new Vec3d(0, 0, 10), AmbientQuad.Material.JELLY, false, false).withPrevious(previous);
        var batch = AmbientSceneSnapshot.Batch.boundedPrefix(List.of(current), 1, List.of(new AmbientSceneSnapshot.Range(0, 1, true)));
        var publication = snapshot(batch);
        AABB bounds = batch.groups().getFirst().sweptBounds();
        for (float partial : new float[]{0, .01f, .25f, .5f, .75f, 1}) {
            contains(bounds, current.a(partial)); contains(bounds, current.b(partial));
            contains(bounds, current.c(partial)); contains(bounds, current.d(partial));
            var expected = SceneGeometry.extract(SceneSnapshot.empty(0), publication.rawFaces(), camera(Vec3d.ZERO, true), partial, 0);
            var actual = extract(publication, camera(Vec3d.ZERO, true), partial);
            equivalent(expected, actual.geometry());
            assertEquals(0, actual.counters().groupsRejected());
        }
    }

    @Test void fourUlpPaddingContainsCancellationBeyondRawEndpointBounds() {
        for (double from : new double[]{-30_000_000, 30_000_000}) {
            double to = Math.copySign(.1, -from);
            AmbientQuad previous = plane(from), current = plane(to).withPrevious(previous);
            var batch = AmbientSceneSnapshot.Batch.boundedPrefix(List.of(current), 1, List.of(new AmbientSceneSnapshot.Range(0, 1, true)));
            AABB bounds = batch.groups().getFirst().sweptBounds();
            assertNotNull(bounds);
            assertTrue(current.a(1).x() < Math.min(from, to) || current.a(1).x() > Math.max(from, to),
                    "Fixture must exercise rounded interpolation outside the raw endpoint box");
            for (double partial : new double[]{0, .000001, .125, .5, .999999, 1}) {
                contains(bounds, current.a(partial)); contains(bounds, current.b(partial));
                contains(bounds, current.c(partial)); contains(bounds, current.d(partial));
            }
        }
    }

    @Test void malformedRangesAndUnknownBoundsKeepTheLegacyFacePath() {
        var faces = List.of(quad(new Vec3d(0, 0, -10), AmbientQuad.Material.FISH, false, false),
                quad(new Vec3d(1, 0, -12), AmbientQuad.Material.GLOW, true, true));
        List<List<AmbientSceneSnapshot.Range>> malformed = new ArrayList<>();
        malformed.add(List.of(new AmbientSceneSnapshot.Range(-1, 1, true)));
        malformed.add(List.of(new AmbientSceneSnapshot.Range(0, 0, true)));
        malformed.add(List.of(new AmbientSceneSnapshot.Range(0, 3, true)));
        malformed.add(List.of(new AmbientSceneSnapshot.Range(Integer.MAX_VALUE, 1, true)));
        malformed.add(List.of(new AmbientSceneSnapshot.Range(0, 2, true), new AmbientSceneSnapshot.Range(1, 1, true)));
        malformed.add(Arrays.asList((AmbientSceneSnapshot.Range) null));
        malformed.add(null);
        var expected = SceneGeometry.extract(SceneSnapshot.empty(0), faces, camera(Vec3d.ZERO, true), .5f, 0);
        for (var ranges : malformed) {
            var actual = extract(snapshot(AmbientSceneSnapshot.Batch.boundedPrefix(faces, 2, ranges)), camera(Vec3d.ZERO, true), .5f);
            equivalent(expected, actual.geometry());
            assertEquals(1, actual.counters().invalidMetadataBatches());
            assertEquals(2, actual.counters().facesDeliveredToInterpolation());
        }
        AmbientQuad bad = new AmbientQuad(new Vec3d(Double.NaN, 0, -10), Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO, -1, true);
        var unknownFaces = Arrays.asList(faces.getFirst(), bad, null);
        var unknown = AmbientSceneSnapshot.Batch.boundedPrefix(unknownFaces, 3, List.of(new AmbientSceneSnapshot.Range(0, 3, false)));
        assertNull(unknown.groups().getFirst().sweptBounds());
        var actual = extract(snapshot(unknown), camera(Vec3d.ZERO, true), 0);
        equivalent(SceneGeometry.extract(SceneSnapshot.empty(0), unknownFaces, camera(Vec3d.ZERO, true), 0, 0), actual.geometry());
        assertEquals(1, actual.counters().unknownBoundsGroups());
    }

    @Test void wholeAnimalsAreNotTruncatedByEitherSourceOrRemainingOutputBudget() {
        AmbientQuad face = quad(new Vec3d(0, 0, -10), AmbientQuad.Material.FISH, false, false);
        List<AmbientQuad> source = new ArrayList<>(Collections.nCopies(8191 + 28, face));
        var batch = AmbientSceneSnapshot.Batch.boundedPrefix(source, source.size(), List.of(new AmbientSceneSnapshot.Range(8191, 28, true)));
        var actual = extract(snapshot(batch), camera(Vec3d.ZERO, false), 0);
        assertEquals(8191 * 6, actual.geometry().translucent().vertexCount());
        assertEquals(8192 * 6, SceneGeometry.extract(SceneSnapshot.empty(0), source, camera(Vec3d.ZERO, false), 0, 0).translucent().vertexCount());

        List<SceneSnapshot.Aurora> auroras = new ArrayList<>();
        for (int i = 0; i < 21; i++) auroras.add(new SceneSnapshot.Aurora(new Vec3d(100, 50, i), 100, 0, .4f, i));
        var sky = new SceneSnapshot(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), auroras);
        var shortBatch = AmbientSceneSnapshot.Batch.boundedPrefix(Collections.nCopies(178, face), 178,
                List.of(new AmbientSceneSnapshot.Range(150, 28, true)));
        var output = SceneGeometry.extractSnapshot(sky, snapshot(shortBatch), WORLD, camera(Vec3d.ZERO, false), 0, 0);
        assertEquals(1, output.counters().animalsRejectedByOutputBudget());
        assertEquals(150, output.counters().facesDeliveredToInterpolation());
        assertEquals((21 * 512 + 150) * 6, output.geometry().translucent().vertexCount());
    }

    @Test void cloudGroupsReuseExactImmutableListIdentityAndResetAcrossClear() {
        AmbientQuad face = quad(new Vec3d(0, 100, -100), AmbientQuad.Material.CLOUD, true, false);
        var published = List.copyOf(Collections.nCopies(65, face));
        var cache = new AmbientSceneSnapshot.CloudCache();
        var first = cache.get(published);
        assertEquals(2, first.groups().size());
        assertEquals(64, first.groups().getFirst().quadCount());
        assertEquals(1, first.groups().getLast().quadCount());
        assertEquals(65 * 4, first.boundsEndpointVisits());
        assertSame(first, cache.get(published));
        assertSame(first.groups().getFirst(), cache.get(published).groups().getFirst());
        assertEquals(1, cache.builds());
        var equalNewList = Collections.unmodifiableList(new ArrayList<>(published));
        assertNotSame(first, cache.get(equalNewList));
        assertEquals(2, cache.builds());
        cache.clear();
        assertNotSame(first, cache.get(published));
        assertEquals(1, cache.builds());
    }

    @Test void retainedGenerationsRemainImmutableAndWorldMismatchDrawsNothing() {
        List<AmbientQuad> mutable = new ArrayList<>(List.of(quad(new Vec3d(0, 0, -10), AmbientQuad.Material.FISH, false, false)));
        var batch = AmbientSceneSnapshot.Batch.boundedPrefix(mutable, 1, List.of(new AmbientSceneSnapshot.Range(0, 1, true)));
        var retained = snapshot(batch);
        var before = extract(retained, camera(Vec3d.ZERO, false), 0).geometry();
        mutable.clear();
        var nextWorld = new Object();
        var next = AmbientSceneSnapshot.compose(2, nextWorld, List.of(AmbientSceneSnapshot.Batch.raw(List.of())), AmbientSceneSnapshot.PublicationWork.NONE);
        assertEquals(1, retained.rawFaces().size());
        assertThrows(UnsupportedOperationException.class, () -> retained.rawFaces().clear());
        equivalent(before, extract(retained, camera(Vec3d.ZERO, false), 0).geometry());
        var stale = SceneGeometry.extractSnapshot(birdScene(Vec3d.ZERO), retained, nextWorld, camera(Vec3d.ZERO, false), 0, 0);
        assertTrue(stale.counters().staleWorld());
        assertEquals(0, vertices(stale.geometry()));
        assertEquals(0, vertices(SceneGeometry.extractSnapshot(SceneSnapshot.empty(0), next, nextWorld, camera(Vec3d.ZERO, false), 0, 0).geometry()));
        assertEquals(0, vertices(extract(AmbientSceneSnapshot.empty(3), camera(Vec3d.ZERO, false), 0).geometry()));
    }

    @Test void legacyProfilerTargetRemainsOneMethodWithoutAnExtractOverload() {
        assertEquals(1, Arrays.stream(SceneGeometry.class.getDeclaredMethods()).filter(method -> method.getName().equals("extract")).count());
        assertEquals(1, Arrays.stream(SceneGeometry.class.getDeclaredMethods()).filter(method -> method.getName().equals("extractSnapshot")).count());
    }

    private static AmbientSceneSnapshot snapshot(AmbientSceneSnapshot.Batch batch) {
        return AmbientSceneSnapshot.compose(1, WORLD, List.of(batch), new AmbientSceneSnapshot.PublicationWork(batch.boundsEndpointVisits(), 0));
    }
    private static SceneGeometry.SnapshotExtraction extract(AmbientSceneSnapshot snapshot, CameraRenderState camera, float partial) {
        return SceneGeometry.extractSnapshot(SceneSnapshot.empty(0), snapshot, WORLD, camera, partial, 0);
    }
    private static SceneSnapshot birdScene(Vec3d origin) {
        return new SceneSnapshot(0, List.of(new SceneSnapshot.Bird(1, BirdType.GULL, origin.add(0, 0, -8), origin.add(.25, 0, -8),
                0, 0, 0, .4f, 1, 1)), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }
    private static CameraRenderState camera(Vec3d origin, boolean frustum) {
        var camera = new CameraRenderState();
        camera.initialized = true; camera.pos = new Vec3(origin.x(), origin.y(), origin.z()); camera.depthFar = 1000;
        camera.cullFrustum = frustum ? new Frustum(new Matrix4f(), new Matrix4f().perspective((float) Math.PI / 2, 1, .05f, 1024)) : null;
        if (frustum) camera.cullFrustum.prepare(origin.x(), origin.y(), origin.z());
        return camera;
    }
    private static AmbientQuad quad(Vec3d origin, AmbientQuad.Material material, boolean emissive, boolean surface) {
        return new AmbientQuad(origin.add(-.25, -.25, 0), origin.add(.25, -.25, 0), origin.add(.25, .25, 0), origin.add(-.25, .25, 0),
                0xff79bade, emissive, surface, material);
    }
    private static AmbientQuad plane(double x) {
        return new AmbientQuad(new Vec3d(x, 0, -10), new Vec3d(x, 1, -10), new Vec3d(x, 1, -11), new Vec3d(x, 0, -11), -1, true);
    }
    private static void contains(AABB bounds, Vec3d point) {
        assertTrue(point.x() >= bounds.minX && point.x() <= bounds.maxX && point.y() >= bounds.minY && point.y() <= bounds.maxY
                && point.z() >= bounds.minZ && point.z() <= bounds.maxZ, "Swept bounds missed interpolated vertex " + point);
    }
    private static int vertices(SceneGeometry geometry) {
        return geometry.solid().vertexCount() + geometry.translucent().vertexCount() + geometry.surface().vertexCount();
    }
    private static void equivalent(SceneGeometry expected, SceneGeometry actual) {
        for (int phase = 0; phase < 3; phase++) {
            var a = List.of(expected.solid(), expected.translucent(), expected.surface()).get(phase);
            var b = List.of(actual.solid(), actual.translucent(), actual.surface()).get(phase);
            for (int route = 0; route < 4; route++) assertEquals(record(a, route), record(b, route), "Packed attribute mismatch");
        }
    }
    private static List<String> record(SceneGeometry.Packed packed, int route) {
        Recorder recorder = new Recorder();
        switch (route) {
            case 0 -> packed.emit(recorder);
            case 1 -> packed.emitLod(recorder, new Matrix4f().perspective(1.2f, 1.7f, .05f, 4096, true));
            case 2 -> packed.emitIrisParticle(recorder);
            default -> packed.emitIrisEntity(recorder);
        }
        return recorder.attributes;
    }
    private static final class Recorder implements VertexConsumer {
        final List<String> attributes = new ArrayList<>();
        private VertexConsumer values(String name, float... values) {
            StringBuilder value = new StringBuilder(name);
            for (float component : values) value.append(':').append(Float.floatToRawIntBits(component));
            attributes.add(value.toString()); return this;
        }
        @Override public VertexConsumer addVertex(float x, float y, float z) { return values("v", x, y, z); }
        @Override public VertexConsumer setColor(int color) { attributes.add("c:" + color); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setUv(float u, float v) { return values("uv", u, v); }
        @Override public VertexConsumer setUv1(int u, int v) { attributes.add("uv1:" + u + ':' + v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { attributes.add("uv2:" + u + ':' + v); return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return values("uv3", u, v); }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return values("n", x, y, z); }
        @Override public VertexConsumer setLineWidth(float width) { return values("line", width); }
    }
}
