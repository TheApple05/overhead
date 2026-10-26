package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import org.lwjgl.stb.STBImageWrite;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.InflaterInputStream;

/** Explicit offscreen CPU/native regression. Starts no Minecraft client or graphics context. */
public final class NativePngCaptureRegression {
    private NativePngCaptureRegression() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Select a fresh disposable output directory");
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectory(output);
        int originalLevel = STBImageWrite.stbi_write_png_compression_level.get(0);
        int originalFilter = STBImageWrite.stbi_write_force_png_filter.get(0);
        var result = new LinkedHashMap<String, Object>();
        try (NativeImage original = new NativeImage(512, 256, false)) {
            for (int y = 0; y < original.getHeight(); y++) for (int x = 0; x < original.getWidth(); x++) {
                // Includes zero-alpha RGB, gradients, edges and repeatable high-frequency detail.
                int a = y & 255, r = x & 255, g = (x * 17 + y * 29) & 255, b = ((x ^ y) * 31) & 255;
                original.setPixel(x, y, a << 24 | r << 16 | g << 8 | b);
            }
            STBImageWrite.stbi_write_png_compression_level.put(0, 8);
            STBImageWrite.stbi_write_force_png_filter.put(0, -1);
            Path standard = output.resolve("stb-level-8-adaptive.png"), low = output.resolve("stb-level-1-filter-none.png");
            original.writeToFile(standard);
            try (NativePngCompression lease = NativePngCompression.acquire()) {
                require(STBImageWrite.stbi_write_png_compression_level.get(0) == 1, "Low compression setting was not applied");
                require(STBImageWrite.stbi_write_force_png_filter.get(0) == 0, "PNG filter None was not applied");
                try {
                    NativePngCompression.acquire();
                    throw new AssertionError("Overlapping compression leases were accepted");
                } catch (IllegalStateException expected) { /* process-global scope must be exclusive */ }
                original.writeToFile(low);
            }
            require(STBImageWrite.stbi_write_png_compression_level.get(0) == 8, "Successful lease did not restore its previous value");
            require(STBImageWrite.stbi_write_force_png_filter.get(0) == -1, "Successful lease did not restore its previous filter");
            verifyPixels(original, standard);
            verifyPixels(original, low);
            verifyNoneScanlineFilters(low, original.getWidth(), original.getHeight());
            STBImageWrite.stbi_write_png_compression_level.put(0, 7);
            STBImageWrite.stbi_write_force_png_filter.put(0, 2);
            try {
                try (NativePngCompression ignored = NativePngCompression.acquire()) {
                    throw new IOException("Expected synthetic write failure");
                }
            } catch (IOException expected) { /* failure cleanup is part of the contract */ }
            require(STBImageWrite.stbi_write_png_compression_level.get(0) == 7, "Failed lease did not restore the exact prior value");
            require(STBImageWrite.stbi_write_force_png_filter.get(0) == 2, "Failed lease did not restore the exact prior filter");
            verifyBoundedWriterLifetime(output, standard);
            result.put("status", "passed");
            result.put("pixelsComparedPerImage", original.getWidth() * original.getHeight());
            result.put("decodedPixelsEqualOriginalDefaultAndLevel1FilterNone", true);
            result.put("everySelectedPngScanlineUsesFilterNone", true);
            result.put("transparentRgbPreserved", true);
            result.put("overlappingLeasesRejected", true);
            result.put("failureAndWriterTerminationRestoreExactPreviousValue", true);
            result.put("boundedWriter", Map.of("workers", 3, "queuedTasks", 12, "sixteenthConcurrentTaskRejected", true));
            result.put("originalStbCompressionLevel", originalLevel);
            result.put("originalStbPngFilter", originalFilter);
            result.put("pngSizes", Map.of("level8Adaptive", Files.size(standard), "level1FilterNone", Files.size(low)));
            result.put("scope", "CPU/offscreen NativeImage PNG encode/decode and recorder lifetime only; no graphics context, gameplay capture or throughput acceptance");
        } finally {
            STBImageWrite.stbi_write_png_compression_level.put(0, originalLevel);
            STBImageWrite.stbi_write_force_png_filter.put(0, originalFilter);
        }
        require(STBImageWrite.stbi_write_png_compression_level.get(0) == originalLevel, "Regression did not restore process state");
        require(STBImageWrite.stbi_write_force_png_filter.get(0) == originalFilter, "Regression did not restore the process filter");
        Files.writeString(output.resolve("result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
        System.out.println("Native PNG regression passed: exact RGBA pixels, exclusive scope, bounded queue, restored global state.");
    }

    private static void verifyPixels(NativeImage original, Path file) throws Exception {
        try (var stream = Files.newInputStream(file); NativeImage decoded = NativeImage.read(stream)) {
            require(decoded.getWidth() == original.getWidth() && decoded.getHeight() == original.getHeight(), "PNG dimensions changed");
            for (int y = 0; y < original.getHeight(); y++) for (int x = 0; x < original.getWidth(); x++)
                require(original.getPixel(x, y) == decoded.getPixel(x, y), "Decoded RGBA pixel changed at " + x + "," + y);
        }
    }

    private static void verifyNoneScanlineFilters(Path file, int width, int height) throws Exception {
        var compressed = new ByteArrayOutputStream();
        try (var input = new DataInputStream(Files.newInputStream(file))) {
            input.readNBytes(8);
            while (input.available() > 0) {
                int length = input.readInt();
                String type = new String(input.readNBytes(4), StandardCharsets.US_ASCII);
                byte[] chunk = input.readNBytes(length);
                input.readInt();
                if (type.equals("IDAT")) compressed.write(chunk);
                if (type.equals("IEND")) break;
            }
        }
        try (var inflated = new InflaterInputStream(new ByteArrayInputStream(compressed.toByteArray()))) {
            byte[] scanlines = inflated.readAllBytes();
            int stride = width * 4 + 1;
            require(scanlines.length == stride * height, "Unexpected RGBA PNG scanline dimensions");
            for (int y = 0; y < height; y++) require(scanlines[y * stride] == 0, "Selected PNG still uses an adaptive filter");
        }
    }

    private static void verifyBoundedWriterLifetime(Path output, Path existingFile) throws Exception {
        var started = new CountDownLatch(3);
        var release = new CountDownLatch(1);
        var closeFailure = new AtomicReference<Throwable>();
        NativeGameplayRecorder recorder = new NativeGameplayRecorder(output, "lifetime-only", existingFile);
        var field = NativeGameplayRecorder.class.getDeclaredField("writer");
        field.setAccessible(true);
        var writer = (ThreadPoolExecutor) field.get(recorder);
        Thread closer = null;
        try {
            for (int i = 0; i < 3; i++) writer.execute(() -> {
                started.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Writer release timed out");
                } catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
            });
            require(started.await(5, TimeUnit.SECONDS), "Three bounded workers did not start");
            for (int i = 0; i < 12; i++) writer.execute(() -> { });
            try {
                writer.execute(() -> { });
                throw new AssertionError("PNG writer accepted more than three active and twelve queued tasks");
            } catch (RejectedExecutionException expected) { /* no drop policy or queue growth */ }
            closer = new Thread(() -> { try { recorder.close(); } catch (Throwable error) { closeFailure.set(error); } }, "qa-recorder-close-regression");
            closer.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (!writer.isShutdown() && System.nanoTime() < deadline) Thread.onSpinWait();
            require(writer.isShutdown(), "Recorder close did not shut down its writer");
            require(STBImageWrite.stbi_write_png_compression_level.get(0) == 1, "Compression restored while writer tasks were live");
            require(STBImageWrite.stbi_write_force_png_filter.get(0) == 0, "Filter restored while writer tasks were live");
        } finally {
            release.countDown();
            if (closer != null) closer.join(5_000);
            recorder.close();
        }
        require(closer != null && !closer.isAlive(), "Recorder close did not finish");
        require(closeFailure.get() == null, "Recorder close failed: " + closeFailure.get());
        require(STBImageWrite.stbi_write_png_compression_level.get(0) == 7, "Recorder did not restore the exact preceding level");
        require(STBImageWrite.stbi_write_force_png_filter.get(0) == 2, "Recorder did not restore the exact preceding filter");
        require(Boolean.TRUE.equals(recorder.compressionReport().get("previousGlobalValueRestored")), "Restoration was not reported");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
