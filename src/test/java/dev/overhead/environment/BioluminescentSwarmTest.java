package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Observation;
import dev.overhead.scene.BiomeKind;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BioluminescentSwarmTest {
    @Test void fourDistinctPlanktonMotesRemainInsideTheExistingSourceCellFromEveryView() {
        Vec3d center = new Vec3d(29_000_000.5, 59.5, -29_000_000.5);
        for (Vec3d eye : List.of(center.add(10,0,0),center.add(-10,0,0),center.add(0,0,10),
                center.add(0,0,-10),center.add(5,7,-3),center.add(0,10,0),center.add(0,-10,0))) {
            for (int time = 0; time < 36000; time += 307) {
                var column = BioluminescentSwarm.planktonColumnMesh(center,eye,831,.7,time,0x39ffe5,.8);
                assertEquals(5, column.size(), "One halo and four organisms cost one extra face per existing column");
                assertEquals(4, column.stream().filter(q -> q.material() == AmbientQuad.Material.PLANKTON).count());
                assertEquals(4, column.stream().filter(q -> q.material() == AmbientQuad.Material.PLANKTON)
                        .map(q -> q.a().add(q.c()).multiply(.5)).distinct().count(), "Motes must remain separate organisms");
                for (var quad : column) for (Vec3d point : List.of(quad.a(),quad.b(),quad.c(),quad.d())) {
                    assertTrue(point.isFinite());
                    assertEquals((int)Math.floor(center.x()), (int)Math.floor(point.x()));
                    assertEquals((int)Math.floor(center.y()), (int)Math.floor(point.y()));
                    assertEquals((int)Math.floor(center.z()), (int)Math.floor(point.z()));
                }
            }
        }
    }

    @Test void detailSelectionHasADeadBandInsteadOfFlappingAtTwentyTwoBlocks() {
        assertTrue(BioluminescentSwarm.detailedAtDistance(19.9, false));
        assertFalse(BioluminescentSwarm.detailedAtDistance(20, false));
        assertTrue(BioluminescentSwarm.detailedAtDistance(25.9, true));
        assertFalse(BioluminescentSwarm.detailedAtDistance(26, true));
        for (double distance : new double[]{20, 21.8, 22.2, 24, 25.9}) {
            assertTrue(BioluminescentSwarm.detailedAtDistance(distance, true));
            assertFalse(BioluminescentSwarm.detailedAtDistance(distance, false));
        }
        assertFalse(BioluminescentSwarm.detailedAtDistance(Double.NaN, true));
        assertFalse(BioluminescentSwarm.detailedAtDistance(Double.POSITIVE_INFINITY, true));
    }

    @Test void roundedSurfaceGlintsKeepTheirEntireFootprintInsideTheVerifiedSourceCell() {
        Vec3d center = new Vec3d(29_000_000.5, 63.975, -29_000_000.5);
        for (int tick = 0; tick < 2400; tick += 41) for (double angle : new double[]{0, .3, .8, 1.5, 2.7, 4.9}) {
            Vec3d flow = new Vec3d(Math.cos(angle), 0, Math.sin(angle));
            var glints = BioluminescentSwarm.surfaceGlint(center, flow, .7, tick, .8);
            assertEquals(3, glints.size(), "The early visual change preserves the existing per-habitat quad allocation");
            for (var quad : glints) {
                assertEquals(AmbientQuad.Material.GLOW, quad.material(), "Finite highlights require rounded alpha edges, not tiled foam/current sheets");
                assertTrue(quad.afterTerrain());
                assertTrue(quad.emissive());
                assertTrue((quad.argb() >>> 24) <= 235);
                for (Vec3d point : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
                    assertTrue(point.isFinite());
                    assertEquals((int) Math.floor(center.x()), (int) Math.floor(point.x()));
                    assertEquals((int) Math.floor(center.y()), (int) Math.floor(point.y()));
                    assertEquals((int) Math.floor(center.z()), (int) Math.floor(point.z()));
                }
            }
        }
    }

    @Test void exactCapsBoundTheEntireMeshBudget() {
        assertEquals(24, BioluminescentSwarm.animalLimit(SceneSettings.Performance.LOW));
        assertEquals(56, BioluminescentSwarm.animalLimit(SceneSettings.Performance.BALANCED));
        assertEquals(96, BioluminescentSwarm.animalLimit(SceneSettings.Performance.HIGH));
        assertEquals(2048, BioluminescentSwarm.MAX_QUADS);
        assertEquals(768, BioluminescentSwarm.MAX_BLOCK_READS);
        assertEquals(256, BioluminescentSwarm.readBudget(SceneSettings.Performance.LOW));
        assertEquals(512, BioluminescentSwarm.readBudget(SceneSettings.Performance.BALANCED));
        assertEquals(768, BioluminescentSwarm.readBudget(SceneSettings.Performance.HIGH));
        assertTrue(BioluminescentSwarm.MAX_QUADS < EnvironmentEffects.MAX_QUADS, "Ocean leaves allocation for the existing environment systems");
    }
    @Test void schoolsRemainAnchoredAcrossThirtyMinuteSequence() {
        Vec3d origin = new Vec3d(12.5, 61.5, -82.5);
        for (boolean jelly : new boolean[]{false, true}) for (int age = 0; age < 36000; age += 7) {
            Vec3d position = BioluminescentSwarm.positionAt(origin, .3, 1.2, .5, age, jelly, new Vec3d(100, 0, -100));
            assertTrue(position.isFinite());
            assertTrue(position.distanceTo(origin) < 1.4);
        }
    }
    @Test void worldTranslationIsPreservedAtDistantCoordinates() {
        Vec3d distant = new Vec3d(29_000_000.5, 61.5, -29_000_000.5);
        for (int age = 0; age < 2400; age += 17) {
            Vec3d local = BioluminescentSwarm.positionAt(Vec3d.ZERO, .3, 1.2, .45, age, false, Vec3d.ZERO);
            Vec3d moved = BioluminescentSwarm.positionAt(distant, .3, 1.2, .45, age, false, Vec3d.ZERO).subtract(distant);
            assertEquals(local.x(), moved.x(), 1e-8);
            assertEquals(local.y(), moved.y(), 1e-8);
            assertEquals(local.z(), moved.z(), 1e-8);
        }
    }
    @Test void desiredMotionHasNoTeleports() {
        for (boolean jelly : new boolean[]{false, true}) {
            Vec3d old = BioluminescentSwarm.positionAt(Vec3d.ZERO, .3, 1.2, .45, 0, jelly, Vec3d.ZERO);
            for (int age = 1; age < 2400; age++) {
                Vec3d next = BioluminescentSwarm.positionAt(Vec3d.ZERO, .3, 1.2, .45, age, jelly, Vec3d.ZERO);
                assertTrue(next.distanceTo(old) < .01);
                old = next;
            }
        }
    }
    @Test void maximumPreviewFitsBoundedWaterCellsWhileSpreadingIndividuals() {
        for (int age = 0; age < 2400; age += 19) {
            var cells = new java.util.HashSet<String>();
            for (int index = 0; index < 96; index++) {
                double phase = index * 2.399963229728653;
                double offset = (.15 + .35 * Math.sqrt((index % 24 + .5) / 24.0)) * 3.2;
                boolean jelly = index % 7 == 0;
                Vec3d position = BioluminescentSwarm.positionAt(new Vec3d(.5, 62.5, .5), .3, phase, offset,
                        age, jelly, new Vec3d(.7, 0, .25));
                assertTrue(position.distanceTo(new Vec3d(.5, 62.5, .5)) < 2.25);
                for (AmbientQuad quad : BioluminescentSwarm.mesh(position, phase, 1.15, age * .15 + phase, jelly, 0x62cfdf, 145))
                    for (Vec3d point : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
                        assertTrue(point.y() > 61.60 && point.y() < 63.15, "Preview remains within its verified shallow water volume");
                        cells.add((int) Math.floor(point.x()) + "," + (int) Math.floor(point.z()));
                    }
            }
            assertTrue(cells.size() <= 64, "Leaves read budget for discovery and movement validation");
        }
    }
    @Test void detailedMeshesStayFiniteAndHaveDeclaredBoundedLodCosts() {
        Vec3d center = new Vec3d(-29000000, 62, 29000000);
        for (boolean jelly : new boolean[]{false, true}) for (int age = 0; age < 1000; age += 13) {
            List<AmbientQuad> mesh = BioluminescentSwarm.mesh(center, age * .11, 1.15, age * .15, jelly, 0x62cfdf, 145);
            assertEquals(OceanWildlifeGeometry.maxQuads(jelly, true), mesh.size());
            for (AmbientQuad quad : mesh) {
                assertTrue(quad.emissive());
                assertTrue((quad.argb() >>> 24) <= 145);
                for (Vec3d point : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
                    assertTrue(point.isFinite());
                    assertTrue(point.distanceTo(center) < .56);
                }
            }
        }
    }
    @Test void creatureMeshesAreImmutable() {
        List<AmbientQuad> mesh = BioluminescentSwarm.mesh(Vec3d.ZERO, 0, 1, 0, false, 0x62cfdf, 145);
        assertThrows(UnsupportedOperationException.class, () -> mesh.clear());
    }
    @Test void clearDropsStateAndSnapshots() {
        BioluminescentSwarm swarm = new BioluminescentSwarm();
        swarm.clear();
        assertEquals(0, swarm.activeAnimals());
        assertEquals(0, swarm.lastBlockReads());
        assertTrue(swarm.snapshot().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> swarm.snapshot().add(null));
    }
    @Test void glowIsBoundedAndFadesThroughDawn() {
        assertEquals(0, BioluminescentSwarm.nightVisibility(.25));
        assertEquals(1, BioluminescentSwarm.nightVisibility(.75));
        assertEquals(1, BioluminescentSwarm.nightVisibility(-.25));
        assertTrue(BioluminescentSwarm.nightVisibility(.98) < BioluminescentSwarm.nightVisibility(.96));
        assertEquals(0, BioluminescentSwarm.nightVisibility(Double.NaN));
        assertEquals(0, BioluminescentSwarm.nightVisibility(Double.POSITIVE_INFINITY));
    }
    @Test void naturalArrivalReachesFullFadeWithinTwelveTicks() {
        assertEquals(0, BioluminescentSwarm.schoolFadeIn(-1,false));
        assertEquals(0, BioluminescentSwarm.schoolFadeIn(0,false));
        assertEquals(.5, BioluminescentSwarm.schoolFadeIn(6,false));
        assertEquals(1, BioluminescentSwarm.schoolFadeIn(12,false));
        assertEquals(1, BioluminescentSwarm.schoolFadeIn(Integer.MAX_VALUE,false));
        // The maturity gain is confined to arrival: old mature schools keep factor one.
        assertEquals(BioluminescentSwarm.schoolFadeIn(60,true),BioluminescentSwarm.schoolFadeIn(60,false));
    }
    @Test void showcaseFadeKeepsExactOriginalArithmeticAndBothRampsStayBounded() {
        double previousNatural=0,previousPreview=0;
        for(int age=-4;age<=240;age++) {
            double natural=BioluminescentSwarm.schoolFadeIn(age,false),preview=BioluminescentSwarm.schoolFadeIn(age,true);
            assertEquals(Double.doubleToLongBits(Math.clamp(age/60.0,0,1)),Double.doubleToLongBits(preview));
            assertTrue(natural>=previousNatural&&natural<=1);
            assertTrue(preview>=previousPreview&&preview<=natural);
            previousNatural=natural;previousPreview=preview;
        }
        assertEquals(2.0/3.0,BioluminescentSwarm.schoolFadeIn(40,true));
        assertEquals(.5,BioluminescentSwarm.schoolFadeIn(30,true));
    }
    @Test void naturalSchoolsStartAtDuskWithoutBiomeLotteryAndRetryQuickly() {
        for (BiomeKind biome : BiomeKind.values()) {
            Observation shore = new Observation(new Vec3d(0, 64, 0), biome, .65, 0, 0, true, true, 63, 128);
            assertTrue(BioluminescentSwarm.naturalEligible(shore));
            Observation swimming = new Observation(new Vec3d(0, 60, 0), biome, .65, 0, 0, true, false, 63, 128);
            assertTrue(BioluminescentSwarm.naturalEligible(swimming));
        }
        assertEquals(24, BioluminescentSwarm.opportunityDelay(1, false));
        assertEquals(90, BioluminescentSwarm.opportunityDelay(1, true));
        assertTrue(BioluminescentSwarm.opportunityDelay(2, false) < BioluminescentSwarm.opportunityDelay(.5, false));
        assertTrue(BioluminescentSwarm.SEARCH_READS < BioluminescentSwarm.MAX_BLOCK_READS / 2);
        assertFalse(BioluminescentSwarm.naturalEligible(new Observation(new Vec3d(0, 64, 0), BiomeKind.COAST, .25, 0, 0, true, true, 63, 128)));
        assertFalse(BioluminescentSwarm.naturalEligible(new Observation(new Vec3d(0, 20, 0), BiomeKind.COAST, .75, 0, 0, true, false, 63, 128)));
        assertFalse(BioluminescentSwarm.naturalEligible(new Observation(new Vec3d(0, 64, 0), BiomeKind.COAST, .75, 0, 1, true, true, 63, 128)));
    }
    @Test void creaturesHaveTexturedBodiesContrastingMarkingsAndLocalHalos() {
        for (boolean jelly : new boolean[]{false, true}) {
            var mesh = BioluminescentSwarm.mesh(Vec3d.ZERO, 0, 1.4, 0, jelly, 0x58d8ff, 230);
            assertTrue(mesh.stream().anyMatch(quad -> quad.material() == (jelly ? AmbientQuad.Material.JELLY : AmbientQuad.Material.FISH)));
            assertTrue(mesh.stream().anyMatch(quad -> quad.material() == AmbientQuad.Material.GLOW && (quad.argb() >>> 24) < 100));
            assertTrue(mesh.stream().map(AmbientQuad::argb).distinct().count() >= 3);
        }
    }
    @Test void fishBodyIsAClosedVolumeRatherThanCrossedPlanes() {
        var bodies = BioluminescentSwarm.mesh(Vec3d.ZERO, 0, 1, 0, false, 0x58d8ff, 230).stream()
                .filter(quad -> quad.material() == AmbientQuad.Material.FISH).limit(14).toList();
        assertEquals(14, bodies.size());
        var edges = new java.util.HashMap<java.util.Set<Vec3d>, Integer>();
        double volume = 0;
        for (var quad : bodies) for (Vec3d[] triangle : new Vec3d[][]{
                {quad.a(), quad.b(), quad.c()}, {quad.a(), quad.c(), quad.d()}}) {
            for (int edge = 0; edge < 3; edge++) edges.merge(java.util.Set.of(triangle[edge], triangle[(edge + 1) % 3]), 1, Integer::sum);
            Vec3d cross = EnvironmentMath.cross(triangle[1], triangle[2]);
            volume += (triangle[0].x() * cross.x() + triangle[0].y() * cross.y() + triangle[0].z() * cross.z()) / 6;
        }
        assertTrue(edges.values().stream().allMatch(count -> count == 2), "Every solid body edge must have exactly two adjacent faces");
        assertTrue(Math.abs(volume) > .0005, "A closed fish body must enclose measurable volume");
    }
    @Test void planktonBillboardsFaceAllCameraDirectionsWithoutLeavingTheirVerifiedCell() {
        Vec3d center=new Vec3d(.5,62.5,.5);
        for(Vec3d eye:List.of(center.add(10,0,0),center.add(-10,0,0),center.add(0,0,10),
                center.add(0,0,-10),center.add(5,7,-3),center.add(0,10,0),center.add(0,-10,0))) {
            var face=BioluminescentSwarm.billboard(center,eye,.33,0xff58ffda,AmbientQuad.Material.PLANKTON);
            Vec3d normal=EnvironmentMath.cross(face.b().subtract(face.a()),face.d().subtract(face.a())).normalized();
            Vec3d toward=eye.subtract(center).normalized();
            double alignment=Math.abs(normal.x()*toward.x()+normal.y()*toward.y()+normal.z()*toward.z());
            assertEquals(1,alignment,1e-9,"Billboard must not disappear edge-on when looking east or west");
            for(Vec3d point:List.of(face.a(),face.b(),face.c(),face.d())) {
                assertTrue(point.x()>0 && point.x()<1);
                assertTrue(point.y()>62 && point.y()<63);
                assertTrue(point.z()>0 && point.z()<1);
            }
        }
    }

    @Test void broadSurfaceBloomHasSoftIrregularEdgesAndContinuousMotion() {
        for(int frame=0;frame<1000;frame+=17)for(double phase:new double[]{0,.7,2,4.8}) {
            assertTrue(BioluminescentSwarm.surfaceBloomDensity(0,0,phase,frame)>=.25);
            assertEquals(0,BioluminescentSwarm.surfaceBloomDensity(5,0,phase,frame));
            assertEquals(0,BioluminescentSwarm.surfaceBloomDensity(0,-5,phase,frame));
            int tiles=0;
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++) {
                double a=BioluminescentSwarm.surfaceBloomDensity(x,z,phase,frame);
                double b=BioluminescentSwarm.surfaceBloomDensity(x,z,phase,frame+1);
                assertTrue(a>=0 && a<=1);
                assertTrue(Math.abs(a-b)<.01,"Bloom must drift rather than flicker between random cell values");
                if(a>.015)tiles++;
            }
            assertTrue(tiles>=16 && tiles<=25,"Broad blooms must occupy an area, not a filament");
        }
    }

    @Test void broadBloomTilesMeetWithIdenticalVertexColorsInsteadOfFlatSquareSteps() {
        for(int frame=0;frame<500;frame+=31)for(int x=-2;x<2;x++)for(int z=-2;z<2;z++) {
            Vec3d center=new Vec3d(x+.5,63.968,z+.5);
            var tile=BioluminescentSwarm.surfaceBloomTile(center,x,z,1.3,frame,.85);
            var east=BioluminescentSwarm.surfaceBloomTile(center.add(1,0,0),x+1,z,1.3,frame,.85);
            var south=BioluminescentSwarm.surfaceBloomTile(center.add(0,0,1),x,z+1,1.3,frame,.85);
            assertEquals(tile.colorB(),east.argb());
            assertEquals(tile.colorC(),east.colorD());
            assertEquals(tile.colorD(),south.argb());
            assertEquals(tile.colorC(),south.colorB());
            assertEquals(AmbientQuad.Material.AAA_HALO,tile.material());
            assertNotNull(tile.vertexColors());
            for(Vec3d point:List.of(tile.a(),tile.b(),tile.c(),tile.d())) {
                assertTrue(point.x()>=x && point.x()<=x+1);
                assertTrue(point.z()>=z && point.z()<=z+1);
                assertEquals(63,(int)Math.floor(point.y()));
            }
        }
    }

    @Test void currentBandsShareEveryKnotAndFeatherOuterEdgesAndWholePathEnds() {
        for(int frame=0;frame<600;frame+=37)for(double yaw:new double[]{0,.7,1.7,3.8}) {
            Vec3d base=new Vec3d(29_000_000.5,63.52,-29_000_000.5);
            Vec3d direction=new Vec3d(Math.cos(yaw),0,Math.sin(yaw));
            Vec3d across=new Vec3d(-direction.z(),0,direction.x());
            var knots=new BioluminescentSwarm.CurrentKnot[5];
            for(int k=0;k<5;k++)knots[k]=BioluminescentSwarm.currentKnot(base,direction,k,.6,frame,.03,0x65ffe3,150);
            assertEquals(0,knots[0].argb()>>>24);
            assertEquals(0,knots[4].argb()>>>24);
            assertTrue((knots[2].argb()>>>24)>0);
            List<AmbientQuad> previous=null;
            for(int segment=0;segment<4;segment++) {
                var bands=BioluminescentSwarm.featheredCurrent(knots[segment],knots[segment+1],across,1,true);
                assertEquals(3,bands.size());
                assertEquals(0,bands.getFirst().argb()>>>24);
                assertEquals(0,bands.getFirst().colorB()>>>24);
                assertEquals(0,bands.getLast().colorC()>>>24);
                assertEquals(0,bands.getLast().colorD()>>>24);
                for(int band=0;band<3;band++) {
                    var face=bands.get(band);
                    assertEquals(AmbientQuad.Material.AAA_HALO,face.material());
                    if(segment==0) {
                        assertEquals(0,face.argb()>>>24);
                        assertEquals(0,face.colorD()>>>24);
                    }
                    if(segment==3) {
                        assertEquals(0,face.colorB()>>>24);
                        assertEquals(0,face.colorC()>>>24);
                    }
                    if(previous!=null) {
                        var before=previous.get(band);
                        assertEquals(before.b(),face.a(),"Shared knots must have identical positions at either side of a curve");
                        assertEquals(before.c(),face.d());
                        assertEquals(before.colorB(),face.argb());
                        assertEquals(before.colorC(),face.colorD());
                    }
                }
                for(int band=0;band<2;band++) {
                    assertEquals(bands.get(band).d(),bands.get(band+1).a());
                    assertEquals(bands.get(band).c(),bands.get(band+1).b());
                    assertEquals(bands.get(band).colorD(),bands.get(band+1).argb());
                    assertEquals(bands.get(band).colorC(),bands.get(band+1).colorB());
                }
                previous=bands;
            }
        }
    }

}

