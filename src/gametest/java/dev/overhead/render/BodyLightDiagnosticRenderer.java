package dev.overhead.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.*;
import dev.overhead.qa.BodyLightDiagnosticEvidence;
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
import net.minecraft.resources.Identifier;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Constructed experiment only: original selected emitter, original triangles, BODY UV2 only. */
public final class BodyLightDiagnosticRenderer {
    private static final RenderStateDataKey<Draw> KEY=RenderStateDataKey.create(()->"overhead_qa:body_light_diagnostic");
    private static final Binding[][] BINDINGS=new Binding[2][2];
    private static final List<Map<String,Object>> ASSIGNMENTS=new ArrayList<>();
    private static Field actualSetupField,actualPipelineField;
    private static boolean initialized,open;
    private static AmbientSceneSnapshot source;
    private static Object world;
    private static SceneGeometry.Packed packed;
    private static String cameraHash,projectionHash,payloadHash,roleHash;
    private static Map<String,Integer> counts;
    private static Map<String,Object> extraction=Map.of(),latest,bodyAudit,coreAudit;
    private static int block=-1;
    private static long generation,serial,staleCallbacks;
    private static RuntimeException failure;
    private BodyLightDiagnosticRenderer() { }
    static int mask(ShaderMaterialRoles.Role role){return 1<<role.ordinal();}
    private record Binding(RenderType type,RenderPipeline pipeline,String program,boolean completedAssignment) { }
    public static void initialize(){
        require(BodyLightDiagnosticEvidence.requested()&&!initialized,"Duplicate/inactive initialization");
        try{
            Class<?> api=Class.forName("net.irisshaders.iris.api.v0.IrisApi"),program=Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Object instance=api.getMethod("getInstance").invoke(null);
            var assign=api.getMethod("assignPipeline",RenderPipeline.class,program);
            actualSetupField=uniqueField(RenderType.class,RenderSetup.class);actualPipelineField=uniqueField(RenderSetup.class,RenderPipeline.class);
            for(int role=0;role<2;role++)for(int reverse=0;reverse<2;reverse++){
                String name="body_light_"+(role==0?"body":"core")+"_"+reverse;
                RenderPipeline pipeline=RenderPipelines.register(RenderPipeline.builder()
                        .withLocation(Identifier.fromNamespaceAndPath("overhead_qa","pipeline/"+name))
                        .withVertexShader(Identifier.withDefaultNamespace("core/entity")).withFragmentShader(Identifier.withDefaultNamespace("core/entity"))
                        .withShaderDefine("NO_CARDINAL_LIGHTING")
                        .withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                        .withBindGroupLayout(BindGroupLayouts.FOG).withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2)
                        .withVertexBinding(0,DefaultVertexFormat.ENTITY).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
                        .withDepthStencilState(new DepthStencilState(reverse==1?CompareOp.GREATER_THAN_OR_EQUAL:CompareOp.LESS_THAN_OR_EQUAL,false))
                        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build());
                Object actualProgram=program.getField(role==0?"ENTITIES_TRANSLUCENT":"EMISSIVE_ENTITIES").get(null);
                require(actualProgram instanceof Enum<?>,"Unknown actual IrisProgram value");
                assign.invoke(instance,pipeline,actualProgram); // Observe completion before retaining this binding.
                RenderType type=RenderType.create("overhead_qa_"+name,RenderSetup.builder(pipeline).useLightmap().useOverlay()
                        .withTexture("Sampler0",Identifier.fromNamespaceAndPath("overhead","textures/misc/materials.png")).createRenderSetup());
                BINDINGS[role][reverse]=new Binding(type,pipeline,((Enum<?>)actualProgram).name(),true);
                require(actualPipelineField.get(actualSetupField.get(type))==pipeline,"Owned render type does not retain assigned pipeline");
                ASSIGNMENTS.add(Map.of("pipeline",pipeline.getLocation().toString(),"actualProgramValue",((Enum<?>)actualProgram).name(),
                        "completedAssignment",true,"reverseDepth",reverse==1));
            }
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Strict body-light pipeline assignment failed",error);}
        initialized=true;
        LevelExtractionEvents.END_EXTRACTION.register(context->{
            if(!open)return;
            try{
                if(BodyLightDiagnosticEvidence.shadowPass())return;
                var camera=context.levelState().cameraRenderState;if(camera==null||!camera.initialized)return;
                require(Minecraft.getInstance().level==world,"Source world changed");
                require(cameraHash.equals(ShaderMaterialDiagnosticRenderer.cameraHash(camera))
                        &&projectionHash.equals(ShaderMaterialDiagnosticRenderer.projectionHash(camera)),"Anchored camera/projection changed");
                if(packed==null){
                    var result=SceneGeometry.extractSnapshotWithShaderRolesWithinRange(SceneSnapshot.empty(0),source,world,camera,1,
                            context.levelState().skyRenderState.starBrightness,RenderRangePolicy.UNRESTRICTED);
                    var geometry=result.geometry();packed=geometry.translucent();
                    extraction=ShaderMaterialDiagnosticRenderer.extractionEvidence(source,packed,result.counters());
                    require(geometry.solid().vertexCount()==0&&geometry.surface().vertexCount()==0
                            &&packed.hasShaderRoles()&&packed.vertexCount()==source.rawFaces().size()*6,"Original whole-animal extraction lost triangles: "+extraction);
                    counts=ShaderMaterialDiagnosticRenderer.roleCounts(packed);
                    require(counts.get("LEGACY")==0&&counts.get("LIT_BODY")>0&&counts.get("ORGANISM_CORE")>0&&counts.get("SOFT_HALO")>0,"Missing source role coverage");
                    payloadHash=ShaderMaterialDiagnosticRenderer.payloadHash(packed);roleHash=ShaderMaterialDiagnosticRenderer.roleHash(packed);
                }
                if(block>=0)((FabricRenderState)context.levelState()).setData(KEY,new Draw(++serial,generation,block,BodyLightDiagnosticEvidence.reverseZ()));
            }catch(Exception error){fail(error);}
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(context->{
            if(!open||block<0||failure!=null)return;
            try{
                if(BodyLightDiagnosticEvidence.shadowPass())return;
                Draw draw=((FabricRenderState)context.levelState()).getData(KEY);if(draw==null||draw.generation!=generation)return;
                for(int role=0;role<2;role++){
                    int selected=role;Binding actual=BINDINGS[role][draw.reverse?1:0];
                    require(actualPipelineField.get(actualSetupField.get(actual.type))==actual.pipeline,"Submitted RenderType pipeline differs from actual completed assignment");
                    context.submitNodeCollector().submitCustomGeometry(context.poseStack(),actual.type,
                            (pose,consumer)->emit(draw,selected,actual,consumer));
                }
            }catch(Exception error){fail(error);}
        });
    }
    public static void bindCamera(AmbientSceneSnapshot snapshot,Object currentWorld,String actualCamera,String actualProjection){
        require(initialized&&!open&&snapshot!=null&&currentWorld!=null&&snapshot.matchesWorld(currentWorld)
                &&actualCamera!=null&&actualProjection!=null,"Invalid or stale-world camera bind");
        source=snapshot;world=currentWorld;cameraHash=actualCamera;projectionHash=actualProjection;open=true;generation++;serial=0;staleCallbacks=0;failure=null;
    }
    public static boolean ready(){check();return packed!=null;}
    public static void select(int input){check();require(packed!=null&&BodyLightDiagnosticEvidence.blockFloors().contains(input),"Unknown BODY block-light floor");
        block=input;generation++;latest=null;bodyAudit=null;coreAudit=null;}
    public static boolean submitted(){check();return latest!=null;}
    public static List<Map<String,Object>> assignments(){require(initialized&&ASSIGNMENTS.size()==4,"Missing completed initialization assignments");return List.copyOf(ASSIGNMENTS);}
    private static Field uniqueField(Class<?> owner,Class<?> type){
        Field result=null;for(Field field:owner.getDeclaredFields())if(field.getType()==type){require(result==null,"Ambiguous actual program context field");result=field;}
        require(result!=null,"Missing actual program context field");result.setAccessible(true);return result;
    }
    private static void emit(Draw draw,int role,Binding actual,VertexConsumer target){
        if(!open||draw.generation!=generation){staleCallbacks++;return;}
        try{
            require(!BodyLightDiagnosticEvidence.shadowPass()&&Minecraft.getInstance().level==world,"Shadow/stale-world callback");
            require(actual==BINDINGS[role][draw.reverse?1:0]&&actual.completedAssignment,"Unknown actual binding context");
            boolean record=role==0?bodyAudit==null:coreAudit==null;
            LightSink sink=new LightSink(target,role==0?draw.block:null,record);
            ShaderMaterialRoles.Role semantic=role==0?ShaderMaterialRoles.Role.LIT_BODY:ShaderMaterialRoles.Role.ORGANISM_CORE;
            int returned=packed.emitIrisEntitySelected(sink,mask(semantic));
            require(returned==counts.get(semantic.name())&&returned==sink.vertices&&returned>0&&returned%3==0,"Actual selected return/sink/source count differs");
            require(!BodyLightDiagnosticEvidence.shadowPass()&&open&&draw.generation==generation&&Minecraft.getInstance().level==world,"Callback lifecycle changed during return");
            if(record){if(role==0)bodyAudit=sink.audit();else coreAudit=sink.audit();}
            draw.complete(role,actual.program,returned);
            if(draw.complete()){var row=new LinkedHashMap<String,Object>();row.put("frameSerial",draw.serial);row.put("completedMainCalls",2);
                row.put("actualProgramVertices",Map.of(draw.programs[0],draw.returned[0],draw.programs[1],draw.returned[1]));
                row.put("actualEmitterReturns",Map.of("LIT_BODY",draw.returned[0],"ORGANISM_CORE",draw.returned[1],"SOFT_HALO",0,"LEGACY",0));
                row.put("bodyAttributes",bodyAudit);row.put("coreAttributes",coreAudit);row.put("actualProgramObservation","completed-assignPipeline-actual-enum-and-owned-render-type-callback-v1");
                row.put("actualPipelines",Map.of("body",BINDINGS[0][draw.reverse?1:0].pipeline.getLocation().toString(),"core",BINDINGS[1][draw.reverse?1:0].pipeline.getLocation().toString()));
                row.put("shadowCalls",0);row.put("staleCalls",staleCallbacks);row.put("nativeCalls",0);row.put("lodCalls",0);row.put("gpuCompletionClaimed",false);
                row.put("imageFrameBinding","latest-completed-main-frame-at-capture-no-gpu-fence-claim");latest=Map.copyOf(row);}
        }catch(Exception error){fail(error);}
    }
    public static Map<String,Object> capture()throws Exception {
        check();require(latest!=null&&staleCallbacks==0&&source.matchesWorld(world)&&Minecraft.getInstance().level==world,"No clean completed current-world selected callbacks");
        require(payloadHash.equals(ShaderMaterialDiagnosticRenderer.payloadHash(packed))&&roleHash.equals(ShaderMaterialDiagnosticRenderer.roleHash(packed)),"Retained Packed mutated");
        return Map.of("relativePackedSha256",payloadHash,"packedRoleSha256",roleHash,"cameraSha256",cameraHash,"projectionSha256",projectionHash,
                "sourceVertexCounts",counts,"extractionDiagnostics",extraction,"submission",latest,
                "worldIdentity",Map.of("qaWorldOrdinal",1,"snapshotMatchesCapturedWorld",true,"activeWorldMatchesCaptured",true));
    }
    public static Map<String,Object> diagnostics(){return Map.of("extraction",extraction,"staleCallbacks",staleCallbacks,"open",open,"generation",generation);}
    public static void closeCamera(){open=false;generation++;source=null;world=null;packed=null;cameraHash=null;projectionHash=null;payloadHash=null;roleHash=null;
        counts=null;latest=null;bodyAudit=null;coreAudit=null;block=-1;failure=null;extraction=Map.of();}
    private static void fail(Exception error){if(failure==null)failure=error instanceof RuntimeException r?r:new IllegalStateException(error);}
    private static void check(){if(failure!=null)throw failure;}
    static void require(boolean condition,String message){BodyLightDiagnosticEvidence.require(condition,message);}
    static final class Draw {
        final long serial,generation,owner=Thread.currentThread().threadId();final int block;final boolean reverse;
        final int[] returned={-1,-1};final String[] programs=new String[2];
        Draw(long serial,long generation,int block,boolean reverse){this.serial=serial;this.generation=generation;this.block=block;this.reverse=reverse;}
        void complete(int role,String program,int count){require(Thread.currentThread().threadId()==owner&&role>=0&&role<2&&returned[role]<0,"Duplicate/wrong-thread selected return");
            require((role==0?"ENTITIES_TRANSLUCENT":"EMISSIVE_ENTITIES").equals(program)&&count>0&&count%3==0,"Observed actual program/return differs");
            returned[role]=count;programs[role]=program;}
        boolean complete(){return returned[0]>0&&returned[1]>0;}
    }
    /** No triangle replay/filter: every selected original vertex forwards once, preserving the fluent sink chain. */
    static final class LightSink implements VertexConsumer {
        final VertexConsumer root;final Integer bodyBlock;final boolean record;VertexConsumer sink;int vertices;
        final Map<String,ByteArrayOutputStream> streams=new LinkedHashMap<>();
        final Map<String,Integer> sourceLights=new TreeMap<>(),forwardedLights=new TreeMap<>(),lightDeltas=new TreeMap<>(),alpha=new TreeMap<>();
        LightSink(VertexConsumer root,Integer bodyBlock,boolean record){require(root!=null&&(bodyBlock==null||BodyLightDiagnosticEvidence.blockFloors().contains(bodyBlock)),"Unknown light sink/input");
            this.root=root;this.bodyBlock=bodyBlock;this.record=record;if(record)for(String name:List.of("position","color","uv","overlay","normal","light"))streams.put(name,new ByteArrayOutputStream());}
        void ints(String stream,int...values){if(!record)return;try{var out=new DataOutputStream(streams.get(stream));for(int value:values)out.writeInt(value);}catch(IOException impossible){throw new AssertionError(impossible);}}
        void floats(String stream,float...values){if(!record)return;int[] bits=new int[values.length];for(int i=0;i<values.length;i++)bits[i]=Float.floatToRawIntBits(values[i]);ints(stream,bits);}
        void next(VertexConsumer value){require(value!=null,"Fluent consumer returned null");sink=value;}
        @Override public VertexConsumer addVertex(float x,float y,float z){require(++vertices<=1_000_000,"Light sink bound exceeded");next(root.addVertex(x,y,z));floats("position",x,y,z);return this;}
        @Override public VertexConsumer setColor(int value){next(sink.setColor(value));ints("color",value);if(record)alpha.merge(Integer.toString(value>>>24),1,Integer::sum);return this;}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){next(sink.setColor(r,g,b,a));ints("color",r,g,b,a);if(record)alpha.merge(Integer.toString(a),1,Integer::sum);return this;}
        @Override public VertexConsumer setUv(float u,float v){next(sink.setUv(u,v));floats("uv",u,v);return this;}
        @Override public VertexConsumer setUv1(int u,int v){next(sink.setUv1(u,v));ints("overlay",u,v);return this;}
        @Override public VertexConsumer setUv2(int u,int v){require(u>=0&&u<=240&&u%16==0&&(bodyBlock==null||v==240),"Unexpected original BODY light input");
            int output=bodyBlock==null?u:Math.max(u,bodyBlock);next(sink.setUv2(output,v));ints("light",output,v);
            if(record){sourceLights.merge(u+","+v,1,Integer::sum);forwardedLights.merge(output+","+v,1,Integer::sum);lightDeltas.merge(Integer.toString(output-u),1,Integer::sum);}return this;}
        @Override public VertexConsumer setUv3(float u,float v){next(sink.setUv3(u,v));floats("overlay",u,v);return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z){next(sink.setNormal(x,y,z));floats("normal",x,y,z);return this;}
        @Override public VertexConsumer setLineWidth(float width){next(sink.setLineWidth(width));floats("overlay",width);return this;}
        Map<String,Object> audit()throws Exception {
            require(record&&vertices>0,"Missing recorded selected stream");var hashes=new LinkedHashMap<String,String>();
            for(var entry:streams.entrySet())hashes.put(entry.getKey()+"Sha256",ShaderMaterialDiagnosticEvidence.sha256(entry.getValue().toByteArray()));
            return Map.of("vertices",vertices,"attributeSha256",Map.copyOf(hashes),"sourceLightDistribution",Map.copyOf(sourceLights),
                    "forwardedLightDistribution",Map.copyOf(forwardedLights),"blockLightDeltaDistribution",Map.copyOf(lightDeltas),
                    "sourceAlphaDistribution",Map.copyOf(alpha),"onlyBodyUv2Changed",true);
        }
    }
}
