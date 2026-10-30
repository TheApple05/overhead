package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.scene.SceneManager;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Actual production scheduling and unedited native footage; no synthetic renderer or spawn calls. */
public final class SatelliteVisualFixture {
    static final int TICKS = 2_400;
    static final double X = .5, Y = 384, Z = .5;
    static final float YAW = 0, PITCH = -90;
    private SatelliteVisualFixture() { }

    static SceneManager productionScene() throws Exception {
        Field instance = OverheadClient.class.getDeclaredField("instance"), scene = OverheadClient.class.getDeclaredField("scene");
        instance.setAccessible(true); scene.setAccessible(true);
        Object owner = instance.get(null); SatelliteEvidence.require(owner != null, "Production client missing");
        return (SceneManager) scene.get(owner);
    }

    public static void run(ClientGameTestContext context, Path output) throws Exception {
        SatelliteEvidence.require(Boolean.getBoolean("overhead.qa.satellites"), "Explicit SAT mode required");
        Files.createDirectories(output);
        var report = new LinkedHashMap<String, Object>(); var rows = new ArrayList<Map<String, Object>>(TICKS);
        var captures = new ArrayList<Map<String, Object>>(12); var driver = new AtomicReference<Driver>();
        report.put("schemaVersion", 1); report.put("policy", SatelliteEvidence.POLICY); report.put("status", "running");
        report.put("startedUtc", Instant.now().toString()); report.put("rows", rows); report.put("screenshots", captures);
        report.put("sceneSettings", SceneSettings.defaults()); report.put("expandedSettings", ExpandedSettings.defaults());
        report.put("station", Map.of("foot", vector(new Vec3(X, Y, Z)), "yaw", YAW, "pitch", PITCH,
                "fov", 90, "worldSeed", "683015", "worldPreset", "normal"));
        report.put("scope", "One predetermined stationary native sky view. Fresh default production scene and effects at actual20Hz client ticks. No new SceneManager, preview, manual simulation tick, seed/RNG/cooldown reset, population injection or terrain edits. Logical/projected points do not prove light pixels or recognizable trains.");
        report.put("performanceAcceptance", false); report.put("visualAcceptance", false);
        report.put("shaderCompatibilityAcceptance", false); report.put("lodCompatibilityAcceptance", false);
        report.put("worldClosedNormally", false);
        boolean hud = context.computeOnClient(client -> client.gui.hud.isHidden());
        boolean pixelControls = Boolean.getBoolean("overhead.qa.satellitePixelControls");
        SceneManager[] owned = new SceneManager[1]; boolean[] wasFrozen = new boolean[1];
        SatelliteEvidence.NativeReadiness[] readiness = new SatelliteEvidence.NativeReadiness[1];
        ClientTickEvents.END_CLIENT_TICK.register(client -> { Driver current = driver.get(); if (current != null) current.step(client); });
        try {
            report.put("runtimeIdentity", SatelliteEvidence.identity());
            context.runOnClient(client -> {
                try { OverheadClient.config().save(SceneSettings.defaults(), ExpandedSettings.defaults()); }
                catch (Exception error) { throw new IllegalStateException(error); }
                client.options.pauseOnLostFocus = false; client.options.renderDistance().set(12);
                client.options.simulationDistance().set(5); client.options.fov().set(90);
                client.options.improvedTransparency().set(false); client.options.enableVsync().set(false);
                client.options.framerateLimit().set(60); client.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            });
            try (TestSingleplayerContext world = context.worldBuilder().adjustSettings(creation -> {
                creation.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE); creation.setSeed("683015");
                creation.getNormalPresetList().stream().filter(p -> p.preset().is(WorldPresets.NORMAL)).findFirst().ifPresent(creation::setWorldType);
            }).create()) {
                world.getServer().runCommand("tick unfreeze"); world.getServer().runCommand("gamemode spectator @p");
                world.getServer().runCommand("time set 18000"); world.getServer().runCommand("weather clear");
                world.getServer().runCommand("gamerule minecraft:advance_time false");
                world.getServer().runCommand("tp @p 0.5 384 0.5 0 -90");
                context.waitTicks(5); world.getConnection().waitForChunksRender(false);
                owned[0] = context.computeOnClient(client -> { try { return productionScene(); } catch (Exception error) { throw new IllegalStateException(error); } });
                wasFrozen[0] = owned[0].isFrozen(); SatelliteEvidence.require(!wasFrozen[0], "Production animation was frozen before footage");
                context.runOnClient(client -> { anchor(client); SatelliteEvidence.window(client, true); SatelliteEvidence.start(); });
                readiness[0] = context.computeOnClient(client -> new SatelliteEvidence.NativeReadiness(client.level, client.player, Thread.currentThread().threadId()));
                context.waitFor(client -> readiness[0].poll(client.level, client.player, Thread.currentThread().threadId(),
                        owned[0].snapshot().timeSeconds(), SatelliteEvidence.startupView(), vector(client.player.getEyePosition()),
                        vector(client.gameRenderer.mainCamera().position()), SatelliteEvidence.window(client, false)), 240);
                Map<String, Object> startWindow = context.computeOnClient(client -> SatelliteEvidence.window(client, false));
                checkWindow(startWindow);
                String encoder = System.getProperty("overhead.qa.videoEncoder", "");
                SatelliteEvidence.require(!encoder.isBlank(), "An explicitly selected native video encoder is required");
                try (NativeGameplayRecorder recorder = new NativeGameplayRecorder(output, "satellites-natural-night", Path.of(encoder))) {
                    Driver current = context.computeOnClient(client -> new Driver(owned[0], client, recorder, output, rows, captures, pixelControls));
                    driver.set(current);
                    context.waitFor(client -> current.finished || current.failure != null, TICKS + 400);
                    current.check(); driver.set(null);
                    context.runOnClient(client -> recorder.stop());
                    context.waitFor(client -> recorder.drained() && current.pending.get() == 0, 600);
                    current.check(); recorder.failureCheck();
                    report.put("nativeGameplayVideo", recorder.finish());
                    var capture = new LinkedHashMap<String, Object>();
                    capture.put("realClientTicks", current.tick); capture.put("productionTicks", current.tick);
                    capture.put("sceneTimeStart", current.startTime); capture.put("sceneTimeEnd", current.lastTime);
                    capture.put("windowStart", startWindow); capture.put("windowEnd", current.endWindow);
                    capture.put("defaultEffectsRetained", true); capture.put("rawEndSnapshotSha256", SatelliteEvidence.hash(current.rawEnd));
                    capture.put("renderStateAtEnd", current.endRender); report.put("capture", capture);
                    SatelliteEvidence.require(rows.size() == TICKS && captures.size() == 12, "Truncated real-tick/capture sequence");
                    if (pixelControls) report.put("pixelControls", pixelControls(context, output, owned[0], current.rawEnd));
                    else report.put("pixelControls", Map.of("status", "not_requested"));
                }
                context.runOnClient(client -> { SatelliteEvidence.stop(); owned[0].setFrozen(wasFrozen[0]); });
            }
            report.put("worldClosedNormally", true);
            report.put("status", "natural_satellite_capture_completed_requires_visual_review");
        } catch (Exception | AssertionError error) {
            report.put("status", "failed"); report.put("failure", error.toString()); throw error;
        } finally {
            driver.set(null);
            try { context.runOnClient(client -> {
                SatelliteEvidence.stop(); if (owned[0] != null) owned[0].setFrozen(wasFrozen[0]);
                if (client.gui.hud.isHidden() != hud) client.gui.hud.toggle();
            }); } finally {
                report.put("backendAttestation", SatelliteEvidence.lastBackendAttestation());
                report.put("backendCapabilities", SatelliteEvidence.lastBackendCapabilities());
                report.put("readiness", readiness[0] == null ? Map.of("status", "not_started") : readiness[0].report());
                report.put("finishedUtc", Instant.now().toString());
                Files.writeString(output.resolve("satellite-natural-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        }
    }

    static void checkWindow(Map<String, Object> value) {
        SatelliteEvidence.require(value.get("presentationEligible").equals(true)
                && value.get("width").equals(1920) && value.get("height").equals(1080), "Native window is not visible1920x1080");
    }
    static void anchor(Minecraft client) {
        SatelliteEvidence.require(client.level != null && client.player != null, "Missing station world/player");
        client.player.setPos(X, Y, Z); client.player.setYRot(YAW); client.player.setXRot(PITCH);
        client.player.setDeltaMovement(Vec3.ZERO); client.player.setOldPosAndRot();
    }
    static Map<String, Double> vector(Vec3 value) { return Map.of("x", value.x, "y", value.y, "z", value.z); }

    private static Map<String, Object> pixelControls(ClientGameTestContext context, Path output, SceneManager scene,
                                                    SceneSnapshot rawEnd) throws Exception {
        SatelliteEvidence.require(scene.isFrozen(), "Footage must finish before freezing natural state");
        context.waitTicks(3);
        SceneSnapshot frozen = scene.snapshot();
        SatelliteEvidence.require(frozen.timeSeconds() == rawEnd.timeSeconds()
                && frozen.satellites().size() == rawEnd.satellites().size(), "Natural endpoint changed while freezing");
        for (int pass = 0; pass < frozen.satellites().size(); pass++) {
            var before = rawEnd.satellites().get(pass); var after = frozen.satellites().get(pass);
            SatelliteEvidence.require(before.id() == after.id() && before.lights().size() == after.lights().size(), "Natural pass membership changed");
            for (int point = 0; point < before.lights().size(); point++) SatelliteEvidence.require(
                    before.lights().get(point).position().equals(after.lights().get(point).position())
                            && before.lights().get(point).alpha() == after.lights().get(point).alpha(), "Freeze changed natural position/brightness");
        }
        if (frozen.satellites().isEmpty()) return Map.of("status", "skipped_no_natural_points", "naturalSourceTick", TICKS);
        context.runOnClient(client -> SatelliteEvidence.bindControl(frozen));
        var result = new LinkedHashMap<String, Object>(); var images = new ArrayList<Map<String, Object>>();
        result.put("status", "captured_requires_visual_review"); result.put("type", "natural-state-satellites-off-on-off");
        result.put("naturalSourceTick", TICKS); result.put("originalSnapshotSha256", SatelliteEvidence.hash(frozen));
        result.put("otherFieldsSha256", SatelliteEvidence.hash(SatelliteEvidence.other(frozen))); result.put("frames", images);
        for (int index = 0; index < 3; index++) {
            boolean hide = index != 1; String name = List.of("satellite-control-off-a", "satellite-control-on", "satellite-control-off-b").get(index);
            long previous = ((Number) context.computeOnClient(client -> SatelliteEvidence.renderState()).get("completedWorldFrames")).longValue();
            context.runOnClient(client -> SatelliteEvidence.hide(hide));
            context.waitFor(client -> ((Number) SatelliteEvidence.renderState().get("completedWorldFrames")).longValue() >= previous + 4, 80);
            context.waitTicks(3);
            Path image = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
            var state = context.computeOnClient(client -> SatelliteEvidence.renderState());
            SatelliteEvidence.require(SatelliteEvidence.hash(scene.snapshot()).equals(SatelliteEvidence.hash(frozen)), "Pixel source drifted");
            var projection = (Map<?, ?>) state.get("latestProjection");
            images.add(Map.of("name", name, "satellitesHidden", hide, "screenshot", image.toString(), "renderState", state,
                    "originalSnapshotSha256", SatelliteEvidence.hash(frozen), "otherFieldsSha256", SatelliteEvidence.hash(SatelliteEvidence.other(frozen)),
                    "cameraSha256", projection.get("cameraSha256"), "projectionSha256", projection.get("projectionSha256"),
                    "otherGeometrySha256", state.get("otherGeometrySha256")));
        }
        result.put("pixelComparison", Map.of("status", "not_measured_in_process_original_png_comparison_required"));
        return result;
    }

    private static final class Driver {
        final SceneManager scene; final Object world, player; final long owner;
        final NativeGameplayRecorder recorder; final Path output;
        final List<Map<String, Object>> rows, screenshots; final boolean freezeAfter;
        final AtomicInteger pending = new AtomicInteger();
        double startTime, lastTime; long started;
        int tick; boolean armed, finished; volatile Throwable failure;
        SceneSnapshot rawEnd; Map<String, Object> endWindow, endRender;
        Driver(SceneManager scene, Minecraft client, NativeGameplayRecorder recorder, Path output,
               List<Map<String, Object>> rows, List<Map<String, Object>> screenshots, boolean freezeAfter) {
            this.scene = scene; this.world = client.level; this.player = client.player; this.owner = Thread.currentThread().threadId();
            this.recorder = recorder; this.output = output; this.rows = rows; this.screenshots = screenshots; this.freezeAfter = freezeAfter;
        }
        void step(Minecraft client) {
            if (finished || failure != null) return;
            try {
                SatelliteEvidence.require(Thread.currentThread().threadId() == owner && client.level == world && client.player == player
                        && productionScene() == scene && !scene.isFrozen(), "Production scene/world/thread changed");
                anchor(client);
                SceneSnapshot snapshot = scene.snapshot();
                // Observe one real END boundary before counting; crossing the asynchronous
                // test-thread handoff never invents a tick or advances the scene manually.
                if (!armed) {
                    startTime = lastTime = snapshot.timeSeconds(); started = System.nanoTime(); armed = true; return;
                }
                SatelliteEvidence.require(Math.abs(snapshot.timeSeconds() - lastTime - SceneManager.TICK_SECONDS) < 1e-8, "Missed/accelerated production tick");
                lastTime = snapshot.timeSeconds(); tick++;
                SatelliteEvidence.require(OverheadClient.config().get().equals(SceneSettings.defaults())
                        && OverheadClient.config().expanded().equals(ExpandedSettings.defaults()), "Default production settings changed");
                var counts = SatelliteEvidence.counts(snapshot);
                Vec3 eye = client.player.getEyePosition(), camera = client.gameRenderer.mainCamera().position();
                SatelliteEvidence.require(eye.distanceTo(camera) < 1e-4, "Actual camera does not match stationary player eye");
                var render = SatelliteEvidence.renderState();
                rows.add(Map.of("tick", tick, "sceneTimeSeconds", lastTime, "elapsedSeconds", (System.nanoTime() - started) / 1e9,
                        "satellites", snapshot.satellites(), "totalPoints", counts.get("totalPoints"),
                        "trainPasses", counts.get("trainPasses"), "singlePasses", counts.get("singlePasses"),
                        "playerEye", vector(eye), "renderCamera", vector(camera), "renderState", render));
                if (tick % 2 == 0) recorder.capture(client, tick, 0);
                if (tick % 200 == 0) {
                    String name = String.format(java.util.Locale.ROOT, "satellites-natural-t%04d", tick); Path image = output.resolve(name + ".png");
                    screenshots.add(Map.of("scheduledTick", tick, "triggerTick", tick, "name", name, "screenshot", image.toString(), "renderState", render));
                    pending.incrementAndGet();
                    Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), pixels -> {
                        try (pixels) { pixels.writeToFile(image); }
                        catch (Throwable error) { failure = error; }
                        finally { pending.decrementAndGet(); }
                    });
                }
                recorder.failureCheck();
                if (tick == TICKS) {
                    finished = true; recorder.stop(); rawEnd = snapshot;
                    endWindow = SatelliteEvidence.window(client, false); checkWindow(endWindow); endRender = render;
                    if (freezeAfter) scene.setFrozen(true);
                }
            } catch (Throwable error) { failure = error; }
        }
        void check() { if (failure != null) throw new IllegalStateException("Real-tick satellite capture failed", failure); }
    }
}
