package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.OverheadClient;
import dev.overhead.scene.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CloudStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Real blocks exercise hill/cave depth and loaded-world camera motion in a disposable world. */
public final class TerrainVisualFixture {
    private TerrainVisualFixture() { }
    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output,
                           AtomicReference<SceneSnapshot> visible) throws Exception {
        visible.set(SceneSnapshot.empty(0));
        context.runOnClient(client -> { client.options.renderDistance().set(12); client.options.cloudStatus().set(CloudStatus.OFF); client.levelExtractor.allChanged(); });
        world.getServer().runCommand("tp @p 0 80 0 0 -18");
        world.getServer().runCommand("tick step 2");
        context.waitTicks(40);
        world.getConnection().waitForChunksRender(false);
        for (int layer = 0; layer < 8; layer++) {
            int radius = 20 - layer * 2, y = 80 + layer * 5;
            world.getServer().runCommand("fill " + -radius + " " + y + " " + (45 - radius) + " "
                    + radius + " " + (y + 4) + " " + (45 + radius) + " minecraft:stone");
        }
        world.getServer().runCommand("tick step 2");
        context.waitTicks(30);
        world.getConnection().waitForChunksRender(false);
        Path mountainBefore = take(context, output, "mountain-occlusion-baseline");
        visible.set(birdAt(new Vec3d(0, 110, 90)));
        context.waitTicks(4);
        Path mountainAfter = take(context, output, "mountain-occlusion");
        long mountainDifference = difference(mountainBefore, mountainAfter);
        if (mountainDifference > 8) throw new AssertionError("Bird visible through stone hill: " + mountainDifference);

        visible.set(SceneSnapshot.empty(0));
        world.getServer().runCommand("fill -2 80 20 2 84 70 minecraft:air");
        world.getServer().runCommand("fill -2 79 20 2 79 70 minecraft:stone");
        world.getServer().runCommand("tp @p 0 80 28 0 -1");
        world.getServer().runCommand("tick step 2");
        context.waitTicks(30);
        world.getConnection().waitForChunksRender(false);
        Path caveBefore = take(context, output, "cave-opening-baseline");
        visible.set(birdAt(new Vec3d(0, 83, 95)));
        context.waitTicks(4);
        Path caveAfter = take(context, output, "cave-opening");
        long caveDifference = difference(caveBefore, caveAfter);
        if (caveDifference < 8) throw new AssertionError("Outside bird missing through cave opening");
        Observation covered = context.computeOnClient(OverheadClient::observe);
        if (covered.openSky()) throw new AssertionError("Cave fixture unexpectedly has open sky");
        SceneManager sheltered = new SceneManager(71);
        for (int tick = 0; tick < 2000; tick++) sheltered.tick(covered, SceneSettings.defaults());
        if (!sheltered.snapshot().birds().isEmpty() || !sheltered.snapshot().trails().isEmpty()) {
            throw new AssertionError("Spawning inside covered cave");
        }

        visible.set(SceneSnapshot.empty(0));
        world.getServer().runCommand("tp @p 0 140 0");
        world.getServer().runCommand("tick step 1");
        context.waitTicks(4);
        Observation start = context.computeOnClient(OverheadClient::observe);
        SceneSettings quiet = new SceneSettings(true, true, true, true, 0, 1, 1, 1, 0, SceneSettings.Performance.BALANCED);
        SceneManager moving = new SceneManager(72), stationary = new SceneManager(72);
        moving.preview(PreviewType.FLOCK, start, quiet); stationary.preview(PreviewType.FLOCK, start, quiet);
        if (moving.snapshot().birds().isEmpty()) throw new AssertionError("Fast-motion fixture has no flock");
        for (int step = 1; step <= 20; step++) {
            world.getServer().runCommand("tp @p 0 140 " + step * 4);
            world.getServer().runCommand("tick step 1");
            context.waitTicks(2);
            Observation actual = context.computeOnClient(OverheadClient::observe);
            moving.tick(actual, quiet); stationary.tick(start, quiet);
            visible.set(moving.snapshot());
        }
        for (int i = 0; i < moving.snapshot().birds().size(); i++) {
            if (!moving.snapshot().birds().get(i).position().equals(stationary.snapshot().birds().get(i).position())) {
                throw new AssertionError("Fast camera movement repositioned the flock");
            }
        }
        take(context, output, "fast-camera-flight");
        visible.set(SceneSnapshot.empty(0));
        Files.writeString(output.resolve("terrain-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                "status", "passed", "mountainOcclusionChangedPixels", mountainDifference,
                "caveOpeningChangedPixels", caveDifference, "coveredScheduling", "suppressed",
                "fastMotion", "20 camera moves of 4 blocks; bird positions exactly match stationary control",
                "method", "Constructed stone hill and cave in a loaded flat-world fixture; not a natural-terrain exploration run.")));
    }

    private static SceneSnapshot birdAt(Vec3d p) {
        return new SceneSnapshot(4, List.of(new SceneSnapshot.Bird(1, BirdType.RAPTOR, p, p, 0, 0, 0, .1f, 2, 1)),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }
    private static Path take(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withDestinationDir(output)
                .withSize(1920, 1080).withDeltaTicks(0));
    }
    private static long difference(Path before, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before)); NativeImage b = NativeImage.read(Files.newInputStream(after))) {
            long count = 0;
            for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
                int c = a.getPixel(x, y), d = b.getPixel(x, y);
                int delta = Math.abs((c & 255) - (d & 255)) + Math.abs(((c >> 8) & 255) - ((d >> 8) & 255))
                        + Math.abs(((c >> 16) & 255) - ((d >> 16) & 255));
                if (delta > 24) count++;
            }
            return count;
        }
    }
}
