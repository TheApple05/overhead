package dev.overhead.qa;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.render.RenderCapabilities;
import dev.overhead.render.AmbientFaceList;
import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Vector4f;
import org.lwjgl.sdl.SDLVideo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipFile;

/** SAT-only passive ledger and optional list filter. It never advances a production clock. */
public final class SatelliteEvidence {
    public static final String POLICY = "natural-satellite-station-v1";
    public static final String SURFACE_POLICY = "natural-satellite-ground-ocean-station-v2-client-heightmap-availability";
    static final String SURFACE_FRAME_BINDING = "next-source-matching-extraction-not-png-depth-or-gpu-fence";
    public static final String PRODUCTION = "b2852861958af454a099d55b723bff947cfbeeb87d71c9943bd98dd20a099924";
    static final List<String> FAMILIES = List.of("SatelliteGameTest", "SatelliteVisualFixture", "SatelliteEvidence",
            "SatelliteQaMixinPlugin", "NativeGameplayRecorder", "NativePngCompression",
            "mixin/SatelliteSceneFilterMixin", "mixin/SatellitePackedMixin", "mixin/SatelliteWorldFrameMixin");
    private static final Gson JSON = new Gson();
    private static boolean active, pending, inWorld, hidden;
    private static long startedFrames, completedFrames, nativeReturns, nativeVertices, otherReturns;
    private static Map<String, Object> projection = Map.of();
    private static Map<String, Object> lastBackendAttestation = Map.of();
    private static Map<String, Object> lastBackendCapabilities = Map.of();
    private static String frozenState, frozenOther, frozenGeometry;
    private static Map<String, Object> surfaceRequest;
    private static final List<Map<String, Object>> surfaceSamples = new ArrayList<>(12);
    private SatelliteEvidence() { }

    static String policy() { return SatelliteVisualFixture.stationMode().equals("high") ? POLICY : SURFACE_POLICY; }

