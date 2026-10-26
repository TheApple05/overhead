package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Paired native measurements of a fixed high-cap scene at the actual launch resolution. */
public final class NativePerformanceFixture {
    private NativePerformanceFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output,
                           AtomicReference<SceneSnapshot> visible, OverheadRenderer renderer) throws Exception {
        if (!Boolean.getBoolean("overhead.qa.measure")) return;
        world.getServer().runCommand("tp @p 0 80 0 0 -12");
        world.getServer().runCommand("time set 6000");
        world.getServer().runCommand("weather clear");
        world.getServer().runCommand("tick step 140");
        context.waitTicks(145);
        context.runOnClient(client -> {
            client.options.cloudStatus().set(CloudStatus.OFF);
            client.options.improvedTransparency().set(true);
        });
        world.getConnection().waitForChunksRender(false);
        SceneSnapshot maximum = maximumScene();
        var ambient = new ArrayList<AmbientQuad>();
        for (int i = 0; i < 2048; i++) {
            double x = (i % 64) * 1.2 - 38, y = 83 + (i / 64) * .7, z = 65 + (i % 9) * .1;
            ambient.add(new AmbientQuad(new Vec3d(x, y, z), new Vec3d(x + .6, y, z),
                    new Vec3d(x + .6, y + .3, z), new Vec3d(x, y + .3, z), 0x55c4d9d3, false));
        }
        var phases = new ArrayList<Map<String, Object>>();
        try {
            // ABBA helps expose drift rather than relying on one unpaired FPS number.
            for (boolean enabled : new boolean[]{false, true, true, false}) {
                visible.set(enabled ? maximum : SceneSnapshot.empty(0));
                context.runOnClient(client -> renderer.setEnvironmentSupplier(enabled ? () -> ambient : List::of));
                context.waitTicks(20);
                context.runOnClient(client -> NativeFrameProfiler.begin(240));
                context.waitFor(client -> NativeFrameProfiler.done(), 1200);
                phases.add(context.computeOnClient(client -> Map.of("enabled", enabled,
                        "width", client.gameRenderer.mainRenderTarget().width,
                        "height", client.gameRenderer.mainRenderTarget().height,
                        "timing", NativeFrameProfiler.result())));
                context.runOnClient(client -> NativeFrameProfiler.close());
            }
            Files.writeString(output.resolve("native-performance.json"), new GsonBuilder().setPrettyPrinting().create()
                    .toJson(Map.of("status", "measured", "phases", phases,
                            "fixture", "48 birds, 2x192 trail segments, 1 aircraft, 2048 ambient quads; fixed original geometry, OIT on, clouds off, 12 chunks.",
                            "method", "ABBA off/on native world-render GPU timestamp queries and CPU wall time, 120 warmup +240 samples per phase; geometry CPU measured separately by test-only instrumentation.",
                            "limits", "Whole-world GPU differences include noise and driver scheduling; excludes evolving simulation and water-mesh rebuilds. One workstation, not a universal performance guarantee.")));
        } finally {
            visible.set(SceneSnapshot.empty(0));
            context.runOnClient(client -> { renderer.setEnvironmentSupplier(List::of); NativeFrameProfiler.close(); });
        }
    }

    private static SceneSnapshot maximumScene() {
        var birds = new ArrayList<SceneSnapshot.Bird>();
        for (int i = 0; i < 48; i++) {
            var p = new Vec3d((i % 12) * 4 - 22, 105 + i / 12, 80 + i % 7);
            birds.add(new SceneSnapshot.Bird(i, BirdType.values()[i % 4], p, p, .2f, 0, 0, (float) Math.sin(i), 1, 1));
        }
        var trails = new ArrayList<SceneSnapshot.Trail>();
        for (int j = 0; j < 2; j++) {
            var segments = new ArrayList<SceneSnapshot.Segment>();
            for (int i = 0; i < 192; i++) {
                var p = new Vec3d((i - 96) * .7, 120 + j * 10, 130);
                segments.add(new SceneSnapshot.Segment(p, p, 1.2f, .4f, 0));
            }
            trails.add(new SceneSnapshot.Trail(j, segments));
        }
        var aircraft = new Vec3d(67, 120, 130);
        return new SceneSnapshot(90, birds, trails,
                List.of(new SceneSnapshot.Aircraft(1, aircraft, aircraft, 0, 1)), List.of(), List.of(), List.of(), List.of());
    }
}
