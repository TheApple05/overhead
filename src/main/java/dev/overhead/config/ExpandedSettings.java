package dev.overhead.config;

/** Independent cosmetic effects. No option authorizes world or server writes. */
public record ExpandedSettings(
        boolean rainbows, boolean meteorShowers, boolean auroras, boolean fireflies, boolean butterflies,
        boolean fallingLeaves, boolean biomeMotes, boolean weather, boolean windSmoke,
        boolean waterRipples, boolean shoreFoam, boolean puddles, boolean footprints,
        boolean bubblePop, boolean lightShafts, boolean depthWaterTint, double depthWaterStrength,
        boolean bioluminescence, boolean layeredClouds, boolean bookGlyphs, AtmosphereOwner atmosphereOwner,
        boolean satellites, boolean satelliteTrains) {

    public ExpandedSettings {
        depthWaterStrength = Double.isFinite(depthWaterStrength) ? Math.clamp(depthWaterStrength, 0, 1) : .35;
        if (atmosphereOwner == null) atmosphereOwner = AtmosphereOwner.AUTO;
    }

    /** Existing explicit settings retain their appearance until the new modern-sky effects are selected. */
    public ExpandedSettings(boolean rainbows, boolean meteorShowers, boolean auroras, boolean fireflies, boolean butterflies,
                            boolean fallingLeaves, boolean biomeMotes, boolean weather, boolean windSmoke,
                            boolean waterRipples, boolean shoreFoam, boolean puddles, boolean footprints,
                            boolean bubblePop, boolean lightShafts, boolean depthWaterTint, double depthWaterStrength,
                            boolean bioluminescence, boolean layeredClouds, boolean bookGlyphs, AtmosphereOwner atmosphereOwner) {
        this(rainbows, meteorShowers, auroras, fireflies, butterflies, fallingLeaves, biomeMotes, weather,
                windSmoke, waterRipples, shoreFoam, puddles, footprints, bubblePop, lightShafts,
                depthWaterTint, depthWaterStrength, bioluminescence, layeredClouds, bookGlyphs, atmosphereOwner,
                false, false);
    }

    /** Binary/source compatibility: legacy book glyphs followed the ambient-motes selection. */
    public ExpandedSettings(boolean rainbows, boolean meteorShowers, boolean auroras, boolean fireflies, boolean butterflies,
                            boolean fallingLeaves, boolean biomeMotes, boolean weather, boolean windSmoke,
                            boolean waterRipples, boolean shoreFoam, boolean puddles, boolean footprints,
                            boolean bubblePop, boolean lightShafts, boolean depthWaterTint, double depthWaterStrength,
                            boolean bioluminescence, boolean layeredClouds) {
        this(rainbows, meteorShowers, auroras, fireflies, butterflies, fallingLeaves, biomeMotes, weather,
                windSmoke, waterRipples, shoreFoam, puddles, footprints, bubblePop, lightShafts,
                depthWaterTint, depthWaterStrength, bioluminescence, layeredClouds, biomeMotes, AtmosphereOwner.AUTO);
    }

    /** Older explicitly constructed settings keep new effects off, including isolated QA fixtures. */
    public ExpandedSettings(boolean rainbows, boolean meteorShowers, boolean auroras, boolean fireflies, boolean butterflies,
                            boolean fallingLeaves, boolean biomeMotes, boolean weather, boolean windSmoke,
                            boolean waterRipples, boolean shoreFoam, boolean puddles, boolean footprints,
                            boolean bubblePop, boolean lightShafts, boolean depthWaterTint, double depthWaterStrength) {
        this(rainbows, meteorShowers, auroras, fireflies, butterflies, fallingLeaves, biomeMotes, weather,
                windSmoke, waterRipples, shoreFoam, puddles, footprints, bubblePop, lightShafts,
                depthWaterTint, depthWaterStrength, false, false);
    }

    /** Existing explicit effect selections do not opt into a replacement cloud renderer. */
    public ExpandedSettings(boolean rainbows, boolean meteorShowers, boolean auroras, boolean fireflies, boolean butterflies,
                            boolean fallingLeaves, boolean biomeMotes, boolean weather, boolean windSmoke,
                            boolean waterRipples, boolean shoreFoam, boolean puddles, boolean footprints,
                            boolean bubblePop, boolean lightShafts, boolean depthWaterTint, double depthWaterStrength,
                            boolean bioluminescence) {
        this(rainbows, meteorShowers, auroras, fireflies, butterflies, fallingLeaves, biomeMotes, weather,
                windSmoke, waterRipples, shoreFoam, puddles, footprints, bubblePop, lightShafts,
                depthWaterTint, depthWaterStrength, bioluminescence, false);
    }

    public enum Effect {
        RAINBOWS, METEOR_SHOWERS, AURORAS, FIREFLIES, BUTTERFLIES, FALLING_LEAVES, BIOME_MOTES,
        WEATHER, WIND_SMOKE, WATER_RIPPLES, SHORE_FOAM, PUDDLES, FOOTPRINTS, BUBBLE_POP, LIGHT_SHAFTS, DEPTH_WATER_TINT,
        BIOLUMINESCENCE, LAYERED_CLOUDS, BOOK_GLYPHS, SATELLITES, SATELLITE_TRAINS
    }

    public static ExpandedSettings defaults() {
        return new ExpandedSettings(true, true, true, true, true, true, true, true,
                true, true, true, true, true, true, false, true, .35, true, true, true, AtmosphereOwner.AUTO,
                true, true);
    }

    public boolean enabled(Effect effect) {
        return switch (effect) {
            case RAINBOWS -> rainbows;
            case METEOR_SHOWERS -> meteorShowers;
            case AURORAS -> auroras;
            case FIREFLIES -> fireflies;
            case BUTTERFLIES -> butterflies;
            case FALLING_LEAVES -> fallingLeaves;
            case BIOME_MOTES -> biomeMotes;
            case WEATHER -> weather;
            case WIND_SMOKE -> windSmoke;
            case WATER_RIPPLES -> waterRipples;
            case SHORE_FOAM -> shoreFoam;
            case PUDDLES -> puddles;
            case FOOTPRINTS -> footprints;
            case BUBBLE_POP -> bubblePop;
            case LIGHT_SHAFTS -> lightShafts;
            case DEPTH_WATER_TINT -> depthWaterTint;
            case BIOLUMINESCENCE -> bioluminescence;
            case LAYERED_CLOUDS -> layeredClouds;
            case BOOK_GLYPHS -> bookGlyphs;
            case SATELLITES -> satellites;
            case SATELLITE_TRAINS -> satelliteTrains;
        };
    }

    public ExpandedSettings with(Effect effect, boolean value) {
        return new ExpandedSettings(
                effect == Effect.RAINBOWS ? value : rainbows,
                effect == Effect.METEOR_SHOWERS ? value : meteorShowers,
                effect == Effect.AURORAS ? value : auroras,
                effect == Effect.FIREFLIES ? value : fireflies,
                effect == Effect.BUTTERFLIES ? value : butterflies,
                effect == Effect.FALLING_LEAVES ? value : fallingLeaves,
                effect == Effect.BIOME_MOTES ? value : biomeMotes,
                effect == Effect.WEATHER ? value : weather,
                effect == Effect.WIND_SMOKE ? value : windSmoke,
                effect == Effect.WATER_RIPPLES ? value : waterRipples,
                effect == Effect.SHORE_FOAM ? value : shoreFoam,
                effect == Effect.PUDDLES ? value : puddles,
                effect == Effect.FOOTPRINTS ? value : footprints,
                effect == Effect.BUBBLE_POP ? value : bubblePop,
                effect == Effect.LIGHT_SHAFTS ? value : lightShafts,
                effect == Effect.DEPTH_WATER_TINT ? value : depthWaterTint,
                depthWaterStrength,
                effect == Effect.BIOLUMINESCENCE ? value : bioluminescence,
                effect == Effect.LAYERED_CLOUDS ? value : layeredClouds,
                effect == Effect.BOOK_GLYPHS ? value : bookGlyphs, atmosphereOwner,
                effect == Effect.SATELLITES ? value : satellites,
                effect == Effect.SATELLITE_TRAINS ? value : satelliteTrains);
    }

    public ExpandedSettings withDepthWaterStrength(double strength) {
        return new ExpandedSettings(rainbows, meteorShowers, auroras, fireflies, butterflies,
                fallingLeaves, biomeMotes, weather, windSmoke, waterRipples, shoreFoam,
                puddles, footprints, bubblePop, lightShafts, depthWaterTint, strength, bioluminescence, layeredClouds,
                bookGlyphs, atmosphereOwner, satellites, satelliteTrains);
    }

    public ExpandedSettings withAtmosphereOwner(AtmosphereOwner owner) {
        return new ExpandedSettings(rainbows, meteorShowers, auroras, fireflies, butterflies,
                fallingLeaves, biomeMotes, weather, windSmoke, waterRipples, shoreFoam,
                puddles, footprints, bubblePop, lightShafts, depthWaterTint, depthWaterStrength,
                bioluminescence, layeredClouds, bookGlyphs, owner, satellites, satelliteTrains);
    }

    /** The Natural/Everyday presets alter modern sky traffic, preserving every other effect selection. */
    public ExpandedSettings withModernSkyPreset(boolean everyday) {
        return with(Effect.SATELLITES, everyday).with(Effect.SATELLITE_TRAINS, everyday);
    }
}
