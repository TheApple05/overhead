package dev.overhead.qa;

import com.mojang.blaze3d.platform.NativeImage;
import com.google.gson.GsonBuilder;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;

/** Actual vanilla/Sodium fluid rendering of equal-biome pools with different depths. */
public final class WaterDepthVisualFixture {
    private WaterDepthVisualFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        ExpandedSettings original = OverheadClient.config().expanded();
        try {
            world.getServer().runCommand("fill -14 64 -10 14 79 15 minecraft:stone");
            world.getServer().runCommand("fill -14 80 -10 14 85 15 minecraft:air");
            world.getServer().runCommand("fill -12 79 -8 -2 79 13 minecraft:water");
            world.getServer().runCommand("fill 2 67 -8 12 79 13 minecraft:water");
            world.getServer().runCommand("tp @p 0 84 -18 0 28");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick step 140");
            context.waitTicks(145);
            setTint(context, world, original, false);
            int[] unchanged = colors(context);
            Path before = capture(context, output, "water-depth-disabled");
            setTint(context, world, original, true);
            int[] shaded = colors(context);
            Path after = capture(context, output, "water-depth-enabled");
            if (unchanged[0] != shaded[0]) throw new AssertionError("Shallow water lost its original biome tint");
            if (brightness(shaded[1]) >= brightness(unchanged[1])) throw new AssertionError("Deep water was not darkened");
            long darkerPixels = darkerPixels(before, after);
            var report = new LinkedHashMap<String, Object>();
            report.put("status", darkerPixels >= 1000 ? "passed" : "shader_does_not_preserve_depth_tint");
            report.put("strength", .65);
            report.put("shallowDisabled", String.format("#%06x", unchanged[0] & 0xffffff));
            report.put("shallowEnabled", String.format("#%06x", shaded[0] & 0xffffff));
            report.put("deepDisabled", String.format("#%06x", unchanged[1] & 0xffffff));
            report.put("deepEnabled", String.format("#%06x", shaded[1] & 0xffffff));
            report.put("nativeDarkerPixels", darkerPixels);
            report.put("method", "Production color hook plus native pool screenshots; source water at depths 1 and 13.");
            Files.writeString(output.resolve("water-depth-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            if (darkerPixels < 1000 && System.getProperty("overhead.qa.shaderPack", "").isEmpty()) {
                throw new AssertionError("Native fluid mesh did not darken: " + darkerPixels);
            }
        } finally {
            context.runOnClient(client -> OverheadClient.config().save(OverheadClient.config().get(), original));
            context.waitTicks(3);
        }
    }

    private static void setTint(ClientGameTestContext context, TestSingleplayerContext world,
                                ExpandedSettings original, boolean enabled) throws Exception {
        context.runOnClient(client -> OverheadClient.config().save(OverheadClient.config().get(), original
                .with(ExpandedSettings.Effect.DEPTH_WATER_TINT, enabled).withDepthWaterStrength(.65)));
        context.waitTicks(10);
        world.getConnection().waitForChunksRender(false);
        context.waitTicks(5);
    }

    private static int[] colors(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            var shallow = new BlockPos(-7, 79, 0);
            var deep = new BlockPos(7, 79, 0);
            var cache = new RenderRegionCache();
            return new int[]{
                    BiomeColors.getAverageWaterColor(cache.createRegion(client.level, SectionPos.asLong(shallow)), shallow),
                    BiomeColors.getAverageWaterColor(cache.createRegion(client.level, SectionPos.asLong(deep)), deep)};
        });
    }

    private static int brightness(int color) {
        return ((color >> 16) & 255) + ((color >> 8) & 255) + (color & 255);
    }

    private static Path capture(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
    }

    private static long darkerPixels(Path before, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before));
             NativeImage b = NativeImage.read(Files.newInputStream(after))) {
            long darker = 0;
            // The deep pool occupies the left half. A large brightness change distinguishes tint
            // from tiny texture animation differences; the matching color-hook assertions run above.
            for (int y = 80; y < a.getHeight() / 2; y++) for (int x = 0; x < a.getWidth() / 2; x++) {
                if (brightness(a.getPixel(x, y)) - brightness(b.getPixel(x, y)) > 50) darker++;
            }
            return darker;
        }
    }
}
