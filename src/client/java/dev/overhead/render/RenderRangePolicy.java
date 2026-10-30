package dev.overhead.render;

import dev.overhead.scene.Vec3d;
import net.minecraft.world.phys.AABB;

/** Options-only horizontal safety boundary when installed LOD depth is unverified. */
public record RenderRangePolicy(boolean nearbyOnly, double horizontalRadius) {
    public static final RenderRangePolicy UNRESTRICTED = new RenderRangePolicy(false, Double.POSITIVE_INFINITY);

    public static RenderRangePolicy resolve(boolean lodInstalled, boolean verifiedNativeExtendedDepth, int nativeChunks) {
        return !lodInstalled || verifiedNativeExtendedDepth ? UNRESTRICTED
                : new RenderRangePolicy(true, Math.max(16, ((double) Math.max(0, nativeChunks) - 2) * 16));
    }

    static boolean beginsMainEpoch(boolean shadowPass, boolean shaderApiAvailable) {
        return !shadowPass || !shaderApiAvailable;
    }

    static boolean mainPassAllowed(boolean shadowPass, boolean shaderApiAvailable) {
        return !shadowPass && shaderApiAvailable;
    }

    /** An unrestricted queued extraction must never become an ordinary-depth fallback. */
    static boolean maySubmit(boolean sameFrame, boolean extractedExtended, boolean extendedStillUsable) {
        return sameFrame && (!extractedExtended || extendedStillUsable);
    }

    boolean allows(AABB bounds, Vec3d camera) {
        if (!nearbyOnly) return true;
        return bounds != null && within(bounds.minX, bounds.minZ, bounds.maxX, bounds.maxZ, camera);
    }

    boolean allowsSpan(Vec3d previous, Vec3d current, double radius, Vec3d camera) {
        if (!nearbyOnly) return true;
        if (previous == null || current == null || !previous.isFinite() || !current.isFinite()
                || !Double.isFinite(radius) || radius < 0) return false;
        return padded(Math.min(previous.x(), current.x()) - radius, Math.min(previous.z(), current.z()) - radius,
                Math.max(previous.x(), current.x()) + radius, Math.max(previous.z(), current.z()) + radius, camera);
    }

    boolean allowsQuad(AmbientQuad quad, Vec3d camera) {
        if (!nearbyOnly) return true;
        if (quad == null) return false;
        double minX = Double.POSITIVE_INFINITY, minZ = minX, maxX = Double.NEGATIVE_INFINITY, maxZ = maxX;
        var previous = quad.previous();
        for (int corner = 0; corner < (previous == null ? 4 : 8); corner++) {
            Vec3d point = switch (corner) {
                case 0 -> quad.a(); case 1 -> quad.b(); case 2 -> quad.c(); case 3 -> quad.d();
                case 4 -> previous.a(); case 5 -> previous.b(); case 6 -> previous.c(); default -> previous.d();
            };
            if (point == null || !point.isFinite()) return false;
            minX = Math.min(minX, point.x()); minZ = Math.min(minZ, point.z());
            maxX = Math.max(maxX, point.x()); maxZ = Math.max(maxZ, point.z());
        }
        return padded(minX, minZ, maxX, maxZ, camera);
    }

    boolean allowsQuad(PlanktonColumn column,int face,Vec3d camera) {
        if(!nearbyOnly)return true;
        double minX=Double.POSITIVE_INFINITY,minZ=minX,maxX=Double.NEGATIVE_INFINITY,maxZ=maxX;
        for(int corner=0;corner<4;corner++) {
            double x=column.coordinate(face,corner,0),y=column.coordinate(face,corner,1),z=column.coordinate(face,corner,2);
            if(!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))return false;
            minX=Math.min(minX,x);minZ=Math.min(minZ,z);maxX=Math.max(maxX,x);maxZ=Math.max(maxZ,z);
        }
        return padded(minX,minZ,maxX,maxZ,camera);
    }

    boolean allowsQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, Vec3d camera) {
        if (!nearbyOnly) return true;
        if (a == null || b == null || c == null || d == null || !a.isFinite() || !b.isFinite() || !c.isFinite() || !d.isFinite()) return false;
        return padded(Math.min(Math.min(a.x(), b.x()), Math.min(c.x(), d.x())),
                Math.min(Math.min(a.z(), b.z()), Math.min(c.z(), d.z())),
                Math.max(Math.max(a.x(), b.x()), Math.max(c.x(), d.x())),
                Math.max(Math.max(a.z(), b.z()), Math.max(c.z(), d.z())), camera);
    }

    private boolean padded(double minX, double minZ, double maxX, double maxZ, Vec3d camera) {
        double magnitude = Math.max(Math.max(Math.abs(minX), Math.abs(maxX)), Math.max(Math.abs(minZ), Math.abs(maxZ)));
        double padding = Math.ulp(magnitude) * 4;
        return within(minX - padding, minZ - padding, maxX + padding, maxZ + padding, camera);
    }

    private boolean within(double minX, double minZ, double maxX, double maxZ, Vec3d camera) {
        if (camera == null || !camera.isFinite() || !Double.isFinite(horizontalRadius) || horizontalRadius < 0
                || !Double.isFinite(minX) || !Double.isFinite(minZ) || !Double.isFinite(maxX) || !Double.isFinite(maxZ)) return false;
        double dx = Math.max(Math.abs(minX - camera.x()), Math.abs(maxX - camera.x()));
        double dz = Math.max(Math.abs(minZ - camera.z()), Math.abs(maxZ - camera.z()));
        return dx * dx + dz * dz <= horizontalRadius * horizontalRadius;
    }
}
