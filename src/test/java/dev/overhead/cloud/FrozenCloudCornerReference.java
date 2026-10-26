package dev.overhead.cloud;

import dev.overhead.scene.Vec3d;
import dev.overhead.cloud.CloudDensity.Face;
import dev.overhead.cloud.CloudDensity.Mesh;
import dev.overhead.cloud.CloudDensity.VertexLighting;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Frozen two-map shaped-mesh algorithm from ff9d594, retained only as a regression oracle. */
final class FrozenCloudCornerReference {
    private static final double THRESHOLD = .38;
    private static final double MAX_OPTICAL_DEPTH = 32;
    private FrozenCloudCornerReference() { }
    private static int index(int x, int y, int z, int nx, int nz) { return (y * nz + z) * nx + x; }

    /** Every exterior cell face shares all edge vertices: no relaxed greedy T-junctions or cracks. */
    public static Mesh shapedMesh(float[] density, int nx, int ny, int nz, Vec3d origin, double size, int maxQuads) {
        if (nx <= 0 || ny <= 0 || nz <= 0 || density.length != nx * ny * nz || maxQuads < 6
                || !origin.isFinite() || !Double.isFinite(size) || size <= 0)
            throw new IllegalArgumentException("Invalid cloud mesh bounds");
        byte[] cells = new byte[density.length];
        int occupied = 0;
        for (int i = 0; i < cells.length; i++) if (density[i] > THRESHOLD) cells[i] = 1;
        closeDiagonalContacts(cells, nx, ny, nz);
        for (byte cell : cells) if (cell != 0) occupied++;
        // Unit quads are deliberate. Moving only a merged rectangle's corners leaves its adjacent
        // unit-edge vertices off that edge, exposing holes and the far-side faces of an opaque puff.
        List<Face> split = greedy(cells, nx, ny, nz, origin, size, maxQuads, 1);
        if (split.size() > maxQuads) {
            // Coarsen the entire field, never drop faces or fall back to cracked merged geometry.
            int cx = (nx + 1) / 2, cy = (ny + 1) / 2, cz = (nz + 1) / 2;
            float[] coarse = new float[cx * cy * cz];
            for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
                int target = index(x / 2, y / 2, z / 2, cx, cz);
                coarse[target] = Math.max(coarse[target], density[index(x, y, z, nx, nz)]);
            }
            return shapedMesh(coarse, cx, cy, cz, origin, size * 2, maxQuads);
        }
        java.util.Map<Vec3d, Vec3d> corners = new java.util.HashMap<>();
        float[] opticalDepth = columnDepth(cells, nx, ny, nz, size);
        java.util.Map<Vec3d, Double> lighting = new java.util.HashMap<>();
        List<Face> shaped = new ArrayList<>(split.size());
        for (Face f : split) shaped.add(new Face(
                relax(f.a(), cells, nx, ny, nz, origin, size, corners),
                relax(f.b(), cells, nx, ny, nz, origin, size, corners),
                relax(f.c(), cells, nx, ny, nz, origin, size, corners),
                relax(f.d(), cells, nx, ny, nz, origin, size, corners), f.direction(), f.coverage(),
                new VertexLighting(cornerDepth(f.a(), opticalDepth, cells, nx, ny, nz, origin, size, lighting),
                        cornerDepth(f.b(), opticalDepth, cells, nx, ny, nz, origin, size, lighting),
                        cornerDepth(f.c(), opticalDepth, cells, nx, ny, nz, origin, size, lighting),
                        cornerDepth(f.d(), opticalDepth, cells, nx, ny, nz, origin, size, lighting))));
        return new Mesh(shaped, occupied, 0);
    }

    /**
     * Adapted from SFCR CloudData.buildMesh's top-down occupied-column thickness and
     * one-cell decay across air gaps (MIT, Rivmun 2023, v1.x 0f7e42a8ea350b6f177b33ec1511656a49ede07e).
     * Overhead computes it once from the already closed occupancy, in physical blocks;
     * no world probes, extra density sampling, ray marching or render-thread access.
     */
    private static float[] columnDepth(byte[] cells, int nx, int ny, int nz, double size) {
        float[] depth = new float[cells.length];
        for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
            double above = 0;
            for (int y = ny - 1; y >= 0; y--) {
                int i = index(x, y, z, nx, nz);
                if (cells[i] != 0) {
                    // Store the cell-center distance. cornerDepth evaluates it at the
                    // actual lattice height, so 32 blocks shade alike at 8/12/16-block LOD.
                    depth[i] = (float) (above + size * .5);
                    above = Math.min(MAX_OPTICAL_DEPTH + size, above + size);
                } else above = Math.max(0, above - size);
            }
        }
        return depth;
    }

    /** The same original lattice corner always receives the same averaged lighting. */
    private static double cornerDepth(Vec3d point, float[] opticalDepth, byte[] cells, int nx, int ny, int nz,
                                      Vec3d origin, double size, java.util.Map<Vec3d, Double> cache) {
        return cache.computeIfAbsent(point, key -> {
            int x = (int) Math.round((point.x() - origin.x()) / size);
            int y = (int) Math.round((point.y() - origin.y()) / size);
            int z = (int) Math.round((point.z() - origin.z()) / size);
            double total = 0;
            int count = 0;
            for (int oy = -1; oy <= 0; oy++) for (int oz = -1; oz <= 0; oz++) for (int ox = -1; ox <= 0; ox++) {
                int cx = x + ox, cy = y + oy, cz = z + oz;
                if (cx < 0 || cy < 0 || cz < 0 || cx >= nx || cy >= ny || cz >= nz) continue;
                int cell = index(cx, cy, cz, nx, nz);
                if (cells[cell] != 0) {
                    total += Math.clamp(opticalDepth[cell] + (cy + .5 - y) * size, 0, MAX_OPTICAL_DEPTH);
                    count++;
                }
            }
            return count == 0 ? 0 : total / count;
        });
    }

    /** Resolve the ambiguous diagonal occupancy around a lattice edge before shaping its corners. */
    private static void closeDiagonalContacts(byte[] cells, int nx, int ny, int nz) {
        for (int pass = 0; pass < 8; pass++) {
            boolean changed = false;
            for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
                int i = index(x, y, z, nx, nz);
                if (x + 1 < nx && y + 1 < ny) changed |= closeDiagonal(cells, i, i + 1, i + nx * nz, i + nx * nz + 1);
                if (x + 1 < nx && z + 1 < nz) changed |= closeDiagonal(cells, i, i + 1, i + nx, i + nx + 1);
                if (y + 1 < ny && z + 1 < nz) changed |= closeDiagonal(cells, i, i + nx, i + nx * nz, i + nx * nz + nx);
            }
            if (!changed) break;
        }
    }
    private static boolean closeDiagonal(byte[] cells, int a, int b, int c, int d) {
        boolean diagonal = cells[a] != 0 && cells[d] != 0 && cells[b] == 0 && cells[c] == 0
                || cells[b] != 0 && cells[c] != 0 && cells[a] == 0 && cells[d] == 0;
        if (diagonal) cells[a] = cells[b] = cells[c] = cells[d] = 1;
        return diagonal;
    }

    private static Vec3d relax(Vec3d point, byte[] cells, int nx, int ny, int nz, Vec3d origin,
                               double size, java.util.Map<Vec3d, Vec3d> cache) {
        return cache.computeIfAbsent(point, key -> {
            int x = (int) Math.round((point.x() - origin.x()) / size);
            int y = (int) Math.round((point.y() - origin.y()) / size);
            int z = (int) Math.round((point.z() - origin.z()) / size);
            double dx = 0, dy = 0, dz = 0;
            int count = 0;
            for (int oy = -1; oy <= 0; oy++) for (int oz = -1; oz <= 0; oz++) for (int ox = -1; ox <= 0; ox++) {
                int cx = x + ox, cy = y + oy, cz = z + oz;
                if (cx >= 0 && cy >= 0 && cz >= 0 && cx < nx && cy < ny && cz < nz
                        && cells[index(cx, cy, cz, nx, nz)] != 0) {
                    dx += ox + .5; dy += oy + .5; dz += oz + .5; count++;
                }
            }
            return count == 0 ? point : point.add(dx / count * size * .46,
                    dy / count * size * .46, dz / count * size * .46);
        });
    }

    private static List<Face> greedy(byte[] cells, int nx, int ny, int nz, Vec3d origin, double size, int budget) {
        return greedy(cells, nx, ny, nz, origin, size, budget, Integer.MAX_VALUE);
    }
    private static List<Face> greedy(byte[] cells, int nx, int ny, int nz, Vec3d origin, double size, int budget, int maxSpan) {
        int[] dims = {nx, ny, nz};
        List<Face> faces = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            int[] mask = new int[dims[u] * dims[v]], bands = new int[mask.length], p = new int[3];
            for (int slice = -1; slice < dims[axis]; slice++) {
                p[axis] = slice;
                for (int j = 0; j < dims[v]; j++) for (int i = 0; i < dims[u]; i++) {
                    p[u] = i; p[v] = j;
                    byte lower = slice >= 0 ? cells[index(p[0], p[1], p[2], nx, nz)] : 0;
                    p[axis]++;
                    byte upper = slice + 1 < dims[axis] ? cells[index(p[0], p[1], p[2], nx, nz)] : 0;
                    p[axis]--;
                    int material = lower != 0 && upper == 0 ? lower : lower == 0 && upper != 0 ? -upper : 0;
                    mask[j * dims[u] + i] = Integer.signum(material);
                    bands[j * dims[u] + i] = Math.abs(material);
                }
                for (int j = 0; j < dims[v]; j++) for (int i = 0; i < dims[u];) {
                    int material = mask[j * dims[u] + i];
                    if (material == 0) { i++; continue; }
                    int width = 1, height = 1;
                    while (width < maxSpan && i + width < dims[u] && mask[j * dims[u] + i + width] == material) width++;
                    outer: while (height < maxSpan && j + height < dims[v]) {
                        for (int k = 0; k < width; k++) if (mask[(j + height) * dims[u] + i + k] != material) break outer;
                        height++;
                    }
                    p[axis] = slice + 1; p[u] = i; p[v] = j;
                    Vec3d a = origin.add(p[0] * size, p[1] * size, p[2] * size);
                    Vec3d du = vector(u, width * size), dv = vector(v, height * size);
                    Vec3d b = a.add(du), c = b.add(dv), d = a.add(dv);
                    int totalBand = 0;
                    for (int h = 0; h < height; h++) for (int w = 0; w < width; w++) totalBand += bands[(j + h) * dims[u] + i + w];
                    double coverage = totalBand / (4.0 * width * height);
                    faces.add(material > 0 ? new Face(a, b, c, d, axis * 2 + 1, coverage)
                            : new Face(a, d, c, b, axis * 2, coverage));
                    if (faces.size() > budget) return faces;
                    for (int h = 0; h < height; h++) Arrays.fill(mask, (j + h) * dims[u] + i, (j + h) * dims[u] + i + width, 0);
                    i += width;
                }
            }
        }
        return faces;
    }
    private static Vec3d vector(int axis, double amount) {
        return new Vec3d(axis == 0 ? amount : 0, axis == 1 ? amount : 0, axis == 2 ? amount : 0);
    }
}
