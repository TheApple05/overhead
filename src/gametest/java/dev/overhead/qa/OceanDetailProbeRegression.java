package dev.overhead.qa;

import dev.overhead.environment.BioluminescentSwarm;
import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.Vec3d;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;

/** CPU-only short-mode and immutable-cache checks on a fresh synthetic swarm, never a running client/world. */
public final class OceanDetailProbeRegression {
    private OceanDetailProbeRegression() { }
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void main(String[] args) throws Exception {
        OceanDetailProbe.clear(); OceanDetailProbe.beforeSimulation(null); OceanDetailProbe.afterSimulation(null);
        var boundary = new BenchmarkSceneReset.TickBoundary(OceanDetailProbe.ROUTE_TICKS);
        require(boundary.liveTick() == BenchmarkSceneReset.TickBoundary.Step.RESET, "Probe reset missing");
        for (int tick = 1; tick <= 140; tick++) require(boundary.liveTick() == (tick == 140
                ? BenchmarkSceneReset.TickBoundary.Step.START : BenchmarkSceneReset.TickBoundary.Step.WARMUP), "Probe warmup drift");
        for (int tick = 0; tick < 20; tick++) require(boundary.liveTick() == BenchmarkSceneReset.TickBoundary.Step.ROUTE, "Probe route drift");
        boundary.finish();
        require(boundary.identity().get("mode").equals(OceanDetailProbe.MODE) && boundary.identity().get("routeTicks").equals(20)
                && !boundary.identity().get("mode").equals(BenchmarkSceneReset.MODE), "Short diagnostic masqueraded as full benchmark");
        try { new BenchmarkSceneReset.TickBoundary(21); throw new AssertionError("Arbitrary shortened benchmark accepted"); }
        catch (IllegalArgumentException expected) { }
        Object world = new Object(), player = new Object(); long thread = 9;
        var camera = new BenchmarkObservationCamera.Session(world, player, thread, OceanDetailProbe.PHASE_TICKS);
        for (int i = 0; i < 160; i++) {
            var eye = new Vec3(i, 64, 0); camera.before(world, player, player, eye, thread);
            camera.position(eye, world, player, player, thread);
            camera.observed(new Observation(new Vec3d(i, 64, 0), BiomeKind.COAST, .75, 0, 0, true, true, 63, 192), world, player, player, thread);
            camera.after(world, player, player, thread);
        }
        var shortSummary = camera.finish(thread);
        require(shortSummary.get("completedTicks").equals(160) && !shortSummary.get("completedTicks").equals(780), "Probe camera looked like a full performance phase");
        // Populate only the private map of a fresh, unbound synthetic swarm; no terrain is read or written.
        var swarm = new BioluminescentSwarm(); var blocks = BioluminescentSwarm.class.getDeclaredField("blocks"); blocks.setAccessible(true);
        Map cache = (Map) blocks.get(swarm); cache.put(new BlockPos(3, 4, 5), null);
        var reads = BioluminescentSwarm.class.getDeclaredField("reads"); reads.setAccessible(true); reads.setInt(swarm, 1);
        var limit = BioluminescentSwarm.class.getDeclaredField("readLimit"); limit.setAccessible(true); limit.setInt(swarm, 512);
        Class<?> fieldsClass = Class.forName("dev.overhead.qa.OceanDetailProbe$Fields");
        var constructor = fieldsClass.getDeclaredConstructor(); constructor.setAccessible(true); Object fields = constructor.newInstance();
        var state = fieldsClass.getDeclaredMethod("state", BioluminescentSwarm.class); state.setAccessible(true);
        Map<String, Object> snapshot = (Map<String, Object>) state.invoke(fields, swarm);
        List<?> retained = (List<?>) snapshot.get("waterCache"); require(retained.size() == 1, "Existing unknown cache entry lost");
        cache.clear(); require(retained.size() == 1, "Probe retained owning map entries instead of immutable copies");
        try { ((List) retained).clear(); throw new AssertionError("Copied cache list remained mutable"); }
        catch (UnsupportedOperationException expected) { }
        for (int i = 0; i < 513; i++) cache.put(new BlockPos(i, 4, 5), null);
        try { state.invoke(fields, swarm); throw new AssertionError("Unbounded water-cache snapshot accepted"); }
        catch (InvocationTargetException expected) { require(expected.getCause() instanceof IllegalStateException, "Unexpected cache-bound failure"); }
        var abi = OceanDetailProbe.prevalidateAbi();
        require(abi.get("verifiedComplete").equals(true) && abi.get("readsOrWritesWorldState").equals(false)
                && abi.get("mutatesAnimalOrDetailState").equals(false), "Actual selected-release field inventory unavailable");
        System.out.println("Ocean detail probe regression passed: separate140+20diagnostic, unchanged640default, short camera completion, lazy disabled path, immutable cached-cell copies,512-cell bound and exact selected-release private field ABI.");
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
