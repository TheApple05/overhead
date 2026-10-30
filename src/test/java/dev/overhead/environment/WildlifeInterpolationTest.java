package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WildlifeInterpolationTest {
    @BeforeAll static void bootstrapWithoutAWorld() {
        SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();
    }

    @Test void firstConstructionMatchesTheExistingMeshAndWithPreviousPathBitForBit() {
        for (boolean jelly : new boolean[]{false, true}) for (boolean detailed : new boolean[]{false, true})
            for (Vec3d center : List.of(new Vec3d(-0.0, 0, -0.0),
                    new Vec3d(-29_999_999.5, 59.5, 29_999_999.5),
                    new Vec3d(29_999_999.5, 59.5, -29_999_999.5)))
                for (double yaw : new double[]{-0.0, .7, -2.8, Math.PI})
                    for (double phase : new double[]{0, 2.6, 36_000}) {
                        var previous = OceanWildlifeGeometry.mesh(center.add(-.03125, .0625, .015625),
                                yaw - .13, 1.4, phase - .15, jelly, 0x58d8ff, 190, detailed);
                        var current = OceanWildlifeGeometry.mesh(center, yaw, 1.4, phase, jelly, 0x58d8ff, 230, detailed);
                        var expected = legacyPrevious(current, previous);
                        var actual = OceanWildlifeGeometry.mesh(center, yaw, 1.4, phase, jelly, 0x58d8ff, 230, detailed, previous);
                        same(expected, actual);
                        for (int face = 0; face < actual.size(); face++) {
                            assertSame(previous.get(face).a(), actual.get(face).previous().a());
                            assertSame(previous.get(face).d(), actual.get(face).previous().d());
                            assertNull(current.get(face).previous(), "Historical mesh API must stay current-only");
                        }
                        assertThrows(UnsupportedOperationException.class, actual::clear);
                    }
    }

    @Test void repeatedGenerationsRetainSnapshotsWithoutFollowingOldFaceOrMeshChains() {
        var previous = OceanWildlifeGeometry.mesh(Vec3d.ZERO, .2, 1.4, 0, true, 0x58d8ff, 230, true);
        List<AmbientQuad> retained = null, expectedRetained = null;
        for (int generation = 1; generation <= 32; generation++) {
            Vec3d center = new Vec3d(generation * .03125, 59.5, -.125);
            var raw = OceanWildlifeGeometry.mesh(center, .2, 1.4, generation * .15, true, 0x58d8ff, 230, true);
            var expected = legacyPrevious(raw, previous);
            var next = OceanWildlifeGeometry.mesh(center, .2, 1.4, generation * .15, true, 0x58d8ff, 230, true, previous);
            same(expected, next);
            // Passing an interpolated history still attaches only its current corners.
            for (int face = 0; face < next.size(); face++) assertSame(previous.get(face).a(), next.get(face).previous().a());
            if (generation == 1) { retained = next; expectedRetained = expected; }
            same(expectedRetained, retained);
            previous = next;
        }
        for (var component : AmbientQuad.Previous.class.getRecordComponents())
            assertEquals(Vec3d.class, component.getType(), "History may contain coordinates, never old faces or lists");
    }

    @Test void missingOrDifferentTopologyHistoryKeepsTheHistoricalRawMesh() {
        for (boolean jelly : new boolean[]{false, true}) {
            var prior = OceanWildlifeGeometry.mesh(Vec3d.ZERO, .2, 1.4, 0, jelly, 0x58d8ff, 190, false);
            var raw = OceanWildlifeGeometry.mesh(Vec3d.ZERO, .2, 1.4, .15, jelly, 0x58d8ff, 230, true);
            same(raw, OceanWildlifeGeometry.mesh(Vec3d.ZERO, .2, 1.4, .15, jelly, 0x58d8ff, 230, true, prior));
            same(raw, OceanWildlifeGeometry.mesh(Vec3d.ZERO, .2, 1.4, .15, jelly, 0x58d8ff, 230, true, null));
            same(raw, OceanWildlifeGeometry.mesh(Vec3d.ZERO, .2, 1.4, .15, jelly, 0x58d8ff, 230, true, List.of()));
        }
    }

    @Test void failedSweepRemovalPreservesEveryOtherAttributeAndDoesNotCopyRawFaces() {
        Vec3d a = new Vec3d(-0.0, 1, 2), b = new Vec3d(1, 1, 2), c = new Vec3d(1, 2, 2), d = new Vec3d(0, 2, 2);
        var current = new AmbientQuad(a, b, c, d, 0x80123456, true, true, AmbientQuad.Material.WATER_RIPPLE,
                null, new AmbientQuad.VertexColors(0x70123456, 0x60123456, 0x50123456), 3,
                new AmbientQuad.UvRect(.1f, .2f, .8f, .9f));
        var raw = List.of(current);
        assertSame(raw, OceanWildlifeGeometry.withoutPrevious(raw));
        var moving = current.withPrevious(current);
        var result = OceanWildlifeGeometry.withoutPrevious(List.of(moving, current));
        same(List.of(current, current), result);
        assertSame(current, result.get(1)); assertSame(a, result.getFirst().a());
        assertThrows(UnsupportedOperationException.class, result::clear);
    }

    @Test void actualExtractionMatchesLegacyFreshAndSweptReadsAtEveryUnavailableCell() throws Exception {
        for (boolean jelly : new boolean[]{false, true}) for (boolean detailed : new boolean[]{false, true}) {
            var clean = new Fixture(jelly, detailed, new Vec3d(.5, 59.5, .5), .2, true);
            var reference = clean.legacy(true);
            assertFalse(reference.isEmpty()); assertTrue(reference.stream().allMatch(q -> q.previous() != null));
            Set<BlockPos> touched = new LinkedHashSet<>();
            clean.cache.accesses.forEach(access -> touched.add(access.cell()));
            assertFalse(touched.isEmpty());
            for (BlockPos cell : touched) for (int mode = 0; mode < 3; mode++) {
                var old = new Fixture(jelly, detailed, new Vec3d(.5, 59.5, .5), .2, true);
                var next = new Fixture(jelly, detailed, new Vec3d(.5, 59.5, .5), .2, true);
                old.unavailable(cell, mode); next.unavailable(cell, mode);
                same(old.legacy(true), next.actual(true));
                assertEquals(old.cache.accesses, next.cache.accesses, "Fresh/fallback/swept containsKey/get order changed");
                old.sameState(next);
            }
        }
    }

    @Test void aBlockedPreviousVolumeDisablesInterpolationAndSuccessfulSweepSharesFinalFaces() throws Exception {
        var old = new Fixture(true, true, new Vec3d(.5, 59.5, .5), .2, true);
        var next = new Fixture(true, true, new Vec3d(.5, 59.5, .5), .2, true);
        same(old.legacy(true), next.actual(true));
        var history = next.history();
        for (int face = 0; face < next.output().size(); face++) assertSame(next.output().get(face), history.get(face));
        var blockedOld = new Fixture(true, true, new Vec3d(.5, 59.5, .5), .2, true);
        var blockedNext = new Fixture(true, true, new Vec3d(.5, 59.5, .5), .2, true);
        BlockPos previousOnly = new BlockPos(2, 59, 0);
        blockedOld.unavailable(previousOnly, 1); blockedNext.unavailable(previousOnly, 1);
        var expected = blockedOld.legacy(true); var actual = blockedNext.actual(true);
        assertFalse(actual.isEmpty()); assertTrue(actual.stream().allMatch(q -> q.previous() == null));
        same(expected, actual); assertEquals(blockedOld.cache.accesses, blockedNext.cache.accesses);
    }

    @Test void anInvalidCandidateCanStillPublishTheValidatedFallbackAtItsOldPosition() throws Exception {
        Vec3d selectedPosition = null; double selectedYaw = 0; BlockPos selectedCell = null;
        // Terrain-independent geometry fixtures find a candidate-only footprint cell;
        // no world, population, render camera or native QA station is selected here.
        search: for (double x : new double[]{.2, .4, .6, .8}) for (double z : new double[]{.2, .4, .6, .8})
            for (double yaw : new double[]{0, Math.PI / 2, Math.PI, -Math.PI / 2}) {
                Vec3d position = new Vec3d(x, 59.5, z);
                var probe = new Fixture(false, true, position, yaw, true);
                Object pose = invoke(probe.swarm, "pose", new Class<?>[]{probe.animal.getClass(), boolean.class}, probe.animal, true);
                Vec3d candidate = (Vec3d) invoke(pose, "position", new Class<?>[0]);
                double currentYaw = (double) invoke(pose, "yaw", new Class<?>[0]);
                int age = (int) invoke(pose, "age", new Class<?>[0]), alpha = (int) invoke(pose, "alpha", new Class<?>[0]);
                double phase = age * .15 + (double) get(probe.animal, "phase");
                var candidateMesh = OceanWildlifeGeometry.mesh(candidate, currentYaw, 1.4, phase, false, probe.color(), alpha, true);
                var fallbackMesh = OceanWildlifeGeometry.mesh(position, yaw, 1.4, phase, false, probe.color(), alpha, true);
                var candidateCells = probe.checked(candidateMesh, position, candidate);
                candidateCells.removeAll(probe.checked(fallbackMesh, position, position));
                if (!candidateCells.isEmpty()) {
                    selectedPosition = position; selectedYaw = yaw; selectedCell = candidateCells.iterator().next(); break search;
                }
            }
        assertNotNull(selectedCell, "Fixture must cover a fresh-failure/fallback-success branch");
        var old = new Fixture(false, true, selectedPosition, selectedYaw, true);
        var next = new Fixture(false, true, selectedPosition, selectedYaw, true);
        old.unavailable(selectedCell, 0); next.unavailable(selectedCell, 0);
        var expected = old.legacy(true); var actual = next.actual(true);
        assertFalse(actual.isEmpty(), "Valid fallback must survive a rejected candidate");
        point(selectedPosition, (Vec3d) get(next.animal, "position"));
        same(expected, actual); assertEquals(old.cache.accesses, next.cache.accesses); old.sameState(next);
    }

    @Test void frozenRepeatedRefreshLodChangeAndSkippedEmissionKeepTheOldBranchBehavior() throws Exception {
        var old = new Fixture(false, true, new Vec3d(.5, 59.5, .5), .2, true);
        var next = new Fixture(false, true, new Vec3d(.5, 59.5, .5), .2, true);
        for (int refresh = 0; refresh < 3; refresh++) {
            old.cache.accesses.clear(); next.cache.accesses.clear();
            same(old.legacy(false), next.actual(false));
            assertEquals(old.cache.accesses, next.cache.accesses); old.sameState(next);
            if (refresh > 0) assertTrue(next.output().stream().allMatch(q -> q.previous() == null));
        }
        for (boolean consecutive : new boolean[]{false, true}) {
            old = new Fixture(false, false, new Vec3d(.5, 59.5, .5), .2, consecutive);
            next = new Fixture(false, false, new Vec3d(.5, 59.5, .5), .2, consecutive);
            old.camera(new Vec3d(.5, 59.5, 8.5)); next.camera(new Vec3d(.5, 59.5, 8.5));
            same(old.legacy(true), next.actual(true));
            assertTrue(next.output().stream().allMatch(q -> q.previous() == null));
        }
        old = new Fixture(false, true, new Vec3d(.5, 59.5, .5), .2, false);
        next = new Fixture(false, true, new Vec3d(.5, 59.5, .5), .2, false);
        same(old.legacy(true), next.actual(true));
        assertFalse(next.output().isEmpty()); assertTrue(next.output().stream().allMatch(q -> q.previous() == null));
        old = new Fixture(false, true, new Vec3d(.5, 59.5, .5), .2, true);
        next = new Fixture(false, true, new Vec3d(.5, 59.5, .5), .2, true);
        old.camera(new Vec3d(.5, 59.5, 100)); next.camera(new Vec3d(.5, 59.5, 100));
        same(old.legacy(true), next.actual(true)); assertTrue(next.output().isEmpty());
        assertTrue(old.cache.accesses.isEmpty()); assertTrue(next.cache.accesses.isEmpty()); old.sameState(next);
        set(old.swarm, "ticks", 201L); set(next.swarm, "ticks", 201L);
        old.camera(new Vec3d(.5, 59.5, 8.5)); next.camera(new Vec3d(.5, 59.5, 8.5));
        same(old.legacy(true), next.actual(true));
        assertFalse(next.output().isEmpty()); assertTrue(next.output().stream().allMatch(q -> q.previous() == null));
        assertEquals(old.cache.accesses, next.cache.accesses); old.sameState(next);
    }

    /** Original mesh + withPrevious composition remains the independent constructor oracle. */
    private static List<AmbientQuad> legacyPrevious(List<AmbientQuad> current, List<AmbientQuad> previous) {
        var result = new ArrayList<AmbientQuad>(current.size());
        for (int i = 0; i < current.size(); i++) result.add(current.get(i).withPrevious(previous.get(i)));
        return List.copyOf(result);
    }

    private static void same(List<AmbientQuad> expected, List<AmbientQuad> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            AmbientQuad a = expected.get(i), b = actual.get(i);
            for (int corner = 0; corner < 4; corner++) point(corner(a, corner), corner(b, corner));
            assertEquals(a.argb(), b.argb()); assertEquals(a.emissive(), b.emissive());
            assertEquals(a.afterTerrain(), b.afterTerrain()); assertEquals(a.material(), b.material());
            assertEquals(a.vertexColors(), b.vertexColors()); assertEquals(a.frame(), b.frame()); assertEquals(a.uvRect(), b.uvRect());
            assertEquals(a.previous() == null, b.previous() == null);
            if (a.previous() != null) {
                point(a.previous().a(), b.previous().a()); point(a.previous().b(), b.previous().b());
                point(a.previous().c(), b.previous().c()); point(a.previous().d(), b.previous().d());
            }
        }
    }
    private static Vec3d corner(AmbientQuad q, int corner) { return switch (corner) {
        case 0 -> q.a(); case 1 -> q.b(); case 2 -> q.c(); default -> q.d(); }; }
    private static void point(Vec3d a, Vec3d b) {
        assertEquals(Double.doubleToRawLongBits(a.x()), Double.doubleToRawLongBits(b.x()));
        assertEquals(Double.doubleToRawLongBits(a.y()), Double.doubleToRawLongBits(b.y()));
        assertEquals(Double.doubleToRawLongBits(a.z()), Double.doubleToRawLongBits(b.z()));
    }
    private record Access(String operation, BlockPos cell) { }
    private static final class Cache extends HashMap<BlockPos, BlockState> {
        final List<Access> accesses = new ArrayList<>();
        @Override public boolean containsKey(Object key) { accesses.add(new Access("containsKey", ((BlockPos) key).immutable())); return super.containsKey(key); }
        @Override public BlockState get(Object key) { accesses.add(new Access("get", ((BlockPos) key).immutable())); return super.get(key); }
    }
    private static final class Fixture {
        final BioluminescentSwarm swarm = new BioluminescentSwarm();
        final Cache cache = new Cache();
        final Object animal;
        final boolean jelly;
        Fixture(boolean jelly, boolean historyDetailed, Vec3d position, double yaw, boolean consecutive) throws Exception {
            this.jelly = jelly;
            var schoolClass = Class.forName("dev.overhead.environment.BioluminescentSwarm$School");
            var schoolConstructor = schoolClass.getDeclaredConstructor(Vec3d.class, double.class, long.class, int.class, boolean.class, long.class);
            schoolConstructor.setAccessible(true);
            Object school = schoolConstructor.newInstance(position, .3, 0L, 10_000, true, 83L);
            var animalClass = Class.forName("dev.overhead.environment.BioluminescentSwarm$Animal");
            var animalConstructor = animalClass.getDeclaredConstructor(schoolClass, int.class, boolean.class, double.class);
            animalConstructor.setAccessible(true); animal = animalConstructor.newInstance(school, 1, jelly, 1.4);
            set(animal, "position", position); set(animal, "yaw", yaw); set(animal, "detailPreferred", historyDetailed);
            set(animal, "emittedAt", consecutive ? 199L : 198L);
            set(animal, "previousMesh", OceanWildlifeGeometry.mesh(position.add(2, 0, 0), yaw, 1.4, 29.85, jelly, color(), 230, historyDetailed));
            @SuppressWarnings("unchecked") var animals = (List<Object>) get(swarm, "animals"); animals.add(animal);
            set(swarm, "settings", SceneSettings.defaults()); set(swarm, "ticks", 200L); set(swarm, "previewMode", true);
            camera(historyDetailed ? position.add(0, 0, 8) : position.add(0, 0, 40));
            int x = (int) Math.floor(position.x()), y = (int) Math.floor(position.y()), z = (int) Math.floor(position.z());
            for (int dx = -4; dx <= 4; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -4; dz <= 4; dz++)
                cache.put(new BlockPos(x + dx, y + dy, z + dz), Blocks.WATER.defaultBlockState());
            set(swarm, "blocks", cache); set(swarm, "reads", 0); set(swarm, "readLimit", 512);
            assertNull(get(swarm, "level"), "All reads use seeded cache; a world must never be queried");
        }
        int color() throws Exception { return (int) get(animal, "color"); }
        void camera(Vec3d camera) throws Exception {
            set(swarm, "observation", new Observation(camera, BiomeKind.COAST, .75, 0, 0, true, true, 63, 128));
        }
        void unavailable(BlockPos cell, int mode) throws Exception {
            if (mode == 2) { cache.remove(cell); set(swarm, "reads", 512); }
            else cache.put(cell, mode == 0 ? null : Blocks.STONE.defaultBlockState());
        }
        @SuppressWarnings("unchecked") List<AmbientQuad> history() throws Exception { return (List<AmbientQuad>) get(animal, "previousMesh"); }
        List<AmbientQuad> output() { return swarm.snapshot(); }
        List<AmbientQuad> actual(boolean advance) throws Exception {
            invoke(swarm, "extractAndMove", new Class<?>[]{boolean.class}, advance); return output();
        }
        /** One-actor transcription of the old branch sequence, using existing pose/mesh/verified helpers. */
        List<AmbientQuad> legacy(boolean advance) throws Exception {
            Object pose = invoke(swarm, "pose", new Class<?>[]{animal.getClass(), boolean.class}, animal, advance);
            Vec3d candidate = (Vec3d) invoke(pose, "position", new Class<?>[0]);
            double yaw = (double) invoke(pose, "yaw", new Class<?>[0]);
            double distance = (double) invoke(pose, "distance", new Class<?>[0]);
            int age = (int) invoke(pose, "age", new Class<?>[0]), alpha = (int) invoke(pose, "alpha", new Class<?>[0]);
            if (alpha <= 0) return List.of();
            boolean detailed = BioluminescentSwarm.detailedAtDistance(distance, (boolean) get(animal, "detailPreferred"));
            set(animal, "detailPreferred", detailed);
            double phase = age * .15 + (double) get(animal, "phase");
            var mesh = OceanWildlifeGeometry.mesh(candidate, yaw, 1.4, phase, jelly, color(), alpha, detailed);
            Vec3d position = (Vec3d) get(animal, "position");
            if (!verified(mesh, null, position, candidate)) {
                mesh = OceanWildlifeGeometry.mesh(position, (double) get(animal, "yaw"), 1.4, phase, jelly, color(), alpha, detailed);
                if (!verified(mesh, null, position, position)) return List.of();
            } else { set(animal, "position", candidate); set(animal, "yaw", yaw); }
            var current = mesh;
            long tick = (long) get(swarm, "ticks");
            if ((long) get(animal, "emittedAt") == tick - 1 && history().size() == mesh.size()
                    && verified(mesh, history(), (Vec3d) get(animal, "position"), (Vec3d) get(animal, "position")))
                mesh = legacyPrevious(mesh, history());
            set(animal, "previousMesh", current); set(animal, "emittedAt", tick);
            return mesh;
        }
        boolean verified(List<AmbientQuad> mesh, List<AmbientQuad> previous, Vec3d from, Vec3d to) throws Exception {
            return (boolean) invoke(swarm, "verified", new Class<?>[]{List.class, List.class, Vec3d.class, Vec3d.class}, mesh, previous, from, to);
        }
        Set<BlockPos> checked(List<AmbientQuad> mesh, Vec3d from, Vec3d to) throws Exception {
            cache.accesses.clear(); assertTrue(verified(mesh, null, from, to));
            var result = new LinkedHashSet<BlockPos>(); cache.accesses.forEach(access -> result.add(access.cell())); return result;
        }
        void sameState(Fixture next) throws Exception {
            point((Vec3d) get(animal, "position"), (Vec3d) get(next.animal, "position"));
            assertEquals(get(animal, "yaw"), get(next.animal, "yaw"));
            assertEquals(get(animal, "emittedAt"), get(next.animal, "emittedAt"));
            assertEquals(get(animal, "detailPreferred"), get(next.animal, "detailPreferred"));
            assertEquals(get(swarm, "reads"), get(next.swarm, "reads"));
            assertEquals(new HashMap<>(cache), new HashMap<>(next.cache)); assertEquals(history().size(), next.history().size());
            for (int i = 0; i < history().size(); i++) for (int corner = 0; corner < 4; corner++)
                point(corner(history().get(i), corner), corner(next.history().get(i), corner));
        }
    }
    private static Field field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field;
    }
    private static Object get(Object owner, String name) throws Exception { return field(owner, name).get(owner); }
    private static void set(Object owner, String name, Object value) throws Exception { field(owner, name).set(owner, value); }
    private static Object invoke(Object owner, String name, Class<?>[] types, Object... values) throws Exception {
        Method method = owner.getClass().getDeclaredMethod(name, types); method.setAccessible(true); return method.invoke(owner, values);
    }
}
