package dev.overhead.qa;

import dev.overhead.OverheadClient;
import dev.overhead.environment.BioluminescentSwarm;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Passive, explicitly unmeasured diagnostic. It copies existing state and never queries terrain. */
public final class OceanDetailProbe {
    public static final String MODE = "passive-loaded-ocean-detail-probe-140warm20route-v2";
    static final int ROUTE_TICKS = 20, PHASE_TICKS = BenchmarkSceneReset.WARMUP_TICKS + ROUTE_TICKS;
    static final int MAX_PHASES = 4, MAX_CACHE_CELLS = 512, MAX_ANIMALS = 96;
    private static Capture current;
    private static int phases;
    private OceanDetailProbe() { }

    static boolean requested() { return Boolean.getBoolean("overhead.qa.earlyOceanDetailProbe"); }
    static void begin(Minecraft client, String phase) throws Exception {
        if (!requested() || !Boolean.getBoolean("overhead.qa.earlyOceanTimingOnly") || current != null
                || phases >= MAX_PHASES || NativeFrameProfiler.isActive())
            throw new IllegalStateException("Detail probe is not a separate, bounded, unmeasured phase");
        current = new Capture(client, phase, new Fields()); phases++;
    }
    public static void beforeSimulation(Minecraft client) {
        if (current != null) current.before(client);
    }
    public static void afterSimulation(Minecraft client) {
        if (current != null) current.after(client);
    }
    static Map<String, Object> finish() throws Exception {
        if (current == null) throw new IllegalStateException("Missing detail probe stop");
        var result = current.finish(); current = null; return result;
    }
    static void clear() { current = null; phases = 0; }

    public static Map<String, Object> prevalidateAbi() throws Exception { return new Fields().abi(); }

    private static final class Capture {
        final Object world, player;
        final long thread = Thread.currentThread().threadId();
        final String phase;
        final Fields fields;
        final List<Map<String, Object>> rows = new ArrayList<>(PHASE_TICKS);
        Map<String, Object> pending;
        Capture(Minecraft client, String phase, Fields fields) {
            this.world = client.level; this.player = client.player; this.phase = phase; this.fields = fields;
            context(client);
        }
        void context(Minecraft client) {
            if (Thread.currentThread().threadId() != thread || client.level != world || client.player != player
                    || client.level == null || client.player == null || client.getCameraEntity() != player)
                throw new IllegalStateException("Detail probe world, player, camera or thread changed");
        }
        void before(Minecraft client) {
            context(client);
            if (pending != null || rows.size() >= PHASE_TICKS) throw new IllegalStateException("Detail probe tick bound or phase mismatch");
            var camera = client.gameRenderer.mainCamera(); var forward = camera.forwardVector(); var up = camera.upVector();
            var position = camera.position(); var eye = client.player.getEyePosition();
            var head = new LinkedHashMap<String, Object>();
            head.put("cameraInitialized", camera.isInitialized());
            head.put("cameraPosition", new Vec3d(position.x, position.y, position.z));
            head.put("forward", new Vec3d(forward.x(), forward.y(), forward.z()));
            head.put("up", new Vec3d(up.x(), up.y(), up.z()));
            head.put("fov", camera.getFov()); head.put("fovFloatBits", Float.floatToRawIntBits(camera.getFov()));
            head.put("cameraYaw", camera.yRot()); head.put("cameraPitch", camera.xRot());
            head.put("playerYaw", client.player.getYRot()); head.put("playerPitch", client.player.getXRot());
            head.put("playerEye", new Vec3d(eye.x, eye.y, eye.z));
            head.put("pixelWidth", client.getWindow().getWidth()); head.put("pixelHeight", client.getWindow().getHeight());
            head.put("configuredFov", client.options.fov().get()); head.put("fovEffectScale", client.options.fovEffectScale().get());
            head.put("cameraType", client.options.getCameraType().name());
            try { head.put("animalsBefore", fields.animals(OverheadClient.currentEnvironment().ocean())); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException("Detail probe animal inventory changed", error); }
            var row = new LinkedHashMap<String, Object>(); int tick = rows.size() + 1;
            row.put("simulationTick", tick); row.put("stage", tick <= BenchmarkSceneReset.WARMUP_TICKS ? "warmup" : "route");
            row.put("routeTick", Math.max(0, tick - BenchmarkSceneReset.WARMUP_TICKS)); row.put("head", Collections.unmodifiableMap(head));
            pending = row;
        }
        void after(Minecraft client) {
            context(client);
            if (pending == null) throw new IllegalStateException("Detail probe lacks its matching tick HEAD");
            try { pending.put("after", fields.state(OverheadClient.currentEnvironment().ocean())); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException("Detail probe state inventory changed", error); }
            rows.add(Collections.unmodifiableMap(pending)); pending = null;
        }
        Map<String, Object> finish() throws Exception {
            if (pending != null || rows.size() != PHASE_TICKS) throw new IllegalStateException("Incomplete detail probe phase");
            return Map.of("mode", MODE, "phase", phase, "rows", List.copyOf(rows), "abi", fields.abi(),
                    "warmupTicks", BenchmarkSceneReset.WARMUP_TICKS, "routeTicks", ROUTE_TICKS,
                    "timingOrPerformanceAcceptance", false, "additionalWorldQueries", 0,
                    "bounds", Map.of("phases", MAX_PHASES, "ticksPerPhase", PHASE_TICKS,
                            "cacheCellsPerTick", MAX_CACHE_CELLS, "animalsPerTick", MAX_ANIMALS));
        }
    }

