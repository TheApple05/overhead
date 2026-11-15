package dev.overhead.qa;

import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Portable, QA-only evidence identity. Origin paths and machine paths are never returned. */
final class EarlyOceanEvidenceIdentity {
    private static final List<String> CLASSES = List.of(
            "dev/overhead/qa/EarlyOceanEvidenceIdentity",
            "dev/overhead/qa/BenchmarkSceneReset",
            "dev/overhead/qa/BenchmarkObservationCamera",
            "dev/overhead/qa/BenchmarkLoadedReadiness",
            "dev/overhead/qa/BenchmarkLogicalFaces",
            "dev/overhead/qa/OceanDetailProbe",
            "dev/overhead/qa/IntegratedPixelControl",
            "dev/overhead/qa/SurfaceMaterialProbe",
            "dev/overhead/qa/ShaderCompatibilityEvidence",
            "dev/overhead/qa/PhotonPresentationEvidence",
            "dev/overhead/qa/PhotonPoolPublication",
            "dev/overhead/qa/PhotonPoolConfigSave",
            "dev/overhead/qa/ShaderMaterialDiagnosticBootstrap",
            "dev/overhead/qa/ShaderMaterialDiagnosticEvidence",
            "dev/overhead/qa/ShaderMaterialDiagnosticFixture",
            "dev/overhead/qa/ShaderMaterialPlayerAnchor",
            "dev/overhead/qa/BodyLightDiagnosticEvidence",
            "dev/overhead/qa/BodyLightDiagnosticBootstrap",
            "dev/overhead/qa/BodyLightDiagnosticFixture",
            "dev/overhead/render/BodyLightDiagnosticRenderer",
            "dev/overhead/render/ShaderMaterialDiagnosticRenderer",
            "dev/overhead/qa/BioluminescentVisualFixture",
            "dev/overhead/qa/LivingOceanVisualFixture",
            "dev/overhead/qa/OverheadVisualGameTest",
            "dev/overhead/qa/NativeFrameProfiler",
            "dev/overhead/qa/RenderWorkProfiler",
            "dev/overhead/qa/NativeGameplayRecorder",
            "dev/overhead/qa/NativePngCompression",
            "dev/overhead/qa/NativeWindowDiagnostics",
            "dev/overhead/qa/SimulationStageProfiler",
            "dev/overhead/qa/CloudPublicationProfiler",
            "dev/overhead/qa/EarlyOceanQaMixinPlugin",
            "dev/overhead/qa/VoxyInitializationProbe",
            "dev/overhead/qa/mixin/FixedIrisTimerMixin",
            "dev/overhead/qa/mixin/ProfileFramerateMixin",
            "dev/overhead/qa/mixin/ProfileGeometryMixin",
            "dev/overhead/qa/mixin/ProfileWorldRenderMixin",
            "dev/overhead/qa/mixin/ProfileFrameBoundaryMixin",
            "dev/overhead/qa/mixin/ProfileSubmissionMixin",
            "dev/overhead/qa/mixin/ProfilePackedEmissionMixin",
            "dev/overhead/qa/mixin/StageSceneMixin",
            "dev/overhead/qa/mixin/StageEnvironmentMixin",
            "dev/overhead/qa/mixin/StageCloudMixin",
            "dev/overhead/qa/mixin/StageCloudPublicationMeshMixin",
            "dev/overhead/qa/mixin/StageCloudPublicationCallsMixin",
            "dev/overhead/qa/mixin/StageBookMixin",
            "dev/overhead/qa/mixin/StageClientMixin",
            "dev/overhead/qa/mixin/BenchmarkObservationCameraMixin",
            "dev/overhead/qa/mixin/StageOceanMixin",
            "dev/overhead/qa/mixin/ShaderMaterialIsolationMixin",
            "dev/overhead/qa/mixin/PhotonProgramAssignmentMixin",
            "dev/overhead/qa/mixin/PhotonSubmissionContextMixin",
            "dev/overhead/qa/mixin/PhotonCallbacksMixin",
            "dev/overhead/qa/mixin/PhotonSelectedPackedMixin");

    private EarlyOceanEvidenceIdentity() { }

