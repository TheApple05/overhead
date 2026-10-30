package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.render.ShaderMaterialRoles;
import dev.overhead.scene.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Original, articulated aquatic silhouettes. This class only builds world-space meshes:
 * callers own visibility, the water-volume checks, distance LOD and the shared quad budget.
 * No camera, world, entity, shader or lighting API is used here.
 */
public final class OceanWildlifeGeometry {
    private static final double TAU = Math.PI * 2;
    private static final ShaderTopology FISH_DETAILED = new ShaderTopology(
            ShaderMaterialRoles.layout(28, span(0,21,ShaderMaterialRoles.Role.LIT_BODY),span(21,2,ShaderMaterialRoles.Role.ORGANISM_CORE),
                    span(23,1,ShaderMaterialRoles.Role.LIT_BODY),span(24,2,ShaderMaterialRoles.Role.ORGANISM_CORE),span(26,2,ShaderMaterialRoles.Role.SOFT_HALO)),
            materials(14,AmbientQuad.Material.FISH,6,AmbientQuad.Material.FIN,1,AmbientQuad.Material.PLAIN,
                    2,AmbientQuad.Material.GLOW,1,AmbientQuad.Material.PLAIN,4,AmbientQuad.Material.GLOW));
    private static final ShaderTopology FISH_REDUCED = new ShaderTopology(
            ShaderMaterialRoles.layout(12, span(0,8,ShaderMaterialRoles.Role.LIT_BODY), span(8,1,ShaderMaterialRoles.Role.ORGANISM_CORE),
                    span(9,1,ShaderMaterialRoles.Role.LIT_BODY), span(10,1,ShaderMaterialRoles.Role.ORGANISM_CORE), span(11,1,ShaderMaterialRoles.Role.SOFT_HALO)),
            materials(4,AmbientQuad.Material.FISH,4,AmbientQuad.Material.FIN,1,AmbientQuad.Material.GLOW,
                    1,AmbientQuad.Material.FIN,2,AmbientQuad.Material.GLOW));
    private static final ShaderTopology JELLY_DETAILED = new ShaderTopology(
            ShaderMaterialRoles.layout(48, span(0,22,ShaderMaterialRoles.Role.LIT_BODY),
                    span(22,24,ShaderMaterialRoles.Role.ORGANISM_CORE), span(46,2,ShaderMaterialRoles.Role.SOFT_HALO)),
            materials(22,AmbientQuad.Material.JELLY,4,AmbientQuad.Material.GLOW,
                    3,AmbientQuad.Material.JELLY,1,AmbientQuad.Material.GLOW,3,AmbientQuad.Material.JELLY,1,AmbientQuad.Material.GLOW,
                    3,AmbientQuad.Material.JELLY,1,AmbientQuad.Material.GLOW,3,AmbientQuad.Material.JELLY,1,AmbientQuad.Material.GLOW,
                    4,AmbientQuad.Material.JELLY,2,AmbientQuad.Material.GLOW));
    private static final ShaderTopology JELLY_REDUCED = new ShaderTopology(
            ShaderMaterialRoles.layout(12, span(0,6,ShaderMaterialRoles.Role.LIT_BODY),
                    span(6,4,ShaderMaterialRoles.Role.ORGANISM_CORE), span(10,2,ShaderMaterialRoles.Role.SOFT_HALO)),
            materials(9,AmbientQuad.Material.JELLY,3,AmbientQuad.Material.GLOW));
    private OceanWildlifeGeometry() { }

    /** Kind and selected LOD come from the producer; count/material checks only guard topology drift. */
    public static ShaderMaterialRoles.Layout shaderRoleLayout(boolean jelly, boolean detailed, List<AmbientQuad> mesh) {
        ShaderTopology topology = jelly ? (detailed ? JELLY_DETAILED : JELLY_REDUCED)
                : (detailed ? FISH_DETAILED : FISH_REDUCED);
        return ShaderMaterialRoles.matchesMaterials(mesh, topology.materials) ? topology.layout : ShaderMaterialRoles.Layout.LEGACY;
    }
    private record ShaderTopology(ShaderMaterialRoles.Layout layout, AmbientQuad.Material[] materials) { }
    private static ShaderMaterialRoles.Span span(int first,int count,ShaderMaterialRoles.Role role) {
        return new ShaderMaterialRoles.Span(first,count,role);
    }
    /** Static topology declarations only; no per-animal role array is constructed. */
    private static AmbientQuad.Material[] materials(Object... runs) {
        int count=0;
        for(int i=0;i<runs.length;i+=2)count+=(Integer)runs[i];
        AmbientQuad.Material[] result=new AmbientQuad.Material[count];int at=0;
        for(int i=0;i<runs.length;i+=2) {
            int length=(Integer)runs[i];java.util.Arrays.fill(result,at,at+length,(AmbientQuad.Material)runs[i+1]);at+=length;
        }
        return result;
    }

