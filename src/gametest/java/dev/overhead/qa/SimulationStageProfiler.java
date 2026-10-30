package dev.overhead.qa;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded test-only inclusive stage observations; activated only for a separate diagnostic route. */
public final class SimulationStageProfiler {
    public enum Stage {
        CLIENT_TICK("OverheadClient.tick"), SCENE_TICK("SceneManager.tick"),
        ENVIRONMENT_TICK("EnvironmentEffects.tick"), OCEAN_TICK("BioluminescentSwarm.tick core"),
        CLOUD_TICK("CloudLayers.tick"), CLOUD_PUBLISH("CloudLayers.publish"),
        BOOK_TICK("EnchantedBookEffects.tick"), PUBLISH_SCENERY("OverheadClient.publishScenery");
        final String label;
        Stage(String label) { this.label = label; }
    }

    private static final int MAX_SAMPLES = 4096;
    private static final Stage[] STAGES = Stage.values();
    private static final Stage[] TOP_LEVEL = {Stage.SCENE_TICK, Stage.ENVIRONMENT_TICK, Stage.CLOUD_TICK,
            Stage.BOOK_TICK, Stage.PUBLISH_SCENERY};
    private static final ThreadLocal<State> THREAD = ThreadLocal.withInitial(State::new);
    private static volatile boolean active;
    private static long ownerThread, ignoredOtherThreadCalls, ignoredNestedCalls, unpairedReturns;
    private static com.sun.management.ThreadMXBean allocation;
    private static Samples[] samples;
    private static Samples clientRemainder, environmentRemainder, cloudRemainder;
    private static State ownerState;

    private SimulationStageProfiler() { }

    /** Call on the client thread outside the recording/warm measurement window. */
    public static void prepare() {
        active = false;
        CloudPublicationProfiler.prepare();
        ownerThread = Thread.currentThread().threadId();
        ignoredOtherThreadCalls = ignoredNestedCalls = unpairedReturns = 0;
        samples = new Samples[STAGES.length];
        for (int i = 0; i < samples.length; i++) samples[i] = new Samples();
        clientRemainder = new Samples(); environmentRemainder = new Samples(); cloudRemainder = new Samples();
        State state = THREAD.get();
        ownerState = state;
        Arrays.fill(state.starts, 0); Arrays.fill(state.allocations, -1); Arrays.fill(state.depths, 0);
        Arrays.fill(state.tickNanos, 0); Arrays.fill(state.tickBytes, 0);
        var bean = ManagementFactory.getThreadMXBean();
        allocation = bean instanceof com.sun.management.ThreadMXBean allocated && allocated.isThreadAllocatedMemorySupported()
                ? allocated : null;
        if (allocation != null && !allocation.isThreadAllocatedMemoryEnabled()) allocation.setThreadAllocatedMemoryEnabled(true);
        allocatedBytes(); // Warm the counter access before the diagnostic begins.
    }

    public static void start() {
        if (!Boolean.getBoolean("overhead.qa.earlyOceanAllocationOnly") || samples == null
                || Thread.currentThread().threadId() != ownerThread)
            throw new IllegalStateException("Simulation stages require the prepared isolated allocation diagnostic");
        CloudPublicationProfiler.start(); active = true;
    }

    public static void stop() { active = false; CloudPublicationProfiler.stop(); }

    public static void enter(Stage stage) {
        if (!active) return;
        if (Thread.currentThread().threadId() != ownerThread) { ignoredOtherThreadCalls++; return; }
        State state = THREAD.get(); int id = stage.ordinal();
        if (state.depths[id]++ > 0) { ignoredNestedCalls++; return; }
        if (stage == Stage.CLIENT_TICK) { Arrays.fill(state.tickNanos, 0); Arrays.fill(state.tickBytes, 0); }
        state.allocations[id] = allocatedBytes(); state.starts[id] = System.nanoTime();
        if (stage == Stage.CLIENT_TICK) CloudPublicationProfiler.tick();
        if (stage == Stage.CLOUD_PUBLISH) CloudPublicationProfiler.enter(CloudPublicationProfiler.Stage.PUBLISH);
    }

