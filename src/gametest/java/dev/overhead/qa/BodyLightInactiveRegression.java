package dev.overhead.qa;

/** Also runs against actual P17/P21 archives, without linking FrameMaterialPolicy or active renderer classes. */
public final class BodyLightInactiveRegression {
    public static void main(String[] args)throws Exception {
        System.clearProperty(BodyLightDiagnosticEvidence.PROPERTY);
        new BodyLightDiagnosticBootstrap().onInitializeClient();BodyLightDiagnosticEvidence.validateRequestedMode();
        ShaderMaterialPlayerAnchor.install();
        require(!BodyLightDiagnosticEvidence.requested()&&!BodyLightDiagnosticEvidence.isolatesProductionRenderer()
                &&!ShaderMaterialPlayerAnchor.activeForRegression(),"Inactive mode acquired resources or anchor state");
        try{System.setProperty(BodyLightDiagnosticEvidence.MIDPOINT_PROPERTY,"true");new BodyLightDiagnosticBootstrap().onInitializeClient();
            require(!BodyLightDiagnosticEvidence.isolatesProductionRenderer()&&!ShaderMaterialPlayerAnchor.activeForRegression(),"Inactive midpoint flag acquired active resources");}
        finally{System.clearProperty(BodyLightDiagnosticEvidence.MIDPOINT_PROPERTY);}
        BodyLightDiagnosticEvidence.clear();
        if(args.length==1&&args[0].equals("--older-artifact")){
            try{Class.forName("dev.overhead.render.FrameMaterialPolicy",false,BodyLightInactiveRegression.class.getClassLoader());
                throw new AssertionError("Older-artifact proof used an archive containing FrameMaterialPolicy");}
            catch(ClassNotFoundException expected){ }
        }else require(args.length==0,"Unknown inactive proof argument");
        try{
            System.setProperty(BodyLightDiagnosticEvidence.PROPERTY,"true");expect(BodyLightDiagnosticEvidence::validateRequestedMode);
            System.setProperty(ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY,"true");System.setProperty("overhead.qa.shaderPack","photon_v1.4.zip");
            System.setProperty("overhead.qa.expectedEvidenceJarSha256",BodyLightDiagnosticEvidence.PRODUCTION_SHA);
            BodyLightDiagnosticEvidence.validateRequestedMode();System.setProperty(PhotonPresentationEvidence.PROPERTY,"true");expect(BodyLightDiagnosticEvidence::validateRequestedMode);
            System.clearProperty(PhotonPresentationEvidence.PROPERTY);System.setProperty("overhead.qa.expectedEvidenceJarSha256","0".repeat(64));expect(BodyLightDiagnosticEvidence::validateRequestedMode);
        }finally{for(String property:new String[]{BodyLightDiagnosticEvidence.PROPERTY,BodyLightDiagnosticEvidence.MIDPOINT_PROPERTY,PhotonPresentationEvidence.PROPERTY,ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY,
                "overhead.qa.shaderPack","overhead.qa.expectedEvidenceJarSha256"})System.clearProperty(property);BodyLightDiagnosticEvidence.clear();}
        System.out.println("BodyLightInactiveRegression passed; off-mode never requires active semantic material APIs");
    }
    private static void expect(Runnable action){try{action.run();throw new AssertionError("Expected strict mode rejection");}catch(IllegalStateException expected){ }}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
