package dev.overhead.qa;

import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Separate constructed material experiment; it cannot produce compatibility acceptance. */
public final class ShaderMaterialDiagnosticEvidence {
    public static final String PROPERTY = "overhead.qa.shaderMaterialDiagnostic";
    public static final String POLICY = "fixed-pool-core-route-halo-control-v1";
    public static final String ROLE_POLICY = "explicit-producer-layout-packed-triangle-v1";
    public static final String PRODUCTION_SHA = "879b0e4e4bc6a6ed09b5d527f702685cb6f292b5a30cb404110f85d082981df0";
    public static final String COMPOSITING = "non_reference_variants_partition_roles_between_render_types_order_may_change";
    public static final String CORE_SCOPE = "producer_core_includes_luminous_jelly_strands_rim_and_photophores_bell_body_stays_entity";
    public static final String PREPARATION_POLICY = "first-complete-admitted-topologies-between-production-ticks80-and240-v1";
    public static final String FRAMING_POLICY = "fixed-eight-block-horizontal-school-view-before-bind-v1";
    public static final List<String> NAMES = List.of("halo-on-core-entity", "halo-on-core-particle", "halo-on-core-emissive",
            "halo-off-core-entity", "halo-off-core-particle", "halo-off-core-emissive");
    private static ShaderCompatibilityEvidence.Access access;
    private static boolean isolated;
    private static long owner;
    private ShaderMaterialDiagnosticEvidence() { }

    public static boolean requested() { return Boolean.getBoolean(PROPERTY); }
    public static boolean isolatesProductionRenderer() { return isolated; }
    public static void validateRequestedMode() {
        if (!requested()) return;
        require(Boolean.getBoolean(ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY), "Material diagnostic needs a live Iris clock");
        for (String name : List.of("shaderCompatibility", "livingOcean", "earlyOcean", "earlyOceanFootageOnly",
                "earlyOceanTimingOnly", "earlyOceanAllocationOnly", "earlyOceanDetailProbe", "earlyOceanPixelControls",
                "surfaceMaterialProbe", "cloudPublicationStages", "lighting", "lod", "events", "waves", "clouds", "vivid", "particular", "arrows"))
            require(!Boolean.getBoolean("overhead.qa." + name), "Material diagnostic cannot share another fixture");
        require(!System.getProperty("overhead.qa.shaderPack", "").isEmpty(), "Exact requested shader ZIP missing");
        require(System.getProperty("overhead.qa.expectedEvidenceJarSha256", "").matches("[0-9a-f]{64}"), "Explicit production SHA missing");
        require(PRODUCTION_SHA.equals(System.getProperty("overhead.qa.expectedEvidenceJarSha256")), "Material experiment requires its pinned preview20 archive");
    }

