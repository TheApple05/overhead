package dev.overhead.cloud;

import dev.overhead.scene.Vec3d;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Pure, double-coordinate cloud fields. No world, camera orientation, or server seed access. */
public final class CloudDensity {
    public static final double THRESHOLD = .38;
    /** A physical distance, so different voxel qualities shade the same cloud depth alike. */
    public static final double MAX_OPTICAL_DEPTH = 32;
    public record Layer(double height, double halfHeight, double scale, double velocityX,
                        double velocityZ, long salt) { }
    public record VertexLighting(double a, double b, double c, double d) {
        public static final VertexLighting CLEAR = new VertexLighting(0, 0, 0, 0);
    }
    public record Face(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int direction, double coverage,
                       VertexLighting lighting) {
        public Face(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int direction, double coverage) {
            this(a, b, c, d, direction, coverage, VertexLighting.CLEAR);
        }
    }
    public record Mesh(List<Face> faces, int occupiedCells, int discardedCells) {
        public Mesh { faces = List.copyOf(faces); }
    }
    private static final List<Layer> LAYERS = List.of(
            new Layer(224, 16, 128, .62, .16, 0x51AC1L),
            new Layer(274, 19, 180, -.23, .48, 0x92ED2L),
            new Layer(326, 11, 220, .31, -.37, 0xC7F53L));
    private CloudDensity() { }
    public static List<Layer> layers() { return LAYERS; }

    public static Vec3d velocity(Layer layer, Vec3d wind) {
        return new Vec3d(layer.velocityX + Math.clamp(wind.x(), -4, 4) * .25, 0,
                layer.velocityZ + Math.clamp(wind.z(), -4, 4) * .25);
    }

    /** A bounded smooth maximum; evaluating it before meshing joins overlapping cloud volumes. */
    public static double union(double a, double b) {
        a = Math.clamp(a, 0, 1); b = Math.clamp(b, 0, 1);
        double h = Math.max(.18 - Math.abs(a - b), 0) / .18;
        // Zero outside both fields must remain zero, otherwise empty sky becomes a thin fog.
        double support = Math.min(1, Math.min(a, b) * 8);
        return Math.min(1, Math.max(a, b) + h * h * .045 * support);
    }

    public static double sampleLayer(Vec3d position, Layer layer, Vec3d offset, double rain) {
        // Separate bounded banks leave real blue-sky gaps. A continuous thresholded noise sheet
        // tends to become a flat ceiling after voxel extraction, even if its outline is irregular.
        if (Math.abs(position.y() - layer.height) > layer.halfHeight * 1.55 + 5) return 0;
        double x = position.x() - offset.x(), z = position.z() - offset.z();
        long cellX = (long) Math.floor(x / layer.scale), cellZ = (long) Math.floor(z / layer.scale);
        double density = 0;
        for (long dz = -1; dz <= 1; dz++) for (long dx = -1; dx <= 1; dx++) {
            long ix = cellX + dx, iz = cellZ + dz;
            if (unit(ix, iz, layer.salt) > .76 + Math.clamp(rain, 0, 1) * .16) continue;
            double centerX = (ix + .5 + hash(ix, 1, iz, layer.salt) * .16) * layer.scale;
            double centerZ = (iz + .5 + hash(ix, 2, iz, layer.salt) * .16) * layer.scale;
            double px = x - centerX, pz = z - centerZ;
            if (Math.abs(px) > layer.scale * .54 || Math.abs(pz) > layer.scale * .46) continue;
            double rx = layer.scale * (.23 + unit(ix, iz, layer.salt + 11) * .075);
            double rz = layer.scale * (.19 + unit(ix, iz, layer.salt + 12) * .075);
            double ry = layer.halfHeight * (.85 + unit(ix, iz, layer.salt + 13) * .35);
            double py = position.y() - layer.height - hash(ix, 3, iz, layer.salt) * 4;
            double bank = ellipsoid(px + rx * .43, py + ry * .10, pz - rz * .10, rx * .86, ry * .83, rz);
            bank = union(bank, ellipsoid(px - rx * .41, py - ry * .16, pz + rz * .08, rx, ry, rz * .91));
            bank = union(bank, ellipsoid(px + rx * .03, py - ry * .49, pz + rz * .18, rx * .69, ry * .82, rz * .77));
            density = union(density, bank);
        }
        return density;
    }
    private static double unit(long x, long z, long salt) { return hash(x, 0, z, salt) * .5 + .5; }
    private static double ellipsoid(double x, double y, double z, double rx, double ry, double rz) {
        double radius = Math.sqrt(x * x / (rx * rx) + y * y / (ry * ry) + z * z / (rz * rz));
        return 1 - smooth(.45, 1, radius);
    }

