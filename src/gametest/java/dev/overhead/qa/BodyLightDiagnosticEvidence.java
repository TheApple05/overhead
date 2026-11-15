package dev.overhead.qa;

import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.scene.SceneSettings;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An explicitly separate, constructed light-input experiment. Off-path never resolves semantic APIs. */
public final class BodyLightDiagnosticEvidence {
    public static final String PROPERTY="overhead.qa.bodyLightDiagnostic";
    public static final String MIDPOINT_PROPERTY="overhead.qa.bodyLightMidpoint";
    public static final String POLICY="fixed-animals-two-wet-distances-body-block-light-floors-v1";
    public static final String MIDPOINT_POLICY="fixed-animals-two-wet-distances-body-block-light-midpoint-v2";
    public static final String PRODUCTION_SHA="a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66";
    public static final String FRAMING_POLICY="same-original-animals-anchored-native-eye-eight-then-twelve-metres-v1";
    public static final List<Integer> DISTANCES=List.of(8,12), BLOCK_FLOORS=List.of(0,128,240);
    public static final List<Integer> MIDPOINT_FLOORS=List.of(0,192,240);
    private static ShaderCompatibilityEvidence.Access access;
    private static boolean isolated;
    private static long owner;
    private BodyLightDiagnosticEvidence() { }
    public static boolean requested(){return Boolean.getBoolean(PROPERTY);}
    public static boolean midpointRequested(){return Boolean.getBoolean(MIDPOINT_PROPERTY);}
    public static List<Integer> blockFloors(){return midpointRequested()?MIDPOINT_FLOORS:BLOCK_FLOORS;}
    public static boolean isolatesProductionRenderer(){return isolated;}
    public static String variant(int floor){return switch(floor){case 0->"REFERENCE";case 128->"FLOOR8";case 192->"FLOOR12";case 240->"FLOOR15";default->throw new IllegalArgumentException("Unknown BODY floor");};}
    public static String name(int distance,int floor){return "body-light-"+distance+"m-"+variant(floor).toLowerCase(java.util.Locale.ROOT);}
    public static void validateRequestedMode(){
        if(!requested())return;
        require(Boolean.getBoolean(ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY),"Live shader time required");
        for(String flag:List.of("shaderMaterialDiagnostic","photonPresentation","shaderCompatibility","livingOcean","earlyOcean","earlyOceanFootageOnly",
                "earlyOceanTimingOnly","earlyOceanAllocationOnly","earlyOceanDetailProbe","earlyOceanPixelControls","surfaceMaterialProbe",
                "cloudPublicationStages","lighting","lod","events","waves","clouds","vivid","particular","arrows"))
            require(!Boolean.getBoolean("overhead.qa."+flag),"Another QA fixture is enabled");
        require("photon_v1.4.zip".equals(System.getProperty("overhead.qa.shaderPack")),"Exact Photon filename required");
        require(PRODUCTION_SHA.equals(System.getProperty("overhead.qa.expectedEvidenceJarSha256")),"Exact frozen P25 required");
    }
    static void validateSelectedProduction() throws Exception {
        validateRequestedMode();
        Path jar=Path.of(System.getProperty("overhead.qa.evidenceJar","")).toAbsolutePath().normalize();
        require(Files.isRegularFile(jar)&&Files.size(jar)<=64L*1024*1024
                &&ShaderMaterialDiagnosticEvidence.sha256(Files.readAllBytes(jar)).equals(PRODUCTION_SHA),"Production archive changed");
        // Metadata only. This is reached only after the explicit guard; older off-mode archives need none of these classes.
        ClassLoader loader=BodyLightDiagnosticEvidence.class.getClassLoader();
        for(String name:List.of("dev.overhead.render.FrameMaterialPolicy","dev.overhead.render.ShaderMaterialRoles","dev.overhead.render.SceneGeometry$Packed")){
            Class<?> type=Class.forName(name,false,loader);
            require(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().normalize().equals(jar),"Selected class origin differs");
        }
        Class<?> packed=Class.forName("dev.overhead.render.SceneGeometry$Packed",false,loader);
        require(packed.getDeclaredMethod("emitIrisEntitySelected",com.mojang.blaze3d.vertex.VertexConsumer.class,int.class).getReturnType()==int.class,
                "Actual int-return selected emitter missing");
    }
    static void prepare(Map<String,Object> report)throws Exception {
        validateSelectedProduction();require(requested()&&access==null&&!isolated,"Duplicate/inactive preparation");
        var loader=FabricLoader.getInstance();
        for(String id:List.of("overhead","overhead-qa","iris","sodium"))require(loader.isModLoaded(id),"Required mod missing");
        for(String id:List.of("overhead-compat-control","distanthorizons","voxy"))require(!loader.isModLoaded(id),"Unexpected companion/control");
        Map<?,?> harness=EarlyOceanEvidenceIdentity.harness(loader);
        access=ShaderCompatibilityEvidence.Access.create();owner=Thread.currentThread().threadId();isolated=true;
        report.put("schemaVersion",1);report.put("policy",midpointRequested()?MIDPOINT_POLICY:POLICY);report.put("status","running");
        if(midpointRequested())report.put("variantPlan",Map.of("policy",MIDPOINT_POLICY,"minimumBlockFloors",MIDPOINT_FLOORS,"variants",List.of("REFERENCE","FLOOR12","FLOOR15")));
        report.put("productionJarSha256",PRODUCTION_SHA);report.put("qaSourceSha256",harness.get("sourceSha256"));report.put("qaClassSha256",harness.get("classSha256"));
        report.put("requestedShaderPack",System.getProperty("overhead.qa.shaderPack"));report.put("clockPolicy",ShaderCompatibilityEvidence.CLOCK_POLICY);
        report.put("sourceScope","same-complete-original-admitted-animal-world-snapshot-six-images");
        report.put("populationPolicy","constructed-high96-preview-then-low24-production-preparation-v1");
        report.put("bodyInputPolicy","only-LIT_BODY-block-light-minimum-floor-original-sky-and-other-attributes-preserved");
        report.put("bodyBaselinePolicy",midpointRequested()?"REFERENCE-is-exact-original-selected-stream-FLOOR12-and-FLOOR15-preserve-already-brighter-inputs"
                :"REFERENCE-is-exact-original-selected-stream-FLOOR8-and-FLOOR15-preserve-already-brighter-inputs");
        report.put("compositingLimitation","body-and-core-partitioned-between-render-types-same-order-in-all-six-images");
        report.put("waterSurfaceIntegrationTested",false);report.put("naturalVisibilityAcceptance",false);report.put("compatibilityAcceptance",false);
        report.put("performanceAcceptance",false);report.put("gpuCompletionClaimed",false);report.put("worldClosedNormally",false);
    }
    public static boolean shadowPass(){require(access!=null,"Unprepared observer");return access.shadowPass();}
    public static boolean reverseZ(){
        try{return (boolean)Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("isReverseZDuringShaders").invoke(access.irisApi);}
        catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot observe reverse depth",error);}
    }
    static Map<String,Object> boundary(Minecraft client)throws Exception {
        require(access!=null&&isolated&&owner==Thread.currentThread().threadId()&&client.level!=null&&client.player!=null,"Wrong observer lifetime/world/thread");
        Object expanded=OverheadClient.config().expanded(),savedOwner=access.atmosphereOwner.invoke(expanded);
        var saved=new LinkedHashMap<String,Object>();saved.put("atmosphereOwner",((Enum<?>)savedOwner).name());
        saved.put("layeredClouds",access.layeredClouds.invoke(expanded));saved.put("depthWaterTint",access.depthWaterTint.invoke(expanded));
        saved.put("depthWaterStrength",access.depthWaterStrength.invoke(expanded));saved.put("activity",OverheadClient.config().get().activity());
        saved.put("settingsMatchProductionDefaults",OverheadClient.config().get().equals(SceneSettings.defaults())&&expanded.equals(ExpandedSettings.defaults()));
        var effective=Map.of("externalAtmosphere",access.usesExternalAtmosphere.invoke(savedOwner,true),"cloudControlReplacingVanilla",access.cloudReplacing.invoke(null),
                "depthTintEnabled",access.waterEnabled.invoke(access.waterOptions.get(null)),"nativeCloudSetting",client.options.cloudStatus().get().name());
        return Map.of("irisState",access.irisState(System.getProperty("overhead.qa.shaderPack")),"shaderClock",access.clock(),
                "ownership",Map.of("saved",Map.copyOf(saved),"effective",effective,"fogEvidence","source_predicate_only_no_fog_buffer_comparison"),
                "controlsSha256",ShaderMaterialDiagnosticEvidence.sha256((OverheadClient.config().get()+"\n"+expanded).getBytes(StandardCharsets.UTF_8)));
    }
    static void clear(){isolated=false;access=null;owner=0;}
    public static void require(boolean condition,String message){if(!condition)throw new IllegalStateException("Body-light diagnostic: "+message);}
}
