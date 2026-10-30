package dev.overhead.qa;

import net.fabricmc.api.ClientModInitializer;

/** Guard before resolving the active renderer or any new production material API. */
public final class BodyLightDiagnosticBootstrap implements ClientModInitializer {
    @Override public void onInitializeClient(){
        if(!BodyLightDiagnosticEvidence.requested())return;
        try{BodyLightDiagnosticEvidence.validateSelectedProduction();}
        catch(Exception error){throw new IllegalStateException("Pinned body-light diagnostic initialization failed",error);}
        dev.overhead.render.BodyLightDiagnosticRenderer.initialize();
        ShaderMaterialPlayerAnchor.install();
    }
}
