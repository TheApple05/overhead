package dev.overhead.qa;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/** QA-only, completed-main-frame Java span attribution; no GPU or production state is owned here. */
public final class RenderWorkProfiler {
    public static final String SCOPE = "overhead-owned-java-entrypoints-v1";
    private static final String BASELINE_RENDERER_SHA = "393d05950238e117bbdb9163527b610b737fb3f5331d40b6b032f193e3291cad";
    static final int WARMUP = 120, CAPACITY = 65_536;
    public enum Stage {
        FRAME_SETUP("frameSetup"), EXTRACTION("extraction"), SUBMISSION("submission"), EMISSION("emission"),
        EMIT_NATIVE("emitNative"), EMIT_LOD("emitLod"), EMIT_IRIS_ENTITY("emitIrisEntity"), EMIT_IRIS_PARTICLE("emitIrisParticle");
        final String key;
        Stage(String key) { this.key = key; }
    }
    static final Stage[] STAGES = Stage.values();
    private static Collector collector;
    private static Map<String, Object> abi;
    private RenderWorkProfiler() { }

    /** Expensive allocation/ABI setup belongs outside all warm and measured tick boundaries. */
    public static void prepare() {
        collector = null; abi = null;
        if (!Boolean.getBoolean("overhead.qa.earlyOceanTimingOnly")) return;
        try { abi = prevalidateAbi(); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException("Incomplete render-work ABI", error); }
        var bean = ManagementFactory.getThreadMXBean();
        var allocated = bean instanceof com.sun.management.ThreadMXBean value && value.isThreadAllocatedMemorySupported() ? value : null;
        if (allocated != null && !allocated.isThreadAllocatedMemoryEnabled()) allocated.setThreadAllocatedMemoryEnabled(true);
        long owner = Thread.currentThread().threadId();
        LongSupplier bytes = allocated == null ? () -> -1 : () -> allocated.getThreadAllocatedBytes(owner);
        bytes.getAsLong();
        collector = new Collector(System::nanoTime, bytes, () -> Thread.currentThread().threadId(),
                allocated != null, Boolean.TRUE.equals(abi.get("frameSetupPresent")), WARMUP, CAPACITY);
    }
    public static void start() { if (collector != null) collector.start(); }
    public static void stop() { if (collector != null) collector.stop(); }
    public static void close() { if (collector != null) collector.active = false; }
    public static boolean enabled() { return collector != null; }
    public static void beforeExtractionCall() { if (collector != null) collector.beginFrame(); }
    public static void extractionStarted() { if (collector != null) collector.verifyExtractionStart(); }
    public static void extractionFinished() { if (collector != null) collector.finishExtraction(); }
    public static void beforeWorld() { if (collector != null) collector.beginWorld(); }
    public static void afterWorld() { if (collector != null) collector.finishWorld(); }
    public static void presentationFinished() { if (collector != null) collector.finishPresentation(); }
    public static void enter(Stage stage) { if (collector != null) collector.enter(stage); }
    public static void exit(Stage stage) { if (collector != null) collector.exit(stage); }
    public static Map<String, Object> result() {
        if (collector == null) throw new IllegalStateException("Render work was not enabled for this timing run");
        var result = collector.result(); result.put("abi", abi); return result;
    }

