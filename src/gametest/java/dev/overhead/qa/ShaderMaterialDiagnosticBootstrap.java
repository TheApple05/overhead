package dev.overhead.qa;

import net.fabricmc.api.ClientModInitializer;

/** Registers the optional pipelines before the first pack compilation; default QA does nothing. */
public final class ShaderMaterialDiagnosticBootstrap implements ClientModInitializer {
    @Override public void onInitializeClient() {
        if (!ShaderMaterialDiagnosticEvidence.requested()) return;
        try { ShaderMaterialDiagnosticEvidence.validateSelectedProduction(); }
        catch (Exception error) { throw new IllegalStateException("Cannot initialize pinned shader material experiment", error); }
        dev.overhead.render.ShaderMaterialDiagnosticRenderer.initialize();
        ShaderMaterialPlayerAnchor.install();
    }
}
