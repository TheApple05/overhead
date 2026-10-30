package dev.overhead.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.overhead.qa.ShaderMaterialDiagnosticEvidence;
import dev.overhead.scene.SceneSnapshot;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** QA-only fixed animal geometry. No production route, geometry generator or GPU resource is replaced. */
public final class ShaderMaterialDiagnosticRenderer {
    public enum Route { ENTITY("ENTITIES_TRANSLUCENT"), PARTICLE("PARTICLES_TRANSLUCENT"), EMISSIVE("EMISSIVE_ENTITIES");
        public final String program; Route(String program) { this.program=program; } }
    private static final RenderStateDataKey<FrameDraw> KEY = RenderStateDataKey.create(() -> "overhead_qa:material_diagnostic");
    private static final RenderType[][] TYPES = new RenderType[3][2];
    private static boolean initialized, open;
    private static AmbientSceneSnapshot source;
    private static Object world;
    private static SceneGeometry.Packed frozen;
    private static String payloadHash, roleHash, cameraHash, projectionHash;
    private static String bindingCameraHash,bindingProjectionHash;
    private static Map<String,Object> extractionDiagnostics=Map.of();
    private static Map<String, Integer> counts;
    private static Route route;
    private static boolean halo;
    private static long serial, generation;
    private static Map<String, Object> latest;
    private static RuntimeException failure;
    private ShaderMaterialDiagnosticRenderer() { }

