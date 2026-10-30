package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SatelliteGeometryTest {
    private static SceneSnapshot.Satellite pass(long id, int count, Vec3d origin) {
        var lights = new ArrayList<SceneSnapshot.SatelliteLight>();
        for (int i = 0; i < count; i++) lights.add(new SceneSnapshot.SatelliteLight(
                origin.add(i * 2, 0, -1), origin.add(i * 2, 0, 1), .8f));
        return new SceneSnapshot.Satellite(id, count > 1, lights);
    }
    private static SceneSnapshot snapshot(List<SceneSnapshot.Satellite> passes) {
        return new SceneSnapshot(5, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), passes);
    }
    private static CameraRenderState camera(Vec3d origin) {
        var result = new CameraRenderState(); result.pos = new Vec3(origin.x(), origin.y(), origin.z());
        result.depthFar = 1_000; result.initialized = true; result.cullFrustum = null; return result;
    }
    private static SceneGeometry extract(SceneSnapshot scene, CameraRenderState camera, float partial) {
        return SceneGeometry.extract(scene, List.of(), camera, partial, 1);
    }
    private static Output output(SceneGeometry.Packed packed, int emitter) {
        var result = new Output();
        VertexConsumer consumer = (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("addVertex")) result.positions.add(new Vec3d((float) args[0], (float) args[1], (float) args[2]));
                    if (method.getName().equals("setColor")) result.colors.add((int) args[0]);
                    if (method.getName().equals("setUv")) result.uvs.add(List.of((float) args[0], (float) args[1]));
                    return proxy;
                });
        switch (emitter) {
            case 0 -> packed.emit(consumer);
            case 1 -> packed.emitIrisParticle(consumer);
            case 2 -> packed.emitIrisEntity(consumer);
            case 3 -> packed.emitLod(consumer, new Matrix4f());
            default -> throw new AssertionError(emitter);
        }
        return result;
    }
    private record Output(List<Vec3d> positions, List<Integer> colors, List<List<Float>> uvs) {
        Output() { this(new ArrayList<>(), new ArrayList<>(), new ArrayList<>()); }
    }

    @Test void wholeTrainAndSinglesHaveTwoSoftLayersWithGlowUvsAndLegacyShaderRole() {
        var scene = snapshot(List.of(pass(-1, 12, new Vec3d(-12, 30, -80)),
                pass(-2, 1, new Vec3d(30, 40, -90)), pass(-3, 1, new Vec3d(-30, 40, -90))));
        var geometry = extract(scene, camera(Vec3d.ZERO), .5f);
        assertEquals(14 * 12, geometry.translucent().vertexCount());
        assertEquals(0, geometry.solid().vertexCount()); assertEquals(0, geometry.surface().vertexCount());
        for (int i = 0; i < geometry.translucent().vertexCount() / 3; i++)
            assertEquals(ShaderMaterialRoles.Role.LEGACY, geometry.translucent().roleAtTriangle(i));
        Output nativeOutput = output(geometry.translucent(), 0);
        assertTrue(nativeOutput.positions.stream().allMatch(Vec3d::isFinite));
        assertTrue(nativeOutput.colors.stream().allMatch(color -> (color & 0xffffff) == 0xe4edff || (color & 0xffffff) == 0xfff7e9));
        for (var uv : nativeOutput.uvs) {
            assertTrue(uv.get(0) >= MaterialAtlas.u(AmbientQuad.Material.GLOW, 0, 0)
                    && uv.get(0) <= MaterialAtlas.u(AmbientQuad.Material.GLOW, 0, 1));
            assertTrue(uv.get(1) >= MaterialAtlas.v(AmbientQuad.Material.GLOW, 0, 0)
                    && uv.get(1) <= MaterialAtlas.v(AmbientQuad.Material.GLOW, 0, 1));
        }
        for (int emitter = 1; emitter < 4; emitter++) assertEquals(nativeOutput, output(geometry.translucent(), emitter));
    }

    @Test void geometryDefensivelyRetainsOneTrainAndTwoSinglesAcrossFades() {
        var train = pass(-1, 12, new Vec3d(0, 20, -80));
        var single = pass(-2, 1, new Vec3d(0, 30, -70));
        assertEquals(14 * 12, extract(snapshot(List.of(train, train, single, single, single)), camera(Vec3d.ZERO), .5f).translucent().vertexCount());
    }

    @Test void trainBudgetAdmissionReservesEveryPointAndBothLayersOrAddsNothing() throws Exception {
        Class<?> contextType = Class.forName(SceneGeometry.class.getName() + "$Context");
        var constructor = contextType.getDeclaredConstructor(Vec3d.class, Frustum.class, double.class,
                double.class, float.class, RenderRangePolicy.class); constructor.setAccessible(true);
        Object context = constructor.newInstance(Vec3d.ZERO, null, 1_000.0, .5, 1f, RenderRangePolicy.UNRESTRICTED);
        var satellites = SceneGeometry.class.getDeclaredMethod("satellites", List.class, List.class, contextType);
        satellites.setAccessible(true);
        for (int free : new int[]{0, 1, 15, 16, 17}) {
            var existing = new ArrayList<>(java.util.Collections.nCopies(10_920 - free, (Object) null));
            satellites.invoke(null, existing, List.of(pass(-1, 8, new Vec3d(0, 20, -80))), context);
            assertEquals(10_920 - free + (free >= 16 ? 16 : 0), existing.size());
        }
    }

    @Test void unknownLodDepthOmitsSkyPointsWithoutMovingThemIntoTheNearbyRange() {
        var scene = snapshot(List.of(pass(-1, 8, new Vec3d(0, 20, -80))));
        var camera = camera(Vec3d.ZERO);
        assertTrue(extract(scene, camera, .5f).translucent().vertexCount() > 0);
        assertEquals(0, SceneGeometry.extractWithinRange(scene, List.of(), camera, .5f, 1,
                RenderRangePolicy.resolve(true, false, 12)).translucent().vertexCount());
        assertEquals(8 * 12, SceneGeometry.extractWithinRange(scene, List.of(), camera, .5f, 1,
                RenderRangePolicy.resolve(true, true, 12)).translucent().vertexCount());
    }

    @Test void actualFrustumAndFarPlaneRejectPointsAndNeverPullThemToCamera() {
        var camera = camera(Vec3d.ZERO);
        camera.cullFrustum = new Frustum(new Matrix4f(), new Matrix4f().perspective((float) Math.PI / 2, 1, .05f, 1_000));
        camera.cullFrustum.prepare(0, 0, 0);
        assertEquals(12, extract(snapshot(List.of(pass(-1, 1, new Vec3d(0, 20, -80)))), camera, .5f).translucent().vertexCount());
        assertEquals(0, extract(snapshot(List.of(pass(-1, 1, new Vec3d(0, 20, 80)))), camera, .5f).translucent().vertexCount());
        assertEquals(0, extract(snapshot(List.of(pass(-1, 1, new Vec3d(0, 20, -1_200)))), camera, .5f).translucent().vertexCount());
    }

    @Test void interpolationRemainsWorldPreciseAtLargeCoordinatesAndKeepsSteadyBrightness() {
        Vec3d origin = new Vec3d(29_999_000, 180, -29_999_000);
        var scene = snapshot(List.of(pass(-1, 1, origin.add(.125, 20, -80))));
        var camera = camera(origin);
        Output before = output(extract(scene, camera, 0).translucent(), 0);
        Output middle = output(extract(scene, camera, .5f).translucent(), 0);
        Output after = output(extract(scene, camera, 1).translucent(), 0);
        assertEquals(12, middle.positions.size());
        assertEquals(.125, middle.positions.stream().mapToDouble(Vec3d::x).average().orElseThrow(), 1e-6);
        assertEquals(-81, before.positions.stream().mapToDouble(Vec3d::z).average().orElseThrow(), 1e-5);
        assertEquals(-80, middle.positions.stream().mapToDouble(Vec3d::z).average().orElseThrow(), 1e-5);
        assertEquals(-79, after.positions.stream().mapToDouble(Vec3d::z).average().orElseThrow(), 1e-5);
        assertEquals(before.colors, middle.colors); assertEquals(middle.colors, after.colors);
    }

    @Test void retainedPackedStorageAndFrozenPointsDoNotChangeWithLaterExtractions() {
        Vec3d point = new Vec3d(0, 30, -80);
        var frozen = new SceneSnapshot.Satellite(-1, false, List.of(new SceneSnapshot.SatelliteLight(point, point, .8f)));
        var scene = snapshot(List.of(frozen)); var camera = camera(Vec3d.ZERO);
        var packed = extract(scene, camera, 0).translucent(); Output retained = output(packed, 0);
        for (float partial : new float[]{0, .2f, .7f, 1}) {
            assertEquals(retained, output(extract(scene, camera, partial).translucent(), 0));
            extract(snapshot(List.of(pass(-2, 12, new Vec3d(0, 20, -50)))), camera, partial);
        }
        assertEquals(retained, output(packed, 0));
    }

    @Test void invalidPointsRejectTheWholePassAndPoleBillboardsStayFinite() {
        for (Vec3d invalid : new Vec3d[]{null, new Vec3d(Double.NaN, 0, 0), new Vec3d(0, Double.POSITIVE_INFINITY, 0)}) {
            var points = new ArrayList<>(pass(-1, 8, new Vec3d(0, 20, -80)).lights());
            points.set(5, new SceneSnapshot.SatelliteLight(invalid, invalid, .8f));
            assertEquals(0, extract(snapshot(List.of(new SceneSnapshot.Satellite(-1, true, points))), camera(Vec3d.ZERO), .5f).translucent().vertexCount());
        }
        var pole = extract(snapshot(List.of(pass(-1, 1, new Vec3d(0, 80, 0)))), camera(Vec3d.ZERO), .5f).translucent();
        assertEquals(12, pole.vertexCount()); assertTrue(output(pole, 0).positions.stream().allMatch(Vec3d::isFinite));
    }
}
