package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.environment.BioluminescentSwarm;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipFile;
import com.mojang.blaze3d.systems.RenderSystem;
import jdk.jfr.Recording;

/** Real-time exploration of generated ocean; never calls preview or changes terrain. QA mod only. */
public final class LivingOceanVisualFixture {
    private static final GsonBuilder JSON = new GsonBuilder().setPrettyPrinting();
    private static final SceneSettings DEFAULTS = SceneSettings.defaults();
    private static final Vec3d WIND = new Vec3d(.7, 0, .25);
    private static final double SPEED = .8;
    private static final int SETTLE_TICKS = 140;

    private LivingOceanVisualFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        if (Boolean.getBoolean("overhead.qa.earlyOcean")) {
            runEarly(context, world, output);
            return;
        }
        Files.createDirectories(output);
        Map<String, Object> report = new LinkedHashMap<>();
        List<Map<String, Object>> phases = new ArrayList<>();
        List<Map<String, Object>> captures = new ArrayList<>();
        report.put("status", "running");
        report.put("startedUtc", Instant.now().toString());
        report.put("method", "Normal generated world, seed 683015; connected ocean route selected using terrain only. Default Balanced activity 1; one production tick per live client tick; no previews, forced wildlife, pools, terrain edits, accelerated ticks, aiming at animals or population-selected camera positions. Spectator camera follows the same recorded route before and after. Surface and underwater passes. Projected counts are frustum candidates, not an occlusion/pixel guarantee; raw image controls independently test native pixel contribution.");
        report.put("limits", "Ocean component comparison on one workstation. CPU simulation includes reflection call overhead for both versions. Native GPU timestamps bracket world rendering, not whole-frame presentation. Frame samples include normal loaded-chunk streaming. Coverage samples are every four client ticks; pixel controls freeze ecosystem animation only at three fixed terrain-selected stations. Artistic quality and continuous video require separate review.");
        report.put("phases", phases);
        report.put("captures", captures);
        report.put("settings", DEFAULTS);
        report.put("requestedOceanSearchOrigin", Map.of("x", Integer.getInteger("overhead.qa.oceanOriginX", 0),
                "z", Integer.getInteger("overhead.qa.oceanOriginZ", 0)));
        AtomicReference<Driver> driverRef = new AtomicReference<>();
        AtomicReference<List<AmbientQuad>> renderData = new AtomicReference<>(List.of());
        OverheadRenderer renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0));
        renderer.setEnvironmentSupplier(renderData::get);
        boolean oldHud = context.computeOnClient(client -> client.gui.hud.isHidden());
        // The listener is inert after this fixture. It never enters the release JAR.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Driver driver = driverRef.get();
            if (driver != null) driver.step(client, renderData);
        });
        List<SwarmBridge> bridges = new ArrayList<>();
        try {
            world.getServer().runCommand("tick unfreeze");
            world.getServer().runCommand("gamemode spectator @p");
            world.getServer().runCommand("time set 18000");
            world.getServer().runCommand("weather clear");
            // Rules and spectator mode affect only this disposable QA world.
            world.getServer().runCommand("gamerule minecraft:advance_time false");
            context.runOnClient(client -> {
                renderer.register();
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.pauseOnLostFocus = false;
                client.options.improvedTransparency().set(false);
            });
            Route route = world.getServer().computeOnServer(server -> findRoute(server.overworld()));
            report.put("route", route);
            report.put("routeLengthBlocks", route.length);
            // Previsit terrain for both versions. No blocks/entities are inserted.
            for (int station = 0; station <= route.length / 64; station++) {
                double distance = Math.min(route.length, station * 64);
                teleport(world, route, distance, false);
                context.waitTicks(3);
                world.getConnection().waitForChunksRender(false);
            }
            String baselinePath = System.getProperty("overhead.qa.oceanBaselineJar", "");
            if (!baselinePath.isBlank()) {
                Path baseline = Path.of(baselinePath).toAbsolutePath();
                require(Files.isRegularFile(baseline), "Missing baseline JAR: " + baseline);
                report.put("baselineJar", baseline.toString());
                report.put("baselineSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(baseline))));
                bridges.add(SwarmBridge.baseline(baseline));
            }
            bridges.add(SwarmBridge.current());
            for (SwarmBridge bridge : bridges) {
                for (boolean underwater : new boolean[]{false, true}) {
                    String name = bridge.name + (underwater ? "-underwater" : "-surface");
                    System.out.println("Overhead living ocean phase: " + name);
                    bridge.clear();
                    teleport(world, route, 0, underwater);
                    context.waitTicks(6);
                    world.getConnection().waitForChunksRender(false);
                    Map<String, Object> windowRestore = context.computeOnClient(NativeWindowDiagnostics::restore);
                    context.waitTicks(10);
                    Driver driver = new Driver(bridge, route, underwater);
                    driverRef.set(driver);
                    context.waitTicks(SETTLE_TICKS);
                    driver.failureCheck();
                    Map<String, Object> windowAtStart = context.computeOnClient(client -> {
                        driver.measuring = true;
                        driver.moving = true;
                        // Collect throughout the route, rather than stopping after its first seconds.
                        NativeFrameProfiler.begin(100_000);
                        return NativeWindowDiagnostics.read(client);
                    });
                    Files.writeString(output.resolve("living-ocean-phase.json"), JSON.create().toJson(Map.of("phase", name, "state", "moving", "startedUtc", Instant.now().toString())));
                    // This wait follows actual client ticks; no manual simulation loop is used.
                    context.waitFor(client -> driver.finished || driver.failure != null, 2_400);
                    driver.failureCheck();
                    context.runOnClient(client -> { driver.moving = false; driver.measuring = false; });
                    Map<String, Object> phase = driver.report(name);
                    phases.add(phase);
                    phase.put("nativeWorldTiming", context.computeOnClient(client -> NativeFrameProfiler.result()));
                    phase.put("windowAtStart", windowAtStart);
                    phase.put("windowRestore", windowRestore);
                    phase.put("windowAtEnd", context.computeOnClient(NativeWindowDiagnostics::read));
                    phase.put("performanceValid", performanceWindowValid(windowAtStart)
                            && performanceWindowValid((Map<?, ?>) phase.get("windowAtEnd")));
                    phase.put("performanceValidityScope", "start/end native window visible and not minimized; inspect raw cadence and GPU queries for within-phase stalls before comparing FPS");
                    context.runOnClient(client -> NativeFrameProfiler.close());
                    report.put("latestCompletedPhase", name);
                    Files.writeString(output.resolve("living-ocean-progress.json"), JSON.create().toJson(report));
                    for (int station = 0; station < 3; station++) {
                        double distance = route.length * station / 2.0;
                        driverRef.set(null);
                        teleport(world, route, distance, underwater);
                        context.waitTicks(6);
                        world.getConnection().waitForChunksRender(false);
                        driverRef.set(driver);
                        context.waitTicks(100);
                        driver.failureCheck();
                        driverRef.set(null); // freeze only this ecosystem for stable pixel controls
                        capture(context, renderData, bridge.snapshot(), output, captures, name + "-station-" + station,
                                route.at(distance, underwater), bridge.diagnostics());
                    }
                    driverRef.set(null);
                    renderData.set(List.of());
                }
                context.runOnClient(client -> {
                    bridge.tick(client, false);
                    require(bridge.activeAnimals() == 0 && bridge.snapshot().isEmpty() && bridge.reads() == 0,
                            "Disable did not clear population, geometry and reads: " + bridge.name);
                });
            }
            report.put("disableCleanup", "both implementations cleared animals, geometry and reads");
            // Finally exercise the real orchestrator and renderer with every saved default on.
            // Standalone comparison objects stay stopped and the fixture renderer stays empty.
            context.runOnClient(client -> {
                renderData.set(List.of());
                OverheadClient.config().save(SceneSettings.defaults(), ExpandedSettings.defaults());
            });
            SwarmBridge integrated = new SwarmBridge("integrated-current", OverheadClient.currentEnvironment().ocean(), null);
            Driver live = new Driver(integrated, route, true);
            live.integrated = true;
            teleport(world, route, 0, true);
            context.waitTicks(6);
            world.getConnection().waitForChunksRender(false);
            Map<String, Object> integratedWindowRestore = context.computeOnClient(NativeWindowDiagnostics::restore);
            context.waitTicks(10);
            driverRef.set(live);
            context.waitTicks(SETTLE_TICKS);
            live.failureCheck();
            Map<String, Object> integratedWindowAtStart = context.computeOnClient(client -> {
                live.measuring = true; live.moving = true; NativeFrameProfiler.begin(100_000);
                return NativeWindowDiagnostics.read(client);
            });
            Files.writeString(output.resolve("living-ocean-phase.json"), JSON.create().toJson(Map.of("phase", "integrated-defaults-underwater", "state", "moving", "startedUtc", Instant.now().toString())));
            context.waitFor(client -> live.finished || live.failure != null, 2_400);
            live.failureCheck();
            context.runOnClient(client -> { live.moving = false; live.measuring = false; });
            var integration = live.report("integrated-defaults-underwater");
            integration.put("nativeWorldTiming", context.computeOnClient(client -> NativeFrameProfiler.result()));
            integration.put("windowAtStart", integratedWindowAtStart);
            integration.put("windowRestore", integratedWindowRestore);
            integration.put("windowAtEnd", context.computeOnClient(NativeWindowDiagnostics::read));
            integration.put("performanceValid", performanceWindowValid(integratedWindowAtStart)
                    && performanceWindowValid((Map<?, ?>) integration.get("windowAtEnd")));
            integration.put("performanceValidityScope", "start/end native window visible and not minimized; inspect raw cadence and GPU queries for within-phase stalls before comparing FPS");
            integration.put("configuration", "actual OverheadClient orchestrator, defaults in every category, production renderer, shared environment and cloud budgets; no standalone component ticking or duplicate drawing");
            integration.put("allOceanQuadsRetainedInEnvironment", live.retainedOceanGeometry);
            integration.put("peakSharedEnvironmentReads", live.peakSharedReads);
            integration.put("peakSharedEnvironmentQuads", live.peakSharedQuads);
            report.put("productionIntegration", integration);
            context.runOnClient(client -> NativeFrameProfiler.close());
            report.put("latestCompletedPhase", "integrated-defaults-underwater");
            Files.writeString(output.resolve("living-ocean-progress.json"), JSON.create().toJson(report));
            driverRef.set(null);
            for (boolean underwater : new boolean[]{true, false}) {
                teleport(world, route, route.length / 2.0, underwater);
                context.waitTicks(100);
                world.getConnection().waitForChunksRender(false);
                String name = "integrated-defaults-" + (underwater ? "underwater" : "surface");
                captures.add(Map.of("name", name, "screenshot", screenshot(context, output, name).toString(),
                        "method", "unedited actual production renderer; all defaults enabled, no preview or isolated debug renderer"));
            }
            String encoder = System.getProperty("overhead.qa.videoEncoder", "");
            List<Map<String, Object>> videos = new ArrayList<>();
            report.put("nativeGameplayVideos", videos);
            if (!encoder.isBlank()) {
                for (boolean underwater : new boolean[]{false, true}) {
                    String name = "unedited-native-" + (underwater ? "underwater" : "surface");
                    teleport(world, route, 0, underwater);
                    context.waitTicks(6);
                    world.getConnection().waitForChunksRender(false);
                    context.waitTicks(SETTLE_TICKS);
                    try (NativeGameplayRecorder recorder = new NativeGameplayRecorder(output, name, Path.of(encoder))) {
                        Driver videoDriver = new Driver(integrated, route, underwater);
                        videoDriver.integrated = true;
                        videoDriver.recorder = recorder;
                        videoDriver.moving = true;
                        // Performance measurement remains off throughout framebuffer readback,
                        // lossless disk capture and encoding. Production clocks keep running.
                        driverRef.set(videoDriver);
                        Files.writeString(output.resolve("living-ocean-phase.json"), JSON.create().toJson(Map.of("phase", name, "state", "recording_native_framebuffer", "startedUtc", Instant.now().toString())));
                        context.waitFor(client -> videoDriver.finished || videoDriver.failure != null, 2_400);
                        videoDriver.failureCheck();
                        context.runOnClient(client -> { videoDriver.moving = false; recorder.stop(); });
                        driverRef.set(null);
                        context.waitFor(client -> recorder.drained(), 1_200);
                        recorder.failureCheck();
                        videos.add(recorder.finish());
                        report.put("latestCompletedPhase", name);
                        Files.writeString(output.resolve("living-ocean-progress.json"), JSON.create().toJson(report));
                    }
                }
            } else {
                report.put("nativeGameplayVideoStatus", "not_recorded_no_explicit_encoder; continuous gameplay requirement remains outstanding");
            }
            boolean coverage = phases.stream().filter(p -> p.get("implementation").equals("current"))
                    .allMatch(p -> ((Number) p.get("effectCoverageFraction")).doubleValue() >= .9
                            && ((Number) p.get("longestEmptyGapSeconds")).doubleValue() <= 3);
            boolean wildlife = phases.stream().filter(p -> p.get("implementation").equals("current") && p.get("view").equals("underwater"))
                    .allMatch(p -> ((Number) p.get("animalCoverageFraction")).doubleValue() >= .8
                            && ((Number) ((Map<?, ?>) p.get("projectedAnimalDistribution")).get("p10")).intValue() >= 3);
            boolean pixels = captures.stream().filter(c -> c.get("name").toString().startsWith("current-"))
                    .allMatch(c -> Boolean.TRUE.equals(c.get("nativePixelContribution")));
            boolean integratedCoverage = ((Number) integration.get("effectCoverageFraction")).doubleValue() >= .9
                    && ((Number) integration.get("animalCoverageFraction")).doubleValue() >= .8
                    && ((Number) ((Map<?, ?>) integration.get("projectedAnimalDistribution")).get("p10")).intValue() >= 3
                    && ((Number) integration.get("longestEmptyGapSeconds")).doubleValue() <= 3
                    && live.retainedOceanGeometry;
            report.put("performanceBoundaryChecksPassed", phases.stream().allMatch(p -> Boolean.TRUE.equals(p.get("performanceValid")))
                    && Boolean.TRUE.equals(integration.get("performanceValid")));
            report.put("coverageAcceptance", Map.of("effectsInAtLeast90PercentOfRouteSamples", coverage,
                    "animalsInAtLeast80PercentOfUnderwaterSamples", wildlife,
                    "underwaterAnimalP10AtLeastThree", wildlife,
                    "nativePixelContributionAtAllSixFixedStations", pixels,
                    "actualProductionDefaultsCoverage", integratedCoverage,
                    "longestAllowedEmptyEffectGapSeconds", 3));
            report.put("status", coverage && wildlife && pixels && integratedCoverage ? "measured_coverage_passed_visual_and_video_review_required" : "measured_coverage_below_target");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed"); report.put("failure", failure.toString());
            throw failure;
        } finally {
            driverRef.set(null);
            try { context.runOnClient(client -> {
                renderData.set(List.of()); renderer.close(); NativeFrameProfiler.close();
                for (SwarmBridge bridge : bridges) bridge.clear();
                if (client.gui.hud.isHidden() != oldHud) client.gui.hud.toggle();
            }); } finally {
                report.put("finishedUtc", Instant.now().toString());
                Files.writeString(output.resolve("living-ocean-report.json"), JSON.create().toJson(report));
                Files.writeString(output.resolve("living-ocean-phase.json"), JSON.create().toJson(Map.of("state", "finished", "finishedUtc", Instant.now().toString())));
                for (SwarmBridge bridge : bridges) bridge.close();
            }
        }
    }

    /** Fast, full-production milestone. Each build is launched separately with an identical QA route. */
    private static void runEarly(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        Files.createDirectories(output);
        var report = new LinkedHashMap<String, Object>();
        var timings = new ArrayList<Map<String, Object>>();
        var coverage = new ArrayList<Map<String, Object>>();
        var videos = new ArrayList<Map<String, Object>>();
        var driverRef = new AtomicReference<Driver>();
        var unusedRenderData = new AtomicReference<List<AmbientQuad>>(List.of());
        int repeats = Math.clamp(Integer.getInteger("overhead.qa.earlyOceanRepeats", 2), 1, 5);
        boolean uncapped = Boolean.getBoolean("overhead.qa.uncapped");
        boolean footageOnly = Boolean.getBoolean("overhead.qa.earlyOceanFootageOnly");
        boolean allocationOnly = Boolean.getBoolean("overhead.qa.earlyOceanAllocationOnly");
        boolean timingOnly = Boolean.getBoolean("overhead.qa.earlyOceanTimingOnly");
        boolean pixelControls = Boolean.getBoolean("overhead.qa.earlyOceanPixelControls");
        boolean detailProbe = OceanDetailProbe.requested();
        boolean logicalPrefixObservation = Boolean.getBoolean(BenchmarkLogicalFaces.PROPERTY);
        CloudPublicationProfiler.validateRequestedMode();
        SurfaceMaterialProbe.validateRequestedMode();
        require((footageOnly ? 1 : 0) + (allocationOnly ? 1 : 0) + (timingOnly ? 1 : 0) <= 1,
                "Footage, timing and allocation diagnostics require separate runs");
        require(!pixelControls || footageOnly && !timingOnly && !allocationOnly, "Integrated pixels require the separate footage-only mode");
        require(!detailProbe || timingOnly && !allocationOnly && !footageOnly && !pixelControls && repeats == 1,
                "Detail probe requires its separate four-phase diagnostic mode");
        require(!logicalPrefixObservation || (allocationOnly || timingOnly) && !detailProbe && !footageOnly && !pixelControls,
                "Logical prefix observation requires its explicit controlled timing/allocation mode");
        boolean oldHud = context.computeOnClient(client -> client.gui.hud.isHidden());
        boolean oldVsync = context.computeOnClient(client -> client.options.enableVsync().get());
        int oldLimit = context.computeOnClient(client -> client.options.framerateLimit().get());
        SceneSettings oldSettings = OverheadClient.config().get();
        ExpandedSettings oldExpanded = OverheadClient.config().expanded();
        report.put("status", "running"); report.put("startedUtc", Instant.now().toString());
        report.put("timingPasses", timings); report.put("coveragePasses", coverage); report.put("nativeGameplayVideos", videos);
        report.put("method", "Generated seed 683015; terrain-selected 512-block ocean; production defaults; no preview, population injection, terrain edits or accelerated simulation. "
                + (allocationOnly ? "Separate warmed allocation/CPU JFR diagnostic; no timing or video acceptance."
                : footageOnly ? "Footage/coverage only, 60fps presentation and 10fps native recording; no timing acceptance."
                : timingOnly ? "Uncapped effects-off control and default-effects timing windows only; no coverage, recording or readback."
                : "Separate uncapped timing and real-time coverage/video traversals; compare exact inputs across release processes."));
        report.put("scope", "A playable visual/performance milestone, not completion of the DH/Voxy/shader matrix. Projected animals are candidates, not terrain-occlusion or recognizable-body proof. Native footage still needs predetermined-frame visual review.");
        report.put("repeatsPerView", repeats); report.put("uncappedRequested", uncapped);
        report.put("footageOnly", footageOnly); report.put("allocationOnly", allocationOnly);
        report.put("timingOnly", timingOnly);
        if (logicalPrefixObservation)
            report.put("logicalPrefixObservationPolicy", BenchmarkLogicalFaces.POLICY);
        if (timingOnly || allocationOnly) {
            report.put("sourceSceneWarmupMode", detailProbe ? OceanDetailProbe.MODE : BenchmarkSceneReset.MODE);
            report.put("sceneResetMode", BenchmarkSceneReset.MODE);
            report.put("simulationCameraPolicy", BenchmarkObservationCamera.POLICY);
            report.put("terrainReadinessPolicy", BenchmarkLoadedReadiness.POLICY);
        }
        var probePasses = new ArrayList<Map<String, Object>>();
        if (detailProbe) {
            report.put("detailProbeMode", OceanDetailProbe.MODE); report.put("detailProbePasses", probePasses);
            report.put("method", "Four explicitly unmeasured effects-off/on surface/underwater phases, each with140 actual warmup ticks and20 actual route ticks. Passive copies of existing camera/detail/animal/cache state only; no profiler, video, additional terrain queries or population forcing.");
        }
        report.put("settings", DEFAULTS); report.put("expandedSettings", ExpandedSettings.defaults());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Driver driver = driverRef.get();
            if (driver != null) driver.step(client, unusedRenderData);
        });
        try {
            report.put("runtimeIdentity", evidenceIdentity(context));
            if (pixelControls) context.runOnClient(client -> {
                try { IntegratedPixelControl.prevalidateGeometry(); }
                catch (ReflectiveOperationException error) { throw new IllegalStateException("Pixel control geometry ABI unavailable", error); }
                if (SurfaceMaterialProbe.requested()) SurfaceMaterialProbe.prepare();
            });
            world.getServer().runCommand("tick unfreeze");
            world.getServer().runCommand("gamemode spectator @p");
            world.getServer().runCommand("time set 18000");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamerule minecraft:advance_time false");
            Route route = world.getServer().computeOnServer(server -> findRoute(server.overworld()));
            require(route.length == 512, "Early before/after evidence requires the complete 512-block route");
            report.put("route", route);
            report.put("routeSha256", sha256(canonicalJson(route).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            report.put("routeHashMethod", "SHA-256 of complete route JSON with recursively sorted object keys and compact UTF-8 serialization");
            for (int station = 0; station <= 8; station++) {
                teleport(world, route, station * 64, false);
                context.waitTicks(3); world.getConnection().waitForChunksRender(false);
            }
            context.runOnClient(client -> {
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.gui.toastManager().clear(); client.options.pauseOnLostFocus = false;
                client.options.improvedTransparency().set(false);
                OverheadClient.config().save(DEFAULTS, ExpandedSettings.defaults());
            });
            var integrated = new SwarmBridge("integrated-current", OverheadClient.currentEnvironment().ocean(), null);
            if (allocationOnly) {
                allocationRoute(context, world, output, report, driverRef, integrated, route, uncapped);
                return;
            }
            // Two effects-off controls establish incremental GPU/CPU cost. Further
            // repeats keep actual defaults on; this is a fast milestone, not the
            // final five interleaved release benchmark.
            if (!footageOnly) for (int repeat = -1; repeat < repeats; repeat++) for (boolean underwater : new boolean[]{false, true}) {
                boolean enabled = repeat >= 0;
                String name = "timing-" + (enabled ? repeat : "control-off") + "-" + (underwater ? "underwater" : "surface");
                context.runOnClient(client -> {
                    client.options.enableVsync().set(false);
                    client.options.framerateLimit().set(uncapped ? 260 : 120);
                    OverheadClient.config().save(enabled ? DEFAULTS : new SceneSettings(false, false, false, false,
                            0, 0, 0, 0, 0, DEFAULTS.performance()), ExpandedSettings.defaults());
                });
                teleport(world, route, 0, underwater); context.waitTicks(6);
                world.getConnection().waitForChunksRender(false);
                var restored = context.computeOnClient(NativeWindowDiagnostics::restore);
                context.waitTicks(10);
                Driver driver = new Driver(integrated, route, underwater);
                driver.integrated = true; driver.collectProjected = false;
                if (timingOnly) driver.readinessTicket = BenchmarkLoadedReadiness.await(context, world, route.at(0, underwater));
                Map<String, Object> start;
                if (timingOnly) {
                    context.runOnClient(client -> {
                        if (detailProbe) driver.armDetailProbe(name);
                        else {
                            if (logicalPrefixObservation) driver.enableLogicalPrefixObservation();
                            NativeFrameProfiler.prepare(100_000);
                            driver.armBenchmark(NativeFrameProfiler::startPrepared, NativeFrameProfiler::stopCollection);
                        }
                        driverRef.set(driver);
                    });
                    context.waitFor(client -> driver.benchmarkStarted || driver.failure != null, 2_400); driver.failureCheck();
                    start = driver.benchmarkWindowStart;
                } else {
                    driverRef.set(driver);
                    context.waitTicks(SETTLE_TICKS); driver.failureCheck();
                    start = context.computeOnClient(client -> {
                        driver.measuring = true; driver.moving = true; NativeFrameProfiler.begin(100_000);
                        return NativeWindowDiagnostics.read(client);
                    });
                }
                writeEarlyProgress(output, report, name, "timing");
                context.waitFor(client -> driver.finished || driver.failure != null, 2_400); driver.failureCheck();
                context.runOnClient(client -> { driver.moving = false; driver.measuring = false; });
                var phase = driver.report(name);
                phase.put("effectsEnabled", enabled);
                if (!detailProbe) phase.put("nativeWorldTiming", context.computeOnClient(client -> NativeFrameProfiler.result()));
                phase.put("windowRestore", restored); phase.put("windowAtStart", start);
                var end = timingOnly ? driver.benchmarkWindowEnd : context.computeOnClient(NativeWindowDiagnostics::read);
                phase.put("windowAtEnd", end);
                if (!detailProbe) phase.put("performanceValid", performanceWindowValid(start) && performanceWindowValid(end)
                            && (!uncapped || !Boolean.TRUE.equals(start.get("vsync"))
                            && ((Number) start.get("configuredFpsLimit")).intValue() == 260));
                phase.put("timingScope", detailProbe ? "Passive short diagnostic; no native profiler or performance acceptance. Copying full actor/cache state deliberately changes workload."
                        : "All default production effects. Projected-face counting, framebuffer readback, recording and encoding disabled. 260 is Minecraft's maximum/unlimited limiter setting; inspect actual cadence. CPU/GPU/allocated-byte instrumentation remains QA-only.");
                phase.put("allOceanQuadsRetainedInEnvironment", driver.retainedOceanGeometry);
                phase.put("peakSharedEnvironmentReads", driver.peakSharedReads);
                phase.put("peakSharedEnvironmentQuads", driver.peakSharedQuads);
                if (detailProbe) probePasses.add(phase); else timings.add(phase);
                driverRef.set(null); context.runOnClient(client -> NativeFrameProfiler.close());
                writeEarlyProgress(output, report, name, "timing_complete");
            }
            if (detailProbe) {
                require(probePasses.size() == OceanDetailProbe.MAX_PHASES, "Detail probe missed a phase");
                report.put("status", "detail_probe_completed_unmeasured_no_acceptance");
                report.put("timingStatus", "not_collected_passive_diagnostic"); report.put("videoStatus", "not_collected_passive_diagnostic");
                return;
            }
            if (timingOnly) {
                boolean valid = !timings.isEmpty() && timings.stream().allMatch(phase -> Boolean.TRUE.equals(phase.get("performanceValid")));
                report.put("performanceBoundaryChecksPassed", valid);
                report.put("timingStatus", "effects-off controls and default-effects windows collected; comparative/interleaved review still required");
                report.put("videoStatus", "not_collected_timing_only");
                report.put("status", valid ? "timing_only_windows_valid_comparative_review_required" : "timing_only_invalid_window");
                return;
            }
            String encoder = System.getProperty("overhead.qa.videoEncoder", "");
            for (boolean underwater : new boolean[]{false, true}) {
                String name = "early-native-" + (underwater ? "underwater" : "surface");
                context.runOnClient(client -> {
                    client.options.enableVsync().set(false); client.options.framerateLimit().set(60);
                    client.gui.toastManager().clear();
                });
                var captureRestore = context.computeOnClient(NativeWindowDiagnostics::restore); context.waitTicks(10);
                teleport(world, route, 0, underwater); context.waitTicks(6);
                world.getConnection().waitForChunksRender(false); context.waitTicks(SETTLE_TICKS);
                context.runOnClient(client -> ShaderCompatibilityEvidence.checkpoint(
                        underwater ? "natural-underwater-start" : "natural-surface-start", client));
                var captureStart = context.computeOnClient(NativeWindowDiagnostics::read);
                require(performanceWindowValid(captureStart), "Native capture window is not presentation-eligible");
                NativeGameplayRecorder recorder = encoder.isBlank() ? null : new NativeGameplayRecorder(output, name, Path.of(encoder));
                try {
                    report.put("captureInProgress", Map.of("name", name, "windowAtStart", captureStart,
                            "pngCompression", recorder == null ? Map.of("status", "no_native_recording") : recorder.compressionReport()));
                    Driver driver = new Driver(integrated, route, underwater);
                    driver.integrated = true; driver.measuring = true; driver.moving = true; driver.recorder = recorder;
                    driverRef.set(driver); writeEarlyProgress(output, report, name, recorder == null ? "coverage" : "coverage_and_video");
                    context.waitFor(client -> driver.finished || driver.failure != null, 2_400); driver.failureCheck();
                    context.runOnClient(client -> { driver.moving = false; driver.measuring = false; if (recorder != null) recorder.stop(); });
                    driverRef.set(null);
                    var sample = driver.report(name);
                    sample.remove("simulationCpu");
                    sample.put("performanceComparable", false);
                    sample.put("scope", "Coverage and native video only; projected-face sampling/readback are excluded from timing traversals");
                    sample.put("windowRestore", captureRestore); sample.put("windowAtStart", captureStart);
                    var captureEnd = context.computeOnClient(NativeWindowDiagnostics::read);
                    require(performanceWindowValid(captureEnd), "Native capture window lost presentation eligibility");
                    context.runOnClient(client -> ShaderCompatibilityEvidence.checkpoint(
                            underwater ? "natural-underwater-end" : "natural-surface-end", client));
                    sample.put("windowAtEnd", captureEnd);
                    coverage.add(sample);
                    if (recorder != null) {
                        context.waitFor(client -> recorder.drained(), 1_200); recorder.failureCheck(); videos.add(recorder.finish());
                    }
                    report.remove("captureInProgress");
                    writeEarlyProgress(output, report, name, "coverage_complete");
                } finally { if (recorder != null) recorder.close(); }
            }
            if (pixelControls) integratedPixelControls(context, world, output, report, route);
            boolean timingValid = timings.stream().allMatch(phase -> Boolean.TRUE.equals(phase.get("performanceValid")));
            boolean effects = coverage.stream().allMatch(phase -> ((Number) phase.get("effectCoverageFraction")).doubleValue() >= .9
                    && ((Number) phase.get("longestEmptyGapSeconds")).doubleValue() <= 3);
            boolean animals = coverage.stream().filter(phase -> phase.get("view").equals("underwater"))
                    .allMatch(phase -> ((Number) phase.get("animalCoverageFraction")).doubleValue() >= .8
                            && ((Number) ((Map<?, ?>) phase.get("projectedAnimalDistribution")).get("p10")).intValue() >= 3);
            report.put("coverageAcceptance", Map.of("effectsAtLeast90Percent", effects, "underwaterAnimalsAtLeast80PercentAndP10AtLeastThree", animals));
            if (footageOnly) {
                report.put("timingStatus", "not_collected_footage_only; 60fps native presentation, 20Hz traversal and 10fps lossless recording");
                report.put("status", pixelControls
                        ? effects && animals ? "early_integrated_pixel_controls_completed_visual_review_required" : "early_integrated_pixel_controls_coverage_below_target"
                        : effects && animals ? "footage_only_coverage_pass_visual_review_required" : "footage_only_coverage_below_target");
            } else {
                report.put("performanceBoundaryChecksPassed", timingValid);
                report.put("status", effects && animals && timingValid ? "early_measured_pass_visual_and_comparative_budget_review_required" : "early_evidence_below_target");
            }
            report.put("videoStatus", videos.size() == 2 ? "two_full_unedited_native_routes_recorded" : "not_recorded_no_explicit_encoder");
        } catch (Exception | AssertionError error) {
            report.put("status", "failed"); report.put("failure", error.toString()); throw error;
        } finally {
            driverRef.set(null);
            try { context.runOnClient(client -> {
                BenchmarkObservationCamera.clear();
                OceanDetailProbe.clear();
                SurfaceMaterialProbe.clear();
                NativeFrameProfiler.close(); SimulationStageProfiler.stop();
                if (Boolean.getBoolean("overhead.qa.oceanStageProbe")) OceanStageProbe.stop();
                OverheadClient.config().save(oldSettings, oldExpanded);
                client.options.enableVsync().set(oldVsync); client.options.framerateLimit().set(oldLimit);
                if (client.gui.hud.isHidden() != oldHud) client.gui.hud.toggle();
            }); } finally {
                report.put("finishedUtc", Instant.now().toString());
                Files.writeString(output.resolve("early-ocean-report.json"),
                        Boolean.getBoolean("overhead.qa.oceanStageProbe") ? OceanStageProbe.json(report) : JSON.create().toJson(report));
                writeEarlyProgress(output, report, "finished", "finished");
            }
        }
    }

    private static void integratedPixelControls(ClientGameTestContext context, TestSingleplayerContext world, Path output,
                                                Map<String, Object> report, Route route) throws Exception {
        String type = "stationary-integrated-mesh-off-on-off";
        var pairs = new ArrayList<Map<String, Object>>();
        var ledger = new LinkedHashMap<String, Object>();
        var identity = (Map<?, ?>) report.get("runtimeIdentity"); var harness = (Map<?, ?>) identity.get("qaHarness");
        ledger.put("schemaVersion", 1); ledger.put("status", "running"); ledger.put("controlType", type);
        ledger.put("runtimeIdentitySha256", sha256(canonicalJson(identity).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        ledger.put("routeSha256", report.get("routeSha256")); ledger.put("productionJarSha256", identity.get("evidenceJarSha256"));
        ledger.put("qaSourceSha256", harness.get("sourceSha256")); ledger.put("qaClassSha256", harness.get("classSha256"));
        ledger.put("expectedOffControls", 12); ledger.put("expectedOnControls", 6); ledger.put("pairs", pairs);
        ledger.put("limits", "Three fixed terrain-route stations per view. The hide switch changes only submitted Overhead mesh. The existing scene freeze clears Overhead-owned ambient particles (native and soft replacements) equally for ON and OFF; vanilla/background particles, water tint, fog and texture animation remain. Stationary controls are not moving off-control videos, and light pixels do not prove recognizable anatomy.");
        report.put("integratedPixelControls", ledger);
        var isolation = new LinkedHashMap<String, Object>();
        var isolationStations = new ArrayList<Map<String, Object>>();
        if (SurfaceMaterialProbe.requested()) {
            isolation.put("schemaVersion", 1); isolation.put("policy", SurfaceMaterialProbe.POLICY); isolation.put("status", "running");
            isolation.put("productionJarSha256", identity.get("evidenceJarSha256"));
            isolation.put("qaSourceSha256", harness.get("sourceSha256")); isolation.put("qaClassSha256", harness.get("classSha256"));
            isolation.put("abi", SurfaceMaterialProbe.identity()); isolation.put("stations", isolationStations);
            isolation.put("expectedStations", 3); isolation.put("expectedAdditionalPngs", 12);
            isolation.put("timingOrPerformanceAcceptance", false); isolation.put("additionalWorldQueries", 0);
            isolation.put("forcedActors", 0); isolation.put("normalControlRecordsPreserved", true);
            isolation.put("scope", "QA-only surface Packed copies after ordinary OFF/ON/OFF records. Material UV labels do not prove effect ownership. Original extraction counters, solid/translucent submissions, terrain, actors and settings are unchanged. Vanilla particles and water texture animation continue; no visual, causal, compatibility or performance acceptance.");
            report.put("surfaceMaterialProbe", isolation);
        }
        boolean freezesRestored = true;
        for (boolean underwater : new boolean[]{false, true}) for (int station = 0; station < 3; station++) {
            double distance = route.length * station / 2.0;
            teleport(world, route, distance, underwater); context.waitTicks(6);
            world.getConnection().waitForChunksRender(false); context.waitTicks(SETTLE_TICKS);
            var pair = new LinkedHashMap<String, Object>();
            pair.put("station", station); pair.put("view", underwater ? "underwater" : "surface");
            pair.put("routeDistanceBlocks", distance); pair.put("controlType", type);
            pair.put("frozenDuringPair", true); pair.put("backgroundSettingsPreserved", true);
            pair.put("terrainSelectedPosition", route.at(distance, underwater));
            SceneSettings settingsBefore = OverheadClient.config().get(); ExpandedSettings expandedBefore = OverheadClient.config().expanded();
            IntegratedPixelControl.Scope scope = context.computeOnClient(client -> {
                try { return IntegratedPixelControl.begin(); }
                catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot begin integrated pixel controls", error); }
            });
            String prefix = "early-pixels-" + (underwater ? "underwater" : "surface") + "-s" + station;
            try {
                pair.put("sceneTimeBefore", context.computeOnClient(client -> scope.time()));
                pair.put("offBefore", integratedPixelFrame(context, output, prefix + "-off-before", "OFF_BEFORE", true));
                pair.put("on", integratedPixelFrame(context, output, prefix + "-on", "ON", false));
                pair.put("offAfter", integratedPixelFrame(context, output, prefix + "-off-after", "OFF_AFTER", true));
                pair.put("sceneTimeAfter", context.computeOnClient(client -> scope.time()));
                require(pair.get("sceneTimeBefore").equals(pair.get("sceneTimeAfter")), "Scene animation advanced during paired pixel controls");
                require(settingsBefore.equals(OverheadClient.config().get()) && expandedBefore.equals(OverheadClient.config().expanded()),
                        "Pixel mesh controls changed saved/background effect settings");
                pairs.add(pair);
                if (!underwater && SurfaceMaterialProbe.requested())
                    isolationStations.add(surfaceMaterialFrames(context, output, prefix, station, distance, scope, pair));
            } finally {
                context.runOnClient(client -> SurfaceMaterialProbe.clear());
                context.runOnClient(client -> scope.close()); context.waitTicks(6);
                freezesRestored &= context.computeOnClient(client -> scope.freezeRestored());
                ledger.put("sceneFreezeRestored", freezesRestored);
                ledger.put("rendererHideFlagRestored", IntegratedPixelControl.restored());
            }
            writeEarlyProgress(output, report, prefix, "stationary_pixel_control_complete");
        }
        require(pairs.size() == 6 && freezesRestored && IntegratedPixelControl.restored(), "Incomplete integrated pixel controls or cleanup");
        ledger.put("status", "completed_controls_verified");
        if (SurfaceMaterialProbe.requested()) {
            require(isolationStations.size() == 3 && !SurfaceMaterialProbe.isActive(), "Incomplete surface isolation or filter cleanup");
            isolation.put("sceneFreezeRestored", freezesRestored); isolation.put("filterRestored", true);
            isolation.put("status", "completed_isolation_captures_no_acceptance");
        }
    }

    private static Map<String, Object> surfaceMaterialFrames(ClientGameTestContext context, Path output, String prefix,
            int station, double distance, IntegratedPixelControl.Scope scope, Map<String, Object> normalPair) throws Exception {
        var frames = new ArrayList<Map<String, Object>>();
        SceneSettings settings = OverheadClient.config().get(); ExpandedSettings expanded = OverheadClient.config().expanded();
        double time = context.computeOnClient(client -> scope.time());
        String sourceDigest = null;
        Map<?, ?> fixed = (Map<?, ?>) normalPair.get("on");
        try {
            context.runOnClient(client -> IntegratedPixelControl.select(false));
            for (SurfaceMaterialProbe.Mode mode : SurfaceMaterialProbe.Mode.values()) {
                context.runOnClient(client -> { SurfaceMaterialProbe.select(mode); client.gui.toastManager().clear(); });
                context.waitTicks(6); context.waitFor(client -> SurfaceMaterialProbe.flushed(mode), 600);
                var frame = new LinkedHashMap<String, Object>(context.computeOnClient(client -> SurfaceMaterialProbe.counts()));
                long selectedGeneration = ((Number) frame.get("selectionGeneration")).longValue();
                var window = context.computeOnClient(NativeWindowDiagnostics::read);
                require(performanceWindowValid(window) && ((Number) window.get("configuredFpsLimit")).intValue() == 60
                        && ((Number) window.get("effectiveFpsLimit")).intValue() == 60 && !Boolean.TRUE.equals(window.get("vsync")),
                        "Surface probe lost native pixel capture boundary");
                String name = prefix + "-material-" + mode.name().toLowerCase(java.util.Locale.ROOT);
                require(!Files.exists(output.resolve(name + ".png")), "Surface probe image already exists");
                Path image = screenshot(context, output, name);
                require(image.toRealPath().getParent().equals(output.toRealPath()), "Surface probe image escaped evidence directory");
                var observed = context.computeOnClient(client -> SurfaceMaterialProbe.counts());
                require(((Number) observed.get("selectionGeneration")).longValue() == selectedGeneration
                        && ((Number) observed.get("observedExtractions")).longValue() >= 3
                        && frame.get("sourceSurfaceSha256").equals(observed.get("sourceSurfaceSha256"))
                        && frame.get("submittedSurfaceSha256").equals(observed.get("submittedSurfaceSha256")), "Surface probe changed during readback");
                frame.put("observedExtractions", observed.get("observedExtractions"));
                frame.put("window", window); frame.put("role", mode.name()); frame.put("file", image.getFileName().toString());
                frame.put("camera", context.computeOnClient(client -> Map.of("x", client.gameRenderer.mainCamera().position().x,
                        "y", client.gameRenderer.mainCamera().position().y, "z", client.gameRenderer.mainCamera().position().z,
                        "yaw", client.player.getYRot(), "pitch", client.player.getXRot())));
                frame.put("playerFootPosition", context.computeOnClient(client -> Map.of("x",client.player.getX(),"y",client.player.getY(),"z",client.player.getZ())));
                frame.put("playerEyeHeight", context.computeOnClient(client -> client.player.getEyeHeight()));
                frame.put("sceneTime", context.computeOnClient(client -> scope.time()));
                require(fixed.get("camera").equals(frame.get("camera")) && fixed.get("playerFootPosition").equals(frame.get("playerFootPosition"))
                        && fixed.get("playerEyeHeight").equals(frame.get("playerEyeHeight")) && frame.get("sceneTime").equals(time), "Surface probe pose or scene time changed");
                try (var stream = Files.newInputStream(image); NativeImage pixels = NativeImage.read(stream)) {
                    require(pixels.getWidth() == 1920 && pixels.getHeight() == 1080, "Unexpected surface probe dimensions");
                    frame.put("width", pixels.getWidth()); frame.put("height", pixels.getHeight());
                }
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                try (var stream = Files.newInputStream(image)) { byte[] buffer = new byte[8192]; int n; while ((n=stream.read(buffer))!=-1)hash.update(buffer,0,n); }
                frame.put("sha256", HexFormat.of().formatHex(hash.digest()));
                String source = (String) frame.get("sourceSurfaceSha256");
                if (sourceDigest == null) sourceDigest = source;
                require(sourceDigest.equals(source), "Source surface changed between material isolation modes");
                frames.add(frame);
            }
            require(settings.equals(OverheadClient.config().get()) && expanded.equals(OverheadClient.config().expanded()), "Surface probe changed settings");
            var result = new LinkedHashMap<String, Object>();
            result.put("station",station);result.put("view","surface");result.put("routeDistanceBlocks",distance);
            result.put("sceneTimeBefore",time); result.put("sceneTimeAfter",context.computeOnClient(client -> scope.time()));
            result.put("sourceSurfaceSha256",sourceDigest); result.put("sourceSurfaceStable",true); result.put("settingsUnchanged",true);
            result.put("normalPairRecordsPreserved",true); result.put("frames",frames); return result;
        } finally {
            context.runOnClient(client -> { SurfaceMaterialProbe.clear(); IntegratedPixelControl.select(true); });
        }
    }

    private static Map<String, Object> integratedPixelFrame(ClientGameTestContext context, Path output,
                                                            String name, String role, boolean hidden) throws Exception {
        context.runOnClient(client -> { IntegratedPixelControl.select(hidden); client.gui.toastManager().clear(); });
        // Live ticks plus observed extraction passes flush geometry queued before the visibility switch.
        context.waitTicks(6); context.waitFor(client -> IntegratedPixelControl.flushed(hidden), 600);
        var window = context.computeOnClient(NativeWindowDiagnostics::read);
        require(performanceWindowValid(window) && ((Number) window.get("configuredFpsLimit")).intValue() == 60
                        && ((Number) window.get("effectiveFpsLimit")).intValue() == 60 && !Boolean.TRUE.equals(window.get("vsync")),
                "Pixel control lost its60fps native capture boundary");
        require(!Files.exists(output.resolve(name + ".png")), "Pixel control filename already exists");
        Path image = screenshot(context, output, name);
        require(image.toRealPath().getParent().equals(output.toRealPath()), "Pixel image escaped its evidence directory");
        var result = new LinkedHashMap<String, Object>(context.computeOnClient(client -> IntegratedPixelControl.counts()));
        result.put("window", window);
        result.put("camera", context.computeOnClient(client -> Map.of("x", client.gameRenderer.mainCamera().position().x,
                "y", client.gameRenderer.mainCamera().position().y, "z", client.gameRenderer.mainCamera().position().z,
                "yaw", client.player.getYRot(), "pitch", client.player.getXRot())));
        result.put("playerFootPosition", context.computeOnClient(client -> Map.of(
                "x", client.player.getX(), "y", client.player.getY(), "z", client.player.getZ())));
        result.put("playerEyeHeight", context.computeOnClient(client -> client.player.getEyeHeight()));
        result.put("role", role); result.put("file", image.getFileName().toString());
        try (var stream = Files.newInputStream(image); NativeImage pixels = NativeImage.read(stream)) {
            require(pixels.getWidth() == 1920 && pixels.getHeight() == 1080, "Unexpected native pixel-control dimensions");
            result.put("width", pixels.getWidth()); result.put("height", pixels.getHeight());
        }
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (var stream = Files.newInputStream(image)) { byte[] buffer = new byte[8192]; int n; while ((n = stream.read(buffer)) != -1) hash.update(buffer, 0, n); }
        result.put("sha256", HexFormat.of().formatHex(hash.digest()));
        return result;
    }

    private static void allocationRoute(ClientGameTestContext context, TestSingleplayerContext world, Path output,
                                        Map<String, Object> report, AtomicReference<Driver> driverRef,
                                        SwarmBridge integrated, Route route, boolean uncapped) throws Exception {
        boolean stageProbe = Boolean.getBoolean("overhead.qa.oceanStageProbe");
        context.runOnClient(client -> {
            client.options.enableVsync().set(false); client.options.framerateLimit().set(uncapped ? 260 : 120);
        });
        report.put("windowRestore", context.computeOnClient(NativeWindowDiagnostics::restore)); context.waitTicks(10);
        teleport(world, route, 0, true); context.waitTicks(6);
        world.getConnection().waitForChunksRender(false);
        Driver driver = new Driver(integrated, route, true);
        driver.integrated = true; driver.collectProjected = false;
        driver.readinessTicket = BenchmarkLoadedReadiness.await(context, world, route.at(0, true));
        if (Boolean.getBoolean(BenchmarkLogicalFaces.PROPERTY))
            context.runOnClient(client -> driver.enableLogicalPrefixObservation());
        context.runOnClient(client -> SimulationStageProfiler.prepare());
        if (stageProbe) context.runOnClient(client -> OceanStageProbe.prepare());
        Path destination = output.resolve("allocation-underwater.jfr");
        try (Recording recording = new Recording()) {
            recording.setName("Overhead separate allocation and CPU diagnostic");
            recording.setToDisk(true); recording.setMaxSize(64L * 1024 * 1024);
            recording.enable("jdk.ObjectAllocationSample").withStackTrace().with("throttle", "200/s");
            recording.enable("jdk.ExecutionSample").withStackTrace().withPeriod(Duration.ofMillis(10));
            recording.start();
            context.runOnClient(client -> {
                driver.armBenchmark(() -> { SimulationStageProfiler.start(); if (stageProbe) OceanStageProbe.start(); }, () -> {
                    SimulationStageProfiler.stop();
                    if (stageProbe) OceanStageProbe.stop();
                    recording.stop(); // After the exact last stage tick, before Driver publishes finished.
                });
                driverRef.set(driver);
            });
            context.waitFor(client -> driver.benchmarkStarted || driver.failure != null, 2_400); driver.failureCheck();
            writeEarlyProgress(output, report, "allocation-only-underwater", "jfr_diagnostic_no_timing_or_video");
            context.waitFor(client -> driver.finished || driver.failure != null, 2_400); driver.failureCheck();
            context.runOnClient(client -> {
                driver.measuring = false; driver.moving = false; SimulationStageProfiler.stop();
                if (stageProbe) OceanStageProbe.stop();
            });
            require(recording.getState() == jdk.jfr.RecordingState.STOPPED, "Diagnostic recording did not stop at the live route boundary");
            recording.dump(destination);
        }
        driverRef.set(null);
        var traversal = driver.report("allocation-only-underwater"); traversal.remove("simulationCpu");
        report.put("allocationRoute", traversal);
        report.put("simulationStages", context.computeOnClient(client -> SimulationStageProfiler.result()));
        if (stageProbe) report.put("oceanStageProbe", context.computeOnClient(client -> OceanStageProbe.report()));
        if (CloudPublicationProfiler.requested())
            report.put("cloudPublicationStages", context.computeOnClient(client -> CloudPublicationProfiler.result()));
        report.put("diagnosticRecording", Map.of("file", destination.toString(),
                "events", List.of("jdk.ObjectAllocationSample 200/s with stack traces", "jdk.ExecutionSample 10ms with stack traces"),
                "scope", "Recording resources start before reset/warmup. Analyze global JFR samples only within allocationRoute.benchmarkControls.start/end UTC boundaries; simulation-stage collection is exactly the640 live route ticks. No native timing, projected-face sampling, readback, video or performance acceptance.",
                "routeIntervalUtc", Map.of("start", driver.benchmarkStartState.get("recordedUtc"),
                        "end", driver.benchmarkEndState.get("recordedUtc")), "containsResetAndWarmupOutsideRouteInterval", true,
                "recordingStoppedInDriverEndCallback", true));
        report.put("timingStatus", "not_collected_separate_jfr_diagnostic");
        report.put("videoStatus", "not_collected_separate_jfr_diagnostic");
        report.put("status", "allocation_and_cpu_diagnostic_completed_no_performance_acceptance");
    }

    private static String canonicalJson(Object value) {
        var gson = new GsonBuilder().disableHtmlEscaping().create();
        return gson.toJson(sortedJson(gson.toJsonTree(value)));
    }

    private static JsonElement sortedJson(JsonElement value) {
        if (value.isJsonObject()) {
            var result = new JsonObject();
            value.getAsJsonObject().keySet().stream().sorted()
                    .forEach(key -> result.add(key, sortedJson(value.getAsJsonObject().get(key))));
            return result;
        }
        if (value.isJsonArray()) {
            var result = new JsonArray();
            for (JsonElement child : value.getAsJsonArray()) result.add(sortedJson(child));
            return result;
        }
        return value;
    }

    private static void writeEarlyProgress(Path output, Map<String, Object> report, String phase, String state) throws Exception {
        Files.writeString(output.resolve("early-ocean-progress.json"), JSON.create().toJson(report));
        Files.writeString(output.resolve("living-ocean-phase.json"), JSON.create().toJson(Map.of("phase", phase, "state", state, "utc", Instant.now().toString())));
    }

    private static Map<String, Object> evidenceIdentity(ClientGameTestContext context) throws Exception {
        var identity = new LinkedHashMap<String, Object>();
        identity.putAll(EarlyOceanEvidenceIdentity.capture());
        identity.put("device", context.computeOnClient(client -> RenderSystem.getDevice().getDeviceInfo().toString()));
        String selected = System.getProperty("overhead.qa.evidenceJar", "");
        require(!selected.isBlank(), "Early release evidence requires an explicit overhead.qa.evidenceJar");
        Path jar = Path.of(selected).toAbsolutePath(); require(Files.isRegularFile(jar), "Missing evidence JAR: " + jar);
        int classes = 0;
        try (ZipFile archive = new ZipFile(jar.toFile())) {
            var entries = archive.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!entry.getName().startsWith("dev/overhead/") || !entry.getName().endsWith(".class") || entry.getName().contains("/qa/")) continue;
                try (var runtime = OverheadClient.class.getClassLoader().getResourceAsStream(entry.getName());
                     var release = archive.getInputStream(entry)) {
                    require(runtime != null && Arrays.equals(runtime.readAllBytes(), release.readAllBytes()), "Runtime production class differs from selected evidence JAR: " + entry.getName());
                }
                classes++;
            }
        }
        require(classes > 50, "Evidence JAR contained too few Overhead production classes");
        identity.put("evidenceJarSha256", sha256(Files.readAllBytes(jar))); identity.put("runtimeProductionClassesMatched", classes);
        identity.put("identityScope", "Every production class in selected release matched runtime classpath bytes; separate process required for each before/after release");
        return identity;
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static Route findRoute(net.minecraft.server.level.ServerLevel level) {
        int sea = level.getSeaLevel();
        int originX = Integer.getInteger("overhead.qa.oceanOriginX", 0);
        int originZ = Integer.getInteger("overhead.qa.oceanOriginZ", 0);
        for (int[] offset : new int[][]{{0, 0}, {4096, 0}, {-4096, 0}, {0, 4096}, {0, -4096}}) {
            var ocean = level.findClosestBiome3d(b -> b.is(BiomeTags.IS_DEEP_OCEAN)
                    && !b.is(Biomes.DEEP_FROZEN_OCEAN), new BlockPos(Math.addExact(originX, offset[0]), sea - 8,
                    Math.addExact(originZ, offset[1])), 6400, 64, 64);
            if (ocean == null) continue;
            int x = ocean.getFirst().getX(), z = ocean.getFirst().getZ();
            for (int heading = 0; heading < 8; heading++) {
                double angle = heading * Math.PI / 4;
                double dx = Math.cos(angle), dz = Math.sin(angle);
                int length = 0;
                List<Map<String, Object>> terrain = new ArrayList<>();
                for (int distance = 0; distance <= 512; distance += 32) {
                    int px = (int) Math.floor(x + dx * distance), pz = (int) Math.floor(z + dz * distance);
                    BlockPos p = new BlockPos(px, sea - 4, pz);
                    if (!level.getBiome(p).is(BiomeTags.IS_OCEAN)
                            || level.getBiome(p).is(Biomes.FROZEN_OCEAN) || level.getBiome(p).is(Biomes.DEEP_FROZEN_OCEAN)
                            || !level.getBlockState(new BlockPos(px, sea - 1, pz)).is(Blocks.WATER)
                            || !level.getBlockState(new BlockPos(px, sea - 8, pz)).is(Blocks.WATER)) break;
                    int floor = level.getHeight(Heightmap.Types.OCEAN_FLOOR, px, pz);
                    terrain.add(Map.of("x", px, "z", pz, "seafloorY", floor,
                            "biome", level.getBiome(p).unwrapKey().map(key -> key.identifier().toString()).orElse("unknown")));
                    length = distance;
                }
                if (length >= 384) return new Route(x + .5, z + .5, dx, dz, sea, length, List.copyOf(terrain));
            }
        }
        throw new AssertionError("Could not locate a connected >=384-block naturally generated non-frozen ocean route");
    }

    private record Route(double x, double z, double dx, double dz, int seaLevel, int length,
                         List<Map<String, Object>> terrainSamples) {
        Vec3d at(double distance, boolean underwater) {
            return new Vec3d(x + dx * distance, seaLevel + (underwater ? -6.8 : .7), z + dz * distance);
        }
        float yaw() { return (float) Math.toDegrees(Math.atan2(-dx, dz)); }
    }

    private static void teleport(TestSingleplayerContext world, Route route, double distance, boolean underwater) {
        Vec3d p = route.at(distance, underwater);
        world.getServer().runCommand("tp @p " + p.x() + " " + p.y() + " " + p.z() + " " + route.yaw() + " " + (underwater ? 1 : 24));
    }

    private static final class Driver {
        final SwarmBridge bridge;
        final Route route;
        final boolean underwater;
        final List<Map<String, Object>> samples = new ArrayList<>();
        final List<Long> simulationNanos = new ArrayList<>();
        volatile boolean moving, measuring, finished;
        boolean integrated, retainedOceanGeometry = true, collectProjected = true;
        volatile Throwable failure;
        double distance;
        int tick, recordingTick, peakReads, peakQuads, peakSharedReads, peakSharedQuads;
        NativeGameplayRecorder recorder;
        BenchmarkSceneReset.TickBoundary benchmarkBoundary;
        BenchmarkSceneReset.Session benchmarkSession;
        Runnable benchmarkStart, benchmarkStop;
        volatile boolean benchmarkStarted;
        Map<String, Object> benchmarkStartState, benchmarkEndState, benchmarkWindowStart, benchmarkWindowEnd;
        Map<String, Object> benchmarkCameraSummary, benchmarkCameraAbi;
        BenchmarkLoadedReadiness.Ticket readinessTicket;
        Map<String, Object> terrainReadiness;
        boolean detailProbe;
        String detailProbePhase;
        Map<String, Object> detailProbeTrace;
        BenchmarkLogicalFaces.Session logicalFaces;
        Driver(SwarmBridge bridge, Route route, boolean underwater) { this.bridge = bridge; this.route = route; this.underwater = underwater; }
        void enableLogicalPrefixObservation() {
            require(integrated && !collectProjected && !moving && !measuring && benchmarkBoundary == null && logicalFaces == null,
                    "Logical prefix observation must be prepared before the controlled benchmark");
            logicalFaces = BenchmarkLogicalFaces.prepare();
        }
        void armBenchmark(Runnable start, Runnable stop) {
            require(benchmarkBoundary == null && readinessTicket != null && !moving && !measuring && recorder == null && integrated && !collectProjected,
                    "Controlled benchmark arm is not a fresh timing/allocation driver");
            benchmarkBoundary = new BenchmarkSceneReset.TickBoundary(); benchmarkStart = start; benchmarkStop = stop;
        }
        void armDetailProbe(String phase) {
            require(OceanDetailProbe.requested(), "Detail probe was not explicitly selected");
            armBenchmark(() -> { }, () -> { });
            detailProbe = true; detailProbePhase = phase;
            benchmarkBoundary = new BenchmarkSceneReset.TickBoundary(OceanDetailProbe.ROUTE_TICKS);
        }
        void step(Minecraft client, AtomicReference<List<AmbientQuad>> renderData) {
            if (failure != null || client.level == null || client.player == null) return;
            try {
                if (benchmarkBoundary != null) {
                    var boundary = benchmarkBoundary.liveTick();
                    if (boundary == BenchmarkSceneReset.TickBoundary.Step.DONE) return;
                    if (boundary == BenchmarkSceneReset.TickBoundary.Step.RESET) {
                        terrainReadiness = readinessTicket.beforeReset(client);
                        if (logicalFaces != null) logicalFaces.beforeReset();
                        benchmarkSession = BenchmarkSceneReset.resetClient();
                        BenchmarkObservationCamera.begin(client); benchmarkCameraAbi = BenchmarkObservationCamera.abi();
                        if (detailProbe) OceanDetailProbe.begin(client, detailProbePhase);
                        return;
                    }
                    if (boundary == BenchmarkSceneReset.TickBoundary.Step.WARMUP) return;
                    if (boundary == BenchmarkSceneReset.TickBoundary.Step.START) {
                        if (logicalFaces != null) logicalFaces.afterWarmup();
                        benchmarkStartState = benchmarkSession.checkpoint(BenchmarkSceneReset.WARMUP_TICKS);
                        benchmarkWindowStart = NativeWindowDiagnostics.read(client);
                        benchmarkStart.run(); measuring = true; moving = true; benchmarkStarted = true;
                        return;
                    }
                }
                if (moving) {
                    distance = Math.min(route.length, distance + SPEED);
                    Vec3d p = route.at(distance, underwater);
                    client.player.setPos(p.x(), p.y(), p.z());
                    client.player.setYRot(route.yaw()); client.player.setXRot(underwater ? 1 : 24);
                    client.player.setDeltaMovement(Vec3.ZERO);
                }
                long start = System.nanoTime();
                if (!integrated) bridge.tick(client, true);
                long cost = integrated ? OverheadClient.lastSimulationNanos() : System.nanoTime() - start;
                List<AmbientQuad> quads = bridge.snapshot();
                renderData.set(integrated ? List.of() : quads);
                if (integrated) {
                    var environment = OverheadClient.currentEnvironment();
                    peakSharedReads = Math.max(peakSharedReads, environment.lastBlockReads());
                    peakSharedQuads = Math.max(peakSharedQuads, environment.snapshot().size());
                    require(environment.lastBlockReads() <= EnvironmentEffects.maxBlockReads(DEFAULTS.performance()), "Default production environment exceeded its shared read cap");
                    require(environment.snapshot().size() <= EnvironmentEffects.MAX_QUADS, "Default production environment exceeded its quad cap");
                    // The controlled profiler compares logical descriptors, retaining exact
                    // prefix semantics without asking compact production faces for objects.
                    // Footage and separate correctness/detail runs retain their legacy check.
                    retainedOceanGeometry &= logicalFaces == null
                            ? environment.snapshot().size() >= quads.size()
                                && environment.snapshot().subList(0, quads.size()).equals(quads)
                            : logicalFaces.prefixEquals(environment.snapshot(), quads);
                    require(retainedOceanGeometry, "Other environment geometry truncated aquatic geometry");
                }
                peakReads = Math.max(peakReads, bridge.reads()); peakQuads = Math.max(peakQuads, quads.size());
                require(bridge.reads() <= (bridge.name.equals("baseline") ? 80 : BioluminescentSwarm.MAX_BLOCK_READS), "Ocean read cap exceeded");
                require(quads.size() <= (bridge.name.equals("baseline") ? 960 : BioluminescentSwarm.MAX_QUADS), "Ocean quad cap exceeded");
                if (measuring) {
                    if (!detailProbe) simulationNanos.add(cost);
                    if (++tick % 4 == 0) {
                        boolean[] projected = collectProjected ? projectedQuads(client, quads) : new boolean[0];
                        int count = 0; for (boolean visible : projected) if (visible) count++;
                        var sample = new LinkedHashMap<String, Object>();
                        sample.put("tick", tick); sample.put("distance", distance);
                        if (benchmarkSession == null) sample.put("camera", OverheadClient.observe(client).camera());
                        else sample.putAll(BenchmarkObservationCamera.sample(client, tick));
                        sample.put("activeAnimals", bridge.activeAnimals()); sample.put("emittedQuads", quads.size());
                        sample.put("projectedQuads", count); sample.put("projectedAnimals", collectProjected ? bridge.projectedAnimals(projected) : 0);
                        sample.put("projectedEffects", collectProjected ? bridge.projectedEffects(projected) : Map.of());
                        sample.put("blockReads", bridge.reads()); sample.put("diagnostics", bridge.diagnostics());
                        if (benchmarkSession != null) {
                            sample.put("benchmarkSceneCounts", benchmarkSession.counts());
                            sample.put("benchmarkSatelliteCounts", benchmarkSession.satelliteCounts());
                        }
                        samples.add(sample);
                    }
                }
                if (recorder != null && moving && ++recordingTick % 2 == 0) {
                    recorder.capture(client, recordingTick, distance);
                    recorder.failureCheck();
                }
                if (moving && (detailProbe ? tick >= OceanDetailProbe.ROUTE_TICKS : distance >= route.length)) {
                    if (benchmarkBoundary != null) {
                        int routeTarget = detailProbe ? OceanDetailProbe.ROUTE_TICKS : BenchmarkSceneReset.ROUTE_TICKS;
                        require(tick == routeTarget, "Controlled route did not finish at its exact live tick boundary");
                        benchmarkEndState = benchmarkSession.checkpoint(BenchmarkSceneReset.WARMUP_TICKS + routeTarget);
                        if (logicalFaces != null) logicalFaces.finish();
                        benchmarkStop.run(); benchmarkCameraSummary = BenchmarkObservationCamera.finish();
                        if (detailProbe) detailProbeTrace = OceanDetailProbe.finish();
                        moving = false; measuring = false;
                        benchmarkBoundary.finish(); benchmarkWindowEnd = NativeWindowDiagnostics.read(client);
                    }
                    finished = true;
                }
            } catch (Throwable error) {
                if (benchmarkBoundary != null) {
                    moving = false; measuring = false;
                    if (benchmarkStarted && !finished) try { benchmarkStop.run(); } catch (Throwable cleanup) { error.addSuppressed(cleanup); }
                    BenchmarkObservationCamera.clear();
                    OceanDetailProbe.clear();
                }
                failure = error;
            }
        }
        void failureCheck() { if (failure != null) throw new RuntimeException("Living ocean live-tick driver failed", failure); }
        Map<String, Object> report(String name) {
            require(!samples.isEmpty(), "No real-time route samples were collected");
            var result = new LinkedHashMap<String, Object>();
            int[] quads = samples.stream().mapToInt(s -> ((Number) s.get("projectedQuads")).intValue()).sorted().toArray();
            int[] animals = samples.stream().mapToInt(s -> ((Number) s.get("projectedAnimals")).intValue()).sorted().toArray();
            int emptyRun = 0, longestEmpty = 0;
            for (Map<String, Object> sample : samples) {
                emptyRun = ((Number) sample.get("projectedQuads")).intValue() == 0 ? emptyRun + 1 : 0;
                longestEmpty = Math.max(longestEmpty, emptyRun);
            }
            result.put("name", name); result.put("implementation", bridge.name); result.put("view", underwater ? "underwater" : "surface");
            result.put("clientTicks", tick); result.put("routeDistanceBlocks", distance); result.put("sampleIntervalTicks", 4);
            result.put("effectCoverageFraction", Arrays.stream(quads).filter(v -> v > 0).count() / (double) quads.length);
            result.put("animalCoverageFraction", Arrays.stream(animals).filter(v -> v > 0).count() / (double) animals.length);
            result.put("longestEmptyGapSeconds", longestEmpty * .2);
            result.put("projectedQuadDistribution", distribution(quads)); result.put("projectedAnimalDistribution", distribution(animals));
            if (!detailProbe) result.put("simulationCpu", timing(simulationNanos));
            result.put("peakBlockReads", peakReads); result.put("peakQuads", peakQuads);
            result.put("samples", samples);
            if (logicalFaces != null) result.put("logicalPrefixObservation", logicalFaces.report());
            if (detailProbe) result.put("passiveDetailTrace", detailProbeTrace);
            if (benchmarkBoundary != null) result.put("benchmarkControls", Map.of("identity", benchmarkBoundary.identity(),
                    "reset", benchmarkSession.reset, "start", benchmarkStartState, "end", benchmarkEndState,
                    "camera", benchmarkCameraSummary, "cameraAbi", benchmarkCameraAbi,
                    "terrainReadiness", terrainReadiness,
                    "scope", "Overhead simulation RNG/clocks reset in place. Observation uses the actual local player's eye latched at production tick HEAD; all world attributes still execute production observation code. The driver moves the player at END after production simulation, so simulation camera is one route step behind the separately recorded post-step eye. Raw interpolated render camera is diagnostic only. Natural live ticks and loaded-world validation retained; no world seed access, forced actors or footage changes. Minecraft/chunk/native-particle nondeterminism is not claimed controlled."));
            result.put("projectedSampling", collectProjected);
            if (!collectProjected) {
                result.remove("effectCoverageFraction"); result.remove("animalCoverageFraction");
                result.remove("longestEmptyGapSeconds"); result.remove("projectedQuadDistribution");
                result.remove("projectedAnimalDistribution");
            }
            return result;
        }
    }

    /** Rejects points behind the camera; projectPointToScreen alone also projects those points. */
    private static boolean[] projectedQuads(Minecraft client, List<AmbientQuad> quads) {
        boolean[] result = new boolean[quads.size()];
        Vec3 eye = client.player.getEyePosition(), forward = client.player.getViewVector(1);
        for (int i = 0; i < quads.size(); i++) {
            AmbientQuad q = quads.get(i);
            if (Math.max(Math.max(q.argb() >>> 24, q.colorB() >>> 24),
                    Math.max(q.colorC() >>> 24, q.colorD() >>> 24)) < 8) continue;
            double minX = Double.POSITIVE_INFINITY, minY = minX, maxX = Double.NEGATIVE_INFINITY, maxY = maxX;
            for (Vec3d p : List.of(q.a(), q.b(), q.c(), q.d())) {
                Vec3 point = new Vec3(p.x(), p.y(), p.z());
                if (point.subtract(eye).dot(forward) <= .05) continue;
                Vec3 projected = client.gameRenderer.projectPointToScreen(point);
                if (!Double.isFinite(projected.x) || !Double.isFinite(projected.y)) continue;
                minX = Math.min(minX, projected.x); minY = Math.min(minY, projected.y);
                maxX = Math.max(maxX, projected.x); maxY = Math.max(maxY, projected.y);
            }
            result[i] = minX <= 1 && maxX >= -1 && minY <= 1 && maxY >= -1;
        }
        return result;
    }

    private static void capture(ClientGameTestContext context, AtomicReference<List<AmbientQuad>> visible,
                                List<AmbientQuad> snapshot, Path output, List<Map<String, Object>> captures,
                                String name, Vec3d position, Object diagnostics) throws Exception {
        context.runOnClient(client -> client.gui.toastManager().clear());
        visible.set(List.of()); context.waitTicks(4);
        Path before = screenshot(context, output, name + "-off-before");
        visible.set(snapshot); context.waitTicks(4);
        Path on = screenshot(context, output, name);
        visible.set(List.of()); context.waitTicks(4);
        Path after = screenshot(context, output, name + "-off-after");
        long changed = stableCyanPixels(before, on, after);
        var capture = new LinkedHashMap<String, Object>();
        capture.put("name", name); capture.put("terrainSelectedPosition", position);
        capture.put("screenshot", on.toString()); capture.put("effectsOffBefore", before.toString()); capture.put("effectsOffAfter", after.toString());
        capture.put("emittedQuads", snapshot.size()); capture.put("stableChangedCyanPixels", changed); capture.put("diagnostics", diagnostics);
        capture.put("nativePixelContribution", changed >= 8);
        captures.add(capture);
        visible.set(snapshot);
    }

    private static Path screenshot(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withDestinationDir(output)
                .withSize(1920, 1080).withDeltaTicks(0));
    }

    private static long stableCyanPixels(Path before, Path on, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before)); NativeImage b = NativeImage.read(Files.newInputStream(on));
             NativeImage c = NativeImage.read(Files.newInputStream(after))) {
            long changed = 0;
            for (int y = 0; y < b.getHeight(); y++) for (int x = 0; x < b.getWidth(); x++) {
                int offA = a.getPixel(x, y), shown = b.getPixel(x, y), offB = c.getPixel(x, y);
                int red = (shown >>> 16) & 255, green = (shown >>> 8) & 255, blue = shown & 255;
                if (green + blue > red * 2 + 24 && difference(shown, offA) > 24 && difference(shown, offB) > 24
                        && difference(offA, offB) <= 24) changed++;
            }
            return changed;
        }
    }

    private static int difference(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) + Math.abs(((a >>> 8) & 255) - ((b >>> 8) & 255))
                + Math.abs(((a >>> 16) & 255) - ((b >>> 16) & 255));
    }

    private static boolean performanceWindowValid(Map<?, ?> state) {
        return Boolean.TRUE.equals(state.get("presentationEligible"));
    }

    private static Map<String, Object> distribution(int[] sorted) {
        return Map.of("minimum", sorted[0], "p10", sorted[(int) (sorted.length * .1)], "median", sorted[sorted.length / 2], "maximum", sorted[sorted.length - 1]);
    }

    private static Map<String, Object> timing(List<Long> values) {
        long[] sorted = values.stream().mapToLong(Long::longValue).sorted().toArray();
        return Map.of("samples", sorted.length, "meanMs", Arrays.stream(sorted).average().orElse(0) / 1e6,
                "p50Ms", sorted[sorted.length / 2] / 1e6, "p95Ms", sorted[(int) (sorted.length * .95)] / 1e6);
    }

    /** Only the old swarm and its own nested types come from the preserved baseline JAR. */
    private static final class SwarmBridge implements AutoCloseable {
        final String name;
        final Object swarm;
        final Method tick, snapshot, clear, animals, reads;
        final URLClassLoader loader;
        SwarmBridge(String name, Object swarm, URLClassLoader loader) throws Exception {
            this.name = name; this.swarm = swarm; this.loader = loader;
            Class<?> type = swarm.getClass();
            tick = type.getMethod("tick", Minecraft.class, Observation.class, SceneSettings.class, boolean.class, Vec3d.class);
            snapshot = type.getMethod("snapshot"); clear = type.getMethod("clear");
            animals = type.getMethod("activeAnimals"); reads = type.getMethod("lastBlockReads");
        }
        static SwarmBridge current() throws Exception { return new SwarmBridge("current", new BioluminescentSwarm(), null); }
        static SwarmBridge baseline(Path jar) throws Exception {
            String selected = BioluminescentSwarm.class.getName();
            URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, BioluminescentSwarm.class.getClassLoader()) {
                @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    if (!name.equals(selected) && !name.startsWith(selected + "$")) return super.loadClass(name, resolve);
                    synchronized (getClassLoadingLock(name)) {
                        Class<?> result = findLoadedClass(name);
                        if (result == null) result = findClass(name);
                        if (resolve) resolveClass(result);
                        return result;
                    }
                }
            };
            return new SwarmBridge("baseline", loader.loadClass(selected).getConstructor().newInstance(), loader);
        }
        void tick(Minecraft client, boolean enabled) throws Exception { tick.invoke(swarm, client, OverheadClient.observe(client), DEFAULTS, enabled, WIND); }
        @SuppressWarnings("unchecked") List<AmbientQuad> snapshot() { return (List<AmbientQuad>) invoke(snapshot); }
        void clear() { invoke(clear); }
        int activeAnimals() { return (Integer) invoke(animals); }
        int reads() { return (Integer) invoke(reads); }
        Object invoke(Method method) { try { return method.invoke(swarm); } catch (Exception e) { throw new RuntimeException(e); } }
        Object diagnostics() {
            if (name.equals("baseline")) return Map.of("activeAnimals", activeAnimals(), "readBudget", 80, "quadBudget", 960);
            try { return swarm.getClass().getMethod("coverageStats").invoke(swarm); }
            catch (Exception e) { throw new RuntimeException("Current ocean diagnostics missing", e); }
        }
        int projectedAnimals(boolean[] projected) {
            if (name.equals("baseline")) {
                // Preserved 2026-10-23 baseline emits exactly ten consecutive quads per animal.
                int count = 0;
                for (int first = 0; first + 10 <= projected.length; first += 10) if (any(projected, first, 10)) count++;
                return count;
            }
            return projectedGroups("visibleAnimals", projected, null);
        }
        Map<String, Integer> projectedEffects(boolean[] projected) {
            if (name.equals("baseline")) return Map.of("plankton", 0, "current", 0, "surface", 0);
            Map<String, Integer> counts = new LinkedHashMap<>();
            projectedGroups("visibleEffects", projected, counts);
            return counts;
        }
        int projectedGroups(String method, boolean[] projected, Map<String, Integer> kinds) {
            try {
                int count = 0;
                for (Object group : (List<?>) swarm.getClass().getMethod(method).invoke(swarm)) {
                    Class<?> type = group.getClass();
                    int first = (Integer) type.getMethod("firstQuad").invoke(group), length = (Integer) type.getMethod("quadCount").invoke(group);
                    if (!any(projected, first, length)) continue;
                    count++;
                    if (kinds != null) kinds.merge((String) type.getMethod("kind").invoke(group), 1, Integer::sum);
                }
                return count;
            } catch (Exception e) { throw new RuntimeException("Cannot inspect emitted ocean groups", e); }
        }
        static boolean any(boolean[] projected, int first, int length) {
            for (int i = Math.max(0, first); i < Math.min(projected.length, first + length); i++) if (projected[i]) return true;
            return false;
        }
        @Override public void close() throws Exception { if (loader != null) loader.close(); }
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
