package dev.overhead.scene;

/** Double precision world position. Never store the camera-relative render position here. */
public record Vec3d(double x, double y, double z) {
    public static final Vec3d ZERO = new Vec3d(0, 0, 0);
    public Vec3d add(Vec3d v) { return add(v.x, v.y, v.z); }
    public Vec3d add(double dx, double dy, double dz) { return new Vec3d(x + dx, y + dy, z + dz); }
    public Vec3d subtract(Vec3d v) { return new Vec3d(x - v.x, y - v.y, z - v.z); }
    public Vec3d multiply(double value) { return new Vec3d(x * value, y * value, z * value); }
    public double lengthSquared() { return x * x + y * y + z * z; }
    public double length() { return Math.sqrt(lengthSquared()); }
    public double distanceTo(Vec3d v) { return subtract(v).length(); }
    public Vec3d normalized() { double length = length(); return length < 1e-10 ? ZERO : multiply(1 / length); }
    public Vec3d lerp(Vec3d target, double fraction) {
        // Keep the original subtract, multiply, add arithmetic without temporary vectors.
        return new Vec3d(x + (target.x - x) * fraction,
                y + (target.y - y) * fraction, z + (target.z - z) * fraction);
    }
    public boolean isFinite() { return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z); }
}
