package dev.overhead.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RenderCapabilitiesTest {
    @Test void bothInstalledProvidersUseSafeCompositionEvenWhileOneApiIsStartingOrReloading() {
        var voxy = new LodCompat.Status(true, "voxy", "voxy-main-depth", 4096, true, true, true, "");
        var pendingDh = new LodCompat.Status(false, "none", "native-terrain", 0, false, true, true, "");
        var combined = LodCompat.select(voxy, pendingDh, true, true);
        assertEquals("voxy+distanthorizons", combined.provider());
        assertEquals("unverified-combined", combined.depthPath());
        assertFalse(combined.nativeExtendedSky());
        assertEquals(0, combined.distanceBlocks());
        assertSame(voxy, LodCompat.select(voxy, pendingDh, true, false));
    }

    @Test void shaderPackRouteKeepsTheKnownKappaExceptionWithoutClaimingItsLodDepthWasVerified() {
        var lod = new LodCompat.Status(true, "voxy", "iris-pack-forward-entities", 4096,
                false, true, true, "Shader-pack LOD depth requires visual validation.");
        var capabilities = RenderCapabilities.from(42, "OpenGL 4.6", new IrisCompat.State(true, false, true, true), lod, true);
        assertEquals(RenderCapabilities.Backend.OPENGL, capabilities.backend());
        assertEquals(RenderCapabilities.ShaderRoute.KAPPA_53_PARTICLES, capabilities.shaderRoute());
        assertEquals(RenderCapabilities.LodProvider.VOXY, capabilities.lodProvider());
        assertEquals(RenderCapabilities.DepthConvention.SHADER_DEFINED, capabilities.depthConvention());
        assertFalse(capabilities.extendedDepth());
        assertTrue(capabilities.fallbackReason().contains("requires visual validation"));
    }

    @Test void combinedProvidersAndTemporarilyUnavailableIrisKeepExplicitFallbackReasons() {
        var lod = new LodCompat.Status(true, "voxy+distanthorizons", "unverified-combined", 0,
                false, true, true, "Combined LOD rendering is unverified.");
        var capabilities = RenderCapabilities.from(43, "Vulkan", IrisCompat.INACTIVE, lod, true);
        assertEquals(RenderCapabilities.LodProvider.COMBINED, capabilities.lodProvider());
        assertEquals(RenderCapabilities.Backend.VULKAN, capabilities.backend());
        assertFalse(capabilities.extendedDepth());
        assertEquals(lod.limitation(), capabilities.fallbackReason());
        var unavailable = RenderCapabilities.from(43, "Vulkan", new IrisCompat.State(true, true, true, false, false,
                "Iris API is temporarily unavailable."), lod, false);
        assertEquals(RenderCapabilities.ShaderRoute.UNAVAILABLE, unavailable.shaderRoute());
        assertEquals("Iris API is temporarily unavailable.", unavailable.fallbackReason());
    }
}
