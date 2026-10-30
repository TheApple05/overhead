package dev.overhead.environment;

import dev.overhead.config.ExpandedSettings;
import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OwnedWaterMoteTest {
    private record Cell(int x, int y, int z) { }

    @Test void everyBillboardOrientationAndInterpolatedPoseFitsFreshSweptWaterCells() {
        for (Vec3d start : List.of(new Vec3d(.98, 60.97, -.02), new Vec3d(29_000_000.98, 60.97, -29_000_000.02))) {
            Vec3d end = start.add(.012, -.004, .009);
            Set<Cell> checked = new HashSet<>();
            assertTrue(OwnedWaterMote.waterBounds(start, end, (x, y, z) -> checked.add(new Cell(x, y, z))));
            for (Vec3d camera : List.of(start, start.add(0, 9, 0), start.add(0, -9, 0), start.add(7, 3, -4))) {
                AmbientQuad current = ParticleSpriteGeometry.billboard(end, camera, OwnedWaterMote.RADIUS,
                        OwnedWaterMote.RADIUS, -1, AmbientQuad.Material.AAA_HALO, 0);
                AmbientQuad previous = ParticleSpriteGeometry.billboard(start, camera.add(-3, 2, 8), OwnedWaterMote.RADIUS,
                        OwnedWaterMote.RADIUS, -1, AmbientQuad.Material.AAA_HALO, 0);
                AmbientQuad moving = current.withPrevious(previous);
                for (int sample = 0; sample <= 10; sample++) {
                    double partial = sample / 10.0;
                    for (Vec3d vertex : List.of(moving.a(partial), moving.b(partial), moving.c(partial), moving.d(partial)))
                        assertTrue(checked.contains(new Cell((int) Math.floor(vertex.x()), (int) Math.floor(vertex.y()),
                                (int) Math.floor(vertex.z()))), "A camera-facing corner escaped the checked swept volume");
                }
            }
        }
    }

    @Test void blockedPeripheralAndInteriorCellsHideTheWholeMote() {
        Vec3d nearEdge = new Vec3d(.98, 60.5, .5);
        assertFalse(OwnedWaterMote.waterBounds(nearEdge, nearEdge, (x, y, z) -> x != 1),
                "Checking only the water cell containing the center would miss the sprite edge");
        assertFalse(OwnedWaterMote.waterBounds(new Vec3d(-.05, 60.5, .5), new Vec3d(1.05, 60.5, .5),
                (x, y, z) -> x != 0), "Swept interiors must be checked even when both endpoint cells contain water");
        OwnedWaterMote mote = new OwnedWaterMote(new Vec3d(.5, 60.5, .5), new Vec3d(.012, 0, 0));
        assertTrue(mote.validateInitial(10, (x, y, z) -> true));
        assertFalse(mote.advance(new Vec3d(.5, 60.5, .5), 11, (x, y, z) -> false));
        assertEquals(Long.MIN_VALUE, mote.validatedTick, "Unknown terrain cannot reuse an earlier validation stamp");
        assertEquals(new Vec3d(.5, 60.5, .5), mote.position);
    }

    @Test void ownerLifetimeIsExactlyOneHundredTicksAndIdleStateDoesNotAdvance() {
        Vec3d start = new Vec3d(.5, 60.5, .5);
        OwnedWaterMote mote = new OwnedWaterMote(start, new Vec3d(.012, 0, 0));
        assertTrue(mote.validateInitial(1, (x, y, z) -> true));
        assertEquals(0, mote.age);
        assertSame(start, mote.position);
        for (int tick = 1; tick < OwnedWaterMote.LIFETIME; tick++) {
            assertTrue(mote.advance(start, tick + 1, (x, y, z) -> true));
            assertEquals(tick, mote.age);
            assertEquals(mote.position.x() - .012, mote.previous.x(), 1e-12);
        }
        assertFalse(mote.advance(start, 101, (x, y, z) -> true));
        assertEquals(OwnedWaterMote.LIFETIME, mote.age);
        assertEquals(Long.MIN_VALUE, mote.validatedTick);
    }

    @Test void invalidOrUnboundedInputsCannotCreateUnboundedTerrainReads() {
        AtomicInteger reads = new AtomicInteger();
        OwnedWaterMote.WaterCells water = (x, y, z) -> { reads.incrementAndGet(); return true; };
        assertFalse(OwnedWaterMote.waterBounds(Vec3d.ZERO, new Vec3d(1_000_000, 0, 0), water));
        assertFalse(OwnedWaterMote.waterBounds(Vec3d.ZERO, new Vec3d(Double.NaN, 0, 0), water));
        assertFalse(OwnedWaterMote.waterBounds(null, Vec3d.ZERO, water));
        assertEquals(0, reads.get());
        assertTrue(OwnedWaterMote.waterBounds(new Vec3d(.01, .01, .01), new Vec3d(.02, .02, .02), water));
        assertTrue(reads.get() <= 27);
    }

    @Test void nativeAndMeshOwnersShareTheSameActiveCapAndCleanup() throws Exception {
        EnvironmentEffects effects = new EnvironmentEffects();
        List<OwnedWaterMote> motes = motes(effects);
        // The native slot is a count-only sentinel: it is removed before any native lifecycle operation.
        List<Object> nativeOwners = nativeOwners(effects);
        nativeOwners.add(null);
        motes.add(new OwnedWaterMote(Vec3d.ZERO, Vec3d.ZERO));
        motes.add(new OwnedWaterMote(Vec3d.ZERO, Vec3d.ZERO));
        motes.add(new OwnedWaterMote(Vec3d.ZERO, Vec3d.ZERO));
        field("particleLimit").setInt(effects, 2);
        assertEquals(4, effects.activeParticles());
        invoke(effects, "enforceSettings");
        assertEquals(2, effects.activeParticles());
        assertEquals(1, nativeOwners.size(), "The new incidental path must yield before evicting existing native owners");
        assertEquals(1, motes.size());
        nativeOwners.clear();
        invoke(effects, "clearOwnedParticles");
        assertEquals(0, effects.activeParticles(), "Explicit ownership clear must include replacement mesh motes");
        motes.add(new OwnedWaterMote(Vec3d.ZERO, Vec3d.ZERO));
        effects.clear();
        assertTrue(motes.isEmpty());
    }

    @Test void biomeMoteToggleClearsOnlyItsOwnedWaterMotes() throws Exception {
        EnvironmentEffects effects = new EnvironmentEffects();
        List<OwnedWaterMote> motes = motes(effects);
        motes.add(new OwnedWaterMote(Vec3d.ZERO, Vec3d.ZERO));
        field("particleLimit").setInt(effects, 80);
        ExpandedSettings settings = ExpandedSettings.defaults().with(ExpandedSettings.Effect.BIOME_MOTES, false);
        field("settings").set(effects, settings);
        invoke(effects, "enforceSettings");
        assertTrue(motes.isEmpty());
        assertTrue(settings.bookGlyphs());
        assertTrue(settings.bioluminescence());
    }

    @SuppressWarnings("unchecked")
    private static List<OwnedWaterMote> motes(EnvironmentEffects effects) throws Exception {
        return (List<OwnedWaterMote>) field("waterMotes").get(effects);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> nativeOwners(EnvironmentEffects effects) throws Exception {
        return (List<Object>) field("particles").get(effects);
    }

    private static Field field(String name) throws Exception {
        Field field = EnvironmentEffects.class.getDeclaredField(name); field.setAccessible(true); return field;
    }

    private static void invoke(EnvironmentEffects effects, String name) throws Exception {
        var method = EnvironmentEffects.class.getDeclaredMethod(name); method.setAccessible(true); method.invoke(effects);
    }
}
