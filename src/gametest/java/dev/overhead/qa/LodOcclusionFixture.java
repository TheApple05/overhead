package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CompletableFuture;

/**
 * A deliberately constructed LOD ridge, with native-chunk absence and visible positive controls.
 * Optional mod APIs are inspected reflectively only by the disposable QA mod. No upstream source,
 * shader, asset, or binary dependency is included in Overhead's release by this test.
 */
public final class LodOcclusionFixture {
    private static final int WALL_Z = 128;
    private static final int WALL_TOP = 143;
    private static final int IMAGE_WIDTH = 1920, IMAGE_HEIGHT = 1080;
    private static final BlockPos WALL_PROBE = new BlockPos(0, 112, WALL_Z);
    private static final int MAX_READY_TICKS = 1200;

    private LodOcclusionFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        AtomicReference<SceneSnapshot> visible = new AtomicReference<>(SceneSnapshot.empty(0));
        OverheadRenderer renderer = new OverheadRenderer(visible::get);
        var report = new LinkedHashMap<String, Object>();
        var captures = new ArrayList<Map<String, Object>>();
        report.put("status", "running");
        report.put("captures", captures);
        report.put("method", "Construct and save a magenta ridge, unload/revisit it normally, verify DH's saved terrain columns when present, then retreat with native render distance 2. Require ridge chunks absent, actual magenta LOD pixels plus an on/off image difference, and visible above-ridge controls before judging hidden birds and trails. No fog or depth bypass is applied to production rendering.");
        Files.createDirectories(output);
        LodProbe probe = context.computeOnClient(client -> LodProbe.open());
        int originalDistance = context.computeOnClient(client -> client.options.renderDistance().get());
        int originalCloudRange = context.computeOnClient(client -> client.options.cloudRange().get());
        CloudStatus originalClouds = context.computeOnClient(client -> client.options.cloudStatus().get());
        boolean originalTransparency = context.computeOnClient(client -> client.options.improvedTransparency().get());
        boolean originalHudHidden = context.computeOnClient(client -> client.gui.hud.isHidden());
        try {
            report.put("lodMod", probe.id);
            report.put("lodVersion", FabricLoader.getInstance().getModContainer(probe.id).orElseThrow().getMetadata().getVersion().getFriendlyString());
            context.runOnClient(client -> {
                probe.prepare();
                renderer.register();
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.cloudStatus().set(CloudStatus.OFF);
                client.options.cloudRange().set(32); // Preserve a useful native projection far plane.
                client.options.improvedTransparency().set(false);
                setDistance(client, 8);
            });
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("clear @p");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tp @p 0 110 104 0 0");
            settle(context, world, 8);
            world.getConnection().waitForChunksRender(false);
            context.runOnClient(client -> {
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
            });

            // Four fills remain below the vanilla fill-volume limit. The plain, uniquely
            // colored wall makes distant terrain presence observable in a known image region.
            for (int y = 80; y <= WALL_TOP; y += 16)
                world.getServer().runCommand("fill -48 " + y + " " + WALL_Z + " 47 " + (y + 15) + " 143 minecraft:magenta_concrete");
            settle(context, world, 20);
            context.waitFor(client -> client.level != null && client.level.getBlockState(WALL_PROBE).is(Blocks.CONCRETE.magenta()), 200);
            world.getConnection().waitForChunksRender(false);
            capture(context, output, captures, "lod-ridge-native-ingestion");
            report.put("nativeRidgeConfirmed", true);

            // In DH 3.3.4's singleplayer path the normal ChunkMap save callback queues
            // changed chunks. A tick-frozen world has no timely autosave, so waiting for
            // arbitrary VBOs alone can accept the original flat terrain. Save the real
            // edited chunks, then leave and revisit them through ordinary player loading.
            saveEditedWorld(world, report, "initialRidgeSave");
            settle(context, world, 60);
            report.put("afterRidgeSave", context.computeOnClient(client -> probe.state()));
            context.runOnClient(client -> setDistance(client, 2));
            world.getServer().runCommand("tp @p 0 110 -384 0 0");
            settle(context, world, 40);
            context.waitFor(LodOcclusionFixture::nativeRidgeAbsent, 600);
            saveEditedWorld(world, report, "unloadedRidgeSave");
            settle(context, world, 40);
            context.runOnClient(client -> setDistance(client, 8));
            world.getServer().runCommand("tp @p 0 110 104 0 0");
            settle(context, world, 20);
            context.waitFor(client -> client.level != null && client.level.getBlockState(WALL_PROBE).is(Blocks.CONCRETE.magenta()), 200);
            world.getConnection().waitForChunksRender(false);
            report.put("ridgeReloadedFromWorld", true);

            // Give ordinary chunk ingestion and mesh generation time to see both ends of the
            // ridge. Distant world generation is disabled through DH's API for this fixture.
            for (int x : new int[]{-40, 40, 0}) {
                world.getServer().runCommand("tp @p " + x + " 110 104 0 0");
                settle(context, world, 4);
                world.getConnection().waitForChunksRender(false);
                context.waitTicks(40);
            }
            saveEditedWorld(world, report, "revisitedRidgeSave");
            settle(context, world, 40);
            verifyStoredRidge(context, world, probe, report);
            context.runOnClient(client -> setDistance(client, 2));
            world.getServer().runCommand("tp @p 0 110 0 0 0");
            settle(context, world, 20);
            context.waitFor(client -> nativeRidgeAbsent(client), 600);
            world.getConnection().waitForChunksRender(false);
            report.put("nativeRenderDistance", 2);
            report.put("nativeRidgeChunksAbsent", true);

            context.runOnClient(client -> report.put("renderCacheRefresh", probe.refreshRenderCache()));
            waitForLod(context, probe, report, "initialReadiness");
            report.put("renderState", context.computeOnClient(LodOcclusionFixture::renderState));
            Path lodOn = waitForVisibleRidge(context, probe, output, captures, report);
            context.runOnClient(client -> probe.setRendering(false));
            context.waitTicks(15);
            Path lodOff = capture(context, output, captures, "lod-ridge-disabled");
            long ridgePixels = distinctRidgePixels(lodOn, lodOff);
            report.put("nativeAbsentMagentaRidgePixels", ridgePixels);
            require(ridgePixels >= 200,
                    "LOD presence is unproven: only " + ridgePixels + " distinct magenta ridge pixels disappeared when LOD rendering was disabled");

            context.runOnClient(client -> probe.setRendering(true));
            waitForLod(context, probe, report, "restoredReadiness");
            context.waitTicks(80);
            context.runOnClient(client -> require(nativeRidgeAbsent(client), "Ridge native chunks returned before the occlusion test"));
            report.put("lodPresenceVerified", true);
            Path baselineA = capture(context, output, captures, "lod-occlusion-baseline-a");
            context.waitTicks(4);
            Path baselineB = capture(context, output, captures, "lod-occlusion-baseline-b");
            long noise = changedPixels(baselineA, baselineB);
            report.put("baselineNoisePixels", noise);
            require(noise < 100, "LOD scene is still changing; occlusion comparison is inconclusive (" + noise + " noisy pixels)");

            Vec3d eye = context.computeOnClient(client -> {
                var p = client.gameRenderer.mainCamera().position();
                return new Vec3d(p.x, p.y, p.z);
            });
            Vec3d behind = new Vec3d(0, eye.y(), 176);
            // Equal camera distance prevents a farther-distance fade from being mistaken for
            // occlusion. The elevated ray clears the top of the ridge by more than ten blocks.
            double rise = 64;
            double aboveZ = Math.sqrt(Math.pow(behind.z() - eye.z(), 2) - rise * rise) + eye.z();
            Vec3d above = new Vec3d(0, eye.y() + rise, aboveZ);
            report.put("targets", Map.of("behind", behind, "above", above, "camera", eye,
                    "behindDistance", behind.distanceTo(eye), "aboveDistance", above.distanceTo(eye)));

            var comparisons = new ArrayList<Map<String, Object>>();
            report.put("comparisons", comparisons);
            for (String kind : List.of("bird", "trail")) {
                visible.set(effect(kind, above));
                context.waitTicks(5);
                Path positive = capture(context, output, captures, "lod-" + kind + "-above-ridge");
                long visiblePixels = changedPixels(baselineB, positive);
                var result = new LinkedHashMap<String, Object>();
                result.put("effect", kind); result.put("aboveRidgeChangedPixels", visiblePixels);
                comparisons.add(result);
                require(visiblePixels >= Math.max(32, noise * 4),
                        "Positive control missing for " + kind + ": fog, distance, or rendering prevents a valid beyond-native occlusion check");
                visible.set(effect(kind, behind));
                context.waitTicks(5);
                Path hidden = capture(context, output, captures, "lod-" + kind + "-behind-ridge");
                long hiddenPixels = changedPixels(baselineB, hidden);
                result.put("behindRidgeChangedPixels", hiddenPixels);
                result.put("hiddenTolerancePixels", Math.max(8, noise * 2 + 8));
                require(hiddenPixels <= Math.max(8, noise * 2 + 8),
                        kind + " remains visible through verified distant terrain: " + hiddenPixels + " changed pixels");
                result.put("status", "passed");
                visible.set(SceneSnapshot.empty(0));
                context.waitTicks(4);
            }
            report.put("finalLodState", context.computeOnClient(client -> probe.state()));
            report.put("status", "passed");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed_or_inconclusive");
            report.put("failure", failure.toString());
            throw failure;
        } finally {
            visible.set(SceneSnapshot.empty(0));
            try {
                // Leave the disposable integrated server ticking before the test harness
                // disconnects; a frozen server can strand its shutdown/client-tick phaser.
                try {
                    world.getServer().runCommand("tick unfreeze");
                    context.waitTicks(4);
                } catch (RuntimeException failure) { report.put("unfreezeBeforeCleanupError", failure.toString()); }
                context.runOnClient(client -> {
                    try { probe.restore(); }
                    finally {
                        renderer.close();
                        client.options.cloudRange().set(originalCloudRange);
                        client.options.cloudStatus().set(originalClouds);
                        client.options.improvedTransparency().set(originalTransparency);
                        if (client.gui.hud.isHidden() != originalHudHidden) client.gui.hud.toggle();
                        setDistance(client, originalDistance);
                    }
                });
            } finally {
                Files.writeString(output.resolve("lod-occlusion-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        }
    }

    private static void saveEditedWorld(TestSingleplayerContext world, Map<String, Object> report, String stage) {
        // The dedicated-server save-all command is absent from the 26.3 integrated server.
        // Use its ordinary synchronous save path on the server thread; this also delivers
        // the normal chunk-save callbacks consumed by distant-terrain mods.
        boolean saved = world.getServer().computeOnServer(server -> server.saveEverything(false, true, true));
        report.put(stage, Map.of("method", "MinecraftServer.saveEverything(false,true,true)", "savedLevels", saved));
        require(saved, "Integrated-server save did not visit any loaded level");
    }

    private static void verifyStoredRidge(ClientGameTestContext context, TestSingleplayerContext world,
                                          LodProbe probe, Map<String, Object> report) {
        if (!probe.id.equals("distanthorizons")) return;
        Map<String, Object> last = Map.of();
        for (int elapsed = 0; elapsed < MAX_READY_TICKS; elapsed += 40) {
            // The public terrain API reads DH's database, so keep its potentially blocking
            // cache misses off both client and server threads. No generation/retrieval or
            // terrain-overwrite API is called; distant generation remains disabled.
            CompletableFuture<Map<String, Object>> query = CompletableFuture.supplyAsync(probe::storedRidge);
            context.waitFor(client -> query.isDone(), 200);
            last = query.join();
            if (Boolean.TRUE.equals(last.get("allColumnsMatch"))) {
                report.put("storedRidge", Map.of("waitedClientTicks", elapsed, "state", last));
                return;
            }
            settle(context, world, 40);
        }
        report.put("storedRidge", Map.of("waitedClientTicks", MAX_READY_TICKS, "state", last));
        throw new AssertionError("DH has not ingested the actual modified ridge columns; occlusion has not been tested");
    }

    private static Path waitForVisibleRidge(ClientGameTestContext context, LodProbe probe, Path output,
                                           List<Map<String, Object>> captures, Map<String, Object> report) throws Exception {
        for (int elapsed = 0; elapsed < MAX_READY_TICKS; elapsed += 60) {
            context.runOnClient(client -> require(nativeRidgeAbsent(client), "Native ridge chunks returned during LOD readiness"));
            Path candidate = capture(context, output, captures, "lod-ridge-enabled-" + elapsed);
            long pixels = magentaRidgePixels(candidate);
            if (pixels >= 200) {
                report.put("visibleRidgeReadiness", Map.of("waitedClientTicks", elapsed, "magentaPixels", pixels,
                        "state", context.computeOnClient(client -> probe.state())));
                return candidate;
            }
            context.waitTicks(60);
        }
        report.put("missingRidgeState", context.computeOnClient(client -> probe.state()));
        throw new AssertionError("LOD buffers exist but the actual magenta ridge never became visible beyond native chunks");
    }

    private static void waitForLod(ClientGameTestContext context, LodProbe probe, Map<String, Object> report, String stage) {
        Map<String, Object> state = Map.of();
        for (int elapsed = 0; elapsed < MAX_READY_TICKS; elapsed += 20) {
            state = context.computeOnClient(client -> probe.state());
            if (Boolean.TRUE.equals(state.get("drawDataPresent"))) {
                report.put(stage, Map.of("waitedClientTicks", elapsed, "state", state));
                return;
            }
            context.waitTicks(20);
        }
        report.put(stage, Map.of("waitedClientTicks", MAX_READY_TICKS, "state", state));
        throw new AssertionError("LOD draw data never became ready; terrain occlusion has not been tested");
    }

    private static Map<String, Object> renderState(Minecraft client) {
        var camera = client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        var state = new LinkedHashMap<String, Object>();
        state.put("depthFar", camera.depthFar); state.put("skyFogEnd", camera.fogData.skyEnd);
        state.put("environmentalFogEnd", camera.fogData.environmentalEnd);
        state.put("effectiveNativeChunks", client.options.getEffectiveRenderDistance());
        try { state.put("overheadLodStatus", OverheadRenderer.class.getMethod("lodStatus").invoke(null)); }
        catch (ReflectiveOperationException unavailable) { state.put("overheadLodStatus", unavailable.toString()); }
        return state;
    }

    private static void setDistance(Minecraft client, int distance) {
        client.options.renderDistance().set(distance);
        client.options.broadcastOptions();
        if (client.level != null) client.levelExtractor.allChanged();
    }

    private static boolean nativeRidgeAbsent(Minecraft client) {
        if (client.level == null) return false;
        for (int x : new int[]{-3, 0, 2})
            if (client.level.getChunkSource().getChunk(x, WALL_Z >> 4, ChunkStatus.FULL, false) != null) return false;
        return true;
    }

    private static SceneSnapshot effect(String kind, Vec3d center) {
        if (kind.equals("bird"))
            return new SceneSnapshot(4, List.of(new SceneSnapshot.Bird(1, BirdType.RAPTOR, center, center,
                    (float) (Math.PI / 2), 0, 0, .2f, 8, 1)), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        Vec3d left = center.add(-12, 0, 0), right = center.add(12, 0, 0);
        return new SceneSnapshot(4, List.of(), List.of(new SceneSnapshot.Trail(2, List.of(
                new SceneSnapshot.Segment(left, left, 1.8f, .9f, .1f),
                new SceneSnapshot.Segment(right, right, 1.8f, .9f, .1f)))), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext world, int ticks) {
        world.getServer().runCommand("tick step " + ticks);
        context.waitTicks(ticks + 6);
    }

    private static Path capture(ClientGameTestContext context, Path output, List<Map<String, Object>> captures, String name) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.waitTicks(6);
        Path result = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(IMAGE_WIDTH, IMAGE_HEIGHT).withDeltaTicks(0));
        captures.add(Map.of("name", name, "path", result.toString()));
        return result;
    }

    private static long distinctRidgePixels(Path enabled, Path disabled) throws Exception {
        try (NativeImage on = NativeImage.read(Files.newInputStream(enabled)); NativeImage off = NativeImage.read(Files.newInputStream(disabled))) {
            long count = 0;
            for (int y = 300; y < 780; y++) for (int x = 600; x < 1320; x++) {
                int a = on.getPixel(x, y), b = off.getPixel(x, y);
                int r = (a >> 16) & 255, g = (a >> 8) & 255, blue = a & 255;
                if (r > g + 15 && blue > g + 15 && delta(a, b) > 40) count++;
            }
            return count;
        }
    }

    private static long magentaRidgePixels(Path image) throws Exception {
        try (NativeImage pixels = NativeImage.read(Files.newInputStream(image))) {
            long count = 0;
            for (int y = 300; y < 780; y++) for (int x = 600; x < 1320; x++) {
                int color = pixels.getPixel(x, y);
                int red = (color >> 16) & 255, green = (color >> 8) & 255, blue = color & 255;
                if (red > green + 15 && blue > green + 15) count++;
            }
            return count;
        }
    }

    private static long changedPixels(Path baseline, Path effect) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(baseline)); NativeImage b = NativeImage.read(Files.newInputStream(effect))) {
            long count = 0;
            // Fixed central region contains the complete wall and both equal-distance targets,
            // avoiding status text, the horizon edges, and the player's hand.
            for (int y = 100; y < 900; y++) for (int x = 500; x < 1420; x++)
                if (delta(a.getPixel(x, y), b.getPixel(x, y)) > 24) count++;
            return count;
        }
    }

