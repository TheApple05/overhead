package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.render.PlanktonColumn;
import dev.overhead.render.ShaderMaterialRoles;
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

class CompactPlanktonProducerTest {
    @BeforeAll static void bootstrapVanillaStatesWithoutAWorld() {
        SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();
    }
    @Test void scalarProducerMatchesEveryHistoricalCornerAndColorIncludingCameraFallbacks() {
        var scratch = new PlanktonColumn.Scratch();
        for (double origin : new double[]{-30_000_000, 0, 30_000_000}) {
            Vec3d center = new Vec3d(origin + .5, 59.5, -origin + .5);
            for (Vec3d camera : List.of(center, center.add(0, 10, 0), center.add(0, -10, 0),
                    center.add(10, 4, -7), center.add(-6, -3, 2), center.add(1e-12, 0, 0))) {
                for (double time : new double[]{0, .5, 37, 617, 36_000})
                    for (double fade : new double[]{0, .01, .5, 1})
                        for (long hash : new long[]{0, 83, Long.MIN_VALUE}) {
                            var reference = BioluminescentSwarm.planktonColumnMesh(center, camera, hash, .7, time, 0x39ffe5, fade);
                            BioluminescentSwarm.planktonColumnInto(scratch, center, camera, hash, .7, time, 0x39ffe5, fade);
                            assertEquals(PlanktonColumn.FACES, reference.size());
                            for (int face = 0; face < PlanktonColumn.FACES; face++) {
                                AmbientQuad old = reference.get(face);
                                assertEquals(PlanktonColumn.material(face), old.material());
                                assertTrue(old.emissive()); assertFalse(old.afterTerrain());
                                assertNull(old.previous()); assertNull(old.vertexColors()); assertNull(old.uvRect());
                                assertEquals(0, old.frame());
                                List<Vec3d> corners = List.of(old.a(), old.b(), old.c(), old.d());
                                for (int corner = 0; corner < 4; corner++) {
                                    Vec3d point = corners.get(corner);
                                    assertBits(point.x(), scratch.coordinate(face, corner, 0));
                                    assertBits(point.y(), scratch.coordinate(face, corner, 1));
                                    assertBits(point.z(), scratch.coordinate(face, corner, 2));
                                }
                            }
                            PlanktonColumn frozen = scratch.freeze(13);
                            for (int face = 0; face < PlanktonColumn.FACES; face++) {
                                assertEquals(reference.get(face).argb(), frozen.color(face));
                                assertEquals(reference.get(face).argb(), reference.get(face).colorB());
                                assertEquals(reference.get(face).argb(), reference.get(face).colorC());
                                assertEquals(reference.get(face).argb(), reference.get(face).colorD());
                            }
                        }
            }
        }
    }

    @Test void laterScratchWritesCannotChangePreviouslyPublishedCoordinatesOrColors() {
        Vec3d center = new Vec3d(29_000_000.5, 59.5, -29_000_000.5);
        var scratch = new PlanktonColumn.Scratch();
        BioluminescentSwarm.planktonColumnInto(scratch, center, center.add(3, 7, -4), 83, .7, 117, 0x39ffe5, .85);
        PlanktonColumn first = scratch.freeze(0);
        long[] retained = bits(first);
        int[] colors = colors(first);
        BioluminescentSwarm.planktonColumnInto(scratch, center.add(8, -3, 12), center.add(-3, 4, -8),
                Long.MIN_VALUE, 4.7, 36_000, 0xe4a3ff, .25);
        PlanktonColumn second = scratch.freeze(5);
        assertArrayEquals(retained, bits(first)); assertArrayEquals(colors, colors(first));
        assertFalse(java.util.Arrays.equals(retained, bits(second)));
        assertNotEquals(first.color(0), second.color(0));
        assertEquals(0, first.firstQuad()); assertEquals(5, second.firstQuad());
    }

