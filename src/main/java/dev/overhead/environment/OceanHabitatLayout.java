package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** World-positioned visual habitat, independent of arrival order, camera yaw and world seed. */
public final class OceanHabitatLayout {
    public static final int CELL_SIZE = 16;
    public record Cell(int x, int z) {
        public long id() { return ((long)x << 32) ^ (z & 0xffffffffL); }
        public long hash() { return mix(id() ^ 0x4f7665724f636561L); }
        public Vec3d column() {
            long h = hash();
            return new Vec3d(x * (double)CELL_SIZE + CELL_SIZE * (.5 + (unit(h) - .5) * .54),
                    0, z * (double)CELL_SIZE + CELL_SIZE * (.5 + (unit(mix(h)) - .5) * .54));
        }
        public double phase() { return unit(mix(hash() + 1)) * Math.PI * 2; }
        public int depth() { return 2 + (int)(unit(mix(hash() + 2)) * 5); }
    }
    private OceanHabitatLayout() { }
    public static Cell cellAt(Vec3d point) {
        return new Cell((int)Math.floor(point.x() / CELL_SIZE), (int)Math.floor(point.z() / CELL_SIZE));
    }
    /** Nearest habitats plus all-direction middle/far coverage, rather than a camera-following ring. */
    public static List<Cell> around(Vec3d camera, double radius, int limit) {
        if (camera == null || !camera.isFinite() || !Double.isFinite(radius) || radius <= 0 || limit <= 0) return List.of();
        radius = Math.min(radius, 160);
        Cell center = cellAt(camera);
        int extent = (int)Math.ceil(radius / CELL_SIZE) + 1;
        ArrayList<Cell> candidates = new ArrayList<>();
        for (int x = center.x - extent; x <= center.x + extent; x++)
            for (int z = center.z - extent; z <= center.z + extent; z++) {
                Cell candidate = new Cell(x, z);
                Vec3d p = candidate.column();
                if (Math.hypot(p.x() - camera.x(), p.z() - camera.z()) <= radius) candidates.add(candidate);
            }
        Comparator<Cell> near = Comparator.comparingDouble(c -> horizontalDistanceSquared(c, camera));
        candidates.sort(near.thenComparingLong(Cell::id));
        if (candidates.size() <= limit) return List.copyOf(candidates);
        ArrayList<Cell> selected = new ArrayList<>();
        int close = Math.max(1, limit * 3 / 4);
        selected.addAll(candidates.subList(0, close));
        // Stable strata keep long-distance light present in each quadrant. Priority is hashed
        // world position, so turning the camera never relocates or regenerates the habitat.
        List<Cell> remainder = new ArrayList<>(candidates.subList(close, candidates.size()));
        remainder.sort(Comparator.comparingLong(Cell::hash));
        for (int quadrant = 0; selected.size() < limit && !remainder.isEmpty(); quadrant++) {
            int q = quadrant & 3;
            Cell choice = null;
            for (Cell candidate : remainder) {
                Vec3d p = candidate.column();
                int actual = (p.x() < camera.x() ? 1 : 0) | (p.z() < camera.z() ? 2 : 0);
                if (actual == q) { choice = candidate; break; }
            }
            if (choice == null) choice = remainder.getFirst();
            selected.add(choice); remainder.remove(choice);
        }
        selected.sort(near.thenComparingLong(Cell::id));
        return List.copyOf(selected);
    }
    /** Stable source-cell centers for the six near / three distant volumetric sample columns. */
    public static Vec3d planktonColumn(Cell cell,int index,int surface) {
        if(index<0 || index>=6)throw new IllegalArgumentException("Plankton column index must be 0..5");
        Vec3d anchor=cell.column();
        int bx=(int)Math.floor(anchor.x()),bz=(int)Math.floor(anchor.z());
        int depth=0;
        if(index>0) {
            double angle=cell.phase()+index*2.399963229728653;
            double radius=2.4+2.5*unit(mix(cell.hash()+index*31L));
            bx+=(int)Math.round(Math.cos(angle)*radius);
            bz+=(int)Math.round(Math.sin(angle)*radius);
            depth=(cell.depth()+index*2)%9;
        }
        return new Vec3d(bx+.5,surface-1-depth+.5,bz+.5);
    }
    public static double unit(long hash) { return (hash >>> 11) * 0x1.0p-53; }
    public static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
    private static double horizontalDistanceSquared(Cell cell, Vec3d camera) {
        Vec3d p = cell.column();
        return (p.x()-camera.x())*(p.x()-camera.x()) + (p.z()-camera.z())*(p.z()-camera.z());
    }
}