    public static void initialize() {
        require(ShaderMaterialDiagnosticEvidence.requested() && !initialized, "Duplicate/inactive pipeline initialization");
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> program = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object instance = api.getMethod("getInstance").invoke(null);
            var assign = api.getMethod("assignPipeline", RenderPipeline.class, program);
            for (Route value : Route.values()) for (int reverse=0; reverse<2; reverse++) {
                boolean particle=value==Route.PARTICLE;
                String name="material_"+value.name().toLowerCase()+"_"+reverse;
                RenderPipeline pipeline=RenderPipelines.register(RenderPipeline.builder()
                        .withLocation(Identifier.fromNamespaceAndPath("overhead_qa", "pipeline/"+name))
                        .withVertexShader(Identifier.withDefaultNamespace(particle ? "core/particle" : "core/entity"))
                        .withFragmentShader(Identifier.withDefaultNamespace(particle ? "core/particle" : "core/entity"))
                        .withShaderDefine("NO_CARDINAL_LIGHTING")
                        .withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                        .withBindGroupLayout(BindGroupLayouts.FOG)
                        .withBindGroupLayout(particle ? BindGroupLayouts.SAMPLER0_SAMPLER2 : BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2)
                        .withVertexBinding(0, particle ? DefaultVertexFormat.PARTICLE : DefaultVertexFormat.ENTITY)
                        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
                        .withDepthStencilState(new DepthStencilState(reverse==1 ? CompareOp.GREATER_THAN_OR_EQUAL : CompareOp.LESS_THAN_OR_EQUAL, false))
                        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build());
                assign.invoke(instance, pipeline, program.getField(value.program).get(null));
                var setup=RenderSetup.builder(pipeline).useLightmap().withTexture("Sampler0",
                        Identifier.fromNamespaceAndPath("overhead", "textures/misc/materials.png"));
                if(!particle)setup.useOverlay();
                TYPES[value.ordinal()][reverse]=RenderType.create("overhead_qa_"+name,setup.createRenderSetup());
            }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("Cannot register strict diagnostic Iris pipelines",error); }
        initialized=true;
        LevelExtractionEvents.END_EXTRACTION.register(context -> {
            if(!open || source==null)return;
            try {
                if(ShaderMaterialDiagnosticEvidence.shadowPass())return;
                var camera=context.levelState().cameraRenderState;
                if(camera==null || !camera.initialized)return;
                require(Minecraft.getInstance().level==world,"Diagnostic world changed");
                String actualCamera=cameraHash(camera), actualProjection=projectionHash(camera);
                require(bindingCameraHash==null || bindingCameraHash.equals(actualCamera) && bindingProjectionHash.equals(actualProjection),"Settled framing camera/projection changed before bind");
                if(frozen==null) {
                    var extraction=SceneGeometry.extractSnapshotWithShaderRolesWithinRange(SceneSnapshot.empty(0),source,world,camera,1,
                            context.levelState().skyRenderState.starBrightness,RenderRangePolicy.UNRESTRICTED);
                    var geometry=extraction.geometry();
                    extractionDiagnostics=extractionEvidence(source,geometry.translucent(),extraction.counters());
                    require(geometry.solid().vertexCount()==0 && geometry.surface().vertexCount()==0,"Unexpected non-animal material phase");
                    frozen=geometry.translucent(); require(frozen.vertexCount()>0 && frozen.vertexCount()%3==0 && frozen.hasShaderRoles(),"Missing complete tagged animal payload");
                    require(frozen.vertexCount()==source.rawFaces().size()*6,"The fixed camera clipped or budget-rejected original animal triangles: "+extractionDiagnostics);
                    counts=roleCounts(frozen); require(counts.get("LEGACY")==0 && counts.get("LIT_BODY")>0
                            && counts.get("ORGANISM_CORE")>0 && counts.get("SOFT_HALO")>0,"Incomplete animal semantic layout");
                    payloadHash=payloadHash(frozen); roleHash=roleHash(frozen); cameraHash=actualCamera; projectionHash=actualProjection;
                }
                require(cameraHash.equals(actualCamera) && projectionHash.equals(actualProjection),"Fixed camera/projection drifted");
                if(route!=null)((FabricRenderState)context.levelState()).setData(KEY,
                        new FrameDraw(++serial,generation,route,halo,ShaderMaterialDiagnosticEvidence.reverseZ(),counts));
            } catch(Exception error) { fail(error); }
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            if(!open || route==null || failure!=null)return;
            try {
                if(ShaderMaterialDiagnosticEvidence.shadowPass())return;
                FrameDraw draw=((FabricRenderState)context.levelState()).getData(KEY);
                if(draw==null || draw.generation!=generation)return;
                // Entity reference stays one unchanged, globally sorted callback. Other routes
                // necessarily partition translucent geometry and can change compositing order.
                context.submitNodeCollector().submitCustomGeometry(context.poseStack(), TYPES[Route.ENTITY.ordinal()][draw.reverse?1:0],
                        (pose,consumer) -> emit(draw,Route.ENTITY,consumer));
                if(draw.route!=Route.ENTITY)context.submitNodeCollector().submitCustomGeometry(context.poseStack(),TYPES[draw.route.ordinal()][draw.reverse?1:0],
                        (pose,consumer) -> emit(draw,draw.route,consumer));
            }catch(Exception error){fail(error);}
        });
    }

    public static void bind(AmbientSceneSnapshot snapshot,Object currentWorld) {
        bind(snapshot,currentWorld,null,null);
    }
    public static void bind(AmbientSceneSnapshot snapshot,Object currentWorld,String settledCameraHash,String settledProjectionHash) {
        require(initialized && !open && snapshot!=null && currentWorld!=null,"Invalid fixed-scene bind");
        require(settledCameraHash==null && settledProjectionHash==null || settledCameraHash!=null && settledProjectionHash!=null,"Incomplete framing binding");
        source=snapshot;world=currentWorld;open=true;failure=null;serial=0;generation++;
        bindingCameraHash=settledCameraHash;bindingProjectionHash=settledProjectionHash;extractionDiagnostics=Map.of();
    }
    public static boolean ready() { check();return frozen!=null; }
    public static void select(Route core,boolean showHalo) { check();require(frozen!=null,"Geometry not frozen");route=core;halo=showHalo;generation++;latest=null; }
    public static boolean submitted() { check();return latest!=null; }
    public static Map<String,Object> capture() throws Exception {
        check();require(latest!=null,"No completed diagnostic main frame");
        require(payloadHash.equals(payloadHash(frozen)) && roleHash.equals(roleHash(frozen)),"Frozen geometry was modified");
        return Map.of("payloadSha256",payloadHash,"roleSha256",roleHash,"cameraSha256",cameraHash,"projectionSha256",projectionHash,
                "sourceVertexCounts",counts,"submission",latest);
    }
    public static Map<String,Object> diagnostics() { return extractionDiagnostics; }
    /** Actual last main render state and player pose; reads no terrain and changes no camera values. */
    public static Map<String,Object> cameraEvidence() throws Exception {
        var client=Minecraft.getInstance();require(client.level!=null && client.player!=null,"Missing framing camera world");
        var camera=client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        require(camera!=null && camera.initialized && camera.viewRotationMatrix.isFinite() && camera.projectionMatrix.isFinite(),"Uninitialized/nonfinite framing camera");
        return Map.of("player",position(client.player.position().x,client.player.position().y,client.player.position().z),
                "eye",position(client.player.getEyePosition().x,client.player.getEyePosition().y,client.player.getEyePosition().z),
                "camera",position(camera.pos.x(),camera.pos.y(),camera.pos.z()),"cameraSha256",cameraHash(camera),"projectionSha256",projectionHash(camera),
                "renderFrame",OverheadRenderer.renderCapabilities().frame());
    }
    private static Map<String,Double> position(double x,double y,double z){require(Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z),"Nonfinite framing position");return Map.of("x",x,"y",y,"z",z);}
    static Map<String,Object> extractionEvidence(AmbientSceneSnapshot source,SceneGeometry.Packed packed,AmbientSceneSnapshot.FrameCounters c) {
        int zeroAlpha=0,nonfinite=0;
        for(AmbientQuad q:source.rawFaces()) {
            if((q.argb()|q.colorB()|q.colorC()|q.colorD())>>>24==0)zeroAlpha++;
            if(!q.a().isFinite()||!q.b().isFinite()||!q.c().isFinite()||!q.d().isFinite())nonfinite++;
        }
        var counters=new LinkedHashMap<String,Object>();counters.put("generation",c.generation());counters.put("sourcePrefixFaces",c.sourcePrefixFaces());
        counters.put("groupsTested",c.groupsTested());counters.put("groupsRejected",c.groupsRejected());counters.put("facesRejectedByGroups",c.facesRejectedByGroups());
        counters.put("unknownBoundsGroups",c.unknownBoundsGroups());counters.put("invalidMetadataBatches",c.invalidMetadataBatches());
        counters.put("animalsRejectedBySourceCap",c.animalsRejectedBySourceCap());counters.put("animalsRejectedByOutputBudget",c.animalsRejectedByOutputBudget());
        counters.put("facesDeliveredToInterpolation",c.facesDeliveredToInterpolation());counters.put("interpolatedVertices",c.interpolatedVertices());counters.put("staleWorld",c.staleWorld());
        return Map.of("sourceQuads",source.rawFaces().size(),"expectedVertices",source.rawFaces().size()*6,"actualVertices",packed.vertexCount(),
                "sourceZeroAlphaQuads",zeroAlpha,"sourceNonfiniteQuads",nonfinite,"snapshotCounters",Map.copyOf(counters));
    }
    public static void close() { open=false;generation++;source=null;world=null;frozen=null;route=null;latest=null;counts=null;failure=null;
        payloadHash=null;roleHash=null;cameraHash=null;projectionHash=null;bindingCameraHash=null;bindingProjectionHash=null;extractionDiagnostics=Map.of(); }
    private static void emit(FrameDraw frame,Route actual,VertexConsumer consumer) {
        if(!open || frame.generation!=generation)return;
        try {
            require(!ShaderMaterialDiagnosticEvidence.shadowPass(),"Diagnostic emitter entered a shadow pass");
            Gate gate=new Gate(consumer,frozen,frame.route,actual,frame.halo);
            if(actual==Route.PARTICLE)frozen.emitIrisParticle(gate);else frozen.emitIrisEntity(gate);
            gate.finish();require(!ShaderMaterialDiagnosticEvidence.shadowPass(),"Diagnostic emitter returned in a shadow pass");
            frame.complete(actual,gate.forwarded);
            if(frame.evidence!=null)latest=frame.evidence;
        }catch(Exception error){fail(error);}
    }
    private static void fail(Exception error) { if(failure==null)failure=error instanceof RuntimeException r ? r : new IllegalStateException(error); }
    private static void check() { if(failure!=null)throw failure; }
    static void require(boolean condition,String message) { ShaderMaterialDiagnosticEvidence.require(condition,message); }
    static Map<String,Integer> roleCounts(SceneGeometry.Packed packed) {
        var result=new LinkedHashMap<String,Integer>();for(var value:ShaderMaterialRoles.Role.values())result.put(value.name(),packed.vertexCountForRole(value));return Map.copyOf(result);
    }
    static String payloadHash(SceneGeometry.Packed packed) throws Exception {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        for(String name:new String[]{"positions","colors","uv","shaderLight"}) {
            Field field=SceneGeometry.Packed.class.getDeclaredField(name);field.setAccessible(true);Object data=field.get(packed);
            out.writeUTF(name);if(data==null){out.writeInt(-1);continue;}
            if(data instanceof float[] values){out.writeInt(values.length);for(float value:values)out.writeInt(Float.floatToRawIntBits(value));}
            else if(data instanceof int[] values){out.writeInt(values.length);for(int value:values)out.writeInt(value);}
            else if(data instanceof byte[] values){out.writeInt(values.length);out.write(values);}
            else throw new IllegalStateException("Unknown packed raw payload field");
        }
        return ShaderMaterialDiagnosticEvidence.sha256(bytes.toByteArray());
    }
    static String roleHash(SceneGeometry.Packed packed) throws Exception {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);out.writeInt(packed.vertexCount());
        for(int t=0;t<packed.vertexCount()/3;t++)out.writeUTF(packed.roleAtTriangle(t).name());
        return ShaderMaterialDiagnosticEvidence.sha256(bytes.toByteArray());
    }
    private static String cameraHash(CameraRenderState camera) throws Exception {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        out.writeLong(Double.doubleToRawLongBits(camera.pos.x()));out.writeLong(Double.doubleToRawLongBits(camera.pos.y()));out.writeLong(Double.doubleToRawLongBits(camera.pos.z()));
        for(float value:camera.viewRotationMatrix.get(new float[16]))out.writeInt(Float.floatToRawIntBits(value));
        out.writeLong(Double.doubleToRawLongBits(camera.depthFar));
        var window=Minecraft.getInstance().getWindow();out.writeInt(window.getWidth());out.writeInt(window.getHeight());
        return ShaderMaterialDiagnosticEvidence.sha256(bytes.toByteArray());
    }
    private static String projectionHash(CameraRenderState camera) throws Exception {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        for(float value:camera.projectionMatrix.get(new float[16]))out.writeInt(Float.floatToRawIntBits(value));
        return ShaderMaterialDiagnosticEvidence.sha256(bytes.toByteArray());
    }
    static final class FrameDraw {
        final long serial,generation,owner=Thread.currentThread().threadId();final Route route;final boolean halo,reverse;
        final Map<String,Integer> sourceCounts;Map<String,Object> evidence;
        final int[] vertices=new int[4],calls=new int[3],routeVertices=new int[3];int completed;
        FrameDraw(long serial,long generation,Route route,boolean halo,boolean reverse,Map<String,Integer> sourceCounts){
            this.serial=serial;this.generation=generation;this.route=route;this.halo=halo;this.reverse=reverse;this.sourceCounts=Map.copyOf(sourceCounts);}
        void complete(Route actual,int[] forwarded) {
            require(owner==Thread.currentThread().threadId() && calls[actual.ordinal()]==0 && evidence==null,"Duplicate/wrong-thread diagnostic return");
            require((actual==Route.ENTITY || actual==route) && forwarded.length==4,"Unrequested diagnostic route/role array");
            calls[actual.ordinal()]++;completed++;int sum=0;for(int i=0;i<vertices.length;i++){vertices[i]+=forwarded[i];sum+=forwarded[i];}
            require(sum>0 && sum%3==0,"Empty/incomplete completed role callback");routeVertices[actual.ordinal()]=sum;
            if(completed!=(route==Route.ENTITY?1:2))return;
            var byRole=new LinkedHashMap<String,Integer>();for(var value:ShaderMaterialRoles.Role.values()){
                int expected=value==ShaderMaterialRoles.Role.SOFT_HALO&&!halo?0:sourceCounts.get(value.name());
                require(vertices[value.ordinal()]==expected,"Completed forwarded role counts differ");byRole.put(value.name(),vertices[value.ordinal()]);}
            var result=new LinkedHashMap<String,Object>();result.put("frameSerial",serial);result.put("completedMainCalls",completed);
            result.put("completedForwardedVertices",Arrays.stream(vertices).sum());result.put("completedVertexCounts",Map.copyOf(byRole));
            result.put("routeCalls",Map.of("entity",calls[0],"particle",calls[1],"emissive",calls[2]));
            result.put("routeVertices",Map.of("entity",routeVertices[0],"particle",routeVertices[1],"emissive",routeVertices[2]));
            result.put("shadowCalls",0);result.put("nativeCalls",0);result.put("lodCalls",0);result.put("gpuCompletionClaimed",false);
            result.put("imageFrameBinding","latest-completed-main-frame-at-capture-no-gpu-fence-claim");evidence=Map.copyOf(result);
        }
    }
    /** Replay the entire original stream; forward every attribute only for selected complete triangles. */
    static final class Gate implements VertexConsumer {
        final VertexConsumer target;final SceneGeometry.Packed packed;final Route core,actual;final boolean halo;
        final int[] forwarded=new int[4];int visited;boolean accept;VertexConsumer sink;
        Gate(VertexConsumer target,SceneGeometry.Packed packed,Route core,Route actual,boolean halo){this.target=target;this.packed=packed;this.core=core;this.actual=actual;this.halo=halo;}
        void finish(){require(visited==packed.vertexCount() && visited%3==0,"Incomplete original payload replay");}
        @Override public VertexConsumer addVertex(float x,float y,float z){require(visited<packed.vertexCount(),"Replay overflow");var role=packed.roleAtTriangle(visited/3);
            accept=(role!=ShaderMaterialRoles.Role.SOFT_HALO||halo)&&(role==ShaderMaterialRoles.Role.ORGANISM_CORE?core:Route.ENTITY)==actual;
            visited++;sink=accept?target.addVertex(x,y,z):null;if(accept){require(sink!=null,"Missing accepted vertex sink");forwarded[role.ordinal()]++;}return this;}
        private void advance(VertexConsumer next){require(next!=null,"Missing fluent attribute sink");sink=next;}
        @Override public VertexConsumer setColor(int value){if(accept)advance(sink.setColor(value));return this;}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){if(accept)advance(sink.setColor(r,g,b,a));return this;}
        @Override public VertexConsumer setUv(float u,float v){if(accept)advance(sink.setUv(u,v));return this;}
        @Override public VertexConsumer setUv1(int u,int v){if(accept)advance(sink.setUv1(u,v));return this;}
        @Override public VertexConsumer setUv2(int u,int v){if(accept)advance(sink.setUv2(u,v));return this;}
        @Override public VertexConsumer setUv3(float u,float v){if(accept)advance(sink.setUv3(u,v));return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z){if(accept)advance(sink.setNormal(x,y,z));return this;}
        @Override public VertexConsumer setLineWidth(float width){if(accept)advance(sink.setLineWidth(width));return this;}
    }
}
