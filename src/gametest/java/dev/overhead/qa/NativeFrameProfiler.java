package dev.overhead.qa;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuQueryPool;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Test-only native GPU timestamp brackets; never loaded or packaged in the release mod. */
public final class NativeFrameProfiler {
    private static GpuQueryPool pool;
    private static CommandEncoder encoder;
    private static boolean active, pending, recording, prepared, stoppedAtBoundary;
    private static long cpuStart, pendingCpu, pendingExtraction, pendingExtractionBytes, pendingExtractionCalls,
            lastWorldStart, pendingFrameInterval, lastWorldFrameInterval;
    private static int warmup, target;
    private static final AtomicLong extraction = new AtomicLong();
    private static final AtomicLong extractionBytes = new AtomicLong(), extractionCalls = new AtomicLong();
    private static final List<Long> cpu = new ArrayList<>(), gpu = new ArrayList<>(), geometry = new ArrayList<>(), frameIntervals = new ArrayList<>();
    private static final List<Long> geometryBytes = new ArrayList<>(), geometryCalls = new ArrayList<>();
    private static boolean allocationObserved;
    private static long observedWorldFrames, deferredGpuWorldFrames, submittedTimestampPairs, resolvedTimestampPairs;
    private static int allFrameWarmup;
    private static final AtomicLong allExtraction = new AtomicLong(), allExtractionBytes = new AtomicLong(), allExtractionCalls = new AtomicLong();
    private static final List<Long> allGeometry = new ArrayList<>(), allGeometryBytes = new ArrayList<>(), allGeometryCalls = new ArrayList<>();

    private NativeFrameProfiler() { }

    public static void begin(int samples) {
        prepare(samples);
        startPrepared();
    }

    /** Allocate GPU query resources outside a deterministic benchmark's warm/measurement boundaries. */
    public static void prepare(int samples) {
        close();
        RenderWorkProfiler.prepare();
        pool = RenderSystem.getDevice().createTimestampQueryPool(2);
        cpu.clear(); gpu.clear(); geometry.clear(); frameIntervals.clear(); geometryBytes.clear(); geometryCalls.clear();
        extraction.set(0); extractionBytes.set(0); extractionCalls.set(0); allocationObserved = false;
        allExtraction.set(0); allExtractionBytes.set(0); allExtractionCalls.set(0);
        allGeometry.clear(); allGeometryBytes.clear(); allGeometryCalls.clear(); allFrameWarmup = 120;
        observedWorldFrames = 0; deferredGpuWorldFrames = 0; submittedTimestampPairs = 0; resolvedTimestampPairs = 0;
        lastWorldStart = 0; lastWorldFrameInterval = 0;
        warmup = 120; target = samples; prepared = true; stoppedAtBoundary = false;
    }

    public static void startPrepared() {
        if (!prepared || active || recording || pending) throw new IllegalStateException("Native profiler start is not balanced with preparation");
        active = true;
        RenderWorkProfiler.start();
    }

    /** Stop new observations at an END_CLIENT_TICK boundary; retain submitted resources until close. */
    public static void stopCollection() {
        if (!active || recording || stoppedAtBoundary) throw new IllegalStateException("Native profiler stop is not at a balanced world-frame boundary");
        RenderWorkProfiler.stop();
        active = false; stoppedAtBoundary = true;
    }

    public static boolean done() { return cpu.size() >= target; }
    public static boolean isActive() { return active; }
    public static void addExtraction(long nanos) { addExtraction(nanos, -1); }
    public static void addExtraction(long nanos, long allocatedBytes) {
        if (!active) return;
        extraction.addAndGet(nanos); extractionCalls.incrementAndGet();
        allExtraction.addAndGet(nanos); allExtractionCalls.incrementAndGet();
        if (allocatedBytes >= 0) {
            extractionBytes.addAndGet(allocatedBytes); allExtractionBytes.addAndGet(allocatedBytes); allocationObserved = true;
        }
    }

    public static void beforeWorldRender() {
        if (!active) return;
        observedWorldFrames++;
        long worldStart = System.nanoTime();
        long frameInterval = lastWorldStart == 0 ? 0 : worldStart - lastWorldStart;
        lastWorldStart = worldStart;
        lastWorldFrameInterval = frameInterval;
        if (pending) {
            var values = pool.getValues(0, 2);
            if (values[0].isEmpty() || values[1].isEmpty()) {
                deferredGpuWorldFrames++;
                extraction.set(0); extractionBytes.set(0); extractionCalls.set(0); return;
            }
            resolvedTimestampPairs++;
            long duration = (long) ((values[1].getAsLong() - values[0].getAsLong())
                    * RenderSystem.getDevice().getDeviceInfo().timestampPeriod());
            if (warmup > 0) warmup--;
            else {
                cpu.add(pendingCpu); gpu.add(duration); geometry.add(pendingExtraction);
                geometryBytes.add(pendingExtractionBytes); geometryCalls.add(pendingExtractionCalls);
                frameIntervals.add(pendingFrameInterval);
            }
            pending = false;
        }
        if (done()) {
            if (RenderWorkProfiler.enabled()) throw new IllegalStateException("Timing GPU target reached before the controlled live-tick boundary");
            active = false; return;
        }
        pendingExtraction = extraction.getAndSet(0);
        pendingExtractionBytes = extractionBytes.getAndSet(0);
        pendingExtractionCalls = extractionCalls.getAndSet(0);
        pendingFrameInterval = frameInterval;
        encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.writeTimestamp(pool, 0);
        submittedTimestampPairs++;
        cpuStart = System.nanoTime();
        recording = true;
    }