    private static final class Fields {
        final Field animals = field(BioluminescentSwarm.class, "animals", List.class);
        final Field blocks = field(BioluminescentSwarm.class, "blocks", Map.class);
        final Field reads = field(BioluminescentSwarm.class, "reads", int.class);
        final Field readLimit = field(BioluminescentSwarm.class, "readLimit", int.class);
        final Field ticks = field(BioluminescentSwarm.class, "ticks", long.class);
        final Field wind = field(BioluminescentSwarm.class, "wind", Vec3d.class);
        final Class<?> selectorClass = Class.forName("dev.overhead.environment.OceanDetailSelector");
        final Class<?> viewClass = Class.forName("dev.overhead.environment.OceanDetailSelector$View");
        final Field view = field(BioluminescentSwarm.class, "detailView", viewClass);
        final Class<?> animal = Class.forName("dev.overhead.environment.BioluminescentSwarm$Animal");
        final Field id = field(animal, "id", long.class), position = field(animal, "position", Vec3d.class),
                preferred = field(animal, "detailPreferred", boolean.class), previousMesh = field(animal, "previousMesh", List.class),
                emittedAt = field(animal, "emittedAt", long.class), size = field(animal, "size", double.class),
                jelly = field(animal, "jelly", boolean.class), yaw = field(animal, "yaw", double.class);
        final Map<String, Field> viewFields = new LinkedHashMap<>();
        Fields() throws ReflectiveOperationException {
            for (String name : List.of("camera", "forward", "right", "up")) viewFields.put(name, field(viewClass, name, Vec3d.class));
            for (String name : List.of("verticalTangent", "horizontalTangent", "verticalRadiusScale", "horizontalRadiusScale", "focalPixels"))
                viewFields.put(name, field(viewClass, name, double.class));
        }
        List<Map<String, Object>> animals(BioluminescentSwarm swarm) throws ReflectiveOperationException {
            List<?> source = (List<?>) animals.get(swarm);
            if (source.size() > MAX_ANIMALS) throw new IllegalStateException("Detail probe animal bound exceeded");
            var result = new ArrayList<Map<String, Object>>(source.size());
            for (Object value : source) {
                if (value.getClass() != animal) throw new IllegalStateException("Changed detail probe animal type");
                result.add(Map.of("id", id.getLong(value), "position", position.get(value), "detailPreferred", preferred.getBoolean(value),
                        "previousMeshSize", ((List<?>) previousMesh.get(value)).size(), "emittedAt", emittedAt.getLong(value),
                        "size", size.getDouble(value), "jelly", jelly.getBoolean(value), "yaw", yaw.getDouble(value)));
            }
            return List.copyOf(result);
        }
        Map<String, Object> state(BioluminescentSwarm swarm) throws ReflectiveOperationException {
            var result = new LinkedHashMap<String, Object>(); Object detail = view.get(swarm);
            var copiedView = new LinkedHashMap<String, Object>(); copiedView.put("known", viewFields.get("camera").get(detail) != null);
            for (var entry : viewFields.entrySet()) copiedView.put(entry.getKey(), entry.getValue().get(detail));
            result.put("detailView", Collections.unmodifiableMap(copiedView)); result.put("animals", animals(swarm));
            var visible = new ArrayList<Map<String, Object>>();
            if (swarm.visibleAnimals().size() > MAX_ANIMALS) throw new IllegalStateException("Detail probe visible animal bound exceeded");
            for (var value : swarm.visibleAnimals()) visible.add(Map.of("id", value.id(), "center", value.center(), "radius", value.radius(),
                    "jelly", value.jelly(), "firstQuad", value.firstQuad(), "quadCount", value.quadCount()));
            result.put("visibleAnimals", List.copyOf(visible)); result.put("reads", reads.getInt(swarm)); result.put("readLimit", readLimit.getInt(swarm));
            result.put("oceanTick", ticks.getLong(swarm)); result.put("wind", wind.get(swarm));
            Map<?, ?> cache = (Map<?, ?>) blocks.get(swarm);
            if (cache.size() > MAX_CACHE_CELLS || reads.getInt(swarm) > MAX_CACHE_CELLS || readLimit.getInt(swarm) > MAX_CACHE_CELLS)
                throw new IllegalStateException("Detail probe Balanced water-cache/read bound exceeded");
            var cells = new ArrayList<CachedCell>(cache.size());
            for (var entry : cache.entrySet()) {
                BlockPos pos = (BlockPos) entry.getKey(); BlockState state = (BlockState) entry.getValue();
                cells.add(new CachedCell(pos.getX(), pos.getY(), pos.getZ(), state == null ? null : Block.getId(state)));
            }
            cells.sort(Comparator.comparingInt(CachedCell::x).thenComparingInt(CachedCell::y).thenComparingInt(CachedCell::z));
            result.put("waterCache", List.copyOf(cells));
            return Collections.unmodifiableMap(result);
        }
        Map<String, Object> abi() throws Exception {
            return Map.of("verifiedComplete", true, "fieldInventory", "Swarm animals/blocks/reads/readLimit/ticks/wind/detailView; Animal id/position/detailPreferred/previousMesh/emittedAt/size/jelly/yaw; immutable View camera/basis/projection scalars",
                    "swarmClassSha256", hash(BioluminescentSwarm.class), "detailSelectorClassSha256", hash(selectorClass),
                    "readsOrWritesWorldState", false, "mutatesAnimalOrDetailState", false);
        }
    }
    private record CachedCell(int x, int y, int z, Integer stateRegistryId) { }
    private static Field field(Class<?> owner, String name, Class<?> type) {
        try {
            Field field = owner.getDeclaredField(name);
            if (field.getType() != type) throw new IllegalStateException("Changed detail probe field: " + name);
            field.setAccessible(true); return field;
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Missing detail probe field: " + name, error); }
    }
    private static String hash(Class<?> type) throws Exception {
        try (var input = type.getResourceAsStream('/' + type.getName().replace('.', '/') + ".class")) {
            if (input == null) throw new IllegalStateException("Missing original detail probe class resource");
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes()));
        }
    }
}