    /** Conservative vertex radii, including the attached soft glow. */
    public static double radius(boolean jelly, double size) { return (jelly ? .48 : .40) * size; }
    public static int maxQuads(boolean jelly, boolean detailed) {
        return detailed ? (jelly ? 48 : 28) : 12;
    }

    public static List<AmbientQuad> mesh(Vec3d center, double yaw, double size, double phase,
                                         boolean jelly, int rgb, int alpha) {
        return mesh(center, yaw, size, phase, jelly, rgb, alpha, true);
    }

    /** The reduced silhouette retains the same orientation, scale and glow palette. */
    public static List<AmbientQuad> mesh(Vec3d center, double yaw, double size, double phase,
                                         boolean jelly, int rgb, int alpha, boolean detailed) {
        if (center == null || !center.isFinite() || !Double.isFinite(yaw)
                || !Double.isFinite(phase) || !Double.isFinite(size) || size <= 0) return List.of();
        alpha = Math.clamp(alpha, 0, 255);
        ArrayList<AmbientQuad> out = new ArrayList<>(maxQuads(jelly, detailed));
        Frame frame = new Frame(center, yaw, size, phase);
        if (jelly) jelly(out, frame, rgb, alpha, detailed);
        else fish(out, frame, rgb, alpha, detailed);
        return List.copyOf(out);
    }

    /**
     * Provisional interpolation for consecutive, matching topology. Water validation
     * still decides whether these previous endpoints may reach a published snapshot.
     * The historical mesh methods above continue to construct current-only faces.
     */
    static List<AmbientQuad> mesh(Vec3d center, double yaw, double size, double phase,
                                 boolean jelly, int rgb, int alpha, boolean detailed,
                                 List<AmbientQuad> previous) {
        if (previous == null || previous.size() != maxQuads(jelly, detailed))
            return mesh(center, yaw, size, phase, jelly, rgb, alpha, detailed);
        if (center == null || !center.isFinite() || !Double.isFinite(yaw)
                || !Double.isFinite(phase) || !Double.isFinite(size) || size <= 0) return List.of();
        alpha = Math.clamp(alpha, 0, 255);
        var out = new PreviousFaces(maxQuads(jelly, detailed), previous);
        Frame frame = new Frame(center, yaw, size, phase);
        if (jelly) jelly(out, frame, rgb, alpha, detailed);
        else fish(out, frame, rgb, alpha, detailed);
        return List.copyOf(out);
    }

    /** Only a failed swept check needs a second set of current-only face records. */
    static List<AmbientQuad> withoutPrevious(List<AmbientQuad> mesh) {
        boolean moving = false;
        for (AmbientQuad quad : mesh) if (quad.previous() != null) { moving = true; break; }
        if (!moving) return mesh;
        var out = new ArrayList<AmbientQuad>(mesh.size());
        for (AmbientQuad quad : mesh) out.add(quad.previous() == null ? quad : new AmbientQuad(
                quad.a(), quad.b(), quad.c(), quad.d(), quad.argb(), quad.emissive(), quad.afterTerrain(),
                quad.material(), null, quad.vertexColors(), quad.frame(), quad.uvRect()));
        return List.copyOf(out);
    }

    /** Construction-only owner; immutable output retains corners, never this list or an old face. */
    private static final class PreviousFaces extends ArrayList<AmbientQuad> {
        private final List<AmbientQuad> previous;
        PreviousFaces(int capacity, List<AmbientQuad> previous) {
            super(capacity); this.previous = previous;
        }
        AmbientQuad.Previous endpoint() {
            AmbientQuad face = previous.get(size());
            return face == null ? null : new AmbientQuad.Previous(face.a(), face.b(), face.c(), face.d());
        }
    }

