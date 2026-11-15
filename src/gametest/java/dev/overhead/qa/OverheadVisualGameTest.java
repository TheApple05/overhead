package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.config.OverheadSettingsScreen;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.*;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Real native renderer / local world smoke test. Deliberately excluded from the published mod. */
public final class OverheadVisualGameTest implements FabricClientGameTest {
    private final Path output = Path.of(System.getProperty("overhead.qa.output", "visual-qa")).toAbsolutePath();
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final List<Map<String, Object>> captures = new ArrayList<>();
    private final AtomicReference<SceneSnapshot> visible = new AtomicReference<>(SceneSnapshot.empty(0));
    private OverheadRenderer renderer;
    private final SceneSettings settings = SceneSettings.defaults();

    @Override public void runTest(ClientGameTestContext context) {
        if (Boolean.getBoolean("overhead.qa.satellites")) {
            try { SatelliteVisualFixture.run(context, output); }
            catch (Exception error) { throw new IllegalStateException("Natural satellite capture failed", error); }
            return;
        }
        if (BodyLightDiagnosticEvidence.requested()) {
            try { BodyLightDiagnosticFixture.run(context, output); }
            catch (Exception error) { throw new IllegalStateException("Constructed body-light diagnostic failed", error); }
            return;
        }
        if (ShaderMaterialDiagnosticEvidence.requested()) {
            try { ShaderMaterialDiagnosticFixture.run(context, output); }
            catch (Exception error) { throw new IllegalStateException("Constructed shader material diagnostic failed", error); }
            return;
        }
        report.put("startedUtc", Instant.now().toString());
        report.put("profile", System.getProperty("overhead.qa.profile", "vanilla"));
        report.put("requestedBackend", System.getProperty("overhead.qa.backend", "OPENGL"));
        report.put("captures", captures);
        report.put("worldClosedNormally", false);
        CloudStatus originalShaderClouds = ShaderCompatibilityEvidence.requested()
                ? context.computeOnClient(client -> client.options.cloudStatus().get()) : null;
        try {
            ShaderCompatibilityEvidence.validateRequestedMode();
            Files.createDirectories(output);
            context.runOnClient(client -> {
                report.put("actualBackend", RenderSystem.getDevice().getDeviceInfo().backendName());
                report.put("renderLibrary", RenderSystem.getBackendDescription());
                report.put("device", RenderSystem.getDevice().getDeviceInfo().toString());
                report.put("sodiumVersion", FabricLoader.getInstance().getModContainer("sodium")
                        .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
                Map<String, String> companions = new LinkedHashMap<>();
                for (String id : List.of("fabricloader", "fabric-api", "sodium", "sodium-extra", "iris", "voxy", "distanthorizons")) {
                    companions.put(id, FabricLoader.getInstance().getModContainer(id)
                            .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
                }
                report.put("companionVersions", companions);
                client.options.pauseOnLostFocus = false;
                client.options.renderDistance().set(12);
                client.options.simulationDistance().set(5);
                client.options.cloudStatus().set(ShaderCompatibilityEvidence.requested() ? CloudStatus.FANCY : CloudStatus.OFF);
                client.options.improvedTransparency().set(false);
                client.options.framerateLimit().set(120);
                client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
                // Only the isolated QA config is touched. The production renderer remains registered,
                // while its random scheduling is disabled to keep image comparisons deterministic.
                OverheadClient.config().save(new SceneSettings(false, false, false, false, 0, 0, 0, 0, 0,
                        SceneSettings.Performance.BALANCED), new ExpandedSettings(false, false, false, false,
                        false, false, false, false, false, false, false, false, false, false, false, false, .35));
                renderer = new OverheadRenderer(visible::get);
                renderer.register();
                ShaderCompatibilityEvidence.prepare(report);
            });
            report.put("voxyInitialization", VoxyInitializationProbe.beforeWorld(context));
            try (TestSingleplayerContext world = context.worldBuilder().adjustSettings(creation -> {
                creation.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                creation.setSeed("683015");
                creation.getNormalPresetList().stream().filter(p -> p.preset().is(Boolean.getBoolean("overhead.qa.livingOcean") ? WorldPresets.NORMAL : WorldPresets.FLAT))
                        .findFirst().ifPresent(creation::setWorldType);
            }).create()) {
                world.getConnection().waitForChunksRender(false);
                inspectIris(context);
                report.put("renderPath", OverheadRenderer.activeRenderPath());
                if (!Boolean.getBoolean("overhead.qa.interactionsOnly") && !Boolean.getBoolean("overhead.qa.livingOcean")) {
                world.getServer().runCommand("fill -32 79 -32 32 79 32 minecraft:grass_block");
                world.getServer().runCommand("tp @p 0 80 0");
                world.getServer().runCommand("time set 6000");
                world.getServer().runCommand("weather clear");
                context.waitTicks(40);
                world.getConnection().waitForChunksRender(false);
                world.getServer().runCommand("tick freeze");
                context.getInput().pressKey(InputConstants.KEY_F1);
                context.waitTicks(5);
                capturePreview(context, "flock-classic-1080", PreviewType.FLOCK, 120, false, false, 1920, 1080);
                checkRoofOcclusion(context, world);
                capturePreview(context, "contrail-classic-1080", PreviewType.CONTRAIL, 380, false, true, 1920, 1080);
                capturePreview(context, "contrail-oit-clouds-1080", PreviewType.CONTRAIL, 380, true, true, 1920, 1080);
                world.getServer().runCommand("fill -8 150 -8 8 150 8 minecraft:glass");
                world.getServer().runCommand("tp @p 0 151 0");
                world.getServer().runCommand("tick step 2");
                context.waitTicks(8);
                capturePreview(context, "contrail-above-clouds-1080", PreviewType.CONTRAIL, 380, true, true, 1920, 1080);
                world.getServer().runCommand("tp @p 0 80 0");
                world.getServer().runCommand("fill -8 150 -8 8 150 8 minecraft:air");
                world.getServer().runCommand("tick step 2");
                context.waitTicks(8);
                capturePreview(context, "rainbow-oit-1440", PreviewType.RAINBOW, 240, true, true, 2560, 1440);
                world.getServer().runCommand("time set 18000");
                world.getServer().runCommand("tick step 2");
                context.waitTicks(8);
                capturePreview(context, "aurora-oit-1440", PreviewType.AURORA, 300, true, false, 2560, 1440);
                capturePreview(context, "meteor-shower-1080", PreviewType.METEOR_SHOWER, 5, false, false, 1920, 1080);

                var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
                context.waitFor(client -> reload.isDone(), 1_200);
                reload.join();
                inspectIris(context);
                context.waitFor(client -> client.gui.overlay() == null, 200);
                context.waitTicks(5);
                take(context, "after-resource-reload", 1920, 1080);
                report.put("resourceReload", "completed");

                visible.set(SceneSnapshot.empty(0));
                context.setScreen(() -> new OverheadSettingsScreen(null, OverheadClient.config()));
                context.waitForScreen(OverheadSettingsScreen.class);
                context.clickScreenButton("Reset");
                take(context, "settings-sky", 1920, 1080);
                context.clickScreenButton("Environment");
                take(context, "settings-environment", 1920, 1080);
                context.clickScreenButton("Water & ground");
                take(context, "settings-water", 1920, 1080);
                context.clickScreenButton("Reset");
                context.clickScreenButton("Cancel");
                context.runOnClient(client -> {
                    if (OverheadClient.config().get().activity() != 0) throw new AssertionError("Cancel published draft settings");
                });
                report.put("settingsCancel", "discarded draft");
                context.setScreen(() -> new OverheadSettingsScreen(null, OverheadClient.config()));
                context.clickScreenButton("Reset");
                context.clickScreenButton("Apply");
                context.runOnClient(client -> {
                    if (OverheadClient.config().get().activity() != 1) throw new AssertionError("Apply did not publish defaults");
                    OverheadClient.config().save(new SceneSettings(false, false, false, false, 0, 0, 0, 0, 0,
                            SceneSettings.Performance.BALANCED), new ExpandedSettings(false, false, false, false,
                            false, false, false, false, false, false, false, false, false, false, false, false, .35));
                });
                report.put("settingsApplyReset", "published defaults");
                world.getServer().runCommand("time set 6000");
                world.getServer().runCommand("tick step 2");
                context.waitTicks(8);
                capturePreview(context, "post-reload-flock", PreviewType.FLOCK, 120, true, false, 1920, 1080);
                visible.set(SceneSnapshot.empty(0));
                NativePerformanceFixture.run(context, world, output, visible, renderer);
                EnvironmentVisualFixture.run(context, world, output);
                liveSoak(context, world);
                WaterDepthVisualFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.extended")) extendedViews(context, world);
                }
                if (Boolean.getBoolean("overhead.qa.events")) EventMutationFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.waves")) LargeWaterWaveFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.swarm") && !Boolean.getBoolean("overhead.qa.livingOcean"))
                    BioluminescentVisualFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.clouds")) CloudVisualFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.lod")) LodOcclusionFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.lighting")) KappaBlockLightingFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.vivid")) VividSceneFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.particular")) ParticularVisualFixture.run(context, world, output);
                if (Boolean.getBoolean("overhead.qa.arrows")) ArrowVisualFixture.run(context, world, output.resolve("arrows"));
                if (Boolean.getBoolean("overhead.qa.livingOcean")) {
                    // Early milestone profiles measure only the actual production renderer.
                    // Even an empty fixture renderer allocates/extracts geometry and would
                    // contaminate frame-allocation attribution.
                    if (Boolean.getBoolean("overhead.qa.earlyOcean")) context.runOnClient(client -> renderer.close());
                    LivingOceanVisualFixture.run(context, world, output);
                }
                if (Boolean.getBoolean("overhead.qa.livingOcean") && Boolean.getBoolean("overhead.qa.swarm")) {
                    // Constructed water safety diagnostics run only after every natural route
                    // and native gameplay video. Their pool is not ocean coverage evidence.
                    if (PhotonPresentationEvidence.requested()) {
                        ExpandedSettings off = ExpandedSettings.defaults();
                        for (ExpandedSettings.Effect effect : ExpandedSettings.Effect.values()) off = off.with(effect, false);
                        PhotonPoolConfigSave.run(context, new SceneSettings(false, false, false, false, 0, 0, 0, 0, 0,
                                SceneSettings.Performance.BALANCED), off, report);
                        context.runOnClient(client -> { if (OverheadClient.currentEnvironment() != null) OverheadClient.currentEnvironment().clear(); });
                    } else context.runOnClient(client -> {
                        ExpandedSettings off = ExpandedSettings.defaults();
                        for (ExpandedSettings.Effect effect : ExpandedSettings.Effect.values()) off = off.with(effect, false);
                        OverheadClient.config().save(new SceneSettings(false, false, false, false, 0, 0, 0, 0, 0,
                                SceneSettings.Performance.BALANCED), off);
                        if (OverheadClient.currentEnvironment() != null) OverheadClient.currentEnvironment().clear();
                    });
                    context.waitTicks(3);
                    context.runOnClient(client -> ShaderCompatibilityEvidence.checkpoint("constructed-pool-start", client));
                    report.put("waterSafety", "constructed disposable-water diagnostics after all natural measurements and videos; separate water-safety output");
                    BioluminescentVisualFixture.run(context, world, output.resolve("water-safety"));
                    context.runOnClient(client -> ShaderCompatibilityEvidence.checkpoint("constructed-pool-end", client));
                }
                report.put("lodState", OverheadRenderer.lodStatus());
                if (ShaderCompatibilityEvidence.requested()) world.getServer().runCommand("tick unfreeze");
            }
            report.put("worldClosedNormally", true);
            context.runOnClient(client -> ShaderCompatibilityEvidence.worldClosedNormally());
            report.put("status", System.getProperty("overhead.qa.shaderPack", "").isEmpty()
                    ? "passed" : "shader_captures_completed_requires_visual_review");
        } catch (Throwable failure) {
            report.put("status", "failed");
            report.put("failure", failure.toString());
            throw new RuntimeException("Overhead visual QA failed; see " + output, failure);
        } finally {
            context.runOnClient(client -> {
                if (renderer != null) renderer.close();
                if (originalShaderClouds != null) client.options.cloudStatus().set(originalShaderClouds);
                ShaderCompatibilityEvidence.clear();
            });
            report.put("finishedUtc", Instant.now().toString());
            try { Files.writeString(output.resolve("report.json"), Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)
                    ? NaturalAnimalReceipt.compactFinalReport(report) : new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
            catch (Exception ex) { throw new RuntimeException(ex); }
        }
    }

    private void inspectIris(ClientGameTestContext context) {
        if (!FabricLoader.getInstance().isModLoaded("iris")) return;
        if (ShaderCompatibilityEvidence.requested()) {
            context.runOnClient(client -> {
                report.put("irisState", ShaderCompatibilityEvidence.irisState());
                report.put("shaderTime", ShaderCompatibilityEvidence.CLOCK_POLICY);
            });
            return;
        }
        context.runOnClient(client -> {
            try {
                Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
                Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                Object api = apiClass.getMethod("getInstance").invoke(null);
                boolean inUse = (boolean) apiClass.getMethod("isShaderPackInUse").invoke(api);
                String name = String.valueOf(iris.getMethod("getCurrentPackName").invoke(null));
                Object errors = iris.getMethod("getStoredError").invoke(null);
                report.put("irisState", Map.of("shaderPackInUse", inUse, "packName", name,
                        "storedError", errors.toString(), "fallback", iris.getMethod("isFallback").invoke(null)));
                report.put("shaderTime", System.getProperty("overhead.qa.shaderPack", "").isEmpty()
                        || Boolean.getBoolean("overhead.qa.lighting")
                        ? "normal" : "QA-only fixed animation time of 20 seconds; frame counter/TAA run normally; no animation or performance claim");
                String requested = System.getProperty("overhead.qa.shaderPack", "");
                if (!requested.isEmpty() && (!inUse || !requested.equals(name))) {
                    throw new AssertionError("Requested shader pack is not active: " + requested + "; actual=" + name + "; " + errors);
                }
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException("Cannot inspect installed Iris state", e);
            }
        });
    }

    private void capturePreview(ClientGameTestContext context, String name, PreviewType type, int ticks,
                                boolean oit, boolean clouds, int width, int height) throws Exception {
        System.out.println("Overhead QA capture: " + name);
        SceneManager scene = new SceneManager(71391);
        Observation observation = context.computeOnClient(client -> {
            // Iris shader packs support classic transparency; forcing native OIT back on after
            // Iris disables it creates an invalid configuration that its normal UI prevents.
            client.options.improvedTransparency().set(oit && System.getProperty("overhead.qa.shaderPack", "").isEmpty());
            client.options.cloudStatus().set(clouds ? CloudStatus.FANCY : CloudStatus.OFF);
            Observation actual = OverheadClient.observe(client);
            if (actual == null) throw new AssertionError("No loaded world observation");
            return new Observation(actual.camera(), type == PreviewType.AURORA ? BiomeKind.COLD : BiomeKind.PLAINS,
                    type == PreviewType.AURORA || type == PreviewType.METEOR_SHOWER ? .75 : actual.dayFraction(),
                    0, 0, true, true, actual.terrainHeight(), actual.renderDistance());
        });
        scene.setAtmosphere(true, true, true);
        scene.preview(type, observation, settings);
        for (int i = 0; i < ticks; i++) scene.tick(observation, settings);
        SceneSnapshot snapshot = scene.snapshot();
        boolean birdPreview = type == PreviewType.FLOCK || type == PreviewType.GULLS || type == PreviewType.RAPTOR || type == PreviewType.MIGRATION;
        Vec3d target = birdPreview && !snapshot.birds().isEmpty() ? snapshot.birds().getFirst().position()
                : !snapshot.trails().isEmpty() ? snapshot.trails().getFirst().segments()
                    .get(snapshot.trails().getFirst().segments().size() / 2).position()
                : !snapshot.rainbows().isEmpty() ? snapshot.rainbows().getFirst().center().add(0, snapshot.rainbows().getFirst().radius() * .65, 0)
                : !snapshot.auroras().isEmpty() ? snapshot.auroras().getFirst().center().add(0, 20, 0)
                : !snapshot.meteors().isEmpty() ? snapshot.meteors().getFirst().position() : null;
        if (target == null) throw new AssertionError("Preview produced no visible candidate: " + type);
        visible.set(SceneSnapshot.empty(0));
        context.runOnClient(client -> {
            var eye = client.player.getEyePosition();
            double dx = target.x() - eye.x, dy = target.y() - eye.y, dz = target.z() - eye.z;
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        });
        context.waitTicks(4);
        Path baseline = screenshot(context, name + "-baseline", width, height);
        SceneSnapshot selected = new SceneSnapshot(snapshot.timeSeconds(),
                birdPreview ? snapshot.birds() : List.of(),
                type == PreviewType.CONTRAIL ? snapshot.trails() : List.of(),
                type == PreviewType.CONTRAIL ? snapshot.aircraft() : List.of(),
                type == PreviewType.METEOR_SHOWER ? snapshot.meteors() : List.of(), List.of(),
                type == PreviewType.RAINBOW ? snapshot.rainbows() : List.of(),
                type == PreviewType.AURORA ? snapshot.auroras() : List.of());
        visible.set(selected);
        context.waitTicks(4);
        Path result = screenshot(context, name, width, height);
        long changedPixels = changedPixels(baseline, result);
        Map<String, Object> capture = new LinkedHashMap<>();
        capture.put("name", name); capture.put("path", result.toString());
        capture.put("width", width); capture.put("height", height); capture.put("improvedTransparency", oit);
        capture.put("actualImprovedTransparency", context.computeOnClient(client -> client.options.improvedTransparency().get()));
        capture.put("clouds", clouds); capture.put("changedPixels", changedPixels);
        capture.put("observedDayFraction", observation.dayFraction());
        capture.put("birdCount", snapshot.birds().size()); capture.put("trailCount", snapshot.trails().size());
        captures.add(capture);
        // This is a smoke assertion; screenshots still need human/model review for visual correctness.
        if (changedPixels < 8 && System.getProperty("overhead.qa.shaderPack", "").isEmpty()) {
            throw new AssertionError("Preview did not change at least 8 framebuffer pixels: " + name);
        }
        capture.put("visibilityPixelAssertion", System.getProperty("overhead.qa.shaderPack", "").isEmpty()
                ? "passed" : "not asserted: temporal shader output needs visual review, including absent faint effects");
    }

    private void take(ClientGameTestContext context, String name, int width, int height) {
        captures.add(Map.of("name", name, "path", screenshot(context, name, width, height).toString(),
                "width", width, "height", height));
    }

    private void extendedViews(ClientGameTestContext context, TestSingleplayerContext world) throws Exception {
        world.getServer().runCommand("tp @p 0 80 0");
        world.getServer().runCommand("time set 6000");
        world.getServer().runCommand("tick step 2");
        context.waitTicks(8);
        capturePreview(context, "gulls-1080", PreviewType.GULLS, 120, true, false, 1920, 1080);
        capturePreview(context, "raptor-1080", PreviewType.RAPTOR, 120, true, false, 1920, 1080);
        capturePreview(context, "migration-1080", PreviewType.MIGRATION, 120, true, false, 1920, 1080);
        world.getServer().runCommand("time set 12000");
        world.getServer().runCommand("tick step 25");
        context.waitTicks(30);
        double sunsetTime = context.computeOnClient(client -> OverheadClient.observe(client).dayFraction());
        if (Math.abs(sunsetTime - .5) > .01) throw new AssertionError("Sunset clock did not synchronize: " + sunsetTime);
        capturePreview(context, "sunset-contrail-1080", PreviewType.CONTRAIL, 380, true, true, 1920, 1080);
        world.getServer().runCommand("time set 6000");
        world.getServer().runCommand("tick step 2");
        context.runOnClient(client -> { client.options.renderDistance().set(6); client.levelExtractor.allChanged(); });
        context.waitTicks(30);
        world.getConnection().waitForChunksRender(false);
        capturePreview(context, "low-distance-flock-1080", PreviewType.FLOCK, 80, true, false, 1920, 1080);
        visible.set(SceneSnapshot.empty(0));
        world.getServer().runCommand("tp @p 29990000 80 29990000");
        world.getServer().runCommand("tick step 4");
        context.waitTicks(60);
        world.getConnection().waitForChunksRender(false);
        world.getServer().runCommand("fill 29989992 79 29989992 29990008 79 29990008 minecraft:stone");
        world.getServer().runCommand("tp @p 29990000 80 29990000");
        world.getServer().runCommand("tick step 2");
        context.waitTicks(30);
        world.getConnection().waitForChunksRender(false);
        capturePreview(context, "distant-coordinate-flock-1080", PreviewType.FLOCK, 80, true, false, 1920, 1080);
        report.put("extendedViews", "Four bird types, sunset, six-chunk view distance, and x/z 29,990,000 captured");
        TerrainVisualFixture.run(context, world, output, visible);
    }

    private void liveSoak(ClientGameTestContext context, TestSingleplayerContext world) throws Exception {
        int ticks = Math.clamp(Integer.getInteger("overhead.qa.soakTicks", 400), 0, 72_000);
        if (ticks == 0) return;
        System.out.println("Overhead QA live high-activity soak: " + ticks + " ticks");
        world.getServer().runCommand("time set 6000");
        world.getServer().runCommand("weather clear");
        world.getServer().runCommand("tick step 140");
        context.waitTicks(145);
        SceneManager scene = new SceneManager(71938);
        scene.setAtmosphere(true, true, true);
        SceneSettings maximum = new SceneSettings(true, true, true, true, 2, 2, 2, 2, 0, SceneSettings.Performance.HIGH);
        EnvironmentEffects effects = new EnvironmentEffects();
        ExpandedSettings expanded = ExpandedSettings.defaults();
        int[] peaks = new int[4];
        long started = System.nanoTime();
        context.runOnClient(client -> renderer.setEnvironmentSupplier(effects::snapshot));
        try {
            for (int tick = 0; tick < ticks; tick++) {
                final int step = tick;
                context.runOnClient(client -> {
                    Observation observed = OverheadClient.observe(client);
                    if (step % 80 == 0) {
                        scene.preview(PreviewType.FLOCK, observed, maximum);
                        scene.preview(PreviewType.FLOCK, observed, maximum);
                        scene.preview(PreviewType.FLOCK, observed, maximum);
                        scene.preview(PreviewType.CONTRAIL, observed, maximum);
                        scene.preview(PreviewType.RAINBOW, observed, maximum);
                        effects.preview("butterflies", client, observed, maximum, expanded);
                        effects.preview("waves", client, observed, maximum, expanded);
                    }
                    scene.tick(observed, maximum);
                    effects.tick(client, observed, maximum, expanded, new Vec3d(.7, 0, .25));
                    SceneSnapshot snapshot = scene.snapshot();
                    visible.set(snapshot);
                    peaks[0] = Math.max(peaks[0], snapshot.birds().size());
                    peaks[1] = Math.max(peaks[1], snapshot.trails().size());
                    for (var trail : snapshot.trails()) peaks[2] = Math.max(peaks[2], trail.segments().size());
                    peaks[3] = Math.max(peaks[3], effects.snapshot().size());
                    if (peaks[0] > 48 || peaks[1] > 2 || peaks[2] > 192 || peaks[3] > 2048) {
                        throw new AssertionError("Live simulation exceeded allocation caps");
                    }
                });
                context.waitTick();
            }
            take(context, "live-high-activity-soak", 1920, 1080);
            report.put("liveSoak", Map.of("ticks", ticks, "wallSeconds", (System.nanoTime() - started) / 1e9,
                    "activity", 2, "performance", "HIGH", "peakBirds", peaks[0], "peakTrails", peaks[1],
                    "peakSegmentsPerTrail", peaks[2], "peakEnvironmentQuads", peaks[3]));
        } finally {
            visible.set(SceneSnapshot.empty(0));
            context.runOnClient(client -> { renderer.setEnvironmentSupplier(List::of); effects.clear(); });
        }
    }

    private void checkRoofOcclusion(ClientGameTestContext context, TestSingleplayerContext world) throws Exception {
        SceneSnapshot flock = visible.get();
        world.getServer().runCommand("fill -64 86 -64 64 86 64 minecraft:stone");
        world.getServer().runCommand("tick step 2");
        context.waitTicks(30);
        world.getConnection().waitForChunksRender(false);
        visible.set(SceneSnapshot.empty(0));
        context.waitTicks(4);
        Path baseline = screenshot(context, "roof-occlusion-baseline", 1920, 1080);
        visible.set(flock);
        context.waitTicks(4);
        Path result = screenshot(context, "roof-occlusion", 1920, 1080);
        long changed = changedPixels(baseline, result);
        report.put("roofOcclusionChangedPixels", changed);
        if (System.getProperty("overhead.qa.shaderPack", "").isEmpty()) {
            if (changed > 8) throw new AssertionError("Flock is visible through opaque roof: " + changed + " pixels");
            report.put("roofPixelAssertion", "passed");
        } else {
            report.put("roofPixelAssertion", "not asserted for shader packs: temporal history/noise change framebuffer pixels; inspect captures");
        }
        visible.set(SceneSnapshot.empty(0));
        world.getServer().runCommand("fill -64 86 -64 64 86 64 minecraft:air");
        world.getServer().runCommand("tick step 2");
        context.waitTicks(30);
        world.getConnection().waitForChunksRender(false);
    }

    private Path screenshot(ClientGameTestContext context, String name, int width, int height) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(width, height).withDeltaTicks(0));
    }

    private static long changedPixels(Path before, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before));
             NativeImage b = NativeImage.read(Files.newInputStream(after))) {
            if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) throw new AssertionError("Screenshot size changed");
            long changed = 0;
            for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
                int ca = a.getPixel(x, y), cb = b.getPixel(x, y);
                int difference = Math.abs((ca & 255) - (cb & 255))
                        + Math.abs(((ca >>> 8) & 255) - ((cb >>> 8) & 255))
                        + Math.abs(((ca >>> 16) & 255) - ((cb >>> 16) & 255));
                if (difference > 24) changed++;
            }
            return changed;
        }
    }
}