    public static double sample(Vec3d position, Vec3d[] offsets, int layerCount, double rain) {
        double density = 0;
        for (int i = 0; i < Math.min(layerCount, LAYERS.size()); i++)
            density = union(density, sampleLayer(position, LAYERS.get(i), offsets[i], rain));
        return density;
    }

    static final int MAX_CACHED_BANKS_PER_LAYER = 128;

    /** Fixed inputs and bounded bank constants for one incremental density generation. */
    public static SamplingContext samplingContext(Vec3d[] offsets, int layerCount, double rain) {
        return new SamplingContext(offsets, layerCount, rain);
    }

    public static final class SamplingContext {
        private final Vec3d[] offsets;
        private final double rain;
        private final CachedLayer[] layers;
        private SamplingContext(Vec3d[] offsets, int layerCount, double rain) {
            this.offsets = offsets == null ? null : offsets.clone();
            this.rain = rain;
            layers = new CachedLayer[Math.max(0, Math.min(layerCount, LAYERS.size()))];
            for (int i = 0; i < layers.length; i++) layers[i] = new CachedLayer(LAYERS.get(i), rain);
        }
        public double sample(Vec3d position) {
            double density = 0;
            for (int i = 0; i < layers.length; i++)
                density = union(density, layers[i].sample(position, offsets[i], rain));
            return density;
        }
        /** Scalar positions avoid allocating a point for every cell in a density generation. */
        public double sample(double x, double y, double z) {
            double density = 0;
            for (int i = 0; i < layers.length; i++)
                density = union(density, layers[i].sample(x, y, z, offsets[i], rain));
            return density;
        }
        public int cachedBanks(int layer) { return layers[layer].banks.size(); }
        public long fallbackProbes() {
            long count = 0;
            for (CachedLayer layer : layers) count += layer.fallbackProbes;
            return count;
        }
    }

    private record Bank(boolean active, double centerX, double centerZ, double rx, double rz,
                        double ry, double verticalOffset) {
        private static final Bank ABSENT = new Bank(false, 0, 0, 0, 0, 0, 0);
    }

    /** A bijection over signed 32-bit cell coordinates; no probe keys or Long wrappers are allocated. */
    static long bankKey(int x, int z) { return (long) x << 32 ^ (z & 0xffffffffL); }