    private static final List<String> PHOTON26_CLASSES = List.of("dev/overhead/qa/PhotonBodyMinimumEvidence",
            "dev/overhead/qa/mixin/PhotonBodyMinimumCallbacksMixin", "dev/overhead/qa/mixin/PhotonBodyMinimumPackedMixin");

    static Map<String, Object> capture() throws Exception {
        FabricLoader loader = FabricLoader.getInstance();
        var versions = new TreeMap<String, String>();
        var origins = new TreeMap<String, Object>();
        for (ModContainer mod : loader.getAllMods()) {
            String id = mod.getMetadata().getId();
            versions.put(id, mod.getMetadata().getVersion().getFriendlyString());
            origins.put(id, origin(mod));
        }
        return Map.of("identitySchemaVersion", 3, "versions", versions, "modOrigins", origins,
                "qaHarness", harness(loader));
    }

    private static Map<String, Object> origin(ModContainer mod) throws Exception {
        var origin = mod.getOrigin();
        var archives = new ArrayList<String>();
        var directories = new ArrayList<String>();
        var failures = new ArrayList<String>();
        int inaccessible = 0;
        List<Path> paths = switch (origin.getKind()) {
            case PATH -> origin.getPaths();
            case NESTED -> FabricLoader.getInstance().getModContainer(origin.getParentModId())
                    .flatMap(parent -> parent.findPath(origin.getParentSubLocation())).map(List::of).orElse(List.of());
            case UNKNOWN -> List.of();
        };
        for (Path path : paths) {
            try {
                if (Files.isRegularFile(path)) archives.add(fileSha256(path));
                else if (Files.isDirectory(path)) directories.add(directoryIdentity(path));
                else inaccessible++;
            } catch (Exception failure) {
                // Exception messages often contain private paths. Keep only the type.
                failures.add(failure.getClass().getSimpleName()); inaccessible++;
            }
        }
        archives.sort(String::compareTo); directories.sort(String::compareTo); failures.sort(String::compareTo);
        var result = new LinkedHashMap<String, Object>();
        result.put("kind", origin.getKind().name()); result.put("archiveSha256", archives);
        result.put("directorySha256", directories); result.put("inaccessibleOrigins", inaccessible);
        result.put("readFailureTypes", failures);
        result.put("coverage", paths.isEmpty() ? "no_accessible_origin_or_builtin" : inaccessible == 0 ? "hashed" : "incomplete");
        return result;
    }

