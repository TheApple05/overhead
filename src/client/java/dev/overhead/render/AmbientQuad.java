package dev.overhead.render;

import dev.overhead.scene.Vec3d;

/** A world-space visual only: no entity, block, light source, or server state. */
public record AmbientQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive,
                          boolean afterTerrain, Material material, Previous previous, VertexColors vertexColors, int frame,
                          UvRect uvRect) {
    /** Atlas tiles and animation ranges. Optional regions share a tile across world-anchored faces. */
    public enum Material { PLAIN, FEATHER, WING, FOAM, GLOW, CLOUD, WATER, LEAF, BODY,
        FISH, JELLY, PLANKTON, CURRENT, FIN, BLOOM,
        WATER_RIPPLE(15, 7), WATER_SPLASH(22, 9), SPLASH_FOAM(31, 9), FIREFLY(40, 1),
        OAK_LEAF(41, 6), BIRCH_LEAF(47, 6), SPRUCE_LEAF(53, 2), MANGROVE_LEAF(55, 6),
        BOOK_MENDING(61, 1), BOOK_FEATHER_FALLING(62, 1), BOOK_FROST_WALKER(63, 1),
        AAA_HALO(64, 1), AAA_SPARK(65, 1);

        private final int firstTile, frames;
        Material() { this.firstTile = ordinal(); this.frames = 1; }
        Material(int firstTile, int frames) { this.firstTile = firstTile; this.frames = frames; }
        public int firstTile() { return firstTile; }
        public int frames() { return frames; }
        public int clampFrame(int selected) { return Math.clamp(selected, 0, frames - 1); }
        /** A finite particle animation reaches its last frame instead of wrapping at expiry. */
        public int frame(int age, int lifetime) {
            return clampFrame((int) Math.min(frames - 1L,
                    (long) Math.max(0, age) * frames / Math.max(1, lifetime)));
        }
    }
    public AmbientQuad {
        if (material == null) material = Material.PLAIN;
        frame = material.clampFrame(frame);
    }
    public record Previous(Vec3d a, Vec3d b, Vec3d c, Vec3d d) { }
    public record VertexColors(int b, int c, int d) { }
    /** Optional local subrectangle of one atlas tile; null keeps the historical whole-tile mapping. */
    public record UvRect(float u0, float v0, float u1, float v1) {
        public UvRect {
            if (!Float.isFinite(u0) || !Float.isFinite(v0) || !Float.isFinite(u1) || !Float.isFinite(v1)
                    || u0 < 0 || v0 < 0 || u1 > 1 || v1 > 1 || u0 > u1 || v0 > v1)
                throw new IllegalArgumentException("UV rectangle must be finite, ordered and inside one material tile");
        }
    }
    /** Retains the original animated-face constructor for already compiled callers. */
    public AmbientQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive,
                       boolean afterTerrain, Material material, Previous previous, VertexColors vertexColors, int frame) {
        this(a, b, c, d, argb, emissive, afterTerrain, material, previous, vertexColors, frame, null);
    }
    /** Retains the pre-sprite constructor used by ordinary meshes and historical QA baselines. */
    public AmbientQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive,
                       boolean afterTerrain, Material material, Previous previous, VertexColors vertexColors) {
        this(a, b, c, d, argb, emissive, afterTerrain, material, previous, vertexColors, 0);
    }
    public AmbientQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive,
                       boolean afterTerrain, Material material, Previous previous) {
        this(a, b, c, d, argb, emissive, afterTerrain, material, previous, null);
    }
    public AmbientQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive,
                       boolean afterTerrain, Material material) {
        this(a, b, c, d, argb, emissive, afterTerrain, material, null);
    }
    public AmbientQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive, boolean afterTerrain) {
        this(a, b, c, d, argb, emissive, afterTerrain, Material.PLAIN);
    }
    public AmbientQuad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int argb, boolean emissive) {
        this(a, b, c, d, argb, emissive, false);
    }
    public AmbientQuad withMaterial(Material selected) {
        return new AmbientQuad(a, b, c, d, argb, emissive, afterTerrain, selected, previous, vertexColors, frame, uvRect);
    }
    public AmbientQuad withFrame(int selected) {
        return new AmbientQuad(a, b, c, d, argb, emissive, afterTerrain, material, previous, vertexColors, selected, uvRect);
    }
    /** Attach only the prior tick's matching face; snapshots never refer back to one another. */
    public AmbientQuad withPrevious(AmbientQuad face) {
        if (face == null) return this;
        return new AmbientQuad(a, b, c, d, argb, emissive, afterTerrain, material,
                new Previous(face.a, face.b, face.c, face.d), vertexColors, frame, uvRect);
    }
    public AmbientQuad withVertexColors(int ca, int cb, int cc, int cd) {
        return new AmbientQuad(a, b, c, d, ca, emissive, afterTerrain, material, previous, new VertexColors(cb, cc, cd), frame, uvRect);
    }
    public AmbientQuad withUvRect(UvRect selected) {
        return new AmbientQuad(a, b, c, d, argb, emissive, afterTerrain, material, previous, vertexColors, frame, selected);
    }
    public int colorB() { return vertexColors == null ? argb : vertexColors.b; }
    public int colorC() { return vertexColors == null ? argb : vertexColors.c; }
    public int colorD() { return vertexColors == null ? argb : vertexColors.d; }
    public Vec3d a(double partial) { return previous == null ? a : previous.a.lerp(a, Math.clamp(partial, 0, 1)); }
    public Vec3d b(double partial) { return previous == null ? b : previous.b.lerp(b, Math.clamp(partial, 0, 1)); }
    public Vec3d c(double partial) { return previous == null ? c : previous.c.lerp(c, Math.clamp(partial, 0, 1)); }
    public Vec3d d(double partial) { return previous == null ? d : previous.d.lerp(d, Math.clamp(partial, 0, 1)); }
}
