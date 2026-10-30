package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class AmbientQueueScratchTest {
    private static final Object WORLD = new Object();
    @BeforeEach void cold() { SceneGeometry.invalidateExtractionScratch(); }
    @AfterEach void discard() { SceneGeometry.invalidateExtractionScratch(); }

    @Test void retainedAllFourStreamsSurviveGrowthCompactAndShaderModeFlipsWithoutAliasingScratch() throws Exception {
        var source = fixture(65, true);
        SceneGeometry retained = extract(source, true, WORLD);
        var before = streams(retained);
        Object cache = cached();
        Object[] firstFaces = (Object[]) field(field(cache, "transparent"), "faces");
        assertIdleCleared(cache);
        assertDisjoint(retained, cache);
        var compatibility = AmbientFaceList.compatibilityWork();
        for (int count : new int[]{0, 1, 17, 33, 129, 8192, 65}) {
            extract(fixture(count, count >= 6), count % 2 == 1, WORLD);
            assertIdleCleared(cache);
            for (String phase : List.of("transparent", "surfaces")) for (String name : List.of("faces", "distances", "compactFaces", "shaderRoles", "sortIndices", "sortScratch")) {
                Object array = field(field(cache, phase), name);
                if (array != null) assertTrue(java.lang.reflect.Array.getLength(array) <= 10_920, "Scratch capacity escaped the original quad cap");
            }
        }
        assertEquals(compatibility, AmbientFaceList.compatibilityWork());
        assertEquals(before, streams(retained));
        assertNotSame(firstFaces, field(field(cache, "transparent"), "faces"));
        for (boolean roles : new boolean[]{false, true, false, true}) {
            SceneGeometry warmed = extract(source, roles, WORLD);
            SceneGeometry.invalidateExtractionScratch();
            SceneGeometry fresh = extract(source, roles, WORLD);
            assertEquals(streams(fresh), streams(warmed));
            assertDisjoint(warmed, cached());
        }
        assertEquals(before, streams(retained));
    }

    @Test void normalAndCompactAcceptedSlotsOverwriteThePreviousShaderAndFaceIndices() throws Exception {
        var mixed = fixture(65, true);
        var first = extract(mixed, true, WORLD);
        Object cache = cached(), queue = field(cache, "transparent");
        Object faces = field(queue, "faces"), compact = field(queue, "compactFaces"), roles = field(queue, "shaderRoles");
        Object indices = field(queue, "sortIndices"), scratch = field(queue, "sortScratch");
        SceneGeometry ordinary = extract(fixture(65, false), false, WORLD);
        assertSame(faces, field(queue, "faces")); assertSame(compact, field(queue, "compactFaces"));
        assertSame(roles, field(queue, "shaderRoles")); assertSame(indices, field(queue, "sortIndices")); assertSame(scratch, field(queue, "sortScratch"));
        assertFalse(ordinary.translucent().hasShaderRoles()); assertFalse(ordinary.surface().hasShaderRoles());
        assertEquals(streams(first), streams(extract(mixed, true, WORLD)));
        assertIdleCleared(cache);
    }

    @Test void anActualNestedExtractionCannotClearOrBorrowTheOuterActiveQueues() throws Exception {
        var inputs = List.of(quad(1, false), quad(2, true), quad(3, false));
        var expected = streams(raw(inputs));
        var innerInputs = List.of(quad(8, true), quad(9, false));
        var expectedInner = streams(raw(innerInputs));
        var inner = new AtomicReference<SceneGeometry>(); var once = new AtomicBoolean();
        List<AmbientQuad> reentrant = new AbstractList<>() {
            @Override public int size() { return inputs.size(); }
            @Override public AmbientQuad get(int index) {
                if (index == 2 && once.compareAndSet(false, true)) {
                    try {
                        Object cache = cached(), queue = field(cache, "transparent");
                        Object array = field(queue, "faces");
                        assertTrue((boolean) field(cache, "leased"));
                        inner.set(raw(innerInputs));
                        assertSame(cache, cached()); assertSame(array, field(queue, "faces"));
                        assertSame(inputs.getFirst(), ((Object[]) array)[0]);
                        assertTrue((boolean) field(cache, "leased"));
                    } catch (Exception error) { throw new AssertionError(error); }
                }
                return inputs.get(index);
            }
        };
        SceneGeometry outer = raw(reentrant);
        assertTrue(once.get()); assertEquals(expected, streams(outer)); assertEquals(expectedInner, streams(inner.get()));
        extract(fixture(129, true), true, WORLD);
        assertEquals(expected, streams(outer)); assertEquals(expectedInner, streams(inner.get()));
        assertIdleCleared(cached());
    }

    @Test void concurrentExtractionThreadsHaveIndependentStorageAndRetainedOutputs() throws Exception {
        var inputs = List.of(quad(4, false), quad(5, true));
        var expected = streams(raw(inputs)); var entered = new CountDownLatch(2);
        var holders = new ConcurrentHashMap<Long, Object>();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var work = (java.util.concurrent.Callable<SceneGeometry>) () -> raw(new AbstractList<AmbientQuad>() {
                @Override public int size() { return inputs.size(); }
                @Override public AmbientQuad get(int index) {
                    if (index == 0) {
                        try {
                            holders.put(Thread.currentThread().threadId(), cached()); entered.countDown();
                            assertTrue(entered.await(10, TimeUnit.SECONDS), "Extraction threads failed to overlap");
                        } catch (Exception error) { throw new AssertionError(error); }
                    }
                    return inputs.get(index);
                }
            });
            var first = workers.submit(work); var second = workers.submit(work);
            assertEquals(expected, streams(first.get(15, TimeUnit.SECONDS)));
            assertEquals(expected, streams(second.get(15, TimeUnit.SECONDS)));
        }
        assertEquals(2, holders.size()); var all = new ArrayList<>(holders.values());
        assertNotSame(all.get(0), all.get(1));
        for (String phase : List.of("transparent", "surfaces"))
            assertNotSame(field(field(all.get(0), phase), "faces"), field(field(all.get(1), phase), "faces"));
        for (Object holder : all) assertIdleCleared(holder);
    }

    @Test void anExceptionAfterAcceptedFacesReleasesAndDiscardsPartiallyUpdatedStorage() throws Exception {
        var inputs = List.of(quad(1, false), quad(2, true));
        Object[] observed = new Object[1];
        List<AmbientQuad> broken = new AbstractList<>() {
            @Override public int size() { return 3; }
            @Override public AmbientQuad get(int index) {
                if (index == 2) {
                    try { observed[0] = field(field(cached(), "transparent"), "faces"); }
                    catch (Exception error) { throw new AssertionError(error); }
                    throw new IllegalArgumentException("fixture source stopped after both phases accepted a face");
                }
                return inputs.get(index);
            }
        };
        assertThrows(IllegalArgumentException.class, () -> raw(broken));
        assertNotNull(observed[0]); assertTrue(Arrays.stream((Object[]) observed[0]).allMatch(value -> value == null));
        assertIdleDiscarded(cached());
        var next = raw(inputs); SceneGeometry.invalidateExtractionScratch();
        assertEquals(streams(raw(inputs)), streams(next));
    }

    @Test void ownerInvalidationDefersDiscardUntilTheOuterExtractionAndNestedFallbackFinish() throws Exception {
        var inputs = List.of(quad(1, false), quad(2, true), quad(3, false));
        var expected = streams(raw(inputs)); var once = new AtomicBoolean();
        SceneGeometry outer = raw(new AbstractList<AmbientQuad>() {
            @Override public int size() { return inputs.size(); }
            @Override public AmbientQuad get(int index) {
                if (index == 2 && once.compareAndSet(false, true)) {
                    try {
                        Object cache = cached(), array = field(field(cache, "transparent"), "faces");
                        SceneGeometry.invalidateExtractionScratch();
                        assertTrue((boolean) field(cache, "leased")); assertTrue((boolean) field(cache, "discardOnReturn"));
                        assertSame(inputs.getFirst(), ((Object[]) array)[0]);
                        raw(List.of(quad(8, false)));
                        assertSame(array, field(field(cache, "transparent"), "faces"));
                    } catch (Exception error) { throw new AssertionError(error); }
                }
                return inputs.get(index);
            }
        });
        assertTrue(once.get()); assertEquals(expected, streams(outer)); assertIdleDiscarded(cached());
    }

    @Test void anotherThreadInvalidatesByEpochWithoutTouchingAnActiveOwnerOrCreatingItsOwnCache() throws Exception {
        var inputs = List.of(quad(1, false), quad(2, true), quad(3, false));
        var expected = streams(raw(inputs)); var once = new AtomicBoolean();
        try (var worker = Executors.newSingleThreadExecutor()) {
            SceneGeometry outer = raw(new AbstractList<AmbientQuad>() {
                @Override public int size() { return inputs.size(); }
                @Override public AmbientQuad get(int index) {
                    if (index == 2 && once.compareAndSet(false, true)) {
                        try {
                            Object cache = cached(), array = field(field(cache, "transparent"), "faces");
                            worker.submit(() -> {
                                SceneGeometry.invalidateExtractionScratch();
                                try { assertNull(local().get()); } catch (Exception error) { throw new AssertionError(error); }
                            }).get(10, TimeUnit.SECONDS);
                            assertTrue((boolean) field(cache, "leased")); assertSame(inputs.getFirst(), ((Object[]) array)[0]);
                        } catch (Exception error) { throw new AssertionError(error); }
                    }
                    return inputs.get(index);
                }
            });
            assertEquals(expected, streams(outer));
        }
        assertTrue(once.get()); assertIdleDiscarded(cached());
    }

    @Test void idleInvalidationAndWorldMismatchCannotChangeAlreadySubmittedArrays() throws Exception {
        var source = fixture(33, true); SceneGeometry retained = extract(source, true, WORLD); var before = streams(retained);
        Object cache = cached(); SceneGeometry.invalidateExtractionScratch(); assertIdleDiscarded(cache);
        var mismatch = SceneGeometry.extractSnapshotWithShaderRolesWithinRange(SceneSnapshot.empty(0), source, new Object(), camera(),
                .625f, .5f, RenderRangePolicy.UNRESTRICTED);
        assertTrue(mismatch.counters().staleWorld()); assertEquals(0, mismatch.geometry().translucent().vertexCount());
        extract(fixture(129, false), false, WORLD);
        assertEquals(before, streams(retained)); assertIdleCleared(cache);
    }

    @Test void standaloneReflectionSortKeepsTiesSignedZeroAndZeroOrOneElementAfterBufferReuse() throws Exception {
        Class<?> type = Class.forName(SceneGeometry.class.getName() + "$AmbientQueue");
        var constructor = type.getDeclaredConstructor(); constructor.setAccessible(true); Object queue = constructor.newInstance();
        assertNull(field(queue, "faces")); assertNull(field(queue, "distances"));
        double[] keys = {0, -0.0, 8, Double.NaN, Double.POSITIVE_INFINITY, 8,
                Double.longBitsToDouble(0x7ff8000000000001L), Double.NEGATIVE_INFINITY, 0, -0.0};
        var distances = type.getDeclaredField("distances"); distances.setAccessible(true); distances.set(queue, keys);
        var size = type.getDeclaredField("size"); size.setAccessible(true); size.setInt(queue, keys.length);
        var sort = type.getDeclaredMethod("sort"); sort.setAccessible(true);
        var slot = type.getDeclaredMethod("slot", int.class); slot.setAccessible(true);
        Integer[] expected = new Integer[keys.length]; for (int i = 0; i < keys.length; i++) expected[i] = i;
        Arrays.sort(expected, Comparator.comparingDouble((Integer index) -> keys[index]).reversed());
        sort.invoke(queue); Object indices = field(queue, "sortIndices"), scratch = field(queue, "sortScratch");
        for (int i = 0; i < keys.length; i++) assertEquals(expected[i], slot.invoke(queue, i));
        sort.invoke(queue); assertSame(indices, field(queue, "sortIndices")); assertSame(scratch, field(queue, "sortScratch"));
        size.setInt(queue, 1); sort.invoke(queue); assertNull(field(queue, "order")); assertEquals(0, slot.invoke(queue, 0));
        size.setInt(queue, 0); sort.invoke(queue); assertNull(field(queue, "order"));
    }

    private static CameraRenderState camera() {
        var result = new CameraRenderState(); result.initialized = true; result.pos = Vec3.ZERO; result.depthFar = 1000;
        result.cullFrustum = null; return result;
    }
    private static SceneGeometry raw(List<AmbientQuad> faces) { return SceneGeometry.extract(SceneSnapshot.empty(0), faces, camera(), .625f, .5f); }
    private static SceneGeometry extract(AmbientSceneSnapshot source, boolean roles, Object world) {
        return (roles ? SceneGeometry.extractSnapshotWithShaderRolesWithinRange(SceneSnapshot.empty(0), source, world, camera(), .625f, .5f, RenderRangePolicy.UNRESTRICTED)
                : SceneGeometry.extractSnapshotWithinRange(SceneSnapshot.empty(0), source, world, camera(), .625f, .5f, RenderRangePolicy.UNRESTRICTED)).geometry();
    }
    private static AmbientQuad quad(int index, boolean surface) {
        Vec3d center = new Vec3d(index % 3, index % 5 * .05, -8 - index % 13);
        return new AmbientQuad(center.add(-.2, -.1, 0), center.add(.2, -.1, 0), center.add(.2, .1, 0), center.add(-.2, .1, 0),
                0xb0123456 + index, true, surface, AmbientQuad.Material.FISH).withPrevious(new AmbientQuad(center.add(-.3, -.1, 0),
                center.add(.1, -.1, 0), center.add(.1, .1, 0), center.add(-.3, .1, 0), -1, true));
    }
    private static AmbientSceneSnapshot fixture(int count, boolean compact) {
        var faces = new ArrayList<AmbientQuad>(count);
        for (int i = 0; i < count; i++) faces.add(quad(i, i % 7 == 0));
        List<AmbientQuad> source = faces;
        if (compact) {
            var scratch = new PlanktonColumn.Scratch();
            for (int face = 0; face < 5; face++) {
                var q = quad(face + 3, false); scratch.color(face, q.argb());
                var corners = List.of(q.a(), q.b(), q.c(), q.d());
                for (int corner = 0; corner < 4; corner++) {
                    var point = corners.get(corner); scratch.vertex(face, corner, point.x(), point.y(), point.z());
                }
                faces.set(1 + face, null);
            }
            source = AmbientFaceList.compact(faces, List.of(scratch.freeze(1)));
        }
        var ranges = count == 0 ? List.<AmbientSceneSnapshot.Range>of() : List.of(new AmbientSceneSnapshot.Range(0, count, false,
                ShaderMaterialRoles.uniform(count, ShaderMaterialRoles.Role.ORGANISM_CORE)));
        return AmbientSceneSnapshot.compose(1, WORLD, List.of(AmbientSceneSnapshot.Batch.boundedPrefix(source, count, ranges)), AmbientSceneSnapshot.PublicationWork.NONE);
    }
    private static List<List<String>> streams(SceneGeometry geometry) {
        var result = new ArrayList<List<String>>();
        for (var packed : List.of(geometry.solid(), geometry.translucent(), geometry.surface())) for (int route = 0; route < 4; route++) {
            var values = new ArrayList<String>();
            values.add("vertices:" + packed.vertexCount() + ";roles:" + packed.hasShaderRoles());
            for (int triangle = 0; triangle < packed.vertexCount() / 3; triangle++) values.add("role:" + packed.roleAtTriangle(triangle).name());
            VertexConsumer recorder = (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                var row = new StringBuilder(method.getName());
                if (args != null) for (Object value : args) row.append('|').append(value instanceof Float f ? Integer.toHexString(Float.floatToRawIntBits(f))
                        : value instanceof Double d ? Long.toHexString(Double.doubleToRawLongBits(d)) : String.valueOf(value));
                values.add(row.toString()); return method.getReturnType() == void.class ? null : proxy;
            });
            switch (route) { case 0 -> packed.emit(recorder); case 1 -> packed.emitIrisEntity(recorder);
                case 2 -> packed.emitIrisParticle(recorder); default -> packed.emitLod(recorder, new Matrix4f()); }
            result.add(List.copyOf(values));
        }
        return List.copyOf(result);
    }
    private static ThreadLocal<?> local() throws Exception {
        var field = SceneGeometry.class.getDeclaredField("QUEUES"); field.setAccessible(true); return (ThreadLocal<?>) field.get(null);
    }
    private static Object cached() throws Exception { Object result = local().get(); assertNotNull(result); return result; }
    private static Object field(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    private static void assertIdleCleared(Object cache) throws Exception {
        assertFalse((boolean) field(cache, "leased"));
        for (String phase : List.of("transparent", "surfaces")) {
            Object queue = field(cache, phase); assertEquals(0, field(queue, "size")); assertNull(field(queue, "order"));
            Object[] references = (Object[]) field(queue, "faces");
            if (references != null) assertTrue(Arrays.stream(references).allMatch(value -> value == null), "Idle scratch retained a source reference");
        }
    }
    private static void assertIdleDiscarded(Object cache) throws Exception {
        assertIdleCleared(cache);
        for (String phase : List.of("transparent", "surfaces")) for (String name : List.of("faces", "distances", "compactFaces", "shaderRoles", "sortIndices", "sortScratch"))
            assertNull(field(field(cache, phase), name));
    }
    private static void assertDisjoint(SceneGeometry geometry, Object cache) throws Exception {
        for (var packed : List.of(geometry.solid(), geometry.translucent(), geometry.surface()))
            for (String output : List.of("positions", "colors", "uv", "shaderLight", "shaderRoles")) {
                Object values = field(packed, output); if (values == null) continue;
                for (String phase : List.of("transparent", "surfaces")) for (String scratch : List.of("faces", "distances", "compactFaces", "shaderRoles", "sortIndices", "sortScratch"))
                    assertNotSame(values, field(field(cache, phase), scratch), "Submitted array aliases scratch storage");
            }
    }
}
