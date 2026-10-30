package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class OceanSurfaceUvTest {
    @Test void bloomCellsShareExactGeometricEdgesAtOrdinaryAndFarWorldCoordinates() {
        for(double origin:new double[]{-29_000_000,0,29_000_000})
            for(int x=-2;x<2;x++)for(int z=-2;z<2;z++) {
                Vec3d center=new Vec3d(origin+x+.5,63.968,-origin+z+.5);
                var q=BioluminescentSwarm.surfaceBloomTile(center,x,z,1.3,0,.85);
                var east=BioluminescentSwarm.surfaceBloomTile(center.add(1,0,0),x+1,z,1.3,0,.85);
                var south=BioluminescentSwarm.surfaceBloomTile(center.add(0,0,1),x,z+1,1.3,0,.85);
                assertEquals(q.b(),east.a()); assertEquals(q.c(),east.d());
                assertEquals(q.d(),south.a()); assertEquals(q.c(),south.b());
                if(x!=-2)assertEquals(Math.floor(center.x()),q.a().x());
                else assertTrue(q.a().x()>Math.floor(center.x()));
                if(x!=2)assertEquals(Math.floor(center.x())+1,q.b().x());
                else assertTrue(q.b().x()<Math.floor(center.x())+1);
                if(z!=-2)assertEquals(Math.floor(center.z()),q.a().z());
                else assertTrue(q.a().z()>Math.floor(center.z()));
                if(z!=2)assertEquals(Math.floor(center.z())+1,q.d().z());
                else assertTrue(q.d().z()<Math.floor(center.z())+1);
            }
    }

    @Test void joinedBloomBoundsNeverReadBeyondTheOriginalTwentyFiveWaterCells() {
        for(double origin:new double[]{-29_000_000,0,29_000_000}) {
            var cells=new HashSet<Long>();
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++) {
                var q=BioluminescentSwarm.surfaceBloomTile(new Vec3d(origin+x+.5,63.968,-origin+z+.5),x,z,1.3,0,.85);
                for(var p:List.of(q.a(),q.b(),q.c(),q.d())) {
                    int bx=(int)(Math.floor(p.x())-origin),bz=(int)(Math.floor(p.z())+origin);
                    assertTrue(bx>=-2 && bx<=2); assertTrue(bz>=-2 && bz<=2);
                    cells.add(((long)bx<<32)^(bz&0xffffffffL));
                }
            }
            assertEquals(25,cells.size());
        }
    }

    @Test void oneBloomTextureSpansThePatchAndEverySharedEdgeHasTheSameUv() {
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            var tile = tile(x, z, 0);
            var uv = tile.uvRect();
            assertNotNull(uv);
            assertEquals((x + 2) / 5f, uv.u0()); assertEquals((x + 3) / 5f, uv.u1());
            assertEquals((z + 2) / 5f, uv.v0()); assertEquals((z + 3) / 5f, uv.v1());
            assertSame(uv, tile(x, z, 100).uvRect(), "UV metadata is immutable and reused across ticks");
            if (x < 2) {
                var east = tile(x + 1, z, 0).uvRect();
                assertEquals(uv.u1(), east.u0());
                assertEquals(uv.v0(), east.v0()); assertEquals(uv.v1(), east.v1());
            }
            if (z < 2) {
                var south = tile(x, z + 1, 0).uvRect();
                assertEquals(uv.v1(), south.v0());
                assertEquals(uv.u0(), south.u0()); assertEquals(uv.u1(), south.u1());
            }
        }
    }

    @Test void surfaceCurrentTextureIsContinuousAcrossSegmentsAndFeatherBands() {
        Vec3d across = new Vec3d(0, 0, 1);
        List<AmbientQuad> previous = null;
        for (int segment = 0; segment < 4; segment++) {
            var a = new BioluminescentSwarm.CurrentKnot(new Vec3d(segment * 3, 63.9, 0), .35, 0xaaffffff);
            var b = new BioluminescentSwarm.CurrentKnot(new Vec3d((segment + 1) * 3, 63.9, 0), .35, 0xaaffffff);
            var bands = BioluminescentSwarm.featheredCurrent(a, b, across, 1, true, segment);
            assertEquals(3, bands.size());
            for (int band = 0; band < 3; band++) {
                var uv = bands.get(band).uvRect();
                assertEquals(segment / 4f, uv.u0()); assertEquals((segment + 1) / 4f, uv.u1());
                if (previous != null) {
                    var before = previous.get(band).uvRect();
                    assertEquals(before.u1(), uv.u0());
                    assertEquals(before.v0(), uv.v0()); assertEquals(before.v1(), uv.v1());
                }
                if (band < 2) assertEquals(uv.v1(), bands.get(band + 1).uvRect().v0());
            }
            assertEquals(0, bands.getFirst().uvRect().v0());
            assertEquals(1, bands.getLast().uvRect().v1());
            for (var legacy : BioluminescentSwarm.featheredCurrent(a, b, across, .8, false))
                assertNull(legacy.uvRect(), "The existing submerged material path is unchanged");
            previous = bands;
        }
    }

    @Test void everyOuterPatchEdgeIsTransparentRatherThanClippingAnIrregularField() {
        for (double phase : new double[]{0, .7, 2, 4.8}) for (int tick : new int[]{0, 37, 617}) {
            for (int corner = 0; corner <= 5; corner++) {
                double coordinate = corner - 2.5;
                for (double sign : new double[]{-1, 1}) {
                    assertEquals(0, BioluminescentSwarm.surfaceBloomDensity(sign * 2.5, coordinate, phase, tick));
                    assertEquals(0, BioluminescentSwarm.surfaceBloomDensity(coordinate, sign * 2.5, phase, tick));
                    assertEquals(0, BioluminescentSwarm.surfaceBloomColor(sign * 2.5, coordinate, phase, tick, 1) >>> 24);
                    assertEquals(0, BioluminescentSwarm.surfaceBloomColor(coordinate, sign * 2.5, phase, tick, 1) >>> 24);
                }
            }
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                var q = BioluminescentSwarm.surfaceBloomTile(new Vec3d(x + .5, 63.968, z + .5), x, z, phase, tick, 1);
                if (x == -2) { assertEquals(0, q.argb() >>> 24); assertEquals(0, q.colorD() >>> 24); }
                if (x == 2) { assertEquals(0, q.colorB() >>> 24); assertEquals(0, q.colorC() >>> 24); }
                if (z == -2) { assertEquals(0, q.argb() >>> 24); assertEquals(0, q.colorB() >>> 24); }
                if (z == 2) { assertEquals(0, q.colorC() >>> 24); assertEquals(0, q.colorD() >>> 24); }
            }
        }
    }

    @Test void finiteSupportLeavesExistingLatticeCenterDensityUnchangedAndApproachesTheBoundarySmoothly() {
        for (double phase : new double[]{0, .7, 2, 4.8}) for (int tick : new int[]{0, 37, 617}) {
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++)
                assertEquals(Double.doubleToRawLongBits(legacyDensity(x, z, phase, tick)),
                        Double.doubleToRawLongBits(BioluminescentSwarm.surfaceBloomDensity(x, z, phase, tick)));
            for (double angle = 0; angle < Math.PI * 2; angle += .19) {
                double x = Math.cos(angle), z = Math.sin(angle), epsilon = 1e-4;
                double inside = BioluminescentSwarm.surfaceBloomDensity(x * (2.5 - epsilon), z * (2.5 - epsilon), phase, tick);
                double outside = BioluminescentSwarm.surfaceBloomDensity(x * (2.5 + epsilon), z * (2.5 + epsilon), phase, tick);
                assertTrue(inside >= 0 && inside < 1e-6, "The support edge must fade without an opacity step");
                assertEquals(0, outside);
            }
        }
    }

    private static AmbientQuad tile(int x, int z, int time) {
        return BioluminescentSwarm.surfaceBloomTile(new Vec3d(x + .5, 63.968, z + .5), x, z, 1.3, time, .85);
    }

    /** Frozen pre-support field, used only to protect the already established lattice-center appearance. */
    private static double legacyDensity(double x, double z, double phase, double time) {
        double radius = Math.hypot(x, z), angle = Math.atan2(z, x);
        double boundary = 2.65 + .35 * Math.sin(angle * 3 + phase) + .20 * Math.sin(angle * 5 - phase);
        double edge = Math.clamp((boundary - radius) / 1.20, 0, 1);
        double noise = .5 + .25 * Math.sin(x * .9 + phase + time * .006) + .25 * Math.cos(z * 1.2 - phase * .7 - time * .005);
        double porous = noise * noise * (3 - 2 * noise);
        return edge * edge * (.25 + .75 * porous);
    }
}