    public static void afterWorldRender() {
        // Geometry CPU/allocation attribution samples every world frame, even
        // when a preceding asynchronous GPU timestamp pair is not ready yet.
        if (active) {
            long nanos = allExtraction.getAndSet(0), bytes = allExtractionBytes.getAndSet(0), calls = allExtractionCalls.getAndSet(0);
            if (allFrameWarmup > 0) allFrameWarmup--;
            else { allGeometry.add(nanos); allGeometryBytes.add(bytes); allGeometryCalls.add(calls); }
        }
        if (recording) {
            pendingCpu = System.nanoTime() - cpuStart;
            encoder.writeTimestamp(pool, 1);
            encoder = null; recording = false; pending = true;
        }
        // Same completed-world callback/120-frame warmup, including deferred GPU-query frames.
        // Bookkeeping follows the GPU/CPU bracket so its own ledger writes do not extend that bracket.
        RenderWorkProfiler.afterWorld();
    }

    public static Map<String, Object> result() {
        var result = new LinkedHashMap<String, Object>(Map.of("samples", cpu.size(), "warmupSamples", 120,
                "renderCpu", stats(cpu), "gpuWorldRender", stats(gpu), "overheadGeometryCpu", stats(geometry),
                "worldFrameInterval", stats(frameIntervals),
                "gpuQueryCoverage", Map.of("observedWorldFrames", observedWorldFrames,
                        "submittedTimestampPairs", submittedTimestampPairs, "deferredWorldFrames", deferredGpuWorldFrames,
                        "resolvedTimestampPairs", resolvedTimestampPairs, "acceptedSamples", cpu.size(),
                        "bracketedFraction", observedWorldFrames == 0 ? 0. : submittedTimestampPairs / (double) observedWorldFrames,
                        "scope", "GPU timings cover resolved timestamp samples, not every rendered frame; deferred counts disclose asynchronous query sampling"),
                "allWorldFrameGeometry", Map.of("samples", allGeometry.size(), "warmupWorldFrames", 120,
                        "cpu", stats(allGeometry), "allocatedBytes", counts(allGeometryBytes), "extractionCalls", counts(allGeometryCalls)),
                "overheadGeometryAllocation", Map.of("available", allocationObserved, "bytesPerAcceptedWorldFrame", counts(geometryBytes),
                        "extractionsPerAcceptedWorldFrame", counts(geometryCalls),
                        "scope", "ThreadMXBean allocated-byte deltas around actual SceneGeometry.extract calls; test-only instrumentation, not whole-process allocation"),
                "collectionBoundary", Map.of("stoppedAtLiveTickBoundary", stoppedAtBoundary,
                        "unresolvedTailTimestampPair", pending,
                        "scope", "A final asynchronous GPU query may remain unresolved at the tick boundary; no post-boundary samples or new queries are accepted, and resources remain owned until cleanup")));
        if (RenderWorkProfiler.enabled()) {
            var work = RenderWorkProfiler.result();
            if (((Number) work.get("samples")).intValue() != allGeometry.size())
                throw new IllegalStateException("Render-work and legacy extraction frame cohorts differ");
            result.put("allWorldFrameOverheadWork", work);
        }
        return result;
    }

    public static Map<String, Object> framePacing() {
        return Map.of("lastWorldStartNanos", lastWorldStart, "lastWorldIntervalNanos", lastWorldFrameInterval,
                "lastWorldIntervalMs", lastWorldFrameInterval / 1e6, "acceptedSamples", cpu.size(),
                "pendingGpuTimestamp", pending, "active", active);
    }

    private static Map<String, Double> stats(List<Long> samples) {
        long[] sorted = samples.stream().mapToLong(Long::longValue).toArray();
        if (sorted.length == 0) throw new IllegalStateException("No native timing samples");
        Arrays.sort(sorted);
        return Map.of("meanMs", Arrays.stream(sorted).average().orElseThrow() / 1e6,
                "p50Ms", sorted[sorted.length / 2] / 1e6,
                "p95Ms", sorted[(int) (sorted.length * .95)] / 1e6);
    }

    private static Map<String, Double> counts(List<Long> samples) {
        long[] sorted = samples.stream().mapToLong(Long::longValue).toArray();
        if (sorted.length == 0) return Map.of("mean", 0., "p50", 0., "p95", 0., "maximum", 0.);
        Arrays.sort(sorted);
        return Map.of("mean", Arrays.stream(sorted).average().orElse(0), "p50", (double) sorted[sorted.length / 2],
                "p95", (double) sorted[Math.min(sorted.length - 1, (int) (sorted.length * .95))], "maximum", (double) sorted[sorted.length - 1]);
    }

    public static void close() {
        RenderWorkProfiler.close();
        active = false; recording = false; pending = false; prepared = false; encoder = null;
        if (pool != null) { pool.close(); pool = null; }
    }
}
