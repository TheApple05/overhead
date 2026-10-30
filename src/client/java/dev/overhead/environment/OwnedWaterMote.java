package dev.overhead.environment;

import dev.overhead.scene.Vec3d;

/** One incidental owned water mote; validation never loads terrain or touches rendering. */
final class OwnedWaterMote {
    static final int LIFETIME = 100;
    static final double RADIUS = .06 * .65;
    private static final double EXTENT = Math.sqrt(2) * RADIUS;
    Vec3d previous, position;
    final Vec3d velocity;
    int age;
    long validatedTick = Long.MIN_VALUE;

    @FunctionalInterface interface WaterCells { boolean contains(int x, int y, int z); }

    OwnedWaterMote(Vec3d position, Vec3d velocity) {
        this.previous = this.position = position;
        this.velocity = velocity;
    }

    boolean validateInitial(long tick, WaterCells water) {
        boolean valid = velocity != null && velocity.isFinite() && waterBounds(position, position, water);
        validatedTick = valid ? tick : Long.MIN_VALUE;
        return valid;
    }

    boolean advance(Vec3d camera, long tick, WaterCells water) {
        validatedTick = Long.MIN_VALUE;
        if (++age >= LIFETIME || camera == null || !camera.isFinite()
                || position == null || !position.isFinite() || velocity == null || !velocity.isFinite()) return false;
        Vec3d next = position.add(velocity);
        if (!next.isFinite() || next.distanceTo(camera) > 32 || !waterBounds(position, next, water)) return false;
        previous = position;
        position = next;
        validatedTick = tick;
        return true;
    }

    /**
     * A billboard can rotate anywhere inside its sqrt(2)*radius sphere. Check the
     * complete swept AABB so later camera-facing placement/interpolation stays in
     * fresh loaded water. The span bound also rejects accidental unbounded motion.
     */
    static boolean waterBounds(Vec3d from, Vec3d to, WaterCells water) {
        if (from == null || to == null || !from.isFinite() || !to.isFinite() || water == null) return false;
        double minX = Math.floor(Math.nextDown(Math.min(from.x(), to.x()) - EXTENT));
        double minY = Math.floor(Math.nextDown(Math.min(from.y(), to.y()) - EXTENT));
        double minZ = Math.floor(Math.nextDown(Math.min(from.z(), to.z()) - EXTENT));
        double maxX = Math.floor(Math.nextUp(Math.max(from.x(), to.x()) + EXTENT));
        double maxY = Math.floor(Math.nextUp(Math.max(from.y(), to.y()) + EXTENT));
        double maxZ = Math.floor(Math.nextUp(Math.max(from.z(), to.z()) + EXTENT));
        if (minX < Integer.MIN_VALUE || minY < Integer.MIN_VALUE || minZ < Integer.MIN_VALUE
                || maxX >= Integer.MAX_VALUE || maxY >= Integer.MAX_VALUE || maxZ >= Integer.MAX_VALUE
                || maxX - minX > 2 || maxY - minY > 2 || maxZ - minZ > 2) return false;
        for (int x = (int) minX; x <= (int) maxX; x++)
            for (int y = (int) minY; y <= (int) maxY; y++)
                for (int z = (int) minZ; z <= (int) maxZ; z++)
                    if (!water.contains(x, y, z)) return false;
        return true;
    }
}
