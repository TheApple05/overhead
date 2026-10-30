package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** QA-only lossless framebuffer sequence and video with actual variable frame timestamps. */
public final class NativeGameplayRecorder implements AutoCloseable {
    private record Frame(int index, int clientTick, double routeDistance, double seconds, String file) { }
    private final Path directory, video, encoder;
    private final String recordingName;
    private final List<Frame> frames = new ArrayList<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final NativePngCompression compression;
    private final ThreadPoolExecutor writer;
    private final String startedUtc = Instant.now().toString();
    private volatile Throwable failure;
    private long firstNanos;
    private boolean stopping;

    public NativeGameplayRecorder(Path output, String name, Path encoder) throws IOException {
        this.recordingName=name;
        this.encoder = encoder.toAbsolutePath();
        this.video = output.resolve(name + ".mp4").toAbsolutePath();
        this.directory = output.resolve(name + "-frames").toAbsolutePath();
        Files.createDirectories(directory);
        if (!Files.isRegularFile(this.encoder)) throw new IOException("Missing explicitly selected video encoder: " + this.encoder);
        compression = NativePngCompression.acquire();
        writer = new ThreadPoolExecutor(3, 3, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(12), runnable -> {
                    Thread thread = new Thread(runnable, "overhead-qa-frame-writer");
                    thread.setDaemon(true); return thread;
                }, new ThreadPoolExecutor.AbortPolicy()) {
            @Override protected void terminated() {
                try { compression.close(); }
                finally { super.terminated(); }
            }
        };
    }

    public Map<String, Object> compressionReport() { return compression.report(); }

    /** Called every second live client tick on the render thread; GPU readback remains asynchronous. */
    public void capture(Minecraft client, int tick, double distance) {
        if (stopping || failure != null) return;
        long now = System.nanoTime();
        if (firstNanos == 0) firstNanos = now;
        int index = frames.size();
        String file = String.format("frame-%06d.png", index);
        if (Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY)) NaturalAnimalReceipt.capture(recordingName,index,tick,distance,client);
        frames.add(new Frame(index, tick, distance, (now - firstNanos) / 1e9, file));
        inFlight.incrementAndGet();
        try {
            Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
                try {
                    writer.execute(() -> {
                        try (image) { image.writeToFile(directory.resolve(file)); }
                        catch (Throwable error) { failure = error; }
                        finally { inFlight.decrementAndGet(); }
                    });
                } catch (Throwable error) {
                    image.close(); inFlight.decrementAndGet(); failure = error;
                }
            });
        } catch (Throwable error) { inFlight.decrementAndGet(); failure = error; }
    }

    public void stop() { stopping = true; }
    public boolean drained() { return inFlight.get() == 0; }
    public void failureCheck() { if (failure != null) throw new RuntimeException("Framebuffer gameplay recording failed; no frames are silently discarded", failure); }

    /** Runs on the test thread after capture is stopped and all GPU callbacks/writes have completed. */
    public Map<String, Object> finish() throws Exception {
        stop(); failureCheck();
        if (!drained()) throw new IllegalStateException("Gameplay framebuffer callbacks have not drained");
        writer.shutdown();
        if (!writer.awaitTermination(30, TimeUnit.SECONDS)) throw new IOException("Gameplay PNG writer did not finish");
        if (frames.size() < 2) throw new IOException("Gameplay recording contains fewer than two consecutive native frames");
        StringBuilder manifest = new StringBuilder("ffconcat version 1.0\n");
        double largestGap = 0;
        for (int i = 0; i < frames.size(); i++) {
            Frame frame = frames.get(i);
            double duration = i + 1 < frames.size() ? frames.get(i + 1).seconds - frame.seconds : .1;
            largestGap = Math.max(largestGap, duration);
            manifest.append("file '").append(frame.file).append("'\n");
            manifest.append("duration ").append(String.format(java.util.Locale.ROOT, "%.9f", duration)).append('\n');
        }
        // The concat demuxer requires the final file again to honor its duration.
        manifest.append("file '").append(frames.getLast().file).append("'\n");
        Path input = directory.resolve("timeline.ffconcat");
        Files.writeString(input, manifest.toString());
        Files.writeString(directory.resolve("timestamps.json"), new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                "startedUtc", startedUtc, "source", "Minecraft mainRenderTarget Screenshot.takeScreenshot; original full-resolution native pixels",
                "method", "every two consecutive live client ticks; asynchronous lossless PNGs; frame timestamps measured on the monotonic clock; no station montage, time acceleration, color edits or silent dropped frames",
                "pngCompression", compression.report(), "frames", frames)));
        Process process = new ProcessBuilder(encoder.toString(), "-hide_banner", "-nostdin", "-n", "-safe", "1",
                "-f", "concat", "-i", input.toString(), "-fps_mode", "vfr", "-an", "-c:v", "libx264",
                "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", "-movflags", "+faststart", video.toString())
                .redirectErrorStream(true).redirectOutput(directory.resolve("encoding.log").toFile()).start();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroy(); throw new IOException("Native gameplay encoding exceeded 60 seconds; retained PNG sequence is complete");
        }
        if (process.exitValue() != 0 || !Files.isRegularFile(video) || Files.size(video) < 1024)
            throw new IOException("Native gameplay encoding failed; see " + directory.resolve("encoding.log"));
        var result = new LinkedHashMap<String, Object>(Map.of("status", "captured_native_framebuffer_and_encoded", "video", video.toString(),
                "rawFrameDirectory", directory.toString(), "timestamps", directory.resolve("timestamps.json").toString(),
                "frames", frames.size(), "firstRouteDistance", frames.getFirst().routeDistance,
                "lastRouteDistance", frames.getLast().routeDistance, "durationSeconds", frames.getLast().seconds,
                "maximumFrameGapSeconds", largestGap, "timingExclusion", "separate evidence traversal; recording excluded from performance passes"));
        result.put("pngCompression", compression.report());
        return result;
    }

    @Override public void close() {
        stopping = true;
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS))
                throw new IllegalStateException("Bounded PNG writer did not terminate; compression lease remains until writer termination");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while draining bounded PNG writer; compression lease remains until writer termination", error);
        }
    }
}
