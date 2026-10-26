package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Mutates only the disposable game-test world, using normal client interaction for block breaks. */
public final class EventMutationFixture {
    private static final BlockPos FOOT_SUPPORT = new BlockPos(64, 79, 0);
    private static final BlockPos BREAK_TARGET = new BlockPos(66, 80, 0);
    private static final BlockPos ROOF_CENTER = new BlockPos(64, 84, 0);
    private static final BlockPos WATER_PROBE = new BlockPos(70, 79, 0);
    private static final SceneSettings BASE = new SceneSettings(false, false, false, false,
            2, 0, 0, 0, 0, SceneSettings.Performance.HIGH);
    private static final ExpandedSettings FOOTPRINTS = new ExpandedSettings(false, false, false,
            false, false, false, false, false, false, false, false, false, true, false, false, false, 0);
    private static final ExpandedSettings WATER = new ExpandedSettings(false, false, false,
            false, false, false, false, false, false, true, true, false, false, false, false, false, 0);

    private EventMutationFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        EnvironmentEffects effects = new EnvironmentEffects();
        OverheadRenderer renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0));
        renderer.setEnvironmentSupplier(effects::snapshot);
        var report = new LinkedHashMap<String, Object>();
        var assertions = new ArrayList<Map<String, Object>>();
        var captures = new ArrayList<Map<String, Object>>();
        int[] peaks = new int[4]; // simulated ticks, block reads, quads, owned particles
        report.put("status", "running");
        report.put("assertions", assertions);
        report.put("captures", captures);
        report.put("method", "Disposable-world mutations; creative client startDestroyBlock followed by client and server state assertions. Environment ticks are accelerated, not a performance measurement.");
        Files.createDirectories(output);
        try {
            context.runOnClient(client -> renderer.register());
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("clear @p");
            world.getServer().runCommand("fill 50 77 -12 78 79 12 minecraft:stone");
            world.getServer().runCommand("fill 50 80 -12 78 95 12 minecraft:air");
            world.getServer().runCommand("fill 61 79 -3 67 79 3 minecraft:sand");
            world.getServer().runCommand("tp @p 64.5 80 0.5 -90 35");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("weather clear");
            settle(context, world, 8);
            world.getConnection().waitForChunksRender(false);
            context.runOnClient(client -> {
                require(client.player != null && client.player.getAbilities().instabuild, "Fixture player is not creative");
                require(client.player.getMainHandItem().isEmpty(), "Fixture must break blocks with an empty hand");
                require(client.level.getBlockState(FOOT_SUPPORT).is(Blocks.SAND), "Footprint support was not loaded");
                // Hold the creative player still when support disappears, so restoring sand
                // cannot create a fresh landing footprint and masquerade as the old mark.
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
                effects.preview("footprints", client, observed(client), BASE, FOOTPRINTS);
                checkBounds(effects, peaks);
                require(!effects.snapshot().isEmpty(), "Footprint preview did not create supported geometry");
            });
            capture(context, effects, output, captures, "events-footprint-before-break");

            breakFromClient(context, world, FOOT_SUPPORT, "sand footprint support", assertions);
            advance(context, effects, FOOTPRINTS, 4, peaks);
            context.runOnClient(client -> require(effects.snapshot().isEmpty(), "Footprint remained visible after its support block was broken"));
            assertions.add(Map.of("check", "removed footprint support", "result", "no remaining footprint quads"));
            capture(context, effects, output, captures, "events-footprint-after-break");

            world.getServer().runCommand("setblock 64 79 0 minecraft:sand");
            world.getServer().runCommand("tp @p 64.5 80 0.5 -90 18");
            settle(context, world, 6);
            advance(context, effects, FOOTPRINTS, 4, peaks);
            context.runOnClient(client -> require(effects.snapshot().isEmpty(), "Old footprint reappeared when sand was restored"));
            assertions.add(Map.of("check", "restored footprint support", "result", "old footprint did not return"));
            for (String block : new String[]{"minecraft:stone", "minecraft:glass",
                    "minecraft:oak_leaves[persistent=true]", "minecraft:campfire[lit=true]"}) {
                world.getServer().runCommand("setblock 66 80 0 " + block);
                settle(context, world, 3);
                breakFromClient(context, world, BREAK_TARGET, block, assertions);
                advance(context, effects, ExpandedSettings.defaults(), 6, peaks);
            }

            assertSky(context, true, "before roof placement", assertions);
            world.getServer().runCommand("fill 63 84 -1 65 84 1 minecraft:stone");
            settle(context, world, 4);
            assertSky(context, false, "after roof placement", assertions);
            capture(context, effects, output, captures, "events-roof-closed");
            breakFromClient(context, world, ROOF_CENTER, "roof center", assertions);
            assertSky(context, true, "after client breaks roof opening", assertions);
            capture(context, effects, output, captures, "events-roof-opening");
            world.getServer().runCommand("fill 63 84 -1 65 84 1 minecraft:air");

            // Replace the whole water/shore region so no remaining source can refill the drain.
            world.getServer().runCommand("fill 66 77 -27 118 79 26 minecraft:stone");
            world.getServer().runCommand("fill 68 78 -24 115 79 23 minecraft:water");
            settle(context, world, 6);
            assertSourceWater(context, true, "initial source-water pool", assertions);
            context.runOnClient(client -> {
                effects.clear();
                effects.preview("waves", client, observed(client), BASE, WATER);
            });
            int initialPeak = advance(context, effects, WATER, 320, peaks);
            report.put("initialShorePeakQuads", initialPeak);
            require(initialPeak > 0, "The initial shoreline produced no geometry; mutation test would be vacuous");
            capture(context, effects, output, captures, "events-water-before-drain");

            world.getServer().runCommand("fill 66 77 -27 118 79 26 minecraft:air");
            settle(context, world, 6);
            assertSourceWater(context, false, "removed water and shore", assertions);
            advance(context, effects, WATER, 320, peaks);
            context.runOnClient(client -> require(effects.snapshot().isEmpty(), "Water/shore geometry survived the drained fixture and full wave lifetime"));
            assertions.add(Map.of("check", "drained shoreline", "result", "no remaining water/shore quads after 320 ticks"));
            capture(context, effects, output, captures, "events-water-after-drain");

            world.getServer().runCommand("fill 66 77 -27 118 79 26 minecraft:stone");
            world.getServer().runCommand("fill 68 78 -24 115 79 23 minecraft:water");
            settle(context, world, 6);
            assertSourceWater(context, true, "restored source-water pool", assertions);
            int restoredPeak = advance(context, effects, WATER, 320, peaks);
            report.put("restoredShorePeakQuads", restoredPeak);
            require(restoredPeak > 0, "Restored water did not resume shoreline geometry");
            assertions.add(Map.of("check", "restored shoreline", "result", "geometry resumed", "peakQuads", restoredPeak));
            capture(context, effects, output, captures, "events-water-restored");

            context.runOnClient(client -> {
                effects.clear();
                require(effects.snapshot().isEmpty() && effects.activeParticles() == 0,
                        "Environment lifecycle clear retained geometry or owned particles");
            });
            assertions.add(Map.of("check", "lifecycle clear", "result", "zero quads and zero owned particles"));
            report.put("status", "passed");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed");
            report.put("failure", failure.toString());
            throw failure;
        } finally {
            report.put("bounds", Map.of("simulatedTicks", peaks[0], "peakBlockReads", peaks[1],
                    "blockReadCap", 576, "peakQuads", peaks[2], "quadCap", EnvironmentEffects.MAX_QUADS,
                    "peakOwnedParticles", peaks[3], "ownedParticleCap", 128));
            try { context.runOnClient(client -> { effects.clear(); renderer.close(); }); }
            finally {
                Files.writeString(output.resolve("event-report.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        }
    }

    private static void breakFromClient(ClientGameTestContext context, TestSingleplayerContext world,
                                        BlockPos position, String description, ArrayList<Map<String, Object>> assertions) {
        context.runOnClient(client -> {
            require(client.level != null && client.gameMode != null && client.player != null, "Client is not in the fixture world");
            require(!client.level.getBlockState(position).isAir(), "Break target was already air: " + description);
            require(client.gameMode.startDestroyBlock(position, Direction.UP), "Client rejected break: " + description);
            require(client.level.getBlockState(position).isAir(), "Client did not predict the creative break: " + description);
        });
        settle(context, world, 6);
        world.getServer().waitFor(server -> server.overworld().getBlockState(position).isAir(), 80);
        context.waitFor(client -> client.level != null && client.level.getBlockState(position).isAir(), 80);
        assertions.add(Map.of("check", "client block break", "block", description,
                "position", position.toShortString(), "clientPredictedAir", true, "serverConfirmedAir", true));
    }

    private static void assertSky(ClientGameTestContext context, boolean expected, String stage,
                                  ArrayList<Map<String, Object>> assertions) {
        context.waitFor(client -> {
            Observation observation = OverheadClient.observe(client);
            return observation != null && observation.openSky() == expected;
        }, 80);
        assertions.add(Map.of("check", "openSky", "stage", stage, "expected", expected, "observed", expected));
    }

    private static void assertSourceWater(ClientGameTestContext context, boolean expected, String stage,
                                          ArrayList<Map<String, Object>> assertions) {
        context.runOnClient(client -> {
            var state = client.level.getBlockState(WATER_PROBE);
            require(expected ? state.is(Blocks.WATER) && state.getFluidState().isSource() : state.isAir(),
                    "Water mutation was not received by the client: " + stage);
        });
        assertions.add(Map.of("check", "water block mutation", "stage", stage,
                "position", WATER_PROBE.toShortString(), "expected", expected ? "source water" : "air"));
    }

    private static int advance(ClientGameTestContext context, EnvironmentEffects effects,
                               ExpandedSettings options, int ticks, int[] peaks) {
        int peak = context.computeOnClient(client -> {
            int localPeak = 0;
            for (int i = 0; i < ticks; i++) {
                effects.tick(client, observed(client), BASE, options, new Vec3d(.7, 0, .25));
                peaks[0]++;
                checkBounds(effects, peaks);
                localPeak = Math.max(localPeak, effects.snapshot().size());
            }
            return localPeak;
        });
        context.waitTicks(3);
        return peak;
    }

    private static void checkBounds(EnvironmentEffects effects, int[] peaks) {
        peaks[1] = Math.max(peaks[1], effects.lastBlockReads());
        peaks[2] = Math.max(peaks[2], effects.snapshot().size());
        peaks[3] = Math.max(peaks[3], effects.activeParticles());
        require(peaks[1] <= 576 && peaks[2] <= EnvironmentEffects.MAX_QUADS && peaks[3] <= 128,
                "Environment exceeded a hard cap during world mutation");
        for (var quad : effects.snapshot()) require(quad.a().isFinite() && quad.b().isFinite()
                && quad.c().isFinite() && quad.d().isFinite(), "Mutation produced non-finite geometry");
    }

    private static Observation observed(net.minecraft.client.Minecraft client) {
        Observation observation = OverheadClient.observe(client);
        require(observation != null, "Fixture camera has no loaded-world observation");
        return observation;
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext world, int ticks) {
        world.getServer().runCommand("tick step " + ticks);
        context.waitTicks(ticks + 6);
    }

    private static void capture(ClientGameTestContext context, EnvironmentEffects effects, Path output,
                                ArrayList<Map<String, Object>> captures, String name) {
        Path screenshot = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
        captures.add(context.computeOnClient(client -> Map.of("name", name, "screenshot", screenshot.toString(),
                "quads", effects.snapshot().size(), "blockReads", effects.lastBlockReads())));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
