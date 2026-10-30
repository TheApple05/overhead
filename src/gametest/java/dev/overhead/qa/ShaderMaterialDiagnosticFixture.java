package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import dev.overhead.environment.BioluminescentSwarm;
import dev.overhead.environment.OceanWildlifeGeometry;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.AmbientSceneSnapshot;
import dev.overhead.render.ShaderMaterialDiagnosticRenderer;
import dev.overhead.render.ShaderMaterialRoles;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Six originals at ONE constructed station. This never runs natural visibility certification. */
public final class ShaderMaterialDiagnosticFixture {
    private ShaderMaterialDiagnosticFixture() { }
    public static void run(ClientGameTestContext context,Path output) throws Exception {
        ShaderMaterialDiagnosticEvidence.validateRequestedMode();Files.createDirectories(output);
        var report=new LinkedHashMap<String,Object>();var frames=new ArrayList<Map<String,Object>>();report.put("frames",frames);
        boolean hud=context.computeOnClient(client->client.gui.hud.isHidden());
        var cloudOption=context.computeOnClient(client->new ShaderMaterialDiagnosticEvidence.CloudOptionScope(
                ()->client.options.cloudStatus().get().name(),value->client.options.cloudStatus().set(CloudStatus.valueOf(value))));
        BioluminescentSwarm[] owned=new BioluminescentSwarm[1];
        try {
            context.runOnClient(client->{try {cloudOption.configure();ShaderMaterialDiagnosticEvidence.prepare(report);if(!client.gui.hud.isHidden())client.gui.hud.toggle();}
                catch(Exception error){throw new IllegalStateException(error);}});
            try(TestSingleplayerContext world=context.worldBuilder().adjustSettings(creation->{
                creation.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);creation.setSeed("683015");
                creation.getNormalPresetList().stream().filter(p->p.preset().is(WorldPresets.FLAT)).findFirst().ifPresent(creation::setWorldType);
            }).create()) {
                var station=BioluminescentVisualFixture.prepareMaterialAnimals(context,world);owned[0]=station.swarm();
                Source source=context.computeOnClient(client->selectSource(owned[0],true));
                var selection=new LinkedHashMap<String,Object>(source.selection);
                selection.put("prepTickCount",station.prepTickCount());selection.put("prepPolicy",ShaderMaterialDiagnosticEvidence.PREPARATION_POLICY);
                report.put("sourceSelection",Map.copyOf(selection));
                Map<String,Object> framing=frameSource(context,world,source,report);report.put("framing",framing);
                var finalCamera=(Map<?,?>)framing.get("final");
                context.runOnClient(client->{report.put("sourceValidation",BioluminescentVisualFixture.validateMaterialSource(client,source.faces));
                    ShaderMaterialDiagnosticRenderer.bind(source.snapshot,client.level,(String)finalCamera.get("cameraSha256"),(String)finalCamera.get("projectionSha256"));});
                context.waitFor(client->ShaderMaterialDiagnosticRenderer.ready(),160);
                Map<String,Object> previousBoundary=null;
                for(int index=0;index<6;index++) {
                    int sequence=index;boolean halo=index<3;var route=ShaderMaterialDiagnosticRenderer.Route.values()[index%3];
                    context.runOnClient(client->ShaderMaterialDiagnosticRenderer.select(route,halo));
                    context.waitFor(client->ShaderMaterialDiagnosticRenderer.submitted(),80);
                    context.waitTicks(24); // Same bounded live-history interval; not a pixel equality test.
                    Map<String,Object> validation=context.computeOnClient(client->BioluminescentVisualFixture.validateMaterialSource(client,source.faces));
                    String name=ShaderMaterialDiagnosticEvidence.NAMES.get(index);
                    Path image=context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withDestinationDir(output).withSize(1920,1080).withDeltaTicks(0));
                    var frame=new LinkedHashMap<String,Object>();frame.put("name",name);frame.put("coreRoute",route.program);frame.put("haloVisible",halo);
                    frame.put("bodyRoute","ENTITIES_TRANSLUCENT");frame.put("haloRoute","ENTITIES_TRANSLUCENT");
                    frame.put("referenceOriginalSingleCallback",index==0);frame.put("screenshot",image.toString());frame.put("sourceValidation",validation);
                    context.runOnClient(client->{try {frame.putAll(ShaderMaterialDiagnosticRenderer.capture());frame.putAll(ShaderMaterialDiagnosticEvidence.boundary(client));frame.putAll(sourceIdentity(source));
                        frame.put("playerAnchor",ShaderMaterialPlayerAnchor.snapshot(client));}
                        catch(Exception error){throw new IllegalStateException(error);}});
                    if(previousBoundary!=null)verifyFixed(previousBoundary,frame);
                    require(frames.size()==sequence,"Capture order changed");frames.add(Map.copyOf(frame));previousBoundary=frame;
                }
                context.runOnClient(client->{report.put("playerAnchor",ShaderMaterialPlayerAnchor.close(client));report.put("extractionDiagnostics",ShaderMaterialDiagnosticRenderer.diagnostics());ShaderMaterialDiagnosticRenderer.close();});
                world.getServer().runCommand("tick unfreeze");
            }
            report.put("worldClosedNormally",true);report.put("status","captures_completed_requires_visual_review");
        }catch(Exception|AssertionError error){report.put("status","failed");report.put("failure",error.toString());throw error;}
        finally {
            try {context.runOnClient(client->{try{if(!report.containsKey("extractionDiagnostics"))report.put("extractionDiagnostics",ShaderMaterialDiagnosticRenderer.diagnostics());
                if(!report.containsKey("playerAnchor"))report.put("playerAnchor",ShaderMaterialPlayerAnchor.clear());
                ShaderMaterialDiagnosticRenderer.close();if(owned[0]!=null)owned[0].clear();
                ShaderMaterialDiagnosticEvidence.clear();if(client.gui.hud.isHidden()!=hud)client.gui.hud.toggle();}
                finally{report.put("cloudOptionSetup",cloudOption.restore());}});}
            finally {Files.writeString(output.resolve("shader-material-diagnostic-report.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));}
        }
    }
    static void verifyFixed(Map<String,Object> before,Map<String,Object> after) {
        for(String key:List.of("payloadSha256","roleSha256","cameraSha256","projectionSha256","sourcePoseSha256","sourceRoleSha256","controlsSha256","sourceVertexCounts","ownership","sourceValidation"))
            require(before.get(key).equals(after.get(key)),"Fixed material input drifted: "+key);
        var clock=(Map<?,?>)after.get("shaderClock");var old=(Map<?,?>)before.get("shaderClock");
        require(((Number)clock.get("frameTimeCounter")).doubleValue()>((Number)old.get("frameTimeCounter")).doubleValue(),"Live shader clock froze/reset");
    }
    private record Source(List<AmbientQuad> faces,List<AmbientSceneSnapshot.Range> ranges,Vec3d center,AmbientSceneSnapshot snapshot,Map<String,Object> selection) { }
    private static Map<String,Object> frameSource(ClientGameTestContext context,TestSingleplayerContext world,Source source,Map<String,Object> report) throws Exception {
        Map<String,Object> identity=sourceIdentity(source);
        Map<String,Object> raw=context.computeOnClient(client->{try{return ShaderMaterialDiagnosticRenderer.cameraEvidence();}catch(Exception error){throw new IllegalStateException(error);}});
        var result=new LinkedHashMap<String,Object>();result.put("policy",ShaderMaterialDiagnosticEvidence.FRAMING_POLICY);result.put("schoolCenter",position(source.center));
        result.put("rawPreHold",raw);result.put("initialSourcePoseSha256",identity.get("sourcePoseSha256"));result.put("initialSourceRoleSha256",identity.get("sourceRoleSha256"));
        report.put("framing",result);
        Vec3d rawFoot=point((Map<?,?>)raw.get("player"));
        context.runOnClient(client->ShaderMaterialPlayerAnchor.start(client,rawFoot,client.player.getYRot(),client.player.getXRot()));
        var readiness=new ShaderMaterialPlayerAnchor.Readiness();
        context.waitFor(client->{try{
            Map<String,Object> anchor=ShaderMaterialPlayerAnchor.snapshot(client),camera=ShaderMaterialDiagnosticRenderer.cameraEvidence();
            result.put("initialHoldLastObservation",camera);
            boolean ready=readiness.poll(((Number)anchor.get("endClientTicks")).longValue(),((Number)camera.get("renderFrame")).longValue(),
                    point((Map<?,?>)camera.get("camera")),point((Map<?,?>)camera.get("eye")));
            if(ready)result.remove("initialHoldLastObservation");return ready;
        }catch(Exception error){throw new IllegalStateException(error);}},80);
        result.put("initialHoldReadiness",readiness.report());
        Map<String,Object> initial=context.computeOnClient(client->{try{return ShaderMaterialDiagnosticRenderer.cameraEvidence();}catch(Exception error){throw new IllegalStateException(error);}});
        result.put("initial",initial);
        require(Math.abs(point((Map<?,?>)initial.get("player")).y()-rawFoot.y())<=1e-6
                &&Math.abs(point((Map<?,?>)initial.get("eye")).y()-point((Map<?,?>)raw.get("eye")).y())<=1e-6,"Initial player hold changed original foot/eye height");
        Vec3d foot=point((Map<?,?>)initial.get("player")),eye=point((Map<?,?>)initial.get("eye"));
        Vec3d destination=ShaderMaterialDiagnosticEvidence.framingPosition(source.center,eye,foot);
        Vec3d plannedEye=new Vec3d(destination.x(),eye.y(),destination.z());
        context.runOnClient(client->validateCamera(client,plannedEye));
        double dx=source.center.x()-plannedEye.x(),dy=source.center.y()-plannedEye.y(),dz=source.center.z()-plannedEye.z();
        float yaw=(float)Math.toDegrees(Math.atan2(-dx,dz)),pitch=(float)-Math.toDegrees(Math.atan2(dy,Math.hypot(dx,dz)));
        context.runOnClient(client->{result.put("initialPlayerHold",ShaderMaterialPlayerAnchor.close(client));
            ShaderMaterialPlayerAnchor.start(client,destination,yaw,pitch);});
        world.getServer().runCommand("tp @p "+destination.x()+" "+destination.y()+" "+destination.z()+" "+yaw+" "+pitch);
        world.getServer().runCommand("tick step 6");context.waitTicks(12);
        context.waitFor(client->client.player!=null&&client.player.position().distanceTo(new net.minecraft.world.phys.Vec3(destination.x(),destination.y(),destination.z()))<1e-5,80);
        context.waitTicks(40);
        Map<String,Object> end=context.computeOnClient(client->{try {
            var value=ShaderMaterialDiagnosticRenderer.cameraEvidence();validateCamera(client,point((Map<?,?>)value.get("camera")));
            validateCamera(client,point((Map<?,?>)value.get("eye")));return value;
        }catch(Exception error){throw new IllegalStateException(error);}});
        result.put("final",end);
        Map<String,Object> after=sourceIdentity(source);require(identity.equals(after),"Original source pose/roles changed during framing");
        result.put("finalSourcePoseSha256",after.get("sourcePoseSha256"));result.put("finalSourceRoleSha256",after.get("sourceRoleSha256"));
        Vec3d finalFoot=point((Map<?,?>)end.get("player")),finalEye=point((Map<?,?>)end.get("eye")),camera=point((Map<?,?>)end.get("camera"));
        require(Math.abs(finalFoot.y()-foot.y())<=1e-6&&Math.abs(finalEye.y()-eye.y())<=1e-6
                &&Math.abs(camera.y()-point((Map<?,?>)initial.get("camera")).y())<=1e-4,"Framing changed foot/eye/camera height");
        double distance=Math.hypot(camera.x()-source.center.x(),camera.z()-source.center.z());
        require(Math.abs(distance-8)<=1e-4&&Math.abs(Math.hypot(finalEye.x()-source.center.x(),finalEye.z()-source.center.z())-8)<=1e-4,"Actual camera did not reach fixed8-block framing");
        result.put("horizontalDistance",distance);
        result.put("insideKnownPool",true);result.put("cameraLoadedSourceWater",true);result.put("sourceUnchanged",true);result.put("noSourceRegenerationAfterSelection",true);
        return Map.copyOf(result);
    }
    private static void validateCamera(Minecraft client,Vec3d position) {
        require(position.isFinite()&&position.x()>=180&&position.x()<212&&position.z()>=-16&&position.z()<16&&position.y()>=75&&position.y()<80,"Framing camera is outside the known source-water pool");
        BioluminescentVisualFixture.requireSourceWater(client,BlockPos.containing(position.x(),position.y(),position.z()),"Framing camera");
    }
    private static Vec3d point(Map<?,?> value){return new Vec3d(((Number)value.get("x")).doubleValue(),((Number)value.get("y")).doubleValue(),((Number)value.get("z")).doubleValue());}
    private static Map<String,Double> position(Vec3d value){return Map.of("x",value.x(),"y",value.y(),"z",value.z());}
    private static Map<String,Object> sourceIdentity(Source source) throws Exception {
        return rawSourceIdentity(source.faces,source.ranges);
    }
    /** Camera-independent original source bytes; useful to the pure packaged regression too. */
    public static Map<String,Object> rawSourceIdentity(List<AmbientQuad> faces,List<AmbientSceneSnapshot.Range> ranges) throws Exception {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);out.writeInt(faces.size());
        for(AmbientQuad q:faces) {
            for(Vec3d p:List.of(q.a(),q.b(),q.c(),q.d()))writePoint(out,p);
            out.writeInt(q.argb());out.writeInt(q.colorB());out.writeInt(q.colorC());out.writeInt(q.colorD());
            out.writeBoolean(q.emissive());out.writeBoolean(q.afterTerrain());out.writeUTF(q.material().name());out.writeInt(q.frame());
            out.writeBoolean(q.previous()!=null);if(q.previous()!=null)for(Vec3d p:List.of(q.previous().a(),q.previous().b(),q.previous().c(),q.previous().d()))writePoint(out,p);
            out.writeBoolean(q.uvRect()!=null);if(q.uvRect()!=null){out.writeInt(Float.floatToRawIntBits(q.uvRect().u0()));out.writeInt(Float.floatToRawIntBits(q.uvRect().v0()));out.writeInt(Float.floatToRawIntBits(q.uvRect().u1()));out.writeInt(Float.floatToRawIntBits(q.uvRect().v1()));}
        }
        String pose=ShaderMaterialDiagnosticEvidence.sha256(bytes.toByteArray());bytes=new ByteArrayOutputStream();out=new DataOutputStream(bytes);
        out.writeInt(ranges.size());for(var range:ranges){out.writeInt(range.firstQuad());out.writeInt(range.quadCount());out.writeBoolean(range.wholeAnimal());
            for(int q=0;q<range.quadCount();q++)out.writeUTF(range.shaderRoles().roleAt(q).name());}
        return Map.of("sourcePoseSha256",pose,"sourceRoleSha256",ShaderMaterialDiagnosticEvidence.sha256(bytes.toByteArray()));
    }
    private static void writePoint(DataOutputStream out,Vec3d value)throws java.io.IOException{out.writeLong(Double.doubleToRawLongBits(value.x()));out.writeLong(Double.doubleToRawLongBits(value.y()));out.writeLong(Double.doubleToRawLongBits(value.z()));}
    static boolean preparationQualified(BioluminescentSwarm swarm) {
        Source source=selectSource(swarm,false);
        return missingTopologies(source).isEmpty();
    }
    static String preparationFailure(BioluminescentSwarm swarm) {
        Source source=selectSource(swarm,false);
        return "missingTypes="+missingTopologies(source)+"; sourceCounts="+source.selection;
    }
    private static List<String> missingTopologies(Source source) {
        var missing=new ArrayList<String>();var cases=(Map<?,?>)source.selection.get("topologyCases");
        for(var entry:cases.entrySet()) {
            var value=(Map<?,?>)entry.getValue();var roles=(Map<?,?>)value.get("roleVertexCounts");
            if(((Number)value.get("animals")).intValue()==0 || ((Number)roles.get("LIT_BODY")).intValue()==0
                    || ((Number)roles.get("ORGANISM_CORE")).intValue()==0 || ((Number)roles.get("SOFT_HALO")).intValue()==0)
                missing.add(String.valueOf(entry.getKey()));
        }
        missing.sort(String::compareTo);return List.copyOf(missing);
    }
    private static Source selectSource(BioluminescentSwarm swarm,boolean requireCompleteCoverage) {
        var original=swarm.snapshot();var selected=new ArrayList<AmbientQuad>();var ranges=new ArrayList<AmbientSceneSnapshot.Range>();
        var ordered=new ArrayList<>(swarm.visibleAnimals());ordered.sort(Comparator.comparingInt(BioluminescentSwarm.VisibleAnimal::firstQuad));
        int actualReadBudget=swarm.coverageStats().readBudget();
        require(swarm.activeAnimals()<=24 && original.size()<=BioluminescentSwarm.MAX_QUADS
                && actualReadBudget==256 && swarm.lastBlockReads()<=actualReadBudget,
                "Original production budgets were exceeded before selection");
        int prefix=Math.min(original.size(),AmbientSceneSnapshot.SOURCE_QUAD_LIMIT),previousEnd=0,excluded=0;Vec3d center=Vec3d.ZERO;
        var topologyCounts=new LinkedHashMap<String,int[]>();
        for(String key:List.of("fish_detailed","fish_reduced","jelly_detailed","jelly_reduced"))topologyCounts.put(key,new int[5]);
        for(var animal:ordered) {
            require(animal.firstQuad()>=previousEnd && animal.quadCount()>0 && (long)animal.firstQuad()+animal.quadCount()<=original.size(),"Invalid original admitted animal range");
            previousEnd=animal.firstQuad()+animal.quadCount();
            if(previousEnd>prefix){excluded++;continue;}
            require(!animal.shaderRoles().isLegacy() && animal.shaderRoles().quadCount()==animal.quadCount(),"Missing producer animal layout");
            boolean detailed=animal.quadCount()==OceanWildlifeGeometry.maxQuads(animal.jelly(),true);
            require(detailed || animal.quadCount()==OceanWildlifeGeometry.maxQuads(animal.jelly(),false),"Unknown admitted producer topology");
            var expected=OceanWildlifeGeometry.shaderRoleLayout(animal.jelly(),detailed,original.subList(animal.firstQuad(),previousEnd));
            require(!expected.isLegacy(),"Original producer kind/LOD/material signature drifted");
            int[] topology=topologyCounts.get((animal.jelly()?"jelly":"fish")+(detailed?"_detailed":"_reduced"));topology[0]++;
            for(int q=0;q<animal.quadCount();q++) {
                var role=animal.shaderRoles().roleAt(q);require(role==expected.roleAt(q),"Admitted producer role assignment drifted");topology[1+role.ordinal()]+=6;
            }
            int first=selected.size();selected.addAll(original.subList(animal.firstQuad(),previousEnd));
            ranges.add(new AmbientSceneSnapshot.Range(first,animal.quadCount(),true,animal.shaderRoles()));
            center=center.add(animal.center());
        }
        require((!requireCompleteCoverage || !selected.isEmpty()) && selected.size()<=prefix,"Empty/expanded animal selection");
        List<AmbientQuad> faces=List.copyOf(selected);var batch=AmbientSceneSnapshot.Batch.boundedPrefix(faces,faces.size(),ranges);
        require(!batch.invalidMetadata(),"Invalid fixed-scene grouped metadata");
        var snapshot=AmbientSceneSnapshot.compose(1,Minecraft.getInstance().level,List.of(batch),AmbientSceneSnapshot.PublicationWork.NONE);
        int effects=swarm.visibleEffects().stream().mapToInt(BioluminescentSwarm.VisibleEffect::quadCount).sum();
        var selection=new LinkedHashMap<String,Object>();selection.put("originalSwarmQuadCount",original.size());selection.put("originalVisibleAnimals",ordered.size());
        selection.put("selectedAnimals",ranges.size());selection.put("originalEffectGroups",swarm.visibleEffects().size());selection.put("excludedEffectQuads",effects);
        selection.put("excludedBySourceCapAnimalGroups",excluded);selection.put("sourcePrefixCap",AmbientSceneSnapshot.SOURCE_QUAD_LIMIT);
        selection.put("originalQuadBudget",BioluminescentSwarm.MAX_QUADS);selection.put("originalReadBudget",actualReadBudget);
        selection.put("retainedAnimalCap",24);selection.put("populationPolicy","constructed-high96-preview-then-low24-production-preparation-v1");
        selection.put("originalBlockReads",swarm.lastBlockReads());selection.put("sourceBudgetAppliedBeforeSelection",true);
        var cases=new LinkedHashMap<String,Object>();
        for(var entry:topologyCounts.entrySet()) {
            int[] value=entry.getValue();
            require(value[1]==0,"Unexpected LEGACY topology case: "+entry.getKey());
            if(requireCompleteCoverage)require(value[0]>0 && value[2]>0 && value[3]>0 && value[4]>0,"Material station is missing complete BODY/CORE/HALO topology case: "+entry.getKey());
            cases.put(entry.getKey(),Map.of("animals",value[0],"roleVertexCounts",Map.of("LEGACY",value[1],"LIT_BODY",value[2],"ORGANISM_CORE",value[3],"SOFT_HALO",value[4])));
        }
        selection.put("topologyCases",Map.copyOf(cases));
        return new Source(faces,List.copyOf(ranges),ranges.isEmpty()?Vec3d.ZERO:center.multiply(1.0/ranges.size()),snapshot,Map.copyOf(selection));
    }
    private static void require(boolean condition,String message){ShaderMaterialDiagnosticEvidence.require(condition,message);}
}
