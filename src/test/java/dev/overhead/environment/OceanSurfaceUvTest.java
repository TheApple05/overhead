package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;

import java.util.List;
import java.util.HashSet;
import java.util.ArrayList;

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
            assertEquals(AmbientQuad.Material.AAA_HALO, tile.material());
            assertTrue(tile.emissive()); assertTrue(tile.afterTerrain());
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
            var a = new BioluminescentSwarm.CurrentKnot(new Vec3d(segment * 3, 63.9, 0), .35, ((128 + segment * 20) << 24) | 0x65ffe3);
            var b = new BioluminescentSwarm.CurrentKnot(new Vec3d((segment + 1) * 3, 63.9, 0), .35, ((148 + segment * 20) << 24) | 0x65ffe3);
            var bands = BioluminescentSwarm.featheredCurrent(a, b, across, 1, true, segment);
            assertEquals(3, bands.size());
            for (int band = 0; band < 3; band++) {
                var uv = bands.get(band).uvRect();
                assertEquals(AmbientQuad.Material.AAA_HALO, bands.get(band).material());
                assertEquals(segment / 4f, uv.u0()); assertEquals((segment + 1) / 4f, uv.u1());
                if (previous != null) {
                    var before = previous.get(band).uvRect();
                    assertEquals(before.u1(), uv.u0());
                    assertEquals(before.v0(), uv.v0()); assertEquals(before.v1(), uv.v1());
                    assertEquals(previous.get(band).b(), bands.get(band).a());
                    assertEquals(previous.get(band).c(), bands.get(band).d());
                    assertEquals(previous.get(band).colorB(), bands.get(band).argb());
                    assertEquals(previous.get(band).colorC(), bands.get(band).colorD());
                }
                if (band < 2) {
                    assertEquals(uv.v1(), bands.get(band + 1).uvRect().v0());
                    assertEquals(bands.get(band).d(), bands.get(band + 1).a());
                    assertEquals(bands.get(band).c(), bands.get(band + 1).b());
                    assertEquals(bands.get(band).colorD(), bands.get(band + 1).argb());
                    assertEquals(bands.get(band).colorC(), bands.get(band + 1).colorB());
                }
            }
            assertEquals(0, bands.getFirst().uvRect().v0());
            assertEquals(1, bands.getLast().uvRect().v1());
            for (var legacy : BioluminescentSwarm.featheredCurrent(a, b, across, .8, false)) {
                assertNull(legacy.uvRect(), "The existing submerged material path is unchanged");
                assertEquals(AmbientQuad.Material.BLOOM, legacy.material());
                assertFalse(legacy.afterTerrain());
            }
            previous = bands;
        }
    }

    @Test void surfaceMaterialSelectionPreservesEveryCurrentVertexColorAndBudget() {
        var a = new BioluminescentSwarm.CurrentKnot(new Vec3d(29_000_000.5, 63.9, -29_000_000.5), .31, 0x9065ffe3);
        var b = new BioluminescentSwarm.CurrentKnot(a.position().add(3, 0, .4), .43, 0xc065ffe3);
        Vec3d across = new Vec3d(.2, 0, 1);
        for (int segment = 0; segment < 4; segment++) {
            var surface = BioluminescentSwarm.featheredCurrent(a, b, across, 1, true, segment);
            var submerged = BioluminescentSwarm.featheredCurrent(a, b, across, 1, false, segment);
            assertEquals(3, surface.size()); assertEquals(3, submerged.size());
            for (int band = 0; band < 3; band++) {
                AmbientQuad s = surface.get(band), u = submerged.get(band);
                assertEquals(List.of(u.a(),u.b(),u.c(),u.d()), List.of(s.a(),s.b(),s.c(),s.d()));
                assertEquals(List.of(u.argb(),u.colorB(),u.colorC(),u.colorD()), List.of(s.argb(),s.colorB(),s.colorC(),s.colorD()));
                assertEquals(u.emissive(),s.emissive()); assertEquals(u.frame(),s.frame());
                assertEquals(AmbientQuad.Material.AAA_HALO,s.material()); assertTrue(s.afterTerrain()); assertNotNull(s.uvRect());
                assertEquals(AmbientQuad.Material.BLOOM,u.material()); assertFalse(u.afterTerrain()); assertNull(u.uvRect());
            }
        }
    }

    @Test void selectedSurfaceSpriteHasTransparentAtlasEdgesAndABrightVaryingCore() throws Exception {
        var selected = tile(0,0,0).material();
        assertEquals(AmbientQuad.Material.AAA_HALO,selected);
        try (var stream = getClass().getResourceAsStream("/assets/overhead/textures/misc/materials.png")) {
            assertNotNull(stream);
            var atlas = ImageIO.read(stream); assertNotNull(atlas);
            assertEquals(1024,atlas.getWidth()); assertEquals(1024,atlas.getHeight());
            int left = selected.firstTile() % 16 * 64, top = selected.firstTile() / 16 * 64;
            for (int pixel=0;pixel<64;pixel++) {
                assertEquals(0,atlas.getRGB(left+pixel,top)>>>24);
                assertEquals(0,atlas.getRGB(left+pixel,top+63)>>>24);
                assertEquals(0,atlas.getRGB(left,top+pixel)>>>24);
                assertEquals(0,atlas.getRGB(left+63,top+pixel)>>>24);
            }
            assertTrue((atlas.getRGB(left+32,top+32)>>>24)>220,"Retain a bright core instead of a flat dim constant UV sample");
            var alphaValues = new HashSet<Integer>();
            for(int y=0;y<64;y++)for(int x=0;x<64;x++)alphaValues.add(atlas.getRGB(left+x,top+y)>>>24);
            assertTrue(alphaValues.size()>20,"Surface sprite must retain a graded transparent halo");
        }
    }

    @Test void surfaceCurrentRetainsItsOriginalAlphaWithTheSmoothHalo() {
        for(int alpha:new int[]{0,51,100,149,255}) {
            var source=new BioluminescentSwarm.CurrentKnot(new Vec3d(3.5,63.52,-8.5),.39,(alpha<<24)|0x65ffe3);
            var surface=BioluminescentSwarm.surfaceCurrentKnot(source);
            assertEquals(source.position().add(0,.455,0),surface.position());
            assertEquals(source.width(),surface.width());
            assertEquals(source.argb(),surface.argb(),"The bright halo no longer needs the old 1.5 surface alpha gain");
        }
    }

    @Test void everyAdmittedCurrentRunSamplesTransparentEndsWithoutChangingItsVerifiedFootprint() {
        for(int mask=1;mask<15;mask++) {
            var fixture=currentFixture(mask);
            var original=List.copyOf(fixture.faces());
            finish(fixture);
            assertEquals(original.size(),fixture.faces().size(),"Admission and quad counts must not change after validation");
            var second=currentFixture(mask);
            finish(second);
            for(int segment=0;segment<4;segment++) {
                int first=fixture.starts()[segment];
                if(first<0)continue;
                int start=segment,end=segment+1;
                while(start>0 && (mask&(1<<(start-1)))!=0)start--;
                while(end<4 && (mask&(1<<end))!=0)end++;
                for(int band=0;band<3;band++) {
                    AmbientQuad before=original.get(first+band),after=fixture.faces().get(first+band);
                    assertSame(before.a(),after.a()); assertSame(before.b(),after.b());
                    assertSame(before.c(),after.c()); assertSame(before.d(),after.d());
                    assertEquals(before.argb(),after.argb()); assertSame(before.vertexColors(),after.vertexColors());
                    assertSame(before.previous(),after.previous()); assertEquals(before.frame(),after.frame());
                    assertEquals(before.material(),after.material()); assertEquals(before.emissive(),after.emissive());
                    assertEquals(before.afterTerrain(),after.afterTerrain());
                    assertEquals((segment-start)/(float)(end-start),after.uvRect().u0());
                    assertEquals((segment+1-start)/(float)(end-start),after.uvRect().u1());
                    assertSame(after.uvRect(),second.faces().get(second.starts()[segment]+band).uvRect(),
                            "Partial runs reuse bounded immutable UV metadata across ticks");
                    assertEquals(segment/4f,before.uvRect().u0(),"Previously published faces retain their old metadata");
                    if(segment==start)assertEquals(0,after.uvRect().u0());
                    if(segment==end-1)assertEquals(1,after.uvRect().u1());
                    if(segment+1<end)assertEquals(after.uvRect().u1(),fixture.faces().get(fixture.starts()[segment+1]+band).uvRect().u0());
                }
                AmbientQuad foam=fixture.faces().get(first+3),before=original.get(first+3);
                assertSame(before.a(),foam.a()); assertSame(before.b(),foam.b());
                assertSame(before.c(),foam.c()); assertSame(before.d(),foam.d());
                if(segment==start) { assertEquals(0,foam.argb()>>>24); assertEquals(0,foam.colorD()>>>24); }
                else { assertEquals(before.argb(),foam.argb()); assertEquals(before.colorD(),foam.colorD()); }
                if(segment==end-1) { assertEquals(0,foam.colorB()>>>24); assertEquals(0,foam.colorC()>>>24); }
                else { assertEquals(before.colorB(),foam.colorB()); assertEquals(before.colorC(),foam.colorC()); }
            }
            for(int index=0;index<original.size();index++) {
                AmbientQuad before=original.get(index);
                if(before.material()==AmbientQuad.Material.GLOW)assertSame(before,fixture.faces().get(index),
                        "Interleaved submerged or unrelated geometry must remain untouched");
            }
        }
    }

    @Test void completeAndEmptyCurrentAdmissionsKeepAllPublishedObjects() {
        for(int mask:new int[]{0,15}) {
            var fixture=currentFixture(mask);
            var original=List.copyOf(fixture.faces());
            finish(fixture);
            assertEquals(original.size(),fixture.faces().size());
            for(int index=0;index<original.size();index++)assertSame(original.get(index),fixture.faces().get(index));
        }
    }

    private record CurrentFixture(ArrayList<AmbientQuad> faces,int[] starts) { }

    private static CurrentFixture currentFixture(int mask) {
        var faces=new ArrayList<AmbientQuad>();
        int[] starts={-1,-1,-1,-1};
        Vec3d base=new Vec3d(29_000_000.5,63.52,-29_000_000.5),flow=new Vec3d(.8,0,.6),across=new Vec3d(-.6,0,.8);
        for(int segment=0;segment<4;segment++) {
            // These unrelated faces also exercise non-contiguous output indices after admission.
            faces.add(new AmbientQuad(base,base,base,base,0x76543210,true,false,AmbientQuad.Material.GLOW));
            if((mask&(1<<segment))==0)continue;
            var a=BioluminescentSwarm.surfaceCurrentKnot(BioluminescentSwarm.currentKnot(base,flow,segment,.6,117,.03,0x65ffe3,150));
            var b=BioluminescentSwarm.surfaceCurrentKnot(BioluminescentSwarm.currentKnot(base,flow,segment+1,.6,117,.03,0x65ffe3,150));
            starts[segment]=faces.size();
            faces.addAll(BioluminescentSwarm.featheredCurrent(a,b,across,1,true,segment));
            int ca=((a.argb()>>>24)/5<<24)|0xc0fff0,cb=((b.argb()>>>24)/5<<24)|0xc0fff0;
            Vec3d ac=a.position().add(0,.002,0),bc=b.position().add(0,.002,0);
            faces.add(new AmbientQuad(ac.subtract(across.multiply(a.width()*.24)),bc.subtract(across.multiply(b.width()*.24)),
                    bc.add(across.multiply(b.width()*.24)),ac.add(across.multiply(a.width()*.24)),ca,true,true,
                    AmbientQuad.Material.FOAM,null,new AmbientQuad.VertexColors(cb,cb,ca)));
        }
        return new CurrentFixture(faces,starts);
    }

    private static void finish(CurrentFixture fixture) {
        int[] first=fixture.starts();
        BioluminescentSwarm.finishSurfaceCurrent(fixture.faces(),first[0],first[1],first[2],first[3]);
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
