package dev.overhead.scene;

/** Values from already-loaded client state; dayFraction is Minecraft time / 24000, renderDistance is blocks. */
public record Observation(Vec3d camera, BiomeKind biome, double dayFraction, float rain, float thunder,
                          boolean overworld, boolean openSky, double terrainHeight, double renderDistance) { }
