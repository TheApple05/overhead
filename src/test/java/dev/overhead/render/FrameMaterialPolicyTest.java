package dev.overhead.render;

import dev.overhead.config.AtmosphereOwner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FrameMaterialPolicyTest {
    @Test void autoWithoutShadersPreservesTheCompleteLegacyPath() {
        var policy = FrameMaterialPolicy.resolve(AtmosphereOwner.AUTO, false, false, false, "missing");
        assertFalse(policy.retainShaderRoles()); assertTrue(policy.softHalos());
        assertFalse(policy.selectedEmission()); assertFalse(policy.emissiveCores());
        assertEquals(FrameMaterialPolicy.ALL_ROLES, policy.ordinaryMask());
        assertEquals("", policy.fallbackReason());
    }
    @Test void shaderOwnershipSuppressesOnlyExplicitHalosEvenWithoutAPack() {
        for (boolean shaders : new boolean[]{false, true}) {
            var policy = FrameMaterialPolicy.resolve(AtmosphereOwner.SHADER, shaders, false, false, "");
            assertTrue(policy.retainShaderRoles()); assertFalse(policy.softHalos());
            assertEquals(FrameMaterialPolicy.ALL_ROLES ^ FrameMaterialPolicy.HALO, policy.ordinaryMask());
            assertEquals(0, policy.emissionMask()); assertTrue(policy.selectedEmission());
            assertNotEquals(0, policy.ordinaryMask() & (1 << ShaderMaterialRoles.Role.LEGACY.ordinal()));
        }
    }
    @Test void activeShaderAutoYieldsHalosButOverheadRetainsThem() {
        assertFalse(FrameMaterialPolicy.resolve(AtmosphereOwner.AUTO, true, false, false, "").softHalos());
        var overhead = FrameMaterialPolicy.resolve(AtmosphereOwner.OVERHEAD, true, false, false, "");
        assertTrue(overhead.softHalos()); assertTrue(overhead.retainShaderRoles()); assertFalse(overhead.selectedEmission());
        assertFalse(FrameMaterialPolicy.resolve(AtmosphereOwner.OVERHEAD, false, false, false, "").retainShaderRoles());
    }
    @Test void optionalEmissionMovesOnlyCoresAndItsFallbackKeepsThemOrdinary() {
        var ready = FrameMaterialPolicy.resolve(AtmosphereOwner.AUTO, true, true, true, "");
        var fallback = FrameMaterialPolicy.resolve(AtmosphereOwner.AUTO, true, true, false, "retry");
        assertTrue(ready.emissiveCores()); assertEquals(FrameMaterialPolicy.CORE, ready.emissionMask());
        assertEquals(0, ready.ordinaryMask() & FrameMaterialPolicy.CORE);
        assertFalse(fallback.emissiveCores()); assertNotEquals(0, fallback.ordinaryMask() & FrameMaterialPolicy.CORE);
        assertEquals("retry", fallback.fallbackReason());
        assertFalse(FrameMaterialPolicy.resolve(AtmosphereOwner.AUTO, true, false, true, "").emissiveCores());
        assertFalse(FrameMaterialPolicy.resolve(AtmosphereOwner.AUTO, false, true, true, "").emissiveCores());
    }
    @Test void frozenChoicesDoNotChangeWhenTheNextFrameLosesReadiness() {
        var first = FrameMaterialPolicy.resolve(AtmosphereOwner.OVERHEAD, true, true, true, "");
        var second = FrameMaterialPolicy.resolve(AtmosphereOwner.SHADER, true, true, false, "reload");
        assertTrue(first.softHalos()); assertTrue(first.emissiveCores());
        assertFalse(second.softHalos()); assertFalse(second.emissiveCores());
        assertEquals(FrameMaterialPolicy.ALL_ROLES ^ FrameMaterialPolicy.CORE, first.ordinaryMask());
    }
    @Test void exactPackRecognitionAndHistoricalStateConstructorsRemainNarrow() {
        assertTrue(IrisCompat.isPhoton14("photon_v1.4.zip")); assertTrue(IrisCompat.isPhoton14("PHOTON_V1.4"));
        for (String name : new String[]{"photon_v1.4.zip.bak", "photon_v1.4a.zip", "photon_v1.5.zip", "other.zip", "", "x/photon_v1.4.zip"})
            assertFalse(IrisCompat.isPhoton14(name), name);
        var old = new IrisCompat.State(true, false, true, false, true, "");
        assertFalse(old.photon14()); assertFalse(old.emissionReady());
        assertTrue(new IrisCompat.State(true, false, true, false).available());
    }

    @Test void onlyActiveRecognizedPhotonCapturesTheTestedBodyMinimum() {
        for (var owner : AtmosphereOwner.values()) for (boolean shaders : new boolean[]{false, true})
            for (boolean photon : new boolean[]{false, true}) for (boolean emissionReady : new boolean[]{false, true}) {
                var policy = FrameMaterialPolicy.resolve(owner, shaders, photon, emissionReady, "optional unavailable");
                assertEquals(shaders && photon ? 240 : 0, policy.bodyBlockLightFloor());
                if (shaders && photon) {
                    assertTrue(policy.retainShaderRoles()); assertTrue(policy.selectedEmission());
                    assertNotEquals(0, policy.ordinaryMask() & FrameMaterialPolicy.BODY);
                }
                assertEquals(shaders && photon && emissionReady, policy.emissiveCores());
            }
    }

    @Test void historicalPolicyConstructorDoesNotIntroduceABodyMinimum() {
        var old = new FrameMaterialPolicy(AtmosphereOwner.OVERHEAD, true, true, true, false, "");
        assertEquals(0, old.bodyBlockLightFloor()); assertFalse(old.selectedEmission());
        assertThrows(IllegalArgumentException.class, () -> new FrameMaterialPolicy(AtmosphereOwner.AUTO, false, true, false, false, "", 192));
        assertThrows(IllegalArgumentException.class, () -> new FrameMaterialPolicy(AtmosphereOwner.AUTO, true, false, false, false, "", 192));
        assertThrows(IllegalArgumentException.class, () -> new FrameMaterialPolicy(AtmosphereOwner.AUTO, true, true, false, false, "", 128));
    }

    @Test void aCapturedBodyMinimumDoesNotDependOnTheNextFrameOrOptionalCoreRecovery() {
        var captured = FrameMaterialPolicy.resolve(AtmosphereOwner.OVERHEAD, true, true, false, "retry");
        var noPack = FrameMaterialPolicy.resolve(AtmosphereOwner.OVERHEAD, false, false, false, "");
        var recovered = FrameMaterialPolicy.resolve(AtmosphereOwner.OVERHEAD, true, true, true, "");
        assertEquals(240, captured.bodyBlockLightFloor()); assertTrue(captured.selectedEmission()); assertFalse(captured.emissiveCores());
        assertEquals(FrameMaterialPolicy.ALL_ROLES, captured.ordinaryMask()); assertEquals(0, noPack.bodyBlockLightFloor());
        assertFalse(noPack.selectedEmission()); assertEquals(240, recovered.bodyBlockLightFloor()); assertTrue(recovered.emissiveCores());
        assertEquals("retry", captured.fallbackReason());
    }

    @Test void explicitP26MinimumRemainsCompatibleWhileTheNewContrastAcceptsBlock15() {
        assertEquals(192, new FrameMaterialPolicy(AtmosphereOwner.AUTO, true, true, false, false, "", 192).bodyBlockLightFloor());
        assertEquals(240, new FrameMaterialPolicy(AtmosphereOwner.AUTO, true, true, false, false, "", 240).bodyBlockLightFloor());
        assertThrows(IllegalArgumentException.class, () -> new FrameMaterialPolicy(AtmosphereOwner.AUTO, true, true, false, false, "", 224));
        assertThrows(IllegalArgumentException.class, () -> new FrameMaterialPolicy(AtmosphereOwner.AUTO, false, true, false, false, "", 240));
        assertThrows(IllegalArgumentException.class, () -> new FrameMaterialPolicy(AtmosphereOwner.AUTO, true, false, false, false, "", 240));
    }
}
