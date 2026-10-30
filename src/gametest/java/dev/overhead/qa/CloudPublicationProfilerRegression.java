package dev.overhead.qa;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.Map;

/** Pure stage accounting/guard tests and original selected-JAR ABI proof; no client or graphics startup. */
public final class CloudPublicationProfilerRegression {
    private CloudPublicationProfilerRegression() { }
    private static final class Clock {
        long wall, cpu, bytes, thread = 1;
        void advance(long wall, long cpu, long bytes) { this.wall += wall; this.cpu += cpu; this.bytes += bytes; }
        CloudPublicationProfiler.Collector collector(boolean cpu, boolean bytes, int capacity) {
            return new CloudPublicationProfiler.Collector(() -> wall, cpu ? () -> this.cpu : () -> -1,
                    bytes ? () -> this.bytes : () -> -1, () -> thread, cpu, bytes, capacity);
        }
    }
    public static void main(String[] args) throws Exception {
        String property = CloudPublicationProfiler.PROPERTY;
        String old = System.getProperty(property), oldAllocation = System.getProperty("overhead.qa.earlyOceanAllocationOnly");
        try {
            System.setProperty(property, "false");
            var plugin = new EarlyOceanQaMixinPlugin(); plugin.onLoad("dev.overhead.qa.mixin");
            require(!plugin.shouldApplyMixin("dev.overhead.cloud.CloudDensity", "dev.overhead.qa.mixin.StageCloudPublicationCallsMixin")
                    && !plugin.shouldApplyMixin("dev.overhead.cloud.CloudLayers", "dev.overhead.qa.mixin.StageCloudPublicationMeshMixin"),
                    "Inactive older-JAR path applied preview15-only mixins");
            require(plugin.shouldApplyMixin("dev.overhead.cloud.CloudLayers", "dev.overhead.qa.mixin.StageCloudMixin"),
                    "Optional plugin altered existing mixins");
            CloudPublicationProfiler.prepare(); CloudPublicationProfiler.start(); CloudPublicationProfiler.stop();
            CloudPublicationProfiler.enter(CloudPublicationProfiler.Stage.UNIT_FACES);
            System.setProperty(property, "true"); System.setProperty("overhead.qa.earlyOceanAllocationOnly", "false");
            reject(CloudPublicationProfiler::validateRequestedMode, "Non-allocation cloud observer accepted");
            System.setProperty("overhead.qa.earlyOceanAllocationOnly", "true");
            for (String overlap : new String[]{"overhead.qa.earlyOceanTimingOnly", "overhead.qa.earlyOceanFootageOnly",
                    "overhead.qa.earlyOceanPixelControls", "overhead.qa.earlyOceanDetailProbe"}) {
                String previous = System.getProperty(overlap);
                System.setProperty(overlap, "true"); reject(CloudPublicationProfiler::validateRequestedMode, "Overlapping observer mode accepted");
                restore(overlap, previous);
            }
            if (args.length == 1 && args[0].equals("--pinned-preview15")) {
                var abi = CloudPublicationProfiler.prevalidateAbi();
                require(Boolean.TRUE.equals(abi.get("verifiedComplete")), "Selected preview15 original-bytecode proof missing");
                require(plugin.shouldApplyMixin("dev.overhead.cloud.CloudDensity", "dev.overhead.qa.mixin.StageCloudPublicationCallsMixin"),
                        "Pinned preview15 optional mixin not admitted");
                reject(() -> plugin.shouldApplyMixin("wrong.Target", "dev.overhead.qa.mixin.StageCloudPublicationCallsMixin"),
                        "Incorrect optional target accepted");
            } else {
                reject(CloudPublicationProfiler::prevalidateAbi, "Unsupported production cloud class silently admitted");
            }
            System.setProperty(property, "false");
            verifyAccounting(true, true); verifyAccounting(false, false); verifyGuards(); verifyWrapperInventory();
            System.out.println("Cloud publication regression passed: inactive old-JAR mixins, exact selected-class ABI/callsites, bounded primitive spans, true CPU/allocation and exclusive totals, recursive-leaf accounting, unknown counters, lifecycle/thread/exception/overflow guards; no Minecraft startup.");
        } finally { restore(property, old); restore("overhead.qa.earlyOceanAllocationOnly", oldAllocation); }
    }
    @SuppressWarnings("unchecked")
    private static void verifyAccounting(boolean cpu, boolean allocation) {
        var clock = new Clock(); var collector = clock.collector(cpu, allocation, CloudPublicationProfiler.CAPACITY);
        collector.start(); collector.tick(); publication(collector, clock, true);
        for (int tick = 1; tick < CloudPublicationProfiler.ROUTE_TICKS; tick++) collector.tick();
        collector.stop(); collector.stop(); var result = collector.result();
        require(result.get("routeTicks").equals(640) && result.get("balanced").equals(true), "Route/lifecycle coverage drift");
        var stages = (Map<String, Object>) result.get("stages");
        require(((Map<String, Object>) stages.get("closeDiagonalContacts")).get("calls").equals(2), "Coarsening leaf calls were suppressed");
        for (String metric : new String[]{"wallTimeNs", "threadCpuTimeNs", "allocatedBytes"}) {
            boolean supported = metric.equals("wallTimeNs") || metric.equals("threadCpuTimeNs") && cpu || metric.equals("allocatedBytes") && allocation;
            if (!supported) {
                require(metric(stages, "publish", "inclusive", metric).isEmpty()
                        && metric(stages, "publish", "exclusive", metric).isEmpty(), "Unknown counters fabricated zero samples");
                continue;
            }
            long leaves = 0;
            for (String name : new String[]{"closeDiagonalContacts", "unitFaces", "columnDepth"}) {
                Map<String, Long> inclusive = metric(stages, name, "inclusive", metric), exclusive = metric(stages, name, "exclusive", metric);
                require(inclusive.equals(exclusive), "Leaf exclusive accounting changed"); leaves += inclusive.get("total");
            }
            long shaped = metric(stages, "shapedMesh", "inclusive", metric).get("total");
            require(metric(stages, "shapedMesh", "exclusive", metric).get("total") + leaves == shaped, "Shaped root did not subtract exact leaf sum");
            require(metric(stages, "publish", "exclusive", metric).get("total") + shaped
                    == metric(stages, "publish", "inclusive", metric).get("total"), "Publish root double-counted nested shape");
        }
        reject(collector::start, "Stopped collector restarted");
    }
    private static void publication(CloudPublicationProfiler.Collector c, Clock clock, boolean coarsen) {
        c.enter(CloudPublicationProfiler.Stage.PUBLISH); clock.advance(11, 7, 13);
        c.enter(CloudPublicationProfiler.Stage.SHAPED_MESH); clock.advance(17, 11, 19);
        leaf(c, clock, CloudPublicationProfiler.Stage.CLOSE_CONTACTS);
        leaf(c, clock, CloudPublicationProfiler.Stage.UNIT_FACES);
        if (coarsen) { leaf(c, clock, CloudPublicationProfiler.Stage.CLOSE_CONTACTS); leaf(c, clock, CloudPublicationProfiler.Stage.UNIT_FACES); }
        leaf(c, clock, CloudPublicationProfiler.Stage.COLUMN_DEPTH); clock.advance(31, 19, 37);
        c.exit(CloudPublicationProfiler.Stage.SHAPED_MESH); clock.advance(41, 23, 43);
        c.exit(CloudPublicationProfiler.Stage.PUBLISH);
    }
    private static void leaf(CloudPublicationProfiler.Collector c, Clock clock, CloudPublicationProfiler.Stage stage) {
        c.enter(stage); clock.advance(23, 13, 29); c.exit(stage);
    }
    private static void verifyGuards() {
        var clock = new Clock(); var missingTick = clock.collector(true, true, 4); missingTick.start();
        reject(() -> missingTick.enter(CloudPublicationProfiler.Stage.PUBLISH), "Span before tick admitted");
        var wrongOrder = clock.collector(true, true, 4); wrongOrder.start(); wrongOrder.tick();
        reject(() -> wrongOrder.enter(CloudPublicationProfiler.Stage.UNIT_FACES), "Missing root/shape admitted");
        var returns = clock.collector(true, true, 4); returns.start(); returns.tick();
        reject(() -> returns.exit(CloudPublicationProfiler.Stage.PUBLISH), "Unpaired return admitted");
        var missingShape = clock.collector(true, true, 4); missingShape.start(); missingShape.tick(); missingShape.enter(CloudPublicationProfiler.Stage.PUBLISH);
        reject(() -> missingShape.exit(CloudPublicationProfiler.Stage.PUBLISH), "Incomplete per-publication graph admitted");
        var open = clock.collector(true, true, 4); open.start(); open.tick(); open.enter(CloudPublicationProfiler.Stage.PUBLISH);
        reject(open::stop, "Stop with open span admitted");
        var shortRoute = clock.collector(true, true, 4); shortRoute.start(); shortRoute.tick(); publication(shortRoute, clock, false); shortRoute.stop();
        reject(shortRoute::result, "Short route certified");
        var otherThread = clock.collector(true, true, 4); otherThread.start(); clock.thread = 2;
        reject(otherThread::tick, "Different owner thread admitted"); clock.thread = 1;
        var overflow = clock.collector(true, true, 1); overflow.start(); overflow.tick();
        overflow.enter(CloudPublicationProfiler.Stage.PUBLISH); overflow.enter(CloudPublicationProfiler.Stage.SHAPED_MESH);
        leaf(overflow, clock, CloudPublicationProfiler.Stage.CLOSE_CONTACTS);
        reject(() -> leaf(overflow, clock, CloudPublicationProfiler.Stage.CLOSE_CONTACTS), "Span capacity overflow admitted");
        var backwards = clock.collector(true, true, 4); backwards.start(); backwards.tick(); backwards.enter(CloudPublicationProfiler.Stage.PUBLISH);
        clock.cpu--; reject(() -> backwards.exit(CloudPublicationProfiler.Stage.PUBLISH), "Backwards supported CPU clock admitted");
        var exceptions = clock.collector(true, true, 4); exceptions.start(); exceptions.tick();
        exceptions.enter(CloudPublicationProfiler.Stage.PUBLISH); exceptions.enter(CloudPublicationProfiler.Stage.SHAPED_MESH);
        exceptions.enter(CloudPublicationProfiler.Stage.UNIT_FACES);
        try { throw new IllegalArgumentException("fixture"); }
        catch (IllegalArgumentException expected) { exceptions.failed(); }
        finally { exceptions.exit(CloudPublicationProfiler.Stage.UNIT_FACES); exceptions.exit(CloudPublicationProfiler.Stage.SHAPED_MESH); }
        reject(() -> exceptions.exit(CloudPublicationProfiler.Stage.PUBLISH), "Production exception/incomplete graph became a usable publication");
        var doubleStart = clock.collector(true, true, 4); doubleStart.start(); reject(doubleStart::start, "Duplicate start admitted");
    }
    private static void verifyWrapperInventory() throws Exception {
        int[] count = {0};
        for (String family : new String[]{"StageCloudPublicationMeshMixin", "StageCloudPublicationCallsMixin"}) {
            try (var input = CloudPublicationProfilerRegression.class.getResourceAsStream("/dev/overhead/qa/mixin/" + family + ".class")) {
                require(input != null, "Missing optional wrapper bytecode");
                new ClassReader(input.readAllBytes()).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                                if (!descriptor.equals("Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;")) return null;
                                count[0]++;
                                return new AnnotationVisitor(Opcodes.ASM9) {
                                    boolean exact;
                                    @Override public void visit(String name, Object value) { if (name.equals("require")) exact = value.equals(1); }
                                    @Override public void visitEnd() { require(exact, "Optional wrapper does not require its one exact invocation"); }
                                };
                            }
                        };
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
        require(count[0] == 4, "Unexpected per-corner/face/voxel or missing outer wrappers");
    }
    @SuppressWarnings("unchecked")
    private static Map<String, Long> metric(Map<String, Object> stages, String stage, String nesting, String metric) {
        return (Map<String, Long>) ((Map<String, Object>) ((Map<String, Object>) stages.get(stage)).get(nesting)).get(metric);
    }
    private static void restore(String property, String value) { if (value == null) System.clearProperty(property); else System.setProperty(property, value); }
    private static void reject(Runnable action, String message) {
        try { action.run(); throw new AssertionError(message); } catch (IllegalStateException expected) { }
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