    static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException("Satellite QA: " + message);
    }
    static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    static String hash(Object value) {
        try { return sha(JSON.toJson(value).getBytes(StandardCharsets.UTF_8)); }
        catch (Exception error) { throw new IllegalStateException(error); }
    }
    static String tree(Map<String, String> values) throws Exception {
        StringBuilder text = new StringBuilder();
        new TreeMap<>(values).forEach((key, value) -> text.append(key).append('\0').append(value).append('\n'));
        return sha(text.toString().getBytes(StandardCharsets.UTF_8));
    }
    static Map<String, String> strings(com.google.gson.JsonObject object) {
        var result = new TreeMap<String, String>();
        object.entrySet().forEach(e -> result.put(e.getKey(), e.getValue().getAsString())); return result;
    }
    static Map<String, Object> identity() throws Exception {
        require(Boolean.getBoolean("overhead.qa.satellites"), "Standalone SAT mode required");
        var manifest = JsonParser.parseString(Files.readString(Path.of(System.getProperty("overhead.qa.satelliteQaManifest")))).getAsJsonObject();
        require(manifest.get("schemaVersion").getAsInt() == 1 && manifest.get("policy").getAsString().equals(policy())
                && manifest.get("productionJarSha256").getAsString().equals(PRODUCTION), "Wrong frozen SAT manifest");
        Path selected = Path.of(System.getProperty("overhead.qa.evidenceJar"));
        require(sha(Files.readAllBytes(selected)).equals(PRODUCTION), "Selected P24 production archive differs");
        var production = new TreeMap<String, String>();
        try (ZipFile archive = new ZipFile(selected.toFile())) {
            var entries = archive.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement(); String name = entry.getName();
                if (!name.startsWith("dev/overhead/") || !name.endsWith(".class")) continue;
                require(!name.contains("/qa/"), "Production archive contains QA");
                try (var release = archive.getInputStream(entry); var runtime = SatelliteEvidence.class.getClassLoader().getResourceAsStream(name)) {
                    String expected = sha(release.readAllBytes());
                    require(runtime != null && sha(runtime.readAllBytes()).equals(expected), "Production runtime class differs: " + name);
                    require(production.put(name, expected) == null, "Duplicate production member");
                }
            }
        }
        require(production.size() > 50, "Incomplete production origin proof");
        var classes = strings(manifest.getAsJsonObject("classFiles"));
        var sources = strings(manifest.getAsJsonObject("sourceFiles"));
        var resources = strings(manifest.getAsJsonObject("runtimeResources"));
        require(tree(classes).equals(manifest.get("classSha256").getAsString())
                && tree(sources).equals(manifest.get("sourceSha256").getAsString()), "SAT identity digest differs");
        Path source = Path.of(System.getProperty("overhead.qa.harnessSourceRoot")).toAbsolutePath().normalize();
        for (var entry : sources.entrySet()) {
            Path path = source.resolve(entry.getKey()).normalize();
            require(path.startsWith(source) && Files.isRegularFile(path), "Frozen source unavailable");
            require(sha(Files.readString(path).replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8)).equals(entry.getValue()), "Frozen source differs");
        }
        require(sources.size() == FAMILIES.size() + 2, "Unexpected SAT source closure");
        for (String family : FAMILIES) require(sources.containsKey("java/dev/overhead/qa/" + family + ".java")
                && classes.containsKey("dev/overhead/qa/" + family + ".class"), "Missing explicit SAT family");
        for (String name : classes.keySet()) require(FAMILIES.stream().anyMatch(family ->
                name.equals("dev/overhead/qa/" + family + ".class") || name.startsWith("dev/overhead/qa/" + family + "$")), "Unscoped SAT class");
        Path qa = Path.of(manifest.getAsJsonObject("qaJar").get("path").getAsString());
        String qaHash = sha(Files.readAllBytes(qa));
        require(qaHash.equals(manifest.getAsJsonObject("qaJar").get("sha256").getAsString()), "QA archive changed");
        var members = new java.util.HashSet<String>();
        try (ZipFile archive = new ZipFile(qa.toFile())) {
            var entries = archive.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement(); String name = entry.getName();
                require(members.add(name), "Duplicate QA archive member");
                require(classes.containsKey(name) || resources.containsKey(name) || name.equals("META-INF/MANIFEST.MF"), "Unexpected QA member");
            }
            require(members.containsAll(classes.keySet()) && members.containsAll(resources.keySet()), "Truncated QA archive");
            for (var entry : classes.entrySet()) {
                try (var runtime = SatelliteEvidence.class.getClassLoader().getResourceAsStream(entry.getKey())) {
                    require(runtime != null && sha(runtime.readAllBytes()).equals(entry.getValue()), "SAT runtime class differs");
                }
                require(sha(archive.getInputStream(archive.getEntry(entry.getKey())).readAllBytes()).equals(entry.getValue()), "SAT archive class differs");
            }
            for (var entry : resources.entrySet()) require(sha(archive.getInputStream(archive.getEntry(entry.getKey())).readAllBytes())
                    .equals(entry.getValue()), "SAT runtime resource differs");
        }
        require(resources.keySet().equals(Set.of("fabric.mod.json", "overhead.satellite.qa.mixins.json")), "Unexpected SAT resources");
        var versions = new TreeMap<String, String>(); var origins = new TreeMap<String, Object>();
        for (var mod : FabricLoader.getInstance().getAllMods()) {
            String id = mod.getMetadata().getId(); versions.put(id, mod.getMetadata().getVersion().getFriendlyString());
            var hashes = new ArrayList<String>(); var origin = mod.getOrigin();
            if (origin.getKind().name().equals("PATH")) {
                for (Path path : origin.getPaths()) if (Files.isRegularFile(path)) hashes.add(sha(Files.readAllBytes(path)));
            } else if (origin.getKind().name().equals("NESTED")) {
                var parent = FabricLoader.getInstance().getModContainer(origin.getParentModId()).orElseThrow();
                Path path = parent.findPath(origin.getParentSubLocation()).orElseThrow();
                hashes.add(sha(Files.readAllBytes(path)));
            }
            origins.put(id, Map.of("kind", origin.getKind().name(), "archiveSha256", List.copyOf(hashes)));
        }
        require(versions.get("overhead").equals("0.3.0-preview.24-sky+mc26.3"), "Wrong runtime version");
        for (String forbidden : List.of("iris", "sodium", "voxy", "distanthorizons", "overhead-compat-control"))
            require(!versions.containsKey(forbidden), "SAT native baseline contains a companion/control");
        var result = new LinkedHashMap<String, Object>();
        result.put("productionJarSha256", PRODUCTION); result.put("productionClassesMatched", production.size());
        result.put("productionClassSha256", production); result.put("qaJarSha256", qaHash);
        result.put("qaSourceSha256", tree(sources)); result.put("qaClassSha256", tree(classes));
        result.put("qaSourceFiles", sources.size()); result.put("qaRuntimeClasses", classes.size());
        result.put("versions", versions); result.put("modOrigins", origins); return result;
    }

    static void start() {
        require(!active && !pending, "Overlapping SAT capture"); pending = true; hidden = false; inWorld = false;
        startedFrames = completedFrames = nativeReturns = nativeVertices = otherReturns = 0;
        projection = Map.of(); lastBackendAttestation = lastBackendCapabilities = Map.of(); frozenState = frozenOther = frozenGeometry = null;
        surfaceRequest = null; surfaceSamples.clear();
    }
    static void stop() { active = pending = false; hidden = false; frozenState = frozenOther = frozenGeometry = null; }
    static SceneSnapshot other(SceneSnapshot scene) {
        return new SceneSnapshot(scene.timeSeconds(), scene.birds(), scene.trails(), scene.aircraft(), scene.meteors(),
                scene.sounds(), scene.rainbows(), scene.auroras());
    }
    static void bindControl(SceneSnapshot frozen) { frozenState = hash(frozen); frozenOther = hash(other(frozen)); frozenGeometry = null; }
    static void hide(boolean value) { require(active && frozenState != null, "Pixel filter requires frozen natural source"); hidden = value; }
    public static SceneSnapshot filter(SceneSnapshot scene) {
        if (!active) return scene;
        if (frozenState != null) require(hash(scene).equals(frozenState) && hash(other(scene)).equals(frozenOther), "Frozen production scene drifted");
        return hidden ? other(scene) : scene;
    }
    public static void extracted(SceneSnapshot scene, List<?> ambient, CameraRenderState camera, float partial, float stars) {
        if (!active) return;
        if (frozenState != null) {
            // Attribution-only workload after all footage: legacy expansion, if needed,
            // remains inside this explicitly separate control and never a performance claim.
            String otherGeometry = hash(List.of(ambient, stars));
            require(frozenGeometry == null || frozenGeometry.equals(otherGeometry), "Frozen ambient geometry/star brightness drifted");
            frozenGeometry = otherGeometry;
        }
        require(camera.initialized && camera.projectionMatrix.isFinite() && camera.viewRotationMatrix.isFinite(), "Invalid actual native camera");
        var points = new ArrayList<Map<String, Object>>(); int logical = 0;
        for (var pass : scene.satellites()) for (int member = 0; member < pass.lights().size(); member++) {
            var light = pass.lights().get(member); logical++;
            Vec3d position = light.previous().lerp(light.position(), Math.clamp(partial, 0, 1));
            var view = new Vector4f((float) (position.x() - camera.pos.x()), (float) (position.y() - camera.pos.y()),
                    (float) (position.z() - camera.pos.z()), 1).mul(camera.viewRotationMatrix);
            var clip = new Vector4f(view).mul(camera.projectionMatrix);
            if (light.alpha() <= .002 || clip.w <= 0 || Math.abs(clip.x) >= clip.w || Math.abs(clip.y) >= clip.w || -view.z >= camera.depthFar * .96) continue;
            var window = Minecraft.getInstance().getWindow();
            points.add(Map.of("passId", pass.id(), "member", member, "x", (clip.x / clip.w * .5 + .5) * window.getWidth(),
                    "y", (.5 - clip.y / clip.w * .5) * window.getHeight(),
                    "haloRadiusPixels", Math.abs(camera.projectionMatrix.m11() * .22 / clip.w * window.getHeight() * .5)));
        }
        projection = Map.of("camera", Map.of("x", camera.pos.x(), "y", camera.pos.y(), "z", camera.pos.z()),
                "cameraSha256", hash(List.of(camera.pos.x(), camera.pos.y(), camera.pos.z(), camera.viewRotationMatrix.get(new float[16]))),
                "projectionSha256", hash(camera.projectionMatrix.get(new float[16])), "logicalPoints", logical,
                "projectedPoints", points.size(), "points", List.copyOf(points),
                "sourceSceneTimeSeconds", scene.timeSeconds(), "sourceSatelliteSha256", hash(scene.satellites()));
        if (surfaceRequest != null) observeSurface(scene, ambient, camera, partial);
    }

    static void requestSurfaceObservation(int tick, SceneSnapshot scene, Map<String, Object> render) {
        require(Boolean.getBoolean("overhead.qa.satelliteGround") && tick >= 200 && tick <= 2_400 && tick % 200 == 0,
                "Only predetermined surface observations are supported");
        int scheduled = surfaceSamples.size() + (surfaceRequest == null ? 0 : 1) + 1;
        require(scheduled <= 12 && tick == scheduled * 200, "Surface observations must retain the exact predetermined order");
        if (surfaceRequest != null) finishPendingSurface("next_scheduled_sample_arrived_without_matching_extraction");
        var frame = (Map<?, ?>) render.get("latestProjection");
        surfaceRequest = Map.of("requestedTick", tick, "requestedSceneTimeSeconds", scene.timeSeconds(),
                "requestedSatelliteSha256", hash(scene.satellites()), "requestedCameraSha256", frame.get("cameraSha256"),
                "requestedProjectionSha256", frame.get("projectionSha256"));
    }

    private static Map<String, Object> surfaceResult(String status, String reason) {
        var result = new LinkedHashMap<String, Object>(surfaceRequest);
        result.put("status", status); result.put("reason", reason); result.put("sampleFrameBinding", SURFACE_FRAME_BINDING);
        result.put("sourceSceneTimeSeconds", 0.0); result.put("sourceSatelliteSha256", "");
        result.put("cameraSha256", ""); result.put("projectionSha256", "");
        result.put("completedWorldFramesAtExtraction", 0L); result.put("cloudGeometrySha256", "");
        result.put("partialTick", -1.0);
        result.put("cloudFaceCount", 0); result.put("points", List.of());
        result.put("terrainOverlap", Map.of("status", "unavailable_no_native_terrain_depth_readback", "occlusionAcceptance", false));
        result.put("occlusionAcceptance", false); return result;
    }

    private static void finishPendingSurface(String reason) {
        surfaceSamples.add(Map.copyOf(surfaceResult("unavailable", reason))); surfaceRequest = null;
    }

    static List<Map<String, Object>> surfaceObservations() {
        if (surfaceRequest != null) finishPendingSurface("matching_extraction_not_observed_before_capture_closed");
        return List.copyOf(surfaceSamples);
    }

    @SuppressWarnings("unchecked")
    private static void observeSurface(SceneSnapshot scene, List<?> ambient, CameraRenderState camera, float partial) {
        double requestedTime = (double) surfaceRequest.get("requestedSceneTimeSeconds");
        if (scene.timeSeconds() < requestedTime) return;
        boolean exact = scene.timeSeconds() == requestedTime
                && projection.get("sourceSatelliteSha256").equals(surfaceRequest.get("requestedSatelliteSha256"))
                && projection.get("cameraSha256").equals(surfaceRequest.get("requestedCameraSha256"))
                && projection.get("projectionSha256").equals(surfaceRequest.get("requestedProjectionSha256"));
        var result = surfaceResult(exact ? "available" : "unavailable", exact ? "" : "source_or_camera_changed_before_matching_extraction");
        result.put("sourceSceneTimeSeconds", scene.timeSeconds()); result.put("sourceSatelliteSha256", projection.get("sourceSatelliteSha256"));
        result.put("cameraSha256", projection.get("cameraSha256")); result.put("projectionSha256", projection.get("projectionSha256"));
        result.put("completedWorldFramesAtExtraction", completedFrames);
        require(Float.isFinite(partial), "Nonfinite surface extraction partial tick");
        result.put("partialTick", (double) Math.clamp(partial, 0, 1));
        if (exact) {
            var clouds = new ArrayList<AmbientQuad>();
            // Cursor selection skips compact plankton without legacy-list expansion.
            var cursor = AmbientFaceList.cursor((List<AmbientQuad>) ambient);
            for (int index = 0; index < ambient.size(); index++) {
                cursor.select(index); AmbientQuad quad = cursor.quad();
                if (quad != null && quad.material() == AmbientQuad.Material.CLOUD) clouds.add(quad);
            }
            require(clouds.size() <= 4_096, "Cloud observation exceeded existing source cap");
            var points = new ArrayList<Map<String, Object>>();
            Vec3d eye = new Vec3d(camera.pos.x(), camera.pos.y(), camera.pos.z());
            var projected = (List<Map<String, Object>>) projection.get("points");
            for (var visible : projected) {
                long id = (long) visible.get("passId"); int member = (int) visible.get("member");
                var pass = scene.satellites().stream().filter(p -> p.id() == id).findFirst().orElseThrow();
                var light = pass.lights().get(member);
                Vec3d position = light.previous().lerp(light.position(), Math.clamp(partial, 0, 1));
                var overlap = cloudIntersections(eye, position, clouds);
                var point = new LinkedHashMap<String, Object>(overlap);
                point.put("passId", id); point.put("member", member);
                point.put("position", Map.of("x", position.x(), "y", position.y(), "z", position.z()));
                points.add(Map.copyOf(point));
            }
            result.put("cloudGeometrySha256", hash(clouds)); result.put("cloudFaceCount", clouds.size()); result.put("points", List.copyOf(points));
        }
        surfaceSamples.add(Map.copyOf(result)); surfaceRequest = null;
    }

    /** Ray/triangle candidates only; cloud alpha, material sorting and native depth are not sampled. */
    static Map<String, Object> cloudIntersections(Vec3d eye, Vec3d light, List<AmbientQuad> clouds) {
        require(eye.isFinite() && light.isFinite() && !eye.equals(light), "Invalid cloud-overlap ray");
        Vec3d direction = light.subtract(eye); int before = 0, behind = 0, coincident = 0; double nearest = Double.POSITIVE_INFINITY;
        for (AmbientQuad cloud : clouds) {
            require(cloud.material() == AmbientQuad.Material.CLOUD && cloud.previous() == null,
                    "Unsupported animated/non-cloud overlap source");
            require(cloud.a().isFinite() && cloud.b().isFinite() && cloud.c().isFinite() && cloud.d().isFinite(),
                    "Nonfinite cloud overlap source");
            double first = triangleRay(eye, direction, cloud.a(), cloud.b(), cloud.c());
            double second = triangleRay(eye, direction, cloud.a(), cloud.c(), cloud.d());
            double t = Double.isNaN(first) ? second : Double.isNaN(second) ? first : Math.min(first, second);
            if (Double.isNaN(t)) continue;
            nearest = Math.min(nearest, t);
            if (t < 1 - 1e-9) before++; else if (t > 1 + 1e-9) behind++; else coincident++;
        }
        return Map.of("cloudBeforeLightFaces", before, "cloudBehindLightFaces", behind,
                "coincidentCloudFaces", coincident, "nearestCloudRayT", Double.isFinite(nearest) ? nearest : -1.0);
    }

    static double triangleRay(Vec3d eye, Vec3d ray, Vec3d a, Vec3d b, Vec3d c) {
        if (!eye.isFinite() || !ray.isFinite() || !a.isFinite() || !b.isFinite() || !c.isFinite()) return Double.NaN;
        double ex = b.x() - a.x(), ey = b.y() - a.y(), ez = b.z() - a.z();
        double fx = c.x() - a.x(), fy = c.y() - a.y(), fz = c.z() - a.z();
        double px = ray.y() * fz - ray.z() * fy, py = ray.z() * fx - ray.x() * fz, pz = ray.x() * fy - ray.y() * fx;
        double det = ex * px + ey * py + ez * pz;
        if (Math.abs(det) < 1e-12) return Double.NaN;
        double sx = eye.x() - a.x(), sy = eye.y() - a.y(), sz = eye.z() - a.z(), inverse = 1 / det;
        double u = (sx * px + sy * py + sz * pz) * inverse;
        if (u < -1e-10 || u > 1 + 1e-10) return Double.NaN;
        double qx = sy * ez - sz * ey, qy = sz * ex - sx * ez, qz = sx * ey - sy * ex;
        double v = (ray.x() * qx + ray.y() * qy + ray.z() * qz) * inverse;
        if (v < -1e-10 || u + v > 1 + 1e-10) return Double.NaN;
        double t = (fx * qx + fy * qy + fz * qz) * inverse;
        return t > 1e-9 && Double.isFinite(t) ? t : Double.NaN;
    }
    public static void worldStarted() {
        if (pending) { pending = false; active = true; }
        if (active) { require(!inWorld, "Nested world frame"); inWorld = true; startedFrames++; }
    }
    public static void worldReturned() { if (active) { require(inWorld, "Unmatched world frame return"); inWorld = false; completedFrames++; } }
    public static void emitted(int route, int vertices) {
        if (!active) return;
        require(inWorld && vertices > 0 && vertices % 3 == 0, "Emitter returned outside an actual world frame");
        if (route == 0) { nativeReturns++; nativeVertices += vertices; } else otherReturns++;
    }
    static Map<String, Object> renderState() {
        var caps = OverheadRenderer.renderCapabilities();
        var finiteCaps = finiteCapabilities(caps); lastBackendCapabilities = finiteCaps;
        // The pinned production diagnostic classifies the library-description string,
        // which Minecraft identifies as LWJGL. Attest the actual device independently,
        // while preserving that production classification rather than rewriting it.
        var attestation = attestBackend(String.valueOf(RenderSystem.getDevice().getDeviceInfo().backendName()),
                RenderSystem.getBackendDescription(), caps);
        lastBackendAttestation = attestation; // Persist actual finite values before any rejecting guard.
        require(Boolean.TRUE.equals(attestation.get("accepted")), "Not the ordinary native/depth route: " + attestation + "; capabilities=" + finiteCaps);
        require(otherReturns == 0, "Unexpected non-native emission");
        var result = new LinkedHashMap<String, Object>(Map.of("completedWorldFrames", completedFrames, "startedWorldFrames", startedFrames,
                "nativeEmissionReturns", nativeReturns, "cumulativeNativeVertices", nativeVertices,
                "nonNativeEmissionReturns", otherReturns, "mainDepthRoute", "NATIVE", "capabilities", finiteCaps,
                "latestProjection", projection, "frameBinding", "latest-completed-world-return-no-GPU-fence-claim",
                "otherGeometrySha256", frozenGeometry == null ? "" : frozenGeometry));
        result.put("backendAttestation", attestation); return Map.copyOf(result);
    }
    private static Map<String, Object> finiteCapabilities(RenderCapabilities caps) {
        return Map.of("frame", caps.frame(), "backend", caps.backend().name(),
                "shaderRoute", caps.shaderRoute().name(), "lodProvider", caps.lodProvider().name(),
                "depthConvention", caps.depthConvention().name(), "extendedDepth", caps.extendedDepth(),
                "nearbyOnly", caps.rangePolicy().nearbyOnly(), "range", caps.rangePolicy().nearbyOnly() ? "nearby-only" : "unrestricted",
                "fallbackReason", caps.fallbackReason());
    }
    static Map<String, Object> attestBackend(String actualDeviceBackendName, String renderLibrary, RenderCapabilities caps) {
        boolean accepted = "OpenGL".equals(actualDeviceBackendName) && renderLibrary != null && !renderLibrary.isBlank()
                && renderLibrary.length() <= 512 && caps.frame() > 0
                && (caps.backend() == RenderCapabilities.Backend.OPENGL || caps.backend() == RenderCapabilities.Backend.OTHER)
                && caps.shaderRoute() == RenderCapabilities.ShaderRoute.NONE && caps.lodProvider() == RenderCapabilities.LodProvider.NONE
                && !caps.lodInstalled() && !caps.extendedDepth() && !caps.rangePolicy().nearbyOnly();
        return Map.of("actualDeviceBackendName", String.valueOf(actualDeviceBackendName),
                "renderLibrary", String.valueOf(renderLibrary), "rawCapabilityBackend", caps.backend().name(),
                "shaderRoute", caps.shaderRoute().name(), "lodProvider", caps.lodProvider().name(),
                "nearbyOnly", caps.rangePolicy().nearbyOnly(), "frame", caps.frame(), "accepted", accepted);
    }
    static Map<String, Object> lastBackendAttestation() { return lastBackendAttestation; }
    static Map<String, Object> lastBackendCapabilities() { return lastBackendCapabilities; }
    static boolean ready() { return active && completedFrames >= 2 && !projection.isEmpty(); }
    static Map<String, Object> startupView() {
        return Map.of("nativeReady", ready(), "completedWorldFrames", completedFrames, "latestProjection", projection);
    }
    /** Read-only startup qualification. No populations or production clock controls enter this helper. */
    static final class NativeReadiness {
        static final String POLICY = "stable-native-satellite-camera-before-recording-v1";
        final Object world, player; final long owner;
        final List<Map<String, Object>> observations = new ArrayList<>();
        int polls, distinctTicks, streak, tickSpan;
        double firstTime = Double.NaN, lastTime = Double.NaN; long lastFrame = -1;
        String lastSignature; boolean qualified;
        NativeReadiness(Object world, Object player, long owner) {
            require(world != null && player != null && owner > 0, "Unknown readiness owner");
            this.world = world; this.player = player; this.owner = owner;
        }
        boolean poll(Object currentWorld, Object currentPlayer, long thread, double productionTime,
                     Map<String, Object> view, Map<String, Double> eye, Map<String, Double> camera,
                     Map<String, Object> window) {
            require(currentWorld == world && currentPlayer == player && thread == owner, "Stale readiness world/player/thread");
            require(Double.isFinite(productionTime) && productionTime >= 0 && vectorFinite(eye) && vectorFinite(camera), "Nonfinite readiness input");
            long frame = ((Number) view.get("completedWorldFrames")).longValue();
            require(frame >= 0 && (Double.isNaN(lastTime) || productionTime >= lastTime), "Readiness clock/frame regressed");
            boolean distinct = Double.isNaN(lastTime) || productionTime != lastTime;
            int span = Double.isNaN(firstTime) ? 0 : (int) Math.round((productionTime - firstTime) / .05);
            require(polls < 400 && distinctTicks + (distinct ? 1 : 0) <= 200 && span <= 200, "Native camera readiness exceeded bounded startup");
            polls++; if (Double.isNaN(firstTime)) firstTime = productionTime;
            boolean advancing = frame > lastFrame;
            boolean consecutive = Double.isNaN(lastTime) || Math.abs(productionTime - lastTime - .05) < 1e-8;
            @SuppressWarnings("unchecked") var projection = (Map<String, Object>) view.get("latestProjection");
            boolean available = !projection.isEmpty(), nativeReady = Boolean.TRUE.equals(view.get("nativeReady"));
            String cameraHash = available ? (String) projection.get("cameraSha256") : "";
            String projectionHash = available ? (String) projection.get("projectionSha256") : "";
            @SuppressWarnings("unchecked") Map<String, Double> projectedCamera = available
                    ? (Map<String, Double>) projection.get("camera") : Map.of();
            boolean windowValid = Boolean.TRUE.equals(window.get("presentationEligible")) && Boolean.FALSE.equals(window.get("iconified"))
                    && window.get("width").equals(1920) && window.get("height").equals(1080)
                    && Boolean.FALSE.equals(window.get("vsync")) && window.get("configuredFpsLimit").equals(60);
            boolean eyesMatch = distance(eye, camera) < 1e-4 && available && vectorFinite(projectedCamera) && distance(eye, projectedCamera) < 1e-4;
            boolean valid = nativeReady && available && windowValid && eyesMatch;
            String signature = valid ? hash(List.of(cameraHash, projectionHash, eye, camera, projectedCamera, window)) : null;
            boolean stable = valid && signature.equals(lastSignature), qualifying = distinct && advancing && valid;
            if (!valid || distinct && !advancing || !distinct && !stable) streak = 0;
            else if (distinct) streak = consecutive && stable && streak > 0 ? streak + 1 : 1;
            String reason = !nativeReady ? "native_frame_pending" : !windowValid ? "window_invalid" : !eyesMatch ? "eye_mismatch"
                    : !distinct ? "duplicate_tick" : !advancing ? "frame_not_advanced" : !consecutive ? "production_tick_gap"
                    : !stable ? "inputs_changed" : "stable";
            var row = new LinkedHashMap<String, Object>();
            row.put("poll", polls); row.put("productionTimeSeconds", productionTime); row.put("completedWorldFrames", frame);
            row.put("nativeReady", nativeReady); row.put("cameraSha256", cameraHash); row.put("projectionSha256", projectionHash);
            row.put("projectionSceneTimeSeconds", available ? projection.get("sourceSceneTimeSeconds") : 0.0);
            row.put("projectionCamera", projectedCamera); row.put("playerEye", eye); row.put("renderCamera", camera); row.put("window", window);
            row.put("distinctProductionTick", distinct); row.put("advancingCompletedFrame", advancing); row.put("consecutiveProductionTick", consecutive);
            row.put("stableInputs", stable); row.put("qualifying", qualifying); row.put("consecutiveStableTicks", streak); row.put("reason", reason);
            observations.add(Map.copyOf(row)); lastSignature = signature;
            if (distinct) { distinctTicks++; lastTime = productionTime; lastFrame = frame; }
            tickSpan = span; qualified = streak >= 10; return qualified;
        }
        Map<String, Object> report() {
            var result = new LinkedHashMap<String, Object>();
            result.put("policy", POLICY); result.put("requiredStableTicks", 10); result.put("maxDistinctProductionTicks", 200); result.put("maxPolls", 400);
            result.put("polls", polls); result.put("distinctProductionTicks", distinctTicks); result.put("productionTickSpan", tickSpan);
            result.put("consecutiveStableTicks", streak); result.put("ready", qualified); result.put("observations", List.copyOf(observations));
            result.put("nativeCameraWritten", false); result.put("sourceClockReset", false); return Map.copyOf(result);
        }
        private static boolean vectorFinite(Map<String, Double> value) {
            return value.keySet().equals(Set.of("x", "y", "z")) && value.values().stream().allMatch(v -> v != null && Double.isFinite(v));
        }
        private static double distance(Map<String, Double> a, Map<String, Double> b) {
            double x = a.get("x") - b.get("x"), y = a.get("y") - b.get("y"), z = a.get("z") - b.get("z");
            return Math.sqrt(x * x + y * y + z * z);
        }
    }
    static Map<String, Integer> counts(SceneSnapshot snapshot) {
        int trains = 0, singles = 0, points = 0;
        var ids = new java.util.HashSet<Long>();
        for (var pass : snapshot.satellites()) {
            require(ids.add(pass.id()), "Duplicate natural pass ID");
            if (pass.train()) trains++; else singles++;
            require(pass.train() ? pass.lights().size() >= 8 && pass.lights().size() <= 12 : pass.lights().size() == 1, "Partial train");
            points += pass.lights().size();
            for (var light : pass.lights()) require(light.position() != null && light.previous() != null
                    && light.position().isFinite() && light.previous().isFinite()
                    && Float.isFinite(light.alpha()) && light.alpha() >= 0 && light.alpha() <= 1, "Invalid natural point");
        }
        require(trains <= 1 && singles <= 2 && points <= 14, "Natural population cap exceeded");
        return Map.of("trainPasses", trains, "singlePasses", singles, "totalPoints", points);
    }
    static Map<String, Object> window(Minecraft client, boolean restore) {
        var window = client.getWindow();
        if (restore) { SDLVideo.SDL_ShowWindow(window.handle()); SDLVideo.SDL_RestoreWindow(window.handle()); SDLVideo.SDL_RaiseWindow(window.handle()); }
        long flags = SDLVideo.SDL_GetWindowFlags(window.handle());
        return Map.of("width", window.getWidth(), "height", window.getHeight(), "iconified", window.isIconified(),
                "presentationEligible", !window.isIconified() && (flags & (SDLVideo.SDL_WINDOW_HIDDEN | SDLVideo.SDL_WINDOW_MINIMIZED)) == 0,
                "vsync", client.options.enableVsync().get(), "configuredFpsLimit", client.options.framerateLimit().get());
    }
}
