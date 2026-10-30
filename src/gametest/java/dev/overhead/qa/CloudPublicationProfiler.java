package dev.overhead.qa;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.management.ManagementFactory;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** Optional, test-only outer cloud spans. No density, geometry, world or render state is changed. */
public final class CloudPublicationProfiler {
    public static final String PROPERTY = "overhead.qa.cloudPublicationStages";
    public static final String POLICY = "cloud-publication-outer-call-stages-p15-v1";
    public static final String JAR_SHA = "91dc48435c03ad3a5337eb60cff541399cde9d57a6e3f449b2b0b96aeedda876";
    static final String DENSITY_SHA = "f3d30d385af7467e31fcd2ef99261fb002e0d14bea8af6aeaf0d9b664ce066dc";
    static final String LAYERS_SHA = "3481a8460f7b03c5c2fed3abbbe217c5ddf6325a1a931ee4b37018e04972b53b";
    static final String DENSITY = "dev/overhead/cloud/CloudDensity", LAYERS = "dev/overhead/cloud/CloudLayers";
    static final String SHAPED = "([FIIILdev/overhead/scene/Vec3d;DI)Ldev/overhead/cloud/CloudDensity$Mesh;";
    static final String CLOSE = "([BIII)V", UNIT = "([BIIILdev/overhead/scene/Vec3d;DI)Ljava/util/List;";
    static final String DEPTH = "([BIIID)[F", PUBLISH = "(Ldev/overhead/cloud/CloudLayers$Build;Ldev/overhead/scene/Observation;)V";
    static final int CAPACITY = 4096, ROUTE_TICKS = 640;
    public enum Stage {
        PUBLISH("publish"), SHAPED_MESH("shapedMesh"), CLOSE_CONTACTS("closeDiagonalContacts"),
        UNIT_FACES("unitFaces"), COLUMN_DEPTH("columnDepth");
        final String key;
        Stage(String key) { this.key = key; }
    }
    private static final Stage[] STAGES = Stage.values();
    private static Collector collector;
    private static Map<String, Object> abi;
    private CloudPublicationProfiler() { }

    public static boolean requested() { return Boolean.getBoolean(PROPERTY); }

    /** Called before target transformation and before recording; false does not inspect production ABI. */
    public static void validateRequestedMode() {
        if (requested() && (!Boolean.getBoolean("overhead.qa.earlyOceanAllocationOnly")
                || Boolean.getBoolean("overhead.qa.earlyOceanTimingOnly")
                || Boolean.getBoolean("overhead.qa.earlyOceanFootageOnly")
                || Boolean.getBoolean("overhead.qa.earlyOceanPixelControls")
                || Boolean.getBoolean("overhead.qa.earlyOceanDetailProbe")))
            throw new IllegalStateException("Cloud publication stages require their separate allocation diagnostic");
    }

    static void validateOptionalMixin() {
        validateRequestedMode();
        if (requested() && abi == null) abi = prevalidateAbi();
    }

    /** Preparation, management-bean enabling and all arrays are outside the live route. */
    static void prepare() {
        if (collector != null && collector.active) throw new IllegalStateException("Cloud publication preparation crossed an active route");
        collector = null;
        if (!requested()) return;
        validateOptionalMixin();
        var bean = ManagementFactory.getThreadMXBean();
        boolean cpu = bean.isThreadCpuTimeSupported();
        if (cpu && !bean.isThreadCpuTimeEnabled()) bean.setThreadCpuTimeEnabled(true);
        var allocation = bean instanceof com.sun.management.ThreadMXBean allocated && allocated.isThreadAllocatedMemorySupported()
                ? allocated : null;
        if (allocation != null && !allocation.isThreadAllocatedMemoryEnabled()) allocation.setThreadAllocatedMemoryEnabled(true);
        long owner = Thread.currentThread().threadId();
        LongSupplier cpuCounter = cpu ? () -> bean.getThreadCpuTime(owner) : () -> -1;
        LongSupplier byteCounter = allocation == null ? () -> -1 : () -> allocation.getThreadAllocatedBytes(owner);
        cpuCounter.getAsLong(); byteCounter.getAsLong();
        collector = new Collector(System::nanoTime, cpuCounter, byteCounter, () -> Thread.currentThread().threadId(), cpu,
                allocation != null, CAPACITY);
    }

