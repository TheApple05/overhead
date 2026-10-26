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
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Native break-particle/TAA evidence in a disposable world; image differences are measurements, not bug assertions. */
public final class KappaBlockLightingFixture {
    private static final Logger LOGGER = LoggerFactory.getLogger("Overhead/KappaLightingQA");
    private static final BlockPos TARGET = new BlockPos(32, 80, 0);
    private static final int WIDTH = 1920, HEIGHT = 1080;
    private KappaBlockLightingFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        AtomicReference<SceneSnapshot> scenery = new AtomicReference<>(SceneSnapshot.empty(0));
        OverheadRenderer renderer = new OverheadRenderer(scenery::get);
        var report = new LinkedHashMap<String, Object>();
        var cases = new ArrayList<Map<String, Object>>();
        boolean savedHud = context.computeOnClient(client -> client.gui.hud.isHidden());
        ParticleStatus savedParticles = context.computeOnClient(client -> client.options.particles().get());
        report.put("status", "running"); report.put("cases", cases);
        report.put("method", "Normal survival client attack for short grass and the lower/upper halves of tall grass, each with the same visible Overhead bird/trail fixture off and on. Capture before, first available frame, and nominal client ticks 2/10/40, then after resource reload. Shader animation, TAA and frame counters run normally. Actual client-tick deltas and render matrices are recorded; image changes alone do not establish a lighting bug.");
        report.put("interpretation", "The reported symptom is a brief flash/flicker. Compare immediate and early frames in OFF and ON cases; grass debris, shadow changes, TAA history and ordinary animation can all change pixels. A completed fixture is evidence for review, not a visual compatibility pass.");
        Files.createDirectories(output);
        try {
            context.runOnClient(client -> {
                renderer.register();
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.particles().set(ParticleStatus.ALL);
                report.put("runtime", runtime(client));
            });
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("clear @p");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tp @p 32.5 80 -3.5 0 15");
            settle(context, world, 6);
            world.getConnection().waitForChunksRender(false);
            world.getServer().runCommand("fill 20 78 -12 44 79 16 minecraft:grass_block");
            world.getServer().runCommand("fill 20 80 -12 44 92 16 minecraft:air");
            world.getServer().runCommand("fill 35 79 -1 39 79 4 minecraft:white_concrete");
            world.getServer().runCommand("fill 27 84 1 30 85 6 minecraft:oak_leaves[persistent=true]");
            world.getServer().runCommand("fill 28 80 4 28 83 4 minecraft:oak_log");
            settle(context, world, 8);
            world.getConnection().waitForChunksRender(false);
            context.runOnClient(client -> {
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
                require(client.player.getMainHandItem().isEmpty(), "Lighting fixture requires empty-hand breaking");
            });
            world.getServer().runCommand("gamemode survival @p");
            world.getServer().runOnServer(server -> {
                for (var player : server.getPlayerList().getPlayers()) {
                    player.getAbilities().invulnerable = true;
                    player.onUpdateAbilities();
                    player.setHealth(player.getMaxHealth());
                    player.resetFallDistance();
                }
            });
            world.getServer().runCommand("tick unfreeze");
            context.waitTicks(8);

            List<String> grassCases = Boolean.getBoolean("overhead.qa.lightingTopOnly")
                    ? List.of("tall_grass_upper") : List.of("short_grass", "tall_grass_lower", "tall_grass_upper");
            report.put("selectedCases", grassCases);
            for (String grass : grassCases) for (boolean effects : new boolean[]{false, true}) {
                boolean tall = grass.startsWith("tall_grass");
                BlockPos breakTarget = grass.endsWith("upper") ? TARGET.above() : TARGET;
                String name = "kappa-" + grass + "-overhead-" + (effects ? "on" : "off");
                var test = new LinkedHashMap<String, Object>();
                var captures = new ArrayList<Map<String, Object>>();
                test.put("name", name); test.put("grass", grass); test.put("overheadFixtureEnabled", effects);
                test.put("captures", captures); cases.add(test);
                scenery.set(effects ? visibleFixture() : SceneSnapshot.empty(0));
                context.runOnClient(client -> { client.particleEngine.clearParticles(); client.gui.toastManager().clear(); });
                world.getServer().runCommand("fill 32 80 0 32 81 0 minecraft:air");
                world.getServer().runCommand("setblock 32 79 0 minecraft:grass_block");
                if (tall) {
                    world.getServer().runCommand("setblock 32 80 0 minecraft:tall_grass[half=lower]");
                    world.getServer().runCommand("setblock 32 81 0 minecraft:tall_grass[half=upper]");
                } else world.getServer().runCommand("setblock 32 80 0 minecraft:short_grass");
                world.getServer().runCommand("tp @p 32.5 80 -3.5 0 15");
                settle(context, world, 4);
                world.getConnection().waitForChunksRender(false);
                context.waitTicks(40); // Let the pack's temporal history settle after restoring grass.
                context.runOnClient(client -> {
                    require(client.player.isAlive(), "Lighting fixture player died before the break");
                    require(client.level.getBlockState(TARGET).is(tall ? Blocks.TALL_GRASS : Blocks.SHORT_GRASS),
                            "Grass setup did not reach the client");
                    if (tall) require(client.level.getBlockState(TARGET.above()).is(Blocks.TALL_GRASS),
                            "Tall-grass upper half is missing");
                    test.put("shaderBefore", runtime(client));
                    test.put("targetRegion", projectRegion(client, new Vec3(31.65, 79.9, -.35), new Vec3(33.35, 82.3, 1.35)));
                    test.put("referenceRegion", projectRegion(client, new Vec3(35.1, 79.95, -.8), new Vec3(38.9, 80.1, 3.8)));
                });
                Path before = capture(context, output, captures, name + "-before", -1, -1, test);
                long brokeAt = context.computeOnClient(client -> {
                    require(!client.player.getAbilities().instabuild, "Survival mode did not reach the client");
                    client.hitResult = new BlockHitResult(Vec3.atCenterOf(breakTarget), Direction.NORTH, breakTarget, false);
                    try {
                        var miss = Minecraft.class.getDeclaredField("missTime");
                        miss.setAccessible(true); miss.setInt(client, 0);
                        var attack = Minecraft.class.getDeclaredMethod("startAttack");
                        attack.setAccessible(true);
                        test.put("attackReturned", attack.invoke(client));
                    } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot invoke the normal client attack", error); }
                    test.put("stateImmediatelyAfterAttack", client.level.getBlockState(breakTarget).toString());
                    test.put("destroyProgress", String.valueOf(client.level.getBlockState(breakTarget).getDestroyProgress(client.player, client.level, breakTarget)));
                    require(client.level.getBlockState(breakTarget).isAir(), "Client did not predict grass removal: " + test.get("stateImmediatelyAfterAttack"));
                    LOGGER.info("Grass break: {} / Overhead {} / {}", grass, effects, OverheadRenderer.activeRenderPath());
                    return clientTicks(client);
                });
                Path immediate = capture(context, output, captures, name + "-immediate", 0, brokeAt, test);
                int peakParticles = particleCount(context);
                for (int targetTick : new int[]{2, 10, 40}) {
                    long now = context.computeOnClient(KappaBlockLightingFixture::clientTicks);
                    int remaining = (int) Math.max(0, targetTick - (now - brokeAt));
                    if (remaining > 0) context.waitTicks(remaining);
                    capture(context, output, captures, name + "-tick-" + targetTick, targetTick, brokeAt, test);
                    peakParticles = Math.max(peakParticles, particleCount(context));
                }
                settle(context, world, 2);
                world.getServer().waitFor(server -> server.overworld().getBlockState(TARGET).isAir(), 80);
                context.waitFor(client -> client.level.getBlockState(TARGET).isAir()
                        && (!tall || client.level.getBlockState(TARGET.above()).isAir()), 80);
                test.put("clientAndServerBreakConfirmed", true);
                test.put("peakObservedVanillaParticles", peakParticles);
                require(peakParticles > 0, "No ordinary vanilla break particles were observed; lighting test would be vacuous");
                var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
                context.waitFor(client -> reload.isDone(), 1200); reload.join();
                context.waitFor(client -> client.gui.overlay() == null, 200);
                context.waitTicks(40);
                Path reloaded = capture(context, output, captures, name + "-resource-reload", -1, brokeAt, test);
                test.put("beforeVersusImmediate", difference(before, immediate));
                test.put("immediateVersusAfterReload", difference(immediate, reloaded));
                test.put("shaderAfterReload", context.computeOnClient(KappaBlockLightingFixture::runtime));
                test.put("earlyParticleBloomCheck", checkEarlyParticleBloom(captures));
                test.put("status", "captured_requires_visual_review");
            }
            report.put("status", "captured_requires_visual_review");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed"); report.put("failure", failure.toString()); throw failure;
        } finally {
            scenery.set(SceneSnapshot.empty(0));
            try { context.runOnClient(client -> {
                renderer.close(); client.particleEngine.clearParticles();
                client.options.particles().set(savedParticles);
                if (client.gui.hud.isHidden() != savedHud) client.gui.hud.toggle();
            }); }
            finally { Files.writeString(output.resolve("kappa-block-lighting-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        }
    }

    private static SceneSnapshot visibleFixture() {
        Vec3d bird = new Vec3d(34.5, 82.7, 5);
        Vec3d left = new Vec3d(28, 83.8, 8), right = new Vec3d(37, 83.8, 8);
        return new SceneSnapshot(5, List.of(new SceneSnapshot.Bird(1, BirdType.GULL, bird, bird, .5f, 0, .1f, .2f, 1.2f, 1)),
                List.of(new SceneSnapshot.Trail(2, List.of(new SceneSnapshot.Segment(left, left, .22f, .8f, .1f),
                        new SceneSnapshot.Segment(right, right, .22f, .8f, .1f)))), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private static Path capture(ClientGameTestContext context, Path output, List<Map<String, Object>> captures,
                                String name, int requestedTick, long breakTick, Map<String, Object> test) throws Exception {
        // No wait here: immediate capture must be the first frame the native harness can obtain.
        // Screenshot capture itself can advance frames/ticks; report its actual timing explicitly.
        long before = context.computeOnClient(KappaBlockLightingFixture::clientTicks);
        Path path = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(WIDTH, HEIGHT).withDeltaTicks(0));
        var data = new LinkedHashMap<String, Object>();
        data.put("name", name); data.put("path", path.toString()); data.put("nominalTicksAfterBreak", requestedTick);
        data.put("clientTicksBeforeCapture", before);
        data.put("actualTicksAfterBreakBeforeCapture", breakTick < 0 ? -1 : before - breakTick);
        context.runOnClient(client -> {
            data.put("clientTicksAfterCapture", clientTicks(client)); data.put("vanillaParticleCount", client.particleEngine.countParticles());
            data.put("renderState", renderState(client));
        });
        data.put("targetLuminance", luminance(path, (int[]) test.get("targetRegion")));
        data.put("referenceLuminance", luminance(path, (int[]) test.get("referenceRegion")));
        captures.add(data);
        LOGGER.info("Captured {} at actual tick delta {} using {}", name, data.get("actualTicksAfterBreakBeforeCapture"), OverheadRenderer.activeRenderPath());
        return path;
    }

    private static Map<String, Object> runtime(Minecraft client) {
        var values = new LinkedHashMap<String, Object>();
        for (String id : List.of("overhead", "fabricloader", "fabric-api", "iris", "sodium", "voxy", "distanthorizons"))
            values.put(id, FabricLoader.getInstance().getModContainer(id).map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
        values.put("overheadCodeSource", String.valueOf(OverheadRenderer.class.getProtectionDomain().getCodeSource().getLocation()));
        values.put("overheadRenderPath", OverheadRenderer.activeRenderPath());
        values.put("shaderAnimation", "normal; qaLighting must bypass FixedIrisTimerMixin");
        try {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            Class<?> apiType = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object api = apiType.getMethod("getInstance").invoke(null);
            boolean active = (boolean) apiType.getMethod("isShaderPackInUse").invoke(api);
            String pack = String.valueOf(iris.getMethod("getCurrentPackName").invoke(null));
            boolean fallback = (boolean) iris.getMethod("isFallback").invoke(null);
            values.put("shaderPack", pack); values.put("shaderActive", active); values.put("fallback", fallback);
            values.put("storedError", String.valueOf(iris.getMethod("getStoredError").invoke(null)));
            values.put("reverseZ", apiType.getMethod("isReverseZDuringShaders").invoke(api));
            values.put("shadowPass", apiType.getMethod("isRenderingShadowPass").invoke(api));
            Object manager = iris.getMethod("getPipelineManager").invoke(null);
            Object pipeline = manager.getClass().getMethod("getPipelineNullable").invoke(manager);
            values.put("shaderPipelineClass", pipeline == null ? "none" : pipeline.getClass().getName());
            values.put("pipelineReloadVersion", manager.getClass().getMethod("getVersionCounterForSodiumShaderReload").invoke(manager));
            require(active && !fallback && pack.toLowerCase(Locale.ROOT).contains("kappa"), "The lighting fixture requires the actual Kappa shader pipeline");
            String requested = System.getProperty("overhead.qa.shaderPack", "");
            require(requested.isEmpty() || requested.equals(pack), "Requested and active shader packs differ");
            Path shader = ((Path) iris.getMethod("getShaderpacksDirectory").invoke(null)).resolve(pack);
            if (Files.isRegularFile(shader)) {
                values.put("shaderFileBytes", Files.size(shader));
                values.put("shaderSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(shader))));
            }
        } catch (ReflectiveOperationException | java.io.IOException | java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Cannot inspect the exact Kappa shader runtime", failure);
        }
        values.put("renderState", renderState(client));
        return values;
    }

    private static Map<String, Object> renderState(Minecraft client) {
        var camera = client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        var values = new LinkedHashMap<String, Object>();
        values.put("depthFar", camera.depthFar); values.put("skyFogEnd", camera.fogData.skyEnd);
        values.put("environmentalFogEnd", camera.fogData.environmentalEnd);
        values.put("projection", camera.projectionMatrix.get(new float[16]));
        values.put("viewRotation", camera.viewRotationMatrix.get(new float[16]));
        values.put("position", List.of(camera.pos.x(), camera.pos.y(), camera.pos.z()));
        values.put("overheadRenderPath", OverheadRenderer.activeRenderPath());
        return values;
    }

    private static long clientTicks(Minecraft client) {
        try { Field ticks = Minecraft.class.getDeclaredField("clientTickCount"); ticks.setAccessible(true); return ticks.getLong(client); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Cannot measure capture timing", failure); }
    }
    private static int particleCount(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            var matcher = java.util.regex.Pattern.compile("\\d+").matcher(client.particleEngine.countParticles());
            int total = 0;
            // The final T value is the total; preceding fields are per-render-type counts.
            while (matcher.find()) total = Integer.parseInt(matcher.group());
            return total;
        });
    }
    private static Map<String, Object> checkEarlyParticleBloom(List<Map<String, Object>> captures) {
        var baseline = (Map<?, ?>) captures.getFirst().get("targetLuminance");
        double baselineBright = ((Number) baseline.get("brightPixels")).doubleValue();
        double peakFraction = 0;
        for (var capture : captures) {
            int nominal = ((Number) capture.get("nominalTicksAfterBreak")).intValue();
            if (nominal != 0 && nominal != 2 && nominal != 10) continue;
            var target = (Map<?, ?>) capture.get("targetLuminance");
            double fraction = Math.max(0, ((Number) target.get("brightPixels")).doubleValue() - baselineBright)
                    / Math.max(1, ((Number) target.get("pixels")).doubleValue());
            peakFraction = Math.max(peakFraction, fraction);
        }
        // This fixed daytime fixture has dark green debris and no bright light source
        // in the target crop. Subtract pre-break bright pixels because the pack's moving
        // sun flare can enter the crop. The reproduced bug saturated over 40% of it.
        require(peakFraction < .02, "Grass debris produced an early white bloom burst: " + peakFraction);
        return Map.of("status", "passed", "peakAddedTargetFractionAbove235", peakFraction,
                "maximumAllowedFraction", .02, "scope", "fixed Kappa 5.3 daytime grass fixture only");
    }
    private static int[] projectRegion(Minecraft client, Vec3 min, Vec3 max) {
        double x0 = WIDTH - 1, y0 = HEIGHT - 1, x1 = 0, y1 = 0;
        for (double x : new double[]{min.x, max.x}) for (double y : new double[]{min.y, max.y}) for (double z : new double[]{min.z, max.z}) {
            Vec3 screen = client.gameRenderer.projectPointToScreen(new Vec3(x, y, z));
            double sx = (screen.x + 1) * WIDTH * .5, sy = (1 - screen.y) * HEIGHT * .5;
            x0 = Math.min(x0, sx); y0 = Math.min(y0, sy); x1 = Math.max(x1, sx); y1 = Math.max(y1, sy);
        }
        return new int[]{Math.clamp((int) x0, 0, WIDTH - 1), Math.clamp((int) y0, 0, HEIGHT - 1),
                Math.clamp((int) Math.ceil(x1), 0, WIDTH - 1), Math.clamp((int) Math.ceil(y1), 0, HEIGHT - 1)};
    }
    private static Map<String, Object> luminance(Path path, int[] region) throws Exception {
        double sum = 0, square = 0; long count = 0, bright = 0;
        try (NativeImage pixels = NativeImage.read(Files.newInputStream(path))) {
            for (int y = region[1]; y <= region[3]; y++) for (int x = region[0]; x <= region[2]; x++) {
                int c = pixels.getPixel(x, y);
                double light = .2126 * ((c >> 16) & 255) + .7152 * ((c >> 8) & 255) + .0722 * (c & 255);
                sum += light; square += light * light; count++; if (light > 235) bright++;
            }
        }
        return Map.of("pixels", count, "mean", sum / Math.max(1, count), "standardDeviation",
                Math.sqrt(Math.max(0, square / Math.max(1, count) - Math.pow(sum / Math.max(1, count), 2))), "brightPixels", bright);
    }
    private static Map<String, Object> difference(Path first, Path second) throws Exception {
        long changed = 0; double sum = 0;
        try (NativeImage a = NativeImage.read(Files.newInputStream(first)); NativeImage b = NativeImage.read(Files.newInputStream(second))) {
            for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
                int ca = a.getPixel(x, y), cb = b.getPixel(x, y);
                int delta = Math.abs((ca & 255) - (cb & 255)) + Math.abs(((ca >> 8) & 255) - ((cb >> 8) & 255))
                        + Math.abs(((ca >> 16) & 255) - ((cb >> 16) & 255));
                if (delta > 24) changed++; sum += delta;
            }
        }
        return Map.of("changedPixels", changed, "meanAbsoluteRgbDelta", sum / (WIDTH * HEIGHT), "assertedAsBug", false);
    }
    private static void settle(ClientGameTestContext context, TestSingleplayerContext world, int ticks) {
        world.getServer().runCommand("tick unfreeze"); context.waitTicks(ticks + 6);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