    /** Exact owned-entry-point inventory: absent setup is allowed only for the pinned0.2.1 class. */
    public static Map<String, Object> prevalidateAbi() throws ReflectiveOperationException {
        ClassLoader loader = RenderWorkProfiler.class.getClassLoader();
        Class<?> renderer = Class.forName("dev.overhead.render.OverheadRenderer", false, loader);
        Class<?> geometry = Class.forName("dev.overhead.render.SceneGeometry", false, loader);
        Class<?> packed = Class.forName("dev.overhead.render.SceneGeometry$Packed", false, loader);
        Class<?> extractionContext = Class.forName("net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext", false, loader);
        Class<?> renderContext = Class.forName("net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext", false, loader);
        Class<?> vertex = Class.forName("com.mojang.blaze3d.vertex.VertexConsumer", false, loader);
        Class<?> matrix = Class.forName("org.joml.Matrix4fc", false, loader);
        var inventory = new LinkedHashMap<String, Object>();
        requireMethod(renderer, "lambda$register$0", false, extractionContext);
        requireMethod(renderer, "submit", false, renderContext);
        validateQueuedCallbackNames(Arrays.stream(renderer.getDeclaredMethods()).map(Method::getName)
                .filter(name -> name.startsWith("lambda$submit$")).sorted().toList());
        for (int i = 0; i < 3; i++) {
            Method method = unique(renderer, "lambda$submit$" + i);
            String parameters = String.join(",", Arrays.stream(method.getParameterTypes()).map(Class::getName).toList());
            String common = "boolean,dev.overhead.render.IrisCompat$State,dev.overhead.render.SceneGeometry,org.joml.Matrix4f,com.mojang.blaze3d.vertex.PoseStack$Pose,com.mojang.blaze3d.vertex.VertexConsumer";
            String preview5 = "org.joml.Matrix4f,dev.overhead.render.DepthHandle,boolean,dev.overhead.render.IrisCompat$State,dev.overhead.render.SceneGeometry,com.mojang.blaze3d.vertex.PoseStack$Pose,com.mojang.blaze3d.vertex.VertexConsumer";
            if (method.getReturnType() != void.class || !Modifier.isStatic(method.getModifiers())
                    || !(parameters.equals(common) || parameters.equals(preview5)
                    || parameters.equals("dev.overhead.render.OverheadRenderer$FrameState," + common)))
                throw new IllegalStateException("Unknown queued geometry callback ABI");
            inventory.put(method.getName(), parameters);
        }
        requireMethod(packed, "emit", false, vertex); requireMethod(packed, "emitLod", false, vertex, matrix);
        requireMethod(packed, "emitIrisEntity", false, vertex); requireMethod(packed, "emitIrisParticle", false, vertex);
        unique(geometry, "extract");
        boolean setup = Arrays.stream(renderer.getDeclaredMethods()).anyMatch(method -> method.getName().equals("beginRenderFrame"));
        String rendererHash;
        try (var input = loader.getResourceAsStream("dev/overhead/render/OverheadRenderer.class")) {
            if (input == null) throw new IllegalStateException("Missing original renderer class resource");
            rendererHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
        } catch (Exception error) { throw new IllegalStateException("Cannot identify renderer ABI resource", error); }
        if (setup) requireMethod(renderer, "beginRenderFrame", true);
        else if (!rendererHash.equals(BASELINE_RENDERER_SHA)) throw new IllegalStateException("Unknown renderer lacks a measured frame-setup hook");
        Class<?> game = Class.forName("net.minecraft.client.renderer.GameRenderer", false, loader);
        requireMethod(game, "extract", false, Class.forName("net.minecraft.client.DeltaTracker", false, loader), boolean.class);
        requireMethod(game, "renderLevel", false); requireMethod(game, "render", false);
        return Map.of("verifiedComplete", true, "frameSetupPresent", setup,
                "frameBoundary", "GameRenderer.extract outer WrapMethod before original HEAD injectors",
                "frameSetupState", setup ? "present_required_per_world_frame" : "verified_absent_pinned_baseline021",
                "rendererClassSha256", rendererHash, "queuedCallbacks", inventory,
                "packedMethods", List.of("emit(VertexConsumer)V", "emitLod(VertexConsumer,Matrix4fc)V",
                        "emitIrisEntity(VertexConsumer)V", "emitIrisParticle(VertexConsumer)V"));
    }
    private static Method unique(Class<?> owner, String name) {
        var methods = Arrays.stream(owner.getDeclaredMethods()).filter(method -> method.getName().equals(name)).toList();
        if (methods.size() != 1) throw new IllegalStateException("Missing or overloaded render-work ABI: " + name);
        return methods.getFirst();
    }
    static void validateQueuedCallbackNames(List<String> names) {
        if (!names.equals(List.of("lambda$submit$0", "lambda$submit$1", "lambda$submit$2")))
            throw new IllegalStateException("Unknown or incomplete queued geometry callback inventory");
    }
    private static void requireMethod(Class<?> owner, String name, boolean isStatic, Class<?>... parameters) throws NoSuchMethodException {
        Method method = unique(owner, name);
        if (!method.equals(owner.getDeclaredMethod(name, parameters)))
            throw new IllegalStateException("Unexpected render-work parameters: " + name);
        if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers()) != isStatic)
            throw new IllegalStateException("Unexpected render-work signature: " + name);
    }

    /** Pure primitive ledger so ordering, nesting and stop boundaries are testable without Minecraft. */
    static final class Collector {
        final LongSupplier nanos, bytes, thread;
        final long owner;
        final boolean allocationSupported, setupRequired;
        final int warmup, capacity;
        final long[][] rows;
        final long[] currentCpu = new long[STAGES.length], currentExclusive = new long[STAGES.length],
                currentBytes = new long[STAGES.length], currentExclusiveBytes = new long[STAGES.length], currentCalls = new long[STAGES.length],
                currentMissing = new long[STAGES.length], missing = new long[STAGES.length];
        final long[] starts = new long[STAGES.length], startsBytes = new long[STAGES.length],
                childCpu = new long[STAGES.length], childBytes = new long[STAGES.length];
        final boolean[] open = new boolean[STAGES.length], childrenBytesKnown = new boolean[STAGES.length];
        final Stage[] stack = new Stage[STAGES.length];
        boolean active, frameOpen, extractionStarted, extractionEnded, withinWorld, stopped;
        int depth, samples;
        long completedWorldFrames, discardedNonWorldFrames, discardedNonWorldCpuNs, frameRootCpu, frameRootBytes,
                nestedSpans, violations, startCallbacks, stopCallbacks;
        boolean frameRootBytesKnown = true;
        String failure;

        Collector(LongSupplier nanos, LongSupplier bytes, LongSupplier thread, boolean allocationSupported,
                  boolean setupRequired, int warmup, int capacity) {
            this.nanos = nanos; this.bytes = bytes; this.thread = thread; owner = thread.getAsLong();
            this.allocationSupported = allocationSupported; this.setupRequired = setupRequired;
            this.warmup = warmup; this.capacity = capacity; rows = new long[4 + STAGES.length * 5][capacity];
        }
        void start() { if (active || stopped || startCallbacks != 0) bad("unbalanced start"); checkThread(); active = true; startCallbacks++; }
        void stop() {
            if (!active || stopped || frameOpen || depth != 0) bad("stop outside a completed frame boundary");
            checkThread(); active = false; stopped = true; stopCallbacks++;
        }
        void beginFrame() {
            if (!active) return; checkThread();
            if (frameOpen || depth != 0) bad("nested or unfinished extraction frame");
            frameOpen = true; extractionStarted = false; extractionEnded = false; withinWorld = false;
            Arrays.fill(currentCpu, 0); Arrays.fill(currentExclusive, 0); Arrays.fill(currentBytes, 0);
            Arrays.fill(currentExclusiveBytes, 0); Arrays.fill(currentCalls, 0); Arrays.fill(currentMissing, 0);
            frameRootCpu = frameRootBytes = 0; frameRootBytesKnown = true;
        }
        void verifyExtractionStart() {
            if (!active) return; checkThread();
            if (!frameOpen || extractionStarted || extractionEnded || withinWorld || depth != 0) bad("extract lacks its verified caller boundary");
            extractionStarted = true;
        }
        void finishExtraction() {
            if (!active) return; checkThread();
            if (!frameOpen || !extractionStarted || extractionEnded || withinWorld || depth != 0) bad("unbalanced extract return");
            extractionEnded = true;
        }
        void beginWorld() {
            if (!active) return; checkThread();
            if (!frameOpen || !extractionEnded || withinWorld || depth != 0) bad("world render lacks completed extraction");
            withinWorld = true;
        }
        void finishWorld() {
            if (!active) return; checkThread();
            if (!frameOpen || !withinWorld || depth != 0) bad("unbalanced world return");
            if (currentCalls[Stage.FRAME_SETUP.ordinal()] != (setupRequired ? 1 : 0)
                    || currentCalls[Stage.EXTRACTION.ordinal()] == 0 || currentCalls[Stage.SUBMISSION.ordinal()] == 0)
                bad("required owned entry-point hook did not run");
            long exclusiveCpuSum = 0, exclusiveBytesSum = 0, calls = 0; boolean exclusiveBytesKnown = true;
            for (int i = 0; i < STAGES.length; i++) {
                exclusiveCpuSum += currentExclusive[i]; calls += currentCalls[i];
                if (currentExclusiveBytes[i] < 0) exclusiveBytesKnown = false; else exclusiveBytesSum += currentExclusiveBytes[i];
            }
            if (exclusiveCpuSum != frameRootCpu) bad("nested CPU union did not balance");
            if (frameRootBytesKnown && exclusiveBytesKnown && exclusiveBytesSum != frameRootBytes) bad("nested allocation union did not balance");
            completedWorldFrames++;
            if (completedWorldFrames > warmup) {
                if (samples == capacity) bad("bounded render-work sample capacity exceeded");
                rows[0][samples] = completedWorldFrames; rows[1][samples] = frameRootCpu;
                rows[2][samples] = frameRootBytesKnown ? frameRootBytes : -1;
                rows[3][samples] = calls;
                for (int i = 0; i < STAGES.length; i++) {
                    int offset = 4 + i * 5;
                    rows[offset][samples] = currentCpu[i]; rows[offset + 1][samples] = currentExclusive[i];
                    rows[offset + 2][samples] = currentBytes[i]; rows[offset + 3][samples] = currentExclusiveBytes[i];
                    rows[offset + 4][samples] = currentCalls[i]; missing[i] += currentMissing[i];
                }
                samples++;
            }
            frameOpen = false; withinWorld = false;
        }
        void finishPresentation() {
            if (!active) return; checkThread();
            if (!frameOpen) return; // World frames were closed at renderLevel RETURN, before GUI rendering.
            if (!extractionEnded || withinWorld || depth != 0) bad("presentation ended with unfinished world work");
            discardedNonWorldFrames++; discardedNonWorldCpuNs += frameRootCpu; frameOpen = false;
        }
        void enter(Stage stage) {
            if (!active) return; checkThread();
            if (!frameOpen) bad("owned work outside an extracted frame");
            int id = stage.ordinal();
            if (open[id] || depth == stack.length) bad("same-stage recursion or span-stack overflow");
            if (stage == Stage.FRAME_SETUP && withinWorld || stage.ordinal() >= Stage.SUBMISSION.ordinal() && !withinWorld)
                bad("owned work in the wrong frame phase");
            if (stage == Stage.EXTRACTION && (!extractionStarted || extractionEnded || withinWorld))
                bad("owned extraction outside the main extraction phase");
            if (stage.ordinal() >= Stage.EMIT_NATIVE.ordinal() && (depth == 0 || stack[depth - 1] != Stage.EMISSION))
                bad("Packed emission lacks its whole queued callback span");
            if (depth > 0) nestedSpans++;
            stack[depth++] = stage; open[id] = true; childCpu[id] = childBytes[id] = 0; childrenBytesKnown[id] = true;
            startsBytes[id] = bytes.getAsLong(); starts[id] = nanos.getAsLong();
        }
        void exit(Stage stage) {
            if (!active) return; checkThread();
            int id = stage.ordinal();
            if (!frameOpen || depth == 0 || stack[depth - 1] != stage || !open[id]) bad("unpaired or out-of-order span return");
            long elapsed = nanos.getAsLong() - starts[id], endBytes = bytes.getAsLong();
            long allocation = startsBytes[id] < 0 || endBytes < startsBytes[id] ? -1 : endBytes - startsBytes[id];
            if (elapsed < childCpu[id] || elapsed < 0 || allocation >= 0 && childrenBytesKnown[id] && allocation < childBytes[id])
                bad("nonmonotonic span counters");
            currentCpu[id] += elapsed; currentExclusive[id] += elapsed - childCpu[id]; currentCalls[id]++;
            if (allocation < 0) { currentBytes[id] = -1; currentMissing[id]++; }
            else if (currentBytes[id] >= 0) currentBytes[id] += allocation;
            if (allocation < 0 || !childrenBytesKnown[id]) currentExclusiveBytes[id] = -1;
            else if (currentExclusiveBytes[id] >= 0) currentExclusiveBytes[id] += allocation - childBytes[id];
            depth--; open[id] = false;
            if (depth > 0) {
                int parent = stack[depth - 1].ordinal(); childCpu[parent] += elapsed;
                if (allocation < 0) childrenBytesKnown[parent] = false; else childBytes[parent] += allocation;
            } else {
                frameRootCpu += elapsed;
                if (allocation < 0) frameRootBytesKnown = false; else frameRootBytes += allocation;
            }
        }
        void checkThread() { if (thread.getAsLong() != owner) bad("owned work moved to an unmeasured thread"); }
        void bad(String reason) { violations++; failure = reason; throw new IllegalStateException("Render-work attribution rejected: " + reason); }

        Map<String, Object> result() {
            if (failure != null || !stopped || active || frameOpen || depth != 0 || startCallbacks != 1 || stopCallbacks != 1 || samples == 0)
                throw new IllegalStateException("Incomplete or invalid render-work frame cohort");
            var components = new LinkedHashMap<String, Object>(); boolean allocationComplete = allocationSupported;
            var columns = new ArrayList<>(List.of("worldFrame", "combinedCpuNs", "combinedAllocatedBytes", "instrumentedCalls"));
            for (int i = 0; i < STAGES.length; i++) {
                int offset = 4 + i * 5;
                boolean complete = allocationSupported && missing[i] == 0 && nonnegative(rows[offset + 2]) && nonnegative(rows[offset + 3]);
                allocationComplete &= complete;
                components.put(STAGES[i].key, Map.of("cpu", stats(rows[offset], true), "exclusiveCpu", stats(rows[offset + 1], true),
                        "allocatedBytes", stats(rows[offset + 2], false), "exclusiveAllocatedBytes", stats(rows[offset + 3], false),
                        "calls", stats(rows[offset + 4], false), "allocationComplete", complete, "missingAllocationIntervals", missing[i]));
                for (String suffix : List.of("CpuNs", "ExclusiveCpuNs", "AllocatedBytes", "ExclusiveAllocatedBytes", "Calls")) columns.add(STAGES[i].key + suffix);
            }
            allocationComplete &= nonnegative(rows[2]);
            var frameRows = new ArrayList<List<Long>>(samples);
            for (int frame = 0; frame < samples; frame++) {
                var values = new ArrayList<Long>(rows.length);
                for (long[] column : rows) values.add(column[frame]); frameRows.add(values);
            }
            var result = new LinkedHashMap<String, Object>();
            result.put("schemaVersion", 1); result.put("scope", SCOPE); result.put("completeOwnedEntrypoints", true);
            result.put("samples", samples); result.put("completedWorldFrames", completedWorldFrames); result.put("warmupWorldFrames", warmup);
            result.put("components", components);
            result.put("combined", Map.of("cpu", stats(rows[1], true), "allocatedBytes", stats(rows[2], false),
                    "calls", stats(rows[3], false), "allocationComplete", allocationComplete));
            result.put("alignment", Map.of("invariantViolations", violations, "openSpansAtStop", depth,
                    "startCallbacks", startCallbacks, "stopCallbacks", stopCallbacks, "nestedDistinctSpans", nestedSpans,
                    "discardedNonWorldFrames", discardedNonWorldFrames, "discardedNonWorldCpuNs", discardedNonWorldCpuNs,
                    "firstSampleWorldFrame", rows[0][0], "lastSampleWorldFrame", rows[0][samples - 1]));
            result.put("frameColumns", columns); result.put("frameRows", frameRows);
            result.put("semantics", "One cohort of every completed main world frame after warmup, including zero-work and GPU-query-deferred frames. Inclusive component spans and exclusive remainders are reported; combined CPU/Java bytes are the union of all owned spans, counted once per frame before percentiles.");
            result.put("limits", "Java-thread elapsed CPU-side spans and ThreadMXBean allocated-byte deltas only. Covers frame setup, full Overhead extraction callback, submit, queued geometry callback prefixes and Packed emission bodies. Excludes external dispatcher setup outside these entrypoints, GPU/native allocations, whole-process memory, simulation and GUI rendering. QA outer-wrapper dispatch/varargs bookkeeping is outside production spans. Historical extract-only reports are not upgraded.");
            return result;
        }
        boolean nonnegative(long[] values) { for (int i = 0; i < samples; i++) if (values[i] < 0) return false; return true; }
        Map<String, Double> stats(long[] values, boolean time) {
            long[] sorted = Arrays.copyOf(values, samples); Arrays.sort(sorted); double scale = time ? 1e6 : 1;
            return time ? Map.of("meanMs", Arrays.stream(sorted).average().orElseThrow() / scale,
                    "p50Ms", sorted[samples / 2] / scale, "p95Ms", sorted[(int) (samples * .95)] / scale,
                    "maximumMs", sorted[samples - 1] / scale)
                    : Map.of("mean", Arrays.stream(sorted).average().orElseThrow(), "p50", (double) sorted[samples / 2],
                    "p95", (double) sorted[(int) (samples * .95)], "maximum", (double) sorted[samples - 1]);
        }
    }
}
