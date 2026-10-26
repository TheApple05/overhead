package dev.overhead.environment;

import dev.overhead.scene.Vec3d;

/**
 * A smooth local current shared by water light and natural schools. This is only
 * deterministic scenery math: it does not use a server seed, camera or world query.
 */
public final class OceanFlowField {
    private static final double TAU = Math.PI * 2;
    private static final double TARGET_TICKS = 180;
    private OceanFlowField() { }

    public record Flow(Vec3d direction, double speed) { }

    public static Flow sample(Vec3d position, double time, Vec3d wind) {
        Vec3d at = position != null && position.isFinite() ? position : Vec3d.ZERO;
        Vec3d breeze = wind != null && wind.isFinite() ? wind : Vec3d.ZERO;
        double clock = Double.isFinite(time) ? time : 0;
        double wx = Math.clamp(breeze.x(), -1, 1), wz = Math.clamp(breeze.z(), -1, 1);
        double angle = .30 + .38 * Math.sin(at.x() * .012 + at.z() * .006 + clock * .0007)
                + .21 * Math.sin(at.z() * .016 - at.x() * .004 - clock * .0005);
        double x = Math.cos(angle) + wx * .35, z = Math.sin(angle) + wz * .35;
        double length = Math.hypot(x, z);
        return new Flow(new Vec3d(x / length, 0, z / length),
                .022 + .018 * Math.min(1, Math.hypot(wx, wz)));
    }

    /**
     * Blend world-cell-specific targets into a bounded wandering centroid. Targets
     * join with zero relative velocity; there is no camera-dependent relocation or
     * repeated fixed circular route. Callers must still validate rendered volumes.
     */
    public static Vec3d schoolOffset(Vec3d anchor, long schoolId, double age, double time, Vec3d wind) {
        double elapsed = Double.isFinite(age) ? Math.max(0, age) : 0;
        if (elapsed == 0) return Vec3d.ZERO;
        double progress = elapsed / TARGET_TICKS;
        long epoch = (long) Math.floor(progress);
        double blend = smooth(Math.clamp(progress - epoch, 0, 1));
        Vec3d direction = sample(anchor, time, wind).direction;
        Vec3d side = new Vec3d(-direction.z(), 0, direction.x());
        Vec3d first = target(schoolId, epoch, direction, side);
        Vec3d next = target(schoolId, epoch + 1, direction, side);
        return first.lerp(next, blend).multiply(smooth(Math.clamp(elapsed / 60, 0, 1)));
    }

    private static Vec3d target(long schoolId, long epoch, Vec3d direction, Vec3d side) {
        long hash = OceanHabitatLayout.mix(schoolId + epoch * 0x9e3779b97f4a7c15L);
        double angle = OceanHabitatLayout.unit(hash) * TAU;
        double radius = .20 + .75 * Math.sqrt(OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash + 31)));
        double along = Math.cos(angle) * radius, across = Math.sin(angle) * radius * .62;
        return new Vec3d(direction.x() * along + side.x() * across, 0,
                direction.z() * along + side.z() * across);
    }

    private static double smooth(double value) { return value * value * (3 - 2 * value); }
}
