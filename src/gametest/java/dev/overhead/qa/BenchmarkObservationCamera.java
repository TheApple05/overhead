package dev.overhead.qa;

import dev.overhead.OverheadClient;
import dev.overhead.scene.Observation;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.Modifier;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

/** QA-only tick camera. Rendering still uses Minecraft's ordinary interpolated camera. */
public final class BenchmarkObservationCamera {
    public static final String POLICY = "actual-local-player-eye-latched-at-production-tick-head-v2";
    private static final String OBSERVE = "(Lnet/minecraft/client/Minecraft;)Ldev/overhead/scene/Observation;";
    private static final String TICK = "(Lnet/minecraft/client/Minecraft;)V";
    private static Session current;
    private static Map<String, Object> abi;

    private BenchmarkObservationCamera() { }

    static void begin(Minecraft client) throws Exception {
        if (current != null) throw new IllegalStateException("Benchmark camera was not cleared between phases");
        if (!Boolean.getBoolean("overhead.qa.earlyOceanTimingOnly")
                && !Boolean.getBoolean("overhead.qa.earlyOceanAllocationOnly"))
            throw new IllegalStateException("Tick camera requires an explicit separate benchmark mode");
        abi = prevalidateAbi();
        validateClient(client);
        current = new Session(client.level, client.player, Thread.currentThread().threadId(),
                OceanDetailProbe.requested() ? OceanDetailProbe.PHASE_TICKS : BenchmarkSceneReset.WARMUP_TICKS + BenchmarkSceneReset.ROUTE_TICKS);
    }

    private static void validateClient(Minecraft client) {
        if (client == null || client.level == null || client.player == null
                || client.getCameraEntity() != client.player || client.isPaused())
            throw new IllegalStateException("Benchmark requires the active local player's tick camera");
    }

    public static void beforeSimulation(Minecraft client) {
        if (current == null) return;
        validateClient(client);
        current.before(client.level, client.player, client.getCameraEntity(), client.player.getEyePosition(),
                Thread.currentThread().threadId());
    }

    public static void afterSimulation(Minecraft client) {
        if (current == null) return;
        validateClient(client);
        current.after(client.level, client.player, client.getCameraEntity(), Thread.currentThread().threadId());
    }

    public static Vec3 position(Vec3 original, Minecraft client) {
        if (current == null) return original;
        validateClient(client);
        return current.position(original, client.level, client.player, client.getCameraEntity(), Thread.currentThread().threadId());
    }

    public static void observed(Minecraft client, Observation observation) {
        if (current == null) return;
        validateClient(client);
        current.observed(observation, client.level, client.player, client.getCameraEntity(), Thread.currentThread().threadId());
    }

    static Map<String, Object> sample(Minecraft client, int routeTick) {
        if (current == null) throw new IllegalStateException("Missing benchmark camera session");
        validateClient(client);
        return current.sample(client.level, client.player, client.getCameraEntity(), client.player.getEyePosition(),
                routeTick, Thread.currentThread().threadId());
    }

    static Map<String, Object> finish() {
        if (current == null) throw new IllegalStateException("Missing benchmark camera stop");
        var result = current.finish(Thread.currentThread().threadId()); current = null; return result;
    }
    static Map<String, Object> abi() {
        if (abi == null) throw new IllegalStateException("Missing benchmark camera ABI");
        return abi;
    }
    static void clear() { current = null; abi = null; }

