package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.OverheadClient;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.BirdType;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneManager;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Production bird materials and unassisted Everyday sky population in disposable loaded terrain. */
public final class VividSceneFixture {
    private VividSceneFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        AtomicReference<SceneSnapshot> visible = new AtomicReference<>(SceneSnapshot.empty(0));
        OverheadRenderer renderer = new OverheadRenderer(visible::get);
        SceneManager natural = new SceneManager(0x56495649444cL);
        var report = new LinkedHashMap<String, Object>();
        var captures = new ArrayList<Map<String, Object>>();
        boolean shader = !System.getProperty("overhead.qa.shaderPack", "").isEmpty();
        SavedOptions saved = context.computeOnClient(client -> new SavedOptions(client.options.cloudStatus().get(),
                client.options.improvedTransparency().get(), client.options.renderDistance().get(), client.gui.hud.isHidden()));
        report.put("status", "running");
        report.put("captures", captures);
        report.put("shaderPack", System.getProperty("overhead.qa.shaderPack", "none"));
        report.put("scope", "Original production bird meshes and material atlas through the native renderer. Eight static close birds show the four types from opposing directions. Natural population uses SceneSettings.defaults(), actual client observations and 1800 ordinary simulation ticks with no preview calls. Accelerated simulation is not a real-time or performance measurement; artistic quality requires screenshot review.");
        Files.createDirectories(output);
        try {
            context.runOnClient(client -> {
                renderer.register();
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.cloudStatus().set(CloudStatus.OFF);
                client.options.renderDistance().set(12);
                client.levelExtractor.allChanged();
            });
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tp @p 400 80 12 180 -20");
            settle(context, world, 3);
            world.getConnection().waitForChunksRender(false);
            world.getServer().runCommand("fill 376 79 -24 424 79 24 minecraft:grass_block");
            world.getServer().runCommand("fill 400 74 -20 423 74 7 minecraft:sand");
            world.getServer().runCommand("fill 400 75 -20 423 79 7 minecraft:water");
            world.getServer().runCommand("fill 383 80 7 383 83 7 minecraft:oak_log");
            world.getServer().runCommand("fill 380 84 4 386 86 10 minecraft:oak_leaves[persistent=true]");
            world.getServer().runCommand("tp @p 400 80 12 180 -20");
            context.runOnClient(client -> {
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
            });
            settle(context, world, 3);
            context.waitFor(client -> OverheadClient.observe(client) != null, 100);
            context.runOnClient(client -> {
                Observation observation = observed(client);
                require(observation.openSky() && observation.overworld(), "Natural fixture camera is not in open Overworld sky");
                require(observation.dayFraction() > .1 && observation.dayFraction() < .4, "Natural fixture is not daytime");
                require(observation.renderDistance() >= 128, "Natural fixture did not load a sufficient view distance");
                report.put("naturalObservation", observation);
                int firstVisible = 0, activeFrames = 0, multipleFrames = 0, maximumBirds = 0;
                long maximumGroups = 0;
                for (int tick = 1; tick <= 1_800; tick++) {
                    // Re-read the real loaded-world observation; rendering and camera direction never advance or reposition paths.
                    natural.tick(observed(client), SceneSettings.defaults());
                    SceneSnapshot frame = natural.snapshot();
                    long groups = frame.birds().stream().filter(bird -> bird.alpha() > .1)
                            .map(bird -> bird.id() / 64).distinct().count();
                    if (firstVisible == 0 && groups > 0) firstVisible = tick;
                    if (tick > 400) {
                        if (groups > 0) activeFrames++;
                        if (groups >= 2) multipleFrames++;
                    }
                    maximumBirds = Math.max(maximumBirds, frame.birds().size());
                    maximumGroups = Math.max(maximumGroups, groups);
                    require(frame.birds().size() <= SceneSettings.Performance.BALANCED.maxBirds(), "Natural population exceeded the bird cap");
                    require(frame.trails().size() <= SceneSettings.Performance.BALANCED.maxTrails(), "Natural population exceeded the trail cap");
                }
                require(firstVisible > 0 && firstVisible <= 100, "No naturally visible bird within 100 production ticks: " + firstVisible);
                require(activeFrames >= 1_260, "Natural sky was empty during more than ten percent of settled simulation");
                require(multipleFrames >= 1_120, "Natural sky did not sustain multiple visible groups");
                require(!natural.snapshot().birds().isEmpty(), "Natural sky ended empty");
                report.put("naturalPopulation", Map.of("simulatedTicks", 1_800, "firstVisibleBirdTick", firstVisible,
                        "settledVisibleFrames", activeFrames, "settledMultipleGroupFrames", multipleFrames,
                        "settledFrameCount", 1_400, "maximumBirds", maximumBirds, "maximumVisibleGroups", maximumGroups,
                        "endingBirds", natural.snapshot().birds().size(), "endingTrails", natural.snapshot().trails().size(),
                        "settings", SceneSettings.defaults()));
            });
            Vec3d target = context.computeOnClient(client -> natural.snapshot().birds().stream()
                    .filter(bird -> bird.alpha() > .1)
                    .min(java.util.Comparator.comparingDouble(bird -> bird.position().distanceTo(observed(client).camera())))
                    .orElseThrow(() -> new AssertionError("No visible bird to frame")).position());
            aim(context, target);
            capture(context, visible, natural.snapshot(), output, captures, "vivid-natural-everyday-sky", shader, 15);

            SceneSnapshot materials = materialBirds();
            aim(context, new Vec3d(400, 89, -6));
            report.put("materialFixture", "Small bird / gull / raptor / migration bird, left to right. Lower row faces the camera; upper row faces away. Eight scale-1.8 static meshes at approximately 18-24m, alpha one, original geometry and atlas. This close diagnostic arrangement is not a natural spawning claim.");
            capture(context, visible, materials, output, captures, "vivid-bird-materials", shader, 1_000);
            report.put("renderPath", OverheadRenderer.activeRenderPath());
            report.put("status", shader ? "structural_checks_passed_shader_visual_review_required"
                    : "native_population_and_visibility_checks_passed_visual_review_required");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed");
            report.put("failure", failure.toString());
            throw failure;
        } finally {
            try {
                context.runOnClient(client -> {
                    visible.set(SceneSnapshot.empty(0));
                    natural.clear();
                    renderer.close();
                    client.options.cloudStatus().set(saved.clouds);
                    client.options.improvedTransparency().set(saved.oit);
                    client.options.renderDistance().set(saved.renderDistance);
                    if (client.gui.hud.isHidden() != saved.hudHidden) client.gui.hud.toggle();
                    if (client.levelExtractor != null) client.levelExtractor.allChanged();
                });
            } finally {
                Files.writeString(output.resolve("vivid-scene-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        }
    }

    private static SceneSnapshot materialBirds() {
        List<SceneSnapshot.Bird> birds = new ArrayList<>();
        for (int row = 0; row < 2; row++) for (int column = 0; column < BirdType.values().length; column++) {
            Vec3d position = new Vec3d(389.5 + column * 7, 86 + row * 6, -6);
            birds.add(new SceneSnapshot.Bird(column + row * 4, BirdType.values()[column], position, position,
                    (float) (row == 0 ? Math.PI / 2 : -Math.PI / 2), .05f,
                    row == 0 ? .18f : -.18f, .16f + column * .08f, 1.8f, 1));
        }
        return new SceneSnapshot(90, birds, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }

    private static void capture(ClientGameTestContext context, AtomicReference<SceneSnapshot> visible,
                                SceneSnapshot snapshot, Path output, List<Map<String, Object>> captures,
                                String name, boolean shader, int minimumPixels) throws Exception {
        visible.set(SceneSnapshot.empty(snapshot.timeSeconds()));
        context.waitTicks(5);
        Path before = screenshot(context, output, name + "-control-before");
        visible.set(snapshot);
        context.waitTicks(5);
        Path result = screenshot(context, output, name);
        visible.set(SceneSnapshot.empty(snapshot.timeSeconds()));
        context.waitTicks(5);
        Path after = screenshot(context, output, name + "-control-after");
        long[] pixels = changedPixels(before, result, after);
        captures.add(Map.of("name", name, "controlBefore", before.toString(), "screenshot", result.toString(),
                "controlAfter", after.toString(), "changedSkyPixelsAgainstBothControls", pixels[0],
                "changedChromaticSkyPixels", pixels[1], "changedWarmSkyPixels", pixels[2],
                "birds", snapshot.birds().size(), "trails", snapshot.trails().size(),
                "pixelAssertion", shader ? "not asserted: shader temporal output requires visual review"
                        : "at least " + minimumPixels + " upper-frame pixels differ against both effects-off controls"));
        if (!shader) {
            require(pixels[0] >= minimumPixels, "Birds did not visibly reach the framebuffer in " + name + ": " + pixels[0]);
            if (name.equals("vivid-bird-materials")) {
                require(pixels[1] >= 200, "Close bird material view contained fewer than 200 changed chromatic pixels");
                require(pixels[2] >= 100, "Close bird material view contained fewer than 100 warm-colored pixels");
            }
        }
    }

    private static long[] changedPixels(Path before, Path rendered, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before));
             NativeImage b = NativeImage.read(Files.newInputStream(rendered));
             NativeImage c = NativeImage.read(Files.newInputStream(after))) {
            require(a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight()
                    && c.getWidth() == b.getWidth() && c.getHeight() == b.getHeight(), "Screenshot dimensions changed");
            long changed = 0, chromatic = 0, warm = 0;
            // The fixtures aim above the horizon: exclude terrain and animated water from the comparison.
            for (int y = 0; y < b.getHeight() * 3 / 4; y++) for (int x = 0; x < b.getWidth(); x++) {
                int color = b.getPixel(x, y);
                if (difference(color, a.getPixel(x, y)) <= 24 || difference(color, c.getPixel(x, y)) <= 24) continue;
                changed++;
                int red = (color >>> 16) & 255, green = (color >>> 8) & 255, blue = color & 255;
                if (Math.max(red, Math.max(green, blue)) - Math.min(red, Math.min(green, blue)) > 24) chromatic++;
                if (red > blue + 8 && green > blue + 5) warm++;
            }
            return new long[]{changed, chromatic, warm};
        }
    }

    private static int difference(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) + Math.abs(((a >>> 8) & 255) - ((b >>> 8) & 255))
                + Math.abs(((a >>> 16) & 255) - ((b >>> 16) & 255));
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext world, int ticks) {
        world.getServer().runCommand("tick step " + ticks);
        context.waitTicks(ticks + 6);
    }

    private static void aim(ClientGameTestContext context, Vec3d target) {
        context.runOnClient(client -> {
            var eye = client.player.getEyePosition();
            double dx = target.x() - eye.x, dy = target.y() - eye.y, dz = target.z() - eye.z;
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        });
        context.waitTicks(4);
    }

    private static Observation observed(Minecraft client) {
        Observation observation = OverheadClient.observe(client);
        if (observation == null) throw new AssertionError("No loaded-world observation for the vivid sky fixture");
        return observation;
    }

    private static Path screenshot(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private record SavedOptions(CloudStatus clouds, boolean oit, int renderDistance, boolean hudHidden) { }
}