    private static int delta(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs(((a >> 16) & 255) - ((b >> 16) & 255));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** Exact-build diagnostics, never used by production rendering or simulation. */
    private static final class LodProbe {
        final String id;
        final Map<String, Object> saved = new LinkedHashMap<>();
        Object config, dhGraphics, dhRendering, dhWorldGeneration, dhClouds, dhTerrainRepo, dhWorldProxy;
        Class<?> voxyHolder, voxyStatistics;

        private LodProbe(String id) { this.id = id; }

        static LodProbe open() {
            boolean voxy = FabricLoader.getInstance().isModLoaded("voxy");
            boolean dh = FabricLoader.getInstance().isModLoaded("distanthorizons");
            require(voxy != dh, "LOD fixture requires exactly one of Voxy or Distant Horizons in its isolated profile");
            return new LodProbe(voxy ? "voxy" : "distanthorizons");
        }

        void prepare() {
            try {
                if (id.equals("voxy")) {
                    config = Class.forName("me.cortex.voxy.client.config.VoxyConfig").getField("CONFIG").get(null);
                    voxyHolder = Class.forName("me.cortex.voxy.client.core.IVoxyRenderSystemHolder");
                    voxyStatistics = Class.forName("me.cortex.voxy.client.RenderStatistics");
                    for (String field : List.of("enabled", "enableRendering", "ingestEnabled")) {
                        saved.put(field, config.getClass().getField(field).get(config));
                        config.getClass().getField(field).set(config, true);
                    }
                    saved.put("statistics", voxyStatistics.getField("enabled").getBoolean(null));
                    voxyStatistics.getField("enabled").setBoolean(null, true);
                    setRendering(true);
                } else {
                    Object configs = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed").getField("configs").get(null);
                    require(configs != null, "DH post-initialization API is unavailable");
                    dhGraphics = invoke(configs, "graphics");
                    dhRendering = invoke(dhGraphics, "renderingEnabled");
                    dhWorldGeneration = invoke(invoke(configs, "worldGenerator"), "enableDistantWorldGeneration");
                    dhClouds = invoke(invoke(dhGraphics, "genericRendering"), "cloudRenderingEnabled");
                    saved.put("rendering", invoke(dhRendering, "getApiValue"));
                    saved.put("generation", invoke(dhWorldGeneration, "getApiValue"));
                    saved.put("clouds", invoke(dhClouds, "getApiValue"));
                    require(Boolean.TRUE.equals(invoke(dhWorldGeneration, "setValue", false)), "DH rejected disabling distant world generation");
                    require(Boolean.TRUE.equals(invoke(dhClouds, "setValue", false)), "DH rejected disabling clouds in the terrain fixture");
                    Class<?> delayed = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
                    dhTerrainRepo = delayed.getField("terrainRepo").get(null);
                    dhWorldProxy = delayed.getField("worldProxy").get(null);
                    setRendering(true);
                }
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot initialize exact-build LOD QA diagnostics", failure); }
        }

        Map<String, Object> storedRidge() {
            var result = new LinkedHashMap<String, Object>();
            Object cache = null;
            try {
                Object level = invoke(dhWorldProxy, "getSinglePlayerLevel");
                cache = invoke(dhTerrainRepo, "createSoftCache");
                var columns = new ArrayList<Map<String, Object>>();
                boolean matches = true;
                for (int x : new int[]{-32, 0, 32}) {
                    Object query = invoke(dhTerrainRepo, "getSingleDataPointAtBlockPos", level, x, 112, WALL_Z + 8, cache);
                    boolean success = query.getClass().getField("success").getBoolean(query);
                    String block = "unavailable";
                    var column = new LinkedHashMap<String, Object>();
                    column.put("x", x); column.put("y", 112); column.put("z", WALL_Z + 8);
                    column.put("success", success);
                    column.put("message", String.valueOf(query.getClass().getField("message").get(query)));
                    if (success) {
                        Object point = query.getClass().getField("payload").get(query);
                        if (point != null) {
                            Object state = point.getClass().getField("blockStateWrapper").get(point);
                            if (state != null) block = String.valueOf(invoke(state, "getSerialString"));
                            column.put("bottomY", point.getClass().getField("bottomYBlockPos").get(point));
                            column.put("topY", point.getClass().getField("topYBlockPos").get(point));
                        }
                    }
                    column.put("block", block); columns.add(column);
                    matches &= success && block.contains("magenta_concrete");
                }
                result.put("columns", columns); result.put("allColumnsMatch", matches);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                result.put("allColumnsMatch", false); result.put("diagnosticError", failure.toString());
            } finally {
                if (cache != null) try { invoke(cache, "close"); }
                catch (ReflectiveOperationException failure) { result.put("cacheCloseError", failure.toString()); }
            }
            return result;
        }

        Map<String, Object> refreshRenderCache() {
            if (!id.equals("distanthorizons")) return Map.of("requested", false, "reason", "Voxy normal ingestion path");
            try {
                Object proxy = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed").getField("renderProxy").get(null);
                Object result = invoke(proxy, "clearRenderDataCache");
                boolean success = result.getClass().getField("success").getBoolean(result);
                require(success, "DH rejected its public render-cache rebuild");
                return Map.of("requested", true, "success", true, "scope", "public render cache only; saved terrain and world data retained");
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("DH render cache refresh unavailable", failure); }
        }

        void setRendering(boolean enabled) {
            try {
                if (id.equals("voxy")) {
                    config.getClass().getField("enableRendering").setBoolean(config, enabled);
                    Object holder = voxyHolder.getMethod("getNullableHolder").invoke(null);
                    Object renderer = voxyHolder.getMethod("getNullable").invoke(null);
                    require(holder != null, "Voxy render holder is unavailable");
                    // Toggling the config alone does not stop an existing Voxy render system.
                    // Use its lifecycle interface, leaving all persisted LOD data untouched.
                    if (!enabled && renderer != null) voxyHolder.getMethod("voxy$shutdownRenderer").invoke(holder);
                    if (enabled && renderer == null) voxyHolder.getMethod("voxy$createRenderer").invoke(holder);
                } else {
                    require(Boolean.TRUE.equals(invoke(dhRendering, "setValue", enabled)), "DH rejected its rendering toggle");
                    require(Boolean.valueOf(enabled).equals(invoke(dhRendering, "getValue")), "DH rendering toggle did not apply");
                }
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("LOD QA rendering toggle failed", failure); }
        }

        Map<String, Object> state() {
            var result = new LinkedHashMap<String, Object>();
            try {
                if (id.equals("voxy")) {
                    Object renderer = voxyHolder.getMethod("getNullable").invoke(null);
                    int[] sections = ((int[]) voxyStatistics.getField("visibleSections").get(null)).clone();
                    int[] quads = ((int[]) voxyStatistics.getField("quadCount").get(null)).clone();
                    result.put("visibleSections", sections); result.put("quadCounts", quads);
                    result.put("renderSystemPresent", renderer != null);
                    if (renderer != null) {
                        var debug = new ArrayList<String>();
                        invoke(renderer, "addDebugInfo", debug);
                        result.put("debug", debug);
                        result.put("activeLodSections", invoke(invoke(renderer, "getEngine"), "getActiveSectionCount"));
                    }
                    result.put("drawDataPresent", renderer != null && Arrays.stream(sections).sum() > 0 && Arrays.stream(quads).sum() > 0);
                } else {
                    Class<?> delayed = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
                    Object renderProxy = delayed.getField("renderProxy").get(null);
                    if (renderProxy != null) {
                        for (String method : List.of("getRenderingApi", "getRenderingEngine", "getDepthRange", "getDepthDirection"))
                            result.put(method, String.valueOf(invoke(renderProxy, method)));
                        result.put("nearClipBlocks", invoke(renderProxy, "getNearClipPlaneDistanceInBlocks", 0f));
                        result.put("overdrawPrevention", invoke(invoke(dhGraphics, "overdrawPreventionRadius"), "getValue"));
                        result.put("distantGenerationEnabled", invoke(dhWorldGeneration, "getValue"));
                        Object queue = Class.forName("com.seibel.distanthorizons.core.api.internal.chunkUpdating.WorldChunkUpdateManager")
                                .getField("INSTANCE").get(null);
                        result.put("chunkUpdateQueueCount", invoke(queue, "getTotalQueuedCount"));
                        Object depth = invoke(renderProxy, "getDhDepthTextureBlazeWrapper");
                        result.put("blazeDepthAvailable", depth.getClass().getField("success").getBoolean(depth));
                        result.put("blazeDepthMessage", String.valueOf(depth.getClass().getField("message").get(depth)));
                    }
                    Object dhWorld = Class.forName("com.seibel.distanthorizons.core.api.internal.SharedApi").getMethod("getAbstractDhWorld").invoke(null);
                    int buffers = 0, vertices = 0;
                    var debug = new ArrayList<String>();
                    if (dhWorld != null) {
                        Iterable<?> levels = (Iterable<?>) invoke(dhWorld, "getAllLoadedLevels");
                        for (Object level : levels) {
                            try {
                                Object handler = invoke(level, "getRenderBufferHandler");
                                if (handler == null) continue;
                                debug.add(String.valueOf(invoke(handler, "getVboRenderDebugMenuString")));
                                Object renderBuffers = invoke(handler, "getColumnRenderBuffers");
                                int size = (int) invoke(renderBuffers, "size");
                                for (int index = 0; index < size; index++) {
                                    Object buffer = invoke(renderBuffers, "get", index);
                                    if (!buffer.getClass().getField("buffersUploaded").getBoolean(buffer)) continue;
                                    Object[] vbos = (Object[]) buffer.getClass().getField("vboOpaqueWrappers").get(buffer);
                                    if (vbos == null) continue;
                                    for (Object vbo : vbos) if (vbo != null) {
                                        int count = (int) invoke(vbo, "getVertexCount");
                                        if (count > 0) { buffers++; vertices += count; }
                                    }
                                }
                            } catch (NoSuchMethodException ignored) { /* A server-only level has no render buffers. */ }
                        }
                    }
                    result.put("uploadedOpaqueBuffers", buffers); result.put("opaqueVertices", vertices); result.put("debug", debug);
                    result.put("drawDataPresent", buffers > 0 && vertices > 0);
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                result.put("drawDataPresent", false); result.put("diagnosticError", failure.toString());
            }
            return result;
        }

        void restore() {
            try {
                if (id.equals("voxy") && config != null) {
                    boolean enabled = Boolean.TRUE.equals(saved.get("enableRendering"));
                    setRendering(enabled);
                    for (String field : List.of("enabled", "enableRendering", "ingestEnabled"))
                        if (saved.containsKey(field)) config.getClass().getField(field).set(config, saved.get(field));
                    if (saved.containsKey("statistics")) voxyStatistics.getField("enabled").set(null, saved.get("statistics"));
                } else if (dhRendering != null) {
                    restoreValue(dhRendering, saved.get("rendering"));
                    if (dhWorldGeneration != null) restoreValue(dhWorldGeneration, saved.get("generation"));
                    if (dhClouds != null) restoreValue(dhClouds, saved.get("clouds"));
                }
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot restore temporary QA LOD options", failure); }
        }

        private static void restoreValue(Object value, Object original) throws ReflectiveOperationException {
            if (original == null) invoke(value, "clearValue"); else invoke(value, "setValue", original);
        }
    }

    private static Object invoke(Object target, String name, Object... arguments) throws ReflectiveOperationException {
        for (Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != arguments.length) continue;
            boolean compatible = true;
            for (int index = 0; index < arguments.length; index++) {
                Class<?> type = method.getParameterTypes()[index];
                Object argument = arguments[index];
                if (argument == null || type.isInstance(argument) || type == int.class && argument instanceof Integer
                        || type == boolean.class && argument instanceof Boolean || type == float.class && argument instanceof Float) continue;
                compatible = false; break;
            }
            if (compatible) return method.invoke(target, arguments);
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name + "/" + arguments.length);
    }
}