    /** Validate the actual loaded release class, not a current-checkout source approximation. */
    public static Map<String, Object> prevalidateAbi() throws Exception {
        var observe = OverheadClient.class.getDeclaredMethod("observe", Minecraft.class);
        var tick = OverheadClient.class.getDeclaredMethod("tick", Minecraft.class);
        if (!Modifier.isStatic(observe.getModifiers()) || observe.getReturnType() != Observation.class
                || Modifier.isStatic(tick.getModifiers()) || tick.getReturnType() != void.class)
            throw new IllegalStateException("Changed benchmark observation method ABI");
        byte[] bytes;
        try (var stream = OverheadClient.class.getResourceAsStream("/dev/overhead/OverheadClient.class")) {
            if (stream == null) throw new IllegalStateException("Missing original observation class resource");
            bytes = stream.readAllBytes();
        }
        int[] sites = new int[4];
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                boolean observation = name.equals("observe") && descriptor.equals(OBSERVE);
                boolean simulation = name.equals("tick") && descriptor.equals(TICK);
                if (!observation && !simulation) return null;
                sites[observation ? 0 : 1]++;
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean isInterface) {
                        if (observation && owner.equals("net/minecraft/client/Camera") && method.equals("position")) {
                            if (opcode != Opcodes.INVOKEVIRTUAL || !desc.equals("()Lnet/minecraft/world/phys/Vec3;") || isInterface)
                                throw new IllegalStateException("Changed camera-position invocation ABI");
                            sites[2]++;
                        }
                        if (simulation && owner.equals("dev/overhead/OverheadClient") && method.equals("observe")) {
                            if (opcode != Opcodes.INVOKESTATIC || !desc.equals(OBSERVE) || isInterface)
                                throw new IllegalStateException("Changed simulation observation invocation ABI");
                            sites[3]++;
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        for (int count : sites) if (count != 1) throw new IllegalStateException("Observation camera callsite is missing or duplicated");
        return Map.of("verifiedComplete", true, "observeDescriptor", OBSERVE, "tickDescriptor", TICK,
                "cameraPositionInvocations", sites[2], "tickObserveInvocations", sites[3],
                "overheadClientClassSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }

    /** Pure ownership/phase ledger. Vec3 and Observation inputs are immutable and retained without copying. */
    static final class Session {
        final Object world, player;
        final long owner;
        final int expectedTicks;
        boolean withinTick, stopped, failed;
        int simulationTicks, substitutions, observations, completedTicks, tickSubstitutions, tickObservations, violations;
        Vec3 eye, rawRenderCamera;
        Observation observation;

        Session(Object world, Object player, long owner) {
            this(world, player, owner, BenchmarkSceneReset.WARMUP_TICKS + BenchmarkSceneReset.ROUTE_TICKS);
        }
        Session(Object world, Object player, long owner, int expectedTicks) {
            if (world == null || player == null) throw new IllegalStateException("Missing benchmark camera owners");
            if (expectedTicks != BenchmarkSceneReset.WARMUP_TICKS + BenchmarkSceneReset.ROUTE_TICKS && expectedTicks != OceanDetailProbe.PHASE_TICKS)
                throw new IllegalStateException("Unsupported benchmark/probe camera tick bound");
            this.world = world; this.player = player; this.owner = owner;
            this.expectedTicks = expectedTicks;
        }
        void context(Object world, Object player, Object cameraEntity, long thread) {
            if (failed || stopped || world != this.world || player != this.player || cameraEntity != this.player || thread != owner)
                bad("changed world, player, camera entity, thread or stopped session");
        }
        void before(Object world, Object player, Object cameraEntity, Vec3 actualEye, long thread) {
            context(world, player, cameraEntity, thread);
            if (withinTick || simulationTicks != completedTicks || !finite(actualEye)
                    || simulationTicks >= expectedTicks)
                bad("nested, invalid or excess simulation tick");
            eye = actualEye; rawRenderCamera = null; observation = null;
            tickSubstitutions = tickObservations = 0; withinTick = true; simulationTicks++;
        }
        Vec3 position(Vec3 original, Object world, Object player, Object cameraEntity, long thread) {
            context(world, player, cameraEntity, thread);
            if (!withinTick || tickSubstitutions != 0 || !finite(original)) bad("missing tick or duplicated/nonfinite camera hook");
            rawRenderCamera = original; tickSubstitutions++; substitutions++; return eye;
        }
        void observed(Observation result, Object world, Object player, Object cameraEntity, long thread) {
            context(world, player, cameraEntity, thread);
            if (!withinTick || tickSubstitutions != 1 || tickObservations != 0 || !valid(result)
                    || !same(result.camera(), eye)) bad("missing, duplicated or mismatched returned production observation");
            observation = result; tickObservations++; observations++;
        }
        void after(Object world, Object player, Object cameraEntity, long thread) {
            context(world, player, cameraEntity, thread);
            if (!withinTick || tickSubstitutions != 1 || tickObservations != 1 || observation == null)
                bad("a production tick did not execute both exact observation hooks once");
            withinTick = false; completedTicks++;
        }
        Map<String, Object> sample(Object world, Object player, Object cameraEntity, Vec3 postStepEye, int routeTick, long thread) {
            context(world, player, cameraEntity, thread);
            if (withinTick || completedTicks != BenchmarkSceneReset.WARMUP_TICKS + routeTick || observation == null
                    || routeTick < 1 || routeTick > BenchmarkSceneReset.ROUTE_TICKS || !finite(postStepEye))
                bad("camera sample is outside its completed simulation tick");
            return Map.of("camera", observation.camera(), "simulationObservation", observation,
                    "simulationTick", completedTicks, "rawRenderCamera", vector(rawRenderCamera),
                    "postStepPlayerEye", vector(postStepEye));
        }
        Map<String, Object> finish(long thread) {
            if (failed || stopped || withinTick || thread != owner || simulationTicks != expectedTicks || completedTicks != expectedTicks
                    || substitutions != expectedTicks || observations != expectedTicks) bad("incomplete camera phase or stop");
            stopped = true;
            return Map.of("policy", POLICY, "simulationTicks", simulationTicks, "positionSubstitutions", substitutions,
                    "returnedObservations", observations, "completedTicks", completedTicks, "invariantViolations", violations,
                    "stopped", true);
        }
        void bad(String message) { violations++; failed = true; throw new IllegalStateException("Benchmark camera rejected: " + message); }
    }

    private static Vec3d vector(Vec3 value) { return new Vec3d(value.x, value.y, value.z); }
    private static boolean same(Vec3d value, Vec3 expected) {
        return value != null && Double.doubleToLongBits(value.x()) == Double.doubleToLongBits(expected.x)
                && Double.doubleToLongBits(value.y()) == Double.doubleToLongBits(expected.y)
                && Double.doubleToLongBits(value.z()) == Double.doubleToLongBits(expected.z);
    }
    private static boolean finite(Vec3 value) {
        return value != null && Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
    private static boolean valid(Observation value) {
        return value != null && value.camera() != null && value.camera().isFinite() && value.biome() != null
                && Double.isFinite(value.dayFraction()) && value.dayFraction() >= 0 && value.dayFraction() < 1
                && Float.isFinite(value.rain()) && value.rain() >= 0 && value.rain() <= 1
                && Float.isFinite(value.thunder()) && value.thunder() >= 0 && value.thunder() <= 1
                && Double.isFinite(value.terrainHeight()) && Double.isFinite(value.renderDistance()) && value.renderDistance() > 0;
    }
}
