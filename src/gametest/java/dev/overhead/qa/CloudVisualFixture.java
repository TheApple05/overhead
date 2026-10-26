package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.OverheadClient;
import dev.overhead.cloud.CloudControl;
import dev.overhead.cloud.CloudDensity;
import dev.overhead.cloud.CloudLayers;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Native cloud renderer checks; only the client-test mod and disposable QA world use this fixture. */
public final class CloudVisualFixture {
    private static final Vec3d WIND = new Vec3d(.4, 0, .2);
    private static final SceneSettings HIGH = settings(SceneSettings.Performance.HIGH);

    private CloudVisualFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        CloudLayers clouds = new CloudLayers();
        OverheadRenderer renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0));
        renderer.setEnvironmentSupplier(clouds::snapshot);
        var report = new LinkedHashMap<String, Object>();
        var stages = new ArrayList<Map<String, Object>>();
        var captures = new ArrayList<Map<String, Object>>();
        boolean shader = !System.getProperty("overhead.qa.shaderPack", "").isEmpty();
        SavedOptions saved = context.computeOnClient(client -> new SavedOptions(client.options.cloudStatus().get(),
                client.options.improvedTransparency().get(), client.options.renderDistance().get(), client.gui.hud.isHidden()));
        report.put("status", "running");
        report.put("stages", stages);
        report.put("captures", captures);
        report.put("method", "Natural three-layer cloud banks and a fixed overlapping-billow preview through the production renderer, with effects-off framebuffer controls. Paired day/night preview captures verify unchanged world vertices with relit colors. Camera turns and view changes preserve world-space geometry. Accelerated simulation is not a real-time performance measurement.");
        report.put("shaderPack", System.getProperty("overhead.qa.shaderPack", "none"));
        report.put("oitCoverage", shader ? "skipped: Iris shader packs require classic transparency" : "classic and native OIT");
        Files.createDirectories(output);
        // Registered after production's tick listener. The dormant callback cannot retain ownership
        // after this disposable fixture, even if an assertion or resource reload fails.
        AtomicBoolean forceCloudOwnership = new AtomicBoolean();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (forceCloudOwnership.get()) CloudControl.setReplacingVanilla(true);
        });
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
            move(context, world, new Vec3d(64, 80, 0));
            context.runOnClient(client -> {
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
            });

            verifyVanillaOwnership(context, report, forceCloudOwnership);

            // Evaluate the production procedural field, not just the hand-authored overlap preview.
            for (SceneSettings.Performance performance : SceneSettings.Performance.values()) {
                var stage = new LinkedHashMap<String, Object>();
                stage.put("name", "natural field " + performance);
                stages.add(stage);
                context.runOnClient(client -> {
                    clouds.clear();
                    Observation observation = observed(client);
                    for (int tick = 0; tick < 42; tick++) {
                        clouds.tick(observation, settings(performance), true, WIND);
                        checkBounds(clouds, performance);
                    }
                    require(!clouds.snapshot().isEmpty(), "Natural field produced no cloud geometry for " + performance);
                    statistics(clouds, stage);
                });
            }
            // View the full sky window from its southern edge: all three shallow banks should read
            // as part of the horizon rather than a single giant object directly above the camera.
            move(context, world, new Vec3d(64, 80, 176));
            aim(context, new Vec3d(64, 240, -80));
            capture(context, renderer, clouds, output, captures, "clouds-natural-three-layers", shader);

            Vec3d anchor = context.computeOnClient(client -> {
                Observation observation = observed(client);
                clouds.preview(observation, HIGH);
                for (int tick = 0; tick < 14; tick++) clouds.tick(observation, HIGH, true, WIND);
                checkBounds(clouds, SceneSettings.Performance.HIGH);
                require(!clouds.snapshot().isEmpty(), "Overlap preview remained empty after a complete extraction");
                Vec3d center = observation.camera().add(0, 128, -120);
                require(CloudDensity.preview(center, center) > CloudDensity.THRESHOLD, "Preview center is not inside the cloud");
                var stage = new LinkedHashMap<String, Object>();
                stage.put("name", "overlapping layers preview");
                statistics(clouds, stage);
                stages.add(stage);
                return center;
            });
            // Keep the overlap fixture fixed and change only sky lighting. Its density preview
            // ignores advection, so the day/night pair can assert exact world-space vertex equality.
            move(context, world, anchor.add(0, -128, 150));
            aim(context, anchor.add(0, 8, -20));
            List<AmbientQuad> dayClouds = context.computeOnClient(client -> List.copyOf(clouds.snapshot()));
            capture(context, renderer, clouds, output, captures, "clouds-billows-day", shader);
            world.getServer().runCommand("time set 18000");
            world.getServer().runCommand("tick step 1");
            context.waitTicks(6);
            context.runOnClient(client -> {
                Observation observation = observed(client);
                for (int tick = 0; tick < 14; tick++) clouds.tick(observation, HIGH, true, WIND);
                require(sameVertices(dayClouds, clouds.snapshot()), "Changing time repositioned the fixed cloud preview");
                require(!dayClouds.equals(clouds.snapshot()), "Clouds did not relight for nighttime");
            });
            capture(context, renderer, clouds, output, captures, "clouds-billows-night", shader);
            report.put("pairedLighting", "Same view and exact world-space vertices at day 6000/night 18000; prelit colors changed; time restored to day before remaining checks");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("tick step 1");
            context.waitTicks(6);
            context.runOnClient(client -> {
                Observation observation = observed(client);
                for (int tick = 0; tick < 14; tick++) clouds.tick(observation, HIGH, true, WIND);
                require(sameVertices(dayClouds, clouds.snapshot()), "Returning to daylight repositioned the fixed cloud preview");
            });
            List<AmbientQuad> anchored = context.computeOnClient(client -> List.copyOf(clouds.snapshot()));
            context.runOnClient(client -> {
                client.player.setYRot(client.player.getYRot() + 137);
                client.player.setXRot(-35);
                Observation observation = observed(client);
                for (int tick = 0; tick < 14; tick++) clouds.tick(observation, HIGH, true, WIND);
                require(anchored.equals(clouds.snapshot()), "Camera rotation repositioned or changed the frozen overlap geometry");
            });
            report.put("cameraTurnAnchoring", "exact world-space snapshot equality after a 137-degree turn and another complete extraction");

            for (boolean oit : shader ? new boolean[]{false} : new boolean[]{false, true}) {
                context.runOnClient(client -> client.options.improvedTransparency().set(oit));
                String mode = oit ? "oit" : "classic";
                move(context, world, anchor.add(0, -78, 120));
                aim(context, anchor);
                capture(context, renderer, clouds, output, captures, "clouds-below-" + mode, shader);

                // Position the eye at a point whose preview density is demonstrably occupied.
                move(context, world, anchor.add(0, -1.62, 0));
                aim(context, anchor.add(70, 8, -35));
                context.runOnClient(client -> require(CloudDensity.preview(observed(client).camera(), anchor) > CloudDensity.THRESHOLD,
                        "Inside-cloud capture camera was not inside the occupied preview density"));
                capture(context, renderer, clouds, output, captures, "clouds-inside-" + mode, shader);

                move(context, world, anchor.add(0, 100, 35));
                aim(context, anchor.add(0, 12, 0));
                capture(context, renderer, clouds, output, captures, "clouds-above-" + mode, shader);
                require(anchored.equals(context.computeOnClient(client -> clouds.snapshot())),
                        "Changing view elevation changed the anchored snapshot");
            }

            var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
            context.waitFor(client -> reload.isDone(), 1_200);
            reload.join();
            context.waitFor(client -> client.gui.overlay() == null, 200);
            context.waitTicks(5);
            require(anchored.equals(context.computeOnClient(client -> clouds.snapshot())), "Resource reload changed simulation geometry");
            capture(context, renderer, clouds, output, captures, "clouds-after-resource-reload", shader);
            report.put("resourceReload", "completed; unchanged snapshot and repeated native framebuffer comparison");

            move(context, world, new Vec3d(29_990_000, 80, 29_990_000));
            world.getConnection().waitForChunksRender(false);
            Vec3d farAnchor = context.computeOnClient(client -> {
                Observation observation = observed(client);
                clouds.preview(observation, HIGH);
                for (int tick = 0; tick < 14; tick++) clouds.tick(observation, HIGH, true, WIND);
                checkBounds(clouds, SceneSettings.Performance.HIGH);
                require(!clouds.snapshot().isEmpty(), "Distant-coordinate preview was empty");
                Vec3d center = observation.camera().add(0, 128, -120);
                for (AmbientQuad quad : clouds.snapshot()) for (Vec3d vertex : List.of(quad.a(), quad.b(), quad.c(), quad.d()))
                    require(vertex.distanceTo(center) < 256, "Distant-coordinate geometry escaped its anchored volume");
                return center;
            });
            aim(context, farAnchor);
            capture(context, renderer, clouds, output, captures, "clouds-distant-coordinates", shader);
            report.put("distantCoordinates", "29,990,000 X/Z; finite bounded geometry and native framebuffer comparison");

            context.runOnClient(client -> {
                clouds.tick(observed(client), HIGH, false, WIND);
                require(clouds.snapshot().isEmpty() && clouds.activeCells() == 0 && clouds.sampledCells() == 0,
                        "Disabling clouds retained geometry or sampling state");
                clouds.preview(observed(client), HIGH);
                for (int tick = 0; tick < 14; tick++) clouds.tick(observed(client), HIGH, true, WIND);
                require(!clouds.snapshot().isEmpty(), "Clouds failed to rebuild after re-enable");
                clouds.clear();
                require(clouds.snapshot().isEmpty() && clouds.activeCells() == 0 && clouds.discardedCells() == 0
                        && clouds.sampledCells() == 0 && clouds.meshBuildNanos() == 0, "Lifecycle clear retained cloud state");
            });
            report.put("lifecycleClear", "disable, rebuild, and full clear assertions passed");
            report.put("status", shader ? "structural_checks_passed_shader_visual_review_required" : "native_visibility_smoke_checks_passed_visual_review_required");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed");
            report.put("failure", failure.toString());
            throw failure;
        } finally {
            forceCloudOwnership.set(false);
            try {
                context.runOnClient(client -> {
                    CloudControl.setReplacingVanilla(false);
                    renderer.setEnvironmentSupplier(List::of);
                    clouds.clear();
                    renderer.close();
                    client.options.cloudStatus().set(saved.clouds);
                    client.options.improvedTransparency().set(saved.oit);
                    client.options.renderDistance().set(saved.renderDistance);
                    if (client.gui.hud.isHidden() != saved.hudHidden) client.gui.hud.toggle();
                    if (client.levelExtractor != null) client.levelExtractor.allChanged();
                });
            } finally {
                Files.writeString(output.resolve("cloud-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        }
    }

    private static void verifyVanillaOwnership(ClientGameTestContext context, Map<String, Object> report,
                                               AtomicBoolean forceOwnership) {
        var proof = new LinkedHashMap<String, Object>();
        report.put("vanillaCloudOwnership", proof);
        try {
            // Detect an unsupported accessor separately; do not turn absent native evidence into a pass.
            try {
                context.computeOnClient(CloudVisualFixture::nativeCloudQuads);
            } catch (RuntimeException unsupported) {
                proof.put("status", "skipped: native CloudRenderer.quadCount accessor unavailable");
                proof.put("reason", unsupported.toString());
                return;
            }
            context.runOnClient(client -> {
                CloudControl.setReplacingVanilla(false);
                client.options.cloudStatus().set(CloudStatus.FANCY);
            });
            context.waitFor(client -> nativeCloudQuads(client) > 0, 160);
            int before = context.computeOnClient(CloudVisualFixture::nativeCloudQuads);
            require(before > 0, "Vanilla cloud positive control had no prepared geometry");
            proof.put("vanillaPreparedQuads", before);

            forceOwnership.set(true);
            context.waitTicks(5);
            context.waitFor(client -> CloudControl.replacingVanilla() && nativeCloudQuads(client) == 0, 100);
            int owned = context.computeOnClient(CloudVisualFixture::nativeCloudQuads);
            require(context.computeOnClient(client -> CloudControl.replacingVanilla()) && owned == 0,
                    "Overhead ownership did not suppress prepared vanilla cloud geometry");
            proof.put("overheadOwnedNativeQuads", owned);

            forceOwnership.set(false);
            context.runOnClient(client -> CloudControl.setReplacingVanilla(false));
            context.waitTicks(5);
            context.waitFor(client -> nativeCloudQuads(client) > 0, 160);
            int restored = context.computeOnClient(CloudVisualFixture::nativeCloudQuads);
            require(restored > 0, "Returning cloud ownership did not rebuild vanilla geometry");
            proof.put("restoredVanillaQuads", restored);
            proof.put("status", "passed");
            proof.put("method", "Vanilla FANCY prepared positive control; tick-owned Overhead suppression; release and native rebuild. No render options or GPU paths bypassed.");
        } finally {
            forceOwnership.set(false);
            context.runOnClient(client -> {
                CloudControl.setReplacingVanilla(false);
                client.options.cloudStatus().set(CloudStatus.OFF);
            });
        }
    }

    private static int nativeCloudQuads(Minecraft client) {
        try {
            var field = net.minecraft.client.renderer.CloudRenderer.class.getDeclaredField("quadCount");
            field.setAccessible(true);
            return field.getInt(client.levelRenderer.cloudRenderer());
        } catch (ReflectiveOperationException | SecurityException unavailable) {
            throw new IllegalStateException("Native cloud preparation counter unavailable", unavailable);
        }
    }

    private static void capture(ClientGameTestContext context, OverheadRenderer renderer, CloudLayers clouds,
                                Path output, List<Map<String, Object>> captures, String name, boolean shader) throws Exception {
        context.runOnClient(client -> renderer.setEnvironmentSupplier(List::of));
        context.waitTicks(5);
        Path baseline = screenshot(context, output, name + "-control");
        context.runOnClient(client -> renderer.setEnvironmentSupplier(clouds::snapshot));
        context.waitTicks(5);
        Path result = screenshot(context, output, name);
        long changed = changedPixels(baseline, result);
        var capture = new LinkedHashMap<String, Object>();
        capture.put("name", name);
        capture.put("control", baseline.toString());
        capture.put("screenshot", result.toString());
        capture.put("changedPixels", changed);
        capture.put("actualOit", context.computeOnClient(client -> client.options.improvedTransparency().get()));
        capture.put("camera", context.computeOnClient(client -> observed(client).camera()));
        context.runOnClient(client -> statistics(clouds, capture));
        captures.add(capture);
        if (!shader) require(changed >= 100, "Cloud geometry did not change at least 100 framebuffer pixels in " + name + ": " + changed);
        capture.put("pixelAssertion", shader ? "not asserted: temporal shader output requires visual review"
                : "at least 100 pixels changed against effects-off control; visual layering still requires review");
    }

    private static boolean sameVertices(List<AmbientQuad> first, List<AmbientQuad> second) {
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            AmbientQuad a = first.get(i), b = second.get(i);
            if (!a.a().equals(b.a()) || !a.b().equals(b.b()) || !a.c().equals(b.c()) || !a.d().equals(b.d())) return false;
        }
        return true;
    }

    private static void statistics(CloudLayers clouds, Map<String, Object> values) {
        values.put("occupiedCells", clouds.activeCells());
        values.put("emittedSurfaceQuads", clouds.quadCount());
        values.put("naiveSixFacesPerCell", clouds.activeCells() * 6);
        values.put("facesRemovedOrGreedilyMerged", clouds.activeCells() * 6 - clouds.quadCount());
        values.put("budgetDiscardedCells", clouds.discardedCells());
        values.put("lastTickSamples", clouds.sampledCells());
        values.put("ownsVanillaCloudLayer", clouds.replacingVanilla());
    }

    private static void checkBounds(CloudLayers clouds, SceneSettings.Performance performance) {
        int cap = switch (performance) { case LOW -> 2048; case BALANCED -> 3072; case HIGH -> 4096; };
        require(clouds.quadCount() <= cap && clouds.sampledCells() <= 2_280, "Cloud extraction exceeded its bounded work or geometry cap");
        for (AmbientQuad quad : clouds.snapshot()) for (Vec3d vertex : List.of(quad.a(), quad.b(), quad.c(), quad.d()))
            require(vertex.isFinite(), "Cloud extraction produced nonfinite geometry");
    }

    private static void move(ClientGameTestContext context, TestSingleplayerContext world, Vec3d feet) {
        world.getServer().runCommand(String.format(Locale.ROOT, "tp @p %.4f %.4f %.4f", feet.x(), feet.y(), feet.z()));
        world.getServer().runCommand("tick step 3");
        context.waitTicks(9);
        context.waitFor(client -> client.player != null && Math.abs(client.player.getX() - feet.x()) < .2
                && Math.abs(client.player.getZ() - feet.z()) < .2, 100);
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
        if (observation == null) throw new AssertionError("No client world observation");
        return observation;
    }

    private static Path screenshot(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
    }

    private static long changedPixels(Path before, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before)); NativeImage b = NativeImage.read(Files.newInputStream(after))) {
            require(a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight(), "Screenshot dimensions changed");
            long changed = 0;
            for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
                int left = a.getPixel(x, y), right = b.getPixel(x, y);
                int difference = Math.abs((left & 255) - (right & 255))
                        + Math.abs(((left >>> 8) & 255) - ((right >>> 8) & 255))
                        + Math.abs(((left >>> 16) & 255) - ((right >>> 16) & 255));
                if (difference > 24) changed++;
            }
            return changed;
        }
    }

    private static SceneSettings settings(SceneSettings.Performance performance) {
        return new SceneSettings(false, false, false, false, 0, 0, 0, 0, 0, performance);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private record SavedOptions(CloudStatus clouds, boolean oit, int renderDistance, boolean hudHidden) { }
}
