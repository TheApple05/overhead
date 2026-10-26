package dev.overhead.config;

import java.util.Locale;

/** Ownership of overlapping cloud, water-color and fog effects; never edits another mod. */
public enum AtmosphereOwner {
    AUTO, SHADER, OVERHEAD;

    /** Shader mode deliberately retains the external/vanilla atmosphere even without a pack. */
    public boolean usesExternalAtmosphere(boolean shaderPackActive) {
        return this == SHADER || this == AUTO && shaderPackActive;
    }

    public static AtmosphereOwner parse(String value) {
        if (value == null) return AUTO;
        try { return valueOf(value.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return AUTO; }
    }
}
