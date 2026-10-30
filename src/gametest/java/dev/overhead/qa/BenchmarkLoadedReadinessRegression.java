package dev.overhead.qa;

import dev.overhead.scene.Vec3d;
import net.minecraft.server.level.ChunkTrackingView;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.util.Map;

/** Pure readiness state-machine tests and bytecode proof; creates no client, server or graphics context. */
public final class BenchmarkLoadedReadinessRegression {
    private BenchmarkLoadedReadinessRegression() { }
    private static final Object WORLD = new Object(), PLAYER = new Object();
    private static final Vec3d ANCHOR = new Vec3d(.5, 63.7, .5);
    private static final class Fake implements BenchmarkLoadedReadiness.Sample {
        Object world = WORLD, player = PLAYER, camera = PLAYER;
        Vec3d foot = ANCHOR;
        int distance = 12, tick = 100, queries;
        boolean allUnknown, rendered = true;
        BenchmarkLoadedReadiness.ChunkKey missing;
        public Object world() { return world; } public Object player() { return player; }
        public Object cameraEntity() { return camera; } public Vec3d foot() { return foot; }
        public int nativeDistance() { return distance; } public int tick() { return tick; }
        public boolean renderReady() { return rendered; }
        public boolean loadedFull(int x, int z) { queries++; return !allUnknown && (missing == null || missing.x() != x || missing.z() != z); }
    }
    private static BenchmarkLoadedReadiness.Gate gate(BenchmarkLoadedReadiness.Plan plan) {
        return new BenchmarkLoadedReadiness.Gate(plan, WORLD, PLAYER, () -> 0L);
    }
    private static void stabilize(BenchmarkLoadedReadiness.Gate gate, Fake sample) {
        require(!gate.poll(sample), "One ready tick was accepted"); sample.tick++;
        require(gate.confirmRendered(sample), "Two distinct ready ticks plus rendered state were rejected");
    }
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void main(String[] args) throws Exception {
        var plan = new BenchmarkLoadedReadiness.Plan(ANCHOR, 12);
        require(plan.required.size() == 289 && plan.anchorChunkX == 0 && plan.anchorChunkZ == 0, "Readiness required set drift");
        require(plan.required.getFirst().equals(new BenchmarkLoadedReadiness.ChunkKey(-8, -8))
                && plan.required.getLast().equals(new BenchmarkLoadedReadiness.ChunkKey(8, 8)), "Required set ordering/extent drift");
        for (int x = -24; x <= 24; x++) for (int z = -24; z <= 24; z++)
            require(BenchmarkLoadedReadiness.nativeMaskContains(0, 0, 12, x, z)
                    == ChunkTrackingView.isInViewDistance(0, 0, 12, x, z), "Readiness mask differs from actual pinned Minecraft mask");
        require(!BenchmarkLoadedReadiness.nativeMaskContains(0, 0, 12, 12, 12)
                && BenchmarkLoadedReadiness.nativeMaskContains(0, 0, 12, 8, 8), "Unsafe render-distance-square assumption returned");
        var negative = new BenchmarkLoadedReadiness.Plan(new Vec3d(-.5, 63.7, -.5), 12);
        require(negative.anchorChunkX == -1 && negative.anchorChunkZ == -1, "Negative-coordinate anchor truncated instead of floored");
        try { ((java.util.List) plan.required).clear(); throw new AssertionError("Required chunk set is mutable"); }
        catch (UnsupportedOperationException expected) { }
        for (int distance : new int[]{0, 6, 11, 13}) {
            try { new BenchmarkLoadedReadiness.Plan(ANCHOR, distance); throw new AssertionError("Unsupported native distance accepted"); }
            catch (IllegalStateException expected) { }
        }
        try { new BenchmarkLoadedReadiness.Plan(new Vec3d(Double.NaN, 0, 0), 12); throw new AssertionError("Unknown anchor accepted"); }
        catch (IllegalStateException expected) { }
        Map<String, Object> queryAbi = BenchmarkLoadedReadiness.prevalidateNoLoadQuery();
        require(queryAbi.get("verified").equals(true) && queryAbi.get("createFalseVerified").equals(true)
                && queryAbi.get("fullStatusVerified").equals(true) && queryAbi.get("chunkQuerySites").equals(1), "Actual live adapter no-load proof failed");
        var stable = gate(plan); var ready = new Fake();
        require(!stable.poll(ready) && !stable.poll(ready), "Repeated polling in one client tick counted as distinct readiness");
        ready.tick++; require(stable.confirmRendered(ready), "Distinct ready tick was not accepted");
        var result = stable.confirmBeforeReset(ready, queryAbi); var identity = (Map<String, Object>) result.get("identity");
        require(identity.get("ready").equals(true) && identity.get("readyAtReset").equals(true)
                && identity.get("requiredChunkCount").equals(289), "Reset readiness evidence incomplete");
        try { stable.poll(ready); throw new AssertionError("Consumed readiness cohort resumed"); }
        catch (IllegalStateException expected) { }
        var missing = gate(plan); var miss = new Fake(); miss.missing = new BenchmarkLoadedReadiness.ChunkKey(0, 0);
        require(!missing.poll(miss), "One unknown required chunk was silently skipped");
        miss.tick++; miss.missing = null; require(!missing.poll(miss), "Unknown-to-ready transition skipped stable tick");
        miss.tick++; require(missing.confirmRendered(miss), "Recovered loaded chunk window never became ready");
        var recovered = missing.confirmBeforeReset(miss, queryAbi);
        require(((Map) recovered.get("diagnostics")).get("missingChunksAtFirstPoll").equals(1), "Initial missing-chunk evidence was hidden");
        var wrongAnchor = gate(plan); var atWrongPlace = new Fake(); atWrongPlace.foot = new Vec3d(512.5, 63.7, .5);
        require(!wrongAnchor.poll(atWrongPlace) && atWrongPlace.queries == 0, "Stale storage/player center was accepted or queried as the anchor");
        atWrongPlace.tick += 401;
        reject(() -> wrongAnchor.poll(atWrongPlace), "Wrong-anchor timeout was accepted");
        var unknown = gate(plan); var notLoaded = new Fake(); notLoaded.allUnknown = true;
        require(!unknown.poll(notLoaded), "All-unknown terrain was accepted"); notLoaded.tick += 401;
        reject(() -> unknown.poll(notLoaded), "Unknown terrain escaped bounded timeout");
        var lateLoss = gate(plan); var lost = new Fake(); stabilize(lateLoss, lost); lost.missing = plan.required.getFirst();
        reject(() -> lateLoss.confirmBeforeReset(lost, queryAbi), "Terrain loss between wait and RNG reset was accepted");
        var noRender = gate(plan); var unrendered = new Fake(); unrendered.rendered = false;
        require(!noRender.poll(unrendered), "Single unrendered tick accepted"); unrendered.tick++;
        require(!noRender.confirmRendered(unrendered), "Loaded chunks bypassed the existing render/light readiness");
        reject(() -> noRender.confirmBeforeReset(unrendered, queryAbi), "Reset bypassed render/light readiness");
        for (int kind = 0; kind < 4; kind++) {
            var changed = gate(plan); var fake = new Fake();
            if (kind == 0) fake.world = new Object(); else if (kind == 1) fake.player = new Object();
            else if (kind == 2) fake.camera = new Object(); else fake.distance = 6;
            reject(() -> changed.poll(fake), "Changed readiness ownership/options were accepted");
        }
        verifyResetOrder();
        System.out.println("Loaded benchmark readiness regression passed: actual native mask,289 immutable required chunks, fixed anchor, unknown/missing/render/timeout/ownership guards, distinct ticks, reset recheck, compiled FULL,false query and readiness-before-RNG ordering.");
    }
    private static void verifyResetOrder() throws Exception {
        byte[] bytes;
        try (var input = BenchmarkLoadedReadinessRegression.class.getResourceAsStream("/dev/overhead/qa/LivingOceanVisualFixture$Driver.class")) {
            if (input == null) throw new AssertionError("Missing actual driver bytecode"); bytes = input.readAllBytes();
        }
        int[] calls = new int[2];
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                if (!name.equals("step")) return null;
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean isInterface) {
                        if (owner.equals("dev/overhead/qa/BenchmarkLoadedReadiness$Ticket") && name.equals("beforeReset")) calls[0]++;
                        if (owner.equals("dev/overhead/qa/BenchmarkSceneReset") && name.equals("resetClient")) {
                            require(calls[0] == 1, "RNG/clock reset precedes the loaded readiness recheck"); calls[1]++;
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        require(calls[0] == 1 && calls[1] == 1, "Actual reset/readiness callsite inventory changed");
    }
    private static void reject(Runnable action, String message) {
        try { action.run(); throw new AssertionError(message); } catch (IllegalStateException expected) { }
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