    static void start() {
        if (!requested()) return;
        if (collector == null) throw new IllegalStateException("Cloud publication stages were not prepared");
        collector.start();
    }
    static void stop() { if (collector != null) collector.stop(); }
    static void tick() { if (collector != null) collector.tick(); }
    public static void enter(Stage stage) { if (collector != null) collector.enter(stage); }
    public static void exit(Stage stage) { if (collector != null) collector.exit(stage); }
    public static void failed(Throwable error) { if (collector != null) collector.failed(); }

    static Map<String, Object> result() {
        if (!requested() || collector == null) throw new IllegalStateException("Cloud publication stages were not requested/prepared");
        var result = collector.result();
        result.put("policy", POLICY);
        result.put("status", "separate_instrumented_allocation_diagnostic_no_performance_acceptance");
        result.put("productionJarSha256", JAR_SHA); result.put("abi", abi);
        result.put("limits", "Optional exact-P15 allocation diagnostic only. Root publish and shaped-mesh calls and the three outer shapedMesh callsites only; recursive coarsening remains inside its one root mesh span. No corner, face or voxel probes, world reads, geometry/cap/cadence changes. System.nanoTime elapsed and actual ThreadMXBean CPU/allocation deltas include observer overhead; exclusive totals subtract nested inclusive spans and are diagnostic, not acceptance measurements. Arrays are allocated before the route; summaries are serialized only after stop.");
        return result;
    }

    /** Original class resources and exact invocation inventory; no production classes are loaded. */
    public static Map<String, Object> prevalidateAbi() {
        try {
            byte[] density = resource(DENSITY), layers = resource(LAYERS);
            if (!sha(density).equals(DENSITY_SHA) || !sha(layers).equals(LAYERS_SHA))
                throw new IllegalStateException("Cloud publication stage ABI is restricted to exact frozen preview15 classes");
            int[] calls = new int[4], declarations = new int[5];
            inspect(density, DENSITY, calls, declarations); inspect(layers, LAYERS, calls, declarations);
            if (!Arrays.equals(calls, new int[]{1, 1, 1, 1}) || !Arrays.equals(declarations, new int[]{1, 1, 1, 1, 1}))
                throw new IllegalStateException("Incomplete or ambiguous cloud publication outer-call ABI");
            return Map.of("verifiedComplete", true, "cloudDensityClassSha256", DENSITY_SHA,
                    "cloudLayersClassSha256", LAYERS_SHA, "perCornerFaceVoxelHooks", 0,
                    "callSites", Map.of("publishToShapedMesh", calls[0], "shapedToCloseDiagonalContacts", calls[1],
                            "shapedToUnitFaces", calls[2], "shapedToColumnDepth", calls[3]));
        } catch (IllegalStateException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("Cannot verify cloud publication outer-call ABI", error); }
    }

