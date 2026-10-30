package dev.overhead.qa;

import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.mixin.client.gametest.ClientLevelAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/** QA-only pre-reset condition. Every chunk lookup explicitly declines chunk creation. */
public final class BenchmarkLoadedReadiness {
    public static final String POLICY = "player-chunk-anchored-full-native-window-before-reset-v1";
    static final int NATIVE_DISTANCE = 12, REQUIRED_RADIUS = 8, TIMEOUT_TICKS = 400, MAX_POLLS = 4096;
    static final double HABITAT_RADIUS = 112, VALIDATION_MARGIN = 8, ANCHOR_TOLERANCE = 1e-5;
    private BenchmarkLoadedReadiness() { }

    static Ticket await(ClientGameTestContext context, TestSingleplayerContext world, Vec3d expectedFoot) throws Exception {
        Plan plan = new Plan(expectedFoot, NATIVE_DISTANCE);
        Map<String, Object> queryAbi = prevalidateNoLoadQuery();
        Gate gate = context.computeOnClient(client -> {
            if (client.level == null || client.player == null || client.getCameraEntity() != client.player)
                throw new IllegalStateException("Loaded readiness requires the owned local player/world");
            return new Gate(plan, client.level, client.player, System::nanoTime);
        });
        boolean confirmed;
        do {
            context.waitFor(client -> gate.poll(new LiveSample(client)), gate.remainingTicks());
            // The existing queue drain is kept separate: it does not establish downloaded chunk coverage.
            world.getConnection().waitForChunksRender(false, gate.remainingTicks());
            confirmed = context.computeOnClient(client -> gate.confirmRendered(new LiveSample(client)));
        } while (!confirmed);
        return new Ticket(gate, queryAbi);
    }

    static final class Ticket {
        final Gate gate;
        final Map<String, Object> queryAbi;
        boolean consumed;
        Ticket(Gate gate, Map<String, Object> queryAbi) { this.gate = gate; this.queryAbi = queryAbi; }
        Map<String, Object> beforeReset(Minecraft client) {
            if (consumed) throw new IllegalStateException("Loaded-readiness ticket was already used by a reset");
            var result = gate.confirmBeforeReset(new LiveSample(client), queryAbi); consumed = true; return result;
        }
    }

