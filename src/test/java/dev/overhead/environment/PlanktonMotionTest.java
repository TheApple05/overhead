package dev.overhead.environment;

import dev.overhead.render.PlanktonColumn;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Compare the prepared path against the untouched legacy column helper, not duplicated formulae. */
class PlanktonMotionTest {
    private static void same(PlanktonColumn expected,PlanktonColumn actual) {
        assertEquals(expected.firstQuad(),actual.firstQuad());
        for(int face=0;face<PlanktonColumn.FACES;face++) {
            assertEquals(expected.color(face),actual.color(face),"ARGB face "+face);
            for(int corner=0;corner<4;corner++)for(int axis=0;axis<3;axis++)
                assertEquals(Double.doubleToRawLongBits(expected.coordinate(face,corner,axis)),
                        Double.doubleToRawLongBits(actual.coordinate(face,corner,axis)),
                        "coordinate face="+face+" corner="+corner+" axis="+axis);
        }
    }

    private static PlanktonColumn legacy(Vec3d center,Vec3d camera,long hash,double phase,double time,int hue,double fade) {
        var output=new PlanktonColumn.Scratch();
        BioluminescentSwarm.planktonColumnInto(output,center,camera,hash,phase,time,hue,fade);
        return output.freeze(17);
    }

    private static PlanktonColumn prepared(PlanktonColumn.Scratch output,Vec3d center,Vec3d camera,
                                           BioluminescentSwarm.PlanktonMotionScratch motion,int hue,double fade) {
        BioluminescentSwarm.planktonPreparedColumnInto(output,center,camera,motion,hue,fade);
        return output.freeze(17);
    }

    @Test void allCornersAndColorsMatchAcrossSixDifferentBandInputsAndRepeatedHabitatRefills() {
        var random=new Random(0x506c616e6b746f6eL);
        var motion=new BioluminescentSwarm.PlanktonMotionScratch();
        var output=new PlanktonColumn.Scratch();
        for(int habitat=0;habitat<128;habitat++) {
            long hash=random.nextLong();
            double phase=(random.nextDouble()-.5)*Math.PI*64;
            double time=random.nextInt(1_000_000);
            motion.prepare(hash,phase,time);
            for(int band=0;band<6;band++) {
                Vec3d center=new Vec3d(random.nextDouble()*512-256,random.nextDouble()*80-20,
                        random.nextDouble()*512-256);
                Vec3d camera=center.add(random.nextDouble()*40-20,random.nextDouble()*40-20,random.nextDouble()*40-20);
                int hue=random.nextInt()&0xffffff;
                double fade=band==0?0:band==5?1:random.nextDouble();
                same(legacy(center,camera,hash,phase,time,hue,fade),prepared(output,center,camera,motion,hue,fade));
            }
        }
    }

    @Test void coincidentVerticalAndTinyEyeOffsetsKeepTheOriginalBillboardFallbacks() {
        Vec3d center=new Vec3d(-0.0,63.5,-72.25);
        Vec3d[] cameras={center,center.add(0,10,0),center.add(0,-10,0),
                center.add(1e-12,0,0),center.add(0,1e-12,0),center.add(0,0,-1e-12),
                center.add(1e-6,0,0),center.add(0,1e-6,0),center.add(1e-5,2e-5,-1e-5)};
        long[] hashes={0,-1,Long.MIN_VALUE,Long.MAX_VALUE};
        double[] phases={-0.0,-Math.PI,Math.PI*2,12345.6789};
        double[] times={0,1,140,36000,1_000_000};
        var motion=new BioluminescentSwarm.PlanktonMotionScratch();
        var output=new PlanktonColumn.Scratch();
        for(int state=0;state<hashes.length;state++)for(double time:times) {
            motion.prepare(hashes[state],phases[state],time);
            for(Vec3d camera:cameras)for(int hue:new int[]{0,0x39ffe5,0xffffff}) {
                double fade=state*.25;
                same(legacy(center,camera,hashes[state],phases[state],time,hue,fade),
                        prepared(output,center,camera,motion,hue,fade));
            }
        }
        motion.prepare(-1,.37,36000);
        for(Vec3d edge:new Vec3d[]{new Vec3d(30_000_000,63.5,-30_000_000),
                new Vec3d(-30_000_000,63.5,30_000_000),new Vec3d(29_999_999.5,-64,-29_999_999.5)})
            for(Vec3d camera:new Vec3d[]{edge,edge.add(12,7,-9)})
                same(legacy(edge,camera,-1,.37,36000,0x39ffe5,.81),
                        prepared(output,edge,camera,motion,0x39ffe5,.81));
    }

    @Test void scratchRefillAndLaterColumnWritesCannotChangeAlreadyPublishedColumns() {
        var motion=new BioluminescentSwarm.PlanktonMotionScratch();
        var output=new PlanktonColumn.Scratch();
        Vec3d center=new Vec3d(14.25,53.25,-3.5),camera=new Vec3d(4,56,7);
        long hash=123456789;double phase=.13,time=870;
        motion.prepare(hash,phase,time);
        PlanktonColumn published=prepared(output,center,camera,motion,0x39ffe5,.81);
        PlanktonColumn expected=legacy(center,camera,hash,phase,time,0x39ffe5,.81);
        for(int generation=0;generation<16;generation++) {
            motion.prepare(-hash+generation,-phase+generation,time+generation*20);
            prepared(output,center.add(generation,1,2),camera.add(3,4,generation),motion,0xff00ff,.12);
            same(expected,published);
        }
    }

    @Test void eyeAtEachMoteAlsoKeepsItsOwnDegenerateBillboardBasis() {
        Vec3d center=new Vec3d(0,48.5,0);
        long hash=Long.MIN_VALUE;double phase=-1.25,time=975;
        PlanktonColumn source=legacy(center,new Vec3d(10,50,10),hash,phase,time,0x6d98ff,.97);
        var motion=new BioluminescentSwarm.PlanktonMotionScratch();motion.prepare(hash,phase,time);
        var output=new PlanktonColumn.Scratch();
        for(int face=0;face<PlanktonColumn.FACES;face++) {
            Vec3d midpoint=new Vec3d((source.coordinate(face,0,0)+source.coordinate(face,2,0))*.5,
                    (source.coordinate(face,0,1)+source.coordinate(face,2,1))*.5,
                    (source.coordinate(face,0,2)+source.coordinate(face,2,2))*.5);
            for(Vec3d camera:new Vec3d[]{midpoint,midpoint.add(0,4,0),midpoint.add(0,-4,0)})
                same(legacy(center,camera,hash,phase,time,0x6d98ff,.97),
                        prepared(output,center,camera,motion,0x6d98ff,.97));
        }
    }

    @Test void unpreparedScratchCannotSilentlyEmitZeroedMotion() {
        assertThrows(IllegalStateException.class,()->BioluminescentSwarm.planktonPreparedColumnInto(
                new PlanktonColumn.Scratch(),Vec3d.ZERO,Vec3d.ZERO,
                new BioluminescentSwarm.PlanktonMotionScratch(),0xffffff,1));
    }
}
