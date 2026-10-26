package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loaded-water eligibility and collision checks, confined to the native test's disposable world. */
public final class LargeWaterWaveFixture {
    private static final SceneSettings BASE = new SceneSettings(false, false, false, false,
            2, 0, 0, 0, 0, SceneSettings.Performance.HIGH);
    // Shore foam is the only enabled effect, so every emitted quad belongs to this test's waves.
    private static final ExpandedSettings FOAM_ONLY = new ExpandedSettings(false, false, false,
            false, false, false, false, false, false, false, true, false, false, false, false, false, 0);
    private static final Vec3d WIND = new Vec3d(.7, 0, .25);

    private LargeWaterWaveFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        EnvironmentEffects effects = new EnvironmentEffects();
        OverheadRenderer renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0));
        renderer.setEnvironmentSupplier(effects::snapshot);
        boolean hudWasHidden = context.computeOnClient(client -> client.gui.hud.isHidden());
        var report = new LinkedHashMap<String, Object>();
        var stages = new ArrayList<Map<String, Object>>();
        var captures = new ArrayList<Map<String, Object>>();
        report.put("status", "running");
        report.put("stages", stages);
        report.put("captures", captures);
        report.put("eligibility", "Connected 28-block offshore fetch and 24-block sampled lateral span; 48 already-loaded surface probes.");
        report.put("method", "Only shore foam enabled; accelerated production simulation in a disposable loaded world. Triangle/solid-box intersections are checked each tick. Native screenshots require visual review; no frame-time or natural-terrain claim.");
        Files.createDirectories(output);
        try {
            context.runOnClient(client -> {
                renderer.register();
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            });
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("clear @p");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("weather clear");
            resetTerrain(context, world);
            context.runOnClient(client -> {
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
            });

            world.getServer().runCommand("fill 68 78 -4 76 79 4 minecraft:water");
            settle(context, world, 6);
            restart(context, effects);
            Stats small = new Stats("9x9 pool", 9, 9);
            stages.add(small.values);
            advance(context, effects, 720, small, List.of(), false);
            require(small.peakWaves == 0 && small.peakQuads == 0, "Small pool generated waves or foam");
            small.values.put("assertion", "zero waves and zero foam quads throughout 720 ticks");
            capture(context, renderer, effects, output, captures, "waves-small-pool-none", null);

            resetTerrain(context, world);
            world.getServer().runCommand("fill 68 78 -1 115 79 1 minecraft:water");
            settle(context, world, 6);
            restart(context, effects);
            Stats channel = new Stats("48x3 channel", 48, 3);
            stages.add(channel.values);
            advance(context, effects, 720, channel, List.of(), false);
            require(channel.peakWaves == 0 && channel.peakQuads == 0, "Narrow channel generated waves or foam");
            channel.values.put("assertion", "zero waves and zero foam quads throughout 720 ticks");
            capture(context, renderer, effects, output, captures, "waves-narrow-channel-none", null);

            resetTerrain(context, world);
            fillLake(context, world);
            restart(context, effects);
            Stats lake = new Stats("48x48 lake", 48, 48);
            stages.add(lake.values);
            advance(context, effects, 720, lake, List.of(), true);
            require(lake.peakWaves > 0 && lake.peakQuads > 0, "Large lake produced no visible wave geometry");
            lake.values.put("assertion", "waves and foam present; greater geometry than both negative fixtures");
            capture(context, renderer, effects, output, captures, "waves-large-lake-open", null);

            // Put an obstacle inside an actual visible crest rather than hoping a random wave hits it.
            BlockPos pillar = context.computeOnClient(client -> closestCrestColumn(effects, observed(client).camera()));
            report.put("beforePillar", context.computeOnClient(client -> Map.of("waves", effects.activeWaves(), "quads", effects.snapshot().size())));
            world.getServer().runCommand("fill " + pillar.getX() + " 78 " + pillar.getZ() + " "
                    + pillar.getX() + " 82 " + pillar.getZ() + " minecraft:stone");
            settle(context, world, 4);
            Box pillarBox = new Box(pillar.getX(), 78, pillar.getZ(), pillar.getX() + 1, 83, pillar.getZ() + 1);
            Stats pillarStage = new Stats("pillar intersects existing crest", 48, 48);
            pillarStage.values.put("pillar", pillar.toShortString());
            stages.add(pillarStage.values);
            advance(context, effects, 90, pillarStage, List.of(pillarBox), false);
            require(pillarStage.testedTriangles > 0, "Pillar collision check had no remaining visible geometry to inspect");
            pillarStage.values.put("assertion", "no emitted triangle penetrated the solid pillar");
            capture(context, renderer, effects, output, captures, "waves-pillar-collision", new Vec3d(pillar.getX() + .5, 80, pillar.getZ() + .5));

            Stats beforeDam = new Stats("visible waves before dam placement", 48, 48);
            stages.add(beforeDam.values);
            advance(context, effects, 720, beforeDam, List.of(pillarBox), true);
            BlockPos damOpening = context.computeOnClient(client -> closestCrestColumn(effects, observed(client).camera()));
            report.put("beforeDam", context.computeOnClient(client -> Map.of("waves", effects.activeWaves(), "quads", effects.snapshot().size())));
            capture(context, renderer, effects, output, captures, "waves-before-dam", null);
            int damX = damOpening.getX(), damZ = damOpening.getZ();
            Box dam = new Box(damX, 78, damZ - 12, damX + 1, 83, damZ + 13);
            world.getServer().runCommand("fill " + damX + " 78 " + (damZ - 12) + " "
                    + damX + " 82 " + (damZ + 12) + " minecraft:stone");
            settle(context, world, 4);
            Stats damStage = new Stats("25-block dam", 48, 48);
            stages.add(damStage.values);
            damStage.values.put("dam", dam.toString());
            advance(context, effects, 240, damStage, List.of(pillarBox, dam), false);
            require(pillarStage.peakBreaking > 0 || damStage.peakBreaking > 0,
                    "Neither obstacle caused an existing wave section to break");
            damStage.values.put("assertion", "no emitted triangle penetrated dam or pillar; breaking sections observed");
            capture(context, renderer, effects, output, captures, "waves-dam-collision", new Vec3d(damX + .5, 80, damZ + .5));

            // Break a water-level dam block through the client's normal creative interaction.
            // Incoming water may replace air immediately; server confirmation therefore rejects stone,
            // while the client prediction is checked as air before the server has processed the packet.
            world.getServer().runCommand("tp @p " + (damX - 1.5) + " 81 " + (damZ + .5) + " -90 30");
            settle(context, world, 4);
            context.runOnClient(client -> {
                require(client.level.getBlockState(damOpening).is(Blocks.STONE), "Dam break target was not stone");
                require(client.gameMode.startDestroyBlock(damOpening, Direction.UP), "Client rejected dam block break");
                require(client.level.getBlockState(damOpening).isAir(), "Client did not predict the dam break");
            });
            settle(context, world, 8);
            world.getServer().waitFor(server -> !server.overworld().getBlockState(damOpening).is(Blocks.STONE), 80);
            context.waitFor(client -> client.level != null && !client.level.getBlockState(damOpening).is(Blocks.STONE), 80);
            report.put("clientDamBreak", Map.of("position", damOpening.toShortString(), "clientPredictedAir", true,
                    "serverConfirmedRemoval", true,
                    "clientStateAfterSynchronization", context.computeOnClient(client -> client.level.getBlockState(damOpening).toString())));
            var remainingSolids = new ArrayList<>(List.of(
                    new Box(damX, 78, damZ - 12, damX + 1, 83, damZ), new Box(damX, 78, damZ + 1, damX + 1, 83, damZ + 13),
                    new Box(damX, 78, damZ, damX + 1, 79, damZ + 1), new Box(damX, 80, damZ, damX + 1, 83, damZ + 1)));
            if (pillar.getX() != damX || pillar.getZ() != damZ) remainingSolids.add(pillarBox);
            Stats brokenDam = new Stats("client-broken dam opening", 48, 48);
            stages.add(brokenDam.values);
            advance(context, effects, 120, brokenDam, remainingSolids, false);
            brokenDam.values.put("assertion", "bounded finite geometry; no triangles through the remaining solid barrier");
            capture(context, renderer, effects, output, captures, "waves-dam-after-client-break", new Vec3d(damX + .5, 79.8, damZ + .5));

            world.getServer().runCommand("fill 66 77 -27 118 82 26 minecraft:air");
            settle(context, world, 6);
            context.runOnClient(client -> require(client.level.getBlockState(new BlockPos(90, 79, 0)).isAir(), "Lake drain did not reach the client"));
            Stats drained = new Stats("drained lake", 48, 48);
            stages.add(drained.values);
            advance(context, effects, 720, drained, List.of(), false);
            context.runOnClient(client -> require(effects.activeWaves() == 0 && effects.snapshot().isEmpty(),
                    "Drained lake retained active waves or visible foam after 720 ticks"));
            drained.values.put("assertion", "zero active waves and zero quads after cache and lifetime expiry");
            capture(context, renderer, effects, output, captures, "waves-large-lake-drained", null);

            // Reuse the manager: restoration must recover from cached ineligible-water results.
            resetTerrain(context, world);
            fillLake(context, world);
            Stats restored = new Stats("restored lake", 48, 48);
            stages.add(restored.values);
            advance(context, effects, 720, restored, List.of(), true);
            require(restored.peakWaves > 0 && restored.peakQuads > 0, "Restored lake did not resume waves");
            restored.values.put("assertion", "wave geometry resumed without clearing the manager");
            capture(context, renderer, effects, output, captures, "waves-large-lake-restored", null);
            context.runOnClient(client -> {
                effects.clear();
                require(effects.activeWaves() == 0 && effects.breakingWaveSections() == 0
                        && effects.snapshot().isEmpty() && effects.activeParticles() == 0, "Lifecycle clear retained effects");
            });
            report.put("lifecycleClear", "zero waves, breaking sections, quads and owned particles");
            report.put("status", "passed");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed");
            report.put("failure", failure.toString());
            throw failure;
        } finally {
            try { context.runOnClient(client -> {
                effects.clear(); renderer.close();
                if (client.gui.hud.isHidden() != hudWasHidden) client.gui.hud.toggle();
            }); }
            finally {
                Files.writeString(output.resolve("wave-report.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        }
    }

    private static void resetTerrain(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("fill 60 77 -27 118 79 26 minecraft:stone");
        world.getServer().runCommand("fill 60 80 -27 118 88 26 minecraft:air");
        world.getServer().runCommand("tp @p 64.5 80 0.5 -90 12");
        settle(context, world, 6);
        world.getConnection().waitForChunksRender(false);
    }

    private static void fillLake(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("fill 68 78 -24 115 79 23 minecraft:water");
        settle(context, world, 6);
        world.getConnection().waitForChunksRender(false);
        context.runOnClient(client -> {
            for (BlockPos corner : List.of(new BlockPos(68, 79, -24), new BlockPos(115, 79, 23))) {
                require(client.level.hasChunkAt(corner), "Large-body probes would reach an unloaded corner");
                require(client.level.getBlockState(corner).is(Blocks.WATER)
                        && client.level.getFluidState(corner).isSource(), "Lake corner is not loaded source water");
            }
        });
    }

    private static void restart(ClientGameTestContext context, EnvironmentEffects effects) {
        context.runOnClient(client -> {
            effects.clear();
            effects.preview("waves", client, observed(client), BASE, FOAM_ONLY);
        });
    }

    private static void advance(ClientGameTestContext context, EnvironmentEffects effects, int maximumTicks,
                                Stats stats, List<Box> solids, boolean stopWhenVisible) {
        context.runOnClient(client -> {
            for (int i = 0; i < maximumTicks; i++) {
                effects.tick(client, observed(client), BASE, FOAM_ONLY, WIND);
                stats.record(effects);
                require(effects.lastBlockReads() <= 576 && effects.activeWaves() <= 12
                        && effects.snapshot().size() <= EnvironmentEffects.MAX_QUADS && effects.activeParticles() == 0,
                        "Wave fixture exceeded a cap or spawned an unrelated particle");
                for (AmbientQuad quad : effects.snapshot()) {
                    require(quad.a().isFinite() && quad.b().isFinite() && quad.c().isFinite() && quad.d().isFinite(),
                            "Wave geometry contains non-finite coordinates");
                    for (Box box : solids) {
                        stats.testedTriangles += 2;
                        require(!intersects(quad.a(), quad.b(), quad.c(), box)
                                        && !intersects(quad.a(), quad.c(), quad.d(), box),
                                "Wave triangle penetrated solid obstacle in " + stats.name + ": " + box);
                    }
                }
                stats.publish();
                // Arrival envelopes initially emit barely transparent quads. Wait for a real
                // visible crest before a positive framebuffer control or obstacle placement.
                if (stopWhenVisible && effects.activeWaves() > 0
                        && effects.snapshot().stream().anyMatch(quad -> ((quad.argb() >>> 24) & 255) >= 48)) return;
            }
        });
        context.waitTicks(3);
    }

    private static BlockPos closestCrestColumn(EnvironmentEffects effects, Vec3d camera) {
        require(effects.activeWaves() > 0, "No active wave is available before obstacle placement");
        Vec3d closest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (AmbientQuad quad : effects.snapshot()) {
            Vec3d center = quad.a().add(quad.b()).add(quad.c()).add(quad.d()).multiply(.25);
            if (center.distanceTo(camera) < distance) { closest = center; distance = center.distanceTo(camera); }
        }
        require(closest != null, "No visible crest is available for the collision fixture");
        return BlockPos.containing(closest.x(), 79, closest.z());
    }

    /** Triangle/AABB separating-axis test, with a tiny inset so touching a face is allowed. */
    private static boolean intersects(Vec3d a, Vec3d b, Vec3d c, Box box) {
        Vec3d center = new Vec3d((box.x0 + box.x1) * .5, (box.y0 + box.y1) * .5, (box.z0 + box.z1) * .5);
        Vec3d half = new Vec3d((box.x1 - box.x0) * .5 - .00001,
                (box.y1 - box.y0) * .5 - .00001, (box.z1 - box.z0) * .5 - .00001);
        Vec3d[] v = {a.subtract(center), b.subtract(center), c.subtract(center)};
        Vec3d[] edge = {v[1].subtract(v[0]), v[2].subtract(v[1]), v[0].subtract(v[2])};
        Vec3d[] cardinal = {new Vec3d(1, 0, 0), new Vec3d(0, 1, 0), new Vec3d(0, 0, 1)};
        for (Vec3d axis : cardinal) if (separated(v, half, axis)) return false;
        if (separated(v, half, cross(edge[0], edge[1]))) return false;
        for (Vec3d e : edge) for (Vec3d axis : cardinal) if (separated(v, half, cross(e, axis))) return false;
        return true;
    }

    private static boolean separated(Vec3d[] vertices, Vec3d half, Vec3d axis) {
        if (axis.lengthSquared() < 1e-18) return false;
        double a = dot(vertices[0], axis), b = dot(vertices[1], axis), c = dot(vertices[2], axis);
        double radius = half.x() * Math.abs(axis.x()) + half.y() * Math.abs(axis.y()) + half.z() * Math.abs(axis.z());
        return Math.min(a, Math.min(b, c)) > radius || Math.max(a, Math.max(b, c)) < -radius;
    }

    private static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x());
    }

    private static double dot(Vec3d a, Vec3d b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }
    private record Box(double x0, double y0, double z0, double x1, double y1, double z1) { }

    private static final class Stats {
        final String name;
        final Map<String, Object> values = new LinkedHashMap<>();
        int ticks, peakQuads, peakWaves, peakBreaking, peakReads;
        long testedTriangles;
        Stats(String name, int width, int depth) {
            this.name = name;
            values.put("name", name); values.put("waterWidth", width); values.put("waterDepthHorizontal", depth);
        }
        void record(EnvironmentEffects effects) {
            ticks++;
            peakQuads = Math.max(peakQuads, effects.snapshot().size());
            peakWaves = Math.max(peakWaves, effects.activeWaves());
            peakBreaking = Math.max(peakBreaking, effects.breakingWaveSections());
            peakReads = Math.max(peakReads, effects.lastBlockReads());
            publish();
        }
        void publish() {
            values.put("simulatedTicks", ticks); values.put("peakQuads", peakQuads); values.put("peakWaves", peakWaves);
            values.put("peakBreakingSections", peakBreaking); values.put("peakBlockReads", peakReads);
            values.put("triangleObstacleChecks", testedTriangles);
        }
    }

    private static Observation observed(Minecraft client) {
        Observation observation = OverheadClient.observe(client);
        require(observation != null, "Wave fixture camera has no loaded-world observation");
        return observation;
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext world, int ticks) {
        world.getServer().runCommand("tick step " + ticks);
        context.waitTicks(ticks + 6);
    }

    private static void capture(ClientGameTestContext context, OverheadRenderer renderer, EnvironmentEffects effects, Path output,
                                ArrayList<Map<String, Object>> captures, String name, Vec3d obstacle) throws Exception {
        context.runOnClient(client -> client.gui.toastManager().clear());
        Vec3d target = context.computeOnClient(client -> {
            Vec3d selected = obstacle;
            double bestScore = Double.NEGATIVE_INFINITY;
            if (selected == null) for (AmbientQuad quad : effects.snapshot()) {
                Vec3d center = quad.a().add(quad.b()).add(quad.c()).add(quad.d()).multiply(.25);
                double score = ((quad.argb() >>> 24) & 255) / (8 + center.distanceTo(observed(client).camera()));
                if (score > bestScore) { bestScore = score; selected = center; }
            }
            if (selected == null) selected = new Vec3d(80, 79.9, .5);
            var eye = client.player.getEyePosition();
            double dx = selected.x() - eye.x, dy = selected.y() - eye.y, dz = selected.z() - eye.z;
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            return selected;
        });
        context.runOnClient(client -> renderer.setEnvironmentSupplier(List::of));
        context.waitTicks(6);
        Path before = screenshot(context, output, name + "-control-before");
        context.runOnClient(client -> renderer.setEnvironmentSupplier(effects::snapshot));
        context.waitTicks(6);
        Path rendered = screenshot(context, output, name);
        context.runOnClient(client -> renderer.setEnvironmentSupplier(List::of));
        context.waitTicks(6);
        Path after = screenshot(context, output, name + "-control-after");
        context.runOnClient(client -> renderer.setEnvironmentSupplier(effects::snapshot));
        long changed = changedPixels(before, rendered, after);
        var capture = new LinkedHashMap<String, Object>();
        capture.put("name", name);
        capture.put("screenshot", rendered.toString());
        capture.put("controlBefore", before.toString());
        capture.put("controlAfter", after.toString());
        capture.put("aimTarget", target);
        capture.put("nativeChangedPixelsAgainstBothControls", changed);
        context.runOnClient(client -> {
            capture.put("quads", effects.snapshot().size()); capture.put("waves", effects.activeWaves());
            capture.put("breakingSections", effects.breakingWaveSections());
        });
        captures.add(capture);
        boolean shader = !System.getProperty("overhead.qa.shaderPack", "").isEmpty();
        boolean positiveControl = name.equals("waves-large-lake-open") || name.equals("waves-large-lake-restored") || name.equals("waves-before-dam");
        if (positiveControl && !shader) require(changed >= 8, "Visible wave fixture changed fewer than 8 native pixels: " + name + " (" + changed + ")");
        capture.put("pixelAssertion", positiveControl && !shader ? "at least 8 pixels differ from both effects-off controls; visual review still required"
                : "measured only; collision stages may occlude foam and temporal shader output needs visual review");
    }

    private static Path screenshot(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
    }

    private static long changedPixels(Path before, Path rendered, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before));
             NativeImage b = NativeImage.read(Files.newInputStream(rendered));
             NativeImage c = NativeImage.read(Files.newInputStream(after))) {
            require(a.getWidth() == b.getWidth() && a.getWidth() == c.getWidth()
                    && a.getHeight() == b.getHeight() && a.getHeight() == c.getHeight(), "Wave capture dimensions changed");
            long changed = 0;
            for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
                int center = b.getPixel(x, y);
                int first = a.getPixel(x, y), last = c.getPixel(x, y);
                // Animated blue water can change many pixels between controls. Count the
                // neutral foam's added red/green brightness, not arbitrary water animation.
                int red = center >>> 16 & 255, green = center >>> 8 & 255;
                if (colorDifference(first, center) > 24 && colorDifference(last, center) > 24
                        && red >= Math.max(first >>> 16 & 255, last >>> 16 & 255) + 12
                        && green >= Math.max(first >>> 8 & 255, last >>> 8 & 255) + 12) changed++;
            }
            return changed;
        }
    }

    private static int colorDifference(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) + Math.abs(((a >>> 8) & 255) - ((b >>> 8) & 255))
                + Math.abs(((a >>> 16) & 255) - ((b >>> 16) & 255));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