    record ChunkKey(int x, int z) { }
    static final class Plan {
        final Vec3d anchorFoot;
        final int anchorChunkX, anchorChunkZ, nativeDistance;
        final List<ChunkKey> required;
        final String requiredHash;
        Plan(Vec3d anchorFoot, int nativeDistance) throws Exception {
            if (anchorFoot == null || !anchorFoot.isFinite() || Math.abs(anchorFoot.x()) > 29_999_000
                    || Math.abs(anchorFoot.z()) > 29_999_000 || nativeDistance != NATIVE_DISTANCE)
                throw new IllegalStateException("Unsupported or unavailable fixed native readiness anchor/distance");
            this.anchorFoot = anchorFoot; this.nativeDistance = nativeDistance;
            anchorChunkX = ((int) Math.floor(anchorFoot.x())) >> 4;
            anchorChunkZ = ((int) Math.floor(anchorFoot.z())) >> 4;
            var chunks = new ArrayList<ChunkKey>(289); var encoded = new StringBuilder();
            for (int x = anchorChunkX - REQUIRED_RADIUS; x <= anchorChunkX + REQUIRED_RADIUS; x++)
                for (int z = anchorChunkZ - REQUIRED_RADIUS; z <= anchorChunkZ + REQUIRED_RADIUS; z++) {
                    if (!nativeMaskContains(anchorChunkX, anchorChunkZ, nativeDistance, x, z))
                        throw new IllegalStateException("Required readiness chunk lies outside the actual native view mask");
                    chunks.add(new ChunkKey(x, z)); encoded.append(x).append(',').append(z).append('\n');
                }
            if (chunks.size() != 289) throw new IllegalStateException("Incomplete fixed readiness mask");
            required = List.copyOf(chunks);
            requiredHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded.toString().getBytes(StandardCharsets.UTF_8)));
        }
        Map<String, Object> identity(Vec3d actualFoot) {
            var value = new LinkedHashMap<String, Object>();
            value.put("policy", POLICY); value.put("anchorFoot", anchorFoot); value.put("actualFootAtReady", actualFoot);
            value.put("anchorChunkX", anchorChunkX); value.put("anchorChunkZ", anchorChunkZ);
            value.put("nativeRenderDistanceChunks", nativeDistance); value.put("habitatRadiusBlocks", HABITAT_RADIUS);
            value.put("validationMarginBlocks", VALIDATION_MARGIN); value.put("requiredChunkRadius", REQUIRED_RADIUS);
            value.put("requiredChunkCount", required.size()); value.put("requiredChunks", required);
            value.put("requiredChunkSetSha256", requiredHash); value.put("nativeViewMaskVerified", true);
            value.put("stableDistinctClientTicks", 2); value.put("renderAndLightReady", true); value.put("ready", true);
            value.put("readyAtReset", true);
            return Collections.unmodifiableMap(value);
        }
    }

    /** The same strict, non-expanded mask used by pinned Minecraft26.3 ChunkTrackingView. */
    static boolean nativeMaskContains(int anchorX, int anchorZ, int distance, int x, int z) {
        long dx = Math.max(0, Math.abs((long) x - anchorX) - 1);
        long dz = Math.max(0, Math.abs((long) z - anchorZ) - 1);
        return dx * dx + dz * dz < (long) distance * distance;
    }

    interface Sample {
        Object world(); Object player(); Object cameraEntity(); Vec3d foot(); int nativeDistance(); int tick();
        boolean loadedFull(int x, int z);
        boolean renderReady();
    }
    private static final class LiveSample implements Sample {
        final Minecraft client;
        LiveSample(Minecraft client) { this.client = client; }
        public Object world() { return client.level; }
        public Object player() { return client.player; }
        public Object cameraEntity() { return client.getCameraEntity(); }
        public Vec3d foot() { return new Vec3d(client.player.getX(), client.player.getY(), client.player.getZ()); }
        public int nativeDistance() { return client.options.getEffectiveRenderDistance(); }
        public int tick() { return client.player.tickCount; }
        public boolean loadedFull(int x, int z) {
            return client.level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false) != null;
        }
        public boolean renderReady() {
            return ((ClientLevelAccessor) client.level).getLightUpdateQueue().isEmpty()
                    && client.levelRenderer.hasRenderedAllSections();
        }
    }

    static final class Gate {
        final Plan plan;
        final Object world, player;
        final LongSupplier clock;
        final long started;
        int polls, firstTick = -1, lastTick = -1, lastReadyTick = -1, stableTicks, firstMissing = -1, maximumMissing;
        Vec3d actualFoot;
        boolean ready, failed, renderDrained, resetConfirmed;
        Gate(Plan plan, Object world, Object player, LongSupplier clock) {
            if (plan == null || world == null || player == null) throw new IllegalStateException("Missing readiness ownership");
            this.plan = plan; this.world = world; this.player = player; this.clock = clock; started = clock.getAsLong();
        }
        boolean poll(Sample sample) {
            if (failed || resetConfirmed) throw new IllegalStateException("Failed or consumed loaded-readiness condition cannot be resumed");
            renderDrained = false;
            if (sample.world() != world || sample.player() != player || sample.cameraEntity() != player
                    || sample.nativeDistance() != plan.nativeDistance) bad("world, player, camera or native-distance identity changed");
            int tick = sample.tick();
            if (firstTick < 0) firstTick = tick;
            if (tick < 0 || tick < firstTick || tick < lastTick || tick - firstTick > TIMEOUT_TICKS || ++polls > MAX_POLLS)
                bad("loaded readiness exceeded its bounded client-tick/poll timeout");
            lastTick = tick; actualFoot = sample.foot();
            int missing = plan.required.size();
            boolean anchorReady = close(actualFoot, plan.anchorFoot);
            if (anchorReady) {
                missing = 0;
                for (var chunk : plan.required) if (!sample.loadedFull(chunk.x(), chunk.z())) missing++;
            }
            if (firstMissing < 0) firstMissing = missing;
            maximumMissing = Math.max(maximumMissing, missing);
            if (!anchorReady || missing != 0) { stableTicks = 0; lastReadyTick = -1; ready = false; return false; }
            if (tick != lastReadyTick) { stableTicks = Math.min(2, stableTicks + 1); lastReadyTick = tick; }
            ready = stableTicks >= 2; return ready;
        }
        boolean confirmRendered(Sample sample) {
            renderDrained = poll(sample) && sample.renderReady(); return renderDrained;
        }
        int remainingTicks() {
            if (failed || resetConfirmed) throw new IllegalStateException("Failed or consumed loaded-readiness condition cannot wait again");
            int elapsed = firstTick < 0 ? 0 : lastTick - firstTick;
            if (elapsed >= TIMEOUT_TICKS) bad("loaded readiness exhausted its client-tick timeout");
            return TIMEOUT_TICKS - elapsed;
        }
        Map<String, Object> confirmBeforeReset(Sample sample, Map<String, Object> queryAbi) {
            if (failed || resetConfirmed || !renderDrained || !ready || stableTicks < 2 || firstTick < 0
                    || lastTick <= firstTick) bad("loaded-readiness reset lacks the completed stable/rendered condition");
            if (sample.world() != world || sample.player() != player || sample.cameraEntity() != player
                    || sample.nativeDistance() != plan.nativeDistance || !close(sample.foot(), plan.anchorFoot)
                    || sample.tick() < lastTick || sample.tick() - firstTick > TIMEOUT_TICKS || !sample.renderReady())
                bad("loaded readiness changed before its RNG/clock reset");
            for (var chunk : plan.required) if (!sample.loadedFull(chunk.x(), chunk.z()))
                bad("required native terrain became unknown before its RNG/clock reset");
            actualFoot = sample.foot(); lastTick = sample.tick(); resetConfirmed = true;
            return Map.of("identity", plan.identity(actualFoot), "queryAbi", queryAbi,
                    "diagnostics", Map.of("polls", polls, "missingChunksAtFirstPoll", firstMissing,
                            "maxMissingChunks", maximumMissing, "elapsedMs", (clock.getAsLong() - started) / 1e6,
                            "waitedClientTicks", lastTick - firstTick));
        }
        void bad(String reason) { failed = true; ready = false; throw new IllegalStateException("Loaded readiness rejected: " + reason); }
    }
    private static boolean close(Vec3d actual, Vec3d expected) {
        return actual != null && actual.isFinite() && Math.abs(actual.x() - expected.x()) <= ANCHOR_TOLERANCE
                && Math.abs(actual.y() - expected.y()) <= ANCHOR_TOLERANCE && Math.abs(actual.z() - expected.z()) <= ANCHOR_TOLERANCE;
    }

    /** Inspect the compiled live adapter so an accidental creating/height/block lookup cannot pass a CPU check. */
    public static Map<String, Object> prevalidateNoLoadQuery() throws Exception {
        byte[] bytes;
        try (var input = BenchmarkLoadedReadiness.class.getResourceAsStream("/dev/overhead/qa/BenchmarkLoadedReadiness$LiveSample.class")) {
            if (input == null) throw new IllegalStateException("Missing live readiness adapter resource");
            bytes = input.readAllBytes();
        }
        int[] counts = new int[3];
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    int previousOpcode = -1;
                    boolean fullStatus;
                    @Override public void visitInsn(int opcode) { previousOpcode = opcode; }
                    @Override public void visitVarInsn(int opcode, int variable) { previousOpcode = opcode; }
                    @Override public void visitFieldInsn(int opcode, String owner, String field, String desc) {
                        fullStatus = opcode == Opcodes.GETSTATIC && owner.equals("net/minecraft/world/level/chunk/status/ChunkStatus") && field.equals("FULL");
                        previousOpcode = opcode;
                    }
                    @Override public void visitMethodInsn(int opcode, String owner, String method, String desc, boolean isInterface) {
                        if (method.equals("getChunk")) {
                            if (!name.equals("loadedFull") || !owner.equals("net/minecraft/client/multiplayer/ClientChunkCache")
                                    || !desc.equals("(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/LevelChunk;")
                                    || previousOpcode != Opcodes.ICONST_0 || !fullStatus)
                                throw new IllegalStateException("Readiness adapter does not use one explicit FULL,false chunk query");
                            counts[0]++; counts[1]++;
                        }
                        if (method.equals("getHeight") || method.equals("getBlockState") || method.equals("getOrCreateHeightmapUnprimed")
                                || method.equals("setBlock") || method.equals("send") || method.equals("sendPacket")) counts[2]++;
                        previousOpcode = opcode; fullStatus = false;
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (counts[0] != 1 || counts[1] != 1 || counts[2] != 0) throw new IllegalStateException("Incomplete or unsafe live readiness query inventory");
        return Map.of("verified", true, "chunkQuerySites", 1, "fullStatusVerified", true,
                "createFalseVerified", true, "forbiddenWorldQuerySites", 0);
    }
}