    /** Exact bounds are useful for water validation and diagnostics; empty meshes return null. */
    public static Bounds bounds(List<AmbientQuad> mesh) {
        if (mesh.isEmpty()) return null;
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (AmbientQuad quad : mesh) {
            Vec3d a = Objects.requireNonNull(quad.a()), b = Objects.requireNonNull(quad.b());
            Vec3d c = Objects.requireNonNull(quad.c()), d = Objects.requireNonNull(quad.d());
            minX = Math.min(Math.min(Math.min(Math.min(minX, a.x()), b.x()), c.x()), d.x());
            minY = Math.min(Math.min(Math.min(Math.min(minY, a.y()), b.y()), c.y()), d.y());
            minZ = Math.min(Math.min(Math.min(Math.min(minZ, a.z()), b.z()), c.z()), d.z());
            maxX = Math.max(Math.max(Math.max(Math.max(maxX, a.x()), b.x()), c.x()), d.x());
            maxY = Math.max(Math.max(Math.max(Math.max(maxY, a.y()), b.y()), c.y()), d.y());
            maxZ = Math.max(Math.max(Math.max(Math.max(maxZ, a.z()), b.z()), c.z()), d.z());
        }
        return new Bounds(new Vec3d(minX, minY, minZ), new Vec3d(maxX, maxY, maxZ));
    }

    public record Bounds(Vec3d min, Vec3d max) {
        public boolean contains(Vec3d point) {
            return point.x() >= min.x() && point.x() <= max.x()
                    && point.y() >= min.y() && point.y() <= max.y()
                    && point.z() >= min.z() && point.z() <= max.z();
        }
    }

    private record Frame(Vec3d center, double yaw, double size, double phase, double cosine, double sine) {
        Frame(Vec3d center, double yaw, double size, double phase) {
            this(center, yaw, size, phase, Math.cos(yaw), Math.sin(yaw));
        }
        Vec3d point(double along, double up, double side) {
            return center.add((cosine * along - sine * side) * size,
                    up * size, (sine * along + cosine * side) * size);
        }
        Vec3d swimming(double along, double up, double side) {
            // A traveling body wave grows toward the tail rather than translating the whole fish.
            double rear = Math.clamp((-along + .03) / .38, 0, 1);
            return point(along, up, side + Math.sin(phase - along * 9) * .037 * rear * rear);
        }
    }

