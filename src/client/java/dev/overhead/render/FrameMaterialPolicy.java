package dev.overhead.render;

import dev.overhead.config.AtmosphereOwner;

/** Extraction-owned presentation choices. Submission never reads settings or a different pack. */
public record FrameMaterialPolicy(AtmosphereOwner owner, boolean shadersActive, boolean retainShaderRoles,
                                  boolean softHalos, boolean emissiveCores, String fallbackReason, int bodyBlockLightFloor) {
    static final int ALL_ROLES = (1 << ShaderMaterialRoles.Role.values().length) - 1;
    static final int CORE = 1 << ShaderMaterialRoles.Role.ORGANISM_CORE.ordinal();
    static final int HALO = 1 << ShaderMaterialRoles.Role.SOFT_HALO.ordinal();
    static final int BODY = 1 << ShaderMaterialRoles.Role.LIT_BODY.ordinal();
    static final FrameMaterialPolicy DEFAULT = resolve(AtmosphereOwner.AUTO, false, false, false, "");

    public FrameMaterialPolicy {
        owner = owner == null ? AtmosphereOwner.AUTO : owner;
        fallbackReason = fallbackReason == null ? "" : fallbackReason;
        if (emissiveCores && (!shadersActive || !retainShaderRoles))
            throw new IllegalArgumentException("Emissive cores require a shader role publication");
        if (bodyBlockLightFloor != 0 && bodyBlockLightFloor != 192 && bodyBlockLightFloor != 240)
            throw new IllegalArgumentException("Unknown body block-light minimum");
        if (bodyBlockLightFloor > 0 && (!shadersActive || !retainShaderRoles))
            throw new IllegalArgumentException("Body lighting requires a shader role publication");
    }

    /** Preserve presentation policies created before the narrowly scoped Photon body adjustment. */
    public FrameMaterialPolicy(AtmosphereOwner owner, boolean shadersActive, boolean retainShaderRoles,
                               boolean softHalos, boolean emissiveCores, String fallbackReason) {
        this(owner, shadersActive, retainShaderRoles, softHalos, emissiveCores, fallbackReason, 0);
    }

    static FrameMaterialPolicy resolve(AtmosphereOwner owner, boolean shaders, boolean photon14,
                                       boolean emissionReady, String emissionFallback) {
        owner = owner == null ? AtmosphereOwner.AUTO : owner;
        boolean roles = shaders || owner == AtmosphereOwner.SHADER;
        boolean halos = owner != AtmosphereOwner.SHADER && (owner != AtmosphereOwner.AUTO || !shaders);
        boolean emission = shaders && photon14 && emissionReady;
        String fallback = shaders && photon14 && !emission ? emissionFallback : "";
        // Single-variable natural contrast on Photon 1.4: block15; original alpha and geometry remain unchanged.
        // CORE readiness is independent; losing an optional core program must not darken bodies.
        return new FrameMaterialPolicy(owner, shaders, roles, halos, emission, fallback, shaders && photon14 ? 240 : 0);
    }

    int ordinaryMask() { return ALL_ROLES & ~(softHalos ? 0 : HALO) & ~(emissiveCores ? CORE : 0); }
    int emissionMask() { return emissiveCores ? CORE : 0; }
    boolean selectedEmission() { return ordinaryMask() != ALL_ROLES || emissiveCores || bodyBlockLightFloor > 0; }
}