    @Test void signedZeroAxisAndNearDegenerateViewsKeepTheHistoricalRawDoubleBits() {
        var scratch = new PlanktonColumn.Scratch();
        for (double x : new double[]{-0.0, 0.0}) for (double y : new double[]{-0.0, 0.0})
            for (double z : new double[]{-0.0, 0.0}) {
                Vec3d center = new Vec3d(x, y, z);
                for (Vec3d camera : List.of(center, Vec3d.ZERO, new Vec3d(-0.0, -0.0, -0.0),
                        new Vec3d(0, 10, -0.0), new Vec3d(-0.0, -10, 0), new Vec3d(10, -0.0, 0),
                        new Vec3d(-10, 0, -0.0), new Vec3d(Double.MIN_VALUE, 0, -Double.MIN_VALUE),
                        new Vec3d(-Double.MIN_NORMAL, 0, Double.MIN_NORMAL))) {
                    var reference = BioluminescentSwarm.planktonColumnMesh(center, camera, 83, .7, 0, 0x39ffe5, 1);
                    BioluminescentSwarm.planktonColumnInto(scratch, center, camera, 83, .7, 0, 0x39ffe5, 1);
                    var column = scratch.freeze(0);
                    for (int face = 0; face < 5; face++) {
                        var old = reference.get(face);
                        assertEquals(old.argb(), column.color(face));
                        var corners = List.of(old.a(), old.b(), old.c(), old.d());
                        for (int corner = 0; corner < 4; corner++) {
                            Vec3d point = corners.get(corner);
                            assertBits(point.x(), column.coordinate(face, corner, 0));
                            assertBits(point.y(), column.coordinate(face, corner, 1));
                            assertBits(point.z(), column.coordinate(face, corner, 2));
                        }
                    }
                }
            }
    }