    /** Executed only after the opt-in guard, before registering any experimental pipeline. */
    static void validateSelectedProduction() throws Exception {
        validateRequestedMode();
        Path jar=Path.of(System.getProperty("overhead.qa.evidenceJar","")).toAbsolutePath().normalize();
        require(Files.isRegularFile(jar) && Files.size(jar)<=64L*1024*1024 && sha256(Files.readAllBytes(jar)).equals(PRODUCTION_SHA),"Selected production archive changed");
        ClassLoader loader=ShaderMaterialDiagnosticEvidence.class.getClassLoader();
        Class<?> roles=Class.forName("dev.overhead.render.ShaderMaterialRoles",false,loader);
        Class<?> role=Class.forName("dev.overhead.render.ShaderMaterialRoles$Role",false,loader);
        Class<?> packed=Class.forName("dev.overhead.render.SceneGeometry$Packed",false,loader);
        Path actual=Path.of(roles.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        require(actual.equals(jar),"Semantic roles did not originate in the explicitly selected production archive");
        require(packed.getDeclaredMethod("roleAtTriangle",int.class).getReturnType()==role
                && packed.getDeclaredMethod("hasShaderRoles").getReturnType()==boolean.class
                && packed.getDeclaredMethod("vertexCountForRole",role).getReturnType()==int.class,"Unknown semantic packed ABI");
    }

    static void prepare(Map<String, Object> report) throws Exception {
        validateRequestedMode(); require(requested() && access == null && !isolated, "Duplicate/inactive diagnostic preparation");
        FabricLoader loader = FabricLoader.getInstance();
        for (String id : List.of("overhead", "overhead-qa", "iris", "sodium")) require(loader.isModLoaded(id), "Missing " + id);
        for (String id : List.of("overhead-compat-control", "distanthorizons", "voxy")) require(!loader.isModLoaded(id), "Unexpected " + id);
        validateSelectedProduction();
        String expected = System.getProperty("overhead.qa.expectedEvidenceJarSha256");
        Map<?, ?> harness = EarlyOceanEvidenceIdentity.harness(loader);
        access = ShaderCompatibilityEvidence.Access.create(); owner = Thread.currentThread().threadId(); isolated = true;
        report.put("schemaVersion", 1); report.put("policy", POLICY); report.put("status", "running");
        report.put("productionJarSha256", expected); report.put("qaSourceSha256", harness.get("sourceSha256"));
        report.put("qaClassSha256", harness.get("classSha256")); report.put("roleAbiPolicy", ROLE_POLICY);
        report.put("requestedShaderPack", System.getProperty("overhead.qa.shaderPack"));
        report.put("clockPolicy", ShaderCompatibilityEvidence.CLOCK_POLICY); report.put("worldClosedNormally", false);
        report.put("compatibilityAcceptance", false); report.put("performanceAcceptance", false); report.put("gpuCompletionClaimed", false);
        report.put("sourceScope", "complete-visible-animal-meshes-only-unchanged-original-triangles");
        report.put("compositingLimitation", COMPOSITING); report.put("waterSurfaceIntegrationTested", false);
        report.put("coreSemanticScope", CORE_SCOPE);
    }

    public static boolean shadowPass() { require(access != null, "Unprepared shader observer"); return access.shadowPass(); }
    public static boolean reverseZ() {
        try {
            Object api = access.irisApi;
            Object value = Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("isReverseZDuringShaders").invoke(api);
            require(value instanceof Boolean, "Unknown reverse-depth ABI"); return (boolean) value;
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot read Iris depth convention", error); }
    }
    static Map<String, Object> boundary(Minecraft client) throws Exception {
        require(access != null && isolated && owner == Thread.currentThread().threadId()
                && client.level != null && client.player != null, "Missing diagnostic world/thread");
        Object expanded = OverheadClient.config().expanded(), savedOwner = access.atmosphereOwner.invoke(expanded);
        var saved = new LinkedHashMap<String, Object>();
        saved.put("atmosphereOwner", ((Enum<?>) savedOwner).name()); saved.put("layeredClouds", access.layeredClouds.invoke(expanded));
        saved.put("depthWaterTint", access.depthWaterTint.invoke(expanded)); saved.put("depthWaterStrength", access.depthWaterStrength.invoke(expanded));
        saved.put("activity", OverheadClient.config().get().activity());
        saved.put("settingsMatchProductionDefaults", OverheadClient.config().get().equals(SceneSettings.defaults()) && expanded.equals(ExpandedSettings.defaults()));
        var effective = new LinkedHashMap<String, Object>();
        effective.put("externalAtmosphere", access.usesExternalAtmosphere.invoke(savedOwner, true));
        effective.put("cloudControlReplacingVanilla", access.cloudReplacing.invoke(null));
        effective.put("depthTintEnabled", access.waterEnabled.invoke(access.waterOptions.get(null)));
        effective.put("nativeCloudSetting", client.options.cloudStatus().get().name());
        return Map.of("irisState", access.irisState(System.getProperty("overhead.qa.shaderPack")), "shaderClock", access.clock(),
                "ownership", Map.of("saved", Map.copyOf(saved), "effective", Map.copyOf(effective),
                        "fogEvidence", "source_predicate_only_no_fog_buffer_comparison"),
                "controlsSha256",sha256((OverheadClient.config().get().toString()+"\n"+expanded.toString()).getBytes(StandardCharsets.UTF_8)));
    }
    public static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    static void clear() { isolated = false; access = null; owner = 0; }
    static final class CloudOptionScope {
        static final String POLICY="isolated-vanilla-cloud-fancy-before-capture-and-finally-restore-v1";
        final java.util.function.Supplier<String> read;final java.util.function.Consumer<String> write;final String before;
        final long owner=Thread.currentThread().threadId();boolean configured,closed;String restored;
        CloudOptionScope(java.util.function.Supplier<String> read,java.util.function.Consumer<String> write){
            this.read=read;this.write=write;before=read.get();require(List.of("OFF","FAST","FANCY").contains(before),"Unknown original vanilla cloud option");
        }
        void configure(){require(Thread.currentThread().threadId()==owner&&!closed&&!configured,"Invalid cloud-option setup lifetime/thread");
            write.accept("FANCY");require("FANCY".equals(read.get()),"Vanilla cloud option did not accept FANCY");configured=true;}
        Map<String,Object> restore(){require(Thread.currentThread().threadId()==owner,"Wrong cloud-option cleanup thread");
            if(!closed){write.accept(before);restored=read.get();require(before.equals(restored),"Original vanilla cloud option was not restored");closed=true;}
            return Map.of("policy",POLICY,"before",before,"configured",configured?"FANCY":"UNCONFIGURED","restored",restored,
                    "configuredBeforeEvidence",configured,"restoredFinally",closed);}
    }
    static Vec3d framingPosition(Vec3d school,Vec3d eye,Vec3d foot) {
        require(school!=null&&eye!=null&&foot!=null&&school.isFinite()&&eye.isFinite()&&foot.isFinite(),"Nonfinite framing input");
        double x=eye.x()-school.x(),z=eye.z()-school.z(),length=Math.hypot(x,z);
        require(length>1e-6,"Framing direction is undefined at the school center");
        return new Vec3d(school.x()+x/length*8,foot.y(),school.z()+z/length*8);
    }
    /** Pure bounded selection: input topology coverage only, before any bind, draw or image. */
    static int selectPreparation(java.util.function.IntConsumer productionStep,java.util.function.BooleanSupplier completeTopology,
                                 java.util.function.Supplier<String> missingInputEvidence) {
        require(productionStep!=null && completeTopology!=null && missingInputEvidence!=null,"Missing preparation callbacks");
        for(int tick=1;tick<=240;tick++) {
            productionStep.accept(tick);
            if(tick>=80 && completeTopology.getAsBoolean())return tick;
        }
        throw new IllegalStateException("Shader material diagnostic: no complete admitted topology state by production tick240; prepPolicy="
                +PREPARATION_POLICY+"; prepTickCount=240; "+missingInputEvidence.get());
    }
    public static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException("Shader material diagnostic: " + message); }
}