    private static void fish(List<AmbientQuad> out, Frame f, int rgb, int alpha, boolean detailed) {
        if (!detailed) { distantFish(out, f, rgb, alpha); return; }
        double[] along = {.245, .09, -.13, -.235};
        double[] height = {.022, .083, .057, .018};
        double[] width = {.018, .066, .047, .015};
        Vec3d[][] rings = new Vec3d[4][4];
        for (int r = 0; r < rings.length; r++) {
            rings[r][0] = f.swimming(along[r], height[r], 0);
            rings[r][1] = f.swimming(along[r], 0, width[r]);
            rings[r][2] = f.swimming(along[r], -height[r] * .8, 0);
            rings[r][3] = f.swimming(along[r], 0, -width[r]);
        }
        // Four diamond rings and two end caps form one closed, tapered solid body.
        for (int r = 0; r < 3; r++) for (int side = 0; side < 4; side++) {
            int next = (side + 1) % 4;
            int color = mix(rgb, side < 2 ? 0x173771 : 0xd9ffff, side < 2 ? .22 : .19);
            add(out, rings[r][side], rings[r + 1][side], rings[r + 1][next], rings[r][next],
                    tint(color, alpha), AmbientQuad.Material.FISH);
        }
        add(out, rings[0][0], rings[0][1], rings[0][2], rings[0][3], tint(mix(rgb, 0xe8ffff, .25), alpha), AmbientQuad.Material.FISH);
        add(out, rings[3][3], rings[3][2], rings[3][1], rings[3][0], tint(rgb, alpha), AmbientQuad.Material.FISH);

        int fin = tint(mix(rgb, 0x7352ff, .35), alpha * 4 / 5);
        // Two lobes give the caudal fin a readable fork and independently moving tips.
        for (int sign : new int[]{-1, 1}) {
            add(out, f.swimming(-.23, 0, 0), f.swimming(-.345, sign * .108, 0),
                    f.swimming(-.325, sign * .027, 0), f.swimming(-.285, sign * .009, 0), fin, AmbientQuad.Material.FIN);
        }
        add(out, f.swimming(.058, .072, 0), f.swimming(-.035, .142, .008 * Math.sin(f.phase)),
                f.swimming(-.158, .059, 0), f.swimming(-.09, .052, 0), fin, AmbientQuad.Material.FIN);
        add(out, f.swimming(.012, -.052, 0), f.swimming(-.07, -.105, -.008 * Math.sin(f.phase)),
                f.swimming(-.16, -.046, 0), f.swimming(-.1, -.039, 0), fin, AmbientQuad.Material.FIN);
        double fan = .018 * Math.sin(f.phase * .8);
        for (int sign : new int[]{-1, 1}) {
            add(out, f.swimming(.078, -.008, sign * .049), f.swimming(.012, -.035 + fan, sign * .142),
                    f.swimming(-.068, -.045 + fan, sign * .12), f.swimming(-.028, -.016, sign * .048), fin, AmbientQuad.Material.FIN);
        }

        int eye = tint(0x102945, alpha);
        int core = tint(mix(rgb, 0xeaffff, .78), alpha);
        for (int sign : new int[]{-1, 1}) {
            add(out, f.swimming(.168, .027, sign * .037), f.swimming(.144, .027, sign * .041),
                    f.swimming(.144, .006, sign * .048), f.swimming(.168, .006, sign * .042), eye, AmbientQuad.Material.PLAIN);
            // Photophores lie on the actual two hull sections; they are not a floating stripe sheet.
            double[] stripe = {.14, .015, -.13};
            for (int i = 0; i < 2; i++) {
                add(out, stripe(f, stripe[i], .28, sign), stripe(f, stripe[i + 1], .28, sign),
                        stripe(f, stripe[i + 1], .10, sign), stripe(f, stripe[i], .10, sign), core, AmbientQuad.Material.GLOW);
            }
        }
        fishHalos(out, f, rgb, alpha);
    }

    private static Vec3d stripe(Frame f, double along, double fraction, int sign) {
        double h, w;
        if (along >= .09) {
            double t = (along - .09) / (.245 - .09);
            h = .083 + (.022 - .083) * t; w = .066 + (.018 - .066) * t;
        } else {
            double t = (.09 - along) / (.09 + .13);
            h = .083 + (.057 - .083) * t; w = .066 + (.047 - .066) * t;
        }
        return f.swimming(along, h * fraction, sign * (w * (1 - fraction) + .001));
    }

    private static void distantFish(List<AmbientQuad> out, Frame f, int rgb, int alpha) {
        Vec3d nose = f.swimming(.245, 0, 0), back = f.swimming(-.20, 0, 0);
        Vec3d[] ring = {f.swimming(.075, .083, 0), f.swimming(.075, 0, .066),
                f.swimming(.075, -.065, 0), f.swimming(.075, 0, -.066)};
        for (int side = 0; side < 4; side++) add(out, ring[side], back, ring[(side + 1) % 4], nose,
                tint(mix(rgb, side < 2 ? 0x173771 : 0xd9ffff, .2), alpha), AmbientQuad.Material.FISH);
        int fin = tint(mix(rgb, 0x7352ff, .35), alpha * 4 / 5);
        // Match the near silhouette's fork and dorsal fin instead of a plain diamond with one tail sheet.
        for (int sign : new int[]{-1, 1}) {
            add(out, back, f.swimming(-.345, sign * .108, 0),
                    f.swimming(-.325, sign * .027, 0), f.swimming(-.285, sign * .009, 0), fin, AmbientQuad.Material.FIN);
        }
        add(out, f.swimming(.058, .072, 0), f.swimming(-.035, .142, .008 * Math.sin(f.phase)),
                f.swimming(-.158, .059, 0), f.swimming(-.09, .052, 0), fin, AmbientQuad.Material.FIN);
        for (int sign : new int[]{-1, 1}) {
            add(out, f.swimming(.07, 0, sign * .04), f.swimming(-.015, -.03, sign * .13),
                    f.swimming(-.09, -.025, sign * .11), f.swimming(-.035, 0, sign * .04), tint(rgb, alpha * 4 / 5), AmbientQuad.Material.FIN);
            add(out, f.swimming(.10, .022, sign * .030), f.swimming(-.10, .022, sign * .030),
                    f.swimming(-.10, .007, sign * .048), f.swimming(.10, .007, sign * .048),
                    tint(mix(rgb, 0xeaffff, .78), alpha), AmbientQuad.Material.GLOW);
        }
        add(out, f.point(.32, .001, .13), f.point(-.32, .001, .13), f.point(-.32, .001, -.13), f.point(.32, .001, -.13),
                tint(rgb, alpha / 5), AmbientQuad.Material.GLOW);
    }

