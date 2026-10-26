package dev.overhead.compatcontrol;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Upstream startup/world control. This mod has no production dependency or mixins. */
public final class CompanionControlGameTest implements FabricClientGameTest {
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final List<Map<String, Object>> captures = new ArrayList<>();

    @Override public void runTest(ClientGameTestContext context) {
        Path output = Path.of(System.getProperty("overhead.compat.output", "build/compat-control-evidence"));
        try {
            Files.createDirectories(output);
            report.put("schemaVersion", 1);
            report.put("scope", "Overhead-absent companion startup and native world-render positive control; no distant occlusion or performance certification");
            report.put("profile", System.getProperty("overhead.compat.profile", "control"));
            report.put("captures", captures);
            require(!FabricLoader.getInstance().isModLoaded("overhead"), "Control runtime contains Overhead");
            require(!FabricLoader.getInstance().isModLoaded("overhead-qa"), "Control runtime contains production-dependent QA");
            report.put("overheadAbsent", true);
            Map<String, String> versions = new LinkedHashMap<>();
            for (String id : List.of("fabricloader", "fabric-api", "sodium", "sodium-extra", "iris", "distanthorizons", "voxy")) {
                versions.put(id, FabricLoader.getInstance().getModContainer(id)
                        .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
            }
            report.put("companionVersions", versions);
            context.runOnClient(client -> {
                report.put("actualBackend", RenderSystem.getDevice().getDeviceInfo().backendName());
                client.options.pauseOnLostFocus = false;
                client.options.renderDistance().set(8);
                client.options.simulationDistance().set(5);
                client.options.framerateLimit().set(60);
                client.options.improvedTransparency().set(Boolean.getBoolean("overhead.compat.oit"));
            });
            try (TestSingleplayerContext world = context.worldBuilder().adjustSettings(creation -> {
                creation.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                creation.setSeed("683015");
                creation.getNormalPresetList().stream().filter(preset -> preset.preset().is(WorldPresets.NORMAL))
                        .findFirst().ifPresent(creation::setWorldType);
            }).create()) {
                world.getConnection().waitForChunksRender(false);
                world.getServer().runCommand("time set 6000");
                world.getServer().runCommand("weather clear");
                world.getServer().runCommand("gamemode spectator @p");
                world.getServer().runCommand("tp @p 0.0 104.0 -16.0 0 14");
                context.waitTicks(40);
                world.getConnection().waitForChunksRender(false);
                // A small known native terrain target supplements the ordinary generated world.
                world.getServer().runCommand("fill -8 99 -8 8 99 8 minecraft:magenta_concrete");
                world.getServer().runCommand("fill -6 100 -1 -3 102 1 minecraft:lime_concrete");
                world.getServer().runCommand("fill 3 100 -1 6 103 1 minecraft:blue_concrete");
                require(world.getServer().computeOnServer(server ->
                                server.overworld().getBlockState(new BlockPos(0, 99, 0)).is(Blocks.CONCRETE.pick(DyeColor.MAGENTA))
                                        && server.overworld().getBlockState(new BlockPos(-4, 101, 0)).is(Blocks.CONCRETE.pick(DyeColor.LIME))
                                        && server.overworld().getBlockState(new BlockPos(4, 101, 0)).is(Blocks.CONCRETE.pick(DyeColor.BLUE))),
                        "Native terrain control markers were not placed in loaded chunks");
                context.runOnClient(client -> {
                    if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                });
                world.getServer().runCommand("tp @p 0.0 104.0 -16.0 0 14");
                context.waitTicks(80);
                world.getConnection().waitForChunksRender(false);
                Map<String, Object> camera = context.computeOnClient(client -> {
                    Map<String, Object> pose = new LinkedHashMap<>();
                    pose.put("x", client.player.getX()); pose.put("y", client.player.getY()); pose.put("z", client.player.getZ());
                    pose.put("spectator", client.player.isSpectator());
                    return pose;
                });
                report.put("camera", camera);
                require(Math.abs((double) camera.get("x")) < .1 && Math.abs((double) camera.get("y") - 104) < .1
                                && Math.abs((double) camera.get("z") + 16) < .1 && Boolean.TRUE.equals(camera.get("spectator")),
                        "Native control camera did not retain its server-authoritative spectator pose");
                report.put("nativeTerrainMarkersVerified", true);
                report.put("shaderState", context.computeOnClient(client -> shaderState()));
                report.put("actualImprovedTransparency", context.computeOnClient(client -> client.options.improvedTransparency().get()));
                capture(context, output, "native-world-day");
                world.getServer().runCommand("time set 18000");
                context.waitTicks(40);
                capture(context, output, "native-world-night");
                // Do not freeze the server: normal close must complete before the status below.
            }
            report.put("worldClosedNormally", true);
            report.put("status", "world_render_control_completed_process_exit_required");
        } catch (Throwable failure) {
            report.put("status", "failed");
            report.put("failureType", failure.getClass().getSimpleName());
            throw new RuntimeException("Independent companion world control failed", failure);
        } finally {
            try { Files.writeString(output.resolve("control-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
            catch (Exception failure) { throw new RuntimeException("Cannot write independent control report", failure); }
        }
    }

    private static Map<String, Object> shaderState() {
        String requested = System.getProperty("overhead.compat.shaderPack", "");
        boolean present = FabricLoader.getInstance().isModLoaded("iris");
        if (!present) {
            require(requested.isEmpty(), "Requested shader requires Iris");
            return Map.of("irisPresent", false, "shaderPackInUse", false);
        }
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            boolean active = (boolean) apiClass.getMethod("isShaderPackInUse").invoke(api);
            boolean fallback = (boolean) iris.getMethod("isFallback").invoke(null);
            String pack = String.valueOf(iris.getMethod("getCurrentPackName").invoke(null));
            Object error = iris.getMethod("getStoredError").invoke(null);
            boolean errorPresent = error instanceof Optional<?> optional ? optional.isPresent() : error != null;
            require(!fallback && !errorPresent, "Iris entered fallback or reported a shader error");
            require(requested.isEmpty() ? !active : active && requested.equals(pack), "Requested and active shader states differ");
            return Map.of("irisPresent", true, "shaderPackInUse", active, "packName", pack,
                    "fallback", fallback, "storedErrorPresent", errorPresent);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot inspect Iris control state", failure);
        }
    }

    private void capture(ClientGameTestContext context, Path output, String name) throws Exception {
        Path image = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
        // Reject black/flat output as a startup positive control. Appearance still needs review.
        long lit = 0, different = 0;
        try (var stream = Files.newInputStream(image); NativeImage pixels = NativeImage.read(stream)) {
            require(pixels.getWidth() == 1920 && pixels.getHeight() == 1080, "Unexpected native control dimensions");
            int first = pixels.getPixel(0, 0) & 0xffffff;
            for (int y = 0; y < pixels.getHeight(); y += 4) for (int x = 0; x < pixels.getWidth(); x += 4) {
                int rgb = pixels.getPixel(x, y) & 0xffffff;
                if (rgb != 0) lit++;
                if (rgb != first) different++;
            }
        }
        require(lit >= 1000 && different >= 1000, "Native control framebuffer is black or flat");
        captures.add(Map.of("file", image.getFileName().toString(), "width", 1920, "height", 1080,
                "nonblackSampledPixels", lit, "varyingSampledPixels", different,
                "review", "native terrain, shader artifacts and LOD presence require visual review"));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