    private static final class CachedLayer {
        private final Layer layer;
        private final double threshold;
        private final Long2ObjectOpenHashMap<Bank> banks = new Long2ObjectOpenHashMap<>(64);
        private long fallbackProbes;
        private CachedLayer(Layer layer, double rain) {
            this.layer = layer;
            threshold = .76 + Math.clamp(rain, 0, 1) * .16;
        }
        private double sample(Vec3d position, Vec3d offset, double rain) {
            return sample(position.x(), position.y(), position.z(), offset, rain);
        }
        private double sample(double positionX, double positionY, double positionZ, Vec3d offset, double rain) {
            if (Math.abs(positionY - layer.height) > layer.halfHeight * 1.55 + 5) return 0;
            double x = positionX - offset.x(), z = positionZ - offset.z();
            long cellX = (long) Math.floor(x / layer.scale), cellZ = (long) Math.floor(z / layer.scale);
            // All nine neighbors must fit the primitive key. The legacy long-coordinate
            // implementation retains its original overflow/nonfinite behavior outside it.
            if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(positionY)
                    || cellX <= Integer.MIN_VALUE || cellX >= Integer.MAX_VALUE
                    || cellZ <= Integer.MIN_VALUE || cellZ >= Integer.MAX_VALUE) {
                fallbackProbes++;
                return sampleLayer(new Vec3d(positionX, positionY, positionZ), layer, offset, rain);
            }
            double density = 0;
            for (long dz = -1; dz <= 1; dz++) for (long dx = -1; dx <= 1; dx++) {
                long ix = cellX + dx, iz = cellZ + dz;
                long key = bankKey((int) ix, (int) iz);
                Bank bank = banks.get(key);
                if (bank == null) {
                    if (banks.size() == MAX_CACHED_BANKS_PER_LAYER) {
                        // A fixed cache never grows or allocates uncached bank objects per probe.
                        fallbackProbes++;
                        return sampleLayer(new Vec3d(positionX, positionY, positionZ), layer, offset, rain);
                    }
                    bank = bank(ix, iz); banks.put(key, bank);
                }
                if (!bank.active) continue;
                double px = x - bank.centerX, pz = z - bank.centerZ;
                if (Math.abs(px) > layer.scale * .54 || Math.abs(pz) > layer.scale * .46) continue;
                double rx = bank.rx, rz = bank.rz, ry = bank.ry;
                // Preserve the two successive subtractions, not height+offset regrouping.
                double py = positionY - layer.height - bank.verticalOffset;
                double value = ellipsoid(px + rx * .43, py + ry * .10, pz - rz * .10, rx * .86, ry * .83, rz);
                value = union(value, ellipsoid(px - rx * .41, py - ry * .16, pz + rz * .08, rx, ry, rz * .91));
                value = union(value, ellipsoid(px + rx * .03, py - ry * .49, pz + rz * .18, rx * .69, ry * .82, rz * .77));
                density = union(density, value);
            }
            return density;
        }
        private Bank bank(long ix, long iz) {
            if (unit(ix, iz, layer.salt) > threshold) return Bank.ABSENT;
            double centerX = (ix + .5 + hash(ix, 1, iz, layer.salt) * .16) * layer.scale;
            double centerZ = (iz + .5 + hash(ix, 2, iz, layer.salt) * .16) * layer.scale;
            double rx = layer.scale * (.23 + unit(ix, iz, layer.salt + 11) * .075);
            double rz = layer.scale * (.19 + unit(ix, iz, layer.salt + 12) * .075);
            double ry = layer.halfHeight * (.85 + unit(ix, iz, layer.salt + 13) * .35);
            double verticalOffset = hash(ix, 3, iz, layer.salt) * 4;
            return new Bank(true, centerX, centerZ, rx, rz, ry, verticalOffset);
        }
    }

    /** Fixed overlapping ellipsoids for visual QA; their anchor is captured once by CloudLayers.preview. */
    public static double preview(Vec3d p, Vec3d anchor) {
        double a = ellipsoid(p, anchor.add(-27, 0, 0), 63, 22, 43);
        double b = ellipsoid(p, anchor.add(28, 5, -7), 61, 27, 48);
        double c = ellipsoid(p, anchor.add(2, 44, -39), 76, 22, 49);
        return union(union(a, b), c);
    }

    private static double ellipsoid(Vec3d p, Vec3d center, double rx, double ry, double rz) {
        Vec3d q = p.subtract(center);
        double r = Math.sqrt(q.x() * q.x() / (rx * rx) + q.y() * q.y() / (ry * ry) + q.z() * q.z() / (rz * rz));
        return 1 - smooth(.55, 1, r);
    }

    private static double smooth(double lo, double hi, double value) {
        double t = Math.clamp((value - lo) / (hi - lo), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Original coherent value noise: all cell selection/interpolation retains double precision. */
    public static double noise(double x, double y, double z, long salt) {
        long ix = (long) Math.floor(x), iy = (long) Math.floor(y), iz = (long) Math.floor(z);
        double fx = fade(x - ix), fy = fade(y - iy), fz = fade(z - iz);
        double x00 = lerp(hash(ix, iy, iz, salt), hash(ix + 1, iy, iz, salt), fx);
        double x01 = lerp(hash(ix, iy, iz + 1, salt), hash(ix + 1, iy, iz + 1, salt), fx);
        double x10 = lerp(hash(ix, iy + 1, iz, salt), hash(ix + 1, iy + 1, iz, salt), fx);
        double x11 = lerp(hash(ix, iy + 1, iz + 1, salt), hash(ix + 1, iy + 1, iz + 1, salt), fx);
        return lerp(lerp(x00, x10, fy), lerp(x01, x11, fy), fz);
    }
    private static double fade(double t) { return t * t * t * (t * (t * 6 - 15) + 10); }
    private static double lerp(double a, double b, double t) { return a + (b - a) * t; }
    private static double hash(long x, long y, long z, long salt) {
        long h = x * 0x632BE59BD9B4E019L ^ y * 0x9E3779B97F4A7C15L ^ z * 0xC6BC279692B5CC83L ^ salt;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return ((h ^ h >>> 31) >>> 11) * 0x1.0p-52 - 1;
    }

    /** Sky colors are already lit; callers must not apply the general scenery day dimming again. */
    public static int color(int direction, double coverage, double dayFraction, double rain, Vec3d position) {
        return color(direction, coverage, colorContext(dayFraction, rain), position);
    }

    /** Immutable lighting constants for one publication; each face retains its own texture and direction. */
    record ColorContext(double red, double green, double blue, double warmRed, double warmGreen,
                        double warmBlue, double storm) { }

    static ColorContext colorContext(double dayFraction, double rain) {
        double solar = Math.sin(dayFraction * Math.PI * 2);
        double daylight = smooth(-.18, .38, solar);
        double horizon = 1 - smooth(.04, .30, Math.abs(solar));
        double warmth = horizon * (solar > -.18 ? 1 : 0);
        return new ColorContext(lerp(.24, .99, daylight), lerp(.31, .985, daylight), lerp(.45, 1, daylight),
                warmth * .12, warmth * .09, warmth * .24, 1 - Math.clamp(rain, 0, 1) * .18);
    }

    static int color(int direction, double coverage, ColorContext context, Vec3d position) {
        double face = switch (direction) { case 3 -> 1; case 2 -> .80; case 0, 5 -> .94; default -> .88; };
        double texture = .965 + noise(position.x() / 23, position.y() / 11, position.z() / 23, 0xC104DL) * .035;
        double light = face * texture * context.storm;
        double r = context.red * light + context.warmRed;
        double g = context.green * light - context.warmGreen;
        double b = context.blue * light - context.warmBlue;
        // Opaque exteriors hide the far-side faces: cloud bodies must never look like stacked glass.
        int alpha = 255;
        return alpha << 24 | channel(r) << 16 | channel(g) << 8 | channel(b);
    }
    private static int channel(double value) { return (int) Math.round(Math.clamp(value, 0, 1) * 255); }

    /**
     * Narrow adaptation of SFCR's thickness-based face dimming in Renderer.rebuildCloudMesh,
     * copyright (c) 2023 Rivmun, MIT; v1.x revision 0f7e42a8ea350b6f177b33ec1511656a49ede07e.
     * Its (255 - cellThickness * 8) / 255 multiplier is expressed here in world blocks at
     * an eight-block reference voxel, with a gentle 32-block cap. Alpha remains unchanged.
     * See META-INF/licenses/sfcr.txt and sfcr-lighting-notice.txt.
     */
    public static int shadeByThickness(int argb, double worldDepth) {
        double depth = Double.isFinite(worldDepth) ? Math.clamp(worldDepth, 0, MAX_OPTICAL_DEPTH) : 0;
        double shade = (255 - depth) / 255;
        return argb & 0xff000000 | (int) Math.round((argb >> 16 & 255) * shade) << 16
                | (int) Math.round((argb >> 8 & 255) * shade) << 8 | (int) Math.round((argb & 255) * shade);
    }

    public static int index(int x, int y, int z, int nx, int nz) { return (y * nz + z) * nx + x; }

    /**
     * Narrow adaptation of SFCR Renderer.tryBuildCell's six-neighbor occupancy boundary extraction.
     * Copyright (c) 2023 Rivmun, MIT; upstream revision 4c5e36938c3fa2b4977c6ec36e6ba8debe399dde.
     * Overhead adds greedy rectangle merging, density-edge bands and a complete-surface budget fallback.
     * See META-INF/licenses/sfcr.txt. No upstream world access or rendering code is included.
     */
    public static Mesh mesh(float[] density, int nx, int ny, int nz, Vec3d origin, double size, int maxQuads) {
        if (nx <= 0 || ny <= 0 || nz <= 0 || density.length != nx * ny * nz || maxQuads < 6
                || !origin.isFinite() || !Double.isFinite(size) || size <= 0)
            throw new IllegalArgumentException("Invalid cloud mesh bounds");
        byte[] cells = new byte[density.length];
        int occupied = 0;
        for (int i = 0; i < cells.length; i++) if (density[i] > THRESHOLD) {
            cells[i] = (byte) (1 + Math.min(3, (int) ((density[i] - THRESHOLD) * 9)));
            occupied++;
        }
        List<Face> faces = greedy(cells, nx, ny, nz, origin, size, maxQuads);
        if (faces.size() <= maxQuads) return new Mesh(faces, occupied, 0);
        // Never truncate faces (which leaves open volumes). Rebuild a complete smaller occupancy mesh.
        // A retained cell contributes at most six faces, so this fallback has a mathematical hard cap.
        Integer[] priorities = new Integer[occupied];
        for (int i = 0, n = 0; i < cells.length; i++) if (cells[i] != 0) priorities[n++] = i;
        Arrays.sort(priorities, Comparator.<Integer>comparingDouble(i -> density[i]).reversed().thenComparingInt(i -> i));
        int retain = Math.min(occupied, maxQuads / 6);
        byte[] bounded = new byte[cells.length];
        for (int i = 0; i < retain; i++) bounded[priorities[i]] = cells[priorities[i]];
        return new Mesh(greedy(bounded, nx, ny, nz, origin, size, maxQuads), retain, occupied - retain);
    }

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
        if (integralGrid(nx, ny, nz, origin, size))
            return integralMesh(density, cells, nx, ny, nz, origin, size, maxQuads, occupied);
        // Unit quads are deliberate. Moving only a merged rectangle's corners leaves its adjacent
        // unit-edge vertices off that edge, exposing holes and the far-side faces of an opaque puff.
        List<Face> split = unitFaces(cells, nx, ny, nz, origin, size, maxQuads);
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
        float[] opticalDepth = columnDepth(cells, nx, ny, nz, size);
        java.util.Map<Vec3d, CornerData> corners = new java.util.HashMap<>();
        List<Face> shaped = new ArrayList<>(split.size());
        for (Face f : split) {
            CornerData a = cornerData(f.a(), opticalDepth, cells, nx, ny, nz, origin, size, corners);
            CornerData b = cornerData(f.b(), opticalDepth, cells, nx, ny, nz, origin, size, corners);
            CornerData c = cornerData(f.c(), opticalDepth, cells, nx, ny, nz, origin, size, corners);
            CornerData d = cornerData(f.d(), opticalDepth, cells, nx, ny, nz, origin, size, corners);
            shaped.add(new Face(a.position, b.position, c.position, d.position, f.direction(), f.coverage(),
                    new VertexLighting(a.depth, b.depth, c.depth, d.depth)));
        }
        return new Mesh(shaped, occupied, 0);
    }

    /**
     * The native 8/12/16-block grids and their coarsened generations use exact integer lattice points.
     * Every product, sum and difference below is bounded far inside 2^53, so direct lattice indices
     * preserve both the old successive point additions and round((point-origin)/size) results.
     * Fractional, signed-zero, unusually large and oversized grids retain the original path above.
     */
    private static boolean integralGrid(int nx, int ny, int nz, Vec3d origin, double size) {
        if (nx <= 0 || ny <= 0 || nz <= 0 || nx > 64 || ny > 64 || nz > 64
                || size <= 0 || size != Math.rint(size) || size > 66_000_000)
            return false;
        long cells = (long) nx * ny * nz, corners = (long) (nx + 1) * (ny + 1) * (nz + 1);
        if (cells > 262_144 || corners > 274_625) return false;
        return integralAxis(origin.x(), nx, size) && integralAxis(origin.y(), ny, size)
                && integralAxis(origin.z(), nz, size);
    }

    private static boolean integralAxis(double origin, int count, double size) {
        if (origin != Math.rint(origin) || Double.doubleToRawLongBits(origin) == Long.MIN_VALUE
                || Math.abs(origin) > 33_000_000) return false;
        return Math.abs(origin + count * size) <= 33_000_000;
    }

    /** Tick-owned temporary topology; only immutable final faces/corners escape this method. */
    private static Mesh integralMesh(float[] density, byte[] cells, int nx, int ny, int nz, Vec3d origin,
                                     double size, int maxQuads, int occupied) {
        if (occupied == 0) return new Mesh(List.of(), 0, 0);
        UnitDescriptors split = unitDescriptors(cells, nx, ny, nz, maxQuads, occupied);
        if (split.count > maxQuads) {
            // Keep the generic whole-field coarsening order and float Math.max behavior exactly.
            int cx = (nx + 1) / 2, cy = (ny + 1) / 2, cz = (nz + 1) / 2;
            float[] coarse = new float[cx * cy * cz];
            for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) {
                int target = index(x / 2, y / 2, z / 2, cx, cz);
                coarse[target] = Math.max(coarse[target], density[index(x, y, z, nx, nz)]);
            }
            return shapedMesh(coarse, cx, cy, cz, origin, size * 2, maxQuads);
        }
        float[] opticalDepth = columnDepth(cells, nx, ny, nz, size);
        int cornerX = nx + 1, cornerZ = nz + 1;
        CornerCache corners = new CornerCache(cornerX * (ny + 1) * cornerZ, split.count);
        List<Face> shaped = new ArrayList<>(split.count);
        for (int face = 0; face < split.count; face++) {
            int encoded = split.faces[face], aIndex = encoded >>> 3, direction = encoded & 7;
            int axis = direction / 2, u = (axis + 1) % 3, v = (axis + 2) % 3;
            int du = u == 0 ? 1 : u == 1 ? cornerX * cornerZ : cornerX;
            int dv = v == 0 ? 1 : v == 1 ? cornerX * cornerZ : cornerX;
            boolean positive = (direction & 1) != 0;
            // Negative faces visit a,d,c,b just like the original Face constructor/winding.
            CornerData a = integralCorner(aIndex, opticalDepth, cells, nx, ny, nz, origin, size, corners);
            CornerData b = integralCorner(aIndex + (positive ? du : dv), opticalDepth, cells, nx, ny, nz, origin, size, corners);
            CornerData c = integralCorner(aIndex + du + dv, opticalDepth, cells, nx, ny, nz, origin, size, corners);
            CornerData d = integralCorner(aIndex + (positive ? dv : du), opticalDepth, cells, nx, ny, nz, origin, size, corners);
            shaped.add(new Face(a.position, b.position, c.position, d.position, direction, .25,
                    new VertexLighting(a.depth, b.depth, c.depth, d.depth)));
        }
        return new Mesh(shaped, occupied, 0);
    }

    private record UnitDescriptors(int[] faces, int count) { }

    /** A sparse field must not allocate a dense corner table for its entire extraction grid. */
    private static final class CornerCache {
        private final CornerData[] dense;
        private final Int2ObjectOpenHashMap<CornerData> sparse;
        CornerCache(int cornerCount, int faceCount) {
            if (cornerCount <= 16L * faceCount) {
                dense = new CornerData[cornerCount]; sparse = null;
            } else {
                dense = null;
                sparse = new Int2ObjectOpenHashMap<>((int) Math.min(cornerCount, 4L * faceCount));
            }
        }
        CornerData get(int key) { return dense != null ? dense[key] : sparse.get(key); }
        void put(int key, CornerData value) {
            if (dense != null) dense[key] = value;
            else sparse.put(key, value);
        }
    }

    /** Same axis/slice/j/i scan and cap+1 decision; each entry stores only lattice a and direction. */
    private static UnitDescriptors unitDescriptors(byte[] cells, int nx, int ny, int nz, int budget, int occupied) {
        int maximum = (int) Math.min((long) budget + 1, 6L * occupied);
        int[] faces = new int[Math.min(maximum, 1024)];
        int[] dims = {nx, ny, nz}, p = new int[3];
        int count = 0, cornerX = nx + 1, cornerZ = nz + 1;
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            for (int slice = -1; slice < dims[axis]; slice++) {
                for (int j = 0; j < dims[v]; j++) for (int i = 0; i < dims[u]; i++) {
                    p[axis] = slice; p[u] = i; p[v] = j;
                    byte lower = slice >= 0 ? cells[index(p[0], p[1], p[2], nx, nz)] : 0;
                    p[axis]++;
                    byte upper = slice + 1 < dims[axis] ? cells[index(p[0], p[1], p[2], nx, nz)] : 0;
                    int material = lower != 0 && upper == 0 ? lower : lower == 0 && upper != 0 ? -upper : 0;
                    if (material == 0) continue;
                    int corner = (p[1] * cornerZ + p[2]) * cornerX + p[0];
                    if (count == faces.length) faces = Arrays.copyOf(faces, descriptorCapacity(faces.length, maximum));
                    faces[count++] = (corner << 3) | (axis * 2 + (material > 0 ? 1 : 0));
                    if (count > budget) return new UnitDescriptors(faces, count);
                }
            }
        }
        return new UnitDescriptors(faces, count);
    }

    private static int descriptorCapacity(int current, int maximum) {
        return (int) Math.min(maximum, Math.max((long) current + 1, 2L * current));
    }

    /** Same ordered eight-neighbor deformation/thickness sums, with a bounded generation-local key. */
    private static CornerData integralCorner(int key, float[] opticalDepth, byte[] cells, int nx, int ny, int nz,
                                             Vec3d origin, double size, CornerCache cache) {
        CornerData cached = cache.get(key);
        if (cached != null) return cached;
        int x = key % (nx + 1), y = key / ((nx + 1) * (nz + 1)), z = key / (nx + 1) % (nz + 1);
        double px = origin.x() + x * size, py = origin.y() + y * size, pz = origin.z() + z * size;
        double dx = 0, dy = 0, dz = 0, total = 0;
        int count = 0;
        for (int oy = -1; oy <= 0; oy++) for (int oz = -1; oz <= 0; oz++) for (int ox = -1; ox <= 0; ox++) {
            int cx = x + ox, cy = y + oy, cz = z + oz;
            if (cx < 0 || cy < 0 || cz < 0 || cx >= nx || cy >= ny || cz >= nz) continue;
            int cell = index(cx, cy, cz, nx, nz);
            if (cells[cell] != 0) {
                dx += ox + .5; dy += oy + .5; dz += oz + .5;
                total += Math.clamp(opticalDepth[cell] + (cy + .5 - y) * size, 0, MAX_OPTICAL_DEPTH);
                count++;
            }
        }
        Vec3d position = count == 0 ? new Vec3d(px, py, pz) : new Vec3d(px + dx / count * size * .46,
                py + dy / count * size * .46, pz + dz / count * size * .46);
        CornerData result = new CornerData(position, count == 0 ? 0 : total / count);
        cache.put(key, result);
        return result;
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
                    // Store the cell-center distance. cornerData evaluates it at the
                    // actual lattice height, so 32 blocks shade alike at 8/12/16-block LOD.
                    depth[i] = (float) (above + size * .5);
                    above = Math.min(MAX_OPTICAL_DEPTH + size, above + size);
                } else above = Math.max(0, above - size);
            }
        }
        return depth;
    }

    private record CornerData(Vec3d position, double depth) { }

    /** Position and lighting share one generation-local lookup and the same eight neighbors. */
    private static CornerData cornerData(Vec3d point, float[] opticalDepth, byte[] cells, int nx, int ny, int nz,
                                         Vec3d origin, double size, java.util.Map<Vec3d, CornerData> cache) {
        CornerData cached = cache.get(point);
        if (cached != null) return cached;
        int x = (int) Math.round((point.x() - origin.x()) / size);
        int y = (int) Math.round((point.y() - origin.y()) / size);
        int z = (int) Math.round((point.z() - origin.z()) / size);
        double dx = 0, dy = 0, dz = 0, total = 0;
        int count = 0;
        // Keep each sum's original oy/oz/ox order and arithmetic for exact mesh equivalence.
        for (int oy = -1; oy <= 0; oy++) for (int oz = -1; oz <= 0; oz++) for (int ox = -1; ox <= 0; ox++) {
            int cx = x + ox, cy = y + oy, cz = z + oz;
            if (cx < 0 || cy < 0 || cz < 0 || cx >= nx || cy >= ny || cz >= nz) continue;
            int cell = index(cx, cy, cz, nx, nz);
            if (cells[cell] != 0) {
                dx += ox + .5; dy += oy + .5; dz += oz + .5;
                total += Math.clamp(opticalDepth[cell] + (cy + .5 - y) * size, 0, MAX_OPTICAL_DEPTH);
                count++;
            }
        }
        Vec3d position = count == 0 ? point : point.add(dx / count * size * .46,
                dy / count * size * .46, dz / count * size * .46);
        CornerData result = new CornerData(position, count == 0 ? 0 : total / count);
        cache.put(point, result);
        return result;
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

    /** The maxSpan=1 path needs neither slice masks nor rectangle merging/clearing. */
    private static List<Face> unitFaces(byte[] cells, int nx, int ny, int nz, Vec3d origin, double size, int budget) {
        int[] dims = {nx, ny, nz}, p = new int[3];
        List<Face> faces = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            double duX = u == 0 ? size : 0, duY = u == 1 ? size : 0, duZ = u == 2 ? size : 0;
            double dvX = v == 0 ? size : 0, dvY = v == 1 ? size : 0, dvZ = v == 2 ? size : 0;
            // Preserve the old axis/slice/j/i face order and both empty boundary slices.
            for (int slice = -1; slice < dims[axis]; slice++) {
                for (int j = 0; j < dims[v]; j++) for (int i = 0; i < dims[u]; i++) {
                    p[axis] = slice; p[u] = i; p[v] = j;
                    byte lower = slice >= 0 ? cells[index(p[0], p[1], p[2], nx, nz)] : 0;
                    p[axis]++;
                    byte upper = slice + 1 < dims[axis] ? cells[index(p[0], p[1], p[2], nx, nz)] : 0;
                    int material = lower != 0 && upper == 0 ? lower : lower == 0 && upper != 0 ? -upper : 0;
                    if (material == 0) continue;
                    Vec3d a = origin.add(p[0] * size, p[1] * size, p[2] * size);
                    // Keep the successive additions, including zero components, exactly as
                    // a.add(du), b.add(dv), a.add(dv), without temporary direction vectors.
                    Vec3d b = a.add(duX, duY, duZ), c = b.add(dvX, dvY, dvZ), d = a.add(dvX, dvY, dvZ);
                    double coverage = Math.abs(material) / 4.0;
                    faces.add(material > 0 ? new Face(a, b, c, d, axis * 2 + 1, coverage)
                            : new Face(a, d, c, b, axis * 2, coverage));
                    if (faces.size() > budget) return faces;
                }
            }
        }
        return faces;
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
