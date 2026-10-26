package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class OceanHabitatLayoutTest {
    @Test void positionsAndIdsAreIndependentOfCameraAndArrivalOrder() {
        var cell=new OceanHabitatLayout.Cell(-47,93);
        var original=cell.column();
        for(int i=0;i<100;i++) {
            OceanHabitatLayout.around(new Vec3d(i*31,65,-i*27),112,32);
            assertEquals(original,new OceanHabitatLayout.Cell(-47,93).column());
            assertEquals(cell.id(),new OceanHabitatLayout.Cell(-47,93).id());
            assertEquals(cell.depth(),new OceanHabitatLayout.Cell(-47,93).depth());
        }
    }
    @Test void explorationAcrossThousandBlocksAlwaysHasNearbyAndDistantStrata() {
        for(int distance=-512;distance<=512;distance+=11) {
            Vec3d camera=new Vec3d(distance,64,distance*.37);
            var cells=OceanHabitatLayout.around(camera,112,32);
            assertEquals(32,cells.size());
            assertEquals(32,new HashSet<>(cells).size());
            assertTrue(cells.stream().mapToDouble(c->horizontal(c.column(),camera)).min().orElseThrow()<18);
            assertTrue(cells.stream().mapToDouble(c->horizontal(c.column(),camera)).max().orElseThrow()>78,"Long distance coverage must survive nearest-cell prioritization");
            for(int quadrant=0;quadrant<4;quadrant++) {
                final int q=quadrant;
                assertTrue(cells.stream().anyMatch(c->{ var p=c.column();return ((p.x()<camera.x()?1:0)|(p.z()<camera.z()?2:0))==q;}));
            }
        }
    }
    @Test void negativeCellsAndDistantCoordinatesDoNotSnapToCamera() {
        assertEquals(new OceanHabitatLayout.Cell(-1,-1),OceanHabitatLayout.cellAt(new Vec3d(-.001,64,-.001)));
        assertEquals(new OceanHabitatLayout.Cell(0,0),OceanHabitatLayout.cellAt(new Vec3d(0,64,0)));
        Vec3d camera=new Vec3d(29_000_000.5,63,-29_000_000.5);
        var cells=OceanHabitatLayout.around(camera,144,48);
        assertEquals(48,cells.size());
        for(var cell:cells) {
            assertTrue(cell.column().isFinite());
            assertTrue(horizontal(cell.column(),camera)<=144);
            assertTrue(cell.depth()>=2 && cell.depth()<=6);
            assertTrue(cell.phase()>=0 && cell.phase()<Math.PI*2);
        }
    }
    @Test void boundedSelectionAndInvalidInputHaveNoUnboundedSearch() {
        assertTrue(OceanHabitatLayout.around(null,112,32).isEmpty());
        assertTrue(OceanHabitatLayout.around(Vec3d.ZERO,Double.NaN,32).isEmpty());
        assertTrue(OceanHabitatLayout.around(Vec3d.ZERO,112,0).isEmpty());
        assertEquals(OceanHabitatLayout.around(Vec3d.ZERO,160,32),OceanHabitatLayout.around(Vec3d.ZERO,100000,32));
        assertThrows(UnsupportedOperationException.class,()->OceanHabitatLayout.around(Vec3d.ZERO,112,32).clear());
    }
    private static double horizontal(Vec3d p,Vec3d q) { return Math.hypot(p.x()-q.x(),p.z()-q.z()); }
    @Test void jitteredColumnsRemainInsideTheirSixteenBlockWorldCells() {
        assertEquals(16,OceanHabitatLayout.CELL_SIZE);
        for(int x=-32;x<=32;x++)for(int z=-32;z<=32;z++) {
            var cell=new OceanHabitatLayout.Cell(x,z);
            Vec3d p=cell.column();
            assertEquals(cell,OceanHabitatLayout.cellAt(p));
            assertTrue(p.x()-x*16>=3.68 && p.x()-x*16<=12.32);
            assertTrue(p.z()-z*16>=3.68 && p.z()-z*16<=12.32);
        }
    }

    @Test void planktonOccupiesSixDistinctStableColumnsAndMultipleDepths() {
        for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++) {
            var cell=new OceanHabitatLayout.Cell(x,z);
            var columns=new HashSet<Vec3d>();var depths=new HashSet<Double>();
            Vec3d anchor=OceanHabitatLayout.planktonColumn(cell,0,64);
            for(int band=0;band<6;band++) {
                Vec3d p=OceanHabitatLayout.planktonColumn(cell,band,64);
                assertEquals(p,OceanHabitatLayout.planktonColumn(new OceanHabitatLayout.Cell(x,z),band,64));
                assertTrue(Math.abs(p.x()-anchor.x())<=5);
                assertTrue(Math.abs(p.z()-anchor.z())<=5);
                assertTrue(p.y()>=55.5 && p.y()<=63.5);
                assertEquals(.5,p.x()-Math.floor(p.x()));
                assertEquals(.5,p.z()-Math.floor(p.z()));
                columns.add(p);depths.add(p.y());
            }
            assertEquals(6,columns.size());
            assertTrue(depths.size()>=5,"Separate depths must replace the former shallow clump");
        }
    }

}
