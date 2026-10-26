package dev.overhead.render;

import net.minecraft.client.particle.SingleQuadParticle;

/** Route Kappa 5.3 debris to the native late particle phase its lit shader expects. */
public final class KappaParticleCompat {
    private static final IrisCompat IRIS = IrisCompat.discover();
    private KappaParticleCompat() { }

    public static void initialize() { }

    public static SingleQuadParticle.Layer select(SingleQuadParticle.Layer original) {
        if (IRIS == null || original != SingleQuadParticle.Layer.OPAQUE_TERRAIN) return original;
        IrisCompat.State state = IRIS.state();
        if (!state.active() || !state.particles()) return original;
        // Keep Minecraft's actual atlas, vertex layout, lightmap, alpha and particle lifetime.
        // Only the phase changes. The pack's forward shader must run after deferred lighting.
        return SingleQuadParticle.Layer.TRANSLUCENT_TERRAIN;
    }
}