    private static void inspect(byte[] bytes, String owner, int[] calls, int[] declarations) {
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                String expected = owner.equals(LAYERS) && name.equals("publish") ? PUBLISH
                        : owner.equals(DENSITY) ? switch (name) {
                            case "shapedMesh" -> SHAPED; case "closeDiagonalContacts" -> CLOSE;
                            case "unitFaces" -> UNIT; case "columnDepth" -> DEPTH; default -> null;
                        } : null;
                if (expected == null) return null;
                boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                if (!descriptor.equals(expected) || isStatic != owner.equals(DENSITY))
                    throw new IllegalStateException("Unknown cloud publication stage signature");
                int slot = name.equals("publish") ? 0 : switch (name) {
                    case "shapedMesh" -> 1; case "closeDiagonalContacts" -> 2; case "unitFaces" -> 3; default -> 4;
                };
                declarations[slot]++;
                if (!name.equals("publish") && !name.equals("shapedMesh")) return null;
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int opcode, String targetOwner, String target, String desc, boolean itf) {
                        if (!targetOwner.equals(DENSITY)) return;
                        int index = name.equals("publish") && target.equals("shapedMesh") ? 0
                                : name.equals("shapedMesh") ? switch (target) {
                                    case "closeDiagonalContacts" -> 1; case "unitFaces" -> 2; case "columnDepth" -> 3; default -> -1;
                                } : -1;
                        if (index < 0) return;
                        String required = new String[]{SHAPED, CLOSE, UNIT, DEPTH}[index];
                        if (opcode != Opcodes.INVOKESTATIC || itf || !desc.equals(required))
                            throw new IllegalStateException("Unknown cloud publication stage callsite");
                        calls[index]++;
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }
    private static byte[] resource(String name) throws Exception {
        try (var input = CloudPublicationProfiler.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (input == null) throw new IllegalStateException("Missing cloud publication original class resource");
            return input.readAllBytes();
        }
    }
    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    /** Pure bounded stack. Clock/counter fixtures test arithmetic without a client or GPU. */
    static final class Collector {
        final LongSupplier wall, cpu, bytes, thread;
        final long owner;
        final boolean cpuSupported, allocationSupported;
        final int capacity;
        final Samples[] samples = new Samples[STAGES.length];
        final Stage[] stack = new Stage[8];
        final long[][] starts = new long[8][3], children = new long[8][3];
        final int[] publicationCalls = new int[STAGES.length];
        boolean active, started, stopped, publishedThisTick;
        int depth, routeTicks;
        long violations, exceptions;
        Collector(LongSupplier wall, LongSupplier cpu, LongSupplier bytes, LongSupplier thread,
                  boolean cpuSupported, boolean allocationSupported, int capacity) {
            if (capacity <= 0 || capacity > CAPACITY) throw new IllegalArgumentException("Invalid cloud span capacity");
            this.wall = wall; this.cpu = cpu; this.bytes = bytes; this.thread = thread;
            this.cpuSupported = cpuSupported; this.allocationSupported = allocationSupported; this.capacity = capacity;
            owner = thread.getAsLong();
            for (int i = 0; i < samples.length; i++) samples[i] = new Samples(capacity);
        }
        void start() {
            owner(); if (started || active || stopped) fail("Duplicate cloud stage start"); started = active = true;
        }
        void stop() {
            owner(); active = false; stopped = started;
            if (depth != 0) fail("Cloud publication stage stopped with open spans");
        }
        void tick() {
            if (!active) return; owner(); if (depth != 0 || ++routeTicks > ROUTE_TICKS) fail("Invalid cloud stage tick boundary");
            publishedThisTick = false;
        }
        void enter(Stage stage) {
            if (!active) return; owner();
            if (routeTicks == 0 || depth == stack.length || stage == Stage.PUBLISH && depth != 0
                    || stage == Stage.SHAPED_MESH && (depth != 1 || stack[0] != Stage.PUBLISH)
                    || stage.ordinal() >= Stage.CLOSE_CONTACTS.ordinal() && (depth != 2 || stack[1] != Stage.SHAPED_MESH))
                fail("Invalid cloud stage nesting");
            if (stage == Stage.PUBLISH) {
                if (publishedThisTick) fail("Duplicate cloud publication in one route tick");
                publishedThisTick = true; Arrays.fill(publicationCalls, 0);
            }
            if (++publicationCalls[stage.ordinal()] > 1 && (stage == Stage.SHAPED_MESH || stage == Stage.COLUMN_DEPTH))
                fail("Duplicate root mesh or optical depth within one cloud publication");
            stack[depth] = stage; Arrays.fill(children[depth], 0);
            starts[depth][2] = bytes.getAsLong(); starts[depth][1] = cpu.getAsLong(); starts[depth][0] = wall.getAsLong();
            depth++;
        }
        void exit(Stage stage) {
            if (!active) return; owner();
            if (depth == 0 || stack[depth - 1] != stage) fail("Unpaired cloud stage return");
            if (stage == Stage.PUBLISH && (publicationCalls[Stage.SHAPED_MESH.ordinal()] != 1
                    || publicationCalls[Stage.COLUMN_DEPTH.ordinal()] != 1
                    || publicationCalls[Stage.CLOSE_CONTACTS.ordinal()] < 1
                    || publicationCalls[Stage.CLOSE_CONTACTS.ordinal()] != publicationCalls[Stage.UNIT_FACES.ordinal()]))
                fail("Incomplete callsite coverage within one cloud publication");
            int slot = --depth;
            long endWall = wall.getAsLong(), endCpu = cpu.getAsLong(), endBytes = bytes.getAsLong();
            Samples target = samples[stage.ordinal()];
            if (target.count == capacity) fail("Bounded cloud stage buffer overflow");
            for (int metric = 0; metric < 3; metric++) {
                boolean supported = metric == 0 || metric == 1 && cpuSupported || metric == 2 && allocationSupported;
                long end = metric == 0 ? endWall : metric == 1 ? endCpu : endBytes;
                long elapsed = supported ? end - starts[slot][metric] : -1;
                if (supported && (end < 0 || starts[slot][metric] < 0 || elapsed < children[slot][metric]))
                    fail("Nonmonotonic cloud stage counter");
                target.inclusive[metric][target.count] = elapsed;
                target.exclusive[metric][target.count] = supported ? elapsed - children[slot][metric] : -1;
                if (depth > 0 && supported) children[depth - 1][metric] += elapsed;
            }
            target.count++;
        }
        void failed() { if (active) { owner(); exceptions++; } }
        Map<String, Object> result() {
            owner();
            if (active || !started || !stopped || depth != 0 || violations != 0 || exceptions != 0 || routeTicks != ROUTE_TICKS)
                fail("Incomplete cloud publication diagnostic lifecycle");
            int publish = samples[Stage.PUBLISH.ordinal()].count, shaped = samples[Stage.SHAPED_MESH.ordinal()].count;
            int close = samples[Stage.CLOSE_CONTACTS.ordinal()].count, unit = samples[Stage.UNIT_FACES.ordinal()].count;
            if (publish == 0 || publish > ROUTE_TICKS || shaped != publish || close < publish || unit != close
                    || samples[Stage.COLUMN_DEPTH.ordinal()].count != publish)
                fail("Incomplete cloud publication stage invocation coverage");
            var stages = new LinkedHashMap<String, Object>();
            for (Stage stage : STAGES) stages.put(stage.key, samples[stage.ordinal()].report(cpuSupported, allocationSupported));
            var result = new LinkedHashMap<String, Object>();
            result.put("routeTicks", routeTicks); result.put("started", started); result.put("stopped", stopped);
            result.put("balanced", true); result.put("invariantViolations", violations); result.put("observedExceptions", exceptions);
            result.put("spanCapacityPerStage", capacity); result.put("stages", stages);
            result.put("counterSupport", Map.of("threadCpuTime", cpuSupported, "allocatedBytes", allocationSupported));
            return result;
        }
        private void owner() { if (thread.getAsLong() != owner) fail("Cloud publication stage thread changed"); }
        private void fail(String reason) { violations++; throw new IllegalStateException(reason); }
    }
    static final class Samples {
        final long[][] inclusive, exclusive;
        int count;
        Samples(int capacity) { inclusive = new long[3][capacity]; exclusive = new long[3][capacity]; }
        Map<String, Object> report(boolean cpu, boolean bytes) {
            return Map.of("calls", count, "inclusive", report(inclusive, cpu, bytes), "exclusive", report(exclusive, cpu, bytes));
        }
        private Map<String, Object> report(long[][] values, boolean cpu, boolean bytes) {
            return Map.of("wallTimeNs", distribution(values[0]), "threadCpuTimeNs", cpu ? distribution(values[1]) : Map.of(),
                    "allocatedBytes", bytes ? distribution(values[2]) : Map.of());
        }
        private Map<String, Long> distribution(long[] source) {
            long[] values = Arrays.copyOf(source, count); Arrays.sort(values);
            long total = 0; for (long value : values) total += value;
            return Map.of("total", total, "p50", values[count / 2], "p95", values[Math.min(count - 1, (int) (count * .95))],
                    "max", values[count - 1]);
        }
    }
}
