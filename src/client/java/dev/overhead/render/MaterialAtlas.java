package dev.overhead.render;

/** Coordinates for the 16x16 material/sprite atlas. Half-texel gutters prevent tile bleed. */
final class MaterialAtlas {
    static final int SIZE = 1024, TILE = 64, COLUMNS = 16;
    private MaterialAtlas() { }
    static float u(AmbientQuad.Material material, float coordinate) {
        return u(material, 0, coordinate);
    }
    static float v(AmbientQuad.Material material, float coordinate) {
        return v(material, 0, coordinate);
    }
    static float u(AmbientQuad.Material material, int frame, float coordinate) {
        int tile = material.firstTile() + material.clampFrame(frame);
        return ((tile % COLUMNS) * TILE + .5f + Math.clamp(coordinate, 0, 1) * (TILE - 1)) / SIZE;
    }
    static float v(AmbientQuad.Material material, int frame, float coordinate) {
        int tile = material.firstTile() + material.clampFrame(frame);
        return ((tile / COLUMNS) * TILE + .5f + Math.clamp(coordinate, 0, 1) * (TILE - 1)) / SIZE;
    }
}
