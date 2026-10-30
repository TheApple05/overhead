package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SceneGeometryTest {
    @Test void primitiveAmbientOrderMatchesTheLegacyStableDoubleComparator() throws Exception {
        Class<?> type = Class.forName(SceneGeometry.class.getName() + "$AmbientQueue");
        var constructor = type.getDeclaredConstructor(); constructor.setAccessible(true);
        Object queue = constructor.newInstance();
        double[] keys = {0, -0.0, 8, Double.NaN, Double.POSITIVE_INFINITY, 8,
                Double.longBitsToDouble(0x7ff8000000000001L), Double.NEGATIVE_INFINITY, 0, -0.0};
        var distances = type.getDeclaredField("distances"); distances.setAccessible(true); distances.set(queue, keys);
        var size = type.getDeclaredField("size"); size.setAccessible(true); size.setInt(queue, keys.length);
        var sort = type.getDeclaredMethod("sort"); sort.setAccessible(true); sort.invoke(queue);
        var slot = type.getDeclaredMethod("slot", int.class); slot.setAccessible(true);
        Integer[] expected = new Integer[keys.length];
        for (int i = 0; i < keys.length; i++) expected[i] = i;
        Arrays.sort(expected, Comparator.comparingDouble((Integer index) -> keys[index]).reversed());
        for (int i = 0; i < keys.length; i++) assertEquals(expected[i].intValue(), slot.invoke(queue, i));
    }

    @Test void rejectedAmbientFacesDoNotAllocateQueueStorage() throws Exception {
        Class<?> type = Class.forName(SceneGeometry.class.getName() + "$AmbientQueue");
        Class<?> contextType = Class.forName(SceneGeometry.class.getName() + "$Context");
        var constructor = type.getDeclaredConstructor(); constructor.setAccessible(true);
        Object queue = constructor.newInstance();
        var contextConstructor = contextType.getDeclaredConstructor(Vec3d.class, Frustum.class, double.class,
                double.class, float.class, RenderRangePolicy.class); contextConstructor.setAccessible(true);
        Object context = contextConstructor.newInstance(Vec3d.ZERO, null, 1000.0, .5, 1f, RenderRangePolicy.UNRESTRICTED);
        var add = type.getDeclaredMethod("add", AmbientQuad.class, int.class, contextType); add.setAccessible(true);
        add.invoke(queue, quad(new Vec3d(0, 0, 8), 0x00123456), 0, context);
        add.invoke(queue, quad(new Vec3d(0, 0, 2000), -1), 0, context);
        add.invoke(queue, new AmbientQuad(null, Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO, -1, true), 0, context);
        var faces = type.getDeclaredField("faces"); faces.setAccessible(true);
        var distances = type.getDeclaredField("distances"); distances.setAccessible(true);
        var size = type.getDeclaredField("size"); size.setAccessible(true);
        assertEquals(0, size.getInt(queue)); assertNull(faces.get(queue)); assertNull(distances.get(queue));
        add.invoke(queue, quad(new Vec3d(0, 0, 8), -1), 0, context);
        assertEquals(1, size.getInt(queue));
        assertEquals(16, ((AmbientQuad[]) faces.get(queue)).length);
        assertEquals(16, ((double[]) distances.get(queue)).length);
    }

    @Test void ambientTiesKeepGeneratedFacesThenTheOriginalAmbientOrder() {
        Vec3d a = new Vec3d(0, 0, -20), b = new Vec3d(0, 0, -10);
        var trail = new SceneSnapshot.Trail(3, List.of(new SceneSnapshot.Segment(a, a, 0, .8f, .2f),
                new SceneSnapshot.Segment(b, b, 0, .8f, .2f)));
        var scene = new SceneSnapshot(0, List.of(), List.of(trail), List.of(), List.of(), List.of(), List.of(), List.of());
        var faces = List.of(new AmbientQuad(a, b, b, a, 0xff123456, true),
                new AmbientQuad(a, b, b, a, 0xffabcdef, true));
        Recorder output = record(extract(scene, faces, camera(Vec3d.ZERO), .5f).translucent());
        assertEquals(30, output.vertices.size());
        for (int vertex = 18; vertex < 24; vertex++) assertEquals(0xff123456, output.colors.get(vertex));
        for (int vertex = 24; vertex < 30; vertex++) assertEquals(0xffabcdef, output.colors.get(vertex));
    }

    @Test void exactPackingPreservesStableTiesVertexColorsUvsAndWorldPrecision() {
        Vec3d origin = new Vec3d(29_999_900, 62, -29_999_900);
        int ca = 0xff123456, cb = 0xff789abc, cc = 0xffdef012, cd = 0xff345678;
        AmbientQuad firstFar = quad(origin.add(0, 0, 20), ca)
                .withVertexColors(ca, cb, cc, cd).withMaterial(AmbientQuad.Material.WATER_SPLASH).withFrame(7);
        AmbientQuad secondFar = quad(origin.add(0, 0, 20), -1)
                .withMaterial(AmbientQuad.Material.BOOK_MENDING);
        AmbientQuad near = quad(origin.add(0, 0, 8), -1).withMaterial(AmbientQuad.Material.FISH);
        var geometry = extract(SceneSnapshot.empty(0), List.of(near, firstFar, secondFar), camera(origin), .5f);
        Recorder output = record(geometry.translucent());
        assertEquals(18, output.vertices.size());
        // Equal-distance faces must retain input order; each quad remains the same two triangles.
        int[] colors = {ca, cb, cc, ca, cc, cd};
        int[][] corners = {{0, 0}, {1, 0}, {1, 1}, {0, 0}, {1, 1}, {0, 1}};
        for (int face = 0; face < 3; face++) {
            AmbientQuad source = List.of(firstFar, secondFar, near).get(face);
            for (int vertex = 0; vertex < 6; vertex++) {
                int index = face * 6 + vertex;
                assertEquals(new Vec3d(corners[vertex][0] == 0 ? .125 : .375,
                        corners[vertex][1] == 0 ? .25 : .75, face < 2 ? 20 : 8), output.vertices.get(index));
                assertEquals(face == 0 ? colors[vertex] : -1, output.colors.get(index));
                assertEquals(Float.floatToRawIntBits(MaterialAtlas.u(source.material(), source.frame(), corners[vertex][0])),
                        Float.floatToRawIntBits(output.uvs.get(index)[0]));
                assertEquals(Float.floatToRawIntBits(MaterialAtlas.v(source.material(), source.frame(), corners[vertex][1])),
                        Float.floatToRawIntBits(output.uvs.get(index)[1]));
            }
        }
    }

    @Test void knownFaceCountsPackWholeQuadsAcrossFormerGrowthBoundariesInBothPhases() {
        for (boolean afterTerrain : new boolean[]{false, true}) for (int faces : new int[]{0, 1, 42, 43, 85, 86, 8192}) {
            var inputs = new ArrayList<AmbientQuad>(faces);
            AmbientQuad shape = quad(new Vec3d(0, 0, 8), -1);
            for (int i = 0; i < faces; i++) inputs.add(new AmbientQuad(shape.a(), shape.b(), shape.c(), shape.d(),
                    0xff000000 | i, true, afterTerrain, AmbientQuad.Material.WATER_SPLASH).withFrame(i % 9));
            var geometry = extract(SceneSnapshot.empty(0), inputs, camera(Vec3d.ZERO), 0);
            var packed = afterTerrain ? geometry.surface() : geometry.translucent();
            assertEquals(faces * 6, packed.vertexCount());
            assertEquals(0, (afterTerrain ? geometry.translucent() : geometry.surface()).vertexCount());
            Recorder output = record(packed);
            for (int face = 0; face < faces; face++) {
                assertEquals(new Vec3d(.125, .25, 8), output.vertices.get(face * 6));
                assertEquals(new Vec3d(.125, .75, 8), output.vertices.get(face * 6 + 5));
                for (int vertex = 0; vertex < 6; vertex++) assertEquals(0xff000000 | face, output.colors.get(face * 6 + vertex));
                assertEquals(Float.floatToRawIntBits(MaterialAtlas.u(AmbientQuad.Material.WATER_SPLASH, face % 9, 1)),
                        Float.floatToRawIntBits(output.uvs.get(face * 6 + 2)[0]));
            }
        }
    }

    @Test void everyMalformedCornerIsRejectedWithoutDereferencingNull() {
        Vec3d[] valid = {new Vec3d(0, 0, 8), new Vec3d(1, 0, 8), new Vec3d(1, 1, 8), new Vec3d(0, 1, 8)};
        for (int corner = 0; corner < 4; corner++) for (Vec3d invalid : new Vec3d[]{null,
                new Vec3d(Double.NaN, 0, 8), new Vec3d(0, Double.POSITIVE_INFINITY, 8), new Vec3d(0, 0, Double.NEGATIVE_INFINITY)}) {
            Vec3d[] vertices = valid.clone(); vertices[corner] = invalid;
            AmbientQuad malformed = new AmbientQuad(vertices[0], vertices[1], vertices[2], vertices[3], -1, true);
            assertEquals(0, extract(SceneSnapshot.empty(0), List.of(malformed), camera(Vec3d.ZERO), 0).translucent().vertexCount());
        }
    }

    @Test void handedOffPackedArraysStayIndependentOfLaterExtractions() {
        AmbientQuad shape = quad(new Vec3d(0, 0, 8), -1);
        var first = extract(SceneSnapshot.empty(0), List.of(shape), camera(Vec3d.ZERO), 0).translucent();
        Recorder before = record(first);
        for (int count : new int[]{43, 0, 8192, 1}) {
            var next = new ArrayList<AmbientQuad>(count);
            for (int i = 0; i < count; i++) next.add(quad(new Vec3d(i % 5, 1, 16), 0xff123456));
            extract(SceneSnapshot.empty(0), next, camera(Vec3d.ZERO), .75f);
            next.clear();
        }
        Recorder after = record(first);
        assertEquals(before.vertices, after.vertices); assertEquals(before.colors, after.colors);
        for (int i = 0; i < before.uvs.size(); i++) assertArrayEquals(before.uvs.get(i), after.uvs.get(i));
    }

    @Test void finishedBuildersCannotMutateArraysRetainedByQueuedRenderState() throws Exception {
        Class<?> type = Class.forName(SceneGeometry.class.getName() + "$Builder");
        var constructor = type.getDeclaredConstructor(int.class, int.class); constructor.setAccessible(true);
        Object builder = constructor.newInstance(6, 3);
        var triangle = type.getDeclaredMethod("triangle", Vec3d.class, Vec3d.class, Vec3d.class, int.class, Vec3d.class);
        triangle.setAccessible(true);
        triangle.invoke(builder, new Vec3d(0, 0, 8), new Vec3d(1, 0, 8), new Vec3d(0, 1, 8), -1, Vec3d.ZERO);
        var finish = type.getDeclaredMethod("finish"); finish.setAccessible(true);
        var packed = (SceneGeometry.Packed) finish.invoke(builder);
        Recorder before = record(packed);
        var write = assertThrows(java.lang.reflect.InvocationTargetException.class, () ->
                triangle.invoke(builder, new Vec3d(3, 3, 8), new Vec3d(4, 3, 8), new Vec3d(3, 4, 8), 0xff123456, Vec3d.ZERO));
        assertInstanceOf(IllegalStateException.class, write.getCause());
        var repeatedFinish = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> finish.invoke(builder));
        assertInstanceOf(IllegalStateException.class, repeatedFinish.getCause());
        assertEquals(before.vertices, record(packed).vertices); assertEquals(before.colors, record(packed).colors);
    }

    @Test void surfaceBudgetUsesTheExactRemainderWithoutHalfQuads() {
        var auroras = new ArrayList<SceneSnapshot.Aurora>();
        for (int i = 0; i < 21; i++) auroras.add(new SceneSnapshot.Aurora(new Vec3d(100, 50, i), 100, 0, .4f, i));
        var sky = new SceneSnapshot(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), auroras);
        AmbientQuad shape = quad(new Vec3d(0, 0, 8), -1);
        var surfaces = new ArrayList<AmbientQuad>();
        for (int i = 0; i < 500; i++) surfaces.add(new AmbientQuad(shape.a(), shape.b(), shape.c(), shape.d(), -1, true, true));
        var geometry = extract(sky, surfaces, camera(Vec3d.ZERO), 0);
        assertTrue(geometry.translucent().vertexCount() > 0); assertTrue(geometry.surface().vertexCount() > 0);
        assertEquals(65_520, geometry.translucent().vertexCount() + geometry.surface().vertexCount());
        assertEquals(0, geometry.translucent().vertexCount() % 6); assertEquals(0, geometry.surface().vertexCount() % 6);
    }

    @Test void animationFrameUvsReachNativeIrisAndLodVertexPaths() {
        var face = quad(new Vec3d(0, 0, 8), -1).withMaterial(AmbientQuad.Material.WATER_SPLASH).withFrame(7);
        var packed = extract(SceneSnapshot.empty(0), List.of(face), camera(Vec3d.ZERO), 0).translucent();
        assertEquals(6, packed.vertexCount());
        var outputs = new ArrayList<List<float[]>>();
        for (int path = 0; path < 4; path++) {
            var uvs = new ArrayList<float[]>();
            VertexConsumer recorder = (VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                    VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                        if (method.getName().equals("setUv")) uvs.add(new float[]{(float) args[0], (float) args[1]});
                        return proxy;
                    });
            switch (path) {
                case 0 -> packed.emit(recorder);
                case 1 -> packed.emitIrisParticle(recorder);
                case 2 -> packed.emitIrisEntity(recorder);
                case 3 -> packed.emitLod(recorder, new Matrix4f());
            }
            assertEquals(6, uvs.size());
            for (float[] uv : uvs) {
                assertTrue(uv[0] >= MaterialAtlas.u(face.material(), 7, 0) && uv[0] <= MaterialAtlas.u(face.material(), 7, 1));
                assertTrue(uv[1] >= MaterialAtlas.v(face.material(), 7, 0) && uv[1] <= MaterialAtlas.v(face.material(), 7, 1));
            }
            outputs.add(uvs);
        }
        for (int path = 1; path < outputs.size(); path++) for (int corner = 0; corner < 6; corner++)
            assertArrayEquals(outputs.getFirst().get(corner), outputs.get(path).get(corner));
    }

    @Test void adjacentWaterTilesShareInterpolatedCornerColorWithoutCellSeams() {
        int dim = 0x2066ffdd, bright = 0xc066ffdd, soft = 0x7066ffdd;
        AmbientQuad left = new AmbientQuad(new Vec3d(0, 0, 8), new Vec3d(1, 0, 8),
                new Vec3d(1, 1, 8), new Vec3d(0, 1, 8), dim, true)
                .withVertexColors(dim, bright, soft, dim).withMaterial(AmbientQuad.Material.BLOOM);
        AmbientQuad right = new AmbientQuad(new Vec3d(1, 0, 8), new Vec3d(2, 0, 8),
                new Vec3d(2, 1, 8), new Vec3d(1, 1, 8), dim, true)
                .withVertexColors(bright, dim, dim, soft).withMaterial(AmbientQuad.Material.BLOOM);
        right = right.withPrevious(right);
        Recorder recorder = record(extract(SceneSnapshot.empty(0), List.of(left, right), camera(Vec3d.ZERO), .5f).translucent());
        var edgeColors = new java.util.HashMap<Vec3d, java.util.Set<Integer>>();
        for (int i = 0; i < recorder.vertices.size(); i++) {
            Vec3d point = recorder.vertices.get(i);
            if (point.x() == 1) edgeColors.computeIfAbsent(point, ignored -> new java.util.HashSet<>()).add(recorder.colors.get(i));
        }
        assertEquals(java.util.Set.of(bright), edgeColors.get(new Vec3d(1, 0, 8)));
        assertEquals(java.util.Set.of(soft), edgeColors.get(new Vec3d(1, 1, 8)));
        assertEquals(12, recorder.vertices.size());
    }

    @Test void animatedAmbientFacesInterpolateInWorldSpaceWithoutRetainingSnapshotChains() {
        Vec3d origin = new Vec3d(29_999_900, 61, -29_999_900);
        AmbientQuad old = quad(origin, -1);
        AmbientQuad current = quad(origin.add(.5, .25, 0), -1).withPrevious(old)
                .withMaterial(AmbientQuad.Material.FISH);
        var before = record(extract(SceneSnapshot.empty(0), List.of(current), camera(origin), 0).translucent());
        var middle = record(extract(SceneSnapshot.empty(0), List.of(current), camera(origin), .5f).translucent());
        var after = record(extract(SceneSnapshot.empty(0), List.of(current), camera(origin), 1).translucent());
        assertEquals(new Vec3d(.125, .25, 0), before.vertices.getFirst());
        assertEquals(new Vec3d(.375, .375, 0), middle.vertices.getFirst());
        assertEquals(new Vec3d(.625, .5, 0), after.vertices.getFirst());
        AmbientQuad following = quad(origin.add(1, .5, 0), -1).withPrevious(current);
        assertEquals(current.a(), following.previous().a());
        assertEquals(old.a(), current.previous().a());
        assertEquals(AmbientQuad.Material.FISH, current.material());
    }

    @Test void surfaceFoamAndSubmergedGeometryUseSeparateCompositingStages() {
        AmbientQuad underwater = quad(new Vec3d(0, 0, 8), 0x8866bbdd);
        AmbientQuad foam = new AmbientQuad(underwater.a(), underwater.b(), underwater.c(), underwater.d(), 0xaaffffff, false, true);
        var geometry = extract(SceneSnapshot.empty(0), List.of(underwater, foam), camera(Vec3d.ZERO), 0);
        assertEquals(6, geometry.translucent().vertexCount());
        assertEquals(6, geometry.surface().vertexCount());
        assertEquals(record(geometry.translucent()).vertices, record(geometry.surface()).vertices);
        assertNotEquals(record(geometry.translucent()).colors, record(geometry.surface()).colors);
    }

    @Test void irisEntityVerticesPreserveColorAndSupplyFinitePbrAttributes() {
        var geometry = new SceneGeometry.Packed(new float[]{0,0,0, 1,0,0, 0,1,0,
                2,2,2, 2,2,2, 2,2,2}, new int[]{0x22abcdef,0x44abcdef,0x66abcdef, -1,-1,-1});
        var normals = new ArrayList<Vec3d>();
        var uvs = new ArrayList<float[]>();
        var colors = new ArrayList<Integer>();
        int[] vertices = {0}, lightmaps = {0}, overlays = {0};
        VertexConsumer recorder = (VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (proxy, method, arguments) -> {
                    switch (method.getName()) {
                        case "addVertex" -> vertices[0]++;
                        case "setColor" -> colors.add((int) arguments[0]);
                        case "setUv" -> uvs.add(new float[]{(float) arguments[0], (float) arguments[1]});
                        case "setOverlay" -> {
                            assertEquals(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, arguments[0]); overlays[0]++;
                        }
                        case "setUv2" -> { assertEquals(240, arguments[0]); assertEquals(240, arguments[1]); lightmaps[0]++; }
                        case "setNormal" -> normals.add(new Vec3d((float) arguments[0], (float) arguments[1], (float) arguments[2]));
                        default -> throw new AssertionError("Unexpected Iris vertex attribute: " + method.getName());
                    }
                    return proxy;
                });
        geometry.emitIrisEntity(recorder);
        assertEquals(6, vertices[0]); assertEquals(6, lightmaps[0]); assertEquals(6, overlays[0]);
        assertEquals(List.of(0x22abcdef,0x44abcdef,0x66abcdef,-1,-1,-1), colors);
        assertTrue(normals.stream().allMatch(n -> n.isFinite() && Math.abs(n.length() - 1) < 1e-6));
        assertEquals(new Vec3d(0, 0, 1), normals.getFirst());
        assertEquals(new Vec3d(0, 1, 0), normals.getLast());
        for (int i = 0; i < uvs.size(); i += 3) {
            float[] a = uvs.get(i), b = uvs.get(i + 1), c = uvs.get(i + 2);
            assertNotEquals(0, (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]));
        }
    }
    @Test void worldBorderCoordinatesRetainSubBlockPrecision() {
        Vec3d offset = new Vec3d(29_999_900, 200, -29_999_900);
        var near = extract(SceneSnapshot.empty(0), List.of(quad(Vec3d.ZERO, 0xffabcdef)), camera(Vec3d.ZERO), .5f);
        var far = extract(SceneSnapshot.empty(0), List.of(quad(offset, 0xffabcdef)), camera(offset), .5f);
        Recorder a = record(near.translucent()), b = record(far.translucent());
        assertEquals(6, a.vertices.size());
        assertEquals(a.vertices, b.vertices);
        assertEquals(a.colors, b.colors);
    }

    @Test void interpolatesBirdTranslationWithoutChangingItsWorldPath() {
        var snapshot = sceneWithBird(0, 1);
        Recorder start = record(extract(snapshot, List.of(), camera(Vec3d.ZERO), 0).solid());
        Recorder middle = record(extract(snapshot, List.of(), camera(Vec3d.ZERO), .5f).solid());
        Recorder end = record(extract(snapshot, List.of(), camera(Vec3d.ZERO), 1).solid());
        assertFalse(middle.vertices.isEmpty());
        assertEquals(start.vertices.size(), middle.vertices.size());
        for (int i = 0; i < middle.vertices.size(); i++) {
            assertEquals((start.vertices.get(i).x() + end.vertices.get(i).x()) * .5,
                    middle.vertices.get(i).x(), .00001);
        }
    }

    @Test void translucentSurfacesAreSortedFarToNear() {
        var geometry = extract(SceneSnapshot.empty(0), List.of(quad(new Vec3d(0, 0, 10), 0xff123456),
                quad(new Vec3d(0, 0, 100), 0xffabcdef)), camera(Vec3d.ZERO), 0);
        Recorder output = record(geometry.translucent());
        assertEquals(12, output.vertices.size());
        assertEquals(100, output.vertices.getFirst().z(), .001);
        assertEquals(10, output.vertices.get(6).z(), .001);
    }

    @Test void invisibleBirdsAndMalformedAmbientQuadsAreOmitted() {
        AmbientQuad malformed = new AmbientQuad(new Vec3d(Double.NaN, 0, 0), Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO, -1, true);
        var geometry = extract(sceneWithBird(0, 0), List.of(malformed, quad(Vec3d.ZERO, 0x00112233)), camera(Vec3d.ZERO), 0);
        assertEquals(0, geometry.solid().vertexCount());
        assertEquals(0, geometry.translucent().vertexCount());
    }

    @Test void articulatedWingPoseChangesGeometry() {
        Recorder a = record(extract(sceneWithBird(-.7f, 1), List.of(), camera(Vec3d.ZERO), 0).solid());
        Recorder b = record(extract(sceneWithBird(.7f, 1), List.of(), camera(Vec3d.ZERO), 0).solid());
        assertEquals(a.vertices.size(), b.vertices.size());
        assertNotEquals(a.vertices, b.vertices);
    }

    @Test void extractedGeometryIsIndependentOfSubsequentListChanges() {
        var quads = new ArrayList<AmbientQuad>();
        quads.add(quad(Vec3d.ZERO, -1));
        var geometry = extract(SceneSnapshot.empty(0), quads, camera(Vec3d.ZERO), 0);
        quads.clear();
        assertEquals(6, record(geometry.translucent()).vertices.size());
    }

    @Test void cameraFrustumRejectsSurfacesBehindTheViewer() {
        var camera = camera(Vec3d.ZERO);
        camera.cullFrustum = new Frustum(new Matrix4f(), new Matrix4f().perspective((float) Math.PI / 2, 1, .05f, 1024));
        camera.cullFrustum.prepare(0, 0, 0);
        var forward = extract(SceneSnapshot.empty(0), List.of(quad(new Vec3d(0, 0, -10), -1)), camera, 0);
        var behind = extract(SceneSnapshot.empty(0), List.of(quad(new Vec3d(0, 0, 10), -1)), camera, 0);
        assertEquals(6, forward.translucent().vertexCount());
        assertEquals(0, behind.translucent().vertexCount());
    }

    @Test void distantSurfacesFadeBeforeTheFarPlane() {
        var near = extract(SceneSnapshot.empty(0), List.of(quad(new Vec3d(0, 0, 20), -1)), camera(Vec3d.ZERO), 0);
        var far = extract(SceneSnapshot.empty(0), List.of(quad(new Vec3d(0, 0, 900), -1)), camera(Vec3d.ZERO), 0);
        assertTrue((record(far.translucent()).colors.getFirst() >>> 24) < (record(near.translucent()).colors.getFirst() >>> 24));
    }

    @Test void cloudsKeepSolidSkyBodiesAtLowTerrainRenderDistance() {
        var camera = camera(Vec3d.ZERO);
        camera.depthFar = 192;
        AmbientQuad cloud = quad(new Vec3d(0, 0, 250), -1).withMaterial(AmbientQuad.Material.CLOUD);
        var sky = extract(SceneSnapshot.empty(0), List.of(cloud), camera, 0);
        assertEquals(6, sky.translucent().vertexCount());
        assertTrue(record(sky.translucent()).colors.stream().allMatch(color -> (color >>> 24) == 255));
        assertEquals(0, extract(SceneSnapshot.empty(0), List.of(quad(new Vec3d(0, 0, 250), -1)), camera, 0).translucent().vertexCount());
        var horizon = extract(SceneSnapshot.empty(0), List.of(quad(new Vec3d(0, 0, 490), -1)
                .withMaterial(AmbientQuad.Material.CLOUD)), camera, 0);
        assertTrue((record(horizon.translucent()).colors.getFirst() >>> 24) < 80);
    }

    @Test void rainbowsAndAurorasProduceFiniteSoftColoredGeometry() {
        var snapshot = new SceneSnapshot(10, List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new SceneSnapshot.Rainbow(new Vec3d(100, 30, 0), 80, 0, .3f)),
                List.of(new SceneSnapshot.Aurora(new Vec3d(200, 100, 0), 150, 0, .45f, 2)));
        Recorder geometry = record(extract(snapshot, List.of(), camera(Vec3d.ZERO), 0).translucent());
        assertTrue(geometry.vertices.size() > 3_000);
        assertTrue(geometry.vertices.stream().allMatch(Vec3d::isFinite));
        assertTrue(geometry.colors.stream().map(c -> c & 0xffffff).distinct().count() > 30);
        assertTrue(geometry.colors.stream().allMatch(c -> (c >>> 24) < 128));
    }

    @Test void geometryAndEnvironmentInputsHaveHardMemoryCaps() {
        var auroras = new ArrayList<SceneSnapshot.Aurora>();
        for (int i = 0; i < 40; i++) auroras.add(new SceneSnapshot.Aurora(new Vec3d(100, 50, i), 100, 0, .4f, i));
        var snapshot = new SceneSnapshot(0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), auroras);
        var sky = extract(snapshot, List.of(), camera(Vec3d.ZERO), 0);
        assertEquals(65_520, sky.translucent().vertexCount());
        assertEquals(0, sky.translucent().vertexCount() % 6);
        var quads = new ArrayList<AmbientQuad>();
        for (int i = 0; i < 8_300; i++) quads.add(quad(Vec3d.ZERO, -1));
        assertEquals(8_192 * 6, extract(SceneSnapshot.empty(0), quads, camera(Vec3d.ZERO), 0).translucent().vertexCount());
    }

    @Test void emissiveAmbientColorSurvivesNightDimming() {
        AmbientQuad ordinary = quad(Vec3d.ZERO, -1);
        AmbientQuad emissive = new AmbientQuad(ordinary.a(), ordinary.b(), ordinary.c(), ordinary.d(), -1, true);
        var normal = SceneGeometry.extract(SceneSnapshot.empty(0), List.of(ordinary), camera(Vec3d.ZERO), 0, 1);
        var lit = SceneGeometry.extract(SceneSnapshot.empty(0), List.of(emissive), camera(Vec3d.ZERO), 0, 1);
        assertEquals(255, record(lit.translucent()).colors.getFirst() & 255);
        assertTrue((record(normal.translucent()).colors.getFirst() & 255) < 70);
    }

    private static SceneGeometry extract(SceneSnapshot snapshot, List<AmbientQuad> ambient, CameraRenderState camera, float partial) {
        return SceneGeometry.extract(snapshot, ambient, camera, partial, 0);
    }
    private static SceneSnapshot sceneWithBird(float wing, float alpha) {
        return new SceneSnapshot(0, List.of(new SceneSnapshot.Bird(1, BirdType.GULL,
                new Vec3d(10, 4, 0), new Vec3d(12, 4, 0), 0, 0, 0, wing, 1, alpha)),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }
    private static CameraRenderState camera(Vec3d position) {
        var camera = new CameraRenderState();
        camera.pos = new Vec3(position.x(), position.y(), position.z());
        camera.initialized = true; camera.depthFar = 1_000;
        // The default CameraRenderState frustum is an unprepared identity box. Tests that do not
        // exercise culling deliberately disable it; the dedicated frustum test prepares a real view.
        camera.cullFrustum = null;
        return camera;
    }
    private static AmbientQuad quad(Vec3d offset, int color) {
        return new AmbientQuad(offset.add(.125, .25, 0), offset.add(.375, .25, 0),
                offset.add(.375, .75, 0), offset.add(.125, .75, 0), color, false);
    }
    private static Recorder record(SceneGeometry.Packed geometry) {
        Recorder recorder = new Recorder(); geometry.emit(recorder); return recorder;
    }
    private static final class Recorder implements VertexConsumer {
        final List<Vec3d> vertices = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>();
        final List<float[]> uvs = new ArrayList<>();
        @Override public VertexConsumer addVertex(float x, float y, float z) { vertices.add(new Vec3d(x, y, z)); return this; }
        @Override public VertexConsumer setColor(int color) { colors.add(color); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setUv(float u, float v) { assertTrue(Float.isFinite(u) && Float.isFinite(v)); uvs.add(new float[]{u, v}); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { throw new AssertionError("Unexpected overlay attribute"); }
        @Override public VertexConsumer setUv2(int u, int v) { throw new AssertionError("Unexpected lightmap attribute"); }
        @Override public VertexConsumer setUv3(float u, float v) { throw new AssertionError("Unexpected UV3 attribute"); }
        @Override public VertexConsumer setNormal(float x, float y, float z) { throw new AssertionError("Unexpected normal attribute"); }
        @Override public VertexConsumer setLineWidth(float width) { throw new AssertionError("Unexpected line attribute"); }
    }
}
