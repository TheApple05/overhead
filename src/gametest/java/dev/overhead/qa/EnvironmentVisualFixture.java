package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Disposable terrain fixture, compiled only into the native client test mod. */
public final class EnvironmentVisualFixture {
    private EnvironmentVisualFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        EnvironmentEffects effects = new EnvironmentEffects();
        OverheadRenderer renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0));
        renderer.setEnvironmentSupplier(effects::snapshot);
        SceneSettings base = new SceneSettings(false, false, false, false, 2, 0, 0, 0, 0,
                SceneSettings.Performance.HIGH);
        ExpandedSettings options = ExpandedSettings.defaults();
        var stages = new ArrayList<Map<String, Object>>();
        try {
            context.runOnClient(client -> renderer.register());
            world.getServer().runCommand("fill -12 77 -12 12 79 12 minecraft:grass_block");
            world.getServer().runCommand("fill 4 78 -10 11 79 10 minecraft:water");
            world.getServer().runCommand("fill 2 79 -10 3 79 10 minecraft:sand");
            world.getServer().runCommand("setblock 1 80 3 minecraft:poppy");
            world.getServer().runCommand("setblock 2 80 4 minecraft:lantern");
            world.getServer().runCommand("setblock 2 80 -4 minecraft:campfire");
            world.getServer().runCommand("setblock 2 80 -6 minecraft:soul_campfire");
            world.getServer().runCommand("tp @p 0 80 0 -90 18");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick step 4");
            context.waitTicks(12);
            world.getConnection().waitForChunksRender(false);

            advance(context, effects, base, options, 280);
            context.runOnClient(client -> {
                Observation observation = OverheadClient.observe(client);
                effects.preview("butterflies", client, observation, base, options);
                effects.preview("waves", client, observation, base, options);
            });
            advance(context, effects, base, options, 12);
            capture(context, effects, output, stages, "environment-shore-day");

            world.getServer().runCommand("weather rain");
            world.getServer().runCommand("tick step 140");
            context.waitTicks(145);
            world.getServer().runCommand("tp @p 0 80 0 90 32");
            world.getServer().runCommand("tick step 2");
            context.waitTicks(8);
            advance(context, effects, base, options, 180);
            capture(context, effects, output, stages, "environment-rain-puddles");

            world.getServer().runCommand("tp @p 7 78 0 -90 0");
            world.getServer().runCommand("tick step 2");
            context.waitTicks(8);
            context.runOnClient(client -> {
                effects.clear();
                effects.preview("bubbles", client, OverheadClient.observe(client), base, options);
            });
            advance(context, effects, base, options, 12);
            capture(context, effects, output, stages, "environment-underwater");

            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("time set 18000");
            world.getServer().runCommand("tp @p 0 80 0 -90 18");
            world.getServer().runCommand("tick step 140");
            context.waitTicks(145);
            context.runOnClient(client -> {
                effects.clear();
                Observation observation = OverheadClient.observe(client);
                effects.preview("moths", client, observation, base, options);
                effects.preview("fireflies", client, observation, base, options);
            });
            advance(context, effects, base, options, 120);
            capture(context, effects, output, stages, "environment-shore-night");

            context.runOnClient(client -> {
                effects.clear();
                if (!effects.snapshot().isEmpty() || effects.activeParticles() != 0) {
                    throw new AssertionError("Environment lifecycle clear retained effects");
                }
            });
            Files.writeString(output.resolve("environment-report.json"), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", "passed", "stages", stages, "lifecycleClear", "passed",
                            "method", "Staged loaded-world snapshots; bounded sampling, not a real-time performance measurement.")));
        } finally {
            context.runOnClient(client -> { effects.clear(); renderer.close(); });
        }
    }

    private static void advance(ClientGameTestContext context, EnvironmentEffects effects, SceneSettings base,
                                ExpandedSettings options, int ticks) {
        context.runOnClient(client -> {
            for (int tick = 0; tick < ticks; tick++) {
                effects.tick(client, OverheadClient.observe(client), base, options, new Vec3d(.7, 0, .25));
                if (effects.lastBlockReads() > 576 || effects.activeParticles() > 128
                        || effects.snapshot().size() > EnvironmentEffects.MAX_QUADS) {
                    throw new AssertionError("Environment exceeded a hard cap");
                }
            }
        });
        context.waitTicks(4);
    }

    private static void capture(ClientGameTestContext context, EnvironmentEffects effects, Path output,
                                ArrayList<Map<String, Object>> stages, String name) {
        Path screenshot = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
        var stage = new LinkedHashMap<String, Object>();
        stage.put("name", name); stage.put("screenshot", screenshot.toString());
        context.runOnClient(client -> {
            stage.put("quads", effects.snapshot().size()); stage.put("particles", effects.activeParticles());
            stage.put("blockReads", effects.lastBlockReads());
        });
        stages.add(stage);
    }
}