    public static void exit(Stage stage) {
        if (!active || Thread.currentThread().threadId() != ownerThread) return;
        State state = THREAD.get(); int id = stage.ordinal();
        if (state.depths[id] == 0) { unpairedReturns++; return; }
        if (--state.depths[id] > 0) return;
        if (stage == Stage.CLOUD_PUBLISH) CloudPublicationProfiler.exit(CloudPublicationProfiler.Stage.PUBLISH);
        long nanos = System.nanoTime() - state.starts[id], endBytes = allocatedBytes();
        long bytes = state.allocations[id] < 0 || endBytes < 0 ? -1 : Math.max(0, endBytes - state.allocations[id]);
        samples[id].add(nanos, bytes); state.tickNanos[id] += nanos;
        state.tickBytes[id] = bytes < 0 || state.tickBytes[id] < 0 ? -1 : state.tickBytes[id] + bytes;
        if (stage == Stage.CLIENT_TICK) {
            clientRemainder.add(Math.max(0, nanos - sum(state.tickNanos, TOP_LEVEL)),
                    subtract(bytes, sumBytes(state.tickBytes, TOP_LEVEL)));
            environmentRemainder.add(Math.max(0, state.tickNanos[Stage.ENVIRONMENT_TICK.ordinal()]
                    - state.tickNanos[Stage.OCEAN_TICK.ordinal()]),
                    subtract(state.tickBytes[Stage.ENVIRONMENT_TICK.ordinal()], state.tickBytes[Stage.OCEAN_TICK.ordinal()]));
            cloudRemainder.add(Math.max(0, state.tickNanos[Stage.CLOUD_TICK.ordinal()]
                    - state.tickNanos[Stage.CLOUD_PUBLISH.ordinal()]),
                    subtract(state.tickBytes[Stage.CLOUD_TICK.ordinal()], state.tickBytes[Stage.CLOUD_PUBLISH.ordinal()]));
        }
    }

    public static Map<String, Object> result() {
        if (active) throw new IllegalStateException("Stop stage collection before reading its result");
        var stages = new LinkedHashMap<String, Object>();
        for (Stage stage : STAGES) stages.put(stage.label, samples[stage.ordinal()].report());
        boolean paired = unpairedReturns == 0 && Arrays.stream(ownerState.depths).allMatch(value -> value == 0);
        if (!paired || ignoredNestedCalls != 0) throw new IllegalStateException("Unbalanced or unexpectedly nested simulation-stage callbacks");
        for (Stage required : STAGES) {
            if (required != Stage.CLOUD_PUBLISH && samples[required.ordinal()].count == 0)
                throw new IllegalStateException("No simulation-stage spans observed; verify runtime QA mixin resources: " + required.label);
        }
        return Map.of("status", "separate_diagnostic_not_benchmark", "stagesInclusive", stages,
                "alignedTickRemainders", Map.of("clientOutsideNamedStages", clientRemainder.report(),
                        "environmentOutsideOcean", environmentRemainder.report(), "cloudOutsidePublish", cloudRemainder.report()),
                "balancedHeadReturnPairs", paired, "unpairedReturns", unpairedReturns,
                "ignoredOtherThreadCalls", ignoredOtherThreadCalls, "ignoredNestedCalls", ignoredNestedCalls,
                "limits", "HEAD/RETURN wall time and ThreadMXBean deltas on the client render thread only. Inclusive nested stages overlap; aligned remainders subtract child spans within each client tick and clamp measurement noise to zero. Observer clock/counter overhead remains; this diagnostic does not establish benchmark targets.");
    }

    private static long allocatedBytes() { return allocation == null ? -1 : allocation.getThreadAllocatedBytes(ownerThread); }
    private static long sum(long[] values, Stage... stages) { long result = 0; for (Stage stage : stages) result += values[stage.ordinal()]; return result; }
    private static long sumBytes(long[] values, Stage... stages) {
        long result = 0; for (Stage stage : stages) { if (values[stage.ordinal()] < 0) return -1; result += values[stage.ordinal()]; } return result;
    }
    private static long subtract(long parent, long child) { return parent < 0 || child < 0 ? -1 : Math.max(0, parent - child); }

    private static final class State {
        final long[] starts = new long[STAGES.length], allocations = new long[STAGES.length];
        final int[] depths = new int[STAGES.length];
        final long[] tickNanos = new long[STAGES.length], tickBytes = new long[STAGES.length];
    }

    private static final class Samples {
        final long[] nanos = new long[MAX_SAMPLES], bytes = new long[MAX_SAMPLES];
        int count;
        void add(long elapsed, long allocated) {
            if (count == MAX_SAMPLES) throw new IllegalStateException("Bounded simulation-stage diagnostic buffer overflow");
            nanos[count] = elapsed; bytes[count++] = allocated;
        }
        Map<String, Object> report() {
            long[] allocations = Arrays.stream(bytes, 0, count).filter(value -> value >= 0).toArray();
            return Map.of("calls", count, "wallTimeMs", distribution(Arrays.copyOf(nanos, count), 1e6),
                    "allocationSamples", allocations.length, "allocatedBytes", distribution(allocations, 1));
        }
        private static Map<String, Double> distribution(long[] values, double divisor) {
            if (values.length == 0) return Map.of();
            Arrays.sort(values);
            return Map.of("mean", Arrays.stream(values).average().orElseThrow() / divisor,
                    "p50", values[values.length / 2] / divisor,
                    "p95", values[Math.min(values.length - 1, (int) (values.length * .95))] / divisor,
                    "max", values[values.length - 1] / divisor);
        }
    }
}
