package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SceneGeometryShaderLightingTest {
    private static final Vec3d ORIGIN = new Vec3d(29_999_900, 62, -29_999_900);
    private static final List<AmbientQuad.Material> MIXED = List.of(AmbientQuad.Material.GLOW, AmbientQuad.Material.FISH,
            AmbientQuad.Material.JELLY, AmbientQuad.Material.FIN, AmbientQuad.Material.AAA_HALO, AmbientQuad.Material.PLANKTON,
            AmbientQuad.Material.BODY, AmbientQuad.Material.WING, AmbientQuad.Material.CLOUD, AmbientQuad.Material.PLAIN,
            AmbientQuad.Material.MANGROVE_LEAF);
    private record Attribute(String method, List<Integer> values) { }
    private record Light(int block, int sky) { }
    private enum Path { NATIVE, LOD, PARTICLE, ENTITY }

    @Test void knownAquaticBodiesUseSkyInputWhileGlowAndPrelitMaterialsKeepTheirLegacyInputOnBothIrisRoutes() {
        for (boolean surface : new boolean[]{false, true}) {
            var scene = extract(mixed(surface));
            var packed = surface ? scene.surface() : scene.translucent();
            assertEquals(MIXED.size() * 6, packed.vertexCount());
            for (Path path : new Path[]{Path.PARTICLE, Path.ENTITY}) {
                List<Light> lights = lights(packed, path);
                for (int face = 0; face < MIXED.size(); face++) {
                    Light expected = switch (MIXED.get(face)) {
                        case FISH, JELLY, FIN -> new Light(0, 240);
                        default -> new Light(240, 240);
                    };
                    for (int vertex = 0; vertex < 6; vertex++) assertEquals(expected, lights.get(face * 6 + vertex));
                }
            }
        }
    }

    @Test void nativeAndLodAttributeBytesStayIdenticalToTheExplicitLegacyPackedStream() {
        var packed = extract(mixed(false)).translucent();
        var legacy = expectedLegacyStream();
        for (Path path : new Path[]{Path.NATIVE, Path.LOD}) assertEquals(attributes(legacy, path), attributes(packed, path));
        // Shader submission cannot mutate native positions/colors/UVs or subsequent LOD data.
        attributes(packed, Path.PARTICLE); attributes(packed, Path.ENTITY);
        for (Path path : new Path[]{Path.NATIVE, Path.LOD}) assertEquals(attributes(legacy, path), attributes(packed, path));
    }

    @Test void bothHistoricalPackedConstructorsRemainFullbrightForEveryIrisVertex() {
        float[] positions = {0, 0, 8, 1, 0, 8, 0, 1, 8};
        int[] colors = {-1, 0xff123456, 0xffabcdef};
        var withDefaultUv = new SceneGeometry.Packed(positions, colors);
        var withUv = new SceneGeometry.Packed(positions, colors, new float[]{.1f, .2f, .3f, .4f, .5f, .6f});
        for (var packed : List.of(withDefaultUv, withUv)) for (Path path : new Path[]{Path.PARTICLE, Path.ENTITY})
            assertEquals(List.of(new Light(240, 240), new Light(240, 240), new Light(240, 240)), lights(packed, path));
    }

    @Test void opaqueBirdsRetainLegacyInputUntilTheirBakedDaylightAndShaderAlbedoAreSeparated() {
        var bird = new SceneSnapshot.Bird(1, BirdType.GULL, ORIGIN.add(0, 0, 8), ORIGIN.add(0, 0, 8),
                0, 0, 0, .2f, 1, 1);
        var snapshot = new SceneSnapshot(0, List.of(bird), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        var solid = SceneGeometry.extract(snapshot, List.of(), camera(), 0, 1).solid();
        assertTrue(solid.vertexCount() > 0);
        for (Path path : new Path[]{Path.PARTICLE, Path.ENTITY})
            assertTrue(lights(solid, path).stream().allMatch(light -> light.equals(new Light(240, 240))));
    }

    @Test void lightStorageIsLazyAndBoundedByTheSameAcceptedWholeTriangleBudget() throws Exception {
        var glow = mixed(false).getFirst();
        assertNull(lightStorage(extract(List.of(glow)).translucent()));
        assertNull(lightStorage(new SceneGeometry.Packed(new float[0], new int[0])));
        var fish = mixed(false).get(1);
        var many = new ArrayList<AmbientQuad>();
        for (int i = 0; i < 8300; i++) many.add(fish);
        var packed = extract(many).translucent();
        assertEquals(8192 * 6, packed.vertexCount());
        assertEquals(0, packed.vertexCount() % 6);
        assertEquals(packed.vertexCount() / 3, lightStorage(packed).length);
        assertTrue(lightStorage(packed).length <= 65_520 / 3);
    }

    @Test void growthTrimAndSealingPreserveEarlierFullbrightTrianglesAndTransferredLighting() throws Exception {
        Class<?> type = Class.forName(SceneGeometry.class.getName() + "$Builder");
        var constructor = type.getDeclaredConstructor(int.class, int.class); constructor.setAccessible(true);
        Object builder = constructor.newInstance(12, 3);
        var material = type.getDeclaredField("material"); material.setAccessible(true);
        var triangle = type.getDeclaredMethod("triangle", Vec3d.class, Vec3d.class, Vec3d.class, int.class, Vec3d.class);
        triangle.setAccessible(true);
        for (var value : List.of(AmbientQuad.Material.PLAIN, AmbientQuad.Material.FISH, AmbientQuad.Material.GLOW)) {
            material.set(builder, value);
            triangle.invoke(builder, new Vec3d(0, 0, 8), new Vec3d(1, 0, 8), new Vec3d(0, 1, 8), -1, Vec3d.ZERO);
        }
        var finish = type.getDeclaredMethod("finish"); finish.setAccessible(true);
        var packed = (SceneGeometry.Packed) finish.invoke(builder);
        assertArrayEquals(new byte[]{(byte) 0xff, (byte) 0xf0, (byte) 0xff}, lightStorage(packed));
        var builderLight = type.getDeclaredField("shaderLight"); builderLight.setAccessible(true);
        assertNull(builderLight.get(builder), "A sealed builder must relinquish the submitted lighting array too");
        for (Path path : new Path[]{Path.PARTICLE, Path.ENTITY}) {
            var expected = new ArrayList<Light>();
            for (int triangleIndex = 0; triangleIndex < 3; triangleIndex++)
                for (int corner = 0; corner < 3; corner++) expected.add(new Light(triangleIndex == 1 ? 0 : 240, 240));
            assertEquals(expected, lights(packed, path));
        }
        var write = assertThrows(InvocationTargetException.class, () -> triangle.invoke(builder,
                new Vec3d(0, 0, 16), new Vec3d(1, 0, 16), new Vec3d(0, 1, 16), -1, Vec3d.ZERO));
        assertInstanceOf(IllegalStateException.class, write.getCause());
        assertInstanceOf(IllegalStateException.class, assertThrows(InvocationTargetException.class, () -> finish.invoke(builder)).getCause());
    }

    @Test void retainedQueuedLightingAndNativeDataCannotBeChangedByLaterExtractions() {
        var retained = extract(mixed(false)).translucent();
        var originalNative = attributes(retained, Path.NATIVE);
        var originalLight = lights(retained, Path.ENTITY);
        for (var material : List.of(AmbientQuad.Material.FIN, AmbientQuad.Material.GLOW, AmbientQuad.Material.BODY)) {
            var inputs = new ArrayList<AmbientQuad>();
            for (int i = 0; i < 86; i++) inputs.add(face(material, i, false));
            extract(inputs); inputs.clear();
        }
        assertEquals(originalNative, attributes(retained, Path.NATIVE));
        assertEquals(originalLight, lights(retained, Path.ENTITY));
        assertEquals(originalLight, lights(retained, Path.PARTICLE));
    }

    private static List<AmbientQuad> mixed(boolean surface) {
        var result = new ArrayList<AmbientQuad>();
        for (int i = 0; i < MIXED.size(); i++) result.add(face(MIXED.get(i), i, surface));
        return result;
    }
    private static AmbientQuad face(AmbientQuad.Material material, int colorIndex, boolean surface) {
        return new AmbientQuad(ORIGIN.add(.125, .25, 8), ORIGIN.add(.375, .25, 8),
                ORIGIN.add(.375, .75, 8), ORIGIN.add(.125, .75, 8), 0xff345600 | colorIndex,
                true, surface, material).withFrame(2);
    }
    private static CameraRenderState camera() {
        var camera = new CameraRenderState(); camera.pos = new Vec3(ORIGIN.x(), ORIGIN.y(), ORIGIN.z());
        camera.initialized = true; camera.depthFar = 1000; camera.cullFrustum = null;
        return camera;
    }
    private static SceneGeometry extract(List<AmbientQuad> faces) {
        return SceneGeometry.extract(SceneSnapshot.empty(0), faces, camera(), .5f, 1);
    }
    private static SceneGeometry.Packed expectedLegacyStream() {
        float[] positions = new float[MIXED.size() * 18], uv = new float[MIXED.size() * 12];
        int[] colors = new int[MIXED.size() * 6];
        float[][] points = {{.125f, .25f, 8}, {.375f, .25f, 8}, {.375f, .75f, 8}, {.125f, .75f, 8}};
        int[] cornerOrder = {0, 1, 2, 0, 2, 3};
        int[][] textureCorners = {{0, 0}, {1, 0}, {1, 1}, {0, 0}, {1, 1}, {0, 1}};
        for (int face = 0; face < MIXED.size(); face++) for (int corner = 0; corner < 6; corner++) {
            int vertex = face * 6 + corner;
            System.arraycopy(points[cornerOrder[corner]], 0, positions, vertex * 3, 3);
            colors[vertex] = 0xff345600 | face;
            uv[vertex * 2] = MaterialAtlas.u(MIXED.get(face), 2, textureCorners[corner][0]);
            uv[vertex * 2 + 1] = MaterialAtlas.v(MIXED.get(face), 2, textureCorners[corner][1]);
        }
        return new SceneGeometry.Packed(positions, colors, uv);
    }
    private static byte[] lightStorage(SceneGeometry.Packed packed) throws Exception {
        var field = SceneGeometry.Packed.class.getDeclaredField("shaderLight"); field.setAccessible(true);
        return (byte[]) field.get(packed);
    }
    private static List<Light> lights(SceneGeometry.Packed packed, Path path) {
        var result = new ArrayList<Light>();
        for (Attribute value : attributes(packed, path)) if (value.method.equals("setUv2"))
            result.add(new Light(value.values.get(0), value.values.get(1)));
        return result;
    }
    private static List<Attribute> attributes(SceneGeometry.Packed packed, Path path) {
        var result = new ArrayList<Attribute>();
        VertexConsumer recorder = (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class}, (proxy, method, arguments) -> {
                    var values = new ArrayList<Integer>();
                    for (Object value : arguments) values.add(value instanceof Float number
                            ? Float.floatToRawIntBits(number) : (Integer) value);
                    result.add(new Attribute(method.getName(), List.copyOf(values)));
                    return proxy;
                });
        switch (path) {
            case NATIVE -> packed.emit(recorder);
            case LOD -> packed.emitLod(recorder, new Matrix4f().perspective(1.2f, 16f / 9, .1f, 4096, true));
            case PARTICLE -> packed.emitIrisParticle(recorder);
            case ENTITY -> packed.emitIrisEntity(recorder);
        }
        return result;
    }
}