    @Test void compactTopologyKeepsTheSharedHaloCoreLayoutAndEnforcesItsStorageBounds() {
        var layout = BioluminescentSwarm.PLANKTON_ROLES;
        assertEquals(5, layout.quadCount());
        assertSame(layout, layout.forQuadCount(5));
        assertEquals(ShaderMaterialRoles.Role.SOFT_HALO, layout.roleAt(0));
        assertEquals(AmbientQuad.Material.AAA_HALO, PlanktonColumn.material(0));
        for (int face = 1; face < PlanktonColumn.FACES; face++) {
            assertEquals(ShaderMaterialRoles.Role.ORGANISM_CORE, layout.roleAt(face));
            assertEquals(AmbientQuad.Material.PLANKTON, PlanktonColumn.material(face));
        }
        var scratch = new PlanktonColumn.Scratch();
        assertEquals(8190, scratch.freeze(8190).firstQuad(), "The renderer, not scalar storage, clips the source prefix");
        assertEquals(Integer.MAX_VALUE - 5, scratch.freeze(Integer.MAX_VALUE - 5).firstQuad());
        assertThrows(IllegalArgumentException.class, () -> scratch.freeze(-1));
        assertThrows(IllegalArgumentException.class, () -> scratch.freeze(Integer.MAX_VALUE - 4));
        assertThrows(IndexOutOfBoundsException.class, () -> scratch.vertex(5, 0, 0, 0, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> scratch.vertex(0, 4, 0, 0, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> scratch.coordinate(0, 0, 3));
        assertThrows(IndexOutOfBoundsException.class, () -> scratch.color(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> PlanktonColumn.material(5));
    }

    @Test void scalarAndLegacyValidationKeepTheExactCachedWaterTranscriptAndEarlyExits() throws Exception {
        for (double origin : new double[]{-29_000_000, 0, 29_000_000}) {
            Vec3d center = new Vec3d(origin + .98, 59.98, -origin - .02);
            for (Vec3d camera : List.of(center.add(4, 3, -7), center.add(0, 10, 0), center)) {
                var raw = BioluminescentSwarm.planktonColumnMesh(center, camera, 83, .7, 117, 0x39ffe5, .85);
                var scratch = new PlanktonColumn.Scratch();
                BioluminescentSwarm.planktonColumnInto(scratch, center, camera, 83, .7, 117, 0x39ffe5, .85);
                var baseline = new ValidationFixture(center, null, false);
                var compact = new ValidationFixture(center, null, false);
                assertTrue(baseline.legacy(raw, center)); assertTrue(compact.compact(scratch, center));
                assertEquals(baseline.cache.accesses, compact.cache.accesses);
                Set<BlockPos> checked = new LinkedHashSet<>();
                for (Access access : baseline.cache.accesses) checked.add(access.cell());
                assertFalse(checked.isEmpty());
                for (BlockPos unavailable : checked) {
                    for (boolean budgetMiss : new boolean[]{false, true}) {
                        var old = new ValidationFixture(center, unavailable, budgetMiss);
                        var next = new ValidationFixture(center, unavailable, budgetMiss);
                        assertFalse(old.legacy(raw, center)); assertFalse(next.compact(scratch, center));
                        assertEquals(old.cache.accesses, next.cache.accesses,
                                "Cached-null or exhausted-budget early exit changed the containsKey/get cell order");
                        assertEquals(old.reads(), next.reads());
                        assertEquals(budgetMiss ? 512 : 0, next.reads());
                        assertEquals(old.cache.size(), next.cache.size());
                    }
                }
            }
        }
    }

    private record Access(String operation, BlockPos cell) { }
    private static final class TracingCache extends HashMap<BlockPos, BlockState> {
        final List<Access> accesses = new ArrayList<>();
        @Override public boolean containsKey(Object key) {
            accesses.add(new Access("containsKey", ((BlockPos) key).immutable())); return super.containsKey(key);
        }
        @Override public BlockState get(Object key) {
            accesses.add(new Access("get", ((BlockPos) key).immutable())); return super.get(key);
        }
    }
    private static final class ValidationFixture {
        final BioluminescentSwarm swarm = new BioluminescentSwarm();
        final TracingCache cache = new TracingCache();
        ValidationFixture(Vec3d center, BlockPos unavailable, boolean budgetMiss) throws Exception {
            int x = (int) Math.floor(center.x()), y = (int) Math.floor(center.y()), z = (int) Math.floor(center.z());
            for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -2; dz <= 2; dz++)
                cache.put(new BlockPos(x + dx, y + dy, z + dz), Blocks.WATER.defaultBlockState());
            if (unavailable != null) {
                if (budgetMiss) cache.remove(unavailable); else cache.put(unavailable, null);
            }
            field("blocks").set(swarm, cache);
            assertSame(cache, field("blocks").get(swarm));
            field("reads").setInt(swarm, budgetMiss ? 512 : 0); field("readLimit").setInt(swarm, 512);
            assertNull(field("level").get(swarm), "These checks deliberately have no world to access");
        }
        boolean legacy(List<AmbientQuad> mesh, Vec3d center) throws Exception {
            return (boolean) method("verified", List.class, Vec3d.class, Vec3d.class).invoke(swarm, mesh, center, center);
        }
        boolean compact(PlanktonColumn.Scratch mesh, Vec3d center) throws Exception {
            return (boolean) method("verified", PlanktonColumn.Scratch.class, Vec3d.class, Vec3d.class).invoke(swarm, mesh, center, center);
        }
        int reads() throws Exception { return field("reads").getInt(swarm); }
    }
    private static Field field(String name) throws Exception {
        Field field = BioluminescentSwarm.class.getDeclaredField(name); field.setAccessible(true); return field;
    }
    private static Method method(String name, Class<?>... parameters) throws Exception {
        Method method = BioluminescentSwarm.class.getDeclaredMethod(name, parameters); method.setAccessible(true); return method;
    }

    private static long[] bits(PlanktonColumn column) {
        long[] bits = new long[PlanktonColumn.FACES * 4 * 3];
        int index = 0;
        for (int face = 0; face < PlanktonColumn.FACES; face++) for (int corner = 0; corner < 4; corner++)
            for (int axis = 0; axis < 3; axis++) bits[index++] = Double.doubleToRawLongBits(column.coordinate(face, corner, axis));
        return bits;
    }
    private static int[] colors(PlanktonColumn column) {
        int[] colors = new int[PlanktonColumn.FACES];
        for (int face = 0; face < colors.length; face++) colors[face] = column.color(face);
        return colors;
    }
    private static void assertBits(double expected, double actual) {
        assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
    }
}
