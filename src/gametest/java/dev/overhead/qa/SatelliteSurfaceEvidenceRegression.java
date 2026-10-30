package dev.overhead.qa;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** CPU-only station/math/source-binding guards. No world or visibility acceptance. */
public final class SatelliteSurfaceEvidenceRegression {
    private static int checks;
    private SatelliteSurfaceEvidenceRegression() { }
    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); checks++; }
    private static void rejected(Runnable work) {
        try { work.run(); } catch (IllegalStateException expected) { checks++; return; }
        throw new AssertionError("Surface guard accepted invalid evidence");
    }
    public static void main(String[] args) throws Exception {
        String ground = System.getProperty("overhead.qa.satelliteGround"), station = System.getProperty("overhead.qa.satelliteStation");
        try {
            System.clearProperty("overhead.qa.satelliteGround"); System.clearProperty("overhead.qa.satelliteStation");
            SatelliteEvidenceRegression.main(args); // Includes the optional actual old-archive inactive proof.
            check(SatelliteVisualFixture.stationMode().equals("high") && SatelliteEvidence.policy().equals(SatelliteEvidence.POLICY), "Historical station changed");
            System.setProperty("overhead.qa.satelliteStation", "land"); rejected(SatelliteVisualFixture::stationMode);
            System.setProperty("overhead.qa.satelliteGround", "true");
            for (String wrong : List.of("", "high", "LAND", "land;other")) {
                System.setProperty("overhead.qa.satelliteStation", wrong); rejected(SatelliteVisualFixture::stationMode);
            }
            for (String mode : List.of("land", "ocean")) {
                System.setProperty("overhead.qa.satelliteStation", mode);
                check(SatelliteVisualFixture.stationMode().equals(mode) && SatelliteEvidence.policy().equals(SatelliteEvidence.SURFACE_POLICY), "Explicit surface policy missing");
            }
            habitat(); sourceContract(); cloudMath(); observations();
            System.out.println("Satellite surface CPU guards passed: checks=" + checks + "; original station guards retained; no native/terrain/cloud pixel acceptance");
        } finally {
            SatelliteEvidence.stop(); restore("overhead.qa.satelliteGround", ground); restore("overhead.qa.satelliteStation", station);
        }
    }
    private static void restore(String key, String value) { if (value == null) System.clearProperty(key); else System.setProperty(key, value); }
    private static Map<String, Object> habitat(boolean ocean) {
        return Map.ofEntries(Map.entry("loaded", true), Map.entry("worldSurfaceY", ocean ? 63 : 78), Map.entry("seaLevel", 63),
                Map.entry("seafloorY", ocean ? 38 : 78), Map.entry("biome", ocean ? "minecraft:deep_ocean" : "minecraft:plains"),
                Map.entry("ocean", ocean), Map.entry("deepOcean", ocean), Map.entry("waterAtSeaMinus1", ocean),
                Map.entry("waterAtSeaMinus8", ocean), Map.entry("openSky", true), Map.entry("footY", ocean ? 64 : 78), Map.entry("blockAtFoot", "minecraft:air"));
    }
    private static void invalidHabitat(String mode, String key, Object value) {
        var proof = new LinkedHashMap<>(habitat(mode.equals("ocean"))); proof.put(key, value);
        rejected(() -> SatelliteVisualFixture.validateHabitat(mode, proof));
    }
    private static Map<String, Object> clientHabitat(boolean ocean) {
        var result = new LinkedHashMap<>(habitat(ocean));
        result.put("seafloorY", SatelliteVisualFixture.CLIENT_SEAFLOOR_UNAVAILABLE); return Map.copyOf(result);
    }
    private static void habitat() {
        SatelliteVisualFixture.validateHabitat("land", habitat(false)); checks++;
        SatelliteVisualFixture.validateHabitat("ocean", habitat(true)); checks++;
        SatelliteVisualFixture.validateClientHabitat("land", clientHabitat(false)); checks++;
        SatelliteVisualFixture.validateClientHabitat("ocean", clientHabitat(true)); checks++;
        for (Object fake : List.of(0, -64, 89, Map.of("available", true, "value", 38),
                Map.of("available", false, "reason", "different-game-or-unknown-cause"), Map.of("available", false))) {
            var proof = new LinkedHashMap<>(clientHabitat(false)); proof.put("seafloorY", fake);
            rejected(() -> SatelliteVisualFixture.validateClientHabitat("land", proof));
        }
        var falseServer = new LinkedHashMap<>(habitat(true)); falseServer.put("seafloorY", SatelliteVisualFixture.CLIENT_SEAFLOOR_UNAVAILABLE);
        rejected(() -> SatelliteVisualFixture.validateHabitat("ocean", falseServer));
        for (String mode : List.of("land", "ocean")) {
            invalidHabitat(mode, "loaded", false); invalidHabitat(mode, "openSky", false);
            invalidHabitat(mode, "blockAtFoot", "minecraft:stone"); invalidHabitat(mode, "seaLevel", 64);
            invalidHabitat(mode, "footY", Double.NaN); invalidHabitat(mode, "ocean", 1);
        }
        invalidHabitat("land", "footY", 79); invalidHabitat("land", "ocean", true);
        for (String key : List.of("ocean", "deepOcean", "waterAtSeaMinus1", "waterAtSeaMinus8")) invalidHabitat("ocean", key, false);
        invalidHabitat("ocean", "seafloorY", 39); invalidHabitat("ocean", "worldSurfaceY", 64);
        invalidHabitat("ocean", "footY", 63); invalidHabitat("ocean", "biome", "minecraft:ocean");
        rejected(() -> SatelliteVisualFixture.validateHabitat("unknown", habitat(false)));
        var missing = new LinkedHashMap<>(habitat(false)); missing.remove("loaded");
        rejected(() -> SatelliteVisualFixture.validateHabitat("land", missing));
        var land = new SatelliteVisualFixture.Station("land", -639, -415, 78, habitat(false));
        var report = new LinkedHashMap<String, Object>(); report.put("original", "retained");
        SatelliteVisualFixture.verifyStationHabitat(report, land, clientHabitat(false));
        check(report.equals(Map.of("original", "retained")), "Successful habitat report schema changed");
        var mismatch = new LinkedHashMap<>(clientHabitat(false)); mismatch.put("seafloorY", -64);
        rejected(() -> SatelliteVisualFixture.verifyStationHabitat(report, land, mismatch));
        var diagnostic = (Map<?, ?>) report.get("stationSetupDiagnostics");
        check(diagnostic.get("server").equals(land.server()) && diagnostic.get("client").equals(mismatch)
                && diagnostic.get("station").equals(land.camera()), "Failed equality omitted the attempted receipts");
        mismatch.clear();
        check(((Map<?, ?>) diagnostic.get("client")).get("seafloorY").equals(-64), "Failure receipt retained mutable observation");
        var changedBiome = new LinkedHashMap<>(clientHabitat(false)); changedBiome.put("biome", "minecraft:forest");
        rejected(() -> SatelliteVisualFixture.verifyStationHabitat(report, land, changedBiome));
        var changedWater = new LinkedHashMap<>(clientHabitat(false)); changedWater.put("waterAtSeaMinus1", true);
        rejected(() -> SatelliteVisualFixture.verifyStationHabitat(report, land, changedWater));
        var oceanReport = new LinkedHashMap<String, Object>();
        SatelliteVisualFixture.verifyStationHabitat(oceanReport, new SatelliteVisualFixture.Station("ocean", 0, 0, 64, habitat(true)), clientHabitat(true));
        check(oceanReport.isEmpty(), "V2 ocean server-floor pin/client-unavailability report failed");
        check(land.x() == -638.5 && land.z() == -414.5 && land.pitch() == -35, "Fixed land framing changed");
        check(land.camera().get("foot").equals(Map.of("x", -638.5, "y", 78.0, "z", -414.5)), "Land camera is not bound to heightmap foot");
        var ocean = new SatelliteVisualFixture.Station("ocean", 0, 0, 64, habitat(true));
        check(ocean.x() == .5 && ocean.z() == .5 && ocean.routePin().get("station").equals(0), "Pinned ocean station0 changed");
        check(SatelliteVisualFixture.Station.high().camera().equals(Map.of("foot", Map.of("x", .5, "y", 384.0, "z", .5),
                "yaw", 0f, "pitch", -90f, "fov", 90, "worldSeed", "683015", "worldPreset", "normal")), "Original high station schema changed");
        var mutable = new LinkedHashMap<>(habitat(false));
        var retained = new SatelliteVisualFixture.Station("land", -639, -415, 78, mutable); mutable.clear();
        check(retained.server().equals(habitat(false)), "Station retained mutable habitat receipt");
    }
    private static void sourceContract() throws Exception {
        var node = new ClassNode();
        try (var input = SatelliteSurfaceEvidenceRegression.class.getClassLoader().getResourceAsStream("dev/overhead/qa/SatelliteVisualFixture.class")) {
            if (input == null) throw new AssertionError("Compiled fixture missing"); new ClassReader(input).accept(node, 0);
        }
        boolean nativeServerRead = false, realClientPath = false;
        for (var method : node.methods) for (var instruction : method.instructions) {
            if (instruction instanceof FieldInsnNode field && field.owner.equals("net/minecraft/world/level/levelgen/Heightmap$Types")
                    && field.name.equals("OCEAN_FLOOR")) {
                check(method.name.equals("habitat"), "Unsupported OCEAN_FLOOR leaked into client/shared setup path"); nativeServerRead = true;
            }
            if (instruction instanceof MethodInsnNode call && call.owner.equals("dev/overhead/qa/SatelliteVisualFixture")) {
                if (method.name.equals("clientHabitat") || method.name.equals("sharedHabitat"))
                    check(!call.name.equals("habitat"), "Client setup delegated to server-only seafloor API");
                if (call.name.equals("clientHabitat")) realClientPath = true;
            }
        }
        check(nativeServerRead && realClientPath, "Native server/client availability setup paths missing");
        check(SatelliteEvidence.SURFACE_POLICY.equals("natural-satellite-ground-ocean-station-v2-client-heightmap-availability"), "V2 policy not explicit");
    }
    private static AmbientQuad face(double x, double z) {
        return new AmbientQuad(new Vec3d(x - 1, -1, z), new Vec3d(x + 1, -1, z), new Vec3d(x + 1, 1, z),
                new Vec3d(x - 1, 1, z), 0, true, false, AmbientQuad.Material.CLOUD, null, null);
    }
    private static void cloudMath() {
        var result = SatelliteEvidence.cloudIntersections(Vec3d.ZERO, new Vec3d(0, 0, 10), List.of(face(0, 5), face(0, 20), face(0, 10), face(10, 5), face(0, -5)));
        check(result.equals(Map.of("cloudBeforeLightFaces", 1, "cloudBehindLightFaces", 1, "coincidentCloudFaces", 1, "nearestCloudRayT", .5)), "Cloud order/diagonal counted incorrectly");
        check(SatelliteEvidence.cloudIntersections(Vec3d.ZERO, new Vec3d(0, 0, 10), List.of(face(10, 5))).get("nearestCloudRayT").equals(-1.0), "Missing cloud ray intersection claimed");
        var q = face(0, 5);
        var reversed = new AmbientQuad(q.d(), q.c(), q.b(), q.a(), 0, true, false, AmbientQuad.Material.CLOUD, null, null);
        check(SatelliteEvidence.cloudIntersections(Vec3d.ZERO, new Vec3d(0, 0, 10), List.of(reversed)).get("cloudBeforeLightFaces").equals(1), "Cloud winding changed overlap");
        Vec3d far = new Vec3d(30_000_000.25, 250, -30_000_000.25);
        var large = new AmbientQuad(q.a().add(far), q.b().add(far), q.c().add(far), q.d().add(far), 0, true, false, AmbientQuad.Material.CLOUD, null, null);
        check(SatelliteEvidence.cloudIntersections(far, far.add(0, 0, 10), List.of(large)).get("nearestCloudRayT").equals(.5), "Large-coordinate overlap lost precision");
        check(Double.isNaN(SatelliteEvidence.triangleRay(Vec3d.ZERO, new Vec3d(0, 0, 10), Vec3d.ZERO, Vec3d.ZERO, Vec3d.ZERO)), "Degenerate cloud triangle accepted");
        rejected(() -> SatelliteEvidence.cloudIntersections(Vec3d.ZERO, Vec3d.ZERO, List.of(q)));
        rejected(() -> SatelliteEvidence.cloudIntersections(Vec3d.ZERO, new Vec3d(Double.NaN, 0, 10), List.of(q)));
        rejected(() -> SatelliteEvidence.cloudIntersections(Vec3d.ZERO, new Vec3d(0, 0, 10), List.of(q.withMaterial(AmbientQuad.Material.GLOW))));
        rejected(() -> SatelliteEvidence.cloudIntersections(Vec3d.ZERO, new Vec3d(0, 0, 10), List.of(q.withPrevious(q))));
    }
    private static CameraRenderState camera() {
        var camera = new CameraRenderState(); camera.initialized = true; camera.pos = Vec3.ZERO; camera.depthFar = 192;
        camera.projectionMatrix.identity(); camera.viewRotationMatrix.identity(); return camera;
    }
    private static Map<String, Object> render(CameraRenderState camera) {
        return Map.of("latestProjection", Map.of("cameraSha256", SatelliteEvidence.hash(List.of(camera.pos.x(), camera.pos.y(), camera.pos.z(),
                camera.viewRotationMatrix.get(new float[16]))), "projectionSha256", SatelliteEvidence.hash(camera.projectionMatrix.get(new float[16]))));
    }
    private static void observations() {
        var camera = camera(); var source = SceneSnapshot.empty(10);
        SatelliteEvidence.start(); SatelliteEvidence.worldStarted();
        SatelliteEvidence.requestSurfaceObservation(200, source, render(camera));
        SatelliteEvidence.extracted(source, List.of(face(0, 5)), camera, .5f, 1);
        var retained = SatelliteEvidence.surfaceObservations(); var sample = retained.getFirst();
        check(sample.get("status").equals("available") && sample.get("requestedSatelliteSha256").equals(sample.get("sourceSatelliteSha256")), "Exact source binding lost");
        check(sample.get("cloudFaceCount").equals(1) && ((List<?>) sample.get("points")).isEmpty(), "Empty population became a cloud visibility control");
        check(sample.get("terrainOverlap").equals(Map.of("status", "unavailable_no_native_terrain_depth_readback", "occlusionAcceptance", false)), "Terrain depth was inferred");
        SatelliteEvidence.worldReturned(); SatelliteEvidence.stop();
        SatelliteEvidence.start(); SatelliteEvidence.worldStarted();
        SatelliteEvidence.requestSurfaceObservation(200, source, render(camera));
        SatelliteEvidence.extracted(SceneSnapshot.empty(10.05), List.of(), camera, 0, 1);
        sample = SatelliteEvidence.surfaceObservations().getFirst();
        check(sample.get("status").equals("unavailable") && sample.get("reason").equals("source_or_camera_changed_before_matching_extraction"), "Advanced source certified");
        SatelliteEvidence.worldReturned(); SatelliteEvidence.stop();
        SatelliteEvidence.start(); SatelliteEvidence.worldStarted();
        SatelliteEvidence.requestSurfaceObservation(200, source, render(camera)); camera.pos = new Vec3(1, 0, 0);
        SatelliteEvidence.extracted(source, List.of(), camera, 0, 1);
        check(SatelliteEvidence.surfaceObservations().getFirst().get("status").equals("unavailable"), "Changed actual camera certified");
        SatelliteEvidence.worldReturned(); SatelliteEvidence.stop();
        SatelliteEvidence.start();
        camera.pos = Vec3.ZERO;
        rejected(() -> SatelliteEvidence.requestSurfaceObservation(400, source, render(camera)));
        for (int tick = 200; tick <= 2_400; tick += 200) SatelliteEvidence.requestSurfaceObservation(tick, source, render(camera));
        var absent = SatelliteEvidence.surfaceObservations();
        check(absent.size() == 12 && absent.stream().allMatch(s -> s.get("status").equals("unavailable")), "Unobserved samples were discarded or certified");
        check(retained.size() == 1 && retained.getFirst().get("status").equals("available"), "New generation changed retained observation");
        rejected(() -> SatelliteEvidence.requestSurfaceObservation(2_600, source, render(camera)));
        SatelliteEvidence.stop();
    }
}
