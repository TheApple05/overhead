package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SelectedMaterialEmissionTest {
    private static final Matrix4f PROJECTION = new Matrix4f().perspective(1.2f, 1.7f, .05f, 4096, true);

    @Test void everyRoleSubsetMatchesFilteringTheOriginalFourEmittersWithExactFluentAttributes() {
        var packed = fixture(true);
        for (int route = 0; route < 4; route++) for (int mask = 0; mask <= FrameMaterialPolicy.ALL_ROLES; mask++) {
            var expected = new Recording(packed, mask, true);
            original(packed, expected.root, route);
            var actual = new Recording(packed, mask, false);
            int forwarded = selected(packed, actual.root, route, mask);
            assertEquals(expected.events, actual.events, "Route " + route + ", mask " + mask);
            assertEquals(actual.vertices, forwarded); assertEquals(packed.selectedVertexCount(mask), forwarded);
            assertEquals(0, forwarded % 3);
        }
    }
    @Test void legacyConstructorsRetainEveryTriangleUnlessTheLegacyBitIsExplicitlyExcluded() {
        var packed = fixture(false);
        for (int route = 0; route < 4; route++) {
            var expected = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false);
            original(packed, expected.root, route);
            var actual = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false);
            assertEquals(packed.vertexCount(), selected(packed, actual.root, route, FrameMaterialPolicy.ALL_ROLES));
            assertEquals(expected.events, actual.events);
            var empty = new Recording(packed, 0, false);
            assertEquals(0, selected(packed, empty.root, route, FrameMaterialPolicy.CORE | FrameMaterialPolicy.HALO));
            assertTrue(empty.events.isEmpty());
        }
    }
    @Test void ordinaryAndCoreStreamsAreDisjointAndPreserveEachRoleInOriginalOrder() {
        var packed = fixture(true);
        for (var owner : dev.overhead.config.AtmosphereOwner.values()) {
            var policy = FrameMaterialPolicy.resolve(owner, true, true, true, "");
            int ordinary = packed.selectedVertexCount(policy.ordinaryMask());
            int core = packed.selectedVertexCount(policy.emissionMask());
            assertEquals(0, policy.ordinaryMask() & policy.emissionMask());
            assertEquals(packed.vertexCount() - (policy.softHalos() ? 0 : packed.vertexCountForRole(ShaderMaterialRoles.Role.SOFT_HALO)), ordinary + core);
            assertEquals(packed.vertexCountForRole(ShaderMaterialRoles.Role.ORGANISM_CORE), core);
        }
    }
    @Test void selectionEmitsOnlyCompleteTrianglesAndRejectsUnknownRoleBits() {
        var partial = new SceneGeometry.Packed(new float[12], new int[4], new float[8]);
        var recorder = new Recording(partial, FrameMaterialPolicy.ALL_ROLES, false);
        assertEquals(3, partial.emitNativeSelected(recorder.root, FrameMaterialPolicy.ALL_ROLES));
        assertEquals(3, recorder.vertices);
        for (int route = 0; route < 4; route++) {
            int path = route;
            assertThrows(IllegalArgumentException.class, () -> selected(partial, recorder.root, path, 16));
        }
    }
    @Test void selectedEmissionDoesNotMutateRetainedPackedStorageOrChangeSubsequentFullEmission() {
        var packed = fixture(true);
        var before = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false);
        original(packed, before.root, 3);
        for (int route = 0; route < 4; route++) selected(packed, new Recording(packed, 0, false).root, route, FrameMaterialPolicy.CORE);
        var after = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false);
        original(packed, after.root, 3); assertEquals(before.events, after.events);
        assertTrue(packed.hasShaderRoles()); assertEquals(24, packed.vertexCount());
    }

    @Test void bodyMinimumMatchesTheOriginalFilteredStreamForEveryMaskWithExactFluentAttributes() {
        var packed = fixture(true);
        for (int mask = 0; mask <= FrameMaterialPolicy.ALL_ROLES; mask++) {
            var expected = new Recording(packed, mask, true, 192); original(packed, expected.root, 3);
            var actual = new Recording(packed, mask, false);
            int forwarded = packed.emitIrisEntitySelectedBodyLit(actual.root, mask, 192);
            assertEquals(expected.events, actual.events, "Body minimum, role mask " + mask);
            assertEquals(packed.selectedVertexCount(mask), forwarded); assertEquals(actual.vertices, forwarded);
            assertEquals(0, forwarded % 3);
        }
    }

    @Test void zeroBodyMinimumIsTheExactExistingTwoArgumentSelectedEntityStream() {
        var packed = fixture(true);
        for (int mask = 0; mask <= FrameMaterialPolicy.ALL_ROLES; mask++) {
            var old = new Recording(packed, mask, false); int oldCount = packed.emitIrisEntitySelected(old.root, mask);
            var next = new Recording(packed, mask, false); int nextCount = packed.emitIrisEntitySelectedBodyLit(next.root, mask, 0);
            assertEquals(oldCount, nextCount); assertEquals(old.events, next.events);
        }
    }

    @Test void bodyMinimumNeverInfersRolesFromLegacyPayloads() {
        var packed = fixture(false);
        var expected = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false); original(packed, expected.root, 3);
        var actual = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false);
        assertEquals(packed.vertexCount(), packed.emitIrisEntitySelectedBodyLit(actual.root, FrameMaterialPolicy.ALL_ROLES, 192));
        assertEquals(expected.events, actual.events);
        var noBody = new Recording(packed, FrameMaterialPolicy.BODY, false);
        assertEquals(0, packed.emitIrisEntitySelectedBodyLit(noBody.root, FrameMaterialPolicy.BODY, 192)); assertTrue(noBody.events.isEmpty());
    }

    @Test void bodyMinimumPreservesBrighterEyesOriginalSkyAndNonBodyInputs() {
        float[] positions = new float[45], uv = new float[30]; int[] colors = new int[15];
        java.util.Arrays.fill(colors, 0x78123456);
        byte[] lights = {(byte) 0xf0, (byte) 0xff, 0x64, 0x31, 0x42};
        byte[] roles = {1, 1, 1, 2, 0};
        var packed = new SceneGeometry.Packed(positions, colors, uv, lights, roles);
        var actual = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false);
        assertEquals(15, packed.emitIrisEntitySelectedBodyLit(actual.root, FrameMaterialPolicy.ALL_ROLES, 192));
        var expected = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, true, 192); original(packed, expected.root, 3);
        assertEquals(expected.events, actual.events);
        var lightEvents = actual.events.stream().filter(event -> event.startsWith("setUv2:")).toList();
        assertEquals(List.of("setUv2:192:240", "setUv2:192:240", "setUv2:192:240",
                "setUv2:240:240", "setUv2:240:240", "setUv2:240:240",
                "setUv2:192:96", "setUv2:192:96", "setUv2:192:96",
                "setUv2:16:48", "setUv2:16:48", "setUv2:16:48",
                "setUv2:32:64", "setUv2:32:64", "setUv2:32:64"), lightEvents);
    }

    @Test void bodyMinimumDoesNotModifyRetainedStorageOrTheOriginalFourEmissionPaths() {
        var packed = fixture(true); var before = new ArrayList<List<String>>();
        for (int route = 0; route < 4; route++) {
            var record = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false); original(packed, record.root, route); before.add(List.copyOf(record.events));
        }
        packed.emitIrisEntitySelectedBodyLit(new Recording(packed, 0, false).root, FrameMaterialPolicy.ALL_ROLES, 192);
        for (int route = 0; route < 4; route++) {
            var record = new Recording(packed, FrameMaterialPolicy.ALL_ROLES, false); original(packed, record.root, route); assertEquals(before.get(route), record.events);
        }
    }

    @Test void bodyMinimumRejectsInvalidMasksAndFloorsAndNeverForwardsAPartialTriangle() {
        var partial = new SceneGeometry.Packed(new float[12], new int[4], new float[8]);
        var record = new Recording(partial, FrameMaterialPolicy.ALL_ROLES, false);
        assertEquals(3, partial.emitIrisEntitySelectedBodyLit(record.root, FrameMaterialPolicy.ALL_ROLES, 192)); assertEquals(3, record.vertices);
        assertThrows(IllegalArgumentException.class, () -> partial.emitIrisEntitySelectedBodyLit(record.root, 16, 192));
        for (int floor : new int[]{-16, 1, 191, 241, 256})
            assertThrows(IllegalArgumentException.class, () -> partial.emitIrisEntitySelectedBodyLit(record.root, FrameMaterialPolicy.ALL_ROLES, floor));
    }

    private static SceneGeometry.Packed fixture(boolean metadata) {
        int vertices = 24;
        float[] positions = new float[vertices * 3], uv = new float[vertices * 2]; int[] colors = new int[vertices];
        for (int vertex = 0; vertex < vertices; vertex++) {
            positions[vertex * 3] = vertex % 3 == 0 ? -0.0f : vertex * .125f;
            positions[vertex * 3 + 1] = (vertex % 3) * .25f;
            positions[vertex * 3 + 2] = -8 - vertex * .0625f;
            uv[vertex * 2] = vertex * .015625f; uv[vertex * 2 + 1] = .5f + vertex * .0078125f;
            colors[vertex] = 0xa0123400 | vertex;
        }
        // Include a degenerate triangle to cover the exact entity-normal fallback.
        java.util.Arrays.fill(positions, 9, 18, 0);
        byte[] light = {(byte) 0xff, (byte) 0xf0, 0, 0x31, 0x42, 0x53, 0x64, 0x75};
        byte[] roles = {0, 1, 2, 3, 3, 2, 1, 0};
        return new SceneGeometry.Packed(positions, colors, uv, light, metadata ? roles : null);
    }
    private static void original(SceneGeometry.Packed packed, VertexConsumer out, int route) {
        switch (route) {
            case 0 -> packed.emit(out); case 1 -> packed.emitLod(out, PROJECTION);
            case 2 -> packed.emitIrisParticle(out); default -> packed.emitIrisEntity(out);
        }
    }
    private static int selected(SceneGeometry.Packed packed, VertexConsumer out, int route, int mask) {
        return switch (route) {
            case 0 -> packed.emitNativeSelected(out, mask); case 1 -> packed.emitLodSelected(out, PROJECTION, mask);
            case 2 -> packed.emitIrisParticleSelected(out, mask); default -> packed.emitIrisEntitySelected(out, mask);
        };
    }
    /** Each fluent setter returns a distinct sink, proving that direct selected emission follows it. */
    private static final class Recording {
        final SceneGeometry.Packed packed;
        final int mask;
        final boolean filterReference;
        final int referenceBlockFloor;
        final List<String> events = new ArrayList<>();
        final VertexConsumer root;
        private Object expectedSink;
        private int sourceVertex = -1, vertices;
        private boolean accepted;
        Recording(SceneGeometry.Packed packed, int mask, boolean filterReference) {
            this(packed, mask, filterReference, 0);
        }
        Recording(SceneGeometry.Packed packed, int mask, boolean filterReference, int referenceBlockFloor) {
            this.packed = packed; this.mask = mask; this.filterReference = filterReference; this.referenceBlockFloor = referenceBlockFloor; root = sink(true);
        }
        private VertexConsumer sink(boolean rootSink) {
            return (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("addVertex")) {
                            assertTrue(rootSink, "Every vertex begins from the original consumer");
                            sourceVertex++;
                            accepted = !filterReference || (mask & (1 << packed.roleAtTriangle(sourceVertex / 3).ordinal())) != 0;
                            if (accepted) vertices++;
                        } else assertSame(expectedSink, proxy, "Every attribute must follow the previous fluent sink");
                        if (accepted) {
                            Object[] recordedArgs = args;
                            if (filterReference && referenceBlockFloor > 0 && method.getName().equals("setUv2")
                                    && packed.roleAtTriangle(sourceVertex / 3) == ShaderMaterialRoles.Role.LIT_BODY) {
                                recordedArgs = args.clone(); recordedArgs[0] = Math.max((Integer) args[0], referenceBlockFloor);
                            }
                            var event = new StringBuilder(method.getName());
                            for (Object argument : recordedArgs)
                                event.append(':').append(argument instanceof Float value ? Float.floatToRawIntBits(value) : argument);
                            events.add(event.toString());
                        }
                        expectedSink = sink(false); return expectedSink;
                    });
        }
    }
}