    static Map<String, Object> harness(FabricLoader loader) throws Exception {
        List<String> scope = CLASSES;
        if (Boolean.getBoolean(PhotonBodyMinimumEvidence.PROPERTY) || Boolean.getBoolean(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY)
                || Boolean.getBoolean(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY)) {
            var expanded = new ArrayList<>(CLASSES); expanded.addAll(PHOTON26_CLASSES); scope = List.copyOf(expanded);
        }
        if (Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) { var expanded = new ArrayList<>(scope);
            expanded.addAll(List.of("dev/overhead/qa/NaturalAnimalReceipt", "dev/overhead/qa/NaturalAnimalProjection",
                    "dev/overhead/qa/mixin/NaturalAnimalPublicationMixin", "dev/overhead/qa/mixin/NaturalAnimalGeometryMixin",
                    "dev/overhead/qa/mixin/NaturalAnimalBuilderMixin", "dev/overhead/qa/mixin/NaturalAnimalFrameMixin",
                    "dev/overhead/qa/mixin/NaturalAnimalRenderStateMixin")); scope = List.copyOf(expanded); }
        final List<String> activeScope = scope;
        String mixinResource = Boolean.getBoolean(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY) ? "overhead.qa.photon32-natural-arrival.mixins.json"
                : Boolean.getBoolean(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY) ? "overhead.qa.photon29-natural-animals.mixins.json"
                : Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY) ? "overhead.qa.natural-animals.mixins.json"
                : Boolean.getBoolean(PhotonBodyMinimumEvidence.PROPERTY) ? "overhead.qa.photon26.mixins.json" : "overhead.qa.mixins.json";
        var mod = loader.getModContainer("overhead-qa").orElseThrow();
        var classes = new TreeMap<String, String>();
        for (Path root : mod.getRootPaths()) {
            Path packageRoot = root.resolve("dev/overhead");
            if (!Files.isDirectory(packageRoot)) continue;
            try (var files = Files.walk(packageRoot)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String relative = portable(root.relativize(file));
                    if (activeScope.stream().anyMatch(name -> relative.equals(name + ".class")
                            || relative.startsWith(name + "$") && relative.endsWith(".class"))) {
                        String hash = fileSha256(file), previous = classes.putIfAbsent(relative, hash);
                        if (previous != null && !previous.equals(hash)) throw new IllegalStateException("Conflicting early QA class resources");
                    }
                }
            }
        }
        for (String name : activeScope) {
            if (!classes.containsKey(name + ".class")) throw new IllegalStateException("Missing early QA class resource: " + name);
        }
        Path sourceRoot = sourceRoot(loader.getGameDir());
        var sources = new TreeMap<String, String>();
        var required = new ArrayList<String>();
        for (String name : activeScope) required.add("java/" + name + ".java");
        required.add("resources/" + mixinResource); required.add("resources/fabric.mod.json");
        for (String relative : required) {
            String text = normalizedSource(relative, Files.readString(sourceRoot.resolve(relative), StandardCharsets.UTF_8));
            sources.put(relative, sha256(text.getBytes(StandardCharsets.UTF_8)));
        }
        var runtimeResources = new TreeMap<String, String>();
        for (String name : List.of(mixinResource, "fabric.mod.json")) {
            String relative = "resources/" + name;
            Path runtime = mod.findPath(name).orElseThrow(() -> new IllegalStateException("Missing runtime QA resource: " + name));
            String hash = sha256(normalizedSource(relative, Files.readString(runtime, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8));
            if (!hash.equals(sources.get(relative))) throw new IllegalStateException("Runtime QA resource differs from scoped source; process QA resources before launch: " + name);
            runtimeResources.put(relative, hash);
        }
        return Map.of("scope", "Executed early ocean entry point, route, recording, integrated pixel controls, frame/stage profiling, complete owned render-work frame ledger, deterministic benchmark scene reset/live boundaries, window diagnostics, Voxy startup probe and registered QA mixins; unrelated component fixtures excluded; QA metadata version excluded",
                "sourceSha256", treeSha256(sources), "classSha256", treeSha256(classes),
                "sourceFiles", sources, "classFiles", classes,
                "runtimeResources", runtimeResources,
                "sourceNormalization", "UTF-8 CRLF normalized to LF; fabric.mod.json parsed with version removed",
                "classScope", "Original compiled class resources for listed outer classes and all their nested classes, before mixin transformation");
    }

    private static String normalizedSource(String relative, String text) {
        text = text.replace("\r\n", "\n");
        if (relative.equals("resources/fabric.mod.json")) {
            var metadata = JsonParser.parseString(text).getAsJsonObject();
            metadata.remove("version"); return metadata.toString();
        }
        return text;
    }

    private static Path sourceRoot(Path gameDir) {
        String selected = System.getProperty("overhead.qa.harnessSourceRoot", "");
        if (!selected.isBlank()) return Path.of(selected);
        for (Path parent = gameDir.toAbsolutePath(); parent != null; parent = parent.getParent()) {
            Path candidate = parent.resolve("src/gametest");
            if (Files.isRegularFile(candidate.resolve("java/dev/overhead/qa/EarlyOceanEvidenceIdentity.java"))) return candidate;
        }
        throw new IllegalStateException("Early comparison requires accessible matching QA sources or overhead.qa.harnessSourceRoot");
    }

    private static String directoryIdentity(Path directory) throws Exception {
        var hashes = new TreeMap<String, String>();
        try (var files = Files.walk(directory)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) hashes.put(portable(directory.relativize(file)), fileSha256(file));
        }
        return treeSha256(hashes);
    }

    private static String treeSha256(Map<String, String> hashes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (var entry : new TreeMap<>(hashes).entrySet()) {
            digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8)); digest.update((byte) 0);
            digest.update(entry.getValue().getBytes(StandardCharsets.UTF_8)); digest.update((byte) '\n');
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String fileSha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static String portable(Path path) { return path.toString().replace('\\', '/'); }
}
