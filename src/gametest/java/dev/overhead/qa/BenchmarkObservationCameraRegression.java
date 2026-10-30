package dev.overhead.qa;

import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.Vec3d;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** CPU-only replay/ownership tests and callsite inspection against the actual selected production JAR. */
public final class BenchmarkObservationCameraRegression {
    private BenchmarkObservationCameraRegression() { }
    private static final Object WORLD = new Object(), PLAYER = new Object();
    private static final long THREAD = 7;
    private static Observation observation(Vec3 eye) {
        return new Observation(new Vec3d(eye.x, eye.y, eye.z), BiomeKind.COAST, .75, 0, 0, true, true, 63, 192);
    }
    private static BenchmarkObservationCamera.Session session() {
        return new BenchmarkObservationCamera.Session(WORLD, PLAYER, THREAD);
    }
    private static void begin(BenchmarkObservationCamera.Session session, Vec3 eye) {
        session.before(WORLD, PLAYER, PLAYER, eye, THREAD);
    }
    private static void position(BenchmarkObservationCamera.Session session, Vec3 raw) {
        session.position(raw, WORLD, PLAYER, PLAYER, THREAD);
    }
    private static void observed(BenchmarkObservationCamera.Session session, Vec3 eye) {
        session.observed(observation(eye), WORLD, PLAYER, PLAYER, THREAD);
    }
    private static void end(BenchmarkObservationCamera.Session session) {
        session.after(WORLD, PLAYER, PLAYER, THREAD);
    }
    private static List<Map<String, Object>> replay(double rawOffset) {
        var session = session(); var samples = new ArrayList<Map<String, Object>>();
        for (int i = 1; i <= 780; i++) {
            int routeTick = Math.max(0, i - 140);
            double distance = Math.max(0, routeTick - 1) * .8;
            Vec3 actualTickEye = new Vec3(10 + distance * .6, 65.62, 20 + distance * .8);
            begin(session, actualTickEye);
            Vec3 raw = new Vec3(actualTickEye.x + rawOffset, actualTickEye.y - rawOffset, actualTickEye.z + rawOffset * .3);
            require(session.position(raw, WORLD, PLAYER, PLAYER, THREAD) == actualTickEye, "Camera was copied, interpolated or offset");
            observed(session, actualTickEye); end(session);
            if (routeTick > 0 && routeTick % 4 == 0) {
                Vec3 postStep = new Vec3(10 + routeTick * .8 * .6, 65.62, 20 + routeTick * .8 * .8);
                samples.add(session.sample(WORLD, PLAYER, PLAYER, postStep, routeTick, THREAD));
            }
        }
        Map<String, Object> finish = session.finish(THREAD);
        require(finish.size() == 7 && finish.get("stopped").equals(true) && finish.get("completedTicks").equals(780)
                && finish.get("positionSubstitutions").equals(780) && finish.get("returnedObservations").equals(780), "Camera ledger did not finish exactly780 real ticks");
        require(samples.size() == 160 && samples.getFirst().get("simulationTick").equals(144)
                && samples.getLast().get("simulationTick").equals(780), "Camera samples shifted away from route ticks");
        try { begin(session, Vec3.ZERO); throw new AssertionError("Stopped camera accepted another tick"); }
        catch (IllegalStateException expected) { }
        return samples;
    }
    public static void main(String[] args) throws Exception {
        BenchmarkObservationCamera.clear(); Vec3 original = new Vec3(-0., 1, 2);
        // This path must stay lazy on0.2.1, where the later detail-selector class does not exist.
        OceanDetailProbe.clear(); OceanDetailProbe.beforeSimulation(null); OceanDetailProbe.afterSimulation(null);
        require(BenchmarkObservationCamera.position(original, null) == original, "Disabled hook changed normal observation");
        BenchmarkObservationCamera.beforeSimulation(null); BenchmarkObservationCamera.afterSimulation(null);
        BenchmarkObservationCamera.observed(null, null);
        var a = replay(.05); var b = replay(.73);
        for (int i = 0; i < a.size(); i++) {
            for (String key : List.of("camera", "simulationObservation", "simulationTick", "postStepPlayerEye"))
                require(a.get(i).get(key).equals(b.get(i).get(key)), "FPS-dependent raw camera leaked into tick observation");
            require(!a.get(i).get("rawRenderCamera").equals(b.get(i).get("rawRenderCamera")), "Raw render-camera evidence was hidden");
        }
        // Every rejected session remains unusable; callers cannot catch an error and publish it later.
        reject(s -> position(s, Vec3.ZERO));
        reject(s -> { begin(s, Vec3.ZERO); begin(s, Vec3.ZERO); });
        reject(s -> { begin(s, Vec3.ZERO); end(s); });
        reject(s -> { begin(s, Vec3.ZERO); observed(s, Vec3.ZERO); });
        reject(s -> { begin(s, Vec3.ZERO); position(s, Vec3.ZERO); position(s, Vec3.ZERO); });
        reject(s -> { begin(s, Vec3.ZERO); position(s, Vec3.ZERO); observed(s, new Vec3(1, 0, 0)); });
        reject(s -> { begin(s, Vec3.ZERO); position(s, Vec3.ZERO); observed(s, Vec3.ZERO); observed(s, Vec3.ZERO); });
        reject(s -> s.before(new Object(), PLAYER, PLAYER, Vec3.ZERO, THREAD));
        reject(s -> s.before(WORLD, new Object(), PLAYER, Vec3.ZERO, THREAD));
        reject(s -> s.before(WORLD, PLAYER, new Object(), Vec3.ZERO, THREAD));
        reject(s -> s.before(WORLD, PLAYER, PLAYER, Vec3.ZERO, THREAD + 1));
        reject(s -> begin(s, new Vec3(Double.NaN, 0, 0)));
        reject(s -> { begin(s, Vec3.ZERO); position(s, new Vec3(0, Double.POSITIVE_INFINITY, 0)); });
        reject(s -> s.sample(WORLD, PLAYER, PLAYER, Vec3.ZERO, 4, THREAD));
        reject(s -> s.finish(THREAD));
        Map<String, Object> abi = BenchmarkObservationCamera.prevalidateAbi();
        require(abi.size() == 6 && abi.get("verifiedComplete").equals(true)
                && abi.get("cameraPositionInvocations").equals(1) && abi.get("tickObserveInvocations").equals(1)
                && ((String) abi.get("overheadClientClassSha256")).matches("[0-9a-f]{64}"), "Actual production camera callsite inventory incomplete");
        System.out.println("Benchmark camera regression passed: disabled passthrough,780 tick-eye observations,160 retained samples, independent raw render evidence, ownership/phase/hook guards and exact selected-release callsites; classSHA="
                + abi.get("overheadClientClassSha256"));
    }
    private interface Invalid { void run(BenchmarkObservationCamera.Session session); }
    private static void reject(Invalid invalid) {
        var session = session();
        try { invalid.run(session); throw new AssertionError("Invalid camera session was accepted"); }
        catch (IllegalStateException expected) {
            require(session.failed && session.violations == 1, "Camera failure was not retained");
            try { session.finish(THREAD); throw new AssertionError("Failed camera session produced evidence"); }
            catch (IllegalStateException rejected) { }
        }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