    private static void fishHalos(List<AmbientQuad> out, Frame f, int rgb, int alpha) {
        add(out, f.point(.32, .001, .13), f.point(-.32, .001, .13), f.point(-.32, .001, -.13), f.point(.32, .001, -.13),
                tint(rgb, alpha / 6), AmbientQuad.Material.GLOW);
        add(out, f.point(.30, .14, .001), f.point(-.30, .14, .001), f.point(-.30, -.14, .001), f.point(.30, -.14, .001),
                tint(rgb, alpha / 8), AmbientQuad.Material.GLOW);
    }

    private static void jelly(List<AmbientQuad> out, Frame f, int rgb, int alpha, boolean detailed) {
        double pulse = .94 + .075 * Math.sin(f.phase * .23);
        int segments = detailed ? 8 : 6;
        int core = tint(mix(rgb, 0xf0edff, .78), alpha);
        if (detailed) {
            Vec3d[][] rings = new Vec3d[3][segments];
            double[] radii = {.040, .134, .164}, heights = {.147, .068, -.022};
            for (int r = 0; r < rings.length; r++) for (int i = 0; i < segments; i++) {
                double angle = i * TAU / segments;
                rings[r][i] = f.point(Math.cos(angle) * radii[r] * pulse,
                        heights[r] + (r == 2 ? .008 * Math.cos(angle * 4 + f.phase * .23) : 0),
                        Math.sin(angle) * radii[r] * pulse);
            }
            for (int r = 0; r < 2; r++) for (int i = 0; i < segments; i++) {
                int next = (i + 1) % segments;
                add(out, rings[r][i], rings[r][next], rings[r + 1][next], rings[r + 1][i],
                        tint(mix(rgb, (i & 1) == 0 ? 0x7377ff : 0xe3ffff, .22), alpha * 3 / 4), AmbientQuad.Material.JELLY);
            }
            // An eight-sided polygon admits three proper quad caps, so no degenerate triangles are needed.
            for (int start : new int[]{1, 3, 5}) {
                add(out, rings[0][0], rings[0][start + 2], rings[0][start + 1], rings[0][start],
                        tint(mix(rgb, 0xe3ffff, .3), alpha * 3 / 4), AmbientQuad.Material.JELLY);
                add(out, rings[2][0], rings[2][start], rings[2][start + 1], rings[2][start + 2],
                        tint(rgb, alpha / 3), AmbientQuad.Material.JELLY);
            }
            // Four bright scalloped rim markings, staggered between the bell's eight facets.
            for (int i = 0; i < 8; i += 2) {
                Vec3d a = rings[2][i], b = rings[2][(i + 1) % 8];
                add(out, a.add(0, .009 * f.size, 0), b.add(0, .009 * f.size, 0),
                        b.add(0, -.008 * f.size, 0), a.add(0, -.008 * f.size, 0), core, AmbientQuad.Material.GLOW);
            }
            for (int i = 0; i < 4; i++) {
                double angle = i * TAU / 4 + Math.PI / 4;
                strand(out, f, Math.cos(angle) * .11 * pulse, Math.sin(angle) * .11 * pulse,
                        i * 1.7, 3, .32, .008, core);
                double x = Math.cos(angle) * .052, z = Math.sin(angle) * .052;
                add(out, f.point(x - .018, .063, z), f.point(x + .018, .063, z),
                        f.point(x + .014, .015, z), f.point(x - .014, .015, z), core, AmbientQuad.Material.GLOW);
            }
            for (int i = 0; i < 2; i++) strand(out, f, (i == 0 ? -1 : 1) * .031, 0,
                    i * Math.PI, 2, .235, .022, tint(mix(rgb, 0xecc9ff, .55), alpha * 4 / 5));
        } else {
            Vec3d top = f.point(0, .147, 0), bottom = f.point(0, -.04, 0);
            for (int i = 0; i < segments; i++) {
                double a = i * TAU / segments, b = ((i + 1) % segments) * TAU / segments;
                // The a/c diagonal joins rim corners, making outward upper/lower bell triangles.
                // Wrap the final angle to zero so its seam vertices match the first facet exactly.
                add(out, f.point(Math.cos(a) * .164 * pulse, -.014, Math.sin(a) * .164 * pulse), top,
                        f.point(Math.cos(b) * .164 * pulse, -.014, Math.sin(b) * .164 * pulse), bottom,
                        tint(mix(rgb, (i & 1) == 0 ? 0x7377ff : 0xe3ffff, .22), alpha * 3 / 4), AmbientQuad.Material.JELLY);
            }
            for (int i = -1; i <= 1; i++) strand(out, f, i * .073, 0, i * 1.7, 1, .32, .009, core);
            add(out, f.point(-.058, .067, 0), f.point(.058, .067, 0), f.point(.04, .005, 0), f.point(-.04, .005, 0), core, AmbientQuad.Material.GLOW);
        }
        // Perpendicular, low-alpha soft lobes keep the silhouette readable from above and while swimming.
        add(out, f.point(-.215, .025, -.215), f.point(.215, .025, -.215), f.point(.215, .025, .215), f.point(-.215, .025, .215),
                tint(rgb, alpha / 7), AmbientQuad.Material.GLOW);
        add(out, f.point(-.205, .19, .002), f.point(.205, .19, .002), f.point(.205, -.20, .002), f.point(-.205, -.20, .002),
                tint(rgb, alpha / 9), AmbientQuad.Material.GLOW);
    }

    private static void strand(List<AmbientQuad> out, Frame f, double x, double z, double offset,
                                int segments, double length, double width, int color) {
        for (int segment = 0; segment < segments; segment++) {
            double a = segment / (double) segments, b = (segment + 1) / (double) segments;
            Vec3d root = strandPoint(f, x, z, offset, a, length);
            Vec3d tip = strandPoint(f, x, z, offset, b, length);
            double wa = width * (1 - a * .68) * f.size, wb = width * (1 - b * .68) * f.size;
            Vec3d direction = new Vec3d(Math.cos(f.yaw + offset * .25), 0, Math.sin(f.yaw + offset * .25));
            add(out, root.subtract(direction.multiply(wa)), root.add(direction.multiply(wa)),
                    tip.add(direction.multiply(wb)), tip.subtract(direction.multiply(wb)), color, AmbientQuad.Material.JELLY);
        }
    }

    private static Vec3d strandPoint(Frame f, double x, double z, double offset, double progress, double length) {
        double wave = f.phase * .20 + offset - progress * 3;
        return f.point(x + Math.sin(wave) * .035 * progress, -.025 - progress * length,
                z + Math.cos(wave * .83) * .024 * progress);
    }

    private static void add(List<AmbientQuad> out, Vec3d a, Vec3d b, Vec3d c, Vec3d d, int color, AmbientQuad.Material material) {
        AmbientQuad.Previous previous = out instanceof PreviousFaces faces ? faces.endpoint() : null;
        out.add(new AmbientQuad(a, b, c, d, color, true, false, material, previous));
    }
    private static int tint(int rgb, int alpha) { return (Math.clamp(alpha, 0, 255) << 24) | (rgb & 0xffffff); }
    private static int mix(int a, int b, double amount) {
        int r = (int) (((a >> 16) & 255) * (1 - amount) + ((b >> 16) & 255) * amount);
        int g = (int) (((a >> 8) & 255) * (1 - amount) + ((b >> 8) & 255) * amount);
        int bl = (int) ((a & 255) * (1 - amount) + (b & 255) * amount);
        return (r << 16) | (g << 8) | bl;
    }
}
